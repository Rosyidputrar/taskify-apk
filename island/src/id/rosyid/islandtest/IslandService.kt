package id.rosyid.islandtest

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock

class IslandService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var mediaSession: MediaSession? = null
    private var radioPlaying = false
    private var radioPrepared = false

    private var timerRunning = false
    private var timerEndElapsed = 0L
    private var timerTotalMillis = 0L
    private var timerRemainMillis = 0L

    private val timerTick = object : Runnable {
        override fun run() {
            if (!timerRunning) return
            val remain = timerEndElapsed - SystemClock.elapsedRealtime()
            if (remain <= 0) {
                timerRunning = false
                notifyTimerDone()
                maybeStop()
                return
            }
            timerRemainMillis = remain
            handler.postDelayed(this, 500)
        }
    }

    private var agentRunning = false
    private var agentPaused = false
    private var agentStepIndex = 0
    private var agentTaskTitle = "AI Agent"

    private val agentTick = object : Runnable {
        override fun run() {
            if (!agentRunning || agentPaused) return
            agentStepIndex++
            if (agentStepIndex >= AGENT_STEPS.size) {
                agentRunning = false
                notifyAgentDone()
                maybeStop()
                return
            }
            foreground(NOTIF_AGENT, agentNotification())
            handler.postDelayed(this, AGENT_STEP_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels()
        mediaSession = MediaSession(this, "IslandTestRadio").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = playRadio()
                override fun onPause() = pauseRadio()
                override fun onStop() = stopRadio()
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TIMER_START -> startTimer(intent.getLongExtra(EXTRA_MINUTES, 1) * 60_000L)
            ACTION_TIMER_PAUSE -> pauseTimer()
            ACTION_TIMER_RESUME -> resumeTimer()
            ACTION_TIMER_CANCEL -> cancelTimer()
            ACTION_RADIO_PLAY -> playRadio()
            ACTION_RADIO_PAUSE -> pauseRadio()
            ACTION_RADIO_STOP -> stopRadio()
            ACTION_AGENT_START -> startAgent(
                intent.getStringExtra(EXTRA_TASK) ?: "Mengerjakan tugas untukmu",
            )
            ACTION_AGENT_PAUSE -> pauseAgent()
            ACTION_AGENT_RESUME -> resumeAgent()
            ACTION_AGENT_CANCEL -> cancelAgent()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(timerTick)
        player?.release()
        mediaSession?.release()
        super.onDestroy()
    }

    // ---------- Timer ----------

    private fun startTimer(totalMillis: Long) {
        timerTotalMillis = totalMillis
        timerRemainMillis = totalMillis
        timerEndElapsed = SystemClock.elapsedRealtime() + totalMillis
        timerRunning = true
        handler.removeCallbacks(timerTick)
        handler.post(timerTick)
        foreground(NOTIF_TIMER, timerNotification())
    }

    private fun pauseTimer() {
        if (!timerRunning) return
        timerRemainMillis = (timerEndElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0)
        timerRunning = false
        handler.removeCallbacks(timerTick)
        foreground(NOTIF_TIMER, timerNotification())
    }

    private fun resumeTimer() {
        if (timerRunning || timerRemainMillis <= 0) return
        timerEndElapsed = SystemClock.elapsedRealtime() + timerRemainMillis
        timerRunning = true
        handler.post(timerTick)
        foreground(NOTIF_TIMER, timerNotification())
    }

    private fun cancelTimer() {
        timerRunning = false
        timerRemainMillis = 0
        handler.removeCallbacks(timerTick)
        notificationManager().cancel(NOTIF_TIMER)
        maybeStop()
    }

    private fun timerNotification(): Notification {
        val endWall = System.currentTimeMillis() + timerRemainMillis
        val toggleAction = if (timerRunning) {
            Focus.action(this, R.drawable.ic_pause, "Jeda", "action_pause_timer",
                servicePendingIntent(ACTION_TIMER_PAUSE, 11))
        } else {
            Focus.action(this, R.drawable.ic_play, "Lanjut", "action_restart_timer",
                servicePendingIntent(ACTION_TIMER_RESUME, 12))
        }
        val cancelAction = Focus.action(this, R.drawable.ic_close, "Batal", "action_close",
            servicePendingIntent(ACTION_TIMER_CANCEL, 13))

        val builder = Notification.Builder(this, CHANNEL_TIMER)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle("Timer")
            .setContentText(if (timerRunning) "Timer berjalan" else "Timer dijeda")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(activityPendingIntent())
            .addAction(toggleAction)
            .addAction(cancelAction)
        if (timerRunning) {
            builder.setWhen(endWall)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setShowWhen(true)
        }
        val notification = builder.build()
        return Focus.attach(
            this, notification,
            Focus.timerParam(timerRunning, endWall, timerTotalMillis, timerRemainMillis),
            toggleAction, cancelAction,
            mapOf(
                "miui.focus.pic_timer" to R.drawable.ic_timer,
                "miui.focus.pic_ticker" to R.drawable.ic_timer,
            ),
        )
    }

    private fun notifyTimerDone() {
        val notification = Notification.Builder(this, CHANNEL_TIMER)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle("Timer selesai")
            .setContentText("Waktu habis")
            .setAutoCancel(true)
            .setContentIntent(activityPendingIntent())
            .build()
        notificationManager().notify(NOTIF_TIMER, notification)
    }

    // ---------- Radio ----------

    private fun playRadio() {
        if (player == null) {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                setWakeMode(applicationContext, android.os.PowerManager.PARTIAL_WAKE_LOCK)
                setDataSource(RADIO_URL)
                setOnPreparedListener {
                    radioPrepared = true
                    it.start()
                    radioPlaying = true
                    updateRadioState()
                    foreground(NOTIF_RADIO, radioNotification())
                }
                setOnErrorListener { _, _, _ ->
                    radioPlaying = false
                    updateRadioState()
                    foreground(NOTIF_RADIO, radioNotification(error = true))
                    true
                }
                prepareAsync()
            }
        } else if (radioPrepared) {
            player?.start()
            radioPlaying = true
        }
        updateRadioState()
        foreground(NOTIF_RADIO, radioNotification())
    }

    private fun pauseRadio() {
        if (radioPlaying) player?.pause()
        radioPlaying = false
        updateRadioState()
        foreground(NOTIF_RADIO, radioNotification())
    }

    private fun stopRadio() {
        player?.release()
        player = null
        radioPrepared = false
        radioPlaying = false
        updateRadioState()
        notificationManager().cancel(NOTIF_RADIO)
        maybeStop()
    }

    private fun updateRadioState() {
        mediaSession?.apply {
            setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, RADIO_NAME)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, RADIO_SUBTITLE)
                    .build(),
            )
            setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                            PlaybackState.ACTION_STOP or PlaybackState.ACTION_PLAY_PAUSE,
                    )
                    .setState(
                        if (radioPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                        PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f,
                    )
                    .build(),
            )
        }
    }

    private fun radioNotification(error: Boolean = false): Notification {
        val toggleAction = if (radioPlaying) {
            Focus.action(this, R.drawable.ic_pause, "Jeda", "action_pause",
                servicePendingIntent(ACTION_RADIO_PAUSE, 21))
        } else {
            Focus.action(this, R.drawable.ic_play, "Putar", "action_play",
                servicePendingIntent(ACTION_RADIO_PLAY, 22))
        }
        val stopAction = Focus.action(this, R.drawable.ic_close, "Berhenti", "action_close",
            servicePendingIntent(ACTION_RADIO_STOP, 23))

        val subtitle = when {
            error -> "Gagal memutar stream"
            radioPlaying -> RADIO_SUBTITLE
            player != null && !radioPrepared -> "Menghubungkan…"
            else -> "Dijeda"
        }
        val style = Notification.MediaStyle()
            .setShowActionsInCompactView(0, 1)
        mediaSession?.sessionToken?.let { style.setMediaSession(it) }

        val notification = Notification.Builder(this, CHANNEL_RADIO)
            .setSmallIcon(R.drawable.ic_radio)
            .setContentTitle(RADIO_NAME)
            .setContentText(subtitle)
            .setOngoing(radioPlaying)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setContentIntent(activityPendingIntent())
            .setStyle(style)
            .addAction(toggleAction)
            .addAction(stopAction)
            .build()
        return Focus.attach(
            this, notification,
            Focus.radioParam(RADIO_NAME, subtitle, radioPlaying),
            toggleAction, stopAction,
            mapOf("miui.focus.pic_cover" to R.drawable.ic_radio),
        )
    }

    // ---------- AI Agent ----------

    private fun startAgent(taskTitle: String) {
        agentTaskTitle = taskTitle
        agentStepIndex = 0
        agentRunning = true
        agentPaused = false
        handler.removeCallbacks(agentTick)
        foreground(NOTIF_AGENT, agentNotification())
        handler.postDelayed(agentTick, AGENT_STEP_MS)
    }

    private fun pauseAgent() {
        if (!agentRunning) return
        agentPaused = true
        handler.removeCallbacks(agentTick)
        foreground(NOTIF_AGENT, agentNotification())
    }

    private fun resumeAgent() {
        if (!agentRunning) return
        agentPaused = false
        foreground(NOTIF_AGENT, agentNotification())
        handler.postDelayed(agentTick, AGENT_STEP_MS)
    }

    private fun cancelAgent() {
        agentRunning = false
        agentPaused = false
        handler.removeCallbacks(agentTick)
        notificationManager().cancel(NOTIF_AGENT)
        maybeStop()
    }

    private fun agentProgress(): Int =
        ((agentStepIndex + 1) * 100 / AGENT_STEPS.size).coerceIn(0, 100)

    private fun agentNotification(): Notification {
        val stepText = AGENT_STEPS[agentStepIndex.coerceIn(0, AGENT_STEPS.lastIndex)]
        val toggleAction = if (agentPaused) {
            Focus.action(this, R.drawable.ic_play, "Lanjut", "action_restart",
                servicePendingIntent(ACTION_AGENT_RESUME, 32))
        } else {
            Focus.action(this, R.drawable.ic_pause, "Jeda", "action_pause",
                servicePendingIntent(ACTION_AGENT_PAUSE, 31))
        }
        val cancelAction = Focus.action(this, R.drawable.ic_close, "Batal", "action_close",
            servicePendingIntent(ACTION_AGENT_CANCEL, 33))

        val notification = Notification.Builder(this, CHANNEL_AGENT)
            .setSmallIcon(R.drawable.ic_agent)
            .setContentTitle(agentTaskTitle)
            .setContentText(stepText)
            .setSubText("AI Agent • ${agentProgress()}%")
            .setProgress(100, agentProgress(), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(activityPendingIntent())
            .addAction(toggleAction)
            .addAction(cancelAction)
            .build()
        return Focus.attach(
            this, notification,
            Focus.agentParam(agentTaskTitle, stepText, agentProgress(), !agentPaused),
            toggleAction, cancelAction,
            mapOf("miui.focus.pic_agent" to R.drawable.ic_agent),
        )
    }

    private fun notifyAgentDone() {
        val notification = Notification.Builder(this, CHANNEL_AGENT)
            .setSmallIcon(R.drawable.ic_agent)
            .setContentTitle("Selesai")
            .setContentText("$agentTaskTitle — beres, hasilnya siap kamu lihat.")
            .setAutoCancel(true)
            .setContentIntent(activityPendingIntent())
            .build()
        notificationManager().notify(NOTIF_AGENT, notification)
    }

    // ---------- Helpers ----------

    private fun foreground(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = if (id == NOTIF_RADIO) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            startForeground(id, notification, type)
        } else {
            startForeground(id, notification)
        }
    }

    private fun maybeStop() {
        if (!timerRunning && timerRemainMillis <= 0 && player == null && !agentRunning) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun notificationManager(): NotificationManager =
        getSystemService(NotificationManager::class.java)

    private fun createChannels() {
        val nm = notificationManager()
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_TIMER, "Timer", NotificationManager.IMPORTANCE_LOW),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RADIO, "Radio", NotificationManager.IMPORTANCE_LOW),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_AGENT, "AI Agent", NotificationManager.IMPORTANCE_LOW),
        )
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, IslandService::class.java).setAction(action)
        return PendingIntent.getService(
            this, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun activityPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ACTION_TIMER_START = "id.rosyid.islandtest.TIMER_START"
        const val ACTION_TIMER_PAUSE = "id.rosyid.islandtest.TIMER_PAUSE"
        const val ACTION_TIMER_RESUME = "id.rosyid.islandtest.TIMER_RESUME"
        const val ACTION_TIMER_CANCEL = "id.rosyid.islandtest.TIMER_CANCEL"
        const val ACTION_RADIO_PLAY = "id.rosyid.islandtest.RADIO_PLAY"
        const val ACTION_RADIO_PAUSE = "id.rosyid.islandtest.RADIO_PAUSE"
        const val ACTION_RADIO_STOP = "id.rosyid.islandtest.RADIO_STOP"
        const val ACTION_AGENT_START = "id.rosyid.islandtest.AGENT_START"
        const val ACTION_AGENT_PAUSE = "id.rosyid.islandtest.AGENT_PAUSE"
        const val ACTION_AGENT_RESUME = "id.rosyid.islandtest.AGENT_RESUME"
        const val ACTION_AGENT_CANCEL = "id.rosyid.islandtest.AGENT_CANCEL"
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_TASK = "task"

        private const val CHANNEL_TIMER = "island_timer"
        private const val CHANNEL_RADIO = "island_radio"
        private const val CHANNEL_AGENT = "island_agent"
        private const val NOTIF_TIMER = 1001
        private const val NOTIF_RADIO = 1002
        private const val NOTIF_AGENT = 1003
        private const val AGENT_STEP_MS = 3000L

        private const val RADIO_NAME = "Groove Salad"
        private const val RADIO_SUBTITLE = "SomaFM • Ambient radio"
        private const val RADIO_URL = "https://ice1.somafm.com/groovesalad-128-mp3"

        private val AGENT_STEPS = listOf(
            "Membaca permintaanmu…",
            "Menyusun rencana kerja…",
            "Mencari dan membaca sumber…",
            "Menganalisis temuan…",
            "Menulis kode dan dokumen…",
            "Menjalankan pengujian…",
            "Memeriksa hasil akhir…",
            "Menyiapkan ringkasan untukmu…",
        )
    }
}
