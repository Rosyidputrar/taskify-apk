package com.rosyidputrar.taskify.focus

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Pemegang notifikasi Mode Fokus di HP Xiaomi: HyperIsland hanya menampilkan notifikasi foreground service.
 * HP lain tidak memakainya (lihat [FocusController]). Hitung mundur & alarm tetap di [FocusController]; layanan ini
 * tidak mengerjakan apa pun.
 */
class FocusService : Service(), KoinComponent {
    private val controller: FocusController by inject()

    override fun onBind(intent: Intent?): IBinder? = null

    private var lastStart = 0
    private val handler = Handler(Looper.getMainLooper())
    /** Lilinnya memendek tiap menit; detiknya dihitung sistem. */
    private val redraw = Runnable { controller.islandNotification()?.let(::enter) }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        instance = this
        lastStart = startId
        val running = controller.islandNotification()
        // Tetap wajib masuk foreground walau sesinya sudah dihentikan sebelum layanan ini sempat menyala.
        val shown = enter(running ?: controller.placeholder())
        if (running == null || !shown) leave()
        // Proses dimatikan sistem → layanan dibangkitkan lagi dan membaca sesi dari penyimpanan.
        return START_STICKY
    }

    private fun enter(notification: Notification): Boolean = try {
        ServiceCompat.startForeground(
            this, FocusController.ID_RUNNING, notification,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        handler.removeCallbacks(redraw)
        if (controller.run.value?.isPaused == false) handler.postDelayed(redraw, REDRAW_MS)
        true
    } catch (e: Exception) {
        Log.w("Taskify", "Notifikasi island ditolak sistem", e)
        false
    }

    private fun leave() {
        handler.removeCallbacks(redraw)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Dilepas sekarang juga: sesi baru yang langsung dimulai harus menyalakan layanannya sendiri, dan
        // permintaan menyala yang datang setelah [lastStart] tidak ikut dihentikan.
        if (instance === this) instance = null
        stopSelf(lastStart)
    }

    override fun onDestroy() {
        handler.removeCallbacks(redraw)
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        private const val REDRAW_MS = 60_000L
        @Volatile private var instance: FocusService? = null

        /** false = sistem menolak (mis. dimulai dari latar): tampilkan sebagai notifikasi biasa. */
        fun show(context: Context, notification: Notification): Boolean =
            instance?.enter(notification) ?: runCatching { ContextCompat.startForegroundService(context, Intent(context, FocusService::class.java)) }.isSuccess

        /** Belum sempat menyala: [onStartCommand] melihat sesinya sudah tidak ada dan berhenti sendiri. */
        fun hide() { instance?.leave() }
    }
}
