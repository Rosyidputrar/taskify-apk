package com.rosyidputrar.taskify.ui.capture

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Draf sheet Tangkap. Teks bisa berisi rahasia, jadi tidak disimpan plaintext:
 * ciphertext AES-256-GCM di prefs privat, kunci di Android Keystore. Bila Keystore tidak tersedia,
 * draf hanya hidup di memori proses (fail-closed) — tidak pernah turun ke prefs biasa.
 * TTL 24 jam; draf dihapus saat logout/sukses simpan.
 */
class CaptureDraft(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var text: String
        get() = read() ?: memoryText
        set(value) {
            memoryText = value
            if (value.isBlank()) {
                clear()
            } else {
                write(value)
            }
        }

    fun clear() {
        memoryText = ""
        prefs.edit().clear().apply()
    }

    private fun read(): String? {
        val payload = prefs.getString(KEY_CIPHER, null) ?: return null
        val at = prefs.getLong(KEY_AT, 0L)
        if (at == 0L || System.currentTimeMillis() - at > TTL_MS) {
            clear()
            return null
        }
        return runCatching { decrypt(payload) }.onFailure {
            Log.w(TAG, "Draf Tangkap tidak bisa didekripsi; dibuang")
            clear()
        }.getOrNull()
    }

    private fun write(value: String) {
        val encrypted = runCatching { encrypt(value) }.getOrNull()
        if (encrypted == null) {
            // Keystore gagal: jangan tulis plaintext; cukup memori proses.
            prefs.edit().clear().apply()
            return
        }
        prefs.edit().putString(KEY_CIPHER, encrypted).putLong(KEY_AT, System.currentTimeMillis()).apply()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val out = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + out, Base64.NO_WRAP)
    }

    private fun decrypt(payload: String): String {
        val bytes = Base64.decode(payload, Base64.NO_WRAP)
        require(bytes.size > IV_BYTES) { "payload rusak" }
        val iv = bytes.copyOfRange(0, IV_BYTES)
        val body = bytes.copyOfRange(IV_BYTES, bytes.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(body), Charsets.UTF_8)
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFS = "taskify_capture_draft"
        const val KEY_CIPHER = "cipher"
        const val KEY_AT = "at"
        const val ALIAS = "taskify_capture_draft_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TTL_MS = 24 * 60 * 60 * 1000L
        const val TAG = "CaptureDraft"

        /** Fallback hanya selama proses hidup; tidak pernah ditulis ke disk. */
        @Volatile
        var memoryText: String = ""
    }
}
