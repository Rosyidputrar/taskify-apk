package com.rosyidputrar.taskify.feature.vps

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

/**
 * Menahan proses selama sesi terminal terbuka, supaya koneksi SSH tidak diputus saat layar
 * mati atau aplikasi ditinggalkan. Sesi sendiri hidup di `TerminalViewModel`; service ini
 * hanya (a) menaikkan prioritas proses dan (b) memberi jalan keluar yang terlihat.
 */
class TerminalService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            TerminalSessions.disconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        val host = intent?.getStringExtra(EXTRA_HOST).orEmpty()
        createChannel()
        val open = PendingIntent.getActivity(
            this,
            0,
            packageManager.getLaunchIntentForPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("Sesi terminal aktif")
            .setContentText(host.ifBlank { "Terhubung ke VPS" })
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, "Putuskan", PendingIntent.getService(
                this, 1, Intent(this, TerminalService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE,
            ))
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID, notification)
        }
        return START_NOT_STICKY
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Sesi terminal", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Terlihat selama terminal SSH terbuka"
                    setShowBadge(false)
                },
            )
        }
    }

    companion object {
        private const val CHANNEL = "terminal_session"
        private const val ID = 4711
        private const val ACTION_STOP = "com.rosyidputrar.taskify.vps.STOP_TERMINAL"
        private const val EXTRA_HOST = "host"

        fun start(context: Context, host: String) {
            val intent = Intent(context, TerminalService::class.java).putExtra(EXTRA_HOST, host)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, TerminalService::class.java))
        }
    }
}

/** Titik sambung untuk aksi "Putuskan" di notifikasi tanpa Binder. */
object TerminalSessions {
    @Volatile private var disconnectAction: (() -> Unit)? = null

    fun register(action: () -> Unit) { disconnectAction = action }
    fun clear() { disconnectAction = null }
    fun disconnect() { disconnectAction?.invoke() }
}
