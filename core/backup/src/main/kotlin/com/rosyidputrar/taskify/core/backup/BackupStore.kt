package com.rosyidputrar.taskify.core.backup

import android.content.Context
import androidx.core.content.edit
import com.rosyidputrar.taskify.core.domain.backup.BackupKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class BackupFrequency(val days: Long, val label: String) { Daily(1, "Harian"), Weekly(7, "Mingguan") }

data class BackupState(
    /** Akun Google yang memberi izin; null = belum terhubung. */
    val account: String? = null,
    /** Sandi backup sudah diatur → backup otomatis menyala. */
    val enabled: Boolean = false,
    val frequency: BackupFrequency = BackupFrequency.Daily,
    val wifiOnly: Boolean = true,
    /** Terakhir kali Drive dipastikan memuat data terbaru (termasuk "tidak ada perubahan"). */
    val lastSuccessMs: Long? = null,
    val lastSizeBytes: Long = 0,
    val problem: BackupProblem? = null,
)

/** Pembungkus rahasia kecil dengan Android Keystore (diisi dari modul app). */
interface KeyBox {
    fun seal(plain: ByteArray): String
    /** null = tidak bisa dibuka lagi. */
    fun open(sealed: String): ByteArray?
    fun destroy()
}

/** Pengaturan & status backup di HP ini. Tidak disinkronkan; dihapus saat keluar akun. */
class BackupStore(context: Context, private val box: KeyBox) {
    private val prefs = context.getSharedPreferences("taskify_backup", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<BackupState> = _state.asStateFlow()

    private fun read() = BackupState(
        account = prefs.getString(ACCOUNT, null),
        enabled = prefs.contains(KEY),
        frequency = BackupFrequency.entries.firstOrNull { it.name == prefs.getString(FREQUENCY, null) } ?: BackupFrequency.Daily,
        wifiOnly = prefs.getBoolean(WIFI, true),
        lastSuccessMs = prefs.getLong(LAST_AT, 0).takeIf { it > 0 },
        lastSizeBytes = prefs.getLong(LAST_SIZE, 0),
        problem = prefs.getString(PROBLEM, null)?.let { n -> BackupProblem.entries.firstOrNull { it.name == n } },
    )

    private fun edit(block: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit { block() }
        _state.value = read()
    }

    /**
     * Pengaturan ini milik satu akun Taskify ([owner] = sidiknya). Sesi bisa berakhir tanpa tombol
     * Keluar lalu akun LAIN masuk; datanya tidak boleh terkirim ke Drive pemilik sebelumnya.
     */
    fun belongsTo(owner: String): Boolean = prefs.getString(OWNER, null).let { it == null || it == owner }

    /** Akun lain = Drive lain: riwayat unggahan yang lama tidak berlaku. */
    fun setAccount(email: String, owner: String) = edit {
        if (!belongsTo(owner)) clear()
        putString(OWNER, owner)
        if (email != prefs.getString(ACCOUNT, null)) { remove(LAST_AT); remove(LAST_SIZE); remove(LAST_FILE); remove(LAST_DIGEST) }
        putString(ACCOUNT, email)
        remove(PROBLEM)
    }

    /** Sandi baru: isi yang sama pun harus diunggah ulang dengan sandi itu. */
    fun setKey(key: BackupKey) {
        val raw = key.export()
        val sealed = try { box.seal(raw) } finally { raw.fill(0) }
        edit { putString(KEY, sealed); remove(LAST_DIGEST); remove(PROBLEM) }
    }

    fun key(): BackupKey? {
        val raw = prefs.getString(KEY, null)?.let(box::open) ?: return null
        return try { BackupKey.import(raw) } finally { raw.fill(0) }
    }

    fun setFrequency(value: BackupFrequency) = edit { putString(FREQUENCY, value.name) }
    fun setWifiOnly(value: Boolean) = edit { putBoolean(WIFI, value) }

    val lastFileId: String? get() = prefs.getString(LAST_FILE, null)
    val lastDigest: String? get() = prefs.getString(LAST_DIGEST, null)

    fun uploaded(fileId: String, digest: String, size: Long, at: Long) = edit {
        putString(LAST_FILE, fileId); putString(LAST_DIGEST, digest); putLong(LAST_SIZE, size); putLong(LAST_AT, at); remove(PROBLEM)
    }

    fun unchanged(at: Long) = edit { putLong(LAST_AT, at); remove(PROBLEM) }

    fun failed(problem: BackupProblem) = edit { putString(PROBLEM, problem.name) }

    fun clear() {
        edit { clear() }
        box.destroy()
    }

    private companion object {
        const val OWNER = "owner"
        const val ACCOUNT = "account"
        const val KEY = "key"
        const val FREQUENCY = "frequency"
        const val WIFI = "wifi_only"
        const val LAST_AT = "last_at"
        const val LAST_SIZE = "last_size"
        const val LAST_FILE = "last_file"
        const val LAST_DIGEST = "last_digest"
        const val PROBLEM = "problem"
    }
}
