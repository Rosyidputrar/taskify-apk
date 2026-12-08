package com.rosyidputrar.taskify.core.ui.markdown

/**
 * Coretan tangan (Fase 5, MIUI Notes: doodle). Murni Kotlin tanpa dependensi Android/Compose
 * supaya logika goresan bisa diuji di JVM. Titik dalam piksel kanvas; warna sebagai ARGB.
 */
data class DoodlePoint(val x: Float, val y: Float)

data class DoodleStroke(
    val points: List<DoodlePoint>,
    val color: Long,
    val width: Float,
)

/** Daftar goresan + undo/clear. Satu goresan = satu tarikan jari/stylus tanpa terangkat. */
class DoodleState {
    private val _strokes = mutableListOf<DoodleStroke>()
    val strokes: List<DoodleStroke> get() = _strokes
    val isEmpty: Boolean get() = _strokes.isEmpty() && current == null

    private var current: MutableList<DoodlePoint>? = null
    private var currentColor: Long = 0xFF000000
    private var currentWidth: Float = 6f

    fun begin(color: Long, width: Float) {
        currentColor = color
        currentWidth = width
        current = mutableListOf()
    }

    fun addPoint(p: DoodlePoint) {
        current?.add(p)
    }

    /** Akhiri goresan: hanya disimpan bila punya >= 2 titik (ketuk tunggal bukan goresan). */
    fun end() {
        val pts = current
        current = null
        if (pts != null && pts.size >= 2) _strokes += DoodleStroke(pts, currentColor, currentWidth)
    }

    /**
     * Goresan yang sedang digambar (jari belum diangkat) — untuk pratinjau live di kanvas.
     * Tanpa ini garis baru muncul saat jari diangkat, dan pengguna menggambar buta.
     */
    fun currentStroke(): DoodleStroke? {
        val pts = current
        return if (pts != null && pts.size >= 2) DoodleStroke(pts.toList(), currentColor, currentWidth) else null
    }

    fun undo() {
        if (current != null) {
            current = null
        } else if (_strokes.isNotEmpty()) {
            _strokes.removeAt(_strokes.lastIndex)
        }
    }

    fun clear() {
        _strokes.clear()
        current = null
    }
}
