package com.rosyidputrar.taskify.feature.vault

import androidx.compose.runtime.LaunchedEffect
import com.rosyidputrar.taskify.core.designsystem.component.RecentEntities
import com.rosyidputrar.taskify.core.domain.home.ShortcutType
import com.rosyidputrar.taskify.core.ui.home.TodayPinMenuItem
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.rosyidputrar.taskify.core.designsystem.component.rememberHaptics
import com.rosyidputrar.taskify.core.designsystem.theme.SerifFamily
import com.rosyidputrar.taskify.core.domain.vault.SnippetExport
import com.rosyidputrar.taskify.core.domain.vault.SnippetFormat
import com.rosyidputrar.taskify.core.ui.share.ShareCode
import com.rosyidputrar.taskify.core.ui.share.ShareFile
import com.rosyidputrar.taskify.core.ui.share.ShareOption
import com.rosyidputrar.taskify.core.ui.share.ShareSection
import com.rosyidputrar.taskify.core.ui.share.ShareService
import com.rosyidputrar.taskify.core.ui.share.ShareSheet
import com.rosyidputrar.taskify.core.ui.share.confirmCopied
import com.rosyidputrar.taskify.feature.vault.component.TemplateDialog
import com.rosyidputrar.taskify.core.designsystem.component.DiscardChangesDialog
import com.rosyidputrar.taskify.core.designsystem.component.EmptyState
import com.rosyidputrar.taskify.core.designsystem.component.LoadingBlock
import com.rosyidputrar.taskify.core.designsystem.component.launchSafe
import com.rosyidputrar.taskify.core.designsystem.component.FitText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AssistChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosyidputrar.taskify.core.common.Ids
import com.rosyidputrar.taskify.core.designsystem.component.IndexTab
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.ContentWidth
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.vault.LANGUAGES
import com.rosyidputrar.taskify.core.domain.vault.SnippetFile
import com.rosyidputrar.taskify.core.domain.vault.SnippetLimits
import com.rosyidputrar.taskify.core.domain.vault.languageFromPath
import com.rosyidputrar.taskify.core.domain.vault.languageLabel
import com.rosyidputrar.taskify.core.domain.vault.snippetFileNameError
import com.rosyidputrar.taskify.core.domain.vault.templateVariables
import com.rosyidputrar.taskify.core.files.SnippetLink
import com.rosyidputrar.taskify.core.files.SnippetRevision
import com.rosyidputrar.taskify.core.files.SnippetVisibility
import com.rosyidputrar.taskify.core.store.vault.VaultRepository
import com.rosyidputrar.taskify.feature.vault.component.CodeView
import com.rosyidputrar.taskify.feature.vault.component.copyToClipboard
import com.rosyidputrar.taskify.feature.vault.component.looksSecret
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** Satu berkas dalam draf editor. [langTouched] = bahasa dipilih manual, jangan ditebak ulang. */
data class SnippetFileDraft(
    val id: String,
    val name: String,
    val language: String,
    val code: String,
    val langTouched: Boolean = true,
)

data class SnippetDraft(
    val loaded: Boolean = false,
    val id: String? = null,
    val title: String = "",
    val description: String = "",
    val files: List<SnippetFileDraft> = listOf(SnippetFileDraft(Ids.newId(), "snippet.ts", "typescript", "", langTouched = false)),
    val activeFile: Int = 0,
    val dirty: Boolean = false,
    val favorite: Boolean = false,
    /** id diminta tapi tidak ada di DB (dihapus permanen / belum tersinkron) — bukan draf baru. */
    val missing: Boolean = false,
) {
    val active: SnippetFileDraft? get() = files.getOrNull(activeFile) ?: files.firstOrNull()
    /** Kode berkas aktif (kompatibilitas tampilan satu berkas). */
    val code: String get() = active?.code ?: ""
    val language: String get() = active?.language ?: "plaintext"
    val nameError: String?
        get() = snippetFileNameError(files.map { SnippetFile(it.id, id ?: "", it.name, it.language, it.code, 0.0) })

    companion object {
        /** Draf satu berkas (snippet lama / tes). */
        fun single(id: String?, title: String, language: String, description: String, code: String, favorite: Boolean = false) =
            SnippetDraft(
                loaded = true, id = id, title = title, description = description,
                files = listOf(SnippetFileDraft(Ids.newId(), SnippetExport.fileName(title, language), language, code)),
                favorite = favorite,
            )
    }
}

