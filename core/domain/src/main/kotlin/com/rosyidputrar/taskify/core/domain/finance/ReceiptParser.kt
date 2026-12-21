package com.rosyidputrar.taskify.core.domain.finance

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Satu baris teks hasil OCR beserta kotaknya (piksel gambar). */
data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val centerY: Int get() = (top + bottom) / 2
    val height: Int get() = (bottom - top).coerceAtLeast(1)
}

/** Tebakan isi struk. Semua opsional: yang tidak terbaca dibiarkan kosong untuk diisi pengguna. */
data class ReceiptScan(
    val amount: Long? = null,
    /** `yyyy-MM-dd`. */
    val date: String? = null,
    /** `HH:mm`. */
    val time: String? = null,
    val merchant: String? = null,
) {
    val isEmpty: Boolean get() = amount == null && date == null && time == null && merchant == null
}

/**
 * Membaca teks struk belanja Indonesia (minimarket, rumah makan, SPBU, kafe, apotek) → nominal
 * total, tanggal, jam, dan nama toko. Murni teks — tanpa Android — supaya bisa diuji di JVM.
 *
 * Prinsip: lebih baik KOSONG daripada salah. Hasil selalu ditampilkan di form untuk diperiksa,
 * jadi nominal yang meragukan (mis. hanya ada angka tanpa kata "total") tetap ditebak dengan aturan
 * ketat, dan tanggal yang tidak masuk akal dibuang.
 */
object ReceiptParser {
    /** Struk di atas ini hampir pasti salah baca (nomor telepon/NPWP/kode). */
    private const val MAX_AMOUNT = 100_000_000L

    /** Baris yang menyatakan total yang dibayar, dari yang paling meyakinkan. */
    private val TOTAL_KEYS = listOf(
        "GRAND TOTAL", "TOTAL BAYAR", "TOTAL PEMBAYARAN", "TOTAL BELANJA", "TOTAL TAGIHAN", "TOTAL HARGA",
        "TOTAL AKHIR", "TOTAL RP", "TOTAL DUE", "AMOUNT DUE", "TOTAL", "JUMLAH BAYAR", "JUMLAH", "JML BAYAR",
        "TAGIHAN", "NETTO", "YANG HARUS DIBAYAR", "HARUS DIBAYAR",
    )

    /** Frasa yang MEMUAT kunci total tapi bukan total ("SUB TOTAL" memuat "TOTAL"). */
    private val NOT_TOTAL_PHRASES = listOf("SUB TOTAL", "SUB-TOTAL", "JUMLAH ITEM", "JML ITEM", "TOTAL JUMLAH ITEM")

    /**
     * Kata yang, bila tepat SESUDAH kunci total, membuat itu bukan total yang dibayar:
     * "TOTAL DISKON 5.000", "TOTAL PPN 4.500", "JUMLAH ITEM 3". Awalan cukup (DISK → DISKON/DISKONT).
     */
    private val NOT_TOTAL_NEXT = listOf(
        "ITEM", "QTY", "DISK", "DISC", "HEMAT", "POTONGAN", "VOUCHER", "POIN", "POINT", "KEMBALI", "CHANGE", "DPP",
        "PPN", "PAJAK", "TAX", "SERVICE", "SERVIS", "PB1", "ROUNDING", "PEMBULATAN", "LITER", "SALDO", "BARANG", "JENIS",
    )

    private val PAID_KEYS = listOf("TUNAI", "CASH", "BAYAR TUNAI", "DIBAYAR", "UANG")
    private val CHANGE_KEYS = listOf("KEMBALIAN", "KEMBALI", "CHANGE")

