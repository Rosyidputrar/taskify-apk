package com.rosyidputrar.taskify

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.feature.auth.LockContent
import com.rosyidputrar.taskify.feature.auth.LockUiState
import com.rosyidputrar.taskify.feature.auth.LoginContent
import com.rosyidputrar.taskify.feature.auth.LoginUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** P2: jalan keluar aman saat PIN lupa/offline + bantuan pemulihan di layar Masuk. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class AuthRecoveryUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lockRequiresConfirmationBeforeLocalWipe() {
        var exits = 0
        compose.setContent {
            TaskifyTheme {
                LockContent(
                    pinLength = 6,
                    state = LockUiState(),
                    onDigit = {},
                    onBackspace = {},
                    onCooldownEnded = {},
                    onForgot = {},
                    onExit = { exits++ },
                )
            }
        }
        compose.onNodeWithText("Keluar & hapus data lokal").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Keluar dari Taskify?").assertExists()
        assertEquals(0, exits, "dialog konfirmasi tidak boleh langsung menghapus data")
        compose.onNodeWithText("Keluar & hapus").performClick()
        compose.waitForIdle()
        assertEquals(1, exits)
    }

    @Test fun loginHelpExplainsServerOwnerAndMfaRecovery() {
        compose.setContent {
            TaskifyTheme {
                LoginContent("Halo", LoginUiState(), onSubmit = { _, _ -> })
            }
        }
        compose.onNodeWithText("Butuh bantuan masuk?").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("tidak mengirim email reset sendiri", substring = true).assertExists()
        compose.onNodeWithText("kode pemulihan MFA", substring = true).assertExists()
    }
}
