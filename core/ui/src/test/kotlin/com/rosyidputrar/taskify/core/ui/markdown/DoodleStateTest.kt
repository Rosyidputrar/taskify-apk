package com.rosyidputrar.taskify.core.ui.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DoodleStateTest {
    @Test fun strokeNeedsTwoPoints() {
        val s = DoodleState()
        assertTrue(s.isEmpty)
        s.begin(0xFF000000, 6f)
        s.addPoint(DoodlePoint(0f, 0f))
        s.end()
        assertTrue(s.isEmpty) // ketuk tunggal bukan goresan
        s.begin(0xFF000000, 6f)
        s.addPoint(DoodlePoint(0f, 0f))
        s.addPoint(DoodlePoint(10f, 10f))
        s.end()
        assertFalse(s.isEmpty)
        assertEquals(1, s.strokes.size)
        assertEquals(2, s.strokes[0].points.size)
    }

    @Test fun undoAndClear() {
        val s = DoodleState()
        repeat(3) {
            s.begin(0xFF000000, 6f)
            s.addPoint(DoodlePoint(0f, 0f))
            s.addPoint(DoodlePoint(1f, 1f))
            s.end()
        }
        assertEquals(3, s.strokes.size)
        s.undo()
        assertEquals(2, s.strokes.size)
        s.clear()
        assertTrue(s.isEmpty)
        s.undo() // undo di kosong tidak crash
        assertTrue(s.isEmpty)
    }

    @Test fun currentStrokeVisibleWhileDrawing() {
        val s = DoodleState()
        assertEquals(null, s.currentStroke())
        s.begin(0xFF1565C0, 8f)
        s.addPoint(DoodlePoint(0f, 0f))
        assertEquals(null, s.currentStroke()) // satu titik bukan goresan
        s.addPoint(DoodlePoint(5f, 5f))
        val cur = s.currentStroke()
        assertEquals(2, cur?.points?.size)
        assertEquals(0xFF1565C0, cur?.color)
        s.end()
        assertEquals(null, s.currentStroke())
        assertEquals(1, s.strokes.size)
    }

    @Test fun strokeKeepsColorAndWidth() {
        val s = DoodleState()
        s.begin(0xFFC62828, 14f)
        s.addPoint(DoodlePoint(0f, 0f))
        s.addPoint(DoodlePoint(5f, 5f))
        s.end()
        assertEquals(0xFFC62828, s.strokes[0].color)
        assertEquals(14f, s.strokes[0].width)
    }
}
