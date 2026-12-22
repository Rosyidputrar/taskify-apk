package com.rosyidputrar.taskify.habits

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.rosyidputrar.taskify.MainActivity
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.device.HabitAlerts
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.reminders.R
import com.rosyidputrar.taskify.feature.habits.habitAmount
import com.rosyidputrar.taskify.widget.ModuleShortcuts

/** Pengingat lembut (senyap) saat batas kebiasaan terlewati. */
class HabitNotifier(private val context: Context, private val hideContent: () -> Boolean) : HabitAlerts {
    @SuppressLint("MissingPermission") // dijaga areNotificationsEnabled (mencakup izin Android 13+)
    override fun exceeded(habit: Habit, value: Int): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Kebiasaan", NotificationManager.IMPORTANCE_LOW).apply { description = "Batas kebiasaan hari ini terlewati (paling banyak sekali per kebiasaan per hari)" },
        )
        val hide = hideContent()
        val open = Intent(context, MainActivity::class.java).setAction(ModuleShortcuts.ACTION_OPEN_MODULE)
            .setData(Uri.parse("taskify://module/${TaskifyModule.Habits.name}"))
            .putExtra(ModuleShortcuts.EXTRA_MODULE, TaskifyModule.Habits.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val id = ("habit-" + habit.id).hashCode()
        manager.notify(
            id,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_reminder)
                .setContentTitle(if (hide) "Batas kebiasaan terlewati" else habit.name)
                .setContentText(if (hide) null else "Hari ini sudah ${habitAmount(habit, value)}, batasnya ${habitAmount(habit, habit.target)}.")
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                .build(),
        )
        return true
    }

    private companion object { const val CHANNEL = "habits" }
}
