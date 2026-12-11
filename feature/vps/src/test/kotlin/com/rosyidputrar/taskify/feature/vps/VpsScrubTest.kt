package com.rosyidputrar.taskify.feature.vps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pemetaan jari → indeks titik. Nilai di luar kanvas bukan kasus teoretis: pengguna sering
 * menyeret melewati tepi kiri/kanan, dan hasilnya harus tetap titik yang ada, bukan -1.
 */
class VpsScrubTest {

    @Test
    fun `titik paling kiri dan kanan`() {
        assertEquals(0, scrubIndexAt(0f, 300f, 4))
        assertEquals(3, scrubIndexAt(300f, 300f, 4))
    }

    @Test
    fun `dibulatkan ke titik terdekat`() {
        assertEquals(0, scrubIndexAt(40f, 300f, 4)) // step 100: 0,4 → 0
        assertEquals(1, scrubIndexAt(60f, 300f, 4)) // 0,6 → 1
        assertEquals(2, scrubIndexAt(199f, 300f, 4)) // 1,99 → 2
    }

    @Test
    fun `seret melewati tepi tetap di dalam rentang`() {
        assertEquals(0, scrubIndexAt(-120f, 300f, 4))
        assertEquals(3, scrubIndexAt(999f, 300f, 4))
    }

    @Test
    fun `deret kosong atau lebar nol tidak menghasilkan indeks`() {
        assertNull(scrubIndexAt(10f, 300f, 0))
        assertNull(scrubIndexAt(10f, 0f, 5))
    }

    @Test
    fun `satu titik selalu indeks nol`() {
        assertEquals(0, scrubIndexAt(0f, 300f, 1))
        assertEquals(0, scrubIndexAt(299f, 300f, 1))
    }
}
