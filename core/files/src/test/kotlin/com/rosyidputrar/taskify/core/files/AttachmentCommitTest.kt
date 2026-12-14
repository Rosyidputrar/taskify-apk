package com.rosyidputrar.taskify.core.files

import com.rosyidputrar.taskify.core.domain.files.Attachment
import com.rosyidputrar.taskify.core.domain.files.AttachmentStatus
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Urutan commit harus copy-first: gagal salin = tidak ada baris `pending` yatim. */
class AttachmentCommitTest {
    private val dir = createTempDirectory("taskify-commit").toFile()
    private val att = Attachment(
        id = "22222222-2222-2222-2222-222222222222",
        entityType = "note",
        entityId = "33333333-3333-3333-3333-333333333333",
        storageKey = "u/a/f.txt",
        fileName = "f.txt",
        mimeType = "text/plain",
        sizeBytes = 3,
        sha256 = "x",
        versionLabel = null,
        note = null,
        status = AttachmentStatus.Pending,
        uploadedAt = null,
        createdAt = "2026-01-01T00:00:00Z",
    )

    @Test fun stageFailureNeverCreatesRowOrEnqueues() = runBlocking {
        var created = 0
        var enqueued = 0
        assertFailsWith<IOException> {
            commitCopyWithStage(
                stage = { throw IOException("disk penuh") },
                discard = {},
                createRow = { created++; att },
                commitFile = { _, _ -> error("tidak boleh dipanggil") },
                markFailed = {},
                enqueue = { enqueued++ },
            )
        }
        assertEquals(0, created, "baris tidak boleh dibuat bila salinan gagal")
        assertEquals(0, enqueued)
    }

    @Test fun finalizeFailureMarksRowFailedWithoutEnqueue() = runBlocking {
        val staged = File(dir, "stage.part").apply { writeText("isi") }
        var discarded = false
        var failed: String? = null
        var enqueued = 0
        val thrown = assertFailsWith<FileTransferException> {
            commitCopyWithStage(
                stage = { staged },
                discard = { discarded = true; it.delete() },
                createRow = { att },
                commitFile = { _, _ -> throw IOException("rename gagal") },
                markFailed = { failed = it },
                enqueue = { enqueued++ },
            )
        }
        assertTrue(thrown.message!!.contains("Gagal menyimpan salinan lampiran"))
        assertEquals(att.id, failed)
        assertTrue(discarded)
        assertEquals(0, enqueued)
    }

    @Test fun successCommitsThenEnqueues() = runBlocking {
        val staged = File(dir, "stage2.part").apply { writeText("isi") }
        var committed: Pair<File, String>? = null
        var enqueued: String? = null
        val result = commitCopyWithStage(
            stage = { staged },
            discard = { it.delete() },
            createRow = { att },
            commitFile = { file, id -> committed = file to id },
            markFailed = { error("tidak boleh gagal") },
            enqueue = { enqueued = it },
        )
        assertEquals(att, result)
        assertEquals(staged to att.id, committed)
        assertEquals(att.id, enqueued)
    }
}
