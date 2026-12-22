package com.rosyidputrar.taskify.core.domain

import com.rosyidputrar.taskify.core.domain.device.UsageMath
import com.rosyidputrar.taskify.core.domain.device.UsageSession
import com.rosyidputrar.taskify.core.domain.habits.AppGroup
import com.rosyidputrar.taskify.core.domain.habits.DayStatus
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.domain.habits.HabitEntry
import com.rosyidputrar.taskify.core.domain.habits.HabitInsights
import com.rosyidputrar.taskify.core.domain.habits.HabitMath
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.habits.HabitPatterns
import com.rosyidputrar.taskify.core.domain.habits.HabitProgress
import com.rosyidputrar.taskify.core.domain.habits.HabitSchedule
import com.rosyidputrar.taskify.core.domain.habits.InsightKind
import com.rosyidputrar.taskify.core.domain.time.Dates
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HabitInsightsTest {
    private val today = "2026-12-22" // Selasa
    private fun day(back: Int) = Dates.addDays(today, -back.toLong())
    private fun habit(id: String, m: HabitMetric, target: Int = m.defaultTarget, schedule: HabitSchedule = HabitSchedule(), created: String = "2025-01-01") =
        Habit(id, id, m, m.defaultGoal, target, createdDay = created, schedule = schedule)

    /** [value] menerima "berapa hari lalu"; null = tidak ada data. */
    private fun progress(h: Habit, days: Int, value: (Int) -> Int?): HabitProgress =
        HabitMath.progress(h.copy(createdDay = maxOf(h.createdDay, day(days))), today, (0..days).mapNotNull { b -> value(b)?.let { HabitEntry(h.id, day(b), if (h.metric.usage) "hp" else HabitEntry.MANUAL, it) } }, emptyMap(), null)

    // ------------------------------------------------------------ jadwal

    @Test fun unscheduledDaysNeitherBreakNorFillAStreak() {
        val p = progress(habit("a", HabitMetric.Manual, schedule = HabitSchedule(weekdays = 0b0011111)), 6) { if (it in 2..3) 0 else 1 } // Sabtu & Minggu kosong
        assertEquals(DayStatus.Rest, p.days.first { it.day == day(2) }.status)
        assertEquals(5, p.streak)
        assertEquals(100, p.rate30)
    }

    @Test fun limitIsFreeOnUnscheduledDays() {
        val p = progress(habit("a", HabitMetric.Social, schedule = HabitSchedule(weekdays = 0b0011111)), 6) { 300 }
        assertEquals(DayStatus.Rest, p.days.first { it.day == day(2) }.status)
        assertEquals(DayStatus.Missed, p.today.status)
    }

    @Test fun threeTimesAWeekCountsWeeks() {
        val h = habit("gym", HabitMetric.Manual, schedule = HabitSchedule(perWeek = 3))
        // Senin, Rabu, Jumat selama 3 minggu penuh; minggu ini baru Senin.
        val p = progress(h, 22) { b -> if (Dates.weekdayOf(day(b)) in listOf(0, 2, 4)) 1 else 0 }
        assertEquals(3, p.streak)
        assertEquals(1, p.weekDone)
        assertEquals(DayStatus.Rest, p.days.first { it.day == day(2) }.status)
        assertEquals(0, progress(h, 22) { b -> if (Dates.weekdayOf(day(b)) in listOf(0, 2, 4) && b !in 2..8) 1 else 0 }.streak)
    }

    @Test fun restOfTheWeekIsFreeOnceTheQuotaIsMet() {
        val h = habit("gym", HabitMetric.Manual, schedule = HabitSchedule(perWeek = 1))
        val met = progress(h, 8) { if (it == 1) 1 else 0 } // Senin sudah, hari ini Selasa
        assertEquals(DayStatus.Rest, met.today.status)
        assertEquals(DayStatus.Pending, progress(h, 8) { 0 }.today.status)
    }

    @Test fun unscheduledDayWithoutDataIsRestNotMissingData() {
        val h = habit("a", HabitMetric.Social, schedule = HabitSchedule(weekdays = 1)) // Senin saja
        assertEquals(DayStatus.Rest, progress(h, 0) { null }.today.status)
    }

    @Test fun brokenScheduleFromServerFallsBackToEveryDay() {
        assertEquals(HabitSchedule(), HabitSchedule.of(null, null))
        assertEquals(HabitSchedule(), HabitSchedule.of(0, 9))
    }

    // ------------------------------------------------------------ kekuatan

    @Test fun oneBadDayDentsStrengthButDoesNotResetIt() {
        val h = habit("a", HabitMetric.Manual)
        val solid = progress(h, 100) { 1 }.strength!!
        val slipped = progress(h, 100) { if (it == 1) 0 else 1 }
        assertTrue(solid > 95)
        assertEquals(1, slipped.streak)
        assertTrue(slipped.strength!! in 85 until solid)
        assertTrue(progress(h, 2) { 1 }.strength!! < 40) // baru tiga hari belum "kuat"
    }

    // ------------------------------------------------------------ wawasan

    @Test fun trendNamesDirectionAndWhetherItIsGood() {
        val t = assertNotNull(HabitInsights.trend(progress(habit("Sosmed", HabitMetric.Social), 35) { if (it <= 7) 40 else 80 }))
        assertEquals(true, t.good)
        assertTrue("40 m per hari, turun 50%" in t.text, t.text)
        assertNull(HabitInsights.trend(progress(habit("Sosmed", HabitMetric.Social), 35) { 60 + it % 3 }))
        assertNull(HabitInsights.trend(progress(habit("Sosmed", HabitMetric.Social), 9) { if (it <= 7) 40 else 80 })) // pembanding terlalu sedikit
    }

    @Test fun worstWeekdayIsFound() {
        val r = Random(1)
        val i = assertNotNull(HabitInsights.weekday(progress(habit("Sosmed", HabitMetric.Social), 84) { b -> (if (Dates.weekdayOf(day(b)) == 5) 150 else 50) + r.nextInt(20) }))
        assertTrue("hari Sabtu" in i.text, i.text)
        assertEquals(InsightKind.Weekday, i.kind)
    }

    @Test fun linkBetweenHabitsAndWithMood() {
        val learn = progress(habit("Belajar", HabitMetric.Learn), 60) { if (it % 2 == 0) 40 else 0 }
        val social = progress(habit("Sosmed", HabitMetric.Social), 60) { (if (it % 2 == 0) 30 else 90) + it % 7 }
        val mood = (1..60).associate { day(it) to if (it % 2 == 0) 4.0 + it % 3 * 0.2 else 2.5 + it % 3 * 0.2 }
        val found = HabitInsights.find(listOf(learn, social), mood)
        val link = found.first { it.kind == InsightKind.Link && it.habitId == "Belajar" }
        assertTrue(link.text.startsWith("Di hari \"Belajar\" tercapai, media sosial rata-rata 3"), link.text)
        assertEquals(true, link.good)
        assertTrue(found.any { it.kind == InsightKind.Mood && it.good == true })
    }

    @Test fun overlappingPhoneNumbersAreNotPresentedAsDiscoveries() {
        val social = progress(habit("Sosmed", HabitMetric.Social), 60) { if (it % 2 == 0) 30 else 90 }
        val screen = progress(habit("Layar", HabitMetric.Screen), 60) { if (it % 2 == 0) 130 else 390 }
        assertTrue(HabitInsights.find(listOf(social, screen)).none { it.kind == InsightKind.Link })
    }

    /** Senin/Rabu/Jumat: hari libur bukan "hari terberat" dan bukan pembanding "tidak tercapai". */
    @Test fun daysOffAreNotEvidence() {
        val mwf = HabitSchedule(weekdays = 0b0010101)
        val gym = progress(habit("Olahraga", HabitMetric.Manual, schedule = mwf), 84) { if (Dates.weekdayOf(day(it)) in listOf(0, 2, 4)) 1 else 0 }
        val social = progress(habit("Sosmed", HabitMetric.Social), 84) { (if (Dates.weekdayOf(day(it)) in listOf(0, 2, 4)) 30 else 90) + it % 5 }
        assertNull(HabitInsights.weekday(gym))
        assertTrue(HabitInsights.find(listOf(gym, social)).none { it.habitId == "Olahraga" })
        // Batas yang libur di akhir pekan tidak menuduh hari Sabtu.
        assertNull(HabitInsights.weekday(progress(habit("Sosmed", HabitMetric.Social, schedule = HabitSchedule(weekdays = 0b0011111)), 84) { (if (Dates.weekdayOf(day(it)) == 5) 200 else 50) + it % 3 }))
    }

    @Test fun tinyWeekdayDifferencesAreNotReported() =
        assertNull(HabitInsights.weekday(progress(habit("Layar", HabitMetric.Screen), 84) { if (Dates.weekdayOf(day(it)) == 0) 250 else 247 }))

    @Test fun abbreviationsKeepTheirCapitals() {
        val learn = progress(habit("Belajar", HabitMetric.Learn), 60) { if (it % 2 == 0) 40 else 0 }
        val night = progress(habit("Malam", HabitMetric.Night), 60) { if (it % 2 == 0) 5 else 60 + it % 5 }
        assertTrue(HabitInsights.find(listOf(learn, night)).any { "tercapai, HP larut malam rata-rata" in it.text })
    }

    /** Data acak tidak boleh rutin menghasilkan "hubungan". */
    @Test fun randomDataRarelyProducesLinks() {
        val metrics = listOf(HabitMetric.Social, HabitMetric.Learn, HabitMetric.Journal, HabitMetric.Spending, HabitMetric.Manual)
        val hits = (0 until 200).count { seed ->
            val r = Random(seed)
            val items = metrics.map { m -> progress(habit(m.value, m), 84) { if (m == HabitMetric.Social || m == HabitMetric.Learn) r.nextInt(120) else r.nextInt(5) } }
            HabitInsights.find(items).any { it.kind == InsightKind.Link || it.kind == InsightKind.NextDay }
        }
        println("wawasan palsu dari data acak: $hits/200")
        assertTrue(hits <= 20, "$hits dari 200 kumpulan data acak")
    }

    // ------------------------------------------------------------ saran target

    @Test fun adviceMovesHopelessAndTrivialTargetsTheRightWay() {
        val hopeless = assertNotNull(HabitInsights.advice(progress(habit("a", HabitMetric.Social, 30), 28) { 100 + it }))
        assertTrue(hopeless.target in 105..125)
        val trivial = assertNotNull(HabitInsights.advice(progress(habit("a", HabitMetric.Social, 240), 28) { 60 + it }))
        assertTrue(trivial.target in 70..85)
        val learn = assertNotNull(HabitInsights.advice(progress(habit("a", HabitMetric.Learn, 120), 28) { 20 + it }))
        assertTrue(learn.target in 25..40)
        assertNull(HabitInsights.advice(progress(habit("a", HabitMetric.Social, 60), 28) { if (it % 2 == 0) 50 else 70 })) // sudah pas
        assertNull(HabitInsights.advice(progress(habit("a", HabitMetric.Social, 30), 8) { 100 })) // data belum cukup
        assertNull(HabitInsights.advice(progress(habit("a", HabitMetric.Doomscroll, 0), 28) { 0 })) // nol tidak bisa diperketat
    }

    // ------------------------------------------------------------ pola lokal

    private val m = 60_000L
    private fun use(day: String, pkg: String, hour: Int, minutes: Int) = UsageMath.window(day).first.let { UsageSession(pkg, it + hour * 60 * m, it + (hour * 60 + minutes) * m) }

    @Test fun patternFindsPeakTopAppsAndForecast() {
        val past = (1..10).associate { b -> day(b) to listOf(use(day(b), "ig", 9, 10), use(day(b), "tt", 21, 50), use(day(b), "kerja", 13, 59)) }
        val now = UsageMath.window(today).first + 12 * 60 * m
        val p = assertNotNull(HabitPatterns.of(HabitMetric.Social, past, today, listOf(use(today, "ig", 9, 25)), now, 0, { if (it == "kerja") AppGroup.Other else AppGroup.Social }, { it.uppercase() }))
        assertEquals(listOf("TT" to 83, "IG" to 16), p.apps.map { it.label to it.percent })
        assertTrue(p.peak!!.first <= 21 && p.peak!!.last > 21, "${p.peak}")
        assertEquals(75, p.forecast) // 25 sekarang + 50 yang biasanya masih menyusul
        assertNull(HabitPatterns.of(HabitMetric.Social, past.entries.take(3).associate { it.key to it.value }, today, emptyList(), now, 0, { AppGroup.Social }, { it }))
        assertNull(HabitPatterns.of(HabitMetric.Journal, past, today, emptyList(), now, 0, { AppGroup.Social }, { it }))
    }
}
