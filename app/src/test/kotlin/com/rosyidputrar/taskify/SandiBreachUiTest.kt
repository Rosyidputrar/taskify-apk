package com.rosyidputrar.taskify

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.sandi.ItemPayload
import com.rosyidputrar.taskify.core.sandi.SandiItem
import com.rosyidputrar.taskify.feature.sandi.BreachBody
import com.rosyidputrar.taskify.feature.sandi.BreachState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class SandiBreachUiTest {
    @get:Rule val compose = createComposeRule()
    private fun item(id: String, password: String) = SandiItem(id, ItemPayload(title = id, password = password), "", "")
    private fun show(state: BreachState, items: List<SandiItem>, onOpen: (SandiItem) -> Unit = {}) =
        compose.setContent { TaskifyTheme { BreachBody(state, items, {}, onOpen) } }

    @Test fun leakedItemIsListedAndOpens() {
        var opened: String? = null
        show(BreachState(found = mapOf("123" to 1234L), checked = setOf("123", "kuat")), listOf(item("Email", "123"), item("Bank", "kuat"))) { opened = it.id }
        compose.onNodeWithText("Muncul 1.234 kali di kebocoran").assertIsDisplayed()
        compose.onNodeWithText("Bank").assertDoesNotExist()
        compose.onNodeWithText("Email").performClick()
        assertEquals("Email", opened)
    }

    @Test fun changedPasswordLeavesTheListButIsMarkedUnchecked() {
        show(BreachState(found = mapOf("123" to 5L), checked = setOf("123")), listOf(item("Email", "baru")))
        compose.onNodeWithText("Tidak ada sandi yang ditemukan di database kebocoran.").assertIsDisplayed()
        compose.onNodeWithText("1 sandi baru atau yang baru diganti belum diperiksa.").assertIsDisplayed()
    }

    @Test fun passwordsNeverReachToString() =
        assertFalse(BreachState(found = mapOf("rahasia" to 1L), checked = setOf("rahasia")).toString().contains("rahasia"))
}
