package com.rosyidputrar.taskify.core.backup

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.time.Instant

/** Satu berkas backup di Drive. [owner] = sidik id akun Taskify pembuatnya. */
data class DriveBackup(val id: String, val name: String, val createdMs: Long, val size: Long, val md5: String?, val owner: String?)

/** Token ditolak (401): kedaluwarsa atau izinnya dicabut. */
internal class DriveUnauthorized : Exception()

/** Klien Drive REST v3 seperlunya: folder, daftar, unggah (resumable), unduh, buang ke Sampah Drive. */
class DriveClient(private val http: HttpClient = defaultHttp()) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Email akun Drive, untuk ditampilkan dan untuk meminta token akun yang sama lagi. */
    suspend fun email(token: String): String =
        call(token, HttpMethod.Get, "$API/about") { parameter("fields", "user(emailAddress)") }.obj()
            .let { it["user"] as? JsonObject }?.string("emailAddress") ?: throw BackupException(BackupProblem.Unknown)

    /** Semua backup Taskify, terbaru dulu. */
    suspend fun list(token: String): List<DriveBackup> {
        val out = mutableListOf<DriveBackup>()
        var page: String? = null
        do {
            val body = call(token, HttpMethod.Get, "$API/files") {
                parameter("q", "appProperties has { key='$KIND' and value='$BACKUP' } and trashed = false")
                parameter("fields", "nextPageToken,files($FILE_FIELDS)")
                parameter("orderBy", "createdTime desc")
                parameter("pageSize", 100)
                page?.let { parameter("pageToken", it) }
            }.obj()
            (body["files"] as? JsonArray)?.mapNotNullTo(out) { (it as? JsonObject)?.toBackup() }
            page = body.string("nextPageToken")
        } while (page != null)
        return out.sortedByDescending { it.createdMs }
    }

    suspend fun upload(token: String, name: String, owner: String, bytes: ByteArray): DriveBackup {
        val folder = folder(token)
        val session = call(token, HttpMethod.Post, "$UPLOAD/files") {
            parameter("uploadType", "resumable")
            parameter("fields", FILE_FIELDS)
            header("X-Upload-Content-Type", MIME)
            header("X-Upload-Content-Length", bytes.size.toString())
            jsonBody {
                put("name", name)
                put("mimeType", MIME)
                put("parents", buildJsonArray { add(folder) })
                put("appProperties", buildJsonObject { put(KIND, BACKUP); put(OWNER, owner) })
            }
        }.headers[HttpHeaders.Location] ?: throw BackupException(BackupProblem.Server)
        return call(token, HttpMethod.Put, session) { setBody(ByteArrayContent(bytes, ContentType.Application.OctetStream)) }
            .obj().toBackup() ?: throw BackupException(BackupProblem.Server)
    }

    suspend fun download(token: String, id: String): ByteArray =
        call(token, HttpMethod.Get, "$API/files/$id") { parameter("alt", "media") }.guarded { bodyAsBytes() }

    /** Ke Sampah Drive (bukan hapus permanen): masih bisa diselamatkan 30 hari. */
    suspend fun trash(token: String, id: String) {
        call(token, HttpMethod.Patch, "$API/files/$id") { jsonBody { put("trashed", true) } }
    }

    private suspend fun folder(token: String): String {
        val found = call(token, HttpMethod.Get, "$API/files") {
            parameter("q", "appProperties has { key='$KIND' and value='$FOLDER' } and trashed = false")
            parameter("fields", "files(id)")
            parameter("orderBy", "createdTime")
            parameter("pageSize", 1)
        }.obj()["files"] as? JsonArray
        (found?.firstOrNull() as? JsonObject)?.string("id")?.let { return it }
        return call(token, HttpMethod.Post, "$API/files") {
            parameter("fields", "id")
            jsonBody {
                put("name", "Taskify Backup")
                put("mimeType", "application/vnd.google-apps.folder")
                put("appProperties", buildJsonObject { put(KIND, FOLDER) })
            }
        }.obj().string("id") ?: throw BackupException(BackupProblem.Server)
    }

    // ------------------------------------------------------------------

    private fun HttpRequestBuilder.jsonBody(build: JsonObjectBuilder.() -> Unit) =
        setBody(TextContent(buildJsonObject(build).toString(), ContentType.Application.Json))

    private suspend fun call(token: String, verb: HttpMethod, url: String, configure: HttpRequestBuilder.() -> Unit): HttpResponse {
        // Jangan menamai lambdanya `build`: di dalam blok ini nama itu memanggil HttpRequestBuilder.build().
        val response = network { http.request(url) { method = verb; bearerAuth(token); configure() } }
        if (response.status.isSuccess()) return response
        throw error(response.status.value, runCatching { response.bodyAsText() }.getOrDefault(""))
    }

    private fun error(status: Int, body: String): Exception {
        // Alasan ada di error.errors[].reason (lama) atau error.details[].reason (baru).
        fun says(vararg reasons: String) = reasons.any { body.contains("\"$it\"") }
        val problem = when {
            status == 401 -> return DriveUnauthorized()
            status == 403 && says("storageQuotaExceeded") -> BackupProblem.DriveFull
            status == 403 && says("accessNotConfigured", "SERVICE_DISABLED") -> BackupProblem.NotConfigured
            status == 403 && says("insufficientPermissions", "ACCESS_TOKEN_SCOPE_INSUFFICIENT") -> BackupProblem.Permission
            status == 403 || status == 429 || status >= 500 -> BackupProblem.Server
            status == 404 -> BackupProblem.FileMissing
            else -> BackupProblem.Unknown
        }
        return BackupException(problem, cause = IOException("Drive HTTP $status"))
    }

    private suspend fun <T> network(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw BackupException(BackupProblem.Network, cause = e)
    }

    private suspend fun <T> HttpResponse.guarded(read: suspend HttpResponse.() -> T): T = network { read() }

    private suspend fun HttpResponse.obj(): JsonObject = guarded {
        runCatching { json.parseToJsonElement(bodyAsText()) as JsonObject }.getOrElse {
            if (it is CancellationException || it is IOException) throw it
            throw BackupException(BackupProblem.Server, cause = it)
        }
    }

    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.toBackup(): DriveBackup? = DriveBackup(
        id = string("id") ?: return null,
        name = string("name").orEmpty(),
        createdMs = string("createdTime")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0,
        size = string("size")?.toLongOrNull() ?: 0,
        md5 = string("md5Checksum"),
        owner = (this["appProperties"] as? JsonObject)?.string(OWNER),
    )

    companion object {
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        private const val MIME = "application/octet-stream"
        private const val FILE_FIELDS = "id,name,createdTime,size,md5Checksum,appProperties"
        private const val KIND = "taskifyKind"
        private const val BACKUP = "backup"
        private const val FOLDER = "folder"
        private const val OWNER = "taskifyOwner"

        fun defaultHttp() = HttpClient(OkHttp) {
            install(HttpTimeout) {
                connectTimeoutMillis = 30_000
                socketTimeoutMillis = 120_000
                requestTimeoutMillis = 10 * 60_000
            }
            expectSuccess = false
        }
    }
}
