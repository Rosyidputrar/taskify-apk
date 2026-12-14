package com.rosyidputrar.taskify.core.designsystem.theme

import androidx.compose.ui.unit.dp

/**
 * Lebar maksimum area konten supaya baris teks tidak melebar penuh di tablet/lanskap lebar.
 * Layar HP (lebar < batas) tidak berubah sama sekali. Pola pakai:
 * `Modifier.fillMaxSize().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = ContentWidth.…)`.
 */
object ContentWidth {
    /** Teks yang dibaca berurutan, mis. jurnal & review. */
    val reading = 760.dp

    /** Daftar/rak yang lebih padat, mis. tugas, catatan, kalender, keuangan, tag. */
    val list = 840.dp
}
