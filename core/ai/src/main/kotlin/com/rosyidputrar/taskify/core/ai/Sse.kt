package com.rosyidputrar.taskify.core.ai

/** Satu kejadian Server-Sent Events. */
data class SseEvent(val event: String?, val data: String)

/**
 * Pengurai SSE bertahap (WHATWG): baris `event:` / `data:` dikumpulkan sampai baris kosong.
 * Baris komentar (`:`) dan field lain diabaikan.
 *
 * Pemisah baris yang didukung: `\n`, `\r\n`, dan `\r` — termasuk `\r\n` yang terbelah antar
 * potongan [feed]. Panjang baris dan akumulasi `data:` dibatasi [MAX_LINE_CHARS] (1 MB): sisa
 * baris raksasa dibuang bertahap, bukan ditahan di memori sampai server selesai bicara.
 */
class SseParser(private val maxLineChars: Int = MAX_LINE_CHARS) {
    private val buffer = StringBuilder()
    private var discardingLine = false
    /** Baris raksasa yang dibuang adalah field `data:` → kejadian yang sedang dirakit harus dibuang. */
    private var discardingData = false
    private var event: String? = null
    private val data = StringBuilder()
    private var dataOversize = false
    private var hasData = false

    /** Masukkan potongan teks; kembalikan kejadian yang sudah lengkap. */
    fun feed(chunk: String): List<SseEvent> {
        val out = mutableListOf<SseEvent>()
        if (chunk.isNotEmpty()) buffer.append(chunk)
        while (true) {
            if (discardingLine) {
                val nl = separatorAt(0)
                if (nl < 0) {
                    // Belum ada akhir baris raksasa: buang agar memori tidak tumbuh.
                    if (buffer.length > maxLineChars) buffer.clear()
                    break
                }
                // `\r` di ujung potongan bisa jadi awal `\r\n`; tunggu potongan berikutnya.
                if (buffer[nl] == '\r' && nl == buffer.length - 1) break
                consumeLine(nl)
                if (discardingData) dropOversizeData()
                discardingLine = false
                discardingData = false
                continue
            }
            val nl = separatorAt(0)
            if (nl < 0) {
                if (buffer.length > maxLineChars) {
                    // Ingat apakah baris ini data: sebelum buffer dibuang (prefix hilang).
                    if (!discardingLine) discardingData = buffer.startsWith("data")
                    buffer.clear()
                    discardingLine = true
                }
                break
            }
            if (buffer[nl] == '\r' && nl == buffer.length - 1) break
            if (nl > maxLineChars) {
                // Baris raksasa yang akhirnya menemukan pemisah: buang tanpa substring, dan
                // tandai oversize bila itu baris `data:` agar event parsial tidak dikirim.
                val isData = buffer.startsWith("data")
                consumeLine(nl)
                if (isData) dropOversizeData()
                continue
            }
            val line = buffer.substring(0, nl)
            consumeLine(nl)
            line(line)?.let(out::add)
        }
        return out
    }

    /** Akhir aliran: kejadian terakhir tanpa baris kosong penutup tetap dikirim. */
    fun finish(): List<SseEvent> {
        val out = mutableListOf<SseEvent>()
        if (!discardingLine && buffer.isNotEmpty()) {
            val rest = buffer.toString().removeSuffix("\r")
            buffer.clear()
            if (rest.isNotEmpty()) line(rest)?.let(out::add)
        }
        buffer.clear()
        discardingLine = false
        dispatch()?.let(out::add)
        return out
    }

    private fun separatorAt(from: Int): Int {
        for (i in from until buffer.length) {
            val c = buffer[i]
            if (c == '\n' || c == '\r') return i
        }
        return -1
    }

    /** Hapus baris ke-`nl` beserta pemisahnya; `\r\n` dihitung satu pemisah. */
    private fun consumeLine(nl: Int) {
        var end = nl + 1
        if (buffer[nl] == '\r' && end < buffer.length && buffer[end] == '\n') end++
        buffer.delete(0, end)
    }

    private fun line(line: String): SseEvent? {
        if (line.isEmpty()) return dispatch()
        if (line.startsWith(':')) return null
        val colon = line.indexOf(':')
        val field = if (colon < 0) line else line.substring(0, colon)
        var value = if (colon < 0) "" else line.substring(colon + 1)
        if (value.startsWith(' ')) value = value.substring(1)
        when (field) {
            "event" -> event = value.take(maxLineChars)
            "data" -> appendData(value)
        }
        return null
    }

    /** Buang seluruh event yang sedang dirakit karena salah satu barisnya melebihi batas. */
    private fun dropOversizeData() {
        dataOversize = true
        data.clear()
        hasData = false
    }

    private fun appendData(value: String) {
        if (dataOversize) return
        val extra = if (hasData) 1 else 0
        if (data.length + extra + value.length > maxLineChars) {
            // Satu kejadian melebihi batas: jangan simpan setengah data, buang seluruhnya.
            dataOversize = true
            data.clear()
            hasData = false
            return
        }
        if (hasData) data.append('\n')
        data.append(value)
        hasData = true
    }

    private fun dispatch(): SseEvent? {
        val e = if (hasData && !dataOversize) SseEvent(event, data.toString()) else null
        event = null
        data.clear()
        dataOversize = false
        hasData = false
        return e
    }

    companion object {
        /** Batas satu baris / akumulasi `data:` satu kejadian. */
        const val MAX_LINE_CHARS = 1_000_000
    }
}
