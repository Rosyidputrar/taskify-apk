package com.rosyidputrar.taskify.feature.notes

import com.rosyidputrar.taskify.core.domain.sandi.LockedPayload
import com.rosyidputrar.taskify.core.domain.sandi.LockedTable
import com.rosyidputrar.taskify.core.domain.sandi.splitLockedPatch
import com.rosyidputrar.taskify.core.domain.sandi.LockedEditor
import com.rosyidputrar.taskify.core.domain.sandi.LockedPort

import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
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
    /** Isi dienkripsi dengan kunci brankas Sandi (judul & tanggal tetap terlihat). */
    val locked: Boolean = false,
    /** Catatan terkunci yang isinya sedang terbuka (brankas terbuka & dekripsi berhasil). */
    val contentOpen: Boolean = false,
    /** Dekripsi gagal walau brankas terbuka (kunci lain / data rusak). */
    val openError: String? = null,
) {
    /** Catatan terkunci yang belum dibuka — editor isi tidak ditampilkan. */
    val contentHidden: Boolean get() = locked && !contentOpen
}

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
    lockedPort: LockedPort? = null,
) : ViewModel() {
    private val _ui = MutableStateFlow(NoteDraftUi())
    val ui: StateFlow<NoteDraftUi> = _ui
    private val savedId = MutableStateFlow(args.id)
    private val saver = Autosaver(appScope, if (args.id != null) SaveState.Saved else SaveState.Idle) { save(it) }
    val saveState: StateFlow<SaveState> = saver.state

    data class TagState(val selected: List<TagRef> = emptyList(), val all: List<TagRef> = emptyList())

    val tagState: StateFlow<TagState> = savedId.flatMapLatest { id ->
        if (id == null) flowOf(TagState()) else combine(tags.watchEntityTags(NOTE_ENTITY, id), tags.watchAll()) { s, a -> TagState(s, a) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TagState())

    /** Isi terkunci Sandi: dibuka/disembunyikan mengikuti brankas (lihat [LockedEditor]). */
    private val locked = LockedEditor(
        LockedTable.Notes, lockedPort, viewModelScope,
        onReveal = { p, restored ->
            _ui.update { it.copy(body = TextFieldValue(p.content, TextRange(p.content.length))) }
            // Ketikan yang belum tersimpan saat brankas terkunci → simpan sekarang.
            if (restored) saver.queue(mapOf("content" to p.content), immediate = true)
        },
        onConceal = { _ui.update { it.copy(body = TextFieldValue()) } },
        snapshot = { currentPayload() },
        hasUnsaved = { saver.state.value.let { it != SaveState.Saved && it != SaveState.Idle } },
    )
    val vaultOpen: StateFlow<Boolean> = locked.vaultOpen

    init {
        if (args.id != null) {
            launchSafe {
                val note = repo.get(args.id)
                _ui.value = note?.let {
                    NoteDraftUi(
                        loaded = true,
                        id = it.id,
                        date = it.noteDate,
                        title = it.title.orEmpty(),
                        body = TextFieldValue(it.content, TextRange(it.content.length)),
                        pinned = it.pinned,
                        trashed = it.deletedAt != null,
                        locked = it.locked,
                    )
                } ?: NoteDraftUi(loaded = true, missing = true)
                if (note != null) locked.attach(note.id, note.locked)
            }
        } else {
            _ui.value = NoteDraftUi(loaded = true, date = args.date)
        }
    }

    init {
        // Status kunci (terkunci / terbuka / galat) dicerminkan ke state editor.
        viewModelScope.launch {
            locked.state.collect { st -> _ui.update { it.copy(locked = st.locked, contentOpen = st.open, openError = st.error) } }
        }
    }

    private fun currentPayload() = LockedPayload(_ui.value.body.text)

    private suspend fun save(patch: Map<String, Any?>): Boolean {
        val id = savedId.value
        if (id != null && locked.state.value.locked) {
            // Isi baris terkunci hanya ditulis sebagai ciphertext; isi yang belum dibuka tidak pernah ditulis.
            val (payload, rest) = splitLockedPatch(currentPayload(), patch)
            // Payload dibaca ulang dari editor di dalam gerbang LockedEditor (tidak pernah isi kosong hasil penyembunyian).
            if (payload != null) locked.save(id)
            if (rest.isNotEmpty()) repo.update(id, rest)
            return true
        }
        if (id == null) {
            val v = _ui.value
            if (v.title.isBlank() && v.body.text.isBlank()) return false
            val newId = repo.create(v.date, v.title, v.body.text, v.pinned)
            savedId.value = newId
            _ui.update { it.copy(id = newId) }
        } else {
            repo.update(id, patch)
        }
        return true
    }

    /** Mengetik di catatan terkunci menunda kunci otomatis brankas. */
    private fun touchVault() = locked.touch()

    fun setTitle(title: String) {
        if (title == _ui.value.title) return
        touchVault()
        _ui.update { it.copy(title = title) }
        saver.queue(mapOf("title" to title))
    }

    fun setBody(value: TextFieldValue) {
        if (_ui.value.contentHidden) return
        val changed = value.text != _ui.value.body.text
        if (changed) touchVault()
        _ui.update { it.copy(body = value) }
        if (changed) saver.queue(mapOf("content" to value.text))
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

    /** Kunci catatan dengan brankas Sandi: isi menjadi ciphertext, teks biasa dikosongkan. */
    fun lockNote() {
        if (!locked.available || _ui.value.locked) return
        if (!locked.vaultOpen.value) { messenger.show("Buka brankas Sandi dulu untuk mengunci catatan"); return }
        launchSafe {
            saver.flush()
            val id = savedId.value ?: return@launchSafe messenger.show("Tulis sesuatu dulu sebelum mengunci catatan")
            messenger.show(locked.lock(id, currentPayload()) ?: "Catatan dikunci dengan Sandi")
        }
    }

    /** Lepas kunci: isi yang sedang terbuka kembali menjadi teks biasa. */
    fun unlockNote() {
        val id = savedId.value ?: return
        if (!_ui.value.locked || !_ui.value.contentOpen) return
        launchSafe {
            saver.flush()
            messenger.show(locked.unlock(id, currentPayload()) ?: "Kunci catatan dilepas")
        }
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
        if (_ui.value.contentHidden) { messenger.show("Buka brankas Sandi dulu"); return }
        val note = _ui.value.toShare()
        if (note.markdown.isBlank() && note.title == null) { messenger.show("Catatan masih kosong"); return }
        if (format == null) sharer.shareText(note)
        else launchSafe { if (sharer.shareFile(note, format)) messenger.show(TRUNCATED) }
    }

    /** Salin catatan sebagai gambar (bisa ditempel di chat & dokumen). */
    fun copyImage() {
        if (_ui.value.contentHidden) { messenger.show("Buka brankas Sandi dulu"); return }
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
