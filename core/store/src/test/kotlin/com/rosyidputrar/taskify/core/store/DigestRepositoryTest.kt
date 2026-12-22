package com.rosyidputrar.taskify.core.store

import com.powersync.PowerSyncDatabase
import com.powersync.inMemory
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.cross.DigestRepository
import com.rosyidputrar.taskify.core.store.finance.FinanceRepository
import com.rosyidputrar.taskify.core.store.habits.HabitDraft
import com.rosyidputrar.taskify.core.store.habits.HabitRepository
import com.rosyidputrar.taskify.core.store.home.HomeRepository
import com.rosyidputrar.taskify.core.store.review.ReviewRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DigestRepositoryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val db = PowerSyncDatabase.inMemory(TaskifySchema.schema, scope)
    private val me = "00000000-0000-7000-8000-000000000900"
    private val habits = HabitRepository(db) { me }
    private val repo = DigestRepository(HomeRepository(db), FinanceRepository(db) { me }, habits, ReviewRepository(db))
    @After fun tearDown() = runBlocking { db.close(); scope.cancel() }

    private suspend fun task(id: String, title: String, due: String, status: String = "todo", completed: String? = null, time: String? = null) = db.execute(
        "INSERT INTO tasks (id, user_id, created_at, updated_at, title, status, priority, position, due_date, due_time, completed_at) VALUES (?,'u','2026-12-01T00:00:00.000Z','x',?,?,0,0,?,?,?)",
        listOf(id, title, status, due, time, completed),
    )

    @Test fun morningCountsOnlyWhatIsStillOpen() = runBlocking {
        val now = Dates.localDateTimeToMillis("2026-12-23", "07:00")
        assertNull(repo.morning(now, 4))
        task("a", "Kirim laporan", "2026-12-23", time = "09:00:00")
        task("b", "Sudah beres", "2026-12-23", status = "done", completed = "2026-12-22T23:00:00.000Z")
        task("c", "Telat", "2026-12-20")
        task("d", "Batal", "2026-12-23", status = "cancelled")
        val d = repo.morning(now, 4)!!
        assertEquals("1 tugas, 1 tugas terlambat", d.summary)
        assertEquals("Tugas: 09:00 Kirim laporan", d.lines.first())
    }

    @Test fun eveningOffersOnlyManualHabitsForTickingAndEndsWhenDone() = runBlocking {
        val now = System.currentTimeMillis()
        val read = habits.save(null, HabitDraft("Baca", HabitMetric.Manual))
        habits.save(null, HabitDraft("Jurnal", HabitMetric.Journal))
        val d = repo.evening(now, 0)!!
        assertEquals("2 belum tercapai", d.digest.summary)
        assertEquals(listOf(read), d.manual.map { it.habit.id })
        habits.setManual(read, d.manual.single().today.day, 1)
        assertEquals(listOf("Jurnal: 0 kali dari 1 kali"), repo.evening(now, 0)!!.digest.lines)
    }

    @Test fun weeklyDescribesTheWeekThatEndedEvenWhenLate() = runBlocking {
        val due = Dates.localDateTimeToMillis("2026-12-21", "07:30") // Senin
        task("a", "Minggu lalu", "2026-12-18", status = "done", completed = "2026-12-18T03:00:00.000Z")
        task("b", "Senin ini", "2026-12-21", status = "done", completed = "2026-12-21T01:00:00.000Z")
        task("c", "Dua minggu lalu", "2026-12-08", status = "done", completed = "2026-12-08T03:00:00.000Z")
        val d = repo.weekly(due, due + 20 * 3_600_000L, 4)!!
        assertEquals("Tugas selesai: 1 (sebelumnya 1)", d.lines.first())
    }
}
