package com.rosyidputrar.taskify.core.device

import android.content.Context
import androidx.core.content.edit
import com.rosyidputrar.taskify.core.domain.device.NotifStorageLevel
import com.rosyidputrar.taskify.core.domain.device.UsageMath
import com.rosyidputrar.taskify.core.domain.habits.AppGroup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Pengaturan modul Notifikasi. */
data class NotifSettings(
    val level: NotifStorageLevel = NotifStorageLevel.Full,
    val retentionDays: Int = 7,
    val excluded: Set<String> = emptySet(),
    val ignoreOngoing: Boolean = true,
    val draftAlerts: Boolean = true,
    /** Tombol Simpan/Lunasi/Abaikan langsung di notifikasi draf (tetap hanya untuk dompet yang jelas). */
    val draftQuickActions: Boolean = true,
    /** Paket bank/e-wallet → id dompet Taskify (diingat setelah pertama kali dipilih). */
    val wallets: Map<String, String> = emptyMap(),
    /** Kunci merchant/pengirim (ternormalisasi) → id kategori Taskify (dipelajari otomatis saat menyimpan draf). */
    val merchantCategories: Map<String, String> = emptyMap(),
) {
    companion object {
        val RETENTION_CHOICES = listOf(1, 3, 7, 14, 30)
        const val MAX_LEARNED_MERCHANTS = 200
    }
}

/** Pengaturan modul Kesehatan Digital. */
data class UsageSettings(
    /** Jam (WIB) hari pemakaian berganti: 0 = tengah malam; 4 = jam 04.00 untuk yang suka begadang. */
    val dayStartHour: Int = 0,
    val excluded: Set<String> = emptySet(),
    val sessionRetentionDays: Int = 30,
    /** Paket → kelompok untuk Kebiasaan, hanya yang diubah pengguna. Tidak pernah disinkronkan. */
    val groups: Map<String, AppGroup> = emptyMap(),
    /** Baca musik yang diputar aplikasi lain ("Sedang diputar" & "Mendengarkan"). */
    val listening: Boolean = true,
    /** Paket → dihitung sebagai musik atau tidak, hanya yang diubah pengguna. */
    val listenSources: Map<String, Boolean> = emptyMap(),
) {
    companion object {
        val DAY_START_CHOICES = listOf(0, 3, 4, 5)
        val RETENTION_CHOICES = listOf(7, 30, 90)
    }
}

/** Preferensi lokal kedua modul (SharedPreferences) + StateFlow supaya UI langsung ikut berubah. */
class DeviceModulePrefs(context: Context) {
    private val prefs = context.getSharedPreferences("taskify_device_modules", Context.MODE_PRIVATE)

    private val _notif = MutableStateFlow(readNotif())
    val notif: StateFlow<NotifSettings> = _notif.asStateFlow()

    private val _usage = MutableStateFlow(readUsage())
    val usage: StateFlow<UsageSettings> = _usage.asStateFlow()

    private val _listenerConnected = MutableStateFlow(prefs.getBoolean(K_CONNECTED, false))
    /**
     * Pendengar notifikasi tersambung ke sistem. Nilai awalnya dibaca dari penyimpanan, jadi bisa
     * basi bila proses sebelumnya dimatikan paksa — lihat [listenerLive] & [expireStaleConnection].
     */
    val listenerConnected: StateFlow<Boolean> = _listenerConnected.asStateFlow()

    /** Pendengar benar-benar tersambung di proses INI (bukan nilai tersimpan dari proses sebelumnya). */
    @Volatile
    var listenerLive: Boolean = false
        private set

    @Volatile private var lastSeen = prefs.getLong(K_LAST_SEEN, 0)

    var listenerConnectedAt: Long
        get() = prefs.getLong(K_CONNECTED_AT, 0)
        private set(v) = prefs.edit { putLong(K_CONNECTED_AT, v) }

    /** Kapan pendengar terputus (untuk spanduk "Pencatatan berhenti sejak …"). */
    var listenerDisconnectedAt: Long
        get() = prefs.getLong(K_DISCONNECTED_AT, 0)
        private set(v) = prefs.edit { putLong(K_DISCONNECTED_AT, v) }

    @Synchronized
    fun setListenerConnected(connected: Boolean, now: Long = System.currentTimeMillis()) {
        prefs.edit { putBoolean(K_CONNECTED, connected) }
        if (connected) listenerConnectedAt = now else listenerDisconnectedAt = now
        listenerLive = connected
        _listenerConnected.value = connected
    }

