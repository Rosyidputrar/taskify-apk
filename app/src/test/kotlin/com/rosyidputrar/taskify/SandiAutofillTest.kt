package com.rosyidputrar.taskify

import android.app.Application
import android.app.PendingIntent
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.rosyidputrar.taskify.autofill.AutofillActions
import com.rosyidputrar.taskify.autofill.AutofillContent
import com.rosyidputrar.taskify.autofill.AutofillDatasets
import com.rosyidputrar.taskify.autofill.AutofillMode
import com.rosyidputrar.taskify.autofill.AutofillUiState
import com.rosyidputrar.taskify.autofill.AutofillVault
import com.rosyidputrar.taskify.autofill.PendingSave
import com.rosyidputrar.taskify.autofill.PendingSaves
import com.rosyidputrar.taskify.autofill.SandiAutofillActivity
import com.rosyidputrar.taskify.autofill.VaultPhase
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.sandi.AutofillMatch
import com.rosyidputrar.taskify.core.domain.sandi.AutofillTarget
import com.rosyidputrar.taskify.core.domain.sandi.Dek
import com.rosyidputrar.taskify.core.domain.sandi.ItemPayload
import com.rosyidputrar.taskify.core.domain.sandi.SandiException
import com.rosyidputrar.taskify.core.sandi.SandiItem
import com.rosyidputrar.taskify.core.sandi.SandiPrefs
import com.rosyidputrar.taskify.core.sandi.SandiSession
import com.rosyidputrar.taskify.core.sandi.SecureClipboard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** I-12: Sandi sebagai layanan Isi Otomatis. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class SandiAutofillTest {
    @get:Rule val compose = createComposeRule()
    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun item(id: String, title: String, url: String, user: String = "rosyid@mail.com", fav: Boolean = false) =
        SandiItem(id, ItemPayload(title = title, url = url, username = user, password = "rahasia-$id", favorite = fav), "x", "x")

    private val items = listOf(
        item("1", "Google", "https://accounts.google.com", fav = true),
        item("2", "Gmail kantor", "google.com", user = "rosyid@kantor.id"),
        item("3", "Tokopedia", "https://www.tokopedia.com"),
        item("4", "BCA mobile", "androidapp://com.bca", user = "rosyid88"),
    )
    private val target = AutofillTarget("com.android.chrome", "accounts.google.com")

    private fun state(phase: VaultPhase, mode: AutofillMode = AutofillMode.Fill, pending: PendingSave? = null) = AutofillUiState(
        mode = mode,
        target = pending?.target ?: target,
        phase = phase,
        canUseDevice = true,
        items = items,
        matches = AutofillMatch.rank(items, pending?.target ?: target) { it.payload },
        pending = pending,
    )

    @Test fun lockedScreenshot() {
        compose.setContent { TaskifyTheme(darkTheme = true) { AutofillContent(state(VaultPhase.Locked), object : AutofillActions {}) } }
        compose.onNodeWithText("Isi untuk accounts.google.com").assertExists()
        compose.onNodeWithText("Pakai sidik jari / kunci layar").assertExists()
        compose.onNodeWithText("Buka brankas").assertIsNotEnabled()
        compose.onRoot().captureRoboImage("screenshots/autofill_locked_dark.png")
    }

    @Test fun pickMatchesFirstAndConfirmsMismatch() {
        val picked = mutableStateListOf<String>()
        val actions = object : AutofillActions {
            override fun pick(item: SandiItem) { picked += item.id }
        }
        compose.setContent { TaskifyTheme { AutofillContent(state(VaultPhase.Unlocked), actions) } }
        compose.onNodeWithText("COCOK UNTUK ACCOUNTS.GOOGLE.COM").assertExists()
        compose.onRoot().captureRoboImage("screenshots/autofill_pick_light.png")
        compose.onNodeWithText("Google").performClick()
        assertEquals(listOf("1"), picked.toList())
        // Item untuk situs lain: harus dikonfirmasi dulu (anti-phishing).
        compose.onNodeWithText("Tokopedia").performClick()
        compose.onNodeWithText("Alamat tidak cocok").assertExists()
        assertEquals(listOf("1"), picked.toList())
        compose.onNodeWithText("Tetap isi").performClick()
        assertEquals(listOf("1", "3"), picked.toList())
    }

    @Test fun saveScreenshotShowsUpdateTarget() {
        val pending = PendingSave(AutofillTarget("com.bca"), "rosyid88", "sandi-baru")
        val st = state(VaultPhase.Unlocked, AutofillMode.Save, pending).let { s -> s.copy(saveTarget = s.matches.first()) }
        compose.setContent { TaskifyTheme { AutofillContent(st, object : AutofillActions {}) } }
        compose.onNodeWithText("Sandi untuk “BCA mobile” akan diperbarui.").assertExists()
        compose.onNodeWithText("Perbarui").assertExists()
        compose.onRoot().captureRoboImage("screenshots/autofill_save_light.png")
    }

    @Test fun savePlanUpdatesOnlyMatchingUsername() {
        val bca = AutofillTarget("com.bca")
        assertEquals(AutofillVault.SavePlan.Unchanged, AutofillVault.planSave(items, bca, "rosyid88", "rahasia-4"))
        val update = AutofillVault.planSave(items, bca, "rosyid88", "baru") as AutofillVault.SavePlan.Update
        assertEquals("4", update.id)
        assertEquals("baru", update.payload.password)
        val create = AutofillVault.planSave(items, bca, "akun-lain", "x") as AutofillVault.SavePlan.Create
        assertEquals(ItemPayload(title = "com.bca", url = "androidapp://com.bca", username = "akun-lain", password = "x"), create.payload)
        // Domain lain dengan username sama → item baru, bukan menimpa milik situs lain.
        val other = AutofillVault.planSave(items, AutofillTarget("com.android.chrome", "evil.example"), "rosyid@mail.com", "x")
        assertTrue(other is AutofillVault.SavePlan.Create)
    }

    @Test fun savePlanRejectsSideloadedPackageOverwrite() {
        // Item Google (id 1) username rosyid@mail.com; aplikasi com.google.evil mengetik sandi
        // dengan username sama → harus CREATE baru, bukan UPDATE item Google diam-diam.
        val evil = AutofillVault.planSave(items, AutofillTarget("com.google.evil"), "rosyid@mail.com", "baru")
        assertTrue(evil is AutofillVault.SavePlan.Create, "paket sideload tidak boleh menimpa item Google")
        val evilTokped = AutofillVault.planSave(items, AutofillTarget("com.tokopedia.evil"), "rosyid@mail.com", "baru")
        assertTrue(evilTokped is AutofillVault.SavePlan.Create, "paket sideload tidak boleh menimpa item Tokopedia")
        // Perbarui via kecocokan web yang sah tetap boleh (Exact).
        val update = AutofillVault.planSave(items, AutofillTarget("com.android.chrome", "accounts.google.com"), "rosyid@mail.com", "baru") as AutofillVault.SavePlan.Update
        assertEquals("1", update.id)
        assertEquals("baru", update.payload.password)
    }

    @Test fun pendingSaveToStringRedactsPassword() {
        val s = PendingSave(AutofillTarget("com.bca"), "rosyid88", "sandi-rahasia").toString()
        assertFalse(s.contains("sandi-rahasia"), "toString tidak boleh memuat sandi: $s")
        assertTrue(s.contains("•••"), "toString harus menandai redaksi: $s")
    }

    @Test fun pendingSaveTakeRemovesEntry() {
        val save = PendingSave(AutofillTarget("com.bca"), "rosyid88", "x")
        val token = PendingSaves.put(save)
        assertEquals(save, PendingSaves.take(token))
        assertNull(PendingSaves.take(token), "sudah diambil → tidak bisa diambil dua kali")
        assertNull(PendingSaves.take("token-asing"))
    }

    @Test fun canFillNowRefusesLockedSession() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val prefs = SandiPrefs(app).apply { autoLockMinutes = 5 }
        val session = SandiSession(prefs, SecureClipboard(app, scope), scope)
        assertFalse(SandiAutofillActivity.canFillNow(session), "terkunci → fill() harus menolak")
        session.unlock(Dek(ByteArray(32) { 1 }), "stamp")
        assertTrue(SandiAutofillActivity.canFillNow(session), "terbuka → fill() boleh")
        session.lock()
        assertFalse(SandiAutofillActivity.canFillNow(session), "dikunci setelah dibuka → fill() harus menolak (TOCTOU)")
        // Kunci otomatis saat aplikasi ke latar (autoLock 0 = segera).
        val prefs0 = SandiPrefs(app).apply { autoLockMinutes = 0 }
        val session0 = SandiSession(prefs0, SecureClipboard(app, scope), scope)
        session0.unlock(Dek(ByteArray(32) { 2 }), "stamp")
        assertTrue(SandiAutofillActivity.canFillNow(session0))
        session0.onStop(ProcessLifecycleOwner.get())
        assertFalse(SandiAutofillActivity.canFillNow(session0), "lewat batas kunci otomatis → fill() harus menolak")
    }

    @Test fun writesAreRefusedOnlyWhenTheKeyChanged() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val session = SandiSession(SandiPrefs(app), SecureClipboard(app, scope), scope)
        session.unlock(Dek(ByteArray(32) { 1 }), "kunci-a")
        val used = session.require()
        session.requireCurrent(used)
        // Terkunci otomatis di tengah menyimpan: kuncinya masih sama, ketikan pengguna tidak boleh hilang.
        session.lock()
        session.requireCurrent(used)
        // Diganti di perangkat lain.
        session.onKeyChanged("kunci-b")
        assertFailsWith<SandiException> { session.requireCurrent(used) }
        session.unlock(Dek(ByteArray(32) { 2 }), "kunci-b")
        assertFailsWith<SandiException> { session.requireCurrent(used) }
        session.requireCurrent(session.require())
    }

    @Test fun saveSenderIsImmutableFillSenderIsMutable() {
        val save = AutofillDatasets.flagsFor(mutable = false)
        assertTrue(save and PendingIntent.FLAG_IMMUTABLE != 0, "save harus IMMUTABLE")
        assertTrue(save and PendingIntent.FLAG_MUTABLE == 0, "save tidak boleh MUTABLE")
        val fill = AutofillDatasets.flagsFor(mutable = true)
        assertTrue(fill and PendingIntent.FLAG_MUTABLE != 0, "fill harus MUTABLE (sistem menambah AssistStructure)")
    }

    @Test fun vaultPastAutoLockIsNotUsedForAutofill() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val prefs = SandiPrefs(app).apply { autoLockMinutes = 5 }
        val session = SandiSession(prefs, SecureClipboard(app, scope), scope)
        session.unlock(Dek(ByteArray(32) { 1 }), "stamp")
        session.onStop(ProcessLifecycleOwner.get()) // Taskify ke latar
        val now = System.currentTimeMillis()
        assertNotNull(session.openForAutofill(now + 60_000))
        assertNull(session.openForAutofill(now + 6 * 60_000))
        assertNull(session.vault.value, "lewat batas → brankas dikunci, bukan dipakai")
    }
}
