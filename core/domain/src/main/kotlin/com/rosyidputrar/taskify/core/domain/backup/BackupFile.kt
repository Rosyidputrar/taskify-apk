package com.rosyidputrar.taskify.core.domain.backup

import com.rosyidputrar.taskify.core.domain.sandi.SandiCrypto
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Galat backup/pulihkan dengan pesan siap tampil. */
class BackupFileException(val kind: Kind, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Kind { NotBackup, WrongPassword, Unsupported, Corrupt }
}

/**
 * Kunci hasil turunan sandi backup. Disimpan (dibungkus Keystore) supaya backup otomatis tidak perlu
 * bertanya sandi; salt & iterasinya ikut ditulis di setiap berkas, jadi sandinya saja sudah cukup
 * untuk membuka berkas di HP lain.
 */
class BackupKey internal constructor(internal val salt: ByteArray, internal val iterations: Int, internal val raw: ByteArray) {
    init { require(salt.size == SALT_BYTES && raw.size == KEY_BYTES) { "Kunci backup tidak valid" } }

    /** Bentuk biner untuk disimpan; WAJIB dibungkus Keystore dulu. */
    fun export(): ByteArray = ByteBuffer.allocate(4 + SALT_BYTES + KEY_BYTES).putInt(iterations).put(salt).put(raw).array()

    internal fun matches(header: BackupFile.Header) = iterations == header.iterations && salt.contentEquals(header.salt)

    companion object {
        internal const val SALT_BYTES = 16
        internal const val KEY_BYTES = 32

        /** Kunci baru dari sandi (salt acak). Lambat (±1 dtk): jalankan di luar thread UI. */
        fun create(password: String, iterations: Int = SandiCrypto.DEFAULT_ITERATIONS): BackupKey =
            derive(password, SandiCrypto.randomBytes(SALT_BYTES), iterations)

        internal fun derive(password: String, salt: ByteArray, iterations: Int): BackupKey {
            val bytes = SandiCrypto.normalize(password).toByteArray(Charsets.UTF_8)
            try {
                return BackupKey(salt, iterations, SandiCrypto.pbkdf2(bytes, salt, iterations))
            } finally {
                bytes.fill(0)
            }
        }

        /** null = data tersimpan rusak. */
        fun import(bytes: ByteArray): BackupKey? {
            if (bytes.size != 4 + SALT_BYTES + KEY_BYTES) return null
            val iterations = ByteBuffer.wrap(bytes).int
            if (iterations !in SandiCrypto.MIN_ITERATIONS..SandiCrypto.MAX_ITERATIONS) return null
            return BackupKey(bytes.copyOfRange(4, 4 + SALT_BYTES), iterations, bytes.copyOfRange(4 + SALT_BYTES, bytes.size))
        }
    }
}

/**
 * Berkas backup `.tskbak`:
 *
 *   "TSKFBK01" (8) │ iterasi PBKDF2 (4, big-endian) │ salt (16) │ IV (12) │ AES-256-GCM( gzip( JSON ekspor ) )
 *
 * Seluruh kepala berkas menjadi AAD: mengubah satu byte pun membuat berkas ditolak. Isi JSON sama
 * dengan "Ekspor JSON" (format 1). Teks biasa tidak pernah ditulis ke penyimpanan perangkat.
 */
object BackupFile {
    const val EXTENSION = "tskbak"
    private val MAGIC = "TSKFBK01".toByteArray(Charsets.US_ASCII)
    private const val MAGIC_FAMILY = 6 // "TSKFBK" — dua angka terakhir = versi format
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private val HEADER_BYTES = MAGIC.size + 4 + BackupKey.SALT_BYTES + IV_BYTES

    internal class Header(val iterations: Int, val salt: ByteArray, val iv: ByteArray)

    fun isEncrypted(bytes: ByteArray): Boolean =
        bytes.size >= MAGIC.size && (0 until MAGIC_FAMILY).all { bytes[it] == MAGIC[it] }

