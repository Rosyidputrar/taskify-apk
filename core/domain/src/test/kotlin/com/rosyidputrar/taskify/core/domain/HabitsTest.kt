package com.rosyidputrar.taskify.core.domain

import com.rosyidputrar.taskify.core.domain.device.UsageSession
import com.rosyidputrar.taskify.core.domain.habits.AppGroup
import com.rosyidputrar.taskify.core.domain.habits.AppGroups
import com.rosyidputrar.taskify.core.domain.habits.DayStatus
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.domain.habits.HabitEntry
import com.rosyidputrar.taskify.core.domain.habits.HabitGoal
import com.rosyidputrar.taskify.core.domain.habits.HabitMath
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.habits.HabitUsage
import com.rosyidputrar.taskify.core.domain.habits.UsageDay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HabitsTest {
    private val today = "2026-12-22"
    private fun habit(metric: HabitMetric, target: Int = metric.defaultTarget, goal: HabitGoal = metric.defaultGoal, created: String = "2026-12-01") =
        Habit("h", "x", metric, goal, target, createdDay = created)
    private fun e(day: Int, value: Int, device: String = "hp") = HabitEntry("h", "2026-12-%02d".format(day), device, value)
    private fun progress(h: Habit, vararg entries: HabitEntry) = HabitMath.progress(h, today, entries.toList(), emptyMap(), null)

    @Test fun missingUsageDataIsNeverASuccess() {
        val p = progress(habit(HabitMetric.Social), e(20, 30), e(18, 30))
        assertEquals(DayStatus.Unknown, p.days.first { it.day == "2026-12-19" }.status)
        assertEquals(DayStatus.Unknown, p.today.status)
        assertEquals(2, p.streak) // hari tanpa data tidak menambah maupun memutus
        assertEquals(100, p.rate30)
    }

    @Test fun limitForTodayOnlyCountsAfterTheDayEndsButFailsAtOnce() {
        val under = progress(habit(HabitMetric.Social, 60), e(21, 10), e(22, 60))
        assertEquals(DayStatus.Pending, under.today.status)
        assertEquals(1, under.streak)
        val over = progress(habit(HabitMetric.Social, 60), e(21, 10), e(22, 61))
        assertEquals(DayStatus.Missed, over.today.status)
        assertEquals(0, over.streak)
        assertEquals(1, over.best)
    }

    @Test fun twoPhonesAddUpAndManualCorrectionWins() {
        val both = progress(habit(HabitMetric.Social, 60), e(22, 40, "a"), e(22, 30, "b"))
        assertEquals(70, both.today.value)
        val fixed = progress(habit(HabitMetric.Social, 60), e(22, 40, "a"), e(22, 5, HabitEntry.MANUAL))
        assertEquals(5, fixed.today.value)
        assertTrue(fixed.today.manual)
    }

    @Test fun minimumTargetIsPendingUntilReachedToday() {
        val h = habit(HabitMetric.Journal)
        val p = HabitMath.progress(h, today, emptyList(), mapOf("2026-12-20" to 1, "2026-12-21" to 2), since(20))
        assertEquals(DayStatus.Pending, p.today.status)
        assertEquals(2, p.streak)
        assertEquals(DayStatus.Unknown, p.days.first { it.day == "2026-12-19" }.status) // sebelum tulisan pertama
        assertEquals(3, HabitMath.progress(h, today, emptyList(), mapOf("2026-12-20" to 1, "2026-12-21" to 2, today to 1), since(20)).streak)
    }
    private fun since(day: Int) = "2026-12-%02d".format(day)

    @Test fun manualHabitIsNotJudgedBeforeItWasCreated() {
        val p = progress(habit(HabitMetric.Manual, created = "2026-12-21"), e(22, 1, HabitEntry.MANUAL))
        assertEquals(DayStatus.Unknown, p.days.first { it.day == "2026-12-20" }.status)
        assertEquals(DayStatus.Missed, p.days.first { it.day == "2026-12-21" }.status)
        assertEquals(1, p.streak)
    }

    @Test fun keywordsMatchWholeWordsOnly() {
        val k = HabitMath.parseKeywords(" Lari,push  up,, lari ")
        assertEquals(listOf("lari", "push up"), k)
        assertTrue(HabitMath.mentions("Pagi ini LARI 5 km", k))
        assertTrue(HabitMath.mentions("30x push up.", k))
        assertFalse(HabitMath.mentions("pelarian", k))
        assertFalse(HabitMath.mentions("apa saja", emptyList()))
    }

    // ---------------------------------------------------------------- pemakaian HP

    private val min = 60_000L
    private fun s(pkg: String, from: Long, to: Long) = UsageSession(pkg, from * min, to * min)
    private val group: (String) -> AppGroup = { AppGroups.default(it, if (it == "game") "Game" else null) }
    private val ig = "com.instagram.android"
    private val tt = "com.zhiliaoapp.musically"

    @Test fun chatAppsAreNotSocialMediaEvenIfTheSystemSaysSo() {
        assertEquals(AppGroup.Other, AppGroups.default("com.whatsapp", "Sosial"))
        assertEquals(AppGroup.Social, AppGroups.default("app.baru", "Sosial"))
        assertEquals(AppGroup.Social, AppGroups.default(tt, "Video"))
    }

    @Test fun minutesPerGroup() {
        val day = listOf(s(ig, 0, 10), s("game", 10, 40), s("com.whatsapp", 40, 50), s(tt, 60, 65))
        assertEquals(15, HabitUsage.value(HabitMetric.Social, UsageDay(WINDOW, day), group))
        assertEquals(30, HabitUsage.value(HabitMetric.Games, UsageDay(WINDOW, day), group))
        assertEquals(55, HabitUsage.value(HabitMetric.Screen, UsageDay(WINDOW, day), group))
        assertNull(HabitUsage.value(HabitMetric.Journal, UsageDay(WINDOW, day), group))
    }

    @Test fun doomscrollJoinsAppsAndShortBreaksButNotRealPauses() {
        // IG 12 m → balas chat 1 m → TikTok 10 m = satu rentetan 23 m.
        assertEquals(1, HabitUsage.doomscrolls(listOf(s(ig, 0, 12), s("com.whatsapp", 12, 13), s(tt, 13, 23)), group).size)
        assertEquals(0, HabitUsage.doomscrolls(listOf(s(ig, 0, 12), s(tt, 17, 27)), group).size)
        assertEquals(2, HabitUsage.doomscrolls(listOf(s(ig, 0, 20), s(tt, 60, 90)), group).size)
    }

    @Test fun learningAppDuringFocusIsNotCountedTwice() =
        assertEquals(40, HabitUsage.value(HabitMetric.Learn, UsageDay(WINDOW, listOf(s("com.duolingo", 10, 40)), listOf(0L..25 * min)), group))

    @Test fun scrollingPastMidnightIsOneStreakOnTheDayItStarted() {
        val midnight = 1440L
        val before = listOf(s(ig, midnight - 15, midnight))
        val after = listOf(s(ig, midnight, midnight + 15))
        val first = UsageDay(0L until midnight * min, before, around = before + after)
        val second = UsageDay(midnight * min until 2 * midnight * min, after, around = before + after)
        assertEquals(1, HabitUsage.value(HabitMetric.Doomscroll, first, group))
        assertEquals(0, HabitUsage.value(HabitMetric.Doomscroll, second, group))
    }

    @Test fun watchingAFilmIsNotDoomscrolling() =
        assertEquals(0, HabitUsage.value(HabitMetric.Doomscroll, UsageDay(WINDOW, listOf(s("com.netflix.mediaclient", 0, 120))), group))

    @Test fun usageHabitsFollowTheChosenDayStartButWritingUsesTheCalendar() {
        val oneAm = com.rosyidputrar.taskify.core.domain.time.Dates.localDateTimeToMillis("2026-12-22", "01:00")
        assertEquals("2026-12-21", HabitMath.today(HabitMetric.Social, oneAm, 4))
        assertEquals("2026-12-22", HabitMath.today(HabitMetric.Journal, oneAm, 4))
    }

    @Test fun restoredNumbersOnlyFillGaps() {
        val old = HabitEntry.RESTORED + "abc"
        assertEquals(45, progress(habit(HabitMetric.Social), e(22, 45, "baru"), e(22, 45, old)).today.value)
        assertEquals(45, progress(habit(HabitMetric.Social), e(22, 45, old)).today.value)
    }

    @Test fun tooManyKeywordsAreDroppedWhole() {
        val words = (1..60).map { "kata$it" }
        val kept = HabitMath.parseKeywords(HabitMath.joinKeywords(words))
        assertTrue(kept.size in 1 until 60)
        assertEquals(words.take(kept.size), kept)
    }

    private companion object { val WINDOW = 0L until 86_400_000L }
}
