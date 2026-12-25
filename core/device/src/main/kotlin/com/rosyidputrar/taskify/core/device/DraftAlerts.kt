package com.rosyidputrar.taskify.core.device

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.rosyidputrar.taskify.core.data.CardAction
import com.rosyidputrar.taskify.core.data.CardKind
import com.rosyidputrar.taskify.core.data.HyperIsland
import com.rosyidputrar.taskify.core.data.NotificationCard
import com.rosyidputrar.taskify.core.data.NotificationCards
import com.rosyidputrar.taskify.core.data.R as CardR
import com.rosyidputrar.taskify.core.common.Rupiah
import com.rosyidputrar.taskify.core.domain.finance.Category
import com.rosyidputrar.taskify.core.domain.finance.Debt
import com.rosyidputrar.taskify.core.domain.finance.DebtDirection
import com.rosyidputrar.taskify.core.domain.finance.DraftApprovalDecision
import com.rosyidputrar.taskify.core.domain.finance.DraftReviewReason
import com.rosyidputrar.taskify.core.domain.finance.TxKind
import com.rosyidputrar.taskify.core.domain.finance.Wallet
import com.rosyidputrar.taskify.core.store.device.NotifEntry

/**
 * Notifikasi draf transaksi per draf. Tombol Simpan/Lunasi hanya ditampilkan untuk keputusan
 * yang sudah lolos [com.rosyidputrar.taskify.core.domain.finance.DraftApproval]; penerima aksi
 * tetap memeriksa ulang draf di basis data sebelum menulis apa pun.
 */
