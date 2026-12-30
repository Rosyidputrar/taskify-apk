package com.rosyidputrar.taskify.core.files

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CopyLimitTest {
    private val dir = createTempDirectory("batas").toFile()
    private val target = File(dir, "hasil")

    /** Berkas "tak berujung": penyalinan harus berhenti di batas, bukan setelah semuanya terbaca. */
    @Test fun copyStopsAtTheLimitAndLeavesNothing() {
        var read = 0L
        val endless = object : java.io.InputStream() {
            override fun read() = 0
            override fun read(b: ByteArray, off: Int, len: Int) = len.also { read += it }
        }
        assertFailsWith<FileTransferException> { FilePrep.copyLimited(endless, target, 1_000_000) { FilePrep.tooLarge() } }
        assertTrue(read < 1_100_000)
        assertFalse(target.exists())
    }

    @Test fun exactLimitIsAccepted() {
        FilePrep.copyLimited(ByteArray(1_000).inputStream(), target, 1_000) { FilePrep.tooLarge() }
        assertEquals(1_000, target.length())
    }

    @Test fun zipEntryThatExpandsTooMuchIsRefused() {
        val zip = File(dir, "a.zip")
        ZipOutputStream(zip.outputStream()).use { it.putNextEntry(ZipEntry("besar.txt")); it.write(ByteArray(200_000)); it.closeEntry() }
        assertTrue(zip.length() < 2_000)
        assertFailsWith<FileTransferException> { ZipReader.extract(zip, "besar.txt", target, maxBytes = 100_000) }
        assertFalse(target.exists())
        assertTrue(ZipReader.extract(zip, "besar.txt", target))
        assertFalse(ZipReader.extract(zip, "tidak-ada.txt", target))
    }
}
