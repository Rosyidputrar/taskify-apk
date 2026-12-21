package com.rosyidputrar.taskify.core.designsystem.theme

import java.io.File
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Semua font aplikasi harus STATIS (tanpa tabel `fvar`). Variable font + `FontVariation` diabaikan
 * sebagian ROM (HyperOS Android 16): teks tebal tampil normal dan judul Fraunces selalu 900.
 */
class StaticFontsTest {
    private val dir = File("src/main/res/font")

    private fun tables(f: File): Set<String> {
        val b = ByteBuffer.wrap(f.readBytes())
        val count = b.getShort(4).toInt() and 0xFFFF
        return (0 until count).map { i -> String(ByteArray(4) { b.get(12 + i * 16 + it) }, Charsets.US_ASCII) }.toSet()
    }

    @Test fun everyFontIsStatic() {
        val fonts = dir.listFiles { f -> f.extension == "ttf" || f.extension == "otf" }.orEmpty()
        assertTrue(fonts.size >= 11, "font tidak ditemukan di ${dir.absolutePath}")
        fonts.forEach { f -> assertTrue("fvar" !in tables(f), "${f.name} masih variable font") }
    }
}
