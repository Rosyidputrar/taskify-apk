package com.rosyidputrar.taskify.feature.vps

import com.rosyidputrar.taskify.core.data.vps.VpsRepository
import com.rosyidputrar.taskify.core.domain.vps.SshTarget
import com.rosyidputrar.taskify.core.domain.vps.VpsHost
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Validasi klien untuk detail SSH — harus sepakat dengan `vps-hosts` di server. */
class SshTargetValidationTest {

    @Test
    fun `alamat kosong ditolak`() {
        assertEquals(SshField.Address, validateSshTarget("", "22", "ubuntu")?.field)
    }

    @Test
    fun `alamat dengan spasi atau garis miring ditolak`() {
        assertEquals(SshField.Address, validateSshTarget("1.2.3.4 /x", "22", "ubuntu")?.field)
    }

    @Test
    fun `ip, ipv6, dan nama domain diterima`() {
        assertNull(validateSshTarget("203.0.113.10", "22", "ubuntu"))
        assertNull(validateSshTarget("2001:db8::1", "2222", "root"))
        assertNull(validateSshTarget("vps.domain.id", "22", "deploy_1"))
    }

    @Test
    fun `port di luar rentang atau bukan angka ditolak`() {
        assertEquals(SshField.Port, validateSshTarget("1.2.3.4", "0", "ubuntu")?.field)
        assertEquals(SshField.Port, validateSshTarget("1.2.3.4", "65536", "ubuntu")?.field)
        assertEquals(SshField.Port, validateSshTarget("1.2.3.4", "", "ubuntu")?.field)
    }

    @Test
    fun `pengguna dengan karakter aneh ditolak`() {
        assertEquals(SshField.User, validateSshTarget("1.2.3.4", "22", "root;rm")?.field)
        assertEquals(SshField.User, validateSshTarget("1.2.3.4", "22", "")?.field)
    }

    @Test
    fun `perintah authorized_keys memuat kunci dan izin yang benar`() {
        val key = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5 taskify-h1"
        assertEquals(
            "mkdir -p ~/.ssh && chmod 700 ~/.ssh && " +
                "echo '$key' >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys",
            authorizedKeysCommand(key),
        )
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SshSettingsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val host = VpsHost(id = "h1", name = "tes", intervalS = 60)

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(
        hosts: List<VpsHost> = listOf(host),
        admin: FakeVpsAdmin = FakeVpsAdmin(),
        publicKey: String? = "ssh-ed25519 AAA taskify-h1",
    ): Pair<SshSettingsViewModel, FakeVpsCache> {
        val cache = FakeVpsCache(hosts)
        val repo = VpsRepository(FakeVpsRemote(hosts = hosts), cache)
        return SshSettingsViewModel(repo, admin, { publicKey }, "h1") to cache
    }

    @Test
    fun `memuat host tanpa ssh mengisi port default dan kunci perangkat`() = runTest(dispatcher) {
        val (vm, _) = vm()
        advanceUntilIdle()
        val ui = vm.ui.first()
        assertEquals("", ui.address)
        assertEquals("22", ui.port)
        assertEquals("tes", ui.hostName)
        assertEquals("ssh-ed25519 AAA taskify-h1", ui.publicKey)
        assertFalse(ui.configured)
    }

    @Test
    fun `host yang sudah punya ssh terisi dan bisa dihapus`() = runTest(dispatcher) {
        val configured = host.copy(ssh = SshTarget(host = "1.2.3.4", user = "ubuntu", port = 2222))
        val admin = FakeVpsAdmin()
        val (vm, _) = vm(hosts = listOf(configured), admin = admin)
        advanceUntilIdle()

        vm.ui.first().let {
            assertEquals("1.2.3.4", it.address)
            assertEquals("ubuntu", it.user)
            assertEquals("2222", it.port)
            assertTrue(it.configured)
        }

        vm.clearSsh()
        advanceUntilIdle()
        assertTrue(admin.clearedSsh)
        assertEquals("", vm.ui.first().address)
        assertFalse(vm.ui.first().configured)
    }

    @Test
    fun `simpan mengirim SshTarget, menyegarkan cache, dan menandai saved`() = runTest(dispatcher) {
        val admin = FakeVpsAdmin()
        val (vm, cache) = vm(admin = admin)
        advanceUntilIdle()

        vm.setAddress(" 203.0.113.10 ")
        vm.setUser(" ubuntu ")
        vm.setPort("2222")
        vm.save()
        advanceUntilIdle()

        assertEquals(SshTarget(host = "203.0.113.10", user = "ubuntu", port = 2222), admin.updatedSsh)
        assertTrue(vm.ui.first().saved)
        // Daun: cache disegarkan supaya tombol terminal tidak perlu tunggu refresh berikutnya.
        assertTrue(cache.putHostsCalls >= 1)
    }

    @Test
    fun `simpan dengan data tidak sah tidak memanggil server`() = runTest(dispatcher) {
        val admin = FakeVpsAdmin()
        val (vm, _) = vm(admin = admin)
        advanceUntilIdle()

        vm.setAddress("")
        vm.save()
        advanceUntilIdle()

        assertNull(admin.updatedSsh)
        assertEquals(SshField.Address, vm.ui.first().fieldError?.field)
        assertFalse(vm.ui.first().saved)
    }

    @Test
    fun `galat server muncul sebagai pesan, layar tidak menutup`() = runTest(dispatcher) {
        val (vm, _) = vm(admin = FakeVpsAdmin(failWith = "Server menolak permintaan."))
        advanceUntilIdle()

        vm.setAddress("1.2.3.4")
        vm.setUser("ubuntu")
        vm.save()
        advanceUntilIdle()

        val ui = vm.ui.first()
        assertFalse(ui.saved)
        assertEquals("Server menolak permintaan.", ui.error)
    }

    @Test
    fun `port hanya menerima angka dan maksimal lima digit`() = runTest(dispatcher) {
        val (vm, _) = vm()
        advanceUntilIdle()
        vm.setPort("a2b2c2")
        assertEquals("222", vm.ui.first().port)
        vm.setPort("123456")
        assertEquals("12345", vm.ui.first().port)
    }

    @Test
    fun `keystore gagal tidak menghalangi pengisian alamat`() = runTest(dispatcher) {
        val (vm, _) = vm(publicKey = null)
        advanceUntilIdle()
        assertEquals("", vm.ui.first().publicKey)
        assertFalse(vm.ui.first().loading)
    }

    /** Host bisa saja baru dihapus di perangkat lain; layar tidak boleh macet di "memuat". */
    @Test
    fun `host tidak ditemukan tetap membuka layar`() = runTest(dispatcher) {
        val (vm, _) = vm(hosts = emptyList())
        advanceUntilIdle()
        val ui = vm.ui.first()
        assertFalse(ui.loading)
        assertEquals("", ui.hostName)
        assertEquals("22", ui.port)
    }
}
