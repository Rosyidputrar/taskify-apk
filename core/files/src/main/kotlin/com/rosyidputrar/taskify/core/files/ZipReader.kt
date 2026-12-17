package com.rosyidputrar.taskify.core.files

import com.rosyidputrar.taskify.core.domain.files.ZipEntryInfo
import java.io.File
import java.util.zip.ZipFile

/** Baca isi arsip ZIP lokal (padanan JSZip di webapp). */
object ZipReader {
    const val MAX_TEXT_BYTES = 512 * 1024
    const val MAX_ENTRIES = 5_000
    const val MAX_EXTRACT_BYTES = 100L * 1024 * 1024

    fun entries(file: File): List<ZipEntryInfo> = ZipFile(file).use { zip ->
        zip.entries().asSequence().take(MAX_ENTRIES)
            .map { ZipEntryInfo(it.name, it.size.coerceAtLeast(0), it.isDirectory) }
            .toList()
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

    fun readBytes(file: File, path: String, max: Int = 20 * 1024 * 1024): ByteArray? = ZipFile(file).use { zip ->
        val entry = zip.getEntry(path) ?: return null
        zip.getInputStream(entry).use { it.readNBytesCompat(max) }
    }

    /**
     * Salin satu entri ke [target], dibatasi [maxBytes]. Arsip yang melewati batas tidak boleh
     * mengisi penyimpanan; target parsial dihapus dan hasilnya false.
     */
    fun extract(file: File, path: String, target: File, maxBytes: Long = MAX_EXTRACT_BYTES): Boolean =
        ZipFile(file).use { zip ->
            val entry = zip.getEntry(path) ?: return false
            var total = 0L
            val ok = runCatching {
                zip.getInputStream(entry).use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > maxBytes) error("entri melebihi batas")
                            output.write(buffer, 0, n)
                        }
                    }
                }
            }.isSuccess
            if (!ok) target.delete()
            ok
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
