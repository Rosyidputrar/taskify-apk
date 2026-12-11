package com.rosyidputrar.taskify.feature.vps

import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosyidputrar.taskify.core.data.vps.VpsAdmin
import com.rosyidputrar.taskify.core.data.vps.VpsRepository
import com.rosyidputrar.taskify.core.data.vps.vpsMessage
import com.rosyidputrar.taskify.core.domain.vps.SshTarget
import com.rosyidputrar.taskify.core.ssh.SshCredentials
import com.rosyidputrar.taskify.core.ssh.SshErrors
import com.rosyidputrar.taskify.core.ssh.SshKeyStore
import com.rosyidputrar.taskify.core.ssh.SshKeys
import com.rosyidputrar.taskify.core.ssh.SshSession
import com.rosyidputrar.taskify.core.ssh.SshSessionListener
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TerminalStatus { Connecting, Connected, Closed, Failed }

data class TerminalUi(
    val hostName: String = "",
    val address: String = "",
    val status: TerminalStatus = TerminalStatus.Connecting,
    val error: String? = null,
    /** Pesan asli dari pustaka SSH; ditampilkan kecil di bawah galat supaya bisa dilaporkan. */
    val errorDetail: String? = null,
    /** Fingerprint yang baru dipin pada sesi ini (TOFU pertama), untuk ditampilkan sekali. */
    val pinnedFingerprint: String? = null,
    val latencyMs: Long? = null,
)

/**
 * Terminal: satu sesi SSH per layar.
 *
 * Kunci privat dibuat di perangkat (Keystore) dan tidak pernah dikirim ke server; yang dikirim
 * hanya **kunci publik** (lewat installer) dan **fingerprint host** setelah koneksi pertama.
 *
 * Output dialirkan sebagai byte, bukan String: urutan escape ANSI bisa terpotong di tengah
 * karakter UTF-8 kalau di-decode per potongan.
 */
class TerminalViewModel(
    private val context: android.content.Context,
    private val repository: VpsRepository,
    private val admin: VpsAdmin,
    private val keyStore: SshKeyStore,
    private val hostId: String,
) : ViewModel() {

    private val state = MutableStateFlow(TerminalUi())
    val ui: StateFlow<TerminalUi> = state

    private val _output = MutableSharedFlow<ByteArray>(extraBufferCapacity = 64)
    val output: SharedFlow<ByteArray> = _output

    private var session: SshSession? = null
    private var target: SshTarget? = null
    private var cols = 80
    private var rows = 24
    private var retries = 0
    private var closedByUser = false

    init {
        viewModelScope.launch {
            val host = repository.hosts().first().firstOrNull { it.id == hostId }
            val ssh = host?.ssh
            state.update {
                it.copy(
                    hostName = host?.name.orEmpty(),
                    address = ssh?.let { s -> "${s.user}@${s.host}:${s.port}" }.orEmpty(),
                )
            }
            if (ssh == null) {
                state.update {
                    it.copy(status = TerminalStatus.Failed, error = "Detail SSH belum diisi untuk server ini.")
                }
                return@launch
            }
            target = ssh
            connect()
        }
    }

    /** Dipanggil layar setelah WebView siap; ukuran awal menentukan PTY. */
    fun start(size: Pair<Int, Int>) {
        cols = size.first
        rows = size.second
        if (session == null) connect()
    }

    private fun connect() {
        val ssh = target ?: return
        state.update { it.copy(status = TerminalStatus.Connecting, error = null) }
        viewModelScope.launch {
            val key = runCatching { keyStore.keyFor(hostId) }.getOrElse { t ->
                state.update { it.copy(status = TerminalStatus.Failed, error = "Kunci perangkat tidak bisa dibaca.") }
                return@launch
            }
            val blob = SshKeys.publicKeyBlob(key.publicKey)
            if (blob == null) {
                state.update { it.copy(status = TerminalStatus.Failed, error = "Kunci publik perangkat rusak.") }
                return@launch
            }
            val listener = object : SshSessionListener {
                override fun onOutput(bytes: ByteArray) {
                    _output.tryEmit(bytes)
                }

                override fun onFirstUseHostKey(fingerprint: String) {
                    // Disimpan di server supaya perangkat lain menolak kunci yang berbeda,
                    // bukan hanya perangkat yang kebetulan menyambung pertama.
                    viewModelScope.launch {
                        admin.update(hostId, ssh = ssh.copy(hostKey = fingerprint))
                    }
                    state.update { it.copy(pinnedFingerprint = fingerprint) }
                }

                override fun onClosed(message: String?) {
                    state.update {
                        it.copy(
                            status = if (message == null) TerminalStatus.Closed else TerminalStatus.Failed,
                            error = message ?: it.error,
                        )
                    }
                    // Putus mendadak (jaringan pindah, VPS reboot): coba lagi dengan jeda
                    // bertambah, maksimal 3 kali. Putus karena pengguna tidak diulang.
                    if (!closedByUser && message != null && retries < 3) {
                        retries++
                        viewModelScope.launch {
                            kotlinx.coroutines.delay(1_500L * retries)
                            connect()
                        }
                    }
                }
            }
            val started = System.currentTimeMillis()
            val s = SshSession(
                target = ssh,
                credentials = SshCredentials.Key(key.privateKey, blob),
                pinnedHostKey = ssh.hostKey,
                listener = listener,
            )
            session = s
            runCatching { s.connect(cols, rows) }
                .onSuccess {
                    retries = 0
                    state.update {
                        it.copy(status = TerminalStatus.Connected, latencyMs = System.currentTimeMillis() - started)
                    }
                    TerminalService.start(context, state.value.hostName)
                    TerminalSessions.register { disconnect() }
                    // Sesi dipulihkan, bukan dibuat baru: `-A` menempel ke sesi yang sudah ada
                    // sehingga proses yang sedang berjalan (mis. apt upgrade) tidak ikut mati.
                    s.write("tmux new -A -s taskify\r".toByteArray())
                }
                .onFailure { t ->
                    // Pesan pustaka disimpan apa adanya: tanpa ini, satu-satunya cara mengetahui
                    // sebab kegagalan adalah membongkar logcat di perangkat.
                    android.util.Log.w("TaskifyVps", "koneksi SSH gagal", t)
                    state.update {
                        it.copy(
                            status = TerminalStatus.Failed,
                            error = SshErrors.message(t),
                            errorDetail = t.javaClass.simpleName + ": " + (t.message ?: "tanpa pesan"),
                        )
                    }
                }
        }
    }

    /** Ketikan dari WebView (base64 supaya byte apa pun selamat melewati jembatan JS). */
    fun input(base64: String) {
        val bytes = runCatching { Base64.decode(base64, Base64.NO_WRAP) }.getOrNull() ?: return
        session?.write(bytes)
    }

    /** Tombol tambahan (ESC/TAB/panah/^C) mengirim escape sequence yang sama dengan terminal. */
    fun send(text: String) = session?.write(text.toByteArray())

    fun resize(cols: Int, rows: Int) {
        this.cols = cols
        this.rows = rows
        session?.resize(cols, rows)
    }

    fun reconnect() {
        closedByUser = false
        retries = 0
        session?.disconnect()
        session = null
        connect()
    }

    fun disconnect() {
        closedByUser = true
        session?.disconnect()
        session = null
        TerminalSessions.clear()
        TerminalService.stop(context)
        state.update { it.copy(status = TerminalStatus.Closed) }
    }

    override fun onCleared() {
        closedByUser = true
        session?.disconnect()
        session = null
        TerminalSessions.clear()
        TerminalService.stop(context)
    }
}
