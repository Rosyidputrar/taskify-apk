package com.rosyidputrar.taskify.widget

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.rosyidputrar.taskify.MainActivity
import com.rosyidputrar.taskify.R

/**
 * Pintasan "Scan struk": muncul saat ikon Taskify ditekan lama (shortcut statis `scan_receipt`
 * di shortcuts.xml) dan bisa dipasang langsung sebagai ikon di layar utama HP.
 */
object ReceiptShortcuts {
    /** Sama dengan id shortcut statis → launcher memperlakukan ikon terpasang sebagai shortcut yang sama. */
    const val ID = "scan_receipt"

    fun intent(context: Context): Intent =
        Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_SCAN_RECEIPT)

    /** Launcher mendukung permintaan pasang ikon (Android 8+ dengan launcher yang mendukung). */
    fun canPin(context: Context): Boolean = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    /** Minta launcher memasang ikon "Scan struk"; launcher menampilkan dialog konfirmasinya sendiri. */
    fun pin(context: Context): Boolean = runCatching {
        val info = ShortcutInfoCompat.Builder(context, ID)
            .setShortLabel(context.getString(R.string.shortcut_receipt_short))
            .setLongLabel(context.getString(R.string.shortcut_receipt_long))
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_receipt))
            .setIntent(intent(context))
            .build()
        ShortcutManagerCompat.requestPinShortcut(context, info, null)
    }.getOrDefault(false)
}
