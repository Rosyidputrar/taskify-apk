package com.rosyidputrar.taskify.ui.settings.agents

import androidx.lifecycle.ViewModel
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.designsystem.component.launchSafe
import com.rosyidputrar.taskify.core.domain.agents.Agent
import com.rosyidputrar.taskify.core.domain.agents.AgentCall
import com.rosyidputrar.taskify.core.files.AgentsException
import com.rosyidputrar.taskify.core.files.AgentsGateway
import com.rosyidputrar.taskify.core.files.NewToken
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** @param calls null = belum dimuat. */
data class ActivityUi(val calls: List<AgentCall>? = null, val next: String? = null, val loading: Boolean = false, val error: String? = null)

enum class Connection { Waiting, Connected, Stopped }

sealed interface AgentSheet {
    data object Create : AgentSheet
    data class Detail(val agent: Agent, val activity: ActivityUi = ActivityUi()) : AgentSheet
    /** Token hanya hidup di memori: tidak disimpan ke mana pun, dan hilang saat ditutup. */
    data class Token(val agent: Agent, val token: String, val copied: Boolean = false, val connection: Connection = Connection.Waiting) : AgentSheet {
        override fun toString() = "Token(${agent.id})"
    }
}

data class AgentsUi(
    val agents: List<Agent>? = null,
    val error: String? = null,
    val needsMfa: Boolean = false,
    val loading: Boolean = false,
    val activity: ActivityUi = ActivityUi(),
    val sheet: AgentSheet? = null,
    /** Pekerjaan yang sedang berjalan; hanya satu dalam satu waktu. */
    val busy: Work? = null,
    val sheetError: String? = null,
) {
    enum class Kind { Create, Save, Extend, Rotate, Revoke, Undo }
    /** @param target id panggilan yang diurungkan. */
    data class Work(val kind: Kind, val target: String? = null)
}

class AgentsViewModel(private val gateway: AgentsGateway, private val messenger: Messenger) : ViewModel() {
    private val _ui = MutableStateFlow(AgentsUi())
    val ui: StateFlow<AgentsUi> = _ui.asStateFlow()
    private var polling: Job? = null
    private var pollsLeft = 0

    /** Dipanggil setiap layar tampil lagi: "terakhir dipakai" berubah di luar aplikasi ini. */
    fun refresh() {
        if (_ui.value.loading) return
        _ui.update { it.copy(loading = true) }
        launchSafe {
            try {
                val agents = gateway.list()
                _ui.update { it.copy(agents = agents, error = null, needsMfa = false) }
                if (agents.isNotEmpty()) loadActivity(reset = true)
            } catch (e: AgentsException) {
                _ui.update { it.copy(error = e.message, needsMfa = e.code == "mfa_required") }
            } finally {
                _ui.update { it.copy(loading = false) }
            }
        }
    }

    fun moreActivity() { launchSafe { loadActivity(reset = false) } }
    fun retryActivity() { launchSafe { loadActivity(reset = true) } }
    /** Halaman berikutnya, atau ulangi yang pertama bila tadi gagal. */
    fun moreDetailActivity() { launchSafe { loadDetailActivity(reset = (_ui.value.sheet as? AgentSheet.Detail)?.activity?.calls == null) } }

    private suspend fun loadActivity(reset: Boolean) =
        page(null, reset, { it.activity }) { ui, a -> ui.copy(activity = a) }

    private suspend fun loadDetailActivity(reset: Boolean) {
        val id = (_ui.value.sheet as? AgentSheet.Detail)?.agent?.id ?: return
        // Lembarnya bisa sudah ditutup atau berganti agen saat jawabannya tiba.
        page(id, reset, { ui -> (ui.sheet as? AgentSheet.Detail)?.takeIf { it.agent.id == id }?.activity }) { ui, a ->
            (ui.sheet as? AgentSheet.Detail)?.takeIf { it.agent.id == id }?.let { ui.copy(sheet = it.copy(activity = a)) } ?: ui
        }
    }

    private suspend fun page(agentId: String?, reset: Boolean, get: (AgentsUi) -> ActivityUi?, set: (AgentsUi, ActivityUi) -> AgentsUi) {
        fun change(f: (ActivityUi) -> ActivityUi) = _ui.update { ui -> get(ui)?.let { set(ui, f(it)) } ?: ui }
        val now = get(_ui.value) ?: return
        val before = if (reset) null else now.next ?: return
        if (now.loading) return
        change { it.copy(loading = true, error = null) }
        try {
            val result = gateway.activity(agentId, before)
            change { a ->
                val old = if (reset) emptyList() else a.calls.orEmpty()
                a.copy(calls = (old + result.calls).distinctBy { it.id }, next = result.next)
            }
        } catch (e: AgentsException) {
            change { it.copy(error = e.message) }
        } finally {
            change { it.copy(loading = false) }
        }
    }

