package com.rosyidputrar.taskify.feature.vps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyStatus
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.vps.VpsHealth

/** Kartu seksi: permukaan kontainer, sudut 22dp, padding 14dp — sama dengan kartu modul lain. */
@Composable
fun VpsCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = borderColor?.let { androidx.compose.foundation.BorderStroke(1.dp, it) },
    ) {
        Column(Modifier.padding(14.dp), content = content)
    }
}

/** Titik status 8dp: online = ok, stale = warn, offline = abu redup. */
@Composable
fun StatusDot(health: VpsHealth, size: Dp = 8.dp, modifier: Modifier = Modifier) {
    val color = when (health) {
        VpsHealth.Online -> TaskifyStatus.ok
        VpsHealth.Stale -> TaskifyStatus.warn
        VpsHealth.Offline, VpsHealth.Unknown -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }
    Box(modifier.size(size).background(color, CircleShape))
}

/** Bar proporsi (memori/disk): trek 12 % + isian berwarna, tinggi 6dp, ujung bulat. */
@Composable
fun MetricBar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.12f)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(CircleShape)
                .background(color),
        )
    }
}

/** Label seksi: kapital renggang, warna aksen. */
@Composable
fun SectionLabel(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = color,
        textAlign = TextAlign.Start,
        modifier = modifier,
    )
}

/**
 * Warna segmen untuk modul ini.
 *
 * Default M3 memakai `secondaryContainer`, yang di tema Taskify jatuh ke salmon (terang) dan
 * cokelat karat (gelap) — warna modul lain. Segmen terpilih harus memakai aksen Server, kalau
 * tidak kontrol paling menonjol di layar justru milik palet Keuangan/Notifikasi.
 */
@Composable
fun vpsSegmentColors(): SegmentedButtonColors {
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Server)
    val onAccent = TaskifyTheme.modules.onAccent(TaskifyModule.Server)
    return SegmentedButtonDefaults.colors(
        activeContainerColor = accent,
        activeContentColor = onAccent,
        activeBorderColor = accent,
        inactiveContainerColor = Color.Transparent,
        inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant,
        // Tanpa ini, segmen yang dinonaktifkan jatuh ke `secondaryContainer` versi disabled —
        // salmon pucat, warna modul lain, tepat di langkah token yang paling penting.
        disabledActiveContainerColor = accent.copy(alpha = 0.38f),
        disabledActiveContentColor = onAccent.copy(alpha = 0.7f),
        disabledActiveBorderColor = accent.copy(alpha = 0.38f),
        disabledInactiveContainerColor = Color.Transparent,
        disabledInactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        disabledInactiveBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    )
}

/** Banner tipis: kegagalan jaringan bukan alasan menyembunyikan data yang masih bisa dibaca. */
@Composable
internal fun VpsCacheBanner(
    message: String,
    fromCache: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val warn = TaskifyStatus.warn
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.medium,
        color = warn.copy(alpha = 0.12f),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = warn, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (fromCache) "$message Menampilkan data terakhir." else message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onRetry,
                colors = ButtonDefaults.textButtonColors(contentColor = warn),
            ) { Text("Coba lagi") }
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
            ) { Text("Tutup") }
        }
    }
}
