package com.rosyidputrar.taskify.core.device

import android.app.KeyguardManager
import android.content.Context
import com.rosyidputrar.taskify.core.domain.device.formatClockTime
import com.rosyidputrar.taskify.core.domain.finance.Category
import com.rosyidputrar.taskify.core.domain.finance.Debt
import com.rosyidputrar.taskify.core.domain.finance.DraftApproval
import com.rosyidputrar.taskify.core.domain.finance.DraftApprovalDecision
import com.rosyidputrar.taskify.core.domain.finance.DraftApprovalInput
import com.rosyidputrar.taskify.core.domain.finance.DraftIntelligence
import com.rosyidputrar.taskify.core.domain.finance.FinanceException
import com.rosyidputrar.taskify.core.domain.finance.TxInput
import com.rosyidputrar.taskify.core.domain.finance.Wallet
import com.rosyidputrar.taskify.core.store.UserIdProvider
import com.rosyidputrar.taskify.core.store.device.DraftState
import com.rosyidputrar.taskify.core.store.device.NotifEntry
import com.rosyidputrar.taskify.core.store.device.NotificationLogRepository
import com.rosyidputrar.taskify.core.store.finance.FinanceRepository
import kotlinx.coroutines.flow.first

/** Hasil suntingan draf dari kartu tinjau (bentuk sama dengan DraftEdit di lapisan UI). */
data class DraftEditInput(val amount: Long, val kind: com.rosyidputrar.taskify.core.domain.finance.TxKind, val title: String, val walletId: String, val categoryId: String?)

enum class DraftActionResult {
    Saved,
    Settled,
    Dismissed,
    Undone,
    NeedsReview,
    AlreadyHandled,
    Locked,
    SignedOut,
    Missing,
}

/**
 * Satu pintu untuk menyetujui, mengabaikan, dan mengurungkan draf transaksi notifikasi.
 * Dipakai kartu tinjau di aplikasi dan tombol notifikasi supaya aturan dompet, kategori,
 * hutang, dan pembelajaran pemetaan tidak bercabang.
 */
