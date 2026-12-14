package com.rosyidputrar.taskify.core.store

import com.powersync.PowerSyncDatabase
import com.powersync.inMemory
import com.rosyidputrar.taskify.core.domain.finance.BudgetLevel
import com.rosyidputrar.taskify.core.domain.finance.CategoryKind
import com.rosyidputrar.taskify.core.domain.finance.DebtDirection
import com.rosyidputrar.taskify.core.domain.finance.FinanceException
import com.rosyidputrar.taskify.core.domain.finance.TxInput
import com.rosyidputrar.taskify.core.domain.finance.TxKind
import com.rosyidputrar.taskify.core.domain.finance.WalletType
import com.rosyidputrar.taskify.core.domain.finance.debtOpenTxId
import com.rosyidputrar.taskify.core.domain.finance.debtSettleTxId
import com.rosyidputrar.taskify.core.domain.finance.recurringTxId
import com.rosyidputrar.taskify.core.domain.tasks.RecurrenceFreq
import com.rosyidputrar.taskify.core.domain.tasks.RecurrenceState
import com.rosyidputrar.taskify.core.domain.tasks.buildRule
import com.rosyidputrar.taskify.core.domain.files.EntityType
import com.rosyidputrar.taskify.core.store.cross.TrashRepository
import com.rosyidputrar.taskify.core.store.finance.CategoryInput
import com.rosyidputrar.taskify.core.store.finance.DebtInput
import com.rosyidputrar.taskify.core.store.finance.FinanceRepository
import com.rosyidputrar.taskify.core.store.finance.OccurrenceOutcome
import com.rosyidputrar.taskify.core.store.finance.RecurringInput
import com.rosyidputrar.taskify.core.store.finance.TxFilter
import com.rosyidputrar.taskify.core.store.finance.WalletInput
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FinanceRepositoryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val db = PowerSyncDatabase.inMemory(TaskifySchema.schema, scope)
    private val finance = FinanceRepository(db) { "u" }
    private val today = "2026-10-07"

    @After fun tearDown() = runBlocking {
        db.close()
        scope.cancel()
    }

    private suspend fun setup(): Triple<String, String, String> {
        val cash = finance.createWallet(WalletInput("Tunai", WalletType.Cash, 100_000, "emerald", "banknote"))
        val bank = finance.createWallet(WalletInput("Bank", WalletType.Bank, 1_000_000, "sky", "landmark"))
        val food = finance.createCategory(CategoryInput("Makan", CategoryKind.Expense, "orange", "utensils"))
        return Triple(cash, bank, food)
    }

    /** Transaksi dari notifikasi menyimpan aplikasi asalnya (lokal) supaya daftar memakai ikon aplikasi itu. */
    @Test fun notificationSourceTravelsWithTheTransaction() = runBlocking {
        val (cash, _, food) = setup()
        val fromBca = finance.createTx(
            TxInput(TxKind.Expense, 50_000, cash, categoryId = food, occurredOn = today, note = "Dari notifikasi BCA"),
            source = "com.bca" to "BCA mobile",
        )
        val manual = finance.createTx(TxInput(TxKind.Expense, 10_000, cash, occurredOn = today))
        val tx = finance.getTransaction(fromBca)!!
        assertEquals("com.bca", tx.sourcePackage)
        assertEquals("BCA mobile", tx.sourceLabel)
        assertEquals("Makan", tx.categoryName) // kategori tetap ada
        assertNull(finance.getTransaction(manual)!!.sourcePackage)
        val listed = finance.watchTransactions(TxFilter(from = today, to = today)).first().associateBy { it.id }
        assertEquals("com.bca", listed.getValue(fromBca).sourcePackage)
        // Asal tetap setelah transaksi diubah, dihapus ke Sampah, lalu dipulihkan.
        finance.updateTx(fromBca, TxInput(TxKind.Expense, 55_000, cash, categoryId = food, occurredOn = today, title = "Makan malam"))
        finance.removeTx(fromBca)
        finance.restoreTx(fromBca)
        assertEquals("com.bca", finance.getTransaction(fromBca)!!.sourcePackage)
    }

    @Test fun olderNotificationTransactionsAreMatchedOnlyWhenUnambiguous() = runBlocking {
        val (cash, _, _) = setup()
        suspend fun notif(id: String, pkg: String, label: String, amount: Long, source: String?, draft: String = "saved") = db.execute(
            "INSERT INTO notif_log (id, package, app_label, money_amount, money_kind, money_source, draft, day, posted_ms) VALUES (?, ?, ?, ?, 'out', ?, ?, ?, 0)",
            listOf(id, pkg, label, amount, source, draft, today),
        )
        // Cocok tepat satu: BCA 50.000 hari ini, catatan "Dari notifikasi BCA".
        notif("n1", "com.bca", "BCA mobile", 50_000, "BCA")
        val bca = finance.createTx(TxInput(TxKind.Expense, 50_000, cash, occurredOn = today, note = "Dari notifikasi BCA"))
        // Tanpa sumber bank → catatan memakai nama aplikasi.
        notif("n2", "id.dana", "DANA", 12_000, null)
        val dana = finance.createTx(TxInput(TxKind.Expense, 12_000, cash, occurredOn = today, note = "Dari notifikasi DANA"))
        // Ambigu: dua aplikasi berbeda dengan nominal & label sama → tidak ditebak.
        notif("n3", "com.gojek.app", "Gojek", 30_000, "GoPay")
        notif("n4", "com.gojek.gopay", "GoPay", 30_000, "GoPay")
        val ambiguous = finance.createTx(TxInput(TxKind.Expense, 30_000, cash, occurredOn = today, note = "Dari notifikasi GoPay"))
        // Draf yang belum disetujui tidak dihitung.
        notif("n5", "com.jago", "Jago", 7_000, "Jago", draft = "pending")
        val pending = finance.createTx(TxInput(TxKind.Expense, 7_000, cash, occurredOn = today, note = "Dari notifikasi Jago"))
        // Transaksi manual dengan nominal sama tanpa catatan notifikasi tidak disentuh.
        val manual = finance.createTx(TxInput(TxKind.Expense, 50_000, cash, occurredOn = today))
        // Asal yatim (transaksinya sudah tidak ada) dibersihkan.
        db.execute("INSERT INTO tx_sources (id, package, app_label) VALUES ('hilang', 'x', 'X')")

        assertEquals(2, finance.backfillNotificationSources())
        assertEquals("com.bca", finance.getTransaction(bca)!!.sourcePackage)
        assertEquals("id.dana", finance.getTransaction(dana)!!.sourcePackage)
        assertNull(finance.getTransaction(ambiguous)!!.sourcePackage)
        assertNull(finance.getTransaction(pending)!!.sourcePackage)
        assertNull(finance.getTransaction(manual)!!.sourcePackage)
        assertEquals(0L, db.get("SELECT COUNT(*) FROM tx_sources WHERE id = 'hilang'") { it.getLong(0)!! })
        // Dijalankan lagi: tidak ada yang berubah / dobel.
        assertEquals(0, finance.backfillNotificationSources())
        assertEquals(2L, db.get("SELECT COUNT(*) FROM tx_sources") { it.getLong(0)!! })
    }

    @Test fun draftSaveIsAtomicAndIdempotent() = runBlocking {
        val (_, bank, food) = setup()
        db.execute(
            "INSERT INTO notif_log (id, package, app_label, money_amount, money_kind, money_source, draft, day, posted_ms) VALUES (?, ?, ?, ?, 'expense', ?, 'pending', ?, 0)",
            listOf("draft-1", "com.bca", "BCA mobile", 50_000, "BCA", today),
        )
        val input = TxInput(TxKind.Expense, 50_000, bank, categoryId = food, occurredOn = today, title = "Kopi", note = "Dari notifikasi BCA")
        val txId = finance.createTxFromDraft("draft-1", input, source = "com.bca" to "BCA mobile")
        assertTrue(txId != null)
        assertEquals("saved", db.get("SELECT draft FROM notif_log WHERE id = 'draft-1'") { it.getString(0) ?: "" })
        assertEquals("tx", db.get("SELECT handled FROM notif_log WHERE id = 'draft-1'") { it.getString(0) ?: "" })
        assertEquals("com.bca", finance.getTransaction(txId)!!.sourcePackage)
        // Ketukan kedua tidak membuat transaksi dobel.
        assertNull(finance.createTxFromDraft("draft-1", input, source = "com.bca" to "BCA mobile"))
        assertEquals(1, finance.watchTransactions(TxFilter(today, today)).first().size)
        // Urungkan membuka draf lagi dan menghapus lunak transaksinya.
        assertTrue(finance.undoTxFromDraft("draft-1", txId))
        assertEquals("pending", db.get("SELECT draft FROM notif_log WHERE id = 'draft-1'") { it.getString(0) ?: "" })
        assertTrue(finance.watchTransactions(TxFilter(today, today)).first().isEmpty())
        assertFalse(finance.undoTxFromDraft("draft-1", txId))
    }

    @Test fun draftSettleIsAtomicAndUndoable() = runBlocking {
        val (_, bank, _) = setup()
        val debtId = finance.createDebt(DebtInput(DebtDirection.Borrowed, "Andi", 75_000, null, null, null), today)
        val debt = finance.watchDebts().first().single { it.id == debtId }
        db.execute(
            "INSERT INTO notif_log (id, package, app_label, money_amount, money_kind, money_source, draft, day, posted_ms) VALUES (?, ?, ?, ?, 'expense', ?, 'pending', ?, 0)",
            listOf("draft-debt", "com.bca", "BCA mobile", 75_000, "BCA", today),
        )
        assertTrue(finance.settleDebtFromDraft("draft-debt", debt, bank, today))
        assertTrue(finance.watchDebts().first().single { it.id == debtId }.settled)
        assertEquals("saved", db.get("SELECT draft FROM notif_log WHERE id = 'draft-debt'") { it.getString(0) ?: "" })
        assertEquals(75_000, finance.getTransaction(debtSettleTxId(debtId))!!.amount)
        assertFalse(finance.settleDebtFromDraft("draft-debt", debt, bank, today))
        assertTrue(finance.unsettleDebtFromDraft("draft-debt", debtId))
        assertFalse(finance.watchDebts().first().single { it.id == debtId }.settled)
        assertEquals("pending", db.get("SELECT draft FROM notif_log WHERE id = 'draft-debt'") { it.getString(0) ?: "" })
        assertFalse(finance.unsettleDebtFromDraft("draft-debt", debtId))
    }

    @Test fun balancesTotalsAndBreakdownFollowWebappRules() = runBlocking {
        val (cash, bank, food) = setup()
        finance.createTx(TxInput(TxKind.Expense, 25_000, cash, categoryId = food, occurredOn = today, occurredTime = "12:15", title = "Makan siang"))
        finance.createTx(TxInput(TxKind.Income, 5_000_000, bank, occurredOn = today, title = "Gaji"))
        finance.createTx(TxInput(TxKind.Transfer, 200_000, bank, toWalletId = cash, categoryId = food, occurredOn = "2026-10-06"))
        finance.createDebt(DebtInput(DebtDirection.Lent, "Andi", 50_000, null, null, cash), today)

        val wallets = finance.watchWallets().first().associateBy { it.name }
        assertEquals(100_000 - 25_000 + 200_000 - 50_000L, wallets["Tunai"]!!.balance)
        assertEquals(1_000_000 + 5_000_000 - 200_000L, wallets["Bank"]!!.balance)
        assertEquals(3, wallets["Tunai"]!!.txCount)

        val totals = finance.watchPeriodTotals("2026-10-01", "2026-10-31").first()
        assertEquals(5_000_000, totals.income)
        assertEquals(25_000, totals.expense) // transfer & hutang tidak dihitung
        assertEquals(2, totals.count)

        val slices = finance.watchCategoryBreakdown("2026-10-01", "2026-10-31", CategoryKind.Expense).first()
        assertEquals(listOf("Makan" to 25_000L), slices.map { it.name to it.total })
        assertEquals(25_000, finance.watchDailyTotals("2026-10-01", "2026-10-31").first()[today]!!.expense)

        val rows = finance.watchTransactions(TxFilter("2026-10-01", "2026-10-31")).first()
        assertEquals(4, rows.size)
        val transfer = rows.first { it.kind == TxKind.Transfer }
        assertNull(transfer.categoryId) // transfer tanpa kategori
        assertEquals("Tunai", transfer.toWalletName)
        assertEquals(listOf("Makan siang"), finance.watchTransactions(TxFilter("2026-10-01", "2026-10-31", search = "makan")).first().map { it.displayTitle })
        assertEquals(2, finance.watchTransactions(TxFilter("2026-10-01", "2026-10-31", walletId = bank)).first().size)
        assertEquals(1, finance.watchTransactions(TxFilter("2026-10-01", "2026-10-31", kind = TxKind.Income)).first().size)
    }

    @Test fun editRemoveRestoreAndWalletRules() = runBlocking {
        val (cash, bank, food) = setup()
        val id = finance.createTx(TxInput(TxKind.Expense, 10_000, cash, categoryId = food, occurredOn = today))
        finance.updateTx(id, TxInput(TxKind.Expense, 12_000, bank, categoryId = food, occurredOn = today, title = "Kopi"))
        assertEquals(12_000, finance.getTransaction(id)!!.amount)
        assertEquals("Bank", finance.getTransaction(id)!!.walletName)
        assertFailsWith<FinanceException> { finance.removeWallet(bank) }
        finance.removeTx(id)
        assertTrue(finance.watchTransactions(TxFilter("2026-10-01", "2026-10-31")).first().isEmpty())
        finance.restoreTx(id)
        assertEquals(1, finance.watchTransactions(TxFilter("2026-10-01", "2026-10-31")).first().size)
        finance.removeWallet(cash) // tanpa transaksi → boleh dihapus
        finance.setWalletArchived(bank, true)
        assertEquals(0, finance.watchWallets(includeArchived = false).first().size)
        assertEquals(1, finance.watchWallets().first().size)
    }

    @Test fun budgetsAndRestoreClash() = runBlocking {
        val (cash, _, food) = setup()
        finance.saveBudget(null, food, 100_000, 80, "2026-10-01")
        finance.saveBudget(null, null, 1_000_000, 80, "2026-10-01")
        finance.createTx(TxInput(TxKind.Expense, 85_000, cash, categoryId = food, occurredOn = today))
        val budgets = finance.watchBudgets("2026-10-01", "2026-10-31").first()
        assertEquals(listOf("Total pengeluaran", "Makan"), budgets.map { it.name })
        assertEquals(BudgetLevel.Warn, budgets[1].level)
        assertEquals(85_000, budgets[0].spent)
        assertTrue(finance.watchBudgets("2026-09-01", "2026-09-30").first().isEmpty()) // belum berlaku
        assertFailsWith<FinanceException> { finance.saveBudget(null, food, 0, 80, "2026-10-01") }

        val foodBudget = budgets[1].id
        finance.removeBudget(foodBudget)
        finance.saveBudget(null, food, 50_000, 90, "2026-10-01")
        assertFalse(finance.restoreBudget(foodBudget)) // sudah ada anggaran baru untuk kategori itu
    }

    @Test fun recurringPostsWithDeterministicIdsAndNoDuplicates() = runBlocking {
        val (cash, _, food) = setup()
        val rule = buildRule(RecurrenceState(RecurrenceFreq.Monthly), "2026-08-31")!!
        finance.saveRecurring(RecurringInput(kind = TxKind.Expense, amount = 186_000, walletId = cash, toWalletId = null, categoryId = food,
            title = "Listrik", note = null, rrule = rule, startOn = "2026-08-31", endOn = null, autoPost = true), today)
        val r = finance.watchRecurring().first().single()
        assertEquals("2026-08-31", r.nextRunOn)

        assertEquals(2, finance.processDueRecurring(today)) // 31 Agu + 30 Sep
        assertEquals("2026-10-31", finance.watchRecurring().first().single().nextRunOn)
        assertEquals(0, finance.processDueRecurring(today))
        assertEquals("Listrik", finance.getTransaction(recurringTxId(r.id, "2026-09-30"))!!.title)

        // Perangkat lain yang belum tahu next_run_on baru memproses ulang → ID sama, tidak dobel.
        db.execute("UPDATE recurring_transactions SET next_run_on = '2026-08-31' WHERE id = ?", listOf(r.id))
        assertEquals(0, finance.processDueRecurring(today))
        assertEquals(2, finance.watchTransactions(TxFilter("2026-08-01", "2026-10-31")).first().size)

        // Manual: Catat / Lewati.
        finance.saveRecurring(RecurringInput(kind = TxKind.Income, amount = 5_000_000, walletId = cash, toWalletId = null, categoryId = null,
            title = "Gaji", note = null, rrule = buildRule(RecurrenceState(RecurrenceFreq.Monthly), "2026-10-01")!!, startOn = "2026-10-01", endOn = null, autoPost = false), today)
        val gaji = finance.watchRecurring().first().first { it.title == "Gaji" }
        assertTrue(gaji.isDue(today))
        assertEquals(0, finance.processDueRecurring(today)) // manual tidak diproses otomatis
        assertEquals(OccurrenceOutcome.POSTED, finance.postOccurrence(gaji))
        val afterPost = finance.watchRecurring().first().first { it.title == "Gaji" }
        assertEquals("2026-11-01", afterPost.nextRunOn)
        assertTrue(finance.skipOccurrence(afterPost))
        assertEquals("2026-12-01", finance.watchRecurring().first().first { it.title == "Gaji" }.nextRunOn)

        finance.setRecurringActive(afterPost, false, today)
        assertFalse(finance.watchRecurring().first().first { it.title == "Gaji" }.active)
    }

    @Test fun processDueRecurringReportsPartialFailureWithoutRollingBackOtherSeries() = runBlocking {
        val (cash, _, food) = setup()
        val rule = buildRule(RecurrenceState(RecurrenceFreq.Monthly), today)!!
        finance.saveRecurring(
            RecurringInput(
                kind = TxKind.Expense, amount = 10_000, walletId = cash, toWalletId = null, categoryId = food,
                title = "Kopi", note = null, rrule = rule, startOn = today, endOn = null, autoPost = true,
            ),
            today,
        )
        // Seri kedua sengaja tidak valid (nominal 0, hanya mungkin dari data sinkron rusak).
        // normalisasi melempar FinanceException di dalam transaksi seri itu saja.
        db.execute(
            """INSERT INTO recurring_transactions (id, user_id, kind, amount, wallet_id, title, rrule, start_on, next_run_on, auto_post, is_active, created_at, updated_at)
               VALUES ('rusak', 'u', 'expense', 0, ?, 'Rusak', ?, ?, ?, 1, 1, '2026-10-01T00:00:00Z', '2026-10-01T00:00:00Z')""",
            listOf(cash, rule, today, today),
        )

        val result = finance.processDueRecurringDetailed(today)

        assertEquals(1, result.posted)
        assertEquals(1, result.failed)
        assertEquals(1, result.failures.size)
        assertEquals("rusak", result.failures.single().recurringId)
        // Seri pertama tetap tersimpan & maju; seri gagal tidak berubah dan dicoba lagi nanti.
        assertEquals(1, finance.watchTransactions(TxFilter(today, today)).first().size)
        assertEquals("2026-11-07", finance.watchRecurring().first().first { it.title == "Kopi" }.nextRunOn)
        assertEquals(today, finance.watchRecurring().first().first { it.title == "Rusak" }.nextRunOn)
        // Pemanggil lama tetap mendapat jumlah posted (tanpa exception).
        assertEquals(0, finance.processDueRecurring(today), "kedua seri sudah tidak jatuh tempo / gagal lagi")
    }

    @Test fun editingDebtTransactionSyncsDebtAndSettleTransaction() = runBlocking {
        val (cash, bank, _) = setup()
        val id = finance.createDebt(DebtInput(DebtDirection.Lent, "Andi", 500_000, null, null, cash), today)
        val openId = debtOpenTxId(id)
        assertEquals(500_000, finance.getTransaction(openId)!!.amount)

        // Ubah nominal transaksi pembuka → baris hutang ikut berubah.
        finance.updateTx(openId, TxInput(TxKind.Expense, 300_000, cash, occurredOn = today, title = "Pinjamkan ke Andi"))
        assertEquals(300_000, finance.watchDebts().first().single().amount)
        assertEquals(300_000, finance.getTransaction(openId)!!.amount)

        // Lunas memakai nominal BARU (300 rb, bukan 500 rb lama).
        finance.settleDebt(finance.watchDebts().first().single(), cash, today)
        assertEquals(300_000, finance.getTransaction(debtSettleTxId(id))!!.amount)
        assertEquals(100_000, finance.watchWallets().first().first { it.id == cash }.balance)
        assertEquals(1_000_000, finance.watchWallets().first().first { it.id == bank }.balance)

        // Ubah nominal transaksi pelunasan → hutang + transaksi pembuka ikut berubah.
        finance.updateTx(debtSettleTxId(id), TxInput(TxKind.Income, 250_000, cash, occurredOn = today, title = "Pelunasan dari Andi"))
        assertEquals(250_000, finance.watchDebts().first().single().amount)
        assertEquals(250_000, finance.getTransaction(openId)!!.amount)
        assertEquals(100_000 - 250_000 + 250_000L, finance.watchWallets().first().first { it.id == cash }.balance)

        // Jenis transaksi hutang tidak bisa diubah (ditentukan arah hutang).
        assertFailsWith<FinanceException> {
            finance.updateTx(openId, TxInput(TxKind.Income, 250_000, cash, occurredOn = today, title = "Pinjamkan ke Andi"))
        }

        // Round-trip: batal lunas → lunas lagi → hapus hutang, saldo kembali seperti semula.
        finance.unsettleDebt(finance.watchDebts().first().single())
        assertEquals(0L, db.get("SELECT COUNT(*) FROM transactions WHERE id = ? AND deleted_at IS NULL", listOf(debtSettleTxId(id))) { it.getLong(0)!! })
        assertEquals(100_000 - 250_000L, finance.watchWallets().first().first { it.id == cash }.balance)
        finance.settleDebt(finance.watchDebts().first().single(), cash, today)
        assertEquals(250_000, finance.getTransaction(debtSettleTxId(id))!!.amount)
        finance.removeDebt(finance.watchDebts().first().single())
        assertTrue(finance.watchDebts().first().isEmpty())
        assertEquals(0L, db.get("SELECT COUNT(*) FROM transactions WHERE debt_id = ? AND deleted_at IS NULL", listOf(id)) { it.getLong(0)!! })
        assertEquals(100_000, finance.watchWallets().first().first { it.id == cash }.balance)
    }

    @Test fun debtTransactionsCannotBeDeletedDirectly() = runBlocking {
        val (cash, _, _) = setup()
        val id = finance.createDebt(DebtInput(DebtDirection.Lent, "Andi", 500_000, null, null, cash), today)
        // Transaksi pembuka hutang bukan transaksi biasa: hapus langsung ditolak...
        assertFalse(finance.removeTx(debtOpenTxId(id)))
        assertEquals(0L, db.get("SELECT count(*) FROM transactions WHERE id = ? AND deleted_at IS NOT NULL", listOf(debtOpenTxId(id))) { it.getLong(0)!! })
        finance.settleDebt(finance.watchDebts().first().single(), cash, today)
        // ...termasuk transaksi pelunasan (kalau dihapus, hutang tetap "Lunas" tanpa uang masuk).
        assertFalse(finance.removeTx(debtSettleTxId(id)))
        assertTrue(finance.watchDebts().first().single().settled)
        // Transaksi biasa tetap bisa dihapus seperti sebelumnya.
        val normal = finance.createTx(TxInput(TxKind.Expense, 15_000, cash, occurredOn = today))
        assertTrue(finance.removeTx(normal))
        assertEquals(1L, db.get("SELECT count(*) FROM transactions WHERE id = ? AND deleted_at IS NOT NULL", listOf(normal)) { it.getLong(0)!! })
    }

    @Test fun restoringDebtTransactionFromTrashRestoresTheDebt() = runBlocking {
        val (cash, _, _) = setup()
        val id = finance.createDebt(DebtInput(DebtDirection.Lent, "Andi", 100_000, null, null, cash), today)
        finance.removeDebt(finance.watchDebts().first().single())
        assertTrue(finance.watchDebts().first().isEmpty())
        assertEquals(1L, db.get("SELECT count(*) FROM transactions WHERE debt_id = ? AND deleted_at IS NOT NULL", listOf(id)) { it.getLong(0)!! })

        // Pulihkan transaksi pembuka dari Sampah → hutangnya (dan seluruh transaksi seri) ikut hidup.
        TrashRepository(db).restore(EntityType.Transaction, debtOpenTxId(id))
        assertEquals(1, finance.watchDebts().first().size)
        assertEquals(0L, db.get("SELECT count(*) FROM transactions WHERE debt_id = ? AND deleted_at IS NOT NULL", listOf(id)) { it.getLong(0)!! })
    }

    @Test fun editingBudgetInLaterMonthKeepsPastMonthStatus() = runBlocking {
        val (cash, _, food) = setup()
        finance.createTx(TxInput(TxKind.Expense, 85_000, cash, categoryId = food, occurredOn = "2026-10-05"))
        finance.saveBudget(null, food, 100_000, 80, "2026-10-01")
        val october = finance.watchBudgets("2026-10-01", "2026-10-31").first().single { it.categoryId == food }
        assertEquals(100_000, october.amount)
        assertEquals(BudgetLevel.Warn, october.level)

        // Edit nomimal saat melihat November: status Oktober TIDAK boleh berubah retroaktif.
        finance.saveBudget(october.id, food, 1_000_000, 80, "2026-11-01")
        val octoberAfter = finance.watchBudgets("2026-10-01", "2026-10-31").first().single { it.categoryId == food }
        assertEquals(100_000, octoberAfter.amount, "nominal Oktober harus tetap nominal saat itu")
        assertEquals(BudgetLevel.Warn, octoberAfter.level)
        val november = finance.watchBudgets("2026-11-01", "2026-11-30").first().single { it.categoryId == food }
        assertEquals(1_000_000, november.amount)
        assertEquals(0, november.spent)
    }

    @Test fun editingBudgetWithoutHistoryStillPreservesPastMonth() = runBlocking {
        val (cash, _, food) = setup()
        finance.createTx(TxInput(TxKind.Expense, 85_000, cash, categoryId = food, occurredOn = "2026-10-05"))
        finance.saveBudget(null, food, 100_000, 80, "2026-10-01")
        // Simulasikan anggaran dari versi lama: belum punya riwayat lokal sama sekali.
        db.execute("DELETE FROM budget_amounts")
        val october = finance.watchBudgets("2026-10-01", "2026-10-31").first().single { it.categoryId == food }
        finance.saveBudget(october.id, food, 1_000_000, 80, "2026-11-01")
        assertEquals(100_000, finance.watchBudgets("2026-10-01", "2026-10-31").first().single { it.categoryId == food }.amount)
        assertEquals(1_000_000, finance.watchBudgets("2026-11-01", "2026-11-30").first().single { it.categoryId == food }.amount)
    }

    @Test fun recurringPostRevivesTrashedRowAndSkipIsHonest() = runBlocking {
        val (cash, _, food) = setup()
        finance.saveRecurring(
            RecurringInput(
                kind = TxKind.Expense, amount = 10_000, walletId = cash, toWalletId = null, categoryId = food,
                title = "Kopi", note = null, rrule = buildRule(RecurrenceState(RecurrenceFreq.Monthly), today)!!,
                startOn = today, endOn = null, autoPost = false,
            ),
            today,
        )
        val r = finance.watchRecurring().first().single()
        val txId = recurringTxId(r.id, today)
        assertEquals(OccurrenceOutcome.POSTED, finance.postOccurrence(r))
        assertEquals(1, finance.watchTransactions(TxFilter(today, today)).first().size)

        // Transaksi kejadian ini dibuang ke Sampah. "Catat" berikutnya harus menghidupkannya.
        assertTrue(finance.removeTx(txId))
        assertTrue(finance.watchTransactions(TxFilter(today, today)).first().isEmpty())
        db.execute("UPDATE recurring_transactions SET next_run_on = ? WHERE id = ?", listOf(today, r.id))
        assertEquals(OccurrenceOutcome.REVIVED, finance.postOccurrence(finance.watchRecurring().first().single()))
        assertEquals(1, finance.watchTransactions(TxFilter(today, today)).first().size)

        // Baris aktif untuk tanggal yang sama tidak diduplikasi dan dilaporkan dengan jujur.
        db.execute("UPDATE recurring_transactions SET next_run_on = ? WHERE id = ?", listOf(today, r.id))
        assertEquals(OccurrenceOutcome.ALREADY_POSTED, finance.postOccurrence(finance.watchRecurring().first().single()))
        assertEquals(1, finance.watchTransactions(TxFilter(today, today)).first().size)

        // "Lewati" hanya memajukan jadwal, tanpa transaksi baru.
        db.execute("UPDATE recurring_transactions SET next_run_on = ? WHERE id = ?", listOf(today, r.id))
        assertTrue(finance.skipOccurrence(finance.watchRecurring().first().single()))
        assertEquals("2026-11-07", finance.watchRecurring().first().single().nextRunOn)
        assertEquals(1, finance.watchTransactions(TxFilter(today, today)).first().size)

        // Tanpa jadwal berikutnya, kedua aksi melaporkan tidak ada kejadian (bukan sukses palsu).
        db.execute("UPDATE recurring_transactions SET next_run_on = NULL WHERE id = ?", listOf(r.id))
        val done = finance.watchRecurring().first().single()
        assertFalse(finance.skipOccurrence(done))
        assertEquals(OccurrenceOutcome.NO_OCCURRENCE, finance.postOccurrence(done))
    }

    @Test fun saveBudgetRejectsDuplicateCategory() = runBlocking {
        val (_, _, food) = setup()
        finance.saveBudget(null, food, 100_000, 80, "2026-10-01")
        assertFailsWith<FinanceException> { finance.saveBudget(null, food, 50_000, 90, "2026-10-01") }
        finance.saveBudget(null, null, 1_000_000, 80, "2026-10-01")
        assertFailsWith<FinanceException> { finance.saveBudget(null, null, 2_000_000, 80, "2026-10-01") }
        assertEquals(2, finance.watchBudgets("2026-10-01", "2026-10-31").first().size)
        // Setelah anggaran lama dihapus, membuat baru untuk kategori yang sama boleh lagi.
        val foodBudget = finance.watchBudgets("2026-10-01", "2026-10-31").first().first { it.categoryId == food }
        finance.removeBudget(foodBudget.id)
        finance.saveBudget(null, food, 50_000, 90, "2026-10-01")
        assertEquals(2, finance.watchBudgets("2026-10-01", "2026-10-31").first().size)
    }

    @Test fun backfillSkipsScanWhenNoCandidateButStillCleansOrphans() = runBlocking {
        val (cash, _, _) = setup()
        // Asal yatim dibersihkan walau tidak ada transaksi yang butuh backfill.
        db.execute("INSERT INTO tx_sources (id, package, app_label) VALUES ('hilang', 'x', 'X')")
        assertEquals(0, finance.backfillNotificationSources())
        assertEquals(0L, db.get("SELECT COUNT(*) FROM tx_sources WHERE id = 'hilang'") { it.getLong(0)!! })
        // Transaksi manual tanpa catatan notifikasi tidak memicu pemindaian.
        finance.createTx(TxInput(TxKind.Expense, 10_000, cash, occurredOn = today))
        assertEquals(0, finance.backfillNotificationSources())
    }

    @Test fun debtsOpenSettleUnsettleRemove() = runBlocking {
        val (cash, bank, _) = setup()
        val id = finance.createDebt(DebtInput(DebtDirection.Borrowed, "Budi", 300_000, "2026-10-01", "beli laptop", bank), today)
        var debt = finance.watchDebts().first().single()
        assertTrue(debt.isOverdue(today))
        assertEquals(1_300_000, finance.watchWallets().first().first { it.id == bank }.balance)

        finance.settleDebt(debt, cash, today)
        debt = finance.watchDebts().first().single()
        assertTrue(debt.settled)
        assertEquals("Pelunasan ke Budi", finance.getTransaction(debtSettleTxId(id))!!.title)
        assertEquals(100_000 - 300_000L, finance.watchWallets().first().first { it.id == cash }.balance)

        finance.unsettleDebt(debt)
        assertEquals(100_000, finance.watchWallets().first().first { it.id == cash }.balance)
        finance.settleDebt(finance.watchDebts().first().single(), cash, today) // hidupkan lagi baris lama
        assertEquals(-200_000, finance.watchWallets().first().first { it.id == cash }.balance)

        finance.removeDebt(finance.watchDebts().first().single())
        assertTrue(finance.watchDebts().first().isEmpty())
        assertEquals(100_000, finance.watchWallets().first().first { it.id == cash }.balance)
        assertEquals(1_000_000, finance.watchWallets().first().first { it.id == bank }.balance)
        assertEquals(0, finance.watchPeriodTotals("2026-10-01", "2026-10-31").first().count)
    }
}
