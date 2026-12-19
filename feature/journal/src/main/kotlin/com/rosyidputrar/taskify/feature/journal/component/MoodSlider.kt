package com.rosyidputrar.taskify.feature.journal.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyMotion
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.component.MoodIcons
import com.rosyidputrar.taskify.core.designsystem.component.moodColor
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import com.rosyidputrar.taskify.core.domain.journal.MOOD_LABELS

/**
 * Penggeser mood 1–5: lima ikon di atas rel; "manik" berwarna mood meluncur ke ikon terpilih.
 * Ketuk ikon untuk memilih (ketuk lagi = hapus), atau seret sepanjang rel. Bagi pembaca layar,
 * setiap ikon adalah tombol radio dengan label mood.
 */
@Composable
fun MoodSlider(value: Int?, onChange: (Int?) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var drag by remember { mutableStateOf<Int?>(null) }
    val shown = drag ?: value
    val colors = MaterialTheme.colorScheme
    val tint by animateColorAsState(moodColor(shown), TaskifyMotion.micro(), label = "moodTint")
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("PERASAANMU", style = TaskifyTextStyles.indexLabel, color = colors.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(shown?.let { MOOD_LABELS[it - 1] } ?: "Belum dipilih", style = MaterialTheme.typography.labelLarge, color = if (shown != null) tint else colors.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(colors.surfaceContainerHigh, RoundedCornerShape(28.dp))
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    val slot = { x: Float -> (x / (size.width / 5f)).toInt().coerceIn(0, 4) + 1 }
                    detectHorizontalDragGestures(
                        onDragStart = { drag = slot(it.x) },
                        onDragEnd = { drag?.let(onChange); drag = null },
                        onDragCancel = { drag = null },
                        onHorizontalDrag = { change, _ -> drag = slot(change.position.x) },
                    )
                },
        ) {
            val slotWidth = maxWidth / 5
            val density = LocalDensity.current
            // Manik: posisi terakhir dipertahankan saat mood dihapus (supaya bisa memudar di
            // tempat), dan saat muncul pertama kali LANGSUNG di ikon terpilih — dulu meluncur dari
            // ujung kiri karena posisi awalnya 0 dp.
            fun beadTarget(mood: Int): Float = with(density) { (slotWidth * (mood - 1) + (slotWidth - 48.dp) / 2).toPx() }
            // Posisi awal = ikon mood yang sudah terisi (mis. membuka entri lama), BUKAN 0 dp —
            // kalau tidak, manik meluncur dari ujung kiri setiap kali editor dibuka.
            val beadX = remember { Animatable(shown?.let(::beadTarget) ?: 0f) }
            val beadAlpha = remember { Animatable(if (shown != null) 1f else 0f) }
            var placedWidth by remember { mutableStateOf(slotWidth) }
            LaunchedEffect(shown, slotWidth) {
                val mood = shown
                if (mood == null) {
                    beadAlpha.animateTo(0f, TaskifyMotion.micro())
                    return@LaunchedEffect
                }
                val target = beadTarget(mood)
                // Lebar berubah (putar layar, jendela) → pindah langsung, bukan meluncur.
                val resized = placedWidth != slotWidth
                placedWidth = slotWidth
                if (beadAlpha.value == 0f || resized) {
                    beadX.snapTo(target)
                    beadAlpha.animateTo(1f, TaskifyMotion.micro())
                } else {
                    launch { beadAlpha.animateTo(1f, TaskifyMotion.micro()) }
                    beadX.animateTo(target, spring(dampingRatio = 0.7f, stiffness = 500f))
                }
            }
            // Posisi & alpha dibaca di fase layout/gambar: tidak merekomposisi tiap frame.
            Box(
                Modifier
                    .offset { IntOffset(beadX.value.roundToInt(), 0) }
                    .testTag("mood-bead")
                    .graphicsLayer { alpha = beadAlpha.value }
                    .padding(vertical = 4.dp)
                    .size(48.dp)
                    .background(tint, CircleShape),
            )
            Row(Modifier.fillMaxSize().selectableGroup()) {
                MoodIcons.forEachIndexed { index, icon ->
                    val mood = index + 1
                    val selected = shown == mood
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = { onChange(if (value == mood) null else mood) })
                            .semantics { contentDescription = MOOD_LABELS[index] },
                        contentAlignment = Alignment.Center,
                    ) {
                        // Berubah putih bersamaan dengan manik yang tiba (bukan seketika): ikon putih
                        // di atas rel abu-abu sebelum manik sampai nyaris tak terlihat.
                        val iconTint by animateColorAsState(if (selected) colors.surface else colors.onSurfaceVariant, TaskifyMotion.micro(), label = "moodIcon")
                        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(28.dp))
                    }
                }
            }
        }
    }
}

/** Untuk kalkulasi di luar komposisi (dipakai grafik). */
@Composable
internal fun moodPalette() = (1..5).map { moodColor(it) }

