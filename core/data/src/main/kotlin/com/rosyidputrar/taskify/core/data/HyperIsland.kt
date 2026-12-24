package com.rosyidputrar.taskify.core.data

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Tombol di island. [name] = nama ikon yang dikenal SystemUI Xiaomi, mis. `action_pause_timer`. */
class IslandAction(val icon: Int, val title: String, val name: String, val intent: PendingIntent) {
    internal fun build(context: Context): Notification.Action =
        Notification.Action.Builder(Icon.createWithResource(context, icon), title, intent).addExtras(Bundle().apply { putString("icon_name", name) }).build()
}

/** Isi island. [publicTitle] tampil di Always-On Display yang terbaca siapa saja: jangan memuat judul tugas. */
sealed interface IslandContent {
    val title: String
    val text: String
    val publicTitle: String
    val color: String

    /** @param endsAt epoch ms selesai bila tidak dijeda (lagi). */
    data class Timer(
        override val title: String, override val text: String, override val publicTitle: String, override val color: String,
        val endsAt: Long, val totalMs: Long, val paused: Boolean,
    ) : IslandContent

    /** @param percent null = belum diketahui. */
    data class Progress(override val title: String, override val text: String, override val publicTitle: String, override val color: String, val percent: Int?) : IslandContent
}

/**
 * HyperIsland Xiaomi (HyperOS 3): data `miui.focus.*` yang ditempel ke notifikasi biasa, digambar SystemUI.
 *
 * Resepnya dari aplikasi uji di folder `island/`, yang terbukti tampil di HP Redmi. Selain datanya, syaratnya
 * ada di notifikasinya: dikirim lewat foreground service, dengan [Notification.Builder] polos. Gaya progres
 * Android 16, Live Update, dan mode senyap NotificationCompat (memasukkannya ke grup) TIDAK dipakai bersamanya.
 */