    /** Baris kepala struk yang bukan nama toko. */
    private val NOT_MERCHANT = listOf(
        "JL", "JALAN", "JLN", "NPWP", "TELP", "TLP", "TEL.", "PHONE", "HP:", "WA:", "NO.", "NO:", "KASIR", "CASHIER",
        "STRUK", "RECEIPT", "INVOICE", "NOTA", "SELAMAT DATANG", "WELCOME", "TERIMA KASIH", "THANK YOU", "KEC.", "KEL.",
        "KAB.", "RT ", "RW ", "BLOK", "RUKO", "TANGGAL", "TGL", "DATE", "WWW.", "HTTP", "@", "MEJA", "TABLE",
        "ORDER", "SHIFT", "KODE", "CUSTOMER", "PELANGGAN", "MEMBER",
        // Baris badan hukum di atas merek ("PT. INDOMARCO PRISMATAMA" di atas "INDOMARET").
        "PT", "CV", "UD", "TBK",
    )

    private val MONTHS = mapOf(
        "JAN" to 1, "FEB" to 2, "PEB" to 2, "MAR" to 3, "APR" to 4, "MEI" to 5, "MAY" to 5, "JUN" to 6, "JUL" to 7,
        "AGU" to 8, "AGT" to 8, "AGS" to 8, "AUG" to 8, "SEP" to 9, "OKT" to 10, "OCT" to 10, "NOV" to 11, "NOP" to 11,
        "DES" to 12, "DEC" to 12,
    )

    /**
     * Angka uang: `25.000`, `25,000`, `1.250.000`, `25.000,00`, `25,000.00`, `25000`, `Rp25.000`.
     * Spasi sengaja BUKAN pemisah ribuan: "TOTAL 12 150.000" (jumlah item lalu nominal) akan
     * terbaca 12.150.000. Didahului/diikuti digit, garis miring, atau titik dua = bukan uang.
     */
    private val MONEY = Regex("""(?<![\d/:\-.,])(?:RP\.?|IDR)?\s?(\d{1,3}(?:[.,]\d{3})+(?:[.,]\d{2})?|\d{3,9}(?:[.,]\d{2})?)(?![\d/:]|[.,]\d|\s?%)""")
    private val DATE_NUMERIC = Regex("""(?<!\d)(\d{1,4})[/.\-](\d{1,2})[/.\-](\d{2,4})(?!\d)""")
    private val DATE_WORD = Regex("""(?<!\d)(\d{1,2})[\s\-./]*([A-Z]{3,9})[\s\-./,]*(\d{2,4})(?!\d)""")
    /** Jam dengan titik dua: `8:15`, `08:15:32`. */
    private val TIME = Regex("""(?<!\d)([01]?\d|2[0-3]):([0-5]\d)(?::[0-5]\d)?(?!\d)""")

    /**
     * Jam dengan titik (`08.15`) — hanya dua digit jam, dan hanya di baris yang memuat tanggal atau
     * label jam: tanpa syarat itu "1.00 x AQUA" atau "0.50 KG" terbaca sebagai jam.
     */
    private val TIME_DOT = Regex("""(?<![\d.])([01]\d|2[0-3])\.([0-5]\d)(?:\.[0-5]\d)?(?![\d.,])""")
    private val TIME_LABELS = listOf("JAM", "WAKTU", "TIME", "PUKUL", "PKL")

    /**
     * @param lines baris OCR dengan kotaknya (urutan apa pun).
     * @param today patokan tanggal (`yyyy-MM-dd`): tanggal struk di masa depan dibuang.
     */
    fun parse(lines: List<OcrLine>, today: String): ReceiptScan = parseRows(rows(lines), today)

    /** Varian untuk teks yang sudah per baris (mis. tes, atau OCR tanpa kotak). */
    fun parseRows(rows: List<String>, today: String): ReceiptScan {
        val clean = rows.map { normalize(it) }.filter { it.isNotBlank() }
        val (date, time) = dateTime(clean, today)
        return ReceiptScan(amount = total(clean), date = date, time = time, merchant = merchant(clean))
    }

