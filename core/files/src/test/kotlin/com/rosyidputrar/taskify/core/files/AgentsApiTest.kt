package com.rosyidputrar.taskify.core.files

import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.functions.Functions
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Bentuk jawabannya disalin dari manage.ts di repo webapp. */
class AgentsApiTest {
    private val sent = mutableListOf<String>()

    @OptIn(SupabaseInternal::class)
    private fun api(status: HttpStatusCode = HttpStatusCode.OK, answer: () -> String) = AgentsApi(
        createSupabaseClient("https://demo.supabase.co", "sb_publishable_test") {
            httpEngine = MockEngine { request ->
                assertEquals("/functions/v1/agents", request.url.encodedPath)
                sent += request.body.toByteArray().decodeToString()
                respond(answer(), status, headersOf("Content-Type", "application/json"))
            }
            install(Functions)
        },
    )
    private val agent = """{"id":"a1","name":"claude code","hint":"x9Qz","scopes":["tasks:read","baru:read"],"expires_at":null,"last_used_at":"2026-12-23T11:33:50.446744+00:00","last_client":"Claude-User","created_at":"2026-12-23T11:32:36+00:00"}"""

    @Test fun readsAgents() = runBlocking {
        val a = api { """{"agents":[$agent]}""" }.list().single()
        assertEquals(setOf("tasks:read", "baru:read"), a.scopes)
        assertNull(a.expiresAt); assertEquals("Claude-User", a.lastClient)
        assertEquals("""{"action":"list"}""", sent.single())
    }

    @Test fun noExpiryIsSentAsNull() = runBlocking {
        val made = api { """{"agent":$agent,"token":"tsk_x"}""" }.create("A", setOf("tasks:write", "tasks:read"), null)
        assertEquals("tsk_x", made.token)
        assertEquals("""{"action":"create","name":"A","scopes":["tasks:read","tasks:write"],"expiresInDays":null}""", sent.single())
    }

    @Test fun readsActivityPages() = runBlocking {
        val page = api {
            """{"calls":[{"id":"c1","agent_id":"a1","agent_name":"claude code","tool":"create_task","entity_type":"task","entity_id":"t1","title":null,"error_code":null,"undone_at":null,"created_at":"2026-12-23T11:40:00+00:00","can_undo":true}],"next":"2026-12-23T11:40:00+00:00"}"""
        }.activity("a1", "2026-12-24T00:00:00+00:00")
        assertTrue(page.calls.single().canUndo); assertFalse(page.calls.single().undone); assertNull(page.calls.single().title)
        assertEquals("2026-12-23T11:40:00+00:00", page.next)
        assertEquals("""{"action":"activity","id":"a1","before":"2026-12-24T00:00:00+00:00"}""", sent.single())
    }

    @Test fun serverErrorsKeepTheirMessage() = runBlocking {
        val e = assertFailsWith<AgentsException> { api(HttpStatusCode.Conflict) { """{"error":"Sudah ada 10 agen aktif. Cabut salah satu dulu.","code":"too_many"}""" }.extend("a1", 30) }
        assertEquals("Sudah ada 10 agen aktif. Cabut salah satu dulu.", e.message); assertEquals("too_many", e.code)
    }

    @Test fun offlineIsExplained() = runBlocking {
        val e = assertFailsWith<AgentsException> { api { throw IOException("tidak ada jaringan") }.list() }
        assertEquals("offline", e.code)
    }
}
