package com.rosyidputrar.taskify.core.device

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.rosyidputrar.taskify.core.store.UserIdProvider
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/** Tiap jam: periksa pencatat notifikasi, salin data pemakaian, nilai kebiasaan & buang riwayat notifikasi yang lewat masa simpan. */
class DeviceSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val collector: UsageCollector by inject()
    private val users: UserIdProvider by inject()
    private val watchdog: ListenerWatchdog by inject()
    private val habits: HabitRecorder by inject()
    private val scheduler: DeviceScheduler by inject()

    override suspend fun doWork(): Result {
        if (users.currentUserId() == null) return Result.success()
        watchdog.check()
        return runCatching { collector.sync(); habits.sync(); habits.alert()?.let(scheduler::checkIn) }.fold({ Result.success() }, { Result.retry() })
    }
}

class DeviceScheduler(private val context: Context) {
    fun schedule() {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork(
            WORK_PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DeviceSyncWorker>(1, TimeUnit.HOURS, 15, TimeUnit.MINUTES).build(),
        )
    }

    /** Segarkan sekarang (mis. saat layar Kesehatan Digital dibuka). */
    fun syncNow() {
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<DeviceSyncWorker>().build())
    }

    /** Jatah sebuah batas bisa hampir habis sebelum pemeriksaan tiap jam berikutnya. */
    fun checkIn(minutes: Int) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_LIMIT, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<DeviceSyncWorker>().setInitialDelay(minutes.toLong(), TimeUnit.MINUTES).build(),
        )
    }

    fun cancel() {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(WORK_PERIODIC)
        wm.cancelUniqueWork(WORK_NOW)
        wm.cancelUniqueWork(WORK_LIMIT)
    }

    companion object {
        const val WORK_PERIODIC = "device-sync"
        const val WORK_NOW = "device-sync-now"
        const val WORK_LIMIT = "device-limit-check"
    }
}
