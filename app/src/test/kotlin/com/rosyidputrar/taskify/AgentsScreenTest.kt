package com.rosyidputrar.taskify

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.agents.Agent
import com.rosyidputrar.taskify.core.domain.agents.AgentCall
import com.rosyidputrar.taskify.core.domain.agents.AgentPreset
import com.rosyidputrar.taskify.core.domain.agents.SetupField
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.ui.settings.agents.ActivityUi
import com.rosyidputrar.taskify.ui.settings.agents.AgentDetail
import com.rosyidputrar.taskify.ui.settings.agents.AgentDetailActions
import com.rosyidputrar.taskify.ui.settings.agents.AgentSheet
import com.rosyidputrar.taskify.ui.settings.agents.AgentsActions
import com.rosyidputrar.taskify.ui.settings.agents.AgentsContent
import com.rosyidputrar.taskify.ui.settings.agents.AgentsUi
import com.rosyidputrar.taskify.ui.settings.agents.Connection
import com.rosyidputrar.taskify.ui.settings.agents.CreateAgent
import com.rosyidputrar.taskify.ui.settings.agents.TokenContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xxhdpi")
class AgentsScreenTest {
    @get:Rule val compose = createComposeRule()
    private val now = Dates.parseTimestampMillis("2026-12-23T03:00:00Z")!!
    private val claude = Agent("a", "Claude di HP", "x9Qz", AgentPreset.Coding.scopes, "2026-12-27T03:00:00Z", "2026-12-23T02:55:00Z", "Claude-User")
    private val old = Agent("b", "Cursor lama", "aaaa", setOf("tasks:read"), "2026-12-20T03:00:00Z", null, null)
    private val calls = listOf(
        AgentCall("1", "a", "Claude di HP", "create_task", "task", "t1", "Beli kopi", false, true, "2026-12-23T02:58:00Z"),
        AgentCall("2", "a", "Claude di HP", "update_note", "note", "n1", "Rapat", true, false, "2026-12-23T01:00:00Z"),
        AgentCall("3", "a", "Claude di HP", "create_note", "note", "n2", null, false, false, "2026-12-22T01:00:00Z"),
    )
    private val ui = AgentsUi(agents = listOf(claude, old), activity = ActivityUi(calls, next = "x"))

    private fun show(dark: Boolean = false, content: @Composable () -> Unit) = compose.setContent { TaskifyTheme(darkTheme = dark) { Surface { content() } } }
    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/agents_$name.png")

    @Test fun listShowsStateAndUndoes() {
        val undone = mutableListOf<String>(); val opened = mutableListOf<String>()
        show { AgentsContent(ui, now, PaddingValues(vertical = 24.dp), AgentsActions(undo = { undone += it.id }, openItem = { opened += it.id })) }
        compose.onNodeWithText("Berakhir 4 hari lagi").assertIsDisplayed()
        compose.onNodeWithText("Berakhir, tidak bisa masuk").assertExists()
        shot("list")
        compose.onNodeWithContentDescription("Urungkan: membuat tugas Beli kopi").performScrollTo().performClick()
        compose.onNodeWithText("Claude di HP membuat tugas Beli kopi").performClick()
        compose.onNodeWithText("Claude di HP membuat catatan (sudah dihapus)").performScrollTo().performClick() // tidak bisa dibuka
        compose.onNodeWithContentDescription("Urungkan: mengubah catatan Rapat").assertDoesNotExist()
        assertEquals(listOf("1"), undone); assertEquals(listOf("1"), opened)
    }

    @Test fun loadingIsCentered() {
        show { AgentsContent(AgentsUi(), now, PaddingValues(vertical = 24.dp), AgentsActions()) }
        val label = compose.onNodeWithText("Memuat agen…", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(180f, (label.left.value + label.right.value) / 2, 1f) // layar uji selebar 360 dp
    }

    @Test fun emptyAndError() {
        show(dark = true) { AgentsContent(AgentsUi(agents = emptyList(), error = "Perlu internet untuk mengelola agen."), now, PaddingValues(vertical = 24.dp), AgentsActions()) }
        compose.onNodeWithText("Perlu internet untuk mengelola agen.").assertIsDisplayed()
        compose.onNodeWithText("Hubungkan agen").assertIsNotEnabled()
        shot("empty_dark")
    }

    @Test fun createNeedsNameAndUsesPreset() {
        val made = mutableListOf<Triple<String, Set<String>, Int?>>()
        show { CreateAgent(false, null) { a, b, c -> made += Triple(a, b, c) } }
        compose.onNodeWithText("Buat token").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Nama agen").performScrollTo().performTextInput("Claude")
        shot("create")
        compose.onNodeWithText("30 hari").performScrollTo().performClick()
        compose.onNodeWithText("Buat token").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithText("Atur sendiri").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Keuangan: Baca").performScrollTo().performClick()
        compose.onNodeWithText("Data pribadi. Yang dibaca agen ikut terkirim ke penyedia AI-nya.").assertExists()
        shot("create_custom")
        compose.onNodeWithText("Buat token").performScrollTo().performClick()
        assertEquals(Triple("Claude", AgentPreset.Daily.scopes, 30 as Int?), made[0])
        assertEquals(AgentPreset.Daily.scopes + "finance:read", made[1].second)
    }

    @Test fun detailAsksBeforeRevoking() {
        val done = mutableListOf<String>()
        show { AgentDetail(AgentSheet.Detail(claude, ActivityUi(calls)), null, null, now, AgentDetailActions(revoke = { done += it }, save = { _, n, _ -> done += n })) }
        compose.onNodeWithText("Simpan").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithContentDescription("Catatan: Mati").performScrollTo().performClick()
        compose.onNodeWithText("Simpan").performScrollTo().assertIsEnabled()
        shot("detail")
        compose.onNodeWithText("Cabut akses").performScrollTo().performClick()
        assertEquals(emptyList(), done)
        compose.onNodeWithText("Cabut akses Claude di HP?").assertIsDisplayed()
        compose.onNodeWithText("Batal").performClick()
        assertEquals(emptyList(), done)
    }

    @Test fun tokenIsMaskedAndCopiedPerField() {
        val copied = mutableListOf<SetupField>(); val shared = mutableListOf<String>()
        val token = "tsk_" + "a".repeat(39) + "x9Qz"
        show { TokenContent(AgentSheet.Token(claude, token, connection = Connection.Connected), "https://x.test/mcp", { copied += it; true }, { shared += it }, {}) }
        compose.onNodeWithText("Bearer tsk_••••••••x9Qz").assertExists()
        compose.onNodeWithText("Bearer $token").assertDoesNotExist()
        shot("token")
        compose.onNodeWithText("Salin nilai header").performScrollTo().performClick()
        assertEquals("Bearer $token", copied.single().value)
        compose.onNodeWithText("✓ Nilai header disalin. Papan klip dikosongkan setelah 2 menit.").assertExists()
        compose.onNodeWithText("Tampilkan token").performScrollTo().performClick()
        compose.onNodeWithText("Bearer $token").assertExists()
        compose.onNodeWithText("Claude Code").performScrollTo().performClick()
        compose.onNodeWithText("Bagikan ke laptop").performScrollTo().performClick()
        assertEquals("claude mcp add --transport http taskify \"https://x.test/mcp\" --header \"Authorization: Bearer $token\"", shared.single())
    }
}
