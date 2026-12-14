package com.rosyidputrar.taskify.core.sandi

import com.rosyidputrar.taskify.core.common.Timestamps
import com.rosyidputrar.taskify.core.data.TaskifyDatabase
import com.rosyidputrar.taskify.core.domain.sandi.ConfigFormat
import com.rosyidputrar.taskify.core.domain.sandi.ConfigPayload
import com.rosyidputrar.taskify.core.domain.sandi.Dek
import com.rosyidputrar.taskify.core.domain.sandi.ItemPayload
import com.rosyidputrar.taskify.core.domain.sandi.KEY_REJECTED_MESSAGE
import com.rosyidputrar.taskify.core.domain.sandi.KeyRecord
import com.rosyidputrar.taskify.core.domain.sandi.REMOTE_KEY_MESSAGE
import com.rosyidputrar.taskify.core.domain.sandi.RekeyResult
import com.rosyidputrar.taskify.core.domain.sandi.RemoteKeyState
import com.rosyidputrar.taskify.core.domain.sandi.RewrittenVault
import com.rosyidputrar.taskify.core.domain.sandi.RotationProbe
import com.rosyidputrar.taskify.core.domain.sandi.SandiCrypto
import com.rosyidputrar.taskify.core.domain.sandi.TOTP_CLOCK_REFRESH_MS
import com.rosyidputrar.taskify.core.domain.sandi.TOTP_LOG_RETENTION_DAYS
import com.rosyidputrar.taskify.core.domain.sandi.Totp
import com.rosyidputrar.taskify.core.domain.sandi.TotpLogEntry
import com.rosyidputrar.taskify.core.domain.sandi.UNREACHABLE
import com.rosyidputrar.taskify.core.domain.sandi.rotationBlocker
import com.rosyidputrar.taskify.core.domain.sandi.rotationRejectedMessage
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.UserIdProvider
import com.rosyidputrar.taskify.core.store.require
import com.rosyidputrar.taskify.core.store.sandi.ConfigRepository
import com.rosyidputrar.taskify.core.store.sandi.ConfigVersionRow
import com.rosyidputrar.taskify.core.store.sandi.KeyRow
import com.rosyidputrar.taskify.core.store.sandi.SandiRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pesan galat yang siap ditampilkan apa adanya. */
class SandiUserException(
    message: String,
) : Exception(message)

sealed interface VaultStatus {
    data object Loading : VaultStatus

    /** Belum ada brankas di perangkat ini (mungkin ada di server tapi belum tersinkron). */
    data object NoVault : VaultStatus

    data class Locked(
        val key: KeyRow,
    ) : VaultStatus

    data class Unlocked(
        val key: KeyRow,
        val open: OpenVault,
    ) : VaultStatus
}

data class SandiItem(
    val id: String,
    val payload: ItemPayload,
    val createdAt: String,
    val updatedAt: String,
)

data class DecryptedItems(
    val items: List<SandiItem> = emptyList(),
    val failed: List<String> = emptyList(),
    val ready: Boolean = false,
)

data class TotpLogItem(
    val id: String,
    val createdAt: String,
    val entry: TotpLogEntry,
)

data class DecryptedVersion(
    val row: ConfigVersionRow,
    val payload: ConfigPayload,
)

data class DecryptedVersions(
    val versions: List<DecryptedVersion> = emptyList(),
    val failed: List<String> = emptyList(),
    val ready: Boolean = false,
)

/** Hasil penggantian kunci: kunci pemulihan BARU wajib ditampilkan ke pengguna. */
data class RotationDone(
    val recoveryKey: String,
    val result: RekeyResult,
    val confirmed: Boolean,
)

