package com.rosyidputrar.taskify.core.device

import android.app.Application
import android.app.KeyguardManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertFails

/** Tombol kartu di layar kunci tidak boleh mencatat transaksi: tidak seperti tombol sistem, ia tidak meminta sandi HP. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DraftActionLockTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private fun tap() = DraftActionReceiver().onReceive(app, Intent(DraftActionReceiver.ACTION_SAVE).putExtra(DraftActionReceiver.EXTRA_DRAFT_ID, "d"))

    @Test fun lockedPhoneIgnoresTheButton() {
        stopKoin()
        val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))
        keyguard.setIsDeviceLocked(true)
        tap()
        // Pembanding: saat terbuka ia lanjut bekerja, dan di sini gagal karena layanannya tidak disiapkan.
        keyguard.setIsDeviceLocked(false)
        assertFails { tap() }
    }
}