    /**
     * Susun ulang baris OCR jadi baris struk: kotak yang tumpang tindih vertikal (label kiri, nominal
     * kanan) digabung, kiri ke kanan; urutan atas ke bawah.
     */
    fun rows(lines: List<OcrLine>): List<String> {
        val sorted = lines.filter { it.text.isNotBlank() }.sortedBy { it.centerY }
        val rows = mutableListOf<MutableList<OcrLine>>()
        for (line in sorted) {
            val row = rows.lastOrNull()
            val anchor = row?.let { r -> r.sumOf { it.centerY } / r.size }
            val tolerance = (row?.let { r -> r.sumOf { it.height } / r.size } ?: line.height) / 2
            if (row != null && anchor != null && kotlin.math.abs(line.centerY - anchor) <= tolerance) row += line else rows += mutableListOf(line)
        }
        return rows.map { r -> r.sortedBy { it.left }.joinToString(" ") { it.text.trim() } }
    }

    // ---- Nominal ---------------------------------------------------------------------------

    private fun total(rows: List<String>): Long? {
        // 1) Baris berlabel total, dengan nominal di baris itu atau tepat di bawahnya (kolom terpisah).
        for (key in TOTAL_KEYS) {
            rows.forEachIndexed { i, row ->
                val excluded = NOT_TOTAL_PHRASES.flatMap { words(row, it) }
                for (hit in words(row, key)) {
                    if (excluded.any { it.first <= hit.last && hit.first <= it.last }) continue
                    val rest = row.substring(hit.last + 1)
                    // "TOTAL DISKON …", "TOTAL PPN …": kata pertama sesudah kunci menandai bukan total.
                    val nextWord = Regex("^[\\s:.\\-]*([A-Z][A-Z0-9]*)").find(rest)?.groupValues?.get(1)
                    if (nextWord != null && NOT_TOTAL_NEXT.any { nextWord.startsWith(it) }) continue
                    // Nominal sesudah label, sebelum label berikutnya (mis. "TOTAL 45.600 TUNAI 50.000").
                    val after = rest.substring(0, nextLabel(rest))
                    spacedThousands(after)?.let { return it }
                    amounts(after).firstOrNull()?.let { return it }
                    rows.getOrNull(i + 1)?.takeIf { next -> labelFree(next) }?.let { next -> amounts(next).lastOrNull()?.let { return it } }
                }
            }
        }
        // 2) Tunai − kembalian.
        val paid = labelled(rows, PAID_KEYS)
        val change = labelled(rows, CHANGE_KEYS)
        if (paid != null && change != null && paid > change) return paid - change
        return null
    }

    private fun labelled(rows: List<String>, keys: List<String>): Long? {
        rows.forEachIndexed { i, row ->
            val key = keys.firstOrNull { hasWord(row, it) } ?: return@forEachIndexed
            if (keys === PAID_KEYS && CHANGE_KEYS.any { hasWord(row, it) }) return@forEachIndexed
            val rest = row.substring(row.indexOf(key) + key.length)
            amounts(rest.substring(0, nextLabel(rest))).firstOrNull()?.let { return it }
            rows.getOrNull(i + 1)?.takeIf { labelFree(it) }?.let { next -> amounts(next).lastOrNull()?.let { return it } }
        }
        return null
    }

    /**
     * "TOTAL 1 250 000": seluruh sisa label HANYA kelompok ribuan berspasi (1–3 digit lalu ≥ 1
     * kelompok 3 digit, tanpa pemisah lain) → satu nominal. "12 150.000" (jumlah item + nominal)
     * tidak cocok karena ada titik, sehingga tetap dibaca sebagai 150.000.
     */
    private fun spacedThousands(text: String): Long? =
        Regex("""^\s*(?:RP\.?|IDR)?\s*(\d{1,3}(?: \d{3})+)\s*$""").find(text)?.groupValues?.get(1)
            ?.replace(" ", "")?.toLongOrNull()?.takeIf { it in 1..MAX_AMOUNT }

