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
    /** Layak dicoba. [allowed] false tetap dicoba: menurut panduan Xiaomi yang tampil lalu notifikasi biasa. */
    val worthTrying: Boolean get() = xiaomi && (island || protocol >= 2)
    /** Benar-benar akan tampil, jadi tidak perlu Live Update (kapsul kembar). */
    val ready: Boolean get() = worthTrying && allowed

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

/** Tombol di dalam island. [key] unik per notifikasi. */
class IslandAction(val key: String, val title: String, val intent: PendingIntent)

/**
 * Isi island untuk satu hitung mundur.
 * @param endsAt epoch ms; null = dijeda, lalu [frozen] ("12:30") yang ditampilkan.
 */
class IslandTimer(
    val title: String, val publicTitle: String, val content: String, val endsAt: Long?, val frozen: String, val color: String, val timeoutSeconds: Int, val actions: List<IslandAction>,
)

/**
 * Data HyperIsland yang ditempel ke notifikasi biasa (`miui.focus.param`). Perangkat yang tidak
 * mengenalnya mengabaikannya. Kerangkanya dari panduan resmi (dev.mi.com pId=2131); bagian `timerInfo`
 * tidak dijelaskan di sana dan mengikuti HyperIsland-ToolKit (Apache-2.0, D4vidDf).
 */
object HyperIsland {
    const val PARAM = "miui.focus.param"
    private const val PIC = "miui.focus.pic_taskify"
    private const val ACTION = "miui.focus.action_"
    /** timerType: hitung mundur menuju timerWhen. */
    private const val COUNT_DOWN = -1

    fun extras(context: Context, icon: Int, timer: IslandTimer, now: Long): Bundle = Bundle().apply {
        val image = Icon.createWithResource(context, icon)
        putString(PARAM, json(timer, now).toString())
        putBundle("miui.focus.pics", Bundle().apply { putParcelable(PIC, image) })
        putBundle(
            "miui.focus.actions",
            Bundle().apply { timer.actions.forEach { putParcelable(ACTION + it.key, Notification.Action.Builder(image, it.title, it.intent).build()) } },
        )
    }

    fun json(t: IslandTimer, now: Long): JsonObject = buildJsonObject {
        putJsonObject("param_v2") {
            put("protocol", 3)
            put("business", "focus_timer")
            put("updatable", true)
            put("ticker", t.title)
            // Always-On Display terbaca siapa saja: jangan pernah memuat judul tugas.
            put("aodTitle", t.publicTitle)
            // Tidak melebar sendiri: Mode Fokus justru tidak boleh mengganggu.
            put("enableFloat", false)
            put("islandFirstFloat", false)
            put("isShowNotification", true)
            putJsonObject("param_island") {
                put("islandProperty", 1)
                put("islandTimeout", t.timeoutSeconds)
                put("highlightColor", t.color)
                putJsonObject("bigIslandArea") {
                    putJsonObject("imageTextInfoLeft") { put("type", 1); picture() }
                    putJsonObject("sameWidthDigitInfo") {
                        put("showHighlightColor", true)
                        if (t.endsAt != null) timer(t, now) else put("digit", t.frozen)
                    }
                }
                putJsonObject("smallIslandArea") { picture() }
            }
            putJsonObject("chatInfo") {
                put("type", 1)
                put("title", t.title)
                put("content", t.content)
                put("picProfile", PIC)
                if (t.endsAt != null) timer(t, now)
            }
            putJsonArray("actions") {
                t.actions.forEach { a -> addJsonObject { put("type", 2); put("action", ACTION + a.key); put("actionTitle", a.title) } }
            }
        }
    }

    private fun JsonObjectBuilder.picture() = putJsonObject("picInfo") { put("type", 1); put("pic", PIC) }

    private fun JsonObjectBuilder.timer(t: IslandTimer, now: Long) = putJsonObject("timerInfo") {
        put("timerType", COUNT_DOWN)
        put("timerWhen", t.endsAt!!)
        put("timerTotal", now)
        put("timerSystemCurrent", now)
    }
}
