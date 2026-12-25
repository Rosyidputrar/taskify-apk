package com.rosyidputrar.taskify.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosyidputrar.taskify.core.designsystem.component.ModuleHeader
import com.rosyidputrar.taskify.core.designsystem.component.rememberNotificationPermission
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.reminders.NotificationKind
import com.rosyidputrar.taskify.core.reminders.NotificationTime
import com.rosyidputrar.taskify.core.ui.TimePickerDialog
import com.rosyidputrar.taskify.ui.placeholder.BackButton
import org.koin.compose.viewmodel.koinViewModel

/** Pintu di Pengaturan menuju halaman notifikasi. */
@Composable
fun NotificationEntry(viewModel: SettingsViewModel, onOpen: () -> Unit) {
    val ui by viewModel.notifications.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refreshNotifications()
        onPauseOrDispose { }
    }
    SettingsSection("Notifikasi") {
        Text(
            if (ui.canPost) "Pengingat, ringkasan, batas kebiasaan, dan jam tenang." else "Notifikasi Taskify belum diizinkan, jadi pengingat tidak akan tampil.",
            style = MaterialTheme.typography.bodyMedium,
            color = if (ui.canPost) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onOpen) { Text("Atur notifikasi") }
    }
}

@Composable
fun NotificationSettingsScreen(contentPadding: PaddingValues, onBack: () -> Unit, viewModel: SettingsViewModel = koinViewModel(), samples: NotificationSamples = org.koin.compose.koinInject()) {
    val ui by viewModel.notifications.collectAsStateWithLifecycle()
    val choices by viewModel.choices.collectAsStateWithLifecycle()
    val request = rememberNotificationPermission { viewModel.refreshNotifications() }
    LifecycleResumeEffect(Unit) {
        viewModel.refreshNotifications()
        onPauseOrDispose { }
    }
    NotificationSettingsContent(contentPadding, onBack, ui, choices, request, viewModel::setHideContent, viewModel::setKind, viewModel::setTime, onSample = samples::show)
}

