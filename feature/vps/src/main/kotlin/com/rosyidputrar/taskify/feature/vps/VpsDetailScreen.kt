package com.rosyidputrar.taskify.feature.vps

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyStatus
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.vps.VpsDisk
import com.rosyidputrar.taskify.core.domain.vps.VpsFormat
import com.rosyidputrar.taskify.core.domain.vps.VpsHealth
import com.rosyidputrar.taskify.core.domain.vps.VpsRange
import com.rosyidputrar.taskify.core.domain.vps.VpsSample
import com.rosyidputrar.taskify.core.domain.vps.diskRatio
import com.rosyidputrar.taskify.core.domain.vps.memoryRatio
import com.rosyidputrar.taskify.core.domain.vps.worstDiskRatio
import kotlin.math.abs

/**
 * Detail host: tombol terminal selalu terlihat (bukan di menu ⋮), lalu empat kartu metrik.
 *
 * Geser/ketuk grafik untuk menyorot satu titik: angka hero dan angka jaringan ikut titik itu,
 * dan waktunya ditampilkan supaya jelas ini data kapan. Lepas jari = kembali ke nilai terakhir.
 */
@Composable
fun VpsDetailContent(
    state: VpsDetailUi,
    onBack: () -> Unit,
    /** null = terminal belum tersedia (P3); tombolnya disembunyikan, bukan dimatikan. */
    onTerminal: (() -> Unit)? = null,
    onRefresh: () -> Unit,
    onRange: (VpsRange) -> Unit,
    modifier: Modifier = Modifier,
    onTerminalCommand: (String) -> Unit = {},
    onScrub: (Int?) -> Unit = {},
    onDismissError: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    deleting: Boolean = false,
    /** Layar pengaturan SSH; dipakai saat detail SSH belum diisi. */
    onSetupSsh: (() -> Unit)? = null,
) {
    val sshReady = state.host.ssh != null
    var confirmDelete by remember { mutableStateOf(false) }
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Server)
    val last = state.points.lastOrNull { it.cpuPct != null }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("header") {
            Header(
                state = state,
                onBack = onBack,
                onRefresh = onRefresh,
                onEdit = onEdit,
                onAskDelete = onDelete?.let { { confirmDelete = true } },
                onSetupSsh = onSetupSsh,
            )
        }
        // Gagal menyegarkan bukan alasan menyembunyikan grafik: yang tampil berasal dari cache.
        state.error?.let { message ->
            item("error") {
                VpsCacheBanner(
                    message = message,
                    fromCache = state.points.isNotEmpty(),
                    onRetry = onRefresh,
                    onDismiss = onDismissError,
                )
            }
        }
        // Tanpa detail SSH, tombol terminal tidak bisa apa-apa — jadi yang ditampilkan adalah
        // jalan menuju pengisiannya, bukan tombol yang berakhir dengan pesan galat.
        val terminalAction = if (sshReady) onTerminal else onSetupSsh
        if (terminalAction != null) item("terminal") {
            Surface(
                onClick = terminalAction,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
            ) {
                Row(
                    Modifier.height(52.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Terminal, contentDescription = null, tint = accent)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (sshReady) "Buka terminal" else "Atur SSH untuk membuka terminal",
                        style = MaterialTheme.typography.titleSmall,
                        color = accent,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                }
            }
        }
        // Saat penyegaran gagal, "agent tidak mengirim" tidak bisa dibedakan dari "HP yang
        // offline" — hanya satu dari dua pesan yang ditampilkan, dan yang menang adalah
        // penyebab yang pasti (jaringan), bukan tuduhan ke agent.
        if (state.error == null && (state.health == VpsHealth.Offline || state.health == VpsHealth.Unknown)) {
            item("offline") { OfflineNotice(state) }
        }
        item("range") { RangeRow(state.range, onRange) }
        item("cpu") {
            CpuCard(
                points = state.points,
                threshold = state.host.alerts.cpuPct,
                scrubAt = state.scrubAt,
                accent = accent,
                onScrub = onScrub,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        item("memory") {
            MemoryCard(last, accent, Modifier.padding(horizontal = 16.dp))
        }
        item("disk") {
            DiskCard(
                disks = state.disks,
                threshold = state.host.alerts.diskPct,
                accent = accent,
                onCheck = { onTerminalCommand("df -h") },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        item("network") {
            NetworkCard(
                points = state.points,
                accent = accent,
                scrubAt = state.scrubAt,
                onScrub = onScrub,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        item("footer") {
            val load = last?.load1
            val uptime = last?.uptimeS
            Text(
                listOfNotNull(
                    load?.let { "Load ${VpsFormat.decimal(it)}" },
                    uptime?.let { "Uptime ${VpsFormat.duration(it)}" },
                    "interval ${state.host.intervalS} dtk",
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }
    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Hapus ${state.host.name}?") },
            text = {
                Text(
                    "Agent di VPS berhenti mengirim, token langsung mati, dan riwayat sampel " +
                        "hilang. Tindakan ini tidak bisa dibatalkan.",
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !deleting,
                    onClick = { confirmDelete = false; onDelete() },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(if (deleting) "Menghapus…" else "Hapus") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun Header(
    state: VpsDetailUi,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onEdit: (() -> Unit)?,
    onAskDelete: (() -> Unit)?,
    onSetupSsh: (() -> Unit)?,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 6.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali")
        }
        Column(Modifier.weight(1f)) {
            Text(
                state.host.name,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(state.health, size = 6.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    statusLine(state),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onRefresh) {
            Icon(Icons.Outlined.Refresh, contentDescription = "Segarkan")
        }
        // Tanpa aksi, tombol tidak ditampilkan sama sekali — tombol mati lebih buruk daripada
        // tidak ada tombol.
        if (onEdit != null || onAskDelete != null || onSetupSsh != null) {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Lainnya")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    onEdit?.let {
                        DropdownMenuItem(
                            text = { Text("Ubah host") },
                            onClick = { menu = false; it() },
                        )
                    }
                    onSetupSsh?.let {
                        DropdownMenuItem(
                            text = { Text("Pengaturan SSH") },
                            onClick = { menu = false; it() },
                        )
                    }
                    onAskDelete?.let {
                        DropdownMenuItem(
                            text = { Text("Hapus server", color = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; it() },
                        )
                    }
                }
            }
        }
    }
}

private fun statusLine(state: VpsDetailUi): String {
    val age = VpsFormat.age(state.ageSeconds)
    return when (state.health) {
        VpsHealth.Online -> "Online · data $age"
        VpsHealth.Stale -> "Terlambat · data $age"
        VpsHealth.Offline -> "Offline · terakhir ${state.host.lastSeenAt?.let(VpsFormat::clock) ?: "—"}"
        VpsHealth.Unknown -> "Belum pernah mengirim data"
    }
}

@Composable
private fun OfflineNotice(state: VpsDetailUi) {
    val warn = TaskifyStatus.warn
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.medium,
        color = warn.copy(alpha = 0.12f),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = warn, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                "Agent tidak mengirim sejak ${state.host.lastSeenAt?.let(VpsFormat::clock) ?: "—"}. " +
                    "Periksa: journalctl -u taskify-vps",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun RangeRow(selected: VpsRange, onRange: (VpsRange) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        VpsRange.entries.forEachIndexed { i, range ->
            SegmentedButton(
                selected = range == selected,
                onClick = { onRange(range) },
                shape = SegmentedButtonDefaults.itemShape(i, VpsRange.entries.size),
                colors = vpsSegmentColors(),
                label = { Text(range.label, style = MaterialTheme.typography.labelMedium) },
            )
        }
    }
}

@Composable
private fun CpuCard(
    points: List<VpsSample>,
    threshold: Int,
    scrubAt: Int?,
    accent: Color,
    onScrub: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val values = points.map { it.cpuPct }
    val focus = scrubAt ?: values.indexOfLast { it != null }
    val value = values.getOrNull(focus)
    val first = values.firstOrNull { it != null }
    val delta = if (value != null && first != null) value - first else null
    val deltaColor = when {
        delta == null || abs(delta) < 0.5 -> MaterialTheme.colorScheme.onSurfaceVariant
        delta > 0 -> TaskifyStatus.warn
        else -> TaskifyStatus.ok
    }
    VpsCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("CPU", accent)
            Spacer(Modifier.weight(1f))
            Text(
                "ambang $threshold %",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(VpsFormat.percent(value), style = TaskifyTextStyles.numeric, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(10.dp))
            Text(
                delta?.let { (if (it >= 0) "▲ " else "▼ ") + VpsFormat.decimal(abs(it)) } ?: "—",
                style = MaterialTheme.typography.labelMedium,
                color = deltaColor,
                modifier = Modifier.padding(bottom = 7.dp),
            )
            Spacer(Modifier.weight(1f))
            points.getOrNull(focus)?.let {
                Text(
                    // Saat menyorot, jam ini adalah waktu titik yang dipilih — bukan "sekarang".
                    (if (scrubAt != null) "dipilih · " else "") + VpsFormat.clock(it.ts),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 7.dp),
                )
            }
        }
        VpsScrubArea(
            count = values.size,
            scrubAt = scrubAt,
            onScrub = onScrub,
            modifier = Modifier.fillMaxWidth().height(96.dp).padding(top = 6.dp),
        ) {
            VpsAreaChart(
                values = values,
                maxValue = 100.0,
                color = accent,
                threshold = threshold.toDouble(),
                scrubAt = scrubAt,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row {
            Text(points.firstOrNull()?.let { VpsFormat.clock(it.ts) } ?: "—", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(
                points.getOrNull(points.size / 2)?.let { VpsFormat.clock(it.ts) } ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(points.lastOrNull()?.let { VpsFormat.clock(it.ts) } ?: "—", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MemoryCard(last: VpsSample?, accent: Color, modifier: Modifier = Modifier) {
    val ratio = last?.memoryRatio()
    val used = last?.memUsed
    val total = last?.memTotal
    VpsCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Memori", accent)
            Spacer(Modifier.weight(1f))
            Text(VpsFormat.percent(ratio), style = TaskifyTextStyles.metric.copy(fontSize = 17.sp), color = MaterialTheme.colorScheme.onSurface)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            if (used != null && total != null) {
                "${VpsFormat.bytes(used)} / ${VpsFormat.bytes(total)}"
            } else {
                "Tidak terbaca"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        MetricBar((ratio ?: 0.0).toFloat() / 100f, accent)
    }
}

@Composable
private fun DiskCard(
    disks: List<VpsDisk>,
    threshold: Int,
    accent: Color,
    onCheck: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sorted = disks.sortedByDescending { it.ratio }
    val worst = sorted.firstOrNull()
    VpsCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Disk", accent)
            Spacer(Modifier.weight(1f))
            if (worst != null) {
                Text(
                    "terburuk ${VpsFormat.percent(worst.ratio * 100)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (sorted.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("Rincian disk belum ada.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        sorted.forEach { disk ->
            val pct = disk.ratio * 100
            val barColor = if (pct >= threshold) TaskifyStatus.danger else accent
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(disk.mount, style = TaskifyTextStyles.code, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                if (pct >= threshold) {
                    Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = barColor, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(VpsFormat.percent(pct), style = TaskifyTextStyles.metric.copy(fontSize = 16.sp), color = barColor)
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "${VpsFormat.bytes(disk.used)} dari ${VpsFormat.bytes(disk.total)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(5.dp))
            MetricBar(disk.ratio.toFloat(), barColor, height = 5.dp)
        }
        Spacer(Modifier.height(4.dp))
        TextButton(
            onClick = onCheck,
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = accent),
        ) {
            Text("Periksa di terminal", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun NetworkCard(
    points: List<VpsSample>,
    accent: Color,
    scrubAt: Int?,
    onScrub: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rx = points.map { it.netRxBps?.toDouble() }
    val tx = points.map { it.netTxBps?.toDouble() }
    // Satu sorotan dipakai bersama kartu CPU dan jaringan: keduanya deret yang sama, jadi
    // angka unduh/unggah di bawah kursor selalu sejalan dengan jam di kartu CPU.
    val focus = scrubAt ?: points.lastIndex
    val point = points.getOrNull(focus)
    VpsCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Jaringan", accent)
            Spacer(Modifier.weight(1f))
            if (scrubAt != null) {
                Text(
                    "dipilih · " + (point?.let { VpsFormat.clock(it.ts) } ?: "—"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Column {
                Text("↓ Unduh", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(VpsFormat.rate(point?.netRxBps), style = TaskifyTextStyles.metric.copy(fontSize = 18.sp), color = MaterialTheme.colorScheme.onSurface)
            }
            Column {
                Text("↑ Unggah", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(VpsFormat.rate(point?.netTxBps), style = TaskifyTextStyles.metric.copy(fontSize = 18.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        VpsScrubArea(
            count = rx.size,
            scrubAt = scrubAt,
            onScrub = onScrub,
            modifier = Modifier.fillMaxWidth().height(72.dp).padding(top = 8.dp),
        ) {
            VpsAreaChart(
                values = rx,
                maxValue = networkMax(rx, tx),
                color = accent,
                secondary = tx,
                scrubAt = scrubAt,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
