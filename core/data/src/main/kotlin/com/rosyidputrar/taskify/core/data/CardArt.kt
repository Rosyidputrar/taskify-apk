package com.rosyidputrar.taskify.core.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.cos
import kotlin.math.sin

/**
 * Gambar kartu notifikasi, digambar langsung (rancangan Figma "Notifikasi & Island"). Bidangnya 108 x 172 dp.
 * [box] = bagian yang bergerak (kiri, atas, lebar, tinggi); hanya bagian itu yang dibuat empat bingkai supaya datanya kecil.
 */
internal class CardArt(private val still: Pen.() -> Unit, private val box: FloatArray? = null, private val move: Pen.(Int) -> Unit = {}) {
    val moves get() = box != null
    val left get() = box?.get(0) ?: 0f
    val top get() = box?.get(1) ?: 0f

    /** @param withFrame bingkai pertama ikut digambar, untuk kartu diam. */
    fun background(withFrame: Boolean): Bitmap = draw(0f, 0f, WIDTH, HEIGHT) { still(); if (withFrame) move(0) }
    fun frame(i: Int): Bitmap = box!!.let { (x, y, w, h) -> draw(x, y, w, h) { move(i) } }

    private fun draw(x: Float, y: Float, w: Float, h: Float, block: Pen.() -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap((w * SCALE).toInt(), (h * SCALE).toInt(), Bitmap.Config.ARGB_8888)
        bitmap.density = (160 * SCALE).toInt()
        val canvas = Canvas(bitmap)
        canvas.scale(SCALE, SCALE)
        canvas.translate(-x, -y)
        Pen(canvas).block()
        return bitmap
    }

