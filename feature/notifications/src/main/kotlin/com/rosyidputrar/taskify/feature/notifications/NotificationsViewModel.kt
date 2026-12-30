package com.rosyidputrar.taskify.feature.notifications

import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.designsystem.component.launchSafe
import com.rosyidputrar.taskify.core.device.AccessProbe
import com.rosyidputrar.taskify.core.device.DeviceModulePrefs
import com.rosyidputrar.taskify.core.device.DraftApprovalService
import com.rosyidputrar.taskify.core.device.DraftEditInput
import com.rosyidputrar.taskify.core.device.NotifSettings
import com.rosyidputrar.taskify.core.domain.capture.CATEGORY_KEYWORDS
import com.rosyidputrar.taskify.core.domain.capture.matchCategory
import com.rosyidputrar.taskify.core.domain.device.NotifCategory
import com.rosyidputrar.taskify.core.domain.device.NotifStorageLevel
import com.rosyidputrar.taskify.core.domain.device.TaskHint
import com.rosyidputrar.taskify.core.domain.device.formatClockTime
import com.rosyidputrar.taskify.core.domain.finance.Category
import com.rosyidputrar.taskify.core.domain.finance.Debt
import com.rosyidputrar.taskify.core.domain.finance.DebtDirection
import com.rosyidputrar.taskify.core.domain.finance.DraftApproval
import com.rosyidputrar.taskify.core.domain.finance.DraftIntelligence
import com.rosyidputrar.taskify.core.domain.finance.TxKind
import com.rosyidputrar.taskify.core.domain.finance.Wallet
import com.rosyidputrar.taskify.core.domain.tasks.parseQuickAdd
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.domain.time.followToday
import com.rosyidputrar.taskify.core.domain.time.todayFlow
import com.rosyidputrar.taskify.core.store.device.AppCount
import com.rosyidputrar.taskify.core.store.device.DraftState
import com.rosyidputrar.taskify.core.store.device.NotifAction
import com.rosyidputrar.taskify.core.store.device.NotifEntry
import com.rosyidputrar.taskify.core.store.device.NotificationLogRepository
import com.rosyidputrar.taskify.core.store.device.Parcel
import com.rosyidputrar.taskify.core.store.finance.FinanceRepository
import com.rosyidputrar.taskify.core.store.notes.NoteRepository
import com.rosyidputrar.taskify.core.store.tasks.NewTask
import com.rosyidputrar.taskify.core.store.tasks.TaskRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant

enum class NotifView(val label: String) { Timeline("Lini waktu"), PerApp("Per aplikasi") }

/** Saring daftar: kategori, atau "Perlu ditindak" (chip Tugas?/transaksi/paket yang belum ditangani). */
enum class NotifFilter(val label: String, val category: NotifCategory? = null) {
    All("Semua"),
    Actionable("Perlu ditindak"),
    Chat("Chat", NotifCategory.Chat),
    Money("Bank & dompet", NotifCategory.Money),
    Shopping("Belanja & kurir", NotifCategory.Shopping),
    Email("Email", NotifCategory.Email),
    Other("Lainnya", NotifCategory.Other),
    ;

    fun matches(e: NotifEntry): Boolean = when (this) {
        All -> true
        Actionable -> e.handled == null && (e.isTaskLike || e.draft == DraftState.Pending)
        else -> e.category == category
    }
}

val NotifEntry.isTaskLike: Boolean get() = TaskHint.looksLikeTask(category, text)

data class NotifAccess(
    val granted: Boolean = false,
    val connected: Boolean = true,
    val disconnectedAt: Long = 0,
    val restrictedHint: Boolean = false,
    val oem: String? = null,
)

/** Hasil suntingan satu draf transaksi sebelum disimpan. */
data class DraftEdit(val amount: Long, val kind: TxKind, val title: String, val walletId: String, val categoryId: String?)

