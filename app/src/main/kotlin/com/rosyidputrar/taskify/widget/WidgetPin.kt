package com.rosyidputrar.taskify.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import org.koin.core.context.GlobalContext

/** Memasang widget dari dalam aplikasi. Launcher menampilkan konfirmasinya sendiri. */
object WidgetPin {
    fun supported(context: Context): Boolean = runCatching { AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported }.getOrDefault(false)

    /** @param item isi yang dipilih; dicatat setelah launcher memberi tahu id widget barunya. @return false = launcher menolak. */
    fun request(context: Context, kind: WidgetKind, item: String? = null): Boolean = runCatching {
        val done = Intent(context, WidgetPinnedReceiver::class.java).setData(Uri.parse("taskify-widget://pinned/${kind.name}")).putExtra(EXTRA_ITEM, item)
        // Harus bisa diisi sistem: id widget baru ditambahkan ke intent ini. Tujuannya tetap, jadi tidak bisa dialihkan.
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val callback = PendingIntent.getBroadcast(context, 0, done, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
        AppWidgetManager.getInstance(context).requestPinAppWidget(ComponentName(context, kind.receiver), null, callback)
    }.getOrDefault(false)

    internal const val EXTRA_ITEM = "item"
}

class WidgetPinnedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val item = intent.getStringExtra(WidgetPin.EXTRA_ITEM)
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID && !item.isNullOrEmpty()) GlobalContext.getOrNull()?.getOrNull<WidgetPrefs>()?.pick(id, item)
        WidgetUpdater.recheck()
    }
}
