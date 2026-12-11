package com.rosyidputrar.taskify.feature.vps

import com.rosyidputrar.taskify.core.data.vps.CachedSeries
import com.rosyidputrar.taskify.core.data.vps.NewHost
import com.rosyidputrar.taskify.core.data.vps.VpsAdmin
import com.rosyidputrar.taskify.core.data.vps.VpsException
import com.rosyidputrar.taskify.core.data.vps.VpsCacheStore
import com.rosyidputrar.taskify.core.data.vps.VpsRemote
import com.rosyidputrar.taskify.core.data.vps.VpsRepository
import com.rosyidputrar.taskify.core.domain.vps.SshTarget
import com.rosyidputrar.taskify.core.domain.vps.VpsAlertConfig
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

    /** Server palsu; tiap rentang boleh punya deret sendiri, seperti RPC sungguhan. */
    private class FakeRemote(
        private val points: List<VpsSample>,
        private val byRange: Map<VpsRange, List<VpsSample>> = emptyMap(),
    ) : VpsRemote {
        override suspend fun hosts() = emptyList<VpsHost>()
        override suspend fun series(hostId: String, range: VpsRange, now: Instant) =
            byRange[range] ?: points
        override suspend fun latest(hostId: String) = null
    }

    /** Satu deret per rentang, seperti cache sungguhan — bukan satu deret untuk semua rentang. */
    private class FakeCache(
        initialHosts: List<VpsHost>,
        private val initialSeries: List<VpsSample>,
    ) : VpsCacheStore {
        private val hosts = MutableStateFlow(initialHosts)
        // getOrPut, bukan `withDefault`: nilai default map tidak disimpan, jadi setiap akses
        // menghasilkan StateFlow baru dan emisi uji tidak pernah sampai ke ViewModel.
        private val flows = mutableMapOf<VpsRange, MutableStateFlow<CachedSeries>>()

        private fun flow(range: VpsRange) =
            flows.getOrPut(range) { MutableStateFlow(CachedSeries(initialSeries, null)) }

        fun emit(points: List<VpsSample>, range: VpsRange = VpsRange.Day) {
            flow(range).value = CachedSeries(points, null)
        }

        override fun hosts(): Flow<List<VpsHost>> = hosts
        override fun series(hostId: String, range: VpsRange): Flow<CachedSeries> = flow(range)
        override suspend fun putHosts(hosts: List<VpsHost>) {
            this.hosts.value = hosts
        }
        override suspend fun putSeries(
            hostId: String,
            range: VpsRange,
            points: List<VpsSample>,
            savedAt: Instant,
        ) {
            flow(range).value = CachedSeries(points, savedAt)
        }
        override suspend fun clear() = Unit
    }

    /** n titik, 1 menit terpisah, terbaru = [now]. */
    private fun series(n: Int) = (0 until n).map { i ->
        VpsSample(ts = now.minusSeconds(((n - 1 - i) * 60).toLong()), cpuPct = 10.0 + i)
    }

    private class FakeAdmin(private val fail: Boolean = false) : VpsAdmin {
        var deleted: String? = null
        override suspend fun create(input: NewHost) = error("tidak dipakai")
        override suspend fun rotate(hostId: String) = error("tidak dipakai")
        override suspend fun update(
            hostId: String,
            name: String?,
            intervalS: Int?,
            alerts: VpsAlertConfig?,
            clearSsh: Boolean,
            ssh: SshTarget?,
        ) = error("tidak dipakai")
        override suspend fun delete(hostId: String) {
            if (fail) throw VpsException("Server menolak permintaan.")
            deleted = hostId
        }
        override suspend fun registerKey(hostId: String, deviceId: String, pubkey: String) = Unit
    }

    private fun viewModel(
        points: List<VpsSample>,
        cache: FakeCache? = null,
        byRange: Map<VpsRange, List<VpsSample>> = emptyMap(),
        admin: VpsAdmin = FakeAdmin(),
    ): VpsDetailViewModel {
        val store = cache ?: FakeCache(listOf(host), points)
        return VpsDetailViewModel(
            VpsRepository(FakeRemote(points, byRange), store),
            admin,
            hostId = "h1",
        ) { now }
    }

    @Test
    fun `hapus host menandai deleted dan menyegarkan daftar`() = runTest(dispatcher) {
        val cache = FakeCache(listOf(host), series(3))
        val admin = FakeAdmin()
        val vm = viewModel(series(3), cache, admin = admin)
        advanceUntilIdle()

        vm.delete()
        advanceUntilIdle()

        assertEquals("h1", admin.deleted)
        assertEquals(true, vm.ui.first()?.deleted)
        assertEquals(false, vm.ui.first()?.deleting)
    }

    @Test
    fun `hapus gagal menampilkan galat, bukan menutup layar`() = runTest(dispatcher) {
        val vm = viewModel(series(3), admin = FakeAdmin(fail = true))
        advanceUntilIdle()

        vm.delete()
        advanceUntilIdle()

        val ui = vm.ui.first()!!
        assertEquals(false, ui.deleted)
        assertEquals(false, ui.deleting)
        assertEquals("Server menolak permintaan.", ui.error)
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
    fun `ganti rentang benar-benar berganti dan melepas sorotan`() = runTest(dispatcher) {
        val points = series(8)
        val cache = FakeCache(listOf(host), points)
        // Rentang lain punya deret berbeda; kalau layar tetap menampilkan deret lama,
        // bulan lalu akan terlihat seperti minggu ini.
        cache.emit(series(3), VpsRange.Week)
        val vm = viewModel(points, cache, mapOf(VpsRange.Week to series(3)))
        advanceUntilIdle()

        vm.scrub(4)
        vm.setRange(VpsRange.Week)
        advanceUntilIdle()

        val ui = vm.ui.first()!!
        assertEquals(VpsRange.Week, ui.range)
        assertEquals(3, ui.points.size)
        assertNull(ui.scrubAt)

        // Dan bisa kembali lagi: dulu emisi kedua tidak pernah sampai ke kolektor.
        vm.setRange(VpsRange.Day)
        advanceUntilIdle()
        assertEquals(VpsRange.Day, vm.ui.first()?.range)
        assertEquals(8, vm.ui.first()?.points?.size)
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
