package com.rosyidputrar.taskify.navigation

import com.rosyidputrar.taskify.core.domain.device.MediaTrack
import com.rosyidputrar.taskify.core.domain.device.MusicApps
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
/** Kalender; [date] memilih tanggal tertentu (dari strip minggu Beranda, shortcut, dsb.). */
@Serializable data class CalendarRoute(val date: String? = null)
@Serializable data object RoomRoute
@Serializable data object SettingsRoute
@Serializable data object NotificationSettingsRoute
/** Agen AI yang tersambung lewat MCP (Pengaturan › Agen AI). */
@Serializable data object AgentsRoute
/** Pasang & atur widget layar utama (Pengaturan › Widget). */
@Serializable data object WidgetsRoute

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
    /** Mood awal draf baru (widget jurnal). */
    val mood: Int? = null,
)

@Serializable data object NotesRoute

/** Editor catatan: [id] = catatan yang ada; tanpa id = catatan baru, ditempel ke [date] bila diisi. */
@Serializable data class NoteEditRoute(val id: String? = null, val date: String? = null)

/** Keuangan; [tab] = nama `FinanceTab` awal, [walletId] = langsung disaring ke satu dompet. */
@Serializable data class FinanceRoute(val tab: String? = null, val walletId: String? = null)

/** Editor transaksi: [id] = transaksi yang ada; tanpa id = baru di [date] / dompet [walletId]. */
/** [scan] = dibuka dari "Scan struk": pemindai struk langsung terbuka. */
@Serializable data class TransactionRoute(val id: String? = null, val date: String? = null, val walletId: String? = null, val scan: Boolean = false)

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

/** Pelacak kebiasaan. */
@Serializable data object HabitsRoute

/** Asisten AI: daftar percakapan (layar lebar: daftar + chat berdampingan). */
@Serializable data object AiRoute

/** Satu percakapan AI; [sessionId] null = chat baru (sesi dibuat saat pesan pertama). */
@Serializable data class AiChatRoute(val sessionId: String? = null)

/** Pengaturan AI (penyedia, kunci API, model, system prompt). */
@Serializable data object AiSettingsRoute

@Serializable data class FocusRoute(val taskId: String? = null)

/** Pemutar musik; [link] = link YouTube dari Bagikan yang langsung dibuka, [query] = langsung dicari. */
@Serializable data class MusicRoute(val link: String? = null, val query: String? = null)

/** Lagu yang sama persis bila id YouTube-nya diketahui; selain itu dicari dengan judul & artisnya. */
fun songRoute(pkg: String, track: MediaTrack): MusicRoute = MusicApps.videoId(pkg, track.mediaId)?.let { MusicRoute(link = "https://music.youtube.com/watch?v=$it") }
    ?: MusicRoute(query = "${track.title} ${track.artist}".trim())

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
    TaskifyModule.Review -> ReviewRoute
    TaskifyModule.Tags -> TagsRoute
    TaskifyModule.Trash -> TrashRoute
    TaskifyModule.Music -> MusicRoute()
    TaskifyModule.TikTok -> TikTokRoute()
    TaskifyModule.Notifications -> NotificationsRoute()
    TaskifyModule.Wellbeing -> WellbeingRoute
    TaskifyModule.Habits -> HabitsRoute
    TaskifyModule.Assistant -> AiRoute
    TaskifyModule.Tools -> ToolsRoute()
    else -> ModuleRoute(name)
}
