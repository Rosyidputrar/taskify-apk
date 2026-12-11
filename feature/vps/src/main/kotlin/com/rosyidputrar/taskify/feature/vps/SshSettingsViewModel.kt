package com.rosyidputrar.taskify.feature.vps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosyidputrar.taskify.core.data.vps.VpsAdmin
import com.rosyidputrar.taskify.core.data.vps.VpsRepository
import com.rosyidputrar.taskify.core.data.vps.vpsMessage
import com.rosyidputrar.taskify.core.domain.vps.SshTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Kolom yang bermasalah, supaya layar bisa menandai kotak yang salah, bukan hanya banner. */
enum class SshField { Address, Port, User }

data class SshFieldError(val field: SshField, val message: String)

/**
 * Aturan yang sama dengan `vps-hosts` di server. Divalidasi di klien supaya pengguna melihat
 * kesalahannya sebelum menekan Simpan; server tetap memeriksa ulang karena klien tidak dipercaya.
 */
internal fun validateSshTarget(address: String, port: String, user: String): SshFieldError? {
    val a = address.trim()
    if (a.isEmpty()) return SshFieldError(SshField.Address, "Alamat VPS wajib diisi.")
    if (!Regex("^[A-Za-z0-9._:-]{1,255}$").matches(a)) {
        return SshFieldError(SshField.Address, "Hanya huruf, angka, titik, titik dua, dan strip.")
    }
    val p = port.trim().toIntOrNull()
    if (p == null || p !in 1..65535) return SshFieldError(SshField.Port, "Port harus 1–65535.")
    val u = user.trim()
    if (u.isEmpty()) return SshFieldError(SshField.User, "Nama pengguna wajib diisi.")
    if (!Regex("^[A-Za-z0-9._-]{1,64}$").matches(u)) {
        return SshFieldError(SshField.User, "Hanya huruf, angka, titik, garis bawah, dan strip.")
    }
    return null
}

/** Perintah sekali tempel untuk mendaftarkan kunci perangkat ini di VPS. */
internal fun authorizedKeysCommand(publicKey: String): String =
    "mkdir -p ~/.ssh && chmod 700 ~/.ssh && " +
        "echo '$publicKey' >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys"

data class SshSettingsUi(
    val loading: Boolean = true,
    val hostName: String = "",
    val address: String = "",
    val port: String = "22",
    val user: String = "",
    /** Kunci publik perangkat untuk host ini; kosong = belum bisa dibuat. */
    val publicKey: String = "",
    /** Sebab teknis kunci gagal dibuat — ditampilkan apa adanya supaya bisa dilaporkan. */
    val keyError: String? = null,
    /** Sudah pernah disimpan: tombol hapus pengaturan ditampilkan. */
    val configured: Boolean = false,
    val saving: Boolean = false,
    val clearing: Boolean = false,
    val error: String? = null,
    val fieldError: SshFieldError? = null,
    /** true = berhasil disimpan; layar boleh menutup. */
    val saved: Boolean = false,
) {
    val keyCommand: String get() = authorizedKeysCommand(publicKey)
}

/**
 * Isi detail SSH satu host + kunci publik perangkat.
 *
 * Kunci privat tidak pernah meninggalkan perangkat: yang ditampilkan di sini hanya kunci publik,
 * dan yang dikirim ke server hanya `SshTarget` (host/port/user) — bukan kunci apa pun.
 */
class SshSettingsViewModel(
    private val repository: VpsRepository,
    private val admin: VpsAdmin,
    /** Kunci publik perangkat; lambda supaya ViewModel bisa diuji tanpa AndroidKeyStore. */
    private val publicKeyFor: (String) -> String?,
    private val hostId: String,
) : ViewModel() {

    private val state = MutableStateFlow(SshSettingsUi())
    val ui: StateFlow<SshSettingsUi> = state

    init {
        viewModelScope.launch {
            val host = repository.hosts().first().firstOrNull { it.id == hostId }
            state.update {
                it.copy(
                    loading = false,
                    hostName = host?.name.orEmpty(),
                    address = host?.ssh?.host.orEmpty(),
                    port = (host?.ssh?.port ?: 22).toString(),
                    user = host?.ssh?.user.orEmpty(),
                    configured = host?.ssh != null,
                )
            }
            loadKey()
        }
    }

    /**
     * Ambil (atau buat) kunci perangkat. Dipisah supaya bisa dicoba ulang tanpa meninggalkan
     * layar: Keystore kadang gagal sesaat (mis. tepat setelah boot atau saat kunci sedang dibuat
     * proses lain), dan membuat pengguna keluar-masuk layar bukan solusi.
     */
    fun retryKey() {
        viewModelScope.launch { loadKey() }
    }

    private suspend fun loadKey() {
        // Keystore bisa gagal (perangkat tanpa secure lock, Keystore rusak). Layar tetap bisa
        // dibuka untuk mengisi alamat; hanya kartu kunci yang tidak tersedia.
        val attempt = runCatching { publicKeyFor(hostId) }
        attempt.exceptionOrNull()?.let {
            android.util.Log.w("TaskifyVps", "kunci perangkat gagal dibuat", it)
        }
        val key = attempt.getOrNull().orEmpty()
        val keyError = attempt.exceptionOrNull()?.let { t ->
            t.javaClass.simpleName + ": " + (t.message ?: "tanpa pesan")
        }
        state.update { it.copy(publicKey = key, keyError = keyError) }
    }

    fun setAddress(value: String) = state.update {
        it.copy(address = value, fieldError = it.fieldError.takeIf { e -> e?.field != SshField.Address })
    }

    fun setPort(value: String) = state.update {
        // Hanya angka: kolom port dengan huruf tidak pernah sah di server.
        it.copy(port = value.filter(Char::isDigit).take(5), fieldError = it.fieldError.takeIf { e -> e?.field != SshField.Port })
    }

    fun setUser(value: String) = state.update {
        it.copy(user = value, fieldError = it.fieldError.takeIf { e -> e?.field != SshField.User })
    }

    fun dismissError() = state.update { it.copy(error = null) }

    fun save() {
        val current = state.value
        if (current.saving) return
        val problem = validateSshTarget(current.address, current.port, current.user)
        if (problem != null) {
            state.update { it.copy(fieldError = problem) }
            return
        }
        state.update { it.copy(saving = true, fieldError = null, error = null) }
        viewModelScope.launch {
            runCatching {
                admin.update(
                    hostId = hostId,
                    ssh = SshTarget(
                        host = current.address.trim(),
                        user = current.user.trim(),
                        port = current.port.trim().toInt(),
                    ),
                )
            }.onSuccess {
                // Cache daftar/detail masih memegang host tanpa SSH; tanpa ini, terminal tetap
                // menolak dibuka walau server sudah menerima pengaturannya.
                runCatching { repository.refreshHosts() }
                state.update { it.copy(saving = false, configured = true, saved = true) }
            }.onFailure { t ->
                state.update { it.copy(saving = false, error = t.vpsMessage()) }
            }
        }
    }

    fun clearSsh() {
        val current = state.value
        if (current.clearing) return
        state.update { it.copy(clearing = true, error = null) }
        viewModelScope.launch {
            runCatching { admin.update(hostId = hostId, clearSsh = true) }
                .onSuccess {
                    runCatching { repository.refreshHosts() }
                    state.update {
                        it.copy(clearing = false, configured = false, address = "", port = "22", user = "")
                    }
                }
                .onFailure { t ->
                    state.update { it.copy(clearing = false, error = t.vpsMessage()) }
                }
        }
    }
}
