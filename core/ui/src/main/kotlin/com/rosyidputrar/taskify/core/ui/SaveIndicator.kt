package com.rosyidputrar.taskify.core.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyMotion
import com.rosyidputrar.taskify.core.domain.editor.SaveState
import kotlinx.coroutines.delay

/** "Menyimpan…" hanya ditampilkan bila penyimpanan berlangsung lebih lama dari ini. */
internal const val SAVING_VISIBLE_AFTER_MS = 400L

/**
 * Status simpan otomatis, sengaja ringkas agar muat di bilah atas HP:
 * Draf · Mengetik… · Menyimpan… · Tersimpan · Gagal (ketuk = coba lagi).
 *
 * - Simpan ke SQLite lokal biasanya selesai dalam beberapa milidetik: "Menyimpan…" yang hanya
 *   tampil sekejap justru membuat label berkedip tiap jeda ketik, jadi baru ditampilkan setelah
 *   [SAVING_VISIBLE_AFTER_MS].
 * - Pergantian memakai pudar-silang tanpa jeda (bukan "fade through" yang menyisakan bingkai
 *   kosong), dan lebarnya tetap (selebar label terpanjang) supaya ikon di sebelahnya tidak bergeser.
 * - Hanya "Gagal" yang diumumkan TalkBack (live region); status lain berganti terus selama mengetik.
 */
@Composable
fun SaveIndicator(state: SaveState, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(state) }
    LaunchedEffect(state) {
        // Status berganti sebelum jeda habis → efek ini batal, "Menyimpan…" tidak pernah tampil.
        if (state == SaveState.Saving) delay(SAVING_VISIBLE_AFTER_MS)
        shown = state
    }
    Box(modifier, contentAlignment = Alignment.CenterEnd) {
        // Penahan lebar: label terpanjang, tak terlihat & tak terbaca pembaca layar.
        SaveLabel(SaveState.Saving, Modifier.alpha(0f).clearAndSetSemantics {})
        AnimatedContent(
            shown,
            transitionSpec = { (TaskifyMotion.crossfadeIn() togetherWith TaskifyMotion.crossfadeOut()).using(SizeTransform(clip = false)) },
            contentAlignment = Alignment.CenterEnd,
            label = "save",
        ) { s ->
            SaveLabel(
                s,
                Modifier
                    .then(if (s == SaveState.Error) Modifier.clickable(onClickLabel = "Coba simpan lagi", onClick = onRetry) else Modifier)
                    .then(if (s == SaveState.Error) Modifier.semantics { liveRegion = LiveRegionMode.Assertive } else Modifier),
            )
        }
    }
}

@Composable
private fun SaveLabel(s: SaveState, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val (icon, text) = labelFor(s)
    val tint = if (s == SaveState.Error) colors.error else colors.onSurfaceVariant
    Row(
        modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1)
    }
}

private fun labelFor(s: SaveState): Pair<ImageVector, String> = when (s) {
    SaveState.Idle -> Icons.Outlined.EditNote to "Draf"
    SaveState.Pending -> Icons.Outlined.EditNote to "Mengetik…"
    SaveState.Saving -> Icons.Outlined.Sync to "Menyimpan…"
    SaveState.Saved -> Icons.Outlined.CloudDone to "Tersimpan"
    SaveState.Error -> Icons.Outlined.ErrorOutline to "Gagal"
}
