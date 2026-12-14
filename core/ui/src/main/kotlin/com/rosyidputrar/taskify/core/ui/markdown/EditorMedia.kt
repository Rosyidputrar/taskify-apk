package com.rosyidputrar.taskify.core.ui.markdown

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.content.ContextCompat
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.domain.editor.MarkdownEdit
import com.rosyidputrar.taskify.core.domain.files.EntityType
import com.rosyidputrar.taskify.core.files.AttachmentManager
import com.rosyidputrar.taskify.core.files.AudioRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatformTools
import java.io.File

/**
 * Media untuk editor (Fase 2, MIUI Notes: tombol audio & galeri di toolbar utama).
 *
 * - Gambar: pilih dari galeri → unggah sebagai lampiran → sisipkan `![nama](attachment:<id>)`.
 * - Audio: rekam (butuh izin RECORD_AUDIO) → unggah sebagai lampiran → sisipkan tautan audio.
 * - Coretan (Fase 5): gambar di kanvas → simpan sebagai PNG lampiran → sisipkan sebagai gambar.
 * - `resolveImage`: `attachment:<id>` → File lokal bila ada, untuk pratinjau Baca.
 *
 * Tombol media selalu tampil selama [attachmentManager] tersedia — termasuk pada entitas baru
 * yang belum punya id. Saat benar-benar dipakai, [ensureEntityId] dipanggil dulu supaya baris
 * entitas tersimpan (lampiran butuh id). Tanpa [ensureEntityId], entitas tanpa id membuat aksi
 * media jadi no-op, bukan crash.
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

/** Id lampiran dari URL gambar `attachment:<id>`; null bila bukan lampiran. */
internal fun attachmentIdOf(url: String): String? =
    url.removePrefix("attachment:").takeIf { it.isNotEmpty() && url.startsWith("attachment:") }

