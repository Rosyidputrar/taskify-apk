package com.rosyidputrar.taskify.core.domain.finance

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReceiptParserTest {
    private val today = "2026-12-20"

    private fun parse(text: String) = ReceiptParser.parseRows(text.trimIndent().lines(), today)

    @Test fun minimarketWithColonLabelsAndChange() {
        val r = parse(
            """
            INDOMARET
            PT. INDOMARCO PRIMA TBK
            JL. RAYA BOGOR NO 12
            NPWP : 01.337.994.6-092.000
            14.12.26-19:22 2.0.36 1234/KASIR/01
            AQUA 600ML      2   3,500    7,000
            INDOMIE GRG     3   3,100    9,300
            HARGA JUAL :            16,300
            TOTAL      :            16,300
            TUNAI      :            20,000
            KEMBALI    :             3,700
            PPN : 1,615
            """,
        )
        assertEquals(16_300, r.amount)
        assertEquals("2026-12-14", r.date)
        assertEquals("19:22", r.time)
        assertEquals("Indomaret", r.merchant)
    }

    @Test fun twoLabelsOnOneRowTakesTheRealTotal() {
        val r = parse(
            """
            ALFAMART
            PT.SUMBER ALFARIA TRIJAYA,TBK
            Total Item 5      Total Belanja   45.600
            Tunai                             50.000
            Kembalian                          4.400
            Tgl. 19-12-2026 08:15:32 V.2024.1
            """,
        )
        assertEquals(45_600, r.amount)
        assertEquals("2026-12-19", r.date)
        assertEquals("08:15", r.time)
        assertEquals("Alfamart", r.merchant)
    }

    @Test fun restaurantGrandTotalBeatsSubtotalTaxAndService() {
        val r = parse(
            """
            Warung Makan Sederhana
            Jl. Sudirman 5, Bandung
            Tanggal: 18 Des 2026  Jam: 12:41
            Nasi Padang x2          50.000
            Es Teh x2               10.000
            Subtotal                60.000
            Pajak 10%                6.000
            Service 5%               3.000
            Grand Total          Rp 69.000
            """,
        )
        assertEquals(69_000, r.amount)
        assertEquals("2026-12-18", r.date)
        assertEquals("12:41", r.time)
        assertEquals("Warung Makan Sederhana", r.merchant)
    }

    @Test fun fuelStationIgnoresLitersAndPricePerLiter() {
        val r = parse(
            """
            PERTAMINA
            SPBU 34.123.45
            Waktu : 19/12/2026 07:30:12
            Jenis BBM : PERTALITE
            Liter : 10.50
            Harga/Liter : Rp. 10.000
            Total Harga : Rp. 105.000
            """,
        )
        assertEquals(105_000, r.amount)
        assertEquals("2026-12-19", r.date)
        assertEquals("07:30", r.time)
        assertEquals("Pertamina", r.merchant)
    }

    @Test fun englishFormatWithDecimalsAndUsDate() {
        val r = parse(
            """
            KOPI KENANGAN
            Grand Indonesia
            12/19/2026 3:05 PM
            Kopi Kenangan Mantan   1   25,000.00
            Total IDR 38,000.00
            Cash 50,000.00
            Change 12,000.00
            """,
        )
        assertEquals(38_000, r.amount)
        assertEquals("2026-12-19", r.date)
        assertEquals("15:05", r.time)
        assertEquals("Kopi Kenangan", r.merchant)
    }

    @Test fun amountOnTheNextRowWhenColumnsAreReadSeparately() {
        val r = parse(
            """
            APOTEK K-24
            TOTAL
            Rp 87.500
            TUNAI
            100.000
            """,
        )
        assertEquals(87_500, r.amount)
    }

    @Test fun cashMinusChangeWhenThereIsNoTotalLabel() {
        val r = parse(
            """
            TOKO SUMBER REJEKI
            Beras 5kg    72.000
            Minyak 2L    38.000
            Tunai       120.000
            Kembalian    10.000
            """,
        )
        assertEquals(110_000, r.amount)
    }

    @Test fun ocrLetterLookalikesInsideNumbersAreRepaired() {
        val r = parse(
            """
            TOKO BERKAH
            TOTAL Rp 25.OOO
            """,
        )
        assertEquals(25_000, r.amount)
    }

    @Test fun totalFollowedByAnotherLabelOnTheSameRow() {
        val r = parse("WARMINDO\nTOTAL 45.600 TUNAI 50.000 KEMBALI 4.400")
        assertEquals(45_600, r.amount)
    }

    @Test fun quantityBeforeTotalAmountIsNotGlued() {
        val r = parse("TOKO A\nTOTAL 12 150.000")
        assertEquals(150_000, r.amount)
    }

    @Test fun discountAndSavingsRowsAreNotTheTotal() {
        val r = parse(
            """
            SUPERINDO
            TOTAL DISKON        5.000
            TOTAL HEMAT         5.000
            TOTAL BAYAR        95.000
            """,
        )
        assertEquals(95_000, r.amount)
    }

    /** Review H1: "TOTAL <bukan total>" sebelum "TOTAL" biasa, tanpa "TOTAL BAYAR" sebagai penyelamat. */
    @Test fun totalFollowedByANonTotalWordIsSkipped() {
        for (word in listOf("DISKON", "DISC", "PPN", "PAJAK", "POTONGAN", "VOUCHER", "SERVICE", "KEMBALI", "ITEM", "QTY", "HEMAT")) {
            val r = parse("MINIMARKET\nTOTAL $word 5.000\nTOTAL 45.000")
            assertEquals(45_000, r.amount, "TOTAL $word bukan total")
        }
        assertEquals(45_000, parse("TOKO\nTOTAL: 45.000").amount)
        assertEquals(45_000, parse("TOKO\nTOTAL:45.000").amount)
    }

    /** Review M1: angka desimal (qty, berat) bukan jam. */
    @Test fun decimalsAreNotTimes() {
        assertNull(parse("TOKO\n1.00 x AQUA 3.500\nQTY 1.00 BOTOL\nBERAT 0.50 KG").time)
        assertEquals("19.22".replace('.', ':'), parse("TOKO\nJam 19.22").time)
        assertEquals("08:15", parse("TOKO\n19.12.2026 08.15").time)
        assertEquals("08:15", parse("TOKO\n1.00 x AQUA\nWaktu 08:15").time)
    }

    /** Review L4: format lain. */
    @Test fun spacedThousandsSlashMonthNamesAndCompanyLines() {
        assertEquals(1_250_000, parse("TOKO\nTOTAL 1 250 000").amount)
        assertEquals(150_000, parse("TOKO\nTOTAL 12 150.000").amount, "jumlah item + nominal tetap terpisah")
        assertEquals("2026-05-15", parse("TOKO\n15/Mei/2026").date)
        assertEquals("Indomaret", parse("PT. INDOMARCO PRISMATAMA\nINDOMARET\nTOTAL 10.000").merchant)
        assertEquals("Toko Jaya", parse("CV SUMBER MAKMUR TBK\nTOKO JAYA").merchant)
    }

    @Test fun nothingRecognisableGivesEmptyScanInsteadOfAGuess() {
        val r = parse(
            """
            Terima kasih
            Barang yang sudah dibeli
            tidak dapat ditukar
            """,
        )
        assertNull(r.amount)
        assertNull(r.date)
        assertTrue(r.amount == null && r.date == null)
    }

    @Test fun futureAndAncientDatesAreRejected() {
        assertNull(parse("TOKO\n01/01/2031").date)
        assertNull(parse("TOKO\n01/01/2015").date)
        assertEquals("2026-12-20", parse("TOKO\n2026-12-20").date)
    }

    @Test fun phoneNumbersAndTaxIdsAreNotAmounts() {
        val r = parse(
            """
            KEDAI KOPI
            Telp 0812-3456-7890
            NPWP 01.337.994.6-092.000
            """,
        )
        assertNull(r.amount)
    }

    @Test fun merchantSkipsAddressAndWelcomeLines() {
        assertEquals("Toko Makmur", parse("SELAMAT DATANG\nTOKO MAKMUR\nJL. MERDEKA 1").merchant)
        assertEquals("Transmart", parse("TRANSMART\nTOTAL 10.000").merchant)
        assertEquals("Kafe Senja", parse("Kafe Senja\nTotal 10.000").merchant)
    }

    @Test fun twelveHourClock() {
        assertEquals("00:10", parse("TOKO\n20/12/2026 12:10 AM").time)
        assertEquals("12:10", parse("TOKO\n20/12/2026 12:10 PM").time)
        assertEquals("21:45", parse("TOKO\n20/12/2026 9:45 p.m.").time)
    }

    @Test fun moneyFormats() {
        assertEquals(25_000, ReceiptParser.money("25.000"))
        assertEquals(25_000, ReceiptParser.money("25,000"))
        assertEquals(1_250_000, ReceiptParser.money("1.250.000"))
        assertEquals(25_000, ReceiptParser.money("25.000,00"))
        assertEquals(25_000, ReceiptParser.money("25,000.00"))
        assertEquals(25_000, ReceiptParser.money("25000.00"))
        assertEquals(25_000, ReceiptParser.money("25000"))
    }

    @Test fun rowsAreRebuiltFromSideBySideOcrBoxes() {
        // ML Kit sering membaca kolom label & kolom nominal sebagai blok terpisah.
        val lines = listOf(
            OcrLine("TOTAL", 20, 400, 120, 430),
            OcrLine("TOKO JAYA", 100, 20, 400, 60),
            OcrLine("TUNAI", 20, 450, 120, 480),
            OcrLine("50.000", 500, 452, 640, 482),
            OcrLine("45.600", 500, 398, 640, 428),
        )
        assertEquals(listOf("TOKO JAYA", "TOTAL 45.600", "TUNAI 50.000"), ReceiptParser.rows(lines))
        assertEquals(45_600, ReceiptParser.parse(lines, today).amount)
    }
}
