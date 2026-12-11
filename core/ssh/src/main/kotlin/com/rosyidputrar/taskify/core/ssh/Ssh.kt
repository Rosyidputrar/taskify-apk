package com.rosyidputrar.taskify.core.ssh

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.Session
import com.rosyidputrar.taskify.core.domain.vps.SshTarget
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Kunci SSH perangkat: dibuat di sini, kunci privat tidak pernah meninggalkan perangkat.
 *
 * ECDSA P-256 dipilih karena tiga hal sekaligus: didukung JSch tanpa BouncyCastle (menghemat
 * ±8 MB APK), diterima OpenSSH modern, dan kuncinya pendek sehingga enak dibaca saat ditempel.
 */
/**
 * Kegagalan membuat/menyimpan kunci, dengan [stage] yang menyebut langkahnya
 * (`keygen`, `cipher`, `keystore`, `encrypt`). Tanpa stage, pesan "kunci gagal dibuat" tidak
 * memberi tahu apa pun saat dilaporkan dari perangkat.
 */
class SshKeyException(val stage: String, cause: Throwable) :
    Exception("$stage: ${cause.javaClass.simpleName}: ${cause.message}", cause)

object SshKeys {

    const val ALGORITHM = "ecdsa-sha2-nistp256"

    data class Generated(
        /** Satu baris OpenSSH: `ecdsa-sha2-nistp256 AAAA… komentar`. */
        val publicKey: String,
        /**
         * Kunci privat dalam format OpenSSH (`BEGIN OPENSSH PRIVATE KEY`) — format yang sama
         * dengan yang JSch sendiri tulis, supaya [JSch.addIdentity] pasti bisa membacanya.
         * WAJIB dienkripsi sebelum disimpan.
         */
        val privateKey: ByteArray,
    ) {
        override fun equals(other: Any?): Boolean = this === other
        override fun hashCode(): Int = System.identityHashCode(this)
    }

    fun generate(comment: String = "taskify"): Generated = generate(KeyPair.ECDSA, 256, comment)

    /**
     * ECDSA P-256 dulu (kunci kecil, cepat), lalu RSA 3072 sebagai cadangan.
     *
     * Cadangan ini bukan kemewahan: sebagian perangkat menolak `ECGenParameterSpec("secp256r1")`
     * di provider JCE-nya, dan kegagalan itu hanya terlihat saat dijalankan di HP. Kedua tipe
     * diterima `vps-hosts` (`isPubkey`), jadi VPS tidak peduli mana yang dipakai.
     */
    fun generateAny(comment: String): Generated {
        val ecdsa = runCatching { generate(KeyPair.ECDSA, 256, comment) }
        ecdsa.getOrNull()?.let { return it }
        return try {
            generate(KeyPair.RSA, 3072, comment)
        } catch (rsa: Exception) {
            // Galat ECDSA tetap dilampirkan: kalau RSA juga gagal, penyebab aslinya biasanya
            // di ECDSA, bukan di RSA.
            val cause = ecdsa.exceptionOrNull() ?: rsa
            throw SshKeyException("keygen", cause)
        }
    }

    private fun generate(type: Int, size: Int, comment: String): Generated {
        val jsch = JSch()
        val pair = KeyPair.genKeyPair(jsch, type, size)
        try {
            val pub = ByteArrayOutputStream().also { pair.writePublicKey(it, comment) }.toByteArray()
            val prv = ByteArrayOutputStream().also { pair.writePrivateKey(it) }.toByteArray()
            return Generated(publicKey = pub.decodeToString(), privateKey = prv)
        } finally {
            pair.dispose()
        }
    }

    /** Fingerprint OpenSSH: `SHA256:` + base64 tanpa padding dari blob kunci host. */
    fun fingerprint(keyBlob: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(keyBlob)
        return Base64.getEncoder().withoutPadding().encodeToString(digest)
    }

    /** Blob kunci publik dari baris OpenSSH (`ecdsa-sha2-nistp256 AAAA…`). */
    fun publicKeyBlob(openSshLine: String): ByteArray? = runCatching {
        val parts = openSshLine.trim().split(' ')
        require(parts.size >= 2)
        Base64.getDecoder().decode(parts[1])
    }.getOrNull()
}

/** Hasil pemeriksaan kunci host sebelum kredensial dikirim. */
sealed interface HostKeyDecision {
    /** Belum pernah tersambung: terima sekali, lalu simpan fingerprint-nya (TOFU). */
    data class FirstUse(val fingerprint: String) : HostKeyDecision

    /** Cocok dengan yang tersimpan. */
    data object Trusted : HostKeyDecision

