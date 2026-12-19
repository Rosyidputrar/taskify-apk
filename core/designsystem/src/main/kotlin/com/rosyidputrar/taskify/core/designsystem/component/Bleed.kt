package com.rosyidputrar.taskify.core.designsystem.component

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.offset

/**
 * Lebarkan elemen sejauh [amount] ke arah awal (kiri pada LTR), keluar dari padding induknya,
 * tanpa mengubah lebar yang dilaporkan ke induk.
 *
 * Dipakai untuk baris yang diawali kontrol berarea sentuh 48 dp (mis. centang tugas 26 dp di
 * tengah area 48 dp): bagian visualnya tetap sejajar tepi konten (label seksi), sementara area
 * sentuh tambahannya jatuh ke padding — seperti pola daftar Material.
 */
fun Modifier.bleedStart(amount: Dp): Modifier = layout { measurable, constraints ->
    val px = amount.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = px))
    val width = (placeable.width - px).coerceAtLeast(0)
    layout(width, placeable.height) { placeable.placeRelative(-px, 0) }
}
