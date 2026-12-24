package com.rosyidputrar.taskify.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.rosyidputrar.taskify.MainActivity
import com.rosyidputrar.taskify.R
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt
import com.rosyidputrar.taskify.core.designsystem.R as DesignR

/**
 * Bahasa visual widget (rancangan Figma "Taskify Android – Widget"): kertas & tinta, tab indeks berwarna modul yang
 * menempel di sudut, dan angka penting berhuruf serif. Mengikuti terang/gelap sistem, seperti launcher-nya.
 */
object WidgetColors {
    private fun pair(day: Long, night: Long) = ColorProvider(day = Color(day), night = Color(night))
    val card = pair(0xFFF6F1E8, 0xFF1A1F24)
    val panel = pair(0xFFEEE7DB, 0xFF272E35)
    val line = pair(0xFFD3CABA, 0xFF3A4148)
    val ink = pair(0xFF1F1C17, 0xFFECE5D8)
    val soft = pair(0xFF5A5348, 0xFFB9B1A3)
    val onAccent = pair(0xFFFFFFFF, 0xFF141414)
    val error = pair(0xFFB3261E, 0xFFF2B8B5)
    fun of(module: TaskifyModule): ColorProvider = ColorProvider(day = module.light, night = module.dark)
}

/** Jenis huruf merek. Widget Android hanya mengenal huruf sistem, jadi teksnya digambar dulu. */
enum class InkFont(internal val res: Int) { Serif(DesignR.font.fraunces_semibold), Label(DesignR.font.instrument_sans_bold) }

/**
 * Gambar putih berisi teks atau cincin; warnanya diberikan lewat `tint`, jadi satu gambar cocok untuk terang & gelap.
 * Ukuran huruf memakai dp, bukan sp: ruang widget tetap, dan teks isi di sekitarnya sudah mengikuti ukuran huruf HP.
 */
internal object WidgetInk {
    private val faces = mutableMapOf<InkFont, Typeface>()
    private fun face(context: Context, font: InkFont) = synchronized(faces) {
        faces.getOrPut(font) { runCatching { ResourcesCompat.getFont(context, font.res) }.getOrNull() ?: Typeface.create(Typeface.SERIF, Typeface.BOLD) }
    }

    fun text(context: Context, text: String, font: InkFont, sizeDp: Float, maxWidthDp: Float?, spacing: Float, shrink: Boolean = false): Bitmap {
        val density = context.resources.displayMetrics.density
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = face(context, font); textSize = sizeDp * density; letterSpacing = spacing; color = android.graphics.Color.WHITE
        }
        if (shrink && maxWidthDp != null) paint.measureText(text).let { if (it > maxWidthDp * density) paint.textSize *= maxWidthDp * density / it * 0.98f }
        val shown = maxWidthDp?.let { TextUtils.ellipsize(text, paint, it * density, TextUtils.TruncateAt.END).toString() } ?: text
        val metrics = paint.fontMetrics
        val bitmap = Bitmap.createBitmap(ceil(paint.measureText(shown)).toInt().coerceAtLeast(1), ceil(metrics.descent - metrics.ascent).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bitmap.density = context.resources.displayMetrics.densityDpi
        Canvas(bitmap).drawText(shown, 0f, -metrics.ascent, paint)
        return bitmap
    }

    fun ring(context: Context, sizeDp: Float, strokeDp: Float, fraction: Float): Bitmap {
        val density = context.resources.displayMetrics.density
        val px = (sizeDp * density).roundToInt().coerceAtLeast(1)
        val stroke = strokeDp * density
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = if (fraction < 1f) Paint.Cap.ROUND else Paint.Cap.BUTT; color = android.graphics.Color.WHITE }
        if (fraction > 0f) Canvas(bitmap).drawArc(RectF(stroke / 2, stroke / 2, px - stroke / 2, px - stroke / 2), -90f, 360f * fraction.coerceAtMost(1f), false, paint)
        return bitmap
    }
}

/** @param shrink huruf mengecil sampai muat, bukan dipotong "…": angka yang terpotong menyesatkan. */
@Composable
internal fun Ink(text: String, sizeDp: Float, color: ColorProvider, modifier: GlanceModifier = GlanceModifier, font: InkFont = InkFont.Serif, maxWidth: Dp? = null, spacing: Float = -0.01f, shrink: Boolean = false) {
    val context = LocalContext.current
    val bitmap = WidgetInk.text(context, text, font, sizeDp, maxWidth?.value, spacing, shrink)
    val density = context.resources.displayMetrics.density
    Image(ImageProvider(bitmap), contentDescription = text, colorFilter = ColorFilter.tint(color), modifier = modifier.size((bitmap.width / density).dp, (bitmap.height / density).dp))
}

@Composable
internal fun Ring(size: Dp, stroke: Dp, fraction: Float, color: ColorProvider) =
    Image(ImageProvider(WidgetInk.ring(LocalContext.current, size.value, stroke.value, fraction)), null, GlanceModifier.size(size), colorFilter = ColorFilter.tint(color))

internal fun GlanceModifier.shape(drawable: Int, color: ColorProvider) = background(ImageProvider(drawable), colorFilter = ColorFilter.tint(color))

/** Latar bersama. Bentuknya dari drawable, bukan `cornerRadius` saja: Android 11 ke bawah mengabaikan yang itu. */
@Composable
private fun card(onClick: Action) = GlanceModifier.fillMaxSize().appWidgetBackground().shape(R.drawable.widget_card, WidgetColors.card).cornerRadius(24.dp).clickable(onClick)

/** Membuka pemilih isi widget ini; null = widgetnya tidak punya pilihan. */
internal val LocalWidgetPick = staticCompositionLocalOf<Action?> { null }

