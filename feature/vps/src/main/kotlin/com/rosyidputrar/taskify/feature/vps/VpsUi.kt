package com.rosyidputrar.taskify.feature.vps

import com.rosyidputrar.taskify.core.data.vps.RotatedToken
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
    val deleting: Boolean = false,
    /** true = server sudah terhapus di backend; layar boleh ditutup. */
    val deleted: Boolean = false,
)

/** Semua yang dibutuhkan layar daftar, termasuk dialog yang sedang terbuka. */
data class VpsListUi(
    val hosts: List<VpsHostUi> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    /** true = yang tampil berasal dari cache (jaringan gagal / belum selesai). */
    val fromCache: Boolean = false,
    val error: String? = null,
    /** Host yang bottom sheet-nya terbuka (long-press). */
    val sheet: VpsHostUi? = null,
    /** Hasil rotasi token yang perlu ditampilkan sekali. */
    val rotated: RotatedToken? = null,
    val deleteCandidate: VpsHostUi? = null,
    val busy: Boolean = false,
)

/** Aksi layar daftar; dikelompokkan supaya signature composable tidak melebar. */
data class VpsListActions(
    val openHost: (String) -> Unit,
    val add: () -> Unit,
    val refresh: () -> Unit,
    val longPress: (String) -> Unit,
    val dismissSheet: () -> Unit,
    val edit: (String) -> Unit,
    val rotate: (String) -> Unit,
    val dismissRotated: () -> Unit,
    val askDelete: (String) -> Unit,
    val cancelDelete: () -> Unit,
    val confirmDelete: (String) -> Unit,
    val dismissError: () -> Unit,
)

/**
 * State layar tambah/ubah.
 *
 * [installCommand] berisi perintah yang benar-benar dikirim server; kalau server belum punya
 * `PUBLIC_AGENT_BASE_URL`, nilainya null dan layar menampilkan instruksi manual —
 * URL tidak pernah dikarang di klien.
 */
data class VpsAddUi(
    val editing: Boolean = false,
    val name: String = "",
    val intervalS: Int = 60,
    val alertCpuPct: Int = 90,
    val alertMemPct: Int = 90,
    val alertDiskPct: Int = 90,
    val saving: Boolean = false,
    val error: String? = null,
    val installCommand: String? = null,
    val token: String? = null,
    /** Detik menunggu data pertama; null = belum masuk tahap menunggu. */
    val waitingSeconds: Int? = null,
    val firstData: Boolean = false,
    /** Diisi bila pengguna menekan "Selesai" — layar boleh menutup. */
    val finished: Boolean = false,
)

/** Aksi layar tambah/ubah; `copy` di layar memakai clipboard sistem. */
data class VpsAddActions(
    val back: () -> Unit,
    val name: (String) -> Unit,
    val interval: (Int) -> Unit,
    val alerts: (cpu: Int, mem: Int, disk: Int) -> Unit,
    val copy: (String) -> Unit,
    val save: () -> Unit,
    val done: () -> Unit,
    val dismissError: () -> Unit,
)
