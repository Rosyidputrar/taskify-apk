package com.rosyidputrar.taskify.core.backup

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.domain.backup.BackupFile
import com.rosyidputrar.taskify.core.domain.backup.BackupKey
import com.rosyidputrar.taskify.core.store.cross.ExportRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Drive tiruan di memori; cukup untuk urutan panggilan yang dipakai [DriveClient]. */
private class FakeDrive {
    class Stored(val id: String, val name: String, val created: Long, val bytes: ByteArray, val owner: String, var trashed: Boolean = false)

    val files = mutableListOf<Stored>()
    var folders = 0
    var clock = 1_000_000L
    var validToken = "t1"
    var fail: (MockRequestHandleScope.(path: String, method: HttpMethod) -> HttpResponseData?)? = null
    var corruptUpload = false
    private var pending: Pair<String, String>? = null

    fun live(owner: String) = files.filter { !it.trashed && it.owner == BackupEngine.ownerTag(owner) }

    private fun json(f: Stored) =
        """{"id":"${f.id}","name":"${f.name}","createdTime":"${Instant.ofEpochMilli(f.created)}","size":"${f.bytes.size}","md5Checksum":"${BackupEngine.md5(f.bytes)}","appProperties":{"taskifyKind":"backup","taskifyOwner":"${f.owner}"}}"""

    val client = DriveClient(HttpClient(MockEngine { req ->
        val path = req.url.encodedPath
        fun ok(body: String) = respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        fail?.invoke(this, path, req.method)?.let { return@MockEngine it }
        if (req.headers[HttpHeaders.Authorization] != "Bearer $validToken") return@MockEngine respond("{}", HttpStatusCode.Unauthorized)
        when {
            path.endsWith("/about") -> ok("""{"user":{"emailAddress":"aku@gmail.com"}}""")
            path.endsWith("/session") -> {
                val (name, owner) = pending!!
                val bytes = req.body.toByteArray().let { if (corruptUpload) it.copyOf(it.size - 1) else it }
                clock += 1000
                Stored("f${files.size}", name, clock, bytes, owner).also { files += it }.let { ok(json(it)) }
            }
            path.startsWith("/upload/") -> {
                val meta = Json.parseToJsonElement(req.body.toByteArray().decodeToString()).jsonObject
                assertEquals("folder", meta["parents"].toString().trim('[', ']', '"'))
                pending = meta["name"]!!.jsonPrimitive.content to meta["appProperties"]!!.jsonObject["taskifyOwner"]!!.jsonPrimitive.content
                respond("", HttpStatusCode.OK, headersOf(HttpHeaders.Location, "https://www.googleapis.com/upload/drive/v3/session"))
            }
            path.endsWith("/files") && req.method == HttpMethod.Post -> { folders++; ok("""{"id":"folder"}""") }
            path.endsWith("/files") && req.url.parameters["q"]!!.contains("'folder'") -> ok(if (folders > 0) """{"files":[{"id":"folder"}]}""" else """{"files":[]}""")
            path.endsWith("/files") -> ok("""{"files":[${files.filter { !it.trashed }.joinToString { json(it) }}]}""")
            req.method == HttpMethod.Patch -> { files.first { path.endsWith("/" + it.id) }.trashed = true; ok("{}") }
            else -> files.firstOrNull { path.endsWith("/" + it.id) }?.let { respond(it.bytes) } ?: respond("{}", HttpStatusCode.NotFound)
        }
    }))
}

private class FakeAuth(private val drive: FakeDrive) : DriveAuth {
    var token = drive.validToken
    var consent = false
    val invalidated = mutableListOf<String>()
    var revoked: String? = null
    var refreshed: String? = "t2"
    override suspend fun request(account: String?): DriveAccess =
        if (consent) DriveAccess.NeedsConsent(PendingIntent.getActivity(ApplicationProvider.getApplicationContext(), 0, Intent(), PendingIntent.FLAG_IMMUTABLE))
        else DriveAccess.Granted(token)
    override fun fromConsent(data: Intent?) = token
    override suspend fun invalidate(token: String) { invalidated += token; refreshed?.let { this.token = it } }
    override suspend fun revoke(account: String) { revoked = account }
}

internal class PlainBox : KeyBox {
    var broken = false
    override fun seal(plain: ByteArray): String = Base64.getEncoder().encodeToString(plain)
    override fun open(sealed: String): ByteArray? = if (broken) null else Base64.getDecoder().decode(sealed)
    override fun destroy() {}
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BackupEngineTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val drive = FakeDrive()
    private val auth = FakeAuth(drive)
    private val box = PlainBox()
    private val store = BackupStore(context, box).also { it.clear() }
    private val source = object : BackupSource {
        override var owner: String? = "user-1"
        var synced = true
        var data = "isi 1"
        var rows = 5
        override suspend fun ready() = synced
        override suspend fun write(out: OutputStream, owner: String): ExportRepository.Result {
            out.write(data.toByteArray())
            return ExportRepository.Result(rows, data)
        }
    }
    private val engine = BackupEngine(store, auth, drive.client, source, now = { drive.clock })
    private val key = BackupKey.create("sandi backup", 100_000)

    private fun ready() = runBlocking { assertNull(engine.connect()); store.setKey(key) }
    private fun problem() = runBlocking { assertFailsWith<BackupException> { engine.backup() }.problem }

