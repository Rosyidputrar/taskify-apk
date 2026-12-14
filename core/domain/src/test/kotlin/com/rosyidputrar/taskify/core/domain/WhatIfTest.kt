package com.rosyidputrar.taskify.core.domain

import com.rosyidputrar.taskify.core.domain.editor.EditState
import com.rosyidputrar.taskify.core.domain.editor.MarkdownAction
import com.rosyidputrar.taskify.core.domain.editor.MarkdownEdit
import com.rosyidputrar.taskify.core.domain.text.DocExport
import com.rosyidputrar.taskify.core.domain.text.Markdown
import com.rosyidputrar.taskify.core.domain.text.MdBlock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Uji 20 what-if port MIUI (PR #19) terhadap perilaku ideal.
 * Tes yang gagal = celah terbukti, bukan tes yang salah: idealnya ditulis
 * di sini, implementasinya belum sampai. Lihat daftar ideal di chat.
 */
class WhatIfTest {
    private fun enter(
        text: String,
        pos: Int = text.length,
    ): Pair<EditState, EditState> {
        val prev = EditState(text, pos)
        return prev to EditState(text.substring(0, pos) + "\n" + text.substring(pos), pos + 1)
    }

    // 1. Pilih teks multi-baris lalu Bold: seluruh pilihan terbungkus, seleksi tetap menutupi hasil.
    @Test fun whatIf01MultiLineBoldWrap() {
        val text = "baris satu\nbaris dua"
        val out = MarkdownEdit.apply(EditState(text, 0, text.length), MarkdownAction.Bold)
        assertEquals("**baris satu\nbaris dua**", out.text)
        assertEquals(2, out.start)
        assertEquals(22, out.end)
    }

    // 2. Kursor di tengah kata tebal lalu tap Bold: tombol aktif + tap melepas bold.
    @Test fun whatIf02CollapsedCursorInsideBoldIsActive() {
        assertTrue(MarkdownEdit.isActive(EditState("**tebal**", 4), MarkdownAction.Bold))
    }

    @Test fun whatIf02CollapsedCursorInsideBoldTogglesOff() {
        val out = MarkdownEdit.apply(EditState("**tebal**", 4), MarkdownAction.Bold)
        assertEquals("tebal", out.text)
    }

    // 3. Ketik **tebal** manual: parser mentah memberi span bold "tebal" (bahan live styling).
    @Test fun whatIf03RawParserGivesBoldSpan() {
        val spans = Markdown.parseInlineRaw("lanjut **tebal** biasa")
        assertEquals(listOf("tebal"), spans.filter { it.style.bold }.map { it.text })
    }

    // 3b. Quirk: checklist + tautan belakangan tidak boleh jadi satu span tautan panjang.
    @Test fun whatIf03ChecklistBeforeLinkIsNotOneLinkSpan() {
        val spans = Markdown.parseInlineRaw("- [x] Rapat sprint\n\nCatatan di [taskify](https://taskify.id).")
        val links = spans.filter { it.style.link != null }
        assertEquals(listOf("taskify"), links.map { it.text })
        assertFalse(spans.any { it.text.contains("Rapat sprint") && it.style.link != null })
    }

    // 5. Enter di checklist: item baru kosong tidak tercentang; Enter di item kosong keluar dari list.
    @Test fun whatIf05EnterInChecklistCreatesUnchecked() {
        val (p, n) = enter("- [x] Rapat")
        assertEquals("- [x] Rapat\n- [ ] ", MarkdownEdit.smartEnter(p, n)!!.text)
    }

    @Test fun whatIf05EnterOnEmptyChecklistExits() {
        val (p, n) = enter("a\n- [ ] ")
        assertEquals("a\n", MarkdownEdit.smartEnter(p, n)!!.text)
    }

    // 6. Enter setelah heading: baris baru paragraf biasa, bukan heading.
    @Test fun whatIf06EnterAfterHeadingStartsPlainParagraph() {
        val (p, n) = enter("# Judul")
        assertNull(MarkdownEdit.smartEnter(p, n))
        assertEquals("# Judul\n", n.text)
        assertFalse(n.text.substringAfter("\n").startsWith("#"))
    }

    // 7. Catatan panjang: parse tidak boleh lambat parah (smoke test, batas longgar).
    @Test fun whatIf07LongBodyParsesQuickly() {
        val line = "Baris biasa dengan **tebal** dan [tautan](https://taskify.id) serta ==sorot==."
        val body = (1..5000).joinToString("\n") { "$line $it" }
        val start = System.nanoTime()
        Markdown.parseBlocks(body)
        Markdown.parseInlineRaw(body)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue(ms < 5000, "parse 5000 baris: ${ms}ms")
    }

    // 8. "a == b" dan "C++" tampil apa adanya di excerpt.
    @Test fun whatIf08ExcerptKeepsEqualityAndPlusPlus() {
        val ex = Markdown.plainExcerpt("a == b dan C++ itu beda")
        assertTrue(ex.contains("a == b"), ex)
        assertTrue(ex.contains("C++"), ex)
    }

    // 9. Divider setelah teks tanpa baris kosong tetap jadi Rule, bukan heading Setext.
    @Test fun whatIf09DividerAfterTextIsRule() {
        val out = MarkdownEdit.apply(EditState("a", 1), MarkdownAction.Divider)
        assertTrue(Markdown.parseBlocks(out.text).any { it is MdBlock.Rule })
    }

    // 10. Enter di baris rata tengah: baris baru kembali rata kiri.
    @Test fun whatIf10EnterOnCenteredLineReturnsLeft() {
        val (p, n) = enter(">> Rata tengah")
        val out = MarkdownEdit.smartEnter(p, n)!!
        assertEquals(">> Rata tengah\n\n", out.text)
        assertFalse(out.text.substringAfter("\n\n").startsWith(">>"))
    }

    // 11. Indent mentok di level 4 (8 spasi), tidak error.
    @Test fun whatIf11IndentClampsAtFourLevels() {
        assertEquals("        halo", MarkdownEdit.apply(EditState("        halo", 8), MarkdownAction.Indent).text)
    }

    // 18. AI dari catatan panjang: dipotong dengan penanda yang jelas.
    // (Bagian "pengguna diberi tahu di awal" adalah UI, tidak bisa diuji di sini.)
    @Test fun whatIf18AiContextTruncatesWithMarker() {
        val ctx = DocExport.aiContext("Judul", "x".repeat(10000))
        assertTrue(ctx.startsWith("# Judul"))
        assertTrue(ctx.contains("[…catatan dipotong, AI hanya melihat awalnya]"))
        assertTrue(ctx.length < 4100, "panjang konteks: ${ctx.length}")
    }

    // 20. Export: gambar web jadi <img> di HTML; gambar lampiran idealnya juga gambar, bukan placeholder.
    @Test fun whatIf20HtmlRendersWebImageAsImg() {
        val html = DocExport.html("T", "![Foto](https://example.com/foto.png)")
        assertTrue(html.contains("<img"), html)
    }

    @Test fun whatIf20AttachmentImageIsNotPlaceholderText() {
        // html() murni: tanpa data gambar ia tidak bisa menyulap <img> dari id saja,
        // jadi resolver menyuplai data-URI (yang dipakai ShareService di ekspor nyata).
        // Tanpa resolver, fallback "[Gambar: ...]" tetap berlaku (DocExportTest).
        val html = DocExport.html("T", "![Foto](attachment:abc)") { "data:image/png;base64,AAAA" }
        assertTrue(html.contains("<img src=\"data:image/png;base64,AAAA\""), html)
        assertFalse(html.contains("[Gambar:"), html)
    }
}
