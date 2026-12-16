package com.rosyidputrar.taskify.core.ui.markdown

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme

// Nama dipakai pembaca layar; warnanya tetap (tinta pulpen), bukan warna tema.
private val DOODLE_COLORS = listOf(
    0xFF000000L to "Hitam",
    0xFF1565C0L to "Biru",
    0xFFC62828L to "Merah",
    0xFF2E7D32L to "Hijau",
)
private val DOODLE_WIDTHS = listOf(4f, 8f, 14f)

/**
 * Tinta pulpen untuk kanvas tema gelap. Nilai goresan tetap tinta asli (diekspor di atas kertas
 * putih); hanya tampilan yang dicerahkan agar tetap terbaca di permukaan tinta.
 */
private fun doodleInkOnCanvas(ink: Long, dark: Boolean): Long = if (!dark) {
    ink
} else {
    when (ink) {
        0xFF000000L -> 0xFFF2ECE1L
        0xFF1565C0L -> 0xFF8FC3F0L
        0xFFC62828L -> 0xFFF2A69AL
        0xFF2E7D32L -> 0xFF9CCF8AL
        else -> ink
    }
}

/** Gambar goresan ke Bitmap (latar putih, PNG-siap) untuk disimpan sebagai lampiran. */
fun renderDoodleBitmap(strokes: List<DoodleStroke>, width: Int, height: Int): Bitmap {
    val bmp = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    canvas.drawColor(android.graphics.Color.WHITE)
    for (stroke in strokes) {
        if (stroke.points.size < 2) continue
        val path = Path()
        path.moveTo(stroke.points[0].x, stroke.points[0].y)
        for (p in stroke.points.drop(1)) path.lineTo(p.x, p.y)
        val paint = Paint().apply {
            color = stroke.color.toInt()
            strokeWidth = stroke.width
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            isAntiAlias = true
        }
        canvas.drawPath(path, paint)
    }
    return bmp
}

/**
 * Dialog coretan tangan (Fase 5): gambar dengan jari/stylus, pilih warna & ketebalan,
 * undo, hapus, lalu simpan sebagai gambar lampiran. Batal = buang coretan.
 */
@Composable
fun DoodleDialog(
    onSave: (Bitmap) -> Unit,
    onDismiss: () -> Unit,
) {
    val state = remember { DoodleState() }
    var color by remember { mutableStateOf(DOODLE_COLORS[0].first) }
    var width by remember { mutableStateOf(DOODLE_WIDTHS[1]) }
    // Render ulang kanvas saat goresan berubah.
    var version by remember { mutableStateOf(0) }
    var canvasSize by remember { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // `visible = true` literal tidak pernah memutar enter; state harus mulai dari false.
        val visible = remember { MutableTransitionState(false).apply { targetState = true } }
        AnimatedVisibility(
            visibleState = visible,
            enter =
                fadeIn(tween(150, easing = FastOutSlowInEasing)) +
                    scaleIn(tween(150, easing = FastOutSlowInEasing), initialScale = 0.96f),
        ) {
        Surface(Modifier.fillMaxSize().padding(8.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "Batal") }
                    Text("Coretan", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                    IconButton(
                        onClick = {
                            if (!state.isEmpty && canvasSize.width > 0) {
                                onSave(renderDoodleBitmap(state.strokes, canvasSize.width.toInt(), canvasSize.height.toInt()))
                            }
                        },
                        enabled = !state.isEmpty,
                    ) { Icon(Icons.Rounded.Check, contentDescription = "Simpan coretan") }
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DOODLE_COLORS.forEach { (c, name) ->
                        val selected = c == color
                        // Kotak 48dp = target sentuh minimum; lingkaran kecil hanya tampilannya.
                        Box(
                            Modifier.size(48.dp).clip(CircleShape)
                                .selectable(selected = selected, role = Role.RadioButton, onClick = { color = c })
                                .semantics { contentDescription = "Warna $name" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(if (selected) 32.dp else 28.dp).clip(CircleShape)
                                    .background(Color(c))
                                    .border(if (selected) 2.dp else 0.dp, MaterialTheme.colorScheme.primary, CircleShape),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { state.undo(); version++ }) { Icon(Icons.Rounded.Undo, contentDescription = "Urungkan goresan") }
                    IconButton(onClick = { state.clear(); version++ }) { Icon(Icons.Rounded.Clear, contentDescription = "Hapus semua") }
                }
                // Ketebalan: segmented control yang sama seperti sakelar Tulis/Baca di editor.
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    DOODLE_WIDTHS.forEachIndexed { i, w ->
                        SegmentedButton(
                            selected = w == width,
                            onClick = { width = w },
                            shape = SegmentedButtonDefaults.itemShape(i, DOODLE_WIDTHS.size),
                            icon = {},
                            label = { Text("${w.toInt()}") },
                        )
                    }
                }
                // Kanvas: permukaan tema (bukan putih paku) + garis batas, supaya tidak menyilaukan
                // di tema gelap. Ukuran dibaca lewat onSizeChanged agar bitmap seukuran layar.
                Text(
                    "Kanvas",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp).semantics { contentDescription = "Kanvas coretan" },
                )
                val darkCanvas = TaskifyTheme.isDark
                Box(
                    Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest, MaterialTheme.shapes.medium).border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                        .onSizeChanged { canvasSize = it.toSize() }
                        // Kunci warna & ketebalan: pointerInput(Unit) akan menangkap nilai
                        // pertama saja, sehingga ganti warna di tengah sesi tidak berpengaruh.
                        .pointerInput(color, width) {
                            detectDragGestures(
                                onDragStart = { state.begin(color, width) },
                                onDragEnd = { state.end(); version++ },
                                onDragCancel = { state.end(); version++ },
                            ) { change, _ ->
                                state.addPoint(DoodlePoint(change.position.x, change.position.y))
                                version++
                            }
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        // `version` dibaca supaya recomposition terjadi tiap ada titik baru.
                        @Suppress("UNUSED_EXPRESSION")
                        version
                        // Goresan selesai + goresan yang sedang digambar (live, sebelum jari diangkat).
                        val strokes = state.strokes + listOfNotNull(state.currentStroke())
                        for (stroke in strokes) {
                            if (stroke.points.size < 2) continue
                            val path = ComposePath().apply {
                                moveTo(stroke.points[0].x, stroke.points[0].y)
                                for (p in stroke.points.drop(1)) lineTo(p.x, p.y)
                            }
                            drawPath(path, Color(doodleInkOnCanvas(stroke.color, darkCanvas)), style = Stroke(width = stroke.width, cap = StrokeCap.Round))
                        }
                    }
                }
                Text("Coretan disimpan sebagai gambar di catatan.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
        }
        }
    }
}
