package com.rosyidputrar.taskify.core.designsystem.component

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/** Pesan singkat di bawah layar, opsional dengan aksi (biasanya "Urungkan"). */
data class UiMessage(
    val text: String,
    val actionLabel: String? = null,
    val action: (suspend () -> Unit)? = null,
)

/**
 * Saluran pesan snackbar aplikasi. ViewModel mengirim; shell yang menampilkan.
 * Buffer penuh tidak lagi membuang pesan tertua diam-diam: [show]/[action]/[undoable]
 * mengembalikan false agar pemanggil tahu pesannya tidak terkirim.
 */
class Messenger {
    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 16)
    val messages: SharedFlow<UiMessage> = _messages

    /** true = pesan masuk buffer; false = buffer penuh dan pesan ini tidak terkirim. */
    fun show(text: String): Boolean = _messages.tryEmit(UiMessage(text))

    /** Pesan dengan tombol aksi bebas (mis. "Lihat"). */
    fun action(text: String, label: String, action: suspend () -> Unit): Boolean =
        _messages.tryEmit(UiMessage(text, label, action))

    fun undoable(text: String, undo: suspend () -> Unit): Boolean =
        _messages.tryEmit(UiMessage(text, "Urungkan", undo))
}
