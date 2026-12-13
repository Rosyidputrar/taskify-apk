package com.rosyidputrar.taskify.core.store

import com.powersync.PowerSyncDatabase
import com.powersync.inMemory
import com.rosyidputrar.taskify.core.store.files.AttachmentRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import kotlin.test.Test
import kotlin.test.assertEquals

class AttachmentRepositoryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val db: PowerSyncDatabase = PowerSyncDatabase.inMemory(TaskifySchema.schema, scope)
    private val user = "user-1"
    private val files = AttachmentRepository(db, users = { user })

    @After fun tearDown() = runBlocking {
        db.close()
        scope.cancel()
    }

    private suspend fun insert(id: String, storageKey: String?, sizeBytes: Long, deletedAt: String? = null) {
        db.execute(
            """INSERT INTO attachments (id, user_id, created_at, updated_at, entity_type, entity_id, storage_key,
                  file_name, size_bytes, status, uploaded_at, deleted_at)
               VALUES (?, ?, '2026-01-01T00:00:00.000Z', '2026-01-01T00:00:00.000Z', 'task', 't1', ?, 'f.bin', ?,
                  'uploaded', '2026-01-01T00:05:00.000Z', ?)""",
            listOf(id, user, storageKey, sizeBytes, deletedAt),
        )
    }

    @Test fun usageCountsSharedStorageKeyOnce() = runBlocking {
        insert("a", "shared", 1_000)
        insert("b", "shared", 1_000)
        insert("c", "other", 250)
        insert("d", "deleted", 500, deletedAt = "2026-01-02T00:00:00.000Z")

        val usage = files.watchUsage().first()
        assertEquals(1_250, usage.bytes, "ukuran objek yang dipakai dua baris dihitung sekali")
        assertEquals(2, usage.files, "satu objek bersama dihitung satu file")
        assertEquals(3, usage.rows, "jumlah baris hidup tetap informatif")

        files.remove("b")
        assertEquals(1_250, files.watchUsage().first().bytes, "baris lain masih memakai objek yang sama")
        assertEquals(2, files.watchUsage().first().files)
        assertEquals(2, files.watchUsage().first().rows)
        files.remove("a")
        assertEquals(250, files.watchUsage().first().bytes)
        assertEquals(1, files.watchUsage().first().files)
        assertEquals(1, files.watchUsage().first().rows)
    }

    @Test fun usageCountsRowsWithoutStorageKeySeparately() = runBlocking {
        insert("a", null, 100)
        insert("b", null, 25)
        insert("c", "key", 50)
        insert("d", "", 5)
        val usage = files.watchUsage().first()
        assertEquals(180, usage.bytes)
        assertEquals(4, usage.files)
        assertEquals(4, usage.rows)
    }

    @Test fun liveCountByStorageKeyIgnoresDeletedRows() = runBlocking {
        insert("a", "shared", 10)
        insert("b", "shared", 10)
        insert("c", "shared", 10, deletedAt = "2026-01-02T00:00:00.000Z")

        assertEquals(2, files.liveCountByStorageKey("shared"))
        files.remove("a")
        assertEquals(1, files.liveCountByStorageKey("shared"))
        files.remove("b")
        assertEquals(0, files.liveCountByStorageKey("shared"))
        assertEquals(0, files.liveCountByStorageKey("tidak-ada"))
    }
}
