package com.rosyidputrar.taskify.core.domain.editor

import kotlin.math.max
import kotlin.math.min

/** Teks + seleksi editor (indeks karakter, seperti TextFieldValue). */
data class EditState(
    val text: String,
    val start: Int,
    val end: Int = start,
) {
    val min: Int get() = min(start, end)
    val max: Int get() = max(start, end)
    val collapsed: Boolean get() = start == end
}

/** Aksi toolbar Markdown — sama dengan toolbar editor webapp. */
sealed interface MarkdownAction {
    data class Wrap(
        val before: String,
        val after: String,
        val placeholder: String,
    ) : MarkdownAction

    data class LinePrefix(
        val prefix: String,
    ) : MarkdownAction

    // Aksi satu-kali / langkah — bukan Wrap / LinePrefix. Harus di sini (langsung di dalam
    // sealed interface), bukan di companion: objek di dalam companion hanya bisa diakses
    // sebagai `MarkdownAction.Companion.Divider`, sehingga `MarkdownAction.Divider` di
    // `when` tidak ter-resolve dan kompilasi gagal.
    data object Divider : MarkdownAction

    data object Larger : MarkdownAction

    data object Smaller : MarkdownAction

    data object Indent : MarkdownAction

    data object Outdent : MarkdownAction

    companion object {
        val Bold = Wrap("**", "**", "teks tebal")
        val Italic = Wrap("_", "_", "teks miring")
        val Strike = Wrap("~~", "~~", "teks dicoret")
        val Underline = Wrap("++", "++", "teks garis bawah")
        val Highlight = Wrap("==", "==", "teks highlight")
        val Code = Wrap("`", "`", "kode")
        val Link = Wrap("[", "](https://)", "teks")
        val Heading = LinePrefix("## ")
        val Heading1 = LinePrefix("# ")
        val Heading2 = LinePrefix("## ")
        val Heading3 = LinePrefix("### ")
        val Bullet = LinePrefix("- ")
        val Numbered = LinePrefix("1. ")
        val Checklist = LinePrefix("- [ ] ")
        val Quote = LinePrefix("> ")
        val AlignCenter = LinePrefix(">> ")
        val AlignRight = LinePrefix(">>> ")
    }
}

object MarkdownEdit {
    fun apply(
        state: EditState,
        action: MarkdownAction,
    ): EditState =
        when (action) {
            is MarkdownAction.Wrap -> wrap(state, action)
            is MarkdownAction.LinePrefix -> togglePrefix(state, action.prefix)
            MarkdownAction.Divider -> insertDivider(state)
            MarkdownAction.Larger -> shiftHeading(state, larger = true)
            MarkdownAction.Smaller -> shiftHeading(state, larger = false)
            MarkdownAction.Indent -> shiftIndent(state, indent = true)
            MarkdownAction.Outdent -> shiftIndent(state, indent = false)
        }

    /**
     * Sisipkan pembatas `---` pada baris sendiri. Bila kursor di tengah baris, baris
     * dipecah dulu agar pembatas tidak menempel pada teks lain.
     */
    private fun insertDivider(state: EditState): EditState {
        val text = state.text
        val pos = state.min
        val before = text.substring(0, pos)
        val after = text.substring(state.max)
        val needAfter = after.isNotEmpty() && !after.startsWith("\n")
        val insert =
            buildString {
                // Baris kosong sebelum "---" wajib: kalau tidak, "teks\n---" dibaca sebagai
                // garis bawah judul Setext (H2), bukan pembatas. Kasus kursor di awal baris
                // kosong setelah satu baris teks (before berakhir "\n" tunggal) paling rawan.
                when {
                    before.isEmpty() -> {}
                    before.endsWith("\n\n") -> {}
                    before.endsWith("\n") -> append('\n')
                    else -> append("\n\n")
                }
                append("---")
                if (needAfter) append("\n\n") else append('\n')
            }
        // Hitung posisi kursor: setelah "---".
        val newText = before + insert + after
        val cursor = before.length + insert.indexOf("---") + 3
        return EditState(newText, cursor)
    }

