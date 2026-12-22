package com.rosyidputrar.taskify.ui.settings.backup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.backup.DriveBackup
import com.rosyidputrar.taskify.core.domain.backup.RestorePlan
import com.rosyidputrar.taskify.core.domain.files.formatBytes
import com.rosyidputrar.taskify.feature.sandi.component.SecretField
import java.time.Instant

class RestoreActions(
    val choose: (DriveBackup) -> Unit = {}, val pickFile: () -> Unit = {}, val reload: () -> Unit = {},
    val password: (String) -> Unit = {}, val oldMaster: (String) -> Unit = {}, val apply: () -> Unit = {}, val close: () -> Unit = {},
)

/** Nama yang dikenal pengguna; tabel penghubung (tag terpasang, versi, dst.) tidak dirinci. */
private val LABELS = listOf(
    "tasks" to "tugas", "task_lists" to "daftar tugas", "journal_entries" to "jurnal", "notes" to "catatan", "transactions" to "transaksi",
    "wallets" to "dompet", "categories" to "kategori", "budgets" to "anggaran", "debts" to "hutang/piutang", "recurring_transactions" to "transaksi berulang",
    "snippets" to "snippet", "code_projects" to "project", "config_files" to "berkas konfigurasi", "pw_items" to "sandi", "pw_keys" to "kunci brankas Sandi",
    "attachments" to "lampiran", "tags" to "tag",
)

internal fun restoreSummary(plan: RestorePlan): List<String> = LABELS.mapNotNull { (table, label) -> plan.added[table]?.let { "$it $label" } }

@Composable
internal fun RestoreContent(step: RestoreStep, actions: RestoreActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Pulihkan backup", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        when (step) {
            is RestoreStep.Loading -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator()
                Text(step.label, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            is RestoreStep.Choose -> Choose(step, actions)
            is RestoreStep.Password -> OnePassword(
                "Backup ini terkunci. Masukkan sandi backup yang dipakai saat membuatnya.", "Sandi backup", "Buka", step.error, actions.password,
            )
            is RestoreStep.Preview -> Preview(step, actions)
            is RestoreStep.Applying -> {
                Text("Memulihkan… Biarkan Taskify terbuka sampai selesai.", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                LinearProgressIndicator(progress = { step.progress }, modifier = Modifier.fillMaxWidth())
            }
            is RestoreStep.Done -> {
                Text("${step.added} data dipulihkan dan sedang disinkronkan ke server.", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (step.leftOut > 0) Muted("${step.leftOut} data tidak ikut dipulihkan.")
                Button(actions.close) { Text("Selesai") }
            }
        }
    }
}

@Composable
private fun Muted(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun ErrorText(text: String) =
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })

@Composable
private fun Choose(step: RestoreStep.Choose, actions: RestoreActions) {
    Text("Hanya data yang hilang yang ditambahkan. Data yang ada sekarang tidak ditimpa atau dihapus.", style = MaterialTheme.typography.bodyMedium)
    step.error?.let { ErrorText(it) }
    when {
        step.error != null && step.connected -> OutlinedButton(actions.reload) { Text("Muat daftar dari Drive") }
        !step.connected -> Muted("Hubungkan Google Drive untuk melihat backup di sana.")
        step.files.isEmpty() && step.error == null -> Muted("Belum ada backup di Google Drive ini.")
    }
    step.files.forEach { choice ->
        Column(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { actions.choose(choice.file) }.padding(vertical = 8.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(backupTime(choice.file.createdMs), style = MaterialTheme.typography.titleSmall)
            Muted(formatBytes(choice.file.size) + if (choice.mine) "" else " · dari akun Taskify lain")
        }
        HorizontalDivider()
    }
    OutlinedButton(actions.pickFile) { Text("Pilih berkas dari HP") }
}

@Composable
private fun OnePassword(text: String, label: String, button: String, error: String?, onSubmit: (String) -> Unit) {
    var value by remember { mutableStateOf("") } // tidak disimpan ke Bundle
    fun submit() { if (value.isNotEmpty()) onSubmit(value) }
    Text(text, style = MaterialTheme.typography.bodyMedium)
    SecretField(value, { value = it }, label, imeAction = ImeAction.Done, onDone = ::submit, error = error)
    Button(::submit, enabled = value.isNotEmpty()) { Text(button) }
}

@Composable
private fun Preview(step: RestoreStep.Preview, actions: RestoreActions) {
    val plan = step.backup.plan
    step.backup.exportedAt?.let { at -> runCatching { Instant.parse(at).toEpochMilli() }.getOrNull() }?.let { Muted("Dibuat ${backupTime(it)}") }
    if (plan.otherAccount) Text("Backup ini dari akun Taskify lain. Isinya disalin ke akun yang sedang dipakai.", style = MaterialTheme.typography.bodyMedium)
    val summary = restoreSummary(plan)
    Text(
        when {
            plan.total == 0 -> "Tidak ada yang perlu ditambahkan."
            summary.isEmpty() -> "Akan ditambahkan: ${plan.total} data pelengkap."
            else -> "Akan ditambahkan: ${summary.joinToString(", ")}."
        },
        style = MaterialTheme.typography.titleSmall,
    )
    if (plan.existing > 0) Muted("${plan.existing} data sudah ada dan tidak diubah.")
    if (plan.foreignAttachments > 0) Muted("${plan.foreignAttachments} lampiran dilewati: berkasnya milik akun lama.")
    if (plan.broken > 0) Muted("${plan.broken} data dilewati: dompet, kategori, atau item induknya tidak ada di backup.")
    if (plan.needsOldVault > 0) {
        HorizontalDivider()
        if (plan.needsVaultHere) {
            Text("${plan.needsOldVault} item terkunci (Sandi, konfigurasi, atau catatan) belum bisa ikut. Buat brankas di modul Sandi dulu, lalu ulangi.", style = MaterialTheme.typography.bodyMedium)
        } else {
            OnePassword(
                "${plan.needsOldVault} item terkunci memakai kunci brankas lama. Buka modul Sandi lebih dulu, lalu isi master password yang berlaku saat backup dibuat. Boleh dilewati.",
                "Master password lama", "Sertakan item terkunci", null, actions.oldMaster,
            )
        }
    }
    step.error?.let { ErrorText(it) }
    if (plan.total > 0) Button(actions.apply, Modifier.fillMaxWidth()) { Text("Pulihkan ${plan.total} data") }
    else OutlinedButton(actions.close) { Text("Tutup") }
}
