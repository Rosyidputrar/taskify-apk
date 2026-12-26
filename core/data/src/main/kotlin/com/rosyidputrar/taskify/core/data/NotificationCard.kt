package com.rosyidputrar.taskify.core.data

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Icon
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat

/** Satu jenis kartu: nama tab, warna modul (versi gelap), dan ikon di pil island. */
enum class CardKind(val tab: String, val color: Int, @DrawableRes val icon: Int) {
    Focus("Fokus", 0xFFFF9A7A.toInt(), R.drawable.ic_card_bell),
    Rest("Istirahat", 0xFF8FD4A4.toInt(), R.drawable.ic_card_coffee),
    Task("Tugas", 0xFFFF9A7A.toInt(), R.drawable.ic_card_bell),
    Money("Keuangan", 0xFF8FD4A4.toInt(), R.drawable.ic_card_money),
    Budget("Anggaran", 0xFF8FD4A4.toInt(), R.drawable.ic_card_money),
    /** Anggaran terlampaui: tidak lagi hijau. */
    BudgetOver("Anggaran", 0xFFF2A488.toInt(), R.drawable.ic_card_money),
    Journal("Jurnal", 0xFFD4A2E0.toInt(), R.drawable.ic_card_pen),
    Habit("Kebiasaan", 0xFFF0BE7A.toInt(), R.drawable.ic_card_track),
    /** Batas hampir habis atau terlewati: bukan centang, karena ini bukan keberhasilan. */
    Limit("Kebiasaan", 0xFFF2A488.toInt(), R.drawable.ic_card_later),
    Today("Hari ini", 0xFF8FD0DF.toInt(), R.drawable.ic_card_sun),
    Review("Review", 0xFFC5D27A.toInt(), R.drawable.ic_card_chart),
    Agents("Agen AI", 0xFF8FD0DF.toInt(), R.drawable.ic_card_spark),
    Upload("Berkas", 0xFFE3B07C.toInt(), R.drawable.ic_card_up),
    Download("Berkas", 0xFFE3B07C.toInt(), R.drawable.ic_card_down),
    FileDone("Berkas", 0xFF8FD4A4.toInt(), R.drawable.ic_card_check),
    Backup("Backup", 0xFFF2B8B5.toInt(), R.drawable.ic_card_cloud),
}

/** Seberapa menonjol kartunya di island. */
enum class CardAttention {
    /** Hanya pil kecil, tidak pernah membuka sendiri. Untuk kanal senyap (jurnal, batas kebiasaan, catatan otomatis). */
    Quiet,
    /** Membuka sebentar, kecuali "Jangan Ganggu" menyala. */
    Normal,
    /** Selalu membuka: akhir fase Fokus, yang justru sering terjadi saat "Jangan Ganggu" dinyalakan Mode Fokus. */
    Always,
}

class CardAction(val label: String, @DrawableRes val icon: Int, val intent: PendingIntent)

/** @param endsAt epoch ms selesai bila tidak dijeda (lagi). */
data class CardTimer(val endsAt: Long, val totalMs: Long, val paused: Boolean) {
    fun left(now: Long) = (endsAt - now).coerceAtLeast(0)
}

/**
 * Isi kartu notifikasi.
 * @param big angka atau kata utama; diganti hitung mundur bila ada [timer].
 * @param percent bilah progres (dan isi cincin anggaran).
 * @param pill teks pendek di island kecil. @param publicTitle tampil di Always-On Display: jangan memuat isi pribadi.
 * @param ongoing sedang berjalan (Fokus, transfer); selain itu pemberitahuan sekali tampil.
 */
