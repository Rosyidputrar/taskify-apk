package com.rosyidputrar.taskify.core.data

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.RemoteViews
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * HyperIsland Xiaomi (HyperOS 3): data `miui.focus.*` yang ditempel ke notifikasi polos. Island kecil digambar SystemUI
 * dari [json]; island dibuka, panel, dan layar kunci memakai tampilan Taskify sendiri.
 *
 * Resepnya "tes 6" aplikasi uji di `island/lab`, yang terbukti tampil di HP Redmi. Gaya progres Android 16, Live
 * Update, grup, dan mode senyap NotificationCompat (memasukkannya ke grup) TIDAK dipakai bersamanya.
 */
object HyperIsland {
    private const val PIC = "miui.focus.pic_card"
    private const val ONGOING_SECONDS = 43_200
    /** Pemberitahuan sekali tampil: pilnya hilang sendiri, notifikasinya tetap di panel. */
    private const val ALERT_SECONDS = 60
    private const val EXPANDED_SECONDS = 60
    /** Pemberitahuan sekali tampil tidak boleh lama menutupi aplikasi yang sedang dipakai. */
    private const val ALERT_EXPANDED_SECONDS = 8
    private const val ISLAND_PROTOCOL = 3
    /** Aplikasi Jam bawaan menambahkan jeda ini supaya angka terakhir sempat tampil. */
    private const val TIMER_TAIL_MS = 900
    private const val MAX_PILL = 12

    /** Jawaban terakhir [allowed]; null = belum ditanya atau tidak dijawab, dianggap boleh. */
    @Volatile private var permitted: Boolean? = null
    /** Hanya untuk tes: HP uji bukan Xiaomi. */
    @Volatile @androidx.annotation.VisibleForTesting var forced: Boolean? = null

    /** Island didukung HP ini dan tidak dimatikan pengguna. */
    fun ready(context: Context): Boolean = forced ?: (supported(context) && permitted != false)

    /** Setelan sistem "sembunyikan isi di layar kunci". Tampilan sendiri tidak disensor sistem, jadi isinya harus disembunyikan di sini. */
    fun mustHide(context: Context): Boolean = ready(context) &&
        Settings.Secure.getInt(context.contentResolver, "lock_screen_allow_private_notifications", 1) == 0

    fun supported(context: Context): Boolean = isXiaomi() && (property() || protocol(context) >= ISLAND_PROTOCOL)

    private fun isXiaomi() = listOf(Build.MANUFACTURER, Build.BRAND).any { it.lowercase() in setOf("xiaomi", "redmi", "poco") }
    private fun protocol(context: Context) = runCatching { Settings.System.getInt(context.contentResolver, "notification_focus_protocol", 0) }.getOrDefault(0)

    @SuppressLint("PrivateApi") // cara yang ditulis di panduan resmi Xiaomi
    private fun property(): Boolean = runCatching {
        val value = Class.forName("android.os.SystemProperties").getMethod("get", String::class.java, String::class.java).invoke(null, "persist.sys.feature.island", "") as String
        value.isNotBlank() && value != "false" && value != "0"
    }.getOrDefault(false)

    /** Sakelar notifikasi fokus untuk Taskify; null = SystemUI tidak menjawab. Bisa lambat: jangan di thread UI. */
    fun allowed(context: Context): Boolean? = runCatching {
        val answer = context.contentResolver.call(
            Uri.parse("content://miui.statusbar.notification.public"), "canShowFocus", context.packageName, Bundle().apply { putString("package_name", context.packageName) },
        )
        listOf("canShowFocus", "result").firstOrNull { answer?.containsKey(it) == true }?.let { answer!!.getBoolean(it) }
    }.getOrNull().also { permitted = it }

    /** Island boleh membuka sendiri. Notifikasi biasa pun tidak muncul di atas layar selagi "Jangan Ganggu" menyala. */
    fun opens(context: Context, card: NotificationCard): Boolean = when (card.attention) {
        CardAttention.Quiet -> false
        CardAttention.Always -> true
        CardAttention.Normal -> card.ongoing || context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
            .let { it == null || it == NotificationManager.INTERRUPTION_FILTER_ALL || it == NotificationManager.INTERRUPTION_FILTER_UNKNOWN }
    }

    internal fun attach(notification: Notification, card: NotificationCard, icon: Icon, view: RemoteViews, now: Long, opens: Boolean): Notification = notification.apply {
        extras.putString(PARAM, json(card, now, opens).toString())
        for (key in VIEWS) extras.putParcelable(key, view)
        extras.putBundle("miui.focus.pics", Bundle().apply { putParcelable(PIC, icon) })
    }

    fun json(card: NotificationCard, now: Long, opens: Boolean = true): JsonObject = buildJsonObject {
        val timer = card.timer
        put("protocol", 1)
        put("ticker", card.publicTitle)
        put("aodTitle", card.publicTitle)
        put("aodPic", PIC)
        put("business", if (timer != null) "countdown" else "progress")
        put("updatable", card.ongoing)
        // Sekali tampil = muncul terbuka sebentar, pengganti heads-up. Yang berjalan hanya terbuka saat pertama.
        put("enableFloat", opens && !card.ongoing)
        put("islandFirstFloat", opens)
        putJsonObject("param_island") {
            put("islandProperty", 1)
            put("islandOrder", true)
            put("expandedTime", if (card.ongoing) EXPANDED_SECONDS else ALERT_EXPANDED_SECONDS)
            put("islandTimeout", if (card.ongoing) ONGOING_SECONDS else ALERT_SECONDS)
            put("highlightColor", NotificationCards.hex(card.kind.color))
            putJsonObject("bigIslandArea") {
                putJsonObject("imageTextInfoLeft") { put("type", 1); picture() }
                if (timer != null) putJsonObject("sameWidthDigitInfo") {
                    putJsonObject("timerInfo") {
                        put("timerType", if (timer.paused) -2 else -1)
                        put("timerWhen", timer.endsAt + TIMER_TAIL_MS)
                        put("timerSystemCurrent", now)
                        put("timerTotal", timer.totalMs)
                    }
                } else putJsonObject("imageTextInfoRight") { put("type", 2); putJsonObject("textInfo") { put("title", card.pill.take(MAX_PILL)) } }
            }
            putJsonObject("smallIslandArea") { picture() }
        }
    }

    private fun JsonObjectBuilder.picture() = putJsonObject("picInfo") { put("type", 1); put("pic", PIC) }

    const val PARAM = "miui.focus.param.custom"
    val VIEWS = listOf("miui.focus.rv", "miui.focus.rvNight", "miui.focus.rv.island.expand")
}