    /**
     * Larger / Smaller: geser tingkat judul. Paragraf biasa → H3 (Larger) atau diam
     * (Smaller, sudah paling kecil). H1 tidak bisa lebih besar; H3 → paragraf (Smaller).
     */
    private fun shiftHeading(
        state: EditState,
        larger: Boolean,
    ): EditState {
        val text = state.text
        val lineStart = text.lastIndexOf('\n', state.min - 1) + 1
        val lineEndRaw = text.indexOf('\n', state.max)
        val lineEnd = if (lineEndRaw < 0) text.length else lineEndRaw
        val line = text.substring(lineStart, lineEnd)
        val m = Regex("^(\\s*)(#{1,6})\\s+(.*)$").find(line)
        val (newLine, delta) =
            if (m != null) {
                val level = m.groupValues[2].length
                val rest = m.groupValues[3]
                val indent = m.groupValues[1]
                if (larger) {
                    if (level <= 1) return state // sudah H1
                    val nl = "$indent${"#".repeat(level - 1)} $rest"
                    nl to (nl.length - line.length)
                } else {
                    if (level >= 3) {
                        // H3 → paragraf biasa.
                        val nl = "$indent$rest"
                        nl to (nl.length - line.length)
                    } else {
                        val nl = "$indent${"#".repeat(level + 1)} $rest"
                        nl to (nl.length - line.length)
                    }
                }
            } else {
                if (!larger) return state // paragraf biasa tidak bisa lebih kecil
                val trimmed = line.trimStart()
                val indent = line.takeWhile { it == ' ' || it == '\t' }
                val nl = "$indent### $trimmed"
                nl to (nl.length - line.length)
            }
        val newText = text.substring(0, lineStart) + newLine + text.substring(lineEnd)
        val start = (state.min + delta).coerceAtLeast(lineStart)
        val end = (state.max + delta).coerceAtLeast(start)
        return if (state.collapsed) EditState(newText, start) else EditState(newText, start, end)
    }

    /**
     * Indent / Outdent: tambah/kurangi 2 spasi di awal setiap baris yang terseleksi.
     * Dibatasi 0–8 spasi (kedalaman 0–4, sama dengan batas parser Markdown).
     */
    private fun shiftIndent(
        state: EditState,
        indent: Boolean,
    ): EditState {
        val text = state.text
        val lineStart = text.lastIndexOf('\n', state.min - 1) + 1
        val lineEndRaw = text.indexOf('\n', state.max)
        val lineEnd = if (lineEndRaw < 0) text.length else lineEndRaw
        val lines = text.substring(lineStart, lineEnd).split("\n")
        var delta = 0
        var firstDelta = 0
        val changed =
            lines
                .mapIndexed { idx, line ->
                    val leading = line.takeWhile { it == ' ' }.length
                    val newLine =
                        if (indent) {
                            if (leading >= 8) line else "  $line"
                        } else {
                            if (leading == 0) line else line.drop(min(2, leading))
                        }
                    val d = newLine.length - line.length
                    if (idx == 0) firstDelta = d
                    delta += d
                    newLine
                }.joinToString("\n")
        val newText = text.substring(0, lineStart) + changed + text.substring(lineEnd)
        val start = (state.min + firstDelta).coerceAtLeast(lineStart)
        val end = (state.max + delta).coerceAtLeast(start)
        return if (state.collapsed) EditState(newText, start) else EditState(newText, start, end)
    }

    /**
     * Sisipkan satu baris pada baris sendiri di posisi kursor (mis. gambar atau tautan audio).
     * Baris kosong ditambahkan di sekitarnya agar blok Markdown dikenali dengan benar.
     */
    fun insertLine(
        state: EditState,
        line: String,
    ): EditState {
        val text = state.text
        val pos = state.min
        val before = text.substring(0, pos)
        val after = text.substring(state.max)
        val prefix =
            when {
                before.isEmpty() -> ""
                before.endsWith("\n\n") -> ""
                before.endsWith("\n") -> "\n"
                else -> "\n\n"
            }
        val suffix =
            when {
                after.isEmpty() -> "\n"
                after.startsWith("\n\n") -> ""
                after.startsWith("\n") -> "\n"
                else -> "\n\n"
            }
        val insert = prefix + line + suffix
        val newText = before + insert + after
        val cursor = before.length + insert.length
        return EditState(newText, cursor)
    }

    /** Sisipkan gambar inline: `![alt](url)` pada baris sendiri. */
    fun insertImage(
        state: EditState,
        alt: String,
        url: String,
    ): EditState = insertLine(state, "![$alt]($url)")

    /** Sisipkan tautan audio: `[label](url)` pada baris sendiri. */
    fun insertAudioLink(
        state: EditState,
        label: String,
        url: String,
    ): EditState = insertLine(state, "[$label]($url)")