class DraftAlerts(private val context: Context, private val hideContent: () -> Boolean = { false }) {
    @SuppressLint("MissingPermission")
    fun show(entry: NotifEntry, decision: DraftApprovalDecision, quickActions: Boolean, forceReview: Boolean = false) {
        if (!canPost()) return
        ensureChannel()
        val money = entry.money ?: return
        val hidden = hideContent() || HyperIsland.mustHide(context)
        val actionsEnabled = quickActions && !hidden && !forceReview
        val title = when (decision) {
            is DraftApprovalDecision.Save -> "Transaksi terdeteksi"
            is DraftApprovalDecision.Settle -> "Transaksi terdeteksi"
            is DraftApprovalDecision.NeedsReview -> "Transaksi terdeteksi — tinjau draf"
        }
        val text = if (hidden) {
            "Ketuk untuk meninjau di Taskify."
        } else {
            draftText(entry, decision)
        }
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_device_money)
            .setContentTitle(title)
            .setContentText(text)
            .setWhen(entry.postedAt)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(openDraftsIntent(entry.id))
        // Island tidak menampilkan notifikasi bergrup.
        if (!HyperIsland.ready(context)) builder.setGroup(GROUP)
        if (actionsEnabled) {
            when (decision) {
                is DraftApprovalDecision.Save -> builder.addAction(action(entry.id, "Simpan", DraftActionReceiver.ACTION_SAVE))
                is DraftApprovalDecision.Settle -> builder.addAction(action(entry.id, "Lunasi", DraftActionReceiver.ACTION_SETTLE))
                is DraftApprovalDecision.NeedsReview -> Unit
            }
            builder.addAction(action(entry.id, "Abaikan", DraftActionReceiver.ACTION_DISMISS))
        }
        runCatching { NotificationManagerCompat.from(context).notify(notificationId(entry.id), card(builder, title, text, money.takeUnless { hidden }, review = openDraftsIntent(entry.id))) }
        updateSummary()
    }

    @SuppressLint("MissingPermission")
    fun showSaved(entry: NotifEntry, txId: String, wallet: Wallet, category: Category?) {
        if (!canPost()) return
        ensureChannel()
        val money = entry.money ?: return
        val hidden = hideContent() || HyperIsland.mustHide(context)
        val text = if (hidden) {
            "Transaksi dicatat. Ketuk untuk membuka Keuangan."
        } else {
            val verb = if (money.kind == TxKind.Income) "Masuk" else "Keluar"
            "$verb ${Rupiah.format(money.amount)} · ${wallet.name}" + (category?.let { " · ${it.name}" } ?: "")
        }
        val builder = resultBuilder(entry, "Transaksi dicatat", text, openModuleIntent(entry.id, MODULE_FINANCE, openDrafts = false))
        if (!hidden) builder.addAction(action(entry.id, "Urungkan", DraftActionReceiver.ACTION_UNDO_SAVE, txId = txId))
        runCatching { NotificationManagerCompat.from(context).notify(notificationId(entry.id), card(builder, "Transaksi dicatat", text, money.takeUnless { hidden })) }
        updateSummary()
    }

    @SuppressLint("MissingPermission")
    fun showSettled(entry: NotifEntry, debt: Debt, wallet: Wallet) {
        if (!canPost()) return
        ensureChannel()
        val hidden = hideContent() || HyperIsland.mustHide(context)
        val label = if (debt.direction == DebtDirection.Lent) "Piutang" else "Hutang"
        val text = if (hidden) {
            "$label ditandai lunas. Ketuk untuk membuka Keuangan."
        } else {
            "${Rupiah.format(debt.amount)} · ${debt.counterparty} · ${wallet.name}"
        }
        val builder = resultBuilder(entry, "$label ditandai lunas", text, openModuleIntent(entry.id, MODULE_FINANCE, openDrafts = false))
        if (!hidden) builder.addAction(action(entry.id, "Urungkan", DraftActionReceiver.ACTION_UNDO_SETTLE, debtId = debt.id))
        runCatching { NotificationManagerCompat.from(context).notify(notificationId(entry.id), card(builder, "$label ditandai lunas", text, null)) }
        updateSummary()
    }

    @SuppressLint("MissingPermission")
    fun showDismissed(entry: NotifEntry) {
        if (!canPost()) return
        ensureChannel()
        val money = entry.money ?: return
        val hidden = hideContent() || HyperIsland.mustHide(context)
        val text = if (hidden) {
            "Draf diabaikan. Ketuk untuk meninjau di Taskify."
        } else {
            val verb = if (money.kind == TxKind.Income) "Masuk" else "Keluar"
            "$verb ${Rupiah.format(money.amount)} · ${money.source.ifBlank { entry.appLabel }}"
        }
        val builder = resultBuilder(entry, "Draf diabaikan", text, openDraftsIntent(entry.id))
        if (!hidden) builder.addAction(action(entry.id, "Urungkan", DraftActionReceiver.ACTION_UNDO_DISMISS))
        runCatching { NotificationManagerCompat.from(context).notify(notificationId(entry.id), card(builder, "Draf diabaikan", text, null)) }
        updateSummary()
    }

    fun cancel(id: String) {
        NotificationManagerCompat.from(context).cancel(notificationId(id))
        updateSummary()
    }

    fun cancelAll(ids: Collection<String>) {
        val nm = NotificationManagerCompat.from(context)
        ids.forEach { nm.cancel(notificationId(it)) }
        nm.cancel(ID)
        nm.cancel(SUMMARY_ID)
    }

    /** Kartu dengan tombol yang sama seperti notifikasinya. Kunci layar diperiksa lagi di [DraftActionReceiver]. */
    private fun card(builder: NotificationCompat.Builder, title: String, text: String, money: com.rosyidputrar.taskify.core.domain.device.MoneyNotif?, review: PendingIntent? = null): Notification = NotificationCards.build(
        context, builder,
        NotificationCard(
            CardKind.Money, title, money?.let { text.substringAfter(Rupiah.format(it.amount)).trim(' ', '·') } ?: text, big = money?.let { (if (it.kind == TxKind.Income) "+" else "−") + Rupiah.format(it.amount) }, pill = "Transaksi",
            // Belum bisa disimpan langsung (dompet belum jelas, isi disembunyikan): tombol utamanya meninjau.
            actions = listOfNotNull(review?.takeIf { builder.build().actions.orEmpty().size < 2 }?.let { CardAction("Tinjau", CardR.drawable.ic_card_open, it) }) + builder.build().actions.orEmpty().map { a ->
                val label = a.title.toString()
                CardAction(label, when (label) { "Abaikan" -> CardR.drawable.ic_card_close; "Urungkan" -> CardR.drawable.ic_card_undo; else -> CardR.drawable.ic_card_check }, a.actionIntent)
            },
        ),
    )

    private fun resultBuilder(entry: NotifEntry, title: String, text: String, contentIntent: PendingIntent): NotificationCompat.Builder =
        NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_device_money)
            .setContentTitle(title)
            .setContentText(text)
            .setWhen(entry.postedAt)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setTimeoutAfter(RESULT_TIMEOUT_MS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(contentIntent)

    private fun draftText(entry: NotifEntry, decision: DraftApprovalDecision): String {
        val money = entry.money ?: return "Ketuk untuk meninjau di Taskify."
        val verb = if (money.kind == TxKind.Income) "Masuk" else "Keluar"
        val base = "$verb ${Rupiah.format(money.amount)}" +
            (money.counterparty?.let { " · $it" } ?: "") +
            " · ${money.source.ifBlank { entry.appLabel }}"
        return when (decision) {
            is DraftApprovalDecision.Save -> base + " → ${decision.wallet.name}" + (decision.category?.let { " · ${it.name}" } ?: "")
            is DraftApprovalDecision.Settle -> {
                val label = if (decision.debt.direction == DebtDirection.Lent) "piutang dari" else "hutang ke"
                base + " · cocok dengan $label ${decision.debt.counterparty} → ${decision.wallet.name}"
            }
            is DraftApprovalDecision.NeedsReview -> base + when (decision.reason) {
                DraftReviewReason.NoEligibleWallet -> " · pilih dompet bank/e-wallet di Taskify"
                DraftReviewReason.AmbiguousWallet -> " · dompet belum jelas, tinjau di Taskify"
                DraftReviewReason.InvalidAmount -> " · nominal perlu ditinjau di Taskify"
                DraftReviewReason.NoMoney -> " · tinjau di Taskify"
            }
        }
    }

    private fun action(draftId: String, label: String, action: String, txId: String? = null, debtId: String? = null): NotificationCompat.Action {
        val intent = Intent(context, DraftActionReceiver::class.java)
            .setAction(action)
            .setData(Uri.parse("taskify://draft-action/$action/$draftId"))
            .putExtra(DraftActionReceiver.EXTRA_DRAFT_ID, draftId)
            .putExtra(DraftActionReceiver.EXTRA_TX_ID, txId)
            .putExtra(DraftActionReceiver.EXTRA_DEBT_ID, debtId)
        val pending = PendingIntent.getBroadcast(
            context,
            requestCode(draftId, action),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action.Builder(0, label, pending)
            .setAuthenticationRequired(true)
            .setShowsUserInterface(false)
            .build()
    }

    private fun openDraftsIntent(draftId: String): PendingIntent = openModuleIntent(draftId, MODULE, openDrafts = true)

    private fun openModuleIntent(draftId: String, module: String, openDrafts: Boolean): PendingIntent {
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.setAction(ACTION_OPEN_MODULE)
            ?.setData(Uri.parse("taskify://module/$module" + if (openDrafts) "/drafts" else ""))
            ?.putExtra(EXTRA_MODULE, module)
            ?.putExtra(EXTRA_OPEN_DRAFTS, openDrafts)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            ?: Intent()
        return PendingIntent.getActivity(
            context,
            notificationId(draftId),
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    @SuppressLint("MissingPermission")
    private fun updateSummary() {
        if (!canPost()) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val children = runCatching {
            manager.activeNotifications.count { it.notification.group == GROUP && (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
        }.getOrDefault(0)
        val nm = NotificationManagerCompat.from(context)
        if (children <= 1) {
            nm.cancel(SUMMARY_ID)
            return
        }
        val text = "$children draf transaksi menunggu tinjauan."
        val summary = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_device_money)
            .setContentTitle("Transaksi terdeteksi")
            .setContentText(text)
            .setStyle(NotificationCompat.InboxStyle().setSummaryText(text))
            .setGroup(GROUP)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(openModuleIntent("summary", MODULE, openDrafts = true))
            .build()
        runCatching { nm.notify(SUMMARY_ID, summary) }
    }

    private fun canPost(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun ensureChannel() {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Transaksi terdeteksi", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Draf transaksi dari notifikasi bank & dompet digital, menunggu kamu tinjau."
            },
        )
    }

    companion object {
        const val CHANNEL = "device_drafts"
        const val ID = 43_001
        const val SUMMARY_ID = 43_002
        const val GROUP = "taskify_drafts"
        const val RESULT_TIMEOUT_MS = 300_000L
        /** Sama dengan ModuleShortcuts di aplikasi. */
        const val ACTION_OPEN_MODULE = "com.rosyidputrar.taskify.action.OPEN_MODULE"
        const val EXTRA_MODULE = "module"
        const val EXTRA_OPEN_DRAFTS = "open_drafts"
        const val MODULE = "Notifications"
        const val MODULE_FINANCE = "Finance"

        fun notificationId(draftId: String): Int = draftId.hashCode()

        fun requestCode(draftId: String, action: String): Int = draftId.hashCode() * 31 + action.hashCode()
    }
}
