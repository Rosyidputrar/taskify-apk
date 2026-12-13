package com.rosyidputrar.taskify.core.files

import java.io.File
import java.util.UUID
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileStoreTest {
    private val root = createTempDirectory("taskify-store").toFile()
    private val cache = createTempDirectory("taskify-cache").toFile()
    private val store = FileStore(File(root, "attachments"), cache)
    private val id = UUID.randomUUID().toString()

    @Test fun validIdsStayInsideStore() {
        val file = store.file(id)
        assertTrue(file.canonicalPath.startsWith(File(root, "attachments").canonicalPath + File.separator))
        assertEquals("$id", file.name)
    }

    @Test fun everyAccessorRejectsPathTraversalIds() {
        listOf("../evil", "../../etc/passwd", "/data/local/tmp/x", "..", "a/b", "not-a-uuid").forEach { evil ->
            assertFailsWith<IllegalArgumentException>("file($evil)") { store.file(evil) }
            assertFailsWith<IllegalArgumentException>("shareCopy($evil)") { store.shareCopy(evil, "x.txt") }
        }
        assertFalse(store.has("../evil"))
    }

    @Test fun shareCopySanitizesFileNameAndStaysInsideShareDir() {
        val source = store.file(id).apply { writeText("isi") }
        assertTrue(source.exists())
        val shared = store.shareCopy(id, "../../etc/passwd")
        val shareRoot = File(cache, "shared").canonicalPath + File.separator
        assertTrue(shared.canonicalPath.startsWith(shareRoot), shared.canonicalPath)
        assertFalse(shared.name.contains(".."))
        assertEquals("isi", shared.readText())
    }

    @Test fun stageThenCommitMovesFileAtomically() {
        val source = File(cache, "source.bin").apply { writeText("lampiran") }
        val staged = store.stage(source)
        assertTrue(staged.exists())
        assertEquals("lampiran", staged.readText())
        val target = store.commitStaged(id, staged)
        assertEquals("lampiran", target.readText())
        assertFalse(staged.exists())
        assertTrue(store.has(id))
    }

    @Test fun stageRejectsMissingOrEmptySource() {
        assertFailsWith<FileTransferException> { store.stage(File(cache, "tidak-ada")) }
        val empty = File(cache, "kosong.bin").apply { writeText("") }
        assertFailsWith<FileTransferException> { store.stage(empty) }
    }

    @Test fun pendingMarkerOnlyReportedWhileFileMissing() {
        store.markPending(id)
        assertEquals(listOf(id), store.pendingWithoutFile())
        store.file(id).writeText("ada")
        assertEquals(emptyList(), store.pendingWithoutFile(), "penanda yang sudah punya file dibersihkan")
    }

    @Test fun clearAllRemovesCachedAudioAndDoodlesOnly() {
        store.file(id).writeText("lampiran")
        val audio = File(cache, "audio-1.m4a").apply { writeText("rekaman") }
        val doodle = File(cache, "doodle-2.png").apply { writeText("coretan") }
        val keep = File(cache, "lain.txt").apply { writeText("bukan editor") }

        store.clearAll()

        assertFalse(store.file(id).exists())
        assertFalse(audio.exists())
        assertFalse(doodle.exists())
        assertTrue(keep.exists())
    }
}
