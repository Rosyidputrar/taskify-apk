package com.rosyidputrar.taskify.feature.vps

import com.rosyidputrar.taskify.core.data.vps.CachedSeries
import com.rosyidputrar.taskify.core.data.vps.VpsCacheStore
import com.rosyidputrar.taskify.core.data.vps.VpsRemote
import com.rosyidputrar.taskify.core.data.vps.VpsRepository
import com.rosyidputrar.taskify.core.domain.vps.VpsHost
import com.rosyidputrar.taskify.core.domain.vps.VpsRange
import com.rosyidputrar.taskify.core.domain.vps.VpsSample
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Sorotan crosshair di [VpsDetailViewModel]: indeks selalu sah terhadap deret yang sedang
 * tampil, hilang saat deret kosong atau rentang berganti, dan tetap menunjuk **waktu** yang
 * sama setelah deret bergeser.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VpsDetailScrubTest {

    private val dispatcher = StandardTestDispatcher()
    private val now = Instant.parse("2026-12-11T07:00:00Z")
    private val host = VpsHost(id = "h1", name = "tes", intervalS = 60, lastSeenAt = now)

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private class FakeRemote(var points: List<VpsSample>) : VpsRemote {
        override suspend fun hosts() = emptyList<VpsHost>()
        override suspend fun series(hostId: String, range: VpsRange, now: Instant) = points
        override suspend fun latest(hostId: String) = null
    }

    private class FakeCache(
        initialHosts: List<VpsHost>,
        initialSeries: List<VpsSample>,
    ) : VpsCacheStore {
        private val hosts = MutableStateFlow(initialHosts)
        private val series = MutableStateFlow(CachedSeries(initialSeries, null))

        fun emit(points: List<VpsSample>) {
            series.value = CachedSeries(points, null)
        }

        override fun hosts(): Flow<List<VpsHost>> = hosts
        override fun series(hostId: String, range: VpsRange): Flow<CachedSeries> = series
        override suspend fun putHosts(hosts: List<VpsHost>) {
            this.hosts.value = hosts
        }
        override suspend fun putSeries(
            hostId: String,
            range: VpsRange,
            points: List<VpsSample>,
            savedAt: Instant,
        ) {
            series.value = CachedSeries(points, savedAt)
        }
        override suspend fun clear() = Unit
    }

    /** n titik, 1 menit terpisah, terbaru = [now]. */
    private fun series(n: Int) = (0 until n).map { i ->
        VpsSample(ts = now.minusSeconds(((n - 1 - i) * 60).toLong()), cpuPct = 10.0 + i)
    }

    private fun viewModel(points: List<VpsSample>, cache: FakeCache? = null): VpsDetailViewModel {
        val store = cache ?: FakeCache(listOf(host), points)
        return VpsDetailViewModel(VpsRepository(FakeRemote(points), store), hostId = "h1") { now }
    }

    @Test
    fun `sorotan di-clamp ke titik yang ada`() = runTest(dispatcher) {
        val vm = viewModel(series(10))
        advanceUntilIdle()
        vm.scrub(99)
        assertEquals(9, vm.ui.first()?.scrubAt)
        vm.scrub(-4)
        assertEquals(0, vm.ui.first()?.scrubAt)
    }

    @Test
    fun `lepas sorotan mengembalikan null`() = runTest(dispatcher) {
        val vm = viewModel(series(5))
        advanceUntilIdle()
        vm.scrub(2)
        assertEquals(2, vm.ui.first()?.scrubAt)
        vm.scrub(null)
        assertNull(vm.ui.first()?.scrubAt)
    }

    @Test
    fun `deret kosong tidak melempar dan tidak menyimpan sorotan`() = runTest(dispatcher) {
        val vm = viewModel(emptyList())
        advanceUntilIdle()
        vm.scrub(3)
        assertNull(vm.ui.first()?.scrubAt)
    }

    @Test
    fun `ganti rentang melepas sorotan`() = runTest(dispatcher) {
        val vm = viewModel(series(8))
        advanceUntilIdle()
        vm.scrub(4)
        vm.setRange(VpsRange.Week)
        assertNull(vm.ui.first()?.scrubAt)
    }

    @Test
    fun `sorotan mengikuti waktu titiknya saat deret bergeser`() = runTest(dispatcher) {
        val points = series(6)
        val cache = FakeCache(listOf(host), points)
        val vm = viewModel(points, cache)
        advanceUntilIdle()

        vm.scrub(2)
        val picked = vm.ui.first()!!.points[2].ts

        // Ember tertua keluar dari jendela, satu ember baru masuk: nomor indeks bergeser,
        // tetapi titik yang sedang dilihat pengguna harus tetap titik yang sama.
        cache.emit(points.drop(1) + VpsSample(ts = now.plusSeconds(60), cpuPct = 1.0))
        advanceUntilIdle()

        val ui = vm.ui.first()!!
        val at = ui.scrubAt
        assertEquals(picked, ui.points[at!!].ts)
    }

    @Test
    fun `sorotan dilepas bila titiknya hilang dari jendela`() = runTest(dispatcher) {
        val points = series(4)
        val cache = FakeCache(listOf(host), points)
        val vm = viewModel(points, cache)
        advanceUntilIdle()

        vm.scrub(0) // titik tertua
        // Seluruh ember lama diganti ember baru: titik yang dipilih tidak ada lagi.
        cache.emit(points.drop(3) + (0 until 3).map { VpsSample(ts = now.plusSeconds(60L * (it + 1)), cpuPct = 1.0) })
        advanceUntilIdle()

        assertNull(vm.ui.first()?.scrubAt)
    }
}
