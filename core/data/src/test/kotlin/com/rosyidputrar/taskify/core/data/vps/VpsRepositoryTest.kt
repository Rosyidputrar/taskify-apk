package com.rosyidputrar.taskify.core.data.vps

import com.rosyidputrar.taskify.core.domain.vps.VpsHost
import com.rosyidputrar.taskify.core.domain.vps.VpsRange
import com.rosyidputrar.taskify.core.domain.vps.VpsSample
import java.io.IOException
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

/**
 * Kontrak repository: cache dulu, jaringan kemudian, dan kegagalan jaringan tidak boleh
 * mengosongkan apa pun. Semua diuji dengan fake — tidak ada jaringan, tidak ada Android.
 */
class VpsRepositoryTest {
    private val now = Instant.parse("2026-12-10T07:02:00Z")

    private val host = VpsHost(id = "h1", name = "vps-jakarta", intervalS = 60, lastSeenAt = now)

    private class FakeRemote(
        var hostList: List<VpsHost> = emptyList(),
        var series: List<VpsSample> = emptyList(),
        var latest: VpsSample? = null,
        var failHosts: Boolean = false,
        var failSeries: Boolean = false,
        var failLatest: Boolean = false,
    ) : VpsRemote {
        var lastWindow: Pair<Instant, Instant>? = null
        override suspend fun hosts(): List<VpsHost> {
            if (failHosts) throw IOException("offline")
            return hostList
        }

        override suspend fun series(hostId: String, range: VpsRange, now: Instant): List<VpsSample> {
            if (failSeries) throw IOException("offline")
            lastWindow = range.window(now)
            return series
        }

        override suspend fun latest(hostId: String): VpsSample? {
            if (failLatest) throw IOException("offline")
            return latest
        }
    }

    private class FakeCache : VpsCacheStore {
        val hosts = MutableStateFlow<List<VpsHost>>(emptyList())
        private val series = mutableMapOf<String, MutableStateFlow<CachedSeries>>()
        var cleared = false

        private fun key(hostId: String, range: VpsRange) = "$hostId:${range.name}"

        override fun hosts(): Flow<List<VpsHost>> = hosts

        override fun series(hostId: String, range: VpsRange): Flow<CachedSeries> =
            series.getOrPut(key(hostId, range)) { MutableStateFlow(CachedSeries(emptyList(), null)) }

        override suspend fun putHosts(hosts: List<VpsHost>) {
            this.hosts.value = hosts
        }

        override suspend fun putSeries(
            hostId: String,
            range: VpsRange,
            points: List<VpsSample>,
            savedAt: Instant,
        ) {
            series.getOrPut(key(hostId, range)) { MutableStateFlow(CachedSeries(emptyList(), null)) }
                .value = CachedSeries(points, savedAt)
        }

        override suspend fun clear() {
            cleared = true
            hosts.value = emptyList()
            series.values.forEach { it.value = CachedSeries(emptyList(), null) }
        }
    }

    @Test
    fun refreshWritesHostsToCache() = runTest {
        val remote = FakeRemote(hostList = listOf(host))
        val cache = FakeCache()
        val repo = VpsRepository(remote, cache) { now }

        assertTrue(repo.refreshHosts().isSuccess)
        assertEquals(listOf(host), repo.hosts().first())
    }

    @Test
    fun failedRefreshKeepsPreviousCache() = runTest {
        val cache = FakeCache()
        cache.putHosts(listOf(host))
        val repo = VpsRepository(FakeRemote(failHosts = true), cache) { now }

        val result = repo.refreshHosts()
        assertTrue(result.isFailure)
        assertEquals("Butuh koneksi internet.", result.exceptionOrNull()?.vpsMessage())
        // Data lama tetap ada: layar tidak boleh kosong hanya karena jaringan mati.
        assertEquals(listOf(host), repo.hosts().first())
    }

    @Test
    fun refreshSeriesStoresPointsWithFetchTime() = runTest {
        val points = listOf(
            VpsSample(ts = now.minusSeconds(60), cpuPct = 10.0),
            VpsSample(ts = now, cpuPct = 20.0),
        )
        val remote = FakeRemote(series = points)
        val cache = FakeCache()
        val repo = VpsRepository(remote, cache) { now }

        assertTrue(repo.refreshSeries("h1", VpsRange.Hour).isSuccess)
        val cached = repo.series("h1", VpsRange.Hour).first()
        assertEquals(points, cached.points)
        assertEquals(now, cached.savedAt)
        // Jendela yang diminta harus jendela rentang itu, bukan "sekarang minus sesuatu".
        assertEquals(VpsRange.Hour.window(now), remote.lastWindow)
    }

    @Test
    fun failedSeriesRefreshKeepsOldPoints() = runTest {
        val cache = FakeCache()
        val old = listOf(VpsSample(ts = now.minusSeconds(120), cpuPct = 5.0))
        cache.putSeries("h1", VpsRange.Day, old, now.minusSeconds(60))
        val repo = VpsRepository(FakeRemote(failSeries = true), cache) { now }

        assertTrue(repo.refreshSeries("h1", VpsRange.Day).isFailure)
        assertEquals(old, repo.series("h1", VpsRange.Day).first().points)
    }

    @Test
    fun latestSwallowsFailureInsteadOfCrashingTheCard() = runTest {
        val repo = VpsRepository(FakeRemote(failLatest = true), FakeCache()) { now }
        assertNull(repo.latest("h1"))
    }

    @Test
    fun clearRemovesEverything() = runTest {
        val cache = FakeCache()
        cache.putHosts(listOf(host))
        val repo = VpsRepository(FakeRemote(), cache) { now }

        repo.clear()
        assertTrue(cache.cleared)
        assertTrue(repo.hosts().first().isEmpty())
    }

    @Test
    fun unknownHostIsNotAnException() = runTest {
        val repo = VpsRepository(FakeRemote(), FakeCache()) { now }
        assertTrue(repo.series("tidak-ada", VpsRange.Week).first().points.isEmpty())
        assertNull(repo.latest("tidak-ada"))
    }
}
