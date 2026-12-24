package com.rosyidputrar.taskify.feature.journal

import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import com.rosyidputrar.taskify.core.designsystem.component.launchSafe
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import android.os.Build
import androidx.compose.ui.graphics.toArgb
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.domain.journal.moodLabel
import com.rosyidputrar.taskify.core.domain.text.ShareFormat
import com.rosyidputrar.taskify.core.ui.share.ShareDoc
import com.rosyidputrar.taskify.core.ui.share.ShareService
import com.rosyidputrar.taskify.core.domain.editor.Autosaver
import com.rosyidputrar.taskify.core.domain.editor.SaveState
import com.rosyidputrar.taskify.core.domain.journal.ReflectionKind
import com.rosyidputrar.taskify.core.domain.journal.promptFor
import com.rosyidputrar.taskify.core.domain.journal.reflectionTemplate
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.domain.sandi.LockedPayload
import com.rosyidputrar.taskify.core.domain.sandi.LockedTable
import com.rosyidputrar.taskify.core.domain.sandi.LockedEditor
import com.rosyidputrar.taskify.core.domain.sandi.LockedPort
import com.rosyidputrar.taskify.core.store.journal.JournalRepository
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

/** Argumen editor: entri yang ada ([id]) atau draf baru di [date], opsional dengan templat refleksi. */
data class JournalEditorArgs(
    val id: String? = null,
    val date: String? = null,
    val template: ReflectionKind? = null,
    val from: String? = null,
    val to: String? = null,
    /** Mood yang sudah dipilih sebelum editor dibuka; langsung tersimpan sebagai entri baru. */
    val mood: Int? = null,
)

data class JournalDraftUi(
    val loaded: Boolean = false,
    val missing: Boolean = false,
    val id: String? = null,
    val date: String = "",
    val title: String = "",
    val body: TextFieldValue = TextFieldValue(),
    val mood: Int? = null,
    val pinned: Boolean = false,
    val trashed: Boolean = false,
    val prompt: String = "",
    /** Isi + mood dienkripsi dengan kunci brankas Sandi (judul & tanggal tetap terlihat). */
    val locked: Boolean = false,
    /** Entri terkunci yang isinya sedang terbuka (brankas terbuka & dekripsi berhasil). */
    val contentOpen: Boolean = false,
    /** Dekripsi gagal walau brankas terbuka (kunci lain / data rusak): pesan untuk pengguna. */
    val openError: String? = null,
) {
    /** Isi tersembunyi: entri terkunci yang belum dibuka — editor isi & mood tidak ditampilkan. */
    val contentHidden: Boolean get() = locked && !contentOpen
}

const val JOURNAL_ENTITY = "journal_entry"

private const val TRUNCATED = "Entri terlalu panjang — gambar dipotong. Pakai PDF untuk versi lengkap."

/** Entri untuk dibagikan / disalin: tanggal + mood jadi keterangan di bawah judul. */
fun JournalDraftUi.toShare() = ShareDoc(
    title = title.trim().ifEmpty { null },
    meta = listOfNotNull(date.takeIf { it.isNotEmpty() }?.let { Dates.format(it, "EEEE, d MMMM yyyy") }, moodLabel(mood)?.let { "Mood $it" })
        .joinToString(" · ").ifEmpty { null },
    markdown = body.text,
    label = "Jurnal",
    accent = TaskifyModule.Journal.light.toArgb(),
)

