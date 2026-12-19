package com.rosyidputrar.taskify.core.domain.text

/**
 * Ringkasan isi Markdown untuk KARTU daftar (Jurnal, Catatan): kutipan polos, baris pratinjau,
 * jumlah kata, dan progres checklist.
 *
 * Mem-parse Markdown (regex) per kartu di komposisi berarti biayanya jatuh di thread UI — tepat
 * saat layar beranimasi masuk dan saat menggulir ribuan entri. Model domain menyimpannya `lazy`
 * dan ViewModel memanaskannya di thread latar ([warm]), jadi kartu hanya membaca hasil jadi.
 */
data class MarkdownPreview(
    val excerpt: String,
    val lines: String,
    val words: Int,
    val checklistDone: Int,
    val checklistTotal: Int,
) {
    companion object {
        const val EXCERPT_CHARS = 180

        fun of(markdown: String): MarkdownPreview {
            val (done, total) = Markdown.checklistProgress(markdown)
            return MarkdownPreview(
                excerpt = Markdown.plainExcerpt(markdown, EXCERPT_CHARS),
                lines = Markdown.plainLines(markdown),
                words = Markdown.wordCount(markdown),
                checklistDone = done,
                checklistTotal = total,
            )
        }
    }
}
