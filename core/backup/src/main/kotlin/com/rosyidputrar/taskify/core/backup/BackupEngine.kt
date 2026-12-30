package com.rosyidputrar.taskify.core.backup

import android.content.Intent
import com.rosyidputrar.taskify.core.common.Hashes
import com.rosyidputrar.taskify.core.domain.backup.BackupFile
import com.rosyidputrar.taskify.core.domain.backup.BackupKey
import com.rosyidputrar.taskify.core.store.cross.ExportRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Batas berkas backup yang mau dibuka, dari Drive maupun dari HP: seluruh isinya dimuat ke memori. */
const val MAX_BACKUP_BYTES = 100L * 1024 * 1024

/** Data lokal yang dibutuhkan backup (dipisah supaya mesin bisa diuji tanpa server). */
interface BackupSource {
    /** Akun Taskify pemilik database; null = belum/tidak masuk. */
    val owner: String?
    /** Sinkron awal sudah selesai → isi lokal lengkap. Boleh menunggu sebentar sampai data terbaru tiba. */
    suspend fun ready(): Boolean
    suspend fun write(out: java.io.OutputStream, owner: String): ExportRepository.Result
}

enum class BackupOutcome { Uploaded, Unchanged }

/**
 * Backup ke Google Drive: ekspor → padatkan → enkripsi → unggah → periksa → rapikan salinan lama.
 * Hanya satu yang berjalan pada satu waktu (tombol "Backup sekarang" vs jadwal).
 */
