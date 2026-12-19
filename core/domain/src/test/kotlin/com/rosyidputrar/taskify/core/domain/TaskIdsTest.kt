package com.rosyidputrar.taskify.core.domain

import com.rosyidputrar.taskify.core.domain.tasks.nextOccurrenceId
import com.rosyidputrar.taskify.core.domain.tasks.nextSubtaskId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class TaskIdsTest {
    private val series = "0193b3c4-1111-7000-8000-000000000001"

    @Test fun deterministicPerSeriesAndDate() {
        val a = nextOccurrenceId(series, "2027-01-01")
        assertEquals(a, nextOccurrenceId(series, "2027-01-01"))
        assertNotEquals(a, nextOccurrenceId(series, "2027-02-01"))
    }

    // Vektor yang sama diuji di webapp (src/features/tasks/task-ids.test.ts).
    @Test fun matchesWebappVectors() {
        val next = nextOccurrenceId(series, "2027-01-01")
        assertEquals("fad88a27-4f3c-8204-bb47-178aaa7f019e", next)
        assertEquals("7377053a-f479-805f-ad9d-35cb0226712f", nextSubtaskId(next, "0193b3c4-2222-7000-8000-000000000002"))
    }
}
