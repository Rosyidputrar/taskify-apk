/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 *
 * Adaptasi Taskify (Tahap 5): nama paket diubah; Timber -> android.util.Log;
 * androidx.collection.ArrayMap -> LinkedHashMap (koleksi itu tidak ada di
 * katalog dependensi); `Response.body` OkHttp 4.12 nullable -> null dilempar
 * PoTokenException. Perilaku lain verbatim dari ArchiveTune.
 */
package com.rosyidputrar.taskify.core.media.mytube.potoken

import android.content.Context
import android.os.SystemClock
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.MainThread
import com.rosyidputrar.taskify.core.media.BuildConfig
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers.Companion.toHeaders
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import android.util.Log
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Generates cryptographically valid PoTokens by running YouTube's BotGuard
 * challenge inside a headless [WebView].
 *
 * ## Lifecycle
 *
 * 1. [initialize] — called once from `Application.onCreate()` with the app context.
 * 2. [preWarm] — optional, boots the WebView at startup to avoid first-call delay.
 * 3. [mintToken] — suspend function, called per video. Reuses the engine until
 *    it expires (~50 min) or the session changes.
 * 4. [onAppBackgrounded] — releases the WebView to free ~50 MB of memory.
 *
 * ## Optimizations
 *
 * - **Suspend API** — [mintToken] is a suspend function, never blocks the calling thread.
 * - **Pre-warm** — [preWarm] bootstraps the engine at app startup so the first
 *   real mint is instant.
 * - **Player token cache** — Caches per-video tokens (LRU, max 200) to avoid
 *   redundant mints when the same video is played multiple times.
 * - **Session token reuse** — The session token is minted once per engine and
 *   reused for all videos until the engine expires or the session changes.
 * - **Background cleanup** — [onAppBackgrounded] releases the WebView to free memory.
 *   The engine is recreated on the next [mintToken] call.
 *
 * ## Tentang kunci di bawah (E-S6)
 *
 * `REQUEST_KEY` dan kunci API di `BuildConfig.YOUTUBE_BOTGUARD_API_KEY` adalah kunci klien web
 * YouTube yang bersifat PUBLIK: dipakai luas oleh klien pihak ketiga, nilainya sama di semua
 * instalasi, dan bisa dibaca siapa pun dari APK. Kunci API dipindah ke `BuildConfig`
 * (default di `core/media/build.gradle.kts`) hanya agar asal-usulnya terdokumentasi dan bisa
 * ditimpa saat build (`YOUTUBE_BOTGUARD_API_KEY`) tanpa mengubah kode. Ini BUKAN rahasia:
 * build tetap jalan tanpa environment variable, dan memindahkannya tidak menyembunyikan nilai
 * dari dekompilasi.
 *
 * Asal: kunci klien web YouTube yang dibawa ArchiveTune (lihat catatan lisensi di atas). Rotasi
 * tidak bisa dilakukan dari jarak jauh — nilai baru harus ikut rilis APK. Bila Google membatasi
 * kunci ini, pemutaran tidak langsung mati total: sebagian endpoint youtubei bekerja tanpa kunci
 * (lihat `InnerTube`), dan kegagalan mint PoToken ditangani anggun oleh pemanggil
 * (`PoTokenEnsurer.ensure` lanjut tanpa token). Pantau laporan pemutaran setelah mengganti kunci;
 * jangan menganggap rotasi kunci ini sebagai perbaikan keamanan.
 */
object BotGuardTokenGenerator {
    private const val TAG = "BotGuardTokenGen"
    private const val CHALLENGE_PAGE_URL = "https://www.youtube.com/?hl=en"
    private const val GENERATE_IT_URL = "https://www.youtube.com/api/jnn/v1/GenerateIT"
    private const val REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
    private const val WV_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.3"
    private const val JS_BRIDGE = "BotGuardBridge"

    /** Timeout for first call (cold start: WebView boot + BotGuard bootstrap). */
    private const val COLD_START_TIMEOUT_MS = 45_000L

    /** Timeout for subsequent calls (warm: just mint a token). */
    private const val WARM_TIMEOUT_MS = 5_000L

    /** Maximum number of cached player tokens. */
    private const val PLAYER_TOKEN_CACHE_SIZE = 200