    companion object {
        const val WIDTH = 108f
        const val HEIGHT = 172f
        const val FRAMES = 4
        private const val SCALE = 2f

        private const val PAPER = 0xFFEADFC6.toInt()
        private const val SHADE = 0xFFC9BA97.toInt()
        private const val SHINE = 0xCCFFF6E0.toInt()
        private const val SMOKE = 0xFFB9B1A3.toInt()
        private const val INK = 0xFF141414.toInt()
        private const val FLAME = 0xFFF59A4A.toInt()
        private const val GLOW = 0xFFFFE08A.toInt()
        private val SWING = floatArrayOf(0f, 1f, 0f, -1f)
        private val RISE = floatArrayOf(0f, 1f, 2f, 1f)

        /** @param left sisa waktu 0..1: tinggi lilin. @param lit false = dijeda, tinggal asap. */
        fun candle(color: Int, left: Float, lit: Boolean): CardArt {
            val height = 16 + 58 * left.coerceIn(0f, 1f)
            val top = 148 - height
            val body: Pen.() -> Unit = {
                if (lit) glow(54f, top - 18, 62f, FLAME)
                ring(92f, 151f, 8f, 4f, color)
                rect(35f, top, 38f, height, PAPER, 6f)
                rect(61f, top + 4, 12f, height - 4, SHADE, 4f)
                rect(38f, top + 4, 8f, minOf(24f, height - 6), SHINE, 4f)
                rect(52.5f, top - 8, 3f, 10f, SMOKE, 1.5f)
                rect(18f, 146f, 72f, 12f, color, 6f)
            }
            return if (lit) CardArt(body, floatArrayOf(36f, top - 50, 36f, 46f)) { i -> flame(54f, top - 5, floatArrayOf(1f, .92f, 1.08f, .97f)[i], floatArrayOf(1f, 1.12f, .9f, 1.06f)[i], floatArrayOf(0f, 5f, -4f, 3f)[i]) }
            else CardArt(body, floatArrayOf(38f, top - 56, 32f, 48f)) { i -> wave(54f, top - 12 - RISE[i] * 2, 34f, SMOKE, .7f - RISE[i] * .2f) }
        }

        fun tea(color: Int) = CardArt({
            ring(80f, 121f, 9.5f, 5f, color)
            path(color) { moveTo(22f, 100f); lineTo(80f, 100f); lineTo(80f, 124f); cubicTo(80f, 138f, 69f, 148f, 56f, 148f); lineTo(46f, 148f); cubicTo(33f, 148f, 22f, 138f, 22f, 124f); close() }
            rect(28f, 104f, 46f, 6f, FLAME, 3f)
            rect(12f, 152f, 78f, 8f, SHADE, 4f)
        }, floatArrayOf(26f, 48f, 50f, 50f)) { i -> for (k in 0..2) wave(35f + k * 16, 94f - (if (k == 1) 4 else 0) - RISE[(i + k) % FRAMES] * 2, 32f, SMOKE, .7f - RISE[(i + k) % FRAMES] * .2f) }

        /** Daftar tugas dengan lonceng yang berayun. */
        fun bell(color: Int) = CardArt({
            rect(22f, 74f, 56f, 76f, PAPER, 8f)
            for (k in 0..2) { ring(34f, 92f + k * 18, 4.5f, 2f, SHADE); rect(44f, 90.5f + k * 18, 26f - k * 5, 3f, SHADE, 1.5f) }
        }, floatArrayOf(48f, 44f, 48f, 48f)) { i ->
            spin(72f, 50f, SWING[i] * 11) {
                circle(72f, 80f, 4.5f, color)
                path(color) { moveTo(72f, 50f); cubicTo(83f, 50f, 85f, 60f, 85f, 68f); lineTo(89f, 77f); lineTo(55f, 77f); lineTo(59f, 68f); cubicTo(59f, 60f, 61f, 50f, 72f, 50f); close() }
                circle(72f, 50f, 3f, color)
            }
        }

        /** Struk dengan koin yang melompat. */
        fun receipt(color: Int) = CardArt({
            path(PAPER) { moveTo(26f, 62f); lineTo(76f, 62f); lineTo(76f, 146f); for (k in 0..4) { lineTo(71f - k * 10, 139f); lineTo(66f - k * 10, 146f) }; close() }
            for (k in 0..3) rect(35f, 76f + k * 13, if (k == 3) 18f else 32f, 3f, SHADE, 1.5f)
        }, floatArrayOf(56f, 104f, 44f, 50f)) { i -> coin(78f, 134f - RISE[i] * 4, color) }

        /** @param percent terpakai: isi cincin. */
        fun gauge(color: Int, percent: Int) = CardArt({
            ring(54f, 104f, 31f, 10f, 0xFF3A4148.toInt())
            arc(54f, 104f, 31f, 10f, color, percent.coerceIn(0, 100) / 100f)
        }, floatArrayOf(36f, 84f, 36f, 40f)) { i -> coin(54f, 104f - (RISE[i] - 1) * 2, color, 13f) }

        /** Jam pasir di dalam cincin batas; pasirnya jatuh. */
        fun limit(color: Int, percent: Int) = CardArt({
            ring(54f, 104f, 33f, 9f, 0xFF3A4148.toInt())
            arc(54f, 104f, 33f, 9f, color, percent.coerceIn(0, 100) / 100f)
            rect(42f, 86f, 24f, 4f, PAPER, 2f); rect(42f, 118f, 24f, 4f, PAPER, 2f)
            path(PAPER) { moveTo(45f, 90f); lineTo(63f, 90f); lineTo(55.5f, 104f); lineTo(63f, 118f); lineTo(45f, 118f); lineTo(52.5f, 104f); close() }
            path(color) { moveTo(47f, 118f); lineTo(61f, 118f); lineTo(54f, 110f); close() }
        }, floatArrayOf(50f, 92f, 8f, 20f)) { i -> circle(54f, 96f + i * 4.5f, 1.8f, color) }

        /** Buku dengan pena yang menulis. */
        fun journal(color: Int) = CardArt({
            rect(22f, 72f, 60f, 76f, color, 8f); rect(30f, 72f, 52f, 76f, PAPER, 6f)
            for (k in 0..3) rect(38f, 88f + k * 13, if (k == 3) 14f else 34f, 3f, SHADE, 1.5f)
        }, floatArrayOf(44f, 82f, 56f, 56f)) { i ->
            shift(SWING[i] * 3, 0f) { spin(56f, 128f, 40f) { rect(52f, 90f, 8f, 30f, color, 2f); path(INK) { moveTo(52f, 120f); lineTo(60f, 120f); lineTo(56f, 129f); close() } } }
        }

        /** Tiga cincin; centangnya muncul bergantian. */
        fun habit(color: Int) = CardArt({ for (k in 0..2) ring(54f, 74f + k * 32, 11.5f, 3f, 0xFF3A4148.toInt()) }, floatArrayOf(38f, 58f, 32f, 96f)) { i ->
            for (k in 0..i.coerceAtMost(2)) { circle(54f, 74f + k * 32, 13f, color); tick(54f, 74f + k * 32, INK) }
        }

        fun sun(color: Int) = CardArt({
            glow(54f, 104f, 52f, color); circle(54f, 104f, 18f, color)
        }, floatArrayOf(14f, 64f, 80f, 80f)) { i ->
            for (k in 0..7) { val a = Math.toRadians(k * 45.0); val far = 34f + if ((k + i) % 2 == 0) 3f else 0f; line(54 + cos(a).toFloat() * 26, 104 + sin(a).toFloat() * 26, 54 + cos(a).toFloat() * far, 104 + sin(a).toFloat() * far, 4f, color) }
        }

        fun chart(color: Int) = CardArt({ rect(20f, 146f, 68f, 4f, SHADE, 2f) }, floatArrayOf(22f, 72f, 64f, 74f)) { i ->
            val heights = floatArrayOf(30f, 46f, 38f, 62f)
            for (k in 0..3) { val h = heights[k] + SWING[(i + k) % FRAMES] * 4; rect(25f + k * 15, 145f - h, 11f, h, if (k == 3) color else SHADE, 3f) }
        }

        fun spark(color: Int) = CardArt({ star(50f, 108f, 26f, color) }, floatArrayOf(60f, 60f, 36f, 40f)) { i -> star(77f, 78f, 8f + RISE[i] * 2.5f, GLOW) }

        /** @param up true = mengunggah. */
        fun sheet(color: Int, up: Boolean) = CardArt({}, floatArrayOf(12f, 50f, 92f, 112f)) { i ->
            val y = 74f + (if (up) -1 else 1) * RISE[i] * 2.5f
            rect(16f, 122f, 76f, 30f, color, 8f)
            rect(30f, y, 48f, 60f, PAPER, 6f)
            for (k in 0..2) rect(40f, y + 14 + k * 10, if (k == 2) 16f else 28f, 3f, SHADE, 1.5f)
            rect(16f, 130f, 76f, 26f, color, 8f)
            circle(81f, y + 3, 15f, color)
            val d = if (up) 1 else -1
            line(81f, y + 3 + 7 * d, 81f, y + 3 - 6 * d, 2.6f, INK); line(81f, y + 3 - 6 * d, 75.5f, y + 3 - .5f * d, 2.6f, INK); line(81f, y + 3 - 6 * d, 86.5f, y + 3 - .5f * d, 2.6f, INK)
        }

        fun sheetDone(color: Int) = CardArt({
            rect(16f, 122f, 76f, 30f, color, 8f); rect(30f, 64f, 48f, 60f, PAPER, 6f)
            for (k in 0..2) rect(40f, 78f + k * 10, if (k == 2) 16f else 28f, 3f, SHADE, 1.5f)
            rect(16f, 130f, 76f, 26f, color, 8f); circle(81f, 67f, 15f, color); tick(81f, 67f, INK)
        })

        fun cloud(color: Int) = CardArt({
            circle(40f, 112f, 17f, PAPER); circle(58f, 100f, 21f, PAPER); circle(74f, 114f, 15f, PAPER); rect(38f, 110f, 38f, 19f, PAPER, 9f)
        }, floatArrayOf(58f, 112f, 40f, 40f)) { i -> circle(78f, 132f, 14f + RISE[i], color); rect(76.5f, 124f, 3f, 9f, INK, 1.5f); circle(78f, 138f, 1.9f, INK) }
    }
}

