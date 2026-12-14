package com.rosyidputrar.taskify.core.domain

import com.rosyidputrar.taskify.core.domain.editor.EditState
import com.rosyidputrar.taskify.core.domain.editor.MarkdownAction
import com.rosyidputrar.taskify.core.domain.editor.MarkdownEdit
import com.rosyidputrar.taskify.core.domain.text.Markdown
import com.rosyidputrar.taskify.core.domain.text.MdBlock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkdownEditTest {
    @Test fun wrapSelectionKeepsOuterSpaces() {
        val out = MarkdownEdit.apply(EditState("halo dunia ", 4, 11), MarkdownAction.Bold)
        assertEquals("halo **dunia** ", out.text)
        assertEquals(7, out.start)
        assertEquals(12, out.end)
    }

    @Test fun wrapWithoutSelectionInsertsPlaceholder() {
        val out = MarkdownEdit.apply(EditState("ab", 1), MarkdownAction.Link)
        assertEquals("a[teks](https://)b", out.text)
        assertEquals("teks", out.text.substring(out.start, out.end))
    }

    @Test fun linePrefixToggles() {
        val on = MarkdownEdit.apply(EditState("satu\ndua", 6), MarkdownAction.Checklist)
        assertEquals("satu\n- [ ] dua", on.text)
        assertEquals(12, on.start)
        val off = MarkdownEdit.apply(on, MarkdownAction.Checklist)
        assertEquals("satu\ndua", off.text)
        // Daftar biasa → checklist mengganti penanda, tidak menumpuk.
        assertEquals("- [ ] item", MarkdownEdit.apply(EditState("- item", 3), MarkdownAction.Checklist).text)
        // Seleksi banyak baris.
        assertEquals("- a\n- b", MarkdownEdit.apply(EditState("a\nb", 0, 3), MarkdownAction.Bullet).text)
    }

    private fun enter(
        text: String,
        pos: Int = text.length,
    ): Pair<EditState, EditState> {
        val prev = EditState(text, pos)
        return prev to EditState(text.substring(0, pos) + "\n" + text.substring(pos), pos + 1)
    }

    @Test fun enterContinuesLists() {
        val (p1, n1) = enter("- [x] beli")
        assertEquals("- [x] beli\n- [ ] ", MarkdownEdit.continueList(p1, n1)!!.text)
        val (p2, n2) = enter("  3. tiga")
        assertEquals("  3. tiga\n  4. ", MarkdownEdit.continueList(p2, n2)!!.text)
        val (p3, n3) = enter("a\n- ")
        val ended = MarkdownEdit.continueList(p3, n3)!!
        assertEquals("a\n", ended.text)
        assertEquals(2, ended.start)
        val (p4, n4) = enter("paragraf biasa")
        assertNull(MarkdownEdit.continueList(p4, n4))
        // Bukan ketikan Enter (mis. tempel) → tidak diubah.
        assertNull(MarkdownEdit.continueList(EditState("- a", 3), EditState("- a\nb", 5)))
        // Angka 10+ digit dan overflow Long tidak boleh crash NumberFormatException.
        val (pBig, nBig) = enter("12345678901. item besar")
        assertEquals("12345678901. item besar\n12345678902. ", MarkdownEdit.continueList(pBig, nBig)?.text)
        val (pHuge, nHuge) = enter("99999999999999999999999999999. terlalu besar")
        assertNull(MarkdownEdit.continueList(pHuge, nHuge))
    }

    @Test fun wrapUnderlineAndHighlight() {
        val u = MarkdownEdit.apply(EditState("halo dunia", 5, 10), MarkdownAction.Underline)
        assertEquals("halo ++dunia++", u.text)
        val h = MarkdownEdit.apply(EditState("halo dunia", 5, 10), MarkdownAction.Highlight)
        assertEquals("halo ==dunia==", h.text)
        // Toggle aktif terdeteksi untuk toolbar.
        assertEquals(true, MarkdownEdit.isActive(u, MarkdownAction.Underline))
        assertEquals(true, MarkdownEdit.isActive(h, MarkdownAction.Highlight))
        assertEquals(false, MarkdownEdit.isActive(EditState("halo dunia", 0), MarkdownAction.Bold))
    }

    @Test fun headingLevelsAndShift() {
        assertEquals("# Judul", MarkdownEdit.apply(EditState("Judul", 0), MarkdownAction.Heading1).text)
        assertEquals("## Judul", MarkdownEdit.apply(EditState("Judul", 0), MarkdownAction.Heading2).text)
        assertEquals("### Judul", MarkdownEdit.apply(EditState("Judul", 0), MarkdownAction.Heading3).text)
        // Heading1 → Heading2 (toggle ganti prefix, tidak menumpuk).
        assertEquals("## Judul", MarkdownEdit.apply(EditState("# Judul", 2), MarkdownAction.Heading2).text)
        // Larger: H3 → H2 → H1, lalu diam. Smaller: H1 → H2 → H3 → paragraf.
        assertEquals("## Judul", MarkdownEdit.apply(EditState("### Judul", 4), MarkdownAction.Larger).text)
        assertEquals("# Judul", MarkdownEdit.apply(EditState("## Judul", 3), MarkdownAction.Larger).text)
        assertEquals("# Judul", MarkdownEdit.apply(EditState("# Judul", 2), MarkdownAction.Larger).text)
        assertEquals("### Judul", MarkdownEdit.apply(EditState("Judul", 0), MarkdownAction.Larger).text)
        assertEquals("## Judul", MarkdownEdit.apply(EditState("# Judul", 2), MarkdownAction.Smaller).text)
        assertEquals("Judul", MarkdownEdit.apply(EditState("### Judul", 4), MarkdownAction.Smaller).text)
        assertEquals("Judul", MarkdownEdit.apply(EditState("Judul", 0), MarkdownAction.Smaller).text)
        // isActive untuk heading.
        assertEquals(true, MarkdownEdit.isActive(EditState("## Judul", 3), MarkdownAction.Heading2))
        assertEquals(false, MarkdownEdit.isActive(EditState("## Judul", 3), MarkdownAction.Heading1))
    }

    @Test fun dividerInsertsOwnLine() {
        assertEquals("a\n\n---\n", MarkdownEdit.apply(EditState("a", 1), MarkdownAction.Divider).text)
        assertEquals("---\n", MarkdownEdit.apply(EditState("", 0), MarkdownAction.Divider).text)
        // Di tengah baris: baris kosong di sekitar "---" agar jadi Rule, bukan garis bawah judul Setext.
        val mid = MarkdownEdit.apply(EditState("ab", 1), MarkdownAction.Divider)
        assertEquals("a\n\n---\n\nb", mid.text)
        // Kursor di awal baris kosong setelah satu baris teks: harus tetap Rule, bukan H2 Setext.
        assertEquals("a\n\n---\n", MarkdownEdit.apply(EditState("a\n", 2), MarkdownAction.Divider).text)
        assertEquals("a\n\n---\n", MarkdownEdit.apply(EditState("a\n\n", 3), MarkdownAction.Divider).text)
        // Parser membuktikan "---" di hasil itu Rule, bukan garis bawah judul.
        assertTrue(Markdown.parseBlocks(MarkdownEdit.apply(EditState("a\n", 2), MarkdownAction.Divider).text).any { it is MdBlock.Rule })
    }

    @Test fun alignToggles() {
        val c = MarkdownEdit.apply(EditState("halo", 2), MarkdownAction.AlignCenter)
        assertEquals(">> halo", c.text)
        val off = MarkdownEdit.apply(c, MarkdownAction.AlignCenter)
        assertEquals("halo", off.text)
        // Rata kanan mengganti rata tengah, bukan menumpuk.
        assertEquals(">>> halo", MarkdownEdit.apply(EditState(">> halo", 3), MarkdownAction.AlignRight).text)
        assertEquals(true, MarkdownEdit.isActive(EditState(">> halo", 3), MarkdownAction.AlignCenter))
    }

    @Test fun alignAndListPrefixesDoNotOverlap() {
        // ">>> " = rata kanan, bukan rata tengah — tombol toolbar tidak boleh dua-duanya aktif.
        assertFalse(MarkdownEdit.isActive(EditState(">>> halo", 4), MarkdownAction.AlignCenter))
        assertTrue(MarkdownEdit.isActive(EditState(">>> halo", 4), MarkdownAction.AlignRight))
        assertTrue(MarkdownEdit.isActive(EditState(">> halo", 3), MarkdownAction.AlignCenter))
        // ">> " = rata tengah, bukan kutipan.
        assertFalse(MarkdownEdit.isActive(EditState(">> halo", 3), MarkdownAction.Quote))
        // Checklist bukan butir biasa (kalau tidak, "Daftar" tampil aktif di checklist).
        assertFalse(MarkdownEdit.isActive(EditState("- [ ] tugas", 5), MarkdownAction.Bullet))
        assertTrue(MarkdownEdit.isActive(EditState("- [ ] tugas", 5), MarkdownAction.Checklist))
    }

    @Test fun togglingCenterOnRightAlignedLineSwitchesAlignment() {
        // Dulu allHave memakai startsWith polos: ">>> halo" dianggap sudah ">> " dan
        // pelepasan menghasilkan "> halo" (kutipan), bukan rata tengah.
        assertEquals(">> halo", MarkdownEdit.apply(EditState(">>> halo", 4), MarkdownAction.AlignCenter).text)
        // Menekan tombol yang sama pada baris rata tengah melepasnya.
        assertEquals("halo", MarkdownEdit.apply(EditState(">> halo", 3), MarkdownAction.AlignCenter).text)
    }

    @Test fun indentAndOutdentClamp() {
        assertEquals("  halo", MarkdownEdit.apply(EditState("halo", 0), MarkdownAction.Indent).text)
        assertEquals("halo", MarkdownEdit.apply(EditState("  halo", 2), MarkdownAction.Outdent).text)
        assertEquals("halo", MarkdownEdit.apply(EditState("halo", 0), MarkdownAction.Outdent).text)
        // Maksimal 8 spasi.
        assertEquals("        halo", MarkdownEdit.apply(EditState("        halo", 8), MarkdownAction.Indent).text)
        // Banyak baris.
        assertEquals("  a\n  b", MarkdownEdit.apply(EditState("a\nb", 0, 3), MarkdownAction.Indent).text)
    }

    @Test fun insertImageAndAudioLink() {
        assertEquals(
            "halo\n\n![foto](attachment:abc)\n",
            MarkdownEdit.insertImage(EditState("halo", 4), "foto", "attachment:abc").text,
        )
        assertEquals(
            "![foto](attachment:abc)\n",
            MarkdownEdit.insertImage(EditState("", 0), "foto", "attachment:abc").text,
        )
        assertEquals(
            "a\n\n[🎙️ Rekaman audio](attachment:xyz)\n\nb",
            MarkdownEdit.insertAudioLink(EditState("ab", 1), "🎙️ Rekaman audio", "attachment:xyz").text,
        )
        // Kursor setelah sisipan (siap ketik lanjut).
        val out = MarkdownEdit.insertImage(EditState("halo", 4), "foto", "attachment:abc")
        assertEquals(out.text.length, out.start)
    }

    private fun enterSmart(
        text: String,
        pos: Int = text.length,
    ): Pair<EditState, EditState> {
        val prev = EditState(text, pos)
        return prev to EditState(text.substring(0, pos) + "\n" + text.substring(pos), pos + 1)
    }

    @Test fun insertTranscriptAfterAudioLink() {
        val body = "[🎙️ Rekaman audio](attachment:xyz)\n\nlanjut"
        val out = MarkdownEdit.insertTranscript(EditState(body, 0), "xyz", "Halo semua, rapat dimulai.")
        assertEquals("[🎙️ Rekaman audio](attachment:xyz)\n\nHalo semua, rapat dimulai.\n\nlanjut", out.text)
        // Tanpa tautan → tambah di akhir.
        val out2 = MarkdownEdit.insertTranscript(EditState("catatan", 7), "tidak-ada", "transkrip")
        assertEquals("catatan\n\ntranskrip", out2.text)
        // Tautan di akhir → transkripsi setelahnya.
        val out3 = MarkdownEdit.insertTranscript(EditState("teks\n\n[🎙️ Rekaman audio](attachment:a1)", 0), "a1", "isi suara")
        assertEquals("teks\n\n[🎙️ Rekaman audio](attachment:a1)\n\nisi suara", out3.text)
    }

    @Test fun smartEnterParagraph() {
        // Paragraf biasa → paragraf baru (baris kosong).
        val (p1, n1) = enterSmart("halo dunia")
        assertEquals("halo dunia\n\n", MarkdownEdit.smartEnter(p1, n1)!!.text)
        // Sudah ada baris kosong → jangan menumpuk.
        val (p2, n2) = enterSmart("halo\n\n", 6)
        assertNull(MarkdownEdit.smartEnter(p2, n2))
        // Awal teks kosong → jangan buat baris kosong.
        val (p3, n3) = enterSmart("", 0)
        assertNull(MarkdownEdit.smartEnter(p3, n3))
        // Daftar tetap pakai continueList (bukan smartEnter paragraf).
        val (p4, n4) = enterSmart("- beli susu")
        assertEquals("- beli susu\n- ", MarkdownEdit.smartEnter(p4, n4)!!.text)
        // Judul → biarkan "\n" (baris baru sudah polos).
        val (p5, n5) = enterSmart("# Judul")
        assertNull(MarkdownEdit.smartEnter(p5, n5))
        // Kutipan dilanjutkan seperti daftar ("> " di baris baru); kutipan kosong → keluar.
        val (p6, n6) = enterSmart("> kutipan")
        assertEquals("> kutipan\n> ", MarkdownEdit.smartEnter(p6, n6)!!.text)
        val (p7, n7) = enterSmart("a\n> ")
        assertEquals("a\n", MarkdownEdit.smartEnter(p7, n7)!!.text)
        // Bukan Enter tunggal (mis. tempel) → null.
        assertNull(MarkdownEdit.smartEnter(EditState("a", 1), EditState("a\n\nb", 3)))
    }
}
