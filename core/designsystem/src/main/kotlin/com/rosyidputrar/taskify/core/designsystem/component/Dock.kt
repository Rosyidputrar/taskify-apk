package com.rosyidputrar.taskify.core.designsystem.component

import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.alpha
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyMotion
import androidx.compose.ui.text.style.TextOverflow

data class DockDestination(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val accent: Color,
)

/** Lebar tetap tiap tujuan dok: lebar dok tidak berubah saat pindah tab, ✚ tidak bergeser. */
internal val DockItemWidth = 64.dp

/**
 * Dok mengambang: tujuan di kiri & kanan, tombol Tangkap di tengah.
 * - Ketuk ✚ = catat cepat, tahan = pilih jenis.
 * - Tarik dok ke atas = Spotlight (pencarian global); panelnya ikut tertarik mengikuti jari
 *   ([onPull] tiap pergeseran px, [onPullEnd] dengan kecepatan saat dilepas). Pegangannya berada
 *   DI DALAM permukaan dok — dulu melayang di atasnya dan menimpa teks konten di belakang dok.
 * - Tujuan aktif: indikator pil di belakang ikon + label di bawahnya (pola NavigationBar M3
 *   "label hanya untuk yang aktif"). Setiap tujuan selebar [DockItemWidth]: dulu label aktif
 *   melebar ke samping sehingga lebar dok — dan posisi ✚, target yang paling sering diketuk —
 *   berubah setiap pindah tab.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TaskifyDock(
    leading: List<DockDestination>,
    trailing: List<DockDestination>,
    selectedKey: String?,
    onSelect: (DockDestination) -> Unit,
    onCapture: () -> Unit,
    onCaptureLongPress: () -> Unit,
    onPull: (deltaY: Float) -> Unit,
    onPullEnd: (velocityY: Float) -> Unit,
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    Surface(
        shape = RoundedCornerShape(32.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 0.dp,
        modifier = modifier
            .shadow(12.dp, RoundedCornerShape(32.dp), clip = false)
            .draggable(
                rememberDraggableState { delta -> onPull(delta) },
                Orientation.Vertical,
                onDragStopped = { velocity -> onPullEnd(velocity) },
            ),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Pegangan kecil: petunjuk bahwa dok bisa ditarik ke atas.
            Box(
                Modifier
                    .padding(top = 6.dp, bottom = 2.dp)
                    .size(width = 32.dp, height = 4.dp)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape)
                    .semantics {
                        contentDescription = "Tarik ke atas untuk mencari"
                        // TalkBack tidak bisa menyeret: sediakan aksi langsung.
                        customActions = listOf(CustomAccessibilityAction("Buka pencarian") { onOpenSearch(); true })
                    },
            )
            Row(
                Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                leading.forEach { DockItem(it, it.key == selectedKey) { if (it.key != selectedKey) haptics.tick(); onSelect(it) } }
                CaptureButton(
                    onClick = { haptics.tap(); onCapture() },
                    onLongClick = {
                        haptics.longPress()
                        onCaptureLongPress()
                    },
                )
                trailing.forEach { DockItem(it, it.key == selectedKey) { if (it.key != selectedKey) haptics.tick(); onSelect(it) } }
            }
        }
    }
}

@Composable
private fun DockItem(destination: DockDestination, selected: Boolean, onClick: () -> Unit) {
    val indicator by animateColorAsState(
        if (selected) destination.accent.copy(alpha = 0.16f) else Color.Transparent,
        TaskifyMotion.micro(),
        label = "dockItemIndicator",
    )
    val content by animateColorAsState(
        if (selected) destination.accent else MaterialTheme.colorScheme.onSurfaceVariant,
        TaskifyMotion.micro(),
        label = "dockItemContent",
    )
    Column(
        Modifier
            .width(DockItemWidth)
            .clip(RoundedCornerShape(20.dp))
            .semantics(mergeDescendants = true) {
                this.selected = selected
                role = Role.Tab
                // Yang aktif dibaca dari labelnya sendiri; yang lain hanya ikon → beri nama.
                if (!selected) contentDescription = destination.label
            }
            .combinedClickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(width = 52.dp, height = 32.dp)
                .clip(CircleShape)
                .background(indicator),
            contentAlignment = Alignment.Center,
        ) {
            Icon(destination.icon, contentDescription = null, tint = content)
        }
        // Tinggi satu baris label selalu dipesan (dok tidak naik-turun saat pindah tab) — diukur
        // dari teks tak terlihat, jadi ikut membesar bersama skala huruf (tinggi tetap dalam dp
        // akan memotong label pada huruf 160%). Hanya tujuan aktif yang menampilkan labelnya.
        Box(contentAlignment = Alignment.Center) {
            Text(" ", style = MaterialTheme.typography.labelSmall, modifier = Modifier.alpha(0f).clearAndSetSemantics {})
            androidx.compose.animation.AnimatedVisibility(
                visible = selected,
                enter = fadeIn(TaskifyMotion.micro()),
                exit = fadeOut(TaskifyMotion.micro()),
            ) {
                Text(
                    destination.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CaptureButton(onClick: () -> Unit, onLongClick: () -> Unit) {
    Box(
        Modifier
            .padding(horizontal = 6.dp)
            .size(56.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .semantics {
                contentDescription = "Tangkap cepat"
                role = Role.Button
                onLongClick(label = "Pilih jenis catatan") { onLongClick(); true }
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(30.dp))
    }
}
