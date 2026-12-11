package com.rosyidputrar.taskify.navigation

import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
/** Kalender; [date] memilih tanggal tertentu (dari strip minggu Beranda, shortcut, dsb.). */
@Serializable data class CalendarRoute(val date: String? = null)
@Serializable data object RoomRoute
@Serializable data object SettingsRoute

/**
 * Tugas; [taskId] membuka detail tugas itu (dari notifikasi, Beranda, dsb.). [view] = tampilan awal:
 * nama `SmartView` (mis. "Overdue") atau "list:<id>" untuk satu daftar (pintasan Hari ini).
 */
@Serializable data class TasksRoute(val taskId: String? = null, val view: String? = null)

/** Jurnal; [tab] = nama `JournalTab` awal (pintasan "Insight jurnal"). */
@Serializable data class JournalRoute(val tab: String? = null)

/**
 * Editor jurnal: [id] = entri yang ada; tanpa id = draf baru di [date] (default hari ini).
 * [template] "week"/"month" + [from]/[to] = templat refleksi dari Review.
 */
@Serializable data class JournalEntryRoute(
    val id: String? = null,
    val date: String? = null,
    val template: String? = null,
    val from: String? = null,
    val to: String? = null,
)

@Serializable data object NotesRoute

/** Editor catatan: [id] = catatan yang ada; tanpa id = catatan baru, ditempel ke [date] bila diisi. */
@Serializable data class NoteEditRoute(val id: String? = null, val date: String? = null)

/** Keuangan; [tab] = nama `FinanceTab` awal, [walletId] = langsung disaring ke satu dompet. */
@Serializable data class FinanceRoute(val tab: String? = null, val walletId: String? = null)

/** Editor transaksi: [id] = transaksi yang ada; tanpa id = baru di [date] / dompet [walletId]. */
@Serializable data class TransactionRoute(val id: String? = null, val date: String? = null, val walletId: String? = null)

/** Vault; [tab] = nama `VaultTab` awal. */
@Serializable data class VaultRoute(val tab: String? = null)

/** Editor snippet: [id] null = snippet baru. */
@Serializable data class SnippetRoute(val id: String? = null)

@Serializable data class ProjectRoute(val id: String)

/** Isi arsip ZIP satu versi project. */
@Serializable data class ZipRoute(val attachmentId: String)

/** Berkas konfigurasi terenkripsi (Vault › Konfig). */
@Serializable data class ConfigFileRoute(val id: String)

/** Editor konfigurasi: [fileId] null = berkas baru (opsional tertaut [projectId]); selain itu versi baru. */
@Serializable data class ConfigEditRoute(val fileId: String? = null, val projectId: String? = null)

/** Sandi; [tab] = nama `SandiTab` awal (dibuka setelah brankas dibuka kuncinya). */
@Serializable data class SandiRoute(val tab: String? = null)

@Serializable data object FilesRoute

/** Server: daftar host VPS (metrik + terminal). */
@Serializable data object ServerRoute

/** Detail satu host; [range] = nama `VpsRange` awal (1j/6j/24j/7h). */
@Serializable data class ServerHostRoute(val hostId: String, val range: String? = null)

/** Tambah host; [hostId] != null = ubah host yang sudah ada. */
@Serializable data class ServerAddRoute(val hostId: String? = null)

/** Terminal SSH untuk satu host. */
@Serializable data class TerminalRoute(val hostId: String)

/** Pengaturan SSH (alamat/user/port + kunci publik perangkat) untuk satu host. */
@Serializable data class ServerSshRoute(val hostId: String)

@Serializable data object ReviewRoute

@Serializable data object TagsRoute

@Serializable data class TagRoute(val id: String)

@Serializable data object TrashRoute

@Serializable data object ShareRoute

/** Mode Fokus (Pomodoro); [taskId] = tugas yang disiapkan bila belum ada sesi berjalan. */
/** Modul Notifikasi; [app] = saring satu aplikasi, [drafts] = langsung buka draf transaksi. */
@Serializable data class NotificationsRoute(val app: String? = null, val drafts: Boolean = false)

/** Modul Kesehatan Digital. */
@Serializable data object WellbeingRoute

/** Asisten AI: daftar percakapan (layar lebar: daftar + chat berdampingan). */
@Serializable data object AiRoute

/** Satu percakapan AI; [sessionId] null = chat baru (sesi dibuat saat pesan pertama). [initialText] = teks yang diisi ke kotak input saat dibuka (mis. isi catatan dari editor) — tidak langsung dikirim. */
@Serializable data class AiChatRoute(val sessionId: String? = null, val initialText: String? = null)

/** Pengaturan AI (penyedia, kunci API, model, system prompt). */
@Serializable data object AiSettingsRoute

@Serializable data class FocusRoute(val taskId: String? = null)

/** Pemutar musik; [link] = link YouTube dari Bagikan yang langsung dibuka. */
@Serializable data class MusicRoute(val link: String? = null)

/** Pengunduh TikTok; [input] = link yang langsung diambil (dari Bagikan). */
@Serializable data class TikTokRoute(val input: String? = null)

/** Modul Tools (Latihan Ketik Chat & utilitas); [storyId] = langsung buka satu skenario cerita. */
@Serializable data class ToolsRoute(val storyId: String? = null)

/** Modul yang layarnya belum dibangun memakai rute generik ini sampai tahapnya tiba. */
@Serializable data class ModuleRoute(val moduleName: String) {
    /**
     * Parse aman (A8): shortcut launcher bertahan melewati update, dan nama modul bisa basi
     * bila modul diganti nama/dihapus — kembalikan null (pemanggil mengarahkan ke Ruang),
     * bukan `valueOf` mentah yang melempar dan membuat aplikasi crash.
     */
    val module: TaskifyModule? get() = TaskifyModule.entries.firstOrNull { it.name == moduleName }
}

fun TaskifyModule.route(): Any = when (this) {
    TaskifyModule.Home -> HomeRoute
    TaskifyModule.Calendar -> CalendarRoute()
    TaskifyModule.Settings -> SettingsRoute
    TaskifyModule.Tasks -> TasksRoute()
    TaskifyModule.Journal -> JournalRoute()
    TaskifyModule.Notes -> NotesRoute
    TaskifyModule.Finance -> FinanceRoute()
    TaskifyModule.Vault -> VaultRoute()
    TaskifyModule.Sandi -> SandiRoute()
    TaskifyModule.Files -> FilesRoute
    TaskifyModule.Server -> ServerRoute
    TaskifyModule.Review -> ReviewRoute
    TaskifyModule.Tags -> TagsRoute
    TaskifyModule.Trash -> TrashRoute
    TaskifyModule.Music -> MusicRoute()
    TaskifyModule.TikTok -> TikTokRoute()
    TaskifyModule.Notifications -> NotificationsRoute()
    TaskifyModule.Wellbeing -> WellbeingRoute
    TaskifyModule.Assistant -> AiRoute
    TaskifyModule.Tools -> ToolsRoute()
    else -> ModuleRoute(name)
}
