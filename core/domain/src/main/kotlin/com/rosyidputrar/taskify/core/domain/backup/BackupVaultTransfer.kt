package com.rosyidputrar.taskify.core.domain.backup

import com.rosyidputrar.taskify.core.domain.sandi.Dek
import com.rosyidputrar.taskify.core.domain.sandi.KeyRecord
import com.rosyidputrar.taskify.core.domain.sandi.LockedTable
import com.rosyidputrar.taskify.core.domain.sandi.SandiCrypto
import com.rosyidputrar.taskify.core.domain.sandi.SandiException

/**
 * Memindahkan isi terenkripsi dari brankas di dalam backup ([from], milik [fromUser]) ke brankas akun
 * ini ([to]). Dibutuhkan bila master password sudah diganti sejak backup, atau backup milik akun lain:
 * ciphertext terikat (AAD) pada user & id barisnya, jadi tidak bisa disalin mentah.
 */
class BackupVaultTransfer(
    private val from: Dek,
    private val fromUser: String,
    private val to: Dek,
    private val toRef: String,
    private val toUser: String,
    /** id item lama → baru, untuk tautan di dalam riwayat kode 2FA. */
    private val mapItemId: (String) -> String,
) : VaultTransfer {
    override fun reseal(table: String, oldId: String, newId: String, oldFileId: String?, newFileId: String?, enc: String): String? = try {
        when (table) {
            "pw_items" -> SandiCrypto.encryptItem(to, toUser, newId, SandiCrypto.decryptItem(from, fromUser, oldId, enc), toRef)
            "pw_totp_log" -> {
                val entry = SandiCrypto.decryptTotpLog(from, fromUser, oldId, enc)
                SandiCrypto.encryptTotpLog(to, toUser, newId, entry.copy(itemId = mapItemId(entry.itemId)), toRef)
            }
            "config_versions" -> SandiCrypto.encryptConfig(to, toUser, newFileId!!, newId, SandiCrypto.decryptConfig(from, fromUser, oldFileId!!, oldId, enc), toRef)
            "notes" -> locked(LockedTable.Notes, oldId, newId, enc)
            "journal_entries" -> locked(LockedTable.Journal, oldId, newId, enc)
            else -> null
        }
    } catch (e: SandiException) {
        // Satu baris rusak dilewati; brankas TUJUAN yang terkunci di tengah jalan menghentikan semuanya.
        if (e.code == SandiException.Code.Invalid) throw e else null
    }

    private fun locked(table: LockedTable, oldId: String, newId: String, enc: String) =
        SandiCrypto.encryptLocked(to, toUser, table, newId, SandiCrypto.decryptLocked(from, fromUser, table, oldId, enc), toRef)

    companion object {
        /** Record kunci brankas di dalam backup; null = backup tanpa brankas. */
        fun keyRecord(snapshot: BackupSnapshot): KeyRecord? = snapshot.rows("pw_keys").firstOrNull()?.let { r ->
            KeyRecord(
                version = r.text("version")?.toIntOrNull() ?: return null,
                kdf = r.text("kdf") ?: return null,
                iterations = r.text("iterations")?.toIntOrNull() ?: return null,
                salt = r.text("salt") ?: return null,
                wrappedKey = r.text("wrapped_key") ?: return null,
                recoverySalt = r.text("recovery_salt") ?: return null,
                recoveryWrappedKey = r.text("recovery_wrapped_key") ?: return null,
            )
        }
    }
}
