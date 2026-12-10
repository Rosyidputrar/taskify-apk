package com.rosyidputrar.taskify.core.domain.vps

import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Model VPS untuk lapisan tampilan.
 *
 * Semua angka boleh `null`: agent bisa gagal membaca satu bagian `/proc` tanpa menggagalkan
 * seluruh sampel. `null` berarti "tidak terbaca", bukan nol — dan UI wajib membedakannya.
 */
data class VpsSample(
    val ts: Instant,
    val cpuPct: Double? = null,
    val load1: Double? = null,
    val uptimeS: Long? = null,
    val memUsed: Long? = null,
    val memTotal: Long? = null,
    val diskMount: String? = null,
    val diskUsed: Long? = null,
    val diskTotal: Long? = null,
    val netRxBps: Long? = null,
    val netTxBps: Long? = null,
)

/** Satu mount pada payload terakhir (rincian yang tidak masuk deret waktu). */
data class VpsDisk(val mount: String, val used: Long, val total: Long) {
    val ratio: Double get() = if (total <= 0) 0.0 else used.toDouble() / total
}

data class VpsAlertConfig(
    val cpuPct: Int = 90,
    val memPct: Int = 90,
    val diskPct: Int = 90,
    val offlineSeconds: Int = 300,
)

data class SshTarget(
    val host: String,
    val user: String,
    val port: Int = 22,
    /** Fingerprint SHA256 kunci host (base64), diisi setelah koneksi pertama. */
    val hostKey: String? = null,
)

data class VpsHost(
    val id: String,
    val name: String,
    val intervalS: Int = 60,
    val lastSeenAt: Instant? = null,
    val alerts: VpsAlertConfig = VpsAlertConfig(),
    val ssh: SshTarget? = null,
    /** Payload terakhir: rincian per-mount, hanya tersedia bila host pernah mengirim. */
    val disks: List<VpsDisk> = emptyList(),
)

/** Rentang grafik; [buckets] = jumlah titik yang diminta dari `vps_series`. */
enum class VpsRange(val label: String, val seconds: Long, val buckets: Int) {
    Hour("1 j", 3_600, 60),
    SixHours("6 j", 21_600, 72),
    Day("24 j", 86_400, 96),
    Week("7 h", 604_800, 84),
    ;

    fun window(now: Instant): Pair<Instant, Instant> = now.minusSeconds(seconds) to now
}

enum class VpsHealth { Online, Stale, Offline, Unknown }

object VpsHealthRule {
    /** Umur data terakhir, dalam detik; `null` bila host belum pernah mengirim. */
    fun ageSeconds(host: VpsHost, now: Instant): Long? =
        host.lastSeenAt?.let { Duration.between(it, now).seconds.coerceAtLeast(0) }

    /**
     * Online ≤ 1,5× interval, Stale ≤ 3× interval (minimum 5 menit), selebihnya Offline.
     * Ambang minimum mencegah host berinterval 30 detik berkedip offline hanya karena satu
     * pengiriman meleset.
     */
    fun of(host: VpsHost, now: Instant): VpsHealth {
        val age = ageSeconds(host, now) ?: return VpsHealth.Unknown
        val interval = host.intervalS.coerceAtLeast(30).toLong()
        val online = interval * 3 / 2
        val stale = maxOf(interval * 3, 300)
        return when {
            age <= online -> VpsHealth.Online
            age <= stale -> VpsHealth.Stale
            else -> VpsHealth.Offline
        }
    }
}

/**
 * Persentase pemakaian memori; `null` bila salah satu angka tidak terbaca.
 *
 * `null` bukan nol: agent bisa gagal membaca `/proc/meminfo` sementara CPU tetap terkirim.
 */
fun VpsSample.memoryRatio(): Double? {
    val used = memUsed
    val total = memTotal
    return if (used != null && total != null && total > 0) used * 100.0 / total else null
}

/** Persentase disk pada sampel ini (mount terburuk saat itu, bukan rata-rata). */
fun VpsSample.diskRatio(): Double? {
    val used = diskUsed
    val total = diskTotal
    return if (used != null && total != null && total > 0) used * 100.0 / total else null
}

/** Mount terburuk dari payload terakhir; dipakai bila sampel tidak membawa angka disk. */
fun VpsHost.worstDiskRatio(): Double? = disks.maxOfOrNull { it.ratio }?.times(100)

/** Format angka gaya Indonesia (koma desimal, satuan biner). */
object VpsFormat {
    private val ID: Locale = Locale.forLanguageTag("id-ID")
    private val WIB: ZoneOffset = ZoneOffset.ofHours(7)
    private val clock = DateTimeFormatter.ofPattern("HH.mm").withZone(WIB)

    fun percent(value: Double?): String {
        if (value == null || value.isNaN()) return "—"
        val v = value.coerceIn(0.0, 100.0)
        return if (abs(v - v.roundToInt()) < 0.05) "${v.roundToInt()} %" else String.format(ID, "%.1f", v) + " %"
    }

    fun bytes(value: Long?): String {
        if (value == null || value < 0) return "—"
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var v = value.toDouble()
        var unit = 0
        while (v >= 1024 && unit < units.lastIndex) {
            v /= 1024
            unit++
        }
        val text = when {
            unit == 0 -> v.toLong().toString()
            v >= 100 -> String.format(ID, "%.0f", v)
            else -> String.format(ID, "%.1f", v)
        }
        return "$text ${units[unit]}"
    }

    fun rate(value: Long?): String = if (value == null) "—" else bytes(value) + "/dtk"

    fun clock(instant: Instant): String = clock.format(instant)

    /** `12 hari`, `3 j 41 mnt`, `8 mnt`. */
    fun duration(seconds: Long?): String {
        if (seconds == null || seconds < 0) return "—"
        val days = seconds / 86_400
        if (days >= 1) return "$days hari"
        val hours = seconds / 3_600
        if (hours >= 1) return "$hours j ${(seconds % 3_600) / 60} mnt"
        val minutes = seconds / 60
        return if (minutes >= 1) "$minutes mnt" else "$seconds dtk"
    }

    /** `12 dtk lalu`, `14 mnt lalu`, `2 j lalu`. */
    fun age(seconds: Long?): String {
        if (seconds == null) return "belum pernah"
        return when {
            seconds < 60 -> "$seconds dtk lalu"
            seconds < 3_600 -> "${seconds / 60} mnt lalu"
            seconds < 86_400 -> "${seconds / 3_600} j lalu"
            else -> "${seconds / 86_400} hr lalu"
        }
    }

    /** `12,4` tanpa satuan — untuk label sumbu dan bubble. */
    fun decimal(value: Double): String = String.format(ID, "%.1f", value)
}