    @Test fun uploadsEncryptedFileThatOpensWithPassword() = runBlocking {
        ready()
        assertEquals("aku@gmail.com", store.state.value.account)
        assertEquals(BackupOutcome.Uploaded, engine.backup())
        val file = engine.list().single()
        assertTrue(file.name.endsWith(".tskbak"))
        assertTrue(engine.isMine(file))
        val bytes = engine.download(file)
        assertFalse(bytes.decodeToString().contains("isi 1"))
        assertEquals("isi 1", BackupFile.decrypt(bytes, "sandi backup").decodeToString())
        assertEquals("isi 1", BackupFile.decrypt(bytes, engine.storedKeyFor(bytes)!!).decodeToString())
        assertEquals(file.size, store.state.value.lastSizeBytes)
        assertNull(store.state.value.problem)
    }

    @Test fun unchangedDataIsNotUploadedAgainUnlessTheCopyIsGoneOrPasswordChanged() = runBlocking {
        ready()
        engine.backup()
        assertEquals(BackupOutcome.Unchanged, engine.backup())
        drive.files.single().trashed = true // pengguna menghapusnya di Drive
        assertEquals(BackupOutcome.Uploaded, engine.backup())
        store.setKey(BackupKey.create("sandi lain", 100_000))
        assertEquals(BackupOutcome.Uploaded, engine.backup())
    }

    @Test fun keepsSevenNewestAndNeverTouchesAnotherAccountsBackups() = runBlocking {
        source.owner = "user-2"
        ready()
        source.data = "milik akun lain"
        engine.backup()
        source.owner = "user-1"
        ready()
        repeat(10) { source.data = "versi $it"; engine.backup() }
        assertEquals((3..9).map { "versi $it" }, drive.live("user-1").map { BackupFile.decrypt(it.bytes, key).decodeToString() })
        assertEquals(1, drive.live("user-2").size)
        assertEquals(1, drive.folders)
    }

    @Test fun incompleteLocalDataNeverReplacesBackups() {
        ready()
        source.synced = false
        assertEquals(BackupProblem.NotSynced, problem())
        source.synced = true
        source.rows = 0
        assertEquals(BackupProblem.NotSynced, problem())
        assertTrue(drive.files.isEmpty())
        assertEquals(BackupProblem.NotSynced, store.state.value.problem)
    }

    @Test fun damagedUploadIsDiscardedAndOldCopiesKept() = runBlocking {
        ready()
        repeat(7) { source.data = "v$it"; engine.backup() }
        drive.corruptUpload = true
        source.data = "v7"
        assertEquals(BackupProblem.Damaged, problem())
        assertEquals(7, drive.live("user-1").size)
        assertTrue(drive.files.last().trashed)
    }

    @Test fun expiredTokenIsRenewedOnce() = runBlocking {
        ready()
        drive.validToken = "t2"
        assertEquals(BackupOutcome.Uploaded, engine.backup())
        assertEquals(listOf("t1"), auth.invalidated)
        drive.validToken = "t3" // yang baru pun ditolak → izin dicabut
        source.data = "x"
        assertEquals(BackupProblem.Permission, problem())
    }

    @Test fun revokedConsentAsksToReconnect() {
        ready()
        auth.consent = true
        assertEquals(BackupProblem.Permission, problem())
    }

    @Test fun serverAnswersBecomeActionableProblems() {
        ready()
        fun answer(status: HttpStatusCode, body: String) { drive.fail = { _, _ -> respond(body, status) } }
        answer(HttpStatusCode.Forbidden, """{"error":{"errors":[{"reason":"storageQuotaExceeded"}]}}""")
        assertEquals(BackupProblem.DriveFull, problem())
        answer(HttpStatusCode.Forbidden, """{"error":{"details":[{"reason":"SERVICE_DISABLED"}]}}""")
        assertEquals(BackupProblem.NotConfigured, problem())
        answer(HttpStatusCode.ServiceUnavailable, "")
        assertEquals(BackupProblem.Server, problem())
        drive.fail = { _, _ -> throw IOException("putus") }
        assertEquals(BackupProblem.Network, problem())
    }

    @Test fun unreadableStoredPasswordIsReported() {
        ready()
        box.broken = true
        assertEquals(BackupProblem.PasswordLost, problem())
    }

    @Test fun signingOutMidBackupLeavesNoStatusBehind() = runBlocking {
        ready()
        drive.fail = { path, _ -> if (path.endsWith("/session")) { source.owner = null; store.clear() }; null }
        assertFailsWith<kotlinx.coroutines.CancellationException> { engine.backup() }
        assertEquals(BackupState(), store.state.value)
    }

    /** Sesi dicabut (tanpa tombol Keluar) lalu akun lain masuk di HP yang sama. */
    @Test fun anotherTaskifyAccountNeverUploadsToThePreviousOwnersDrive() = runBlocking {
        ready()
        engine.backup()
        source.owner = "user-2"
        source.data = "rahasia user 2"
        assertEquals(BackupProblem.Permission, problem())
        assertEquals(1, drive.files.size)
        assertEquals(BackupState(), store.state.value)
        assertNull(store.key())
    }

    @Test fun disconnectForgetsKeyAndRevokesButKeepsFiles() = runBlocking {
        ready()
        engine.backup()
        engine.disconnect()
        assertEquals("aku@gmail.com", auth.revoked)
        assertNull(store.key())
        assertEquals(1, drive.live("user-1").size)
    }
}
