package com.rosyidputrar.taskify

import androidx.compose.material3.SnackbarDuration
import com.rosyidputrar.taskify.core.designsystem.component.UiMessage
import com.rosyidputrar.taskify.ui.shell.SnackbarQueue
import com.rosyidputrar.taskify.ui.shell.snackbarDurationFor
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import kotlin.test.assertEquals

/** Kebijakan snackbar: undo tidak boleh hilang karena pesan berikutnya. */
class SnackbarQueueTest {
    @Test fun messagesKeptInOrderInsteadOfOverwritingUndo() =
        runBlocking {
            val queue = SnackbarQueue<UiMessage>()
            queue.offer(UiMessage("Tugas dihapus", "Urungkan") {})
            queue.offer(UiMessage("Tugas ditambahkan"))
            queue.offer(UiMessage("Catatan dipindahkan ke Sampah", "Urungkan") {})

            assertEquals("Tugas dihapus", withTimeout(1_000) { queue.receive() }.text)
            assertEquals("Tugas ditambahkan", withTimeout(1_000) { queue.receive() }.text)
            assertEquals("Catatan dipindahkan ke Sampah", withTimeout(1_000) { queue.receive() }.text)
        }

    @Test fun actionMessagesStayLongerThanInfo() {
        assertEquals(SnackbarDuration.Long, snackbarDurationFor(UiMessage("Dihapus", "Urungkan") {}))
        assertEquals(SnackbarDuration.Short, snackbarDurationFor(UiMessage("Disimpan")))
    }
}
