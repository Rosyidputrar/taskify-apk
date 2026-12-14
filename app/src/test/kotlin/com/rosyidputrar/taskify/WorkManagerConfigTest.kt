package com.rosyidputrar.taskify

import androidx.work.Configuration
import org.junit.Test
import kotlin.test.assertTrue

/**
 * WorkManager diinisialisasi manual di Application (initializer bawaan dimatikan) supaya worker
 * yang dipulihkan tidak berjalan sebelum Koin siap. Kontrak provider harus tetap ada.
 */
class WorkManagerConfigTest {
    @Test fun applicationImplementsConfigurationProvider() {
        assertTrue(
            Configuration.Provider::class.java.isAssignableFrom(TaskifyApplication::class.java),
            "TaskifyApplication harus Configuration.Provider untuk WorkManager manual",
        )
    }
}
