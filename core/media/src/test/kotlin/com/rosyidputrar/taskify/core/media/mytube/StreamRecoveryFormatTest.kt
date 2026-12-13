package com.rosyidputrar.taskify.core.media.mytube

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Logika murni pemulihan format setelah galat parser/decoder: jangan mengulang
 * itag yang baru gagal, dan coba MP4A sekali sebagai alternatif.
 */
class StreamRecoveryFormatTest {
    @Test fun parserFailureOnOpusDropsPinAndPrefersMp4aOnce() {
        val choice = parserRecoveryFormatChoice(
            failedItag = 251,
            failedMimeType = "audio/webm; codecs=\"opus\"",
            mp4aFallbackTried = false,
        )
        assertNull(choice.pinnedItag, "itag yang gagal tidak boleh dipin lagi")
        assertTrue(choice.preferMp4a, "format opus gagal → coba kandidat MP4A")
        assertEquals(251, choice.avoidItag)
    }

    @Test fun parserFailureOnMp4aDoesNotRetryMp4a() {
        val choice = parserRecoveryFormatChoice(
            failedItag = 140,
            failedMimeType = "audio/mp4; codecs=\"mp4a.40.2\"",
            mp4aFallbackTried = false,
        )
        assertNull(choice.pinnedItag)
        assertFalse(choice.preferMp4a, "MP4A sudah gagal — jangan pilih MP4A lagi")
        assertEquals(140, choice.avoidItag)
    }

    @Test fun mp4aFallbackIsNotRepeated() {
        val choice = parserRecoveryFormatChoice(
            failedItag = 249,
            failedMimeType = "audio/webm; codecs=\"opus\"",
            mp4aFallbackTried = true,
        )
        assertNull(choice.pinnedItag)
        assertFalse(choice.preferMp4a, "fallback MP4A hanya sekali per lagu")
        assertEquals(249, choice.avoidItag)
    }

    @Test fun parserFailureAlwaysDropsPin() {
        val choice = parserRecoveryFormatChoice(
            failedItag = 140,
            failedMimeType = "audio/mp4; codecs=\"mp4a.40.2\"",
            mp4aFallbackTried = false,
        )
        assertNull(choice.pinnedItag, "semua pin dibuang agar resolve memilih ulang")
        assertEquals(140, choice.avoidItag)
    }

    @Test fun avoidItagSkipsFailedFormatWhenAlternativeExists() {
        val formats = listOf(
            PlayerAudioFormat(251, "audio/webm; codecs=\"opus\"", 169643, "https://x/251", null),
            PlayerAudioFormat(140, "audio/mp4; codecs=\"mp4a.40.2\"", 131105, "https://x/140", null),
        )
        // Tanpa avoid, Auto memilih opus 251 (yang baru gagal). Dengan avoid + preferMp4a → 140.
        assertEquals(251, pickAudioFormat(formats)?.itag)
        assertEquals(140, pickAudioFormat(formats, preferMp4a = true, avoidItag = 251)?.itag)
    }

    @Test fun avoidItagFallsBackWhenItIsTheOnlyFormat() {
        val only = listOf(PlayerAudioFormat(251, "audio/webm; codecs=\"opus\"", 169643, "https://x/251", null))
        assertEquals(251, pickAudioFormat(only, avoidItag = 251)?.itag, "format satu-satunya tetap dicoba")
    }
}
