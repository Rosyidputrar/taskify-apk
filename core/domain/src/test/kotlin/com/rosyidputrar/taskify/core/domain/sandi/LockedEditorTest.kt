package com.rosyidputrar.taskify.core.domain.sandi

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Brankas palsu. "Ciphertext" = payload tersimpan + nomor versi (enc berubah tiap simpan, seperti
 * aslinya karena IV acak). [hold] menahan simpan/lepas kunci berikutnya sampai dilepas — untuk
 * menguji balapan dengan kunci otomatis.
 */
private class FakePort : LockedPort {
    override val vaultOpen = MutableStateFlow(false)
    val rows = mutableMapOf<String, LockedPayload>()
    val versions = mutableMapOf<String, Int>()
    val plain = mutableMapOf<String, LockedPayload>()
    var corrupt = false
    var failSave = false
    var touches = 0
    var hold: CompletableDeferred<Unit>? = null

    fun put(id: String, payload: LockedPayload) {
        rows[id] = payload
        versions[id] = (versions[id] ?: 0) + 1
    }

    override suspend fun currentEnc(table: LockedTable, id: String) = rows[id]?.let { "enc:$id:${versions[id]}" }
    override suspend fun open(table: LockedTable, id: String, enc: String): LockedPayload {
        check(vaultOpen.value) { "terkunci" }
        if (corrupt) error("Kunci lain")
        return rows.getValue(id)
    }
    override suspend fun save(table: LockedTable, id: String, payload: LockedPayload) {
        hold?.await()
        check(vaultOpen.value) { "Brankas terkunci" }
        if (failSave) error("Gagal menulis")
        put(id, payload)
        plain.remove(id)
    }
    override suspend fun unlock(table: LockedTable, id: String, payload: LockedPayload) {
        hold?.await()
        rows.remove(id)
        plain[id] = payload
    }
    override fun touch() { touches++ }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LockedEditorTest {
    private val port = FakePort()
    private val revealed = mutableListOf<Pair<LockedPayload, Boolean>>()
    private val notices = mutableListOf<String>()
    private val plainWrites = mutableListOf<Map<String, Any?>>()
    private var concealed = 0
    private var reloaded = 0
    /** Isi editor palsu: dikosongkan saat disembunyikan, diisi saat dibuka. */
    private var body = LockedPayload("")

    private fun TestScope.editor(p: LockedPort? = port) = LockedEditor(
        LockedTable.Journal, p, backgroundScope,
        onReveal = { payload, restored -> revealed += payload to restored; body = payload },
        onConceal = { concealed++; body = LockedPayload("") },
        snapshot = { body },
        onNotice = { notices += it },
        onUnlockedElsewhere = { reloaded++ },
    )

    /** Pengguna mengetik: isi editor berubah + editor diberi tahu. */
    private fun LockedEditor.type(payload: LockedPayload) { body = payload; edited() }

    private suspend fun LockedEditor.save(id: String, patch: Map<String, Any?>) = write(id, patch) { plainWrites += it }

    @Test fun lockedRowRevealsOnlyWhileVaultOpenAndUsesLatestCiphertext() = runTest(UnconfinedTestDispatcher()) {
        port.put("e", LockedPayload("asli", 3))
        val ed = editor()
        ed.attach("e", locked = true)
        assertTrue(ed.state.value.hidden)
        assertTrue(revealed.isEmpty(), "brankas terkunci → isi tidak diserahkan ke editor")

        port.vaultOpen.value = true
        assertEquals(listOf(LockedPayload("asli", 3) to false), revealed)
        assertTrue(ed.state.value.open)

        ed.type(LockedPayload("baru", 5))
        ed.save("e", mapOf("content" to "baru", "mood" to 5))
        assertEquals(LockedPayload("baru", 5), port.rows["e"])
        assertTrue(plainWrites.isEmpty(), "isi/mood baris terkunci tidak pernah lewat jalur teks biasa")

        port.vaultOpen.value = false // kunci otomatis
        assertEquals(1, concealed)
        assertTrue(ed.state.value.hidden)
        // Simpan isi setelah disembunyikan: DITOLAK (bukan menulis isi kosong / diam-diam dilewati).
        assertFailsWith<SandiException> { ed.save("e", mapOf("content" to "")) }
        assertEquals(LockedPayload("baru", 5), port.rows["e"], "ciphertext tidak tertimpa isi kosong")

        port.vaultOpen.value = true
        assertEquals(LockedPayload("baru", 5) to false, revealed.last(), "dibuka ulang dari ciphertext terbaru")
    }

    /** Temuan review: simpan isi yang gagal (brankas terkunci) tidak boleh membuang judul/tanggal/sematan. */
    @Test fun metadataIsWrittenEvenWhenContentSaveFails() = runTest(UnconfinedTestDispatcher()) {
        port.put("e", LockedPayload("isi"))
        val ed = editor()
        ed.attach("e", locked = true)
        port.vaultOpen.value = true
        port.vaultOpen.value = false

        assertFailsWith<SandiException> { ed.save("e", mapOf("content" to "x", "title" to "Judul baru", "is_pinned" to true)) }
        assertEquals(listOf(mapOf<String, Any?>("title" to "Judul baru", "is_pinned" to true)), plainWrites)
        ed.save("e", mapOf("entry_date" to "2026-12-22")) // metadata saja → tidak butuh brankas
        assertEquals(mapOf<String, Any?>("entry_date" to "2026-12-22"), plainWrites.last())
        assertEquals(LockedPayload("isi"), port.rows["e"])
    }

    @Test fun unlockedRowWritesPlainPatchAsIs() = runTest(UnconfinedTestDispatcher()) {
        val ed = editor()
        ed.attach("n", locked = false)
        ed.save("n", mapOf("content" to "biasa", "mood" to 2))
        assertEquals(listOf(mapOf<String, Any?>("content" to "biasa", "mood" to 2)), plainWrites)
    }

    @Test fun decryptFailureShowsErrorWithoutRevealing() = runTest(UnconfinedTestDispatcher()) {
        port.put("e", LockedPayload("asli"))
        port.corrupt = true
        val ed = editor()
        ed.attach("e", locked = true)
        port.vaultOpen.value = true
        assertTrue(revealed.isEmpty())
        assertNotNull(ed.state.value.error)
        assertTrue(ed.state.value.hidden)
    }

    @Test fun lockRequiresOpenVaultThenUnlockRestoresPlaintext() = runTest(UnconfinedTestDispatcher()) {
        val ed = editor()
        ed.attach("n", locked = false)
        body = LockedPayload("isi")
        assertEquals("Buka brankas Sandi dulu", ed.lock("n"))
        assertFalse(ed.state.value.locked)
        assertNull(port.rows["n"])

        port.vaultOpen.value = true
        assertNull(ed.lock("n"))
        assertEquals(LockedPayload("isi"), port.rows["n"])
        assertTrue(ed.state.value.locked && ed.state.value.open)
        assertTrue(revealed.isEmpty(), "mengunci tidak mengganti isi editor (kursor tidak lompat)")

        ed.touch()
        assertEquals(1, port.touches)

        port.vaultOpen.value = false // dikunci setelah mengunci → isi tetap disembunyikan
        assertEquals(1, concealed)
        assertEquals("Buka isinya dulu", ed.unlock("n"))
        port.vaultOpen.value = true
        assertNull(ed.unlock("n"))
        assertEquals(LockedPayload("isi"), port.plain["n"])
        assertNull(port.rows["n"])
        assertEquals(LockedEditorState(), ed.state.value)
        port.vaultOpen.value = false
        assertEquals(1, concealed, "setelah lepas kunci, mengunci brankas tidak menyembunyikan isi lagi")
        ed.touch()
        assertEquals(1, port.touches, "baris tidak terkunci tidak menunda kunci otomatis")
    }

    @Test fun lockFailureKeepsRowUnlocked() = runTest(UnconfinedTestDispatcher()) {
        val ed = editor()
        ed.attach("n", locked = false)
        port.vaultOpen.value = true
        port.failSave = true
        assertEquals("Gagal menulis", ed.lock("n"))
        assertFalse(ed.state.value.locked)
    }

    /** Ketikan yang belum tersimpan saat brankas terkunci tidak hilang: dikembalikan & disimpan saat dibuka. */
    @Test fun unsavedTypingSurvivesAutoLock() = runTest(UnconfinedTestDispatcher()) {
        port.put("e", LockedPayload("tersimpan"))
        val ed = editor()
        ed.attach("e", locked = true)
        port.vaultOpen.value = true
        ed.type(LockedPayload("ketikan baru", 4)) // simpan otomatis masih menunggu jeda

        port.vaultOpen.value = false
        assertEquals(LockedPayload(""), body, "isi tetap disembunyikan dari layar")
        assertEquals(LockedPayload("tersimpan"), port.rows["e"])

        port.vaultOpen.value = true
        assertEquals(LockedPayload("ketikan baru", 4) to true, revealed.last(), "dikembalikan, ditandai perlu disimpan ulang")
        ed.save("e", mapOf("content" to "ketikan baru", "mood" to 4))
        assertEquals(LockedPayload("ketikan baru", 4), port.rows["e"])

        // Dikembalikan hanya sekali; setelah tersimpan, tidak ada yang disimpan sementara lagi.
        port.vaultOpen.value = false
        port.vaultOpen.value = true
        assertEquals(LockedPayload("ketikan baru", 4) to false, revealed.last())
        assertTrue(notices.isEmpty())
    }

    /** Temuan review: ketikan lama tidak boleh menimpa versi lebih baru dari perangkat lain. */
    @Test fun staleStashIsNotRestoredOverNewerCiphertext() = runTest(UnconfinedTestDispatcher()) {
        port.put("e", LockedPayload("v1"))
        val ed = editor()
        ed.attach("e", locked = true)
        port.vaultOpen.value = true
        ed.type(LockedPayload("ketikan lama"))
        port.vaultOpen.value = false

        port.put("e", LockedPayload("dari HP")) // diubah & disinkronkan dari perangkat lain
        port.vaultOpen.value = true
        assertEquals(LockedPayload("dari HP") to false, revealed.last())
        assertEquals(listOf(LockedEditor.STALE_NOTICE), notices)
    }

    /** Temuan review: perubahan judul saja tidak boleh membuat isi "kotor" (tidak ada yang disimpan sementara). */
    @Test fun titleOnlyChangesDoNotStashContent() = runTest(UnconfinedTestDispatcher()) {
        port.put("e", LockedPayload("isi"))
        val ed = editor()
        ed.attach("e", locked = true)
        port.vaultOpen.value = true
        ed.save("e", mapOf("title" to "Judul")) // tanpa edited()
        port.vaultOpen.value = false
        port.vaultOpen.value = true
        assertEquals(LockedPayload("isi") to false, revealed.last())
    }

    /** Ketikan saat simpan sedang berjalan tetap dianggap belum tersimpan. */
    @Test fun typingDuringSaveStaysDirty() = runTest(UnconfinedTestDispatcher()) {
        port.put("e", LockedPayload("a"))
        val ed = editor()
        ed.attach("e", locked = true)
        port.vaultOpen.value = true
        ed.type(LockedPayload("ab"))
        port.hold = CompletableDeferred()
        val saving = async { ed.save("e", mapOf("content" to "ab")) }
        ed.type(LockedPayload("abc")) // diketik saat simpan menunggu
        port.hold!!.complete(Unit)
        saving.await()
        port.hold = null
        port.vaultOpen.value = false
        port.vaultOpen.value = true
        assertEquals(LockedPayload("abc") to true, revealed.last(), "ketikan terakhir dipulihkan")
    }

    @Test fun unlockedElsewhereReloadsPlainContent() = runTest(UnconfinedTestDispatcher()) {
        port.put("e", LockedPayload("isi"))
        val ed = editor()
        ed.attach("e", locked = true)
        port.rows.remove("e") // kunci dilepas di perangkat lain
        port.vaultOpen.value = true
        assertEquals(1, reloaded)
        assertEquals(LockedEditorState(), ed.state.value)
        assertTrue(revealed.isEmpty())
    }

    /** Temuan review: kunci otomatis di tengah lepas kunci tidak boleh meninggalkan editor kosong yang bisa disunting. */
    @Test fun autoLockDuringUnlockWaitsForUnlock() = runTest(UnconfinedTestDispatcher()) {
        port.put("e", LockedPayload("rahasia"))
        val ed = editor()
        ed.attach("e", locked = true)
        port.vaultOpen.value = true
        port.hold = CompletableDeferred()
        val unlocking = async { ed.unlock("e") }
        port.vaultOpen.value = false // kunci otomatis saat port.unlock tertahan
        assertEquals(0, concealed, "penyembunyian menunggu lepas kunci selesai (gerbang yang sama)")
        port.hold!!.complete(Unit)
        assertNull(unlocking.await())
        assertEquals(LockedPayload("rahasia"), port.plain["e"])
        assertEquals(LockedPayload("rahasia"), body, "isi tetap ada: baris kini teks biasa")
        assertEquals(LockedEditorState(), ed.state.value)
    }

    /** Temuan review: kunci otomatis di tengah mengunci menunggu; isi yang dikunci = isi editor saat itu. */
    @Test fun autoLockDuringLockIsSerialized() = runTest(UnconfinedTestDispatcher()) {
        val ed = editor()
        ed.attach("n", locked = false)
        port.vaultOpen.value = true
        body = LockedPayload("isi", 3)
        port.hold = CompletableDeferred()
        val locking = async { ed.lock("n") }
        port.vaultOpen.value = false
        port.hold!!.complete(Unit)
        // Brankas sudah tertutup saat simpan dilanjutkan → gagal bersih, baris tetap tidak terkunci.
        assertEquals("Brankas terkunci", locking.await())
        assertFalse(ed.state.value.locked)
        assertNull(port.rows["n"])
    }

    @Test fun withoutSandiEverythingIsANoOp() = runTest(UnconfinedTestDispatcher()) {
        val ed = editor(p = null)
        ed.attach("e", locked = false)
        assertFalse(ed.available)
        assertFalse(ed.vaultOpen.value)
        assertEquals("Sandi tidak tersedia", ed.lock("e"))
    }
}
