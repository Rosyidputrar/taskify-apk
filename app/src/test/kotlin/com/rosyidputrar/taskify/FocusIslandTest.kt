package com.rosyidputrar.taskify

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.data.HyperIsland
import com.rosyidputrar.taskify.core.data.IslandContent
import com.rosyidputrar.taskify.core.domain.focus.MINUTE
import com.rosyidputrar.taskify.digest.DigestKind
import com.rosyidputrar.taskify.focus.FocusController
import com.rosyidputrar.taskify.focus.FocusService
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** HyperIsland: bentuknya harus tetap sama dengan aplikasi uji di folder `island/`. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class FocusIslandTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val nm get() = app.getSystemService(NotificationManager::class.java)
    private val t0 = 1_763_280_000_000L
    private var clock = t0
    private var hide = false
    private lateinit var focus: FocusController

    @Before fun setUp() {
        stopKoin()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        app.getSharedPreferences("focus", 0).edit().clear().commit()
        focus = FocusController(app, record = {}, hideContent = { hide }, now = { clock }, island = { true })
        startKoin { modules(module { single { focus } }) }
    }
    @After fun tearDown() { FocusService.hide(); stopKoin() }

    private fun param(n: Notification): JsonObject = Json.parseToJsonElement(n.extras.getString(HyperIsland.PARAM)!!).jsonObject
    private fun JsonObject.at(path: String) = path.split('.').fold<String, JsonObject>(this) { o, k -> o[k]!!.jsonObject }
    private fun JsonObject.str(key: String) = this[key]!!.jsonPrimitive.content

    @Test fun sessionIsHeldByAForegroundService() = runBlocking<Unit> {
        focus.start("t1", "Tulis laporan")
        assertEquals(FocusService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        val service = Robolectric.buildService(FocusService::class.java).create().startCommand(0, 1)
        val shown = assertNotNull(shadowOf(service.get()).lastForegroundNotification)
        assertEquals(listOf("Jeda", "Berhenti"), shown.actions.map { it.title.toString() })

        clock += MINUTE
        focus.pause() // layanan yang sama diperbarui, bukan dinyalakan lagi
        assertNull(shadowOf(app).nextStartedService)
        assertEquals(listOf("Lanjut", "Berhenti"), shadowOf(service.get()).lastForegroundNotification!!.actions.map { it.title.toString() })

        focus.stop()
        assertTrue(shadowOf(service.get()).isForegroundStopped); assertTrue(shadowOf(service.get()).isStoppedBySelf)
        focus.start(null, null) // langsung mulai lagi: layanan baru, bukan yang sedang berhenti
        assertNotNull(shadowOf(app).nextStartedService)
    }

    @Test fun serviceStartedAfterTheSessionEndedStopsItself() {
        val service = Robolectric.buildService(FocusService::class.java).create().startCommand(0, 1)
        // Pernah masuk foreground (Android mewajibkannya), lalu dilepas
        assertEquals(FocusController.ID_RUNNING, shadowOf(service.get()).lastForegroundNotificationId); assertTrue(shadowOf(service.get()).isForegroundStopped)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }

    @Test fun notificationStaysAsPlainAsTheTestApp() = runBlocking<Unit> {
        focus.start("t1", "Tulis laporan")
        val n = focus.islandNotification()!!
        assertNull(n.group); assertNull(n.extras.getString("android.template"))
        assertFalse(n.extras.getBoolean("android.requestPromotedOngoing"))
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0); assertTrue(n.extras.getBoolean("android.chronometerCountDown"))
        assertTrue(n.extras.getBoolean("miui.showAction"))
        val actions = n.extras.getBundle("miui.focus.actions")!!
        assertEquals(setOf("miui.focus.action_1", "miui.focus.action_2"), actions.keySet())
        assertEquals("action_pause_timer", n.actions[0].extras.getString("icon_name"))
        val p = param(n)
        // Semua gambar & tombol yang disebut JSON benar-benar dilampirkan
        val used = Regex("miui\\.focus\\.(pic|action)_\\w+").findAll(p.toString()).map { it.value }.toSet()
        assertEquals(used, actions.keySet() + n.extras.getBundle("miui.focus.pics")!!.keySet())
        assertTrue(p.toString().length < 3_000)
    }

    @Test fun countdownAndPause() = runBlocking<Unit> {
        focus.start("t1", "Tulis laporan")
        clock += 5 * MINUTE
        val running = param(focus.islandNotification()!!)
        assertEquals("timer", running.str("scene"))
        val timer = running.at("param_v2.param_island.bigIslandArea.sameWidthDigitInfo.timerInfo")
        assertEquals("-1", timer.str("timerType")); assertEquals("${t0 + 25 * MINUTE + 900}", timer.str("timerWhen")); assertEquals("${25 * MINUTE}", timer.str("timerTotal"))
        assertEquals("80", running.at("param_v2")["actions"]!!.jsonArray[0].jsonObject.at("progressInfo").str("progress"))
        focus.pause()
        val paused = param(focus.islandNotification()!!)
        assertEquals("-2", paused.str("timerType"))
        assertEquals("false", paused.at("param_v2.param_island.smallIslandArea.picInfo").str("autoplay"))
    }

    @Test fun taskTitleNeverReachesTheAlwaysOnDisplay() = runBlocking<Unit> {
        focus.start("t1", "Rahasia besar")
        val p = param(focus.islandNotification()!!)
        assertEquals("Mode Fokus", p.at("param_v2").str("aodTitle")); assertEquals("Mode Fokus", p.str("ticker"))
        assertEquals("Rahasia besar", p.at("param_v2.highlightInfo").str("subContent"))
        hide = true
        assertFalse("Rahasia" in focus.islandNotification()!!.extras.getString(HyperIsland.PARAM)!!)
    }

    @Test fun progressShowsPercent() {
        fun right(percent: Int?) = HyperIsland.json(IslandContent.Progress("Mengunggah", "2 berkas", "Berkas", "#3482FF", percent), 1, t0).at("param_v2.param_island.bigIslandArea.textInfoRight").str("title")
        assertEquals("42%", right(42)); assertEquals("…", right(null))
    }

    @Test fun otherPhonesKeepTheNormalNotification() = runBlocking<Unit> {
        assertFalse(HyperIsland.supported(app))
        FocusController(app, record = {}, now = { clock }).start("t1", "Tulis")
        assertNull(shadowOf(app).nextStartedService)
        assertNull(shadowOf(nm).allNotifications.single().extras.getString(HyperIsland.PARAM))
    }

    @Test fun notificationNumbersDoNotCollide() {
        val ids = DigestKind.entries.map { it.notificationId } + FocusController.ID_RUNNING + com.rosyidputrar.taskify.core.domain.focus.FocusPhase.entries.map { FocusController.ID_ALERT + it.ordinal }
        assertEquals(ids.size, ids.toSet().size)
    }
}
