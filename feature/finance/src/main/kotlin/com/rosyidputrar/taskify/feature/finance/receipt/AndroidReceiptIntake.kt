package com.rosyidputrar.taskify.feature.finance.receipt

import android.content.Context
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
    private val dir = File(app.filesDir, DIR).apply { mkdirs() }

    init {
        prune()
    }

    override suspend fun capture(uri: String): ReceiptCapture = withContext(Dispatchers.IO) {
        val target = File(dir, "${UUID.randomUUID()}.jpg")
        try {
            val input = app.contentResolver.openInputStream(Uri.parse(uri)) ?: throw ReceiptException("Foto struk tidak bisa dibuka")
            input.use { src -> target.outputStream().use { src.copyTo(it) } }
            if (target.length() == 0L) throw ReceiptException("Foto struk kosong")
            val lines = read(target)
            ReceiptCapture(target.absolutePath, lines.orEmpty(), readerUnavailable = lines == null)
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }

    override suspend fun attach(path: String, txId: String) {
        val manager = attachments ?: throw ReceiptException("Lampiran tidak tersedia di perangkat ini")
        val file = owned(path) ?: throw ReceiptException("Foto struk sudah tidak ada")
        val prepared = manager.prepareLocal(file, "Struk ${Dates.today()}.jpg", "image/jpeg")
        manager.commit(prepared, EntityType.Transaction, txId)
        file.delete()
    }

    override fun discard(path: String) {
        owned(path)?.delete()
    }

    /** Hanya berkas di folder struk milik aplikasi yang boleh dibaca/dihapus lewat path dari draf. */
    private fun owned(path: String): File? =
        File(path).takeIf { it.exists() && it.canonicalFile.parentFile == dir.canonicalFile }

    /** null = pembaca teks ML Kit belum tersedia (lihat [ReceiptCapture.readerUnavailable]). */
    private suspend fun read(file: File): List<OcrLine>? {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val image = InputImage.fromFilePath(app, Uri.fromFile(file))
            val text = try {
                recognizer.process(image).await()
            } catch (e: MlKitException) {
                // Model OCR Play Services belum terunduh (atau tidak ada Play Services): minta
                // unduh sekarang supaya scan berikutnya bisa membaca, foto ini tetap dilampirkan.
                runCatching { ModuleInstall.getClient(app).installModules(ModuleInstallRequest.newBuilder().addApi(recognizer).build()) }
                return null
            }
            return text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                OcrLine(line.text, box.left, box.top, box.right, box.bottom)
            }
        } finally {
            recognizer.close()
        }
    }

    /** Foto yatim (draf ditinggal tanpa disimpan, proses mati) dibersihkan setelah beberapa hari. */
    private fun prune() {
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
    }

    private companion object {
        const val DIR = "receipts"
        const val MAX_AGE_MS = 3L * 24 * 60 * 60 * 1000
    }
}

class ReceiptException(message: String) : Exception(message)

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
