package com.rosyidputrar.taskify.core.files

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ZipReaderLimitTest {
    private val dir = createTempDirectory("zip-limit").toFile()

    private fun zip(name: String, content: ByteArray): File {
        val file = File(dir, "arsip.zip")
        ZipOutputStream(file.outputStream()).use { out ->
            out.putNextEntry(ZipEntry(name))
            out.write(content)
            out.closeEntry()
        }
        return file
    }

    @Test fun extractMenolakEntriMelebihiBatasDanMenghapusTargetParsial() {
        val zip = zip("a.txt", ByteArray(64) { 'a'.code.toByte() })
        val target = File(dir, "out-a.txt")
        assertFalse(ZipReader.extract(zip, "a.txt", target, maxBytes = 16))
        assertFalse(target.exists())
    }

    @Test fun extractDiBawahBatasTetapBerhasil() {
        val zip = zip("b.txt", ByteArray(64) { 'b'.code.toByte() })
        val target = File(dir, "out-b.txt")
        assertTrue(ZipReader.extract(zip, "b.txt", target, maxBytes = 128))
        assertTrue(target.exists())
        assertTrue(target.length() == 64L)
    }
}
