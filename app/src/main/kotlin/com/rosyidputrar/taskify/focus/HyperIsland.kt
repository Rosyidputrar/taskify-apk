package com.rosyidputrar.taskify.focus

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Kemampuan HyperIsland di HP ini.
 * @param protocol `notification_focus_protocol`: 2 = HyperOS 2 (notifikasi fokus), 3 = HyperOS 3 (island).
 * @param allowed HyperOS mengizinkan Taskify menampilkan notifikasi fokus.
 */
data class IslandSupport(val xiaomi: Boolean = false, val protocol: Int = 0, val island: Boolean = false, val allowed: Boolean = false) {
    /** Didukung dan diizinkan menampilkan format Xiaomi. */
    val ready: Boolean get() = xiaomi && (island || protocol >= 2) && allowed

    companion object {
        /** Di luar HP Xiaomi langsung selesai. Bertanya ke SystemUI bisa lambat → bukan di thread UI. */
        suspend fun probe(context: Context): IslandSupport {
            val xiaomi = listOf(Build.MANUFACTURER, Build.BRAND).any { it.lowercase() in setOf("xiaomi", "redmi", "poco") }
            if (!xiaomi) return IslandSupport()
            return withContext(Dispatchers.IO) {
                IslandSupport(
                    xiaomi = true,
                    protocol = runCatching { Settings.System.getInt(context.contentResolver, "notification_focus_protocol", 0) }.getOrDefault(0),
                    island = islandProperty(),
                    allowed = runCatching {
                        context.contentResolver.call(
                            Uri.parse("content://miui.statusbar.notification.public"), "canShowFocus", null, Bundle().apply { putString("package", context.packageName) },
                        )?.getBoolean("canShowFocus", false)
                    }.getOrNull() == true,
                )
            }
        }

        @SuppressLint("PrivateApi") // cara yang ditulis di panduan resmi Xiaomi
        private fun islandProperty(): Boolean = runCatching {
            Class.forName("android.os.SystemProperties").getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
                .invoke(null, "persist.sys.feature.island", false) as Boolean
        }.getOrDefault(false)
    }
}

/** Tombol di dalam island. [icon] = ikon tombol bulatnya. */
class IslandAction(val icon: Int, val title: String, val intent: PendingIntent)

/**
 * Isi island untuk satu hitung mundur.
 * @param endsAt epoch ms selesai bila tidak dijeda (lagi). @param publicTitle aman dibaca siapa saja.
 * @param primary tombol dengan cincin progres; @param secondary tombol bulat biasa.
 */
class IslandTimer(
    val title: String, val publicTitle: String, val content: String, val endsAt: Long, val totalMs: Long, val paused: Boolean, val color: String,
    val primary: IslandAction, val secondary: IslandAction,
) {
    fun remaining(now: Long) = (endsAt - now).coerceIn(0, totalMs)
}

/**
 * Data HyperIsland yang ditempel ke notifikasi biasa (`miui.focus.param`); SystemUI HyperOS yang
 * menggambar dan menghitung mundurnya. Perangkat yang tidak mengenalnya mengabaikannya.
 *
 * Susunannya mengikuti timer aplikasi Jam bawaan HyperOS 3, karena panduan resmi (dev.mi.com pId=2131)
 * tidak menjelaskan bagian hitung mundur.
 */
object HyperIsland {
    const val PARAM = "miui.focus.param"
    private const val PIC = "miui.focus.pic_timer"
    private const val ACTION = "miui.focus.action_"
    private const val RUNNING = -1
    private const val PAUSED = -2
    /** Animasi bawaan SystemUI, bukan gambar dari aplikasi. */
    private const val HOURGLASS = "hourglass"
    private const val MAX_SECONDS = 43_200

    fun extras(context: Context, icon: Int, timer: IslandTimer, now: Long): Bundle = Bundle().apply {
        putBoolean("miui.showAction", true)
        putString(PARAM, json(timer, now).toString())
        putBundle("miui.focus.pics", Bundle().apply { putParcelable(PIC, Icon.createWithResource(context, icon)) })
        putBundle("miui.focus.actions", Bundle().apply {
            listOf(timer.primary, timer.secondary).forEachIndexed { i, a ->
                putParcelable("$ACTION${i + 1}", Notification.Action.Builder(Icon.createWithResource(context, a.icon), a.title, a.intent).build())
            }
        })
    }

    fun json(t: IslandTimer, now: Long): JsonObject = buildJsonObject {
        put("protocol", 1)
        put("scene", "timer")
        put("ticker", t.publicTitle)
        put("content", t.content)
        timerFields(t, now)
        put("enableFloat", false)
        put("updatable", true)
        putJsonObject("param_v2") {
            put("protocol", 1)
            put("business", "countdown")
            put("updatable", true)
            put("enableFloat", false)
            // Terbuka sebentar saat pertama muncul, lalu mengecil; pembaruan berikutnya tidak membukanya lagi.
            put("islandFirstFloat", true)
            put("ticker", t.publicTitle)
            // Always-On Display terbaca siapa saja: jangan pernah memuat judul tugas.
            put("aodTitle", t.publicTitle)
            put("aodPic", PIC)
            putJsonObject("highlightInfo") {
                timer(t, now)
                put("subContent", t.title)
                put("colorSubContent", t.color)
                put("colorSubContentDark", t.color)
                put("picFunction", PIC)
            }
            putJsonObject("animTextInfo") {
                timer(t, now)
                put("content", t.title)
                putJsonObject("animIconInfo") { put("type", 2); put("src", "hourglass_big"); put("autoplay", !t.paused) }
            }
            putJsonArray("actions") {
                addJsonObject {
                    put("type", 1)
                    put("action", "${ACTION}1")
                    putJsonObject("progressInfo") {
                        put("progress", if (t.totalMs <= 0) 0 else (t.remaining(now) * 100 / t.totalMs).toInt())
                        put("colorProgress", t.color)
                        put("colorProgressDark", t.color)
                        put("colorProgressEnd", "#1A000000")
                        put("colorProgressEndDark", "#29FFFFFF")
                        put("isAutoProgress", !t.paused)
                        put("isCCW", true)
                    }
                }
                addJsonObject { put("action", "${ACTION}2") }
            }
            putJsonObject("param_island") {
                put("islandProperty", 1)
                put("islandOrder", true)
                put("expandedTime", 60)
                put("islandTimeout", MAX_SECONDS)
                putJsonObject("bigIslandArea") {
                    putJsonObject("imageTextInfoLeft") { put("type", 1); hourglass(t) }
                    putJsonObject("sameWidthDigitInfo") { timer(t, now) }
                }
                putJsonObject("smallIslandArea") { hourglass(t) }
            }
        }
    }

    private fun JsonObjectBuilder.hourglass(t: IslandTimer) = putJsonObject("picInfo") { put("type", 2); put("pic", HOURGLASS); put("autoplay", !t.paused) }

    private fun JsonObjectBuilder.timer(t: IslandTimer, now: Long) = putJsonObject("timerInfo") { timerFields(t, now) }

    private fun JsonObjectBuilder.timerFields(t: IslandTimer, now: Long) {
        put("timerType", if (t.paused) PAUSED else RUNNING)
        put("timerWhen", t.endsAt)
        put("timerSystemCurrent", now)
        put("timerTotal", t.totalMs)
    }
}
