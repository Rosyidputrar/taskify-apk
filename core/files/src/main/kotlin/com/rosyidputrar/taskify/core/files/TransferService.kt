package com.rosyidputrar.taskify.core.files

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.rosyidputrar.taskify.core.data.HyperIsland
import com.rosyidputrar.taskify.core.data.IslandAction
import com.rosyidputrar.taskify.core.data.IslandContent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Layanan foreground (tipe dataSync) selama unggahan/unduhan Berkas berjalan. Transfernya sendiri
 * tetap di [TempFileUploader]; layanan ini menjaga proses tetap hidup & tidak dibekukan saat
 * Taskify ditinggal, menampilkan progres, dan berhenti sendiri begitu tidak ada transfer aktif.
 */
class TransferService : Service(), KoinComponent {
    private val uploader: TempFileUploader by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            uploader.cancelAll()
            return START_NOT_STICKY
        }
        // Wajib masuk foreground segera setelah startForegroundService (batas 5 detik).
        val initial = summarizeTransfers(uploader.jobs.value, uploader.downloads.value) ?: TransferSummary("Menyiapkan transfer…", "", null, 1)
        ServiceCompat.startForeground(this, NOTIFICATION_ID, build(initial),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        if (!started) {
            started = true
            scope.launch {
                combine(uploader.jobs, uploader.downloads) { u, d -> summarizeTransfers(u, d) }
                    .distinctUntilChanged()
                    .collect { summary ->
                        if (summary == null) {
                            ServiceCompat.stopForeground(this@TransferService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        } else {
                            runCatching { NotificationManagerCompat.from(this@TransferService).notify(NOTIFICATION_ID, build(summary)) }
                        }
                    }
            }
        }
        // Proses mati → transfer di memori ikut hilang; jangan dibangkitkan ulang tanpa isinya.
        return START_NOT_STICKY
    }

    private val island by lazy { HyperIsland.supported(this) }

    private fun build(s: TransferSummary): Notification = if (island) buildIsland(s) else buildStandard(s)

    private fun openApp() = packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }
    private fun cancel() = PendingIntent.getService(this, 1, Intent(this, TransferService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** HP Xiaomi: persen berjalan di HyperIsland. Notifikasinya sengaja polos, lihat [HyperIsland]. */
    private fun buildIsland(s: TransferSummary): Notification {
        val percent = s.progress?.let { (it * 100).toInt() }
        val builder = Notification.Builder(this, ensureChannel(this))
            .setSmallIcon(R.drawable.ic_transfer)
            .setContentTitle(s.title)
            .setContentText(s.text)
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openApp())
        return HyperIsland.build(
            this, builder, R.drawable.ic_transfer, IslandContent.Progress(s.title, s.text, publicTitle = "Berkas", color = ISLAND_COLOR, percent = percent),
            listOf(IslandAction(R.drawable.ic_transfer_cancel, "Batalkan", "action_close", cancel())), System.currentTimeMillis(),
        )
    }

    private fun buildStandard(s: TransferSummary): Notification = NotificationCompat.Builder(this, ensureChannel(this))
        .setSmallIcon(android.R.drawable.stat_sys_upload)
        .setContentTitle(s.title)
        .setContentText(s.text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setRequestPromotedOngoing(true) // Live Update Android 16+: persen di kapsul status bar
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .apply { if (s.progress == null) setProgress(0, 0, true) else setProgress(1000, (s.progress * 1000).toInt(), false).setShortCriticalText("${(s.progress * 100).toInt()}%") }
        .apply { openApp()?.let(::setContentIntent) }
        .addAction(0, "Batalkan", cancel())
        .build()

    /** Aplikasi digeser dari Terkini: transfer tetap jalan (itulah gunanya layanan ini). */
    override fun onTaskRemoved(rootIntent: Intent?) = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 4107
        const val CHANNEL_ID = "transfers"
        private const val ISLAND_COLOR = "#3482FF"
        const val ACTION_CANCEL = "com.rosyidputrar.taskify.files.CANCEL_TRANSFERS"

        fun ensureChannel(context: Context): String {
            if (Build.VERSION.SDK_INT >= 26) {
                val nm = context.getSystemService(NotificationManager::class.java)
                if (nm?.getNotificationChannel(CHANNEL_ID) == null) {
                    nm?.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Unggah & unduh Berkas", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Progres transfer berkas yang berjalan di latar"
                        setShowBadge(false)
                    })
                }
            }
            return CHANNEL_ID
        }
    }
}