data class NotificationCard(
    val kind: CardKind, val title: String, val text: String = "", val big: String? = null, val timer: CardTimer? = null, val percent: Int? = null,
    val actions: List<CardAction> = emptyList(), val pill: String = kind.tab, val publicTitle: String = kind.tab, val ongoing: Boolean = false,
    val attention: CardAttention = CardAttention.Normal,
) {
    companion object {
        /** Pengganti isi saat "Sembunyikan isi notifikasi" menyala, supaya kartunya tidak terlihat rusak atau kosong. */
        const val HIDDEN = "Isi disembunyikan. Ketuk untuk melihatnya di Taskify."
    }

    internal fun art(now: Long): CardArt = when (kind) {
        CardKind.Focus -> CardArt.candle(kind.color, timer?.let { if (it.totalMs > 0) it.left(now) / it.totalMs.toFloat() else 0f } ?: 1f, lit = timer?.paused != true)
        CardKind.Rest -> CardArt.tea(kind.color)
        CardKind.Task -> CardArt.bell(kind.color)
        CardKind.Money -> CardArt.receipt(kind.color)
        CardKind.Budget, CardKind.BudgetOver -> CardArt.gauge(kind.color, percent ?: 0)
        CardKind.Journal -> CardArt.journal(kind.color)
        CardKind.Habit -> CardArt.habit(kind.color)
        CardKind.Limit -> CardArt.limit(kind.color, percent ?: 100)
        CardKind.Today -> CardArt.sun(kind.color)
        CardKind.Review -> CardArt.chart(kind.color)
        CardKind.Agents -> CardArt.spark(kind.color)
        CardKind.Upload -> CardArt.sheet(kind.color, up = true)
        CardKind.Download -> CardArt.sheet(kind.color, up = false)
        CardKind.FileDone -> CardArt.sheetDone(kind.color)
        CardKind.Backup -> CardArt.cloud(kind.color)
    }
}

/**
 * Menggambar [NotificationCard]. Di HP Xiaomi dengan HyperIsland kartunya tampil di island, panel, dan layar kunci
 * (resep "tes 6" aplikasi uji `island/lab`); di HP lain menjadi isi notifikasi yang dibuka, dengan bingkai Android.
 */
object NotificationCards {
    private const val INK = 0xFF141414.toInt()
    private const val PAPER = 0xFFECE5D8.toInt()
    private const val QUIET = 0xFF272E35.toInt()
    private const val MAX_TITLE = 80
    private const val MAX_TEXT = 400

    /** [builder] sudah berisi judul, teks, kanal, dan tombol, TANPA gaya atau grup: keduanya membuat island tidak tampil. */
    fun build(context: Context, builder: NotificationCompat.Builder, card: NotificationCard, now: Long = System.currentTimeMillis()): Notification {
        if (HyperIsland.ready(context)) return attach(context, builder.build(), card, now)
        // Tombolnya dari Android: ikut tampil di jam tangan dan mematuhi kunci layar.
        // Kartunya sudah punya bilah atau gambar progres sendiri.
        return builder.setProgress(0, 0, false).setStyle(NotificationCompat.DecoratedCustomViewStyle()).setCustomBigContentView(view(context, card, now, withActions = false)).build()
    }

    /** Menempelkan data HyperIsland ke notifikasi polos. */
    fun attach(context: Context, notification: Notification, card: NotificationCard, now: Long = System.currentTimeMillis()): Notification =
        HyperIsland.attach(notification, card, icon(context, card), view(context, card, now, withActions = true), now, opens = HyperIsland.opens(context, card))

