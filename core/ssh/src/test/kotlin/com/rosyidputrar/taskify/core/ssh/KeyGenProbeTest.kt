package com.rosyidputrar.taskify.core.ssh

import org.junit.Assert.assertTrue
import org.junit.Test

/** Keygen murni JSch — tidak menyentuh AndroidKeyStore, jadi bisa diuji di JVM. */
class KeyGenProbeTest {

    @Test
    fun `kunci P-256 bisa dibuat`() {
        val generated = SshKeys.generate("taskify-probe")
        assertTrue(generated.publicKey.startsWith("ecdsa-sha2-nistp256 "))
        assertTrue(generated.publicKey.contains("taskify-probe"))
        assertTrue(generated.privateKey.isNotEmpty())
    }

    /** Jalan yang dipakai aplikasi: ECDSA dulu, RSA hanya bila perangkat menolak. */
    @Test
    fun `generateAny memakai ECDSA bila tersedia`() {
        val generated = SshKeys.generateAny("taskify-probe")
        assertTrue(generated.publicKey.startsWith("ecdsa-sha2-nistp256 "))
        assertTrue(generated.privateKey.isNotEmpty())
    }

    @Test
    fun `kunci privat hasil generateAny bisa dibaca JSch lagi`() {
        // Jaminan penting: kunci yang disimpan harus bisa dipakai menyambung, bukan hanya
        // "berhasil dibuat". Ini yang dulu tidak diuji sama sekali.
        val generated = SshKeys.generateAny("taskify-roundtrip")
        val pair = com.jcraft.jsch.KeyPair.load(com.jcraft.jsch.JSch(), generated.privateKey, null)
        assertTrue("kunci privat tidak bisa dibaca ulang", pair != null)
        pair?.dispose()
    }
}
