package com.rosyidputrar.taskify.ui.settings.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosyidputrar.taskify.core.backup.BackupFrequency
import com.rosyidputrar.taskify.core.backup.BackupState
import com.rosyidputrar.taskify.core.designsystem.component.launchSafe
import com.rosyidputrar.taskify.core.domain.files.formatBytes
import com.rosyidputrar.taskify.core.domain.sandi.MasterPassword
import com.rosyidputrar.taskify.feature.sandi.component.SecretField
import com.rosyidputrar.taskify.ui.settings.SettingsSection
import com.rosyidputrar.taskify.ui.settings.SwitchRow
import org.koin.compose.viewmodel.koinViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH.mm", Locale.forLanguageTag("id-ID"))
internal fun backupTime(ms: Long): String = WHEN.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupSection(viewModel: BackupViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val restore by viewModel.restore.collectAsStateWithLifecycle()
    var askPassword by rememberSaveable { mutableStateOf(false) }
    var askDisconnect by rememberSaveable { mutableStateOf(false) }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { viewModel.onConsent(it.data) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::choose) }
    LaunchedEffect(viewModel) {
        viewModel.consent.collect { consent.launch(IntentSenderRequest.Builder(it.intentSender).build()) }
    }

    SettingsSection("Backup Google Drive") {
        BackupContent(
            state, busy,
            BackupActions(
                connect = viewModel::connect, setPassword = { askPassword = true }, backupNow = viewModel::backupNow,
                frequency = viewModel::setFrequency, wifiOnly = viewModel::setWifiOnly,
                restore = viewModel::openRestore, disconnect = { askDisconnect = true },
            ),
        )
    }

    if (askPassword) BackupPasswordDialog(changing = state.enabled, onSave = viewModel::savePassword, onDismiss = { askPassword = false })
    if (askDisconnect) AlertDialog(
        onDismissRequest = { askDisconnect = false },
        title = { Text("Putuskan Google Drive?") },
        text = { Text("Backup otomatis berhenti dan sandi backup dilupakan dari HP ini. Berkas backup di Drive tidak dihapus dan tetap bisa dipulihkan dengan sandinya.") },
        confirmButton = { TextButton(onClick = { askDisconnect = false; viewModel.disconnect() }) { Text("Putuskan") } },
        dismissButton = { TextButton(onClick = { askDisconnect = false }) { Text("Batal") } },
    )
    restore?.let { step ->
        ModalBottomSheet(
            onDismissRequest = viewModel::closeRestore,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
        ) {
            RestoreContent(
                step,
                RestoreActions(
                    choose = viewModel::choose, pickFile = { pickFile.launch(arrayOf("*/*")) }, reload = viewModel::openRestore,
                    password = viewModel::submitPassword, oldMaster = viewModel::submitOldMaster, apply = viewModel::apply, close = viewModel::closeRestore,
                ),
                Modifier.verticalScroll(rememberScrollState()).imePadding(),
            )
        }
    }
}