    /** [write] menulis JSON; hasilnya langsung dipadatkan di memori. */
    inline fun compress(write: (OutputStream) -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use(write)
        return out.toByteArray()
    }

    fun encrypt(key: BackupKey, compressed: ByteArray): ByteArray {
        val iv = SandiCrypto.randomBytes(IV_BYTES)
        val header = ByteBuffer.allocate(HEADER_BYTES).put(MAGIC).putInt(key.iterations).put(key.salt).put(iv).array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.raw, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(header)
        return header + cipher.doFinal(compressed)
    }

    private fun header(bytes: ByteArray): Header {
        if (!isEncrypted(bytes)) throw BackupFileException(BackupFileException.Kind.NotBackup, "Ini bukan berkas backup Taskify.")
        if (!bytes.copyOf(MAGIC.size).contentEquals(MAGIC)) {
            throw BackupFileException(BackupFileException.Kind.Unsupported, "Backup ini dibuat versi Taskify yang lebih baru. Perbarui aplikasi dulu.")
        }
        if (bytes.size < HEADER_BYTES + TAG_BITS / 8) throw corrupt()
        val b = ByteBuffer.wrap(bytes, MAGIC.size, bytes.size - MAGIC.size)
        val iterations = b.int
        // Batas atas menahan berkas palsu yang membuat HP menghitung kunci berjam-jam.
        if (iterations !in SandiCrypto.MIN_ITERATIONS..SandiCrypto.MAX_ITERATIONS) throw corrupt()
        return Header(iterations, ByteArray(BackupKey.SALT_BYTES).also { b.get(it) }, ByteArray(IV_BYTES).also { b.get(it) })
    }

    /** true = [key] tersimpan dibuat dari sandi yang sama dengan berkas ini (tidak perlu bertanya). */
    fun matches(key: BackupKey, bytes: ByteArray): Boolean = runCatching { key.matches(header(bytes)) }.getOrDefault(false)

    /** Isi yang sudah dibuka lalu dibaca sebagai JSON butuh beberapa kali ukurannya di memori; lebih dari ini aplikasi pasti mati. */
    private fun maxPlainBytes(): Long = Runtime.getRuntime().maxMemory() / 4

    fun decrypt(bytes: ByteArray, password: String, maxBytes: Long = maxPlainBytes()): ByteArray {
        val h = header(bytes)
        return open(BackupKey.derive(password, h.salt, h.iterations), h, bytes, maxBytes)
    }

    fun decrypt(bytes: ByteArray, key: BackupKey, maxBytes: Long = maxPlainBytes()): ByteArray = open(key, header(bytes), bytes, maxBytes)

    private fun open(key: BackupKey, h: Header, bytes: ByteArray, maxBytes: Long): ByteArray {
        val compressed = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.raw, "AES"), GCMParameterSpec(TAG_BITS, h.iv))
            cipher.updateAAD(bytes, 0, HEADER_BYTES)
            cipher.doFinal(bytes, HEADER_BYTES, bytes.size - HEADER_BYTES)
        } catch (e: java.security.GeneralSecurityException) {
            throw BackupFileException(BackupFileException.Kind.WrongPassword, "Sandi backup salah, atau berkasnya rusak.", e)
        }
        return try {
            GZIPInputStream(ByteArrayInputStream(compressed)).use { it.readAtMost(maxBytes) }
        } catch (e: java.io.IOException) {
            throw BackupFileException(BackupFileException.Kind.Corrupt, "Isi berkas backup rusak.", e)
        }
    }

    private fun java.io.InputStream.readAtMost(max: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > max) throw BackupFileException(BackupFileException.Kind.Corrupt, "Isi backup ini terlalu besar untuk dibuka di HP ini.")
            out.write(buffer, 0, n)
        }
    }

    private fun corrupt() = BackupFileException(BackupFileException.Kind.Corrupt, "Berkas backup rusak atau tidak lengkap.")
}
