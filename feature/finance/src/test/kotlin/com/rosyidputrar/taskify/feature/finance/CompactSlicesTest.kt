package com.rosyidputrar.taskify.feature.finance

import com.rosyidputrar.taskify.core.domain.finance.CategorySlice
import com.rosyidputrar.taskify.feature.finance.component.compactSlices
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CompactSlicesTest {
    private fun slice(name: String, total: Long) = CategorySlice(name, name, "slate", null, total, 1)

    @Test fun sortsLargestFirstEvenWhenInputIsUnsorted() {
        val result = compactSlices(listOf(slice("kecil", 100), slice("besar", 1_000), slice("sedang", 400)))
        assertEquals(listOf("besar", "sedang", "kecil"), result.map { it.name })
    }

    @Test fun mergesTinySlicesIntoOtherAfterSorting() {
        // 98 besar + 1 + 1 kecil (masing-masing < 3%) → dua kecil masuk "Lainnya".
        val result = compactSlices(listOf(slice("a", 98), slice("kecil-1", 1), slice("kecil-2", 1)))
        assertEquals(listOf("a", "Lainnya"), result.map { it.name })
        assertEquals(2, result.last().total)
    }

    @Test fun keepsAtMostMaxLargeSlicesAndMarksRemainder() {
        val input = (1..10).map { slice("s$it", (100 - it).toLong()) }
        val result = compactSlices(input, max = 6)
        assertEquals(7, result.size)
        assertEquals("Lainnya", result.last().name)
        assertTrue(result.dropLast(1).zipWithNext().all { (a, b) -> a.total >= b.total })
    }
}
