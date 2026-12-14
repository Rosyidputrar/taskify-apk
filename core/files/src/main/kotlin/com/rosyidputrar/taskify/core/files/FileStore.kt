package com.rosyidputrar.taskify.core.files

import android.content.Context
import com.rosyidputrar.taskify.core.common.Ids
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/**
 * Salinan isi lampiran di perangkat (padanan Cache Storage webapp): file disimpan DULU sebelum
 * diunggah supaya tidak hilang saat offline/aplikasi ditutup, dan file yang pernah dibuka bisa
 * dibuka lagi tanpa internet. Dihapus semua saat keluar akun.
 *
 * Defense-in-depth path traversal: semua `id` divalidasi sebagai UUID dan setiap path hasil
 * gabungan dicek kanonik berada di bawah direktori store. `file("../x")` melempar
 * [IllegalArgumentException], bukan membaca file di luar folder lampiran.
 */
class FileStore internal constructor(filesRoot: File, val cacheDir: File) {
    constructor(context: Context) : this(File(context.filesDir, "attachments"), context.cacheDir)

    private val dir: File = filesRoot.apply { mkdirs() }
    private val shareDir: File = File(cacheDir, "shared").apply { mkdirs() }
    val scratchDir: File = File(cacheDir, "incoming").apply { mkdirs() }

    /** Penanda lokal untuk salinan yang sedang disalin (`.pending/<id>`). */
    private val pendingDir: File get() = File(dir, PENDING_DIR).apply { mkdirs() }

    fun file(id: String): File = requireInside(dir, File(dir, safeId(id)))

    fun has(id: String): Boolean = runCatching { file(id) }.getOrNull()?.let { it.isFile && it.length() > 0 } == true

    fun put(id: String, source: File): File {
        val target = file(id)
        if (!source.renameTo(target)) {
            source.copyTo(target, overwrite = true)
            source.delete()
        }
        return target
    }

    fun put(id: String, input: InputStream): File {
        val safe = safeId(id)
        val tmp = requireInside(dir, File(dir, "$safe.part"))
        tmp.outputStream().use { input.copyTo(it) }
        val target = file(id)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        return target
    }

    fun delete(id: String) {
        runCatching { file(id) }.getOrNull()?.delete()
    }

    /**
     * Salin dulu ke file sementara di direktori store (belum ada baris database).
     * Gagal menyalin = exception; pemanggil tidak boleh membuat baris `pending`.
     */
    fun stage(source: File): File {
        if (!source.isFile || source.length() == 0L) throw FileTransferException("File sumber tidak ditemukan atau kosong")
        val tmp = requireInside(dir, File(dir, "staged-${UUID.randomUUID()}.part"))
        try {
            source.copyTo(tmp, overwrite = true)
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        return tmp
    }

    /** Pindahkan hasil [stage] menjadi file lampiran `id` (rename atomik, fallback salin). */
    fun commitStaged(id: String, staged: File): File {
        val target = file(id)
        if (!requireInside(dir, staged).isFile) throw IOException("Salinan sementara lampiran hilang")
        if (!staged.renameTo(target)) {
            staged.copyTo(target, overwrite = true)
            staged.delete()
        }
        return target
    }

    fun discardStaged(staged: File) {
        runCatching { staged.delete() }
    }

    /** Salinan bernama asli untuk dibuka aplikasi lain (nama file terlihat di penampil). */
    fun shareCopy(id: String, fileName: String): File {
        val folder = requireInside(shareDir, File(shareDir, safeId(id)).apply { mkdirs() })
        val target = requireInside(shareDir, File(folder, safeFileName(fileName)))
        if (!target.exists() || target.length() != file(id).length()) file(id).copyTo(target, overwrite = true)
        return target
    }

    /**
     * Tandai lampiran ini milik perangkat INI dan sedang disalin. Bila aplikasi mati di antara
     * insert baris dan selesainya salinan, penanda ini membuat penyapu tahu baris `pending` itu
     * berasal dari sini (bukan baris dari perangkat lain) sehingga aman ditandai `failed`.
     */
    fun markPending(id: String) {
        val safe = safeId(id)
        requireInside(pendingDir, File(pendingDir, safe)).createNewFile()
    }

    fun clearPending(id: String) {
        runCatching { File(pendingDir, safeId(id)).delete() }
    }

    /**
     * Id yang ditandai lokal tetapi salinan filenya tidak ada — kandidat baris `pending` yatim.
     * Penanda yang filenya sudah selesai (crash setelah rename) ikut dibersihkan di sini.
     */
    fun pendingWithoutFile(): List<String> {
        val missing = mutableListOf<String>()
        pendingDir.listFiles().orEmpty().forEach { marker ->
            if (!marker.isFile || !Ids.isUuid(marker.name)) {
                marker.delete()
            } else if (has(marker.name)) {
                marker.delete()
            } else {
                missing += marker.name
            }
        }
        return missing
    }

    fun usedBytes(): Long = dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0

    fun clearAll() {
        dir.listFiles()?.forEach { it.deleteRecursively() }
        shareDir.deleteRecursively()
        shareDir.mkdirs()
        scratchDir.listFiles()?.forEach { it.delete() }
        // Rekaman audio, coretan editor, dan foto QR 2FA tidak boleh tertinggal setelah keluar akun.
        EditorCacheFiles.cleanup(cacheDir)
        File(cacheDir, "sandi-qr").deleteRecursively()
    }

    companion object {
        const val PENDING_DIR = ".pending"

        /** Hanya UUID yang boleh menjadi nama file; mencegah `../` & path absolut. */
        internal fun validId(id: String): Boolean = id.isNotEmpty() && id.length == 36 && Ids.isUuid(id.lowercase())

        private fun safeId(id: String): String {
            require(validId(id)) { "Id lampiran tidak valid" }
            return id
        }

        /** Nama file tampilan yang aman: tanpa pemisah path, karakter kontrol, atau awalan titik. */
        internal fun safeFileName(name: String): String {
            // Awalan titik DIPERTAHANKAN (mis. ".env" adalah nama berkas sah); yang berbahaya
            // hanya nama yang seluruhnya "." atau ".." karena bisa menunjuk direktori.
            val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
                .replace(Regex("\\.{2,}"), "_") // `..` tidak pernah menjadi bagian nama file
                .trim()
                .take(120)
            return if (cleaned.isBlank() || cleaned == "." || cleaned == "..") "file" else cleaned
        }

        /** Pastikan [target] (kanonik) berada di bawah [root]; tolak symlink/`..` yang lolos. */
        internal fun requireInside(root: File, target: File): File {
            val rootPath = root.canonicalPath + File.separator
            val targetPath = target.canonicalPath
            require(targetPath.startsWith(rootPath)) { "Path lampiran di luar direktori penyimpanan" }
            return target
        }
    }
}
