package com.rosyidputrar.taskify.session

import com.rosyidputrar.taskify.core.files.AttachmentManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Outbox lampiran (padanan `useAttachmentOutbox` webapp), event-driven.
 *
 * Dulu kelas ini membangunkan proses tiap 2 menit hanya untuk memindai baris `pending`.
 * Sekarang:
 *  - simpan lampiran langsung mengantrekan `UploadWorker` ber-constraint jaringan
 *    ([AttachmentManager.commit]) — tidak perlu disapu ulang;
 *  - sesi dibuka → satu sapuan untuk sisa pekerjaan dari proses sebelumnya;
 *  - jaring pengaman periodik 8 jam dipasang di WorkManager, juga hanya saat ada jaringan.
 *
 * Dengan begitu tidak ada loop 2 menit di proses aplikasi, tetapi lampiran yang tertinggal
 * (mis. proses mati tepat setelah baris dibuat) tetap terunggah.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AttachmentOutbox(
    private val session: SessionCoordinator,
    private val manager: AttachmentManager,
    private val scope: CoroutineScope,
) {
    init {
        scope.launch {
            session.readyUser.collectLatest { user ->
                // Null saat proses mulai (belum login) TIDAK boleh menyentuh WorkManager:
                // AttachmentOutbox dibuat eager oleh Koin sebelum Application sempat
                // menginisialisasi WorkManager. Pembatalan saat keluar akun ditangani
                // AttachmentManager.wipe() di LogoutCleanup.
                if (user == null) return@collectLatest
                manager.scheduleOutbox()
                runCatching { manager.kickOutbox() }
                    .onFailure { android.util.Log.w("Taskify", "Sapuan outbox lampiran gagal", it) }
            }
        }
    }
}
