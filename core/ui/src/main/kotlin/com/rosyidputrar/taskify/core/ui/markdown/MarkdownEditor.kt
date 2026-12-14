package com.rosyidputrar.taskify.core.ui.markdown

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.rounded.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.FormatStrikethrough
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.theme.onSurfaceMuted
import androidx.compose.ui.unit.sp
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyMotion
import com.rosyidputrar.taskify.core.domain.editor.EditState
import com.rosyidputrar.taskify.core.domain.editor.MarkdownAction
import com.rosyidputrar.taskify.core.domain.editor.MarkdownEdit

fun TextFieldValue.toEdit() = EditState(text, selection.start, selection.end)
fun EditState.toField() = TextFieldValue(text, TextRange(start, end))

fun TextFieldValue.applyMarkdown(action: MarkdownAction): TextFieldValue = MarkdownEdit.apply(toEdit(), action).toField()

/** Perubahan dari keyboard: Enter pintar (Fase 3) — daftar dilanjutkan, paragraf baru diberi baris kosong. */
fun TextFieldValue.withListContinuation(next: TextFieldValue): TextFieldValue =
    MarkdownEdit.smartEnter(toEdit(), next.toEdit())?.toField() ?: next

/**
 * Gaya langsung di mode Tulis (Fase 3): tebal, miring, coret, garis bawah, highlight, kode,
 * dan tautan terlihat saat mengetik, bukan hanya di Baca. Penanda Markdown tetap ditulis
 * (lihat buildInlineRaw) sehingga panjang teks tidak berubah — hanya gaya — dan
 * OffsetMapping.Identity valid. Performa: diingat per teks, jadi pengetikan
 * tidak membangun ulang gaya dari nol setiap recomposition yang tidak mengubah teks.
 */
@Composable
private fun rememberMarkdownTransformation(accent: Color): VisualTransformation {
    val colors = MaterialTheme.colorScheme
    val codeBg = colors.surfaceContainerHighest
    val highlightBg = colors.tertiaryContainer
    return remember(accent, codeBg, highlightBg) {
        VisualTransformation { text ->
            val styled = buildInlineRaw(text.text, accent, codeBg, highlightBg)
            TransformedText(styled, OffsetMapping.Identity)
        }
    }
}

private val LINE_HEIGHT = 28.sp

/**
 * Kolom tulis "kertas bergaris": garis tipis setiap baris dan garis margin berwarna modul di kiri,
 * seperti halaman buku catatan. Ctrl/⌘ + B / I / K untuk tebal, miring, tautan (keyboard fisik).
 */
@Composable
fun RuledMarkdownField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    accent: Color,
    modifier: Modifier = Modifier,
    label: String = "Isi",
    minLines: Int = 10,
) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyLarge.copy(
        color = colors.onSurface,
        lineHeight = LINE_HEIGHT,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
    val rule = colors.outlineVariant.copy(alpha = 0.55f)
    val margin = accent.copy(alpha = 0.45f)
    val transformation = rememberMarkdownTransformation(accent)
    BasicTextField(
        value = value,
        onValueChange = { onValueChange(value.withListContinuation(it)) },
        textStyle = style,
        visualTransformation = transformation,
        cursorBrush = SolidColor(accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = label }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || !(event.isCtrlPressed || event.isMetaPressed)) return@onPreviewKeyEvent false
                val action = when (event.key) {
                    Key.B -> MarkdownAction.Bold
                    Key.I -> MarkdownAction.Italic
                    Key.K -> MarkdownAction.Link
                    else -> null
                } ?: return@onPreviewKeyEvent false
                onValueChange(value.applyMarkdown(action))
                true
            },
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = (LINE_HEIGHT.value * minLines).dp)
                    .drawBehind {
                        val step = LINE_HEIGHT.toPx()
                        var y = step
                        while (y <= size.height + 0.5f) {
                            drawLine(rule, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                            y += step
                        }
                        val x = 10.dp.toPx()
                        drawLine(margin, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5.dp.toPx())
                        // Panduan indent (Fase 3): garis vertikal samar tiap tingkat (18dp,
                        // sama dengan indent daftar di Baca), agar sub-item terlihat bertingkat
                        // saat mengetik, bukan hanya setelah beralih ke Baca.
                        val guide = rule.copy(alpha = 0.25f)
                        for (level in 1..4) {
                            val gx = (22 + level * 18).dp.toPx()
                            if (gx < size.width) drawLine(guide, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1.dp.toPx())
                        }
                    }
                    .padding(start = 22.dp, end = 4.dp),
            ) {
                if (value.text.isEmpty()) Text(placeholder, style = style.copy(color = colors.onSurfaceMuted))
                inner()
            }
        },
    )
}

private data class Tool(val label: String, val icon: ImageVector?, val action: MarkdownAction, val text: String? = null)

