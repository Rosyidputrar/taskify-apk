package com.rosyidputrar.taskify.core.ssh

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Kunci privat SSH per perangkat, dienkripsi AES-256-GCM dengan kunci yang tinggal di
 * AndroidKeyStore (tidak bisa diekspor). Yang tersimpan hanya ciphertext + IV di prefs privat.
 *
 * Satu kunci per (host, perangkat): kalau pengguna menghapus host lalu menambahkannya lagi,
 * kunci baru dibuat — kunci lama tidak pernah dipakai ulang tanpa disadari.
 */
class SshKeyStore(private val context: Context) {

    private val prefs = context.getSharedPreferences("taskify_ssh_keys", Context.MODE_PRIVATE)

    data class Stored(val privateKey: ByteArray, val publicKey: String) {
        override fun equals(other: Any?): Boolean = this === other
        override fun hashCode(): Int = System.identityHashCode(this)
    }

    /** Kunci untuk host ini; dibuat sekali bila belum ada. */
    fun keyFor(hostId: String): Stored {
        prefs.getString("pub_$hostId", null)?.let { pub ->
            val decrypted = decrypt(hostId) ?: return create(hostId)
            return Stored(decrypted, pub)
        }
        return create(hostId)
    }

    fun publicKey(hostId: String): String? = prefs.getString("pub_$hostId", null)

    fun forget(hostId: String) {
        prefs.edit().remove("pub_$hostId").remove("prv_$hostId").remove("iv_$hostId").apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun create(hostId: String): Stored {
        val generated = SshKeys.generateAny("taskify-$hostId")
        val cipher = try {
            Cipher.getInstance(TRANSFORMATION)
        } catch (e: Exception) {
            throw SshKeyException("cipher", e)
        }
        try {
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        } catch (e: Exception) {
            throw SshKeyException("keystore", e)
        }
        val encrypted = try {
            cipher.doFinal(generated.privateKey)
        } catch (e: Exception) {
            throw SshKeyException("encrypt", e)
        }
        prefs.edit()
            .putString("pub_$hostId", generated.publicKey)
            .putString("prv_$hostId", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString("iv_$hostId", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .apply()
        return Stored(generated.privateKey, generated.publicKey)
    }

    private fun decrypt(hostId: String): ByteArray? = runCatching {
        val data = Base64.decode(prefs.getString("prv_$hostId", null) ?: return null, Base64.NO_WRAP)
        val iv = Base64.decode(prefs.getString("iv_$hostId", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        cipher.doFinal(data)
    }.getOrNull()

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ALIAS = "taskify_ssh_private"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
