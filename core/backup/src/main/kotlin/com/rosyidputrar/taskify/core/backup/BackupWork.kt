package com.rosyidputrar.taskify.core.backup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/** Memberi tahu bahwa backup otomatis macet dan butuh tindakan (notifikasinya di modul app). */
interface BackupAlerts {
    fun needsAttention(problem: BackupProblem)
    fun clear()
}

/** Jadwal backup otomatis (WorkManager: tetap jalan walau Taskify tidak dibuka). */
class BackupScheduler(private val context: Context, private val store: BackupStore) {
    /** Dipanggil saat aplikasi mulai, sesi dibuka, dan setiap pengaturan backup berubah. */
    fun schedule() {
        val wm = WorkManager.getInstance(context)
        val s = store.state.value
        if (!s.enabled || s.account == null) {
            wm.cancelUniqueWork(WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<BackupWorker>(s.frequency.days, TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (s.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            // Baru diatur: backup pertama dijalankan langsung dari layar, jadi jadwal tidak menyainginya.
            .setInitialDelay(30, TimeUnit.MINUTES)
            .build()
        // UPDATE mempertahankan waktu jalan berikutnya: membuka aplikasi tiap hari tidak menunda backup.
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }

    companion object {
        const val WORK = "drive-backup"
    }
}

class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val engine: BackupEngine by inject()
    private val alerts: BackupAlerts by inject()

    override suspend fun doWork(): Result {
        val before = engine.state.value
        if (!before.enabled) return Result.success()
        return try {
            engine.backup()
            alerts.clear()
            Result.success()
        } catch (e: BackupException) {
            // Sekali per masalah: status lama yang sama berarti pengguna sudah diberi tahu.
            if (e.problem.needsUser && before.problem != e.problem) alerts.needsAttention(e.problem)
            if (e.problem.retry && runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        }
    }

    private companion object { const val MAX_RETRIES = 4 }
}
