package com.rosyidputrar.taskify.core.files

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AttachmentPurgeQueueTest {
    private fun queue(
        scope: kotlinx.coroutines.CoroutineScope,
        purged: MutableList<String>,
        deleted: () -> Boolean = { true },
        onPurge: (suspend (String) -> Boolean)? = null,
    ) = AttachmentPurgeQueue<String>(
        scope = scope,
        windowMs = 1_000L,
        isStillDeleted = { deleted() },
        purge = { onPurge?.invoke(it) ?: run { purged += it; true } },
    )

    @Test fun restoreBeforeWindowKeepsFile() = runTest {
        val purged = mutableListOf<String>()
        val q = queue(this, purged)
        q.schedule("a", "a")
        advanceTimeBy(500L)
        assertTrue(q.cancel("a"), "masih dalam jendela Urungkan → boleh dipulihkan")

        advanceTimeBy(2_000L)
        advanceUntilIdle()
        assertTrue(purged.isEmpty(), "purge tertunda harus dibatalkan oleh restore")
    }

    @Test fun purgeAfterWindowMakesRestoreRefuse() = runTest {
        val purged = mutableListOf<String>()
        val q = queue(this, purged)
        q.schedule("a", "a")
        advanceTimeBy(1_001L)
        advanceUntilIdle()
        assertEquals(listOf("a"), purged)

        assertFalse(q.cancel("a"), "sudah di-purge → jangan pulihkan baris rusak")
    }

    @Test fun purgeSkipsWhenItemWasRestoredMeanwhile() = runTest {
        val purged = mutableListOf<String>()
        var deleted = true
        val q = queue(this, purged, deleted = { deleted })
        q.schedule("a", "a")
        // Restore dari jalur lain (mis. sync) sebelum job sempat jalan.
        deleted = false
        advanceTimeBy(1_001L)
        advanceUntilIdle()
        assertTrue(purged.isEmpty())
        assertTrue(q.cancel("a"), "belum di-purge → tetap boleh dipulihkan")
    }

    @Test fun clearCancelsPendingPurges() = runTest {
        val purged = mutableListOf<String>()
        val q = queue(this, purged)
        q.schedule("a", "a")
        q.clear()
        advanceTimeBy(2_000L)
        advanceUntilIdle()
        assertTrue(purged.isEmpty())
    }

    /** H-02: purge sedang berjalan → cancel harus ditolak, bukan berhasil palsu. */
    @Test fun cancelDuringRunningPurgeIsRefused() = runTest {
        val purged = mutableListOf<String>()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val q = queue(this, purged, onPurge = { started.complete(Unit); release.await(); purged += it; true })
        q.schedule("a", "a")
        advanceTimeBy(1_001L)
        runCurrent() // purge mulai dan tertahan di release
        assertTrue(started.isCompleted, "purge sudah mulai")

        assertFalse(q.cancel("a"), "cancel saat purge berjalan harus ditolak")
        release.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("a"), purged)
        assertFalse(q.cancel("a"), "setelah purge selesai tetap ditolak")
    }

    @Test fun failedPurgeAllowsRetryAndRestore() = runTest {
        val purged = mutableListOf<String>()
        val q = queue(this, purged, onPurge = { false })
        q.schedule("a", "a")
        advanceTimeBy(1_001L)
        advanceUntilIdle()
        assertTrue(purged.isEmpty(), "purge yang tidak menghapus baris bukan purge sukses")
        assertTrue(q.cancel("a"), "baris masih ada → boleh dipulihkan")
    }

    @Test fun purgeNowMarksPurgedAndRefusesRestore() = runTest {
        val purged = mutableListOf<String>()
        val q = queue(this, purged)
        q.schedule("a", "a")
        assertTrue(q.purgeNow("a", "a"))
        assertEquals(listOf("a"), purged)
        assertFalse(q.cancel("a"))
    }
}
