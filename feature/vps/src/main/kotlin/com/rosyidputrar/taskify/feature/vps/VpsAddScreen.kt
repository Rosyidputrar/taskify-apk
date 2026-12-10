package com.rosyidputrar.taskify.feature.vps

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyStatus
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme

private val INTERVALS = listOf("30 dtk" to 30, "1 mnt" to 60, "2 mnt" to 120, "5 mnt" to 300)

/**
 * Tambah host: form singkat, satu blok perintah, dan status "menunggu data pertama".
 * Token ditampilkan terpisah dari perintah — installer yang menanyakannya, supaya token tidak
 * tertinggal di riwayat shell VPS.
 */
@Composable
fun VpsAddContent(
    onBack: () -> Unit,
    onCopyCommand: () -> Unit,
    onCopyToken: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Server)
    val warn = TaskifyStatus.warn
    var name by remember { mutableStateOf("VPS Jakarta") }
    var interval by remember { mutableStateOf(1) }
    var saved by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item("header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.padding(start = 0.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali")
                }
                Column {
                    Text("Tambah server", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Satu perintah di VPS, lalu selesai",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item("name") {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nama") },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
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
                    INTERVALS.forEachIndexed { i, (label, _) ->
                        SegmentedButton(
                            selected = i == interval,
                            onClick = { interval = i },
                            shape = SegmentedButtonDefaults.itemShape(i, INTERVALS.size),
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
            }
        }
        item("thresholds") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Ambang peringatan", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "CPU 90 % · Memori 90 % · Disk 90 %",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.Outlined.ExpandMore, contentDescription = "Ubah ambang", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item("command") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text("1 · Salin, periksa, jalankan", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(10.dp))
                    Surface(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f), shape = MaterialTheme.shapes.small) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text("curl -fsSLO https://…/v1/taskify-vps.sh", style = TaskifyTextStyles.code)
                            Text("curl -fsSLO https://…/v1/install.sh", style = TaskifyTextStyles.code)
                            Text("sudo bash install.sh --url https://…/vps-ingest", style = TaskifyTextStyles.code)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onCopyCommand) {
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
                            "Tempel saat installer bertanya. Kalau hilang, rotasi dari layar ini.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(10.dp))
                        Surface(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), shape = MaterialTheme.shapes.small) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("9tKd…7fQ2", style = TaskifyTextStyles.code, modifier = Modifier.weight(1f))
                                TextButton(onClick = onCopyToken, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text("Salin token", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        }
        item("waiting") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = accent)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Menunggu data pertama · 0:42", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Diperiksa tiap 5 detik, maksimal 2 menit",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item("done") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = saved, onCheckedChange = { saved = it })
                    Text("Saya sudah menyimpan token", style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = {},
                    enabled = saved,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = MaterialTheme.shapes.medium,
                ) { Text("Selesai") }
            }
        }
    }
}
