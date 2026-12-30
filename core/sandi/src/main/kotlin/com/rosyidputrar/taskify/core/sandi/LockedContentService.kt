package com.rosyidputrar.taskify.core.sandi

import com.rosyidputrar.taskify.core.domain.sandi.LockedPayload
import com.rosyidputrar.taskify.core.domain.sandi.LockedPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import com.rosyidputrar.taskify.core.domain.sandi.LockedTable
import com.rosyidputrar.taskify.core.domain.sandi.SandiCrypto
import com.rosyidputrar.taskify.core.store.UserIdProvider
import com.rosyidputrar.taskify.core.store.journal.JournalRepository
import com.rosyidputrar.taskify.core.store.notes.NoteRepository
import com.rosyidputrar.taskify.core.store.require
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * Catatan & entri jurnal TERKUNCI (port `locked.ts` webapp): isi (+ mood jurnal) dienkripsi DEK
 * brankas Sandi yang SEDANG terbuka. DEK diambil dari [SandiSession] saat dipakai — bila brankas
 * sudah dikunci atau kuncinya baru diganti, penulisan ditolak (lebih baik gagal daripada menulis
 * data yang tidak bisa dibuka siapa pun). Kunci yang diganti di perangkat lain mengunci sesi
 * otomatis (SandiService → SandiSession.onKeyChanged), jadi DEK usang tidak pernah dipakai.
 */
class LockedContentService(
    private val session: SandiSession,
    private val notes: NoteRepository,
    private val journal: JournalRepository,
    private val users: UserIdProvider,
    scope: CoroutineScope,
) : LockedPort {
    override val vaultOpen: StateFlow<Boolean> =
        session.vault.map { it != null }.stateIn(scope, SharingStarted.Eagerly, session.vault.value != null)

    /** Mengetik di catatan/jurnal terkunci = interaksi: tunda kunci otomatis karena diam. */
    override fun touch() = session.touch()

    override suspend fun currentEnc(table: LockedTable, id: String): String? = when (table) {
        LockedTable.Notes -> notes.get(id)?.enc
        LockedTable.Journal -> journal.get(id)?.enc
    }

    /** Dekripsi isi satu baris terkunci; melempar SandiException bila terkunci / rusak / kunci lain. */
    override suspend fun open(table: LockedTable, id: String, enc: String): LockedPayload = withContext(Dispatchers.Default) {
        SandiCrypto.decryptLocked(session.require().dek, users.require(), table, id, enc)
    }

    private suspend fun seal(table: LockedTable, id: String, payload: LockedPayload): String = withContext(Dispatchers.Default) {
        val open = session.require()
        SandiCrypto.encryptLocked(open.dek, users.require(), table, id, payload, open.ref).also { session.requireCurrent(open) }
    }

    /** Kunci ATAU simpan isi baris yang tetap terkunci — selalu ciphertext + isi teks biasa dikosongkan. */
    override suspend fun save(table: LockedTable, id: String, payload: LockedPayload) {
        val enc = seal(table, id, payload)
        when (table) {
            LockedTable.Notes -> notes.saveLocked(id, enc)
            LockedTable.Journal -> journal.saveLocked(id, enc)
        }
    }

    /** Lepas kunci: isi (+ mood) hasil dekripsi kembali menjadi teks biasa. */
    override suspend fun unlock(table: LockedTable, id: String, payload: LockedPayload) {
        when (table) {
            LockedTable.Notes -> notes.unlock(id, payload.content)
            LockedTable.Journal -> journal.unlock(id, payload.content, payload.mood)
        }
    }
}
