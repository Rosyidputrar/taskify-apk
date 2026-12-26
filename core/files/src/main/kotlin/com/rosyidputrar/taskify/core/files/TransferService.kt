package com.rosyidputrar.taskify.core.files

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.rosyidputrar.taskify.core.data.CardAction
import com.rosyidputrar.taskify.core.data.CardKind
import com.rosyidputrar.taskify.core.data.HyperIsland
import com.rosyidputrar.taskify.core.data.NotificationCard
import com.rosyidputrar.taskify.core.data.NotificationCards
import com.rosyidputrar.taskify.core.data.R as CardR
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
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
        val initial = summarizeTransfers(uploader.jobs.value, uploader.downloads.value) ?: TransferSummary("Menyiapkan transfer…", "", null, 1, uploading = true)
        ServiceCompat.startForeground(this, NOTIFICATION_ID, build(initial),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        if (!started) {
            started = true
            val finishedBefore = uploader.jobs.value.filter { it.phase == UploadPhase.Done }.map { it.key }.toSet()
            scope.launch {
                combine(uploader.jobs, uploader.downloads) { u, d -> summarizeTransfers(u, d) }
                    .distinctUntilChanged()
                    // Yang terbaru saja, paling sering tiap [UPDATE_MS]: Android membuang pembaruan yang terlalu rapat.
                    .conflate()
                    .collect { summary ->
                        if (summary == null) {
                            showDone(uploader.jobs.value.filter { it.phase == UploadPhase.Done && it.key !in finishedBefore }.map { it.name })
                            ServiceCompat.stopForeground(this@TransferService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        } else {
                            runCatching { NotificationManagerCompat.from(this@TransferService).notify(NOTIFICATION_ID, build(summary)) }
                            delay(UPDATE_MS)
                        }
                    }
            }
        }
        // Proses mati → transfer di memori ikut hilang; jangan dibangkitkan ulang tanpa isinya.
        return START_NOT_STICKY
    }

    private fun build(s: TransferSummary): Notification = when {
        HyperIsland.ready(this) -> buildIsland(s)
        // Android 16+ memakai Live Update, yang tidak boleh punya tampilan sendiri.
        Build.VERSION.SDK_INT >= 36 -> standard(s).build()
        else -> NotificationCards.build(this, standard(s), card(s))
    }

    private fun card(s: TransferSummary): NotificationCard {
        val percent = s.progress?.let { (it * 100).toInt() }
        val hide = HyperIsland.mustHide(this)
        return NotificationCard(
            if (s.uploading) CardKind.Upload else CardKind.Download, if (hide) "Transfer berkas" else s.title, if (percent != null && s.count == 1) "Tetap berjalan walau Taskify ditutup" else s.text,
            big = percent?.let { "$it%" }, percent = percent ?: 0, actions = listOf(CardAction("Batalkan", CardR.drawable.ic_card_close, cancel())),
            pill = percent?.let { "$it%" } ?: "Berkas", ongoing = true,
        )
    }

    /** Pemberitahuan setelah semua unggahan beres. Tidak perlu bila Taskify sedang dibuka: layarnya sudah menunjukkannya. */
    private fun showDone(names: List<String>) {
        val nm = NotificationManagerCompat.from(this)
        val state = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        if (names.isEmpty() || !nm.areNotificationsEnabled() || state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return
        val open = openApp() ?: return
        val title = if (names.size == 1 && !HyperIsland.mustHide(this)) names[0] else "${names.size} berkas"
        val builder = NotificationCompat.Builder(this, ensureChannel(this)).setSmallIcon(R.drawable.ic_transfer).setContentTitle("Unggahan selesai").setContentText(title).setAutoCancel(true).setContentIntent(open)
        val card = NotificationCard(CardKind.FileDone, title, "Sudah tersimpan di Berkas.", big = "Terunggah", pill = "Selesai", attention = com.rosyidputrar.taskify.core.data.CardAttention.Quiet, actions = listOf(CardAction("Buka Berkas", CardR.drawable.ic_card_open, open)))
        @Suppress("MissingPermission") // areNotificationsEnabled mencakup izin Android 13+
        runCatching { nm.notify(DONE_ID, NotificationCards.build(this, builder, card)) }
    }

    private fun openApp() = packageManager.getLaunchIntentForPackage(packageName)
        ?.setAction("com.rosyidputrar.taskify.action.OPEN_MODULE")?.setData(Uri.parse("taskify://module/Files"))?.putExtra("module", "Files")?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }
    private fun cancel() = PendingIntent.getService(this, 1, Intent(this, TransferService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Notifikasinya sengaja polos, lihat [HyperIsland]. */
    private fun buildIsland(s: TransferSummary): Notification {
        val c = card(s)
        val notification = Notification.Builder(this, ensureChannel(this))
            .setSmallIcon(R.drawable.ic_transfer)
            .setContentTitle(c.title)
            .setContentText(s.text)
            .setProgress(100, c.percent ?: 0, s.progress == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openApp())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_transfer_cancel), "Batalkan", cancel()).build())
            .build()
        return NotificationCards.attach(this, notification, c)
    }

    private fun standard(s: TransferSummary) = NotificationCompat.Builder(this, ensureChannel(this))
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

    /** Aplikasi digeser dari Terkini: transfer tetap jalan (itulah gunanya layanan ini). */
    override fun onTaskRemoved(rootIntent: Intent?) = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 4107
        const val CHANNEL_ID = "transfers"
        const val DONE_ID = 4108
        private const val UPDATE_MS = 700L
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
