package com.rosyidputrar.taskify

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.domain.focus.FocusPhase
import com.rosyidputrar.taskify.core.domain.focus.MINUTE
import com.rosyidputrar.taskify.focus.FocusController
import com.rosyidputrar.taskify.focus.FocusDisplay
import com.rosyidputrar.taskify.focus.FocusRecord
import com.rosyidputrar.taskify.focus.IslandSupport
import com.rosyidputrar.taskify.focus.LiveDisplay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Mode Fokus: alarm akhir fase, notifikasi berjalan, catatan riwayat, Jangan Ganggu. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class FocusControllerTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val nm get() = app.getSystemService(NotificationManager::class.java)
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val t0 = 1_763_280_000_000L // 2025-11-16 15:00 WIB
    private var clock = t0
    private val records = mutableListOf<FocusRecord>()
    private var hide = false
    private lateinit var focus: FocusController

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        app.getSharedPreferences("focus", 0).edit().clear().commit()
        focus = FocusController(app, record = { records += it }, hideContent = { hide }, now = { clock })
    }

    private fun running() = shadowOf(nm).allNotifications.firstOrNull { it.channelId == FocusController.CHANNEL_RUNNING }

    @Test fun startPostsOngoingCountdownAndSchedulesAlarm() = runBlocking<Unit> {
        focus.start("t1", "Tulis laporan")
        val n = assertNotNull(running())
        assertEquals("Tulis laporan", n.extras.getString("android.title"))
        assertTrue(n.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(n.extras.getBoolean("android.chronometerCountDown"))
        assertEquals(t0 + 25 * MINUTE, n.`when`)
        assertEquals(listOf("Jeda", "Lewati", "Berhenti"), n.actions.map { it.title.toString() })
        assertEquals(t0 + 25 * MINUTE, alarms.nextScheduledAlarm!!.triggerAtTime)
    }

    @Test fun pauseCancelsAlarmAndResumeShiftsIt() = runBlocking<Unit> {
        focus.start(null, null)
        clock += 10 * MINUTE
        focus.pause()
        assertNull(alarms.nextScheduledAlarm)
        assertEquals(listOf("Lanjut", "Lewati", "Berhenti"), running()!!.actions.map { it.title.toString() })
        clock += 30 * MINUTE
        focus.resume()
        assertEquals(clock + 15 * MINUTE, alarms.nextScheduledAlarm!!.triggerAtTime)
    }

    @Test fun phaseEndRecordsFocusAndStartsBreak() = runBlocking<Unit> {
        focus.start("t1", "Tulis laporan")
        clock += 25 * MINUTE + 3_000
        focus.catchUp()
        val run = focus.run.value!!
        assertEquals(FocusPhase.ShortBreak, run.phase)
        assertEquals(t0 + 25 * MINUTE, run.phaseStartedAt, "istirahat dihitung dari akhir fokus, bukan saat alarm telat")
        assertEquals(1, records.size)
        assertEquals(25L, records[0].minutes)
        assertEquals("2025-11-16", records[0].day)
        assertNotNull(shadowOf(nm).allNotifications.firstOrNull { it.channelId == FocusController.CHANNEL_ALERT })
    }

    @Test fun missedPhasesCatchUpAndWaitForStart() = runBlocking<Unit> {
        focus.start(null, null)
        clock += 3 * 60 * MINUTE // HP mati lama
        focus.catchUp(alert = false)
        val run = focus.run.value!!
        assertEquals(FocusPhase.Focus, run.phase)
        assertEquals(2, run.round)
        assertTrue(run.isPaused, "putaran berikutnya menunggu Mulai")
        assertEquals(1, records.size)
        assertNull(alarms.nextScheduledAlarm)
    }

    @Test fun stopRecordsPartialAndClearsNotification() = runBlocking<Unit> {
        focus.start("t1", "Tulis laporan")
        clock += 12 * MINUTE
        focus.stop()
        assertNull(focus.run.value)
        assertNull(running())
        assertEquals(12L, records.single().minutes)
        // Di bawah satu menit tidak dicatat.
        focus.start(null, null)
        clock += 30_000
        focus.stop()
        assertEquals(1, records.size)
    }

    @Test fun survivesProcessDeath() = runBlocking<Unit> {
        focus.start("t1", "Tulis laporan")
        val reborn = FocusController(app, record = { records += it }, now = { clock })
        assertEquals(focus.run.value, reborn.run.value)
    }

    @Test fun hiddenContentHidesTaskTitle() = runBlocking<Unit> {
        hide = true
        focus.start("t1", "Rahasia")
        assertEquals("Mode Fokus", running()!!.extras.getString("android.title"))
    }

    @Test fun dndOnlyDuringFocusAndOnlyRestoredIfWeSetIt() = runBlocking<Unit> {
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        focus.setDnd(true)
        focus.start(null, null)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
        focus.pause()
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
        focus.resume()
        // Pengguna mengubah sendiri ke "alarm saja" → tidak kita timpa saat berhenti.
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        focus.stop()
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALARMS, nm.currentInterruptionFilter)
    }

    @Test fun multipleMissedPhasesPostSeparateAlerts() = runBlocking<Unit> {
        focus.start("t1", "Tulis laporan")
        clock += 25 * MINUTE + 5 * MINUTE + 3_000 // fokus + istirahat terlewat selagi HP mati
        focus.catchUp()
        val alerts = shadowOf(nm).allNotifications.filter { it.channelId == FocusController.CHANNEL_ALERT }
        assertEquals(2, alerts.size, "tiap fase yang terlewat harus punya alert sendiri")
        assertEquals(listOf("Fokus selesai", "Istirahat selesai"), alerts.map { it.extras.getString("android.title") ?: "" }.sorted())
    }

    @Test fun setConfigMidSessionAppliesToLaterPhases() = runBlocking<Unit> {
        focus.start("t1", "Tulis laporan")
        focus.setConfig(focus.config.value.copy(focusMinutes = 15))
        assertEquals(25 * MINUTE, focus.run.value!!.durationMs, "fase berjalan tidak berubah durasinya")
        clock += 25 * MINUTE + 3_000
        focus.catchUp(alert = false)
        assertEquals(com.rosyidputrar.taskify.core.domain.focus.FocusPhase.ShortBreak, focus.run.value!!.phase)
        clock += 5 * MINUTE + 3_000
        focus.catchUp(alert = false)
        val run = focus.run.value!!
        assertEquals(com.rosyidputrar.taskify.core.domain.focus.FocusPhase.Focus, run.phase)
        assertEquals(2, run.round)
        assertEquals(15 * MINUTE, run.durationMs, "putaran berikutnya memakai durasi baru")
    }

    @Test fun clearOnLogoutForgetsEverythingWithoutRecording() = runBlocking<Unit> {
        focus.start("t1", "Tulis laporan")
        clock += 10 * MINUTE
        focus.clear()
        assertNull(focus.run.value)
        assertNull(running())
        assertTrue(records.isEmpty())
        assertNull(FocusController(app, record = {}, now = { clock }).run.value)
    }

    @Test fun autoMusicStartsDuringFocusPausesOnBreakAndPublishesDigestWindow() = runBlocking<Unit> {
        val events = mutableListOf<String>()
        val controller = FocusController(
            app,
            record = { records += it },
            now = { clock },
            onAutoMusicStart = { events += "start:$it" },
            onAutoMusicPause = { events += "pause" },
        )
        controller.setAutoMusicStation("lofi")
        controller.start("t1", "Audit")
        assertEquals(listOf("start:lofi"), events)
        clock += 10 * MINUTE
        controller.skip() // masuk istirahat → musik dijeda & jendela digest terisi
        assertEquals(listOf("start:lofi", "pause"), events)
        val ended = controller.lastEndedFocus.value
        assertEquals(10L, ended?.minutes)
        assertEquals("Audit", ended?.taskTitle)
        controller.dismissDigest()
        assertNull(controller.lastEndedFocus.value)
    }

    // ---------------------------------------------------------------- HyperIsland & Live Update

    private fun withIsland(support: IslandSupport) { focus = FocusController(app, record = { records += it }, hideContent = { hide }, now = { clock }, probeIsland = { support }) }
    private fun island(): JsonObject? = running()!!.extras.getString("miui.focus.param")?.let { Json.parseToJsonElement(it).jsonObject["param_v2"]!!.jsonObject }
    private val hyperOs3 = IslandSupport(xiaomi = true, protocol = 3, island = true, allowed = true)

    @Test fun otherPhonesGetNoIslandDataButAskForLiveUpdate() = runBlocking<Unit> {
        focus.start("t1", "Tulis laporan")
        assertNull(island())
        assertTrue(running()!!.extras.getBoolean("android.requestPromotedOngoing"))
    }

    @Test fun islandFollowsTheSystemClockFormat() = runBlocking<Unit> {
        withIsland(hyperOs3)
        focus.start("t1", "Tulis laporan 😀".repeat(40))
        val area = island()!!["param_island"]!!.jsonObject
        val timer = area["bigIslandArea"]!!.jsonObject["sameWidthDigitInfo"]!!.jsonObject["timerInfo"]!!.jsonObject
        assertEquals((t0 + 25 * MINUTE).toString(), timer["timerWhen"].toString())
        assertEquals("-1", timer["timerType"].toString())
        assertEquals((25 * MINUTE).toString(), timer["timerTotal"].toString())
        assertEquals("100", island()!!["actions"]!!.jsonArray[0].jsonObject["progressInfo"]!!.jsonObject["progress"].toString())
        // Setiap gambar & tombol yang dirujuk JSON benar-benar dikirim.
        val n = running()!!
        val pic = island()!!["highlightInfo"]!!.jsonObject["picFunction"]!!.jsonPrimitive.content
        assertTrue(pic in n.extras.getBundle("miui.focus.pics")!!.keySet())
        val keys = island()!!["actions"]!!.jsonArray.map { it.jsonObject["action"]!!.jsonPrimitive.content }.toSet()
        assertEquals(keys, n.extras.getBundle("miui.focus.actions")!!.keySet())
        assertTrue(n.extras.getString("miui.focus.param")!!.toByteArray().size < 3072) // batas Xiaomi
        assertTrue(!n.extras.getBoolean("android.requestPromotedOngoing")) // satu cara saja
    }

    @Test fun pausedIslandStopsTheClock() = runBlocking<Unit> {
        withIsland(hyperOs3)
        focus.start(null, null)
        clock += 10 * MINUTE
        focus.pause()
        val timer = island()!!["highlightInfo"]!!.jsonObject["timerInfo"]!!.jsonObject
        assertEquals("-2", timer["timerType"].toString())
        assertEquals(15 * MINUTE, timer["timerWhen"].toString().toLong() - timer["timerSystemCurrent"].toString().toLong())
        assertEquals("60", island()!!["actions"]!!.jsonArray[0].jsonObject["progressInfo"]!!.jsonObject["progress"].toString())
    }

    /** Tanpa izin fokus, format Xiaomi tidak ikut dikirim: hanya Live Update dengan jam selesai. */
    @Test fun hyperOsWithoutPermissionUsesLiveUpdateOnly() = runBlocking<Unit> {
        withIsland(hyperOs3.copy(allowed = false))
        focus.start(null, null)
        assertNull(island())
        assertTrue(running()!!.extras.getBoolean("android.requestPromotedOngoing"))
    }

    @Test fun displayChoiceIsAppliedAtOnceAndRemembered() = runBlocking<Unit> {
        focus.start(null, null)
        assertNull(island())
        focus.setDisplay(FocusDisplay.Island)
        assertNotNull(island())
        assertEquals(FocusDisplay.Island, FocusController(app, record = {}).display.value)
        focus.clear()
        assertEquals(FocusDisplay.Auto, focus.display.value)
    }

    @Test @Config(sdk = [36]) fun liveTextShowsWhenThePhaseEnds() = runBlocking<Unit> {
        focus.start(null, null)
        assertNull(running()!!.shortCriticalText)
        focus.setDisplay(FocusDisplay.LiveText)
        assertEquals("15.25", running()!!.shortCriticalText) // 15.00 WIB + 25 menit
        focus.pause()
        assertEquals("Jeda", running()!!.shortCriticalText)
    }

    @Test fun taskTitleNeverReachesTheAlwaysOnDisplay() = runBlocking<Unit> {
        withIsland(hyperOs3)
        focus.start("t1", "Rahasia")
        assertEquals("Mode Fokus", island()!!["aodTitle"]!!.jsonPrimitive.content)
        hide = true
        focus.pause()
        assertTrue("Rahasia" !in running()!!.extras.getString("miui.focus.param")!!)
    }

    @Test fun nonXiaomiPhoneIsNotProbed() = runBlocking<Unit> { assertEquals(IslandSupport(), IslandSupport.probe(app)) }

    @Test fun settingsExplainWhatIsMissing() {
        val blocked = LiveDisplay(hyperOs3.copy(allowed = false), sdk = 36, liveUpdates = false)
        assertEquals("Live Updates dimatikan", blocked.title)
        assertTrue("izin notifikasi fokus tidak ada" in blocked.detail)
        assertEquals("HyperIsland siap", LiveDisplay(hyperOs3, 36, true).title)
        assertEquals("Android API 33", LiveDisplay(IslandSupport(), 33, false).detail)
    }

    @Test @Config(sdk = [36]) fun android16ShowsFocusAndBreakAsSegments() = runBlocking<Unit> {
        focus.start(null, null)
        clock += 5 * MINUTE
        focus.pause()
        val style = NotificationCompat.Style.extractStyleFromNotification(running()!!) as NotificationCompat.ProgressStyle
        assertEquals(listOf(25 * 60, 5 * 60), style.progressSegments.map { it.length })
        assertEquals(5 * 60, style.progress)
    }
}