class BackupEngine(
    private val store: BackupStore,
    private val auth: DriveAuth,
    private val drive: DriveClient,
    private val source: BackupSource,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    val state get() = store.state

    // ------------------------------------------------------------------ koneksi

    /** null = terhubung; selain itu layar izin Google harus dibuka lalu hasilnya ke [finishConnect]. */
    suspend fun connect(): DriveAccess.NeedsConsent? = when (val access = auth.request(null)) {
        is DriveAccess.NeedsConsent -> access
        is DriveAccess.Granted -> { register(access.token); null }
    }

    suspend fun finishConnect(data: Intent?) = register(auth.fromConsent(data))

    private suspend fun register(token: String) {
        val email = try {
            drive.email(token)
        } catch (e: DriveUnauthorized) {
            auth.invalidate(token)
            throw BackupException(BackupProblem.Permission, cause = e)
        }
        val owner = source.owner ?: throw BackupException(BackupProblem.NotSynced)
        store.setAccount(email, ownerTag(owner))
    }

    /** Lupakan pengaturan milik akun Taskify sebelumnya. true = ada yang dibuang. */
    fun dropForeignSettings(): Boolean {
        val owner = source.owner ?: return false
        if (store.belongsTo(ownerTag(owner))) return false
        store.clear()
        return true
    }

    suspend fun setPassword(password: String) = withContext(Dispatchers.Default) { store.setKey(BackupKey.create(password)) }

    /** Berhenti: lupakan sandi & izin di HP ini. Berkas di Drive tidak dihapus. */
    suspend fun disconnect() {
        val account = store.state.value.account
        store.clear()
        if (account != null) auth.revoke(account)
    }

    // ------------------------------------------------------------------ backup

    /** Melempar [BackupException] (juga tercatat di status) bila gagal. */
    suspend fun backup(): BackupOutcome = mutex.withLock {
        try {
            withContext(Dispatchers.IO) { run() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: BackupException) {
            if (store.state.value.enabled) store.failed(e.problem)
            throw e
        } catch (e: Exception) {
            if (store.state.value.enabled) store.failed(BackupProblem.Unknown)
            throw BackupException(BackupProblem.Unknown, cause = e)
        }
    }

    private suspend fun run(): BackupOutcome {
        val owner = source.owner ?: throw BackupException(BackupProblem.NotSynced)
        if (dropForeignSettings()) throw BackupException(BackupProblem.Permission)
        // Tanpa pemeriksaan ini HP yang baru masuk mengunggah data kosong dan menggeser salinan yang baik.
        if (!source.ready()) throw BackupException(BackupProblem.NotSynced)
        val key = store.key() ?: throw BackupException(BackupProblem.PasswordLost)
        val account = store.state.value.account ?: throw BackupException(BackupProblem.Permission)

        var written: ExportRepository.Result? = null
        val compressed = BackupFile.compress { written = source.write(it, owner) }
        val digest = written!!.digest
        if (written!!.rows == 0) throw BackupException(BackupProblem.NotSynced)

        return authorized { token ->
            val tag = ownerTag(owner)
            val before = drive.list(token).filter { it.owner == tag }
            // Tidak ada yang berubah & salinannya masih ada: salinan kembar hanya menggeser versi lama.
            if (digest == store.lastDigest && before.any { it.id == store.lastFileId }) {
                store.unchanged(now())
                return@authorized BackupOutcome.Unchanged
            }
            val bytes = BackupFile.encrypt(key, compressed)
            ensureStill(owner, account)
            val file = drive.upload(token, fileName(now()), tag, bytes)
            if (file.size != bytes.size.toLong() || (file.md5 != null && file.md5 != md5(bytes))) {
                quietly { drive.trash(token, file.id) }
                throw BackupException(BackupProblem.Damaged)
            }
            ensureStill(owner, account)
            store.uploaded(file.id, digest, file.size, now())
            // Hanya setelah salinan baru terbukti utuh; gagal merapikan tidak menggagalkan backup.
            before.filter { it.id != file.id }.sortedByDescending { it.createdMs }.drop(KEEP - 1).forEach { old -> quietly { drive.trash(token, old.id) } }
            BackupOutcome.Uploaded
        }
    }

    /** Keluar akun / memutus Drive di tengah jalan: jangan menulis status milik sesi lama. */
    private fun ensureStill(owner: String, account: String) {
        if (source.owner != owner || store.state.value.account != account) throw CancellationException("Akun berubah saat backup")
    }

    // ------------------------------------------------------------------ pulihkan

    suspend fun list(): List<DriveBackup> = withContext(Dispatchers.IO) { authorized { drive.list(it) } }

    suspend fun download(file: DriveBackup): ByteArray = withContext(Dispatchers.IO) {
        if (file.size > MAX_BACKUP_BYTES) throw BackupException(BackupProblem.TooLarge)
        val bytes = authorized { drive.download(it, file.id) }
        if (file.md5 != null && file.md5 != md5(bytes)) throw BackupException(BackupProblem.Network, "Unduhan tidak utuh. Coba lagi.")
        bytes
    }

    fun isMine(file: DriveBackup): Boolean = source.owner?.let { ownerTag(it) == file.owner } == true

    /** Kunci tersimpan bila cocok dengan berkas ini, supaya sandinya tidak perlu diketik. */
    fun storedKeyFor(bytes: ByteArray): BackupKey? = store.key()?.takeIf { BackupFile.matches(it, bytes) }

    // ------------------------------------------------------------------

    /** Token segar; bila ditolak sekali, minta yang baru lalu ulangi satu kali. */
    private suspend fun <T> authorized(block: suspend (String) -> T): T {
        dropForeignSettings()
        val account = store.state.value.account ?: throw BackupException(BackupProblem.Permission)
        suspend fun token() = (auth.request(account) as? DriveAccess.Granted)?.token ?: throw BackupException(BackupProblem.Permission)
        val first = token()
        return try {
            block(first)
        } catch (_: DriveUnauthorized) {
            auth.invalidate(first)
            try {
                block(token())
            } catch (e: DriveUnauthorized) {
                throw BackupException(BackupProblem.Permission, cause = e)
            }
        }
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }

    companion object {
        /** Salinan yang disimpan per akun Taskify. */
        const val KEEP = 7
        private val NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")

        fun fileName(ms: Long, zone: ZoneId = ZoneId.systemDefault()) = "taskify-${NAME.format(Instant.ofEpochMilli(ms).atZone(zone))}.${BackupFile.EXTENSION}"

        /** Penanda pemilik di Drive tanpa membuka id akun. */
        fun ownerTag(userId: String): String = Hashes.sha256Hex16("taskify:backup-owner:$userId")

        internal fun md5(bytes: ByteArray): String = Hashes.hex(MessageDigest.getInstance("MD5").digest(bytes))
    }
}
