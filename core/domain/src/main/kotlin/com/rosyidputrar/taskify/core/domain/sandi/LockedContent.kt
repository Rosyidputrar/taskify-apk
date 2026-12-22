package com.rosyidputrar.taskify.core.domain.sandi

/**
 * Upaya menulis isi teks biasa (isi/mood) ke catatan atau entri jurnal TERKUNCI lewat jalur biasa
 * (mis. Asisten AI, tangkap cepat). Ditolak di perangkat dengan pesan jelas — server juga akan
 * menolaknya (CHECK), tetapi diam-diam di antrean upload.
 */
class LockedContentException(message: String) : IllegalStateException(message)

/**
 * Pecah satu patch simpan otomatis editor untuk baris TERKUNCI: `content`/`mood` menjadi payload
 * ciphertext baru (digabung dengan [last] — ciphertext selalu memuat keduanya), sisanya (judul,
 * tanggal, pin) tetap kolom teks biasa. Payload null = patch tidak menyentuh isi/mood.
 */
fun splitLockedPatch(last: LockedPayload, patch: Map<String, Any?>): Pair<LockedPayload?, Map<String, Any?>> {
    val touchesContent = "content" in patch || "mood" in patch
    val payload = if (!touchesContent) null else LockedPayload(
        content = if ("content" in patch) patch["content"] as String? ?: "" else last.content,
        mood = if ("mood" in patch) (patch["mood"] as Number?)?.toInt()?.takeIf { it in 1..5 } else last.mood,
    )
    return payload to (patch - "content" - "mood")
}
