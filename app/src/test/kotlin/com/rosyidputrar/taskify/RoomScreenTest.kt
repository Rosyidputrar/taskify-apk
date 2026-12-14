package com.rosyidputrar.taskify

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.ui.room.RoomScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/**
 * Ruang: sematkan modul tidak boleh hanya bisa lewat ketuk-tahan. Aksi TalkBack dan ikon pin
 * harus memberi jalan yang sama, dan modul yang selalu ada di dok harus menjelaskan alasannya.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class RoomScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun room(
        pinned: TaskifyModule? = null,
        onPinned: (TaskifyModule?) -> Unit = {},
    ) {
        compose.setContent {
            TaskifyTheme {
                RoomScreen(PaddingValues(), pinned, onOpenModule = {}, onPinnedModuleChange = onPinned)
            }
        }
        compose.waitForIdle()
    }

    private fun action(label: String) =
        SemanticsMatcher("aksi $label") { node ->
            node.config.getOrNull(SemanticsActions.CustomActions)?.any { it.label == label } == true
        }

    private fun invoke(label: String) {
        val node = compose.onNode(action(label)).fetchSemanticsNode()
        node.config[SemanticsActions.CustomActions].first { it.label == label }.action()
        compose.waitForIdle()
    }

    @Test fun accessibilityActionPinsModule() {
        var pinned: TaskifyModule? = null
        room(onPinned = { pinned = it })
        invoke("Sematkan Tugas ke dok")
        compose.onNodeWithText("Sematkan ke dok?").assertExists()
        compose.onNodeWithText("Sematkan").performClick()
        assertEquals(TaskifyModule.Tasks, pinned)
    }

    @Test fun alwaysInDockExplainsInsteadOfNoOp() {
        room()
        invoke("Beranda selalu ada di dok")
        compose.onNodeWithText("Beranda selalu ada di dok").assertExists()
        compose.onNodeWithText("Mengerti").assertExists()
    }

    @Test fun pinIconIsReachableWithoutLongPress() {
        compose.setContent {
            TaskifyTheme {
                RoomScreen(PaddingValues(), null, onOpenModule = {}, onPinnedModuleChange = {})
            }
        }
        compose.waitForIdle()
        // Ikon pin pada kartu Tugas adalah target ketuk tersendiri (bukan ketuk-tahan).
        compose.onNodeWithContentDescription("Sematkan Tugas ke dok").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Sematkan ke dok?").assertExists()
    }
}
