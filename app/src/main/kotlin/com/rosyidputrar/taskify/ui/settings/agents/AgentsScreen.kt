package com.rosyidputrar.taskify.ui.settings.agents

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosyidputrar.taskify.core.designsystem.component.LoadingBlock
import com.rosyidputrar.taskify.core.designsystem.component.ModuleHeader
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.domain.agents.Agent
import com.rosyidputrar.taskify.core.domain.agents.AgentCall
import com.rosyidputrar.taskify.core.domain.agents.AgentState
import com.rosyidputrar.taskify.core.domain.agents.AgentText
import com.rosyidputrar.taskify.core.sandi.SecureClipboard
import com.rosyidputrar.taskify.core.ui.share.ShareFiles
import com.rosyidputrar.taskify.ui.placeholder.BackButton
import com.rosyidputrar.taskify.ui.settings.SettingsSection
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel

class AgentsActions(
    val back: () -> Unit = {}, val refresh: () -> Unit = {}, val connect: () -> Unit = {}, val open: (Agent) -> Unit = {},
    val undo: (AgentCall) -> Unit = {}, val more: () -> Unit = {}, val retryActivity: () -> Unit = {}, val openItem: (AgentCall) -> Unit = {},
)

/** @param clipboard milik layar ini sendiri: yang di Sandi dikosongkan saat brankas terkunci, padahal token baru akan ditempel. */
@Composable
fun AgentsScreen(
    contentPadding: PaddingValues, mcpUrl: String, clipboard: SecureClipboard, onBack: () -> Unit, onOpenItem: (AgentCall) -> Unit,
    viewModel: AgentsViewModel = koinViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ui.agents) { while (true) { now = System.currentTimeMillis(); delay(30_000) } }
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    AgentsContent(
        ui, now, contentPadding,
        AgentsActions(onBack, viewModel::refresh, viewModel::openCreate, viewModel::open, viewModel::undo, viewModel::moreActivity, viewModel::retryActivity, onOpenItem),
    )
    when (val sheet = ui.sheet) {
        null -> Unit
        AgentSheet.Create -> AgentBottomSheet(viewModel::closeSheet) { CreateAgent(ui.busy != null, ui.sheetError, viewModel::create) }
        is AgentSheet.Detail -> AgentBottomSheet(viewModel::closeSheet) {
            AgentDetail(
                sheet, ui.busy, ui.sheetError, now,
                AgentDetailActions(
                    viewModel::save, viewModel::extend, viewModel::rotate, viewModel::revoke, viewModel::undo, viewModel::moreDetailActivity,
                    openItem = { viewModel.closeSheet(); onOpenItem(it) },
                ),
            )
        }
        is AgentSheet.Token -> {
            LifecycleResumeEffect(sheet.token) {
                viewModel.watchConnection()
                onPauseOrDispose { viewModel.stopWatching() }
            }
            TokenDialog(
                sheet, mcpUrl,
                onCopy = { field -> clipboard.copy(field.label, field.value, secret = field.secret, clearAfterMs = TOKEN_CLEAR_MS).also { if (it && field.secret) viewModel.tokenCopied() } },
                onShare = { text -> ShareFiles.shareText(context, text, chooserTitle = "Kirim ke perangkatmu"); viewModel.tokenCopied() },
                onClose = viewModel::closeSheet,
            )
        }
    }
}

/** Lebih lama dari sandi biasa: menempelkannya butuh berpindah aplikasi dan membuka setelan konektor. */
private const val TOKEN_CLEAR_MS = 120_000L

