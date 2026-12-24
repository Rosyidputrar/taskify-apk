package com.rosyidputrar.taskify

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.ui.settings.widgets.PlacedWidget
import com.rosyidputrar.taskify.ui.settings.widgets.WidgetsContent
import com.rosyidputrar.taskify.widget.WidgetChoices
import com.rosyidputrar.taskify.widget.WidgetKind
import com.rosyidputrar.taskify.widget.WidgetPicker
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi", application = Application::class)
class WidgetsScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun installsAndChangesContent() {
        val log = mutableListOf<String>()
        rule.setContent {
            TaskifyTheme(darkTheme = false) {
                Surface { WidgetsContent(PaddingValues(vertical = 24.dp), mapOf(WidgetKind.Note to listOf(PlacedWidget(7, "Belanja Natal"))), true, {}, { log += it.name }, { log += "ganti $it" }, {}) }
            }
        }
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/widget_page.png")
        rule.onNodeWithText("Pasang Hari ini").performClick()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Kalau tidak berhasil", ignoreCase = true))
        rule.onNodeWithText("Belanja Natal").assertExists()
        rule.onNodeWithText("Ganti isi").performClick()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/widget_page_end.png")
        assertEquals(listOf("Today", "ganti 7"), log)
    }

    @Test fun pickerSearchesManyNotes() {
        var picked: String? = null
        rule.setContent {
            TaskifyTheme(darkTheme = false) {
                Surface { WidgetPicker("Pilih catatan", WidgetChoices(listOf("" to "Otomatis") + (1..40).map { "$it" to "Catatan $it" }), "2", Modifier.padding(20.dp)) { picked = it } }
            }
        }
        rule.onNodeWithText("Catatan 2").assertIsSelected()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/widget_picker.png")
        rule.onNodeWithText("Cari").performTextInput("catatan 37")
        rule.onNodeWithText("Catatan 37").performClick()
        assertEquals("37", picked)
    }
}
