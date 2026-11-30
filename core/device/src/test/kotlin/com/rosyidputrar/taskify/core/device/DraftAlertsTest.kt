package com.rosyidputrar.taskify.core.device

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.domain.device.MoneyNotif
import com.rosyidputrar.taskify.core.domain.device.NotifCategory
import com.rosyidputrar.taskify.core.domain.finance.Category
import com.rosyidputrar.taskify.core.domain.finance.CategoryKind
import com.rosyidputrar.taskify.core.domain.finance.DraftApprovalDecision
import com.rosyidputrar.taskify.core.domain.finance.DraftReviewReason
import com.rosyidputrar.taskify.core.domain.finance.TxKind
import com.rosyidputrar.taskify.core.domain.finance.Wallet
import com.rosyidputrar.taskify.core.domain.finance.WalletType
import com.rosyidputrar.taskify.core.store.device.DraftState
import com.rosyidputrar.taskify.core.store.device.NotifEntry
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DraftAlertsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val nm get() = context.getSystemService(NotificationManager::class.java)
    private val wallet = Wallet("w1", "BCA", WalletType.Bank, 0, null, null, 0.0, false)
    private val food = Category("c1", "Makan", CategoryKind.Expense, null, null, 0.0)

    @Before fun grant() {
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        nm.cancelAll()
    }

    private fun entry(id: String) = NotifEntry(
        id = id,
        pkg = "com.bca",
        appLabel = "BCA",
        key = null,
        conversation = null,
        title = "Transaksi Berhasil",
        text = "Pembayaran QRIS Rp35.000 ke KOPI KENANGAN berhasil",
        category = NotifCategory.Money,
        postedAt = 1_763_280_000_000L,
        day = "2026-11-16",
        money = MoneyNotif(35_000, TxKind.Expense, "Kopi Kenangan", "BCA"),
        draft = DraftState.Pending,
    )

    private fun posted() = nm.activeNotifications.filter { it.id != DraftAlerts.SUMMARY_ID }

    @Test fun readyDraftHasSaveAndDismissActionsPerDraft() {
        val alerts = DraftAlerts(context)
        alerts.show(entry("draft-1"), DraftApprovalDecision.Save(wallet, food, "Kopi Kenangan"), quickActions = true)
        alerts.show(entry("draft-2"), DraftApprovalDecision.Save(wallet, food, "Kopi Kenangan"), quickActions = true)

        val notifications = posted()
        assertEquals(2, notifications.size)
        assertEquals(setOf(DraftAlerts.notificationId("draft-1"), DraftAlerts.notificationId("draft-2")), notifications.map { it.id }.toSet())
        notifications.forEach { posted ->
            assertEquals(listOf("Simpan", "Abaikan"), posted.notification.actions.map { it.title.toString() })
            val saveIntent = shadowOf(posted.notification.actions[0].actionIntent).savedIntent
            assertEquals(DraftActionReceiver.ACTION_SAVE, saveIntent.action)
            assertTrue(saveIntent.dataString!!.contains("draft-"))
            assertTrue(posted.notification.actions[0].isAuthenticationRequired())
        }
    }

    @Test fun reviewDraftOnlyHasDismissAndHiddenContentHasNoActions() {
        val alerts = DraftAlerts(context)
        alerts.show(entry("draft-review"), DraftApprovalDecision.NeedsReview(DraftReviewReason.AmbiguousWallet), quickActions = true)
        assertEquals(listOf("Abaikan"), posted().single().notification.actions.map { it.title.toString() })

        nm.cancelAll()
        DraftAlerts(context, hideContent = { true }).show(entry("draft-hidden"), DraftApprovalDecision.Save(wallet, food, "Kopi Kenangan"), quickActions = true)
        assertTrue(posted().single().notification.actions.isNullOrEmpty())
    }

    @Test fun cancelOnlyCancelsThatDraft() {
        val alerts = DraftAlerts(context)
        alerts.show(entry("draft-1"), DraftApprovalDecision.Save(wallet, food, "Kopi Kenangan"), quickActions = true)
        alerts.show(entry("draft-2"), DraftApprovalDecision.Save(wallet, food, "Kopi Kenangan"), quickActions = true)
        alerts.cancel("draft-1")
        assertEquals(listOf(DraftAlerts.notificationId("draft-2")), posted().map { it.id })
    }
}
