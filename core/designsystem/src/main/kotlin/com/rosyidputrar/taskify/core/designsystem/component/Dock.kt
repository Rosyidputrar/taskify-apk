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
import androidx.compose.animation.core.tween
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyMotion
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified

data class DockDestination(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val accent: Color,
)

private val DOCK_SURFACE_PADDING = 6.dp
private val DOCK_CAPTURE_WIDTH = 64.dp // 56 dp tombol + 4 dp padding kiri/kanan
private val DOCK_ITEM_GAP = 4.dp
private val DOCK_ITEM_PADDING = 12.dp // 24 dp ikon + 2x12 = 48 dp target sentuh
private val DOCK_ITEM_ICON = 24.dp
private val DOCK_ICON_LABEL_GAP = 4.dp

/** Lebar maksimum label tab agar kelompok tetap muat dalam slot setengah dok. */
private fun labelMaxWidth(count: Int, maxSide: Dp): Dp {
    if (count <= 0) return 0.dp
    val itemFixed = DOCK_ITEM_PADDING * 2f + DOCK_ITEM_ICON
    val others = (itemFixed + DOCK_ITEM_GAP) * (count - 1).toFloat()
    return (maxSide - others - (itemFixed + DOCK_ICON_LABEL_GAP)).coerceAtLeast(0.dp)
}

/**
 * Dok mengambang: tujuan di kiri & kanan, tombol Tangkap di tengah.
 * - Ketuk ✚ = catat cepat, tahan = pilih jenis.
 * - Tarik dok ke atas = Spotlight (pencarian global); panelnya ikut tertarik mengikuti jari
 *   ([onPull] tiap pergeseran px, [onPullEnd] dengan kecepatan saat dilepas).
 * Tujuan aktif melebar menampilkan labelnya (pola ExpandableBottomBar).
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
    Column(
        modifier.draggable(
            rememberDraggableState { delta -> onPull(delta) },
            Orientation.Vertical,
            onDragStopped = { velocity -> onPullEnd(velocity) },
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Pegangan kecil: petunjuk bahwa dok bisa ditarik ke atas.
        Box(
            Modifier
                .padding(bottom = 6.dp)
                .size(width = 36.dp, height = 4.dp)
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape)
                .semantics {
                    contentDescription = "Tarik ke atas untuk mencari"
                    // TalkBack tidak bisa menyeret: sediakan aksi langsung.
                    customActions = listOf(CustomAccessibilityAction("Buka pencarian") { onOpenSearch(); true })
                },
        )
        // Jangan fillMaxWidth: area seret dok tetap selebar pil, bukan selebar layar.
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            // Slot kiri & kanan sama lebar supaya posisi Tangkap tidak bergeser saat tab aktif
            // berubah. Label yang mengembang tetap muat: lebarnya dibatasi slot yang tersedia.
            val maxSide = ((maxWidth - DOCK_SURFACE_PADDING * 2 - DOCK_CAPTURE_WIDTH).coerceAtLeast(0.dp)) / 2f
            val leftLabelMax = labelMaxWidth(leading.size, maxSide)
            val rightLabelMax = labelMaxWidth(trailing.size, maxSide)
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                tonalElevation = 0.dp,
                modifier = Modifier.shadow(12.dp, RoundedCornerShape(32.dp), clip = false),
            ) {
                Layout(
                    content = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(DOCK_ITEM_GAP),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            leading.forEach {
                                DockItem(
                                    it,
                                    it.key == selectedKey,
                                    labelMaxWidth = if (it.key == selectedKey) leftLabelMax else Dp.Unspecified,
                                ) { if (it.key != selectedKey) haptics.tick(); onSelect(it) }
                            }
                        }
                        CaptureButton(
                            onClick = { haptics.tap(); onCapture() },
                            onLongClick = {
                                haptics.longPress()
                                onCaptureLongPress()
                            },
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(DOCK_ITEM_GAP),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            trailing.forEach {
                                DockItem(
                                    it,
                                    it.key == selectedKey,
                                    labelMaxWidth = if (it.key == selectedKey) rightLabelMax else Dp.Unspecified,
                                ) { if (it.key != selectedKey) haptics.tick(); onSelect(it) }
                            }
                        }
                    },
                    modifier = Modifier.padding(DOCK_SURFACE_PADDING),
                ) { measurables, constraints ->
                    val capture = measurables[1].measure(Constraints())
                    val sideMaxPx = if (constraints.hasBoundedWidth) {
                        ((constraints.maxWidth - capture.width) / 2).coerceAtLeast(0)
                    } else {
                        Int.MAX_VALUE / 4
                    }
                    val left = measurables[0].measure(Constraints(maxWidth = sideMaxPx))
                    val right = measurables[2].measure(Constraints(maxWidth = sideMaxPx))
                    val side = maxOf(left.width, right.width)
                    val width = side * 2 + capture.width
                    val height = maxOf(left.height, right.height, capture.height)
                    layout(width, height) {
                        // Kedua kelompok ditempatkan di tengah slotnya; Tangkap tepat di titik
                        // tengah dok, sehingga tidak ikut bergeser ketika label muncul/hilang.
                        left.place((side - left.width) / 2, (height - left.height) / 2)
                        capture.place(side, (height - capture.height) / 2)
                        right.place(side + capture.width + (side - right.width) / 2, (height - right.height) / 2)
                    }
                }
            }
        }
    }
}

@Composable
private fun DockItem(destination: DockDestination, selected: Boolean, labelMaxWidth: Dp = Dp.Unspecified, onClick: () -> Unit) {
    val container by animateColorAsState(
        if (selected) destination.accent.copy(alpha = 0.16f) else Color.Transparent,
        animationSpec = TaskifyMotion.chromeColor,
        label = "dockItemContainer",
    )
    val content by animateColorAsState(
        if (selected) destination.accent else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = TaskifyMotion.chromeColor,
        label = "dockItemContent",
    )
    Row(
        Modifier
            .clip(RoundedCornerShape(26.dp))
            .background(container)
            .semantics {
                this.selected = selected
                role = Role.Tab
            }
            .combinedClickable(onClick = onClick)
            .height(52.dp)
            .padding(horizontal = DOCK_ITEM_PADDING),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(destination.icon, contentDescription = if (selected) null else destination.label, tint = content)
        AnimatedVisibility(
            visible = selected,
            enter = fadeIn(tween(140)) + expandHorizontally(TaskifyMotion.chromeExpand, expandFrom = Alignment.Start),
            exit = fadeOut(tween(110)) + shrinkHorizontally(TaskifyMotion.chromeShrink, shrinkTowards = Alignment.Start),
        ) {
            Row {
                Spacer(Modifier.width(DOCK_ICON_LABEL_GAP))
                Text(
                    destination.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (labelMaxWidth.isSpecified) Modifier.widthIn(max = labelMaxWidth) else Modifier,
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
            .padding(horizontal = 4.dp)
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
