package com.rosyidputrar.taskify.feature.vps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosyidputrar.taskify.core.data.vps.CreatedHost
import com.rosyidputrar.taskify.core.data.vps.NewHost
import com.rosyidputrar.taskify.core.data.vps.VpsAdmin
import com.rosyidputrar.taskify.core.data.vps.VpsRepository
import com.rosyidputrar.taskify.core.data.vps.vpsMessage
import com.rosyidputrar.taskify.core.domain.vps.VpsAlertConfig
import com.rosyidputrar.taskify.core.domain.vps.VpsHealthRule
import com.rosyidputrar.taskify.core.domain.vps.VpsHost
import com.rosyidputrar.taskify.core.domain.vps.VpsRange
import com.rosyidputrar.taskify.core.domain.vps.VpsSample
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Interval yang boleh dipilih; sama dengan batas `CHECK` di server (30–3600 detik). */
val VPS_INTERVALS: List<Int> = listOf(30, 60, 120, 300)

private const val POLL_EVERY_MS = 5_000L
private const val POLL_MAX_SECONDS = 120

/** Riwayat kartu daftar: 60 titik (satu jam pada bucket 1 menit). */
private const val SPARK_POINTS = 60

/**
 * Daftar host: cache tampil lebih dulu, lalu disegarkan.
 *
 * Angka kartu dan bentuk sparkline datang dari sumber berbeda: angka dari sampel terakhir
 * mentah, bentuk dari deret yang sudah di-bucket. Memakai rata-rata ember untuk angka akan
 * menampilkan "CPU 12 %" padahal satu menit terakhir 30 %.
 */
class VpsListViewModel(
    private val repository: VpsRepository,
    private val admin: VpsAdmin,
    private val now: () -> Instant = { Instant.now() },
) : ViewModel() {

    private val state = MutableStateFlow(VpsListUi())
    val ui: StateFlow<VpsListUi> = state

    private val latest = MutableStateFlow<Map<String, VpsSample>>(emptyMap())
    private val sparks = MutableStateFlow<Map<String, List<VpsSample>>>(emptyMap())
    private var refreshing = false

    init {
        viewModelScope.launch {
            combine(repository.hosts(), latest, sparks) { hosts, latestById, sparkById ->
                val at = now()
                hosts.map { host ->
                    VpsHostUi(
                        host = host,
                        health = VpsHealthRule.of(host, at),
                        ageSeconds = VpsHealthRule.ageSeconds(host, at),
                        latest = latestById[host.id] ?: sparkById[host.id]?.lastOrNull(),
                        history = sparkById[host.id].orEmpty().takeLast(SPARK_POINTS),
                    )
                }
            }.collect { built ->
                state.update { it.copy(hosts = built, loading = false) }
            }
        }
        refresh()
    }

    fun refresh() {
        if (refreshing) return
        refreshing = true
        state.update { it.copy(refreshing = true, loading = it.hosts.isEmpty()) }
        viewModelScope.launch {
            try {
                val hostsResult = repository.refreshHosts()
                val hosts = repository.hosts().first()
                // Satu host gagal tidak menggagalkan seluruh layar: setiap permintaan punya
                // Result sendiri, dan yang berhasil tetap menulis cache.
                var seriesFailure = false
                coroutineScope {
                    hosts.map { host ->
                        async {
                            repository.refreshSeries(host.id, VpsRange.Hour)
                                .onSuccess {
                                    sparks.update {
                                        it + (host.id to repository.series(host.id, VpsRange.Hour).first().points)
                                    }
                                }
                                .onFailure { seriesFailure = true }
                            repository.latest(host.id)?.let { sample ->
                                latest.update { it + (host.id to sample) }
                            }
                        }
                    }.awaitAll()
                }
                val failure = hostsResult.exceptionOrNull()
                    ?: if (seriesFailure) IllegalStateException() else null
                state.update {
                    it.copy(
                        refreshing = false,
                        loading = false,
                        fromCache = failure != null && hosts.isNotEmpty(),
                        error = failure?.vpsMessage(),
                    )
                }
            } finally {
                refreshing = false
            }
        }
    }

    fun openSheet(hostId: String) = state.update { s ->
        s.copy(sheet = s.hosts.firstOrNull { it.host.id == hostId })
    }

    fun dismissSheet() = state.update { it.copy(sheet = null) }

    fun askDelete(hostId: String) = state.update { s ->
        s.copy(sheet = null, deleteCandidate = s.hosts.firstOrNull { it.host.id == hostId })
    }

    fun cancelDelete() = state.update { it.copy(deleteCandidate = null) }

    fun confirmDelete(hostId: String) {
        state.update { it.copy(busy = true, deleteCandidate = null) }
        viewModelScope.launch {
            runCatching { admin.delete(hostId) }
                .onSuccess { refresh() }
                .onFailure { t -> state.update { it.copy(error = t.vpsMessage()) } }
            state.update { it.copy(busy = false) }
        }
    }

    fun rotate(hostId: String) {
        state.update { it.copy(sheet = null) }
        viewModelScope.launch {
            runCatching { admin.rotate(hostId) }
                .onSuccess { rotated -> state.update { it.copy(rotated = rotated) } }
                .onFailure { t -> state.update { it.copy(error = t.vpsMessage()) } }
        }
    }

    fun dismissRotated() = state.update { it.copy(rotated = null) }

    fun dismissError() = state.update { it.copy(error = null) }
}

