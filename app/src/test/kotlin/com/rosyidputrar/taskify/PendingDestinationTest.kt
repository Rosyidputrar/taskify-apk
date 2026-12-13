package com.rosyidputrar.taskify

import com.rosyidputrar.taskify.ui.shell.AppEvent
import com.rosyidputrar.taskify.ui.shell.PendingDestination
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Satu tujuan eksternal tertunda, di luar antrean akun yang dibersihkan saat keluar. */
class PendingDestinationTest {
    @Before fun clearBefore() = PendingDestination.clear()

    @After fun clearAfter() = PendingDestination.clear()

    @Test fun keepsOnlyTheLatestDestination() {
        PendingDestination.store(AppEvent.OpenTask("t1"))
        PendingDestination.store(AppEvent.OpenTask("t2"))

        // Ketukan beruntun tidak mengantre beberapa layar: hanya tujuan terakhir yang diputar.
        assertEquals(AppEvent.OpenTask("t2"), PendingDestination.consume())
        assertNull(PendingDestination.consume())
    }

    @Test fun consumeIsOneShotAndClearDropsIt() {
        PendingDestination.store(AppEvent.OpenNote(id = "n1"))
        assertEquals(AppEvent.OpenNote(id = "n1"), PendingDestination.consume())
        assertNull(PendingDestination.consume())

        PendingDestination.store(AppEvent.OpenJournal(id = "j1"))
        PendingDestination.clear()
        assertNull(PendingDestination.consume())
    }
}