/** Snippet untuk dibagikan / disalin (isi draf saat ini, termasuk yang belum disimpan). */
fun SnippetDraft.toShare() = ShareCode(
    title.trim().ifEmpty { "snippet" }, language, code, description.trim().ifEmpty { null },
    TaskifyModule.Vault.light.toArgb(),
    fileName = active?.name?.trim()?.ifEmpty { null },
    files = files.map { ShareFile(it.name, it.language, it.code) },
)

private const val TRUNCATED = "Kode terlalu panjang — gambar dipotong. Bagikan sebagai berkas untuk versi lengkap."

/** Editor snippet multi-berkas dengan simpan eksplisit (sama dengan webapp) + peringatan perubahan belum disimpan. */
/** Origin web publik untuk tautan /snippet/<kunci> (diisi dari PUBLIC_WEB_ORIGIN saat build). */
data class VaultConfig(val publicOrigin: String)

class SnippetEditorViewModel(
    private val id: String?,
    private val repo: VaultRepository,
    private val messenger: Messenger,
    private val sharer: ShareService,
    private val snippetsApi: com.rosyidputrar.taskify.core.files.SnippetsApi,
    private val config: VaultConfig,
) : ViewModel() {
    private val _draft = MutableStateFlow(SnippetDraft())
    val draft: StateFlow<SnippetDraft> = _draft
    /** Keadaan tautan dari server; null = belum termuat / tidak terjangkau. */
    private val _link = MutableStateFlow<SnippetLink?>(null)
    val link: StateFlow<SnippetLink?> = _link
    private val _revisions = MutableStateFlow<List<SnippetRevision>>(emptyList())
    val revisions: StateFlow<List<SnippetRevision>> = _revisions

    init {
        launchSafe {
            _draft.value = if (id == null) {
                SnippetDraft(loaded = true)
            } else {
                // id ada tapi barisnya tidak ada → state "tidak ditemukan" (sama seperti
                // Catatan/Jurnal), JANGAN buka draf kosong yang bisa tersimpan sebagai baru.
                repo.getSnippet(id)?.let { s ->
                    val stored = repo.getSnippetFiles(id)
                    val files = if (stored.isNotEmpty()) {
                        stored.map { SnippetFileDraft(it.id, it.name, it.language, it.code) }
                    } else {
                        listOf(SnippetFileDraft(Ids.newId(), SnippetExport.fileName(s.title, s.language), s.language, s.code))
                    }
                    SnippetDraft(true, s.id, s.title, s.description.orEmpty(), files, favorite = s.favorite)
                } ?: SnippetDraft(loaded = true, missing = true)
            }
        }
        if (id != null) {
            launchSafe { runCatching { snippetsApi.getLink(id) }.getOrNull()?.let { _link.value = it } }
            launchSafe { runCatching { snippetsApi.listRevisions(id) }.getOrNull()?.let { _revisions.value = it } }
            // Perubahan dari perangkat lain / hasil pulihkan revisi: segarkan draf selama
            // tidak ada suntingan lokal yang belum disimpan.
            launchSafe {
                repo.watchSnippetFiles(id).collect { stored ->
                    val d = _draft.value
                    if (!d.loaded || d.dirty || d.missing || stored.isEmpty()) return@collect
                    val fresh = stored.map { SnippetFileDraft(it.id, it.name, it.language, it.code) }
                    if (fresh.map { Triple(it.id, it.name, it.code) } != d.files.map { Triple(it.id, it.name, it.code) }) {
                        val s = repo.getSnippet(id)
                        _draft.value = d.copy(
                            title = s?.title ?: d.title,
                            description = s?.description.orEmpty(),
                            files = fresh,
                            activeFile = d.activeFile.coerceIn(0, fresh.lastIndex),
                        )
                    }
                }
            }
        }
    }

    fun linkUrl(): String? {
        val l = _link.value ?: return null
        val key = l.slug ?: l.token ?: return null
        return if (config.publicOrigin.isNotBlank()) com.rosyidputrar.taskify.core.domain.files.TempFiles.snippetShareUrl(config.publicOrigin, key) else "/snippet/$key"
    }

    fun slugError(slug: String): String? = com.rosyidputrar.taskify.core.domain.files.TempFiles.slugFormatError(slug)

    /** Simpan nama custom (visibilitas Publik); [onTaken] dipanggil dengan saran pengganti bila nama sudah dipakai. */
    fun savePublicSlug(slug: String, onTaken: (String) -> Unit) {
        val sid = _draft.value.id ?: return
        launchSafe {
            try {
                val check = snippetsApi.checkSlug(slug)
                val err = check.error
                when {
                    check.available -> { _link.value = snippetsApi.setLink(sid, SnippetVisibility.Public, slug); messenger.show("Tautan publik disimpan") }
                    err != null -> messenger.show(err)
                    else -> onTaken(check.suggestion ?: "$slug-2")
                }
            } catch (e: Exception) {
                messenger.show(e.message ?: "Gagal menyimpan tautan.")
            }
        }
    }

    fun applyPublicSlug(slug: String) {
        val sid = _draft.value.id ?: return
        launchSafe {
            try {
                _link.value = snippetsApi.setLink(sid, SnippetVisibility.Public, slug)
                messenger.show("Tautan publik disimpan")
            } catch (e: Exception) {
                messenger.show(e.message ?: "Gagal menyimpan tautan.")
            }
        }
    }

    fun setVisibility(visibility: SnippetVisibility) {
        val sid = _draft.value.id ?: return
        launchSafe {
            try {
                _link.value = snippetsApi.setLink(sid, visibility)
                messenger.show(
                    when (visibility) {
                        SnippetVisibility.Private -> "Snippet dijadikan privat"
                        SnippetVisibility.Secret -> "Tautan rahasia dibuat"
                        SnippetVisibility.Public -> "Tautan publik disimpan"
                    },
                )
            } catch (e: Exception) {
                messenger.show(e.message ?: "Gagal menyimpan visibilitas.")
            }
        }
    }

    fun regenerateToken() {
        val sid = _draft.value.id ?: return
        launchSafe {
            try {
                _link.value = snippetsApi.setLink(sid, SnippetVisibility.Secret, regenerate = true)
                messenger.show("Token baru dibuat")
            } catch (e: Exception) {
                messenger.show(e.message ?: "Gagal membuat token.")
            }
        }
    }

    fun restoreRevision(revision: SnippetRevision) {
        val sid = _draft.value.id ?: return
        launchSafe {
            try {
                snippetsApi.restoreRevision(sid, revision.id)
                _revisions.value = runCatching { snippetsApi.listRevisions(sid) }.getOrNull() ?: _revisions.value
                messenger.show("Revisi dipulihkan")
            } catch (e: Exception) {
                messenger.show(e.message ?: "Gagal memulihkan revisi.")
            }
        }
    }

    fun edit(block: (SnippetDraft) -> SnippetDraft) = _draft.update { block(it).copy(dirty = true) }

    fun save(onDone: () -> Unit) {
        val d = _draft.value
        if (d.missing || d.title.isBlank() || d.nameError != null) return
        launchSafe {
            val saved = repo.saveSnippet(
                d.id, d.title, d.description,
                d.files.mapIndexed { i, f -> SnippetFile(f.id, d.id ?: "", f.name, f.language, f.code, i.toDouble()) },
            )
            _draft.update { it.copy(id = saved, dirty = false) }
            messenger.show("Snippet disimpan")
            onDone()
        }
    }

    fun remove(onDone: () -> Unit) {
        val sid = _draft.value.id ?: return onDone()
        launchSafe {
            repo.removeSnippet(sid)
            messenger.undoable("Snippet dipindahkan ke Sampah") { repo.restoreSnippet(sid) }
            onDone()
        }
    }

    /** Favorit langsung tersimpan (tidak menunggu tombol Simpan). */
    fun toggleFavorite() {
        val d = _draft.value
        val sid = d.id ?: return
        _draft.update { it.copy(favorite = !d.favorite) }
        launchSafe { repo.setSnippetFavorite(sid, !d.favorite) }
    }

    /** [format] null = kirim sebagai teks (Markdown berpagar). */
    fun share(format: SnippetFormat?) {
        val code = _draft.value.toShare()
        if (_draft.value.files.all { it.code.isBlank() }) { messenger.show("Kode masih kosong"); return }
        if (format == null) sharer.shareCodeText(code)
        else launchSafe { if (sharer.shareCode(code, format)) messenger.show(TRUNCATED) }
    }

    fun copyImage() {
        val code = _draft.value.toShare()
        if (code.code.isBlank()) return
        launchSafe {
            val truncated = sharer.copyCodeImage(code)
            when {
                truncated -> messenger.show(TRUNCATED)
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> messenger.show("Gambar kode disalin")
            }
        }
    }
}