    fun openCreate() = _ui.update { it.copy(sheet = AgentSheet.Create, sheetError = null) }
    fun open(agent: Agent) {
        _ui.update { it.copy(sheet = AgentSheet.Detail(agent), sheetError = null) }
        launchSafe { loadDetailActivity(reset = true) }
    }

    /** Boleh kapan saja: token yang selesai dibuat setelah lembarnya ditutup tetap ditampilkan [reveal]. */
    fun closeSheet() {
        val changed = _ui.value.sheet is AgentSheet.Token || _ui.value.sheet is AgentSheet.Detail
        stopWatching()
        _ui.update { it.copy(sheet = null, sheetError = null) }
        if (changed) refresh()
    }

    fun create(name: String, scopes: Set<String>, days: Int?) = work(AgentsUi.Kind.Create) { reveal(gateway.create(name.trim(), scopes, days)) }
    fun save(id: String, name: String, scopes: Set<String>) = work(AgentsUi.Kind.Save) { replace(gateway.update(id, name.trim(), scopes)); messenger.show("Izin disimpan") }
    fun extend(id: String, days: Int?) = work(AgentsUi.Kind.Extend) { replace(gateway.extend(id, days)); messenger.show("Masa berlaku diperbarui") }
    fun rotate(id: String) = work(AgentsUi.Kind.Rotate) { reveal(gateway.rotate(id)) }
    fun revoke(id: String) = work(AgentsUi.Kind.Revoke) {
        gateway.revoke(id)
        _ui.update { ui -> ui.copy(agents = ui.agents?.filter { it.id != id }, sheet = null) }
        messenger.show("Akses dicabut")
    }

    fun undo(call: AgentCall) = work(AgentsUi.Kind.Undo, call.id) {
        gateway.undo(call.id)
        fun ActivityUi.mark() = copy(calls = calls?.map { if (it.id == call.id) it.copy(undone = true, canUndo = false) else it })
        _ui.update { ui -> ui.copy(activity = ui.activity.mark(), sheet = (ui.sheet as? AgentSheet.Detail)?.let { it.copy(activity = it.activity.mark()) } ?: ui.sheet) }
        messenger.show("Diurungkan")
    }

    private fun work(kind: AgentsUi.Kind, target: String? = null, block: suspend () -> Unit) {
        if (_ui.value.busy != null) return
        _ui.update { it.copy(busy = AgentsUi.Work(kind, target), sheetError = null) }
        launchSafe {
            try {
                block()
            } catch (e: AgentsException) {
                // Pesan biasa tertutup lembar yang sedang terbuka.
                if (_ui.value.sheet != null) _ui.update { it.copy(sheetError = e.message) } else messenger.show(e.message.orEmpty())
            } finally {
                _ui.update { it.copy(busy = null) }
            }
        }
    }

    private fun replace(agent: Agent) = _ui.update { ui ->
        ui.copy(
            agents = ui.agents?.map { if (it.id == agent.id) agent else it },
            sheet = (ui.sheet as? AgentSheet.Detail)?.takeIf { it.agent.id == agent.id }?.copy(agent = agent) ?: ui.sheet,
        )
    }

    private fun reveal(made: NewToken) {
        pollsLeft = MAX_POLLS
        _ui.update { ui ->
            ui.copy(agents = listOf(made.agent) + ui.agents.orEmpty().filter { it.id != made.agent.id }, sheet = AgentSheet.Token(made.agent, made.token))
        }
    }

    fun tokenCopied() = token { it.copy(copied = true) }

    /** Pantau sampai agen pertama kali masuk, hanya selama layarnya terlihat. */
    fun watchConnection() {
        if (polling?.isActive == true) return
        polling = launchSafe {
            while (true) {
                val sheet = (_ui.value.sheet as? AgentSheet.Token)?.takeIf { it.connection == Connection.Waiting } ?: break
                if (pollsLeft-- <= 0) { token { it.copy(connection = Connection.Stopped) }; break }
                try {
                    if (gateway.list().firstOrNull { it.id == sheet.agent.id }?.lastUsedAt != null) token { it.copy(connection = Connection.Connected) }
                } catch (_: AgentsException) {
                    // Gangguan sesaat: dicoba lagi pada putaran berikutnya.
                }
                delay(POLL_MS)
            }
        }
    }

    fun stopWatching() { polling?.cancel(); polling = null }

    private fun token(f: (AgentSheet.Token) -> AgentSheet.Token) = _ui.update { ui -> (ui.sheet as? AgentSheet.Token)?.let { ui.copy(sheet = f(it)) } ?: ui }

    companion object {
        internal const val POLL_MS = 5_000L
        internal const val MAX_POLLS = 120
    }
}