object HyperIsland {
    private const val PIC = "miui.focus.pic_taskify"
    private const val ACTION = "miui.focus.action_"
    private const val MAX_SECONDS = 43_200
    private const val EXPANDED_SECONDS = 60
    private const val ISLAND_PROTOCOL = 3
    /** Aplikasi Jam bawaan menambahkan jeda ini supaya angka terakhir sempat tampil. */
    private const val TIMER_TAIL_MS = 900
    private const val MAX_TITLE = 60 // data island dibatasi sekitar 3 KB
    private const val MUTED_RING = "#1A000000"
    private const val MUTED_RING_DARK = "#29FFFFFF"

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
    }.getOrNull()

    /** [builder] tanpa tombol: tombolnya ditambahkan di sini, sama dengan yang tampil di island. */
    fun build(context: Context, builder: Notification.Builder, icon: Int, content: IslandContent, actions: List<IslandAction>, now: Long): Notification {
        val built = actions.map { it.build(context) }
        built.forEach(builder::addAction)
        return builder.build().apply {
            extras.putBoolean("miui.showAction", true)
            extras.putString(PARAM, json(content, actions.size, now).toString())
            extras.putBundle("miui.focus.actions", Bundle().apply { built.forEachIndexed { i, a -> putParcelable("$ACTION${i + 1}", a) } })
            extras.putBundle("miui.focus.pics", Bundle().apply { putParcelable(PIC, Icon.createWithResource(context, icon)) })
        }
    }

    fun json(content: IslandContent, actionCount: Int, now: Long): JsonObject = buildJsonObject {
        val c = when (content) { is IslandContent.Timer -> content.copy(title = content.title.take(MAX_TITLE)); is IslandContent.Progress -> content.copy(title = content.title.take(MAX_TITLE)) }
        put("protocol", 1)
        put("scene", if (c is IslandContent.Timer) "timer" else "progress")
        put("ticker", c.publicTitle)
        put("content", c.text)
        if (c is IslandContent.Timer) timerFields(c, now)
        put("enableFloat", false)
        put("updatable", true)
        putJsonObject("param_v2") {
            put("protocol", 1)
            put("updatable", true)
            put("enableFloat", false)
            put("aodTitle", c.publicTitle)
            put("aodPic", PIC)
            put("business", if (c is IslandContent.Timer) "countdown" else "progress")
            // Terbuka sebentar saat pertama muncul, lalu mengecil; pembaruan berikutnya tidak membukanya lagi.
            put("islandFirstFloat", true)
            putJsonObject("highlightInfo") {
                if (c is IslandContent.Timer) timerInfo(c, now) else put("title", c.title)
                put("subContent", if (c is IslandContent.Timer) c.title else c.text)
                put("colorSubContent", c.color)
                put("colorSubContentDark", c.color)
                put("picFunction", PIC)
            }
            putJsonArray("actions") {
                repeat(actionCount) { i ->
                    addJsonObject {
                        if (i == 0) ring(c, now)
                        put("action", "$ACTION${i + 1}")
                    }
                }
            }
            putJsonObject("param_island") {
                put("islandProperty", 1)
                put("islandOrder", true)
                put("expandedTime", EXPANDED_SECONDS)
                put("islandTimeout", MAX_SECONDS)
                putJsonObject("bigIslandArea") { bigArea(c, now) }
                putJsonObject("smallIslandArea") { picture(c) }
            }
            putJsonObject("animTextInfo") {
                if (c is IslandContent.Timer) timerInfo(c, now)
                put("content", if (c is IslandContent.Timer) c.title else c.text)
                put("colorContent", "#99000000")
                put("colorContentDark", "#80FFFFFF")
                putJsonObject("animIconInfo") {
                    if (c is IslandContent.Timer) { put("type", 2); put("src", "hourglass_big"); put("autoplay", !c.paused) } else { put("type", 1); put("src", PIC); put("autoplay", true) }
                }
            }
        }
    }

    /** Tombol pertama dilingkari cincin progres. */
    private fun JsonObjectBuilder.ring(c: IslandContent, now: Long) {
        put("type", 1)
        putJsonObject("progressInfo") {
            put("progress", when (c) {
                is IslandContent.Timer -> if (c.totalMs <= 0) 0 else ((c.endsAt - now).coerceIn(0, c.totalMs) * 100 / c.totalMs).toInt()
                is IslandContent.Progress -> c.percent ?: 0
            })
            put("colorProgress", c.color)
            put("colorProgressDark", c.color)
            put("colorProgressEnd", MUTED_RING)
            put("colorProgressEndDark", MUTED_RING_DARK)
            put("isAutoProgress", c is IslandContent.Timer && !c.paused)
            put("isCCW", c is IslandContent.Timer)
        }
    }

    private fun JsonObjectBuilder.bigArea(c: IslandContent, now: Long) {
        putJsonObject("imageTextInfoLeft") {
            put("type", 1)
            picture(c)
            if (c is IslandContent.Progress) putJsonObject("textInfo") { put("title", c.title); put("content", c.text) }
        }
        when (c) {
            is IslandContent.Timer -> putJsonObject("sameWidthDigitInfo") { timerInfo(c, now) }
            is IslandContent.Progress -> putJsonObject("textInfoRight") { put("title", c.percent?.let { "$it%" } ?: "…"); put("content", c.publicTitle) }
        }
    }

    /** Timer memakai jam pasir bergerak bawaan SystemUI, selain itu ikon dari aplikasi. */
    private fun JsonObjectBuilder.picture(c: IslandContent) = putJsonObject("picInfo") {
        if (c is IslandContent.Timer) { put("type", 2); put("pic", "hourglass"); put("autoplay", !c.paused) } else { put("type", 1); put("pic", PIC) }
    }

    private fun JsonObjectBuilder.timerInfo(t: IslandContent.Timer, now: Long) = putJsonObject("timerInfo") { timerFields(t, now) }

    private fun JsonObjectBuilder.timerFields(t: IslandContent.Timer, now: Long) {
        put("timerType", if (t.paused) -2 else -1)
        put("timerWhen", t.endsAt + TIMER_TAIL_MS)
        put("timerSystemCurrent", now)
        put("timerTotal", t.totalMs)
    }

    const val PARAM = "miui.focus.param"
}
