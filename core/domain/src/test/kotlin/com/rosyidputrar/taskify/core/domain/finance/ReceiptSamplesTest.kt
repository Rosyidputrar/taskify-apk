package com.rosyidputrar.taskify.core.domain.finance

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Struk ASLI dari `sample-indonesia/` (foto kamera yang jelas & lengkap: 01, 03, 04, 05, 06, 10).
 * Baris teks disalin dari foto per baris cetak — bentuk yang dihasilkan OCR setelah
 * `ReceiptParser.rows` menyatukan label & nilai. Nilai yang diharapkan dibaca langsung dari foto.
 */
class ReceiptSamplesTest {
    private val today = "2026-12-20"
    private fun parse(vararg rows: String) = ReceiptParser.parseRows(rows.toList(), today)

    /** struk-indonesia-01: Indomaret Depok. */
    @Test fun indomaret() {
        val r = parse(
            "Indomaret", "INDOMARET", "SELAMAT DATANG", "STRUK PEMBELIAN", "INDOMARET CABANG DEPOK 123",
            "Jl. Margonda Raya No. 45, Depok", "Telp: 021-7721000", "NPWP: 01.234.567.8-012.000",
            "Tgl: 24 OKT 2023", "Waktu: 17:38:15 Nota: INV-12345/IDM/23", "Kasir: SITI AMINAH (105)",
            "1 INDOMIE GORENG SPCL (3500) x2 = Rp 7,000", "2 INDOMIE AYAM BAWANG (3200) x3 = Rp 9,600",
            "3 SOSRO TEH BOTOL 450ML (5800) x2 = Rp 11,600", "4 ROTI SARI ROTI TAWAR (15500) x1 = Rp 15,500",
            "5 AQUA BOTOL 600ML (4200) x1 = Rp 4,200",
            "SUBTOTAL Rp 47,900", "PAG Pp 0", "TOTAL BELANJA Rp 47,900", "TUNAI Rp 50,000", "KEMBALI Rp 2,100", "Total Item: 9",
            "TERIMA KASIH", "TELAH BERBELANJA DI INDOMARET", "www.indomaret.co.id",
        )
        assertEquals(47_900, r.amount)
        assertEquals("2023-10-24", r.date)
        assertEquals("17:38", r.time)
        assertEquals("Indomaret", r.merchant)
    }

    /** struk-indonesia-03: Hypermart OKH Jambi. */
    @Test fun hypermart() {
        val r = parse(
            "HYPERMART OKH JAMBI", "Jl. Mayor Abd. Karta Wirana Jambi", "TELP : 0741-5911615 / WA 0858-4055-7033",
            "IG : @hypermartlippojambi, FB : Hpm Lippo Jambi", "PENJUALAN 427 42701 3237 10/09/22", "117016 19:09:05",
            "37922197 GULAKU PREMIUM PTH 1 135,000", "10 @ 13,500", "35616263 LUX BW VELV JSMN 825 34,790", "1 @ 52,840",
            "disc toko (-)( 1) -18,050", "11 ITEMS TOTAL : 169,790", "333021293727 SHOPEECODE 0",
            "333021xxxxxxx3367 OtherDebit 169,790", "Anda Hemat", "18,050", "PT MATAHARI PUTRA PRIMA TBK",
            "NPWP : 01.394.013.5-092.000", "RF:0427-20220910-42701-3237-46",
        )
        assertEquals(169_790, r.amount)
        assertEquals("2022-09-10", r.date)
        assertEquals("19:09", r.time)
        assertEquals("Hypermart Okh Jambi", r.merchant)
    }

