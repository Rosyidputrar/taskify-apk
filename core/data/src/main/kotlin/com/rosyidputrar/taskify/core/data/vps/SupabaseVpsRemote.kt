package com.rosyidputrar.taskify.core.data.vps

import com.rosyidputrar.taskify.core.domain.vps.SshTarget
import com.rosyidputrar.taskify.core.domain.vps.VpsAlertConfig
import com.rosyidputrar.taskify.core.domain.vps.VpsHost
import com.rosyidputrar.taskify.core.domain.vps.VpsRange
import com.rosyidputrar.taskify.core.domain.vps.VpsSample
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private const val HOST_COLUMNS =
    "id,name,interval_s,alert_cpu_pct,alert_mem_pct,alert_disk_pct,alert_offline_s," +
        "last_seen_at,ssh_host,ssh_port,ssh_user,last_payload,deleted_at"

private const val SAMPLE_COLUMNS =
    "ts,cpu_pct,load1,uptime_s,mem_used,mem_total,disk_mount,disk_used,disk_total,net_rx_bps,net_tx_bps"

/**
 * Implementasi Postgrest + Edge Functions untuk modul Server.
 *
 * Dua catatan yang menentukan bentuk kode ini:
 *
 * 1. **Semua baris di-decode ke [JsonObject] dulu**, bukan langsung ke DTO. Postgrest bisa
 *    menambahkan kolom (mis. `deleted_at`, `created_at`) dan decoder langsung akan melempar;
 *    dengan JsonObject, kolom baru diabaikan tanpa membongkar kontrak.
 * 2. **`vps_hosts` bukan tabel PowerSync.** Ini satu-satunya tempat di aplikasi yang membaca
 *    data langsung dari server selain brankas Sandi — sengaja, karena metrik tidak disinkronkan
 *    (docs/RANCANGAN-VPS.md bagian 3.3).
 */
class SupabaseVpsRemote(
    private val supabase: SupabaseClient?,
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
) : VpsRemote {

    private fun client(): SupabaseClient = supabase ?: throw VpsException("Server belum dikonfigurasi.")

    override suspend fun hosts(): List<VpsHost> = withContext(Dispatchers.IO) {
        val rows = client().postgrest.from("vps_hosts").select {
            order("created_at", Order.ASCENDING)
        }.decodeList<JsonObject>()
        // Soft delete disaring di sini, bukan lewat filter DSL: `isNull` tidak selalu tersedia
        // di semua versi postgrest-kt, dan menyaring 10 baris di memori tidak ada biayanya.
        rows.filter { it["deleted_at"] == null || it["deleted_at"] is kotlinx.serialization.json.JsonNull }
            .mapNotNull { it.toHost() }
    }

    override suspend fun series(hostId: String, range: VpsRange, now: Instant): List<VpsSample> =
        withContext(Dispatchers.IO) {
            val (from, to) = range.window(now)
            val params = buildJsonObject {
                put("p_host", hostId)
                put("p_from", from.toString())
                put("p_to", to.toString())
                put("p_buckets", range.buckets)
            }
            client().postgrest.rpc("vps_series", params).decodeList<JsonObject>()
                .mapNotNull { it.toSample() }
                .sortedBy { it.ts }
        }

    override suspend fun latest(hostId: String): VpsSample? = withContext(Dispatchers.IO) {
        client().postgrest.from("vps_samples").select(
            io.github.jan.supabase.postgrest.query.Columns.list(*SAMPLE_COLUMNS.split(",").toTypedArray()),
        ) {
            filter { eq("host_id", hostId) }
            order("ts", Order.DESCENDING)
            limit(1)
        }.decodeList<JsonObject>().firstOrNull()?.toSample()
    }

    private fun JsonObject.toHost(): VpsHost? = runCatching {
        json.decodeFromJsonElement(HostDto.serializer(), this).toDomain()
    }.getOrNull()

    private fun JsonObject.toSample(): VpsSample? = runCatching {
        json.decodeFromJsonElement(SampleDto.serializer(), this).toDomain()
    }.getOrNull()

    companion object {
        /** Kolom yang dibaca; dipakai juga oleh tes agar nama kolom tidak menyimpang. */
        internal fun hostColumns() = HOST_COLUMNS
        internal fun sampleColumns() = SAMPLE_COLUMNS
    }
}

/**
 * Jalur tulis. Token ingest hanya muncul di respons `create`/`rotate` — tidak pernah dibaca
 * ulang dari server, karena yang disimpan di database hanya hash-nya.
 */
