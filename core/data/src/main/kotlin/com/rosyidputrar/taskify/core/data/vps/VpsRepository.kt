package com.rosyidputrar.taskify.core.data.vps

import com.rosyidputrar.taskify.core.domain.vps.VpsHost
import com.rosyidputrar.taskify.core.domain.vps.VpsRange
import com.rosyidputrar.taskify.core.domain.vps.VpsSample
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * Satu-satunya pintu data modul Server untuk lapisan tampilan.
 *
 * Aturan yang dijaga di sini, bukan di ViewModel:
 *
 * - **Cache dulu, jaringan kemudian.** Kegagalan jaringan tidak boleh mengosongkan apa pun;
 *   yang berubah hanya `Result` yang dikembalikan.
 * - **Menulis cache hanya setelah data jaringan lengkap.** Tidak ada setengah deret tersimpan.
 * - **`latest` boleh gagal diam-diam.** Kartu daftar memakai titik terakhir cache; angka yang
 *   sedikit basi lebih berguna daripada kartu kosong (docs bagian 4.3).
 */
class VpsRepository(
    private val remote: VpsRemote,
    private val cache: VpsCacheStore,
    private val clock: () -> Instant = { Instant.now() },
) {
    fun hosts(): Flow<List<VpsHost>> = cache.hosts()

    fun series(hostId: String, range: VpsRange): Flow<CachedSeries> = cache.series(hostId, range)

    suspend fun refreshHosts(): Result<Unit> = runCatching {
        cache.putHosts(remote.hosts())
    }

    suspend fun refreshSeries(hostId: String, range: VpsRange): Result<Unit> = runCatching {
        val now = clock()
        cache.putSeries(hostId, range, remote.series(hostId, range, now), now)
    }

    /** Sampel terakhir; null bila host belum pernah mengirim ATAU jaringan gagal. */
    suspend fun latest(hostId: String): VpsSample? = runCatching { remote.latest(hostId) }.getOrNull()

    suspend fun clear() = cache.clear()
}