    private val httpClient =
        OkHttpClient
            .Builder()
            .callTimeout(20, TimeUnit.SECONDS)
            .build()

    // ── state ────────────────────────────────────────────────────────
    private var appContext: Context? = null
    @Volatile
    private var permanentlyBroken = false

    private val mutex = Mutex()
    private var engine: BotGuardEngine? = null
    private var engineSessionId: String? = null
    private var cachedSessionToken: String? = null
    private var engineReady = false

    /**
     * LRU cache for per-video player tokens.
     * Key: videoId, Value: token string.
     * Avoids redundant mints when the same video is played multiple times.
     */
    private val playerTokenCache: LinkedHashMap<String, String> =
        object : LinkedHashMap<String, String>(0, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean = size > PLAYER_TOKEN_CACHE_SIZE
        }

    // ── public API ───────────────────────────────────────────────────

    /** Call once from `Application.onCreate()`. */
    fun initialize(context: Context) {
        appContext = context.applicationContext
        Log.d(TAG, "Initialized")
    }

    /**
     * Pre-warm the BotGuard engine at app startup.
     * This bootstraps the WebView and generates the session token so that
     * the first real [mintToken] call is instant.
     *
     * Safe to call from a background coroutine. No-op if already warmed.
     */
    suspend fun preWarm(sessionId: String) {
        val ctx = appContext ?: return
        if (permanentlyBroken) return
        if (sessionId.isBlank()) return

        try {
            withTimeout(COLD_START_TIMEOUT_MS) {
                ensureEngineReady(ctx, sessionId)
            }
            Log.d(TAG, "Pre-warm complete")
        } catch (timeout: TimeoutCancellationException) {
            Log.w(TAG, "Pre-warm timed out after ${COLD_START_TIMEOUT_MS}ms")
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (e: Exception) {
            Log.w(TAG, "Pre-warm failed (non-fatal)", e)
        }
    }

    /**
     * Mint a PoToken pair for the given [videoId] and [sessionId].
     *
     * Returns `null` when:
     * - [initialize] was never called
     * - The system has no usable WebView
     * - BotGuard bootstrap timed out
     * - The WebView is permanently broken
     *
     * This is a **suspend function** — never blocks the calling thread.
     * Call from a coroutine context (e.g. `Dispatchers.IO`).
     */
    suspend fun mintToken(
        videoId: String,
        sessionId: String,
    ): PoTokenResult? {
        val ctx =
            appContext ?: run {
                Log.w(TAG, "initialize() not called")
                return null
            }
        if (permanentlyBroken) return null

        return mutex.withLock {
            mintTokenLocked(
                ctx = ctx,
                videoId = videoId,
                sessionId = sessionId,
            )
        }
    }

    suspend fun mintRequiredToken(
        videoId: String,
        sessionId: String,
    ): PoTokenResult {
        val ctx = appContext ?: throw PoTokenException("Token generator is not initialized")
        if (permanentlyBroken) throw BrokenWebViewException("Token generation requires a usable system WebView")
        require(videoId.isNotBlank() && sessionId.isNotBlank())
        return withTimeoutOrNull(COLD_START_TIMEOUT_MS * 2L) {
            mutex.withLock {
                mintTokenOrThrowLocked(ctx, videoId, sessionId)
            }
        } ?: throw SocketTimeoutException("Timed out waiting for the playback token engine")
    }

    suspend fun mintToken(
        videoId: String,
        sessionId: String,
        maximumWaitMillis: Long,
    ): PoTokenResult? {
        if (maximumWaitMillis <= 0L) return null
        val ctx =
            appContext ?: run {
                Log.w(TAG, "initialize() not called")
                return null
            }
        if (permanentlyBroken) return null

        val deadline = SystemClock.elapsedRealtime() + maximumWaitMillis
        val acquired =
            withTimeoutOrNull(maximumWaitMillis) {
                mutex.lock()
                true
            } ?: false
        if (!acquired) {
            Log.w(TAG, "Token generation exceeded ${maximumWaitMillis}ms while waiting for the engine")
            return null
        }

        return try {
            val remainingMillis = deadline - SystemClock.elapsedRealtime()
            if (remainingMillis <= 0L) {
                Log.w(TAG, "Token generation exceeded ${maximumWaitMillis}ms stream resolution budget")
                null
            } else {
                mintTokenLocked(
                    ctx = ctx,
                    videoId = videoId,
                    sessionId = sessionId,
                    maximumOperationMillis = remainingMillis,
                )
            }
        } finally {
            mutex.unlock()
        }
    }

    /**
     * Release the WebView to free memory (~50 MB).
     * Call from `onTrimMemory(TRIM_MEMORY_UI_HIDDEN)` or similar.
     * The engine is recreated on the next [mintToken] call.
     */
    suspend fun onAppBackgrounded() {
        mutex.withLock {
            if (engine != null) {
                Log.d(TAG, "Releasing engine (app backgrounded)")
                destroyEngineLocked()
            }
        }
    }

    /**
     * Invalidate all cached tokens.
     * Call when the user logs out or auth state changes.
     */
    suspend fun invalidateAll() {
        mutex.withLock {
            playerTokenCache.clear()
            destroyEngineLocked()
        }
    }

    // ── internal ─────────────────────────────────────────────────────

    private suspend fun ensureEngineReady(
        ctx: Context,
        sessionId: String,
    ) {
        getOrCreateEngine(
            ctx = ctx,
            sessionId = sessionId,
        )
    }

    private suspend fun mintTokenInternalLocked(
        ctx: Context,
        videoId: String,
        sessionId: String,
    ): PoTokenResult {
        val (eng, sessionTok) =
            getOrCreateEngineLocked(
                ctx = ctx,
                sessionId = sessionId,
            )
        val playerTok = eng.mint(videoId)
        return PoTokenResult(playerToken = playerTok, sessionToken = sessionTok)
    }

    private suspend fun mintTokenLocked(
        ctx: Context,
        videoId: String,
        sessionId: String,
        maximumOperationMillis: Long? = null,
    ): PoTokenResult? =
        try {
            mintTokenOrThrowLocked(ctx, videoId, sessionId, maximumOperationMillis)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            Log.e(TAG, "Token generation failed", failure)
            null
        }

    private suspend fun mintTokenOrThrowLocked(
        ctx: Context,
        videoId: String,
        sessionId: String,
        maximumOperationMillis: Long? = null,
    ): PoTokenResult {
        if (permanentlyBroken) throw BrokenWebViewException("Token generation requires a usable system WebView")
        if (isEngineReadyForSession(sessionId)) {
            val cachedPlayer = playerTokenCache[videoId]
            val sessionToken = cachedSessionToken
            if (cachedPlayer != null && sessionToken != null) {
                Log.d(TAG, "Cache hit for $videoId")
                return PoTokenResult(
                    playerToken = cachedPlayer,
                    sessionToken = sessionToken,
                )
            }
        }

        val defaultTimeout =
            if (isEngineReadyForSession(sessionId)) {
                WARM_TIMEOUT_MS
            } else {
                COLD_START_TIMEOUT_MS
            }
        val timeout =
            maximumOperationMillis?.let { minOf(defaultTimeout, it) }
                ?: defaultTimeout
        return try {
            withTimeoutOrNull(timeout) {
                mintTokenInternalLocked(
                    ctx = ctx,
                    videoId = videoId,
                    sessionId = sessionId,
                ).also { result ->
                    playerTokenCache[videoId] = result.playerToken
                }
            } ?: throw SocketTimeoutException("Playback token generation timed out after ${timeout}ms")
        } catch (failure: Exception) {
            resetEngineAfterInterruptedMint()
            if (failure is BrokenWebViewException) permanentlyBroken = true
            throw failure
        }
    }

    private suspend fun resetEngineAfterInterruptedMint() {
        withContext(NonCancellable) {
            destroyEngineLocked()
        }
    }

    private suspend fun getOrCreateEngine(
        ctx: Context,
        sessionId: String,
    ): Pair<BotGuardEngine, String> =
        mutex.withLock {
            getOrCreateEngineLocked(
                ctx = ctx,
                sessionId = sessionId,
            )
        }

    private suspend fun getOrCreateEngineLocked(
        ctx: Context,
        sessionId: String,
    ): Pair<BotGuardEngine, String> {
        val needsNew = !isEngineReadyForSession(sessionId)
        if (needsNew) {
            withContext(Dispatchers.Main) {
                engine?.close()
            }
            engine = null
            engineSessionId = null
            cachedSessionToken = null
            engineReady = false
            playerTokenCache.clear()

            val newEngine = BotGuardEngine.create(ctx)
            val newSessionToken =
                try {
                    newEngine.mint(sessionId)
                } catch (error: Throwable) {
                    withContext(NonCancellable + Dispatchers.Main) {
                        newEngine.close()
                    }
                    throw error
                }
            engine = newEngine
            engineSessionId = sessionId
            cachedSessionToken = newSessionToken
            engineReady = true
        }

        return Pair(
            requireNotNull(engine),
            requireNotNull(cachedSessionToken),
        )
    }

    private fun isEngineReadyForSession(sessionId: String): Boolean =
        engineReady &&
            engineSessionId == sessionId &&
            cachedSessionToken != null &&
            engine?.isExpired == false

    private suspend fun destroyEngineLocked() {
        withContext(Dispatchers.Main) {
            engine?.close()
        }
        engine = null
        engineSessionId = null
        cachedSessionToken = null
        engineReady = false
    }

    // ── WebView wrapper ──────────────────────────────────────────────

    private class BotGuardEngine private constructor(
        private val webView: WebView,
        private val readySignal: CancellableContinuation<BotGuardEngine>,
    ) {
        private val scope = MainScope()
        private val closed = AtomicBoolean(false)
        private val terminalErrorSignaled = AtomicBoolean(false)
        private val readyCompleted = AtomicBoolean(false)
        private val pendingMints =
            Collections.synchronizedMap(
                LinkedHashMap<String, CancellableContinuation<String>>(),
            )
        private lateinit var expiry: Instant

        val isExpired: Boolean get() = closed.get() || !Instant.now().isBefore(expiry)

        fun startBootstrap() {
            scope.launch(exceptionHandler) {
                val html =
                    withContext(Dispatchers.IO) {
                        webView.context.assets
                            .open("po_token.html")
                            .bufferedReader()
                            .use { it.readText() }
                    }
                val patched = html.replaceFirst("</script>", "\n$JS_BRIDGE.onPageLoaded()</script>")
                webView.loadDataWithBaseURL(
                    "https://www.youtube.com",
                    patched,
                    "text/html",
                    "utf-8",
                    null,
                )
            }
        }

        @JavascriptInterface
        fun onPageLoaded() {
            dispatchBridgeCallback {
                Log.d(TAG, "Page loaded, requesting page-bound attestation challenge")
                requestBotGuard(CHALLENGE_PAGE_URL) { body ->
                    val page = withContext(Dispatchers.Default) { parsePageChallenge(body) }
                    val interpreterUrl = page.challenge
                        .getJSONObject("interpreterUrl")
                        .getString("privateDoNotAccessOrElseTrustedResourceUrlWrappedValue")
                        .let { if (it.startsWith("//")) "https:$it" else it }
                        .toHttpUrlOrNull()
                        ?: throw PoTokenException("Invalid BotGuard interpreter URL")
                    if (!interpreterUrl.isHttps ||
                        !(interpreterUrl.host == "www.youtube.com" ||
                            interpreterUrl.host == "www.google.com" ||
                            interpreterUrl.host == "www.gstatic.com")
                    ) {
                        throw PoTokenException("Unsupported BotGuard interpreter origin")
                    }
                    requestBotGuard(interpreterUrl.toString()) { interpreter ->
                        if (interpreter.isBlank()) throw PoTokenException("Empty BotGuard interpreter")
                        page.challenge.put(
                            "interpreterJavascript",
                            JSONObject().put("privateDoNotAccessOrElseSafeScriptWrappedValue", interpreter),
                        )
                        webView.evaluateJavascript(
                            """
                            try {
                                globalThis.yt = { config_: ${page.configuration} };
                                var data = ${page.challenge};
                                runBotGuard(data).then(function(r) {
                                    this.webPoSignalOutput = r.webPoSignalOutput;
                                    $JS_BRIDGE.onBotGuardReady(r.botguardResponse);
                                }, function(e) {
                                    $JS_BRIDGE.onFatalError(e + "\n" + e.stack);
                                });
                            } catch(e) { $JS_BRIDGE.onFatalError(e + "\n" + e.stack); }
                            """.trimIndent(),
                            null,
                        )
                    }
                }
            }
        }

        @JavascriptInterface
        fun onBotGuardReady(botguardResponse: String) {
            dispatchBridgeCallback {
                Log.d(TAG, "BotGuard executed, requesting integrity token from GenerateIT")
                requestBotGuard(GENERATE_IT_URL, JSONArray().put(REQUEST_KEY).put(botguardResponse).toString()) { body ->
                    try {
                        val (tokenU8, lifetimeSec) = parseIntegrityToken(body)
                        expiry = Instant.now().plusSeconds(lifetimeSec).minus(10, ChronoUnit.MINUTES)

                        webView.evaluateJavascript(
                            """
                            try {
                                this.integrityToken = $tokenU8;
                                createPoTokenMinter(webPoSignalOutput, integrityToken).then(function() {
                                    $JS_BRIDGE.onMinterReady();
                                }).catch(function(e) {
                                    $JS_BRIDGE.onFatalError(e + "\n" + (e.stack || ''));
                                });
                            } catch(e) { $JS_BRIDGE.onFatalError(e + "\n" + e.stack); }
                            """.trimIndent(),
                            null,
                        )
                    } catch (e: Exception) {
                        Log.e(TAG, "parseIntegrityToken failed", e)
                        signalError(PoTokenException("GenerateIT parse failed: ${e.message}"))
                    }
                }
            }
        }

        @JavascriptInterface
        fun onMinterReady() {
            dispatchBridgeCallback {
                Log.d(TAG, "Minter ready")
                resumeReady(this@BotGuardEngine)
            }
        }

        @JavascriptInterface
        fun onFatalError(error: String) {
            dispatchBridgeCallback {
                Log.e(TAG, "Fatal JS error: $error")
                signalError(classifyJsError(error))
            }
        }

        suspend fun mint(identifier: String): String =
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    pendingMints[identifier] = cont
                    cont.invokeOnCancellation {
                        synchronized(pendingMints) {
                            if (pendingMints[identifier] === cont) {
                                pendingMints.remove(identifier)
                            }
                        }
                    }
                    val u8Arg = stringToJsUint8Array(identifier)
                    webView.evaluateJavascript(
                        """
                        try {
                            obtainPoToken($u8Arg).then(function(u8) {
                                $JS_BRIDGE.onMintOk("$identifier", u8.join(","));
                            }).catch(function(e) {
                                $JS_BRIDGE.onMintErr("$identifier", e + "\n" + (e.stack || ''));
                            });
                        } catch(e) { $JS_BRIDGE.onMintErr("$identifier", e + "\n" + e.stack); }
                        """.trimIndent(),
                        null,
                    )
                }
            }