    /** Berbeda dari yang tersimpan: blokir. Bisa server dipasang ulang, bisa MITM. */
    data class Mismatch(val expected: String, val presented: String) : HostKeyDecision
}

object KnownHosts {
    fun decide(pinned: String?, presented: String): HostKeyDecision = when {
        pinned.isNullOrBlank() -> HostKeyDecision.FirstUse(presented)
        pinned == presented -> HostKeyDecision.Trusted
        else -> HostKeyDecision.Mismatch(pinned, presented)
    }
}

/**
 * JSch memanggil ini **sebelum** autentikasi, jadi kunci yang berubah tidak pernah sampai
 * mengirim kunci privat atau kata sandi. `FirstUse` diterima di sini dan disimpan oleh
 * pemanggil hanya setelah sesi benar-benar tersambung — kalau tidak, percobaan yang gagal
 * akan mem-pin kunci yang belum terbukti.
 */
internal class PinnedHostKeys(
    private val pinned: String?,
    private val onFirstUse: (String) -> Unit,
) : HostKeyRepository {

    override fun check(host: String?, key: ByteArray?): Int {
        if (key == null) return HostKeyRepository.NOT_INCLUDED
        val presented = SshKeys.fingerprint(key)
        return when (val decision = KnownHosts.decide(pinned, presented)) {
            is HostKeyDecision.Trusted -> HostKeyRepository.OK
            is HostKeyDecision.FirstUse -> {
                onFirstUse(decision.fingerprint)
                HostKeyRepository.OK
            }
            is HostKeyDecision.Mismatch -> HostKeyRepository.CHANGED
        }
    }

    override fun add(host: HostKey?, ui: com.jcraft.jsch.UserInfo?) = Unit
    override fun remove(host: String?, type: String?) = Unit
    override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
    override fun getKnownHostsRepositoryID(): String = "taskify-pin"
    override fun getHostKey(): Array<HostKey> = emptyArray()
    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
}

/** Pesan galat siap tampil; tidak pernah memuat path, kunci, atau stack trace. */
object SshErrors {
    fun message(error: Throwable): String {
        if (error is HostKeyMismatch) {
            return "Kunci host VPS berubah. Koneksi diblokir sampai kamu memastikan servernya " +
                "memang dipasang ulang — bukan dibajak."
        }
        val text = (error.message ?: "").lowercase()
        return when {
            text.contains("auth fail") || text.contains("auth cancel") || text.contains("authfail") ->
                "Kunci ditolak VPS. Pastikan kunci publik perangkat ini ada di ~/.ssh/authorized_keys."
            text.contains("host key") -> "Kunci host VPS berubah. Koneksi diblokir."
            text.contains("timeout") || text.contains("timed out") -> "VPS tidak menjawab (timeout)."
            text.contains("refused") || text.contains("unknownhost") || text.contains("unknown host") ->
                "Tidak bisa menyambung ke VPS. Periksa alamat, port, dan firewall."
            text.contains("no route") || text.contains("network") -> "Tidak ada jaringan."
            text.contains("negotiation") ->
                "VPS dan aplikasi tidak menyepakati algoritma enkripsi. Kirim detail galat ke pengembang."
            text.contains("invalid privatekey") || text.contains("invalid private key") ->
                "Kunci perangkat tidak terbaca. Hapus pengaturan SSH lalu buat kunci baru."
            text.contains("reset") || text.contains("end of io stream") ->
                "VPS memutus koneksi saat handshake. Bisa jadi firewall atau batas koneksi."
            text.contains("channel") -> "Tersambung, tetapi terminal tidak bisa dibuka di VPS."
            else -> "Gagal menyambung ke VPS."
        }
    }
}

/** Dilempar saat pin tidak cocok; dipakai [SshErrors] untuk pesan yang tepat. */
class HostKeyMismatch(val expected: String, val presented: String) :
    IllegalStateException("host key changed")

/** Kredensial SSH. Kunci privat hanya hidup di memori setelah didekripsi. */
sealed interface SshCredentials {
    /** [privateKey] = format OpenSSH (`BEGIN OPENSSH PRIVATE KEY`). */
    data class Key(val privateKey: ByteArray, val publicKeyBlob: ByteArray) : SshCredentials {
        override fun equals(other: Any?): Boolean = this === other
        override fun hashCode(): Int = System.identityHashCode(this)
    }

    data class Password(val password: String) : SshCredentials
}

/** Peristiwa dari satu sesi shell; [closed] dengan pesan = putus tidak terduga. */
interface SshSessionListener {
    fun onOutput(bytes: ByteArray)
    fun onFirstUseHostKey(fingerprint: String) {}
    fun onClosed(message: String?) {}
}

