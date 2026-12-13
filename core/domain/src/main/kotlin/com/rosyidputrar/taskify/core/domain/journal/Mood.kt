package com.rosyidputrar.taskify.core.domain.journal

/** Mood jurnal skala 1–5 (label sama dengan webapp). */
val MOOD_LABELS = listOf("Sangat buruk", "Buruk", "Biasa", "Baik", "Sangat baik")

fun moodLabel(value: Number?): String? {
    val v = value?.toDouble() ?: return null
    val rounded = Math.round(v).toInt()
    return MOOD_LABELS.getOrNull(rounded - 1)
}

/**
 * Mood dari data tersinkron bisa di luar 1–5 (mis. klien lain menulis 0/9). Pangkas ke rentang
 * yang dikenali UI; null tetap null supaya tampil "Belum dipilih".
 */
fun clampMood(value: Number?): Int? = value?.let { Math.round(it.toDouble()).toInt().coerceIn(1, 5) }
