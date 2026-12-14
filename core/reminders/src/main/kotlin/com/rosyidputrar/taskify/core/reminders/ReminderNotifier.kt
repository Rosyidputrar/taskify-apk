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
    fun show(task: Task) {
        if (!canPost()) return
        ensureChannel()
        val hide = prefs.hideContent
        val today = Dates.today()
        val due = task.dueDate?.let { d ->
            val t = Dates.shortTime(task.dueTime)
            Dates.relativeDayLabel(d, today) + if (t.isNotEmpty()) ", $t" else ""
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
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
            .addAction(0, "Selesai", action(task.id, ReminderActionReceiver.ACTION_DONE))
            .addAction(0, "Tunda 10 mnt", action(task.id, ReminderActionReceiver.ACTION_SNOOZE))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notificationId(task.id), notification) }
    }

    fun cancel(taskId: String) = NotificationManagerCompat.from(context).cancel(notificationId(taskId))

    /**
     * Konfirmasi "Selesai · Urungkan" setelah tugas dicentang dari widget (tanpa snackbar).
     * Hanya untuk tugas non-berulang: mengurungkan tugas berulang butuh menghapus kejadian
     * berikutnya + memulihkan rrule, yang bukan operasi `toggle` biasa.
     */
    @SuppressLint("MissingPermission")
    fun showCompleted(task: Task) {
        if (!canPost()) return
        ensureChannel()
        val hide = prefs.hideContent
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(if (hide) "Selesai · Urungkan" else "Selesai: ${task.title}")
            .setContentText("Tugas dipindahkan ke Selesai.")
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openTask(task.id))
            .addAction(0, "Urungkan", action(task.id, ReminderActionReceiver.ACTION_UNDO_DONE))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(completedNotificationId(task.id), notification) }
    }

    fun cancelCompleted(taskId: String) = NotificationManagerCompat.from(context).cancel(completedNotificationId(taskId))

    /**
     * Tugas berulang tidak diselesaikan langsung dari widget: kejadian berikutnya sudah dibuat
     * dan tidak bisa dibatalkan lewat `toggle` biasa. Arahkan pengguna ke aplikasi agar aksi
     * "Selesai" tetap punya Urungkan yang benar.
     */
    @SuppressLint("MissingPermission")
    fun showRecurringHint(task: Task) {
        if (!canPost()) return
        ensureChannel()
        val hide = prefs.hideContent
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(if (hide) "Tugas berulang" else "Tugas berulang: ${task.title}")
            .setContentText("Buka Taskify untuk menyelesaikan seri ini (bisa diurungkan).")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(openTask(task.id))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(completedNotificationId(task.id), notification) }
    }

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

    private fun completedNotificationId(taskId: String) = ("done:$taskId").hashCode()

    companion object {
        const val CHANNEL_ID = "task_reminders"
        const val ACTION_OPEN_TASK = "com.rosyidputrar.taskify.action.OPEN_TASK"
        const val EXTRA_TASK_ID = "task_id"
    }
}
