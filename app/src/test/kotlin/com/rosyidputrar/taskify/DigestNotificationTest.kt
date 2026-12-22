package com.rosyidputrar.taskify

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.github.takahirom.roborazzi.captureRoboImage
import com.rosyidputrar.taskify.core.data.DevicePrefs
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.domain.habits.HabitGoal
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.reminders.Digest
import com.rosyidputrar.taskify.core.reminders.ContextReminderPrefs
import com.rosyidputrar.taskify.core.reminders.NotificationKind
import com.rosyidputrar.taskify.core.reminders.NotificationTime
import com.rosyidputrar.taskify.core.reminders.ReminderPrefs
import com.rosyidputrar.taskify.digest.DigestKind
import com.rosyidputrar.taskify.digest.DigestNotifier
import com.rosyidputrar.taskify.digest.DigestScheduler
import com.rosyidputrar.taskify.habits.HabitNotifier
import com.rosyidputrar.taskify.ui.settings.NotificationSettingsContent
import com.rosyidputrar.taskify.ui.settings.SettingsViewModel
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h1700dp-xxhdpi")
class DigestNotificationTest {
    @get:Rule val compose = createComposeRule()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var prefs: ContextReminderPrefs
    private lateinit var reminder: ReminderPrefs
    private val habit = Habit("h", "Baca", HabitMetric.Manual, HabitGoal.AtLeast, 1, createdDay = "2026-12-01")
    private val social = Habit("s", "Sosmed", HabitMetric.Social, HabitGoal.AtMost, 60, createdDay = "2026-12-01")
    private val digest = Digest("Kebiasaan hari ini", "1 belum tercapai", listOf("Baca: 0 kali dari 1 kali"))

    @Before fun setUp() {
        app.getSharedPreferences("taskify_device", 0).edit().clear().commit()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        prefs = ContextReminderPrefs(DevicePrefs(app))
        reminder = ReminderPrefs(DevicePrefs(app))
    }

    private fun shown(): List<Notification> = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
    private fun texts(n: Notification) = listOf("android.title", "android.text", "android.bigText").map { n.extras.getCharSequence(it)?.toString().orEmpty() } + n.actions.orEmpty().map { it.title.toString() }

    @Test fun hiddenDigestShowsOnlyCounts() {
        DigestNotifier(app, reminder).show(DigestKind.Evening, digest, listOf(habit to "2026-12-23"))
        assertTrue(texts(shown().single()).none { "Baca" in it })
        assertTrue(texts(shown().single()).any { "1 belum tercapai" in it })
    }

    @Test fun visibleEveningDigestCanBeTicked() {
        reminder.hideContent = false
        DigestNotifier(app, reminder).show(DigestKind.Evening, digest, List(5) { habit.copy(id = "h$it") to "2026-12-23" })
        val n = shown().single()
        assertEquals(3, n.actions.size)
        val intents = n.actions.map { shadowOf(it.actionIntent).savedIntent }
        assertEquals(listOf("h0", "h1", "h2"), intents.map { it.getStringExtra("habit") }) // tidak saling menimpa
        assertEquals("2026-12-23", intents.first().getStringExtra("day"))
    }

    @Test fun limitWarningsFollowTheirSwitchesAndShareOneSlot() {
        reminder.hideContent = false
        val notifier = HabitNotifier(app, prefs) { reminder.hideContent }
        assertTrue(notifier.near(social, 52))
        assertTrue(texts(shown().single()).any { "Tinggal 8" in it })
        assertTrue(notifier.exceeded(social, 61))
        assertEquals(1, shown().size)
        prefs.setOn(NotificationKind.LimitNear, false)
        assertFalse(notifier.watchesNear); assertFalse(notifier.near(social, 52))
        prefs.setOn(NotificationKind.Quiet, true)
        prefs.setTime(NotificationTime.QuietFrom, "00:00"); prefs.setTime(NotificationTime.QuietTo, "23:59")
        if (System.currentTimeMillis() in prefs.quiet!!) assertFalse(notifier.exceeded(social, 61))
    }

    @Test fun brokenTimesFallBackAndQuietIsOffByDefault() {
        assertNull(prefs.quiet)
        prefs.setTime(NotificationTime.Morning, "rusak")
        assertEquals("07:00", prefs.time(NotificationTime.Morning))
    }

    @Test fun openingTheAppKeepsPendingDigestsAndSwitchesCancelThem() {
        runCatching { WorkManager.initialize(app, Configuration.Builder().build()) }
        val wm = WorkManager.getInstance(app)
        DigestScheduler.cancel(app); wm.pruneWork().result.get()
        fun pending(kind: DigestKind) = wm.getWorkInfosForUniqueWork(kind.work).get().filter { it.state == WorkInfo.State.ENQUEUED }.map { it.id }
        val scheduler = DigestScheduler(app, prefs)
        scheduler.schedule()
        val first = pending(DigestKind.Morning)
        assertEquals(1, first.size)
        scheduler.schedule()
        assertEquals(first, pending(DigestKind.Morning)) // yang terlambat tidak terlempar ke besok
        prefs.setOn(NotificationKind.Morning, false)
        scheduler.schedule(changed = true)
        assertTrue(pending(DigestKind.Morning).isEmpty())
        assertEquals(1, pending(DigestKind.Weekly).size)
        DigestScheduler.cancel(app)
        assertTrue(DigestKind.entries.all { pending(it).isEmpty() })
    }

    private fun page(dark: Boolean, onKind: (NotificationKind, Boolean) -> Unit = { _, _ -> }) = compose.setContent {
        TaskifyTheme(darkTheme = dark) {
            Surface {
                NotificationSettingsContent(
                    PaddingValues(vertical = 40.dp), {}, SettingsViewModel.NotificationUi(canPost = true, exactAlarms = true, hideContent = false, live = true),
                    SettingsViewModel.NotificationChoices(NotificationKind.entries.toSet(), NotificationTime.entries.associateWith(prefs::time)), {}, {}, onKind, { _, _ -> },
                )
            }
        }
    }

    @Test fun settingsPageLight() {
        val changes = mutableListOf<Pair<NotificationKind, Boolean>>()
        page(dark = false) { k, on -> changes += k to on }
        compose.onRoot().captureRoboImage("screenshots/settings_notifications_light.png")
        compose.onNodeWithText("Ringkasan pagi").performClick()
        assertEquals(listOf(NotificationKind.Morning to false), changes)
        compose.onNodeWithText("Mulai 22.00").performClick()
        compose.onNodeWithText("Pilih jam").assertExists()
    }

    @Test fun settingsPageDark() {
        page(dark = true)
        compose.onRoot().captureRoboImage("screenshots/settings_notifications_dark.png")
    }
}