    /**
     * Sisipkan transkripsi (Fase 5) di bawah baris tautan audio yang memuat [attachmentId],
     * sebagai paragraf biasa. Bila tautan tidak ditemukan, transkripsi ditambahkan di akhir.
     */
    fun insertTranscript(
        state: EditState,
        attachmentId: String,
        transcript: String,
    ): EditState {
        val text = state.text
        val lines = text.split("\n")
        val idx = lines.indexOfFirst { it.contains("attachment:$attachmentId") }
        val clean = transcript.trim()
        if (idx < 0) {
            val insert = if (text.isBlank()) clean else "${if (text.endsWith("\n")) "" else "\n\n"}$clean"
            val newText = text + insert
            return EditState(newText, newText.length)
        }
        val newLines = mutableListOf<String>()
        newLines += lines.subList(0, idx + 1)
        newLines += ""
        val transcriptLines = clean.split("\n")
        newLines += transcriptLines
        val rest = lines.subList(idx + 1, lines.size).dropWhile { it.isBlank() }
        if (rest.isNotEmpty()) {
            newLines += ""
            newLines += rest
        }
        val newText = newLines.joinToString("\n")
        val cursor = newLines.subList(0, idx + 2 + transcriptLines.size).joinToString("\n").length
        return EditState(newText, cursor)
    }

    fun isActive(
        state: EditState,
        action: MarkdownAction,
    ): Boolean =
        when (action) {
            is MarkdownAction.Wrap -> {
                val s = state.min
                val e = state.max
                val before = action.before
                val after = action.after
                // Seleksi terbungkus, atau kursor di dalam pasangan penanda.
                val wrapped =
                    s >= before.length &&
                        e + after.length <= state.text.length &&
                        state.text.substring(s - before.length, s) == before &&
                        state.text.substring(e, e + after.length) == after &&
                        wrapMarkersOk(state.text, s - before.length, before, e, after)
                wrapped || (state.collapsed && enclosingWrap(state.text, s, before, after) != null)
            }
            is MarkdownAction.LinePrefix -> {
                val lineStart = state.text.lastIndexOf('\n', state.min - 1) + 1
                val lineEndRaw = state.text.indexOf('\n', state.max)
                val lineEnd = if (lineEndRaw < 0) state.text.length else lineEndRaw
                lineHasPrefix(state.text.substring(lineStart, lineEnd), action.prefix)
            }
            MarkdownAction.Divider, MarkdownAction.Larger, MarkdownAction.Smaller,
            MarkdownAction.Indent, MarkdownAction.Outdent,
            -> false
        }

    /**
     * Cari pasangan penanda (mis. "**" ... "**") yang mengapit kursor collapsed.
     * Dipakai isActive + toggle-off what-if 2: kursor di tengah kata tebal harus
     * dianggap aktif, dan tap Bold melepas penandanya, bukan menyisip placeholder.
     * Penanda buka harus diikuti isi bukan-spasi, penanda tutup didahului isi
     * bukan-spasi, dan isi di antaranya tidak boleh mengandung baris baru atau
     * penanda yang sama — supaya kursor di antara dua span ("**a** **b**") atau
     * di dalam "C++" / "a == b" tidak salah dianggap berada di dalam span.
     * Mengembalikan (awal penanda buka, awal penanda tutup) atau null.
     */
    private fun enclosingWrap(
        text: String,
        cursor: Int,
        before: String,
        after: String,
    ): Pair<Int, Int>? {
        var open = text.lastIndexOf(before, cursor - 1)
        while (open >= 0) {
            val openEnd = open + before.length
            if (openEnd <= cursor && openEnd < text.length && !text[openEnd].isWhitespace()) {
                val close = text.indexOf(after, cursor)
                if (close >= cursor) {
                    val content = text.substring(openEnd, close)
                    if (content.isNotEmpty() &&
                        !content.contains('\n') &&
                        !content.contains(before) &&
                        !content.contains(after) &&
                        close > 0 &&
                        !text[close - 1].isWhitespace() &&
                        wrapMarkersOk(text, open, before, close, after)
                    ) {
                        return open to close
                    }
                }
            }
            if (open == 0) break
            open = text.lastIndexOf(before, open - 1)
        }
        return null
    }

