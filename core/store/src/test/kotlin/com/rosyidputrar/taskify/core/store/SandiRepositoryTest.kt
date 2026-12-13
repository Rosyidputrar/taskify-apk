package com.rosyidputrar.taskify.core.store

import com.powersync.PowerSyncDatabase
import com.powersync.inMemory
import com.rosyidputrar.taskify.core.domain.sandi.ConfigFormat
import com.rosyidputrar.taskify.core.domain.sandi.ConfigPayload
import com.rosyidputrar.taskify.core.domain.sandi.ItemPayload
import com.rosyidputrar.taskify.core.domain.sandi.SandiCrypto
import com.rosyidputrar.taskify.core.domain.sandi.SandiException
import com.rosyidputrar.taskify.core.domain.sandi.TotpLogEntry
import com.rosyidputrar.taskify.core.store.sandi.ConfigRepository
import com.rosyidputrar.taskify.core.store.sandi.SandiRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SandiRepositoryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val db = PowerSyncDatabase.inMemory(TaskifySchema.schema, scope)
    private val user = "11111111-2222-3333-4444-555555555555"
    private val sandi = SandiRepository(db) { user }
    private val config = ConfigRepository(db) { user }

    @After fun tearDown() = runBlocking {
        db.close()
        scope.cancel()
    }

    @Test fun insertItemsWritesAllRowsInOneTransaction() = runBlocking {
        val vault = SandiCrypto.createVault("frasa yang cukup panjang", user, iterations = 100_000)
        sandi.createKey(vault.record)
        val ref = SandiCrypto.keyRef(vault.record.wrappedKey)
        val rows = (1..3).map { n -> sandi.newId().let { id -> id to SandiCrypto.encryptItem(vault.dek, user, id, ItemPayload(title = "Akun $n", password = "p$n"), ref) } }
        sandi.insertItems(rows)
        sandi.insertItems(emptyList())
        val stored = sandi.watchItemRows().first()
        assertEquals(rows.map { it.first }.toSet(), stored.map { it.id }.toSet())
        assertEquals(listOf("Akun 1", "Akun 2", "Akun 3"), stored.map { SandiCrypto.decryptItem(vault.dek, user, it.id, it.enc).title }.sorted())

        // Impor 2FA: satu item baru + satu item lama dipasangi kunci, dalam satu transaksi.
        val target = rows[0].first
        val updated = SandiCrypto.encryptItem(vault.dek, user, target, ItemPayload(title = "Akun 1", password = "p1", totp = com.rosyidputrar.taskify.core.domain.sandi.TotpConfig("JBSWY3DPEHPK3PXP")), ref)
        val newId = sandi.newId()
        sandi.applyImport(listOf(newId to SandiCrypto.encryptItem(vault.dek, user, newId, ItemPayload(title = "Steam"), ref)), listOf(target to updated))
        val after = sandi.watchItemRows().first().associate { it.id to SandiCrypto.decryptItem(vault.dek, user, it.id, it.enc) }
        assertEquals(4, after.size)
        assertEquals("JBSWY3DPEHPK3PXP", after.getValue(target).totp!!.secret)
        assertEquals("p1", after.getValue(target).password)
        assertEquals("Steam", after.getValue(newId).title)
    }

    @Test fun createUnlockSaveAndRotateEverything() = runBlocking {
        val vault = SandiCrypto.createVault("frasa lama yang panjang", user, iterations = 100_000)
        val keyId = sandi.createKey(vault.record)
        assertFailsWith<SandiException> { sandi.createKey(vault.record) } // satu brankas per akun
        assertTrue(sandi.opPending("pw_keys", keyId))

        val key = sandi.getKey()!!
        val dek = assertNotNull(SandiCrypto.unlockWithPassword(key.record, "frasa lama yang panjang", user))
        val ref = SandiCrypto.keyRef(key.record.wrappedKey)
        val itemId = sandi.newId()
        sandi.insertItem(itemId, SandiCrypto.encryptItem(dek, user, itemId, ItemPayload(title = "GitHub", password = "p"), ref))
        val trashed = sandi.newId()
        sandi.insertItem(trashed, SandiCrypto.encryptItem(dek, user, trashed, ItemPayload(title = "Lama"), ref))
        sandi.removeItem(trashed)
        val broken = sandi.newId()
        sandi.insertItem(broken, "ffffffffffffffff.YWJj") // tidak bisa dibuka siapa pun
        val logId = sandi.newId()
        sandi.insertTotpLog(logId, SandiCrypto.encryptTotpLog(dek, user, logId, TotpLogEntry(itemId, "GitHub", "123456", "2026-10-07T00:00:00.000Z"), ref))
        val fileId = config.createFile(".env.production", ConfigFormat.Env, " Production ", null) { f, v -> SandiCrypto.encryptConfig(dek, user, f, v, ConfigPayload("A=1"), ref) }
        config.saveVersion(fileId) { v -> SandiCrypto.encryptConfig(dek, user, fileId, v, ConfigPayload("A=2", "naik"), ref) }
        assertEquals(2, sandi.watchItemRows().first().size)
        assertEquals("production", config.watchFile(fileId).first()!!.environment)
        assertEquals(listOf(2, 1), config.watchVersions(fileId).first().map { it.number })

        val next = SandiCrypto.changePassword(key.record, "frasa lama yang panjang", "frasa baru yang juga panjang", user, iterations = 100_000)!!
        val result = sandi.rekey(keyId, next)
        assertEquals(2, result.reencrypted) // termasuk yang di Sampah
        assertEquals(1, result.skipped)
        assertEquals(1, result.logReencrypted)
        assertEquals(2, result.configReencrypted)

        val newKey = sandi.getKey()!!
        assertEquals(next.record.wrappedKey, newKey.record.wrappedKey)
        val newDek = SandiCrypto.unlockWithPassword(newKey.record, "frasa baru yang juga panjang", user)!!
        val row = sandi.watchItemRows().first().first { it.id == itemId }
        assertTrue(row.enc.startsWith(SandiCrypto.keyRef(newKey.record.wrappedKey) + "."))
        assertEquals("GitHub", SandiCrypto.decryptItem(newDek, user, itemId, row.enc).title)
        val versions = config.watchVersions(fileId).first()
        assertEquals("A=2", SandiCrypto.decryptConfig(newDek, user, fileId, versions.first().id, versions.first().enc).text)
        assertEquals(
            SandiCrypto.keyRef(vault.record.wrappedKey),
            db.get("SELECT rotated_from FROM pw_keys WHERE id = ?", listOf(keyId)) { it.getString(0)!! },
        )
        // Rotasi kedua dengan record lama → ditolak tanpa mengubah apa pun.
        assertFailsWith<SandiException> { sandi.rekey(keyId, next) }
        Unit
    }

    @Test fun removingConfigFileHidesItsVersionsUntilRestored() = runBlocking {
        val fileId = config.createFile(".env", ConfigFormat.Env, "prod", null) { f, v -> "$f.$v" }
        config.saveVersion(fileId) { v -> "versi-$v" }
        assertEquals(2, config.watchVersions(fileId).first().size)
        assertEquals(2, config.watchFiles().first().single().versions)

        // config_versions tidak punya deleted_at (skema webapp): versi mengikuti induknya.
        config.removeFile(fileId)
        assertTrue(config.watchFiles().first().isEmpty(), "berkas di Sampah tidak tampil")
        assertTrue(config.watchVersions(fileId).first().isEmpty(), "versi berkas terhapus ikut tersembunyi")
        assertEquals(2, db.get("SELECT COUNT(*) FROM config_versions WHERE file_id = ?", listOf(fileId)) { it.getLong(0)!! })

        config.restoreFile(fileId)
        assertEquals(2, config.watchVersions(fileId).first().size, "memulihkan berkas memulihkan versinya")
        assertEquals(2, config.watchFiles().first().single().versions)
    }

    @Test fun rollbackAfterRejectedRotationRestoresOldKeyAndCiphertexts() = runBlocking {
        val vault = SandiCrypto.createVault("frasa lama yang panjang", user, iterations = 100_000)
        val keyId = sandi.createKey(vault.record)
        val ref = SandiCrypto.keyRef(vault.record.wrappedKey)
        val itemId = sandi.newId()
        sandi.insertItem(itemId, SandiCrypto.encryptItem(vault.dek, user, itemId, ItemPayload(title = "GitHub", password = "p"), ref))

        // Rotasi maju (seolah-olah terkirim), lalu server menolak → service memanggil rollback ini.
        val next = SandiCrypto.changePassword(vault.record, "frasa lama yang panjang", "frasa baru yang panjang", user, iterations = 100_000)!!
        sandi.rekey(keyId, next)
        val back = com.rosyidputrar.taskify.core.domain.sandi.RewrittenVault(
            record = vault.record,
            dek = next.previousDek,
            recoveryKey = "",
            previousDek = next.dek,
            previousWrappedKey = next.record.wrappedKey,
        )
        sandi.rekey(keyId, back, rotatedFromRef = SandiCrypto.keyRef(vault.record.wrappedKey))

        val key = sandi.getKey()!!
        assertEquals(vault.record.wrappedKey, key.record.wrappedKey)
        // rotated_from harus menunjuk kunci LAMA (yang masih berlaku di server), bukan kunci baru
        // yang dibatalkan — kalau tidak, server menolak rollback dengan 23V01.
        assertEquals(
            SandiCrypto.keyRef(vault.record.wrappedKey),
            db.get("SELECT rotated_from FROM pw_keys WHERE id = ?", listOf(keyId)) { it.getString(0)!! },
        )
        val oldDek = assertNotNull(SandiCrypto.unlockWithPassword(key.record, "frasa lama yang panjang", user))
        val row = sandi.watchItemRows().first().first { it.id == itemId }
        assertEquals("GitHub", SandiCrypto.decryptItem(oldDek, user, itemId, row.enc).title)
        assertEquals(null, SandiCrypto.unlockWithPassword(key.record, "frasa baru yang panjang", user))
    }

    @Test fun allTotpLogRowsIsNotCappedByHistoryPages() = runBlocking {
        // 20.001 baris > batas lama 100 halaman × 200. Probe rotasi harus melihat semuanya.
        db.execute(
            """WITH RECURSIVE n(x) AS (SELECT 1 UNION ALL SELECT x + 1 FROM n WHERE x < 20001)
               INSERT INTO pw_totp_log (id, user_id, created_at, updated_at, enc, v)
               SELECT 'log-' || x, 'u', '2026-10-01 00:00:00Z', 'x', 'e', 1 FROM n""",
        )
        assertEquals(20_001, sandi.allTotpLogRows().size)
        assertEquals(200, sandi.watchTotpLogRows().first().size, "layar riwayat tetap berhalaman")
    }

    @Test fun totpLogRetentionAndRejections() = runBlocking {
        db.execute("INSERT INTO pw_totp_log (id, user_id, created_at, updated_at, enc, v) VALUES ('a', 'u', '2026-07-01 00:00:00Z', 'x', 'e', 1)")
        db.execute("INSERT INTO pw_totp_log (id, user_id, created_at, updated_at, enc, v) VALUES ('b', 'u', '2026-10-06T00:00:00.000Z', 'x', 'e', 1)")
        sandi.purgeTotpLog("2026-07-09T00:00:00.000Z")
        assertEquals(listOf("b"), sandi.watchTotpLogRows().first().map { it.id })

        db.execute("INSERT INTO upload_errors (id, op, table_name, row_id, payload, error_code, error_message, created_at) VALUES ('e1', 'PATCH', 'pw_keys', 'k', '{}', '23V01', 'x', '2026-10-07T00:00:00.000Z')")
        db.execute("INSERT INTO upload_errors (id, op, table_name, row_id, payload, error_code, error_message, created_at) VALUES ('e2', 'PATCH', 'pw_items', 'i', '{}', '23V03', 'x', '2026-10-07T00:00:00.000Z')")
        assertEquals("23V01", sandi.watchRejectedRotation().first())
        assertEquals(true to "23V01", sandi.keyRejection("k"))
        assertEquals(false to null, sandi.keyRejection("k", "2026-10-08T00:00:00.000Z"))
        assertEquals(1, sandi.watchStaleWrites().first())
        sandi.dismissStaleWrites()
        assertEquals(0, sandi.watchStaleWrites().first())
    }
}