interface SnippetEditorActions {
    fun edit(block: (SnippetDraft) -> SnippetDraft)
    fun back()
    fun save()
    fun remove()
    fun toggleFavorite() {}
    /** [format] null = kirim sebagai teks. */
    fun share(format: SnippetFormat?) {}
    fun copyImage() {}
    fun linkUrl(): String? = null
    fun slugError(slug: String): String? = null
    fun savePublicSlug(slug: String, onTaken: (String) -> Unit) {}
    fun applyPublicSlug(slug: String) {}
    fun setVisibility(visibility: SnippetVisibility) {}
    fun regenerateToken() {}
    fun restoreRevision(revision: SnippetRevision) {}
}

@Composable
fun SnippetEditorScreen(id: String?, onBack: () -> Unit) {
    val vm: SnippetEditorViewModel = koinViewModel(key = "snippet-$id") { parametersOf(id) }
    val d by vm.draft.collectAsStateWithLifecycle()
    val link by vm.link.collectAsStateWithLifecycle()
    val revisions by vm.revisions.collectAsStateWithLifecycle()
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    val back = { if (d.dirty) confirmLeave = true else onBack() }
    BackHandler(onBack = back)
    SnippetEditorContent(
        d,
        object : SnippetEditorActions {
            override fun edit(block: (SnippetDraft) -> SnippetDraft) = vm.edit(block)
            override fun back() = back()
            override fun save() = vm.save(onBack)
            override fun remove() = vm.remove(onBack)
            override fun toggleFavorite() = vm.toggleFavorite()
            override fun share(format: SnippetFormat?) = vm.share(format)
            override fun copyImage() = vm.copyImage()
            override fun linkUrl(): String? = vm.linkUrl()
            override fun slugError(slug: String): String? = vm.slugError(slug)
            override fun savePublicSlug(slug: String, onTaken: (String) -> Unit) = vm.savePublicSlug(slug, onTaken)
            override fun applyPublicSlug(slug: String) = vm.applyPublicSlug(slug)
            override fun setVisibility(visibility: SnippetVisibility) = vm.setVisibility(visibility)
            override fun regenerateToken() = vm.regenerateToken()
            override fun restoreRevision(revision: SnippetRevision) = vm.restoreRevision(revision)
        },
        link = link,
        revisions = revisions,
    )
    if (confirmLeave) {
        DiscardChangesDialog(
            "snippet ini",
            onSave = { vm.save(onBack); confirmLeave = false },
            onDiscard = { confirmLeave = false; onBack() },
            onDismiss = { confirmLeave = false },
        )
    }
}

