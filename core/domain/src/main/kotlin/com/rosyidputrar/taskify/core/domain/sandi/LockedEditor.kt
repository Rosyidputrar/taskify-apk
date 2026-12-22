package com.rosyidputrar.taskify.core.domain.sandi

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Akses brankas Sandi untuk catatan/jurnal terkunci (diimplementasikan `LockedContentService`). */
interface LockedPort {
    /** Brankas terbuka? */
    val vaultOpen: StateFlow<Boolean>
    /** Ciphertext TERBARU baris itu di DB (null = tidak terkunci / tidak ada). */
    suspend fun currentEnc(table: LockedTable, id: String): String?
    suspend fun open(table: LockedTable, id: String, enc: String): LockedPayload
    /** Kunci / simpan isi baris yang tetap terkunci. */
    suspend fun save(table: LockedTable, id: String, payload: LockedPayload)
    /** Lepas kunci: isi kembali teks biasa. */
    suspend fun unlock(table: LockedTable, id: String, payload: LockedPayload)
    /** Interaksi pengguna (menunda kunci otomatis karena diam). */
    fun touch()
}

data class LockedEditorState(
    val locked: Boolean = false,
    /** Isi sudah didekripsi & sedang tampil. */
    val open: Boolean = false,
    /** Dekripsi gagal walau brankas terbuka (kunci lain / data rusak). */
    val error: String? = null,
) {
    /** Baris terkunci yang isinya belum dibuka → editor isi tidak boleh tampil / menulis. */
    val hidden: Boolean get() = locked && !open
}

/**
 * Logika bersama editor catatan & jurnal untuk baris TERKUNCI Sandi. Isi hasil dekripsi hanya
 * diserahkan ke editor ([onReveal]) selama brankas terbuka; begitu brankas dikunci (manual atau
 * otomatis) editor diminta menghapusnya ([onConceal]). Membuka ulang selalu memakai ciphertext
 * terbaru di DB, bukan versi saat editor dimuat.
 *
 * SEMUA tulisan editor ([write]), kunci/lepas kunci, dan penyembunyian isi berjalan bergantian di
 * [gate]: payload selalu dibaca dari editor ([snapshot]) selagi isinya masih terbuka, jadi tidak
 * pernah ada isi kosong hasil penyembunyian yang tersimpan, dan perubahan mood/isi yang datang di
 * tengah mengunci tidak bisa jatuh ke format yang salah.
 *
 * Ketikan yang belum tersimpan saat brankas terkunci (dilacak dengan penghitung edit isi/mood,
 * bukan status penyimpan umum) disimpan sementara di memori beserta ciphertext yang menjadi
 * dasarnya. Saat brankas dibuka lagi ketikan itu dikembalikan (`restored = true` → editor
 * menjadwalkan simpan ulang) HANYA bila ciphertext di DB masih sama; bila entri sudah diubah di
 * perangkat lain, versi terbaru yang dipakai dan pengguna diberi tahu ([onNotice]).
 */
