package com.rosyidputrar.taskify.core.designsystem.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/**
 * Satu sumber spesifikasi gerak untuk seluruh aplikasi (shell, NavHost, dan layar di modul fitur).
 *
 * - **Geser layar** (push/pop, ganti bulan): tween 300 ms — durasi sama di HP maupun tablet, dan
 *   bisa di-*seek* dengan mulus oleh predictive back.
 * - **Pudar-silang** ("fade through"): layar lama memudar 70 ms, lalu layar baru muncul 140 ms
 *   dengan ramp cepat (0→40% dalam 40 ms). Tetap berurutan supaya dua layar
 *   tidak pernah tampil bertumpuk (dijaga `NavGhostingTest`), tanpa jendela latar kosong.
 * - **Krom** (dok, bilah musik mini): tween lebih pendek dari transisi layar supaya tidak ada
 *   elemen yang masih bergerak setelah layar selesai.
 * - **Gesture** (tarik Spotlight/dok): tetap memakai `spring` di komponen masing-masing; token di
 *   sini hanya untuk koreografi.
 */
object TaskifyMotion {
    const val SCREEN_MS = 300

    /** Geser layar: tween agar durasi konsisten dan predictive back bisa di-seek. */
    val screenOffset: FiniteAnimationSpec<IntOffset> = tween(SCREEN_MS, easing = FastOutSlowInEasing)

    /** Pudar & skala yang menyertai geser. */
    val screenFloat: FiniteAnimationSpec<Float> = tween(220, easing = FastOutSlowInEasing)

    /** Ukuran (Dp) ruang dok/bilah mini. Lebih pendek dari transisi layar. */
    val screenDpSpec: FiniteAnimationSpec<Dp> = tween(200, easing = LinearOutSlowInEasing)

    const val FADE_OUT_MS = 70
    const val FADE_IN_MS = 140

    // Berurutan (bukan tumpang tindih): layar lama hilang dulu, baru yang baru muncul. Aplikasi
    // sengaja tidak menampilkan dua layar bersamaan (dijaga NavGhostingTest). Masuknya dibuat
    // lebih pendek + easing cepat di awal supaya jendela "kosong" setelah layar lama hilang tidak
    // terasa sebagai kedip.
    private val fadeOutSpec: FiniteAnimationSpec<Float> = tween(FADE_OUT_MS, easing = FastOutLinearInEasing)

    // Keyframes (bukan fadeIn+delay): alpha benar-benar 0 selama layar lama memudar, lalu naik
    // cepat sampai 0,4 dalam 40 ms supaya latar tidak sempat terbaca sebagai kedip.
    private val fadeInSpec: FiniteAnimationSpec<Float> =
        keyframes {
            durationMillis = FADE_OUT_MS + FADE_IN_MS
            0f at 0
            0f at FADE_OUT_MS
            0.4f at FADE_OUT_MS + 40
            1f at FADE_OUT_MS + FADE_IN_MS
        }

    /** Masuk "fade through": mulai setelah layar lama hilang, dengan ramp cepat (+ skala bila [initialScale] < 1). */
    fun fadeThroughIn(initialScale: Float = 1f): EnterTransition {
        val fade = fadeIn(fadeInSpec)
        return if (initialScale >= 1f) fade else fade + scaleIn(fadeInSpec, initialScale)
    }

    /** Keluar "fade through": memudar lebih cepat dari masuknya. */
    fun fadeThroughOut(targetScale: Float = 1f): ExitTransition =
        if (targetScale >= 1f) fadeOut(fadeOutSpec) else fadeOut(fadeOutSpec) + scaleOut(fadeOutSpec, targetScale)

    /** Krom bawah (dok, bilah mini) muncul: naik dari bawah. */
    val chromeEnter: EnterTransition =
        slideInVertically(tween(240, easing = LinearOutSlowInEasing)) { it } +
            fadeIn(tween(160, easing = LinearOutSlowInEasing))

    /** Krom bawah hilang: turun ke bawah. */
    val chromeExit: ExitTransition =
        slideOutVertically(tween(200, easing = FastOutLinearInEasing)) { it } +
            fadeOut(tween(120, easing = FastOutLinearInEasing))

    /** Label pil dok melebar/menyusut dengan durasi tetap (bukan spring). */
    val chromeExpand: FiniteAnimationSpec<IntSize> = tween(200, easing = LinearOutSlowInEasing)
    val chromeShrink: FiniteAnimationSpec<IntSize> = tween(160, easing = FastOutLinearInEasing)

    /** Warna pil dok. */
    val chromeColor: FiniteAnimationSpec<Color> = tween(180, easing = LinearOutSlowInEasing)
}
