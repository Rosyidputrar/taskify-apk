package com.rosyidputrar.taskify.core.ssh

import com.jcraft.jsch.JSchException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pesan galat adalah satu-satunya hal yang dilihat pengguna saat koneksi gagal, jadi
 * pemetaannya dikunci di sini. Setiap pesan menyebut **apa yang harus dilakukan**, bukan hanya
 * apa yang salah.
 */
class SshErrorsTest {

    private fun mapped(message: String) = SshErrors.message(JSchException(message))

    @Test
    fun `kunci ditolak menyebut authorized_keys`() {
        val text = mapped("Auth fail for methods 'publickey'")
        assertTrue(text.contains("Kunci ditolak VPS"))
        assertTrue(text.contains("authorized_keys"))
    }

    @Test
    fun `host key berubah diblokir`() {
        val text = SshErrors.message(HostKeyMismatch("SHA256:a", "SHA256:b"))
        assertTrue(text.contains("berubah"))
        assertTrue(text.contains("diblokir"))
    }

    @Test
    fun `timeout dan koneksi ditolak dipisah`() {
        assertTrue(mapped("Session.connect: java.net.SocketTimeoutException: connect timed out").contains("tidak menjawab"))
        assertTrue(mapped("java.net.ConnectException: Connection refused").contains("Periksa alamat"))
    }

    @Test
    fun `negosiasi algoritma punya pesan sendiri`() {
        // Dulu masuk ke "Gagal menyambung ke VPS." yang tidak memberi petunjuk apa pun.
        assertTrue(mapped("Algorithm negotiation fail").contains("tidak menyepakati algoritma"))
    }

    @Test
    fun `kunci privat rusak menyuruh membuat ulang`() {
        assertTrue(mapped("invalid privatekey").contains("Hapus pengaturan SSH"))
    }

    @Test
    fun `koneksi diputus saat handshake dikenali`() {
        assertTrue(mapped("Session.connect: java.io.IOException: End of IO Stream Read").contains("memutus koneksi"))
        assertTrue(mapped("java.net.SocketException: Connection reset").contains("memutus koneksi"))
    }

    @Test
    fun `kanal shell gagal dibuka`() {
        assertTrue(mapped("channel is not opened").contains("terminal tidak bisa dibuka"))
    }

    @Test
    fun `pesan tak dikenal tetap jelas bahwa ia tak dikenal`() {
        assertEquals("Gagal menyambung ke VPS.", mapped("something else entirely"))
    }
}
