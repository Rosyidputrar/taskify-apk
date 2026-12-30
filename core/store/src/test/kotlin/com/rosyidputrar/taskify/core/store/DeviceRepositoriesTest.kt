package com.rosyidputrar.taskify.core.store

import com.powersync.PowerSyncDatabase
import com.powersync.inMemory
import com.rosyidputrar.taskify.core.domain.device.AppDay
import com.rosyidputrar.taskify.core.domain.device.DeviceDay
import com.rosyidputrar.taskify.core.domain.device.ListenPlay
import com.rosyidputrar.taskify.core.domain.device.MediaTrack
import com.rosyidputrar.taskify.core.domain.device.MoneyNotif
import com.rosyidputrar.taskify.core.domain.device.NotifCategory
import com.rosyidputrar.taskify.core.domain.device.ParcelNotif
import com.rosyidputrar.taskify.core.domain.device.ParcelStage
import com.rosyidputrar.taskify.core.domain.device.UsageSession
import com.rosyidputrar.taskify.core.domain.finance.TxKind
import com.rosyidputrar.taskify.core.store.device.AesGcmNotifLogCrypto
import com.rosyidputrar.taskify.core.store.device.AppCount
import com.rosyidputrar.taskify.core.store.device.DraftState
import com.rosyidputrar.taskify.core.store.device.ListeningRepository
import com.rosyidputrar.taskify.core.store.device.NewNotif
import com.rosyidputrar.taskify.core.store.device.NotifAction
import com.rosyidputrar.taskify.core.store.device.NotificationLogRepository
import com.rosyidputrar.taskify.core.store.device.UsageRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceRepositoriesTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val db = PowerSyncDatabase.inMemory(TaskifySchema.schema, scope)
    private val notifs = NotificationLogRepository(db)
    private val usage = UsageRepository(db)
    private val day = "2026-11-16"

    @After fun tearDown() = runBlocking<Unit> {
        db.close()
        scope.cancel()
    }

    private fun n(pkg: String, title: String, text: String, at: Long, key: String = "k", category: NotifCategory = NotifCategory.Chat, d: String = day) =
        NewNotif(pkg, pkg.substringAfterLast('.'), key, null, title, text, category, at, d)

    @Test fun logDedupesAndCounts() = runBlocking<Unit> {
        assertNotNull(notifs.log(n("com.whatsapp", "Budi", "halo", 1_000)))
        assertNull(notifs.log(n("com.whatsapp", "Budi", "halo", 2_000)), "pembaruan tanpa isi baru = duplikat")
        assertNotNull(notifs.log(n("com.whatsapp", "Budi", "lagi?", 3_000)))
        assertNotNull(notifs.log(n("com.whatsapp", "Budi", "halo", 1_000 + NotificationLogRepository.DEDUPE_MS + 1)))
        notifs.count(day, "com.instagram.android", "Instagram")
        assertEquals(3, notifs.watchDay(day).first().size)
        assertEquals(mapOf(day to 4), notifs.watchDailyTotals(day, day).first())
        assertEquals(listOf(AppCount("com.whatsapp", "whatsapp", 3), AppCount("com.instagram.android", "Instagram", 1)), notifs.watchAppCounts(day, day).first())
        assertTrue(notifs.watchTimes(day, "com.whatsapp").first().isNotEmpty())
    }

    // ------------------------------------------------------------- D-06: enkripsi kolom log

    private val cryptoRepo = NotificationLogRepository(
        db,
        AesGcmNotifLogCrypto(SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")),
    )
    private val encDay = "2026-11-17"

    @Test fun logEncryptsSensitiveColumnsAtRest() = runBlocking<Unit> {
        val id = cryptoRepo.log(
            n("com.bca", "Transfer masuk", "Transfer Rp50.000 dari Budi", 1_000, category = NotifCategory.Money, d = encDay)
                .copy(money = MoneyNotif(50_000, TxKind.Expense, "Budi", "BCA")),
        )!!
        val rawTitle = db.getOptional("SELECT title FROM notif_log WHERE id = ?", listOf(id)) { it.getString(0)!! }
        val rawText = db.getOptional("SELECT text FROM notif_log WHERE id = ?", listOf(id)) { it.getString(0)!! }
        val rawParty = db.getOptional("SELECT money_party FROM notif_log WHERE id = ?", listOf(id)) { it.getString(0)!! }
        assertTrue(rawTitle!!.startsWith("v1:"), "judul harus tersimpan terenkripsi")
        assertTrue(rawText!!.startsWith("v1:"), "isi harus tersimpan terenkripsi")
        assertTrue(rawParty!!.startsWith("v1:"), "nama pengirim harus tersimpan terenkripsi")
        assertTrue(!rawTitle.contains("Transfer") && !rawText.contains("Budi"))
        val entry = cryptoRepo.watchDay(encDay).first().single { it.id == id }
        assertEquals("Transfer masuk", entry.title)
        assertEquals("Transfer Rp50.000 dari Budi", entry.text)
        assertEquals("Budi", entry.money?.counterparty)
        assertEquals(50_000L, entry.money?.amount)
    }

    @Test fun legacyPlaintextRowsStillReadable() = runBlocking<Unit> {
        db.execute(
            """INSERT INTO notif_log (id, package, app_label, n_key, conversation, title, text, category, posted_ms, day, hidden,
               money_amount, money_kind, money_party, money_source, draft, parcel_stage, parcel_ref, handled)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL)""",
            listOf("legacy-1", "com.whatsapp", "whatsapp", "k", null, "Judul lama", "Isi lama plaintext", "Chat", 1_000, encDay),
        )
        val entry = cryptoRepo.watchDay(encDay).first().single { it.id == "legacy-1" }
        assertEquals("Judul lama", entry.title)
        assertEquals("Isi lama plaintext", entry.text)
    }

    @Test fun searchFindsDecryptedTextNotCiphertext() = runBlocking<Unit> {
        cryptoRepo.log(n("com.whatsapp", "Budi", "kode rahasia 1234", 1_000, d = encDay))
        assertEquals(1, cryptoRepo.search("rahasia").size)
        assertEquals(0, cryptoRepo.search("v1:").size, "ciphertext tidak boleh bisa dicari")
        assertEquals(0, cryptoRepo.search("x").size, "kueri 1 huruf tidak mencari")
    }

    @Test fun dedupeStillWorksWithEncryption() = runBlocking<Unit> {
        assertNotNull(cryptoRepo.log(n("com.whatsapp", "Budi", "halo", 1_000, d = encDay)))
        assertNull(cryptoRepo.log(n("com.whatsapp", "Budi", "halo", 2_000, d = encDay)), "duplikat terenkripsi tetap terdeteksi")
        assertNotNull(cryptoRepo.log(n("com.whatsapp", "Budi", "lain", 3_000, d = encDay)))
    }

    @Test fun draftsHiddenAndHandled() = runBlocking<Unit> {
        val id = notifs.log(n("com.bca", "Transaksi", "Transfer Rp50.000", 1_000, category = NotifCategory.Money).copy(money = MoneyNotif(50_000, TxKind.Expense, "Budi", "BCA")))!!
        val drafts = notifs.watchDrafts().first()
        assertEquals(MoneyNotif(50_000, TxKind.Expense, "Budi", "BCA"), drafts.single().money)
        assertEquals(DraftState.Pending, drafts.single().draft)
        assertEquals(1, notifs.watchDraftCount().first())
        notifs.setDraft(id, DraftState.Saved)
        notifs.markHandled(id, NotifAction.Transaction)
        assertEquals(0, notifs.watchDraftCount().first())
        assertEquals(NotifAction.Transaction, notifs.get(id)!!.handled)
        notifs.setHidden(id, true)
        assertTrue(notifs.watchDay(day).first().isEmpty())
        // Tersembunyi tidak ikut dicari.
        assertTrue(notifs.search("Transfer").isEmpty())
    }

    @Test fun draftDismissTransitionsAreConditional() = runBlocking<Unit> {
        val id = notifs.log(n("com.bca", "Transaksi", "Transfer Rp50.000", 1_000, category = NotifCategory.Money).copy(money = MoneyNotif(50_000, TxKind.Expense, "Budi", "BCA")))!!
        assertTrue(notifs.dismissDraftIfPending(id))
        assertEquals(DraftState.Dismissed, notifs.get(id)!!.draft)
        assertTrue(!notifs.dismissDraftIfPending(id))
        assertTrue(notifs.restoreDraftIfDismissed(id))
        assertEquals(DraftState.Pending, notifs.get(id)!!.draft)
        assertTrue(!notifs.restoreDraftIfDismissed(id))
    }

    @Test fun parcelsKeepLatestStagePerReference() = runBlocking<Unit> {
        notifs.log(n("com.shopee.id", "Pesanan", "dikemas", 1_000, key = "a", category = NotifCategory.Shopping).copy(parcel = ParcelNotif(ParcelStage.Packed, "SPX1")))
        notifs.log(n("com.shopee.id", "Pesanan", "dikirim", 2_000, key = "b", category = NotifCategory.Shopping).copy(parcel = ParcelNotif(ParcelStage.Shipped, "SPX1")))
        notifs.log(n("com.jet.jnt", "J&T", "tiba", 3_000, key = "c", category = NotifCategory.Shopping).copy(parcel = ParcelNotif(ParcelStage.Delivered, "JX9")))
        val parcels = notifs.watchParcels(0).first()
        assertEquals(listOf("SPX1" to ParcelStage.Shipped, "JX9" to ParcelStage.Delivered), parcels.map { it.ref to it.stage })
    }

    @Test fun pruneDeletesOldRowsIncludingPendingDrafts() = runBlocking<Unit> {
        notifs.log(n("com.whatsapp", "Lama", "x", 1_000, d = "2026-11-01"))
        notifs.log(n("com.bca", "T", "Rp1", 2_000, d = "2026-11-01", category = NotifCategory.Money).copy(money = MoneyNotif(1, TxKind.Expense, null, "BCA")))
        // Draf pending yang masih dalam masa simpan tetap ada.
        notifs.log(n("com.bca", "Baru", "Rp2", 3_000, category = NotifCategory.Money).copy(money = MoneyNotif(2, TxKind.Expense, null, "BCA")))
        notifs.prune(beforeDay = "2026-11-09", countsBeforeDay = "2025-10-01")
        // Baris lama terhapus, termasuk draf pending yang melewati masa simpan.
        assertTrue(notifs.watchDay("2026-11-01").first().isEmpty())
        assertTrue(notifs.watchDrafts().first().map { it.title } == listOf("Baru"))
        // Hitungan harian dipertahankan (batasnya terpisah, 400 hari).
        assertEquals(mapOf("2026-11-01" to 2), notifs.watchDailyTotals("2026-11-01", "2026-11-01").first())
        notifs.clearAll()
        assertTrue(notifs.watchDays().first().isEmpty())
    }

    @Test fun usageReplaceDayIsIdempotent() = runBlocking<Unit> {
        val sessions = listOf(UsageSession("a", 0, 60_000), UsageSession("b", 60_000, 180_000))
        val apps = listOf(AppDay("b", 120_000, 1, 120_000), AppDay("a", 60_000, 1, 60_000))
        repeat(2) { usage.replaceDay(day, sessions, apps, mapOf("a" to "Aplikasi A"), DeviceDay(day, 180_000, 5, 42)) }
        assertEquals(listOf(DeviceDay(day, 180_000, 5, 42)), usage.watchDevice(day, day).first())
        assertEquals(listOf("b", "a"), usage.watchApps(day, day).first().map { it.pkg })
        assertEquals("Aplikasi A", usage.watchApps(day, day).first().last().label)
        assertEquals(sessions, usage.watchSessions(day).first())
        assertEquals(listOf(UsageSession("a", 0, 60_000)), usage.watchSessions(day, "a").first())
        assertEquals(day, usage.lastDay())
        usage.replaceDay("2026-11-17", emptyList(), listOf(AppDay("a", 30_000, 2, 20_000)), emptyMap(), DeviceDay("2026-11-17", 30_000, 1, null))
        assertEquals(90_000L, usage.watchApps(day, "2026-11-17").first().first { it.pkg == "a" }.foregroundMs)
        assertEquals(2, usage.watchAppHistory("a", day, "2026-11-17").first().size)
        assertEquals(setOf(day, "2026-11-17"), usage.watchAppDays(day, "2026-11-17").first().keys)
        usage.pruneSessions("2026-11-17")
        assertTrue(usage.watchSessions(day).first().isEmpty())
        assertEquals(2, usage.watchDevice(day, "2026-11-17").first().size, "rekap tetap ada")
    }

    @Test fun deviceTablesNeverUpload() = runBlocking<Unit> {
        notifs.log(n("com.whatsapp", "Budi", "halo", 1_000))
        usage.replaceDay(day, emptyList(), emptyList(), emptyMap(), DeviceDay(day, 0, 0, null))
        assertNull(db.getNextCrudTransaction())
    }

    // ------------------------------------------------------------- riwayat dengar

    private val listens = ListeningRepository(db)

    @Test fun listenLogUpdatesInPlacePrunesAndNeverUploads() = runBlocking<Unit> {
        val play = ListenPlay("p1", "moe.rukamori.archivetune", "ArchiveTune", MediaTrack("Gajah", "Tulus", "Gajah", "dQw4w9WgXcQ", 240_000), 1_000, 61_000, 60_000, 10_000)
        listens.save(play)
        listens.save(play.copy(end = 121_000, listenedMs = 120_000))
        listens.save(play.copy(id = "p2", start = 500_000, end = 560_000))
        assertEquals(listOf("p2", "p1"), listens.watch(0L..1_000_000L).first().map { it.id })
        assertEquals(play.copy(end = 121_000, listenedMs = 120_000), listens.watch(100_000L..200_000L).first().single())
        assertEquals(0L, db.get("SELECT COUNT(*) FROM ps_crud") { it.getLong(0)!! })
        listens.prune(200_000)
        assertEquals(listOf("p2"), listens.watch(0L..1_000_000L).first().map { it.id })
        listens.clearAll()
        assertTrue(listens.watch(0L..1_000_000L).first().isEmpty())
    }
}
