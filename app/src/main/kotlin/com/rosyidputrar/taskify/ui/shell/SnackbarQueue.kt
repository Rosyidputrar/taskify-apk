package com.rosyidputrar.taskify.ui.shell

import androidx.compose.material3.SnackbarDuration
import com.rosyidputrar.taskify.core.designsystem.component.UiMessage
import kotlinx.coroutines.channels.Channel

/**
 * Antrean pesan snackbar supaya "Urungkan" tidak ditimpa pesan berikutnya.
 *
 * Sebelumnya setiap pesan baru langsung `dismiss()` pesan yang tampil, jadi undo yang belum
 * sempat dipakai hilang. Kapasitas tak terbatas karena pesan aksi tidak boleh dibuang hanya
 * karena ada banyak pesan info.
 */
internal class SnackbarQueue<T> {
    private val channel = Channel<T>(Channel.UNLIMITED)

    fun offer(message: T) {
        channel.trySend(message)
    }

    suspend fun receive(): T = channel.receive()
}

/** Aksi (biasanya "Urungkan") tampil lebih lama daripada info biasa. */
internal fun snackbarDurationFor(message: UiMessage): SnackbarDuration =
    if (message.action != null) SnackbarDuration.Long else SnackbarDuration.Short
