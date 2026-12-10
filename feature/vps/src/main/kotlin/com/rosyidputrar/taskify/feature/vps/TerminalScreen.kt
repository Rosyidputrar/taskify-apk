package com.rosyidputrar.taskify.feature.vps

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles

private val TerminalBg = Color(0xFF151712)
private val TerminalFg = Color(0xFFEDE7DA)
private val TerminalGreen = Color(0xFF8FD4A4)
private val TerminalBlue = Color(0xFF7FC8DA)

/**
 * Tiruan layar terminal untuk mock: di aplikasi sebenarnya viewport ini adalah WebView berisi
 * xterm.js (MIT). Yang ditunjukkan di sini adalah tata letak, palet, dan baris tombol tambahan —
 * bukan emulatornya.
 */
@Composable
fun TerminalMockContent(onBack: () -> Unit = {}, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().background(TerminalBg)) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = TerminalFg)
            }
            Column(Modifier.weight(1f)) {
                Text("vps-jakarta", style = MaterialTheme.typography.titleSmall, color = TerminalFg)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(6.dp).height(6.dp).background(TerminalGreen, androidx.compose.foundation.shape.CircleShape))
                    Spacer(Modifier.width(5.dp))
                    Text("12 ms · kunci host cocok", style = MaterialTheme.typography.labelSmall, color = TerminalFg.copy(alpha = 0.6f))
                }
            }
            IconButton(onClick = {}) {
                Icon(Icons.Outlined.MoreVert, contentDescription = "Lainnya", tint = TerminalFg.copy(alpha = 0.7f))
            }
        }
        HorizontalDivider(color = TerminalFg.copy(alpha = 0.08f))
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                sessionText(),
                style = TaskifyTextStyles.code.copy(fontSize = 12.sp, lineHeight = 18.sp),
                color = TerminalFg,
            )
        }
        ExtraKeysRow()
    }
}

private fun sessionText() = buildAnnotatedString {
    fun prompt() {
        withStyle(SpanStyle(color = TerminalGreen)) { append("ubuntu@vps-jakarta") }
        withStyle(SpanStyle(color = TerminalBlue)) { append(":~$ ") }
    }
    fun command(text: String) {
        prompt()
        withStyle(SpanStyle(color = TerminalFg)) { append("$text\n") }
    }
    fun output(text: String) {
        withStyle(SpanStyle(color = TerminalFg.copy(alpha = 0.78f))) { append("$text\n") }
    }

    command("uptime")
    output(" 14:02:11 up 12 days,  3:41,  load average: 0.25, 0.31, 0.28")
    command("df -h /")
    output("Filesystem      Size  Used Avail Use% Mounted on")
    output("/dev/vda1        59G   24G   33G  43% /")
    command("systemctl --failed")
    output("  UNIT LOAD ACTIVE SUB DESCRIPTION")
    output("")
    output("0 loaded units listed.")
    prompt()
    withStyle(SpanStyle(color = TerminalFg)) { append("█") }
}

@Composable
private fun ExtraKeysRow() {
    val keys = listOf("ESC", "TAB", "CTRL", "ALT", "←", "↓", "↑", "→", "^C", "^D", "|", "~")
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.04f))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        keys.forEach { key ->
            Surface(
                color = Color.White.copy(alpha = 0.08f),
                shape = MaterialTheme.shapes.small,
            ) {
                Box(
                    Modifier.defaultMinSize(minWidth = 40.dp, minHeight = 36.dp).padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(key, style = TaskifyTextStyles.code.copy(fontSize = 11.sp), color = TerminalFg)
                }
            }
        }
    }
}
