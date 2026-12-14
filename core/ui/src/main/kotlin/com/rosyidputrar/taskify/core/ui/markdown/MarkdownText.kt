package com.rosyidputrar.taskify.core.ui.markdown

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.outlined.Image
import coil3.compose.AsyncImage
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.theme.MonoFamily
import com.rosyidputrar.taskify.core.designsystem.theme.SansFamily
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import com.rosyidputrar.taskify.core.domain.text.Markdown
import com.rosyidputrar.taskify.core.domain.text.MdAlign
import com.rosyidputrar.taskify.core.domain.text.MdBlock
import com.rosyidputrar.taskify.core.domain.text.MdSpan
import com.rosyidputrar.taskify.core.domain.text.MdStyle

/**
 * Pratinjau Markdown native (tanpa WebView, tanpa HTML). [onToggleChecklist] menerima nomor
 * baris asli (1-based) sehingga centang di pratinjau langsung mengubah teks sumber.
 * [resolveImage] mengubah URL gambar menjadi model Coil (mis. File lokal untuk
 * `attachment:<id>`); null = tampilkan placeholder.
 * [onOpenAttachment] menerima id lampiran saat baris `[label](attachment:<id>)` diketuk —
 * dipakai untuk membuka rekaman suara (diputar aplikasi pemutar) dan lampiran lain.
 */
@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    onToggleChecklist: ((Int) -> Unit)? = null,
    resolveImage: ((String) -> Any?)? = null,
    onOpenAttachment: ((String) -> Unit)? = null,
) {
    // Parse di background + debounce untuk perubahan berikutnya. Nilai awal dihitung sekali
    // saat komposisi pertama (isi Baca sudah final, jadi tidak ada parse berulang per ketikan)
    // agar frame pertama tidak kosong — termasuk untuk screenshot & tes Compose. Perubahan
    // markdown setelah itu diproses di Dispatchers.Default; state lama dipertahankan sampai
    // hasil baru siap.
    val initialBlocks = remember { Markdown.parseBlocks(markdown) }
    val blocks by produceState(initialValue = initialBlocks, markdown) {
        val parsed = parseMarkdownOffMain(markdown, debounceMillis = MARKDOWN_PARSE_DEBOUNCE_MS)
        if (parsed != value) value = parsed
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block -> Block(block, accent, style, onToggleChecklist, resolveImage, onOpenAttachment) }
    }
}

/** `[label](attachment:<id>)` yang berdiri sendiri di satu baris → chip lampiran, bukan tautan mati. */
private val ATTACHMENT_LINK = Regex("""^\[([^\]]*)]\(attachment:([^)\s]+)\)$""")

/** Label rekaman dari tombol Mic (lihat EditorMedia) — dibedakan supaya ikon & aksinya tepat. */
private fun isAudioLabel(label: String): Boolean =
    listOf("rekaman", "audio", "suara", "voice").any { label.contains(it, ignoreCase = true) }

/**
 * Chip lampiran di mode Baca. Sebelumnya `[Rekaman suara](attachment:<id>)` hanya jadi teks
 * biasa yang tidak bisa diketuk: rekaman bisa direkam tapi tidak bisa diputar dari isi catatan.
 * Chip ini membuka lampiran lewat aplikasi pemutar yang cocok (lihat AttachmentManager.open).
 */