@Composable
internal fun NotificationSettingsContent(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    ui: SettingsViewModel.NotificationUi,
    choices: SettingsViewModel.NotificationChoices,
    onRequest: () -> Unit,
    onHide: (Boolean) -> Unit,
    onKind: (NotificationKind, Boolean) -> Unit,
    onTime: (NotificationTime, String) -> Unit,
    onSample: (NotificationSample) -> Unit = {},
) {
    var picking by rememberSaveable { mutableStateOf<NotificationTime?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { ModuleHeader(TaskifyModule.Settings, title = "Notifikasi", subtitle = "Berlaku untuk perangkat ini", navigation = { BackButton(onBack) }) }
        item { SettingsSection("Izin & privasi") { Permissions(ui, onRequest, onHide) } }
        if (ui.canPost) item { SettingsSection("Coba tampilan") { Samples(onSample) } }
        item {
            SettingsSection("Ringkasan") {
                KindRow(NotificationKind.Morning, "Ringkasan pagi", "Tugas, tagihan, dan kebiasaan hari ini. Tidak tampil bila kosong.", choices, onKind, NotificationTime.Morning) { picking = it }
                KindRow(NotificationKind.Weekly, "Ringkasan mingguan", "Setiap Senin: minggu lalu dibanding sebelumnya, dan satu temuan dari Wawasan.", choices, onKind, NotificationTime.Weekly) { picking = it }
            }
        }
        item {
            SettingsSection("Kebiasaan") {
                KindRow(NotificationKind.Evening, "Pengingat malam", "Kebiasaan yang belum tercapai. Yang manual bisa dicentang langsung bila isi notifikasi ditampilkan.", choices, onKind, NotificationTime.Evening) { picking = it }
                KindRow(NotificationKind.LimitNear, "Hampir lewat batas", "Saat jatah waktu tinggal sekitar 10 menit. Bisa terlambat saat HP menghemat baterai.", choices, onKind)
                KindRow(NotificationKind.LimitOver, "Lewat batas", "Sekali per kebiasaan per hari.", choices, onKind)
            }
        }
        item {
            SettingsSection("Pengingat lain") {
                KindRow(NotificationKind.Bills, "Tagihan jatuh tempo", "Transaksi berulang yang menunggu dicatat: langsung Catat atau Lewati dari notifikasi.", choices, onKind)
                KindRow(NotificationKind.Budgets, "Anggaran hampir habis", "Saat pengeluaran mencapai batas peringatan anggaran, dan saat terlampaui.", choices, onKind)
                KindRow(NotificationKind.Journal, "Jaga streak jurnal", "Hanya bila streak akan putus.", choices, onKind, NotificationTime.Journal) { picking = it }
                KindRow(NotificationKind.Agents, "Aktivitas agen AI", "Sekali sehari, hanya bila agen mengubah sesuatu hari itu. Butuh internet.", choices, onKind, NotificationTime.Agents) { picking = it }
            }
        }
        item {
            SettingsSection("Jam tenang") {
                KindRow(NotificationKind.Quiet, "Aktifkan jam tenang", "Tagihan dan anggaran ditunda sampai selesai; peringatan batas kebiasaan tidak tampil.", choices, onKind)
                if (NotificationKind.Quiet in choices.on) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TimeButton("Mulai", NotificationTime.QuietFrom, choices) { picking = it }
                    TimeButton("Selesai", NotificationTime.QuietTo, choices) { picking = it }
                }
                Text(
                    "Pengingat tugas, Mode Fokus, dan notifikasi yang jamnya kamu atur sendiri tetap tampil.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    picking?.let { which ->
        TimePickerDialog(
            choices.times[which],
            onPick = { t -> picking = null; if (t != null) onTime(which, t.take(5)) },
            onDismiss = { picking = null },
        )
    }
}

/** Memunculkan contoh tiap notifikasi. Isinya karangan, dan tombolnya tidak mengubah data. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Samples(onSample: (NotificationSample) -> Unit) {
    Text(
        "Munculkan contoh untuk melihat bentuknya di HP ini. Isinya karangan dan tombolnya tidak mengubah data. Mode Fokus dan unggahan bisa dicoba langsung dari fiturnya.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NotificationSample.entries.forEach { sample -> androidx.compose.material3.AssistChip(onClick = { onSample(sample) }, label = { Text(sample.label) }) }
    }
}

@Composable
private fun Permissions(ui: SettingsViewModel.NotificationUi, onRequest: () -> Unit, onHide: (Boolean) -> Unit) {
    val context = LocalContext.current
    Text(
        "Pengingat tugas berbunyi sebagai alarm di HP ini, tetap jalan tanpa internet. Pengingat yang dibuat di laptop ikut terpasang setelah tersinkron.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(10.dp))
    // Ditolak permanen / dimatikan di sistem: onRequest langsung ke pengaturan notifikasi Taskify.
    StatusRow(ui.canPost, if (ui.canPost) "Notifikasi diizinkan" else "Notifikasi belum diizinkan", if (ui.canPost) null else "Izinkan", onRequest)
    StatusRow(
        ui.exactAlarms, if (ui.exactAlarms) "Alarm tepat waktu aktif" else "Alarm bisa terlambat beberapa menit",
        if (ui.exactAlarms || Build.VERSION.SDK_INT < 31) null else "Aktifkan",
    ) { context.open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))) }
    ui.live?.let { live ->
        StatusRow(live, if (live) "Notifikasi hidup aktif (Mode Fokus, tenggat, transfer)" else "Notifikasi hidup dimatikan", if (live) null else "Aktifkan") {
            context.open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }
    ui.island?.let { on ->
        StatusRow(on, if (on) "HyperIsland aktif untuk semua notifikasi Taskify" else "Notifikasi fokus / HyperIsland belum diizinkan", if (on) null else "Aktifkan") {
            context.open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }
    SwitchRow(
        title = "Sembunyikan isi notifikasi",
        subtitle = "Pengingat tampil tanpa judul, ringkasan hanya jumlahnya.",
        checked = ui.hideContent, onChange = onHide,
    )
}

/** Sebagian HP tidak punya halaman ini. */
private fun Context.open(intent: Intent) { runCatching { startActivity(intent) } }

@Composable
private fun KindRow(
    kind: NotificationKind, title: String, subtitle: String, choices: SettingsViewModel.NotificationChoices, onKind: (NotificationKind, Boolean) -> Unit,
    time: NotificationTime? = null, onPick: (NotificationTime) -> Unit = {},
) {
    SwitchRow(title, subtitle, kind in choices.on) { onKind(kind, it) }
    if (time != null && kind in choices.on) TimeButton("Jam", time, choices, onPick)
}

@Composable
private fun TimeButton(label: String, time: NotificationTime, choices: SettingsViewModel.NotificationChoices, onPick: (NotificationTime) -> Unit) {
    TextButton(onClick = { onPick(time) }) { Text("$label ${choices.times[time].orEmpty().replace(':', '.')}") }
}

@Composable
private fun StatusRow(ok: Boolean, title: String, action: String?, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}
