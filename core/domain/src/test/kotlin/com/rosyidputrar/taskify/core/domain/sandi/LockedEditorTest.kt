package com.rosyidputrar.taskify.core.domain.sandi

import kotlinx.coroutines.ExperimentalCoroutinesApi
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

/** Brankas palsu: "ciphertext" = payload tersimpan, bisa dibuat gagal didekripsi. */
private class FakePort : LockedPort {
    override val vaultOpen = MutableStateFlow(false)
    val rows = mutableMapOf<String, LockedPayload>()
    val plain = mutableMapOf<String, LockedPayload>()
    var corrupt = false
    var touches = 0

    override suspend fun currentEnc(table: LockedTable, id: String) = if (id in rows) "enc:$id" else null
    override suspend fun open(table: LockedTable, id: String, enc: String): LockedPayload {
        check(vaultOpen.value) { "terkunci" }
        if (corrupt) error("Kunci lain")
        return rows.getValue(id)
    }
    override suspend fun save(table: LockedTable, id: String, payload: LockedPayload) {
        check(vaultOpen.value) { "Brankas terkunci" }
        rows[id] = payload
        plain.remove(id)
    }
    override suspend fun unlock(table: LockedTable, id: String, payload: LockedPayload) {
        rows.remove(id)
        plain[id] = payload
    }
    override fun touch() { touches++ }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LockedEditorTest {
    private val port = FakePort()
    private val revealed = mutableListOf<Pair<LockedPayload, Boolean>>()
    private var concealed = 0
    /** Isi editor palsu: dikosongkan saat disembunyikan, diisi saat dibuka. */
    private var body = LockedPayload("")
    private var dirty = false

    private fun TestScope.editor(p: LockedPort? = port) = LockedEditor(
        LockedTable.Journal, p, backgroundScope,
        onReveal = { payload, restored -> revealed += payload to restored; body = payload },
        onConceal = { concealed++; body = LockedPayload("") },
        snapshot = { body },
        hasUnsaved = { dirty },
    )

    @Test fun lockedRowRevealsOnlyWhileVaultOpenAndUsesLatestCiphertext() = runTest(UnconfinedTestDispatcher()) {
        port.rows["e"] = LockedPayload("asli", 3)
        val ed = editor()
        ed.attach("e", locked = true)
        assertTrue(ed.state.value.hidden)
        assertTrue(revealed.isEmpty(), "brankas terkunci → isi tidak diserahkan ke editor")

        port.vaultOpen.value = true
        assertEquals(listOf(LockedPayload("asli", 3) to false), revealed)
        assertTrue(ed.state.value.open)

        body = LockedPayload("baru", 5)
        ed.save("e")
        assertEquals(LockedPayload("baru", 5), port.rows["e"])

        port.vaultOpen.value = false // kunci otomatis
        assertEquals(1, concealed)
        assertTrue(ed.state.value.hidden)
        // Simpan setelah disembunyikan: DITOLAK (bukan menulis isi kosong / diam-diam dilewati).
        assertFailsWith<SandiException> { ed.save("e") }
        assertEquals(LockedPayload("baru", 5), port.rows["e"], "ciphertext tidak tertimpa isi kosong")

        port.vaultOpen.value = true
        assertEquals(LockedPayload("baru", 5) to false, revealed.last(), "dibuka ulang dari ciphertext terbaru")
    }

    @Test fun decryptFailureShowsErrorWithoutRevealing() = runTest(UnconfinedTestDispatcher()) {
        port.rows["e"] = LockedPayload("asli")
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
        assertEquals("Buka brankas Sandi dulu", ed.lock("n", LockedPayload("isi")))
        assertFalse(ed.state.value.locked)
        assertNull(port.rows["n"])

        port.vaultOpen.value = true
        assertNull(ed.lock("n", LockedPayload("isi")))
        assertEquals(LockedPayload("isi"), port.rows["n"])
        assertTrue(ed.state.value.locked && ed.state.value.open)
        assertTrue(revealed.isEmpty(), "mengunci tidak mengganti isi editor (kursor tidak lompat)")
        body = LockedPayload("isi")

        ed.touch()
        assertEquals(1, port.touches)

        port.vaultOpen.value = false // dikunci setelah mengunci → isi tetap disembunyikan
        assertEquals(1, concealed)
        assertEquals("Buka isinya dulu", ed.unlock("n", LockedPayload("x")))
        port.vaultOpen.value = true
        assertNull(ed.unlock("n", LockedPayload("isi")))
        assertEquals(LockedPayload("isi"), port.plain["n"])
        assertNull(port.rows["n"])
        assertEquals(LockedEditorState(), ed.state.value)
        port.vaultOpen.value = false
        assertEquals(1, concealed, "setelah lepas kunci, mengunci brankas tidak menyembunyikan isi lagi")
        ed.touch()
        assertEquals(1, port.touches, "baris tidak terkunci tidak menunda kunci otomatis")
    }

    /** Ketikan yang belum tersimpan saat brankas terkunci tidak hilang: dikembalikan & disimpan saat dibuka. */
    @Test fun unsavedTypingSurvivesAutoLock() = runTest(UnconfinedTestDispatcher()) {
        port.rows["e"] = LockedPayload("tersimpan")
        val ed = editor()
        ed.attach("e", locked = true)
        port.vaultOpen.value = true
        body = LockedPayload("ketikan baru", 4)
        dirty = true // simpan otomatis masih menunggu jeda

        port.vaultOpen.value = false
        assertEquals(LockedPayload(""), body, "isi tetap disembunyikan dari layar")
        assertEquals(LockedPayload("tersimpan"), port.rows["e"])

        port.vaultOpen.value = true
        assertEquals(LockedPayload("ketikan baru", 4) to true, revealed.last(), "dikembalikan, ditandai perlu disimpan ulang")
        ed.save("e")
        assertEquals(LockedPayload("ketikan baru", 4), port.rows["e"])

        // Dikembalikan hanya sekali.
        dirty = false
        port.vaultOpen.value = false
        port.vaultOpen.value = true
        assertEquals(LockedPayload("ketikan baru", 4) to false, revealed.last())
    }

    @Test fun withoutSandiEverythingIsANoOp() = runTest(UnconfinedTestDispatcher()) {
        val ed = editor(p = null)
        ed.attach("e", locked = false)
        assertFalse(ed.available)
        assertFalse(ed.vaultOpen.value)
        assertEquals("Sandi tidak tersedia", ed.lock("e", LockedPayload("x")))
    }
}
