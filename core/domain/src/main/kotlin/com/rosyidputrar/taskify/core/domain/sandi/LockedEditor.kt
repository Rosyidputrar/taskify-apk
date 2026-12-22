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
 * Simpan & menyembunyikan isi berjalan bergantian ([gate]): payload yang disimpan selalu dibaca
 * dari editor SELAGI isinya masih terbuka, jadi simpan otomatis tidak pernah bisa menulis isi
 * kosong hasil penyembunyian. Ketikan yang belum tersimpan saat brankas terkunci ([hasUnsaved])
 * disimpan sementara di memori dan dikembalikan ke editor saat brankas dibuka lagi
 * (`restored = true` → editor menjadwalkan simpan ulang), alih-alih hilang.
 */
class LockedEditor(
    private val table: LockedTable,
    private val port: LockedPort?,
    private val scope: CoroutineScope,
    private val onReveal: (payload: LockedPayload, restored: Boolean) -> Unit,
    private val onConceal: () -> Unit,
    /** Isi editor saat ini (dibaca di dalam [gate]). */
    private val snapshot: () -> LockedPayload,
    /** Ada perubahan yang belum tersimpan? */
    private val hasUnsaved: () -> Boolean = { false },
) {
    private val gate = Mutex()
    /** Ketikan yang belum sempat tersimpan saat brankas terkunci; dikembalikan saat dibuka lagi. */
    private var unsaved: LockedPayload? = null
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

    private fun watch(id: String, revealed: Boolean) {
        val port = port ?: return
        watch?.cancel()
        var shown = revealed
        watch = scope.launch {
            port.vaultOpen.collect { open ->
                if (!open) {
                    gate.withLock {
                        // Tandai tertutup DULU (simpan berikutnya ditolak), baru kosongkan editor.
                        val wasOpen = shown || _state.value.open
                        if (wasOpen && hasUnsaved()) unsaved = snapshot()
                        _state.update { it.copy(open = false, error = null) }
                        if (wasOpen) onConceal()
                        shown = false
                    }
                    return@collect
                }
                if (shown) return@collect
                val restore = unsaved
                val payload = restore ?: run {
                    val enc = port.currentEnc(table, id) ?: return@collect
                    try {
                        port.open(table, id, enc)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _state.update { it.copy(error = e.message ?: "Isi tidak bisa dibuka.") }
                        return@collect
                    }
                }
                gate.withLock {
                    unsaved = null
                    shown = true
                    onReveal(payload, restore != null)
                    _state.update { it.copy(open = true, error = null) }
                }
            }
        }
    }

    /**
     * Simpan isi baris terkunci: isi editor saat ini ([snapshot]) dibaca di dalam [gate] dan hanya
     * selama isinya terbuka. Isi yang tidak terbuka tidak pernah ditulis; simpan saat
     * brankas terkunci DIGAGALKAN (bukan diam-diam dilewati) supaya penyimpan otomatis menampilkan
     * galat dan menyimpan ulang setelah brankas dibuka.
     */
    suspend fun save(id: String) {
        val port = requireNotNull(port)
        gate.withLock {
            if (!_state.value.open) throw SandiException(SandiException.Code.Invalid, "Brankas terkunci. Buka brankas lagi untuk menyimpan.")
            port.save(table, id, snapshot())
        }
    }

    /** Kunci baris [id] dengan isi [payload]; null = berhasil, selain itu pesan untuk pengguna. */
    suspend fun lock(id: String, payload: LockedPayload): String? {
        val port = port ?: return "Sandi tidak tersedia"
        if (_state.value.locked) return null
        if (!port.vaultOpen.value) return "Buka brankas Sandi dulu"
        try {
            port.save(table, id, payload)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return e.message ?: "Gagal mengunci"
        }
        _state.value = LockedEditorState(locked = true, open = true)
        watch(id, revealed = true)
        return null
    }

    /** Lepas kunci (isi yang sedang terbuka jadi teks biasa); null = berhasil. */
    suspend fun unlock(id: String, payload: LockedPayload): String? {
        val port = port ?: return "Sandi tidak tersedia"
        if (!_state.value.locked || !_state.value.open) return "Buka isinya dulu"
        try {
            port.unlock(table, id, payload)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return e.message ?: "Gagal melepas kunci"
        }
        watch?.cancel()
        _state.value = LockedEditorState()
        return null
    }

    fun touch() { if (_state.value.locked) port?.touch() }
}