        @JavascriptInterface
        fun onMintOk(
            identifier: String,
            csvBytes: String,
        ) {
            dispatchBridgeCallback {
                val base64 = commaSeparatedBytesToBase64(csvBytes)
                Log.d(TAG, "Minted playback token (${base64.length} chars)")
                pendingMints
                    .remove(identifier)
                    ?.let { continuation ->
                        continuation.resume(base64)
                    }
            }
        }

        @JavascriptInterface
        fun onMintErr(
            identifier: String,
            error: String,
        ) {
            dispatchBridgeCallback {
                Log.e(TAG, "Mint failed for $identifier: $error")
                pendingMints
                    .remove(identifier)
                    ?.let { continuation ->
                        continuation.resumeWithException(classifyJsError(error))
                    }
            }
        }

        private val exceptionHandler = CoroutineExceptionHandler { _, t -> signalError(t) }

        private fun dispatchBridgeCallback(action: () -> Unit) {
            scope.launch(exceptionHandler) {
                if (!closed.get()) {
                    action()
                }
            }
        }

        @MainThread
        private fun signalError(error: Throwable) {
            if (!terminalErrorSignaled.compareAndSet(false, true)) return
            close()
            resumeReadyWithException(error)
        }

        private fun resumeReady(engine: BotGuardEngine) {
            if (!readyCompleted.compareAndSet(false, true)) return
            readySignal.resume(engine)
        }

