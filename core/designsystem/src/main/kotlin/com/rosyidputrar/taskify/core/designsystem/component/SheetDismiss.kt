package com.rosyidputrar.taskify.core.designsystem.component

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Tutup `ModalBottomSheet` dengan animasi bawaan M3, lalu jalankan aksi (bila ada).
 *
 * Pola lama menghapus sheet dari komposisi (`onDismiss()` → flag `false`), sehingga window dialog
 * hilang dalam satu frame tanpa slide-down. Helper ini menjalankan [SheetState.hide] lebih dulu dan
 * baru memanggil [onHidden] setelah sheet benar-benar tidak terlihat.
 *
 * [after] dijalankan **sebelum** [onHidden]. Dipakai untuk aksi destruktif (hapus/sembunyikan)
 * supaya konten tidak berubah (banner "di Sampah", tombol hilang) saat sheet masih meluncur turun.
 *
 * Aman dipanggil dari `onDismissRequest` (scrim/swipe) maupun tombol.
 *
 * Bila `hide()` dibatalkan gesture yang membuka sheet lagi (`targetValue` bukan Hidden), percobaan
 * tutup dihentikan dan `dismissing` direset. Bila target sudah Hidden tetapi sheet masih terlihat,
 * `hide()` dicoba sekali lagi; setelah itu komposisi dilepas lewat [onHidden] walaupun animasi
 * belum selesai — lebih baik "snap" daripada window tak terlihat yang menelan semua sentuhan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberAnimatedSheetAction(
    sheetState: SheetState,
    onHidden: () -> Unit,
): (after: (() -> Unit)?) -> Unit {
    val scope = rememberCoroutineScope()
    val currentHidden by rememberUpdatedState(onHidden)
    val pending = remember { arrayOfNulls<() -> Unit>(1) }
    val dismissing = remember { booleanArrayOf(false) }
    return remember(sheetState, scope) {
        { after ->
            if (!dismissing[0]) {
                dismissing[0] = true
                pending[0] = after
                scope.launch {
                    // `targetValue` (bukan `isVisible`) supaya close saat sheet masih naik pun memutar hide.
                    if (sheetState.targetValue != SheetValue.Hidden) {
                        try {
                            sheetState.hide()
                        } catch (e: CancellationException) {
                            // Selama scope masih hidup, hide bisa dibatalkan gesture yang membuka lagi.
                            if (!isActive) return@launch
                        }
                    }
                    // Gesture bisa membatalkan hide; coba sekali lagi, lalu lepas komposisi walau
                    // animasi belum selesai — lebih baik "snap" daripada window tak terlihat yang
                    // menelan semua sentuhan.
                    if (sheetState.targetValue == SheetValue.Hidden && sheetState.isVisible) {
                        try {
                            sheetState.hide()
                        } catch (e: CancellationException) {
                            if (!isActive) return@launch
                        }
                    }
                    if (sheetState.targetValue == SheetValue.Hidden) {
                        pending[0]?.invoke()
                        pending[0] = null
                        currentHidden()
                    } else {
                        // Pengguna membuka lagi sheet: izinkan percobaan tutup berikutnya.
                        dismissing[0] = false
                    }
                }
            }
        }
    }
}

/** Varian tanpa aksi tambahan; lihat [rememberAnimatedSheetAction]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberAnimatedSheetDismiss(
    sheetState: SheetState,
    onHidden: () -> Unit,
): () -> Unit {
    val action = rememberAnimatedSheetAction(sheetState, onHidden)
    return remember(action) { { action(null) } }
}