class LockedEditor(
    private val table: LockedTable,
    private val port: LockedPort?,
    private val scope: CoroutineScope,
    private val onReveal: (payload: LockedPayload, restored: Boolean) -> Unit,
    private val onConceal: () -> Unit,
    /** Isi editor saat ini (dibaca di dalam [gate]). */
    private val snapshot: () -> LockedPayload,
    /** Pesan untuk pengguna (mis. ketikan lama tidak dipulihkan). */
    private val onNotice: (String) -> Unit = {},
    /** Kunci baris dilepas di perangkat lain: editor memuat ulang isi teks biasanya. */
    private val onUnlockedElsewhere: suspend () -> Unit = {},
) {
    private class Stash(val payload: LockedPayload, val baseEnc: String?)

    private val gate = Mutex()
    private var stash: Stash? = null
    /** Ciphertext yang menjadi dasar isi yang sedang tampil (hasil buka atau simpan terakhir). */
    private var baseEnc: String? = null
    /** Edit isi/mood oleh pengguna (thread UI) vs. edit yang sudah tersimpan (di dalam [gate]). */
    @Volatile private var edits = 0
    @Volatile private var savedEdits = 0
    private val _state = MutableStateFlow(LockedEditorState())
    val state: StateFlow<LockedEditorState> = _state
    val vaultOpen: StateFlow<Boolean> = port?.vaultOpen ?: MutableStateFlow(false)
    val available: Boolean get() = port != null
    private var watch: Job? = null

    /** Editor memuat baris [id]; terkunci → pantau brankas untuk membuka/menyembunyikan isi. */
    fun attach(id: String, locked: Boolean) {
        _state.value = LockedEditorState(locked = locked)
        if (locked) watch(id, revealed = false)
    }

    /** Pengguna mengubah isi/mood. Dipanggil editor di setiap perubahan isi atau mood. */
    fun edited() { edits++ }

    private val dirty: Boolean get() = edits != savedEdits

    private fun watch(id: String, revealed: Boolean) {
        val port = port ?: return
        watch?.cancel()
        var shown = revealed
        watch = scope.launch {
            port.vaultOpen.collect { open ->
                if (!_state.value.locked) return@collect
                if (!open) {
                    gate.withLock {
                        // Tandai tertutup DULU (tulisan berikutnya ditolak), baru kosongkan editor.
                        val wasOpen = shown || _state.value.open
                        if (wasOpen && dirty) stash = Stash(snapshot(), baseEnc)
                        savedEdits = edits
                        _state.update { it.copy(open = false, error = null) }
                        if (wasOpen) onConceal()
                        shown = false
                    }
                    return@collect
                }
                if (shown) return@collect
                val enc = port.currentEnc(table, id)
                if (enc == null) {
                    // Kuncinya dilepas di perangkat lain (atau baris tidak ada lagi).
                    gate.withLock {
                        if (stash != null) onNotice(STALE_NOTICE)
                        stash = null
                        _state.value = LockedEditorState()
                    }
                    onUnlockedElsewhere()
                    return@collect
                }
                val pending = stash
                val restore = pending?.takeIf { it.baseEnc == enc }?.payload
                val payload = restore ?: try {
                    port.open(table, id, enc)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _state.update { it.copy(error = e.message ?: "Isi tidak bisa dibuka.") }
                    return@collect
                }
                gate.withLock {
                    if (pending != null && restore == null) onNotice(STALE_NOTICE)
                    stash = null
                    baseEnc = enc
                    shown = true
                    // Ketikan yang dikembalikan belum tersimpan → tandai kotor sampai tersimpan.
                    savedEdits = if (restore != null) edits - 1 else edits
                    onReveal(payload, restore != null)
                    _state.update { it.copy(open = true, error = null) }
                }
            }
        }
    }

    /**
     * Satu-satunya jalur tulis editor untuk baris yang SUDAH tersimpan. Baris tidak terkunci →
     * [writePlain] apa adanya. Baris terkunci → kolom biasa (judul, tanggal, sematan) ditulis
     * LEBIH DULU, baru isi/mood sebagai ciphertext dari [snapshot]; brankas yang terkunci
     * menggagalkan bagian isi saja (penyimpan otomatis menampilkan galat & mengulang) tanpa
     * menahan perubahan judul/tanggal/sematan.
     */
    suspend fun write(id: String, patch: Map<String, Any?>, writePlain: suspend (Map<String, Any?>) -> Unit) {
        gate.withLock {
            val st = _state.value
            if (!st.locked) {
                writePlain(patch)
                return
            }
            val rest = patch - "content" - "mood"
            if (rest.isNotEmpty()) writePlain(rest)
            if (rest.size == patch.size) return
            if (!st.open) throw SandiException(SandiException.Code.Invalid, "Brankas terkunci. Buka brankas lagi untuk menyimpan.")
            val port = requireNotNull(port)
            val seen = edits
            port.save(table, id, snapshot())
            baseEnc = port.currentEnc(table, id)
            savedEdits = seen
        }
    }

    /** Kunci baris [id] dengan isi editor saat ini; null = berhasil, selain itu pesan untuk pengguna. */
    suspend fun lock(id: String): String? {
        val port = port ?: return "Sandi tidak tersedia"
        val error = gate.withLock {
            if (_state.value.locked) return@withLock null
            if (!port.vaultOpen.value) return@withLock "Buka brankas Sandi dulu"
            val seen = edits
            try {
                port.save(table, id, snapshot())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withLock e.message ?: "Gagal mengunci"
            }
            baseEnc = port.currentEnc(table, id)
            savedEdits = seen
            _state.value = LockedEditorState(locked = true, open = true)
            null
        }
        if (error == null && _state.value.locked) watch(id, revealed = true)
        return error
    }

    /** Lepas kunci (isi yang sedang terbuka jadi teks biasa); null = berhasil. */
    suspend fun unlock(id: String): String? {
        val port = port ?: return "Sandi tidak tersedia"
        return gate.withLock {
            val st = _state.value
            if (!st.locked || !st.open) return@withLock "Buka isinya dulu"
            try {
                port.unlock(table, id, snapshot())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withLock e.message ?: "Gagal melepas kunci"
            }
            watch?.cancel()
            stash = null
            baseEnc = null
            savedEdits = edits
            _state.value = LockedEditorState()
            null
        }
    }

    fun touch() { if (_state.value.locked) port?.touch() }

    companion object {
        const val STALE_NOTICE = "Ketikan terakhir yang belum tersimpan tidak dipulihkan karena isinya sudah diubah di perangkat lain."
    }
}
