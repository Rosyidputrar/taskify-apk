package com.rosyidputrar.taskify.core.device

import android.app.Application
import android.app.KeyguardManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Tombol kartu di layar kunci tidak boleh mencatat transaksi: tidak seperti tombol sistem, ia tidak meminta sandi HP. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DraftActionLockTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test fun lockedPhoneIgnoresTheButton() {
        val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))
        keyguard.setIsDeviceLocked(true)
        assertTrue(DraftActionReceiver.locked(app))
        // Berhenti sebelum menyentuh Koin maupun database, yang di sini memang tidak disiapkan.
        DraftActionReceiver().onReceive(app, Intent(DraftActionReceiver.ACTION_SAVE).putExtra(DraftActionReceiver.EXTRA_DRAFT_ID, "d"))
        keyguard.setIsDeviceLocked(false)
        assertFalse(DraftActionReceiver.locked(app))
    }
}
