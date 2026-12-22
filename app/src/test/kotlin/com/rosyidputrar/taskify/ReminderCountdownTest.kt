package com.rosyidputrar.taskify

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.data.DevicePrefs
import com.rosyidputrar.taskify.core.domain.tasks.Task
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.reminders.ReminderNotifier
import com.rosyidputrar.taskify.core.reminders.ReminderPrefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ReminderCountdownTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val now = Dates.localDateTimeToMillis("2026-12-23", "09:00")
    private fun task(date: String?, time: String?): Task = SampleData.task("t", "Kirim laporan", due = date, time = time)

    private fun shown(t: Task): Notification {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ReminderNotifier(app, ReminderPrefs(DevicePrefs(app))).show(t, now)
        return shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single()
    }

    @Test fun onlyNearDeadlinesWithATimeCountDown() {
        assertEquals(now + 3_600_000, ReminderNotifier.countdownTo(task("2026-12-23", "10:00:00"), now))
        assertNull(ReminderNotifier.countdownTo(task("2026-12-23", null), now))
        assertNull(ReminderNotifier.countdownTo(task("2026-12-24", "10:00:00"), now)) // besok
        assertNull(ReminderNotifier.countdownTo(task("2026-12-23", "08:00:00"), now)) // sudah lewat
        assertNull(ReminderNotifier.countdownTo(task(null, null), now))
    }

    @Test fun olderAndroidGetsACountdownThatCanStillBeSwipedAway() {
        val n = shown(task("2026-12-23", "10:00:00"))
        assertTrue(n.extras.getBoolean("android.chronometerCountDown"))
        assertEquals(now + 3_600_000, n.`when`)
        assertEquals(0, n.flags and Notification.FLAG_ONGOING_EVENT)
    }

    @Test @Config(sdk = [36]) fun android16TurnsItIntoALiveUpdate() {
        val n = shown(task("2026-12-23", "10:00:00"))
        assertTrue(n.extras.getBoolean("android.requestPromotedOngoing"))
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(0L, n.timeoutAfter) // tidak hilang sendiri saat tenggat lewat
    }

    @Test @Config(sdk = [36]) fun plainReminderStaysPlain() = assertFalse(shown(task("2026-12-25", null)).extras.getBoolean("android.requestPromotedOngoing"))
}
