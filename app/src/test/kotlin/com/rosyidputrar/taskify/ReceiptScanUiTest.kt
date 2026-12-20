package com.rosyidputrar.taskify

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.feature.finance.FinanceContent
import com.rosyidputrar.taskify.feature.finance.FinanceTab
import com.rosyidputrar.taskify.feature.finance.TxDraft
import com.rosyidputrar.taskify.feature.finance.TxEditorActions
import com.rosyidputrar.taskify.feature.finance.TxEditorContent
import com.rosyidputrar.taskify.feature.finance.TxEditorState
import com.rosyidputrar.taskify.core.domain.finance.TxKind
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** Kartu "Scan struk" di editor transaksi & tombol scan di Keuangan. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class ReceiptScanUiTest {
    @get:Rule val compose = createComposeRule()

    private class Recorder : TxEditorActions {
        val calls = mutableListOf<String>()
        override fun back() { calls += "back" }
        override fun update(block: (TxDraft) -> TxDraft) = Unit
        override fun kind(kind: TxKind) = Unit
        override fun add(delta: Long) = Unit
        override fun save() { calls += "save" }
        override fun remove() = Unit
        override fun scanReceipt() { calls += "scan" }
        override fun clearReceipt() { calls += "clear" }
    }

    private fun editor(draft: TxDraft, canScan: Boolean = true, actions: Recorder = Recorder(), canAttach: Boolean = true): Recorder {
        compose.setContent { TaskifyTheme { TxEditorContent(TxEditorState(draft), "2026-12-20", actions, canScan = canScan, canAttachReceipt = canAttach) } }
        return actions
    }

    private val fresh = TxDraft(loaded = true, date = "2026-12-20")

    @Test fun newTransactionOffersScan() {
        val actions = editor(fresh)
        compose.onNodeWithText("Scan struk").assertIsDisplayed()
        compose.onNodeWithText("Scan").performClick()
        assertEquals(listOf("scan"), actions.calls)
    }

    @Test fun scanningShowsProgress() {
        editor(fresh.copy(scanning = true))
        compose.onNodeWithText("Membaca struk…").assertIsDisplayed()
    }

    @Test fun attachedReceiptCanBeRescannedOrRemoved() {
        val actions = editor(fresh.copy(receiptPath = "/tidak/ada.jpg", amountText = "45.600"))
        compose.onNodeWithText("Struk terlampir").assertIsDisplayed()
        compose.onNodeWithText("Scan ulang").performClick()
        compose.onNodeWithContentDescription("Lepas foto struk").performClick()
        assertEquals(listOf("scan", "clear"), actions.calls)
    }

    /** Review L9: tanpa fitur lampiran, kartu tidak menjanjikan foto ikut tersimpan. */
    @Test fun withoutAttachmentsTheCardSaysThePhotoIsNotKept() {
        editor(fresh.copy(receiptPath = "/tidak/ada.jpg"), canAttach = false)
        compose.onNodeWithText("Foto tidak dilampirkan di perangkat ini.").assertIsDisplayed()
        compose.onNodeWithText("Struk terlampir").assertDoesNotExist()
    }

    @Test fun existingTransactionHasNoScanCard() {
        editor(fresh.copy(id = "t1"))
        compose.onNodeWithText("Scan struk").assertDoesNotExist()
    }

    @Test fun unsupportedDeviceHasNoScanCard() {
        editor(fresh, canScan = false)
        compose.onNodeWithText("Scan struk").assertDoesNotExist()
    }

    @Test fun financeHeaderScanButtonPassesTheSelectedWallet() {
        var scanned: String? = "belum"
        compose.setContent {
            TaskifyTheme {
                FinanceContent(SampleFinance.state(FinanceTab.Overview).copy(walletId = "w2"), SampleFinance.Actions, PaddingValues(), {}, {}, onScanReceipt = { scanned = it })
            }
        }
        compose.onNodeWithContentDescription("Scan struk").performClick()
        assertEquals("w2", scanned)
    }

    @Test fun manageTabHidesPinningWhenLauncherCannotPin() {
        compose.setContent { TaskifyTheme { FinanceContent(SampleFinance.state(FinanceTab.Manage), SampleFinance.Actions, PaddingValues(), {}, {}) } }
        // Gulir ke catatan penutup tab Kelola: baris pintasan (bila ada) sudah tersusun di atasnya.
        compose.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Dompet yang sudah punya transaksi", substring = true))
        compose.onNodeWithText("Scan struk di layar utama").assertDoesNotExist()
    }

    @Test fun manageTabOffersPinningOnlyWhenSupported() {
        var pinned = 0
        compose.setContent {
            TaskifyTheme {
                FinanceContent(SampleFinance.state(FinanceTab.Manage), SampleFinance.Actions, PaddingValues(), {}, {}, onPinScanShortcut = { pinned++ })
            }
        }
        compose.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Scan struk di layar utama"))
        compose.onNodeWithText("Pasang").performClick()
        assertEquals(1, pinned)
    }
}
