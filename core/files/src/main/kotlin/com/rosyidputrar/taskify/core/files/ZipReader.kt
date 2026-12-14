package com.rosyidputrar.taskify.core.files

import com.rosyidputrar.taskify.core.domain.files.MAX_FILE_BYTES
import com.rosyidputrar.taskify.core.domain.files.ZipEntryInfo
import java.io.File
import java.util.zip.ZipFile

/** Entri ZIP yang isinya lebih besar dari batas ekstraksi (indikasi zip bomb). */
class ZipEntryTooLargeException(val path: String, val limitBytes: Long) :
    Exception("Isi ${path.substringAfterLast('/')} melebihi batas ekstraksi (${formatLimit(limitBytes)}).")

private fun formatLimit(bytes: Long): String = "${bytes / (1024 * 1024)} MB"

/** Baca isi arsip ZIP lokal (padanan JSZip di webapp). */
object ZipReader {
    const val MAX_TEXT_BYTES = 512 * 1024
    const val MAX_IMAGE_BYTES = 20 * 1024 * 1024

    /**
     * Batas ukuran satu entri saat DIEKSTRAK ke disk. Sama dengan batas unggah: arsip yang
     * mengembang melewati batas ini tidak boleh mengisi penyimpanan perangkat.
     */
    const val MAX_EXTRACT_BYTES = MAX_FILE_BYTES

    fun entries(file: File): List<ZipEntryInfo> = ZipFile(file).use { zip ->
        zip.entries().asSequence().map {
            ZipEntryInfo(it.name, it.size.coerceAtLeast(0), it.isDirectory, it.compressedSize.coerceAtLeast(0))
        }.toList()
    }

    /** Isi teks satu file (dipotong di [MAX_TEXT_BYTES]); null bila tidak ada. */
    fun readText(file: File, path: String): Pair<String, Boolean>? = ZipFile(file).use { zip ->
        val entry = zip.getEntry(path) ?: return null
        zip.getInputStream(entry).use { input ->
            val bytes = input.readNBytesCompat(MAX_TEXT_BYTES + 1)
            val truncated = bytes.size > MAX_TEXT_BYTES
            String(if (truncated) bytes.copyOf(MAX_TEXT_BYTES) else bytes, Charsets.UTF_8) to truncated
        }
    }

    fun readBytes(file: File, path: String, max: Int = MAX_IMAGE_BYTES): ByteArray? = ZipFile(file).use { zip ->
        val entry = zip.getEntry(path) ?: return null
        zip.getInputStream(entry).use { it.readNBytesCompat(max) }
    }

    /**
     * Salin satu entri ke [target] (untuk disimpan/dibagikan), maksimal [maxBytes]. Entri yang
     * mengembang melewati batas (atau ukuran deklarasinya sudah melewati batas) dibatalkan dan
     * file target dihapus — bukan disimpan sebagian.
     */
    fun extract(file: File, path: String, target: File, maxBytes: Long = MAX_EXTRACT_BYTES): Boolean {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry(path) ?: return false
            if (entry.size > maxBytes) {
                target.delete()
                throw ZipEntryTooLargeException(path, maxBytes)
            }
            try {
                zip.getInputStream(entry).use { input ->
                    target.outputStream().use { out ->
                        val buffer = ByteArray(32 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            total += n
                            if (total > maxBytes) throw ZipEntryTooLargeException(path, maxBytes)
                            out.write(buffer, 0, n)
                        }
                    }
                }
            } catch (e: ZipEntryTooLargeException) {
                target.delete()
                throw e
            } catch (e: Exception) {
                target.delete()
                throw e
            }
        }
        return true
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        var total = 0
        while (total < max) {
            val n = read(buffer, 0, minOf(buffer.size, max - total))
            if (n <= 0) break
            out.write(buffer, 0, n)
            total += n
        }
        return out.toByteArray()
    }
}
