package com.rosyidputrar.taskify.core.domain.finance

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CsvTest {
    @Test fun exportStartsWithUtf8Bom() {
        // Excel locale ID menampilkan mojibake tanpa BOM. Regresi pernah terjadi saat formatter
        // menghapus karakter BOM mentah; konstanta sekarang memakai escape.
        assertTrue((Csv.BOM + "Nama").startsWith("\uFEFF"))
        assertEquals("\uFEFF", Csv.BOM)
    }

    @Test fun quotesSeparatorsQuotesAndNewlines() {
        // Nilai dengan pemisah/kutip/baris baru harus dikutip ganda agar CSV tetap valid.
        val csv = Csv.build(
            listOf("nama", "catatan"),
            listOf(listOf<Any?>("a;b", "kutip \"x\"\nbaris2")),
        )
        assertEquals("nama;catatan\r\n\"a;b\";\"kutip \"\"x\"\"\nbaris2\"", csv)
    }
}
