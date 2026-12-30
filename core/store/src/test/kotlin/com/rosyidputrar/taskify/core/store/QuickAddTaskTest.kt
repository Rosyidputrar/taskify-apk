package com.rosyidputrar.taskify.core.store

import com.rosyidputrar.taskify.core.domain.tasks.parseQuickAdd
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.tasks.addedMessage
import com.rosyidputrar.taskify.core.store.tasks.toNewTask
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class QuickAddTaskTest {
    private val today = "2026-12-29"
    private val noon = Dates.parseTimestampMillis("2026-12-29T05:00:00Z")!! // 12.00 WIB

    @Test fun reminderSurvivesQuickAdd() {
        val task = parseQuickAdd("ingatkan bayar listrik besok jam 9 !2", today).toNewTask()
        assertEquals("bayar listrik", task.title)
        assertEquals(2, task.priority)
        assertEquals("2026-12-30T02:00:00.000Z", task.remindAt)
        assertEquals("Tugas & pengingat ditambahkan", task.addedMessage(noon))
    }

    /** Beranda & Kalender mengisi tanggal sendiri bila teksnya tanpa tanggal; pengingatnya ikut tanggal itu. */
    @Test fun reminderUsesTheDateOfTheScreen() {
        val task = parseQuickAdd("ingatkan bayar listrik jam 9", today).toNewTask(dueDate = "2027-01-02")
        assertEquals("2027-01-02", task.dueDate)
        assertEquals("2027-01-02T02:00:00.000Z", task.remindAt)
    }

    @Test fun pastReminderIsNotPromised() {
        val task = parseQuickAdd("ingatkan bayar listrik jam 9", today).toNewTask(dueDate = today)
        assertEquals("Tugas ditambahkan, tetapi jam pengingatnya sudah lewat", task.addedMessage(noon))
    }

    @Test fun plainTaskHasNoReminder() {
        val task = parseQuickAdd("bayar listrik besok", today).toNewTask()
        assertNull(task.remindAt)
        assertEquals("Tugas ditambahkan", task.addedMessage(noon))
    }
}
