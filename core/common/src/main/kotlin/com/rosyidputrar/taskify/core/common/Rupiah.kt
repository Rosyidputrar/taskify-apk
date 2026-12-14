package com.rosyidputrar.taskify.core.common

import kotlin.math.absoluteValue

/**
 * Uang selalu integer rupiah (sama dengan skema server) — tidak pernah Float/Double.
 */
object Rupiah {
    /** `1250000` → `Rp 1.250.000`; negatif → `−Rp 1.250.000`. */
    fun format(amount: Long, withSymbol: Boolean = true): String {
        val digits = groupThousands(amount.absoluteValue)
        val body = if (withSymbol) "Rp $digits" else digits
        return if (amount < 0) "−$body" else body
    }

    /** Format ringkas untuk chip & grafik: `1,2 jt`, `350 rb`. */
    fun compact(amount: Long): String {
        val abs = amount.absoluteValue
        val sign = if (amount < 0) "−" else ""
        return when {
            abs >= 1_000_000_000 -> sign + oneDecimal(abs, 1_000_000_000) + " M"
            abs >= 1_000_000 -> sign + oneDecimal(abs, 1_000_000) + " jt"
            abs >= 1_000 -> sign + oneDecimal(abs, 1_000) + " rb"
            else -> sign + abs.toString()
        }
    }

    private val SUFFIX = mapOf(
        "rb" to 1_000L, "ribu" to 1_000L, "k" to 1_000L,
        "jt" to 1_000_000L, "juta" to 1_000_000L, "m" to 1_000_000L,
        "mil" to 1_000_000_000L, "miliar" to 1_000_000_000L,
    )

    /**
     * Membaca input bebas ala Indonesia → integer rupiah:
     * `25000`, `25.000`, `Rp 25.000`, `25rb`, `25k`, `1,5jt`, `1.5 juta`, `2m` (= 2 juta).
     *
     * Tanpa sufiks, pemisah terakhir adalah desimal **hanya** bila di belakangnya ada 1–2 digit
     * (`1.500.000,00` → 1.500.000; `25.000,50` → 25.001). Selain itu titik/koma dianggap pemisah
     * ribuan (`25.000` → 25.000). Sebelumnya semua pemisah dibuang, sehingga nominal hasil tempel
     * dari SMS/m-banking seperti `Rp 1.500.000,00` terbaca 100× lebih besar.
     *
     * Dengan sufiks, titik/koma TERAKHIR selalu desimal (`1,5jt` = 1,5 juta; `1.250 rb` = 1.250).
     */
    fun parse(input: String): Long? {
        val raw = input.trim().lowercase().replace(Regex("^rp\\.?\\s*"), "")
        val match = Regex("^([\\d.,\\s]+)\\s*([a-z]*)$").find(raw) ?: return null
        val numPart = match.groupValues[1]
        val suffix = match.groupValues[2]
        val multiplier = if (suffix.isEmpty()) 1L else SUFFIX[suffix] ?: return null
        var normalized = numPart.replace(Regex("\\s"), "")
        if (multiplier == 1L) {
            normalized = normalizeUnsuffixed(normalized)
        } else {
            normalized = normalized.replace(',', '.').let { n ->
                val last = n.lastIndexOf('.')
                if (last == -1) n else n.substring(0, last).replace(".", "") + "." + n.substring(last + 1)
            }
        }
        val value = normalized.toBigDecimalOrNull() ?: return null
        if (value.signum() < 0) return null
        // toLong() membungkus (wrap) nilai > Long.MAX_VALUE menjadi angka lain — bisa positif.
        // longValueExact() melempar ArithmeticException sehingga input raksasa ditolak (null).
        val scaled = value.multiply(multiplier.toBigDecimal()).setScale(0, java.math.RoundingMode.HALF_UP)
        return try {
            scaled.toBigIntegerExact().longValueExact()
        } catch (e: ArithmeticException) {
            null
        }
    }

    /**
     * Tanpa sufiks: pemisah terakhir = desimal bila di belakangnya 1–2 digit, selain itu ribuan.
     * Contoh: `1.500.000,00` → `1500000.00`, `25.000,50` → `25000.50`, `25.000` → `25000`.
     */
    private fun normalizeUnsuffixed(number: String): String {
        val lastSeparator = number.indexOfLast { it == '.' || it == ',' }
        if (lastSeparator == -1) return number
        val decimals = number.length - lastSeparator - 1
        if (decimals !in 1..2) return number.replace(".", "").replace(",", "")
        val whole = number.substring(0, lastSeparator).replace(".", "").replace(",", "")
        val fraction = number.substring(lastSeparator + 1)
        return if (whole.isEmpty()) "0.$fraction" else "$whole.$fraction"
    }

    /** True bila input tampak sedang diketik menuju sufiks valid ("25r" → "25rb"): jangan tampilkan error dulu. */
    fun isIncomplete(input: String): Boolean {
        val raw = input.trim().lowercase().replace(Regex("^rp\\.?\\s*"), "")
        val typed = Regex("^[\\d.,\\s]*\\d[\\d.,\\s]*\\s*([a-z]+)$").find(raw)?.groupValues?.get(1) ?: return false
        return SUFFIX.keys.any { it != typed && it.startsWith(typed) }
    }

    private fun groupThousands(value: Long): String =
        value.toString().reversed().chunked(3).joinToString(".").reversed()

    private fun oneDecimal(value: Long, unit: Long): String {
        val tenths = (value * 10 + unit / 2) / unit
        val whole = tenths / 10
        val frac = tenths % 10
        return if (frac == 0L) whole.toString() else "$whole,$frac"
    }
}
