package com.rosyidputrar.taskify.feature.vps

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyStatus
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.vps.VpsHealth

/**
 * Tambah/ubah host: formulir → perintah pasang → menunggu data pertama.
 *
 * Token ditampilkan terpisah dari perintah karena installer menanyakannya lewat prompt
 * (`read -rs`), supaya token tidak tertinggal di `~/.bash_history` VPS.
 */
@Composable
fun VpsAddContent(
    ui: VpsAddUi,
    actions: VpsAddActions,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Server)
    val warn = TaskifyStatus.warn
    // Centang "sudah menyimpan token" hanya lokal: tidak ada gunanya disimpan, dan
    // memaksanya diisi mencegah orang menekan Selesai tanpa menyalin.
    var savedToken by remember(ui.token) { mutableStateOf(false) }
    var editingAlerts by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item("header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = actions.back, modifier = Modifier.padding(start = 0.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali")
                }
                Column {
                    Text(if (ui.editing) "Ubah server" else "Tambah server", style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (ui.editing) "Nama, interval, dan ambang" else "Satu perintah di VPS, lalu selesai",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        ui.error?.let { message ->
            item("error") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.padding(horizontal = 0.dp),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = actions.dismissError) { Text("Tutup") }
                    }
                }
            }
        }

        item("name") {
            OutlinedTextField(
                value = ui.name,
                onValueChange = actions.name,
                label = { Text("Nama") },
                singleLine = true,
                enabled = !ui.saving && ui.token == null,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().height(60.dp),
            )
        }

        item("interval") {
            Column {
                Text(
                    "KIRIM METRIK SETIAP",
                    style = TaskifyTextStyles.indexLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    VPS_INTERVALS.forEachIndexed { i, seconds ->
                        SegmentedButton(
                            selected = ui.intervalS == seconds,
                            onClick = { actions.interval(seconds) },
                            enabled = !ui.saving && ui.token == null,
                            shape = SegmentedButtonDefaults.itemShape(i, VPS_INTERVALS.size),
                            colors = vpsSegmentColors(),
                            label = { Text(intervalLabel(seconds), style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
            }
        }

        item("thresholds") {
            Surface(
                onClick = { editingAlerts = true },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Ambang peringatan", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "CPU ${ui.alertCpuPct} % · Memori ${ui.alertMemPct} % · Disk ${ui.alertDiskPct} %",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.Outlined.ExpandMore, contentDescription = "Ubah ambang", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (ui.token == null && !ui.editing) {
            item("save") {
                Button(
                    onClick = actions.save,
                    enabled = !ui.saving && ui.name.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(if (ui.saving) "Menyiapkan…" else "Buat server")
                }
            }
            item("hint") {
                Text(
                    "Perintah pasang muncul di langkah berikutnya, setelah server dibuat.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (ui.editing) {
            item("save-edit") {
                Button(
                    onClick = actions.save,
                    enabled = !ui.saving && ui.name.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(if (ui.saving) "Menyimpan…" else "Simpan")
                }
            }
        }

        if (ui.token != null) {
            item("command") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text("1 · Salin, periksa, jalankan", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(10.dp))
                        val command = ui.installCommand
                        if (command == null) {
                            Text(
                                "Server belum menyiapkan URL unduhan agent. Jalankan installer manual dari " +
                                    "repositori (docs/RANCANGAN-VPS.md §3.8); perintah tidak dikarang di aplikasi.",
                                style = MaterialTheme.typography.bodySmall,
                                color = warn,
                            )
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                val scroll = rememberScrollState()
                                Column(
                                    Modifier.fillMaxWidth().horizontalScroll(scroll).padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    command.split('\n').forEach { line -> CodeLine(line) }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(
                                    onClick = { actions.copy(command) },
                                    colors = ButtonDefaults.textButtonColors(contentColor = accent),
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Salin perintah")
                                }
                            }
                            Text(
                                "Installer akan menanyakan token di langkah berikutnya.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item("token") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = warn.copy(alpha = 0.12f),
                ) {
                    Row(Modifier.padding(14.dp)) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = warn, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Token hanya ditampilkan sekali", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "Tempel saat installer bertanya. Kalau hilang, rotasi dari layar daftar — " +
                                    "token lama langsung mati.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        ui.token.take(4) + "…" + ui.token.takeLast(4),
                                        style = TaskifyTextStyles.code,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = { actions.copy(ui.token) },
                                        contentPadding = PaddingValues(horizontal = 8.dp),
                                        colors = ButtonDefaults.textButtonColors(contentColor = accent),
                                    ) { Text("Salin token", style = MaterialTheme.typography.labelLarge) }
                                }
                            }
                        }
                    }
                }
            }

            item("waiting") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                    val elapsed = (ui.waitingSeconds ?: 0).coerceIn(0, 120)
                    if (ui.firstData) {
                        StatusDot(VpsHealth.Online, size = 10.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Data pertama masuk", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "Host sudah terhubung. Metrik muncul di daftar.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        CircularProgressIndicator(
                            progress = { elapsed / 120f },
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = accent,
                            trackColor = accent.copy(alpha = 0.15f),
                            strokeCap = StrokeCap.Round,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                "Menunggu data pertama · ${elapsed / 60}:${(elapsed % 60).toString().padStart(2, '0')}",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                "Diperiksa tiap 5 detik, maksimal 2 menit",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item("done") {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = savedToken || ui.firstData,
                            onCheckedChange = { savedToken = it },
                            colors = CheckboxDefaults.colors(checkedColor = accent),
                        )
                        Text("Saya sudah menyimpan token", style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = actions.done,
                        enabled = savedToken || ui.firstData,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = MaterialTheme.shapes.medium,
                    ) { Text("Selesai") }
                }
            }
        }
    }

    if (editingAlerts) {
        AlertThresholdDialog(
            cpu = ui.alertCpuPct,
            mem = ui.alertMemPct,
            disk = ui.alertDiskPct,
            onDismiss = { editingAlerts = false },
            onConfirm = { cpu, mem, disk ->
                actions.alerts(cpu, mem, disk)
                editingAlerts = false
            },
        )
    }
}

/** Ambang 50–100 % dengan langkah 5; terlalu sempit di ponsel untuk slider tiga sumbu. */
@Composable
private fun AlertThresholdDialog(
    cpu: Int,
    mem: Int,
    disk: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int, Int) -> Unit,
) {
    var c by remember { mutableStateOf(cpu) }
    var m by remember { mutableStateOf(mem) }
    var d by remember { mutableStateOf(disk) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ambang peringatan") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ThresholdRow("CPU", c) { c = it }
                ThresholdRow("Memori", m) { m = it }
                ThresholdRow("Disk", d) { d = it }
                Text(
                    "Alarm baru padam setelah 5 poin di bawah ambang, supaya tidak berkedip.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(c, m, d) }) { Text("Simpan") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

@Composable
private fun ThresholdRow(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(64.dp))
        TextButton(onClick = { onChange((value - 5).coerceIn(50, 100)) }) { Text("−") }
        Text(
            "$value %",
            style = TaskifyTextStyles.metric.copy(fontSize = 17.sp),
            modifier = Modifier.width(64.dp),
        )
        TextButton(onClick = { onChange((value + 5).coerceIn(50, 100)) }) { Text("+") }
    }
}

private fun intervalLabel(seconds: Int): String = when (seconds) {
    30 -> "30 dtk"
    60 -> "1 mnt"
    120 -> "2 mnt"
    300 -> "5 mnt"
    else -> if (seconds % 60 == 0) "${seconds / 60} mnt" else "$seconds dtk"
}

/** Satu perintah di blok salin-tempel: satu baris, mono kecil, tidak dibungkus. */
@Composable
private fun CodeLine(text: String) {
    Text(
        text,
        style = TaskifyTextStyles.code.copy(fontSize = 11.sp),
        softWrap = false,
        maxLines = 1,
    )
}
