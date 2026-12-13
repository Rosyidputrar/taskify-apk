package com.rosyidputrar.taskify.core.files

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Perekam suara sederhana untuk editor (MIUI Notes: tombol audio di toolbar utama).
 * Format M4A/AAC — bisa diputar Media3 & webapp. Satu rekaman aktif dalam satu waktu.
 * Pemakaian: [start] → [stop] mengembalikan berkas rekaman, atau [cancel] untuk membuangnya.
 * Izin RECORD_AUDIO ditangani pemanggil (lihat NoteEditorScreen / JournalEditorScreen).
 */
class AudioRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var output: File? = null

    val isRecording: Boolean get() = recorder != null

    /** Mulai merekam. Mengembalikan false bila MediaRecorder gagal disiapkan. */
    fun start(): Boolean {
        if (recorder != null) return false
        // Sapu rekaman/coretan sisa sesi sebelumnya (mis. proses mati sebelum commit). Beri jeda
        // agar rekaman yang baru dihentikan & sedang di-commit tidak ikut terhapus.
        EditorCacheFiles.cleanup(context.cacheDir, olderThanMs = 10 * 60_000L)
        val file = File(context.cacheDir, "audio-${System.currentTimeMillis()}.m4a")
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return runCatching {
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioEncodingBitRate(128_000)
            rec.setAudioSamplingRate(44_100)
            rec.setOutputFile(file.absolutePath)
            rec.prepare()
            rec.start()
            recorder = rec
            output = file
            true
        }.getOrElse {
            runCatching { rec.release() }
            file.delete()
            false
        }
    }

    /** Berhenti & kembalikan berkas rekaman; null bila tidak ada rekaman atau gagal. */
    fun stop(): File? {
        val rec = recorder ?: return null
        val file = output
        recorder = null
        output = null
        return runCatching {
            rec.stop()
            rec.release()
            file?.takeIf { it.exists() && it.length() > 0 }
        }.getOrElse {
            runCatching { rec.release() }
            file?.delete()
            null
        }
    }

    /** Batalkan rekaman & hapus berkas sementara. */
    fun cancel() {
        val rec = recorder ?: return
        recorder = null
        val file = output
        output = null
        runCatching { rec.stop() }
        runCatching { rec.release() }
        file?.delete()
    }
}
