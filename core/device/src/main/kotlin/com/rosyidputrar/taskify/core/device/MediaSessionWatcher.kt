package com.rosyidputrar.taskify.core.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.rosyidputrar.taskify.core.domain.device.ListenPlay
import com.rosyidputrar.taskify.core.domain.device.ListenTracker
import com.rosyidputrar.taskify.core.domain.device.MediaTrack
import com.rosyidputrar.taskify.core.domain.device.MusicApps
import com.rosyidputrar.taskify.core.store.UserIdProvider
import com.rosyidputrar.taskify.core.store.device.ListeningStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** Musik aplikasi lain yang sedang (atau baru saja) diputar. */
data class NowPlaying(
    val pkg: String,
    val label: String,
    val track: MediaTrack,
    val playing: Boolean,
    val canPrevious: Boolean = false,
    val canNext: Boolean = false,
    val art: Bitmap? = null,
)

/** Kendali pemutar yang tampil di [MediaSessionWatcher.nowPlaying]. */
interface NowPlayingControls {
    fun togglePlay() {}
    fun pause() {}
    fun next() {}
    fun previous() {}
}

/**
 * Membaca sesi media semua aplikasi. Sistem mengizinkannya untuk aplikasi yang Akses notifikasinya aktif,
 * jadi hidupnya mengikuti [TaskifyNotificationListener]; tidak ada izin tambahan.
 *
 * Sistem hanya mengabari bila DAFTAR sesi aktif berubah, bukan saat lagunya berganti, sehingga tiap sesi
 * dipasangi callback sendiri. "Aktif" juga belum tentu berbunyi: yang dihitung hanya STATE_PLAYING.
 *
 * Semua keadaan di bawah hanya disentuh dari thread [handler].
 */
