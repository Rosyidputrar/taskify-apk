package com.rosyidputrar.taskify.core.domain.reminders

import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.domain.habits.HabitEntry
import com.rosyidputrar.taskify.core.domain.habits.HabitGoal
import com.rosyidputrar.taskify.core.domain.habits.HabitMath
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.habits.HabitProgress
import com.rosyidputrar.taskify.core.domain.habits.HabitSchedule
import com.rosyidputrar.taskify.core.domain.review.PeriodStats
import com.rosyidputrar.taskify.core.domain.review.Range
import com.rosyidputrar.taskify.core.domain.time.Dates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DigestsTest {
    private val today = "2026-12-23" // Rabu
    private fun at(time: String, day: String = today) = Dates.localDateTimeToMillis(day, time)
    private fun progress(name: String, metric: HabitMetric = HabitMetric.Manual, goal: HabitGoal = HabitGoal.AtLeast, target: Int = 1, value: Int? = 0, schedule: HabitSchedule = HabitSchedule(), notify: Boolean = true): HabitProgress {
        val h = Habit(name, name, metric, goal, target, notify = notify, createdDay = "2026-12-01", schedule = schedule)
        return HabitMath.progress(h, today, value?.let { listOf(HabitEntry(name, today, HabitEntry.MANUAL, it)) }.orEmpty(), emptyMap(), null)
    }

    @Test fun quietHoursMayCrossMidnight() {
        val night = QuietHours("22:00", "06:00")
        assertTrue(at("23:30") in night); assertTrue(at("05:59") in night); assertTrue(at("22:00") in night)
        assertFalse(at("06:00") in night); assertFalse(at("12:00") in night)
        assertTrue(at("13:30") in QuietHours("13:00", "14:00")); assertFalse(at("14:00") in QuietHours("13:00", "14:00"))
        assertFalse(at("08:00") in QuietHours("08:00", "08:00"))
        assertEquals(6 * 3_600_000L + 30 * 60_000L, night.endsIn(at("23:30")))
    }

    @Test fun morningNamesWhatMattersAndCountsTheRest() {
        val d = Digests.morning(listOf("A", "B", "C", "D"), 5, 2, listOf("Netflix"), listOf(progress("Baca"), progress("Sosmed", HabitMetric.Social, HabitGoal.AtMost, 60), progress("Tidur", HabitMetric.Sleep, target = 420)))!!
        assertEquals("5 tugas, 2 tugas terlambat, 1 tagihan, 1 kebiasaan", d.summary)
        assertEquals(listOf("Tugas: A, B, C, +2 lagi", "Terlambat: 2 tugas", "Tagihan: Netflix", "Kebiasaan: Baca"), d.lines)
    }

    @Test fun emptyDaysStaySilent() {
        assertNull(Digests.morning(emptyList(), 0, 0, emptyList(), listOf(progress("Selesai", value = 1))))
        assertNull(Digests.evening(listOf(progress("Selesai", value = 1), progress("Bisu", notify = false))))
        assertNull(Digests.weekly(Range("2026-12-14", "2026-12-20"), PeriodStats(), PeriodStats(tasksDone = 4), emptyList(), null) { "" })
    }

    @Test fun eveningSkipsRestDaysAndShowsProgress() {
        val weekend = progress("Lari", schedule = HabitSchedule(weekdays = 0b1100000))
        val d = Digests.evening(listOf(weekend, progress("Minum", target = 8, value = 3)))!!
        assertEquals("1 belum tercapai", d.summary)
        assertEquals(listOf("Minum: 3 kali dari 8 kali"), d.lines)
    }

    @Test fun weeklyQuotaIsOnlyChasedWhenDaysRunOut() {
        assertNull(Digests.evening(listOf(progress("Gym", schedule = HabitSchedule(perWeek = 4))))) // Rabu: masih 5 hari
        assertEquals("1 belum tercapai", Digests.evening(listOf(progress("Gym", schedule = HabitSchedule(perWeek = 5))))?.summary)
    }

    /** Ringkasan (tampil walau isi disembunyikan) tidak boleh memuat nama maupun nominal. */
    @Test fun weeklySummaryKeepsMoneyOutOfTheSafeLine() {
        val d = Digests.weekly(Range("2026-12-14", "2026-12-20"), PeriodStats(tasksDone = 9, journalDays = 4, txCount = 2, expense = 50), PeriodStats(tasksDone = 7), listOf(progress("Baca")), "Pola") { "Rp$it" }!!
        assertEquals("9 tugas selesai, jurnal 4 hari, kebiasaan 0%", d.summary)
        assertTrue("Pengeluaran: Rp50 (sebelumnya Rp0)" in d.lines)
        assertEquals("Pola", d.lines.last())
    }

    @Test fun weeklyWaitsForMonday() {
        fun next(now: Long) = Dates.millisToIso(now + Digests.delayUntilMonday("07:30", now))
        val monday = Dates.millisToIso(at("07:30", "2026-12-28"))
        assertEquals(monday, next(at("12:00")))
        assertEquals(monday, next(at("07:00", "2026-12-28")))
        assertEquals(Dates.millisToIso(at("07:30", "2027-01-04")), next(at("07:30", "2026-12-28")))
        assertEquals(monday, next(at("23:00", "2026-12-27")))
    }

    @Test fun lateDigestsAreDropped() {
        val quiet = QuietHours("22:00", "06:00")
        assertTrue(Digests.timely(at("07:00"), at("08:30"), weekly = false, quiet))
        assertFalse(Digests.timely(at("07:00"), at("12:00"), weekly = false, null))
        assertFalse(Digests.timely(at("23:00"), at("00:30", "2026-12-24"), weekly = false, null))
        assertFalse(Digests.timely(at("20:30"), at("22:10"), weekly = false, quiet))
        assertTrue(Digests.timely(at("22:30"), at("22:40"), weekly = false, quiet)) // sengaja dipilih
        assertTrue(Digests.timely(at("07:30"), at("20:00"), weekly = true, null))
    }

    @Test fun limitChecksArriveBeforeTheLimitCanBeReached() {
        assertNull(LimitWatch.nextCheck(0, 120, growing = true)) // masih jauh
        assertEquals(20, LimitWatch.nextCheck(30, 60, growing = true))
        assertEquals(5, LimitWatch.nextCheck(49, 60, growing = true))
        assertEquals(15, LimitWatch.nextCheck(49, 60, growing = false)) // HP tidak dipakai: jangan boros baterai
        assertNull(LimitWatch.nextCheck(0, 0, growing = true))
        assertTrue(LimitWatch.isNear(50, 60)); assertTrue(LimitWatch.isNear(60, 60))
        assertFalse(LimitWatch.isNear(49, 60)); assertFalse(LimitWatch.isNear(61, 60)); assertFalse(LimitWatch.isNear(0, 0))
        assertFalse(LimitWatch.isNear(5, 15)) // batas kecil: baru dekat di separuhnya
    }
}
