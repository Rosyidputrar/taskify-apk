package com.rosyidputrar.taskify.feature.calendar

import com.rosyidputrar.taskify.core.domain.calendar.DayActivity
import com.rosyidputrar.taskify.core.domain.calendar.describeActivity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CalendarQuickAddTest {
    private val today = "2026-10-07"
    private val selected = "2026-10-12"

    @Test fun usesSelectedDateAsDefault() {
        val result = calendarQuickAdd("Bayar listrik", today, selected)
        assertEquals("Bayar listrik", result.task.title)
        assertEquals(selected, result.task.dueDate)
        assertNull(result.task.remindAt, "tanpa pemicu tidak memasang pengingat")
    }

    @Test fun reminderTriggerCreatesRemindAtFromSelectedDate() {
        // Di Kalender, "ingatkan …" tanpa tanggal eksplisit memakai hari yang sedang dipilih.
        val result = calendarQuickAdd("Ingatkan bayar listrik", today, selected)
        assertEquals("bayar listrik", result.task.title)
        assertEquals(selected, result.task.dueDate)
        assertEquals("2026-10-12T02:00:00.000Z", result.task.remindAt)
    }

    @Test fun explicitDateAndTimeStillWin() {
        val result = calendarQuickAdd("Ingatkan rapat besok jam 14:30", today, selected)
        assertEquals("2026-10-08", result.task.dueDate)
        assertEquals("14:30", result.task.dueTime)
        assertEquals("2026-10-08T07:30:00.000Z", result.task.remindAt)
    }

    @Test fun tagsAreCarriedForSaving() {
        val result = calendarQuickAdd("Belanja #rumah", today, selected)
        assertEquals(listOf("rumah"), result.tags)
    }

    @Test fun daySummaryFollowsVisibleLegend() {
        val day = DayActivity(tasks = 3, tasksDone = 1, journal = 1, mood = 4, notes = 2, expense = 50_000, transactions = 1, vault = 1)
        val filtered = visibleActivity(day, setOf(CalendarKind.Tasks))
        assertEquals(3, filtered.tasks)
        assertEquals(0, filtered.notes)
        assertEquals(0, filtered.transactions)
        assertEquals("3 tugas (1 selesai)", describeActivity(filtered))
        assertEquals("", describeActivity(visibleActivity(day, emptySet())))
    }
}
