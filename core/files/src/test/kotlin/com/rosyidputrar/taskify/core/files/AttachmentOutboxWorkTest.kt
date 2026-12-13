package com.rosyidputrar.taskify.core.files

import androidx.work.NetworkType
import org.junit.Test
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Outbox lampiran tidak boleh kembali menjadi loop 2 menit: jaring pengamannya jarang (8 jam),
 * hanya berjalan saat ada jaringan, dan punya tag yang bisa dibatalkan saat keluar akun.
 */
class AttachmentOutboxWorkTest {
    @Test fun safetyNetIsRareAndNetworkConstrained() {
        val request = outboxWorkRequest()
        assertEquals(TimeUnit.HOURS.toMillis(8), request.workSpec.intervalDuration)
        assertEquals(TimeUnit.HOURS.toMillis(1), request.workSpec.flexDuration)
        assertEquals(NetworkType.CONNECTED, request.workSpec.constraints.requiredNetworkType)
        assertTrue(AttachmentOutboxWorker.TAG in request.tags)
        assertEquals(AttachmentOutboxWorker::class.java.name, request.workSpec.workerClassName)
    }
}
