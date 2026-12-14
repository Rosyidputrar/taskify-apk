package com.rosyidputrar.taskify.core.files

import java.io.File

/**
 * Berkas sementara editor yang dibuat langsung di `cacheDir`: rekaman `audio-*.m4a`
 * ([AudioRecorder]) dan coretan `doodle-*.png` (EditorMedia). Isinya milik akun yang sedang
 * login, jadi tidak boleh tertinggal setelah logout atau menumpuk antar-sesi.
 *
 * Setelah `prepareLocal` menyalin berkas ke scratch, sumbernya langsung dihapus. Jalur logout
 * ([FileStore.clearAll]) dan awal rekaman ([AudioRecorder.start]) juga menyapu pola ini sebagai
 * jaring pengaman bila proses sempat mati di tengah jalan.
 */
object EditorCacheFiles {
    private val PREFIXES = listOf("audio-", "doodle-")

    /** True bila [file] adalah berkas sementara editor milik aplikasi di [cacheDir]. */
    fun isOwnedCacheFile(
        file: File,
        cacheDir: File,
    ): Boolean {
        if (!file.isFile) return false
        val parent = runCatching { file.parentFile?.canonicalFile }.getOrNull() ?: return false
        val root = runCatching { cacheDir.canonicalFile }.getOrNull() ?: return false
        return parent == root && PREFIXES.any { file.name.startsWith(it) }
    }

    /** Hapus [file] hanya bila ia berkas editor milik aplikasi (jangan sentuh berkas lain). */
    fun deleteOwned(
        file: File,
        cacheDir: File,
    ): Boolean = isOwnedCacheFile(file, cacheDir) && file.delete()

    /**
     * Hapus rekaman/coretan sementara; kembalikan jumlah yang dihapus.
     * [olderThanMs] mencegah rekaman yang baru dihentikan (masih menunggu di-commit di
     * coroutine lain) ikut terhapus saat pengguna langsung merekam lagi.
     */
    fun cleanup(
        cacheDir: File,
        olderThanMs: Long = 0,
    ): Int {
        val cutoff = System.currentTimeMillis() - olderThanMs
        return cacheDir
            .listFiles()
            .orEmpty()
            .count { isOwnedCacheFile(it, cacheDir) && it.lastModified() <= cutoff && it.delete() }
    }
}
