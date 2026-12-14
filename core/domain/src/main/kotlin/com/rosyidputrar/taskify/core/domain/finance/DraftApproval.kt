package com.rosyidputrar.taskify.core.domain.finance

import com.rosyidputrar.taskify.core.domain.device.MoneyNotif

/** Masukan murni untuk memutuskan apakah satu draf notifikasi boleh disetujui langsung. */
data class DraftApprovalInput(
    val pkg: String,
    val appLabel: String,
    val title: String?,
    val text: String?,
    val money: MoneyNotif?,
)

enum class DraftReviewReason {
    NoMoney,
    InvalidAmount,
    NoEligibleWallet,
    AmbiguousWallet,
}

sealed interface DraftApprovalDecision {
    data class Save(
        val wallet: Wallet,
        val category: Category?,
        val title: String,
    ) : DraftApprovalDecision

    data class Settle(
        val debt: Debt,
        val wallet: Wallet,
    ) : DraftApprovalDecision

    data class NeedsReview(
        val reason: DraftReviewReason,
    ) : DraftApprovalDecision
}

/**
 * Aturan persetujuan draf transaksi dari notifikasi.
 *
 * Transaksi yang terdeteksi dari notifikasi adalah transaksi online, jadi dompet tujuan
 * tidak pernah boleh Tunai. Persetujuan langsung hanya memakai dompet bank/e-wallet aktif
 * yang jelas: pemetaan aplikasi yang diingat, nama dompet yang cocok unik dengan sumber,
 * atau satu-satunya dompet yang memenuhi syarat. Kategori persetujuan langsung hanya dari
 * memori merchant yang sudah dipelajari; tebakan kata kunci tetap hanya untuk kartu tinjau.
 */
object DraftApproval {
    fun eligibleWallets(wallets: List<Wallet>): List<Wallet> = wallets.filter { !it.archived && it.type != WalletType.Cash }

    fun isEligibleWallet(wallet: Wallet?): Boolean = wallet != null && !wallet.archived && wallet.type != WalletType.Cash

    fun rememberedWallet(
        input: DraftApprovalInput,
        wallets: List<Wallet>,
        remembered: Map<String, String>,
    ): Wallet? {
        val id = remembered[input.pkg] ?: return null
        return eligibleWallets(wallets).firstOrNull { it.id == id }
    }

    fun suggestedWallet(
        input: DraftApprovalInput,
        wallets: List<Wallet>,
        remembered: Map<String, String>,
    ): Wallet? {
        rememberedWallet(input, wallets, remembered)?.let { return it }
        val eligible = eligibleWallets(wallets)
        uniqueNameMatch(input, eligible)?.let { return it }
        return eligible.singleOrNull()
    }

    fun learnedCategory(
        input: DraftApprovalInput,
        categories: List<Category>,
        merchantCategories: Map<String, String>,
        kind: TxKind = input.money?.kind ?: TxKind.Expense,
    ): Category? {
        val key =
            DraftIntelligence.normalizeMerchantKey(input.money?.counterparty)
                ?: DraftIntelligence.normalizeMerchantKey(input.title)
                ?: return null
        val learnedId = merchantCategories[key] ?: return null
        return categories.firstOrNull { it.id == learnedId && it.kind.value == kind.value }
    }

    fun defaultTitle(input: DraftApprovalInput): String =
        input.money?.counterparty ?: input.money?.source?.takeIf { it.isNotBlank() } ?: input.appLabel

    fun decide(
        input: DraftApprovalInput,
        wallets: List<Wallet>,
        categories: List<Category>,
        openDebts: List<Debt>,
        rememberedWallets: Map<String, String>,
        merchantCategories: Map<String, String>,
    ): DraftApprovalDecision {
        val money = input.money ?: return DraftApprovalDecision.NeedsReview(DraftReviewReason.NoMoney)
        if (money.amount <= 0 || money.kind == TxKind.Transfer) {
            return DraftApprovalDecision.NeedsReview(DraftReviewReason.InvalidAmount)
        }
        val eligible = eligibleWallets(wallets)
        val wallet =
            rememberedWallet(input, wallets, rememberedWallets)
                ?: uniqueNameMatch(input, eligible)
                ?: eligible.singleOrNull()
                ?: return DraftApprovalDecision.NeedsReview(
                    if (eligible.isEmpty()) DraftReviewReason.NoEligibleWallet else DraftReviewReason.AmbiguousWallet,
                )
        val debt = DraftIntelligence.matchOpenDebt(openDebts, money.kind, money.amount, money.counterparty, input.title, input.text)
        if (debt != null) return DraftApprovalDecision.Settle(debt, wallet)
        return DraftApprovalDecision.Save(
            wallet = wallet,
            category = learnedCategory(input, categories, merchantCategories, money.kind),
            title = defaultTitle(input),
        )
    }

    private fun uniqueNameMatch(
        input: DraftApprovalInput,
        eligible: List<Wallet>,
    ): Wallet? {
        val source = (input.money?.source?.takeIf { it.isNotBlank() } ?: input.appLabel).trim()
        if (source.isEmpty()) return null
        return eligible
            .filter { w ->
                w.name.equals(source, ignoreCase = true) ||
                    w.name.contains(source, ignoreCase = true) ||
                    source.contains(w.name, ignoreCase = true)
            }.singleOrNull()
    }
}
