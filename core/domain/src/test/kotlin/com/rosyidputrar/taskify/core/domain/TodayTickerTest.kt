package com.rosyidputrar.taskify.core.domain

import com.rosyidputrar.taskify.core.domain.time.followToday
import com.rosyidputrar.taskify.core.domain.time.todayFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TodayTickerTest {
    /** 23.00 WIB. */
    private val evening = Instant.parse("2026-12-30T16:00:00Z").toEpochMilli()

    @Test fun changesRightAfterMidnight() = runTest {
        assertEquals(listOf("2026-12-30", "2026-12-31"), todayFlow { evening + currentTime }.take(2).toList())
        assertTrue(currentTime in 3_600_000..3_601_000, "$currentTime")
    }

    @Test fun catchesUpWithinAMinuteAfterTheDelayClockStoodStillOvernight() = runTest {
        // HP tidur 8 jam: jam dinding maju, jam `delay` tidak.
        var slept = 0L
        val days = todayFlow { (evening + currentTime + slept).also { slept = 8 * 3_600_000L } }.take(2).toList()
        assertEquals(listOf("2026-12-30", "2026-12-31"), days)
        assertTrue(currentTime <= 60_000, "$currentTime")
    }

    @Test fun onlyTheViewerOfTodayMovesToTheNewDay() {
        assertEquals("2026-12-31", followToday("2026-12-30", was = "2026-12-30", now = "2026-12-31"))
        assertEquals("2026-12-25", followToday("2026-12-25", was = "2026-12-30", now = "2026-12-31"))
    }
}
