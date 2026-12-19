package com.rosyidputrar.taskify.core.designsystem.theme

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/**
 * true bila pengguna mematikan animasi sistem (Opsi aksesibilitas "Hapus animasi" / skala durasi
 * animator 0). Animasi berdurasi Compose sudah otomatis selesai seketika, tetapi gerak berulang
 * (shimmer, titik mengetik, logo hidup) dan gerak dekoratif harus berhenti sendiri — baca nilai ini
 * lewat [TaskifyTheme.reduceMotion].
 */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** Membaca skala durasi animator dan ikut berubah saat setelan diganti (tanpa memulai ulang). */
@Composable
internal fun rememberSystemReduceMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    fun read(): Boolean = runCatching {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
    var reduce by remember(resolver) { mutableStateOf(read()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduce = read()
            }
        }
        val registered = runCatching {
            resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        }.isSuccess
        onDispose { if (registered) resolver.unregisterContentObserver(observer) }
    }
    return reduce
}
