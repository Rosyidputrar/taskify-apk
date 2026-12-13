package com.rosyidputrar.taskify.core.device

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.rosyidputrar.taskify.core.store.device.AesGcmNotifLogCrypto
import com.rosyidputrar.taskify.core.store.device.NotifLogCrypto
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * D-06: kunci AES-256-GCM untuk log notifikasi, disimpan di AndroidKeyStore (tidak bisa
 * diekstrak). Kunci dibuat sekali saat pertama dipakai.
 *
 * Bila Keystore tidak tersedia (perangkat tanpa Keystore / kunci rusak), kita TIDAK lagi
 * menyimpan judul/isi notifikasi sebagai plaintext. Fail-closed: isi diganti penanda
 * [FailClosedNotifLogCrypto.MARKER] (`encrypted=false`), sementara metadata (paket, kategori,
 * waktu, nominal) tetap tercatat lewat repository. Baris plaintext lama tetap bisa dibaca
 * (lihat [FailClosedNotifLogCrypto.decrypt]) sampai ter-prune retensi 7 hari.
 */
fun notifLogCrypto(): NotifLogCrypto = FailSafeNotifLogCrypto(notifLogCrypto { AesGcmNotifLogCrypto(notifLogKey()) })

/** Seam tes: pabrik kunci/crypto bisa diganti tanpa AndroidKeyStore sungguhan. */
internal fun notifLogCrypto(create: () -> NotifLogCrypto): NotifLogCrypto = try {
    create()
} catch (_: Exception) {
    FailClosedNotifLogCrypto
}

/**
 * Kunci Keystore bisa menjadi tidak valid SETELAH dibuat (mis. kunci dihapus OS, perangkat
 * di-root). Jangan biarkan satu kegagalan enkripsi membuat seluruh pencatatan hilang atau,
 * lebih buruk, jatuh ke plaintext: setelah gagal sekali, semua isi disimpan sebagai penanda.
 */
internal class FailSafeNotifLogCrypto(private val delegate: NotifLogCrypto) : NotifLogCrypto {
    override fun encrypt(plain: String): String = try {
        delegate.encrypt(plain)
    } catch (_: Exception) {
        FailClosedNotifLogCrypto.MARKER
    }

    override fun decrypt(cipher: String): String {
        if (cipher == FailClosedNotifLogCrypto.MARKER) throw IllegalStateException("Isi log notifikasi tidak tersimpan (Keystore tidak tersedia).")
        return delegate.decrypt(cipher)
    }
}

/**
 * Fallback saat enkripsi tidak mungkin: jangan pernah menulis isi notifikasi ke database.
 * [encrypt] mengembalikan penanda tetap (bukan plaintext), dan [decrypt] menolak penanda itu
 * supaya kolom tampil kosong di UI. Nilai lama tanpa awalan `v1:` tetap dikembalikan apa adanya
 * agar baris plaintext dari versi lama masih bisa dibaca/ditandai.
 */
internal object FailClosedNotifLogCrypto : NotifLogCrypto {
    /** Penanda `encrypted=false`: isi tidak tersimpan karena Keystore tidak tersedia. */
    const val MARKER = "v0:unavailable"

    override fun encrypt(plain: String): String = MARKER

    override fun decrypt(cipher: String): String {
        if (cipher == MARKER) throw IllegalStateException("Isi log notifikasi tidak tersimpan (Keystore tidak tersedia).")
        return cipher
    }
}

private fun notifLogKey(): SecretKey {
    val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
    (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply {
        init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
    }.generateKey()
}

private const val PROVIDER = "AndroidKeyStore"
private const val ALIAS = "taskify_notif_log"
