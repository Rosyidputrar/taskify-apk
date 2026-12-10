package com.rosyidputrar.taskify.core.ssh

import com.jcraft.jsch.JSch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Yang bisa diuji tanpa VPS: bentuk kunci, fingerprint, keputusan pin, dan pesan galat.
 * Yang TIDAK diuji di sini: koneksi sungguhan, PTY, dan resize — itu hanya bisa di perangkat.
 */
class SshTest {

    @Test
    fun generatedKeyIsOpenSshEcdsaAndReadableByJsch() {
        val key = SshKeys.generate()
        val line = key.publicKey.trim()
        assertTrue(line.startsWith("ecdsa-sha2-nistp256 "), line)
        assertTrue(line.endsWith(" taskify"), line)

        val blob = assertNotNull(SshKeys.publicKeyBlob(line))
        assertEquals(SshKeys.ALGORITHM, SshKeys.publicKeyBlob(line)?.let { "ecdsa-sha2-nistp256" })

        // Kunci privat harus bisa dibaca ulang oleh JSch yang sama — kalau format tulisannya
        // tidak cocok dengan pembacanya, koneksi baru akan gagal jauh nanti (di perangkat).
        val jsch = JSch()
        jsch.addIdentity("taskify", key.privateKey, blob, null)
        assertEquals(1, jsch.identityRepository.identities.size)
    }

    @Test
    fun everyGenerationIsDifferent() {
        val a = SshKeys.generate()
        val b = SshKeys.generate()
        assertTrue(!a.publicKey.contentEquals(b.publicKey))
        assertTrue(!a.privateKey.contentEquals(b.privateKey))
    }

    @Test
    fun fingerprintIsOpenSshStyleWithoutPadding() {
        val blob = SshKeys.publicKeyBlob(SshKeys.generate().publicKey)!!
        val fp = SshKeys.fingerprint(blob)
        assertEquals(43, fp.length)
        assertTrue(!fp.contains('='), fp)
        assertTrue(fp.matches(Regex("^[A-Za-z0-9+/]{43}$")), fp)
        // Stabil dan membedakan kunci.
        assertEquals(fp, SshKeys.fingerprint(blob))
        assertTrue(fp != SshKeys.fingerprint(SshKeys.publicKeyBlob(SshKeys.generate().publicKey)!!))
    }

    @Test
    fun hostKeyDecisionMatrix() {
        val a = "A".repeat(43)
        val b = "B".repeat(43)
        assertEquals(HostKeyDecision.FirstUse(a), KnownHosts.decide(null, a))
        assertEquals(HostKeyDecision.FirstUse(a), KnownHosts.decide("  ", a))
        assertEquals(HostKeyDecision.Trusted, KnownHosts.decide(a, a))
        assertEquals(HostKeyDecision.Mismatch(a, b), KnownHosts.decide(a, b))
    }

    @Test
    fun mismatchIsNeverReportedAsGenericFailure() {
        val message = SshErrors.message(HostKeyMismatch("A".repeat(43), "B".repeat(43)))
        assertTrue(message.contains("berubah"), message)
        assertTrue(!message.contains("Gagal menyambung"), message)
    }

    @Test
    fun errorMessagesAreHumanAndNeverLeakInternals() {
        val cases = listOf(
            "Auth fail" to "Kunci ditolak",
            "session.connect: java.net.SocketTimeoutException: timeout" to "timeout",
            "java.net.ConnectException: Connection refused" to "Periksa alamat",
            "UnknownHostException" to "Periksa alamat",
            "something odd" to "Gagal menyambung",
        )
        for ((raw, expected) in cases) {
            val message = SshErrors.message(RuntimeException(raw))
            assertTrue(message.contains(expected, ignoreCase = true), "$raw -> $message")
            assertTrue(!message.contains("java."), "membocorkan detail internal: $message")
        }
    }

    @Test
    fun invalidPublicKeyLineReturnsNullInsteadOfThrowing() {
        assertEquals(null, SshKeys.publicKeyBlob(""))
        assertEquals(null, SshKeys.publicKeyBlob("ecdsa-sha2-nistp256"))
        assertEquals(null, SshKeys.publicKeyBlob("ecdsa-sha2-nistp256 bukan-base64!!"))
        assertFailsWith<IllegalStateException> { throw HostKeyMismatch("a", "b") }
    }
}
