package com.rosyidputrar.taskify.feature.vps

import com.rosyidputrar.taskify.core.domain.vps.VpsDisk
import com.rosyidputrar.taskify.core.domain.vps.VpsHealth
import com.rosyidputrar.taskify.core.domain.vps.VpsHost
import com.rosyidputrar.taskify.core.domain.vps.VpsRange
import com.rosyidputrar.taskify.core.domain.vps.VpsSample

/**
 * State yang sudah diputuskan untuk lapisan tampilan: kesehatan, umur data, dan sampel sudah
 * dihitung ViewModel — layar tidak boleh membaca jam sistem sendiri (agar deterministik dan
 * bisa diuji).
 *
 * [VpsHostUi.history] untuk kartu daftar hanya berisi 60 titik terakhir (sparkline); deret penuh
 * per rentang ada di [VpsDetailUi.points].
 */
data class VpsHostUi(
    val host: VpsHost,
    val health: VpsHealth,
    val ageSeconds: Long?,
    val latest: VpsSample?,
    val history: List<VpsSample> = emptyList(),
)

data class VpsDetailUi(
    val host: VpsHost,
    val range: VpsRange,
    val points: List<VpsSample>,
    val health: VpsHealth,
    val ageSeconds: Long?,
    val disks: List<VpsDisk> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    /** Indeks titik yang disorot crosshair; null = tampilkan nilai terakhir. */
    val scrubAt: Int? = null,
)

/** Persentase pemakaian memori; null bila salah satu angka tidak terbaca. */
internal fun VpsSample.memoryRatio(): Double? {
    val used = memUsed
    val total = memTotal
    return if (used != null && total != null && total > 0) used * 100.0 / total else null
}

/** Persentase disk terburuk pada sampel ini (mount terburuk, bukan rata-rata). */
internal fun VpsSample.diskRatio(): Double? {
    val used = diskUsed
    val total = diskTotal
    return if (used != null && total != null && total > 0) used * 100.0 / total else null
}

internal fun VpsHost.worstDiskRatio(): Double? = disks.maxOfOrNull { it.ratio }?.times(100)
