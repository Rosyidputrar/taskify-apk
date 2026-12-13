package com.rosyidputrar.taskify.core.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CommonUtilsTest {
    @Test fun isoMatchesJavascriptToIsoString() {
        assertEquals("2026-11-15T11:13:11.000Z", Timestamps.format(1_794_741_191_000))
        assertEquals("1970-01-01T00:00:00.007Z", Timestamps.format(7))
        assertEquals(1_794_741_191_123, Timestamps.parseMillis("2026-11-15T11:13:11.123Z"))
        assertNull(Timestamps.parseMillis("bukan tanggal"))
    }

    @Test fun parsesPowerSyncTimestampFormats() {
        val expected = 1_794_741_191_123
        // Bentuk hasil sinkron PowerSync/Supabase (spasi, offset eksplisit, tanpa milidetik).
        assertEquals(1_794_741_191_000, Timestamps.parseMillis("2026-11-15 11:13:11Z"))
        assertEquals(1_794_741_191_000, Timestamps.parseMillis("2026-11-15 11:13:11+00:00"))
        assertEquals(expected, Timestamps.parseMillis("2026-11-15 11:13:11.123+00:00"))
        // Offset kompak dari PostgREST juga diterima.
        assertEquals(1_794_715_991_000, Timestamps.parseMillis("2026-11-15T11:13:11+0700"))
        assertEquals(1_794_741_191_000, Timestamps.parseMillis("2026-11-15T11:13:11+00"))
        // Tanpa penanda zona tetap dianggap UTC, bukan null.
        assertEquals(1_794_741_191_000, Timestamps.parseMillis("2026-11-15 11:13:11"))
        assertEquals(1_794_741_191_000, Timestamps.parseMillis("2026-11-15T11:13:11"))
        assertNull(Timestamps.parseMillis(""))
        assertNull(Timestamps.parseMillis("2026-11-15"))
    }

    @Test fun clipCountsCodePointsNotUtf16Units() {
        assertEquals("abc", Limits.clip("abcdef", 3))
        assertEquals("😀😀", Limits.clip("😀😀😀", 2)) // tidak membelah surrogate
        assertEquals("😀😀", Limits.clip("😀😀", 2))
        assertEquals("pendek", Limits.clip("pendek", 60))
    }

    @Test fun sha256Hex16MatchesKnownVector() {
        // SHA-256("abc") = ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad
        assertEquals("ba7816bf8f01cfea", Hashes.sha256Hex16("abc"))
        assertEquals("e3b0c44298fc1c14", Hashes.sha256Hex16(""))
    }
}