/** Pilihan bagikan snippet: teks, berkas aktif, Markdown semua berkas, zip, gambar. */
fun snippetShareSections(language: String): List<ShareSection<SnippetFormat?>> = listOf(
    ShareSection(null, listOf(ShareOption(null, "Kirim sebagai teks", "Blok kode Markdown — rapi di Slack, Discord, GitHub", Icons.AutoMirrored.Outlined.Chat))),
    ShareSection(
        "Sebagai berkas",
        listOf(
            ShareOption(SnippetFormat.Source, "${SnippetFormat.Source.label} (.${SnippetExport.extension(language)})", SnippetFormat.Source.hint, Icons.Outlined.Description),
            ShareOption(SnippetFormat.Markdown, "${SnippetFormat.Markdown.label} (.md)", SnippetFormat.Markdown.hint, Icons.Outlined.Code),
            ShareOption(SnippetFormat.Zip, SnippetFormat.Zip.label, SnippetFormat.Zip.hint, Icons.Outlined.FolderZip),
            ShareOption(SnippetFormat.Image, "${SnippetFormat.Image.label} (.png)", SnippetFormat.Image.hint, Icons.Outlined.Image),
        ),
    ),
)

/**
 * Snippet yang sudah ada dibuka di mode **Lihat** (kode berwarna, siap salin/bagikan) dengan
 * tombol "Ubah"; snippet baru langsung di mode Tulis. [initialPreview] null = otomatis.
 */
