package com.rosyidputrar.taskify.core.designsystem.theme

import androidx.compose.ui.unit.dp

/**
 * Skala jarak "Kertas & Tinta". Dipakai agar gutter tidak bercampur 16/20/24 tanpa alasan.
 * Nilainya sengaja kecil: layar mengikuti irama kertas (20 dp di tepi) dan grid rapat (16 dp)
 * supaya judul, grid, dan strip minggu tetap sejajar.
 */
object TaskifySpacing {
    /** Tepi layar untuk judul/konten utama. */
    val screen = 20.dp

    /** Tepi grid dan header ringkas yang harus sejajar dengan isi grid. */
    val grid = 16.dp

    /** Jarak antarbagian besar (judul hari, bagian agenda). */
    val section = 24.dp

    /** Padding dalam kartu standar. */
    val card = 16.dp

    /** Jarak antarelemen kecil dalam satu baris/kartu. */
    val gap = 8.dp
}
