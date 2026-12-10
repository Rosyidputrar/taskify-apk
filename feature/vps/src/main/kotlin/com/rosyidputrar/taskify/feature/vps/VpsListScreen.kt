package com.rosyidputrar.taskify.feature.vps

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rosyidputrar.taskify.core.designsystem.component.EmptyState
import com.rosyidputrar.taskify.core.designsystem.component.ModuleHeader
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyStatus
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.vps.VpsFormat
import com.rosyidputrar.taskify.core.domain.vps.VpsHealth
import com.rosyidputrar.taskify.core.domain.vps.VpsSample
import com.rosyidputrar.taskify.core.domain.vps.diskRatio
import com.rosyidputrar.taskify.core.domain.vps.memoryRatio
import com.rosyidputrar.taskify.core.domain.vps.worstDiskRatio

/**
 * Daftar Server: kartu host + sparkline + status. Offline tetap menampilkan angka terakhirnya —
 * data basi lebih berguna daripada kartu kosong.
 */
@Composable
fun VpsListContent(
    hosts: List<VpsHostUi>,
    onOpenHost: (String) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val header: @Composable () -> Unit = {
        ModuleHeader(
            TaskifyModule.Server,
            "Server",
            subtitle = subtitle(hosts),
            actions = {
                FilledTonalIconButton(
                    onClick = onAdd,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = TaskifyTheme.modules.accent(TaskifyModule.Server),
                        contentColor = TaskifyTheme.modules.onAccent(TaskifyModule.Server),
                    ),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Tambah server")
                }
            },
        )
    }

    if (hosts.isEmpty()) {
        // Daftar kosong tidak digulir: blok kosong dipusatkan di ruang yang tersisa, bukan
        // menggantung sepertiga atas dengan 400dp kertas kosong di bawahnya.
        Column(modifier.fillMaxSize()) {
            header()
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(
                    TaskifyModule.Server,
                    "Belum ada server",
                    "Tambahkan VPS pertamamu — satu perintah.",
                    action = {
                        val accent = TaskifyTheme.modules.accent(TaskifyModule.Server)
                        Surface(onClick = onAdd, shape = MaterialTheme.shapes.medium, color = accent) {
                            Text(
                                "Tambah server",
                                style = MaterialTheme.typography.labelLarge,
                                color = TaskifyTheme.modules.onAccent(TaskifyModule.Server),
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                            )
                        }
                    },
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("header") { header() }
        items(hosts, key = { it.host.id }) { ui ->
            HostCard(ui, onClick = { onOpenHost(ui.host.id) }, modifier = Modifier.padding(horizontal = 16.dp))
        }
    }
}

private fun subtitle(hosts: List<VpsHostUi>): String {
    if (hosts.isEmpty()) return "Pantau VPS-mu dari sini"
    val attention = hosts.count { it.health != VpsHealth.Online }
    return when (attention) {
        0 -> "${hosts.size} host · semuanya normal"
        else -> "${hosts.size} host · $attention perlu perhatian"
    }
}

@Composable
private fun HostCard(ui: VpsHostUi, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Server)
    val offline = ui.health != VpsHealth.Online
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = if (offline) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(ui.health)
                Spacer(Modifier.width(8.dp))
                Text(
                    ui.host.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    VpsFormat.age(ui.ageSeconds),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            val latest = ui.latest
            if (!offline && latest != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    InlineMetric("CPU", VpsFormat.percent(latest.cpuPct))
                    InlineMetric("Memori", VpsFormat.percent(latest.memoryRatio()))
                    InlineMetric("Disk", VpsFormat.percent(latest.diskRatio() ?: ui.host.worstDiskRatio()))
                }
                if (ui.history.size >= 2) {
                    Spacer(Modifier.height(8.dp))
                    VpsSparkline(
                        values = ui.history.map { it.cpuPct },
                        color = accent,
                        modifier = Modifier.fillMaxWidth().height(40.dp),
                    )
                }
            } else {
                Text(
                    "Offline · terakhir ${ui.host.lastSeenAt?.let(VpsFormat::clock) ?: "—"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val worst = ui.host.disks.maxByOrNull { it.ratio }
                if (worst != null && worst.ratio * 100 >= ui.host.alerts.diskPct) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = TaskifyStatus.warn,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "${worst.mount} ${VpsFormat.percent(worst.ratio * 100)} saat terakhir terlihat",
                            style = MaterialTheme.typography.labelSmall,
                            color = TaskifyStatus.warn,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineMetric(label: String, value: String) {
    Column {
        Text(
            label.uppercase(),
            style = TaskifyTextStyles.indexLabel.copy(fontSize = 9.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = TaskifyTextStyles.metric.copy(fontSize = 17.sp), color = MaterialTheme.colorScheme.onSurface)
    }
}