    /** Pendengar masih menerima notifikasi pada [now] (ditulis paling sering semenit sekali). */
    fun noteListenerAlive(now: Long = System.currentTimeMillis()) {
        if (now in lastSeen until lastSeen + LAST_SEEN_STEP_MS) return
        lastSeen = now
        prefs.edit { putLong(K_LAST_SEEN, now) }
    }

    /**
     * Proses yang dimatikan paksa tidak sempat menjalankan onListenerDisconnected, jadi "tersambung"
     * tetap tersimpan true. Bila pendengar tidak tersambung di proses ini, tandai terputus sejak
     * terakhir kali ia diketahui hidup supaya spanduk "Pencatatan berhenti sejak …" muncul.
     */
    @Synchronized
    fun expireStaleConnection() {
        if (listenerLive || !_listenerConnected.value) return
        setListenerConnected(false, now = maxOf(lastSeen, listenerConnectedAt))
    }

    fun updateNotif(block: (NotifSettings) -> NotifSettings) {
        val raw = block(_notif.value)
        // Batasi memori merchant agar SharedPreferences tetap ringan.
        val next = if (raw.merchantCategories.size > NotifSettings.MAX_LEARNED_MERCHANTS) {
            raw.copy(merchantCategories = raw.merchantCategories.entries.toList().takeLast(NotifSettings.MAX_LEARNED_MERCHANTS).associate { it.key to it.value })
        } else {
            raw
        }
        prefs.edit {
            putString(K_LEVEL, next.level.name)
            putInt(K_RETENTION, next.retentionDays)
            putStringSet(K_NOTIF_EXCLUDED, next.excluded)
            putBoolean(K_IGNORE_ONGOING, next.ignoreOngoing)
            putBoolean(K_DRAFT_ALERTS, next.draftAlerts)
            putBoolean(K_DRAFT_QUICK_ACTIONS, next.draftQuickActions)
            putStringSet(K_WALLETS, next.wallets.map { (k, v) -> "$k=$v" }.toSet())
            putStringSet(K_MERCHANT_CATEGORIES, next.merchantCategories.map { (k, v) -> "$k=$v" }.toSet())
        }
        _notif.value = next
    }

    fun updateUsage(block: (UsageSettings) -> UsageSettings) {
        val next = block(_usage.value)
        prefs.edit {
            putInt(K_DAY_START, next.dayStartHour)
            putStringSet(K_USAGE_EXCLUDED, next.excluded)
            putInt(K_SESSION_RETENTION, next.sessionRetentionDays)
            putStringSet(K_APP_GROUPS, next.groups.map { (k, v) -> "$k=${v.name}" }.toSet())
            putBoolean(K_LISTENING, next.listening)
            putStringSet(K_LISTEN_SOURCES, next.listenSources.map { (k, v) -> "$k=$v" }.toSet())
        }
        _usage.value = next
    }

    private val _mediaApps = MutableStateFlow(prefs.getStringSet(K_MEDIA_APPS, emptySet()).orEmpty().toSet())
    /** Aplikasi yang pernah memutar sesuatu, termasuk yang tidak dihitung sebagai musik (untuk daftar pilihannya). */
    val mediaApps: StateFlow<Set<String>> = _mediaApps.asStateFlow()

    @Synchronized
    fun noteMediaApp(pkg: String) {
        if (pkg in _mediaApps.value) return
        _mediaApps.value += pkg
        prefs.edit { putStringSet(K_MEDIA_APPS, _mediaApps.value) }
    }

    /** Hari yang datanya terpotong saat diimpor (awal harinya sudah dibuang sistem). */
    val partialDays: Set<String> get() = prefs.getStringSet(K_PARTIAL, emptySet()).orEmpty()

    /** Kapan pemakaian terakhir berhasil disalin; 0 = belum pernah. */
    val collectedAt: Long get() = prefs.getLong(K_COLLECTED, 0)

