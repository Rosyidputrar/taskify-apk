package com.rosyidputrar.taskify.core.domain.vps

import java.time.Duration
import java.time.Instant

/**
 * Evaluasi alarm metrik.
 *
 * Semua aturan di sini murni: tidak ada jam sistem, tidak ada I/O. Pemanggil memberi `now`,
 * sehingga hasilnya bisa diuji dan tidak berubah-ubah antar perangkat.
 *
 * Dua hal yang membuat alarm ini tidak menyebalkan:
 *
 * 1. **Histeresis.** Alarm yang sedang menyala baru padam ketika nilai turun di bawah
 *    `ambang − 5`, bukan tepat di ambang. Tanpa ini, beban yang berayun di 89–91 % akan
 *    mengirim notifikasi tiap 15 menit sepanjang hari.
 * 2. **Cooldown.** Satu notifikasi per jenis per 30 menit, dihitung pemanggil lewat
 *    [VpsCooldown]. Alarm tetap "menyala" (dipakai untuk histeresis), hanya pemberitahuannya
 *    yang ditahan.
 */
enum class VpsAlertKind(val label: String) {
    Cpu("CPU"),
    Memory("Memori"),
    Disk("Disk"),
    Offline("Offline"),
}

data class VpsAlert(
    val kind: VpsAlertKind,
    /** Persen untuk Cpu/Memory/Disk; detik tanpa data untuk Offline. */
    val value: Double,
    val threshold: Double,
    /**
     * Cukup jauh di atas ambang sehingga pantas menembus jam tenang: `≥ ambang + 5`,
     * atau offline `≥ 2×` ambang.
     */
    val danger: Boolean,
    val message: String,
)

data class VpsAlertState(
    /** Jenis yang menyala setelah evaluasi ini — berikan kembali pada evaluasi berikutnya. */
    val firing: Set<VpsAlertKind>,
    /** Jenis yang BARU menyala; hanya ini yang perlu diberi tahu. */
    val raised: List<VpsAlert>,
)

object VpsAlerts {
    /** Penurunan yang dibutuhkan sebelum alarm padam (poin persen). */
    const val HYSTERESIS = 5.0

    /** Rata-rata tiga sampel terakhir: satu lonjakan sesaat bukan alasan membangunkan orang. */
    private const val CPU_WINDOW = 3

    fun evaluate(
        host: VpsHost,
        series: List<VpsSample>,
        now: Instant,
        firing: Set<VpsAlertKind> = emptySet(),
    ): VpsAlertState {
        val config = host.alerts
        val last = series.lastOrNull()
        val active = LinkedHashSet<VpsAlertKind>()
        val raised = ArrayList<VpsAlert>()

        fun consider(
            kind: VpsAlertKind,
            value: Double?,
            threshold: Double,
            danger: Boolean,
            message: (Double) -> String,
        ) {
            if (value == null || value.isNaN()) return
            // Menyala: ≥ ambang. Tetap menyala: > ambang − histeresis.
            val on = if (kind in firing) value > threshold - HYSTERESIS else value >= threshold
            if (!on) return
            active += kind
            if (kind !in firing) raised += VpsAlert(kind, value, threshold, danger, message(value))
        }

        val cpuValues = series.asSequence().mapNotNull { it.cpuPct }.toList().takeLast(CPU_WINDOW)
        val cpu = cpuValues.takeIf { it.isNotEmpty() }?.average()
        consider(
            VpsAlertKind.Cpu,
            cpu,
            config.cpuPct.toDouble(),
            danger = cpu != null && cpu >= config.cpuPct + HYSTERESIS,
            message = { "CPU ${VpsFormat.percent(it)} selama ${cpuValues.size} menit terakhir" },
        )

        val mem = last?.memoryRatio()
        consider(
            VpsAlertKind.Memory,
            mem,
            config.memPct.toDouble(),
            danger = mem != null && mem >= config.memPct + HYSTERESIS,
            message = { "Memori ${VpsFormat.percent(it)} (${VpsFormat.bytes(last?.memUsed)} / ${VpsFormat.bytes(last?.memTotal)})" },
        )

        // Disk memakai sampel terakhir; kalau sampel tidak membawa angka, pakai mount terburuk
        // dari payload terakhir — data yang sama, hanya jalur yang berbeda.
        val disk = last?.diskRatio() ?: host.worstDiskRatio()
        val mount = last?.diskMount
        consider(
            VpsAlertKind.Disk,
            disk,
            config.diskPct.toDouble(),
            danger = disk != null && disk >= maxOf(config.diskPct + HYSTERESIS, 95.0),
            message = {
                buildString {
                    if (!mount.isNullOrBlank()) append("$mount ")
                    append(VpsFormat.percent(it))
                    if (last?.diskUsed != null && last.diskTotal != null) {
                        append(" (${VpsFormat.bytes(last.diskUsed)} / ${VpsFormat.bytes(last.diskTotal)})")
                    }
                }
            },
        )

        val age = VpsHealthRule.ageSeconds(host, now)?.toDouble()
        val offlineS = config.offlineSeconds.toDouble()
        consider(
            VpsAlertKind.Offline,
            age,
            offlineS,
            danger = age != null && age >= offlineS * 2,
            message = { "Diam ${VpsFormat.duration(it.toLong())} — periksa agent di VPS" },
        )

        return VpsAlertState(active, raised)
    }
}

/** Cooldown pemberitahuan: satu per jenis per jendela waktu. */
object VpsCooldown {
    val WINDOW: Duration = Duration.ofMinutes(30)

    fun canNotify(lastNotifiedAt: Instant?, now: Instant): Boolean =
        lastNotifiedAt == null || Duration.between(lastNotifiedAt, now) >= WINDOW

    /** Saring alarm yang masih dalam masa tenang. */
    fun due(
        alerts: List<VpsAlert>,
        lastNotified: Map<VpsAlertKind, Instant>,
        now: Instant,
    ): List<VpsAlert> = alerts.filter { canNotify(lastNotified[it.kind], now) }
}