/** Pesan kegagalan unggah media yang bisa ditindaklanjuti (bukan "gagal senyap"). */
internal fun mediaUploadErrorMessage(what: String, error: Throwable): String {
    val detail = error.message?.trim()?.takeIf { it.isNotEmpty() } ?: error::class.java.simpleName
    return "Gagal $what: $detail"
}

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
    /**
     * Simpan entitas lebih dulu bila belum punya id, lalu kembalikan id-nya (null = gagal).
     * Dipanggil hanya ketika aksi media benar-benar dijalankan.
     */
    ensureEntityId: (suspend () -> String?)? = null,
    /** Saluran pesan aplikasi; null = cari dari Koin (tes komponen tanpa Koin → hanya log). */
    messenger: Messenger? = null,
): EditorMediaState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val koin = remember { KoinPlatformTools.defaultContext().getOrNull() }
    val fromKoin = remember(koin) { runCatching { koin?.getOrNull<Messenger>() }.getOrNull() }
    val reporter = messenger ?: fromKoin
    val manager = attachmentManager
    val recorder = remember { AudioRecorder(context) }
    var isRecording by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var doodleOpen by remember { mutableStateOf(false) }
    // Isi terbaru — lambda unggah berjalan async; menangkap `body` saat komposisi akan
    // menimpa ketikan yang terjadi selama unggahan (data loss). Selalu baca yang terbaru.
    val latestBody by rememberUpdatedState(body)
    // Gambar lampiran yang sudah tersedia di perangkat (`attachment:<id>` → File).
    // Prefetch di bawah mengisi peta ini, sehingga pratinjau Baca tidak melakukan I/O di
    // dalam komposisi dan gambar yang hanya ada di server tetap bisa tampil setelah diunduh.
    val localImages = remember { mutableStateMapOf<String, File>() }
    // Keluar dari editor saat merekam → batalkan rekaman, jangan biarkan mic tertahan.
    DisposableEffect(Unit) {
        onDispose { if (recorder.isRecording) recorder.cancel() }
    }

    // Unduh lampiran gambar yang belum ada di perangkat ini (mis. catatan hasil sinkron dari
    // webapp, atau aplikasi baru dipasang ulang). Sebelumnya resolver hanya membaca folder
    // attachments secara langsung, jadi gambar seperti itu tidak pernah muncul di Baca.
    //
    // Pemindaian berjalan di Dispatchers.Default dan di-debounce: sebelumnya parser penuh
    // dijalankan di main thread untuk SETIAP ketikan. Hasil akhirnya sama, hanya ketikan cepat
    // yang tidak lagi memicu parse berulang.
    val imageIds by produceState(initialValue = emptyList<String>(), body.text) {
        value = attachmentImageIdsOffMain(body.text, debounceMillis = MARKDOWN_PARSE_DEBOUNCE_MS)
    }
    LaunchedEffect(imageIds, manager) {
        val mgr = manager ?: return@LaunchedEffect
        for (id in imageIds) {
            if (localImages.containsKey(id)) continue
            val att = runCatching { mgr.get(id) }.getOrNull() ?: continue
            // Belum terunggah dari perangkat asalnya → biarkan placeholder.
            val file = runCatching { mgr.ensureLocal(att) }.getOrNull() ?: continue
            localImages[id] = file
        }
    }

    fun resolveImage(url: String): Any? = attachmentIdOf(url)?.let { localImages[it] }

    /** Id entitas untuk lampiran: pakai yang ada, atau simpan dulu entitas baru. */
    suspend fun requireId(): String? = entityId ?: ensureEntityId?.invoke()

    /** Laporkan kegagalan unggah dengan aksi "Coba lagi"; tanpa Koin tetap masuk log (tidak senyap). */
    fun reportFailure(what: String, retry: () -> Unit, error: Throwable) {
        val text = mediaUploadErrorMessage(what, error)
        android.util.Log.w("Taskify", text, error)
        reporter?.action(text, "Coba lagi") { retry() }
    }

    fun saveDoodle(bitmap: android.graphics.Bitmap) {
        val mgr = manager ?: return
        doodleOpen = false
        scope.launch {
            try {
                val id = requireId() ?: error("simpan catatan/jurnalnya dulu")
                val file = File(context.cacheDir, "doodle-${System.currentTimeMillis()}.png")
                file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                val prepared = mgr.prepareLocal(file, "Coretan.png", "image/png")
                val att = mgr.commit(prepared, entityType, id)
                runCatching { mgr.ensureLocal(att) }.getOrNull()?.let { localImages[att.id] = it }
                val edit = MarkdownEdit.insertImage(latestBody.toEdit(), "Coretan", "attachment:${att.id}")
                onBodyChange(edit.toField())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportFailure("menyimpan coretan", { saveDoodle(bitmap) }, e)
            }
        }
    }

    fun insertImage(uri: android.net.Uri) {
        val mgr = manager ?: return
        scope.launch {
            try {
                val id = requireId() ?: error("simpan catatan/jurnalnya dulu")
                val att = mgr.upload(uri, entityType, id)
                val edit = MarkdownEdit.insertImage(latestBody.toEdit(), att.fileName, "attachment:${att.id}")
                onBodyChange(edit.toField())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportFailure("mengunggah gambar", { insertImage(uri) }, e)
            }
        }
    }

    fun uploadRecording(file: File) {
        val mgr = manager ?: return
        scope.launch {
            try {
                val id = requireId() ?: error("simpan catatan/jurnalnya dulu")
                val prepared = mgr.prepareLocal(file, "Rekaman ${java.text.SimpleDateFormat("HH.mm", java.util.Locale("id")).format(java.util.Date())}.m4a", "audio/mp4", compress = false)
                val att = mgr.commit(prepared, entityType, id)
                val edit = MarkdownEdit.insertAudioLink(latestBody.toEdit(), "🎙️ Rekaman audio", "attachment:${att.id}")
                onBodyChange(edit.toField())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportFailure("menyimpan rekaman", { uploadRecording(file) }, e)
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
            // Hentikan SEGERA (MediaRecorder tidak boleh menunggu coroutine), baru simpan.
            val file = recorder.stop()
            isRecording = false
            if (file == null) return
            uploadRecording(file)
        } else {
            // Tanpa manajer lampiran rekaman tidak bisa disimpan — jangan mulai merekam.
            if (manager == null) return
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                if (recorder.start()) isRecording = true
            } else {
                requestAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    return EditorMediaState(
        // Tombol selalu tersedia supaya tata letak toolbar tidak berubah-ubah; aksi yang
        // tidak bisa dijalankan (tanpa manajer lampiran, mis. tes Robolectric) jadi no-op.
        onPickImage = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onRecordAudio = { toggleRecording() },
        isRecording = isRecording,
        permissionDenied = permissionDenied,
        resolveImage = ::resolveImage,
        onDoodle = { doodleOpen = true },
        doodleOpen = doodleOpen,
        dismissDoodle = { doodleOpen = false },
        saveDoodle = ::saveDoodle,
    )
}
