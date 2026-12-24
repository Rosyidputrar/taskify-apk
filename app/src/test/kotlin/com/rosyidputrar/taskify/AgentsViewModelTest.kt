package com.rosyidputrar.taskify

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.domain.agents.Agent
import com.rosyidputrar.taskify.core.domain.agents.AgentCall
import com.rosyidputrar.taskify.core.files.AgentActivity
import com.rosyidputrar.taskify.core.files.AgentsException
import com.rosyidputrar.taskify.core.files.AgentsGateway
import com.rosyidputrar.taskify.core.files.NewToken
import com.rosyidputrar.taskify.ui.settings.agents.AgentSheet
import com.rosyidputrar.taskify.ui.settings.agents.AgentsViewModel
import com.rosyidputrar.taskify.ui.settings.agents.Connection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class AgentsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun agent(id: String, used: String? = null) = Agent(id, "Agen $id", "abcd", setOf("tasks:read"), null, used, null)
    private fun call(id: String) = AgentCall(id, "a", "Agen a", "create_task", "task", "t$id", "T$id", false, true, "2026-12-23T01:00:00Z")

    private inner class Fake : AgentsGateway {
        var agents = listOf(agent("a"))
        var failure: AgentsException? = null
        var gate: CompletableDeferred<Unit>? = null
        val log = mutableListOf<String>()
        private suspend fun step(name: String) { log += name; gate?.await(); failure?.let { throw it } }
        override suspend fun list(): List<Agent> { step("list"); return agents }
        override suspend fun create(name: String, scopes: Set<String>, expiresInDays: Int?): NewToken { step("create $name"); agents = agents + agent("baru"); return NewToken(agent("baru"), "tsk_rahasia") }
        override suspend fun update(id: String, name: String, scopes: Set<String>): Agent { step("update"); return agent(id).copy(name = name, scopes = scopes) }
        override suspend fun extend(id: String, expiresInDays: Int?): Agent { step("extend"); return agent(id) }
        override suspend fun rotate(id: String): NewToken { step("rotate"); return NewToken(agent(id), "tsk_kedua") }
        override suspend fun revoke(id: String) = step("revoke $id")
        override suspend fun activity(agentId: String?, before: String?): AgentActivity {
            step("activity $agentId $before")
            return if (before == null) AgentActivity(listOf(call("1"), call("2")), "p2") else AgentActivity(listOf(call("2"), call("3")), null)
        }
        override suspend fun undo(callId: String) = step("undo $callId")
    }
    private val fake = Fake()
    private fun test(block: suspend TestScope.(AgentsViewModel) -> Unit) = runTest(dispatcher) {
        val vm = AgentsViewModel(fake, Messenger())
        block(vm)
        vm.stopWatching()
    }

    @Test fun loadsPagesWithoutDuplicates() = test { vm ->
        vm.refresh(); advanceUntilIdle()
        vm.moreActivity(); vm.moreActivity(); advanceUntilIdle() // ketuk dua kali
        assertEquals(listOf("1", "2", "3"), vm.ui.value.activity.calls!!.map { it.id })
        assertNull(vm.ui.value.activity.next)
        assertEquals(1, fake.log.count { it == "activity null p2" })
    }

    @Test fun offlineKeepsWhatWasShown() = test { vm ->
        vm.refresh(); advanceUntilIdle()
        fake.failure = AgentsException("Perlu internet", "offline")
        vm.refresh(); advanceUntilIdle()
        assertEquals("Perlu internet", vm.ui.value.error)
        assertEquals(1, vm.ui.value.agents!!.size)
        fake.failure = AgentsException("Verifikasi", "mfa_required")
        vm.refresh(); advanceUntilIdle()
        assertTrue(vm.ui.value.needsMfa)
        fake.failure = null
        vm.refresh(); advanceUntilIdle()
        assertNull(vm.ui.value.error); assertFalse(vm.ui.value.loading)
    }

    @Test fun createdTokenIsShownEvenIfTheSheetWasClosed() = test { vm ->
        vm.refresh(); advanceUntilIdle()
        vm.openCreate()
        fake.gate = CompletableDeferred()
        vm.create(" Claude ", setOf("tasks:read"), 30); vm.create("dobel", emptySet(), null)
        advanceTimeBy(10)
        vm.closeSheet()
        fake.gate!!.complete(Unit); fake.gate = null
        advanceUntilIdle()
        assertEquals("tsk_rahasia", assertIs<AgentSheet.Token>(vm.ui.value.sheet).token)
        assertEquals(1, fake.log.count { it.startsWith("create") })
        assertFalse("tsk_" in vm.ui.value.toString()) // tidak bocor lewat log keadaan
        vm.closeSheet(); advanceUntilIdle()
        assertNull(vm.ui.value.sheet)
    }

    @Test fun errorsStayInTheOpenSheet() = test { vm ->
        vm.openCreate()
        fake.failure = AgentsException("Sudah ada 10 agen aktif.", "too_many")
        vm.create("x", setOf("tasks:read"), 7); advanceUntilIdle()
        assertEquals("Sudah ada 10 agen aktif.", vm.ui.value.sheetError)
        assertEquals(AgentSheet.Create, vm.ui.value.sheet); assertNull(vm.ui.value.busy)
    }

    @Test fun undoMarksBothLists() = test { vm ->
        vm.refresh(); advanceUntilIdle()
        vm.open(agent("a")); advanceUntilIdle()
        vm.undo(call("1")); advanceUntilIdle()
        val detail = assertIs<AgentSheet.Detail>(vm.ui.value.sheet)
        for (list in listOf(vm.ui.value.activity.calls!!, detail.activity.calls!!)) { assertTrue(list[0].undone); assertFalse(list[0].canUndo); assertFalse(list[1].undone) }
    }

    @Test fun revokeRemovesTheAgent() = test { vm ->
        vm.refresh(); advanceUntilIdle()
        vm.open(agent("a")); vm.revoke("a"); advanceUntilIdle()
        assertEquals(emptyList(), vm.ui.value.agents); assertNull(vm.ui.value.sheet)
    }

    @Test fun watchesForTheFirstConnectionThenStops() = test { vm ->
        vm.rotate("a"); advanceUntilIdle()
        vm.watchConnection(); advanceTimeBy(AgentsViewModel.POLL_MS + 10)
        assertEquals(Connection.Waiting, (vm.ui.value.sheet as AgentSheet.Token).connection)
        fake.agents = listOf(agent("a", used = "2026-12-23T03:00:00Z"))
        advanceUntilIdle()
        assertEquals(Connection.Connected, (vm.ui.value.sheet as AgentSheet.Token).connection)
        val asked = fake.log.size
        advanceTimeBy(60_000)
        assertEquals(asked, fake.log.size)
    }

    @Test fun givesUpWatchingEventually() = test { vm ->
        vm.rotate("a"); advanceUntilIdle()
        vm.watchConnection(); advanceUntilIdle()
        assertEquals(Connection.Stopped, (vm.ui.value.sheet as AgentSheet.Token).connection)
        assertEquals(AgentsViewModel.MAX_POLLS, fake.log.count { it == "list" })
    }
}