@Composable
fun SnippetEditorContent(
    d: SnippetDraft,
    actions: SnippetEditorActions,
    initialPreview: Boolean? = null,
    link: SnippetLink? = null,
    revisions: List<SnippetRevision> = emptyList(),
) {
    if (!d.loaded) {
        // Krom yang sama dengan editor; hanya area isi yang menunggu.
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = actions::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali") }
                Text("Snippet", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingBlock(label = "Memuat snippet…", module = TaskifyModule.Vault)
            }
        }
        return
    }
    if (d.missing) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = actions::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali") }
                Text("Snippet", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            }
            EmptyState(TaskifyModule.Vault, "Snippet tidak ditemukan", "Snippet ini mungkin sudah dihapus permanen atau belum tersinkron ke perangkat ini.")
        }
        return
    }
    // "Lanjutkan" di Hari ini & shortcut launcher: snippet yang baru dibuka.
    LaunchedEffect(d.id, d.title) { d.id?.let { RecentEntities.report("snippet", it, d.title) } }
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Vault)
    var preview by rememberSaveable { mutableStateOf(initialPreview ?: (d.id != null && d.code.isNotBlank())) }
    var langMenu by rememberSaveable { mutableStateOf(false) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    var template by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteFile by remember { mutableStateOf<SnippetFileDraft?>(null) }
    // Aksi bagikan yang menunggu konfirmasi karena kode tampak berisi rahasia.
    var pendingSecret by remember { mutableStateOf<(() -> Unit)?>(null) }
    val vars = templateVariables(d.code)
    val secret = d.files.any { looksSecret(it.code) }
    val empty = d.files.all { it.code.isBlank() }
    val guarded = { action: () -> Unit -> if (secret) pendingSecret = action else action() }
    val copy = { text: String, what: String ->
        copyToClipboard(context, d.title.ifBlank { "snippet" }, text, looksSecret(text))
        haptics.tick()
        confirmCopied(context, what)
    }
    val patchActive = { patch: (SnippetFileDraft) -> SnippetFileDraft ->
        actions.edit { draft ->
            draft.copy(files = draft.files.mapIndexed { i, f -> if (i == draft.activeFile) patch(f) else f })
        }
    }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = actions::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali") }
                Text(
                    when { d.id == null -> "Snippet baru"; preview -> "Snippet"; else -> "Ubah snippet" },
                    style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { guarded { copy(d.code, "Kode") } }, enabled = !empty) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Salin kode") }
                IconButton(onClick = { sharing = true }, enabled = !empty) { Icon(Icons.Outlined.Share, contentDescription = "Bagikan") }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "Lainnya") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        TodayPinMenuItem(ShortcutType.Snippet, d.id, d.title.ifBlank { "Snippet" }, onDone = { menu = false })
                        if (vars.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text("Isi variabel & salin") },
                                leadingIcon = { Icon(Icons.Outlined.EditNote, null) },
                                onClick = { menu = false; template = true },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Salin sebagai Markdown") },
                            leadingIcon = { Icon(Icons.Outlined.Code, null) },
                            enabled = !empty,
                            onClick = {
                                menu = false
                                guarded {
                                    val md = if (d.files.size > 1) {
                                        SnippetExport.markdownFiles(d.title, d.description.ifBlank { null }, d.files.map { SnippetFile(it.id, d.id ?: "", it.name, it.language, it.code, 0.0) })
                                    } else {
                                        SnippetExport.markdown(d.title, d.language, d.code, d.description.ifBlank { null })
                                    }
                                    copy(md.trimEnd(), "Markdown")
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Salin sebagai gambar") },
                            leadingIcon = { Icon(Icons.Outlined.Image, null) },
                            enabled = !empty,
                            onClick = { menu = false; guarded { haptics.tick(); actions.copyImage() } },
                        )
                        if (d.id != null) {
                            DropdownMenuItem(
                                text = { Text(if (d.favorite) "Hapus dari favorit" else "Favoritkan") },
                                leadingIcon = { Icon(if (d.favorite) Icons.Rounded.Star else Icons.Outlined.StarOutline, null, tint = if (d.favorite) accent else LocalContentColor.current) },
                                onClick = { menu = false; haptics.toggle(!d.favorite); actions.toggleFavorite() },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Pindahkan ke Sampah") },
                                leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                onClick = { menu = false; actions.remove() },
                            )
                        }
                    }
                }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = ContentWidth.reading).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IndexTab(TaskifyModule.Vault)
                if (preview) {
                    SnippetReadView(d, accent, vars) { index ->
                        actions.edit { it.copy(activeFile = index) }
                    }
                } else {
                    OutlinedTextField(d.title, { v -> actions.edit { it.copy(title = v) } }, label = { Text("Judul") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    // Chip berkas + tambah berkas
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        d.files.forEachIndexed { i, f ->
                            FilterChip(
                                selected = i == d.activeFile,
                                onClick = { actions.edit { it.copy(activeFile = i) } },
                                label = { Text(f.name.ifBlank { "(tanpa nama)" }, fontFamily = FontFamily.Monospace) },
                            )
                        }
                        IconButton(
                            onClick = {
                                actions.edit { draft ->
                                    if (draft.files.size >= SnippetLimits.MAX_FILES) return@edit draft
                                    val taken = draft.files.map { it.name.lowercase() }.toSet()
                                    var n = draft.files.size + 1
                                    while ("berkas-$n.txt" in taken) n++
                                    draft.copy(
                                        files = draft.files + SnippetFileDraft(Ids.newId(), "berkas-$n.txt", "plaintext", "", langTouched = false),
                                        activeFile = draft.files.size,
                                    )
                                }
                            },
                            enabled = d.files.size < SnippetLimits.MAX_FILES,
                        ) { Icon(Icons.Outlined.Add, contentDescription = "Tambah berkas") }
                    }
                    d.active?.let { active ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                active.name,
                                { v -> patchActive { f -> f.copy(name = v, language = if (f.langTouched) f.language else languageFromPath(v)) } },
                                label = { Text("Nama berkas") }, singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            Box {
                                AssistChip(onClick = { langMenu = true }, label = { Text(languageLabel(active.language)) })
                                DropdownMenu(expanded = langMenu, onDismissRequest = { langMenu = false }) {
                                    LANGUAGES.forEach { l -> DropdownMenuItem(text = { Text(l.label) }, onClick = { patchActive { it.copy(language = l.value, langTouched = true) }; langMenu = false }) }
                                }
                            }
                            IconButton(
                                onClick = { if (active.code.isBlank()) actions.edit { draft -> draft.copy(files = draft.files.filter { it.id != active.id }, activeFile = 0) } else confirmDeleteFile = active },
                                enabled = d.files.size > 1,
                            ) { Icon(Icons.Outlined.Delete, contentDescription = "Hapus berkas ini") }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SingleChoiceSegmentedButtonRow {
                            listOf("Tulis" to false, "Lihat" to true).forEachIndexed { i, (label, v) ->
                                SegmentedButton(selected = preview == v, onClick = { preview = v }, shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {}, label = { FitText(label) })
                            }
                        }
                        Text("${d.files.size} berkas", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                    d.nameError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error) }
                    Surface(color = colors.surfaceContainerHigh, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                        BasicTextField(
                            value = d.code,
                            onValueChange = { v -> patchActive { it.copy(code = v) } },
                            textStyle = TaskifyTextStyles.code.copy(color = colors.onSurface),
                            cursorBrush = SolidColor(accent),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp).horizontalScroll(rememberScrollState()).padding(12.dp).semantics { contentDescription = "Kode" },
                            decorationBox = { inner ->
                                if (d.code.isEmpty()) Text("// Tempel kode di sini\n// Pakai {{nama}} untuk variabel template", style = TaskifyTextStyles.code, color = colors.onSurfaceVariant)
                                inner()
                            },
                        )
                    }
                    if (vars.isNotEmpty()) Text("Variabel template: " + vars.joinToString { "{{$it}}" }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    OutlinedTextField(d.description, { v -> actions.edit { it.copy(description = v) } }, label = { Text("Deskripsi (opsional)") }, modifier = Modifier.fillMaxWidth())
                }
                if (d.id != null) {
                    VisibilitySection(link, actions, guarded)
                    if (revisions.isNotEmpty()) RevisionsSection(revisions, d.dirty, actions)
                }
                // Ruang untuk tombol mengambang "Ubah" di mode Lihat.
                Spacer(Modifier.height(if (preview) 88.dp else 12.dp))
            }
            // Bilah simpan: selalu di mode Tulis, dan di mode Lihat bila ada perubahan belum disimpan.
            if (!preview || d.dirty) {
                Surface(color = colors.surfaceContainer, modifier = Modifier.fillMaxWidth().imePadding()) {
                    Button(onClick = actions::save, enabled = d.title.isNotBlank() && d.nameError == null, modifier = Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth()) {
                        Text(if (d.id == null) "Simpan snippet" else "Simpan perubahan")
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = preview,
            enter = scaleIn(initialScale = 0.8f) + fadeIn(),
            exit = scaleOut(targetScale = 0.8f) + fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 20.dp, bottom = if (d.dirty) 84.dp else 20.dp),
        ) {
            ExtendedFloatingActionButton(
                onClick = { preview = false },
                icon = { Icon(Icons.Outlined.Edit, null) },
                text = { Text("Ubah") },
                containerColor = TaskifyTheme.modules.tint(TaskifyModule.Vault, colors.surfaceContainerHigh),
                contentColor = colors.onSurface,
            )
        }
    }

    if (sharing) {
        ShareSheet("Bagikan snippet", TaskifyModule.Vault, snippetShareSections(d.language), onPick = { f -> sharing = false; guarded { actions.share(f) } }, onDismiss = { sharing = false })
    }
    if (template) TemplateDialog(d.code, onDismiss = { template = false }) { filled -> template = false; guarded { copy(filled, "Kode") } }
    confirmDeleteFile?.let { file ->
        AlertDialog(
            onDismissRequest = { confirmDeleteFile = null },
            title = { Text("Hapus berkas “${file.name}”?") },
            text = { Text("Berkas ini ikut terhapus saat snippet disimpan.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteFile = null
                    actions.edit { draft -> draft.copy(files = draft.files.filter { it.id != file.id }, activeFile = 0) }
                }) { Text("Hapus berkas") }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteFile = null }) { Text("Batal") } },
        )
    }
    pendingSecret?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingSecret = null },
            icon = { Icon(Icons.Outlined.WarningAmber, null) },
            title = { Text("Kode tampak berisi rahasia") },
            text = { Text("Ada kata seperti token, password, atau API key di kode ini. Pastikan tidak ada kunci asli sebelum membagikannya ke luar Taskify.") },
            confirmButton = { TextButton(onClick = { pendingSecret = null; action() }) { Text("Tetap bagikan") } },
            dismissButton = { TextButton(onClick = { pendingSecret = null }) { Text("Batal") } },
        )
    }
}

