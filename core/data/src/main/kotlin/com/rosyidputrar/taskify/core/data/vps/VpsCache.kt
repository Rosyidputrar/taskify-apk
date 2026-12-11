package com.rosyidputrar.taskify.core.data.vps

import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.rosyidputrar.taskify.core.domain.vps.VpsHost
import com.rosyidputrar.taskify.core.domain.vps.VpsRange
import com.rosyidputrar.taskify.core.domain.vps.VpsSample
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val Context.vpsStore: DataStore<Preferences> by preferencesDataStore(name = "vps_cache")

/**
 * Cache metrik di DataStore.
 *
 * Ditulis sebagai dua blob JSON, bukan puluhan kunci: yang dibutuhkan layar hanya "semua host"
 * dan "deret untuk (host, rentang)", dan menulis satu blob berarti satu transaksi atomik —
 * tidak ada keadaan setengah jadi saat aplikasi dibunuh di tengah tulis.
 *
 * Ukuran: 10 host × 4 rentang × ≤240 titik × ±40 byte ≈ 360 KB. Masih jauh di bawah batas
 * nyaman DataStore (beberapa MB).
 */
class DataStoreVpsCache(private val context: Context) : VpsCacheStore {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val hostSerializer = MapSerializer(String.serializer(), HostDto.serializer())
    private val seriesSerializer =
        MapSerializer(String.serializer(), MapSerializer(String.serializer(), CachedSeriesDto.serializer()))

    override fun hosts(): Flow<List<VpsHost>> = context.vpsStore.data.map { prefs ->
        prefs[HOSTS]?.let { raw ->
            runCatching { json.decodeFromString(hostSerializer, raw) }.getOrNull()
                ?.values?.map { it.toDomain() }
        }.orEmpty()
    }

    override fun series(hostId: String, range: VpsRange): Flow<CachedSeries> =
        context.vpsStore.data.map { prefs -> readSeries(prefs, hostId, range) }

    override suspend fun putHosts(hosts: List<VpsHost>) {
        context.vpsStore.edit { prefs ->
            // `deleted_at` tidak dikirim ke DTO: yang tersimpan hanya host yang masih hidup.
            prefs[HOSTS] = json.encodeToString(hostSerializer, hosts.associate { it.id to it.toDto() })
        }
    }

    override suspend fun putSeries(
        hostId: String,
        range: VpsRange,
        points: List<VpsSample>,
        savedAt: Instant,
    ) {
        context.vpsStore.edit { prefs ->
            val all = prefs[SERIES]?.let { raw ->
                runCatching { json.decodeFromString(seriesSerializer, raw) }.getOrNull()
            }.orEmpty().toMutableMap()
            val perHost = all[hostId].orEmpty().toMutableMap()
            perHost[range.name] = CachedSeriesDto(
                savedAt = savedAt.toString(),
                points = points.map { it.toDto() },
            )
            all[hostId] = perHost
            prefs[SERIES] = json.encodeToString(seriesSerializer, all)
        }
    }

    override suspend fun clear() {
        context.vpsStore.edit { prefs ->
            prefs.remove(HOSTS)
            prefs.remove(SERIES)
        }
    }

    private fun readSeries(prefs: Preferences, hostId: String, range: VpsRange): CachedSeries {
        val all = prefs[SERIES]?.let { raw ->
            runCatching { json.decodeFromString(seriesSerializer, raw) }.getOrNull()
        }.orEmpty()
        val entry = all[hostId]?.get(range.name) ?: return CachedSeries(emptyList(), null)
        return CachedSeries(
            points = entry.points.mapNotNull { it.toDomain() }.sortedBy { it.ts },
            savedAt = entry.savedAt?.toInstantOrNull(),
        )
    }

    private companion object {
        val HOSTS = stringPreferencesKey("hosts")
        val SERIES = stringPreferencesKey("series")
    }
}

/**
 * Domain → DTO untuk cache. Rincian disk ditulis balik ke `last_payload.disk` karena
 * [HostDto.toDomain] membacanya dari sana; tanpa ini disk hilang setelah satu putaran cache.
 */
internal fun VpsHost.toDto(): HostDto = HostDto(
    id = id,
    name = name,
    intervalS = intervalS,
    alertCpuPct = alerts.cpuPct,
    alertMemPct = alerts.memPct,
    alertDiskPct = alerts.diskPct,
    alertOfflineS = alerts.offlineSeconds,
    lastSeenAt = lastSeenAt?.toString(),
    sshHost = ssh?.host,
    sshPort = ssh?.port,
    sshUser = ssh?.user,
    lastPayload = if (disks.isEmpty()) null else buildJsonObject {
        put("disk", buildJsonArray {
            disks.forEach { d ->
                add(buildJsonObject {
                    put("mount", d.mount)
                    put("used", d.used)
                    put("total", d.total)
                })
            }
        })
    },
)
