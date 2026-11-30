package com.rosyidputrar.taskify.core.files

import com.rosyidputrar.taskify.core.domain.files.TempFiles
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.functions.functions
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** Visibilitas tautan snippet. */
enum class SnippetVisibility { Private, Secret, Public }

/** Keadaan tautan snippet: slug terisi saat Public, token saat Secret. */
data class SnippetLink(val visibility: SnippetVisibility, val slug: String?, val token: String?)

/** Satu revisi tercatat di server. */
data class SnippetRevision(val id: String, val createdAt: String, val title: String, val fileCount: Int)

/** Satu berkas pada halaman publik (tanpa id atau pemilik). */
data class PublicSnippetFile(val name: String, val language: String, val code: String)

/** Isi snippet untuk penerima tautan (tanpa id atau pemilik). */
data class PublicSnippetInfo(
    val title: String,
    val description: String?,
    val createdAt: String,
    val updatedAt: String,
    val visibility: SnippetVisibility,
    val files: List<PublicSnippetFile>,
    val revisionCount: Int,
)

private val json = Json { ignoreUnknownKeys = true }

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

private fun JsonObject.arr(key: String): List<JsonObject> =
    (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

private fun parseLink(o: JsonObject) = SnippetLink(
    visibility = when (o.str("visibility")) {
        "secret" -> SnippetVisibility.Secret
        "public" -> SnippetVisibility.Public
        else -> SnippetVisibility.Private
    },
    slug = o.str("slug"),
    token = o.str("token"),
)

/**
 * Gerbang ke Edge Function `snippets` (tautan snippet Vault ala Gist, /snippet/<kunci>).
 * Tabel `public_snippets` & `snippet_revisions` tidak disinkron; keadaan tautan dan
 * riwayat revisi dibaca dari server. Butuh internet untuk perubahan; halaman publik
 * dibaca tanpa login.
 */
class SnippetsApi(private val supabase: SupabaseClient?, private val supabaseUrl: String) {
    private val plain = HttpClient(OkHttp) {
        install(HttpTimeout) { requestTimeoutMillis = 20_000; connectTimeoutMillis = 15_000 }
        expectSuccess = false
    }

    private suspend fun call(body: JsonObject): JsonObject {
        val client = supabase ?: throw TempFileException("Server belum dikonfigurasi.")
        try {
            val response = client.functions.invoke("snippets") { setBody(TextContent(body.toString(), ContentType.Application.Json)) }
            return json.parseToJsonElement(response.bodyAsText()).jsonObject
        } catch (e: RestException) {
            val detail = runCatching { json.parseToJsonElement(e.response.bodyAsText()).jsonObject }.getOrNull()
            val code = detail?.str("code")
            throw TempFileException(TempFiles.errorMessage(code, detail?.str("error") ?: e.description ?: e.error), code, e)
        } catch (e: TempFileException) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw TempFileException("Butuh koneksi internet.", cause = e)
        }
    }

    /** Cek ketersediaan nama custom; suggestion terisi bila nama sudah dipakai. */
    suspend fun checkSlug(slug: String): SlugCheck {
        val res = call(buildJsonObject { put("action", "checkSlug"); put("slug", slug) })
        return SlugCheck(
            available = (res["available"] as? JsonPrimitive)?.booleanOrNull ?: false,
            suggestion = res.str("suggestion"),
            error = res.str("error"),
        )
    }

    /** Keadaan tautan saat ini. */
    suspend fun getLink(snippetId: String): SnippetLink =
        parseLink(call(buildJsonObject { put("action", "getLink"); put("snippetId", snippetId) }))

    /** Pasang visibilitas. Public butuh slug; Secret mempertahankan token lama kecuali [regenerate]. */
    suspend fun setLink(snippetId: String, visibility: SnippetVisibility, slug: String? = null, regenerate: Boolean = false): SnippetLink =
        parseLink(call(buildJsonObject {
            put("action", "setLink"); put("snippetId", snippetId)
            put("visibility", visibility.name.lowercase())
            slug?.let { put("slug", it) }
            if (regenerate) put("regenerate", true)
        }))

    /** Riwayat revisi, terbaru dulu. */
    suspend fun listRevisions(snippetId: String): List<SnippetRevision> =
        call(buildJsonObject { put("action", "listRevisions"); put("snippetId", snippetId) })
            .arr("revisions")
            .map { r ->
                SnippetRevision(
                    id = r.str("id") ?: "",
                    createdAt = r.str("created_at") ?: "",
                    title = r.str("title") ?: "",
                    fileCount = r.str("file_count")?.toIntOrNull() ?: 0,
                )
            }
            .filter { it.id.isNotEmpty() }

    /** Pulihkan snapshot revisi (isi sekarang tetap tercatat sebagai revisi). */
    suspend fun restoreRevision(snippetId: String, revisionId: String) {
        call(buildJsonObject { put("action", "restoreRevision"); put("snippetId", snippetId); put("revisionId", revisionId) })
    }

    /** Isi snippet untuk halaman publik — TANPA login. null = tautan tidak ada/sudah dicabut. */
    suspend fun publicInfo(key: String): PublicSnippetInfo? {
        if (supabaseUrl.isBlank()) throw TempFileException("Server belum dikonfigurasi.")
        val res = try {
            plain.post("${supabaseUrl.trimEnd('/')}/functions/v1/snippets") {
                setBody(TextContent(buildJsonObject { put("action", "info"); put("key", key) }.toString(), ContentType.Application.Json))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw TempFileException("Tidak bisa menghubungi server.", cause = e)
        }
        if (res.status == HttpStatusCode.NotFound) return null
        if (!res.status.isSuccess()) throw TempFileException("Server menjawab ${res.status.value}")
        val o = json.parseToJsonElement(res.bodyAsText()).jsonObject
        return PublicSnippetInfo(
            title = o.str("title") ?: "Snippet",
            description = o.str("description"),
            createdAt = o.str("created_at") ?: "",
            updatedAt = o.str("updated_at") ?: "",
            visibility = if (o.str("visibility") == "secret") SnippetVisibility.Secret else SnippetVisibility.Public,
            files = o.arr("files").map { f ->
                PublicSnippetFile(f.str("name") ?: "berkas.txt", f.str("language") ?: "plaintext", f.str("code") ?: "")
            },
            revisionCount = o.str("revision_count")?.toIntOrNull() ?: 0,
        )
    }
}
