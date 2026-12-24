package com.rosyidputrar.taskify.ui.settings.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.rosyidputrar.taskify.core.domain.agents.AgentAccess
import com.rosyidputrar.taskify.core.domain.agents.AgentArea
import com.rosyidputrar.taskify.core.domain.agents.AgentCall
import com.rosyidputrar.taskify.core.domain.agents.AgentClient
import com.rosyidputrar.taskify.core.domain.agents.AgentPreset
import com.rosyidputrar.taskify.core.domain.agents.AgentScopes
import com.rosyidputrar.taskify.core.domain.agents.AgentText
import com.rosyidputrar.taskify.core.domain.agents.SetupField
import com.rosyidputrar.taskify.ui.settings.SwitchRow

private const val DEFAULT_DAYS = 90
private val ScopesSaver = listSaver<Set<String>, String>({ it.toList() }, { it.toSet() })

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgentBottomSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) =
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { content() }

@Composable
private fun SheetColumn(content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) { content() }

@Composable
private fun Title(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
private fun Problem(text: String?) {
    if (text != null) Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun NameField(name: String, onChange: (String) -> Unit) =
    OutlinedTextField(name, { onChange(it.take(AgentText.MAX_NAME)) }, Modifier.fillMaxWidth(), label = { Text("Nama agen") }, placeholder = { Text("Claude di HP") }, singleLine = true)

@Composable
fun CreateAgent(busy: Boolean, error: String?, onCreate: (String, Set<String>, Int?) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    /** null = atur sendiri. */
    var preset by rememberSaveable { mutableStateOf<AgentPreset?>(AgentPreset.Daily) }
    var scopes by rememberSaveable(stateSaver = ScopesSaver) { mutableStateOf(AgentPreset.Daily.scopes) }
    var days by rememberSaveable { mutableStateOf<Int?>(DEFAULT_DAYS) }
    SheetColumn {
        Title("Hubungkan agen")
        NameField(name) { name = it }
        Heading("Izin")
        Column(Modifier.selectableGroup()) {
            AgentPreset.entries.forEach { p -> Choice(preset == p, p.label, p.detail) { preset = p; scopes = p.scopes } }
            Choice(preset == null, "Atur sendiri", "Pilih per bagian, termasuk Keuangan, Jurnal, dan Kebiasaan") { preset = null }
        }
        if (preset == null) ScopeEditor(scopes) { scopes = it }
        Heading("Masa berlaku")
        ExpiryPicker(days) { days = it }
        Problem(error)
        Button({ onCreate(name, scopes, days) }, Modifier.fillMaxWidth(), enabled = !busy && name.isNotBlank() && scopes.isNotEmpty()) {
            Text(if (busy) "Membuat…" else "Buat token")
        }
        if (name.isBlank()) Muted("Beri nama dulu supaya mudah dikenali.") else if (scopes.isEmpty()) Muted("Pilih minimal satu izin.")
    }
}

@Composable
private fun Choice(selected: Boolean, title: String, detail: String, onSelect: () -> Unit) = Row(
    Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).heightIn(min = 56.dp).padding(vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(selected, onClick = null)
    Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleSmall); Muted(detail) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScopeEditor(scopes: Set<String>, onChange: (Set<String>) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    AgentArea.entries.forEach { area ->
        val access = AgentScopes.access(scopes, area)
        Column {
            Text(area.label, style = MaterialTheme.typography.titleSmall)
            Muted(area.detail)
            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AgentAccess.entries.forEach { a ->
                    FilterChip(
                        selected = a == access, onClick = { onChange(AgentScopes.with(scopes, area, a)) }, label = { Text(a.label) },
                        // Pembaca layar menyebut bagiannya: tanpa ini ada tujuh tombol "Baca" yang terdengar sama.
                        modifier = Modifier.semantics { contentDescription = "${area.label}: ${a.label}" },
                    )
                }
            }
            if (area.personal && access != AgentAccess.None) Muted("Data pribadi. Yang dibaca agen ikut terkirim ke penyedia AI-nya.")
            if (area.canShare && access == AgentAccess.Write) SwitchRow(
                "Boleh membagikan ke publik", "Biarkan mati kecuali perlu: agen yang terkecoh bisa membagikan isi yang salah.",
                AgentScopes.canShare(scopes, area),
            ) { onChange(AgentScopes.withShare(scopes, area, it)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExpiryPicker(days: Int?, onChange: (Int?) -> Unit) {
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AgentText.EXPIRY_DAYS.forEach { d -> FilterChip(d == days, { onChange(d) }, { Text(AgentText.expiryLabel(d)) }) }
    }
    Muted(
        if (days == null) "Token tanpa batas waktu tetap berlaku sampai kamu mencabutnya. Pilih ini hanya bila perlu."
        else "Setelah itu agen tidak bisa masuk sampai kamu memperpanjangnya.",
    )
}

class AgentDetailActions(
    val save: (String, String, Set<String>) -> Unit = { _, _, _ -> }, val extend: (String, Int?) -> Unit = { _, _ -> },
    val rotate: (String) -> Unit = {}, val revoke: (String) -> Unit = {}, val undo: (AgentCall) -> Unit = {}, val more: () -> Unit = {},
    val openItem: (AgentCall) -> Unit = {},
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentDetail(sheet: AgentSheet.Detail, busy: AgentsUi.Work?, error: String?, now: Long, actions: AgentDetailActions) {
    val agent = sheet.agent
    var name by rememberSaveable(agent.id) { mutableStateOf(agent.name) }
    var scopes by rememberSaveable(agent.id, stateSaver = ScopesSaver) { mutableStateOf(agent.scopes) }
    var days by rememberSaveable(agent.id) { mutableStateOf<Int?>(DEFAULT_DAYS) }
    var ask by rememberSaveable { mutableStateOf<AgentsUi.Kind?>(null) }
    val idle = busy == null
    SheetColumn {
        Title(agent.name)
        Muted("Token …${agent.hint} · ${AgentText.expiry(agent.expiresAt, now)}\n${AgentText.usage(agent, now)}")
        Problem(error)
        NameField(name) { name = it }
        ScopeEditor(scopes) { scopes = it }
        Button(
            { actions.save(agent.id, name, scopes) }, Modifier.fillMaxWidth(),
            enabled = idle && name.isNotBlank() && scopes.isNotEmpty() && (name.trim() != agent.name || scopes != agent.scopes),
        ) { Text(if (busy?.kind == AgentsUi.Kind.Save) "Menyimpan…" else "Simpan") }
        Heading("Masa berlaku mulai hari ini")
        ExpiryPicker(days) { days = it }
        OutlinedButton({ actions.extend(agent.id, days) }, enabled = idle) { Text(if (busy?.kind == AgentsUi.Kind.Extend) "Menerapkan…" else "Terapkan") }
        Heading("Aktivitas")
        ActivityList(sheet.activity, now, busy, showAgent = false, onUndo = actions.undo, onMore = actions.more, onRetry = actions.more, onOpen = actions.openItem)
        Heading("Akses")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ ask = AgentsUi.Kind.Rotate }, enabled = idle) { Text("Ganti token") }
            OutlinedButton({ ask = AgentsUi.Kind.Revoke }, enabled = idle, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Cabut akses") }
        }
    }
    when (ask) {
        AgentsUi.Kind.Rotate -> Confirm("Ganti token?", "Token lama langsung mati. Agen perlu diatur ulang dengan token baru.", "Ganti token", { ask = null }) { actions.rotate(agent.id) }
        AgentsUi.Kind.Revoke -> Confirm("Cabut akses ${agent.name}?", "Agen langsung tidak bisa masuk. Data yang sudah dibuatnya tetap ada.", "Cabut akses", { ask = null }) { actions.revoke(agent.id) }
        else -> Unit
    }
}

@Composable
private fun Confirm(title: String, text: String, action: String, onDismiss: () -> Unit, dismiss: String = "Batal", onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
    confirmButton = { TextButton({ onDismiss(); onConfirm() }) { Text(action) } },
    dismissButton = { TextButton(onDismiss) { Text(dismiss) } },
)

/** Jendela tersendiri, bukan lembar geser: token tidak bisa dilihat lagi, jadi tidak boleh tertutup karena tergeser. */
@Composable
internal fun TokenDialog(sheet: AgentSheet.Token, mcpUrl: String, onCopy: (SetupField) -> Boolean, onShare: (String) -> Unit, onClose: () -> Unit) {
    var leaving by rememberSaveable { mutableStateOf(false) }
    val close = { if (sheet.copied) onClose() else leaving = true }
    Dialog(close, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) { TokenContent(sheet, mcpUrl, onCopy, onShare, close, Modifier.safeDrawingPadding()) }
        if (leaving) Confirm("Token belum disalin", "Token ini tidak bisa dilihat lagi setelah ditutup. Kamu perlu menggantinya nanti di rincian agen.", "Tutup saja", { leaving = false }, "Kembali", onClose)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TokenContent(
    sheet: AgentSheet.Token, mcpUrl: String, onCopy: (SetupField) -> Boolean, onShare: (String) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier,
) {
    var client by rememberSaveable { mutableStateOf(AgentClient.Claude) }
    var visible by rememberSaveable { mutableStateOf(false) }
    /** Nama kolom yang terakhir disalin → hasilnya, tampil di kolom itu sendiri. */
    var status by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    val setup = AgentText.setup(client, mcpUrl, sheet.token)
    val masked = "tsk_••••••••${sheet.token.takeLast(4)}"
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Title("Sambungkan ${sheet.agent.name}")
        Text("Salin sekarang. Token ini tidak bisa dilihat lagi setelah ditutup, dan jangan bagikan ke orang lain.")
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AgentClient.entries.forEach { c -> FilterChip(c == client, { client = c; status = null }, { Text(c.label) }) }
        }
        setup.steps.forEachIndexed { i, step -> Text(if (setup.steps.size > 1) "${i + 1}. $step" else step, style = MaterialTheme.typography.bodyMedium) }
        setup.fields.forEach { field ->
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(field.label, style = MaterialTheme.typography.labelLarge)
                    Text(if (visible) field.value else field.value.replace(sheet.token, masked), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    TextButton({
                        status = field.label to if (!onCopy(field)) "Tidak bisa menyalin. Coba lagi atau pakai Bagikan."
                        else "✓ ${field.label} disalin." + if (field.secret) " Papan klip dikosongkan setelah 2 menit." else ""
                    }) { Text("Salin ${field.label.lowercase()}") }
                    status?.takeIf { it.first == field.label }?.let { Text(it.second, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ visible = !visible }) { Text(if (visible) "Sembunyikan token" else "Tampilkan token") }
            OutlinedButton({ onShare(setup.fields.joinToString("\n") { it.value }) }) { Text("Bagikan ke laptop") }
        }
        Muted("Bagikan hanya lewat aplikasi yang kamu percaya: siapa pun yang punya token ini bisa masuk sesuai izinnya.")
        Text(
            when (sheet.connection) {
                Connection.Waiting -> "Menunggu agen tersambung…"
                Connection.Connected -> "✓ Terhubung. Agen sudah bisa memakai Taskify."
                Connection.Stopped -> "Belum ada koneksi. Kalau sudah dipasang, statusnya tampil di daftar agen setelah dipakai."
            },
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall,
        )
        Button(onClose, Modifier.fillMaxWidth()) { Text("Selesai") }
    }
}
