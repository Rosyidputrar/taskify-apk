package com.rosyidputrar.taskify

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.backup.OpenedBackup
import com.rosyidputrar.taskify.core.backup.BackupProblem
import com.rosyidputrar.taskify.core.backup.BackupState
import com.rosyidputrar.taskify.core.backup.DriveBackup
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.backup.BackupSnapshot
import com.rosyidputrar.taskify.core.domain.backup.PlannedRow
import com.rosyidputrar.taskify.core.domain.backup.RestorePlan
import com.rosyidputrar.taskify.ui.settings.backup.BackupActions
import com.rosyidputrar.taskify.ui.settings.backup.BackupChoice
import com.rosyidputrar.taskify.ui.settings.backup.BackupContent
import com.rosyidputrar.taskify.ui.settings.backup.RestoreActions
import com.rosyidputrar.taskify.ui.settings.backup.RestoreContent
import com.rosyidputrar.taskify.ui.settings.backup.RestoreStep
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class BackupUiTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<String>()
    private val actions = BackupActions(
        connect = { calls += "connect" }, setPassword = { calls += "password" }, backupNow = { calls += "backup" }, restore = { calls += "restore" },
    )

    private fun show(content: @Composable () -> Unit) =
        compose.setContent { TaskifyTheme { Column(Modifier.verticalScroll(rememberScrollState())) { content() } } }

    private fun plan(added: Map<String, Int> = mapOf("notes" to 2, "taggings" to 1), locked: Int = 0, vaultHere: Boolean = false, other: Boolean = false) = RestorePlan(
        groups = listOf(List(added.values.sum()) { PlannedRow("notes", "$it", emptyMap()) }), added = added, existing = 4,
        needsOldVault = locked, foreignAttachments = 0, broken = 0, otherAccount = other, needsVaultHere = vaultHere,
    )
    private fun preview(plan: RestorePlan) = RestoreStep.Preview(OpenedBackup(BackupSnapshot("u", "2026-12-20T03:00:00Z", emptyMap()), null, plan))

    @Test fun newPhoneCanConnectOrRestore() {
        show { BackupContent(BackupState(), null, actions) }
        compose.onNodeWithText("Hubungkan Google Drive").performClick()
        compose.onNodeWithText("Pulihkan").performClick()
        compose.onNodeWithText("Backup sekarang").assertDoesNotExist()
        assertEquals(listOf("connect", "restore"), calls)
    }

    @Test fun connectedWithoutPasswordAsksForOne() {
        show { BackupContent(BackupState(account = "a@b.c"), null, actions) }
        compose.onNodeWithText("Atur sandi backup").performClick()
        assertEquals(listOf("password"), calls)
    }

    @Test fun revokedPermissionOffersReconnect() {
        show { BackupContent(BackupState("a@b.c", enabled = true, problem = BackupProblem.Permission), null, actions) }
        compose.onNodeWithText(BackupProblem.Permission.message).assertIsDisplayed()
        compose.onNodeWithText("Hubungkan ulang").performClick()
        assertEquals(listOf("connect"), calls)
    }

    @Test fun fullDriveCanBeRetried() {
        show { BackupContent(BackupState("a@b.c", enabled = true, problem = BackupProblem.DriveFull), null, actions) }
        compose.onNodeWithText("Backup sekarang").performClick()
        assertEquals(listOf("backup"), calls)
    }

    @Test fun listMarksBackupsFromAnotherAccount() {
        var picked: String? = null
        val file = DriveBackup("f1", "x", 1_766_000_000_000, 2048, null, "o")
        show { RestoreContent(RestoreStep.Choose(listOf(BackupChoice(file, mine = false)), true), RestoreActions(choose = { picked = it.id })) }
        compose.onNodeWithText("dari akun Taskify lain", substring = true).performClick()
        assertEquals("f1", picked)
    }

    @Test fun previewSaysWhatIsAddedAndKept() {
        var applied = 0
        show { RestoreContent(preview(plan()), RestoreActions(apply = { applied++ })) }
        compose.onNodeWithText("Akan ditambahkan: 2 catatan.").assertIsDisplayed()
        compose.onNodeWithText("4 data sudah ada dan tidak diubah.").assertIsDisplayed()
        compose.onNodeWithText("Pulihkan 3 data").performClick()
        assertEquals(1, applied)
    }

    @Test fun lockedItemsAskForOldMasterPassword() {
        var given: String? = null
        show { RestoreContent(preview(plan(locked = 3)), RestoreActions(oldMaster = { given = it })) }
        compose.onNodeWithText("Master password lama").performScrollTo().performTextInput("lama")
        compose.onNodeWithText("Sertakan item terkunci").performScrollTo().performClick()
        assertEquals("lama", given)
    }

    @Test fun lockedItemsWithoutVaultHereExplainNextStep() {
        show { RestoreContent(preview(plan(locked = 3, vaultHere = true, other = true)), RestoreActions()) }
        compose.onNodeWithText("Buat brankas di modul Sandi dulu", substring = true).assertExists()
        compose.onNodeWithText("Master password lama").assertDoesNotExist()
    }

    @Test fun wrongPasswordIsShown() {
        show { RestoreContent(RestoreStep.Password("Sandi backup salah, atau berkasnya rusak."), RestoreActions()) }
        compose.onNodeWithText("Sandi backup salah, atau berkasnya rusak.").assertIsDisplayed()
    }
}
