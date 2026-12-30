package com.rosyidputrar.taskify.core.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Tombol notifikasi draf transaksi: kerja singkat, lalu layanan memeriksa ulang draf di DB. */
class DraftActionReceiver : BroadcastReceiver(), KoinComponent {
    private val approval: DraftApprovalService by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val draftId = intent.getStringExtra(EXTRA_DRAFT_ID) ?: return
        if (locked(context)) return
        val action = intent.action
        val txId = intent.getStringExtra(EXTRA_TX_ID)
        val debtId = intent.getStringExtra(EXTRA_DEBT_ID)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val result = approval.handleNotificationAction(action, draftId, txId, debtId)
                // Tanpa ini notifikasinya hanya hilang dan pengguna mengira transaksinya sudah dibatalkan.
                if (action == ACTION_UNDO_SAVE && result == DraftActionResult.AlreadyHandled) {
                    withContext(Dispatchers.Main) { Toast.makeText(context, "Tidak diurungkan: transaksinya sudah diubah atau dihapus.", Toast.LENGTH_LONG).show() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Taskify", "Aksi draf notifikasi gagal", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** Tombol di kartu buatan sendiri tidak meminta kunci layar dibuka seperti tombol sistem. Selagi terkunci diabaikan; notifikasinya tetap ada. */
        internal fun locked(context: Context): Boolean = context.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceLocked == true

        const val ACTION_SAVE = "com.rosyidputrar.taskify.draft.SAVE"
        const val ACTION_SETTLE = "com.rosyidputrar.taskify.draft.SETTLE"
        const val ACTION_DISMISS = "com.rosyidputrar.taskify.draft.DISMISS"
        const val ACTION_UNDO_SAVE = "com.rosyidputrar.taskify.draft.UNDO_SAVE"
        const val ACTION_UNDO_SETTLE = "com.rosyidputrar.taskify.draft.UNDO_SETTLE"
        const val ACTION_UNDO_DISMISS = "com.rosyidputrar.taskify.draft.UNDO_DISMISS"
        const val EXTRA_DRAFT_ID = "draft_id"
        const val EXTRA_TX_ID = "tx_id"
        const val EXTRA_DEBT_ID = "debt_id"
    }
}