    /** Posisi kata (huruf ≥ 3) pertama setelah ada nominal — batas nilai milik label sebelumnya. */
    private fun nextLabel(rest: String): Int {
        val firstDigit = rest.indexOfFirst { it.isDigit() }.takeIf { it >= 0 } ?: return rest.length
        return Regex("[A-Z]{3,}").find(rest, firstDigit)?.range?.first?.takeIf { !rest.substring(it).startsWith("RP") && !rest.substring(it).startsWith("IDR") } ?: rest.length
    }

    /** Baris yang hanya berisi angka (kolom nominal yang terbaca terpisah dari labelnya). */
    private fun labelFree(row: String): Boolean = row.none { it.isLetter() } || row.trim().startsWith("RP") || row.trim().startsWith("IDR")

    /** Semua nominal masuk akal di [text], urut kemunculan. */
    internal fun amounts(text: String): List<Long> =
        MONEY.findAll(text).mapNotNull { m -> money(m.groupValues[1]) }.filter { it in 1..MAX_AMOUNT }.toList()

    /** `25.000` / `25,000` / `25.000,00` / `25,000.00` / `25 000` / `25000` → rupiah (sen dibuang). */
    internal fun money(raw: String): Long? {
        var s = raw.trim().replace(" ", "")
        // Akhiran pemisah + TEPAT 2 digit = sen (kelompok ribuan selalu 3 digit). Rupiah hanya
        // bersen nol (",00"); sen lain (189.16) = struk mata uang asing → bukan nominal rupiah.
        Regex("""[.,](\d{2})$""").find(s)?.let {
            if (it.groupValues[1] != "00") return null
            s = s.substring(0, it.range.first)
        }
        val digits = s.replace(".", "").replace(",", "")
        if (digits.isEmpty() || digits.any { !it.isDigit() }) return null
        return digits.toLongOrNull()
    }

    // ---- Tanggal & jam ---------------------------------------------------------------------

    private fun dateTime(rows: List<String>, today: String): Pair<String?, String?> {
        val limit = runCatching { LocalDate.parse(today).plusDays(1) }.getOrNull()
        var date: String? = null
        var time: String? = null
        for (row in rows) {
            if (date == null) date = date(row, limit)
            if (time == null) time = timeMatch(row)?.let { m ->
                var hour = m.groupValues[1].toInt()
                // "3:05 PM" → 15:05; "12:10 AM" → 00:10.
                when (Regex("""^\s?([AP])\.?M\b""").find(row.substring(m.range.last + 1))?.groupValues?.get(1)) {
                    "P" -> if (hour in 1..11) hour += 12
                    "A" -> if (hour == 12) hour = 0
                }
                "%02d:%s".format(hour, m.groupValues[2])
            }
            if (date != null && time != null) break
        }
        return date to time
    }

    private fun timeMatch(row: String): MatchResult? {
        TIME.findAll(row).firstOrNull { !isPartOfDate(row, it.range) }?.let { return it }
        val dotAllowed = DATE_NUMERIC.containsMatchIn(row) || DATE_WORD.containsMatchIn(row) || TIME_LABELS.any { hasWord(row, it) }
        return if (dotAllowed) TIME_DOT.findAll(row).firstOrNull { !isPartOfDate(row, it.range) } else null
    }

    private fun isPartOfDate(row: String, range: IntRange): Boolean =
        DATE_NUMERIC.findAll(row).any { it.range.first <= range.first && range.last <= it.range.last }

