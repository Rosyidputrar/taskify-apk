package com.rosyidputrar.taskify.core.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.rosyidputrar.taskify.core.common.Hashes
import com.rosyidputrar.taskify.core.domain.files.COMPRESS_MAX_SIDE
import com.rosyidputrar.taskify.core.domain.files.COMPRESS_QUALITY
import com.rosyidputrar.taskify.core.domain.files.COMPRESS_THRESHOLD_BYTES
import com.rosyidputrar.taskify.core.domain.files.ZipSummary
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** File yang sudah disalin ke perangkat & dianalisis, siap diunggah (atau dibatalkan). */
data class PreparedFile(
    val file: File,
    val name: String,
    val mimeType: String,
    val size: Long,
    val sha256: String,
    val zip: ZipSummary? = null,
)

internal object FilePrep {
    /** Salin isi [uri] (SAF / bagikan) ke folder sementara aplikasi. */
    fun copy(context: Context, uri: Uri, scratch: File): Triple<File, String, String> {
        val resolver = context.contentResolver
        var name = "file"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { name = it }
        }
        val mime = resolver.getType(uri) ?: guessMime(name)
        val target = File(scratch, UUID.randomUUID().toString())
        resolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
            ?: throw FileTransferException("File tidak bisa dibaca")
        return Triple(target, name, mime)
    }

    /**
     * Perkecil foto (struk, dll.) sebelum upload: sisi terpanjang maks. 2000 px — hanya
     * JPEG/PNG/WebP > 1,5 MB, dan hanya bila hasilnya lebih kecil (aturan sama dengan webapp).
     *
     * Orientasi EXIF diterapkan dulu (foto kamera sering tersimpan miring), dan transparansi
     * sumber PNG/WebP dipertahankan dengan meng-encode PNG — JPEG tidak punya kanal alpha.
     * [thresholdBytes] dapat diturunkan tes supaya fixture kecil tetap diproses.
     */
    fun compressIfLarge(
        file: File,
        name: String,
        mime: String,
        thresholdBytes: Long = COMPRESS_THRESHOLD_BYTES,
        /** Sisi terpanjang hasil; parameter tes supaya fixture kecil tetap mengecil. */
        maxSide: Int = COMPRESS_MAX_SIDE,
    ): Triple<File, String, String> {
        if (mime !in setOf("image/jpeg", "image/png", "image/webp") || file.length() < thresholdBytes) return Triple(file, name, mime)
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            if (longest <= 0) return Triple(file, name, mime)
            var sample = 1
            while (longest / (sample * 2) >= maxSide) sample *= 2
            val decoded = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return Triple(file, name, mime)
            val oriented = applyOrientation(decoded, readOrientation(file))
            val scale = minOf(1f, maxSide.toFloat() / maxOf(oriented.width, oriented.height))
            val bitmap = if (scale < 1f) Bitmap.createScaledBitmap(oriented, (oriented.width * scale).toInt(), (oriented.height * scale).toInt(), true) else oriented
            // PNG dari sumber yang punya alpha tidak boleh jatuh ke JPEG (alpha hilang jadi hitam).
            val preserveAlpha = mime == "image/png" || (mime == "image/webp" && decoded.hasAlpha())
            val extension = if (preserveAlpha) "png" else "jpg"
            val format = if (preserveAlpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val out = File(file.parentFile, file.name + ".$extension")
            out.outputStream().use { bitmap.compress(format, if (preserveAlpha) 100 else COMPRESS_QUALITY, it) }
            if (out.length() >= file.length()) {
                out.delete()
                Triple(file, name, mime)
            } else {
                file.delete()
                Triple(out, replaceImageExtension(name, extension), if (preserveAlpha) "image/png" else "image/jpeg")
            }
        } catch (_: Throwable) {
            Triple(file, name, mime)
        }
    }

    /** Orientasi EXIF (nilai `TAG_ORIENTATION`); NORMAL bila tidak terbaca. */
    private fun readOrientation(file: File): Int =
        runCatching { ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            .getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    /** Putar/flip bitmap sesuai orientasi EXIF sebelum dikompresi. */
    internal fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = exifMatrix(orientation) ?: return bitmap
        return try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (_: Throwable) {
            bitmap
        }
    }

    /** Matriks transformasi untuk tiap orientasi EXIF (null = tidak perlu diubah). */
    internal fun exifMatrix(orientation: Int): Matrix? = when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> Matrix().apply { postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_180 -> Matrix().apply { postRotate(180f) }
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> Matrix().apply { postScale(1f, -1f) }
        ExifInterface.ORIENTATION_TRANSPOSE -> Matrix().apply { postRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> Matrix().apply { postRotate(90f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> Matrix().apply { postRotate(-90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> Matrix().apply { postRotate(-90f) }
        else -> null
    }

    private fun replaceImageExtension(name: String, extension: String): String =
        name.replace(Regex("\\.(png|webp|jpe?g)$", RegexOption.IGNORE_CASE), "") + ".$extension"

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                digest.update(buffer, 0, n)
            }
        }
        return Hashes.hex(digest.digest())
    }

    fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "pdf" -> "application/pdf"
        "zip" -> "application/zip"
        "txt", "md" -> "text/plain"
        "json" -> "application/json"
        else -> "application/octet-stream"
    }
}
