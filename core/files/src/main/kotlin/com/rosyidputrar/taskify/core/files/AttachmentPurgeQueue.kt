package com.rosyidputrar.taskify.core.files

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Menunda penghapusan permanen lampiran (salinan lokal + objek R2 + baris) sampai jendela
 * "Urungkan" lewat, supaya restore masih menemukan versi yang utuh (G-01).
 *
 * Status per id: SCHEDULED → PURGING → PURGED. [cancel] ditolak (false) untuk id yang sedang
 * atau sudah di-purge, sehingga restore tidak bisa "berhasil palsu" saat purge berjalan (H-02).
 * Transisi status dilindungi lock yang sama dengan [cancel].
 */
class AttachmentPurgeQueue<T>(
    private val scope: CoroutineScope,
    private val windowMs: Long = UNDO_WINDOW_MS,
    private val isStillDeleted: suspend (T) -> Boolean,
    /** true = item benar-benar dihapus permanen (baris masih sampah). */
    private val purge: suspend (T) -> Boolean,
) {
    private enum class Phase { SCHEDULED, PURGING, PURGED }

    private val lock = Any()
    private val jobs = HashMap<String, Job>()
    private val phases = HashMap<String, Phase>()

    fun schedule(id: String, item: T) {
        synchronized(lock) {
            jobs.remove(id)?.cancel()
            phases.remove(id)
            val job = scope.launch(start = CoroutineStart.LAZY) {
                delay(windowMs)
                runPurge(id, item, scheduled = true)
            }
            jobs[id] = job
            phases[id] = Phase.SCHEDULED
            job.start()
        }
    }

    private suspend fun runPurge(id: String, item: T, scheduled: Boolean) {
        val claimed = synchronized(lock) {
            val phase = phases[id]
            if (scheduled) {
                if (phase != Phase.SCHEDULED) {
                    false
                } else {
                    jobs.remove(id)
                    phases[id] = Phase.PURGING
                    true
                }
            } else {
                if (phase == Phase.PURGING || phase == Phase.PURGED) {
                    false
                } else {
                    jobs.remove(id)?.cancel()
                    phases[id] = Phase.PURGING
                    true
                }
            }
        }
        if (!claimed) return
        try {
            val done = isStillDeleted(item) && purge(item)
            synchronized(lock) {
                if (done) {
                    phases[id] = Phase.PURGED
                } else if (phases[id] == Phase.PURGING) {
                    phases.remove(id)
                }
            }
        } catch (e: Throwable) {
            synchronized(lock) {
                if (phases[id] == Phase.PURGING) phases.remove(id)
            }
            throw e
        }
    }

    /** Jalankan purge tanpa menunggu jendela. true = terhapus permanen. */
    suspend fun purgeNow(id: String, item: T): Boolean {
        runPurge(id, item, scheduled = false)
        return synchronized(lock) { phases[id] == Phase.PURGED }
    }

    /** Batalkan purge tertunda. false = sedang/sudah di-purge permanen; jangan dipulihkan. */
    fun cancel(id: String): Boolean = synchronized(lock) {
        when (phases[id]) {
            Phase.PURGING, Phase.PURGED -> false
            Phase.SCHEDULED -> {
                jobs.remove(id)?.cancel()
                phases.remove(id)
                true
            }
            null -> true
        }
    }

    fun clear() {
        synchronized(lock) {
            jobs.values.forEach { it.cancel() }
            jobs.clear()
            phases.clear()
        }
    }

    companion object {
        /** Cukup panjang untuk snackbar Urungkan (SnackbarDuration.Short ≈ 4 dtk) + jeda reaksi. */
        const val UNDO_WINDOW_MS = 10_000L
    }
}
