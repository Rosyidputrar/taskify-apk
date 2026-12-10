package com.rosyidputrar.taskify.feature.notes

import com.rosyidputrar.taskify.core.designsystem.component.launchSafe
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.domain.editor.Autosaver
import com.rosyidputrar.taskify.core.domain.editor.SaveState
import android.os.Build
import androidx.compose.ui.graphics.toArgb
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.domain.text.ShareFormat
import com.rosyidputrar.taskify.core.ui.share.ShareDoc
import com.rosyidputrar.taskify.core.ui.share.ShareService
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.notes.NoteRepository
import com.rosyidputrar.taskify.core.store.tasks.TagRef
import com.rosyidputrar.taskify.core.store.tasks.TagRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Catatan yang ada ([id]) atau draf baru; [date] = langsung ditempel ke tanggal itu (dari Kalender). */
data class NoteEditorArgs(val id: String? = null, val date: String? = null)

data class NoteDraftUi(
    val loaded: Boolean = false,
    val missing: Boolean = false,
    val id: String? = null,
    val date: String? = null,
    val title: String = "",
    val body: TextFieldValue = TextFieldValue(),
    val pinned: Boolean = false,
    val trashed: Boolean = false,
)

const val NOTE_ENTITY = "note"

internal const val TRUNCATED = "Catatan terlalu panjang — gambar dipotong. Pakai PDF untuk versi lengkap."

/** Isi catatan untuk dibagikan / disalin; tanggal tempel jadi keterangan di bawah judul. */
fun NoteDraftUi.toShare() = ShareDoc(
    title = title.trim().ifEmpty { null },
    meta = date?.let { "Ditempel ke " + Dates.format(it, "EEEE, d MMMM yyyy") },
    markdown = body.text,
    label = "Catatan",
    accent = TaskifyModule.Notes.light.toArgb(),
)

