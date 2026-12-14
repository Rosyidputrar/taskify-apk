package com.rosyidputrar.taskify.core.domain.finance

import com.rosyidputrar.taskify.core.domain.device.MoneyNotif
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class DraftApprovalTest {
    private val bca = Wallet("w-bca", "BCA", WalletType.Bank, 0, null, null, 0.0, false)
    private val gopay = Wallet("w-gopay", "GoPay", WalletType.EWallet, 0, null, null, 1.0, false)
    private val tunai = Wallet("w-cash", "Tunai", WalletType.Cash, 0, null, null, 2.0, false)
    private val archivedBca = bca.copy(id = "w-bca-old", archived = true)
    private val food = Category("c-food", "Makan", CategoryKind.Expense, null, null, 0.0)
    private val salary = Category("c-salary", "Gaji", CategoryKind.Income, null, null, 0.0)

    private fun input(
        pkg: String = "com.bca",
        amount: Long = 35_000,
        kind: TxKind = TxKind.Expense,
        party: String? = "Kopi Kenangan",
        source: String = "BCA",
        title: String? = "Transaksi Berhasil",
        text: String? = "Pembayaran QRIS Rp35.000 ke KOPI KENANGAN berhasil",
    ) = DraftApprovalInput(pkg, source, title, text, MoneyNotif(amount, kind, party, source))

    @Test fun cashAndArchivedWalletsAreNeverEligible() {
        assertEquals(listOf(bca, gopay), DraftApproval.eligibleWallets(listOf(bca, tunai, archivedBca, gopay)))
        val decision = DraftApproval.decide(input(), listOf(tunai), listOf(food), emptyList(), mapOf("com.bca" to tunai.id), emptyMap())
        assertEquals(DraftApprovalDecision.NeedsReview(DraftReviewReason.NoEligibleWallet), decision)
        assertNull(DraftApproval.suggestedWallet(input(), listOf(tunai), emptyMap()))
    }

    @Test fun rememberedWalletMustStillBeEligible() {
        val decision =
            DraftApproval.decide(
                input(),
                listOf(archivedBca, gopay),
                listOf(food),
                emptyList(),
                mapOf("com.bca" to archivedBca.id),
                emptyMap(),
            )
        // Pemetaan lama ke dompet arsip diabaikan; GoPay adalah satu-satunya dompet eligible.
        assertIs<DraftApprovalDecision.Save>(decision)
        assertEquals(gopay, decision.wallet)
    }

    @Test fun uniqueNameMatchAndSingleEligibleWalletCanSave() {
        val byName = DraftApproval.decide(input(), listOf(gopay, bca, tunai), listOf(food), emptyList(), emptyMap(), emptyMap())
        assertIs<DraftApprovalDecision.Save>(byName)
        assertEquals(bca, byName.wallet)

        val dana = input(pkg = "id.dana", source = "DANA", party = "Warung", title = "DANA", text = "Pembayaran Rp20.000 berhasil")
        val single = DraftApproval.decide(dana, listOf(tunai, gopay), listOf(food), emptyList(), emptyMap(), emptyMap())
        assertIs<DraftApprovalDecision.Save>(single)
        assertEquals(gopay, single.wallet)
    }

    @Test fun ambiguousWalletsNeedReview() {
        val dana = input(pkg = "id.dana", source = "DANA", party = "Warung", title = "DANA", text = "Pembayaran Rp20.000 berhasil")
        val decision = DraftApproval.decide(dana, listOf(bca, gopay), listOf(food), emptyList(), emptyMap(), emptyMap())
        assertEquals(DraftApprovalDecision.NeedsReview(DraftReviewReason.AmbiguousWallet), decision)
    }

    @Test fun directSaveUsesOnlyLearnedCategory() {
        val learned =
            DraftApproval.decide(
                input(),
                listOf(bca),
                listOf(food, salary),
                emptyList(),
                emptyMap(),
                mapOf("kopi kenangan" to food.id),
            )
        assertIs<DraftApprovalDecision.Save>(learned)
        assertEquals(food, learned.category)

        val wrongKind =
            DraftApproval.decide(
                input(),
                listOf(bca),
                listOf(food, salary),
                emptyList(),
                emptyMap(),
                mapOf("kopi kenangan" to salary.id),
            )
        assertIs<DraftApprovalDecision.Save>(wrongKind)
        assertNull(wrongKind.category)
    }

    @Test fun matchedDebtSettlesInsteadOfSaving() {
        val debt = Debt("d1", DebtDirection.Borrowed, "Kopi Kenangan", 35_000, null, null, null, "2026-11-01")
        val decision = DraftApproval.decide(input(), listOf(bca), listOf(food), listOf(debt), emptyMap(), emptyMap())
        assertEquals(DraftApprovalDecision.Settle(debt, bca), decision)
    }

    @Test fun invalidMoneyNeedsReview() {
        val zero = DraftApproval.decide(input(amount = 0), listOf(bca), listOf(food), emptyList(), emptyMap(), emptyMap())
        assertEquals(DraftApprovalDecision.NeedsReview(DraftReviewReason.InvalidAmount), zero)
        val noMoney = DraftApproval.decide(input().copy(money = null), listOf(bca), listOf(food), emptyList(), emptyMap(), emptyMap())
        assertEquals(DraftApprovalDecision.NeedsReview(DraftReviewReason.NoMoney), noMoney)
    }

    @Test fun transferAndAmbiguousNameMatchNeedReview() {
        val transfer = DraftApproval.decide(input(kind = TxKind.Transfer), listOf(bca), listOf(food), emptyList(), emptyMap(), emptyMap())
        assertEquals(DraftApprovalDecision.NeedsReview(DraftReviewReason.InvalidAmount), transfer)

        val bcaSyariah = bca.copy(id = "w-bca-syariah", name = "BCA Syariah")
        val ambiguous = DraftApproval.decide(input(), listOf(bca, bcaSyariah), listOf(food), emptyList(), emptyMap(), emptyMap())
        assertEquals(DraftApprovalDecision.NeedsReview(DraftReviewReason.AmbiguousWallet), ambiguous)
    }
}