    fun view(context: Context, card: NotificationCard, now: Long, withActions: Boolean): RemoteViews {
        val art = card.art(now)
        val moving = art.moves && card.timer?.paused != true
        val v = RemoteViews(context.packageName, if (moving) R.layout.notification_card_moving else R.layout.notification_card_still)
        v.setImageViewBitmap(R.id.card_art, art.background(withFrame = !moving))
        if (moving) {
            val density = context.resources.displayMetrics.density
            v.setViewPadding(R.id.card_moving_box, (art.left * density).toInt(), (art.top * density).toInt(), 0, 0)
            listOf(R.id.card_frame_1, R.id.card_frame_2, R.id.card_frame_3, R.id.card_frame_4).forEachIndexed { i, id -> v.setImageViewBitmap(id, art.frame(i)) }
        }
        v.setTextViewText(R.id.card_tab, card.kind.tab.uppercase())
        v.setInt(R.id.card_tab_shape, "setColorFilter", card.kind.color)
        v.setTextViewText(R.id.card_title, card.title.take(MAX_TITLE))
        v.setTextViewText(R.id.card_text, card.text.take(MAX_TEXT))
        v.show(R.id.card_text, card.text.isNotEmpty())
        val actions = if (withActions) card.actions.take(3) else emptyList()
        val headline = card.timer != null || card.big != null
        v.setInt(R.id.card_title, "setMaxLines", if (headline) 1 else 2)
        v.setInt(R.id.card_text, "setMaxLines", (if (headline) 2 else 5) + if (actions.isEmpty()) 2 else 0)
        v.show(R.id.card_clock, card.timer != null)
        card.timer?.let {
            v.setChronometerCountDown(R.id.card_clock, true)
            v.setChronometer(R.id.card_clock, SystemClock.elapsedRealtime() + it.endsAt - now, null, !it.paused)
        }
        v.show(R.id.card_big, card.timer == null && card.big != null)
        card.big?.let { v.setTextViewText(R.id.card_big, it) }
        v.show(R.id.card_bar, card.percent != null)
        card.percent?.let { v.setImageViewBitmap(R.id.card_bar, bar(it, card.kind.color)) }
        v.show(R.id.card_actions, actions.isNotEmpty())
        SLOTS.forEachIndexed { i, slot -> v.action(slot, actions.getOrNull(i), primary = i == 0, card.kind.color) }
        return v
    }

    private class Slot(val root: Int, val shape: Int, val icon: Int, val text: Int)
    private val SLOTS = listOf(
        Slot(R.id.card_action_1, R.id.card_action_1_shape, R.id.card_action_1_icon, R.id.card_action_1_text),
        Slot(R.id.card_action_2, R.id.card_action_2_shape, R.id.card_action_2_icon, R.id.card_action_2_text),
        Slot(R.id.card_action_3, R.id.card_action_3_shape, R.id.card_action_3_icon, R.id.card_action_3_text),
    )

    private fun RemoteViews.action(slot: Slot, action: CardAction?, primary: Boolean, color: Int) {
        show(slot.root, action != null)
        if (action == null) return
        val on = if (primary) INK else PAPER
        setInt(slot.shape, "setColorFilter", if (primary) color else QUIET)
        setImageViewResource(slot.icon, action.icon)
        setInt(slot.icon, "setColorFilter", on)
        setTextViewText(slot.text, action.label)
        setTextColor(slot.text, on)
        setContentDescription(slot.root, action.label)
        setOnClickPendingIntent(slot.root, action.intent)
    }

    private fun RemoteViews.show(id: Int, on: Boolean) = setViewVisibility(id, if (on) View.VISIBLE else View.GONE)

    private fun bar(percent: Int, color: Int): Bitmap = Bitmap.createBitmap(464, 16, Bitmap.Config.ARGB_8888).also { b ->
        val pen = Pen(Canvas(b))
        pen.rect(0f, 0f, 464f, 16f, 0xFF3A4148.toInt(), 8f)
        if (percent > 0) pen.rect(0f, 0f, (464f * percent.coerceAtMost(100) / 100).coerceAtLeast(16f), 16f, color, 8f)
    }

    /** Ikon pil sebagai gambar jadi: SystemUI tidak menjamin warna ikon vektor dipakai. Fokus memakai apinya sendiri. */
    private fun icon(context: Context, card: NotificationCard): Icon {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (card.kind == CardKind.Focus && card.timer?.paused != true) {
            canvas.scale(2.4f, 2.4f)
            Pen(canvas).flame(20f, 38f, 1f, 1f, 0f)
        } else {
            val res = if (card.timer?.paused == true) R.drawable.ic_card_pause else card.kind.icon
            context.getDrawable(res)?.mutate()?.apply { setTint(card.kind.color); setTintMode(PorterDuff.Mode.SRC_IN); setBounds(8, 8, size - 8, size - 8); draw(canvas) }
        }
        return Icon.createWithBitmap(bitmap)
    }

    internal fun hex(color: Int) = "#%06X".format(color and 0xFFFFFF)
}
