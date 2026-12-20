package com.rosyidputrar.taskify.feature.finance.receipt

import com.rosyidputrar.taskify.core.domain.finance.OcrLine

/** Keadaan pembaca teks saat struk diproses. */
enum class ReaderStatus {
    Ok,

    /** Model OCR Play Services masih diunduh — scan berikutnya bisa membaca. */
    Preparing,

    /** Tidak bisa membaca (HP tanpa Play Services, gambar rusak, dll.). */
    Failed,
}

/**
 * Foto struk yang sudah disalin ke penyimpanan aplikasi + teks hasil OCR-nya. Bila pembaca tidak
 * [ReaderStatus.Ok], foto tetap dipakai sebagai lampiran dan isian diketik manual.
 */
data class ReceiptCapture(val path: String, val lines: List<OcrLine>, val reader: ReaderStatus = ReaderStatus.Ok)

/**
 * Jalur struk dari kamera/galeri sampai jadi lampiran transaksi. Antarmuka (bukan kelas Android
 * langsung) supaya logika editor tidak terikat ML Kit.
 */
interface ReceiptIntake {
    /** Foto struk bisa dilampirkan ke transaksi (fitur lampiran tersedia di build ini). */
    val canAttach: Boolean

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
