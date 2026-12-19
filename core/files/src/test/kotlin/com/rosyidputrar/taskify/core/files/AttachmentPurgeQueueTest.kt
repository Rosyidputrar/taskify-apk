package com.rosyidputrar.taskify.core.files

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AttachmentPurgeQueueTest {
    @Test fun restoreBeforeWindowKeepsFile() = runTest {
        val purged = mutableListOf<String>()
        val queue = AttachmentPurgeQueue<String>(
            scope = this,
            windowMs = 1_000L,
            isStillDeleted = { true },
            purge = { purged += it },
        )
        queue.schedule("a", "a")
        advanceTimeBy(500L)
        assertTrue(queue.cancel("a"), "masih dalam jendela Urungkan → boleh dipulihkan")

        advanceTimeBy(2_000L)
        advanceUntilIdle()
        assertTrue(purged.isEmpty(), "purge tertunda harus dibatalkan oleh restore")
    }

    @Test fun purgeAfterWindowMakesRestoreRefuse() = runTest {
        val purged = mutableListOf<String>()
        val queue = AttachmentPurgeQueue<String>(
            scope = this,
            windowMs = 1_000L,
            isStillDeleted = { true },
            purge = { purged += it },
        )
        queue.schedule("a", "a")
        advanceTimeBy(1_001L)
        advanceUntilIdle()
        assertEquals(listOf("a"), purged)

        assertFalse(queue.cancel("a"), "sudah di-purge → jangan pulihkan baris rusak")
    }

    @Test fun purgeSkipsWhenItemWasRestoredMeanwhile() = runTest {
        val purged = mutableListOf<String>()
        var deleted = true
        val queue = AttachmentPurgeQueue<String>(
            scope = this,
            windowMs = 1_000L,
            isStillDeleted = { deleted },
            purge = { purged += it },
        )
        queue.schedule("a", "a")
        // Restore dari jalur lain (mis. sync) sebelum job sempat jalan.
        deleted = false
        advanceTimeBy(1_001L)
        advanceUntilIdle()
        assertTrue(purged.isEmpty())
        assertTrue(queue.cancel("a"), "belum di-purge → tetap boleh dipulihkan")
    }

    @Test fun clearCancelsPendingPurges() = runTest {
        val purged = mutableListOf<String>()
        val queue = AttachmentPurgeQueue<String>(
            scope = this,
            windowMs = 1_000L,
            isStillDeleted = { true },
            purge = { purged += it },
        )
        queue.schedule("a", "a")
        queue.clear()
        advanceTimeBy(2_000L)
        advanceUntilIdle()
        assertTrue(purged.isEmpty())
    }
}
