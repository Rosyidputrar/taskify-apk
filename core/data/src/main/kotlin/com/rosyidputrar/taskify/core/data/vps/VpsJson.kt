package com.rosyidputrar.taskify.core.data.vps

import com.rosyidputrar.taskify.core.domain.vps.SshTarget
import com.rosyidputrar.taskify.core.domain.vps.VpsAlertConfig
import com.rosyidputrar.taskify.core.domain.vps.VpsDisk
import com.rosyidputrar.taskify.core.domain.vps.VpsHost
import com.rosyidputrar.taskify.core.domain.vps.VpsSample
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Bentuk JSON yang datang dari Postgrest/RPC dan bentuk yang disimpan di cache.
 *
 * DTO dipakai dua arah supaya hanya ada satu pemetaan ke domain. Nilai waktu dari Postgres
 * bisa berupa `2026-12-10T07:02:00.123456+00:00` (Postgrest) atau `2026-12-10 07:02:00+00`
 * (hasil `::text`), jadi [toInstantOrNull] menerima keduanya — jangan `Instant.parse` mentah.
 */
@Serializable
internal data class HostDto(
    val id: String,
    val name: String,
    @SerialName("interval_s") val intervalS: Int = 60,
    @SerialName("alert_cpu_pct") val alertCpuPct: Int = 90,
    @SerialName("alert_mem_pct") val alertMemPct: Int = 90,
    @SerialName("alert_disk_pct") val alertDiskPct: Int = 90,
    @SerialName("alert_offline_s") val alertOfflineS: Int = 300,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
    @SerialName("ssh_host") val sshHost: String? = null,
    @SerialName("ssh_port") val sshPort: Int? = null,
    @SerialName("ssh_user") val sshUser: String? = null,
    @SerialName("last_payload") val lastPayload: JsonObject? = null,
)

internal fun HostDto.toDomain(): VpsHost = VpsHost(
    id = id,
    name = name,
    intervalS = intervalS,
    lastSeenAt = lastSeenAt?.toInstantOrNull(),
    alerts = VpsAlertConfig(
        cpuPct = alertCpuPct,
        memPct = alertMemPct,
        diskPct = alertDiskPct,
        offlineSeconds = alertOfflineS,
    ),
    ssh = sshHost?.let { SshTarget(host = it, user = sshUser.orEmpty(), port = sshPort ?: 22) },
    disks = lastPayload.disks(),
)

/** `last_payload.disk` — rincian per-mount dari kiriman agent terakhir. */
internal fun JsonObject?.disks(): List<VpsDisk> {
    val array = this?.get("disk") as? JsonArray ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val mount = obj["mount"]?.jsonPrimitive?.content ?: return@mapNotNull null
        val total = obj["total"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
        val used = obj["used"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
        if (total <= 0) null else VpsDisk(mount, used, total)
    }
}

/** Satu baris `vps_samples` atau satu ember `vps_series`. */
@Serializable
internal data class SampleDto(
    val ts: String? = null,
    val bucket: String? = null,
    @SerialName("cpu_pct") val cpuPct: Double? = null,
    val load1: Double? = null,
    @SerialName("uptime_s") val uptimeS: Long? = null,
    @SerialName("mem_used") val memUsed: Long? = null,
    @SerialName("mem_total") val memTotal: Long? = null,
    @SerialName("disk_mount") val diskMount: String? = null,
    @SerialName("disk_used") val diskUsed: Long? = null,
    @SerialName("disk_total") val diskTotal: Long? = null,
    @SerialName("net_rx_bps") val netRxBps: Long? = null,
    @SerialName("net_tx_bps") val netTxBps: Long? = null,
) {
    fun toDomain(): VpsSample? {
        val at = (ts ?: bucket)?.toInstantOrNull() ?: return null
        return VpsSample(
            ts = at,
            cpuPct = cpuPct,
            load1 = load1,
            uptimeS = uptimeS,
            memUsed = memUsed,
            memTotal = memTotal,
            diskMount = diskMount,
            diskUsed = diskUsed,
            diskTotal = diskTotal,
            netRxBps = netRxBps,
            netTxBps = netTxBps,
        )
    }
}

internal fun VpsSample.toDto(): SampleDto = SampleDto(
    ts = ts.toString(),
    cpuPct = cpuPct,
    load1 = load1,
    uptimeS = uptimeS,
    memUsed = memUsed,
    memTotal = memTotal,
    diskMount = diskMount,
    diskUsed = diskUsed,
    diskTotal = diskTotal,
    netRxBps = netRxBps,
    netTxBps = netTxBps,
)

/** Deret tersimpan untuk satu (host, rentang). */
@Serializable
internal data class CachedSeriesDto(
    val savedAt: String? = null,
    val points: List<SampleDto> = emptyList(),
)

/**
 * ISO-8601 versi Postgrest (`…T07:02:00.123456+00:00`), `OffsetDateTime`, atau
 * `yyyy-MM-dd HH:mm:ss[.ffffff]` tanpa zona (dianggap UTC, seperti `timestamptz` yang dikirim
 * tanpa offset). Jangan `Instant.parse` mentah: bentuk pertama dan ketiga akan melempar.
 */
internal fun String.toInstantOrNull(): Instant? {
    if (isBlank()) return null
    return runCatching { Instant.parse(this) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(this).toInstant() }.getOrNull()
        ?: runCatching {
            LocalDateTime.parse(trim(), DateTimeFormatter.ISO_LOCAL_DATE_TIME).toInstant(ZoneOffset.UTC)
        }.getOrNull()
}
