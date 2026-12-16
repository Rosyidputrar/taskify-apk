package com.rosyidputrar.taskify.feature.journal

import com.rosyidputrar.taskify.core.domain.home.ShortcutType
import com.rosyidputrar.taskify.core.ui.home.TodayPinMenuItem
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import com.rosyidputrar.taskify.core.designsystem.component.rememberHaptics
import com.rosyidputrar.taskify.core.domain.text.DocExport
import com.rosyidputrar.taskify.core.domain.text.ShareFormat
import com.rosyidputrar.taskify.core.ui.markdown.DoodleDialog
import com.rosyidputrar.taskify.core.ui.markdown.rememberEditorMedia
import com.rosyidputrar.taskify.core.ui.share.ShareSheet
import com.rosyidputrar.taskify.core.ui.share.confirmCopied
import com.rosyidputrar.taskify.core.ui.share.docShareSections
import com.rosyidputrar.taskify.core.designsystem.component.LoadingBlock
import com.rosyidputrar.taskify.core.files.AttachmentManager
import org.koin.compose.koinInject
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosyidputrar.taskify.core.designsystem.component.EmptyState
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.editor.SaveState
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.tasks.TagRef
import com.rosyidputrar.taskify.core.ui.DatePickerSheet
import com.rosyidputrar.taskify.core.ui.TagPicker
import com.rosyidputrar.taskify.core.domain.files.EntityType
import com.rosyidputrar.taskify.feature.attachments.AttachmentsSection
import com.rosyidputrar.taskify.feature.links.LinksSection
import com.rosyidputrar.taskify.core.ui.markdown.DateChip
import com.rosyidputrar.taskify.core.ui.markdown.EditorTopBar
import com.rosyidputrar.taskify.core.ui.markdown.PaperEditor
import com.rosyidputrar.taskify.feature.journal.component.MoodSlider
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun JournalEditorScreen(args: JournalEditorArgs, onBack: () -> Unit, onAiChat: ((String) -> Unit)? = null) {
    val vm: JournalEditorViewModel = koinViewModel(key = "journal-editor-$args") { parametersOf(args) }
    // Koin hanya diakses di Screen (aplikasi asli), bukan di Content — tes Robolectric
    // merender Content langsung tanpa Koin (lihat robolectric.properties).
    val attachmentManager: AttachmentManager = koinInject()
    val ui by vm.ui.collectAsStateWithLifecycle()
    // Item yang dibuka → shortcut launcher "terakhir dibuka" (aplikasi yang memutuskan boleh/tidak).
    LaunchedEffect(ui.id, ui.loaded, ui.title) {
        val id = ui.id
        if (ui.loaded && id != null && !ui.trashed) com.rosyidputrar.taskify.core.designsystem.component.RecentEntities.report("journal_entry", id, ui.title)
    }
    val saveState by vm.saveState.collectAsStateWithLifecycle()
    val tags by vm.tagState.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.flush() }
    val close = { vm.flush(); onBack() }
    BackHandler(onBack = close)
    JournalEditorContent(
        ui = ui,
        saveState = saveState,
        tags = tags.selected,
        allTags = tags.all,
        actions = object : JournalEditorActions {
            override fun back() = close()
            override fun retry() = vm.retry()
            override fun title(value: String) = vm.setTitle(value)
            override fun body(value: TextFieldValue) = vm.setBody(value)
            override fun mood(value: Int?) = vm.setMood(value)
            override fun date(value: String) = vm.setDate(value)
            override fun togglePin() = vm.togglePin()
            override fun remove() = vm.remove(onBack)
            override fun restore() = vm.restore()
            override fun addTag(name: String) = vm.addTag(name)
            override fun removeTag(tag: TagRef) = vm.removeTag(tag)
            override fun share(format: ShareFormat?) = vm.share(format)
            override fun copyImage() = vm.copyImage()
            override fun openAttachment(attachmentId: String) = vm.openAttachment(attachmentId)
            override suspend fun ensureId(): String? = vm.ensureId()
        },
        attachments = { id, readOnly -> AttachmentsSection(EntityType.JournalEntry, id, readOnly = readOnly, onTranscribe = vm::transcribeAudio) },
        links = { id, readOnly -> LinksSection(EntityType.JournalEntry, id, readOnly = readOnly) },
        onAiChat = onAiChat,
        attachmentManager = attachmentManager,
    )
}

