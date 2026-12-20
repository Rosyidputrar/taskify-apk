package com.rosyidputrar.taskify

import androidx.activity.ComponentActivity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.editor.SaveState
import com.rosyidputrar.taskify.core.ui.markdown.DateChip
import com.rosyidputrar.taskify.core.ui.markdown.EditorTopBar
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertTrue

/**
 * Di layar sempit (320dp) atau huruf besar, chip tanggal + indikator simpan dulu mendorong tombol
 * Bagikan & Lainnya (berisi "Pindahkan ke Sampah") keluar dari bilah atas editor.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w320dp-h640dp-xhdpi")
class EditorTopBarNarrowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun actionsStayVisibleOnNarrowScreen() {
        compose.setContent {
            TaskifyTheme {
                EditorTopBar(
                    onBack = {},
                    saveState = SaveState.Saved,
                    onRetry = {},
                    leading = { DateChip("Min, 20 Des", onClick = {}, module = TaskifyModule.Journal, contentDescription = "Tanggal") },
                    actions = {
                        IconButton(onClick = {}) { Icon(Icons.Outlined.Share, contentDescription = "Bagikan") }
                        IconButton(onClick = {}) { Icon(Icons.Outlined.MoreVert, contentDescription = "Lainnya") }
                    },
                )
            }
        }
        val root = compose.onRoot().getBoundsInRoot()
        for (desc in listOf("Bagikan", "Lainnya", "Kembali", "Tanggal")) {
            val node = compose.onNodeWithContentDescription(desc, useUnmergedTree = false)
            node.assertIsDisplayed()
            val b = node.getBoundsInRoot()
            assertTrue((b.right - b.left) >= 24.dp && b.right <= root.right, "$desc terpotong/terdorong keluar: $b (root $root)")
        }
    }
}
