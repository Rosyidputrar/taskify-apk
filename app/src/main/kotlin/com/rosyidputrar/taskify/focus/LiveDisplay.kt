package com.rosyidputrar.taskify.focus

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/** Cara menampilkan hitung mundur di atas layar. Nama tersimpan di preferensi: jangan diganti. */
enum class FocusDisplay(val label: String) {
    Auto("Otomatis"),
    /** Format Xiaomi (`miui.focus.param`). */
    Island("HyperIsland"),
    /** Live Update dengan jam selesai sebagai teks kapsul. */
    LiveText("Live: jam selesai"),
    /** Live Update dengan hitung mundur sistem. */
    LiveClock("Live: hitung mundur"),
    ;

    /** HyperOS tanpa izin fokus → Live Update berteks: kapsulnya menampilkan ikon dan teks pendek. */
    fun resolve(island: IslandSupport): FocusDisplay = when {
        this != Auto -> this
        island.ready -> Island
        island.xiaomi -> LiveText
        else -> LiveClock
    }

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: Auto
    }
}

/** Bagaimana hitung mundur Mode Fokus akan tampil di HP ini. Ditampilkan apa adanya di Pengaturan. */
data class LiveDisplay(val island: IslandSupport, val sdk: Int, val liveUpdates: Boolean) {
    val ok: Boolean get() = island.ready || liveUpdates

    val title: String get() = when {
        island.ready -> "HyperIsland siap"
        liveUpdates -> "Live Updates aktif"
        sdk >= 36 -> "Live Updates dimatikan"
        else -> "Notifikasi biasa"
    }

    val detail: String get() = listOfNotNull(
        "Android API $sdk",
        if (island.xiaomi) "protokol fokus ${island.protocol}" else null,
        if (island.xiaomi) "island ${if (island.island) "didukung" else "tidak didukung"}" else null,
        if (island.xiaomi) "izin notifikasi fokus ${if (island.allowed) "ada" else "tidak ada"}" else null,
        if (sdk >= 36) "Live Updates ${if (liveUpdates) "diizinkan" else "tidak diizinkan"}" else null,
    ).joinToString(" · ")

    companion object {
        suspend fun probe(context: Context) = LiveDisplay(
            IslandSupport.probe(context), Build.VERSION.SDK_INT,
            Build.VERSION.SDK_INT >= 36 && runCatching { NotificationManagerCompat.from(context).canPostPromotedNotifications() }.getOrDefault(false),
        )

        /** Setelan notifikasi Taskify: di HyperOS sakelar notifikasi fokus juga ada di sana. */
        fun settings(context: Context): Intent =
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    }
}