        private fun resumeReadyWithException(error: Throwable) {
            if (!readyCompleted.compareAndSet(false, true)) return
            readySignal.resumeWithException(error)
        }

        private fun requestBotGuard(
            url: String,
            jsonBody: String? = null,
            onSuccess: suspend (String) -> Unit,
        ) {
            scope.launch(exceptionHandler) {
                val request =
                    okhttp3.Request
                        .Builder()
                        .url(url)
                        .apply {
                            if (jsonBody != null) post(jsonBody.toRequestBody())
                        }
                        .headers(
                            buildMap {
                                put("User-Agent", WV_USER_AGENT)
                                put("Accept", "*/*")
                                put("Accept-Language", "en-US,en;q=0.7")
                                if (jsonBody != null) {
                                    put("Content-Type", "application/json+protobuf")
                                    put("x-goog-api-key", BuildConfig.YOUTUBE_BOTGUARD_API_KEY)
                                    put("x-user-agent", "grpc-web-javascript/0.1")
                                }
                            }.toHeaders(),
                        ).build()

                val body = suspendCancellableCoroutine<String> { continuation ->
                    val call = httpClient.newCall(request)
                    continuation.invokeOnCancellation { call.cancel() }
                    call.enqueue(
                        object : Callback {
                            override fun onFailure(call: Call, e: IOException) {
                                if (continuation.isActive) continuation.resumeWithException(e)
                            }

                            override fun onResponse(call: Call, response: Response) {
                                val result = runCatching {
                                    response.use {
                                        if (it.code != 200) {
                                            throw PoTokenException("BotGuard HTTP ${it.code}")
                                        }
                                        (it.body?.string() ?: throw PoTokenException("BotGuard respons tanpa body"))
                                    }
                                }
                                if (continuation.isActive) continuation.resumeWith(result)
                            }
                        },
                    )
                }
                onSuccess(body)
            }
        }

