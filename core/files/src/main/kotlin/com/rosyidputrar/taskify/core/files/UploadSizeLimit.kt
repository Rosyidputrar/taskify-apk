package com.rosyidputrar.taskify.core.files

import java.io.InputStream
import java.io.OutputStream

/**
 * Batas aman saat ukuran `content://` tidak dilaporkan provider (Drive/SMB/streaming).
 * Ukuran harus diketahui sebelum memesan tempat di server; bila tidak ada metadata, isi
 * disalin ke cache sambil dihitung. Berhenti di 1 GB supaya berkas raksasa tidak memenuhi
 * penyimpanan sebelum kuota server sempat menolaknya.
 */
internal const val UNKNOWN_SIZE_LIMIT_BYTES = 1L * 1024 * 1024 * 1024

internal sealed interface SizeCopyResult {
    data class Copied(
        val bytes: Long,
    ) : SizeCopyResult

    /** Isi melewati [cap]; salinan parsial harus dibuang pemanggil. */
    data object TooLarge : SizeCopyResult
}

/**
 * Salin [input] ke [output] sambil menghitung byte, berhenti begitu melewati [cap].
 * Murni (tanpa Android) supaya fallback ukuran bisa diuji tanpa provider nyata.
 */
internal fun copyWithSizeLimit(
    input: InputStream,
    output: OutputStream,
    cap: Long = UNKNOWN_SIZE_LIMIT_BYTES,
): SizeCopyResult {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        if (read == 0) continue
        total += read
        if (total > cap) return SizeCopyResult.TooLarge
        output.write(buffer, 0, read)
    }
    return SizeCopyResult.Copied(total)
}