data class NotificationsUiState(
    val today: String = Dates.today(),
    val day: String = today,
    val access: NotifAccess = NotifAccess(),
    val settings: NotifSettings = NotifSettings(),
    val entries: List<NotifEntry> = emptyList(),
    val total: Int = 0,
    val previousTotal: Int? = null,
    val appCounts: List<AppCount> = emptyList(),
    val filter: NotifFilter = NotifFilter.All,
    val app: String? = null,
    val view: NotifView = NotifView.Timeline,
    val query: String = "",
    val drafts: List<NotifEntry> = emptyList(),
    val wallets: List<Wallet> = emptyList(),
    val categories: List<Category> = emptyList(),
    val openDebts: List<Debt> = emptyList(),
    val parcels: List<Parcel> = emptyList(),
    /** Aplikasi yang pernah mengirim notifikasi dalam masa simpan (untuk daftar pengecualian). */
    val knownApps: List<AppCount> = emptyList(),
    val loaded: Boolean = false,
) {
    /** Pita hari: sebanyak masa simpan, berakhir hari ini. */
    val days: List<String> get() = (settings.retentionDays - 1 downTo 0).map { Dates.addDays(today, -it.toLong()) }

    val visible: List<NotifEntry>
        get() {
            val q = query.trim().lowercase()
            return entries.filter { e ->
                filter.matches(e) && (app == null || e.pkg == app) &&
                    (q.isEmpty() || listOfNotNull(e.title, e.text, e.appLabel, e.conversation).any { it.lowercase().contains(q) })
            }
        }

    /** Jumlah per jam (semua notifikasi hari itu, tanpa saringan). */
    val hourly: IntArray
        get() {
            val out = IntArray(24)
            entries.forEach { out[hourOf(it.postedAt)]++ }
            return out
        }

    val appLabel: String? get() = app?.let { pkg -> appCounts.firstOrNull { it.pkg == pkg }?.label ?: entries.firstOrNull { it.pkg == pkg }?.appLabel }

    /** Dompet yang boleh menerima transaksi notifikasi: bank/e-wallet aktif, bukan Tunai. */
    val eligibleWallets: List<Wallet> get() = DraftApproval.eligibleWallets(wallets)

    /** Draf yang dompet bank/e-wallet-nya sudah diingat → bisa "Simpan semua". */
    val readyDrafts: List<NotifEntry> get() = drafts.filter { d -> walletFor(d) != null }

    fun walletFor(d: NotifEntry): String? =
        DraftApproval.rememberedWallet(DraftApprovalService.inputOf(d), wallets, settings.wallets)?.id

    /**
     * Pilihan awal dompet di kartu draf (BUKAN untuk "Simpan semua" — itu hanya memakai dompet yang
     * sudah diingat, [walletFor]): dompet yang diingat → nama cocok unik → satu-satunya dompet
     * bank/e-wallet aktif. Tunai tidak pernah disarankan untuk transaksi notifikasi.
     */
    fun suggestWallet(d: NotifEntry): String? =
        DraftApproval.suggestedWallet(DraftApprovalService.inputOf(d), wallets, settings.wallets)?.id

    /** Kategori yang pernah dipelajari lokal untuk merchant/pengirim ini (bila masih ada & cocok jenisnya). */
    fun learnedCategoryFor(d: NotifEntry, kind: TxKind = d.money?.kind ?: TxKind.Expense): String? =
        DraftApproval.learnedCategory(DraftApprovalService.inputOf(d), categories, settings.merchantCategories, kind)?.id

    /** Tebakan kategori: utamakan memori kebiasaan pengguna, baru fallback ke kata kunci. */
    fun guessCategory(d: NotifEntry): String? {
        val money = d.money ?: return null
        learnedCategoryFor(d, money.kind)?.let { return it }
        val title = money.counterparty ?: d.title.orEmpty()
        val hint = CATEGORY_KEYWORDS.firstOrNull { it.first.containsMatchIn(title) }?.second
        return matchCategory(categories, { it.kind.value }, { it.name }, money.kind.value, hint, title)?.id
    }

    /** Cocokkan draf notifikasi dengan catatan hutang/piutang terbuka (1 ketukan tandai lunas). */
    fun matchedDebt(d: NotifEntry, kind: TxKind = d.money?.kind ?: TxKind.Expense, amount: Long = d.money?.amount ?: 0L): Debt? =
        DraftIntelligence.matchOpenDebt(openDebts, kind, amount, d.money?.counterparty, d.title, d.text)
}