class DraftApprovalService(
    private val context: Context,
    private val repo: NotificationLogRepository,
    private val finance: FinanceRepository,
    private val prefs: DeviceModulePrefs,
    private val users: UserIdProvider,
    private val alerts: DraftAlerts,
) {
    suspend fun decisionFor(entry: NotifEntry): DraftApprovalDecision {
        val settings = prefs.notif.value
        return DraftApproval.decide(
            input = inputOf(entry),
            wallets = finance.watchWallets(includeArchived = false).first(),
            categories = finance.watchCategories().first(),
            openDebts = finance.watchDebts().first().filterNot { it.settled },
            rememberedWallets = settings.wallets,
            merchantCategories = settings.merchantCategories,
        )
    }

    suspend fun showAlert(draftId: String) {
        val entry = repo.get(draftId) ?: return
        showAlert(entry)
    }

    suspend fun showAlert(entry: NotifEntry) {
        val settings = prefs.notif.value
        if (!settings.draftAlerts || entry.draft != DraftState.Pending || entry.money == null) return
        alerts.show(entry, decisionFor(entry), quickActions = settings.draftQuickActions)
    }

    suspend fun refreshAlerts() {
        val pending = repo.watchDrafts().first()
        if (!prefs.notif.value.draftAlerts) {
            alerts.cancelAll(pending.map { it.id })
            return
        }
        pending.forEach { showAlert(it) }
    }

    suspend fun cancelAllDraftAlerts() {
        alerts.cancelAll(repo.watchDrafts().first().map { it.id })
    }

    suspend fun cancelAlertsForApp(pkg: String) {
        repo.watchDrafts().first().filter { it.pkg == pkg }.forEach { alerts.cancel(it.id) }
    }

    suspend fun saveEdited(entry: NotifEntry, edit: DraftEditInput): String? {
        val wallet = requireEligibleWallet(edit.walletId)
        val txId = finance.createTxFromDraft(
            draftId = entry.id,
            input = TxInput(
                kind = edit.kind,
                amount = edit.amount,
                walletId = wallet.id,
                categoryId = edit.categoryId,
                occurredOn = entry.day,
                occurredTime = formatClockTime(entry.postedAt).replace('.', ':') + ":00",
                title = edit.title.ifBlank { null },
                note = "Dari notifikasi ${entry.money?.source?.takeIf { it.isNotBlank() } ?: entry.appLabel}",
            ),
            source = entry.pkg to entry.appLabel,
        ) ?: return null
        learn(entry, wallet.id, edit.categoryId, fallbackTitle = edit.title)
        alerts.cancel(entry.id)
        return txId
    }

    suspend fun settleEdited(entry: NotifEntry, debt: Debt, walletId: String): Boolean {
        val wallet = requireEligibleWallet(walletId)
        val settled = finance.settleDebtFromDraft(entry.id, debt, wallet.id, entry.day)
        if (!settled) return false
        learn(entry, wallet.id, categoryId = null, fallbackTitle = null)
        alerts.cancel(entry.id)
        return true
    }

    suspend fun dismiss(draftId: String, notifyResult: Boolean): Boolean {
        val entry = repo.get(draftId) ?: return false
        val dismissed = repo.dismissDraftIfPending(draftId)
        if (!dismissed) return false
        if (notifyResult) alerts.showDismissed(entry) else alerts.cancel(draftId)
        return true
    }

    suspend fun undoSave(draftId: String, txId: String, notify: Boolean): Boolean {
        val undone = finance.undoTxFromDraft(draftId, txId)
        if (!undone) {
            if (notify) refreshAfterFailedUndo(draftId) else alerts.cancel(draftId)
            return false
        }
        if (notify) showAlert(draftId) else alerts.cancel(draftId)
        return true
    }

    suspend fun undoSettle(draftId: String, debtId: String, notify: Boolean): Boolean {
        val undone = finance.unsettleDebtFromDraft(draftId, debtId)
        if (!undone) {
            if (notify) refreshAfterFailedUndo(draftId) else alerts.cancel(draftId)
            return false
        }
        if (notify) showAlert(draftId) else alerts.cancel(draftId)
        return true
    }

    suspend fun undoDismiss(draftId: String, notify: Boolean): Boolean {
        val undone = repo.restoreDraftIfDismissed(draftId)
        if (!undone) {
            if (notify) refreshAfterFailedUndo(draftId) else alerts.cancel(draftId)
            return false
        }
        if (notify) showAlert(draftId) else alerts.cancel(draftId)
        return true
    }

    suspend fun handleNotificationAction(action: String?, draftId: String, txId: String?, debtId: String?): DraftActionResult {
        if (users.currentUserId() == null) {
            alerts.cancel(draftId)
            return DraftActionResult.SignedOut
        }
        val entry = repo.get(draftId) ?: run {
            alerts.cancel(draftId)
            return DraftActionResult.Missing
        }
        if (isLocked()) {
            alerts.show(entry, decisionFor(entry), quickActions = false, forceReview = true)
            return DraftActionResult.Locked
        }
        return when (action) {
            DraftActionReceiver.ACTION_SAVE -> saveFromNotification(entry)
            DraftActionReceiver.ACTION_SETTLE -> settleFromNotification(entry)
            DraftActionReceiver.ACTION_DISMISS -> if (dismiss(draftId, notifyResult = true)) DraftActionResult.Dismissed else alreadyHandled(draftId)
            DraftActionReceiver.ACTION_UNDO_SAVE -> {
                val id = txId ?: return alreadyHandled(draftId)
                if (undoSave(draftId, id, notify = true)) DraftActionResult.Undone else DraftActionResult.AlreadyHandled
            }
            DraftActionReceiver.ACTION_UNDO_SETTLE -> {
                val id = debtId ?: return alreadyHandled(draftId)
                if (undoSettle(draftId, id, notify = true)) DraftActionResult.Undone else DraftActionResult.AlreadyHandled
            }
            DraftActionReceiver.ACTION_UNDO_DISMISS -> if (undoDismiss(draftId, notify = true)) DraftActionResult.Undone else DraftActionResult.AlreadyHandled
            else -> DraftActionResult.AlreadyHandled
        }
    }

    private suspend fun saveFromNotification(entry: NotifEntry): DraftActionResult {
        if (entry.draft != DraftState.Pending) return alreadyHandled(entry.id)
        val decision = decisionFor(entry)
        if (decision !is DraftApprovalDecision.Save) {
            showAlert(entry)
            return DraftActionResult.NeedsReview
        }
        val money = entry.money ?: return DraftActionResult.NeedsReview
        val txId = finance.createTxFromDraft(
            draftId = entry.id,
            input = TxInput(
                kind = money.kind,
                amount = money.amount,
                walletId = decision.wallet.id,
                categoryId = decision.category?.id,
                occurredOn = entry.day,
                occurredTime = formatClockTime(entry.postedAt).replace('.', ':') + ":00",
                title = decision.title,
                note = "Dari notifikasi ${money.source.ifBlank { entry.appLabel }}",
            ),
            source = entry.pkg to entry.appLabel,
        ) ?: return alreadyHandled(entry.id)
        learn(entry, decision.wallet.id, decision.category?.id, fallbackTitle = decision.title)
        alerts.showSaved(entry, txId, decision.wallet, decision.category)
        return DraftActionResult.Saved
    }

    private suspend fun settleFromNotification(entry: NotifEntry): DraftActionResult {
        if (entry.draft != DraftState.Pending) return alreadyHandled(entry.id)
        val decision = decisionFor(entry)
        if (decision !is DraftApprovalDecision.Settle) {
            showAlert(entry)
            return DraftActionResult.NeedsReview
        }
        val settled = finance.settleDebtFromDraft(entry.id, decision.debt, decision.wallet.id, entry.day)
        if (!settled) return alreadyHandled(entry.id)
        learn(entry, decision.wallet.id, categoryId = null, fallbackTitle = null)
        alerts.showSettled(entry, decision.debt, decision.wallet)
        return DraftActionResult.Settled
    }

    private suspend fun alreadyHandled(draftId: String): DraftActionResult {
        val entry = repo.get(draftId)
        when {
            entry == null -> alerts.cancel(draftId)
            entry.draft == DraftState.Pending -> showAlert(entry)
            else -> Unit // Broadcast duplikat tidak boleh menghapus notifikasi hasil yang masih punya Urungkan.
        }
        return DraftActionResult.AlreadyHandled
    }

    private suspend fun refreshAfterFailedUndo(draftId: String) {
        val entry = repo.get(draftId)
        if (entry?.draft == DraftState.Pending) showAlert(entry) else alerts.cancel(draftId)
    }

    private suspend fun requireEligibleWallet(walletId: String): Wallet {
        val wallet = finance.watchWallets(includeArchived = false).first().firstOrNull { it.id == walletId }
        if (!DraftApproval.isEligibleWallet(wallet)) {
            throw FinanceException("Transaksi notifikasi hanya bisa ke dompet bank/e-wallet aktif")
        }
        return wallet!!
    }

    private fun learn(entry: NotifEntry, walletId: String, categoryId: String?, fallbackTitle: String?) {
        val merchantKey = DraftIntelligence.normalizeMerchantKey(entry.money?.counterparty)
            ?: DraftIntelligence.normalizeMerchantKey(fallbackTitle)
        val needWallet = prefs.notif.value.wallets[entry.pkg] != walletId
        val needCat = merchantKey != null && categoryId != null && prefs.notif.value.merchantCategories[merchantKey] != categoryId
        if (needWallet || needCat) {
            prefs.updateNotif { cur ->
                cur.copy(
                    wallets = if (needWallet) cur.wallets + (entry.pkg to walletId) else cur.wallets,
                    merchantCategories = if (needCat) cur.merchantCategories + (merchantKey to categoryId) else cur.merchantCategories,
                )
            }
        }
    }

    private fun isLocked(): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true

    companion object {
        fun inputOf(entry: NotifEntry): DraftApprovalInput =
            DraftApprovalInput(entry.pkg, entry.appLabel, entry.title, entry.text, entry.money)
    }
}
