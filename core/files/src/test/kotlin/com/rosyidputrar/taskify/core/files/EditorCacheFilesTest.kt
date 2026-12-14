package com.rosyidputrar.taskify.core.files

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Pembersih cache editor hanya boleh menyentuh berkas miliknya di dalam `cacheDir`. */
class EditorCacheFilesTest {
    private val root = createTempDirectory("taskify-cache").toFile()
    private val cacheDir = File(root, "cache").apply { mkdirs() }

    @Test fun cleanupRemovesOnlyOwnedPrefixes() {
        val audio = File(cacheDir, "audio-123.m4a").apply { writeText("x") }
        val doodle = File(cacheDir, "doodle-9.svg").apply { writeText("x") }
        val other = File(cacheDir, "photo-9.jpg").apply { writeText("x") }
        val outsideDir = File(root, "audio-outside.m4a").apply { writeText("x") }

        val removed = EditorCacheFiles.cleanup(cacheDir, olderThanMs = 0L)

        assertEquals(2, removed)
        assertFalse(audio.exists())
        assertFalse(doodle.exists())
        assertTrue(other.exists())
        assertTrue(outsideDir.exists())
    }

    @Test fun cleanupRespectsOlderThan() {
        val old = File(cacheDir, "audio-old.m4a").apply { writeText("x") }
        val fresh = File(cacheDir, "audio-fresh.m4a").apply { writeText("x") }
        old.setLastModified(System.currentTimeMillis() - 60_000)
        fresh.setLastModified(System.currentTimeMillis())

        val removed = EditorCacheFiles.cleanup(cacheDir, olderThanMs = 30_000)

        assertEquals(1, removed)
        assertFalse(old.exists())
        assertTrue(fresh.exists())
    }

    @Test fun deleteOwnedRejectsForeignFile() {
        val foreign = File(cacheDir, "note.txt").apply { writeText("x") }
        assertFalse(EditorCacheFiles.deleteOwned(foreign, cacheDir))
        assertTrue(foreign.exists())
    }
}
