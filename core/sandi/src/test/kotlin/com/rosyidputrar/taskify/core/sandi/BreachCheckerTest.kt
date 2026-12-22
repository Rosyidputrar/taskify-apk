package com.rosyidputrar.taskify.core.sandi

import com.rosyidputrar.taskify.core.domain.sandi.BreachRange
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BreachCheckerTest {
    private val asked = ConcurrentLinkedQueue<String>()
    private val filler = "0".repeat(35) + ":0"

    /** "password" (5BAA6…) bocor; yang lain hanya baris pengisi. */
    private val source = BreachSource { prefix ->
        asked += prefix
        if (prefix == "5BAA6") "$filler\r\n1E4C9B93F3F0682250B6CF8331B7EE68FD8:52256179\r\n" else filler
    }

    @Test fun findsLeakedPasswordAndSendsOnlyFiveCharacters() = runBlocking {
        var last = 0 to 0
        val r = BreachChecker(source).check(listOf("password", "password", "", "xK9#acak")) { d, t -> if (d >= last.first) last = d to t }
        assertEquals(mapOf("password" to 52256179L), r)
        assertEquals(2, asked.size) // sandi kembar satu kali, kosong dilewati
        assertTrue(asked.all(BreachRange::isPrefix))
        assertEquals(2 to 2, last)
    }

    @Test fun oneFailedRequestNeverLooksSafe() {
        val flaky = BreachSource { if (it == "5BAA6") throw IOException("putus") else filler }
        assertFailsWith<IOException> { runBlocking { BreachChecker(flaky).check(listOf("aman", "password")) } }
    }

    /** Halaman login Wi-Fi publik menjawab 200 berisi HTML. */
    @Test fun unknownAnswerIsAnErrorNotSafe() {
        assertFailsWith<IOException> { runBlocking { BreachChecker { "<html>Masuk Wi-Fi</html>" }.check(listOf("password")) } }
    }

    @Test fun paddingRowsDoNotCount() =
        assertEquals(0, BreachRange.count("1E4C9B93F3F0682250B6CF8331B7EE68FD8:0", BreachRange.sha1("password")))
}
