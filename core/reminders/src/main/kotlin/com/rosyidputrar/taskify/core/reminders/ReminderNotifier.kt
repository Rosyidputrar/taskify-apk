package com.rosyidputrar.taskify.core.reminders

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.rosyidputrar.taskify.core.data.CardAction
import com.rosyidputrar.taskify.core.data.CardKind
import com.rosyidputrar.taskify.core.data.CardTimer
import com.rosyidputrar.taskify.core.data.HyperIsland
import com.rosyidputrar.taskify.core.data.NotificationCard
import com.rosyidputrar.taskify.core.data.NotificationCards
import com.rosyidputrar.taskify.core.data.R as CardR
import com.rosyidputrar.taskify.core.domain.tasks.Task
import com.rosyidputrar.taskify.core.domain.time.Dates

/** Menampilkan notifikasi pengingat tugas dengan aksi "Selesai" dan "Tunda 10 mnt". */
class ReminderNotifier(private val context: Context, private val prefs: ReminderPrefs) {

    fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL_ID, "Pengingat tugas", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Berbunyi saat waktu pengingat tugas tiba"
        }
        manager.createNotificationChannel(channel)
    }

    /** Izin runtime (13+), saklar notifikasi aplikasi, DAN kanal pengingat tidak dimatikan. */
    fun canPost(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        val channel = context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CHANNEL_ID)
        return channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    // False positive lint: izin POST_NOTIFICATIONS SUDAH dicek di canPost()
    // (baris pertama metode ini) — lint tidak mengenali guard itu karena
    // notify() berada di dalam runCatching. Sama seperti DraftAlerts.
    @SuppressLint("MissingPermission")
    fun show(task: Task, now: Long = System.currentTimeMillis()) {
        if (!canPost()) return
        ensureChannel()
        val hide = prefs.hideContent || HyperIsland.mustHide(context)
        val today = Dates.today()
        val due = task.dueDate?.let { d ->
            val t = Dates.shortTime(task.dueTime)
            Dates.relativeDayLabel(d, today) + if (t.isNotEmpty()) ", $t" else ""
        }
        val deadline = countdownTo(task, now)
        val done = action(task.id, ReminderActionReceiver.ACTION_DONE)
        val later = action(task.id, ReminderActionReceiver.ACTION_SNOOZE)
        // Live Update Android 16 menolak tampilan sendiri; di HP itu hitung mundurnya tetap gaya sistem.
        val promoted = deadline != null && Build.VERSION.SDK_INT >= 36 && !HyperIsland.ready(context)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(if (hide) "Ada pengingat tugas" else task.title)
            .setContentText(if (hide) null else due?.let { "Jatuh tempo $it" })
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            // Notifikasi yang masih tampil diperbarui tanpa bunyi/heads-up kedua.
            .setOnlyAlertOnce(true)
            .setContentIntent(openTask(task.id))
            .addAction(0, "Selesai", done)
            .addAction(0, "Tunda 10 mnt", later)
            .apply {
                if (deadline == null) return@apply
                // Lewat tenggat hitungannya menjadi minus dan notifikasinya tetap ada: pengingat tidak boleh hilang sendiri.
                setUsesChronometer(true).setChronometerCountDown(true).setWhen(deadline).setShowWhen(true)
                // Live Update mensyaratkan "berjalan"; di bawah Android 16 itu hanya membuatnya sulit digeser.
                if (promoted) setOngoing(true).setRequestPromotedOngoing(true)
            }
        val card = NotificationCard(
            CardKind.Task, if (hide) "Ada pengingat tugas" else task.title, if (hide) NotificationCard.HIDDEN else due?.let { "Jatuh tempo $it" } ?: "Waktunya mengerjakan",
            timer = deadline?.let { CardTimer(it, it - now, paused = false) },
            actions = listOf(CardAction("Selesai", CardR.drawable.ic_card_check, done), CardAction("Tunda 10 mnt", CardR.drawable.ic_card_later, later)), pill = "Pengingat",
        )
        val notification = if (promoted) builder.build() else NotificationCards.build(context, builder, card, now)
        runCatching { NotificationManagerCompat.from(context).notify(notificationId(task.id), notification) }
    }

    fun cancel(taskId: String) = NotificationManagerCompat.from(context).cancel(notificationId(taskId))

    private fun openTask(taskId: String): PendingIntent {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.setAction(ACTION_OPEN_TASK)
            ?.setData(Uri.parse("taskify://task/$taskId"))
            ?.putExtra(EXTRA_TASK_ID, taskId)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            ?: Intent()
        return PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun action(taskId: String, action: String): PendingIntent {
        val intent = Intent(context, ReminderActionReceiver::class.java)
            .setAction(action)
            .setData(Uri.parse("taskify://reminder-action/$action/$taskId"))
            .putExtra(ReminderReceiver.EXTRA_TASK_ID, taskId)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun notificationId(taskId: String) = taskId.hashCode()

    companion object {
        const val CHANNEL_ID = "task_reminders"
        private const val MIN_COUNTDOWN_MS = 60_000L
        private const val MAX_COUNTDOWN_MS = 12 * 3_600_000L

        /** Tenggat (epoch ms) yang layak dihitung mundur: ada jamnya dan kurang dari 12 jam lagi. */
        fun countdownTo(task: Task, now: Long): Long? {
            val date = task.dueDate ?: return null
            val time = task.dueTime ?: return null
            val at = runCatching { Dates.localDateTimeToMillis(date, time) }.getOrNull() ?: return null
            return at.takeIf { it - now in MIN_COUNTDOWN_MS..MAX_COUNTDOWN_MS }
        }

        const val ACTION_OPEN_TASK = "com.rosyidputrar.taskify.action.OPEN_TASK"
        const val EXTRA_TASK_ID = "task_id"
    }
}
