package com.rosyidputrar.taskify.core.files

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Fallback `content://` tanpa SIZE: salin sambil hitung, dengan batas ukuran. */
class UploadSizeLimitTest {
    @Test fun copiesAndCountsExactly() {
        val payload = ByteArray(1234) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        val result = copyWithSizeLimit(ByteArrayInputStream(payload), out, cap = 10_000)
        assertEquals(SizeCopyResult.Copied(1234), result)
        assertEquals(1234, out.size())
    }

    @Test fun stopsAtCapAndReportsTooLarge() {
        val out = ByteArrayOutputStream()
        val result = copyWithSizeLimit(ByteArrayInputStream(ByteArray(101)), out, cap = 100)
        assertIs<SizeCopyResult.TooLarge>(result)
        // Salinan parsial tidak boleh dianggap berkas lengkap: pemanggil membuangnya.
        assertEquals(0, out.size())
    }

    @Test fun exactCapIsAllowed() {
        val out = ByteArrayOutputStream()
        assertEquals(SizeCopyResult.Copied(100), copyWithSizeLimit(ByteArrayInputStream(ByteArray(100)), out, cap = 100))
    }
}
