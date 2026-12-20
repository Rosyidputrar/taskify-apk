package com.rosyidputrar.taskify.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * true selama layar yang sedang disusun masih beranimasi MASUK. Disediakan oleh NavHost aplikasi
 * (akar setiap layar); di luar NavHost (pratinjau, tes, sheet) selalu false.
 */
val LocalScreenEntering = staticCompositionLocalOf<() -> Boolean> { { false } }

/**
 * false selama layar beranimasi masuk, lalu true untuk seterusnya. Dipakai untuk menunda bagian
 * yang MAHAL disusun (peta panas, grafik, daftar sel interaktif) sampai geser/pudar selesai, supaya
 * biaya komposisi pertamanya tidak jatuh di frame animasi. Tampilkan pengganti berukuran sama
 * selama false, agar tata letak tidak bergeser saat isi asli muncul.
 */
@Composable
fun rememberEnterSettled(): Boolean {
    val entering = LocalScreenEntering.current
    var settled by remember { mutableStateOf(!entering()) }
    if (!settled) {
        LaunchedEffect(Unit) {
            snapshotFlow { entering() }.first { !it }
            settled = true
        }
    }
    return settled
}

/** Jeda sebelum indikator memuat tampil: data lokal biasanya tiba lebih cepat dari ini. */
const val LOADING_APPEAR_DELAY_MS = 150L

/**
 * Tampil (memudar masuk) hanya bila elemen ini MASIH ada setelah [delayMs]. Untuk skeleton &
 * indikator memuat: data lokal yang tiba dalam hitungan milidetik tidak lagi memicu kedip
 * "skeleton → isi" di tengah animasi masuk. Ruangnya tetap dipesan (alpha 0), jadi tata letak
 * tidak bergeser saat skeleton akhirnya tampil.
 */
fun Modifier.appearAfter(delayMs: Long = LOADING_APPEAR_DELAY_MS): Modifier = composed {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs)
        alpha.animateTo(1f, TaskifyMotion.micro())
    }
    graphicsLayer { this.alpha = alpha.value }
}

/**
 * true setelah [delayMs] — untuk menunda kerja yang hanya berguna bila memang terlihat (mis.
 * shimmer di skeleton yang mungkin tidak pernah tampil).
 */
@Composable
fun rememberAfterDelay(delayMs: Long = LOADING_APPEAR_DELAY_MS): Boolean {
    var passed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(delayMs)
        passed = true
    }
    return passed
}
