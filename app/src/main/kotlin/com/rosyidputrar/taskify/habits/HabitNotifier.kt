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
import com.rosyidputrar.taskify.core.data.CardAction
import com.rosyidputrar.taskify.core.data.CardKind
import com.rosyidputrar.taskify.core.data.NotificationCard
import com.rosyidputrar.taskify.core.data.NotificationCards
import com.rosyidputrar.taskify.core.data.R as CardR
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.device.HabitAlerts
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.reminders.ContextReminderPrefs
import com.rosyidputrar.taskify.core.reminders.NotificationKind
import com.rosyidputrar.taskify.core.reminders.R
import com.rosyidputrar.taskify.feature.habits.habitAmount
import com.rosyidputrar.taskify.widget.ModuleShortcuts

/** Pengingat lembut (senyap) saat batas kebiasaan hampir atau sudah terlewati. */
class HabitNotifier(private val context: Context, private val prefs: ContextReminderPrefs, private val hideContent: () -> Boolean) : HabitAlerts {
    override val watchesNear: Boolean get() = allowed(NotificationKind.LimitNear)

    override fun exceeded(habit: Habit, value: Int): Boolean = allowed(NotificationKind.LimitOver) && show(
        habit, "Batas kebiasaan terlewati", "Hari ini sudah ${habitAmount(habit, value)}, batasnya ${habitAmount(habit, habit.target)}.",
        value, big = habitAmount(habit, value), detail = "Batasnya ${habitAmount(habit, habit.target)} per hari", pill = "Lewat",
    )

    override fun near(habit: Habit, value: Int): Boolean = allowed(NotificationKind.LimitNear) && show(
        habit, "Batas kebiasaan hampir habis",
        if (value >= habit.target) "Jatah ${habitAmount(habit, habit.target)} hari ini sudah habis." else "Tinggal ${habitAmount(habit, habit.target - value)} dari ${habitAmount(habit, habit.target)} hari ini.",
        value, big = if (value >= habit.target) "Habis" else habitAmount(habit, habit.target - value), detail = if (value >= habit.target) "Jatah ${habitAmount(habit, habit.target)} hari ini" else "tersisa dari ${habitAmount(habit, habit.target)} hari ini", pill = "Hampir",
    )

    /** Yang tertahan jam tenang tidak dicatat sebagai sudah tampil, jadi diperiksa lagi sesudahnya. */
    private fun allowed(kind: NotificationKind) =
        prefs.isOn(kind) && NotificationManagerCompat.from(context).areNotificationsEnabled() && prefs.quiet?.let { System.currentTimeMillis() in it } != true

    /** Satu id per kebiasaan: "terlewati" menggantikan "hampir". */
    @SuppressLint("MissingPermission") // dijaga allowed() (mencakup izin Android 13+)
    private fun show(habit: Habit, generic: String, text: String, value: Int, big: String, detail: String, pill: String): Boolean {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Kebiasaan", NotificationManager.IMPORTANCE_LOW).apply { description = "Batas kebiasaan hampir habis atau terlewati (masing-masing sekali per hari)" },
        )
        val hide = hideContent() || com.rosyidputrar.taskify.core.data.HyperIsland.mustHide(context)
        val id = ("habit-" + habit.id).hashCode()
        val card = NotificationCard(
            CardKind.Limit, if (hide) generic else habit.name, if (hide) NotificationCard.HIDDEN else detail, big = big.takeUnless { hide },
            percent = if (hide || habit.target <= 0) null else (value * 100L / habit.target).toInt(), pill = pill, attention = com.rosyidputrar.taskify.core.data.CardAttention.Quiet, actions = listOf(CardAction("Buka Kebiasaan", CardR.drawable.ic_card_open, openModuleIntent(context, TaskifyModule.Habits))))
        NotificationManagerCompat.from(context).notify(
            id,
            NotificationCards.build(context, NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_reminder)
                .setContentTitle(if (hide) generic else habit.name)
                .setContentText(if (hide) null else text)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setContentIntent(openModuleIntent(context, TaskifyModule.Habits)), card),
        )
        return true
    }

    private companion object { const val CHANNEL = "habits" }
}

/** Buka modul dari notifikasi, lewat pintu yang sama dengan shortcut launcher. */
internal fun openModuleIntent(context: Context, module: TaskifyModule): PendingIntent = PendingIntent.getActivity(
    context, module.name.hashCode(),
    Intent(context, MainActivity::class.java).setAction(ModuleShortcuts.ACTION_OPEN_MODULE)
        .setData(Uri.parse("taskify://module/${module.name}"))
        .putExtra(ModuleShortcuts.EXTRA_MODULE, module.name)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)
