package com.rosyidputrar.taskify.digest

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.domain.reminders.Digest
import com.rosyidputrar.taskify.core.reminders.R
import com.rosyidputrar.taskify.core.reminders.ReminderPrefs
import com.rosyidputrar.taskify.habits.openModuleIntent

/** Menampilkan ringkasan pagi, kebiasaan malam, dan ringkasan mingguan. Isi tersembunyi = jumlahnya saja. */
class DigestNotifier(private val context: Context, private val prefs: ReminderPrefs) {
    /** @param ticks kebiasaan manual yang bisa dicentang langsung, beserta harinya. */
    @SuppressLint("MissingPermission") // dijaga areNotificationsEnabled (mencakup izin Android 13+)
    fun show(kind: DigestKind, digest: Digest, ticks: List<Pair<Habit, String>> = emptyList()) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Ringkasan", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Ringkasan pagi, kebiasaan malam, dan ringkasan mingguan" },
        )
        val hide = prefs.hideContent
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(digest.title)
            .setContentText(digest.summary)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true) // diperbarui setelah dicentang: tidak berbunyi lagi
            .setContentIntent(openModuleIntent(context, kind.module))
        if (!hide) {
            builder.setStyle(NotificationCompat.BigTextStyle().setSummaryText(digest.summary).bigText(digest.lines.joinToString("\n")))
            ticks.take(MAX_ACTIONS).forEach { (habit, day) -> builder.addAction(0, "\u2713 ${habit.name}", tick(habit.id, day)) }
        }
        manager.notify(kind.notificationId, builder.build())
    }

    fun cancel(kind: DigestKind) = NotificationManagerCompat.from(context).cancel(kind.notificationId)

    private fun tick(habitId: String, day: String): PendingIntent = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, HabitTickReceiver::class.java).setData(Uri.parse("taskify://habit-tick/$day/$habitId"))
            .putExtra(HabitTickReceiver.EXTRA_HABIT, habitId).putExtra(HabitTickReceiver.EXTRA_DAY, day),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val CHANNEL = "digests"
        private const val MAX_ACTIONS = 3
    }
}