/**
 * Editor jurnal dengan simpan otomatis (port perilaku `JournalEditor` webapp):
 * draf baru baru dibuat di DB saat ada isi pertama; teks disimpan 0,7 dtk setelah berhenti
 * mengetik; mood/tanggal/pin langsung. State lokal adalah sumber kebenaran selama mengedit,
 * jadi data sinkron tidak menimpa ketikan. Simpan berjalan di scope aplikasi agar flush saat
 * layar ditutup tetap selesai.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class JournalEditorViewModel(
    args: JournalEditorArgs,
    private val repo: JournalRepository,
    private val tags: TagRepository,
    private val messenger: Messenger,
    private val appScope: CoroutineScope,
    private val sharer: ShareService,
    lockedPort: LockedPort? = null,
) : ViewModel() {
    private val _ui = MutableStateFlow(JournalDraftUi())
    val ui: StateFlow<JournalDraftUi> = _ui

    private val saver = Autosaver(appScope, if (args.id != null) SaveState.Saved else SaveState.Idle) { patch -> save(patch) }
    val saveState: StateFlow<SaveState> = saver.state

    private val savedId = MutableStateFlow(args.id)

    data class TagState(val selected: List<TagRef> = emptyList(), val all: List<TagRef> = emptyList())

    val tagState: StateFlow<TagState> = savedId.flatMapLatest { id ->
        if (id == null) flowOf(TagState()) else combine(tags.watchEntityTags(JOURNAL_ENTITY, id), tags.watchAll()) { s, a -> TagState(s, a) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TagState())

    /** Isi + mood terkunci Sandi: dibuka/disembunyikan mengikuti brankas (lihat [LockedEditor]). */
    private val locked = LockedEditor(
        LockedTable.Journal, lockedPort, viewModelScope,
        onReveal = { p, restored ->
            _ui.update { it.copy(body = TextFieldValue(p.content, TextRange(p.content.length)), mood = p.mood) }
            // Ketikan yang belum tersimpan saat brankas terkunci → simpan sekarang.
            if (restored) saver.queue(mapOf("content" to p.content, "mood" to p.mood), immediate = true)
        },
        onConceal = { _ui.update { it.copy(body = TextFieldValue(), mood = null) } },
        snapshot = { currentPayload() },
        onNotice = { messenger.show(it) },
        onUnlockedElsewhere = { reloadPlain() },
    )
    val vaultOpen: StateFlow<Boolean> = locked.vaultOpen

    init {
        val today = Dates.today()
        if (args.id != null) {
            launchSafe {
                val entry = repo.get(args.id)
                _ui.value = if (entry == null) {
                    JournalDraftUi(loaded = true, missing = true)
                } else {
                    JournalDraftUi(
                        loaded = true,
                        id = entry.id,
                        date = entry.entryDate,
                        title = entry.title.orEmpty(),
                        body = TextFieldValue(entry.content, TextRange(entry.content.length)),
                        mood = entry.mood,
                        pinned = entry.pinned,
                        trashed = entry.deletedAt != null,
                        prompt = promptFor(entry.entryDate),
                        locked = entry.locked,
                    )
                }
                if (entry != null) locked.attach(entry.id, entry.locked)
            }
        } else {
            val date = args.date ?: today
            val draft = if (args.template != null && args.from != null && args.to != null) reflectionTemplate(args.template, args.from, args.to) else null
            _ui.value = JournalDraftUi(
                loaded = true,
                date = date,
                title = draft?.title.orEmpty(),
                body = TextFieldValue(draft?.content.orEmpty(), TextRange(draft?.content?.length ?: 0)),
                prompt = promptFor(date),
                mood = args.mood,
            )
            if (args.mood != null) saver.queue(mapOf("mood" to args.mood), immediate = true)
            // Templat refleksi langsung disimpan sebagai draf supaya tidak hilang bila editor ditutup.
            if (draft != null) saver.queue(mapOf("title" to draft.title))
        }
    }

    init {
        // Status kunci (terkunci / terbuka / galat) dicerminkan ke state editor.
        viewModelScope.launch {
            locked.state.collect { st -> _ui.update { it.copy(locked = st.locked, contentOpen = st.open, openError = st.error) } }
        }
    }

    private fun currentPayload() = _ui.value.let { LockedPayload(it.body.text, it.mood) }

    /** Kunci entri dilepas di perangkat lain saat editor terbuka: muat isi teks biasanya. */
    private suspend fun reloadPlain() {
        val entry = repo.get(savedId.value ?: return) ?: return
        _ui.update { it.copy(body = TextFieldValue(entry.content, TextRange(entry.content.length)), mood = entry.mood) }
    }

    private suspend fun save(patch: Map<String, Any?>): Boolean {
        val id = savedId.value
        if (id == null) {
            val v = _ui.value
            if (v.title.isBlank() && v.body.text.isBlank() && v.mood == null) return false
            val newId = repo.create(v.date, v.title, v.body.text, v.mood, v.pinned)
            savedId.value = newId
            _ui.update { it.copy(id = newId) }
        } else {
            // Satu jalur tulis: baris terkunci → judul/tanggal/sematan dulu, lalu isi + mood sebagai
            // ciphertext dari editor (di gerbang yang sama dengan kunci/penyembunyian isi).
            locked.write(id, patch) { repo.update(id, it) }
        }
        return true
    }

    /** Mengetik di entri terkunci menunda kunci otomatis brankas (seperti interaksi di layar Sandi). */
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
        if (changed) { touchVault(); locked.edited() }
        _ui.update { it.copy(body = value) }
        if (changed) saver.queue(mapOf("content" to value.text))
    }

    fun setMood(mood: Int?) {
        if (_ui.value.contentHidden) return
        touchVault()
        locked.edited()
        _ui.update { it.copy(mood = mood) }
        saver.queue(mapOf("mood" to mood), immediate = true)
    }

    fun setDate(date: String) {
        _ui.update { it.copy(date = date, prompt = promptFor(date)) }
        saver.queue(mapOf("entry_date" to date), immediate = true)
    }

    fun togglePin() {
        val pinned = !_ui.value.pinned
        _ui.update { it.copy(pinned = pinned) }
        saver.queue(mapOf("is_pinned" to pinned), immediate = true)
    }

    /**
     * Kunci entri dengan brankas Sandi: isi & mood menjadi ciphertext, teks biasa dikosongkan.
     * Brankas harus terbuka (layar menawarkan membukanya dulu).
     */
    fun lockEntry() {
        if (!locked.available || _ui.value.locked) return
        if (!locked.vaultOpen.value) { messenger.show("Buka brankas Sandi dulu untuk mengunci entri"); return }
        launchSafe {
            saver.flush()
            val id = savedId.value ?: return@launchSafe messenger.show("Tulis sesuatu dulu sebelum mengunci entri")
            messenger.show(locked.lock(id) ?: "Entri dikunci dengan Sandi")
        }
    }

    /** Lepas kunci: isi yang sedang terbuka kembali menjadi teks biasa. */
    fun unlockEntry() {
        val id = savedId.value ?: return
        if (!_ui.value.locked || !_ui.value.contentOpen) return
        launchSafe {
            saver.flush()
            messenger.show(locked.unlock(id) ?: "Kunci entri dilepas")
        }
    }

    fun retry() { launchSafe { saver.flush() } }

    /** Dipanggil saat aplikasi ke latar / layar ditutup. */
    fun flush() { saver.flushLater() }

    /** Bagikan entri saat ini: [format] null = sebagai teks (tanpa berkas). */
    fun share(format: ShareFormat?) {
        if (_ui.value.contentHidden) { messenger.show("Buka brankas Sandi dulu"); return }
        val entry = _ui.value.toShare()
        if (entry.markdown.isBlank() && entry.title == null) { messenger.show("Entri masih kosong"); return }
        if (format == null) sharer.shareText(entry)
        else launchSafe { if (sharer.shareFile(entry, format)) messenger.show(TRUNCATED) }
    }

    /** Salin entri sebagai gambar. */
    fun copyImage() {
        if (_ui.value.contentHidden) { messenger.show("Buka brankas Sandi dulu"); return }
        val entry = _ui.value.toShare()
        if (entry.markdown.isBlank() && entry.title == null) return
        launchSafe {
            val truncated = sharer.copyImage(entry)
            when {
                truncated -> messenger.show(TRUNCATED)
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> messenger.show("Gambar jurnal disalin")
            }
        }
    }

    fun remove(onDone: () -> Unit) {
        val id = savedId.value ?: return onDone()
        appScope.launch {
            saver.flush()
            repo.remove(id)
            messenger.undoable("Entri jurnal dipindahkan ke Sampah") { repo.restore(id) }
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

    fun addTag(name: String) { savedId.value?.let { id -> launchSafe { tags.addByName(JOURNAL_ENTITY, id, listOf(name)) } } }
    fun removeTag(tag: TagRef) { savedId.value?.let { id -> launchSafe { tags.remove(JOURNAL_ENTITY, id, tag.id) } } }

    override fun onCleared() {
        saver.flushLater()
    }
}
