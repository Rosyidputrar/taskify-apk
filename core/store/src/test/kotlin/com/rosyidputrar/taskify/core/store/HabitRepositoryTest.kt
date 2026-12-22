package com.rosyidputrar.taskify.core.store

import com.powersync.PowerSyncDatabase
import com.powersync.inMemory
import com.rosyidputrar.taskify.core.domain.habits.HabitEntry
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.habits.HabitSchedule
import com.rosyidputrar.taskify.core.store.habits.HabitDraft
import com.rosyidputrar.taskify.core.store.habits.HabitRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HabitRepositoryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val db = PowerSyncDatabase.inMemory(TaskifySchema.schema, scope)
    private val me = "00000000-0000-7000-8000-000000000900"
    private val repo = HabitRepository(db) { me }
    @After fun tearDown() = runBlocking { db.close(); scope.cancel() }

    private suspend fun uploads() = db.get("SELECT count(*) FROM ps_crud") { it.getLong(0)!! }
    private suspend fun habit(metric: HabitMetric, words: List<String> = emptyList()) =
        repo.save(null, HabitDraft("Uji", metric, keywords = words)).let { id -> repo.habits().first { it.id == id } }

    @Test fun unchangedUsageIsNotUploadedAgain() = runBlocking {
        val h = habit(HabitMetric.Social)
        repo.putUsage("hp", listOf(HabitEntry(h.id, "2026-12-22", "hp", 30)))
        val before = uploads()
        repo.putUsage("hp", listOf(HabitEntry(h.id, "2026-12-22", "hp", 30)))
        assertEquals(before, uploads())
        repo.putUsage("hp", listOf(HabitEntry(h.id, "2026-12-22", "hp", 45)))
        assertEquals(before + 1, uploads())
        assertEquals(listOf(45), repo.entries("2026-12-01").map { it.value })
    }

    @Test fun manualValueCanBeSetClearedAndSetAgain() = runBlocking {
        val h = habit(HabitMetric.Manual)
        repo.setManual(h.id, "2026-12-22", 1)
        repo.setManual(h.id, "2026-12-22", null)
        assertTrue(repo.entries("2026-12-01").isEmpty())
        repo.setManual(h.id, "2026-12-22", 2)
        assertEquals(listOf(HabitEntry(h.id, "2026-12-22", HabitEntry.MANUAL, 2)), repo.entries("2026-12-01"))
        assertEquals(1, db.get("SELECT count(*) FROM habit_days") { it.getLong(0)!! })
    }

    /** Id tetap membuat server membuang isian HP kedua sebagai duplikat tanpa pesan. */
    @Test fun manualRowsFromTwoOfflinePhonesDoNotCollide() = runBlocking {
        val h = habit(HabitMetric.Manual)
        suspend fun id(): String { repo.setManual(h.id, "2026-12-22", 1); return db.get("SELECT id FROM habit_days") { it.getString(0)!! }.also { db.execute("DELETE FROM habit_days") } }
        assertTrue(id() != id())
    }

    @Test fun withdrawnUsageDisappears() = runBlocking {
        val h = habit(HabitMetric.Social)
        repo.putUsage("hp", listOf(HabitEntry(h.id, "2026-12-21", "hp", 5), HabitEntry(h.id, "2026-12-22", "hp", 6)))
        repo.dropUsage("hp", listOf(h.id to "2026-12-21"))
        assertEquals(listOf("2026-12-22"), repo.entries("2026-12-01").map { it.day })
    }

    @Test fun changingTheSourceDropsOldNumbersButRenamingKeepsThem() = runBlocking {
        val h = habit(HabitMetric.Social)
        repo.putUsage("hp", listOf(HabitEntry(h.id, "2026-12-22", "hp", 30)))
        repo.save(h.id, HabitDraft("Nama baru", HabitMetric.Social))
        assertEquals(1, repo.entries("2026-12-01").size)
        repo.save(h.id, HabitDraft("Nama baru", HabitMetric.Games))
        assertTrue(repo.entries("2026-12-01").isEmpty())
    }

    @Test fun contentIsCountedFromJournalTasksAndNotes() = runBlocking {
        suspend fun put(table: String, vararg c: Pair<String, Any?>) =
            db.execute("INSERT INTO $table (id, user_id, created_at, updated_at, ${c.joinToString { it.first }}) VALUES (uuid(), '$me', '2026-12-20T18:00:00.000Z', '2026-12-20T18:00:00.000Z', ${c.joinToString { "?" }})", c.map { it.second })
        put("journal_entries", "entry_date" to "2026-12-20", "title" to "Pagi", "content" to "Lari 5 km")
        put("journal_entries", "entry_date" to "2026-12-20", "title" to "Malam", "content" to "pelarian")
        put("journal_entries", "entry_date" to "2026-12-21", "title" to "Hapus", "content" to "lari", "deleted_at" to "2026-12-21T00:00:00.000Z")
        // Selesai 21 Des 01.00 WIB walau masih 20 Des di UTC.
        put("tasks", "title" to "Lari sore", "status" to "done", "completed_at" to "2026-12-20T18:00:00.000Z")
        put("tasks", "title" to "Lari besok", "status" to "todo")
        put("notes", "title" to "Rencana 100% lari", "content" to "")
        suspend fun counts(m: HabitMetric, words: List<String> = emptyList()) = repo.watchContent(habit(m, words), "2026-12-01").first()
        assertEquals(mapOf("2026-12-20" to 2), counts(HabitMetric.Journal).byDay)
        assertEquals("2026-12-20", counts(HabitMetric.Journal).since)
        assertEquals(mapOf("2026-12-21" to 1), counts(HabitMetric.Tasks).byDay)
        assertEquals(mapOf("2026-12-21" to 1), counts(HabitMetric.Notes).byDay)
        assertEquals(mapOf("2026-12-20" to 1, "2026-12-21" to 2), counts(HabitMetric.Mention, listOf("lari")).byDay)
        assertEquals(emptyMap(), counts(HabitMetric.Mention, listOf("%")).byDay.filterKeys { it != "2026-12-21" })
        assertEquals(emptyMap(), counts(HabitMetric.Mention).byDay)
    }

    @Test fun scheduleIsStoredAndOldRowsMeanEveryDay() = runBlocking {
        repo.save(null, HabitDraft("Gym", HabitMetric.Manual, schedule = HabitSchedule(perWeek = 3)))
        db.execute("INSERT INTO habits (id, user_id, name, metric, goal, target, created_at) VALUES (uuid(), '$me', 'Lama', 'manual', 'min', 1, '2026-12-20T18:00:00.000Z')")
        assertEquals(mapOf("Gym" to HabitSchedule(perWeek = 3), "Lama" to HabitSchedule()), repo.habits().associate { it.name to it.schedule })
    }

    @Test fun journalWordsMoodAndSpending() = runBlocking {
        suspend fun journal(day: String, content: String, mood: Int?, enc: String?) = db.execute(
            "INSERT INTO journal_entries (id, user_id, entry_date, content, mood, enc, created_at) VALUES (uuid(), '$me', ?, ?, ?, ?, '2026-12-20T18:00:00.000Z')", listOf(day, content, mood, enc))
        journal("2026-12-20", "- [ ] Hari ini **lari** pagi", 4, null)
        journal("2026-12-20", "dua kata", 2, null)
        journal("2026-12-21", "", null, "terkunci")
        val words = repo.watchContent(habit(HabitMetric.Words), "2026-12-01").first()
        assertEquals(mapOf("2026-12-20" to 6, "2026-12-21" to 0), words.byDay)
        assertEquals(setOf("2026-12-21"), words.blind)
        assertEquals(mapOf("2026-12-20" to 3.0), repo.watchMood("2026-12-01").first())
        listOf("expense" to "2026-12-20", "expense" to "2026-12-20", "income" to "2026-12-20").forEach { (k, d) ->
            db.execute("INSERT INTO transactions (id, user_id, kind, amount, occurred_on, created_at) VALUES (uuid(), '$me', ?, 1, ?, '2026-12-20T18:00:00.000Z')", listOf(k, d))
        }
        assertEquals(mapOf("2026-12-20" to 2), repo.watchContent(habit(HabitMetric.Spending), "2026-12-01").first().byDay)
    }

    @Test fun unknownSourceFromNewerAppIsSkipped() = runBlocking {
        db.execute("INSERT INTO habits (id, user_id, name, metric, goal, target, created_at) VALUES (uuid(), '$me', 'x', 'masa_depan', 'min', 1, '2026-12-20T18:00:00.000Z')")
        assertTrue(repo.habits().isEmpty())
    }

    @Test fun focusRangeEndsWhenTheSessionEnded() = runBlocking {
        db.execute("INSERT INTO focus_sessions (id, day, started_at, ended_at, minutes) VALUES ('f', '2026-12-22', 'x', ?, 25)", listOf(com.rosyidputrar.taskify.core.domain.time.Dates.millisToIso(10_000_000)))
        assertEquals(listOf(8_500_000L..10_000_000L), repo.focus("2026-12-22"))
    }
}
