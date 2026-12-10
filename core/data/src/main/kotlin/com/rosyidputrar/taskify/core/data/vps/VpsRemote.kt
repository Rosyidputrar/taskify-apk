package com.rosyidputrar.taskify.core.data.vps

import com.rosyidputrar.taskify.core.domain.vps.SshTarget
import com.rosyidputrar.taskify.core.domain.vps.VpsAlertConfig
import com.rosyidputrar.taskify.core.domain.vps.VpsHost
import com.rosyidputrar.taskify.core.domain.vps.VpsRange
import com.rosyidputrar.taskify.core.domain.vps.VpsSample
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** Galat data VPS dengan pesan yang sudah bisa ditampilkan ke pengguna. */
class VpsException(message: String, val code: String? = null, cause: Throwable? = null) :
    Exception(message, cause)

/** Apakah galat ini karena perangkat sedang offline (bukan karena server menolak)? */
val Throwable.isOffline: Boolean
    get() = this is IOException || cause is IOException

/** Pesan siap tampil; sengaja tidak pernah menampilkan stack trace atau URL. */
fun Throwable.vpsMessage(): String = when {
    this is VpsException -> message ?: "Terjadi kesalahan."
    isOffline -> "Butuh koneksi internet."
    else -> "Gagal memuat data server."
}

/**
 * Baca-saja ke Postgrest. Dipisah dari [VpsAdmin] karena keduanya punya sifat berbeda:
 * pembacaan boleh gagal dan tetap menampilkan cache, penulisan tidak.
 */
interface VpsRemote {
    suspend fun hosts(): List<VpsHost>

    /** Rata-rata per ember dari RPC `vps_series`; [now] menentukan jendela waktu. */
    suspend fun series(hostId: String, range: VpsRange, now: Instant = Instant.now()): List<VpsSample>

    /** Sampel terakhir untuk kartu daftar; null = belum pernah mengirim. */
    suspend fun latest(hostId: String): VpsSample?
}

/** Masukan pembuatan host; [pubkey] opsional supaya perintah pasang bisa sekali tempel. */
data class NewHost(
    val name: String,
    val intervalS: Int,
    val alerts: VpsAlertConfig,
    val ssh: SshTarget? = null,
    val pubkey: String? = null,
    val deviceId: String? = null,
)

data class CreatedHost(val host: VpsHost, val token: String, val installCommand: String?)

data class RotatedToken(val token: String, val installCommand: String?)

/** Jalur tulis lewat Edge Function `vps-hosts` (token hanya ada di respons create/rotate). */
interface VpsAdmin {
    suspend fun create(input: NewHost): CreatedHost
    suspend fun rotate(hostId: String): RotatedToken
    suspend fun update(
        hostId: String,
        name: String? = null,
        intervalS: Int? = null,
        alerts: VpsAlertConfig? = null,
        /** `true` mengirim `ssh: null` (menghapus), `false` membiarkan. */
        clearSsh: Boolean = false,
        ssh: SshTarget? = null,
    ): VpsHost
    suspend fun delete(hostId: String)
    suspend fun registerKey(hostId: String, deviceId: String, pubkey: String)
}

/** Deret tersimpan beserta waktu pengambilan, untuk label "data 12 dtk lalu". */
data class CachedSeries(val points: List<VpsSample>, val savedAt: Instant?)

/**
 * Cache lokal: DataStore, bukan SQLite. Satu host satu rentang = ≤240 titik × ±40 byte ≈ 9 KB;
 * 10 host × 4 rentang ≈ 360 KB. Tidak ada query yang dibutuhkan — hanya "ambil semua, gambar".
 */
interface VpsCacheStore {
    fun hosts(): Flow<List<VpsHost>>
    fun series(hostId: String, range: VpsRange): Flow<CachedSeries>
    suspend fun putHosts(hosts: List<VpsHost>)
    suspend fun putSeries(hostId: String, range: VpsRange, points: List<VpsSample>, savedAt: Instant)
    suspend fun clear()
}
