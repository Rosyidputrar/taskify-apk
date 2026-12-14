package com.rosyidputrar.taskify.core.media.mytube

/**
 * Pilihan format saat re-resolve setelah galat parser/decoder.
 *
 * Galat parser/decoder berarti BYTE/format yang diunduh tidak bisa diputar — bukan masalah
 * jaringan, sesi, atau klien. Mengulang itag yang sama (pinned) hanya mengulang kegagalan:
 * - itag yang baru gagal dibuang dari pin dan dikecualikan dari pemilihan;
 * - bila format gagal bukan MP4A dan MP4A belum pernah dicoba untuk lagu ini, pilih MP4A
 *   sekali (kontainer/codec alternatif);
 * - bila MP4A sudah dicoba (atau yang gagal memang MP4A), jangan memilih MP4A lagi.
 */
internal data class RecoveryFormatChoice(
    val pinnedItag: Int?,
    val preferMp4a: Boolean,
    val avoidItag: Int?,
)

internal fun parserRecoveryFormatChoice(
    failedItag: Int?,
    failedMimeType: String?,
    mp4aFallbackTried: Boolean,
): RecoveryFormatChoice {
    val failedIsMp4a = failedMimeType.orEmpty().contains("mp4a", ignoreCase = true)
    return RecoveryFormatChoice(
        // Galat parser/decode = format yang dipakai tidak bisa diputar; pin apa pun dibuang
        // agar resolve berikut benar-benar memilih ulang (bukan mempertahankan format lama).
        pinnedItag = null,
        preferMp4a = !failedIsMp4a && !mp4aFallbackTried,
        avoidItag = failedItag,
    )
}
