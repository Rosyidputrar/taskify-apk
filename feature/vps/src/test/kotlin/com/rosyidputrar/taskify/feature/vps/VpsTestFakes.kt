package com.rosyidputrar.taskify.feature.vps

import com.rosyidputrar.taskify.core.data.vps.CachedSeries
import com.rosyidputrar.taskify.core.data.vps.NewHost
import com.rosyidputrar.taskify.core.data.vps.VpsAdmin
import com.rosyidputrar.taskify.core.data.vps.VpsCacheStore
import com.rosyidputrar.taskify.core.data.vps.VpsException
import com.rosyidputrar.taskify.core.data.vps.VpsRemote
import com.rosyidputrar.taskify.core.domain.vps.SshTarget
import com.rosyidputrar.taskify.core.domain.vps.VpsAlertConfig
import com.rosyidputrar.taskify.core.domain.vps.VpsHost
import com.rosyidputrar.taskify.core.domain.vps.VpsRange
import com.rosyidputrar.taskify.core.domain.vps.VpsSample
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Fake bersama untuk tes ViewModel modul Server.
 *
 * Catatan yang pernah menjebak: memakai `mutableMapOf(...).withDefault { flow }` membuat
 * StateFlow **baru** setiap akses, sehingga emisi tes tidak pernah sampai ke ViewModel.
 * Karena itu semua akses lewat [flow] yang memakai `getOrPut`.
 */
internal class FakeVpsRemote(
    private val points: List<VpsSample> = emptyList(),
    private val byRange: Map<VpsRange, List<VpsSample>> = emptyMap(),
    private val hosts: List<VpsHost> = emptyList(),
) : VpsRemote {
    override suspend fun hosts() = hosts
    override suspend fun series(hostId: String, range: VpsRange, now: Instant) =
        byRange[range] ?: points
    override suspend fun latest(hostId: String) = null
}

internal class FakeVpsCache(
    initialHosts: List<VpsHost>,
    private val initialSeries: List<VpsSample> = emptyList(),
) : VpsCacheStore {
    private val hosts = MutableStateFlow(initialHosts)
    private val flows = mutableMapOf<VpsRange, MutableStateFlow<CachedSeries>>()
    var putHostsCalls = 0
        private set

    private fun flow(range: VpsRange) =
        flows.getOrPut(range) { MutableStateFlow(CachedSeries(initialSeries, null)) }

    fun emit(points: List<VpsSample>, range: VpsRange = VpsRange.Day) {
        flow(range).value = CachedSeries(points, null)
    }

    override fun hosts(): Flow<List<VpsHost>> = hosts
    override fun series(hostId: String, range: VpsRange): Flow<CachedSeries> = flow(range)
    override suspend fun putHosts(hosts: List<VpsHost>) {
        putHostsCalls++
        this.hosts.value = hosts
    }
    override suspend fun putSeries(
        hostId: String,
        range: VpsRange,
        points: List<VpsSample>,
        savedAt: Instant,
    ) {
        flow(range).value = CachedSeries(points, savedAt)
    }
    override suspend fun clear() = Unit
}

internal class FakeVpsAdmin(private val failWith: String? = null) : VpsAdmin {
    var deleted: String? = null
    var updatedSsh: SshTarget? = null
    var clearedSsh = false

    private fun fail(): Nothing = throw VpsException(failWith ?: "gagal")

    override suspend fun create(input: NewHost) = fail()
    override suspend fun rotate(hostId: String) = fail()
    override suspend fun update(
        hostId: String,
        name: String?,
        intervalS: Int?,
        alerts: VpsAlertConfig?,
        clearSsh: Boolean,
        ssh: SshTarget?,
    ): VpsHost {
        if (failWith != null) fail()
        if (clearSsh) clearedSsh = true else updatedSsh = ssh
        return VpsHost(id = hostId, name = name ?: "host", intervalS = intervalS ?: 60, ssh = ssh)
    }
    override suspend fun delete(hostId: String) {
        if (failWith != null) fail()
        deleted = hostId
    }
    override suspend fun registerKey(hostId: String, deviceId: String, pubkey: String) = Unit
}