    private fun date(row: String, limit: LocalDate?): String? {
        DATE_NUMERIC.findAll(row).forEach { m ->
            val (a, b, c) = m.destructured
            // d/m/y (Indonesia); y-m-d; atau m/d/y bila hari > 12 (struk gaya Amerika).
            val candidate = if (a.length == 4) build(a.toInt(), b.toInt(), c.toInt())
            else build(year(c), b.toInt(), a.toInt()) ?: build(year(c), a.toInt(), b.toInt())
            candidate?.takeIf { plausible(it, limit) }?.let { return it.format(DateTimeFormatter.ISO_LOCAL_DATE) }
        }
        DATE_WORD.findAll(row).forEach { m ->
            val month = MONTHS[m.groupValues[2].take(3)] ?: return@forEach
            build(year(m.groupValues[3]), month, m.groupValues[1].toInt())?.takeIf { plausible(it, limit) }
                ?.let { return it.format(DateTimeFormatter.ISO_LOCAL_DATE) }
        }
        return null
    }

    private fun year(raw: String): Int = raw.toInt().let { if (raw.length == 2) 2000 + it else it }

    private fun build(year: Int, month: Int, day: Int): LocalDate? =
        runCatching { LocalDate.of(year, month, day) }.getOrNull()

    /** Struk tidak dari masa depan, dan tidak lebih tua dari 5 tahun (kemungkinan salah baca). */
    private fun plausible(d: LocalDate, limit: LocalDate?): Boolean =
        limit == null || (!d.isAfter(limit) && !d.isBefore(limit.minusYears(5)))

    // ---- Nama toko -------------------------------------------------------------------------

    private fun merchant(rows: List<String>): String? {
        for (row in rows.take(6)) {
            val text = row.trim()
            val letters = text.count { it.isLetter() }
            if (letters < 3 || letters < text.length / 2) continue
            if (NOT_MERCHANT.any { hasWord(text, it.trim(' ', '.', ':')) }) continue
            if (DATE_NUMERIC.containsMatchIn(text) || TIME.containsMatchIn(text)) continue
            // "TERMINAL: JKT0010", "BERLAKU SAMPAI:" — label isian, bukan nama toko.
            if (Regex("""^[A-Z .]{2,20}:""").containsMatchIn(text)) continue
            return titleCase(text.take(60))
        }
        return null
    }

    /** "INDOMARET CABANG X" → "Indomaret Cabang X"; teks campuran dibiarkan. */
    private fun titleCase(text: String): String =
        if (text.any { it.isLowerCase() }) text
        else text.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase() } }

    // ---- Utilitas --------------------------------------------------------------------------

    /**
     * Huruf besar, spasi rapat, dan salah baca OCR yang umum di ANGKA (`O`→`0`, `l`/`I`→`1`)
     * hanya bila diapit digit/pemisah — kata tidak diubah.
     */
    internal fun normalize(raw: String): String {
        val upper = raw.uppercase().replace('\t', ' ').replace(Regex("\\s+"), " ").trim()
            // "TOTAL:45.000" → "TOTAL: 45.000" (jam "08:15" tidak tersentuh: sebelum titik dua angka).
            .replace(Regex("(?<=[A-Z]):(?=\\d)"), ": ")
        return upper.split(' ').joinToString(" ") { token ->
            val m = NUMBERISH.matchEntire(token) ?: return@joinToString token
            val (prefix, body) = m.destructured
            if (body.none { it.isDigit() }) token
            else prefix + body.map { c -> when (c) { 'O', 'Q', 'D' -> '0'; 'I', 'L' -> '1'; else -> c } }.joinToString("")
        }
    }

    /** Kata yang isinya angka (boleh berawalan RP/IDR) dengan salah baca huruf mirip angka. */
    private val NUMBERISH = Regex("""^(RP\.?|IDR)?([\dOQDIL]+(?:[.,][\dOQDIL]+)*[.,]?-?)$""")

    /** [key] muncul sebagai kata utuh (bukan bagian kata lain: "SUBTOTAL" ≠ "TOTAL"). */
    private fun hasWord(row: String, key: String): Boolean = words(row, key).isNotEmpty()

    private fun words(row: String, key: String): List<IntRange> =
        Regex("(?<![A-Z])" + Regex.escape(key) + "(?![A-Z])").findAll(row).map { it.range }.toList()
}
