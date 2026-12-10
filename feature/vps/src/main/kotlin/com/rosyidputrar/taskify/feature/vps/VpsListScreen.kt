package com.rosyidputrar.taskify.feature.vps

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rosyidputrar.taskify.core.data.vps.RotatedToken
import com.rosyidputrar.taskify.core.designsystem.component.EmptyState
import com.rosyidputrar.taskify.core.designsystem.component.ModuleHeader
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyStatus
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.vps.VpsFormat
import com.rosyidputrar.taskify.core.domain.vps.VpsHealth
import com.rosyidputrar.taskify.core.domain.vps.diskRatio
import com.rosyidputrar.taskify.core.domain.vps.memoryRatio
import com.rosyidputrar.taskify.core.domain.vps.worstDiskRatio

/**
 * Daftar Server: kartu host + sparkline + status. Offline tetap menampilkan angka terakhirnya —
 * data basi lebih berguna daripada kartu kosong, asal umurnya ikut ditulis.
 */
@Composable
fun VpsListContent(
    ui: VpsListUi,
    actions: VpsListActions,
    modifier: Modifier = Modifier,
) {
    val header: @Composable () -> Unit = {
        ModuleHeader(
            TaskifyModule.Server,
            "Server",
            subtitle = subtitle(ui.hosts),
            actions = {
                FilledTonalIconButton(
                    onClick = actions.add,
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

    if (ui.hosts.isEmpty() && ui.loading) {
        Column(modifier.fillMaxSize()) {
            header()
            VpsLoading(onRefresh = actions.refresh)
        }
        return
    }

    if (ui.hosts.isEmpty()) {
        // Daftar kosong tidak digulir: blok dipusatkan di ruang tersisa, bukan menggantung.
        Column(modifier.fillMaxSize()) {
            header()
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(
                    TaskifyModule.Server,
                    "Belum ada server",
                    "Tambahkan VPS pertamamu — satu perintah.",
                    action = {
                        val accent = TaskifyTheme.modules.accent(TaskifyModule.Server)
                        Surface(onClick = actions.add, shape = MaterialTheme.shapes.medium, color = accent) {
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
        ui.error?.let { message ->
            item("banner") {
                CacheBanner(message, ui.fromCache, onRetry = actions.refresh, onDismiss = actions.dismissError)
            }
        }
        items(ui.hosts, key = { it.host.id }) { host ->
            HostCard(
                ui = host,
                onClick = { actions.openHost(host.host.id) },
                onLongPress = { actions.longPress(host.host.id) },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }

    ui.sheet?.let { host ->
        HostSheet(
            host = host,
            onDismiss = actions.dismissSheet,
            onEdit = { actions.edit(host.host.id) },
            onRotate = { actions.rotate(host.host.id) },
            onDelete = { actions.askDelete(host.host.id) },
        )
    }

    ui.deleteCandidate?.let { host ->
        AlertDialog(
            onDismissRequest = actions.cancelDelete,
            title = { Text("Hapus ${host.host.name}?") },
            text = {
                Text(
                    "Agent di VPS ini akan berhenti diterima (401) dan datanya dihapus bertahap " +
                        "oleh pembersih harian. Token langsung mati.",
                )
            },
            confirmButton = {
                TextButton(onClick = { actions.confirmDelete(host.host.id) }) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = actions.cancelDelete) { Text("Batal") } },
        )
    }

    ui.rotated?.let { rotated ->
        RotatedTokenDialog(rotated = rotated, onDismiss = actions.dismissRotated)
    }
}

/** Token baru hanya muncul sekali; dialog ini satu-satunya kesempatan menyalinnya. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RotatedTokenDialog(
    rotated: RotatedToken,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Token baru") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Token lama langsung mati. Salin sekarang — token ini tidak bisa ditampilkan lagi.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.small) {
                    Text(
                        rotated.token,
                        style = TaskifyTextStyles.code.copy(fontSize = 12.sp),
                        modifier = Modifier.padding(10.dp),
                    )
                }
                rotated.installCommand?.let { command ->
                    Spacer(Modifier.height(12.dp))
                    Text("Perintah pasang ulang di VPS:", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(6.dp))
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.small) {
                        Text(
                            command,
                            style = TaskifyTextStyles.code.copy(fontSize = 11.sp),
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(rotated.token))
                onDismiss()
            }) { Text("Salin token") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Tutup") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HostSheet(
    host: VpsHostUi,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onRotate: () -> Unit,
    onDelete: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(Modifier.padding(bottom = 12.dp)) {
            Text(
                host.host.name,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            ListItem(
                headlineContent = { Text("Ubah nama & interval") },
                leadingContent = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                modifier = Modifier.clickableRow(onEdit),
            )
            ListItem(
                headlineContent = { Text("Rotasi token") },
                supportingContent = { Text("Token lama langsung mati") },
                leadingContent = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                modifier = Modifier.clickableRow(onRotate),
            )
            ListItem(
                headlineContent = { Text("Hapus server", color = MaterialTheme.colorScheme.error) },
                leadingContent = {
                    Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                },
                modifier = Modifier.clickableRow(onDelete),
            )
        }
    }
}

/** `clickable` tanpa ripple kotak penuh; cukup jelas dan tetap bisa dijangkau TalkBack. */
private fun Modifier.clickableRow(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)

@Composable
private fun VpsLoading(onRefresh: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Memuat server…", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onRefresh) { Text("Coba lagi") }
    }
}

/** Banner tipis: kegagalan jaringan bukan alasan menyembunyikan data yang masih bisa dibaca. */
@Composable
private fun CacheBanner(
    message: String,
    fromCache: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val warn = TaskifyStatus.warn
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.medium,
        color = warn.copy(alpha = 0.12f),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = warn, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (fromCache) "$message Menampilkan data terakhir." else message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onRetry,
                colors = ButtonDefaults.textButtonColors(contentColor = warn),
            ) { Text("Coba lagi") }
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
            ) { Text("Tutup") }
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
private fun HostCard(
    ui: VpsHostUi,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Server)
    val offline = ui.health != VpsHealth.Online
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongPress),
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