class MediaSessionWatcher(
    private val context: Context,
    private val prefs: DeviceModulePrefs,
    private val apps: AppInfo,
    private val repo: ListeningStore,
    private val users: UserIdProvider,
    looper: Looper? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
) : NowPlayingControls {
    private inner class Entry(val controller: MediaController) : MediaController.Callback() {
        var track: MediaTrack? = null
        var art: Bitmap? = null
        var state: PlaybackState? = null
        val pkg: String = controller.packageName
        val playing get() = state?.state == PlaybackState.STATE_PLAYING

        fun readMetadata(m: MediaMetadata?) {
            track = m?.toTrack()
            art = m?.let(::artOf)
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            readMetadata(metadata)
            changed(pkg)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            this.state = state
            changed(pkg)
        }

        override fun onSessionDestroyed() {
            detach(controller.sessionToken)
            changed(pkg)
        }
    }

    private val handler by lazy { Handler(looper ?: HandlerThread("taskify-media").apply { start() }.looper) }
    private val manager get() = context.getSystemService(MediaSessionManager::class.java)
    private val entries = LinkedHashMap<MediaSession.Token, Entry>()
    private val tracker = ListenTracker { UUID.randomUUID().toString() }
    private var owner: String? = null
    private var running = false
    private var attached = false
    private var settingsJob: Job? = null

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { onSessions(it.orEmpty()) }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = tracker.screen(intent.action == Intent.ACTION_SCREEN_ON, clock())
    }

    private val tick = object : Runnable {
        override fun run() {
            record { tracker.tick(clock()) }
            scheduleTick()
        }
    }
    private val republish = Runnable { publish() }

    // ------------------------------------------------------------------ penyimpanan

    /** Tulisan berurutan; [generation] membuang tulisan yang sudah antre saat riwayat dihapus. */
    private val writes = Channel<Pair<Int, ListenPlay>>(Channel.UNLIMITED)
    private val writeLock = Mutex()
    @Volatile private var generation = 0

    init {
        scope.launch {
            for ((gen, play) in writes) writeLock.withLock {
                if (gen != generation) return@withLock
                try {
                    repo.save(play)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Judul lagu tidak ikut dicatat ke log.
                    Log.w("Taskify", "Riwayat dengar gagal disimpan", e)
                }
            }
        }
    }

    /** Hapus riwayat; lagu yang sedang berjalan mulai dihitung dari nol, bukan muncul lagi dengan waktu lamanya. */
    suspend fun clearHistory() {
        val reset = CompletableDeferred<Unit>()
        handler.post {
            generation++
            tracker.clear()
            entries.values.map { it.pkg }.distinct().forEach(::track)
            reset.complete(Unit)
        }
        reset.await()
        writeLock.withLock { repo.clearAll() }
    }

    // ------------------------------------------------------------------ hidup & mati

    /** Dipanggil saat pendengar notifikasi tersambung. */
    fun start() = onThread {
        if (running) return@onThread
        running = true
        tracker.screen(context.getSystemService(PowerManager::class.java)?.isInteractive != false, clock())
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        ContextCompat.registerReceiver(context, screenReceiver, filter, null, handler, ContextCompat.RECEIVER_NOT_EXPORTED)
        applySettings()
        settingsJob = scope.launch {
            prefs.usage.map { it.listening to it.listenSources }.distinctUntilChanged().drop(1).collect { handler.post(::applySettings) }
        }
    }

    /** Pendengar terputus: sistem tidak lagi mengizinkan membaca sesi. */
    fun stop() = onThread {
        if (!running) return@onThread
        running = false
        settingsJob?.cancel()
        runCatching { context.unregisterReceiver(screenReceiver) }
        detachAll()
    }

    private fun applySettings() {
        if (!running) return
        if (!prefs.usage.value.listening) return detachAll()
        if (!attached) {
            // SecurityException bila izinnya dicabut tepat sekarang.
            attached = runCatching {
                val component = DeviceAccess.listenerComponent(context)
                manager.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
                onSessions(manager.getActiveSessions(component))
            }.onFailure { Log.w("Taskify", "Sesi media tidak bisa dibaca", it) }.isSuccess
        } else {
            entries.values.map { it.pkg }.distinct().forEach(::changed)
        }
        publish()
    }

    private fun detachAll() {
        runCatching { manager.removeOnActiveSessionsChangedListener(sessionsListener) }
        attached = false
        val pkgs = entries.values.map { it.pkg }.distinct()
        entries.keys.toList().forEach(::detach)
        pkgs.forEach(::track)
        handler.removeCallbacks(tick)
        publish()
    }

    private fun detach(token: MediaSession.Token) {
        entries.remove(token)?.let { e -> runCatching { e.controller.unregisterCallback(e) } }
    }

    private fun onSessions(controllers: List<MediaController>) {
        val touched = LinkedHashSet<String>()
        val current = controllers.map { it.sessionToken }.toSet()
        entries.filterKeys { it !in current }.forEach { (token, e) -> detach(token); touched += e.pkg }
        for (c in controllers) {
            if (c.sessionToken in entries) continue
            val e = Entry(c)
            entries[c.sessionToken] = e
            runCatching {
                c.registerCallback(e, handler)
                e.readMetadata(c.metadata)
                e.state = c.playbackState
            }
            touched += e.pkg
        }
        // Urutan sistem = yang paling penting dulu.
        controllers.mapNotNull { entries.remove(it.sessionToken)?.let { e -> it.sessionToken to e } }.forEach { (t, e) -> entries[t] = e }
        touched.forEach(::track)
        publish()
    }

    // ------------------------------------------------------------------ hitung

    private fun changed(pkg: String) {
        track(pkg)
        publish()
    }

    private fun counts(pkg: String) = MusicApps.counts(pkg, if (pkg == context.packageName) "Audio" else apps.category(pkg), prefs.usage.value.listenSources[pkg])

    /** Satu aplikasi bisa punya beberapa sesi; yang sedang berbunyi yang dipakai. */
    private fun entryOf(pkg: String): Entry? = entries.values.filter { it.pkg == pkg && it.track != null }.let { l -> l.firstOrNull { it.playing } ?: l.firstOrNull() }

    private fun track(pkg: String) {
        val e = entryOf(pkg)
        if (e?.playing == true) prefs.noteMediaApp(pkg)
        val track = e?.track?.takeIf { counts(pkg) }
        record { tracker.update(pkg, apps.label(pkg), track, track != null && e.playing, clock(), e?.state?.let(::positionOf)) }
        scheduleTick()
    }

    /** Lagu yang mulai diputar di akun lama tidak boleh tersimpan ke akun berikutnya. */
    private fun record(block: () -> List<ListenPlay>) {
        val user = users.currentUserId()
        if (user != owner) {
            tracker.clear()
            owner = user
        }
        val plays = block()
        if (user != null) plays.forEach { writes.trySend(generation to it) }
    }

    private fun scheduleTick() {
        handler.removeCallbacks(tick)
        if (tracker.anyPlaying) handler.postDelayed(tick, TICK_MS)
    }

    private fun positionOf(s: PlaybackState): Long? {
        if (s.position < 0) return null
        val moved = if (s.state == PlaybackState.STATE_PLAYING && s.lastPositionUpdateTime > 0) ((elapsed() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong() else 0
        return s.position + moved.coerceAtLeast(0)
    }

    // ------------------------------------------------------------------ sedang diputar

    private fun current(): Entry? {
        // Musik Taskify sendiri sudah punya pemutar mini.
        val candidates = entries.values.filter { it.pkg != context.packageName && it.track != null && counts(it.pkg) }
        return candidates.firstOrNull { it.playing } ?: candidates.firstOrNull { pausedLeft(it) > 0 }
    }

    /** Sisa waktu kartu lagu yang dijeda masih tampil. */
    private fun pausedLeft(e: Entry): Long {
        val s = e.state ?: return 0
        if (s.state != PlaybackState.STATE_PAUSED && s.state != PlaybackState.STATE_BUFFERING) return 0
        return s.lastPositionUpdateTime + PAUSED_VISIBLE_MS - elapsed()
    }

    private fun publish() {
        handler.removeCallbacks(republish)
        val e = current()
        _nowPlaying.value = e?.let {
            val actions = it.state?.actions ?: 0
            NowPlaying(
                it.pkg, apps.label(it.pkg), it.track!!, it.playing,
                canPrevious = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
                canNext = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
                art = it.art,
            )
        }
        if (e != null && !e.playing) handler.postDelayed(republish, pausedLeft(e).coerceAtLeast(1))
    }

    override fun togglePlay() = control { e -> if (e.playing) e.controller.transportControls.pause() else e.controller.transportControls.play() }
    override fun pause() = control { e -> if (e.playing) e.controller.transportControls.pause() }
    override fun next() = control { it.controller.transportControls.skipToNext() }
    override fun previous() = control { it.controller.transportControls.skipToPrevious() }

    private fun control(block: (Entry) -> Unit) = onThread { current()?.let { e -> runCatching { block(e) } } }

    private fun onThread(block: () -> Unit) {
        handler.post(block)
    }

    companion object {
        const val TICK_MS = 60_000L
        const val PAUSED_VISIBLE_MS = 10 * 60_000L
        private const val ART_PX = 192

        internal fun MediaMetadata.toTrack(): MediaTrack? {
            fun text(vararg keys: String) = keys.firstNotNullOfOrNull { k -> getText(k)?.toString()?.trim()?.takeIf { it.isNotEmpty() } }.orEmpty()
            val title = text(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            if (title.isEmpty()) return null
            return MediaTrack(
                title = title.take(MAX_TEXT),
                artist = text(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).take(MAX_TEXT),
                album = text(MediaMetadata.METADATA_KEY_ALBUM).take(MAX_TEXT),
                mediaId = getString(MediaMetadata.METADATA_KEY_MEDIA_ID).orEmpty().take(MAX_TEXT),
                durationMs = getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0),
            )
        }

        private fun artOf(m: MediaMetadata): Bitmap? = runCatching {
            val full = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            val side = full?.let { maxOf(it.width, it.height) } ?: return null
            if (side <= ART_PX) full else Bitmap.createScaledBitmap(full, (full.width * ART_PX / side).coerceAtLeast(1), (full.height * ART_PX / side).coerceAtLeast(1), true)
        }.getOrNull()

        private const val MAX_TEXT = 300
    }
}
