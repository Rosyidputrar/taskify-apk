package com.rosyidputrar.taskify.core.data

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 413/414 bukan error sementara: kalau dicoba ulang selamanya, transaksi terdepan antrean upload
 * menahan semua perubahan berikutnya. Setelah percobaan wajar baris itu harus dianggap fatal.
 */
class UploadSizePolicyTest {

    @Test fun httpPayloadAndUriLimitsAreRecognized() {
        assertEquals("413", payloadLimitCode(413))
        assertEquals("414", payloadLimitCode(414))
        assertEquals(null, payloadLimitCode(400))
        assertEquals(null, payloadLimitCode(null))
        assertTrue(isPayloadLimitCode("413"))
        assertTrue(isPayloadLimitCode("414"))
        assertFalse(isPayloadLimitCode("23514"))
        assertFalse(isPayloadLimitCode(null))
    }

    @Test fun statusIsKeptWhenPostgrestExceptionHasNoFriendlyCode() {
        assertEquals("413", classifyUploadFailure(413, null, "payload too large").code)
        assertEquals("414", classifyUploadFailure(414, "PGRST999", "URI too long").code)
        // Error biasa tetap memakai kode PostgREST-nya.
        assertEquals("23514", classifyUploadFailure(400, "23514", "check").code)
    }

    @Test fun sizeLimitBecomesFatalAfterThreeAttempts() {
        val tracker = PayloadLimitTracker(maxAttempts = 3)
        assertFalse(tracker.recordFailure("tx-1"), "percobaan 1 masih retry")
        assertFalse(tracker.recordFailure("tx-1"), "percobaan 2 masih retry")
        assertTrue(tracker.recordFailure("tx-1"), "percobaan 3 → pindahkan ke upload_errors")
        // Transaksi berikutnya mulai dari nol lagi.
        assertFalse(tracker.recordFailure("tx-2"))
    }
}
