package com.rosyidputrar.taskify.core.domain.vps

/**
 * Penggabungan deret dari cache dan hasil jaringan.
 *
 * Cache bisa lebih tua, hasil jaringan bisa tumpang tindih dengan cache (rentang yang sama
 * diambil lagi), dan keduanya bisa berisi `ts` yang sama dengan nilai berbeda (sampel
 * terlambat masuk dari agent). Aturannya:
 *
 * 1. `ts` yang sama → **data jaringan menang**, karena itu yang paling baru dibaca server.
 * 2. Urut naik menurut `ts` — grafik menggambar dari kiri ke kanan.
 * 3. Simpan [MAX_POINTS] titik terakhir saja; lebih dari itu tidak menambah informasi di
 *    layar 393dp, hanya memori dan waktu gambar.
 */
object VpsSeries {
    const val MAX_POINTS = 240

    fun merge(
        cache: List<VpsSample>,
        live: List<VpsSample>,
        max: Int = MAX_POINTS,
    ): List<VpsSample> {
        val byTs = LinkedHashMap<Long, VpsSample>(cache.size + live.size)
        cache.forEach { byTs[it.ts.toEpochMilli()] = it }
        live.forEach { byTs[it.ts.toEpochMilli()] = it }
        return byTs.values.sortedBy { it.ts }.takeLast(max.coerceAtLeast(1))
    }
}