fun hourOf(millis: Long): Int = Instant.ofEpochMilli(millis).atOffset(Dates.WIB).hour

interface NotificationsActions {
    fun refreshAccess() {}
    fun reconnect() {}
    fun selectDay(day: String) {}
    fun setFilter(filter: NotifFilter) {}
    fun setApp(pkg: String?) {}
    fun setView(view: NotifView) {}
    fun setQuery(query: String) {}
    fun hide(entry: NotifEntry) {}
    fun makeTask(entry: NotifEntry) {}
    fun makeNote(entry: NotifEntry) {}
    fun saveDraft(entry: NotifEntry, edit: DraftEdit) {}
    fun settleDraftDebt(entry: NotifEntry, debt: Debt, walletId: String) {}
    fun dismissDraft(entry: NotifEntry) {}
    fun saveAllDrafts() {}
    fun setLevel(level: NotifStorageLevel) {}
    fun setRetention(days: Int) {}
    fun setExcluded(pkg: String, excluded: Boolean) {}
    fun setIgnoreOngoing(on: Boolean) {}
    fun setDraftAlerts(on: Boolean) {}
    fun setDraftQuickActions(on: Boolean) {}
    fun forgetWallet(pkg: String) {}
    fun resetLearnedCategories() {}
    fun clearAll() {}

    companion object {
        val None = object : NotificationsActions {}
    }
}

