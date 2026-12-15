package com.rosyidputrar.taskify.core.ui.markdown

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.theme.onSurfaceMuted
import com.rosyidputrar.taskify.core.designsystem.component.IndexTab
import com.rosyidputrar.taskify.core.designsystem.theme.ContentWidth
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyMotion
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.editor.SaveState
import com.rosyidputrar.taskify.core.domain.text.Markdown
import com.rosyidputrar.taskify.core.ui.SaveIndicator

/** Bilah atas editor: kembali · [leading] (mis. chip tanggal) · status simpan · [actions]. */
@Composable
fun EditorTopBar(
    onBack: () -> Unit,
    saveState: SaveState,
    onRetry: () -> Unit,
    /** false saat konten masih dimuat: jangan tampilkan "Draf" untuk dokumen yang belum ada. */
    showSave: Boolean = true,
    leading: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    val largeFont = LocalDensity.current.fontScale > 1.3f
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali") }
        if (largeFont) {
            // Huruf besar: chip tanggal + status + aksi bisa melebihi lebar layar. Semua tetap
            // ada, tetapi dalam satu baris yang bisa digeser horizontal (pola FormatToolbar),
            // jadi tidak ada tombol yang terpotong.
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leading()
                Spacer(Modifier.width(8.dp))
                if (showSave) SaveIndicator(saveState, onRetry)
                actions()
            }
        } else {
            leading()
            Spacer(Modifier.weight(1f))
            if (showSave) SaveIndicator(saveState, onRetry)
            actions()
        }
    }
}

/** Chip tanggal di bilah atas editor. */
@Composable
fun DateChip(label: String, onClick: () -> Unit, module: TaskifyModule, contentDescription: String = "Ubah tanggal, $label") {
    val accent = TaskifyTheme.modules.accent(module)
    AssistChip(
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(Icons.Outlined.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp), tint = accent) },
        colors = AssistChipDefaults.assistChipColors(containerColor = TaskifyTheme.modules.tint(module, MaterialTheme.colorScheme.surface)),
        border = null,
        modifier = Modifier.semantics { this.contentDescription = contentDescription },
    )
}

/**
 * Editor "lembar kertas" bersama Jurnal & Catatan: judul serif, kolom tulis bergaris dengan
 * margin berwarna modul, mode Tulis/Baca (pratinjau dengan checklist yang bisa dicentang),
 * jumlah kata, dan bilah format yang menempel di atas keyboard.
 */