    /**
     * "_" di tengah kata bukan penanda miring (sama dengan parser parseInto):
     * pembuka "_" yang didahului huruf/angka, atau penutup "_" yang diikuti huruf/angka,
     * bukan pasangan penanda. "my_var_name" bukan italic — tanpa guard ini, tap Italic
     * dengan kursor di dalam snake_case malah memakan underscore-nya.
     */
    private fun wrapMarkersOk(
        text: String,
        openStart: Int,
        before: String,
        closeStart: Int,
        after: String,
    ): Boolean {
        if (before == "_" && openStart > 0 && text[openStart - 1].isLetterOrDigit()) return false
        if (after == "_" && closeStart + after.length < text.length && text[closeStart + after.length].isLetterOrDigit()) return false
        return true
    }

    /** Bungkus seleksi; spasi di tepi seleksi tetap di luar penanda. Tanpa seleksi → placeholder terpilih. */
    private fun wrap(
        state: EditState,
        a: MarkdownAction.Wrap,
    ): EditState {
        val s = state.min
        val e = state.max
        // Toggle-off: seleksi sudah terbungkus, atau kursor collapsed di dalam pasangan penanda.
        if (!state.collapsed) {
            val wrapped =
                s >= a.before.length &&
                    e + a.after.length <= state.text.length &&
                    state.text.substring(s - a.before.length, s) == a.before &&
                    state.text.substring(e, e + a.after.length) == a.after &&
                    wrapMarkersOk(state.text, s - a.before.length, a.before, e, a.after)
            if (wrapped) {
                val text =
                    state.text.substring(0, s - a.before.length) + state.text.substring(s, e) +
                        state.text.substring(e + a.after.length)
                return EditState(text, s - a.before.length, e - a.before.length)
            }
        } else {
            val enclosed = enclosingWrap(state.text, s, a.before, a.after)
            if (enclosed != null) {
                val (openStart, closeStart) = enclosed
                val openEnd = openStart + a.before.length
                val text =
                    state.text.substring(0, openStart) + state.text.substring(openEnd, closeStart) +
                        state.text.substring(closeStart + a.after.length)
                return EditState(text, openStart + (s - openEnd))
            }
        }
        val raw = state.text.substring(s, e)
        val lead = raw.takeWhile { it.isWhitespace() }
        val trail = raw.drop(lead.length).takeLastWhile { it.isWhitespace() }
        val selected = raw.trim().ifEmpty { a.placeholder }
        val text = state.text.substring(0, s) + lead + a.before + selected + a.after + trail + state.text.substring(e)
        val from = s + lead.length + a.before.length
        return EditState(text, from, from + selected.length)
    }

    private val LIST_PREFIX = Regex("^(\\s*)(>>> |>> |[-*+] \\[[ xX]] |[-*+] |\\d+\\. |> |#{1,6} )")

    /**
     * Apakah baris ini sudah memakai awalan [prefix] persis? `startsWith` polos salah untuk
     * awalan yang saling menumpang: `">>> x"` juga diawali `">> "` (rata kanan bukan rata
     * tengah), `"- [ ] x"` juga diawali `"- "` (checklist bukan butir), dan `">> x"` juga
     * diawali `"> "` (rata tengah bukan kutipan). Tanpa ini, tombol toolbar bisa tampil
     * aktif untuk dua format sekaligus, dan menekannya melepas awalan yang salah
     * (`">>> halo"` → `"> halo"`).
     */
    internal fun lineHasPrefix(
        line: String,
        prefix: String,
    ): Boolean {
        val t = line.trimStart()
        if (!t.startsWith(prefix)) return false
        val rest = t.removePrefix(prefix)
        return when (prefix) {
            ">> " -> !t.startsWith(">>> ")
            "> " -> !t.startsWith(">> ")
            "- " -> !rest.startsWith("[")
            "- [ ] ", "- [x] ", "- [X] " -> true
            else -> true
        }
    }

