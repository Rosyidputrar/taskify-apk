package com.rosyidputrar.taskify.feature.finance

import com.rosyidputrar.taskify.core.domain.finance.ReceiptScan
import com.rosyidputrar.taskify.core.domain.finance.TxKind
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** Hasil scan struk diterapkan ke draf transaksi tanpa menimpa ketikan pengguna. */
class TxDraftReceiptTest {
    private val fresh = TxDraft(loaded = true, walletId = "w1", date = "2026-12-20")
    private val scan = ReceiptScan(amount = 45_600, date = "2026-12-19", time = "08:15", merchant = "Indomaret")

    @Test fun emptyDraftIsFilledFromTheReceipt() {
        val d = fresh.applyReceipt(scan, "/r/1.jpg", categoryGuess = "c-snack")
        assertEquals(45_600, d.amount)
        assertEquals("2026-12-19", d.date, "tanggal struk menggantikan 'hari ini' bawaan")
        assertEquals("08:15", d.time)
        assertEquals("Indomaret", d.title)
        assertEquals("c-snack", d.categoryId)
        assertEquals("/r/1.jpg", d.receiptPath)
        assertEquals(TxKind.Expense, d.kind)
    }

    @Test fun typedValuesWin() {
        val typed = fresh.copy(amountText = "12.500", title = "Makan siang", time = "12:00", categoryId = "c-food")
        val d = typed.applyReceipt(scan, "/r/1.jpg", categoryGuess = "c-snack")
        assertEquals("12.500", d.amountText)
        assertEquals("Makan siang", d.title)
        assertEquals("12:00", d.time)
        assertEquals("c-food", d.categoryId)
    }

    @Test fun unreadFieldsStayAsTheyWere() {
        val d = fresh.applyReceipt(ReceiptScan(), "/r/1.jpg", categoryGuess = null)
        assertEquals("", d.amountText)
        assertEquals("2026-12-20", d.date)
        assertNull(d.time)
        assertEquals("", d.title)
        assertEquals("/r/1.jpg", d.receiptPath, "foto tetap dilampirkan walau teks tak terbaca")
    }

    @Test fun transferBecomesExpenseAndIncomeIgnoresTheCategoryGuess() {
        val transfer = fresh.copy(kind = TxKind.Transfer, toWalletId = "w2").applyReceipt(scan, "/r/1.jpg", "c-snack")
        assertEquals(TxKind.Expense, transfer.kind)
        assertNull(transfer.toWalletId)
        val income = fresh.copy(kind = TxKind.Income).applyReceipt(scan, "/r/1.jpg", "c-snack")
        assertEquals(TxKind.Income, income.kind)
        assertNull(income.categoryId, "kategori pengeluaran tidak dipasang ke pemasukan")
    }

    @Test fun receiptIsAnUnsavedChangeAndSurvivesProcessDeath() {
        val d = fresh.applyReceipt(scan, "/r/1.jpg", null)
        assertNotEquals(fresh.editable(), fresh.copy(receiptPath = "/r/1.jpg").editable(), "foto struk = perubahan")
        val back = TxDraft.fromSaved(d.toSaved())
        assertEquals("/r/1.jpg", back.receiptPath)
        assertEquals(d.editable(), back.editable())
        // Draf lama (sebelum ada kolom struk) tetap terbaca.
        assertNull(TxDraft.fromSaved(d.toSaved().dropLast(1)).receiptPath)
    }

    @Test fun scanningFlagIsNotPersisted() {
        val back = TxDraft.fromSaved(fresh.copy(scanning = true).toSaved())
        assertEquals(false, back.scanning)
    }
}