/** Kartu dengan tab indeks. [onClick] berlaku di area yang tidak punya aksi sendiri. */
@Composable
internal fun IndexWidget(module: TaskifyModule, label: String, onClick: Action, content: @Composable ColumnScope.() -> Unit) = Box(card(onClick)) {
    Column(GlanceModifier.fillMaxSize()) {
        Box(GlanceModifier.shape(R.drawable.widget_tab, WidgetColors.of(module)).padding(start = 18.dp, end = 14.dp, top = 8.dp, bottom = 7.dp)) {
            Ink(label.uppercase(), 10.5f, WidgetColors.onAccent, font = InkFont.Label, spacing = 0.12f)
        }
        Column(GlanceModifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 14.dp), content = content)
    }
    val pick = LocalWidgetPick.current
    if (pick != null) Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        Box(GlanceModifier.size(48.dp, 40.dp).clickable(pick).padding(end = if (LocalSize.current.width < 150.dp) 6.dp else 14.dp).semantics { contentDescription = "Pilih isi widget" }, contentAlignment = Alignment.CenterEnd) {
            Glyph(R.drawable.ic_widget_tune, 18.dp, WidgetColors.soft)
        }
    }
}

/** Kartu setinggi satu baris, tanpa tab. */
@Composable
internal fun BarWidget(onClick: Action, content: @Composable androidx.glance.layout.RowScope.() -> Unit) =
    Row(card(onClick).padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically, content = content)

@Composable
internal fun Body(text: String, modifier: GlanceModifier = GlanceModifier, color: ColorProvider = WidgetColors.ink, lines: Int = 1, strong: Boolean = false) =
    Text(text, modifier, TextStyle(color = color, fontSize = 14.sp, fontWeight = if (strong) FontWeight.Medium else FontWeight.Normal), maxLines = lines)

@Composable
internal fun Small(text: String, modifier: GlanceModifier = GlanceModifier, color: ColorProvider = WidgetColors.soft, lines: Int = 1) =
    Text(text, modifier, TextStyle(color = color, fontSize = 12.sp), maxLines = lines)

@Composable
internal fun Glyph(icon: Int, size: Dp, color: ColorProvider, description: String? = null) =
    Image(ImageProvider(icon), description, GlanceModifier.size(size), colorFilter = ColorFilter.tint(color))

/** Tombol bulat 48dp: batas nyaman untuk disentuh. */
@Composable
internal fun RoundButton(icon: Int, description: String, color: ColorProvider, onClick: Action) =
    Box(GlanceModifier.size(48.dp).shape(R.drawable.widget_circle, color).clickable(onClick).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Glyph(icon, 22.dp, WidgetColors.onAccent)
    }

/** Judul + penjelasan untuk keadaan kosong, terkunci, dan galat. */
@Composable
internal fun Notice(title: String, detail: String, icon: Int? = null, module: TaskifyModule = TaskifyModule.Home) = Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
    if (icon != null) { Glyph(icon, 22.dp, WidgetColors.of(module)); Spacer(GlanceModifier.height(4.dp)) }
    Body(title, lines = 2, strong = true)
    Small(detail, lines = 3)
}

@Composable
internal fun HairLine() = Spacer(GlanceModifier.width(1.dp).height(84.dp).background(WidgetColors.line))

/** Bilah anggaran: dua gambar bertumpuk, karena widget tidak punya lebar pecahan. */
@Composable
internal fun Meter(width: Dp, fraction: Float, color: ColorProvider) = Box(GlanceModifier.width(width).height(10.dp)) {
    Spacer(GlanceModifier.width(width).height(10.dp).shape(R.drawable.widget_cell, WidgetColors.panel))
    if (fraction > 0f) Spacer(GlanceModifier.width((width.value * min(fraction, 1f)).coerceAtLeast(10f).dp).height(10.dp).shape(R.drawable.widget_cell, color))
}

/** Tujuan ketukan. `data` membuat tiap intent berbeda; tanpa itu Android menyamakannya dan membuka layar yang salah. */
object WidgetIntents {
    private fun main(context: Context, action: String?, key: String) =
        Intent(context, MainActivity::class.java).setAction(action).setData(Uri.parse("taskify-widget://$key")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun app(context: Context) = actionStartActivity(main(context, Intent.ACTION_MAIN, "app"))
    fun pick(context: Context, widgetId: Int) = actionStartActivity(pickIntent(context, widgetId))
    fun pickIntent(context: Context, widgetId: Int): Intent = Intent(context, WidgetPickActivity::class.java)
        .setData(Uri.parse("taskify-widget://pick/$widgetId")).putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    fun action(context: Context, action: String) = actionStartActivity(main(context, action, "action/$action"))
    fun module(context: Context, module: TaskifyModule) =
        actionStartActivity(main(context, ModuleShortcuts.ACTION_OPEN_MODULE, "module/${module.name}").putExtra(ModuleShortcuts.EXTRA_MODULE, module.name))
    fun entity(context: Context, type: com.rosyidputrar.taskify.core.domain.files.EntityType, id: String) =
        actionStartActivity(main(context, EntityShortcuts.ACTION_OPEN_ENTITY, "entity/$id").putExtra(EntityShortcuts.EXTRA_TYPE, type.value).putExtra(EntityShortcuts.EXTRA_ID, id))
    fun journal(context: Context, mood: Int?) =
        actionStartActivity(main(context, MainActivity.ACTION_JOURNAL, "journal/${mood ?: 0}").apply { if (mood != null) putExtra(MainActivity.EXTRA_MOOD, mood) })
}
