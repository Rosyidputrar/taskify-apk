package com.rosyidputrar.taskify.core.ui.markdown

import com.rosyidputrar.taskify.core.domain.text.Markdown
import com.rosyidputrar.taskify.core.domain.text.MdBlock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Jeda singkat agar ketikan cepat tidak memicu parse berulang di main thread. */
internal const val MARKDOWN_PARSE_DEBOUNCE_MS = 80L

/**
 * Parse Markdown di [Dispatchers.Default]. [debounceMillis] > 0 menunda parse supaya
 * perubahan cepat (ketikan/streaming) hanya diproses sekali. Hasil sama persis dengan
 * `Markdown.parseBlocks`; hanya thread & waktunya yang berubah.
 */
internal suspend fun parseMarkdownOffMain(
    markdown: String,
    debounceMillis: Long = 0L,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): List<MdBlock> {
    if (debounceMillis > 0L) delay(debounceMillis)
    return withContext(dispatcher) { Markdown.parseBlocks(markdown) }
}

/**
 * Id lampiran gambar (`attachment:<id>`) di dalam Markdown, unik dan berurutan.
 * Cek `![` murah lebih dulu: mayoritas ketikan tidak punya gambar sehingga tidak perlu
 * menjalankan parser penuh. Pemanggil wajib menjalankannya di luar main thread.
 */
internal fun attachmentImageIds(markdown: String): List<String> {
    if (!markdown.contains("![")) return emptyList()
    return Markdown
        .parseBlocks(markdown)
        .filterIsInstance<MdBlock.Image>()
        .mapNotNull { attachmentIdOf(it.url) }
        .distinct()
}

/** Versi suspend untuk composable: parse di background dan opsional menunggu jeda debounce. */
internal suspend fun attachmentImageIdsOffMain(
    markdown: String,
    debounceMillis: Long = 0L,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): List<String> {
    if (!markdown.contains("![")) return emptyList()
    if (debounceMillis > 0L) delay(debounceMillis)
    return withContext(dispatcher) { attachmentImageIds(markdown) }
}