    /** struk-indonesia-04: Paris Mart — tanpa label total; total = tunai − kembali. */
    @Test fun parisMartCashMinusChange() {
        val r = parse(
            "PARIS Mart", "PARIS MART", "JL. SUNGAI DUO-BLOK B. SITIUNG 1", "DHARMASRAYA", "Telp: Fax:",
            "No.: 149888/KSR/UTM/032219-03-22", "Ksr: RIMA", "Pel: UMUM",
            "TANGO NEW CHOCOLATE 176 G PCS", "12000 x 1 = 12.000,00", "AICE MIKI MIKI PCS", "2000 x 5 = 10.000,00",
            "BRS=18 ,QTY 26 232.000,00", "Tunai = 235.000,00", "Kembali = 3.000,00",
        )
        assertEquals(232_000, r.amount)
        assertNull(r.date, "tidak ada tanggal di bagian struk yang terfoto")
        assertEquals("Paris Mart", r.merchant)
    }

    /** struk-indonesia-05: Super Indo — merek hanya di baris badan hukum. */
    @Test fun superIndo() {
        val r = parse(
            "SUPER INDO", "PT LION SUPER INDO", "NPWP : 0017813726046000", "Tanggal Pengukuhan : 06-06-97",
            "JL.BINTARO RAYA", "JAKARTA SELATAN", "JAKARTA", "Telp : 021 73881344",
            "06-05-25 (09:04:27) 707 08 No:00005", "DESKRIPSI QTY HARGA TOTAL",
            "WALLS PP BNN MNON 1 5,000 5,000", "WALS PP RAINB/PWR 1 3,990 3,990", "WALS P/POP U&IPN 1 4,500 4,500",
            "Sub Total (Termasuk PPN) : 13,490", "Pembulatan : 10", "TOTAL : 13,500", "Pembayaran Tunai : 50,000",
            "KEMBALI ----> 36,500", "BKP : 13,490", "DPP : 11,140 PPN : 1,337", "Total Item : 3",
        )
        assertEquals(13_500, r.amount)
        assertEquals("2025-05-06", r.date)
        assertEquals("09:04", r.time)
        assertEquals("Super Indo", r.merchant)
    }

    /** struk-indonesia-06: Hari Hari Pasar Swalayan. */
    @Test fun hariHari() {
        val r = parse(
            "HARI HARI", "PASAR SWALAYAN", "DUTA HARAPAN INDAH - Teluk Gong", "Komplek Duta Harapan Indah Blok C-1, Jakut",
            "PT.SINARSAHABAT INTIMAKMUR", "NPWP: 01.330.444.9-038.000", "PENJUALAN 0104 00006 4809 30/10/24", "176022 09:18:28",
            "81200474 LOVILLEA EDP 100 CF 28,090", "80310907 REJOICE SHP 150 AH 22,380", "1 @ 27,470", "disc toko (-)( 1) -5,090",
            "81233281 KITEN TUNA CHIC 85G 4,500", "disc toko 33.34%( 1) -2,250",
            "17 ITEMS TOTAL 205,540", "R BCA S 205,540", "Anda Menghemat", "22,285",
            "00006-176022-301024-004809-205,540",
        )
        assertEquals(205_540, r.amount)
        assertEquals("2024-10-30", r.date)
        assertEquals("09:18", r.time)
        assertEquals("Hari Hari", r.merchant)
    }

    /** struk-indonesia-10: karcis parkir Kota Jakarta (2014: tanggal terlalu lama → tidak dipakai). */
    @Test fun parkingTicket() {
        val r = parse(
            "Kota Jakarta", "TERMINAL: JKT0010", "BERLAKU SAMPAI:", "SENIN 06 OKT 14", "13:11 NO.POLISI: B6865SYR",
            "JUMLAH: RP2.000 NO. TIKET: 1397", "JL H AGUS SALIM", "WAKTU TIBA: 06/10/2014 12:11",
        )
        assertEquals(2_000, r.amount)
        assertNull(r.date)
        assertEquals("Kota Jakarta", r.merchant)
    }


    /** Angka bersen bukan nol (struk mata uang asing, mis. 189.16) tidak dicatat sebagai Rp189. */
    @Test fun nonZeroCentsAreNotRupiah() {
        assertNull(parse("TOKO", "79 ITEMS TOTAL 189.16", "CARD SALES 189.16").amount)
        assertEquals(232_000, parse("TOKO", "TOTAL 232.000,00").amount, "sen nol (,00) tetap rupiah")
    }
}
