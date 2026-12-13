package com.rosyidputrar.taskify.core.ui.markdown

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pemindaian Markdown untuk editor dipindah ke background + debounce. Hasil parse harus tetap
 * identik, dan ketikan tanpa gambar tidak boleh memicu parser penuh.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MarkdownParseTest {
    @Test fun findsAttachmentImagesOnly() {
        val markdown = """
            ![satu](attachment:11111111-1111-1111-1111-111111111111)
            ![luar](https://example.test/a.png)
            ![satu lagi](attachment:22222222-2222-2222-2222-222222222222)
        """.trimIndent()
        assertEquals(
            listOf(
                "11111111-1111-1111-1111-111111111111",
                "22222222-2222-2222-2222-222222222222",
            ),
            attachmentImageIds(markdown),
        )
    }

    @Test fun duplicateAttachmentImagesAppearOnce() {
        val id = "33333333-3333-3333-3333-333333333333"
        assertEquals(listOf(id), attachmentImageIds("![a](attachment:$id)\n\n![b](attachment:$id)"))
    }

    @Test fun textWithoutImagesSkipsParsing() {
        assertEquals(emptyList(), attachmentImageIds("Hanya teks biasa, tanpa gambar."))
        assertEquals(emptyList(), attachmentImageIds("HTML <img src=x> bukan markdown gambar."))
    }

    @Test fun debounceWaitsBeforeParsing() = runTest {
        val markdown = "![g](attachment:44444444-4444-4444-4444-444444444444)"
        var result: List<String>? = null
        launch {
            result = attachmentImageIdsOffMain(markdown, debounceMillis = 150, dispatcher = StandardTestDispatcher(testScheduler))
        }
        advanceTimeBy(100)
        assertEquals(null, result, "belum boleh parse sebelum debounce selesai")
        advanceTimeBy(100)
        assertTrue(testScheduler.currentTime >= 150)
        advanceUntilIdle()
        assertEquals(listOf("44444444-4444-4444-4444-444444444444"), result)
    }

    @Test fun previewParserReturnsSameBlocks() = runTest {
        assertEquals(
            com.rosyidputrar.taskify.core.domain.text.Markdown.parseBlocks("# Judul\n\n- [ ] tugas"),
            parseMarkdownOffMain("# Judul\n\n- [ ] tugas"),
        )
    }
}
