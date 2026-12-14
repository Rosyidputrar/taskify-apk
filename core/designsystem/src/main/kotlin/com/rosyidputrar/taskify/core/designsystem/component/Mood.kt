package com.rosyidputrar.taskify.core.designsystem.component

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SentimentDissatisfied
import androidx.compose.material.icons.outlined.SentimentNeutral
import androidx.compose.material.icons.outlined.SentimentSatisfied
import androidx.compose.material.icons.outlined.SentimentVeryDissatisfied
import androidx.compose.material.icons.outlined.SentimentVerySatisfied
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme

/** Ikon mood 1–5 (ikon, bukan emoji, agar konsisten di semua perangkat — sama dengan webapp). */
val MoodIcons: List<ImageVector> = listOf(
    Icons.Outlined.SentimentVeryDissatisfied,
    Icons.Outlined.SentimentDissatisfied,
    Icons.Outlined.SentimentNeutral,
    Icons.Outlined.SentimentSatisfied,
    Icons.Outlined.SentimentVerySatisfied,
)

fun moodIcon(mood: Int?): ImageVector? = mood?.let { MoodIcons.getOrNull(it - 1) }

/**
 * Warna tinta per mood 1–5: merah bata → jingga → kunyit → hijau daun → hijau laut.
 *
 * Semua nada ≥ 4.6:1 di SELURUH permukaan kertas terang (surface ≈6.2, background ≈5.7,
 * surfaceContainerLow ≈5.9, surfaceContainer ≈5.4, surfaceContainerHigh ≈5.0,
 * surfaceContainerHighest ≈4.6). Mood 2–4 dulu hanya 3.05–3.91:1 di surface; kini digelapkan
 * tanpa menggeser hue. Ikon mood dipakai sebagai grafis (cukup 3:1), tapi karena tampil kecil
 * di samping teks, ambang teks normal 4.5:1 dipakai sebagai target (diuji di ThemeEngineTest).
 */
internal val MoodLight = listOf(
    Color(0xFFA13B2A),
    Color(0xFF8E4B15),
    Color(0xFF715A0C),
    Color(0xFF3B672B),
    Color(0xFF1E675D),
)

/** Nada mood versi tema gelap — semua ≥ 4.6:1 di SELURUH permukaan tinta (4.60–10.88:1). */
internal val MoodDark = listOf(
    Color(0xFFE98673),
    Color(0xFFF0A260),
    Color(0xFFE2C154),
    Color(0xFF8CC57A),
    Color(0xFF6CC7B8),
)

@Composable
fun moodColor(mood: Int?): Color {
    val palette = if (TaskifyTheme.isDark) MoodDark else MoodLight
    return mood?.let { palette.getOrNull(it - 1) } ?: MaterialTheme.colorScheme.outlineVariant
}
