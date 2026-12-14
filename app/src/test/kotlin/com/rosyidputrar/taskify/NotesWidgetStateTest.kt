package com.rosyidputrar.taskify

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.domain.notes.Note
import com.rosyidputrar.taskify.widget.NotesWidgetState
import com.rosyidputrar.taskify.widget.noteDisplayTitle
import com.rosyidputrar.taskify.widget.resolveNotesWidgetState
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Fase 4 — widget Catatan: galat muat dibedakan dari kosong (seperti widget Hari Ini),
 * PIN hanya menampilkan hitungan, judul diambil dari judul atau baris pertama isi.
 */
@RunWith(AndroidJUnit4::class)
class NotesWidgetStateTest {
    private fun note(
        id: String,
        title: String? = "Catatan $id",
        content: String = "isi",
    ) = Note(
        id = id,
        noteDate = null,
        title = title,
        content = content,
        pinned = false,
        createdAt = "",
        updatedAt = "",
    )

    @Test fun loadErrorIsErrorNotEmpty() {
        val state = resolveNotesWidgetState(Result.failure(IllegalStateException("db rusak")), locked = false)
        assertEquals(NotesWidgetState.Error, state)
    }

    @Test fun loadErrorBeatsLockedCount() {
        val state = resolveNotesWidgetState(Result.failure(IllegalStateException("db rusak")), locked = true)
        assertEquals(NotesWidgetState.Error, state)
    }

    @Test fun emptyListIsReadyEmpty() {
        val state = resolveNotesWidgetState(Result.success(emptyList()), locked = false)
        assertTrue(state is NotesWidgetState.Ready)
        assertTrue((state as NotesWidgetState.Ready).notes.isEmpty())
    }

    @Test fun loadedNotesAreReady() {
        val notes = listOf(note("a"), note("b"))
        val state = resolveNotesWidgetState(Result.success(notes), locked = false)
        assertEquals(NotesWidgetState.Ready(notes), state)
    }

    @Test fun lockedShowsCountOnly() {
        val state = resolveNotesWidgetState(Result.success(listOf(note("a"), note("b"))), locked = true)
        assertEquals(NotesWidgetState.Locked(2), state)
    }

    @Test fun displayTitlePrefersTitleThenFirstLine() {
        assertEquals("Judul", noteDisplayTitle(note("a", title = "Judul", content = "isi")))
        assertEquals("baris isi", noteDisplayTitle(note("a", title = null, content = "baris isi\nbaris dua")))
        assertEquals("Catatan tanpa judul", noteDisplayTitle(note("a", title = "  ", content = "")))
    }
}
