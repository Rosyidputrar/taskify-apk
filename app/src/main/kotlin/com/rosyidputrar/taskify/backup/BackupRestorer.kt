package com.rosyidputrar.taskify.backup

import com.rosyidputrar.taskify.core.backup.BackupEngine
import com.rosyidputrar.taskify.core.backup.BackupException
import com.rosyidputrar.taskify.core.backup.BackupProblem
import com.rosyidputrar.taskify.core.backup.BackupSource
import com.rosyidputrar.taskify.core.domain.backup.BackupFile
import com.rosyidputrar.taskify.core.domain.backup.BackupFileException
import com.rosyidputrar.taskify.core.domain.backup.BackupSnapshot
import com.rosyidputrar.taskify.core.domain.backup.BackupVaultTransfer
import com.rosyidputrar.taskify.core.domain.backup.RestorePlan
import com.rosyidputrar.taskify.core.domain.backup.RestorePlanner
import com.rosyidputrar.taskify.core.domain.sandi.Dek
import com.rosyidputrar.taskify.core.domain.sandi.SandiCrypto
import com.rosyidputrar.taskify.core.sandi.SandiSession
import com.rosyidputrar.taskify.core.store.cross.RestoreRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext

/** Pesan siap tampil untuk langkah pemulihan yang tidak bisa dilanjutkan. */
class RestoreBlocked(message: String) : Exception(message)

/** Backup yang sudah terbuka beserta rencananya. */
class OpenedBackup internal constructor(internal val snapshot: BackupSnapshot, internal val wrappedKey: String?, val plan: RestorePlan) {
    val exportedAt: String? get() = snapshot.exportedAt
}

/** Alur "Pulihkan": buka berkas → rencana (pratinjau) → bila perlu buka brankas lama → terapkan. */
class BackupRestorer(
    private val repository: RestoreRepository,
    private val source: BackupSource,
    private val engine: BackupEngine,
    private val sandi: SandiSession,
    private val scope: CoroutineScope,
) {
    /** null = berkas terenkripsi dan sandinya perlu ditanyakan. */
    suspend fun open(bytes: ByteArray, password: String?): OpenedBackup? {
        val json = withContext(Dispatchers.Default) {
            when {
                !BackupFile.isEncrypted(bytes) -> bytes
                password != null -> BackupFile.decrypt(bytes, password)
                // Kunci di HP ini tidak cocok/rusak → tanyakan saja sandinya.
                else -> engine.storedKeyFor(bytes)?.let { key ->
                    try { BackupFile.decrypt(bytes, key) } catch (e: BackupFileException) {
                        if (e.kind == BackupFileException.Kind.WrongPassword) null else throw e
                    }
                }
            }
        } ?: return null
        return plan(withContext(Dispatchers.Default) { BackupSnapshot.parse(json) }, null)
    }

    /** Sertakan item terenkripsi dengan master password dari saat backup dibuat. */
    suspend fun unlockOldVault(opened: OpenedBackup, oldPassword: String): OpenedBackup {
        val here = sandi.vault.value ?: throw RestoreBlocked("Buka kunci modul Sandi dulu, lalu ulangi pemulihan dari sini.")
        val oldUser = opened.snapshot.userId ?: throw RestoreBlocked("Backup ini tidak mencatat akun pemiliknya, jadi isinya tidak bisa dibuka.")
        val record = BackupVaultTransfer.keyRecord(opened.snapshot) ?: throw RestoreBlocked("Backup ini tidak memuat kunci brankas.")
        val old = withContext(Dispatchers.Default) { SandiCrypto.unlockWithPassword(record, oldPassword, oldUser) }
            ?: throw RestoreBlocked("Master password lama salah.")
        try {
            return plan(opened.snapshot, OldVault(old, oldUser, here.dek, here.ref, here.stamp))
        } finally {
            old.destroy()
        }
    }

    private class OldVault(val dek: Dek, val user: String, val here: Dek, val hereRef: String, val hereStamp: String)

    private suspend fun plan(snapshot: BackupSnapshot, old: OldVault?): OpenedBackup {
        val owner = source.owner
        // Sebelum sinkron awal selesai, data yang ada di server tampak "hilang" dan akan dihitung salah.
        if (owner == null || !source.ready()) throw BackupException(BackupProblem.NotSynced, "Tunggu sinkronisasi pertama selesai, lalu coba lagi.")
        val target = repository.target(owner)
        if (old != null && target.wrappedKey != old.hereStamp) throw RestoreBlocked("Kunci brankas baru saja berubah. Buka lagi modul Sandi, lalu ulangi.")
        val transfer = old?.let {
            val sameAccount = snapshot.userId == owner
            BackupVaultTransfer(it.dek, it.user, it.here, it.hereRef, owner) { id -> if (sameAccount) id else RestorePlanner.transferredId(owner, id) }
        }
        val plan = withContext(Dispatchers.Default) { RestorePlanner(snapshot, target, transfer).plan() }
        return OpenedBackup(snapshot, target.wrappedKey, plan)
    }

    /** Jalan di lingkup aplikasi: meninggalkan Pengaturan tidak memotong pemulihan di tengah. */
    suspend fun apply(opened: OpenedBackup, onProgress: (Float) -> Unit) {
        val owner = source.owner ?: throw BackupException(BackupProblem.NotSynced)
        scope.async(Dispatchers.IO) {
            if (repository.target(owner).wrappedKey != opened.wrappedKey) {
                throw RestoreBlocked("Kunci brankas berubah sejak pratinjau dibuat. Ulangi pemulihan.")
            }
            repository.apply(opened.plan, stillSignedIn = { source.owner == owner }, onProgress = onProgress)
        }.await()
    }
}
