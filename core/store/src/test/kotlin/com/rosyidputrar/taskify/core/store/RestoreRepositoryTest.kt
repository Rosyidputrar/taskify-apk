package com.rosyidputrar.taskify.core.store

import com.powersync.PowerSyncDatabase
import com.powersync.inMemory
import com.rosyidputrar.taskify.core.domain.backup.BackupSnapshot
import com.rosyidputrar.taskify.core.domain.backup.BackupVaultTransfer
import com.rosyidputrar.taskify.core.domain.backup.RestorePlan
import com.rosyidputrar.taskify.core.domain.backup.RestorePlanner
import com.rosyidputrar.taskify.core.domain.backup.VaultTransfer
import com.rosyidputrar.taskify.core.domain.sandi.ConfigPayload
import com.rosyidputrar.taskify.core.domain.sandi.ItemPayload
import com.rosyidputrar.taskify.core.domain.sandi.LockedPayload
import com.rosyidputrar.taskify.core.domain.sandi.LockedTable
import com.rosyidputrar.taskify.core.domain.sandi.NewVault
import com.rosyidputrar.taskify.core.domain.sandi.SandiCrypto
import com.rosyidputrar.taskify.core.domain.sandi.TotpLogEntry
import com.rosyidputrar.taskify.core.store.cross.ExportRepository
import com.rosyidputrar.taskify.core.store.cross.RestoreRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RestoreRepositoryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val source = PowerSyncDatabase.inMemory(TaskifySchema.schema, scope)
    private val dest = PowerSyncDatabase.inMemory(TaskifySchema.schema, scope)

    @After fun tearDown() = runBlocking {
        source.close(); dest.close(); scope.cancel()
    }

    private val me = id(900)
    private val other = id(901)
    private val vault = SandiCrypto.createVault("master lama", me, 100_000)
    private val ref = SandiCrypto.keyRef(vault.record.wrappedKey)

    private fun id(n: Int) = "00000000-0000-7000-8000-%012d".format(n)

    private suspend fun PowerSyncDatabase.put(table: String, id: String, user: String, vararg cols: Pair<String, Any?>) {
        val all = listOf("id" to id, "user_id" to user, "created_at" to T, "updated_at" to T) + cols
        execute("INSERT INTO $table (${all.joinToString { it.first }}) VALUES (${all.joinToString { "?" }})", all.map { it.second })
    }

    private suspend fun PowerSyncDatabase.putVault(v: NewVault, user: String, id: String) = v.record.let { r ->
        put("pw_keys", id, user, "version" to r.version, "kdf" to r.kdf, "iterations" to r.iterations, "salt" to r.salt, "wrapped_key" to r.wrappedKey,
            "recovery_salt" to r.recoverySalt, "recovery_wrapped_key" to r.recoveryWrappedKey)
    }

    private suspend fun PowerSyncDatabase.count(table: String) = get("SELECT count(*) FROM $table") { it.getLong(0)!! }.toInt()
    private suspend fun PowerSyncDatabase.one(sql: String) = getOptional(sql) { it.getString(0) ?: "NULL" }

    /** Isi lengkap: satu baris atau lebih di setiap tabel yang dipulihkan. */
    private suspend fun seed(db: PowerSyncDatabase = source) {
        db.put("tags", id(1), me, "name" to "Kerja", "color" to "sky")
        db.put("task_lists", id(2), me, "name" to "Rumah", "position" to 1.5, "is_archived" to 0)
        // Subtugas ber-id lebih kecil dari induknya → urutan kirim tidak boleh mengikuti id.
        db.put("tasks", id(3), me, "title" to "Sub", "parent_id" to id(4), "status" to "todo", "priority" to 0)
        db.put("tasks", id(4), me, "title" to "Induk", "list_id" to id(2), "status" to "todo", "priority" to 2, "position" to 2.25)
        db.put("journal_entries", id(5), me, "entry_date" to "2026-12-01", "title" to "Hari ini", "content" to "isi 'kutip' \"dua\" 😀", "mood" to 4, "is_pinned" to 1)
        db.put("notes", id(6), me, "note_date" to "2026-12-01", "title" to "Biasa", "content" to "teks", "is_pinned" to 0)
        db.put("notes", id(7), me, "note_date" to "2026-12-01", "title" to "Terkunci", "content" to "", "is_pinned" to 0,
            "enc" to SandiCrypto.encryptLocked(vault.dek, me, LockedTable.Notes, id(7), LockedPayload("rahasia"), ref))
        db.put("wallets", id(8), me, "name" to "Dompet", "type" to "cash", "initial_balance" to 9_000_000_000L)
        db.put("wallets", id(9), me, "name" to "Bank", "type" to "bank", "initial_balance" to 0)
        db.put("categories", id(10), me, "name" to "Makan", "kind" to "expense")
        db.put("debts", id(11), me, "direction" to "lent", "counterparty" to "Budi", "amount" to 5000)
        db.put("recurring_transactions", id(12), me, "kind" to "expense", "amount" to 100, "wallet_id" to id(8), "category_id" to id(10), "title" to "Listrik")
        db.put("transactions", id(13), me, "kind" to "transfer", "amount" to 700, "wallet_id" to id(8), "to_wallet_id" to id(9), "occurred_on" to "2026-12-02")
        db.put("transactions", id(14), me, "kind" to "expense", "amount" to 25000, "wallet_id" to id(8), "category_id" to id(10), "task_id" to id(4),
            "recurring_id" to id(12), "debt_id" to id(11), "occurred_on" to "2026-12-02")
        db.put("budgets", id(15), me, "category_id" to id(10), "amount" to 1000, "start_month" to "2026-12-01", "alert_pct" to 80)
        db.put("snippets", id(16), me, "title" to "Skrip", "language" to "bash", "code" to "ls")
        db.put("snippet_files", id(17), me, "snippet_id" to id(16), "name" to "a.sh", "language" to "bash", "code" to "ls", "position" to 1.0)
        db.put("code_projects", id(18), me, "name" to "Taskify")
        db.put("attachments", id(19), me, "entity_type" to "note", "entity_id" to id(6), "storage_key" to "$me/${id(19)}/a.pdf", "file_name" to "a.pdf", "size_bytes" to 10, "status" to "uploaded")
        db.put("attachments", id(20), me, "entity_type" to "note", "entity_id" to id(6), "storage_key" to "$me/${id(20)}/b.pdf", "file_name" to "b.pdf", "size_bytes" to 10, "status" to "pending")
        db.putVault(vault, me, id(21))
        db.put("pw_items", id(22), me, "enc" to SandiCrypto.encryptItem(vault.dek, me, id(22), ItemPayload(title = "Email", password = "s3cret"), ref), "v" to 1)
        db.put("pw_totp_log", id(23), me, "enc" to SandiCrypto.encryptTotpLog(vault.dek, me, id(23), TotpLogEntry(id(22), "Email", "123456", T), ref), "v" to 1)
        db.put("config_files", id(24), me, "project_id" to id(18), "name" to ".env", "format" to "env")
        db.put("config_versions", id(25), me, "file_id" to id(24), "enc" to SandiCrypto.encryptConfig(vault.dek, me, id(24), id(25), ConfigPayload("A=1"), ref), "v" to 1)
        db.put("taggings", id(26), me, "tag_id" to id(1), "entity_type" to "note", "entity_id" to id(6))
        db.put("entity_links", id(27), me, "source_type" to "task", "source_id" to id(4), "target_type" to "note", "target_id" to id(6))
        db.put("habits", id(29), me, "name" to "Belajar", "metric" to "learn", "goal" to "min", "target" to 30, "keywords" to "", "notify" to 1, "position" to 1.0)
        db.put("habit_days", id(30), me, "habit_id" to id(29), "day" to "2026-12-01", "device" to "manual", "value" to 40)
        db.put("habit_days", id(31), me, "habit_id" to id(29), "day" to "2026-12-02", "device" to "0123456789abcdef", "value" to 50)
        db.put("user_settings", id(28), me, "display_name" to "Aku")
    }

    private suspend fun snapshot(): BackupSnapshot = ByteArrayOutputStream().let {
        ExportRepository(source).write(it, me, "1")
        BackupSnapshot.parse(it.toByteArray())
    }

    private suspend fun plan(user: String = me, s: BackupSnapshot? = null, transfer: VaultTransfer? = null): RestorePlan =
        RestorePlanner(s ?: snapshot(), RestoreRepository(dest).target(user), transfer).plan()

    private suspend fun restore(user: String = me, transfer: VaultTransfer? = null): RestorePlan =
        plan(user, transfer = transfer).also { RestoreRepository(dest).apply(it) }

    // ------------------------------------------------------------------

    @Test fun everySyncedTableIsExportedAndHandled() {
        assertEquals(TaskifySchema.syncedTableNames.toSet(), ExportRepository.TABLES.toSet())
        assertEquals(ExportRepository.TABLES.toSet(), RestorePlanner.HANDLED + RestorePlanner.NOT_RESTORED)
    }

    @Test fun emptyAccountGetsAnIdenticalCopy() = runBlocking {
        seed()
        val p = restore()
        assertEquals(0, p.needsOldVault + p.broken + p.existing)
        for (table in RestorePlanner.HANDLED - "attachments") {
            val q = "SELECT json_set(data, '$.id', id) FROM ps_data__$table ORDER BY id"
            assertEquals(source.getAll(q) { it.getString(0)!! }, dest.getAll(q) { it.getString(0)!! }, table)
        }
        // Lampiran yang belum pernah terunggah tidak punya berkas di server.
        assertEquals(id(19), dest.one("SELECT group_concat(id) FROM attachments"))
        // Semua masuk antrean unggah sebagai PUT.
        assertEquals(p.total, dest.get("SELECT count(*) FROM ps_crud WHERE data LIKE '%\"op\":\"PUT\"%'") { it.getLong(0)!! }.toInt())
    }

    @Test fun uploadOrderRespectsServerForeignKeys() = runBlocking {
        seed()
        val order = plan().groups.flatten().map { it.table to it.id }
        fun before(a: Pair<String, String>, b: Pair<String, String>) = assertTrue(order.indexOf(a) in 0 until order.indexOf(b), "$a sebelum $b")
        before("tasks" to id(4), "tasks" to id(3))
        before("pw_keys" to id(21), "notes" to id(7))
        before("pw_keys" to id(21), "pw_items" to id(22))
        before("tags" to id(1), "taggings" to id(26))
        before("wallets" to id(9), "transactions" to id(13))
        before("tasks" to id(4), "transactions" to id(14))
        before("recurring_transactions" to id(12), "transactions" to id(14))
        before("snippets" to id(16), "snippet_files" to id(17))
        before("code_projects" to id(18), "config_files" to id(24))
        before("habits" to id(29), "habit_days" to id(30))
        before("config_files" to id(24), "config_versions" to id(25))
    }

    @Test fun existingDataIsNeverOverwritten() = runBlocking {
        seed()
        dest.put("notes", id(6), me, "title" to "Versi baru", "content" to "ditulis setelah backup")
        restore()
        assertEquals("Versi baru", dest.one("SELECT title FROM notes WHERE id = '${id(6)}'"))
        val again = plan()
        assertEquals(0, again.total)
    }

    @Test fun tagsAndLinksRemovedFromExistingItemsStayRemoved() = runBlocking {
        seed()
        seed(dest)
        dest.execute("DELETE FROM taggings")
        dest.execute("DELETE FROM entity_links")
        dest.execute("DELETE FROM pw_totp_log")
        assertEquals(0, plan().total)
        // Catatannya sendiri hilang permanen → kembali lengkap dengan tag & tautannya.
        dest.execute("DELETE FROM notes WHERE id = '${id(6)}'")
        assertEquals(mapOf("notes" to 1, "taggings" to 1, "entity_links" to 1), plan().added)
    }

    @Test fun interruptedRestoreCanBeRepeated() = runBlocking {
        seed()
        val full = plan()
        for (cut in full.groups.indices) {
            dest.execute("DELETE FROM ps_crud")
            for (t in RestorePlanner.HANDLED) dest.execute("DELETE FROM $t")
            val part = RestorePlan(full.groups.take(cut), full.added, 0, 0, 0, 0, false, false)
            RestoreRepository(dest).apply(part)
            restore()
            for (t in RestorePlanner.HANDLED - "attachments") assertEquals(source.count(t), dest.count(t), "$t setelah terputus di grup $cut")
        }
    }

    @Test fun danglingReferencesAreRepairedOrSkipped() = runBlocking {
        source.put("tasks", id(3), me, "title" to "Yatim", "parent_id" to id(777), "list_id" to id(778))
        source.put("transactions", id(13), me, "kind" to "expense", "amount" to 1, "wallet_id" to id(779))
        source.put("budgets", id(15), me, "category_id" to id(780), "amount" to 1)
        source.put("budgets", id(16), me, "amount" to 9)
        val p = restore()
        assertEquals("NULLNULL", dest.one("SELECT coalesce(parent_id,'NULL') || coalesce(list_id,'NULL') FROM tasks"))
        assertEquals(0, dest.count("transactions"))
        assertEquals(id(16), dest.one("SELECT group_concat(id) FROM budgets")) // anggaran total tetap, anggaran kategori tidak berubah arti
        assertEquals(2, p.broken)
    }

    @Test fun rotatedVaultNeedsOldMasterPassword() = runBlocking {
        seed()
        val now = SandiCrypto.createVault("master baru", me, 100_000)
        dest.putVault(now, me, id(21))
        val blocked = plan()
        // 1 catatan terkunci, 1 sandi, 1 berkas konfigurasi: tidak satu pun ditulis dengan kunci lama.
        assertEquals(3, blocked.needsOldVault)
        assertFalse(blocked.needsVaultHere)
        assertTrue(listOf("pw_items", "pw_keys", "config_files", "config_versions", "pw_totp_log").none { it in blocked.added })

        val nowRef = SandiCrypto.keyRef(now.record.wrappedKey)
        val s = snapshot()
        val old = assertNotNull(SandiCrypto.unlockWithPassword(assertNotNull(BackupVaultTransfer.keyRecord(s)), "master lama", me))
        val p = restore(transfer = BackupVaultTransfer(old, me, now.dek, nowRef, me) { it })
        assertEquals(0, p.needsOldVault)
        assertEquals("s3cret", SandiCrypto.decryptItem(now.dek, me, id(22), dest.one("SELECT enc FROM pw_items")!!).password)
        assertTrue(dest.one("SELECT enc FROM notes WHERE id = '${id(7)}'")!!.startsWith("$nowRef."))
        assertEquals("rahasia", SandiCrypto.decryptLocked(now.dek, me, LockedTable.Notes, id(7), dest.one("SELECT enc FROM notes WHERE id = '${id(7)}'")!!).content)
        assertEquals("A=1", SandiCrypto.decryptConfig(now.dek, me, id(24), id(25), dest.one("SELECT enc FROM config_versions")!!).text)
    }

    @Test fun otherAccountGetsIndependentCopyWithoutDuplicates() = runBlocking {
        seed()
        dest.put("categories", id(500), other, "name" to " makan", "kind" to "expense") // kategori bawaan akun baru
        val mine = SandiCrypto.createVault("master akun baru", other, 100_000)
        dest.putVault(mine, other, id(501))
        val old = SandiCrypto.unlockWithPassword(vault.record, "master lama", me)!!
        val transfer = BackupVaultTransfer(old, me, mine.dek, SandiCrypto.keyRef(mine.record.wrappedKey), other) { RestorePlanner.transferredId(other, it) }
        val p = restore(other, transfer)
        assertTrue(p.otherAccount)
        assertEquals(1, p.foreignAttachments)
        assertEquals(0, p.needsOldVault + p.broken)
        // Tidak ada id maupun pemilik lama yang terbawa.
        for (t in RestorePlanner.HANDLED) {
            assertEquals(0, dest.get("SELECT count(*) FROM $t WHERE user_id <> '$other'") { it.getLong(0)!! }.toInt(), t)
            if (t != "pw_keys") assertEquals(emptyList(), source.getAll("SELECT id FROM $t") { it.getString(0)!! }.intersect(dest.getAll("SELECT id FROM $t") { it.getString(0)!! }.toSet()).toList(), t)
        }
        // Acuan tetap tersambung; kategori bernama sama digabung.
        assertEquals("Induk", dest.one("SELECT p.title FROM tasks c JOIN tasks p ON p.id = c.parent_id"))
        assertEquals(id(500), dest.one("SELECT category_id FROM transactions WHERE kind = 'expense'"))
        assertEquals("Biasa", dest.one("SELECT n.title FROM taggings g JOIN notes n ON n.id = g.entity_id"))
        assertEquals("Induk>Biasa", dest.one("SELECT t.title || '>' || n.title FROM entity_links l JOIN tasks t ON t.id = l.source_id JOIN notes n ON n.id = l.target_id"))
        val item = dest.one("SELECT id FROM pw_items")!!
        assertNotEquals(id(22), item)
        assertEquals("s3cret", SandiCrypto.decryptItem(mine.dek, other, item, dest.one("SELECT enc FROM pw_items")!!).password)
        assertEquals(item, SandiCrypto.decryptTotpLog(mine.dek, other, dest.one("SELECT id FROM pw_totp_log")!!, dest.one("SELECT enc FROM pw_totp_log")!!).itemId)
        assertNull(dest.one("SELECT id FROM attachments"))
        assertEquals("manual,restored:0123456789abcdef", dest.one("SELECT group_concat(device) FROM (SELECT device FROM habit_days ORDER BY device)"))
        // Diulang: tidak ada yang kembar.
        assertEquals(0, plan(other, transfer = transfer).total)
    }

    @Test fun otherAccountWithoutVaultIsToldToCreateOne() = runBlocking {
        seed()
        val p = plan(other)
        assertTrue(p.needsVaultHere)
        assertFalse("pw_keys" in p.added)
    }

    @Test fun digestChangesOnlyWithData() = runBlocking {
        seed()
        suspend fun digest(now: Long) = ExportRepository(source).write(ByteArrayOutputStream(), me, "1", now).digest
        val a = digest(1)
        assertEquals(a, digest(2))
        source.execute("UPDATE notes SET title = 'Lain' WHERE id = '${id(6)}'")
        assertNotEquals(a, digest(3))
    }

    private companion object { const val T = "2026-12-01T00:00:00.000Z" }
}
