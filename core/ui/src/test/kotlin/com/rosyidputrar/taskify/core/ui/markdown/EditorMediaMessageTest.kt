package com.rosyidputrar.taskify.core.ui.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** P2: unggahan media yang gagal harus menghasilkan pesan yang terlihat, bukan ditelan. */
class EditorMediaMessageTest {
    @Test fun keepsUploadContextAndRealReason() {
        val text = mediaUploadErrorMessage("mengunggah gambar", IllegalStateException("Server menolak berkas"))
        assertEquals("Gagal mengunggah gambar: Server menolak berkas", text)
    }

    @Test fun fallsBackToExceptionTypeWhenMessageBlank() {
        val text = mediaUploadErrorMessage("menyimpan rekaman", RuntimeException("   "))
        assertTrue(text.startsWith("Gagal menyimpan rekaman: "))
        assertTrue(text.contains("RuntimeException"), text)
    }
}