/** Editor catatan — perilaku simpan otomatis sama dengan Jurnal (lihat [Autosaver]). */
@OptIn(ExperimentalCoroutinesApi::class)
class NoteEditorViewModel(
    args: NoteEditorArgs,
    private val repo: NoteRepository,
    private val tags: TagRepository,
    private val messenger: Messenger,
    private val appScope: CoroutineScope,
    private val sharer: ShareService,
    /** Null = modul AI/lampiran tidak tersedia (tes, pratinjau) → transkripsi ditolak dengan pesan. */
    private val attachments: com.rosyidputrar.taskify.core.files.AttachmentManager? = null,
    private val aiSettings: com.rosyidputrar.taskify.core.ai.AiSettingsStore? = null,
) : ViewModel() {
    private val _ui = MutableStateFlow(NoteDraftUi())
    val ui: StateFlow<NoteDraftUi> = _ui
    private val savedId = MutableStateFlow(args.id)
    // Penyimpanan bisa datang dari dua jalur sekaligus (Autosaver dan ensureId dari tombol
    // media). Tanpa kunci, keduanya bisa melihat savedId == null dan membuat DUA baris entitas.
    private val saveLock = Mutex()
    private val saver = Autosaver(appScope, if (args.id != null) SaveState.Saved else SaveState.Idle) { save(it) }
    val saveState: StateFlow<SaveState> = saver.state

    data class TagState(val selected: List<TagRef> = emptyList(), val all: List<TagRef> = emptyList())

    val tagState: StateFlow<TagState> = savedId.flatMapLatest { id ->
        if (id == null) flowOf(TagState()) else combine(tags.watchEntityTags(NOTE_ENTITY, id), tags.watchAll()) { s, a -> TagState(s, a) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TagState())

    init {
        if (args.id != null) {
            launchSafe {
                val note = repo.get(args.id)
                _ui.value = note?.let {
                    NoteDraftUi(true, false, it.id, it.noteDate, it.title.orEmpty(), TextFieldValue(it.content, TextRange(it.content.length)), it.pinned, it.deletedAt != null)
                } ?: NoteDraftUi(loaded = true, missing = true)
            }
        } else {
            _ui.value = NoteDraftUi(loaded = true, date = args.date)
        }
    }

    private suspend fun save(patch: Map<String, Any?>, force: Boolean = false): Boolean = saveLock.withLock {
        val id = savedId.value
        if (id == null) {
            val v = _ui.value
            if (!force && v.title.isBlank() && v.body.text.isBlank()) return@withLock false
            val newId = repo.create(v.date, v.title, v.body.text, v.pinned)
            savedId.value = newId
            _ui.update { it.copy(id = newId) }
        } else {
            repo.update(id, patch)
        }
        true
    }

    /**
     * Id catatan untuk lampiran: pakai yang ada, atau simpan draf lebih dulu. Draf yang masih
     * benar-benar kosong tetap dibuat (force) karena lampiran butuh induk — baris kosong itu
     * langsung terisi oleh markdown gambar/audio yang disisipkan sesudahnya.
     */
    suspend fun ensureId(): String? {
        if (savedId.value == null) save(emptyMap(), force = true)
        return savedId.value
    }

    /** Buka lampiran dari isi Baca (mis. memutar rekaman suara) lewat aplikasi penampilnya. */
    fun openAttachment(attachmentId: String) {
        val manager = attachments ?: return
        launchSafe {
            val att = manager.get(attachmentId) ?: run { messenger.show("Lampiran tidak ditemukan."); return@launchSafe }
            manager.open(att)
        }
    }

    fun setTitle(title: String) {
        if (title == _ui.value.title) return
        _ui.update { it.copy(title = title) }
        saver.queue(mapOf("title" to title))
    }

    fun setBody(value: TextFieldValue) {
        val changed = value.text != _ui.value.body.text
        _ui.update { it.copy(body = value) }
        if (changed) saver.queue(mapOf("content" to value.text))
    }

    /**
     * Transkripsi audio (Fase 5): unduh salinan lokal lampiran bila perlu, kirim ke penyedia AI
     * (OpenAI-compatible + Whisper), lalu sisipkan teksnya di bawah tautan audio di isi.
     * Penyedia tanpa Whisper (mis. Anthropic, DeepSeek) dan kunci yang belum diatur ditolak
     * dengan pesan yang jelas, bukan diam-diam.
     */
    fun transcribeAudio(att: com.rosyidputrar.taskify.core.domain.files.Attachment) {
        val manager = attachments ?: run { messenger.show("Transkripsi tidak tersedia di sini."); return }
        val store = aiSettings ?: run { messenger.show("AI belum dikonfigurasi di aplikasi ini."); return }
        launchSafe {
            val settings = store.settings.value
            val connection = store.connection(settings.provider)
                ?: run { messenger.show("Kunci API untuk ${settings.provider.label} belum diatur. Buka Pengaturan AI."); return@launchSafe }
            messenger.show("Mentranskripsi audio…")
            runCatching {
                val file = manager.ensureLocal(att)
                val client = com.rosyidputrar.taskify.core.ai.AiClients.create(settings.provider, connection.baseUrl, connection.apiKey)
                client.transcribe(file, com.rosyidputrar.taskify.core.ai.transcribeModel(connection.baseUrl))
            }.onSuccess { text ->
                val body = _ui.value.body
                val edit = com.rosyidputrar.taskify.core.domain.editor.MarkdownEdit.insertTranscript(
                    com.rosyidputrar.taskify.core.domain.editor.EditState(body.text, body.selection.start, body.selection.end),
                    att.id, text,
                )
                setBody(TextFieldValue(edit.text, TextRange(edit.start, edit.end)))
                messenger.show("Transkripsi ditambahkan ke catatan.")
            }.onFailure { e ->
                messenger.show("Transkripsi gagal: ${e.message ?: "galat tidak dikenal"}")
            }
        }
    }

    /** Tempel ke tanggal (muncul di Kalender) atau lepas ([date] null = catatan bebas). */
    fun setDate(date: String?) {
        _ui.update { it.copy(date = date) }
        saver.queue(mapOf("note_date" to date), immediate = true)
    }

    fun togglePin() {
        val pinned = !_ui.value.pinned
        _ui.update { it.copy(pinned = pinned) }
        saver.queue(mapOf("is_pinned" to pinned), immediate = true)
    }

    fun retry() { launchSafe { saver.flush() } }
    fun flush() { saver.flushLater() }

    fun remove(onDone: () -> Unit) {
        val id = savedId.value ?: return onDone()
        appScope.launch {
            saver.flush()
            repo.remove(id)
            messenger.undoable("Catatan dipindahkan ke Sampah") { repo.restore(id) }
        }
        onDone()
    }

    fun restore() {
        val id = savedId.value ?: return
        launchSafe {
            repo.restore(id)
            _ui.update { it.copy(trashed = false) }
        }
    }

    /** Bagikan isi saat ini: [format] null = sebagai teks (tanpa berkas). */
    fun share(format: ShareFormat?) {
        val note = _ui.value.toShare()
        if (note.markdown.isBlank() && note.title == null) { messenger.show("Catatan masih kosong"); return }
        if (format == null) sharer.shareText(note)
        else launchSafe { if (sharer.shareFile(note, format)) messenger.show(TRUNCATED) }
    }

    /** Salin catatan sebagai gambar (bisa ditempel di chat & dokumen). */
    fun copyImage() {
        val note = _ui.value.toShare()
        if (note.markdown.isBlank() && note.title == null) return
        launchSafe {
            val truncated = sharer.copyImage(note)
            when {
                truncated -> messenger.show(TRUNCATED)
                // Android 13+ sudah menampilkan konfirmasi salin sendiri.
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> messenger.show("Gambar catatan disalin")
            }
        }
    }

    fun addTag(name: String) { savedId.value?.let { id -> launchSafe { tags.addByName(NOTE_ENTITY, id, listOf(name)) } } }
    fun removeTag(tag: TagRef) { savedId.value?.let { id -> launchSafe { tags.remove(NOTE_ENTITY, id, tag.id) } } }

    override fun onCleared() {
        saver.flushLater()
    }
}
