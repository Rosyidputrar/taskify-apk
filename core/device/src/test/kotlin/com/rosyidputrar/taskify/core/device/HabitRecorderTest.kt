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
        val focus = mutableMapOf<String, List<LongRange>>()
        val saved = mutableMapOf<Triple<String, String, String>, Int>()
        val read = mutableListOf<String>()
        override suspend fun habits() = list
        override suspend fun entries(from: String) = saved.filterKeys { it.second >= from }.map { (k, v) -> HabitEntry(k.first, k.second, k.third, v) }
        override suspend fun usageDays(from: String) = sessions.keys.filter { it >= from }
        override suspend fun sessions(day: String): List<UsageSession> { read += day; return sessions[day].orEmpty() }
        override suspend fun focus(day: String) = focus[day].orEmpty()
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
        store.sessions["2026-12-20"] = emptyList() // HP dipakai, sosmed tidak
        recorder().sync(noon)
        assertEquals(mapOf(today to 30, "2026-12-20" to 0), values("sosmed"))
        assertTrue(values("jurnal").isEmpty())
        // Yang disimpan tidak memuat nama aplikasi maupun id perangkat mentah.
        assertFalse(store.saved.keys.any { it.third.contains("hp-a") })
    }

    @Test fun learningCountsFocusModeEvenWithoutUsageAccess() = runBlocking {
        store.list = listOf(habit("belajar", HabitMetric.Learn), habit("layar", HabitMetric.Screen))
        store.focus[today] = listOf(noon - 25 * 60_000L..noon)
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
}
