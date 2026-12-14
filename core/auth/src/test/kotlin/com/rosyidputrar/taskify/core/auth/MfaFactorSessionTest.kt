package com.rosyidputrar.taskify.core.auth

import com.rosyidputrar.taskify.core.domain.auth.MfaStatus
import com.rosyidputrar.taskify.core.domain.auth.mfaStatus
import java.util.Base64
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Sesi hasil refresh bisa tidak membawa `factors`. Jangan simpulkan "belum punya authenticator"
 * (Enroll) dari data yang tidak diketahui — fallback-nya Challenge supaya pengguna yang sudah
 * mendaftarkan TOTP tidak diminta mendaftar ulang.
 */
class MfaFactorSessionTest {
    private fun jwt(payload: String): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        return enc.encodeToString("{\"alg\":\"HS256\"}".toByteArray()) + "." + enc.encodeToString(payload.toByteArray()) + ".sig"
    }

    private val aal1 = jwt("""{"aal":"aal1","sub":"u"}""")

    @Test fun emptyFactorsMeanAccountWithoutFactor() {
        // UserInfo.factors non-null; daftar kosong = belum punya authenticator → Enroll.
        val verified = hasVerifiedFactor(emptyList(), remembered = null)
        assertFalse(verified)
        assertEquals(MfaStatus.Enroll, mfaStatus(aal1, verified))
        // Tetapi bila proses ini sudah pernah memverifikasi faktor user tersebut, tetap Challenge.
        assertTrue(hasVerifiedFactor(emptyList(), remembered = true))
    }

    @Test fun nullFactorsUseRememberedState() {
        assertTrue(hasVerifiedFactor(null, remembered = true), "ingatan terverifikasi → Challenge")
        assertFalse(hasVerifiedFactor(null, remembered = false), "pernah terlihat tanpa faktor → Enroll")
        assertTrue(hasVerifiedFactor(null, remembered = null), "tidak ada info → jangan Enroll")
    }

    @Test fun knownFactorsWinOverRememberedState() {
        assertTrue(hasVerifiedFactor(listOf(true, false), remembered = false))
        assertFalse(hasVerifiedFactor(listOf(false), remembered = true))
        assertEquals(MfaStatus.Enroll, mfaStatus(aal1, hasVerifiedFactor(listOf(false), remembered = true)))
    }
}