/** Alat gambar kecil di atas [Canvas], satuannya dp. */
internal class Pen(private val c: Canvas) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun fill(color: Int) = p.apply { shader = null; style = Paint.Style.FILL; this.color = color }
    private fun stroke(color: Int, w: Float) = p.apply { shader = null; style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; this.color = color }

    fun rect(x: Float, y: Float, w: Float, h: Float, color: Int, r: Float) = c.drawRoundRect(RectF(x, y, x + w, y + h), r, r, fill(color))
    fun circle(x: Float, y: Float, r: Float, color: Int) = c.drawCircle(x, y, r, fill(color))
    fun ring(x: Float, y: Float, r: Float, w: Float, color: Int) = c.drawCircle(x, y, r, stroke(color, w))
    fun line(x: Float, y: Float, x2: Float, y2: Float, w: Float, color: Int) = c.drawLine(x, y, x2, y2, stroke(color, w))
    fun arc(x: Float, y: Float, r: Float, w: Float, color: Int, part: Float) { if (part > 0) c.drawArc(RectF(x - r, y - r, x + r, y + r), -90f, 360 * part, false, stroke(color, w)) }
    fun path(color: Int, build: Path.() -> Unit) = c.drawPath(Path().apply(build), fill(color))
    fun spin(x: Float, y: Float, degrees: Float, block: Pen.() -> Unit) { c.save(); c.rotate(degrees, x, y); block(); c.restore() }
    fun shift(x: Float, y: Float, block: Pen.() -> Unit) { c.save(); c.translate(x, y); block(); c.restore() }

    fun glow(x: Float, y: Float, r: Float, color: Int) {
        val rgb = color and 0xFFFFFF
        p.apply { style = Paint.Style.FILL; this.color = -1; shader = RadialGradient(x, y, r, intArrayOf(0x73000000 or rgb, 0x33000000 or rgb, rgb), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP) }
        c.drawCircle(x, y, r, p)
    }

    /** Api setinggi 35 dp dengan pangkal di ([x], [y]). */
    fun flame(x: Float, y: Float, sx: Float, sy: Float, lean: Float) {
        c.save(); c.translate(x, y); c.rotate(lean); c.scale(sx, sy)
        path(0xFFF59A4A.toInt()) { moveTo(0f, -35f); cubicTo(2f, -27f, 10f, -22f, 10f, -12f); cubicTo(10f, -5f, 5.5f, 0f, 0f, 0f); cubicTo(-5.5f, 0f, -10f, -5f, -10f, -12f); cubicTo(-10f, -19f, -3f, -24f, 0f, -35f); close() }
        path(0xFFFFE08A.toInt()) { moveTo(0f, -21f); cubicTo(1f, -16f, 5f, -14f, 5f, -8f); cubicTo(5f, -4f, 3f, -1f, 0f, -1f); cubicTo(-3f, -1f, -5f, -4f, -5f, -8f); cubicTo(-5f, -13f, -1f, -15f, 0f, -21f); close() }
        c.restore()
    }

    /** Asap atau uap: garis bergelombang ke atas dari ([x], [y]). */
    fun wave(x: Float, y: Float, h: Float, color: Int, alpha: Float) {
        val faded = (color and 0xFFFFFF) or ((alpha.coerceIn(0f, 1f) * 255).toInt() shl 24)
        c.drawPath(Path().apply { moveTo(x, y); cubicTo(x - 8, y - h * .2f, x + 8, y - h * .36f, x, y - h * .56f); cubicTo(x - 7, y - h * .74f, x + 5, y - h * .85f, x, y - h) }, stroke(faded, 2.5f))
    }

    fun coin(x: Float, y: Float, color: Int, r: Float = 15f) { circle(x, y, r, color); ring(x, y, r * .66f, 1.6f, 0xFF141414.toInt()); rect(x - 1.3f, y - r * .32f, 2.6f, r * .64f, 0xFF141414.toInt(), 1.3f) }
    fun tick(x: Float, y: Float, color: Int) { line(x - 5.5f, y + .3f, x - 1.6f, y + 4.2f, 2.8f, color); line(x - 1.6f, y + 4.2f, x + 5.8f, y - 4.2f, 2.8f, color) }
    fun star(x: Float, y: Float, r: Float, color: Int) = path(color) { moveTo(x, y - r); quadTo(x + r * .16f, y - r * .16f, x + r, y); quadTo(x + r * .16f, y + r * .16f, x, y + r); quadTo(x - r * .16f, y + r * .16f, x - r, y); quadTo(x - r * .16f, y - r * .16f, x, y - r); close() }
}