/** Visibilitas & tautan: Privat / Rahasia (token) / Publik (nama custom). */
@Composable
private fun VisibilitySection(link: SnippetLink?, actions: SnippetEditorActions, guarded: (() -> Unit) -> Unit) {
    val context = LocalContext.current
    var input by rememberSaveable(link?.slug) { mutableStateOf(link?.slug ?: "") }
    var taken by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmPrivate by rememberSaveable { mutableStateOf(false) }
    var confirmRegenerate by rememberSaveable { mutableStateOf(false) }
    val candidate = input.trim().lowercase()
    val error = if (candidate.isEmpty()) null else actions.slugError(candidate)
    val visibility = link?.visibility ?: SnippetVisibility.Private
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider()
        Text("Visibilitas & tautan", style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(
                SnippetVisibility.Private to "Privat",
                SnippetVisibility.Secret to "Rahasia",
                SnippetVisibility.Public to "Publik",
            ).forEachIndexed { i, (v, label) ->
                SegmentedButton(
                    selected = visibility == v,
                    onClick = {
                        when (v) {
                            SnippetVisibility.Private -> if (visibility != SnippetVisibility.Private) confirmPrivate = true
                            SnippetVisibility.Secret -> guarded { actions.setVisibility(v) }
                            SnippetVisibility.Public -> Unit // dipasang lewat form nama custom di bawah
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(i, 3), icon = {}, label = { FitText(label) },
                )
            }
        }
        Text(
            when (visibility) {
                SnippetVisibility.Private -> "Hanya kamu. Tidak ada tautan."
                SnippetVisibility.Secret -> "Hanya yang punya tautan token acak yang bisa membaca. Tidak terdaftar di mana pun."
                SnippetVisibility.Public -> "Publik — siapa pun bisa membuka snippet ini. Perubahan langsung terlihat."
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        actions.linkUrl()?.let { url ->
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    SelectionContainer(Modifier.weight(1f)) {
                        Text(url, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), maxLines = 2)
                    }
                    IconButton(onClick = {
                        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Tautan snippet", url))
                    }) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Salin tautan") }
                }
            }
        }
        if (visibility == SnippetVisibility.Secret) {
            TextButton(onClick = { confirmRegenerate = true }) {
                Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Buat ulang token")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("/snippet/", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                input, { if (it.length <= 60) input = it },
                placeholder = { Text("mis. fetch-timeout") }, singleLine = true,
                isError = error != null,
                supportingText = { Text(error ?: "Nama custom untuk tautan publik.") },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(
                onClick = { guarded { actions.savePublicSlug(candidate) { taken = it } } },
                enabled = error == null && candidate.isNotEmpty() && candidate != (link?.slug ?: ""),
            ) { Text(if (visibility == SnippetVisibility.Public) "Ganti" else "Buat tautan publik") }
        }
    }
    taken?.let { suggestion ->
        AlertDialog(
            onDismissRequest = { taken = null },
            title = { Text("Nama sudah dipakai") },
            text = { Text("Nama “$candidate” sudah digunakan snippet lain. Pakai “$suggestion” sekarang, atau edit lagi namanya.") },
            confirmButton = {
                TextButton(onClick = { taken = null; input = suggestion; actions.applyPublicSlug(suggestion) }) { Text("Pakai $suggestion") }
            },
            dismissButton = { TextButton(onClick = { taken = null }) { Text("Edit lagi") } },
        )
    }
    if (confirmPrivate) AlertDialog(
        onDismissRequest = { confirmPrivate = false },
        title = { Text("Jadikan privat?") },
        text = { Text("Tautan langsung berhenti bekerja untuk siapa pun yang sudah menerimanya.") },
        confirmButton = { TextButton(onClick = { confirmPrivate = false; actions.setVisibility(SnippetVisibility.Private) }) { Text("Jadikan privat") } },
        dismissButton = { TextButton(onClick = { confirmPrivate = false }) { Text("Batal") } },
    )
    if (confirmRegenerate) AlertDialog(
        onDismissRequest = { confirmRegenerate = false },
        title = { Text("Buat ulang token?") },
        text = { Text("Tautan rahasia lama langsung berhenti bekerja. Bagikan tautan baru setelahnya.") },
        confirmButton = { TextButton(onClick = { confirmRegenerate = false; actions.regenerateToken() }) { Text("Buat ulang token") } },
        dismissButton = { TextButton(onClick = { confirmRegenerate = false }) { Text("Batal") } },
    )
}

/** Riwayat revisi server: snapshot tiap perubahan isi, bisa dipulihkan. */
@Composable
private fun RevisionsSection(revisions: List<SnippetRevision>, dirty: Boolean, actions: SnippetEditorActions) {
    var confirmRestore by remember { mutableStateOf<SnippetRevision?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider()
        Text("Riwayat revisi", style = MaterialTheme.typography.labelLarge)
        if (dirty) Text("Simpan perubahan dulu sebelum memulihkan revisi.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        revisions.forEachIndexed { i, r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${r.createdAt.take(16).replace('T', ' ')} · ${r.fileCount} berkas" + if (i == 0) " · terbaru" else "",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                )
                if (i > 0) TextButton(onClick = { confirmRestore = r }, enabled = !dirty) { Text("Pulihkan") }
            }
        }
    }
    confirmRestore?.let { r ->
        AlertDialog(
            onDismissRequest = { confirmRestore = null },
            title = { Text("Pulihkan revisi ini?") },
            text = { Text("Isi snippet kembali ke keadaan revisi itu. Keadaan sekarang tetap tercatat sebagai revisi.") },
            confirmButton = { TextButton(onClick = { confirmRestore = null; actions.restoreRevision(r) }) { Text("Pulihkan") } },
            dismissButton = { TextButton(onClick = { confirmRestore = null }) { Text("Batal") } },
        )
    }
}