    /**
     * Saat penyalinan pernah berhenti di tengah hari (izin dicabut, pekerjaan latar dimatikan) dan sisa
     * harinya tidak pernah bisa disalin lagi karena sudah dibuang sistem.
     */
    val collectionGaps: Set<Long> get() = prefs.getStringSet(K_GAPS, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()

    /** @param days hari yang baru dihitung → terpotong atau tidak. */
    fun noteCollected(at: Long, days: Map<String, Boolean>, dayStartHour: Int = usage.value.dayStartHour) = prefs.edit {
        val dayOf = { ms: Long -> UsageMath.dayOf(ms, dayStartHour) }
        // Penyalinan terakhir selalu di tengah hari; hari itu utuh hanya bila sekarang dihitung ulang lengkap.
        val gaps = (collectionGaps + collectedAt).filter { it > 0 && dayOf(it) < dayOf(at) && days[dayOf(it)] != false }
        putStringSet(K_GAPS, gaps.sorted().takeLast(MAX_PARTIAL).map { it.toString() }.toSet())
        putLong(K_COLLECTED, at)
        putStringSet(K_PARTIAL, (partialDays - days.keys + days.filterValues { it }.keys).sorted().takeLast(MAX_PARTIAL).toSet())
    }

    /** Keluar akun: kembali ke bawaan. */
    fun clear() {
        prefs.edit { clear() }
        _notif.value = NotifSettings()
        _usage.value = UsageSettings()
        _mediaApps.value = emptySet()
        _listenerConnected.value = false
        lastSeen = 0
    }

    private fun readNotif() = NotifSettings(
        level = runCatching { NotifStorageLevel.valueOf(prefs.getString(K_LEVEL, null)!!) }.getOrDefault(NotifStorageLevel.Full),
        retentionDays = prefs.getInt(K_RETENTION, 7).takeIf { it in NotifSettings.RETENTION_CHOICES } ?: 7,
        excluded = prefs.getStringSet(K_NOTIF_EXCLUDED, emptySet()).orEmpty().toSet(),
        ignoreOngoing = prefs.getBoolean(K_IGNORE_ONGOING, true),
        draftAlerts = prefs.getBoolean(K_DRAFT_ALERTS, true),
        draftQuickActions = prefs.getBoolean(K_DRAFT_QUICK_ACTIONS, true),
        wallets = prefs.getStringSet(K_WALLETS, emptySet()).orEmpty().mapNotNull { e ->
            e.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
        }.toMap(),
        merchantCategories = prefs.getStringSet(K_MERCHANT_CATEGORIES, emptySet()).orEmpty().mapNotNull { e ->
            e.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
        }.toMap(),
    )

    private fun readUsage() = UsageSettings(
        dayStartHour = prefs.getInt(K_DAY_START, 0).takeIf { it in UsageSettings.DAY_START_CHOICES } ?: 0,
        excluded = prefs.getStringSet(K_USAGE_EXCLUDED, emptySet()).orEmpty().toSet(),
        sessionRetentionDays = prefs.getInt(K_SESSION_RETENTION, 30).takeIf { it in UsageSettings.RETENTION_CHOICES } ?: 30,
        groups = prefs.getStringSet(K_APP_GROUPS, emptySet()).orEmpty().mapNotNull { e ->
            val (pkg, name) = e.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            AppGroup.entries.firstOrNull { it.name == name }?.let { pkg to it }
        }.toMap(),
        listening = prefs.getBoolean(K_LISTENING, true),
        listenSources = prefs.getStringSet(K_LISTEN_SOURCES, emptySet()).orEmpty().mapNotNull { e ->
            e.split('=', limit = 2).takeIf { it.size == 2 }?.let { (pkg, on) -> on.toBooleanStrictOrNull()?.let { pkg to it } }
        }.toMap(),
    )

    private companion object {
        const val K_GAPS = "usage_collection_gaps"
        const val K_PARTIAL = "usage_partial_days"
        const val K_COLLECTED = "usage_collected_at"
        const val MAX_PARTIAL = 30
        const val K_LISTENING = "usage_listening"
        const val K_LISTEN_SOURCES = "usage_listen_sources"
        const val K_MEDIA_APPS = "usage_media_apps"
        const val K_APP_GROUPS = "usage_app_groups"
        const val K_LEVEL = "notif_level"
        const val K_RETENTION = "notif_retention"
        const val K_NOTIF_EXCLUDED = "notif_excluded"
        const val K_IGNORE_ONGOING = "notif_ignore_ongoing"
        const val K_DRAFT_ALERTS = "notif_draft_alerts"
        const val K_DRAFT_QUICK_ACTIONS = "notif_draft_quick_actions"
        const val K_WALLETS = "notif_wallets"
        const val K_MERCHANT_CATEGORIES = "notif_merchant_categories"
        const val K_CONNECTED = "listener_connected"
        const val K_CONNECTED_AT = "listener_connected_at"
        const val K_DISCONNECTED_AT = "listener_disconnected_at"
        const val K_LAST_SEEN = "listener_last_seen"
        const val LAST_SEEN_STEP_MS = 60_000L
        const val K_DAY_START = "usage_day_start"
        const val K_USAGE_EXCLUDED = "usage_excluded"
        const val K_SESSION_RETENTION = "usage_session_retention"
    }
}
