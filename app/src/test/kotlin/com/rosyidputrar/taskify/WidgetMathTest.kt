package com.rosyidputrar.taskify

import com.rosyidputrar.taskify.core.domain.finance.BudgetStatus
import com.rosyidputrar.taskify.core.domain.finance.Recurring
import com.rosyidputrar.taskify.core.domain.finance.TxKind
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.domain.habits.HabitEntry
import com.rosyidputrar.taskify.core.domain.habits.HabitGoal
import com.rosyidputrar.taskify.core.domain.habits.HabitMath
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.notes.Note
import com.rosyidputrar.taskify.core.domain.tasks.Task
import com.rosyidputrar.taskify.core.domain.tasks.TaskStatus
import com.rosyidputrar.taskify.widget.HabitCell
import com.rosyidputrar.taskify.widget.NoteData
import com.rosyidputrar.taskify.widget.WidgetMath
import com.rosyidputrar.taskify.widget.WidgetState
import com.rosyidputrar.taskify.widget.asWidgetState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class WidgetMathTest {
    private val today = "2026-12-24" // Kamis

    private fun task(id: String, due: String = today) = Task(
        id = id, userId = "u", listId = null, parentId = null, seriesId = null, title = "Rahasia $id", notes = null, status = TaskStatus.Todo, priority = 0,
        dueDate = due, dueTime = null, remindAt = null, rrule = null, completedAt = null, position = 0.0, createdAt = "", updatedAt = "", deletedAt = null,
    )
    private fun bill(id: String, next: String?, kind: TxKind = TxKind.Expense, auto: Boolean = false, active: Boolean = true) =
        Recurring(id, kind, 350_000, "w", null, null, id, null, "FREQ=MONTHLY", "2026-01-01", null, next, auto, active)
    private fun budget(category: String?, amount: Long, spent: Long) = BudgetStatus(category ?: "all", category, amount, 80, "2026-12-01", null, "x", null, null, spent)

    @Test fun failureIsNotShownAsAnEmptyDay() = runBlocking<Unit> {
        assertEquals(WidgetState.Failed, flow<Int> { error("db rusak") }.asWidgetState().first())
        assertEquals(WidgetState.Ready(1), flowOf(1).asWidgetState().first())
    }

    @Test fun lockedDataCarriesNoContent() {
        val t = WidgetMath.today(today, true, listOf(task("a"), task("b")), setOf(today), listOf(bill("Listrik", today)))
        assertEquals(2, t.count); assertTrue(t.tasks.isEmpty()); assertNull(t.bill); assertFalse("Rahasia" in t.toString())
        val h = WidgetMath.habits(today, true, listOf(HabitMath.progress(Habit("h", "Rahasia", HabitMetric.Manual, HabitGoal.AtLeast, 1, createdDay = today), today, emptyList(), emptyMap(), null)))
        assertEquals(1, h.total); assertFalse("Rahasia" in h.toString())
        assertTrue(WidgetMath.finance(locked = true, hide = false, budgets = emptyList(), monthExpense = 5).hidden)
    }

    @Test fun nearestManualBillWithinAWeek() {
        fun pick(vararg b: Recurring) = WidgetMath.today(today, false, emptyList(), emptySet(), b.toList()).bill?.title
        assertEquals("dekat", pick(bill("jauh", "2026-12-30"), bill("dekat", "2026-12-25")))
        assertNull(pick(bill("terlalu jauh", "2027-01-05"), bill("otomatis", today, auto = true), bill("mati", today, active = false), bill("gaji", today, kind = TxKind.Income), bill("selesai", null)))
        assertEquals(listOf("Terlambat", "Hari ini", "Besok", "28 Des"), listOf("2026-12-20", today, "2026-12-25", "2026-12-28").map { WidgetMath.dayLabel(it, today) })
    }

    @Test fun habitWeekRunsMondayToSunday() {
        val habit = Habit("h", "Minum air", HabitMetric.Manual, HabitGoal.AtLeast, 1, createdDay = "2026-12-01")
        val entries = listOf("2026-12-20", "2026-12-21", "2026-12-23").map { HabitEntry("h", it, HabitEntry.MANUAL, 1) }
        val row = WidgetMath.habits(today, false, listOf(HabitMath.progress(habit, today, entries, emptyMap(), null))).rows.single()
        assertEquals(listOf(HabitCell.Met, HabitCell.Missed, HabitCell.Met, HabitCell.Today, HabitCell.Empty, HabitCell.Empty, HabitCell.Empty), row.week)
        assertTrue(row.manual); assertFalse(row.doneToday)
        assertEquals("2026-12-21", WidgetMath.monday(today)); assertEquals("2026-12-21", WidgetMath.monday("2026-12-27")); assertEquals("2026-12-21", WidgetMath.monday("2026-12-21"))
    }

    @Test fun overallBudgetWinsOverCategories() {
        val both = WidgetMath.finance(false, false, listOf(budget("makan", 1_000, 900), budget(null, 4_000, 2_800)), 2_800)
        assertEquals(1_200, both.left); assertEquals(70, both.percent)
        assertEquals(-50, WidgetMath.finance(false, false, listOf(budget("a", 100, 200), budget("b", 100, 50)), 999).left)
        val none = WidgetMath.finance(false, true, emptyList(), 999)
        assertNull(none.left); assertNull(none.percent); assertEquals(999, none.spent); assertTrue(none.hidden)
    }

    @Test fun noteNeverShowsLockedOrDeleted() {
        val n = Note("n", null, " Belanja ", "- [ ] **Cokelat**\n- Kado", false, "", "")
        assertEquals("Belanja", (WidgetMath.note(n) as NoteData.Shown).title); assertFalse("**" in (WidgetMath.note(n) as NoteData.Shown).text)
        assertTrue("Cokelat" in (WidgetMath.note(n.copy(title = null)) as NoteData.Shown).title)
        for (bad in listOf(null, n.copy(enc = "k.x"), n.copy(deletedAt = "x"))) assertEquals(NoteData.Missing, WidgetMath.note(bad))
    }

    @Test fun clockAndCount() {
        assertEquals("25:00", WidgetMath.clock(25 * 60_000L)); assertEquals("00:01", WidgetMath.clock(400)); assertEquals("00:00", WidgetMath.clock(0))
        assertEquals("29", WidgetMath.count(29)); assertEquals("30+", WidgetMath.count(30))
    }
}