/** Baris utama — selalu terlihat di mode Tulis. */
private val MAIN_TOOLS = listOf(
    Tool("Tebal", Icons.Rounded.FormatBold, MarkdownAction.Bold),
    Tool("Miring", Icons.Rounded.FormatItalic, MarkdownAction.Italic),
    Tool("Coret", Icons.Rounded.FormatStrikethrough, MarkdownAction.Strike),
    Tool("Garis bawah", Icons.Rounded.FormatUnderlined, MarkdownAction.Underline),
    Tool("Highlight", Icons.Rounded.Highlight, MarkdownAction.Highlight),
    Tool("Checklist", Icons.Rounded.Checklist, MarkdownAction.Checklist),
    Tool("Daftar", Icons.AutoMirrored.Rounded.FormatListBulleted, MarkdownAction.Bullet),
    Tool("Daftar bernomor", Icons.Rounded.FormatListNumbered, MarkdownAction.Numbered),
    Tool("Kutipan", Icons.Rounded.FormatQuote, MarkdownAction.Quote),
    Tool("Kode", Icons.Rounded.Code, MarkdownAction.Code),
    Tool("Tautan", Icons.Rounded.Link, MarkdownAction.Link),
)

/**
 * Baris kedua — muncul saat tombol T ditekan (seperti MIUI `rich_text_switch`).
 * Urutan mengikuti baris format MIUI: H1, H2, H3, Lebih besar, Lebih kecil, lalu
 * Pembatas, Rata tengah, Rata kanan, Indent kanan, Indent kiri.
 */
private val EXPANDED_TOOLS = listOf(
    Tool("Judul 1", null, MarkdownAction.Heading1, "H1"),
    Tool("Judul 2", null, MarkdownAction.Heading2, "H2"),
    Tool("Judul 3", null, MarkdownAction.Heading3, "H3"),
    Tool("Lebih besar", Icons.Rounded.TextIncrease, MarkdownAction.Larger),
    Tool("Lebih kecil", Icons.Rounded.TextDecrease, MarkdownAction.Smaller),
    Tool("Pembatas", Icons.Rounded.HorizontalRule, MarkdownAction.Divider),
    Tool("Rata tengah", Icons.Rounded.FormatAlignCenter, MarkdownAction.AlignCenter),
    Tool("Rata kanan", Icons.AutoMirrored.Rounded.FormatAlignRight, MarkdownAction.AlignRight),
    Tool("Indent kanan", Icons.AutoMirrored.Rounded.FormatIndentIncrease, MarkdownAction.Indent),
    Tool("Indent kiri", Icons.AutoMirrored.Rounded.FormatIndentDecrease, MarkdownAction.Outdent),
)

/** Bilah format di atas keyboard. [value] dipakai untuk menandai tombol yang aktif. */
@Composable
fun FormatToolbar(
    value: TextFieldValue,
    onAction: (MarkdownAction) -> Unit,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier,
    /** Null = tombol disembunyikan (mis. catatan baru belum tersimpan, belum bisa lampiran). */
    onPickImage: (() -> Unit)? = null,
    onRecordAudio: (() -> Unit)? = null,
    isRecording: Boolean = false,
    onDoodle: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
            // Baris utama MIUI: audio, galeri, coretan — sebelum tombol format.
            onRecordAudio?.let {
                IconButton(
                    onClick = it,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = if (isRecording) colors.errorContainer else Color.Transparent,
                        contentColor = if (isRecording) colors.onErrorContainer else colors.onSurface,
                    ),
                ) {
                    Icon(
                        if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (isRecording) "Berhenti merekam" else "Rekam suara",
                    )
                }
            }
            onPickImage?.let {
                IconButton(onClick = it) {
                    Icon(Icons.Rounded.Image, contentDescription = "Sisipkan gambar")
                }
            }
            onDoodle?.let {
                IconButton(onClick = it) {
                    Icon(Icons.Rounded.Draw, contentDescription = "Coretan tangan")
                }
            }
            MAIN_TOOLS.forEach { tool -> ToolButton(tool, value, onAction) }
            // Tombol T — seperti MIUI: buka/tutup baris format kedua.
            IconButton(
                onClick = onToggleExpand,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = if (expanded) colors.primaryContainer else Color.Transparent,
                    contentColor = if (expanded) colors.onPrimaryContainer else colors.onSurface,
                ),
            ) {
                Icon(Icons.Rounded.TextFields, contentDescription = "Tampilkan editor format teks")
            }
        }
        // Baris kedua muncul dengan gerak krom aplikasi (naik dari bawah + pudar),
        // bukan muncul instan — sama seperti dok & bilah mini di TaskifyMotion.
        AnimatedVisibility(
            visible = expanded,
            enter = TaskifyMotion.chromeEnter,
            exit = TaskifyMotion.chromeExit,
        ) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
                EXPANDED_TOOLS.forEach { tool -> ToolButton(tool, value, onAction) }
            }
        }
    }
}

@Composable
private fun ToolButton(tool: Tool, value: TextFieldValue, onAction: (MarkdownAction) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val active = MarkdownEdit.isActive(value.toEdit(), tool.action)
    val container = if (active) colors.primaryContainer else Color.Transparent
    val content = if (active) colors.onPrimaryContainer else colors.onSurface
    IconButton(
        onClick = { onAction(tool.action) },
        colors = IconButtonDefaults.iconButtonColors(containerColor = container, contentColor = content),
    ) {
        if (tool.text != null) {
            Text(tool.text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.background(container, CircleShape))
        } else if (tool.icon != null) {
            Icon(tool.icon, contentDescription = tool.label)
        }
    }
}

internal val PreviewStyle: TextStyle @Composable get() = MaterialTheme.typography.bodyLarge.copy(lineHeight = LINE_HEIGHT)
