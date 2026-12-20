package com.rosyidputrar.taskify.feature.finance.receipt

import org.junit.Test
import kotlin.test.assertEquals

/** Jenis foto struk dari isi berkas: galeri bisa memberi PNG/WebP/HEIC, bukan hanya JPEG. */
class ImageSniffTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun ascii(s: String) = s.toByteArray(Charsets.US_ASCII)

    @Test fun recognisesCommonPhotoFormats() {
        assertEquals(ImageSniff.Jpeg, ImageSniff.fromHeader(bytes(0xFF, 0xD8, 0xFF, 0xE0)))
        assertEquals(ImageSniff.Png, ImageSniff.fromHeader(bytes(0x89, 'P'.code, 'N'.code, 'G'.code, 0x0D, 0x0A)))
        assertEquals(ImageSniff.Webp, ImageSniff.fromHeader(ascii("RIFF") + bytes(0, 0, 0, 0) + ascii("WEBP")))
        assertEquals(ImageSniff.Heic, ImageSniff.fromHeader(bytes(0, 0, 0, 24) + ascii("ftypheic")))
        assertEquals(ImageSniff.Heic, ImageSniff.fromHeader(bytes(0, 0, 0, 24) + ascii("ftypmif1")))
    }

    @Test fun unknownOrShortHeadersFallBackToJpeg() {
        assertEquals(ImageSniff.Jpeg, ImageSniff.fromHeader(ByteArray(0)))
        assertEquals(ImageSniff.Jpeg, ImageSniff.fromHeader(ascii("GIF89a")))
        assertEquals("image/jpeg", ImageSniff.Jpeg.mime)
    }
}
