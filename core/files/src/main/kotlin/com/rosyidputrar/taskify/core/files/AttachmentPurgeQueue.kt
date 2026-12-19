package com.rosyidputrar.taskify.core.files

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Menunda penghapusan permanen lampiran (salinan lokal + objek R2) sampai jendela "Urungkan"
 * lewat, supaya restore masih menemukan versi yang utuh (G-01).
 *
 * - [schedule] menjadwalkan purge setelah [windowMs].
 * - [cancel] membatalkan purge tertunda (restore); false = sudah terlanjur di-purge permanen.
 * - Purge hanya berjalan bila [isStillDeleted] masih true saat waktu habis (tahan terhadap
 *   restore yang datang bersamaan).
 */
class AttachmentPurgeQueue<T>(
    private val scope: CoroutineScope,
    private val windowMs: Long = UNDO_WINDOW_MS,
    private val isStillDeleted: suspend (T) -> Boolean,
    private val purge: suspend (T) -> Unit,
) {
    private val jobs = ConcurrentHashMap<String, Job>()
    private val purged = ConcurrentHashMap.newKeySet<String>()

    fun schedule(id: String, item: T) {
        jobs.remove(id)?.cancel()
        purged.remove(id)
        jobs[id] = scope.launch {
            delay(windowMs)
            purge(id, item)
        }
    }

    private suspend fun purge(id: String, item: T) {
        jobs.remove(id)
        if (!isStillDeleted(item)) return
        purge(item)
        purged += id
    }

    /** Jalankan purge tanpa menunggu jendela (dipakai tes / kebutuhan langsung). */
    suspend fun purgeNow(id: String, item: T) = purge(id, item)

    /** Batalkan purge tertunda. false = lampiran sudah terhapus permanen; jangan dipulihkan. */
    fun cancel(id: String): Boolean {
        if (id in purged) return false
        jobs.remove(id)?.cancel()
        return true
    }

    fun clear() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        purged.clear()
    }

    companion object {
        /** Cukup panjang untuk snackbar Urungkan (SnackbarDuration.Short ≈ 4 dtk) + jeda reaksi. */
        const val UNDO_WINDOW_MS = 10_000L
    }
}