/** Tampilan Lihat: judul, info bahasa & ukuran, deskripsi, berkas aktif berwarna bernomor baris. */
@Composable
private fun SnippetReadView(d: SnippetDraft, accent: Color, vars: List<String>, onSelectFile: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(d.title.ifBlank { "Tanpa judul" }, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = SerifFamily))
            val lines = if (d.code.isEmpty()) 0 else d.code.trimEnd('\n').lines().size
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = TaskifyTheme.modules.tint(TaskifyModule.Vault, colors.surface), shape = MaterialTheme.shapes.small) {
                    Text(languageLabel(d.language), style = MaterialTheme.typography.labelLarge, color = accent, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                }
                Text("$lines baris · ${d.code.length} karakter", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                if (d.favorite) Icon(Icons.Rounded.Star, contentDescription = "Favorit", tint = accent, modifier = Modifier.size(18.dp))
            }
            d.description.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant) }
            if (d.files.size > 1) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    d.files.forEachIndexed { i, f ->
                        FilterChip(
                            selected = i == d.activeFile,
                            onClick = { onSelectFile(i) },
                            label = { Text(f.name, fontFamily = FontFamily.Monospace) },
                        )
                    }
                }
            }
            CodeView(d.code.ifEmpty { " " }, d.language)
            if (vars.isNotEmpty()) Text("Variabel template: " + vars.joinToString { "{{$it}}" } + " — isi lewat menu ⋮ saat menyalin.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}
