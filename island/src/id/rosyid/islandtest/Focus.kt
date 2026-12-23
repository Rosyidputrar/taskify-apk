package id.rosyid.islandtest

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject

/**
 * Xiaomi HyperOS focus-notification (Hyper Island) payload builder.
 * Structure reverse-engineered from Xiaomi Clock 17.45.0 timer notification.
 */
object Focus {

    /** Asks SystemUI whether this package may show focus/island UI. */
    fun canShowFocus(context: Context): Boolean? {
        return try {
            val uri = Uri.parse("content://miui.statusbar.notification.public")
            val extras = Bundle().apply { putString("package_name", context.packageName) }
            val result = context.contentResolver.call(uri, "canShowFocus", context.packageName, extras)
            result?.let {
                when {
                    it.containsKey("canShowFocus") -> it.getBoolean("canShowFocus")
                    it.containsKey("result") -> it.getBoolean("result")
                    else -> null
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    fun islandFeatureProp(): String? {
        return try {
            val clazz = Class.forName("android.os.SystemProperties")
            val get = clazz.getMethod("get", String::class.java, String::class.java)
            (get.invoke(null, "persist.sys.feature.island", "") as String).ifBlank { null }
        } catch (e: Exception) {
            null
        }
    }

    private fun timerInfo(running: Boolean, endMillis: Long, totalMillis: Long): JSONObject {
        val now = System.currentTimeMillis()
        return JSONObject().apply {
            put("timerType", if (running) -1 else -2)
            put("timerWhen", endMillis + 900)
            put("timerSystemCurrent", now)
            put("timerTotal", totalMillis)
        }
    }

    /**
     * Timer payload, same shape as Xiaomi Clock:
     * scene=timer, business=countdown, hourglass island, progress-ring action.
     */
    fun timerParam(running: Boolean, endMillis: Long, totalMillis: Long, remainMillis: Long): String {
        val info = timerInfo(running, endMillis, totalMillis)
        val progress = if (totalMillis > 0) (remainMillis * 100 / totalMillis).toInt().coerceIn(0, 100) else 0
        val paramV2 = JSONObject().apply {
            put("protocol", 1)
            put("updatable", true)
            put("enableFloat", false)
            put("aodTitle", if (running) "Timer berjalan" else "Timer dijeda")
            put("aodPic", "miui.focus.pic_ticker")
            put("business", "countdown")
            put("islandFirstFloat", true)
            put("highlightInfo", JSONObject().apply {
                put("timerInfo", info)
                put("subContent", "Timer")
                put("colorSubContent", "#3482FF")
                put("colorSubContentDark", "#277AF7")
                put("picFunction", "miui.focus.pic_timer")
            })
            put("actions", JSONArray().apply {
                put(JSONObject().apply {
                    put("type", 1)
                    put("progressInfo", JSONObject().apply {
                        put("progress", progress)
                        put("colorProgress", "#3482FF")
                        put("colorProgressDark", "#4788FF")
                        put("colorProgressEnd", "#1A000000")
                        put("colorProgressEndDark", "#29FFFFFF")
                        put("isAutoProgress", running)
                        put("isCCW", true)
                    })
                    put("action", "miui.focus.action_1")
                })
                put(JSONObject().apply { put("action", "miui.focus.action_2") })
            })
            put("param_island", JSONObject().apply {
                put("islandProperty", 1)
                put("islandOrder", true)
                put("expandedTime", 60)
                put("islandTimeout", 43200)
                put("bigIslandArea", JSONObject().apply {
                    put("imageTextInfoLeft", JSONObject().apply {
                        put("type", 1)
                        put("picInfo", JSONObject().apply {
                            put("type", 2)
                            put("pic", "hourglass")
                            put("autoplay", running)
                        })
                    })
                    put("sameWidthDigitInfo", JSONObject().apply { put("timerInfo", info) })
                })
                put("smallIslandArea", JSONObject().apply {
                    put("picInfo", JSONObject().apply {
                        put("type", 2)
                        put("pic", "hourglass")
                        put("autoplay", running)
                    })
                })
            })
            put("animTextInfo", JSONObject().apply {
                put("timerInfo", info)
                put("content", "Timer")
                put("colorContent", "#99000000")
                put("colorContentDark", "#80FFFFFF")
                put("animIconInfo", JSONObject().apply {
                    put("type", 2)
                    put("src", "hourglass_big")
                    put("autoplay", running)
                })
            })
        }
        return JSONObject().apply {
            put("protocol", 1)
            put("scene", "timer")
            put("ticker", "Timer")
            put("content", if (running) "Timer berjalan" else "Timer dijeda")
            put("timerType", if (running) -1 else -2)
            put("timerWhen", endMillis + 900)
            put("timerSystemCurrent", System.currentTimeMillis())
            put("timerTotal", totalMillis)
            put("enableFloat", false)
            put("updatable", true)
            put("param_v2", paramV2)
        }.toString()
    }

    /**
     * Radio/music payload: generic highlight + island with cover pic slot.
     * MediaSession/MediaStyle on the notification itself stays the fallback
     * that SystemUI can lift into the island on its own.
     */
    fun radioParam(title: String, subtitle: String, playing: Boolean): String {
        val paramV2 = JSONObject().apply {
            put("protocol", 1)
            put("updatable", true)
            put("enableFloat", false)
            put("aodTitle", title)
            put("aodPic", "miui.focus.pic_cover")
            put("business", "media")
            put("islandFirstFloat", true)
            put("highlightInfo", JSONObject().apply {
                put("title", title)
                put("subContent", subtitle)
                put("colorSubContent", "#3482FF")
                put("colorSubContentDark", "#277AF7")
                put("picFunction", "miui.focus.pic_cover")
            })
            put("actions", JSONArray().apply {
                put(JSONObject().apply { put("action", "miui.focus.action_1") })
                put(JSONObject().apply { put("action", "miui.focus.action_2") })
            })
            put("param_island", JSONObject().apply {
                put("islandProperty", 1)
                put("islandOrder", true)
                put("expandedTime", 60)
                put("islandTimeout", 43200)
                put("bigIslandArea", JSONObject().apply {
                    put("imageTextInfoLeft", JSONObject().apply {
                        put("type", 1)
                        put("picInfo", JSONObject().apply {
                            put("type", 1)
                            put("pic", "miui.focus.pic_cover")
                        })
                        put("textInfo", JSONObject().apply {
                            put("title", title)
                            put("content", subtitle)
                        })
                    })
                    put("imageTextInfoRight", JSONObject().apply {
                        put("type", 2)
                        put("picInfo", JSONObject().apply {
                            put("type", 2)
                            put("pic", if (playing) "music_wave" else "music_note")
                            put("autoplay", playing)
                        })
                    })
                })
                put("smallIslandArea", JSONObject().apply {
                    put("picInfo", JSONObject().apply {
                        put("type", 1)
                        put("pic", "miui.focus.pic_cover")
                    })
                })
            })
        }
        return JSONObject().apply {
            put("protocol", 1)
            put("scene", "media")
            put("ticker", title)
            put("content", subtitle)
            put("enableFloat", false)
            put("updatable", true)
            put("param_v2", paramV2)
        }.toString()
    }

    /**
     * AI agent working payload: highlight title + current step, progress-ring
     * action, island with agent pic left and percent right, animated step text.
     */
    fun agentParam(taskTitle: String, stepText: String, progress: Int, running: Boolean): String {
        val pct = progress.coerceIn(0, 100)
        val paramV2 = JSONObject().apply {
            put("protocol", 1)
            put("updatable", true)
            put("enableFloat", false)
            put("aodTitle", taskTitle)
            put("aodPic", "miui.focus.pic_agent")
            put("business", "progress")
            put("islandFirstFloat", true)
            put("highlightInfo", JSONObject().apply {
                put("title", taskTitle)
                put("subContent", stepText)
                put("colorSubContent", "#3482FF")
                put("colorSubContentDark", "#277AF7")
                put("picFunction", "miui.focus.pic_agent")
            })
            put("actions", JSONArray().apply {
                put(JSONObject().apply {
                    put("type", 1)
                    put("progressInfo", JSONObject().apply {
                        put("progress", pct)
                        put("colorProgress", "#3482FF")
                        put("colorProgressDark", "#4788FF")
                        put("colorProgressEnd", "#1A000000")
                        put("colorProgressEndDark", "#29FFFFFF")
                        put("isAutoProgress", false)
                        put("isCCW", false)
                    })
                    put("action", "miui.focus.action_1")
                })
                put(JSONObject().apply { put("action", "miui.focus.action_2") })
            })
            put("param_island", JSONObject().apply {
                put("islandProperty", 1)
                put("islandOrder", true)
                put("expandedTime", 60)
                put("islandTimeout", 43200)
                put("bigIslandArea", JSONObject().apply {
                    put("imageTextInfoLeft", JSONObject().apply {
                        put("type", 1)
                        put("picInfo", JSONObject().apply {
                            put("type", 1)
                            put("pic", "miui.focus.pic_agent")
                        })
                        put("textInfo", JSONObject().apply {
                            put("title", taskTitle)
                            put("content", stepText)
                        })
                    })
                    put("textInfoRight", JSONObject().apply {
                        put("title", "$pct%")
                        put("content", if (running) "Bekerja" else "Dijeda")
                    })
                })
                put("smallIslandArea", JSONObject().apply {
                    put("picInfo", JSONObject().apply {
                        put("type", 1)
                        put("pic", "miui.focus.pic_agent")
                    })
                })
            })
            put("animTextInfo", JSONObject().apply {
                put("content", stepText)
                put("colorContent", "#99000000")
                put("colorContentDark", "#80FFFFFF")
                put("animIconInfo", JSONObject().apply {
                    put("type", 1)
                    put("src", "miui.focus.pic_agent")
                    put("autoplay", running)
                })
            })
        }
        return JSONObject().apply {
            put("protocol", 1)
            put("scene", "progress")
            put("ticker", taskTitle)
            put("content", stepText)
            put("enableFloat", false)
            put("updatable", true)
            put("param_v2", paramV2)
        }.toString()
    }

    /** Attaches miui.focus.* extras to a built notification. */
    fun attach(
        context: Context,
        notification: Notification,
        paramJson: String,
        action1: Notification.Action,
        action2: Notification.Action,
        pics: Map<String, Int>,
    ): Notification {
        val actions = Bundle().apply {
            putParcelable("miui.focus.action_1", action1)
            putParcelable("miui.focus.action_2", action2)
        }
        val picBundle = Bundle().apply {
            for ((key, resId) in pics) {
                putParcelable(key, Icon.createWithResource(context, resId))
            }
        }
        notification.extras.apply {
            putBoolean("miui.showAction", true)
            putString("miui.focus.param", paramJson)
            putBundle("miui.focus.actions", actions)
            putBundle("miui.focus.pics", picBundle)
        }
        return notification
    }

    fun action(context: Context, iconRes: Int, title: String, iconName: String, pendingIntent: android.app.PendingIntent): Notification.Action {
        return Notification.Action.Builder(
            Icon.createWithResource(context, iconRes), title, pendingIntent,
        ).addExtras(Bundle().apply { putString("icon_name", iconName) }).build()
    }
}
