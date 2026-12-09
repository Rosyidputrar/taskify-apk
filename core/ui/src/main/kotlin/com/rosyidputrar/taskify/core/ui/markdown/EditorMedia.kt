package com.rosyidputrar.taskify.core.ui.markdown

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.content.ContextCompat
import com.rosyidputrar.taskify.core.domain.editor.MarkdownEdit
import com.rosyidputrar.taskify.core.domain.files.EntityType
import com.rosyidputrar.taskify.core.files.AttachmentManager
import com.rosyidputrar.taskify.core.files.AudioRecorder
import kotlinx.coroutines.launch
import java.io.File

/**
 * Media untuk editor (Fase 2, MIUI Notes: tombol audio & galeri di toolbar utama).
 *
 * - Gambar: pilih dari galeri → unggah sebagai lampiran → sisipkan `![nama](attachment:<id>)`.
 * - Audio: rekam (butuh izin RECORD_AUDIO) → unggah sebagai lampiran → sisipkan tautan audio.
 * - Coretan (Fase 5): gambar di kanvas → simpan sebagai PNG lampiran → sisipkan sebagai gambar.
 * - `resolveImage`: `attachment:<id>` → File lokal bila ada, untuk pratinjau Baca.
 *
 * [entityId] null = entitas baru belum tersimpan → tombol audio/galeri disembunyikan
 * (lampiran butuh id entitas). [onBodyChange] dipanggil dengan isi baru setelah penyisipan.
 */
class EditorMediaState(
    val onPickImage: (() -> Unit)?,
    val onRecordAudio: (() -> Unit)?,
    val isRecording: Boolean,
    val permissionDenied: Boolean,
    val resolveImage: (String) -> Any?,
    val onDoodle: (() -> Unit)?,
    val doodleOpen: Boolean,
    val dismissDoodle: () -> Unit,
    val saveDoodle: (android.graphics.Bitmap) -> Unit,
)

@Composable
fun rememberEditorMedia(
    entityType: EntityType,
    entityId: String?,
    body: TextFieldValue,
    onBodyChange: (TextFieldValue) -> Unit,
    /**
     * Manajer lampiran yang diteruskan dari Screen (di aplikasi asli di-inject dari Koin).
     * Null = tanpa unggahan, mis. tes Robolectric tanpa Koin: tombol media tetap tampil,
     * tapi penyisipan gambar/audio/coretan jadi no-op, bukan crash.
     */
    attachmentManager: AttachmentManager? = null,
): EditorMediaState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = attachmentManager
    val recorder = remember { AudioRecorder(context) }
    var isRecording by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var doodleOpen by remember { mutableStateOf(false) }
    // Isi terbaru — lambda unggah berjalan async; menangkap `body` saat komposisi akan
    // menimpa ketikan yang terjadi selama unggahan (data loss). Selalu baca yang terbaru.
    val latestBody by rememberUpdatedState(body)
    // Keluar dari editor saat merekam → batalkan rekaman, jangan biarkan mic tertahan.
    DisposableEffect(Unit) {
        onDispose { if (recorder.isRecording) recorder.cancel() }
    }

    fun resolveImage(url: String): Any? {
        if (!url.startsWith("attachment:")) return null
        val id = url.removePrefix("attachment:")
        val file = File(File(context.filesDir, "attachments"), id)
        return file.takeIf { it.isFile && it.length() > 0 }
    }

    fun saveDoodle(bitmap: android.graphics.Bitmap) {
        val id = entityId ?: return
        val mgr = manager ?: return
        doodleOpen = false
        scope.launch {
            runCatching {
                val file = File(context.cacheDir, "doodle-${System.currentTimeMillis()}.png")
                file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                val prepared = mgr.prepareLocal(file, "Coretan.png", "image/png")
                val att = mgr.commit(prepared, entityType, id)
                val edit = MarkdownEdit.insertImage(latestBody.toEdit(), "Coretan", "attachment:${att.id}")
                onBodyChange(edit.toField())
            }
        }
    }

    fun insertImage(uri: android.net.Uri) {
        val id = entityId ?: return
        val mgr = manager ?: return
        scope.launch {
            runCatching {
                val att = mgr.upload(uri, entityType, id)
                val edit = MarkdownEdit.insertImage(latestBody.toEdit(), att.fileName, "attachment:${att.id}")
                onBodyChange(edit.toField())
            }
        }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) insertImage(uri)
    }

    val requestAudioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            permissionDenied = false
            if (recorder.start()) isRecording = true
        } else {
            permissionDenied = true
        }
    }

    fun toggleRecording() {
        if (isRecording) {
            val file = recorder.stop()
            isRecording = false
            val id = entityId ?: return
            if (file == null) return
            scope.launch {
                runCatching {
                    val mgr = manager ?: return@launch
                    val prepared = mgr.prepareLocal(file, "Rekaman ${java.text.SimpleDateFormat("HH.mm", java.util.Locale("id")).format(java.util.Date())}.m4a", "audio/mp4", compress = false)
                    val att = mgr.commit(prepared, entityType, id)
                    val edit = MarkdownEdit.insertAudioLink(latestBody.toEdit(), "🎙️ Rekaman audio", "attachment:${att.id}")
                    onBodyChange(edit.toField())
                }
            }
        } else {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                if (recorder.start()) isRecording = true
            } else {
                requestAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    return EditorMediaState(
        onPickImage = entityId?.let { { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
        onRecordAudio = entityId?.let { { toggleRecording() } },
        isRecording = isRecording,
        permissionDenied = permissionDenied,
        resolveImage = ::resolveImage,
        onDoodle = entityId?.let { { doodleOpen = true } },
        doodleOpen = doodleOpen,
        dismissDoodle = { doodleOpen = false },
        saveDoodle = ::saveDoodle,
    )
}
