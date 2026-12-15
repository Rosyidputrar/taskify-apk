package com.rosyidputrar.taskify.core.designsystem.component

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.launch

/**
 * Tutup `ModalBottomSheet` dengan animasi bawaan M3.
 *
 * Pola lama menghapus sheet dari komposisi (`onDismiss()` → flag `false`), sehingga window dialog
 * hilang dalam satu frame tanpa slide-down. Helper ini menjalankan [SheetState.hide] lebih dulu dan
 * baru memanggil [onHidden] setelah sheet benar-benar tidak terlihat.
 *
 * Aman dipanggil dari `onDismissRequest` (scrim/swipe) — `hide()` tidak dijalankan dua kali bila
 * sheet sudah tersembunyi.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberAnimatedSheetDismiss(
    sheetState: SheetState,
    onHidden: () -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(onHidden)
    return remember(sheetState, scope) {
        {
            scope.launch {
                if (sheetState.isVisible) runCatching { sheetState.hide() }
                if (!sheetState.isVisible) current()
            }
        }
    }
}
