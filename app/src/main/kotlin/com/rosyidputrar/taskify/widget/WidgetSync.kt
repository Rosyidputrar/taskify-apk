package com.rosyidputrar.taskify.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.rosyidputrar.taskify.core.data.DevicePrefs
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.di.APP_SCOPE_QUALIFIER
import com.rosyidputrar.taskify.session.SessionCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.context.GlobalContext
import java.util.concurrent.TimeUnit

/**
 * Data widget selagi Taskify tertutup. Sinkron memang menyala setiap proses hidup, tetapi Android bisa menghentikan
 * proses itu sebelum selesai atau saat sedang offline; pekerjaan ini menjaganya sampai data benar-benar bertukar.
 */
object WidgetSync {
    private const val PERIODIC = "widget-sync"
    private const val ONCE = "widget-sync-now"
    private const val EVERY_MINUTES = 30L
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    /** Widget tanpa data dari server. */
    private val offlineOnly = setOf(WidgetKind.Capture, WidgetKind.Focus)

    fun schedule(context: Context) {
        val wm = WorkManager.getInstance(context)
        if (WidgetKind.entries.any { it !in offlineOnly && it.installed(context) }) {
            wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<WidgetSyncWorker>(EVERY_MINUTES, TimeUnit.MINUTES).setConstraints(online).build())
        } else wm.cancelUniqueWork(PERIODIC)
    }

    /** Kirim perubahan dari widget; menunggu internet bila sedang offline. */
    fun now(context: Context) {
        val work = OneTimeWorkRequestBuilder<WidgetSyncWorker>().setConstraints(online).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        // Ketukan berikutnya bisa datang setelah pekerjaan yang sedang jalan memeriksa antrean, jadi disambung.
        WorkManager.getInstance(context).enqueueUniqueWork(ONCE, ExistingWorkPolicy.APPEND_OR_REPLACE, work)
    }
}

class WidgetSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val koin = GlobalContext.getOrNull() ?: return Result.success()
        if (koin.get<DevicePrefs>().dbOwner == null) return Result.success()
        val coordinator = koin.getOrNull<SessionCoordinator>() ?: return Result.success()
        val done = withTimeoutOrNull(LIMIT_MS) { coordinator.syncNow() } != null
        WidgetKind.refreshAll(applicationContext)
        return if (done || runAttemptCount >= MAX_RETRIES) Result.success() else Result.retry()
    }

    private companion object { const val LIMIT_MS = 60_000L; const val MAX_RETRIES = 2 }
}

/** Ganti hari: tanggal, "Terlambat", dan runtutan harus benar begitu HP dinyalakan pagi hari. */
class WidgetDayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        WidgetUpdater.recheck()
        val scope = GlobalContext.getOrNull()?.getOrNull<CoroutineScope>(APP_SCOPE_QUALIFIER) ?: return
        val pending = goAsync()
        scope.launch { try { withTimeoutOrNull(8_000) { WidgetKind.refreshAll(context.applicationContext) } } finally { pending.finish() } }
    }

    companion object {
        /** Tanpa membangunkan HP: bila layarnya mati, dijalankan saat HP bangun. */
        fun schedule(context: Context, now: Long = System.currentTimeMillis()) {
            val intent = PendingIntent.getBroadcast(context, 0, Intent(context, WidgetDayReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            if (WidgetKind.entries.none { it.installed(context) }) alarms.cancel(intent) else alarms.set(AlarmManager.RTC, Dates.nextMidnight(now) + 1_000, intent)
        }
    }
}
