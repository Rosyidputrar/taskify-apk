package com.rosyidputrar.taskify.core.domain.sandi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Simpan otomatis editor catatan/jurnal TERKUNCI: isi & mood → ciphertext, sisanya teks biasa. */
class LockedPatchTest {
    private val last = LockedPayload("isi lama", 3)

    @Test fun contentChangeKeepsLastMood() {
        val (payload, rest) = splitLockedPatch(last, mapOf("content" to "isi baru", "title" to "Judul"))
        assertEquals(LockedPayload("isi baru", 3), payload)
        assertEquals(mapOf<String, Any?>("title" to "Judul"), rest)
    }

    /** Ganti mood disimpan seketika: isi tidak ikut di patch, tetap isi terakhir (bukan kosong). */
    @Test fun moodChangeKeepsLastContent() {
        val (payload, rest) = splitLockedPatch(last, mapOf("mood" to 5))
        assertEquals(LockedPayload("isi lama", 5), payload)
        assertEquals(emptyMap(), rest)
    }

    @Test fun moodClearedAndOutOfRangeBecomeNull() {
        assertEquals(LockedPayload("isi lama", null), splitLockedPatch(last, mapOf("mood" to null)).first)
        assertEquals(LockedPayload("isi lama", null), splitLockedPatch(last, mapOf("mood" to 9)).first)
    }

    @Test fun metadataOnlyPatchDoesNotTouchCiphertext() {
        val (payload, rest) = splitLockedPatch(last, mapOf("is_pinned" to true, "entry_date" to "2026-12-21"))
        assertNull(payload)
        assertEquals(mapOf<String, Any?>("is_pinned" to true, "entry_date" to "2026-12-21"), rest)
    }
}
