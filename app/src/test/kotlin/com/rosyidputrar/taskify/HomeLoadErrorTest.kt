package com.rosyidputrar.taskify

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.calendar.buildMonthGrid
import com.rosyidputrar.taskify.feature.calendar.CalendarContent
import com.rosyidputrar.taskify.feature.calendar.CalendarUiState
import com.rosyidputrar.taskify.feature.journal.JournalContent
import com.rosyidputrar.taskify.feature.journal.JournalUiState
import com.rosyidputrar.taskify.feature.notes.NotesContent
import com.rosyidputrar.taskify.feature.notes.NotesUiState
import com.rosyidputrar.taskify.feature.tasks.TasksContent
import com.rosyidputrar.taskify.feature.tasks.TasksUiState
import com.rosyidputrar.taskify.ui.home.HomeContent
import com.rosyidputrar.taskify.ui.home.HomeUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/**
 * Query pertama gagal bukan lagi "Memuat…" selamanya: setiap daftar menampilkan galat dan
 * tombol "Coba lagi" yang memicu pemuatan ulang.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class HomeLoadErrorTest {
    @get:Rule val compose = createComposeRule()
    private val padding = PaddingValues(top = 24.dp, bottom = 24.dp)

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { TaskifyTheme { Surface(color = MaterialTheme.colorScheme.background) { content() } } }
        compose.waitForIdle()
    }

    @Test fun homeShowsRetryWhenFirstLoadFails() {
        var retried = 0
        show {
            HomeContent(
                HomeUiState(today = "2026-10-07", loadError = true),
                "Rosyid",
                padding,
                {},
                {},
                {},
                {},
                onRetryLoad = { retried += 1 },
            )
        }
        compose.onNodeWithText("Beranda gagal dimuat").assertExists()
        compose.onNodeWithContentDescription("Memuat ringkasan hari ini…").assertDoesNotExist()
        compose.onNodeWithText("Coba lagi").performClick()
        assertEquals(1, retried)
    }

    @Test fun tasksShowsRetryWhenFirstLoadFails() {
        show {
            TasksContent(
                TasksUiState(today = "2026-10-07", loadError = true),
                SampleData.NoActions,
                padding,
            )
        }
        compose.onNodeWithText("Tugas gagal dimuat").assertExists()
        compose.onNodeWithContentDescription("Memuat…").assertDoesNotExist()
        compose.onNodeWithText("Coba lagi").assertExists()
    }

    @Test fun notesShowsRetryWhenFirstLoadFails() {
        show {
            NotesContent(
                NotesUiState(today = "2026-10-07", loadError = true),
                SampleJournal.Actions,
                padding,
                onOpenNote = {},
                onNewNote = {},
            )
        }
        compose.onNodeWithText("Catatan gagal dimuat").assertExists()
        compose.onNodeWithText("Coba lagi").assertExists()
    }

    @Test fun journalShowsRetryWhenFirstLoadFails() {
        show {
            JournalContent(
                JournalUiState(today = "2026-10-07", loadError = true),
                SampleJournal.Actions,
                padding,
                onOpenEntry = {},
                onNewEntry = {},
            )
        }
        compose.onNodeWithText("Jurnal gagal dimuat").assertExists()
        compose.onNodeWithText("Coba lagi").assertExists()
    }

    @Test fun calendarShowsRetryWhenFirstLoadFails() {
        val month = "2026-10-01"
        show {
            CalendarContent(
                CalendarUiState(
                    today = "2026-10-07",
                    month = month,
                    selected = "2026-10-07",
                    grid = buildMonthGrid(month),
                    loadError = true,
                ),
                contentPadding = padding,
                detailEnabled = false,
            )
        }
        compose.onNodeWithText("Kalender gagal dimuat").assertExists()
        compose.onNodeWithText("Coba lagi").assertExists()
    }
}
