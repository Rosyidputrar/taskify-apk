package com.rosyidputrar.taskify.core.device

import com.rosyidputrar.taskify.core.store.device.NotifLogCrypto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Fail-closed: tanpa Keystore, isi notifikasi tidak boleh jatuh ke plaintext. */
class NotifLogCryptoProviderTest {
    @Test fun keystoreFailureStoresOnlyMarkerNotPlaintext() {
        val crypto = notifLogCrypto { throw IllegalStateException("Keystore rusak") }
        val stored = crypto.encrypt("Transfer Rp50.000 dari BCA")
        assertEquals(FailClosedNotifLogCrypto.MARKER, stored)
        assertFalse(stored.contains("Transfer"), "judul/isi tidak boleh tersimpan sebagai plaintext")
        assertFalse(stored.contains("BCA"))
    }

    @Test fun legacyPlaintextRowsStayReadable() {
        val crypto = notifLogCrypto { throw IllegalStateException("Keystore rusak") }
        assertEquals("baris lama tanpa enkripsi", crypto.decrypt("baris lama tanpa enkripsi"))
        assertFailsWith<IllegalStateException> {
            crypto.decrypt(FailClosedNotifLogCrypto.MARKER)
        }
    }

    @Test fun availableFactoryIsUsedAsIs() {
        val identity = object : NotifLogCrypto {
            override fun encrypt(plain: String) = "enc:$plain"
            override fun decrypt(cipher: String) = cipher.removePrefix("enc:")
        }
        val crypto = notifLogCrypto { identity }
        assertEquals("enc:rahasia", crypto.encrypt("rahasia"))
        assertEquals("rahasia", crypto.decrypt("enc:rahasia"))
    }

    @Test fun runtimeEncryptFailureAlsoFailsClosed() {
        val broken = object : NotifLogCrypto {
            override fun encrypt(plain: String): String = throw IllegalStateException("kunci tidak valid")
            override fun decrypt(cipher: String) = cipher
        }
        val crypto = FailSafeNotifLogCrypto(broken)
        assertEquals(FailClosedNotifLogCrypto.MARKER, crypto.encrypt("Kode OTP 123456"))
        assertEquals("baris lama", crypto.decrypt("baris lama"))
        assertFailsWith<IllegalStateException> { crypto.decrypt(FailClosedNotifLogCrypto.MARKER) }
    }

    @Test fun markerIsNotCiphertextPrefix() {
        // `v1:` adalah awalan AES-GCM; penanda fallback sengaja beda supaya tidak salah dekripsi.
        assertFalse(FailClosedNotifLogCrypto.MARKER.startsWith("v1:"))
        assertTrue(FailClosedNotifLogCrypto.MARKER.startsWith("v0:"))
    }
}
