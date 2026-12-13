package com.rosyidputrar.taskify.feature.tasks

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Ketukan notifikasi/widget kedua pada tugas yang sama harus membuka sheet lagi. */
class TaskDetailRequestTest {
    @Test fun everyNewNonceOpensTheSameTaskAgain() {
        var handled: Long? = null

        val first = detailToOpen("t1", nonce = 10, handledNonce = handled)
        handled = 10
        val second = detailToOpen("t1", nonce = 11, handledNonce = handled)
        handled = 11

        assertEquals("t1", first)
        assertEquals("t1", second)
    }

    @Test fun rotationDoesNotReopenADismissedSheet() {
        // Nonce yang sama (dipulihkan setelah rotasi) tidak membuka ulang sheet.
        assertNull(detailToOpen("t1", nonce = 10, handledNonce = 10))
    }

    @Test fun firstOpenAndNoTaskAreHandled() {
        assertEquals("t1", detailToOpen("t1", nonce = 0, handledNonce = null))
        assertNull(detailToOpen(null, nonce = 0, handledNonce = null))
    }
}
