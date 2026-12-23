package com.rosyidputrar.taskify.core.files

import com.rosyidputrar.taskify.core.domain.agents.Agent
import com.rosyidputrar.taskify.core.domain.agents.AgentCall
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.functions.functions
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Pesan siap tampil. [code] dari server, mis. `mfa_required`, `too_many`, `conflict`. */
class AgentsException(message: String, val code: String? = null, cause: Throwable? = null) : Exception(message, cause)

/** Token asli hanya ada di sini, sekali: server menyimpan sidiknya saja. */
class NewToken(val agent: Agent, val token: String)

data class AgentActivity(val calls: List<AgentCall>, /** Penanda halaman berikutnya; null = habis. */ val next: String?)

/** Mengelola agen AI. Datanya hanya ada di server (tidak ikut sinkron), jadi semuanya butuh internet. */
interface AgentsGateway {
    suspend fun list(): List<Agent>
    suspend fun create(name: String, scopes: Set<String>, expiresInDays: Int?): NewToken
    suspend fun update(id: String, name: String, scopes: Set<String>): Agent
    suspend fun extend(id: String, expiresInDays: Int?): Agent
    suspend fun rotate(id: String): NewToken
    suspend fun revoke(id: String)
    suspend fun activity(agentId: String? = null, before: String? = null): AgentActivity
    suspend fun undo(callId: String)
}

private val json = Json { ignoreUnknownKeys = true }
private const val INVALID = "Jawaban server tidak dikenali. Coba lagi."

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
private fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
private fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

internal fun JsonObject.toAgent() = Agent(
    id = str("id") ?: throw AgentsException(INVALID), name = str("name").orEmpty(), hint = str("hint").orEmpty(),
    scopes = (this["scopes"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty().toSet(),
    expiresAt = str("expires_at"), lastUsedAt = str("last_used_at"), lastClient = str("last_client"),
)

internal fun JsonObject.toAgentCall() = AgentCall(
    id = str("id") ?: throw AgentsException(INVALID), agentId = str("agent_id").orEmpty(), agentName = str("agent_name").orEmpty(), tool = str("tool").orEmpty(),
    entityType = str("entity_type"), entityId = str("entity_id"), title = str("title"),
    undone = str("undone_at") != null, canUndo = flag("can_undo"), createdAt = str("created_at").orEmpty(),
)

/** Lewat Edge Function `agents`, dengan sesi pengguna (wajib verifikasi dua langkah). */
class AgentsApi(private val supabase: SupabaseClient?) : AgentsGateway {
    private suspend fun call(action: String, fields: JsonObjectBuilder.() -> Unit = {}): JsonObject {
        val client = supabase ?: throw AgentsException("Server belum dikonfigurasi.")
        val body = buildJsonObject { put("action", action); fields() }
        try {
            val response = client.functions.invoke("agents") { setBody(TextContent(body.toString(), ContentType.Application.Json)) }
            return json.parseToJsonElement(response.bodyAsText()).jsonObject
        } catch (e: RestException) {
            val detail = runCatching { json.parseToJsonElement(e.response.bodyAsText()).jsonObject }.getOrNull()
            throw AgentsException(detail?.str("error") ?: "Server tidak bisa dihubungi. Coba lagi.", detail?.str("code"), e)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw AgentsException("Perlu internet untuk mengelola agen.", "offline", e)
        }
    }

    private fun JsonObjectBuilder.scopes(scopes: Set<String>) { putJsonArray("scopes") { scopes.sorted().forEach { add(it) } } }
    /** null harus dikirim sebagai null: artinya "tanpa batas". */
    private fun JsonObjectBuilder.expiry(days: Int?) { put("expiresInDays", days?.let(::JsonPrimitive) ?: JsonNull) }
    private fun JsonObject.agent() = (this["agent"] as? JsonObject)?.toAgent() ?: throw AgentsException(INVALID)
    private fun JsonObject.newToken() = NewToken(agent(), str("token") ?: throw AgentsException(INVALID))

    override suspend fun list() = call("list").objects("agents").map { it.toAgent() }
    override suspend fun create(name: String, scopes: Set<String>, expiresInDays: Int?) =
        call("create") { put("name", name); scopes(scopes); expiry(expiresInDays) }.newToken()
    override suspend fun update(id: String, name: String, scopes: Set<String>) = call("update") { put("id", id); put("name", name); scopes(scopes) }.agent()
    override suspend fun extend(id: String, expiresInDays: Int?) = call("extend") { put("id", id); expiry(expiresInDays) }.agent()
    override suspend fun rotate(id: String) = call("rotate") { put("id", id) }.newToken()
    override suspend fun revoke(id: String) { call("revoke") { put("id", id) } }
    override suspend fun activity(agentId: String?, before: String?) =
        call("activity") { agentId?.let { put("id", it) }; before?.let { put("before", it) } }
            .let { r -> AgentActivity(r.objects("calls").map { it.toAgentCall() }, r.str("next")) }
    override suspend fun undo(callId: String) { call("undo") { put("callId", callId) } }
}