@Composable
fun AgentsContent(ui: AgentsUi, now: Long, contentPadding: PaddingValues, actions: AgentsActions) {
    val agents = ui.agents
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item(key = "header") { ModuleHeader(TaskifyModule.Settings, title = "Agen AI", subtitle = "Hubungkan Claude dan agen lain", navigation = { BackButton(actions.back) }) }
        ui.error?.let { message ->
            item(key = "error") {
                SettingsSection("Belum bisa dimuat") {
                    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(8.dp))
                    if (ui.needsMfa) Muted("Aktifkan Verifikasi dua langkah di Pengaturan, lalu masuk lagi.")
                    else OutlinedButton(actions.refresh, enabled = !ui.loading) { Text(if (ui.loading) "Memuat…" else "Coba lagi") }
                }
            }
        }
        when {
            agents == null -> if (ui.error == null) item(key = "loading") { LoadingBlock(label = "Memuat agen…", module = TaskifyModule.Settings) }
            agents.isEmpty() -> item(key = "empty") {
                SettingsSection("Belum ada agen") {
                    Text("Agen AI bisa membaca dan mengisi Taskify sesuai izin yang kamu berikan. Contohnya: “Apa tugasku hari ini?” atau “Buat tugas kirim laporan besok jam 9”.")
                    Spacer(Modifier.height(12.dp))
                    Button(actions.connect, enabled = ui.error == null) { Text("Hubungkan agen") }
                }
            }
            else -> {
                item(key = "agents") {
                    SettingsSection("Tersambung") {
                        Muted("Yang dibaca agen ikut terkirim ke penyedia AI-nya.")
                        Spacer(Modifier.height(8.dp))
                        agents.forEach { AgentRow(it, now) { actions.open(it) } }
                        Spacer(Modifier.height(8.dp))
                        Button(actions.connect, enabled = ui.error == null) { Text("Hubungkan agen") }
                    }
                }
                item(key = "activity") {
                    SettingsSection("Aktivitas terbaru") {
                        ActivityList(ui.activity, now, ui.busy, showAgent = true, onUndo = actions.undo, onMore = actions.more, onRetry = actions.retryActivity, onOpen = actions.openItem)
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentRow(agent: Agent, now: Long, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Atur ${agent.name}", onClick = onOpen).heightIn(min = 56.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(agent.name, style = MaterialTheme.typography.titleMedium)
            StateLabel(AgentText.state(agent.expiresAt, now), AgentText.expiry(agent.expiresAt, now))
            Muted(AgentText.scopes(agent.scopes))
            Muted(AgentText.usage(agent, now))
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Ikon + teks, bukan hanya warna. */
@Composable
private fun StateLabel(state: AgentState, expiry: String) {
    val (icon, color) = when (state) {
        AgentState.Active -> Icons.Outlined.CheckCircle to MaterialTheme.colorScheme.primary
        AgentState.Expiring -> Icons.Outlined.Schedule to MaterialTheme.colorScheme.tertiary
        AgentState.Expired -> Icons.Outlined.ErrorOutline to MaterialTheme.colorScheme.error
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(16.dp), tint = color)
        Spacer(Modifier.width(6.dp))
        Text(
            when (state) { AgentState.Active -> "Aktif · $expiry"; AgentState.Expiring -> expiry; AgentState.Expired -> "Berakhir, tidak bisa masuk" },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
internal fun Muted(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Jenis item yang punya layar untuk dibuka. */
private val OPENABLE = setOf("task", "note", "snippet", "project", "version", "file", "transaction", "journal", "habit")

@Composable
internal fun ActivityList(
    activity: ActivityUi, now: Long, busy: AgentsUi.Work?, showAgent: Boolean,
    onUndo: (AgentCall) -> Unit, onMore: () -> Unit, onRetry: () -> Unit, onOpen: (AgentCall) -> Unit,
) {
    val calls = activity.calls
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when {
            calls == null -> if (activity.error == null) Muted("Memuat aktivitas…")
            calls.isEmpty() -> Muted("Belum ada perubahan yang dibuat agen.")
            else -> calls.forEach { call ->
                val what = AgentText.action(call.tool)
                val title = call.title ?: "(sudah dihapus)"
                val open = call.title != null && !call.undone && call.entityType in OPENABLE
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(
                        Modifier.weight(1f).then(if (open) Modifier.clickable(role = Role.Button, onClickLabel = "Buka $title") { onOpen(call) } else Modifier)
                            .heightIn(min = 48.dp).padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            buildAnnotatedString {
                                if (showAgent) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("${call.agentName} ") }
                                append("$what ")
                                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(title) }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Muted(AgentText.ago(call.createdAt, now) + if (call.undone) " · Diurungkan" else "")
                    }
                    if (call.canUndo && !call.undone) TextButton(
                        onClick = { onUndo(call) }, enabled = busy == null,
                        modifier = Modifier.semantics { contentDescription = "Urungkan: $what $title" },
                    ) { Text(if (busy?.target == call.id) "Sebentar…" else "Urungkan") }
                }
            }
        }
        activity.error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            TextButton(if (calls == null) onRetry else onMore) { Text("Coba lagi") }
        }
        if (activity.next != null && activity.error == null) TextButton(onMore, enabled = !activity.loading) { Text(if (activity.loading) "Memuat…" else "Muat lebih banyak") }
        if (!calls.isNullOrEmpty()) Muted("Perubahan bisa diurungkan selama 7 hari.")
    }
}
