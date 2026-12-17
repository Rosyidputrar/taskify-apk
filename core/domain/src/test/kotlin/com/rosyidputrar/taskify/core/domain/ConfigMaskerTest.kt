package com.rosyidputrar.taskify.core.domain

import com.rosyidputrar.taskify.core.domain.sandi.ConfigFormat
import com.rosyidputrar.taskify.core.domain.sandi.ConfigMasker
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConfigMaskerTest {
    @Test fun `env multiline quote menyembunyikan semua baris lanjutan`() {
        val raw = "API=\"baris1\nSECRET=masih-di-dalam\nbaris3\"\nAMAN=1"
        val masked = ConfigMasker.mask(raw, ConfigFormat.Env)
        assertFalse(masked.contains("masih-di-dalam"), masked)
        assertFalse(masked.contains("baris3"), masked)
        assertTrue(masked.contains("API="))
        assertTrue(masked.contains("AMAN="))
    }

    @Test fun `json bersarang tetap disamarkan`() {
        val raw = """{"db":{"password":"rahasia"},"list":["a","b"],"ok":true}"""
        val masked = ConfigMasker.mask(raw, ConfigFormat.Json)
        assertFalse(masked.contains("rahasia"), masked)
        assertFalse(masked.contains("\"a\""), masked)
    }
}