class SupabaseVpsAdmin(
    private val supabase: SupabaseClient?,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : VpsAdmin {

    private suspend fun call(body: JsonObject): JsonObject {
        val client = supabase ?: throw VpsException("Server belum dikonfigurasi.")
        val response = try {
            client.functions.invoke("vps-hosts") {
                setBody(TextContent(body.toString(), ContentType.Application.Json))
            }
        } catch (e: RestException) {
            val detail = runCatching { json.parseToJsonElement(e.response.bodyAsText()).jsonObject }.getOrNull()
            val code = detail?.get("code")?.jsonPrimitive?.content
            val message = detail?.get("error")?.jsonPrimitive?.content
            throw VpsException(message ?: e.description ?: "Server menolak permintaan.", code, e)
        } catch (e: VpsException) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw VpsException("Butuh koneksi internet.", cause = e)
        }
        return runCatching { json.parseToJsonElement(response.bodyAsText()).jsonObject }
            .getOrElse { throw VpsException("Respons server tidak valid.") }
    }

    override suspend fun create(input: NewHost): CreatedHost {
        val body = buildJsonObject {
            put("action", "create")
            put("name", input.name)
            put("intervalS", input.intervalS)
            put("alerts", input.alerts.toJson())
            input.ssh?.let { put("ssh", it.toJson()) }
            input.pubkey?.let { put("pubkey", it) }
            input.deviceId?.let { put("deviceId", it) }
        }
        val response = call(body)
        val host = response["host"]?.jsonObject?.toApiHost()
            ?: throw VpsException("Respons server tidak lengkap.")
        return CreatedHost(
            host = host,
            token = response["token"]?.jsonPrimitive?.content ?: throw VpsException("Token tidak diterima."),
            installCommand = response["installCommand"]?.let { if (it is kotlinx.serialization.json.JsonNull) null else it.jsonPrimitive.content },
        )
    }

    override suspend fun rotate(hostId: String): RotatedToken {
        val response = call(buildJsonObject {
            put("action", "rotate")
            put("hostId", hostId)
        })
        return RotatedToken(
            token = response["token"]?.jsonPrimitive?.content ?: throw VpsException("Token tidak diterima."),
            installCommand = response["installCommand"]?.let { if (it is kotlinx.serialization.json.JsonNull) null else it.jsonPrimitive.content },
        )
    }

    override suspend fun update(
        hostId: String,
        name: String?,
        intervalS: Int?,
        alerts: VpsAlertConfig?,
        clearSsh: Boolean,
        ssh: SshTarget?,
    ): VpsHost {
        val body = buildJsonObject {
            put("action", "update")
            put("hostId", hostId)
            name?.let { put("name", it) }
            intervalS?.let { put("intervalS", it) }
            alerts?.let { put("alerts", it.toJson()) }
            if (clearSsh) put("ssh", kotlinx.serialization.json.JsonNull)
            else ssh?.let { put("ssh", it.toJson()) }
        }
        val response = call(body)
        return response["host"]?.jsonObject?.toApiHost()
            ?: throw VpsException("Respons server tidak lengkap.")
    }

    override suspend fun delete(hostId: String) {
        call(buildJsonObject {
            put("action", "delete")
            put("hostId", hostId)
        })
    }

    override suspend fun registerKey(hostId: String, deviceId: String, pubkey: String) {
        call(buildJsonObject {
            put("action", "register-key")
            put("hostId", hostId)
            put("deviceId", deviceId)
            put("pubkey", pubkey)
        })
    }
}

/** Bentuk host dari Edge Function memakai camelCase (berbeda dari baris Postgrest). */
internal fun JsonObject.toApiHost(): VpsHost? = runCatching {
    // Edge Function mengirim `"ssh": null` untuk host tanpa SSH; `.jsonObject` pada
    // JsonNull melempar, jadi ambil objek hanya bila memang objek.
    val alerts = this["alerts"] as? JsonObject
    val ssh = this["ssh"] as? JsonObject
    VpsHost(
        id = this["id"]!!.jsonPrimitive.content,
        name = this["name"]!!.jsonPrimitive.content,
        intervalS = this["intervalS"]?.jsonPrimitive?.content?.toIntOrNull() ?: 60,
        lastSeenAt = this["lastSeenAt"]?.jsonPrimitive?.contentOrNull?.toInstantOrNull(),
        alerts = VpsAlertConfig(
            cpuPct = alerts?.get("cpuPct")?.jsonPrimitive?.content?.toIntOrNull() ?: 90,
            memPct = alerts?.get("memPct")?.jsonPrimitive?.content?.toIntOrNull() ?: 90,
            diskPct = alerts?.get("diskPct")?.jsonPrimitive?.content?.toIntOrNull() ?: 90,
            offlineSeconds = alerts?.get("offlineS")?.jsonPrimitive?.content?.toIntOrNull() ?: 300,
        ),
        ssh = ssh?.let {
            SshTarget(
                host = it["host"]?.jsonPrimitive?.content.orEmpty(),
                user = it["user"]?.jsonPrimitive?.content.orEmpty(),
                port = it["port"]?.jsonPrimitive?.content?.toIntOrNull() ?: 22,
            )
        },
    )
}.getOrNull()

private fun VpsAlertConfig.toJson(): JsonObject = buildJsonObject {
    put("cpuPct", cpuPct)
    put("memPct", memPct)
    put("diskPct", diskPct)
    put("offlineS", offlineSeconds)
}

private fun SshTarget.toJson(): JsonObject = buildJsonObject {
    put("host", host)
    put("port", port)
    put("user", user)
}