/**
 * Tambah/ubah host.
 *
 * Dua tahap yang tidak boleh dicampur: (1) formulir, (2) menunggu data pertama. Token hanya ada
 * di tahap 2 dan tidak bisa dibaca ulang — kalau layar ditutup sebelum disalin, satu-satunya
 * jalan adalah rotasi, dan layar mengatakan itu.
 */
class VpsAddViewModel(
    private val repository: VpsRepository,
    private val admin: VpsAdmin,
    private val hostId: String? = null,
    private val now: () -> Instant = { Instant.now() },
) : ViewModel() {

    private val state = MutableStateFlow(VpsAddUi(editing = hostId != null))
    val ui: StateFlow<VpsAddUi> = state

    init {
        if (hostId != null) {
            viewModelScope.launch {
                repository.hosts().first().firstOrNull { it.id == hostId }?.let { host ->
                    state.update {
                        it.copy(
                            name = host.name,
                            intervalS = host.intervalS,
                            alertCpuPct = host.alerts.cpuPct,
                            alertMemPct = host.alerts.memPct,
                            alertDiskPct = host.alerts.diskPct,
                        )
                    }
                }
            }
        }
    }

    fun setName(value: String) = state.update { it.copy(name = value.take(60), error = null) }

    fun setInterval(seconds: Int) = state.update { it.copy(intervalS = seconds) }

    fun setAlerts(cpu: Int, mem: Int, disk: Int) = state.update {
        it.copy(
            alertCpuPct = cpu.coerceIn(50, 100),
            alertMemPct = mem.coerceIn(50, 100),
            alertDiskPct = disk.coerceIn(50, 100),
        )
    }

    fun save() {
        val current = state.value
        if (current.saving) return
        if (current.name.isBlank()) {
            state.update { it.copy(error = "Nama server wajib diisi.") }
            return
        }
        state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val alerts = VpsAlertConfig(
                cpuPct = current.alertCpuPct,
                memPct = current.alertMemPct,
                diskPct = current.alertDiskPct,
            )
            val editing = hostId
            if (editing == null) {
                runCatching { admin.create(NewHost(current.name.trim(), current.intervalS, alerts)) }
                    .onSuccess { created -> showCreated(created) }
                    .onFailure { t -> state.update { it.copy(saving = false, error = t.vpsMessage()) } }
            } else {
                runCatching {
                    admin.update(
                        hostId = editing,
                        name = current.name.trim(),
                        intervalS = current.intervalS,
                        alerts = alerts,
                    )
                }.onSuccess {
                    state.update { it.copy(saving = false, finished = true) }
                }.onFailure { t ->
                    state.update { it.copy(saving = false, error = t.vpsMessage()) }
                }
            }
        }
    }

    private suspend fun showCreated(created: CreatedHost) {
        state.update {
            it.copy(
                saving = false,
                installCommand = created.installCommand,
                token = created.token,
                waitingSeconds = 0,
            )
        }
        // Agent belum tentu langsung mengirim: perintahnya baru akan dijalankan setelah disalin.
        // Periksa tiap 5 detik selama 2 menit, lalu berhenti — jangan menggantung selamanya.
        var elapsed = 0
        while (elapsed < POLL_MAX_SECONDS) {
            delay(POLL_EVERY_MS)
            elapsed += (POLL_EVERY_MS / 1000).toInt()
            repository.refreshHosts()
            val host = repository.hosts().first().firstOrNull { it.id == created.host.id }
            val seen = host?.lastSeenAt != null
            state.update { it.copy(waitingSeconds = elapsed, firstData = seen) }
            if (seen) return
        }
    }

    fun done() = state.update { it.copy(finished = true) }

    fun dismissError() = state.update { it.copy(error = null) }
}

/**
 * Detail host: host + deret satu rentang. Cache dipakai lebih dulu, lalu disegarkan.
 *
 * P2 memuat dan menampilkan data nyata. Interaksi crosshair dan rincian per-mount dari payload
 * terakhir diselesaikan di P4 (docs bagian 12).
 */
