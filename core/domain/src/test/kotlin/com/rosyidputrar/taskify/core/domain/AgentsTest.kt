package com.rosyidputrar.taskify.core.domain

import com.rosyidputrar.taskify.core.domain.agents.AgentAccess
import com.rosyidputrar.taskify.core.domain.agents.AgentArea
import com.rosyidputrar.taskify.core.domain.agents.AgentCall
import com.rosyidputrar.taskify.core.domain.agents.AgentClient
import com.rosyidputrar.taskify.core.domain.agents.AgentPreset
import com.rosyidputrar.taskify.core.domain.agents.AgentScopes
import com.rosyidputrar.taskify.core.domain.agents.AgentState
import com.rosyidputrar.taskify.core.domain.agents.AgentText
import com.rosyidputrar.taskify.core.domain.reminders.Digests
import com.rosyidputrar.taskify.core.domain.time.Dates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentsTest {
    private val now = Dates.parseTimestampMillis("2026-12-23T03:00:00+00:00")!!

    @Test fun writeIncludesReadAndLoweringDropsShare() {
        val shared = AgentScopes.withShare(emptySet(), AgentArea.Files, true)
        assertEquals(setOf("files:read", "files:write", "files:share"), shared)
        assertEquals(shared, AgentScopes.with(shared, AgentArea.Files, AgentAccess.Write))
        assertEquals(setOf("files:read"), AgentScopes.with(shared, AgentArea.Files, AgentAccess.Read))
        assertEquals(emptySet(), AgentScopes.with(shared, AgentArea.Files, AgentAccess.None))
    }

    @Test fun unknownScopesSurviveEditing() {
        val s = AgentScopes.with(setOf("baru:read", "tasks:read"), AgentArea.Tasks, AgentAccess.Write)
        assertEquals(setOf("baru:read", "tasks:read", "tasks:write"), s)
    }

    @Test fun presetsNeverContainPersonalDataOrSharing() {
        for (p in AgentPreset.entries) {
            AgentArea.entries.filter { it.personal }.forEach { assertEquals(AgentAccess.None, AgentScopes.access(p.scopes, it), p.name) }
            assertFalse(p.scopes.any { it.endsWith(":share") }, p.name)
        }
        assertTrue(AgentPreset.ReadOnly.scopes.all { it.endsWith(":read") })
    }

    @Test fun describesScopes() {
        assertEquals("Tugas, Catatan", AgentText.scopes(AgentPreset.Daily.scopes))
        assertEquals("Tugas, Catatan (baca saja)", AgentText.scopes(setOf("tasks:read", "tasks:write", "notes:read")))
        assertEquals("Tugas, Catatan, Vault Kode, Berkas · baca saja", AgentText.scopes(AgentPreset.ReadOnly.scopes))
        assertEquals("Berkas (bisa membagikan)", AgentText.scopes(setOf("files:read", "files:write", "files:share")))
        assertEquals("Tanpa izin", AgentText.scopes(emptySet()))
    }

    @Test fun expiryAndUsage() {
        assertEquals(AgentState.Active, AgentText.state(null, now))
        // Bentuk asli dari server
        assertEquals("Berakhir 8 hari lagi", AgentText.expiry("2026-12-30T11:32:36.73+00:00", now))
        assertEquals(AgentState.Expiring, AgentText.state("2026-12-29T00:00:00+00:00", now))
        assertEquals("Berakhir hari ini atau besok", AgentText.expiry("2026-12-23T04:00:00+00:00", now))
        assertEquals(AgentState.Expired, AgentText.state("2026-12-23T03:00:00+00:00", now))
        assertEquals(listOf("baru saja", "5 menit lalu", "3 jam lalu", "4 hari lalu"), listOf(0L, 5L, 180L, 5760L).map { AgentText.ago(Dates.millisToIso(now - it * 60_000), now) })
    }

    @Test fun tokenIsNeverPartOfTheAddress() {
        val url = AgentText.mcpUrl("https://x.supabase.co/")
        assertEquals("https://x.supabase.co/functions/v1/mcp?forceFunctionRegion=ap-northeast-2", url)
        for (c in AgentClient.entries) {
            val setup = AgentText.setup(c, url, "tsk_rahasia")
            assertTrue(setup.fields.any { "Bearer tsk_rahasia" in it.value }, c.name)
            // Yang memuat token selalu ditandai rahasia (papan klip dikosongkan, pratinjau disembunyikan)
            setup.fields.forEach { assertEquals("tsk_" in it.value, it.secret, "${c.name} ${it.label}"); assertFalse(Regex("https:\\S*tsk_").containsMatchIn(it.value)) }
        }
    }

    private fun call(id: String, at: String, undone: Boolean = false, title: String? = id) =
        AgentCall(id, "a", "Claude", "create_task", "task", id, title, undone, !undone, at)

    @Test fun digestCountsOnlyTodayInWib() {
        // 17.30 UTC tanggal 22 = 00.30 WIB tanggal 23
        val calls = listOf(call("Kopi", "2026-12-23T02:00:00+00:00"), call("Batal", "2026-12-23T01:00:00+00:00", undone = true), call("Susu", "2026-12-22T17:30:00+00:00"), call("Lama", "2026-12-22T16:30:00+00:00"))
        val d = Digests.agents(calls, "2026-12-23")!!
        assertEquals("2 perubahan", d.summary)
        assertEquals(listOf("Claude membuat 2 perubahan", "• membuat tugas Kopi", "• membuat tugas Susu"), d.lines)
        assertNull(Digests.agents(calls, "2026-12-24"))
        assertEquals("+2 lagi", Digests.agents(List(5) { call("$it", "2026-12-23T02:00:00+00:00") }, "2026-12-23")!!.lines.last())
    }
}