        @MainThread
        fun close() {
            if (!closed.compareAndSet(false, true)) return
            scope.cancel()
            val continuations =
                synchronized(pendingMints) {
                    pendingMints.values.toList().also {
                        pendingMints.clear()
                    }
                }
            continuations.forEach { continuation ->
                continuation.resumeWithException(PoTokenException("BotGuard engine closed"))
            }
            webView.clearHistory()
            webView.clearCache(true)
            webView.loadUrl("about:blank")
            webView.onPause()
            webView.removeAllViews()
            webView.destroy()
        }

        companion object {
            suspend fun create(context: Context): BotGuardEngine {
                return withContext(Dispatchers.Main) {
                    suspendCancellableCoroutine { cont ->
                        lateinit var engine: BotGuardEngine
                        val wv =
                            WebView(context).apply {
                                settings.javaScriptEnabled = true
                                settings.userAgentString = WV_USER_AGENT
                                settings.blockNetworkLoads = true
                                webChromeClient =
                                    object : WebChromeClient() {
                                        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                                            if (!engine.closed.get() && m.message().contains("Uncaught")) {
                                                val err = "\"${m.message()}\", ${m.sourceId()} (${m.lineNumber()})"
                                                engine.signalError(BrokenWebViewException(err))
                                            }
                                            return super.onConsoleMessage(m)
                                        }
                                    }
                                webViewClient =
                                    object : WebViewClient() {
                                        override fun onRenderProcessGone(
                                            view: WebView,
                                            detail: android.webkit.RenderProcessGoneDetail,
                                        ): Boolean {
                                            Log.w(TAG, "WebView renderer gone (crashed=${detail.didCrash()})")
                                            engine.signalError(PoTokenException("WebView renderer process gone"))
                                            return true
                                        }
                                    }
                            }
                        engine = BotGuardEngine(wv, cont)
                        cont.invokeOnCancellation {
                            wv.post(engine::close)
                        }
                        wv.addJavascriptInterface(engine, JS_BRIDGE)
                        engine.startBootstrap()
                    }
                }
            }
        }
    }
}