interface JournalEditorActions {
    fun back()
    fun retry()
    fun title(value: String)
    fun body(value: TextFieldValue)
    fun mood(value: Int?)
    fun date(value: String)
    fun togglePin()
    fun remove()
    fun restore()
    fun addTag(name: String)
    fun removeTag(tag: TagRef)
    /** Bagikan entri: [format] null = kirim sebagai teks. */
    fun share(format: ShareFormat?) {}
    /** Salin entri sebagai gambar. */
    fun copyImage() {}
    /** Buka lampiran dari isi Baca (memutar rekaman, membuka berkas). */
    fun openAttachment(attachmentId: String) {}
    /** Simpan draf yang belum punya id — dipakai sebelum menempelkan lampiran pertama. */
    suspend fun ensureId(): String? = null
}

@Composable
fun JournalEditorContent(
    ui: JournalDraftUi,
    saveState: SaveState,
    tags: List<TagRef>,
    allTags: List<TagRef>,
    actions: JournalEditorActions,
    /** null = otomatis: entri yang sudah ada & berisi dibuka di mode Baca, entri baru di Tulis. */
    initialPreview: Boolean? = null,
    today: String = Dates.today(),
    attachments: @Composable (entryId: String, readOnly: Boolean) -> Unit = { _, _ -> },
    links: @Composable (entryId: String, readOnly: Boolean) -> Unit = { _, _ -> },
    /** null = tanpa entri AI (mis. pratinjau); terisi = menu "Bantu dengan AI" membuka chat dengan isi entri. */
    onAiChat: ((String) -> Unit)? = null,
    /**
     * Manajer lampiran yang diteruskan dari Screen (di aplikasi asli di-inject dari Koin).
     * Null = tanpa unggahan, mis. tes Robolectric tanpa Koin: editor tetap dirender.
     */
    attachmentManager: com.rosyidputrar.taskify.core.files.AttachmentManager? = null,
) {
    if (!ui.loaded) {
        // Krom tetap sama dengan editor; hanya area isi yang menunggu, jadi tidak ada
        // spinner layar penuh yang berkedip lalu berganti seluruh tata letak.
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            EditorTopBar(onBack = actions::back, saveState = SaveState.Idle, onRetry = {}, showSave = false)
            Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                LoadingBlock(label = "Memuat jurnal…", module = TaskifyModule.Journal)
            }
        }
        return
    }
    if (ui.missing) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            EditorTopBar(onBack = actions::back, saveState = SaveState.Idle, onRetry = {}, showSave = false)
            EmptyState(TaskifyModule.Journal, "Entri tidak ditemukan", "Entri ini mungkin sudah dihapus permanen atau belum tersinkron ke perangkat ini.")
        }
        return
    }
    var preview by rememberSaveable { mutableStateOf(initialPreview ?: (ui.id != null && ui.body.text.isNotBlank())) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    // Media Fase 2 (gambar inline & rekaman audio): butuh id entri yang sudah tersimpan.
    // Entri baru belum punya id: simpan dulu lewat actions.ensureId() saat media dipakai.
    val media = rememberEditorMedia(
        com.rosyidputrar.taskify.core.domain.files.EntityType.JournalEntry,
        ui.id,
        ui.body,
        actions::body,
        attachmentManager = attachmentManager,
        ensureEntityId = actions::ensureId,
    )
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Journal)
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val copy = { text: String, what: String ->
        clipboard.setText(AnnotatedString(text))
        haptics.tick()
        confirmCopied(context, what)
    }
    val doc = ui.toShare()
    val empty = ui.title.isBlank() && ui.body.text.isBlank()

    Box(Modifier.fillMaxSize()) {
    PaperEditor(
        module = TaskifyModule.Journal,
        title = ui.title,
        onTitleChange = actions::title,
        body = ui.body,
        onBodyChange = actions::body,
        bodyPlaceholder = "${ui.prompt}\n\nMarkdown didukung: **tebal**, _miring_, - daftar, - [ ] checklist",
        preview = preview,
        onPreviewChange = { preview = it },
        onPickImage = media.onPickImage,
        onRecordAudio = media.onRecordAudio,
        isRecording = media.isRecording,
        onDoodle = media.onDoodle,
        resolveImage = media.resolveImage,
        onOpenAttachment = actions::openAttachment,
        topBar = {
            EditorTopBar(
                onBack = actions::back,
                saveState = saveState,
                onRetry = actions::retry,
                leading = { DateChip(
                        Dates.format(ui.date, if (ui.date.take(4) == today.take(4)) "EEE, d MMM" else "d MMM yyyy"),
                        onClick = { picking = true },
                        module = TaskifyModule.Journal,
                        contentDescription = "Tanggal ${Dates.format(ui.date, "EEEE, d MMMM yyyy")}, ubah",
                    ) },
                actions = {
                    IconButton(onClick = { sharing = true }, enabled = !empty) {
                        Icon(Icons.Outlined.Share, contentDescription = "Bagikan")
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "Lainnya") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (ui.pinned) "Lepas sematan" else "Sematkan") },
                                leadingIcon = { Icon(if (ui.pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin, null, tint = if (ui.pinned) accent else LocalContentColor.current) },
                                onClick = { menu = false; actions.togglePin() },
                            )
                            TodayPinMenuItem(ShortcutType.Journal, ui.id, doc.title ?: "Jurnal", onDone = { menu = false })
                            DropdownMenuItem(
                                text = { Text("Salin teks") },
                                leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                                enabled = !empty,
                                onClick = { menu = false; copy(DocExport.plainText(doc.title, doc.markdown, doc.meta).trimEnd(), "Teks jurnal") },
                            )
                            DropdownMenuItem(
                                text = { Text("Salin sebagai Markdown") },
                                leadingIcon = { Icon(Icons.Outlined.Code, null) },
                                enabled = !empty,
                                onClick = { menu = false; copy(DocExport.markdown(doc.title, doc.markdown, doc.meta).trimEnd(), "Markdown") },
                            )
                            DropdownMenuItem(
                                text = { Text("Salin sebagai gambar") },
                                leadingIcon = { Icon(Icons.Outlined.Image, null) },
                                enabled = !empty,
                                onClick = { menu = false; haptics.tick(); actions.copyImage() },
                            )
                            if (onAiChat != null) {
                                DropdownMenuItem(
                                    text = { Text("Bantu dengan AI") },
                                    leadingIcon = { Icon(Icons.Outlined.AutoAwesome, null) },
                                    enabled = !empty,
                                    onClick = { menu = false; onAiChat(DocExport.aiContext(doc.title, doc.markdown, doc.meta)) },
                                )
                            }
                            if (ui.id != null && !ui.trashed) {
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Pindahkan ke Sampah") },
                                    leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                    onClick = { menu = false; actions.remove() },
                                )
                            }
                        }
                    }
                },
            )
        },
        banner = {
            if (ui.trashed) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Entri ini ada di Sampah.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                        FilledTonalButton(onClick = actions::restore) {
                            Icon(Icons.Outlined.RestoreFromTrash, null)
                            Text("Pulihkan", Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }
        },
        beforeBody = { MoodSlider(ui.mood, actions::mood, enabled = !preview) },
        afterBody = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (media.permissionDenied) {
                    Text(
                        "Izin mikrofon ditolak — rekaman suara tidak bisa dimulai. Aktifkan di Pengaturan aplikasi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (media.isRecording) {
                    Text(
                        "Merekam… ketuk ikon berhenti di toolbar untuk menyimpan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                // Lampiran (termasuk gambar & audio yang disisipkan ke isi) — urutan sama
                // dengan Catatan: isi → lampiran → tag → tautan.
                ui.id?.let { attachments(it, preview) }
                // Mode Baca tanpa tag: judul "Tag" tidak ditampilkan sendirian (tampak seperti bagian kosong).
                if (!preview || tags.isNotEmpty()) Text("Tag", style = MaterialTheme.typography.titleSmall)
                if (ui.id != null) {
                    TagPicker(tags, allTags, actions::addTag, actions::removeTag, enabled = !preview)
                } else {
                    Text("Tag & lampiran bisa ditambahkan setelah entri tersimpan.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                ui.id?.let { links(it, preview) }
            }
        },
    )

    // Mode Baca: tombol Ubah selalu terjangkau walau isi sudah digulir jauh.
    AnimatedVisibility(
        visible = preview && !ui.trashed,
        enter = scaleIn(initialScale = 0.8f) + fadeIn(),
        exit = scaleOut(targetScale = 0.8f) + fadeOut(),
        modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp),
    ) {
        ExtendedFloatingActionButton(
            onClick = { preview = false },
            icon = { Icon(Icons.Outlined.Edit, null) },
            text = { Text("Ubah") },
            containerColor = TaskifyTheme.modules.tint(TaskifyModule.Journal, MaterialTheme.colorScheme.surfaceContainerHigh),
            contentColor = MaterialTheme.colorScheme.onSurface,
        )
    }
    }

    if (sharing) {
        ShareSheet("Bagikan jurnal", TaskifyModule.Journal, docShareSections(), onPick = { format -> sharing = false; actions.share(format) }, onDismiss = { sharing = false })
    }
    if (picking) {
        DatePickerSheet(ui.date, today, allowClear = false, onPick = { picked -> picked?.let(actions::date); picking = false }, onDismiss = { picking = false })
    }
    // Coretan tangan (Fase 5): simpan sebagai gambar lampiran di isi.
    if (media.doodleOpen) {
        DoodleDialog(onSave = media.saveDoodle, onDismiss = media.dismissDoodle)
    }
}