private data class Selection(val day: String, val filter: NotifFilter, val app: String?, val view: NotifView, val query: String)

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationsViewModel(
    private val repo: NotificationLogRepository,
    private val prefs: DeviceModulePrefs,
    private val probe: AccessProbe,
    private val tasks: TaskRepository,
    private val notes: NoteRepository,
    private val finance: FinanceRepository,
    private val messenger: Messenger,
    private val approval: DraftApprovalService,
    initialApp: String? = null,
    /** Minta sistem menyambungkan ulang pencatat (DeviceAccess.reconnectListener). */
    private val rebind: () -> Unit = {},
) : ViewModel(), NotificationsActions {
    private val today = MutableStateFlow(Dates.today())
    private val selection = MutableStateFlow(Selection(today.value, NotifFilter.All, initialApp, NotifView.Timeline, ""))
    private val access = MutableStateFlow(readAccess(prefs.listenerConnected.value))

    private val dayData = selection.flatMapLatest { s ->
        combine(
            repo.watchDay(s.day),
            repo.watchDailyTotals(Dates.addDays(s.day, -1), s.day),
            repo.watchAppCounts(s.day, s.day),
        ) { entries, totals, apps -> Triple(entries, totals, apps) }
    }

    private val financeMeta = combine(
        finance.watchWallets(includeArchived = false),
        finance.watchCategories(),
        finance.watchDebts(),
    ) { wallets, categories, debts -> Triple(wallets, categories, debts.filterNot { it.settled }) }

    private val side = combine(
        repo.watchDrafts(),
        financeMeta,
        repo.watchParcels(System.currentTimeMillis() - PARCEL_WINDOW_MS),
        today.flatMapLatest { repo.watchAppCounts(Dates.addDays(it, -30), it) },
    ) { drafts, (wallets, categories, openDebts), parcels, known -> Side(drafts, wallets, categories, openDebts, parcels, known) }

    private data class Side(
        val drafts: List<NotifEntry>,
        val wallets: List<Wallet>,
        val categories: List<Category>,
        val openDebts: List<Debt>,
        val parcels: List<Parcel>,
        val known: List<AppCount>,
    )

    val state: StateFlow<NotificationsUiState> = combine(
        selection,
        combine(access, prefs.listenerConnected) { a, c -> a.copy(connected = c, disconnectedAt = prefs.listenerDisconnectedAt) },
        prefs.notif,
        dayData,
        combine(side, today, ::Pair),
    ) { s, acc, settings, (entries, totals, apps), (side, today) ->
        NotificationsUiState(
            today = today,
            day = s.day,
            access = acc,
            settings = settings,
            entries = entries,
            total = totals[s.day] ?: 0,
            previousTotal = totals[Dates.addDays(s.day, -1)],
            appCounts = apps,
            filter = s.filter,
            app = s.app,
            view = s.view,
            query = s.query,
            drafts = side.drafts,
            wallets = side.wallets,
            categories = side.categories,
            openDebts = side.openDebts,
            parcels = side.parcels,
            knownApps = side.known,
            loaded = true,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotificationsUiState(today = today.value, app = initialApp))

    private fun readAccess(connected: Boolean) = NotifAccess(
        granted = probe.notifications(),
        connected = connected,
        disconnectedAt = prefs.listenerDisconnectedAt,
        restrictedHint = probe.restrictedSettingsHint(),
        oem = probe.oem(),
    )

    private fun select(block: (Selection) -> Selection) {
        selection.value = block(selection.value)
    }

    init {
        viewModelScope.launch { todayFlow().collect(::onDay) }
    }

    /** Layar yang dibiarkan terbuka melewati tengah malam ikut pindah ke hari baru. */
    private fun onDay(now: String) {
        val was = today.value
        if (now == was) return
        select { it.copy(day = followToday(it.day, was, now)) }
        today.value = now
    }

    override fun refreshAccess() {
        onDay(Dates.today())
        access.value = readAccess(prefs.listenerConnected.value)
    }

    override fun reconnect() {
        rebind()
        messenger.show("Menyambungkan ulang pencatat notifikasi…")
        refreshAccess()
    }

    override fun selectDay(day: String) = select { it.copy(day = day) }
    override fun setFilter(filter: NotifFilter) = select { it.copy(filter = filter) }
    override fun setApp(pkg: String?) = select { it.copy(app = pkg) }
    override fun setView(view: NotifView) = select { it.copy(view = view) }
    override fun setQuery(query: String) = select { it.copy(query = query) }

    override fun hide(entry: NotifEntry) {
        launchSafe {
            repo.setHidden(entry.id, true)
            messenger.undoable("Notifikasi disembunyikan") { repo.setHidden(entry.id, false) }
        }
    }

    override fun makeTask(entry: NotifEntry) {
        launchSafe {
            val title = TaskHint.taskTitle(entry.category, entry.conversation ?: entry.title, entry.text)
            val parsed = entry.text?.let { parseQuickAdd(it, Dates.today()) }
            val id = tasks.create(
                NewTask(
                    title = title,
                    dueDate = parsed?.dueDate,
                    dueTime = parsed?.dueTime,
                    // Tag & prioritas sengaja tidak diambil: "#promo" atau "!" dari aplikasi lain bukan pilihan pengguna.
                    remindAt = parsed?.defaultRemindAt(),
                    notes = origin(entry),
                ),
            )
            repo.markHandled(entry.id, NotifAction.Task)
            messenger.undoable("Tugas dibuat" + (parsed?.dueDate?.let { " · " + Dates.relativeDayLabel(it, Dates.today()) } ?: "")) {
                tasks.get(id)?.let { tasks.remove(it) }
                repo.markHandled(entry.id, null)
            }
        }
    }

    override fun makeNote(entry: NotifEntry) {
        launchSafe {
            val id = notes.create(
                date = Dates.today(),
                title = listOfNotNull(entry.conversation, entry.title).firstOrNull() ?: entry.appLabel,
                content = listOfNotNull(entry.text, origin(entry)).joinToString("\n\n"),
            )
            repo.markHandled(entry.id, NotifAction.Note)
            messenger.undoable("Catatan dibuat") {
                notes.remove(id)
                repo.markHandled(entry.id, null)
            }
        }
    }

    override fun saveDraft(entry: NotifEntry, edit: DraftEdit) {
        launchSafe {
            val txId = approval.saveEdited(entry, DraftEditInput(edit.amount, edit.kind, edit.title, edit.walletId, edit.categoryId))
            if (txId == null) {
                messenger.show("Draf sudah ditangani")
                return@launchSafe
            }
            messenger.undoable("Transaksi dicatat") {
                if (!approval.undoSave(entry.id, txId, notify = false)) {
                    messenger.show("Transaksi sudah berubah, tidak bisa diurungkan dari sini")
                }
            }
        }
    }

    override fun settleDraftDebt(entry: NotifEntry, debt: Debt, walletId: String) {
        launchSafe {
            if (!approval.settleEdited(entry, debt, walletId)) {
                messenger.show("Draf atau hutang sudah ditangani")
                return@launchSafe
            }
            val label = if (debt.direction == DebtDirection.Lent) "Piutang" else "Hutang"
            messenger.undoable("$label ${debt.counterparty} ditandai lunas") {
                if (!approval.undoSettle(entry.id, debt.id, notify = false)) {
                    messenger.show("Pelunasan sudah berubah, tidak bisa diurungkan dari sini")
                }
            }
        }
    }

    override fun dismissDraft(entry: NotifEntry) {
        launchSafe {
            if (!approval.dismiss(entry.id, notifyResult = false)) {
                messenger.show("Draf sudah ditangani")
                return@launchSafe
            }
            messenger.undoable("Draf diabaikan") { approval.undoDismiss(entry.id, notify = false) }
        }
    }

    override fun saveAllDrafts() {
        val s = state.value
        val ready = s.readyDrafts
        if (ready.isEmpty()) return
        launchSafe {
            var saved = 0
            ready.forEach { d ->
                val m = d.money ?: return@forEach
                val walletId = s.walletFor(d) ?: return@forEach
                if (approval.saveEdited(d, DraftEditInput(m.amount, m.kind, defaultTitle(d), walletId, s.guessCategory(d))) != null) saved++
            }
            messenger.show(if (saved == 1) "1 transaksi dicatat" else "$saved transaksi dicatat")
        }
    }

    override fun setLevel(level: NotifStorageLevel) = prefs.updateNotif { it.copy(level = level) }
    override fun setRetention(days: Int) {
        prefs.updateNotif { it.copy(retentionDays = days) }
        val today = Dates.today()
        launchSafe { repo.prune(Dates.addDays(today, -(days - 1).toLong()), Dates.addDays(today, -NotificationLogRepository.COUNT_KEEP_DAYS.toLong())) }
        if (selection.value.day < Dates.addDays(today, -(days - 1).toLong())) select { it.copy(day = today) }
    }

    override fun setExcluded(pkg: String, excluded: Boolean) {
        prefs.updateNotif { it.copy(excluded = if (excluded) it.excluded + pkg else it.excluded - pkg) }
        if (excluded) launchSafe {
            approval.cancelAlertsForApp(pkg)
            repo.forgetApp(pkg)
        }
    }

    override fun setIgnoreOngoing(on: Boolean) = prefs.updateNotif { it.copy(ignoreOngoing = on) }
    override fun setDraftAlerts(on: Boolean) {
        prefs.updateNotif { it.copy(draftAlerts = on) }
        launchSafe { approval.refreshAlerts() }
    }

    override fun setDraftQuickActions(on: Boolean) {
        prefs.updateNotif { it.copy(draftQuickActions = on) }
        launchSafe { approval.refreshAlerts() }
    }
    override fun forgetWallet(pkg: String) = prefs.updateNotif { it.copy(wallets = it.wallets - pkg) }
    override fun resetLearnedCategories() {
        prefs.updateNotif { it.copy(merchantCategories = emptyMap()) }
        messenger.show("Memori kategori otomatis direset")
    }

    override fun clearAll() {
        launchSafe {
            approval.cancelAllDraftAlerts()
            repo.clearAll()
            messenger.show("Riwayat notifikasi dihapus")
        }
    }

    private fun origin(e: NotifEntry) = "Dari notifikasi ${e.appLabel} · ${formatClockTime(e.postedAt)}"

    companion object {
        const val PARCEL_WINDOW_MS = 7 * 86_400_000L

        fun defaultTitle(d: NotifEntry): String = DraftApproval.defaultTitle(DraftApprovalService.inputOf(d))
    }
}