/**
 * Semua alur brankas Sandi (padanan SandiPage + sandi-data + vault-guard webapp):
 * buat (setelah memastikan server belum punya brankas), buka (master password / perangkat
 * diingat), pulihkan, ganti master password / kunci pemulihan (dengan prasyarat & menunggu
 * jawaban server), serta baca-tulis item, riwayat TOTP, dan versi konfigurasi terenkripsi.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SandiService(
    private val repo: SandiRepository,
    private val configs: ConfigRepository,
    val session: SandiSession,
    private val trust: TrustStore,
    private val deviceAuth: DeviceAuthenticator,
    private val server: VaultServer?,
    private val database: TaskifyDatabase,
    private val users: UserIdProvider,
    private val prefs: SandiPrefs,
    private val scope: CoroutineScope,
) {
    private val key: StateFlow<KeyRow?> = repo.watchKey().stateIn(scope, SharingStarted.Eagerly, null)
    private val keyLoaded = repo.watchKey().map { true }.stateIn(scope, SharingStarted.Eagerly, false)

    /** Pengawas drift jam TOTP; hidup hanya selama brankas terbuka. */
    private var clockJob: Job? = null

    init {
        // Kunci diganti di perangkat lain → DEK yang terbuka di sini sudah usang.
        scope.launch { key.collect { session.onKeyChanged(it?.record?.wrappedKey) } }
    }

    val status: Flow<VaultStatus> =
        combine(key, keyLoaded, session.vault) { k, loaded, open ->
            when {
                !loaded -> VaultStatus.Loading
                k == null -> VaultStatus.NoVault
                open != null && open.stamp == k.record.wrappedKey -> VaultStatus.Unlocked(k, open)
                else -> VaultStatus.Locked(k)
            }
        }

    val items: Flow<DecryptedItems> =
        session.vault.flatMapLatest { open ->
            if (open == null) {
                flowOf(DecryptedItems())
            } else {
                repo.watchItemRows().map { rows ->
                    withContext(Dispatchers.Default) {
                        val userId = users.require()
                        val ok = mutableListOf<SandiItem>()
                        val failed = mutableListOf<String>()
                        rows.forEach { r ->
                            runCatching { SandiCrypto.decryptItem(open.dek, userId, r.id, r.enc) }
                                .onSuccess { ok += SandiItem(r.id, it, r.createdAt, r.updatedAt) }
                                .onFailure { failed += r.id }
                        }
                        DecryptedItems(ok, failed, true)
                    }
                }
            }
        }

    /** Riwayat kode TOTP; baris dari kunci lama dilewati (hilang sendiri karena retensi). */
    val totpLog: Flow<List<TotpLogItem>> =
        session.vault.flatMapLatest { open ->
            if (open == null) {
                flowOf(emptyList())
            } else {
                repo.watchTotpLogRows().map { rows ->
                    withContext(Dispatchers.Default) {
                        val userId = users.require()
                        rows.mapNotNull { r ->
                            runCatching {
                                TotpLogItem(
                                    r.id,
                                    r.createdAt,
                                    SandiCrypto.decryptTotpLog(open.dek, userId, r.id, r.enc),
                                )
                            }.getOrNull()
                        }
                    }
                }
            }
        }

    val rejectedKeyCreation = repo.watchRejectedKeyCreation()
    val rejectedRotation = repo.watchRejectedRotation()
    val staleWrites = repo.watchStaleWrites()

    /** Waktu terkoreksi untuk TOTP (selisih jam perangkat vs server). */
    fun totpNow(): Long = System.currentTimeMillis() + prefs.clockOffsetMs

    val clockOffsetMs: Long get() = prefs.clockOffsetMs

    // ================================================================== buat & buka

    /** Buat brankas pertama: SERVER harus memastikan belum ada brankas (bukan database lokal). */
    suspend fun createVault(password: String): String {
        val state = server?.keyState() ?: RemoteKeyState.Unreachable
        if (state != RemoteKeyState.None) throw SandiUserException(REMOTE_KEY_MESSAGE.getValue(state))
        val userId = users.require()
        val vault = withContext(Dispatchers.Default) { SandiCrypto.createVault(password, userId) }
        val keyId =
            try {
                repo.createKey(vault.record)
            } catch (e: Exception) {
                vault.dek.destroy()
                throw SandiUserException(e.message ?: "Brankas tidak bisa dibuat.")
            }
        // Tunggu server menerima record kunci SEBELUM ada item yang ditulis dengan kunci ini.
        val deadline = System.currentTimeMillis() + 15_000
        while (true) {
            if (repo.keyRejection(keyId).first) {
                // Baris kunci yang ditolak server HARUS dibuang: kalau dibiarkan, statusnya menjadi
                // "Locked" dengan kunci yang tidak dikenal server, sehingga item yang ditulis
                // ditolak (23V03) dan pembuatan brankas berikutnya gagal karena masih ada kunci.
                repo.deleteKey(keyId)
                repo.dismissRejectedKeyCreation(keyId)
                vault.dek.destroy()
                throw SandiUserException(KEY_REJECTED_MESSAGE)
            }
            if (!repo.opPending("pw_keys", keyId) || System.currentTimeMillis() >= deadline) break
            delay(400)
        }
        session.unlock(vault.dek, vault.record.wrappedKey)
        afterUnlock()
        return vault.recoveryKey
    }

    /** Hasil membuka brankas dengan master password. */
    sealed interface UnlockOutcome {
        data object WrongPassword : UnlockOutcome

        /** [rememberNote]: hasil "ingat perangkat" (null = tidak diminta). */
        data class Unlocked(
            val rememberNote: String?,
        ) : UnlockOutcome
    }

    suspend fun unlock(
        password: String,
        remember: Boolean,
    ): UnlockOutcome {
        val k = key.value ?: repo.getKey() ?: throw SandiUserException("Brankas belum tersinkron ke perangkat ini.")
        val dek =
            withContext(Dispatchers.Default) { SandiCrypto.unlockWithPassword(k.record, password, users.require()) }
                ?: return UnlockOutcome.WrongPassword
        session.unlock(dek, k.record.wrappedKey)
        afterUnlock()
        return UnlockOutcome.Unlocked(if (remember) rememberDevice(dek, k.record.wrappedKey) else null)
    }

    /** Bungkus DEK dengan kunci Keystore yang hanya terbuka setelah verifikasi pemilik HP. */
    private suspend fun rememberDevice(
        dek: com.rosyidputrar.taskify.core.domain.sandi.Dek,
        stamp: String,
    ): String =
        try {
            if (trust.remember(dek, stamp, deviceAuth)) {
                "Perangkat ini diingat 30 hari — buka berikutnya cukup dengan sidik jari/kunci layar."
            } else {
                "Perangkat tidak diingat: verifikasi dibatalkan."
            }
        } catch (e: DeviceAuthException) {
            "Perangkat tidak diingat: ${e.message}"
        }

    /**
     * Buka tanpa master password bila perangkat ini diingat, kuncinya masih berlaku, dan pemilik HP
     * lolos verifikasi. false = tidak diingat / dibatalkan.
     * @throws DeviceAuthException bila verifikasi gagal atau kunci perangkat sudah gugur.
     */
    suspend fun unlockTrusted(): Boolean {
        val k = key.value ?: repo.getKey() ?: return false
        val dek = trust.load(k.record.wrappedKey, deviceAuth) ?: return false
        session.unlock(dek, k.record.wrappedKey)
        afterUnlock()
        return true
    }

    /** HP punya kunci layar → "ingat perangkat" bisa dipakai. */
    fun trustAvailable(): Boolean = trust.available()

    fun trustMeta() = trust.meta()

    fun forgetDevice() = trust.forget()

    private fun afterUnlock() {
        scope.launch {
            purgeExpiredTotpLog()
            refreshClockOffset()
        }
        // Jam HP bisa bergeser (zona waktu/NTP) selama brankas dibiarkan terbuka. Sampel ulang
        // tiap 6 jam supaya kode TOTP tidak meleset tanpa pengguna menutup-buka brankas.
        clockJob?.cancel()
        clockJob =
            scope.launch {
                while (session.vault.value != null) {
                    delay(TOTP_CLOCK_REFRESH_MS)
                    refreshClockOffset()
                    purgeExpiredTotpLog()
                }
            }
    }

    private suspend fun refreshClockOffset() {
        try {
            server?.clockSample()?.let { (serverMs, sent, received) ->
                Totp.offsetFromSample(serverMs, sent, received)?.let { prefs.clockOffsetMs = it }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Taskify", "Sandi: sampel jam TOTP gagal", e)
        }
    }

    private suspend fun purgeExpiredTotpLog() {
        try {
            repo.purgeTotpLog(Dates.millisToIso(System.currentTimeMillis() - TOTP_LOG_RETENTION_DAYS * 86_400_000L))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Taskify", "Sandi: pembersihan riwayat TOTP gagal", e)
        }
    }

    fun lock() {
        clockJob?.cancel()
        clockJob = null
        session.lock()
    }

    /** Keluar akun: kunci & lupakan perangkat. */
    fun wipe() {
        session.lock()
        trust.forget()
    }

    // ================================================================== ganti kunci

    suspend fun changePassword(
        old: String,
        new: String,
    ) = rotate("Master password lama salah.") { r, u -> SandiCrypto.changePassword(r, old, new, u) }

    suspend fun rotateRecoveryKey(password: String) =
        rotate("Master password salah.") { r, u -> SandiCrypto.rotateRecoveryKey(r, password, u) }

    /** Lupa master password: kunci pemulihan + master password baru. */
    suspend fun recover(
        recoveryKey: String,
        newPassword: String,
    ) = rotate(
        "Kunci pemulihan salah. Periksa lagi (huruf O/0 dan I/1 boleh tertukar).",
    ) { r, u -> SandiCrypto.resetPasswordWithRecovery(r, recoveryKey, newPassword, u) }

    // ------------------------------------------------- D-11: baris yang akan tertinggal

    /** Baris yang tidak bisa dibuka dengan kunci saat ini — akan hilang permanen bila rotasi dilanjutkan. */
    data class RotationAtRisk(
        val items: Int,
        val log: Int,
        val configs: Int,
    ) {
        val total: Int get() = items + log + configs
    }

    /** Hitung baris yang tertinggal dengan DEK sesi saat ini (brankas sudah terbuka). */
    suspend fun rotationAtRisk(): RotationAtRisk = rotationAtRiskWith(session.require().dek)

    /**
     * Hitung baris yang tertinggal untuk alur pemulihan (brankas terkunci): DEK lama diturunkan
     * dari kunci pemulihan yang dimasukkan. null = kunci pemulihan salah (rotasi tidak jalan).
     */
    suspend fun rotationAtRiskWithRecoveryKey(recoveryKey: String): RotationAtRisk? {
        val k = repo.getKey() ?: return null
        val userId = users.require()
        val dek = SandiCrypto.unlockWithRecoveryKey(k.record, recoveryKey, userId) ?: return null
        return try {
            rotationAtRiskWith(dek)
        } finally {
            dek.destroy()
        }
    }

    private suspend fun rotationAtRiskWith(dek: Dek): RotationAtRisk =
        withContext(Dispatchers.Default) {
            val userId = users.require()
            val items = countUndecryptable(repo.watchItemRows().first()) { r -> SandiCrypto.decryptItem(dek, userId, r.id, r.enc) }
            // Seluruh riwayat, bukan sampel halaman: rotasi menulis ulang semua baris, jadi baris
            // yang tak terbaca di luar sampel tetap harus dilaporkan sebagai "akan hilang".
            val log = countUndecryptable(repo.allTotpLogRows()) { r -> SandiCrypto.decryptTotpLog(dek, userId, r.id, r.enc) }
            var atRiskConfigs = 0
            for (f in configs.watchFiles().first()) {
                atRiskConfigs +=
                    countUndecryptable(
                        configs.watchVersions(f.id).first(),
                    ) { r -> SandiCrypto.decryptConfig(dek, userId, f.id, r.id, r.enc) }
            }
            RotationAtRisk(items, log, atRiskConfigs)
        }

    private suspend fun rotate(
        wrongMessage: String,
        compute: (KeyRecord, String) -> RewrittenVault?,
    ): RotationDone {
        val k = repo.getKey() ?: throw SandiUserException("Brankas belum tersinkron ke perangkat ini.")
        // 1. Prasyarat — gagal di sini = tidak ada yang berubah.
        val status = database.syncStatus.first()
        val probe =
            RotationProbe(
                connected = status.connected,
                hasSynced = status.hasSynced == true,
                downloading = status.downloading,
                pendingUploads = database.pendingUploadCount(),
                remoteWrappedKey = server?.wrappedKey() ?: UNREACHABLE,
            )
        rotationBlocker(probe, k.record.wrappedKey)?.let { throw SandiUserException(it.message) }
        val userId = users.require()
        val vault = withContext(Dispatchers.Default) { compute(k.record, userId) } ?: throw SandiUserException(wrongMessage)

        // 2. Tulis lokal dalam satu transaksi (diunggah atomik).
        val since = Timestamps.nowIso()
        val previous = k.record
        var rewritten = false
        var finalised = false
        session.rekeying = true
        try {
            val result = withContext(Dispatchers.Default) { repo.rekey(k.id, vault) }
            rewritten = true
            session.unlock(vault.dek, vault.record.wrappedKey)

            // 3. Tunggu jawaban server (maks. 30 dtk). DEK lama BELUM dimusnahkan: bila server
            // menolak (atau jawabannya belum datang), nasib rotasi diputuskan pengawas di latar
            // yang bisa rollback — bukan dengan meninggalkan kunci baru tanpa konfirmasi.
            val deadline = System.currentTimeMillis() + 30_000
            var confirmed = false
            while (true) {
                val (rejected, code) = repo.keyRejection(k.id, since)
                if (rejected) handleRotationRejection(k.id, previous, vault, since, code)
                if (!repo.opPending("pw_keys", k.id)) {
                    val (late, lateCode) = repo.keyRejection(k.id, since)
                    if (late) handleRotationRejection(k.id, previous, vault, since, lateCode)
                    confirmed = true
                    break
                }
                if (System.currentTimeMillis() >= deadline) break
                delay(400)
            }
            if (confirmed) {
                finalised = true
                trust.forget() // DEK lama tidak berlaku lagi di perangkat mana pun
                vault.previousDek.destroy()
            } else {
                // Server belum menjawab: jangan musnahkan DEK lama. Pengawas akan merapikan
                // (finalisasi bila diterima, rollback bila ditolak).
                superviseRotation(k.id, previous, vault, since)
            }
            return RotationDone(vault.recoveryKey, result, confirmed)
        } catch (e: kotlinx.coroutines.CancellationException) {
            // ViewModel dibersihkan saat menunggu: jangan rollback buta (server mungkin sudah
            // menerima). Serahkan keputusan ke pengawas, lalu teruskan pembatalan.
            if (rewritten && !finalised) superviseRotation(k.id, previous, vault, since)
            throw e
        } catch (e: Throwable) {
            // Galat tak terduga setelah tulisan lokal: pengawas memutuskan berdasarkan jawaban server.
            if (rewritten && !finalised) superviseRotation(k.id, previous, vault, since)
            throw e
        } finally {
            session.rekeying = false
        }
    }

    /**
     * Pengawas pasca-rotasi (dipakai saat timeout/pembatalan/galat): menunggu jawaban server sampai
     * 10 menit, lalu finalisasi (diterima) atau rollback (ditolak). Rollback dijalankan di
     * [kotlinx.coroutines.NonCancellable] supaya tidak ikut batal bersama scope pemanggil.
     */
    private fun superviseRotation(
        keyId: String,
        previous: KeyRecord,
        vault: RewrittenVault,
        since: String,
    ) {
        scope.launch {
            try {
                val deadline = System.currentTimeMillis() + 10 * 60_000
                while (true) {
                    val (rejected, _) = repo.keyRejection(keyId, since)
                    if (rejected) {
                        finishLateRejection(keyId, previous, vault, since)
                        return@launch
                    }
                    if (!repo.opPending("pw_keys", keyId)) {
                        // `uploadData` menulis upload_errors LALU menghapus antrean. Penolakan bisa
                        // muncul di antara dua pembacaan ini; baca ulang sebelum memusnahkan DEK.
                        val (late, _) = repo.keyRejection(keyId, since)
                        if (late) {
                            finishLateRejection(keyId, previous, vault, since)
                        } else {
                            trust.forget()
                            vault.previousDek.destroy()
                        }
                        return@launch
                    }
                    if (System.currentTimeMillis() >= deadline) return@launch
                    delay(1_000)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("Taskify", "Sandi: pengawas rotasi berhenti karena galat", e)
            }
        }
    }

    /** Penolakan datang setelah proses utama berhenti: rollback; banner disisakan bila gagal. */
    private suspend fun finishLateRejection(
        keyId: String,
        previous: KeyRecord,
        vault: RewrittenVault,
        since: String,
    ) {
        withContext(kotlinx.coroutines.NonCancellable) {
            val rolledBack = runCatching { rollbackRotation(keyId, previous, vault) }.isSuccess
            // Bila rollback gagal, JANGAN hapus banner: pengguna perlu tahu langkah pemulihan.
            if (rolledBack) {
                repo.dismissRejectedRotation(since)
            } else {
                android.util.Log.e("Taskify", "Sandi: rollback rotasi gagal; kunci lokal mungkin tidak sinkron")
            }
            session.lock()
        }
    }

    /**
     * Kembalikan brankas ke record kunci LAMA dan enkripsi ulang semua baris dengan DEK lama.
     * Dipakai bila server menolak rotasi; tanpa ini lokal memakai kunci baru sementara server
     * memakai kunci lama, dan master password lama tidak bisa membuka apa pun.
     *
     * `rotated_from` sengaja diisi ref kunci LAMA (bukan kunci baru yang sedang dibatalkan):
     * server membandingkannya dengan kunci yang masih berlaku di sana (23V01), jadi rollback
     * tidak ditolak hanya karena arah rotasinya dibalik.
     */
    private suspend fun rollbackRotation(
        keyId: String,
        previous: KeyRecord,
        vault: RewrittenVault,
    ) {
        val back =
            RewrittenVault(
                record = previous,
                dek = vault.previousDek,
                recoveryKey = "",
                previousDek = vault.dek,
                previousWrappedKey = vault.record.wrappedKey,
            )
        repo.rekey(keyId, back, rotatedFromRef = SandiCrypto.keyRef(previous.wrappedKey))
        // Setelah dienkripsi ulang, DEK baru tidak dipakai lagi oleh baris mana pun.
        vault.dek.destroy()
    }

    /** Server menolak rotasi: batalkan lokal, kunci sesi, lalu beri pesan yang bisa ditindaklanjuti. */
    private suspend fun handleRotationRejection(
        keyId: String,
        previous: KeyRecord,
        vault: RewrittenVault,
        since: String,
        code: String?,
    ): Nothing {
        val rolledBack = runCatching { rollbackRotation(keyId, previous, vault) }.isSuccess
        // Setelah rollback, error milik rotasi (dan error hasil rollback) tidak boleh tertinggal
        // sebagai banner "kunci sudah diganti di perangkat lain".
        repo.dismissRejectedRotation(since)
        session.lock()
        throw SandiUserException(
            if (rolledBack) {
                rotationRejectedMessage(code)
            } else {
                "Server menolak penggantian kunci dan pembatalan otomatis gagal. Jangan menambah item baru; " +
                    "buka brankas lalu pulihkan dengan kunci pemulihan (${code ?: "tanpa kode"})."
            },
        )
    }

    // ================================================================== item & TOTP

    /**
     * Kunci harus sama dengan yang dipakai saat mengenkripsi DAN rotasi tidak sedang berjalan.
     * Tanpa ini, baris bisa ditulis dengan DEK lama tepat setelah `pw_keys` menjadi kunci baru
     * (jendela antara commit rekey dan `session.unlock`) → baris permanen tak terbaca.
     */
    private fun requireStableKey(dek: Dek) {
        if (session.rekeying) throw SandiUserException("Kunci brankas sedang diganti. Coba lagi sebentar lagi.")
        session.require(dek)
    }

    suspend fun saveItem(
        payload: ItemPayload,
        id: String? = null,
    ): String {
        val open = session.require()
        val userId = users.require()
        val itemId = id ?: repo.newId()
        val enc = withContext(Dispatchers.Default) { SandiCrypto.encryptItem(open.dek, userId, itemId, payload, open.ref) }
        requireStableKey(open.dek)
        if (id == null) repo.insertItem(itemId, enc) else repo.updateItem(itemId, enc)
        return itemId
    }

    /** Hasil impor: jumlah yang ditambahkan / diperbarui + judul item yang terlalu besar untuk server. */
    data class ImportResult(
        val added: Int,
        val tooLarge: List<String>,
        val updated: Int = 0,
    )

    /**
     * Impor: semua item dienkripsi dulu, lalu ditulis dalam SATU transaksi (tidak ada impor
     * setengah jadi). [attach] = item lama (id → isi baru, mis. dipasangi kunci 2FA). Item yang hasil
     * enkripsinya melebihi batas server ([SandiCrypto.MAX_ITEM_ENC], mis. catatan sangat panjang)
     * dilewati — kalau ditulis, server akan menolaknya.
     */
    suspend fun importItems(
        payloads: List<ItemPayload>,
        attach: List<Pair<String, ItemPayload>> = emptyList(),
    ): ImportResult {
        val open = session.require()
        val userId = users.require()
        val (inserts, updates) =
            withContext(Dispatchers.Default) {
                val ins =
                    payloads.map { p ->
                        val id = repo.newId()
                        Triple(id, SandiCrypto.encryptItem(open.dek, userId, id, p, open.ref), p.title)
                    }
                val upd = attach.map { (id, p) -> Triple(id, SandiCrypto.encryptItem(open.dek, userId, id, p, open.ref), p.title) }
                ins to upd
            }
        val fits = { t: Triple<String, String, String> -> t.second.length <= SandiCrypto.MAX_ITEM_ENC }
        val (insOk, insBig) = inserts.partition(fits)
        val (updOk, updBig) = updates.partition(fits)
        requireStableKey(open.dek) // kunci tidak berganti / terkunci selama enkripsi
        repo.applyImport(insOk.map { it.first to it.second }, updOk.map { it.first to it.second })
        return ImportResult(insOk.size, (insBig + updBig).map { it.third }, updOk.size)
    }

    suspend fun removeItem(id: String) = repo.removeItem(id)

    suspend fun restoreItem(id: String) = repo.restoreItem(id)

    /** Catat pemakaian kode (saat disalin). Tidak menyentuh item. */
    suspend fun recordTotpUse(
        itemId: String,
        name: String,
        code: String,
    ) {
        val open = session.require()
        val rowId = repo.newId()
        val enc =
            SandiCrypto.encryptTotpLog(
                open.dek,
                users.require(),
                rowId,
                TotpLogEntry(itemId, name, code, Timestamps.nowIso()),
                open.ref,
            )
        requireStableKey(open.dek)
        repo.insertTotpLog(rowId, enc)
    }

    suspend fun deleteTotpLog(id: String) = repo.deleteTotpLog(id)

    suspend fun clearTotpLog() = repo.clearTotpLog()

    // ================================================================== ekspor

    /**
     * Cek ulang master password sebelum isi brankas diekspor sebagai teks biasa (brankas yang sudah
     * terbuka — mis. lewat sidik jari — tidak cukup). Tidak mengubah sesi: DEK hasil pengecekan
     * langsung dihancurkan. false = sandi salah.
     */
    suspend fun verifyMaster(password: String): Boolean {
        val open = session.require()
        val k = key.value ?: repo.getKey() ?: throw SandiUserException("Brankas belum tersinkron ke perangkat ini.")
        if (k.record.wrappedKey != open.stamp) throw SandiUserException("Kunci brankas baru diganti. Buka brankas lagi lalu ulangi.")
        val dek = withContext(Dispatchers.Default) { SandiCrypto.unlockWithPassword(k.record, password, users.require()) } ?: return false
        dek.destroy()
        return true
    }

    suspend fun dismissRejectedKeyCreation() = repo.dismissRejectedKeyCreation()

    suspend fun dismissRejectedRotation() = repo.dismissRejectedRotation()

    suspend fun dismissStaleWrites() = repo.dismissStaleWrites()

    // ================================================================== konfigurasi

    fun versions(fileId: String): Flow<DecryptedVersions> =
        session.vault.flatMapLatest { open ->
            if (open == null) {
                flowOf(DecryptedVersions())
            } else {
                configs.watchVersions(fileId).map { rows ->
                    withContext(Dispatchers.Default) {
                        val userId = users.require()
                        val ok = mutableListOf<DecryptedVersion>()
                        val failed = mutableListOf<String>()
                        rows.forEach { r ->
                            runCatching { SandiCrypto.decryptConfig(open.dek, userId, fileId, r.id, r.enc) }
                                .onSuccess {
                                    ok +=
                                        DecryptedVersion(r, it)
                                }.onFailure { failed += r.id }
                        }
                        DecryptedVersions(ok, failed, true)
                    }
                }
            }
        }

    suspend fun createConfigFile(
        name: String,
        format: ConfigFormat,
        environment: String,
        projectId: String?,
        text: String,
        note: String,
    ): String {
        val open = session.require()
        val userId = users.require()
        return configs.createFile(name, format, environment, projectId) { fileId, versionId ->
            requireStableKey(open.dek)
            SandiCrypto.encryptConfig(open.dek, userId, fileId, versionId, ConfigPayload(text, note.trim()), open.ref)
        }
    }

    suspend fun saveConfigVersion(
        fileId: String,
        text: String,
        note: String,
    ): String {
        val open = session.require()
        val userId = users.require()
        return configs.saveVersion(fileId) { versionId ->
            requireStableKey(open.dek)
            SandiCrypto.encryptConfig(open.dek, userId, fileId, versionId, ConfigPayload(text, note.trim()), open.ref)
        }
    }
}

/** D-11: hitung baris yang gagal dibuka ([decrypt] melempar) — predikat yang sama dipakai probe rotasi. */
internal fun <T> countUndecryptable(
    rows: List<T>,
    decrypt: (T) -> Any?,
): Int = rows.count { runCatching { decrypt(it) }.isFailure }
