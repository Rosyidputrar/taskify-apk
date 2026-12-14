package com.rosyidputrar.taskify.core.ai

import kotlin.test.Test
import kotlin.test.assertEquals

class SseParserTest {
    @Test fun eventsSplitAcrossChunksCrlfCommentsAndMultilineData() {
        val p = SseParser()
        val out = mutableListOf<SseEvent>()
        listOf(": komentar\r\n", "event: content_block_delta\r\nda", "ta: {\"a\":1}\r", "\n\r\n", "data: baris1\ndata: baris2\n", "\n", "data:tanpaspasi\n\n")
            .forEach { out += p.feed(it) }
        out += p.finish()
        assertEquals(
            listOf(SseEvent("content_block_delta", "{\"a\":1}"), SseEvent(null, "baris1\nbaris2"), SseEvent(null, "tanpaspasi")),
            out,
        )
    }

    @Test fun lastEventWithoutBlankLineIsFlushedOnFinish() {
        val p = SseParser()
        assertEquals(emptyList(), p.feed("data: [DONE]"))
        assertEquals(listOf(SseEvent(null, "[DONE]")), p.finish())
    }

    @Test fun blankLinesWithoutDataEmitNothing() {
        val p = SseParser()
        assertEquals(emptyList(), p.feed("\n\nevent: ping\n\n"))
    }

    @Test fun loneCarriageReturnsAreLineSeparators() {
        val p = SseParser()
        // CR terakhir di ujung potongan ambigu dengan CRLF → baris kosong menunggu potongan berikut.
        assertEquals(emptyList(), p.feed("data: satu\rdata: dua\r\r"))
        assertEquals(listOf(SseEvent(null, "satu\ndua")), p.feed("\n"))
        // CRLF yang terbelah antar potongan tetap satu pemisah, bukan baris kosong.
        val split = SseParser()
        assertEquals(emptyList(), split.feed("event: x\r"))
        assertEquals(emptyList(), split.feed("\ndata: y\r"))
        assertEquals(emptyList(), split.feed("\n")) // CRLF terbelah: belum ada baris kosong
        assertEquals(listOf(SseEvent("x", "y")), split.feed("\r\n"))
    }

    @Test fun giantLineIsDiscardedWithoutHoldingMemory() {
        val p = SseParser(maxLineChars = 1_024)
        assertEquals(emptyList(), p.feed("data: " + "x".repeat(4_096)))
        // Setelah baris raksasa dibuang, event berikutnya tetap terbaca.
        assertEquals(listOf(SseEvent(null, "ok")), p.feed("\n\ndata: ok\n\n"))
    }

    @Test fun giantDataEventIsDroppedButStreamContinues() {
        val p = SseParser(maxLineChars = 128)
        assertEquals(emptyList(), p.feed("data: " + "x".repeat(100) + "\n"))
        assertEquals(emptyList(), p.feed("data: " + "y".repeat(100) + "\n\n"))
        assertEquals(listOf(SseEvent(null, "setelah")), p.feed("data: setelah\n\n"))
    }

    @Test fun giantDataLineAlsoDropsEarlierDataOfTheSameEvent() {
        val p = SseParser(maxLineChars = 16)
        assertEquals(emptyList(), p.feed("data: kecil\n"))
        // Baris data raksasa menandai event oversize → data "kecil" tidak boleh dikirim parsial.
        assertEquals(emptyList(), p.feed("data: " + "x".repeat(64) + "\n\n"))
        assertEquals(listOf(SseEvent(null, "bersih")), p.feed("data: bersih\n\n"))
    }

    @Test fun finishDropsDiscardedTail() {
        val p = SseParser(maxLineChars = 16)
        assertEquals(emptyList(), p.feed("data: " + "x".repeat(64)))
        assertEquals(emptyList(), p.finish())
    }
}