class VpsDetailViewModel(
    private val repository: VpsRepository,
    private val admin: VpsAdmin,
    private val hostId: String,
    private val now: () -> Instant = { Instant.now() },
) : ViewModel() {

    private val range = MutableStateFlow(VpsRange.Day)
    private val state = MutableStateFlow<VpsDetailUi?>(null)
    val ui: StateFlow<VpsDetailUi?> = state

    init {
        viewModelScope.launch {
            repository.hosts().collect { hosts ->
                hosts.firstOrNull { it.id == hostId }?.let { host -> state.update { merge(host) } }
            }
        }
        viewModelScope.launch {
            // flatMapLatest, bukan `range.collect { series(...).collect { } }`: collect di dalam
            // collect menahan emisi rentang berikutnya selamanya, sehingga 1j/6j/7h tidak
            // pernah bereaksi setelah rentang pertama.
            range.flatMapLatest { r -> repository.series(hostId, r).map { r to it } }
                .collect { (r, cached) ->
                    state.update { current ->
                        current?.copy(
                            range = r,
                            points = cached.points,
                            loading = false,
                            // Deret bergeser saat ember lama keluar dari jendela; sorotan
                            // diikat ke waktu titiknya, bukan nomor indeksnya.
                            scrubAt = current.scrubAt
                                ?.let { at -> current.points.getOrNull(at)?.ts }
                                ?.let { ts -> cached.points.indexOfFirst { it.ts == ts } }
                                ?.takeIf { it >= 0 },
                        ) ?: detailOf(VpsHost(hostId, "", 60), r, cached.points)
                    }
                }
        }
        refresh()
    }

    fun setRange(value: VpsRange) {
        range.value = value
        // Indeks crosshair milik deret lama; setelah rentang berganti nomor titiknya lain,
        // jadi sorotan dilepas daripada menunjuk titik acak.
        state.update { it?.copy(scrubAt = null) }
        viewModelScope.launch {
            repository.refreshSeries(hostId, value).onFailure { t ->
                state.update { it?.copy(loading = false, error = t.vpsMessage()) }
            }
        }
    }

    /**
     * Sorotan crosshair. Indeks di-clamp: deret bisa menyusut tepat saat pengguna menggeser
     * (refresh selesai, bucket berubah), dan [VpsDetailUi.scrubAt] di luar rentang akan
     * membuat grafik menggambar titik yang salah.
     */
    fun scrub(index: Int?) {
        state.update { current ->
            if (current == null) return@update null
            val last = current.points.lastIndex
            // coerceIn(0, -1) melempar untuk deret kosong, jadi diperiksa lebih dulu.
            current.copy(scrubAt = if (last < 0) null else index?.coerceIn(0, last))
        }
    }

    fun dismissError() = state.update { it?.copy(error = null) }

    /**
     * Hapus host dari backend. Layar tidak menutup sendiri: [VpsDetailUi.deleted] dipakai
     * pemanggil untuk kembali, supaya navigasi tetap di lapisan Compose.
     */
    fun delete() {
        if (state.value?.deleting == true) return
        state.update { it?.copy(deleting = true) }
        viewModelScope.launch {
            // `delete` melempar (bukan Result) supaya pemanggil tidak bisa lupa memeriksa.
            runCatching { admin.delete(hostId) }
                .onSuccess {
                    // Cache daftar masih memuat host ini; tanpa penyegaran, kartunya tetap
                    // tampil setelah layar detail ditutup.
                    runCatching { repository.refreshHosts() }
                    state.update { it?.copy(deleting = false, deleted = true) }
                }
                .onFailure { t ->
                    state.update { it?.copy(deleting = false, error = t.vpsMessage()) }
                }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val failure = repository.refreshHosts().exceptionOrNull()
                ?: repository.refreshSeries(hostId, range.value).exceptionOrNull()
            state.update { it?.copy(loading = false, error = failure?.vpsMessage()) }
        }
    }

    private fun merge(host: VpsHost): VpsDetailUi {
        val current = state.value
        return detailOf(host, current?.range ?: range.value, current?.points.orEmpty()).copy(
            loading = current?.loading ?: true,
            error = current?.error,
            // Host diperbarui tiap beberapa detik; tanpa ini sorotan hilang di tengah geseran.
            scrubAt = current?.scrubAt,
        )
    }

    private fun detailOf(host: VpsHost, r: VpsRange, points: List<VpsSample>) = VpsDetailUi(
        host = host,
        range = r,
        points = points,
        health = VpsHealthRule.of(host, now()),
        ageSeconds = VpsHealthRule.ageSeconds(host, now()),
        disks = host.disks,
        loading = points.isEmpty(),
    )
}
