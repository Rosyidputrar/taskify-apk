package com.rosyidputrar.taskify.core.store

import com.powersync.PowerSyncDatabase
import com.powersync.inMemory
import com.rosyidputrar.taskify.core.store.bench.BenchmarkData
import com.rosyidputrar.taskify.core.store.tasks.TaskRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BenchmarkDataTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val db = PowerSyncDatabase.inMemory(TaskifySchema.schema, scope)

    @After fun tearDown() = runBlocking {
        db.close()
        scope.cancel()
    }

    /** Data benchmark valid bagi repository asli (kolom, enum, relasi) dan seeding idempoten-terdeteksi. */
    @Test fun seedsReadableDataForRepositories() = runBlocking {
        assertFalse(BenchmarkData.isSeeded(db))
        val size = BenchmarkData.Size(tasks = 200, journal = 50, notes = 60, transactions = 300, snippets = 10, projects = 3, tags = 10)
        BenchmarkData.seed(db, "2026-12-19", size)
        assertTrue(BenchmarkData.isSeeded(db))

        fun count(table: String) = runBlocking { db.get("SELECT count(*) FROM $table") { it.getLong(0)!! } }
        // 200 tugas induk + (4 dari tiap 10 induk punya 3 subtugas) = 200 + 80 × 3
        assertEquals(440L, count("tasks"))
        assertEquals(50L, count("journal_entries"))
        assertEquals(300L, count("transactions"))
        assertEquals(20L, count("snippet_files"))

        val tasks = TaskRepository(db) { BenchmarkData.USER_ID }
        assertTrue(tasks.watchLists().first().size == 8)
    }
}
