package com.rosyidputrar.taskify.core.domain.sandi

import java.io.IOException
import java.security.MessageDigest

/** Format "range" Pwned Passwords: SHA-1 heksadesimal, 5 karakter awal dikirim, sisanya dicocokkan di HP. */
object BreachRange {
    const val PREFIX = 5
    private const val HASH_LENGTH = 40

    fun sha1(password: String): String =
        MessageDigest.getInstance("SHA-1").digest(password.toByteArray(Charsets.UTF_8)).joinToString("") { "%02X".format(it) }

    fun isPrefix(text: String) = text.length == PREFIX && text.all { it in '0'..'9' || it in 'A'..'F' }

    /** Berapa kali [hash] muncul; 0 = tidak ada (baris pengisi juga bernilai 0). Melempar bila jawabannya bukan daftar hash. */
    fun count(body: String, hash: String): Long {
        val suffix = hash.drop(PREFIX)
        var valid = 0
        for (line in body.lineSequence()) {
            val parts = line.trim().split(':')
            if (parts.size != 2 || parts[0].length != HASH_LENGTH - PREFIX) continue
            val n = parts[1].toLongOrNull() ?: continue
            valid++
            if (parts[0].equals(suffix, ignoreCase = true)) return n
        }
        // Setiap awalan punya ratusan baris: kosong = halaman login Wi-Fi/galat, bukan "aman".
        if (valid == 0) throw IOException("Jawaban tidak dikenal")
        return 0
    }
}
