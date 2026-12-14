package com.rosyidputrar.taskify

import android.net.Uri
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.feature.files.PublicDownload
import com.rosyidputrar.taskify.feature.files.PublicFileActions
import com.rosyidputrar.taskify.feature.files.PublicFileContent
import com.rosyidputrar.taskify.feature.files.PublicFileState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** P2: halaman publik harus punya tombol tutup eksplisit, bukan hanya gesture/back sistem. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PublicFileUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun publicPageHasExplicitCloseButton() {
        var closed = 0
        val actions =
            object : PublicFileActions {
                override fun retry() = Unit

                override fun save(target: Uri) = Unit

                override fun browserUrl(): String? = null
            }
        compose.setContent {
            TaskifyTheme {
                PublicFileContent(PublicFileState.Missing, PublicDownload(), actions, onClose = { closed++ })
            }
        }
        compose.onNodeWithText("Tutup").performClick()
        assertEquals(1, closed)
    }
}
