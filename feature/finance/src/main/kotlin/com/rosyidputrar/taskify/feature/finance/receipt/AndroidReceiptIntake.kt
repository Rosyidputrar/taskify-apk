package com.rosyidputrar.taskify.feature.finance.receipt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.rosyidputrar.taskify.core.domain.files.EntityType
import com.rosyidputrar.taskify.core.domain.finance.OcrLine
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.files.AttachmentManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [ReceiptIntake] dengan ML Kit Text Recognition lewat Play Services (OCR di perangkat: foto tidak
 * dikirim ke server untuk dibaca) dan [AttachmentManager] untuk lampiran.
 */
class AndroidReceiptIntake(
    context: Context,
    private val attachments: AttachmentManager?,
) : ReceiptIntake {
    private val app = context.applicationContext

    /** Di `filesDir` (bukan cache): draf yang dipulihkan setelah proses mati masih menemukan fotonya. */
    private val dir by lazy { File(app.filesDir, DIR) }

    @Volatile private var pruned = false

    override val canAttach: Boolean get() = attachments != null

    override suspend fun capture(uri: String): ReceiptCapture = withContext(Dispatchers.IO) {
        prepareDir()
        val source = File(dir, UUID.randomUUID().toString())
        try {
            val input = app.contentResolver.openInputStream(Uri.parse(uri)) ?: throw ReceiptException("Foto struk tidak bisa dibuka")
            input.use { src -> source.outputStream().use { src.copyTo(it) } }
            if (source.length() == 0L) throw ReceiptException("Foto struk kosong")
            // Ekstensi mengikuti isi berkas: galeri bisa memberi PNG/WebP/HEIC, bukan hanya JPEG.
            val target = File(dir, source.name + "." + ImageSniff.of(source).extension)
            if (!source.renameTo(target)) throw ReceiptException("Foto struk tidak bisa disimpan")
            ReceiptCapture(target.absolutePath, emptyList(), reader = ReaderStatus.Ok).let { base ->
                try {
                    base.copy(lines = read(target))
                } catch (e: CancellationException) {
                    target.delete()
                    throw e
                } catch (e: MlKitException) {
                    if (e.errorCode == MlKitException.UNAVAILABLE) {
                        requestModelDownload()
                        base.copy(reader = ReaderStatus.Preparing)
                    } else base.copy(reader = ReaderStatus.Failed)
                } catch (e: Exception) {
                    // Play Services tidak ada, gambar tak terbaca, dll.: foto tetap dipakai sebagai lampiran.
                    base.copy(reader = ReaderStatus.Failed)
                }
            }
        } catch (e: Exception) {
            source.delete()
            throw e
        }
    }

    override suspend fun attach(path: String, txId: String) {
        val manager = attachments ?: throw ReceiptException("Lampiran tidak tersedia di perangkat ini")
        val file = withContext(Dispatchers.IO) { owned(path) } ?: throw ReceiptException("Foto struk sudah tidak ada")
        val kind = withContext(Dispatchers.IO) { ImageSniff.of(file) }
        val prepared = manager.prepareLocal(file, "Struk ${Dates.today()}.${kind.extension}", kind.mime)
        try {
            manager.commit(prepared, EntityType.Transaction, txId)
        } catch (e: Exception) {
            manager.discard(prepared)
            throw e
        }
        withContext(Dispatchers.IO) { file.delete() }
    }

    /** Satu `delete` — murah; dipanggil juga dari `onCleared` ViewModel yang tidak punya coroutine. */
    override fun discard(path: String) {
        owned(path)?.delete()
    }

    /** Hanya berkas di folder struk milik aplikasi yang boleh dibaca/dihapus lewat path dari draf. */
    private fun owned(path: String): File? =
        File(path).takeIf { it.exists() && it.canonicalFile.parentFile == dir.canonicalFile }

    /**
     * OCR. Gambar di-decode mengecil (sisi terpanjang ≤ [MAX_SIDE]) dengan orientasi EXIF:
     * foto 48 MP dari galeri tidak dibuka utuh ke memori, dan teks struk tetap terbaca.
     */
    private suspend fun read(file: File): List<OcrLine> {
        val bitmap = decodeScaled(file) ?: throw ReceiptException("Gambar struk tidak bisa dibaca")
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val text = recognizer.process(InputImage.fromBitmap(bitmap, rotation(file))).await()
            return text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                OcrLine(line.text, box.left, box.top, box.right, box.bottom)
            }
        } finally {
            recognizer.close()
            bitmap.recycle()
        }
    }

    /** Minta Play Services mengunduh model OCR sekarang (manifest juga memintanya saat instal). */
    private fun requestModelDownload() {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        runCatching {
            ModuleInstall.getClient(app).installModules(ModuleInstallRequest.newBuilder().addApi(recognizer).build())
                .addOnCompleteListener { recognizer.close() }
        }.onFailure { recognizer.close() }
    }

    private fun decodeScaled(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun rotation(file: File): Int = runCatching {
        when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)

    /** Folder dibuat & foto yatim (draf ditinggal, proses mati) dibersihkan — sekali, di thread IO. */
    private fun prepareDir() {
        dir.mkdirs()
        if (pruned) return
        pruned = true
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
    }

    private companion object {
        const val DIR = "receipts"
        const val MAX_AGE_MS = 3L * 24 * 60 * 60 * 1000

        /** Cukup untuk teks struk; jauh di bawah batas memori bitmap. */
        const val MAX_SIDE = 2048
    }
}

class ReceiptException(message: String) : Exception(message)

/** Jenis gambar dari tanda tangan berkasnya (bukan ekstensi/nama yang bisa salah). */
internal enum class ImageSniff(val extension: String, val mime: String) {
    Jpeg("jpg", "image/jpeg"), Png("png", "image/png"), Webp("webp", "image/webp"), Heic("heic", "image/heic");

    companion object {
        fun of(file: File): ImageSniff {
            val head = ByteArray(12)
            val n = runCatching { file.inputStream().use { it.read(head) } }.getOrDefault(0)
            return fromHeader(head.copyOf(maxOf(n, 0)))
        }

        fun fromHeader(b: ByteArray): ImageSniff = when {
            b.size >= 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte() -> Jpeg
            b.size >= 4 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte() -> Png
            b.size >= 12 && String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WEBP" -> Webp
            b.size >= 12 && String(b, 4, 4, Charsets.US_ASCII) == "ftyp" && String(b, 8, 4, Charsets.US_ASCII).let { it.startsWith("hei") || it.startsWith("mif") } -> Heic
            else -> Jpeg
        }
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    // Task GMS tidak bisa dibatalkan dari sini; hasil yang datang setelah coroutine batal diabaikan.
    addOnSuccessListener { if (cont.isActive) cont.resume(it) }
    addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
