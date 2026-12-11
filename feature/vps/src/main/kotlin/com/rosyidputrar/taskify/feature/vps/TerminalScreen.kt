package com.rosyidputrar.taskify.feature.vps

import android.annotation.SuppressLint
import android.graphics.Color
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.WebViewAssetLoader
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import kotlinx.coroutines.flow.collectLatest
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

private val TerminalBg = ComposeColor(0xFF151712)
private val TerminalFg = ComposeColor(0xFFEDE7DA)
private val TerminalGreen = ComposeColor(0xFF8FD4A4)
private val TerminalBlue = ComposeColor(0xFF7FC8DA)

/**
 * Terminal sungguhan: xterm.js (MIT) di WebView, byte I/O lewat jembatan JS, sesi SSH di
 * [TerminalViewModel].
 *
 * xterm.js dipilih karena emulator VT lengkap itu ribuan baris dan tidak ada gunanya ditulis
 * ulang. Asset dimuat lewat `WebViewAssetLoader` (bukan `file://`) supaya tidak perlu
 * `setAllowFileAccess(true)` dan origin-nya tetap `https://appassets.androidplatform.net`.
 */
@Composable
fun ServerTerminalScreen(
    contentPadding: PaddingValues,
    hostId: String,
    onBack: (() -> Unit)?,
    viewModel: TerminalViewModel = koinViewModel { parametersOf(hostId) },
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    var webView by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(webView) {
        val view = webView ?: return@LaunchedEffect
        viewModel.output.collectLatest { bytes ->
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            view.evaluateJavascript("window.TaskifyTerm && TaskifyTerm.write('$b64')", null)
        }
    }

    Column(Modifier.fillMaxSize().padding(contentPadding).background(TerminalBg)) {
        TerminalHeader(ui, onBack = { onBack?.invoke() }, onReconnect = viewModel::reconnect)
        if (ui.pinnedFingerprint != null) {
            // Ditampilkan sekali, saat koneksi pertama: pengguna berhak tahu kunci mana yang dipin.
            Surface(color = ComposeColor(0xFF23261F), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Kunci host dipin: SHA256:${ui.pinnedFingerprint}",
                    style = TaskifyTextStyles.code.copy(fontSize = 10.sp),
                    color = TerminalFg.copy(alpha = 0.7f),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
        ui.error?.let { message ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(message, style = MaterialTheme.typography.bodySmall, color = ComposeColor(0xFFF2A0AA), modifier = Modifier.weight(1f))
                    TextButton(onClick = viewModel::reconnect) { Text("Sambung ulang", color = TerminalGreen) }
                }
                // Sebab teknis ditampilkan kecil: cukup untuk dilaporkan, tidak mengalahkan
                // pesan yang bisa ditindaklanjuti di atasnya.
                ui.errorDetail?.let { detail ->
                    Text(
                        detail,
                        style = TaskifyTextStyles.code.copy(fontSize = 10.sp),
                        color = TerminalFg.copy(alpha = 0.6f),
                    )
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    @SuppressLint("SetJavaScriptEnabled")
                    val view = WebView(context).apply {
                        setBackgroundColor(Color.TRANSPARENT)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mediaPlaybackRequiresUserGesture = true
                        isVerticalScrollBarEnabled = false
                        isHorizontalScrollBarEnabled = false
                    }
                    val assets = WebViewAssetLoader.Builder()
                        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
                        .build()
                    view.webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(view: WebView, request: android.webkit.WebResourceRequest) =
                            assets.shouldInterceptRequest(request.url)
                    }
                    view.addJavascriptInterface(
                        object {
                            @JavascriptInterface
                            fun input(base64: String) = viewModel.input(base64)

                            @JavascriptInterface
                            fun resize(cols: Int, rows: Int) = viewModel.resize(cols, rows)
                        },
                        "Taskify",
                    )
                    view.loadUrl("https://appassets.androidplatform.net/assets/xterm/index.html")
                    webView = view
                    view
                },
                update = { view ->
                    if (view.getTag(R.id.vps_terminal_started) == null) {
                        view.setTag(R.id.vps_terminal_started, true)
                        viewModel.start(80 to 24)
                    }
                },
            )
            if (ui.status == TerminalStatus.Connecting) {
                Row(
                    Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp, color = TerminalGreen)
                    Text("Menyambung…", color = TerminalFg, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        ExtraKeys(onSend = viewModel::send)
    }

    DisposableEffect(Unit) {
        onDispose {
            // Sesi diputus saat layar ditinggalkan; FGS (tmux/background) menyusul di P3b.
            viewModel.disconnect()
            webView?.destroy()
            webView = null
        }
    }
}

@Composable
private fun TerminalHeader(ui: TerminalUi, onBack: () -> Unit, onReconnect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = TerminalFg)
        }
        Column(Modifier.weight(1f)) {
            Text(ui.hostName.ifBlank { "Terminal" }, style = MaterialTheme.typography.titleSmall, color = TerminalFg)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dot = when (ui.status) {
                    TerminalStatus.Connected -> TerminalGreen
                    TerminalStatus.Connecting -> TerminalBlue
                    else -> ComposeColor(0xFF8A8A80)
                }
                Box(Modifier.width(6.dp).height(6.dp).background(dot, CircleShape))
                Spacer(Modifier.width(5.dp))
                // Semua cabang membangun AnnotatedString: `Text` hanya menerima String atau
                // AnnotatedString, dan mencampurnya di `when` membuat tipenya tidak menentu.
                val statusText = buildAnnotatedString {
                    when (ui.status) {
                        TerminalStatus.Connected -> {
                            withStyle(SpanStyle(color = TerminalGreen)) { append("tersambung") }
                            ui.latencyMs?.let { append(" · ${it} ms") }
                            if (ui.address.isNotBlank()) append(" · ${ui.address}")
                        }
                        TerminalStatus.Connecting -> append("menyambung…")
                        TerminalStatus.Closed -> append("sesi ditutup")
                        TerminalStatus.Failed -> append("gagal")
                    }
                }
                Text(
                    statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = TerminalFg.copy(alpha = 0.6f),
                )
            }
        }
        if (ui.status == TerminalStatus.Failed || ui.status == TerminalStatus.Closed) {
            TextButton(onClick = onReconnect) { Text("Sambung", color = TerminalGreen) }
        }
    }
}

/**
 * Tombol yang tidak ada di keyboard ponsel. Sengaja tanpa CTRL/ALT: mengirim modifier
 * "menempel" ke terminal butuh state tambahan, dan tombol yang tidak bekerja lebih buruk
 * daripada tombol yang tidak ada. ^C dan ^D mengirim kode kontrolnya langsung.
 */
@Composable
private fun ExtraKeys(onSend: (String) -> Unit) {
    val keys = listOf(
        "ESC" to "\u001B",
        "TAB" to "\t",
        "←" to "\u001B[D",
        "↓" to "\u001B[B",
        "↑" to "\u001B[A",
        "→" to "\u001B[C",
        "^C" to "\u0003",
        "^D" to "\u0004",
        "|" to "|",
        "~" to "~",
        "/" to "/",
        "-" to "-",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .background(ComposeColor(0xFF1D201A))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        keys.forEach { (label, code) ->
            Surface(
                onClick = { onSend(code) },
                color = ComposeColor(0xFF2A2E26),
                shape = MaterialTheme.shapes.small,
            ) {
                Box(
                    Modifier.defaultMinSize(minWidth = 40.dp, minHeight = 36.dp).padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = TaskifyTextStyles.code.copy(fontSize = 11.sp), color = TerminalFg)
                }
            }
        }
    }
}