@Composable
private fun AttachmentChip(
    label: String,
    audio: Boolean,
    enabled: Boolean,
    accent: Color,
    style: TextStyle,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(accent.copy(alpha = 0.10f))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .semantics { contentDescription = if (audio) "Putar rekaman" else "Buka lampiran" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            if (audio) Icons.Rounded.PlayArrow else Icons.Rounded.AttachFile,
            contentDescription = null,
            tint = accent,
        )
        Column(Modifier.weight(1f)) {
            Text(label, style = style.copy(fontWeight = FontWeight.Medium), color = colors.onSurface)
            Text(
                if (audio) "Ketuk untuk memutar" else "Ketuk untuk membuka",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Block(
    block: MdBlock,
    accent: Color,
    style: TextStyle,
    onToggle: ((Int) -> Unit)?,
    resolveImage: ((String) -> Any?)?,
    onOpenAttachment: ((String) -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    when (block) {
        is MdBlock.Heading -> {
            val headingStyle = when (block.level) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                else -> MaterialTheme.typography.titleMedium
            }
            Text(
                inline(block.text, accent),
                style = headingStyle,
                modifier = Modifier.padding(top = if (block.level <= 2) 8.dp else 4.dp).semantics { heading() },
            )
        }
        is MdBlock.Image -> {
            val model = resolveImage?.invoke(block.url)
                ?: if (block.url.startsWith("http://") || block.url.startsWith("https://")) block.url else null
            if (model != null) {
                // Batasi tinggi & ukuran decode: gambar vertikal besar dulu diminta Coil pada
                // resolusi penuh, padahal lebar layar hanya ~1080 px. heightIn + ContentScale.Fit
                // membuat gambar muat tanpa terpotong, sementara `.size` mencegah bitmap raksasa
                // di memori saat daftar Markdown berada di LazyColumn.
                val imageContext = LocalContext.current
                AsyncImage(
                    model = coil3.request.ImageRequest.Builder(imageContext)
                        .data(model)
                        .size(1080, 1440)
                        .build(),
                    contentDescription = block.alt.ifEmpty { "Gambar" },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(MaterialTheme.shapes.medium),
                )
            } else {
                // Lampiran belum terunduh / URL tidak dikenal: placeholder, bukan rusak.
                Row(
                    Modifier.fillMaxWidth().background(colors.surfaceContainerLow, MaterialTheme.shapes.medium).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.Image, contentDescription = null, tint = colors.onSurfaceVariant)
                    Text(
                        block.alt.ifEmpty { "Gambar" },
                        style = style.copy(color = colors.onSurfaceVariant),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        is MdBlock.Paragraph -> {
            val link = ATTACHMENT_LINK.find(block.text)
            if (link != null && block.align == MdAlign.Left && block.indent == 0) {
                val label = link.groupValues[1].ifBlank { "Lampiran" }
                AttachmentChip(
                    label = label,
                    audio = isAudioLabel(label),
                    enabled = onOpenAttachment != null,
                    accent = accent,
                    style = style,
                    onClick = { onOpenAttachment?.invoke(link.groupValues[2]) },
                )
            } else {
                val align = when (block.align) {
                    MdAlign.Center -> TextAlign.Center
                    MdAlign.Right -> TextAlign.Right
                    MdAlign.Left -> TextAlign.Start
                }
                Text(
                    inline(block.text, accent),
                    style = style,
                    textAlign = align,
                    modifier = Modifier.fillMaxWidth().padding(start = (block.indent * 18).dp),
                )
            }
        }
        is MdBlock.ListItem -> ListRow(block, accent, style, onToggle)
        is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(accent.copy(alpha = 0.6f), RoundedCornerShape(2.dp)))
            Text(
                inline(block.text, accent),
                style = style.copy(fontStyle = FontStyle.Italic, color = colors.onSurfaceVariant),
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        is MdBlock.Code -> Surface(color = colors.surfaceContainerHigh, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
            Text(
                block.code,
                style = TaskifyTextStyles.code,
                softWrap = false,
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp),
            )
        }
        is MdBlock.Table -> Table(block, accent, style)
        is MdBlock.Rule -> HorizontalDivider(Modifier.padding(vertical = 6.dp), color = colors.outlineVariant)
    }
}

@Composable
private fun ListRow(item: MdBlock.ListItem, accent: Color, style: TextStyle, onToggle: ((Int) -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val checked = item.checked
    val toggle = if (checked != null && onToggle != null) Modifier.clickable(role = Role.Checkbox, onClickLabel = if (checked) "Batalkan centang" else "Centang") { onToggle(item.line) } else Modifier
    Row(
        Modifier.fillMaxWidth().then(toggle).padding(start = (item.depth * 18).dp).semantics {
            if (checked != null) stateDescription = if (checked) "Selesai" else "Belum selesai"
        },
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Penanda rata kiri (TopStart), bukan tengah: titik, nomor, dan kotak
        // centang berbagi satu garis tepi kiri yang sama. Sebelumnya TopCenter
        // membuat "•" (6dp) mulai lebih ke kanan daripada "1."/"2." yang
        // lebarnya beda-beda, jadi daftar campuran terlihat tidak sejajar.
        // Export PDF/gambar juga meratakan penanda ke kiri (DocRender).
        // Catatan: TIDAK ada padding atas di kotak ini — nomor adalah teks dan
        // baseline-nya harus sama persis dengan teks isinya. Offset vertikal
        // hanya untuk titik dan kotak centang (keduanya bukan teks), supaya
        // tetap di tengah garis.
        Box(Modifier.width(22.dp), contentAlignment = Alignment.TopStart) {
            when {
                checked != null -> Box(
                    Modifier.padding(top = 3.dp).size(18.dp)
                        .background(if (checked) accent else Color.Transparent, RoundedCornerShape(5.dp))
                        .border(BorderStroke(1.5.dp, if (checked) accent else colors.outline), RoundedCornerShape(5.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.surface, modifier = Modifier.size(14.dp))
                }
                item.number != null -> Text("${item.number}.", style = style.copy(color = accent, fontWeight = FontWeight.SemiBold))
                else -> Box(Modifier.padding(top = 10.dp).size(6.dp).background(accent, RoundedCornerShape(3.dp)))
            }
        }
        Text(
            inline(item.text, accent),
            style = if (checked == true) style.copy(color = colors.onSurfaceVariant, textDecoration = TextDecoration.LineThrough) else style,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun Table(table: MdBlock.Table, accent: Color, style: TextStyle) {
    val line = MaterialTheme.colorScheme.outlineVariant
    Column(Modifier.fillMaxWidth().border(1.dp, line, MaterialTheme.shapes.small)) {
        (listOf(table.header) + table.rows).forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = line)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                table.header.indices.forEach { col ->
                    Text(
                        inline(row.getOrElse(col) { "" }, accent),
                        style = if (index == 0) style.copy(fontWeight = FontWeight.SemiBold) else style,
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

/** Potongan inline → AnnotatedString; tautan dibuka lewat LocalUriHandler (browser). */
@Composable
private fun inline(text: String, accent: Color): AnnotatedString {
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val highlightBg = MaterialTheme.colorScheme.tertiaryContainer
    return remember(text, accent, codeBg, highlightBg) { buildInline(Markdown.parseInline(text), accent, codeBg, highlightBg) }
}

internal fun buildInline(spans: List<MdSpan>, accent: Color, codeBackground: Color, highlightBackground: Color): AnnotatedString = buildAnnotatedString {
    spans.forEach { span -> appendSpan(span, span.text, accent, codeBackground, highlightBackground) }
}

/**
 * Gaya langsung untuk teks mentah mode Tulis (Fase 3): seperti [buildInline], tapi
 * penanda Markdown (`**`, `_`, `[teks](url)`, `` ` ``) TETAP ditulis sehingga panjang
 * teks hasil sama dengan teks mentah dan OffsetMapping.Identity valid.
 *
 * Ini penting: BasicTextField memvalidasi pemetaan offset (ValidatingOffsetMapping) —
 * bila teks hasil lebih pendek (penanda dibuang seperti di [buildInline]), komposisi
 * melempar IllegalStateException begitu editor Tulis dibuka dengan isi berformat.
 * Potongan dicari kembali di teks mentah secara berurutan; penanda di antaranya
 * ditulis polos. Bila sebuah potongan tidak terlacak (mis. pelolosan yang tidak
 * terduga), sisa teks ditulis polos — panjang tetap sama, jadi tidak pernah crash.
 */
internal fun buildInlineRaw(text: String, accent: Color, codeBackground: Color, highlightBackground: Color): AnnotatedString = buildAnnotatedString {
    val spans = Markdown.parseInlineRaw(text)
    var pos = 0
    for (span in spans) {
        if (span.text.isEmpty()) continue
        val range = findSpanRange(text, span.text, pos) ?: run {
            append(text.substring(pos))
            return@buildAnnotatedString
        }
        val (start, rawEnd) = range
        if (start > pos) append(text.substring(pos, start))
        // Tulis potongan MENTAH (termasuk `\` pelolosan), bukan span.text — isinya sama,
        // tapi panjang dan karakternya harus persis teks asli agar pemetaan tetap valid.
        appendSpan(span, text.substring(start, rawEnd), accent, codeBackground, highlightBackground)
        pos = rawEnd
    }
    if (pos < text.length) append(text.substring(pos))
}

/**
 * Cari [needle] di [text] mulai [from], dengan `\x` di teks mentah dihitung sebagai `x`
 * (sesuai pelolosan di Markdown.parseInto). Mengembalikan (awal, akhir mentah) atau null.
 */
private fun findSpanRange(text: String, needle: String, from: Int): Pair<Int, Int>? {
    if (needle.isEmpty()) return from to from
    var s = from
    while (s < text.length) {
        var j = s
        var k = 0
        while (k < needle.length && j < text.length) {
            val tc = text[j]
            if (tc == '\\' && j + 1 < text.length && text[j + 1] in "\\`*_~[]()#+-.!|>") {
                if (text[j + 1] != needle[k]) break
                j += 2; k++
            } else {
                if (tc != needle[k]) break
                j++; k++
            }
        }
        if (k == needle.length) return s to j
        s++
    }
    return null
}

private fun AnnotatedString.Builder.appendSpan(span: MdSpan, rawText: String, accent: Color, codeBackground: Color, highlightBackground: Color) {
    val link = span.style.link
    if (link != null && (link.startsWith("http://") || link.startsWith("https://") || link.startsWith("mailto:"))) {
        withLink(LinkAnnotation.Url(link, TextLinkStyles(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline)))) {
            withStyle(spanStyleFor(span.style, accent, codeBackground, highlightBackground)) { append(rawText) }
        }
    } else {
        withStyle(spanStyleFor(span.style, accent, codeBackground, highlightBackground)) { append(rawText) }
    }
}

private fun spanStyleFor(s: MdStyle, accent: Color, codeBackground: Color, highlightBackground: Color): SpanStyle {
    val decorations = buildList {
        if (s.underline) add(TextDecoration.Underline)
        if (s.strike) add(TextDecoration.LineThrough)
    }
    return SpanStyle(
        fontWeight = if (s.bold) FontWeight.Bold else null,
        fontStyle = if (s.italic) FontStyle.Italic else null,
        textDecoration = if (decorations.isEmpty()) null else TextDecoration.combine(decorations),
        // Jangan andalkan fontFamily warisan dari TextStyle dasar.
        // Dulu fontFamily null untuk bold, jadi resolver font harus
        // menebak keluarga dari base style Normal — di perangkat,
        // dengan variable font yang sama untuk semua berat, tebakan
        // itu bisa jatuh ke Regular. Set eksplisit ke SansFamily
        // supaya Bold (700) benar-benar diambil dari SansFamily.
        fontFamily = when {
            s.code -> MonoFamily
            s.bold -> SansFamily
            else -> null
        },
        background = when {
            s.code -> codeBackground
            s.highlight -> highlightBackground
            else -> Color.Unspecified
        },
    )
}
