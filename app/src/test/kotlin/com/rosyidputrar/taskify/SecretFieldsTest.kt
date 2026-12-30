package com.rosyidputrar.taskify

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.feature.auth.LoginContent
import com.rosyidputrar.taskify.feature.auth.LoginUiState
import com.rosyidputrar.taskify.feature.sandi.ItemEditor
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Rahasia yang sedang diketik: tidak ikut disimpan sistem, tetapi tidak hilang saat layar diputar. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SecretFieldsTest {
    @get:Rule val compose = createEmptyComposeRule()

    class Host : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent { TaskifyTheme { screen() } }
        }
        fun save() = Bundle().also { onSaveInstanceState(it) }
    }

    @Before fun register() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(app.packageManager).addOrUpdateActivity(ActivityInfo().apply { name = Host::class.java.name; packageName = app.packageName })
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Host::class.java))
    }

    private fun Bundle.flat(): String = keySet().joinToString { k ->
        @Suppress("DEPRECATION") when (val v = get(k)) { is Bundle -> "$k={${v.flat()}}"; else -> "$k=$v" }
    }

    private fun check(field: Int, saved: String?, content: @Composable () -> Unit) {
        screen = content
        ActivityScenario.launch(Host::class.java).use { s ->
            compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("BUKANRAHASIA")
            compose.onAllNodes(hasSetTextAction())[field].performTextReplacement(SECRET)
            compose.waitForIdle()
            s.onActivity {
                val state = it.save().flat()
                assertFalse(SECRET in state, "rahasia masuk ke state yang disimpan sistem")
                if (saved != null) assertTrue(saved in state, "tes ini harus benar-benar membaca state Compose")
            }
            s.recreate()
            compose.waitForIdle()
            assertEquals(1, compose.onAllNodesWithText("BUKANRAHASIA").fetchSemanticsNodes().size, "ketikan hilang saat layar diputar")
        }
    }

    @Test fun loginPassword() = check(1, "BUKANRAHASIA") { LoginContent("Halo", LoginUiState(), { _, _ -> }) }

    @Test fun vaultItem() = check(2, null) { ItemEditor(null, SampleSandi.state(), SampleSandi.Actions) {} }

    private companion object {
        const val SECRET = "s3cr3t-ku"
        var screen: @Composable () -> Unit = {}
    }
}
