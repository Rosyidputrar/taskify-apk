package com.rosyidputrar.taskify.core.common

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Timestamp ISO UTC dengan presisi milidetik, persis seperti `new Date().toISOString()` di webapp
 * (`2026-11-15T11:13:11.000Z`). Format yang sama membuat urutan teks = urutan waktu di SQLite.
 */
object Timestamps {
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    fun nowIso(nowMillis: Long = System.currentTimeMillis()): String = format(nowMillis)

    fun format(epochMillis: Long): String = formatter.format(Instant.ofEpochMilli(epochMillis))

    /**
     * Membaca timestamp yang beredar di database. Baris hasil sinkron PowerSync/Supabase memakai
     * bentuk `2026-11-01 00:00:00Z` / `+00:00` (spasi), sedangkan tulisan lokal memakai `T…Z`.
     * Keduanya harus menghasilkan milidetik yang sama supaya pengurutan & penjagaan "selalu naik"
     * tetap benar setelah data tersinkron.
     */
    fun parseMillis(value: String): Long? {
        val text = value.trim()
        if (text.length <= 10 || (text[10] != ' ' && text[10] != 'T')) return null
        var isoish = if (text[10] == ' ') text.replaceRange(10, 11, "T") else text
        // PostgREST/Supabase kadang mengirim offset kompak (+0700/+00); ISO_OFFSET_DATE_TIME
        // menuntut titik dua. Format lain dibiarkan apa adanya.
        isoish = isoish.replace(Regex("([+-]\\d{2})(\\d{2})$"), "$1:$2")
            .replace(Regex("([+-]\\d{2})$"), "$1:00")
        runCatching { Instant.parse(isoish).toEpochMilli() }.getOrNull()?.let { return it }
        runCatching { OffsetDateTime.parse(isoish).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
        return runCatching {
            LocalDateTime.parse(isoish.removeSuffix("Z")).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
    }
}
