package com.rosyidputrar.taskify.core.reminders

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Sinyal lintas lapisan: pengingat dibuat dari jalur yang tidak punya akses ke Activity
 * (quick add, Tangkap, rencana tagihan). Shell mendengarkan [requests] lalu menampilkan
 * permintaan izin notifikasi — tanpa ini pengingat "aktif" tetapi tidak pernah berbunyi.
 */
object ReminderPermissionRequests {
    private val _requests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val requests: SharedFlow<Unit> = _requests.asSharedFlow()

    fun request() {
        _requests.tryEmit(Unit)
    }
}

/** Cek izin notifikasi sebelum menjanjikan bahwa pengingat akan berbunyi. */
class ReminderGate(private val notifier: ReminderNotifier) {
    /**
     * true = notifikasi bisa tampil. false = permintaan izin sudah dikirim ke shell, jadi
     * pemanggil harus memakai pesan yang jujur ("izinkan notifikasi agar berbunyi").
     */
    fun ensure(): Boolean {
        if (notifier.canPost()) return true
        ReminderPermissionRequests.request()
        return false
    }
}
