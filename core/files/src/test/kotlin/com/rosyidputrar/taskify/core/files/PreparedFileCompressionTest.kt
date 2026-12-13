package com.rosyidputrar.taskify.core.files

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith

/**
 * Kompresi foto harus menghormati orientasi EXIF dan transparansi sumber.
 * Fixture dibuat dengan Pillow (lihat komentar di nama berkas) — Robolectric hanya
 * dipakai untuk menjalankan BitmapFactory/ExifInterface Android yang sesungguhnya.
 */
@RunWith(AndroidJUnit4::class)
class PreparedFileCompressionTest {
    private val dir = createTempDirectory("taskify-image").toFile()

    private fun fixture(name: String): File {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/fixtures/$name")) { "fixture $name tidak ada" }.use { it.readBytes() }
        return File(dir, name).apply { writeBytes(bytes) }
    }

    @Test fun exifOrientationAppliedBeforeCompression() {
        val source = fixture("exif-orientation-6.jpg")
        // 3000×1500 dengan orientation=6 tampil sebagai 1500×3000. Setelah diskalakan ke
        // sisi terpanjang 2000 px hasilnya 1000×2000 — bukti rotasi terjadi SEBELUM skala.
        val (out, name, mime) = FilePrep.compressIfLarge(source, "potret.jpg", "image/jpeg", thresholdBytes = 0)
        assertEquals("potret.jpg", name)
        assertEquals("image/jpeg", mime)
        val bitmap = assertNotNull(BitmapFactory.decodeFile(out.path), "hasil kompresi harus bisa didekode")
        assertEquals(1000, bitmap.width)
        assertEquals(2000, bitmap.height)
    }

    @Test fun transparentPngStaysPngWithAlpha() {
        val source = fixture("transparent.png")
        // ImageIO membaca berkas hasil langsung, bukan shadow Bitmap Robolectric.
        val sourceImage = assertNotNull(ImageIO.read(source), "fixture sumber harus PNG")
        assertTrue(sourceImage.colorModel.hasAlpha(), "fixture sumber memang transparan")
        val (out, name, mime) = FilePrep.compressIfLarge(
            source, "tanda.png", "image/png", thresholdBytes = 0, maxSide = 100,
        )
        assertEquals("tanda.png", name, "ekstensi harus berubah ke .png, bukan .jpg")
        assertEquals("image/png", mime, "PNG transparan tidak boleh dikonversi ke JPEG")
        val decoded = assertNotNull(ImageIO.read(out), "hasil kompresi harus bisa didekode")
        assertEquals(100, decoded.width)
        assertEquals(49, decoded.height)
        assertTrue(decoded.colorModel.hasAlpha(), "hasil tetap PNG dengan kanal alpha (bukan JPEG)")
    }
}
