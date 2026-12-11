package com.rosyidputrar.taskify.feature.vps

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Grafik digambar sendiri (Canvas), bukan library: kebutuhannya area + garis + ambang + crosshair,
 * dan warnanya harus ikut tema/modul. Semua path dibangun di dalam draw — jumlah titik ≤ 240,
 * alokasi per frame tidak masalah.
 *
 * Celah data (`null`) TIDAK diinterpolasi: garis terputus, karena menyambungnya berbohong tentang
 * apa yang terjadi saat agent mati.
 */

/** Sparkline daftar: garis + isian tipis, tanpa grid, tanpa label. */
@Composable
fun VpsSparkline(values: List<Double?>, color: Color, modifier: Modifier = Modifier) {
    // Satu titik (host baru) tetap digambar sebagai garis datar, bukan kosong.
    val series = if (values.size == 1) values + values else values
    val fillTop = color.copy(alpha = 0.20f)
    val fillBottom = color.copy(alpha = 0f)
    Canvas(modifier) {
        val n = series.size
        if (n < 2) return@Canvas
        val peak = series.filterNotNull().maxOrNull()?.takeIf { it > 0 } ?: return@Canvas
        val step = size.width / (n - 1)
        fun x(i: Int) = step * i
        fun y(v: Double) = size.height - (v / peak).coerceIn(0.0, 1.0).toFloat() * (size.height - 2.dp.toPx()) - 1.dp.toPx()

        var start = 0
        while (start < n) {
            if (series[start] == null) {
                start++
                continue
            }
            var end = start
            while (end + 1 < n && series[end + 1] != null) end++
            val line = Path()
            val area = Path()
            for (i in start..end) {
                val v = series[i] ?: continue
                if (i == start) {
                    line.moveTo(x(i), y(v))
                    area.moveTo(x(i), size.height)
                    area.lineTo(x(i), y(v))
                } else {
                    line.lineTo(x(i), y(v))
                    area.lineTo(x(i), y(v))
                }
            }
            area.lineTo(x(end), size.height)
            area.close()
            drawPath(area, Brush.verticalGradient(listOf(fillTop, fillBottom)))
            drawPath(
                line,
                color,
                style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            series[end]?.let { drawCircle(color, radius = 2.dp.toPx(), center = Offset(x(end), y(it))) }
            start = end + 1
        }
    }
}

/**
 * Indeks titik pada posisi x. Dibulatkan ke titik terdekat lalu di-clamp, karena jari jarang
 * mendarat tepat di tengah dan posisi di luar kanvas (seret melewati tepi) harus tetap sah.
 */
internal fun scrubIndexAt(x: Float, width: Float, count: Int): Int? {
    if (count <= 0 || width <= 0f) return null
    if (count == 1) return 0
    val step = width / (count - 1)
    return (x / step).roundToInt().coerceIn(0, count - 1)
}

/**
 * Pembungkus grafik yang bisa "disapu": geser horizontal untuk menyorot titik, lepas untuk
 * kembali ke nilai terakhir; ketuk untuk menyorot tanpa menahan (ketuk lagi untuk melepas).
 *
 * Vertikal tidak dikonsumsi, jadi gulir LazyColumn di sekitar grafik tetap normal.
 */
@Composable
fun VpsScrubArea(
    count: Int,
    scrubAt: Int?,
    onScrub: (Int?) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val current = rememberUpdatedState(onScrub)
    val active = scrubAt != null
    Box(
        modifier
            // Geser dua jari tidak diperlukan; TalkBack tidak bisa menggeser, jadi sorotan
            // juga bisa dipindah lewat aksi khusus (satu titik per aksi).
            .semantics {
                customActions = listOf(
                    // Tanpa sorotan, kedua aksi mulai dari titik terakhir (yang sedang tampil),
                    // bukan melompat ke titik tertua yang tidak diminta.
                    androidx.compose.ui.semantics.CustomAccessibilityAction("Titik sebelumnya") {
                        if (count > 0) current.value((scrubAt ?: count - 1).minus(1).coerceIn(0, count - 1))
                        true
                    },
                    androidx.compose.ui.semantics.CustomAccessibilityAction("Titik berikutnya") {
                        if (count > 0) current.value((scrubAt ?: count - 1).plus(1).coerceIn(0, count - 1))
                        true
                    },
                    androidx.compose.ui.semantics.CustomAccessibilityAction("Kembali ke nilai terakhir") {
                        current.value(null)
                        true
                    },
                )
            }
            .pointerInput(count, active) {
                detectTapGestures { pos ->
                    // Ketukan kedua melepas sorotan, supaya angka hero kembali ke nilai terakhir.
                    current.value(
                        if (active) null else scrubIndexAt(pos.x, size.width.toFloat(), count),
                    )
                }
            }
            .pointerInput(count) {
                detectHorizontalDragGestures(
                    onDragStart = { pos ->
                        current.value(scrubIndexAt(pos.x, size.width.toFloat(), count))
                    },
                    onHorizontalDrag = { change, _ ->
                        current.value(scrubIndexAt(change.position.x, size.width.toFloat(), count))
                    },
                    onDragEnd = { current.value(null) },
                    onDragCancel = { current.value(null) },
                )
            },
    ) { content() }
}

/**
 * Grafik area dengan grid, garis ambang, dan crosshair.
 *
 * @param values        deret utama (area + garis).
 * @param maxValue      batas atas sumbu (100 untuk persen; auto ×1,2 untuk jaringan).
 * @param secondary     deret kedua, digambar garis saja lebih redup (tx pada grafik jaringan).
 * @param threshold     garis putus-putus ambang peringatan.
 * @param scrubAt       indeks yang disorot crosshair (pratinjau nilai pada titik itu).
 */
@Composable
fun VpsAreaChart(
    values: List<Double?>,
    maxValue: Double,
    color: Color,
    modifier: Modifier = Modifier,
    secondary: List<Double?>? = null,
    threshold: Double? = null,
    scrubAt: Int? = null,
) {
    val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val marker = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
    val thresholdColor = MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
    val secondaryColor = color.copy(alpha = 0.45f)
    Canvas(modifier) {
        if (maxValue <= 0.0) return@Canvas
        // Satu ember saja (host baru, atau rentang panjang dengan data beberapa menit):
        // gambar sebagai garis datar selebar kanvas, bukan kanvas kosong.
        if (values.size == 1) {
            val single = values + values
            val second = secondary?.let { it + it }
            drawAreaChart(single, maxValue, color, second, threshold, null, grid, marker, thresholdColor, secondaryColor)
            return@Canvas
        }
        drawAreaChart(values, maxValue, color, secondary, threshold, scrubAt, grid, marker, thresholdColor, secondaryColor)
    }
}

private fun DrawScope.drawAreaChart(
    values: List<Double?>,
    maxValue: Double,
    color: Color,
    secondary: List<Double?>?,
    threshold: Double?,
    scrubAt: Int?,
    grid: Color,
    marker: Color,
    thresholdColor: Color,
    secondaryColor: Color,
) {
    val n = values.size
    if (n < 2) return
    val w = size.width
    val h = size.height
    val step = w / (n - 1)
    val inset = 2.dp.toPx()
    fun px(i: Int) = step * i
    fun py(v: Double) = h - inset - (v / maxValue).coerceIn(0.0, 1.0).toFloat() * (h - 2 * inset)

    // Grid: tiga garis horizontal (0 / tengah / atas).
    for (i in 0..2) {
        val y = h * i / 2f
        drawLine(grid, Offset(0f, y), Offset(w, y), 1.dp.toPx())
    }

    fun drawSeries(series: List<Double?>, asArea: Boolean, lineColor: Color, width: Float) {
        var start = 0
        while (start < n) {
            if (series[start] == null) {
                start++
                continue
            }
            var end = start
            while (end + 1 < n && series[end + 1] != null) end++
            if (end > start) {
                val line = Path()
                val area = Path()
                for (i in start..end) {
                    val v = series[i] ?: continue
                    if (i == start) {
                        line.moveTo(px(i), py(v))
                        area.moveTo(px(i), h)
                        area.lineTo(px(i), py(v))
                    } else {
                        line.lineTo(px(i), py(v))
                        area.lineTo(px(i), py(v))
                    }
                }
                if (asArea) {
                    area.lineTo(px(end), h)
                    area.close()
                    drawPath(
                        area,
                        Brush.verticalGradient(
                            listOf(lineColor.copy(alpha = 0.22f), lineColor.copy(alpha = 0f)),
                            startY = 0f,
                            endY = h,
                        ),
                    )
                }
                drawPath(line, lineColor, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            } else {
                series[start]?.let { drawCircle(lineColor, radius = width, center = Offset(px(start), py(it))) }
            }
            start = end + 1
        }
    }

    drawSeries(values, asArea = true, lineColor = color, width = 1.6.dp.toPx())
    secondary?.let { drawSeries(it, asArea = false, lineColor = secondaryColor, width = 1.2.dp.toPx()) }

    threshold?.let {
        val y = py(it)
        drawLine(
            thresholdColor,
            Offset(0f, y),
            Offset(w, y),
            1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
        )
    }

    if (scrubAt != null && scrubAt in 0 until n) {
        val x = px(scrubAt)
        // Garis vertikal tetap digambar walau titik itu kosong (celah agent mati): pengguna
        // perlu tahu di mana jarinya, dan ketiadaan angka justru informasinya.
        drawLine(marker, Offset(x, 0f), Offset(x, h), 1.dp.toPx())
        values[scrubAt]?.let { v ->
            val y = py(v)
            drawCircle(color.copy(alpha = 0.18f), radius = 8.dp.toPx(), center = Offset(x, y))
            drawCircle(color, radius = 3.dp.toPx(), center = Offset(x, y))
        }
    }
}

/** Batas atas sumbu untuk deret byte/detik: puncak ×1,2, minimal 1 KB/dtk agar garis tidak menyentuh atap. */
internal fun networkMax(vararg series: List<Double?>): Double =
    max(1024.0, series.flatMap { s -> s.filterNotNull() }.maxOrNull()?.times(1.2) ?: 1024.0)