@Composable
fun PaperEditor(
    module: TaskifyModule,
    title: String,
    onTitleChange: (String) -> Unit,
    body: TextFieldValue,
    onBodyChange: (TextFieldValue) -> Unit,
    bodyPlaceholder: String,
    preview: Boolean,
    onPreviewChange: (Boolean) -> Unit,
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    titlePlaceholder: String = "Judul (opsional)",
    titleMaxLength: Int = 200,
    banner: @Composable ColumnScope.() -> Unit = {},
    beforeBody: @Composable ColumnScope.() -> Unit = {},
    afterBody: @Composable ColumnScope.() -> Unit = {},
    /** Null = tombol audio/galeri disembunyikan (mis. modul lampiran tidak tersedia). */
    onPickImage: (() -> Unit)? = null,
    onRecordAudio: (() -> Unit)? = null,
    isRecording: Boolean = false,
    onDoodle: (() -> Unit)? = null,
    /** Mengubah URL gambar `attachment:<id>` menjadi model Coil (File lokal). */
    resolveImage: ((String) -> Any?)? = null,
    /** Membuka lampiran dari isi Baca (mis. memutar rekaman suara). */
    onOpenAttachment: ((String) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val accent = TaskifyTheme.modules.accent(module)
    // Baris format kedua (T panel MIUI) — diingat antar rotasi, default tertutup.
    var formatExpanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxSize().background(colors.background).statusBarsPadding()) {
        topBar()
        Column(
            Modifier.weight(1f).fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = ContentWidth.reading)
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            banner()
            IndexTab(module)
            val titleStyle = MaterialTheme.typography.headlineMedium.copy(color = colors.onSurface)
            BasicTextField(
                value = title,
                onValueChange = { if (it.length <= titleMaxLength) onTitleChange(it) },
                textStyle = titleStyle,
                // Mode Baca: judul tidak bisa diketik (tidak memunculkan keyboard tanpa sengaja).
                readOnly = preview,
                cursorBrush = SolidColor(accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                singleLine = false,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Judul" },
                decorationBox = { inner ->
                    if (title.isEmpty()) Text(titlePlaceholder, style = titleStyle.copy(color = colors.onSurfaceMuted))
                    inner()
                },
            )
            beforeBody()
            Row(verticalAlignment = Alignment.CenterVertically) {
                SingleChoiceSegmentedButtonRow {
                    listOf("Tulis" to false, "Baca" to true).forEachIndexed { i, (label, value) ->
                        SegmentedButton(
                            selected = preview == value,
                            onClick = { onPreviewChange(value) },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                            icon = {},
                            label = { Text(label) },
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text("${Markdown.wordCount(body.text)} kata", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
            // Satu AnimatedContent: tinggi kontainer ikut dianimasikan, jadi tidak ada momen
            // dua isi hidup bersamaan (dulu tinggi halaman berlipat ±90 ms saat Tulis↔Baca).
            AnimatedContent(
                targetState = preview,
                contentKey = { it },
                transitionSpec = {
                    (TaskifyMotion.fadeThroughIn() togetherWith TaskifyMotion.fadeThroughOut())
                        .using(SizeTransform(clip = false))
                },
                label = "paper-mode",
            ) { isPreview ->
                if (isPreview) {
                    if (body.text.isBlank()) {
                        Text("Belum ada isi.", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                    } else SelectionContainer {
                        // Teks bisa diblok & disalin sebagian di mode Baca.
                        MarkdownText(
                            body.text,
                            accent = accent,
                            style = PreviewStyle,
                            onToggleChecklist = { line ->
                                val text = Markdown.toggleChecklistLine(body.text, line)
                                onBodyChange(TextFieldValue(text, TextRange(body.selection.start.coerceAtMost(text.length))))
                            },
                            resolveImage = resolveImage,
                            onOpenAttachment = onOpenAttachment,
                        )
                    }
                } else {
                    RuledMarkdownField(body, onBodyChange, bodyPlaceholder, accent, label = "Isi")
                }
            }
            afterBody()
            // Mode Baca: ruang untuk tombol mengambang (mis. "Ubah") agar tidak menutupi isi terakhir.
            val afterBodySpace by animateDpAsState(if (preview) 88.dp else 24.dp, TaskifyMotion.screenDpSpec, label = "paper-space")
            Spacer(Modifier.height(afterBodySpace))
        }
        // Toolbar ikut dianimasikan tingginya; dulu Surface muncul seketika sehingga area tulis
        // bergeser sebelum baris format sempat naik.
        AnimatedVisibility(
            visible = !preview,
            enter = fadeIn(tween(160)) + expandVertically(tween(200), expandFrom = Alignment.Bottom),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(160), shrinkTowards = Alignment.Bottom),
        ) {
            Surface(color = colors.surfaceContainer, modifier = Modifier.fillMaxWidth().imePadding()) {
                // Tablet (Fase 5): toolbar ikut kolom isi (maks 760dp, rata tengah), bukan
                // melebar penuh — tombol sejajar dengan teks di atasnya.
                Column(Modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = ContentWidth.reading).navigationBarsPadding()) {
                    HorizontalDivider(color = colors.outlineVariant)
                    FormatToolbar(
                        value = body,
                        onAction = { onBodyChange(body.applyMarkdown(it)) },
                        expanded = formatExpanded,
                        onToggleExpand = { formatExpanded = !formatExpanded },
                        onPickImage = onPickImage,
                        onRecordAudio = onRecordAudio,
                        isRecording = isRecording,
                        onDoodle = onDoodle,
                        // 16dp + padding internal baris (4dp) = 20dp, sejajar dengan teks isi.
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
        if (preview) Spacer(Modifier.navigationBarsPadding())
    }
}