    /**
     * Pasang/lepas awalan baris pada semua baris yang terseleksi. Awalan blok lain di baris itu
     * diganti (mis. "- " → "- [ ] "), jadi tombol checklist pada daftar biasa langsung bekerja.
     */
    private fun togglePrefix(
        state: EditState,
        prefix: String,
    ): EditState {
        val text = state.text
        val lineStart = text.lastIndexOf('\n', state.min - 1) + 1
        val lineEndRaw = text.indexOf('\n', state.max)
        val lineEnd = if (lineEndRaw < 0) text.length else lineEndRaw
        val lines = text.substring(lineStart, lineEnd).split("\n")
        val allHave = lines.all { lineHasPrefix(it, prefix) }
        var delta = 0
        var firstDelta = 0
        val changed =
            lines
                .mapIndexed { idx, line ->
                    val replaced =
                        if (allHave) {
                            val indent = line.takeWhile { it == ' ' || it == '\t' }
                            indent + line.drop(indent.length).removePrefix(prefix)
                        } else {
                            val m = LIST_PREFIX.find(line)
                            if (m != null) m.groupValues[1] + prefix + line.substring(m.value.length) else prefix + line
                        }
                    val d = replaced.length - line.length
                    if (idx == 0) firstDelta = d
                    delta += d
                    replaced
                }.joinToString("\n")
        val newText = text.substring(0, lineStart) + changed + text.substring(lineEnd)
        val start = (state.min + firstDelta).coerceAtLeast(lineStart)
        val end = (state.max + delta).coerceAtLeast(start)
        return if (state.collapsed) EditState(newText, start) else EditState(newText, start, end)
    }

    private val CONTINUE = Regex("^(\\s*)([-*+] \\[[ xX]] |[-*+] |(\\d+)\\. |> )(.*)$")

    /**
     * Enter pintar (Fase 3): dipanggil saat [next] = [prev] + satu "\n" yang baru diketik.
     * - Di daftar/kutipan → lanjutkan/akhiri ([continueList]).
     * - Di judul → keluar ke paragraf biasa (baris baru tanpa awalan).
     * - Di paragraf biasa → paragraf baru ("\n\n"), agar Baca menampilkan jeda paragraf.
     * - Shift+Enter (keyboard fisik) → jeda lunak ("\n" saja), ditangani pemanggil.
     * Mengembalikan null bila perubahan bukan Enter tunggal (biarkan apa adanya).
     */
    fun smartEnter(
        prev: EditState,
        next: EditState,
    ): EditState? {
        // Daftar dulu — perilakunya sudah benar di continueList.
        continueList(prev, next)?.let { return it }
        if (!prev.collapsed || !next.collapsed) return null
        val pos = prev.start
        if (next.text.length != prev.text.length + 1 || next.start != pos + 1) return null
        if (next.text[pos] != '\n' || next.text.removeRange(pos, pos + 1) != prev.text) return null
        val lineStart = prev.text.lastIndexOf('\n', pos - 1) + 1
        val line = prev.text.substring(lineStart, pos)
        val trimmed = line.trimStart()
        // Judul: Enter di baris judul → baris baru sudah polos, biarkan "\n" apa adanya.
        // (Kutipan sudah ditangani continueList di atas: dilanjutkan, atau keluar bila kosong.)
        if (trimmed.startsWith("#")) return null
        // Paragraf biasa: jadikan paragraf baru dengan baris kosong.
        // Bila sudah ada baris kosong sebelumnya, jangan menumpuk.
        val before = prev.text.substring(0, pos)
        if (before.endsWith("\n\n") || before.isEmpty()) return null
        val text = prev.text.substring(0, pos) + "\n\n" + prev.text.substring(pos)
        return EditState(text, pos + 2)
    }

    fun continueList(
        prev: EditState,
        next: EditState,
    ): EditState? {
        if (!prev.collapsed || !next.collapsed) return null
        val pos = prev.start
        if (next.text.length != prev.text.length + 1 || next.start != pos + 1) return null
        if (next.text[pos] != '\n' || next.text.removeRange(pos, pos + 1) != prev.text) return null
        val lineStart = prev.text.lastIndexOf('\n', pos - 1) + 1
        val line = prev.text.substring(lineStart, pos)
        val m = CONTINUE.find(line) ?: return null
        val indent = m.groupValues[1]
        val marker = m.groupValues[2]
        val num = m.groupValues[3]
        val rest = m.groupValues[4]
        if (rest.isBlank()) {
            val text = prev.text.substring(0, lineStart) + prev.text.substring(pos)
            return EditState(text, lineStart)
        }
        val nextMarker =
            if (num.isNotEmpty()) {
                val n = num.toLongOrNull()?.takeIf { it < Long.MAX_VALUE } ?: return null
                "${n + 1}. "
            } else {
                marker.replace(Regex("\\[[xX]]"), "[ ]")
            }
        val insert = "\n$indent$nextMarker"
        val text = prev.text.substring(0, pos) + insert + prev.text.substring(pos)
        return EditState(text, pos + insert.length)
    }
}