class BackupActions(
    val connect: () -> Unit = {}, val setPassword: () -> Unit = {}, val backupNow: () -> Unit = {},
    val frequency: (BackupFrequency) -> Unit = {}, val wifiOnly: (Boolean) -> Unit = {},
    val restore: () -> Unit = {}, val disconnect: () -> Unit = {},
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackupContent(state: BackupState, busy: String?, actions: BackupActions) {
    val idle = busy == null
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            when {
                state.account == null -> "Belum terhubung"
                !state.enabled -> "Terhubung, belum aktif"
                else -> "Backup otomatis aktif"
            },
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            when {
                state.account == null -> "Simpan salinan terenkripsi semua data ke Google Drive-mu secara otomatis. Taskify hanya bisa melihat berkas yang dibuatnya sendiri."
                !state.enabled -> "${state.account}\nAtur sandi backup untuk mulai, atau pulihkan backup yang sudah ada."
                else -> state.account.orEmpty() + "\n" + (state.lastSuccessMs?.let { "Terakhir ${backupTime(it)} · ${formatBytes(state.lastSizeBytes)}" } ?: "Belum ada backup dari HP ini.")
            },
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
        state.problem?.let {
            Text(
                it.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        busy?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                state.account == null -> Button(actions.connect, enabled = idle) { Text("Hubungkan Google Drive") }
                !state.enabled -> Button(actions.setPassword, enabled = idle) { Text("Atur sandi backup") }
                state.problem?.needsUser == true && state.problem != com.rosyidputrar.taskify.core.backup.BackupProblem.DriveFull ->
                    if (state.problem == com.rosyidputrar.taskify.core.backup.BackupProblem.PasswordLost) Button(actions.setPassword, enabled = idle) { Text("Atur ulang sandi") }
                    else Button(actions.connect, enabled = idle) { Text("Hubungkan ulang") }
                else -> Button(actions.backupNow, enabled = idle) { Text("Backup sekarang") }
            }
            OutlinedButton(actions.restore, enabled = idle) { Text("Pulihkan") }
        }

        if (state.enabled) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                BackupFrequency.entries.forEachIndexed { i, f ->
                    SegmentedButton(
                        selected = f == state.frequency, onClick = { actions.frequency(f) },
                        shape = SegmentedButtonDefaults.itemShape(i, BackupFrequency.entries.size), label = { Text(f.label) },
                    )
                }
            }
            SwitchRow("Hanya lewat Wi-Fi", "Matikan untuk mengizinkan data seluler.", state.wifiOnly, actions.wifiOnly)
        }
        if (state.account != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (state.enabled) TextButton(actions.setPassword, enabled = idle) { Text("Ganti sandi backup") }
            TextButton(actions.disconnect, enabled = idle) { Text("Putuskan") }
        }
        Text(
            "7 backup terbaru disimpan. Isi file lampiran, riwayat chat AI, serta catatan notifikasi & pemakaian HP tidak ikut.",
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
    }
}

@Composable
private fun BackupPasswordDialog(changing: Boolean, onSave: suspend (String) -> String?, onDismiss: () -> Unit) {
    // Sengaja bukan rememberSaveable: sandi tidak boleh masuk Bundle yang disimpan sistem.
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun save() {
        if (saving) return
        if (password != confirm) { error = "Kedua sandi belum sama."; return }
        saving = true
        scope.launchSafe {
            try {
                error = onSave(password)
                if (error == null) onDismiss()
            } finally {
                saving = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(if (changing) "Ganti sandi backup" else "Sandi backup") },
        text = { PasswordFields(password, { password = it; error = null }, confirm, { confirm = it; error = null }, error, changing, ::save) },
        confirmButton = { TextButton(::save, enabled = !saving && password.isNotEmpty() && confirm.isNotEmpty()) { Text(if (saving) "Memeriksa…" else "Simpan & backup") } },
        dismissButton = { TextButton(onDismiss, enabled = !saving) { Text("Batal") } },
    )
}

@Composable
internal fun PasswordFields(
    password: String, onPassword: (String) -> Unit, confirm: String, onConfirm: (String) -> Unit, error: String?, changing: Boolean, onDone: () -> Unit,
) {
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Backup dikunci dengan sandi ini sebelum dikirim, jadi Google pun tidak bisa membacanya. Kalau lupa, backup TIDAK bisa dibuka lagi: simpan di tempat aman di luar HP ini.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (changing) Text("Backup lama tetap memakai sandi yang lama.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SecretField(password, onPassword, "Sandi backup", supporting = "Minimal ${MasterPassword.MIN_LENGTH} karakter. ${MasterPassword.ADVICE}")
        SecretField(confirm, onConfirm, "Ulangi sandi", imeAction = ImeAction.Done, onDone = onDone, error = error)
    }
}
