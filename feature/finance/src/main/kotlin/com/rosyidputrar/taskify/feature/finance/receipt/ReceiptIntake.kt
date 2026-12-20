package com.rosyidputrar.taskify.feature.finance.receipt

import com.rosyidputrar.taskify.core.domain.finance.OcrLine

/**
 * Foto struk yang sudah disalin ke penyimpanan aplikasi + teks hasil OCR-nya.
 * [readerUnavailable] = pembaca teks belum siap (model Play Services masih diunduh / HP tanpa Play
 * Services): foto tetap dipakai sebagai lampiran, isian diketik manual.
 */
data class ReceiptCapture(val path: String, val lines: List<OcrLine>, val readerUnavailable: Boolean = false)

/**
 * Jalur struk dari kamera/galeri sampai jadi lampiran transaksi. Antarmuka (bukan kelas Android
 * langsung) supaya editor transaksi bisa diuji tanpa ML Kit dan tanpa perangkat.
 */
interface ReceiptIntake {
    /**
     * Salin gambar [uri] (hasil pemindai dokumen / pemilih foto) ke penyimpanan aplikasi, lalu baca
     * teksnya di perangkat. Berkas salinan bertahan sampai [attach] atau [discard] — draf yang
     * dipulihkan setelah proses dimatikan sistem tetap punya fotonya.
     */
    suspend fun capture(uri: String): ReceiptCapture

    /** Lampirkan foto di [path] ke transaksi [txId] (antre unggah seperti lampiran lain), lalu hapus salinannya. */
    suspend fun attach(path: String, txId: String)

    /** Buang foto yang tidak jadi dipakai. */
    fun discard(path: String)
}
