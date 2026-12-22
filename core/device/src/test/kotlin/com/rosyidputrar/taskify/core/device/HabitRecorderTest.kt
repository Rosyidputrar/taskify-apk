package com.rosyidputrar.taskify.core.device

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.domain.device.UsageMath
import com.rosyidputrar.taskify.core.domain.device.UsageSession
import com.rosyidputrar.taskify.core.domain.habits.AppGroup
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.domain.habits.HabitEntry
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.habits.HabitUsageStore
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class HabitRecorderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val today = "2026-12-22"
    private val noon = UsageMath.window(today).first + 12 * UsageMath.HOUR
    private val ig = "com.instagram.android"

    private class Store : HabitUsageStore {
        var list = emptyList<Habit>()
        val sessions = mutableMapOf<String, List<UsageSession>>()
        val focus = mutableListOf<LongRange>()
        val saved = mutableMapOf<Triple<String, String, String>, Int>()
        val read = mutableListOf<String>()
        override suspend fun habits() = list
        override suspend fun entries(from: String) = saved.filterKeys { it.second >= from }.map { (k, v) -> HabitEntry(k.first, k.second, k.third, v) }
        val unlocks = mutableMapOf<String, Int>()
        override suspend fun usageDays(from: String) = sessions.keys.filter { it >= from }.associateWith { unlocks[it] ?: 0 }
        override suspend fun sessions(day: String): List<UsageSession> { read += day; return sessions[day].orEmpty() }
        override suspend fun focus(from: String) = focus.toList()
        override suspend fun dropUsage(device: String, days: List<Pair<String, String>>) { days.forEach { saved.remove(Triple(it.first, it.second, device)) } }
        override suspend fun putUsage(device: String, values: List<HabitEntry>) { values.forEach { saved[Triple(it.habitId, it.day, device)] = it.value } }
    }

    private val store = Store()
    private val prefs = DeviceModulePrefs(context).also { it.clear() }
    private val told = mutableListOf<Pair<String, Int>>()
    private var canNotify = true
    private var user: String? = "u1"
    private fun recorder(id: String = "hp-a") = HabitRecorder(context, store, prefs, { null }, { user }, { h, v -> if (canNotify) told += h.id to v; canNotify }, { id })
        .also { if (store.saved.isEmpty() && store.read.isEmpty()) it.clear() }

    private fun habit(id: String, m: HabitMetric, notify: Boolean = true) = Habit(id, id, m, m.defaultGoal, m.defaultTarget, notify = notify, createdDay = "2026-12-01")
    private fun use(day: String, pkg: String, minutes: Int, from: Int = 0): UsageSession = UsageMath.window(day).first.let { UsageSession(pkg, it + from * 60_000L, it + (from + minutes) * 60_000L) }
    private fun values(id: String) = store.saved.filterKeys { it.first == id }.entries.associate { it.key.second to it.value }

    @Test fun writesOneNumberPerDayAndNothingForDaysWithoutData() = runBlocking {
        store.list = listOf(habit("sosmed", HabitMetric.Social), habit("jurnal", HabitMetric.Journal))
        store.sessions[today] = listOf(use(today, ig, 30))
        store.sessions["2026-12-20"] = listOf(use("2026-12-20", "app.kerja", 5)) // HP dipakai, sosmed tidak
        store.sessions["2026-12-19"] = emptyList() // rekap ada, sesinya sudah dibuang
        recorder().sync(noon)
        assertEquals(mapOf(today to 30, "2026-12-20" to 0), values("sosmed"))
        assertTrue(values("jurnal").isEmpty())
        // Yang disimpan tidak memuat nama aplikasi maupun id perangkat mentah.
        assertFalse(store.saved.keys.any { it.third.contains("hp-a") })
    }

    @Test fun learningCountsFocusModeEvenWithoutUsageAccess() = runBlocking {
        store.list = listOf(habit("belajar", HabitMetric.Learn), habit("layar", HabitMetric.Screen))
        store.focus += noon - 25 * 60_000L..noon
        recorder().sync(noon)
        assertEquals(mapOf(today to 25), values("belajar"))
        assertTrue(values("layar").isEmpty())
    }

    @Test fun reinstallOnTheSamePhoneDoesNotDoubleCount() = runBlocking {
        store.list = listOf(habit("sosmed", HabitMetric.Social))
        store.sessions[today] = listOf(use(today, ig, 30))
        val first = recorder().also { it.sync(noon) }
        first.clear() // pasang ulang: preferensi hilang, ANDROID_ID tetap
        recorder().sync(noon)
        assertEquals(1, store.saved.size)
        recorder("hp-b").sync(noon)
        assertEquals(2, store.saved.size)
    }

    @Test fun regroupingAnAppRescoresOlderDaysAndRoutineRunsStayShort() = runBlocking {
        val old = Dates.addDays(today, -20)
        store.list = listOf(habit("sosmed", HabitMetric.Social))
        store.sessions[old] = listOf(use(old, "app.aneh", 40))
        val r = recorder().also { it.sync(noon) }
        assertEquals(mapOf(old to 0), values("sosmed"))
        store.read.clear()
        r.sync(noon)
        assertFalse(old in store.read)
        prefs.updateUsage { it.copy(groups = mapOf("app.aneh" to AppGroup.Social)) }
        r.sync(noon)
        assertEquals(mapOf(old to 40), values("sosmed"))
        assertEquals(AppGroup.Social, DeviceModulePrefs(context).usage.value.groups["app.aneh"]) // tersimpan
    }

    @Test fun excludedAppsAreIgnored() = runBlocking {
        prefs.updateUsage { it.copy(excluded = setOf(ig)) }
        store.list = listOf(habit("sosmed", HabitMetric.Social))
        store.sessions[today] = listOf(use(today, ig, 30))
        recorder().sync(noon)
        assertEquals(mapOf(today to 0), values("sosmed"))
    }

    @Test fun exceededLimitIsToldOncePerDay() = runBlocking {
        store.list = listOf(habit("sosmed", HabitMetric.Social), habit("diam", HabitMetric.Social, notify = false), habit("belajar", HabitMetric.Learn))
        store.sessions[today] = listOf(use(today, ig, 61))
        val r = recorder().also { it.sync(noon) }
        canNotify = false // izin notifikasi belum ada: jangan ditandai sudah diberi tahu
        r.alert(noon)
        canNotify = true
        r.alert(noon); r.alert(noon)
        assertEquals(listOf("sosmed" to 61), told)
    }

    @Test fun manualCorrectionSilencesTheAlert() = runBlocking {
        store.list = listOf(habit("sosmed", HabitMetric.Social))
        store.sessions[today] = listOf(use(today, ig, 90))
        val r = recorder().also { it.sync(noon) }
        store.saved[Triple("sosmed", today, HabitEntry.MANUAL)] = 10
        r.alert(noon)
        assertTrue(told.isEmpty())
    }

    @Test fun nothingIsWrittenWhenSignedOut() = runBlocking {
        store.list = listOf(habit("sosmed", HabitMetric.Social))
        store.sessions[today] = listOf(use(today, ig, 30))
        user = null
        recorder().sync(noon)
        assertTrue(store.saved.isEmpty())
    }

    /** Android sudah membuang awal hari itu: angka terpotong tidak boleh menimpa hasil lama yang benar. */
    @Test fun truncatedDayNeverOverwritesGoodHistory() = runBlocking {
        val old = Dates.addDays(today, -7)
        store.list = listOf(habit("sosmed", HabitMetric.Social))
        store.sessions[old] = listOf(use(old, ig, 10))
        prefs.noteCollected(noon, mapOf(old to true))
        recorder().sync(noon)
        assertTrue(values("sosmed").isEmpty())
        prefs.noteCollected(noon, mapOf(old to false))
        recorder().sync(noon)
        assertEquals(mapOf(old to 10), values("sosmed"))
    }

    @Test fun shortRetentionDoesNotZeroOlderDays() = runBlocking {
        prefs.updateUsage { it.copy(sessionRetentionDays = 7) }
        store.list = listOf(habit("sosmed", HabitMetric.Social))
        val r = recorder()
        val old = Dates.addDays(today, -8)
        r.sync(noon)
        val device = store.apply { sessions[today] = listOf(use(today, ig, 1)) }.let { r.sync(noon); store.saved.keys.single().third }
        store.saved[Triple("sosmed", old, device)] = 120
        store.sessions[old] = emptyList()
        r.sync(noon)
        assertEquals(120, values("sosmed")[old])
    }

    /** Izin dicabut pukul 08.00: angka pagi itu bukan total sehari. */
    @Test fun dayThatStoppedBeingMeasuredHalfwayIsWithdrawn() = runBlocking {
        val yesterday = Dates.addDays(today, -1)
        store.list = listOf(habit("sosmed", HabitMetric.Social), habit("belajar", HabitMetric.Learn))
        store.sessions[yesterday] = listOf(use(yesterday, ig, 5), use(yesterday, "com.duolingo", 30, from = 60))
        prefs.noteCollected(noon - UsageMath.DAY, mapOf(yesterday to false))
        recorder().sync(noon - UsageMath.DAY)
        assertEquals(mapOf(yesterday to 5), values("sosmed"))
        recorder().sync(noon)
        assertTrue(values("sosmed").isEmpty())
        assertEquals(mapOf(yesterday to 30), values("belajar")) // sudah tercapai tetap tercapai
        prefs.noteCollected(noon, mapOf(yesterday to false)) // izin kembali, hari kemarin tersalin utuh
        recorder().sync(noon)
        assertEquals(mapOf(yesterday to 5), values("sosmed"))
    }

    @Test fun focusAfterMidnightBelongsToTheUsageDay() = runBlocking {
        prefs.updateUsage { it.copy(dayStartHour = 4) }
        store.list = listOf(habit("belajar", HabitMetric.Learn))
        val oneAm = UsageMath.window(today).first + UsageMath.HOUR
        store.focus += oneAm - 25 * 60_000L..oneAm
        recorder().sync(noon)
        assertEquals(mapOf(Dates.addDays(today, -1) to 25), values("belajar"))
    }

    /** Lewat tengah malam: masih malam yang sama sampai pukul 04.00, termasuk untuk notifikasinya. */
    @Test fun lateNightUseIsOneNightAndAlertsAfterMidnight() = runBlocking {
        val yesterday = Dates.addDays(today, -1)
        store.list = listOf(habit("malam", HabitMetric.Night))
        store.sessions[yesterday] = listOf(use(yesterday, ig, 10, from = 23 * 60 + 50))
        store.sessions[today] = listOf(use(today, ig, 30))
        val halfPast = UsageMath.window(today).first + 30 * 60_000L
        val r = recorder().also { it.sync(halfPast) }
        assertEquals(40, values("malam")[yesterday])
        r.alert(halfPast)
        assertEquals(listOf("malam" to 40), told)
    }

    @Test fun sleepNeedsYesterdayAndUnlocksComeFromTheDailySummary() = runBlocking {
        val yesterday = Dates.addDays(today, -1)
        store.list = listOf(habit("tidur", HabitMetric.Sleep), habit("kunci", HabitMetric.Unlocks))
        store.sessions[yesterday] = listOf(use(yesterday, "app.a", 30, from = 22 * 60 + 30))
        store.sessions[today] = listOf(use(today, "app.jam", 1, from = 180), use(today, "app.a", 10, from = 390))
        store.unlocks[today] = 7
        recorder().sync(noon)
        assertEquals(mapOf(today to 450), values("tidur")) // 23.00–06.30; melirik jam 03.00 diabaikan
        assertEquals(7, values("kunci")[today])
    }

    /**
     * Penyalinan berhenti siang-siang, lalu Taskify baru jalan lagi setelah sistem membuang sisa hari itu.
     * Angka setengah hari ditarik walau tidak pernah ada kesempatan menariknya di antaranya.
     */
    @Test fun halfDayStaysUnscoredAfterALongGap() = runBlocking {
        val stopped = Dates.addDays(today, -8)
        val stoppedAt = noon - 8 * UsageMath.DAY
        store.list = listOf(habit("sosmed", HabitMetric.Social))
        store.sessions[stopped] = listOf(use(stopped, ig, 10))
        prefs.noteCollected(stoppedAt, mapOf(stopped to false))
        recorder().sync(stoppedAt)
        assertEquals(mapOf(stopped to 10), values("sosmed"))
        prefs.noteCollected(noon, mapOf(today to false)) // hari itu tidak bisa dihitung ulang
        val r = recorder()
        r.sync(noon); r.sync(noon)
        assertTrue(values("sosmed").isEmpty())
        // Penyalinan normal setiap jam tidak meninggalkan celah.
        prefs.noteCollected(noon + UsageMath.DAY, mapOf(today to false, Dates.addDays(today, 1) to false))
        assertEquals(setOf(stoppedAt), prefs.collectionGaps)
    }

    @Test fun aNightThatHasNotStartedIsNotZeroMinutes() = runBlocking {
        store.list = listOf(habit("malam", HabitMetric.Night))
        store.sessions[today] = listOf(use(today, ig, 30, from = 9 * 60))
        recorder().sync(noon)
        assertTrue(values("malam").isEmpty())
        recorder().sync(noon + 11 * UsageMath.HOUR + 30 * 60_000L) // 23.30
        assertEquals(mapOf(today to 0), values("malam"))
    }

    private val near = mutableListOf<Pair<String, Int>>()
    private fun nearRecorder() = HabitRecorder(context, store, prefs, { null }, { user }, object : HabitAlerts {
        override val watchesNear get() = canNotify
        override fun exceeded(habit: Habit, value: Int): Boolean { told += habit.id to value; return true }
        override fun near(habit: Habit, value: Int): Boolean { near += habit.id to value; return true }
    }, { "hp-a" }).also { it.clear() }

    @Test fun nearLimitIsWarnedOnceThenExceededOnce() = runBlocking {
        store.list = listOf(habit("sosmed", HabitMetric.Social), habit("buka", HabitMetric.Unlocks))
        val r = nearRecorder()
        suspend fun use(minutes: Int): Int? { store.sessions[today] = listOf(use(today, ig, minutes)); r.sync(noon); return r.alert(noon) }
        assertEquals(20, use(30)) // paling cepat 20 menit lagi tersisa 10
        assertEquals(5, use(48))
        assertEquals(15, use(48)) // tidak dipakai: lebih jarang
        assertTrue(near.isEmpty())
        assertEquals(null, use(52)); use(55)
        assertEquals(listOf("sosmed" to 52), near)
        use(61); use(70)
        assertEquals(listOf("sosmed" to 61), told)
    }

    @Test fun quietHoursStopTheExtraChecksAndKeepTheWarningForLater() = runBlocking {
        store.list = listOf(habit("sosmed", HabitMetric.Social))
        store.sessions[today] = listOf(use(today, ig, 55))
        val r = nearRecorder().also { it.sync(noon) }
        canNotify = false
        assertEquals(null, r.alert(noon))
        canNotify = true
        r.alert(noon)
        assertEquals(listOf("sosmed" to 55), near)
    }
}
