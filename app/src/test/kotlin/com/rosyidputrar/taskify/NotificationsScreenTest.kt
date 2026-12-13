package com.rosyidputrar.taskify

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.device.NotifSettings
import com.rosyidputrar.taskify.core.domain.device.MoneyNotif
import com.rosyidputrar.taskify.core.domain.device.NotifCategory
import com.rosyidputrar.taskify.core.domain.device.ParcelNotif
import com.rosyidputrar.taskify.core.domain.device.ParcelStage
import com.rosyidputrar.taskify.core.domain.finance.TxKind
import com.rosyidputrar.taskify.core.domain.finance.Wallet
import com.rosyidputrar.taskify.core.domain.finance.WalletType
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.device.AppCount
import com.rosyidputrar.taskify.core.store.device.DraftState
import com.rosyidputrar.taskify.core.store.device.NotifEntry
import com.rosyidputrar.taskify.core.store.device.Parcel
import com.rosyidputrar.taskify.feature.notifications.DraftEdit
import com.rosyidputrar.taskify.feature.notifications.NotifAccess
import com.rosyidputrar.taskify.feature.notifications.NotifFilter
import com.rosyidputrar.taskify.feature.notifications.NotifView
import com.rosyidputrar.taskify.feature.notifications.NotificationsActions
import com.rosyidputrar.taskify.feature.notifications.NotificationsContent
import com.rosyidputrar.taskify.feature.notifications.NotificationsUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Modul Notifikasi: izin, lini waktu, saringan, grup percakapan, draf transaksi, paket. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class NotificationsScreenTest {
    @get:Rule val compose = createComposeRule()
    private val padding = PaddingValues(top = 24.dp, bottom = 24.dp)
    private val day = "2026-11-16"

    private fun at(
        h: Int,
        m: Int,
    ) = Dates.localDateTimeToMillis(day, "%02d:%02d".format(h, m))

    private fun e(
        id: String,
        pkg: String,
        app: String,
        title: String?,
        text: String?,
        h: Int,
        m: Int,
        cat: NotifCategory = NotifCategory.Other,
        conv: String? = null,
        money: MoneyNotif? = null,
        parcel: ParcelNotif? = null,
    ) = NotifEntry(
        id,
        pkg,
        app,
        "k$id",
        conv,
        title,
        text,
        cat,
        at(h, m),
        day,
        money = money,
        draft =
            money?.let {
                DraftState.Pending
            },
        parcel = parcel,
    )

    private val entries =
        listOf(
            e(
                "1",
                "com.whatsapp",
                "WhatsApp",
                "Budi",
                "Tolong kirim file revisinya besok pagi ya",
                14,
                32,
                NotifCategory.Chat,
                conv = "Tim Kantor",
            ),
            e("2", "com.whatsapp", "WhatsApp", "Sari", "Siap, aku cek dulu", 14, 20, NotifCategory.Chat, conv = "Tim Kantor"),
            e("3", "com.whatsapp", "WhatsApp", "Andi", "Oke 👍", 14, 5, NotifCategory.Chat, conv = "Tim Kantor"),
            e(
                "4",
                "com.bca",
                "BCA",
                "Transaksi Berhasil",
                "Pembayaran QRIS Rp35.000 ke KOPI KENANGAN berhasil",
                12,
                15,
                NotifCategory.Money,
                money = MoneyNotif(35_000, TxKind.Expense, "Kopi Kenangan", "BCA"),
            ),
            e(
                "5",
                "com.shopee.id",
                "Shopee",
                "Pesanan dikirim",
                "Pesanan #SPXID0123456789 telah dikirim",
                9,
                40,
                NotifCategory.Shopping,
                parcel = ParcelNotif(ParcelStage.Shipped, "SPXID0123456789"),
            ),
            e("6", "com.google.android.gm", "Gmail", "Undangan rapat", "Rapat sprint Kamis jam 10", 8, 2, NotifCategory.Email),
        )

    private val wallets = listOf(Wallet("w1", "BCA", WalletType.Bank, 0, null, null, 0.0, false, balance = 1_250_000))

    private fun state(access: Boolean = true) =
        NotificationsUiState(
            today = day,
            day = day,
            access = NotifAccess(granted = access, connected = true, restrictedHint = true),
            settings = NotifSettings(),
            entries = entries,
            total = 143,
            previousTotal = 128,
            appCounts =
                listOf(
                    AppCount("com.whatsapp", "WhatsApp", 58),
                    AppCount("com.instagram.android", "Instagram", 21),
                    AppCount("com.shopee.id", "Shopee", 9),
                ),
            drafts = entries.filter { it.money != null },
            wallets = wallets,
            parcels = listOf(Parcel("SPXID0123456789", "com.shopee.id", "Shopee", ParcelStage.Shipped, at(9, 40), "Pesanan dikirim")),
            loaded = true,
        )

    private val verticalList = SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)

    private fun show(
        dark: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        compose.setContent { TaskifyTheme(darkTheme = dark) { Surface(color = MaterialTheme.colorScheme.background) { content() } } }
    }

    @Test fun onboardingExplainsPrivacyAndSteps() {
        show { NotificationsContent(state(access = false), NotificationsActions.None, padding) }
        compose.onNodeWithText("Izinkan setelan terbatas").assertExists()
        compose.onNodeWithText("Buka Akses notifikasi").assertExists()
        compose.onNodeWithText("Lengkap").assertExists()
        compose.onRoot().captureRoboImage("screenshots/notifications_onboarding_light.png")
    }

    @Test fun timelineScreenshotAndSummary() {
        show(dark = true) { NotificationsContent(state(), NotificationsActions.None, padding) }
        compose.onNodeWithText("1 transaksi menunggu konfirmasi").assertExists()
        compose.onNodeWithText("↑ 12% dari kemarin").assertExists()
        compose.onRoot().captureRoboImage("screenshots/notifications_timeline_dark.png")
        compose.onNode(verticalList).performScrollToNode(hasText("Tim Kantor · 3 pesan"))
        compose.onNodeWithText("Tim Kantor · 3 pesan").assertExists()
    }

    @Test fun filtersGroupsAndSwipeActions() {
        var s by mutableStateOf(state())
        val calls = mutableListOf<String>()
        val actions =
            object : NotificationsActions {
                override fun setFilter(filter: NotifFilter) {
                    s = s.copy(filter = filter)
                }

                override fun makeTask(entry: NotifEntry) {
                    calls += "task:${entry.id}"
                }

                override fun hide(entry: NotifEntry) {
                    calls += "hide:${entry.id}"
                }
            }
        show { NotificationsContent(s, actions, padding) }
        val list = compose.onNode(verticalList)
        // Grup percakapan bisa dibuka; tiap pesan punya aksi aksesibilitas pengganti geser.
        list.performScrollToNode(hasText("Tim Kantor · 3 pesan"))
        compose.onNodeWithText("Tim Kantor · 3 pesan").performClick()
        val hasTaskAction =
            SemanticsMatcher("aksi Jadikan tugas") { n ->
                n.config.getOrNull(SemanticsActions.CustomActions)?.any { it.label == "Jadikan tugas" } == true
            }
        val row = compose.onNode(hasText("Tolong kirim file revisinya besok pagi ya") and hasTaskAction)
        row
            .fetchSemanticsNode()
            .config[SemanticsActions.CustomActions]
            .first { it.label == "Jadikan tugas" }
            .action()
        assertEquals(listOf("task:1"), calls)
        // Saringan "Perlu ditindak": chat "besok pagi", undangan "rapat … jam 10" (Tugas?), dan draf transaksi.
        list.performScrollToNode(hasText("Perlu ditindak"))
        compose.onNodeWithText("Perlu ditindak").performClick()
        assertEquals(NotifFilter.Actionable, s.filter)
        assertEquals(setOf("1", "4", "6"), s.visible.map { it.id }.toSet())
    }

    @Test fun draftsSheetSavesWithChosenWallet() {
        var saved: DraftEdit? = null
        val actions =
            object : NotificationsActions {
                override fun saveDraft(
                    entry: NotifEntry,
                    edit: DraftEdit,
                ) {
                    saved = edit
                }
            }
        show { NotificationsContent(state(), actions, padding, openDrafts = true) }
        compose.onNodeWithText("Tinjau sebelum dicatat").assertExists()
        compose.onNodeWithText("Simpan").assertExists()
        compose.onNodeWithText("BCA", useUnmergedTree = true).assertExists()
        compose.onRoot().captureRoboImage("screenshots/notifications_drafts_light.png")
        // Dompet BCA adalah satu-satunya dompet bank aktif → terpilih, Simpan langsung aktif.
        compose.onNodeWithText("Simpan").assertIsEnabled()
        compose.onNodeWithText("Simpan").performClick()
        assertEquals(DraftEdit(35_000, TxKind.Expense, "Kopi Kenangan", "w1", null), saved)
    }

    @Test fun draftWalletIsSuggestedButNeverAutoSaved() {
        val gopay = Wallet("w2", "GoPay", WalletType.EWallet, 0, null, null, 1.0, false)
        val tunai = Wallet("w3", "Tunai", WalletType.Cash, 0, null, null, 2.0, false)
        val bca = state().drafts.single()
        // Nama dompet cocok dengan sumber notifikasi ("BCA") → terpilih di kartu.
        assertEquals("w1", state().copy(wallets = wallets + gopay + tunai).suggestWallet(bca))
        // Tunai tidak pernah disarankan untuk transaksi notifikasi.
        assertEquals(null, state().copy(wallets = listOf(tunai)).suggestWallet(bca))
        // Satu-satunya dompet bank/e-wallet → terpilih walau namanya tidak cocok.
        assertEquals("w2", state().copy(wallets = listOf(gopay, tunai)).suggestWallet(bca))
        // "Simpan semua" tetap hanya untuk dompet yang SUDAH diingat — tebakan tidak ikut.
        assertTrue(state().copy(wallets = wallets + gopay).readyDrafts.isEmpty())
        // Pemetaan lama ke Tunai tidak membuat draf siap simpan.
        assertTrue(
            state().copy(wallets = listOf(tunai), settings = NotifSettings(wallets = mapOf("com.bca" to "w3"))).readyDrafts.isEmpty(),
        )
    }

    @Test fun draftWithoutWalletExplainsWhySaveIsDisabled() {
        val gopay = Wallet("w2", "GoPay", WalletType.EWallet, 0, null, null, 1.0, false)
        val tunai = Wallet("w3", "Tunai", WalletType.Cash, 0, null, null, 2.0, false)
        show { NotificationsContent(state().copy(wallets = listOf(gopay, tunai)), NotificationsActions.None, padding, openDrafts = true) }
        compose.onNodeWithText("Tunai", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("GoPay", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Simpan").assertIsEnabled()
    }

    @Test fun draftWithOnlyCashWalletCannotSave() {
        val tunai = Wallet("w3", "Tunai", WalletType.Cash, 0, null, null, 2.0, false)
        show { NotificationsContent(state().copy(wallets = listOf(tunai)), NotificationsActions.None, padding, openDrafts = true) }
        compose.onNodeWithText("Belum ada dompet bank/e-wallet aktif. Transaksi notifikasi tidak bisa ke Tunai.").assertExists()
        compose.onNodeWithText("Simpan").assertIsNotEnabled()
    }

    @Test fun emptyDayMessage() {
        show {
            NotificationsContent(
                state().copy(entries = emptyList(), total = 0, previousTotal = null, drafts = emptyList(), parcels = emptyList()),
                NotificationsActions.None,
                padding,
            )
        }
        compose.onNode(verticalList).performScrollToNode(hasText("Belum ada notifikasi"))
        compose.onNodeWithText("Belum ada notifikasi").assertExists()
        // Grafik per jam tetap punya teks alternatif saat kosong.
        compose.onNodeWithContentDescription("Belum ada notifikasi").assertExists()
    }

    /** Satu notifikasi per jam (24 jam): rumus lama menghasilkan target negatif di tampilan Per Aplikasi. */
    private fun manyHoursState(view: NotifView): NotificationsUiState {
        val many = (0..23).map { h -> e("h$h", "com.whatsapp", "WhatsApp", "Pesan $h", "isi $h", h, 0, NotifCategory.Chat) }
        return state().copy(
            entries = many,
            total = 24,
            previousTotal = null,
            drafts = emptyList(),
            parcels = emptyList(),
            view = view,
            appCounts = listOf(AppCount("com.whatsapp", "WhatsApp", 24)),
        )
    }

    /** Baris daftar Per Aplikasi, dibedakan dari baris "TERBANYAK" di kartu ringkasan lewat label aksinya. */
    private fun perAppRow(label: String) =
        SemanticsMatcher("baris Per Aplikasi $label") { n ->
            n.config.getOrNull(SemanticsActions.OnClick)?.label == "Lihat notifikasi $label"
        }

    @Test fun searchFiltersPerAppList() {
        var s by mutableStateOf(state())
        val actions =
            object : NotificationsActions {
                override fun setView(view: NotifView) {
                    s = s.copy(view = view)
                }

                override fun setQuery(query: String) {
                    s = s.copy(query = query)
                }
            }
        show { NotificationsContent(s, actions, padding) }
        // Pindah ke tampilan Per Aplikasi: ketiganya tampil.
        compose.onNode(verticalList).performScrollToNode(hasText("Per aplikasi"))
        compose.onNodeWithText("Per aplikasi").performClick()
        assertEquals(NotifView.PerApp, s.view)
        compose.onNode(verticalList).performScrollToNode(perAppRow("Shopee"))
        compose.onNode(perAppRow("WhatsApp")).assertExists()
        compose.onNode(perAppRow("Instagram")).assertExists()
        compose.onNode(perAppRow("Shopee")).assertExists()
        // Buka pencarian, ketik "shopee": hanya Shopee yang tersisa.
        compose.onNode(verticalList).performScrollToNode(hasContentDescription("Cari notifikasi"))
        compose.onNodeWithContentDescription("Cari notifikasi").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("shopee")
        assertEquals("shopee", s.query)
        compose.onNode(verticalList).performScrollToNode(perAppRow("Shopee"))
        compose.onNode(perAppRow("Shopee")).assertExists()
        compose.onNode(perAppRow("WhatsApp")).assertDoesNotExist()
        compose.onNode(perAppRow("Instagram")).assertDoesNotExist()
        // Kata yang tidak cocok dengan aplikasi apa pun → empty state.
        compose.onNode(verticalList).performScrollToNode(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNode(hasSetTextAction()).performTextInput("zzz")
        assertEquals("zzz", s.query)
        compose.onNode(verticalList).performScrollToNode(hasText("Tidak ada aplikasi yang cocok"))
        compose.onNodeWithText("Tidak ada aplikasi yang cocok").assertExists()
        compose.onNode(perAppRow("Shopee")).assertDoesNotExist()
    }

    @Test fun hourBarTapInPerAppViewSwitchesAndJumpsInsteadOfCrashing() {
        var s by mutableStateOf(manyHoursState(NotifView.PerApp))
        val actions =
            object : NotificationsActions {
                override fun setView(view: NotifView) {
                    s = s.copy(view = view)
                }
            }
        show { NotificationsContent(s, actions, padding) }
        // Ketuk batang jam (tengah = jam 12). Rumus lama: target = 22 + 6 - 48 = -20 → crash.
        compose.onNode(verticalList).performScrollToNode(hasContentDescription("Grafik per jam", substring = true))
        compose.onNodeWithContentDescription("Grafik per jam", substring = true).performTouchInput { click(center) }
        compose.waitForIdle()
        // Tidak crash: tampilan pindah ke Lini Waktu dan daftar melompat ke jam 12.
        assertEquals(NotifView.Timeline, s.view)
        compose.onNodeWithText("12.00 · 1").assertIsDisplayed()
    }

    @Test fun hourBarTapInTimelineViewJumpsToHour() {
        var s by mutableStateOf(manyHoursState(NotifView.Timeline))
        val actions =
            object : NotificationsActions {
                override fun setView(view: NotifView) {
                    s = s.copy(view = view)
                }
            }
        show { NotificationsContent(s, actions, padding) }
        compose.onNode(verticalList).performScrollToNode(hasContentDescription("Grafik per jam", substring = true))
        compose.onNodeWithContentDescription("Grafik per jam", substring = true).performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(NotifView.Timeline, s.view)
        compose.onNodeWithText("12.00 · 1").assertIsDisplayed()
    }

    /** Rotasi/restore state tidak boleh menutup sheet detail yang sedang dibuka. */
    @Test fun detailSheetSurvivesStateRestore() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            TaskifyTheme {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                ) { NotificationsContent(state(), NotificationsActions.None, padding) }
            }
        }
        compose.onNode(verticalList).performScrollToNode(hasText("Transaksi Berhasil"))
        compose.onNodeWithText("Transaksi Berhasil").performClick()
        compose.onNodeWithText("Buka di aplikasi").assertExists()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithText("Buka di aplikasi").assertExists()
    }
}
