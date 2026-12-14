package com.rosyidputrar.taskify.core.designsystem.theme

import androidx.compose.ui.unit.dp

/**
 * Skala elevasi tonal. Animasi & bayangan palsu (alpha ad-hoc) bukan pengganti elevasi Material:
 * naikkan satu tingkat saat permukaan perlu terpisah dari latar, jangan menambah angka baru.
 */
object TaskifyElevations {
    /** Menempel di latar (dok, permukaan penuh layar). */
    val flat = 0.dp

    /** Panel ringan di atas latar: komposer, kartu tinted. */
    val panel = 2.dp

    /** Permukaan mengambang: sheet pendek, kartu ringkasan. */
    val raised = 6.dp
}