/**
 * Satu sesi shell ke VPS. Semua pemanggilan JSch dibungkus `Dispatchers.IO` — koneksi bisa
 * memakan detik dan JSch memblokir thread pemanggil.
 */
class SshSession(
    private val target: SshTarget,
    private val credentials: SshCredentials,
    private val pinnedHostKey: String?,
    private val listener: SshSessionListener,
) {
    private var session: Session? = null
    private var channel: ChannelShell? = null

    val isConnected: Boolean get() = session?.isConnected == true

    suspend fun connect(cols: Int, rows: Int): Unit = withContext(Dispatchers.IO) {
        val jsch = JSch()
        if (credentials is SshCredentials.Key) {
            jsch.addIdentity("taskify", credentials.privateKey, credentials.publicKeyBlob, null)
        }
        val ssh = jsch.getSession(target.user, target.host, target.port)
        if (credentials is SshCredentials.Password) ssh.setPassword(credentials.password)
        ssh.setHostKeyRepository(PinnedHostKeys(pinnedHostKey) { listener.onFirstUseHostKey(it) })
        ssh.setConfig("StrictHostKeyChecking", "yes")
        ssh.setConfig("PreferredAuthentications", "publickey,password,keyboard-interactive")
        ssh.serverAliveInterval = 30_000
        ssh.serverAliveCountMax = 3
        try {
            ssh.connect(15_000)
        } catch (e: com.jcraft.jsch.JSchException) {
            // Pemeriksaan pin kadang hanya tampil sebagai pesan; petakan ke tipe yang jelas.
            if (e.message?.contains("HOST KEY", ignoreCase = true) == true) {
                throw HostKeyMismatch(pinnedHostKey.orEmpty(), "")
            }
            throw e
        }
        session = ssh

        val shell = ssh.openChannel("shell") as ChannelShell
        shell.setPtyType("xterm-256color")
        shell.setPtySize(cols, rows, 0, 0)
        channel = shell

        val input = shell.inputStream
        val output = shell.outputStream
        shell.connect(10_000)

        // Pembaca output berjalan sampai kanal tertutup; daemon agar tidak menahan proses.
        Thread({
            val buffer = ByteArray(8_192)
            try {
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read > 0) listener.onOutput(buffer.copyOf(read))
                }
            } catch (_: Exception) {
                // Kanal ditutup (keluar sesi, jaringan putus) — bukan galat aplikasi.
            } finally {
                listener.onClosed(if (ssh.isConnected) null else "Koneksi ke VPS terputus.")
            }
        }, "taskify-ssh-reader").apply { isDaemon = true }.start()
    }

    /** Menulis ketikan mentah (UTF-8) ke kanal. Aman dipanggil dari thread mana pun. */
    fun write(bytes: ByteArray) {
        runCatching {
            val out = channel?.outputStream ?: return
            synchronized(this) {
                out.write(bytes)
                out.flush()
            }
        }
    }

    fun resize(cols: Int, rows: Int) {
        runCatching { channel?.setPtySize(cols, rows, 0, 0) }
    }

    fun disconnect() {
        runCatching { channel?.disconnect() }
        runCatching { session?.disconnect() }
        channel = null
        session = null
    }

    companion object {
        /** Satu perintah, keluar begitu selesai — untuk snippet dan "periksa di terminal". */
        suspend fun execOnce(
            target: SshTarget,
            credentials: SshCredentials,
            pinnedHostKey: String?,
            command: String,
            timeoutMs: Int = 15_000,
        ): String = withContext(Dispatchers.IO) {
            val jsch = JSch()
            if (credentials is SshCredentials.Key) {
                jsch.addIdentity("taskify", credentials.privateKey, credentials.publicKeyBlob, null)
            }
            val ssh = jsch.getSession(target.user, target.host, target.port)
            if (credentials is SshCredentials.Password) ssh.setPassword(credentials.password)
            ssh.setHostKeyRepository(PinnedHostKeys(pinnedHostKey) {})
            ssh.setConfig("StrictHostKeyChecking", "yes")
            try {
                ssh.connect(timeoutMs)
                val exec = ssh.openChannel("exec") as ChannelExec
                exec.setCommand(command.toByteArray())
                val out = exec.inputStream
                val err = exec.errStream
                exec.connect(timeoutMs)
                val deadline = System.currentTimeMillis() + timeoutMs
                val text = StringBuilder()
                while (!exec.isClosed && System.currentTimeMillis() < deadline) {
                    while (out.available() > 0) text.append(out.readBytes().decodeToString())
                    while (err.available() > 0) text.append(err.readBytes().decodeToString())
                    Thread.sleep(50)
                }
                text.toString()
            } finally {
                runCatching { ssh.disconnect() }
            }
        }
    }
}
