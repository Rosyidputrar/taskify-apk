package com.rosyidputrar.taskify.widget

import androidx.core.content.edit
import com.rosyidputrar.taskify.core.auth.LockManager
import com.rosyidputrar.taskify.core.data.DevicePrefs
import com.rosyidputrar.taskify.core.domain.finance.BudgetStatus
import com.rosyidputrar.taskify.core.domain.finance.Recurring
import com.rosyidputrar.taskify.core.domain.finance.TxKind
import com.rosyidputrar.taskify.core.domain.focus.FocusPhase
import com.rosyidputrar.taskify.core.domain.focus.FocusRun
import com.rosyidputrar.taskify.core.domain.habits.DayStatus
import com.rosyidputrar.taskify.core.domain.habits.HabitMath
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.habits.HabitProgress
import com.rosyidputrar.taskify.core.domain.notes.Note
import com.rosyidputrar.taskify.core.domain.tasks.Task
import com.rosyidputrar.taskify.core.domain.text.Markdown
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.domain.time.todayFlow
import com.rosyidputrar.taskify.core.store.finance.FinanceRepository
import com.rosyidputrar.taskify.core.store.habits.HabitRepository
import com.rosyidputrar.taskify.core.store.home.HomeRepository
import com.rosyidputrar.taskify.core.store.journal.JournalRepository
import com.rosyidputrar.taskify.core.store.notes.NoteRepository
import com.rosyidputrar.taskify.core.store.tasks.TaskRepository
import com.rosyidputrar.taskify.focus.FocusController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/** Tugas yang sudah jatuh tempo. Selama [locked] judulnya tidak pernah ikut ke widget. */
data class TodayData(
    val today: String,
    val locked: Boolean,
    val count: Int,
    val tasks: List<Task> = emptyList(),
    /** Hari dalam minggu ini yang masih punya tugas. */
    val busyDays: Set<String> = emptySet(),
    val bill: BillDue? = null,
)
data class BillDue(val title: String, val amount: Long, val day: String)

enum class HabitCell { Met, Missed, Today, Empty }
data class HabitRow(val id: String, val name: String, val week: List<HabitCell>, val streak: Int, val weekly: Boolean, val manual: Boolean, val doneToday: Boolean, val day: String)
/** Selama [locked] nama kebiasaan tidak ikut; hanya jumlahnya. */
data class HabitsData(val locked: Boolean, val rows: List<HabitRow>, val met: Int, val total: Int)

/** @param budget null = belum ada anggaran bulan ini. @param hidden nominal tidak ditampilkan. */
data class FinanceData(val hidden: Boolean, val locked: Boolean, val spent: Long, val budget: Long?) {
    val left: Long? get() = budget?.minus(spent)
    val percent: Int? get() = budget?.takeIf { it > 0 }?.let { (spent * 100 / it).toInt() }
}
data class JournalData(val streak: Int, val writtenToday: Boolean)

sealed interface NoteData {
    data object Locked : NoteData
    /** Belum ada catatan, atau yang dipilih sudah dihapus/dikunci. */
    data object Missing : NoteData
    data class Shown(val id: String, val title: String, val text: String) : NoteData
}

/** @param run null = belum ada sesi. */
data class FocusData(val run: FocusRun?, val now: Long, val focusMinutes: Int)

/** Pengaturan widget di perangkat ini. */
class WidgetPrefs(devicePrefs: DevicePrefs) {
    private val prefs = devicePrefs.prefs
    /** Berubah setiap ada pengaturan baru, supaya widget yang sedang tampil ikut. */
    val changes = MutableStateFlow(0)

    var hideAmount: Boolean
        get() = prefs.getBoolean(KEY_HIDE, false)
        set(value) { prefs.edit { putBoolean(KEY_HIDE, value) }; changes.value++ }

    fun picked(widgetId: Int): String? = prefs.getString(KEY_PICK + widgetId, null)
    fun pick(widgetId: Int, itemId: String?) { prefs.edit { if (itemId == null) remove(KEY_PICK + widgetId) else putString(KEY_PICK + widgetId, itemId) }; changes.value++ }

    /** Keluar akun: pilihan catatan & kebiasaan milik akun lama tidak berlaku lagi. */
    fun clear() {
        prefs.edit { prefs.all.keys.filter { it.startsWith(KEY_PICK) || it == KEY_HIDE }.forEach { remove(it) } }
        changes.value++
    }

    private companion object { const val KEY_HIDE = "widget_hide_amount"; const val KEY_PICK = "widget_pick_" }
}

/** Data tiap widget sebagai aliran, supaya widget yang sedang hidup langsung ikut berubah. */
@OptIn(ExperimentalCoroutinesApi::class)
class WidgetSource(
    private val tasks: TaskRepository, private val finance: FinanceRepository, private val habits: HabitRepository, private val home: HomeRepository,
    private val journal: JournalRepository, private val notes: NoteRepository, private val lock: LockManager, private val focus: FocusController,
    private val prefs: WidgetPrefs, private val dayStartHour: () -> Int,
) {
    private val locked: Flow<Boolean> = lock.state.map { it.config != null }.distinctUntilChanged()

    fun today(): Flow<TodayData> = todayFlow().flatMapLatest { t ->
        val monday = WidgetMath.monday(t)
        combine(locked, tasks.watchFocus(t, WidgetMath.MAX_COUNT), tasks.watchDueDays(monday, Dates.addDays(monday, 6)), finance.watchRecurring()) { l, list, days, bills ->
            WidgetMath.today(t, l, list, days, bills)
        }
    }.distinctUntilChanged()

    /** "Hari ini" tiap jenis kebiasaan. Tidak semuanya berganti tengah malam (tidur, pemakaian HP), jadi dicek tiap jam. */
    private fun habitDays(): Flow<List<String>> = flow {
        while (true) {
            val now = System.currentTimeMillis()
            emit(listOf(HabitMetric.Manual, HabitMetric.Night, HabitMetric.Social).map { HabitMath.today(it, now, dayStartHour()) })
            delay(HOUR_MS - now % HOUR_MS + 250)
        }
    }.distinctUntilChanged()

    fun habits(): Flow<HabitsData> = habitDays().flatMapLatest { t ->
        combine(locked, habits.watchProgress(System.currentTimeMillis(), dayStartHour())) { l, list -> WidgetMath.habits(t.first(), l, list) }
    }.distinctUntilChanged()

    /** Satu kebiasaan pilihan; belum dipilih = yang bisa dicentang sendiri, lalu yang pertama. */
    fun habit(widgetId: Int): Flow<HabitsData> = combine(habits(), prefs.changes) { d, _ ->
        val picked = prefs.picked(widgetId)
        d.copy(rows = listOfNotNull(d.rows.firstOrNull { it.id == picked } ?: d.rows.firstOrNull { it.manual } ?: d.rows.firstOrNull()))
    }.distinctUntilChanged()

    fun finance(): Flow<FinanceData> = todayFlow().flatMapLatest { t ->
        val (from, to) = Dates.monthStart(t) to Dates.monthEnd(t)
        combine(locked, prefs.changes, finance.watchBudgets(from, to), finance.watchPeriodTotals(from, to)) { l, _, budgets, totals ->
            WidgetMath.finance(l, prefs.hideAmount, budgets, totals.expense)
        }
    }.distinctUntilChanged()

    fun journal(): Flow<JournalData> = todayFlow().flatMapLatest { t ->
        combine(home.watchJournalStreak(t), journal.watchOnDate(t)) { streak, entries -> JournalData(streak, entries.isNotEmpty()) }
    }.distinctUntilChanged()

    fun note(widgetId: Int): Flow<NoteData> = combine(locked, prefs.changes) { l, _ -> l to prefs.picked(widgetId) }.flatMapLatest { (l, picked) ->
        when {
            l -> kotlinx.coroutines.flow.flowOf(NoteData.Locked)
            picked != null -> notes.watchNote(picked).map(WidgetMath::note)
            else -> notes.watchNotes().map { all -> WidgetMath.note(all.filter { !it.locked }.let { open -> open.firstOrNull { it.pinned } ?: open.firstOrNull() }) }
        }
    }.distinctUntilChanged()

    /** Pemicu saja: isi tiap widget catatan ditentukan [note]. */
    fun notes(): Flow<Any> = combine(locked, prefs.changes, notes.watchNotes()) { l, c, all -> Triple(l, c, all) }.distinctUntilChanged()

    /** Selama berjalan, waktu diperbarui supaya cincinnya bergerak; detiknya dihitung launcher sendiri. */
    fun focus(): Flow<FocusData> = combine(focus.run, focus.config) { r, c -> r to c }.flatMapLatest { (r, c) ->
        flow {
            while (true) {
                emit(FocusData(r, System.currentTimeMillis(), c.focusMinutes))
                if (r == null || r.isPaused) break
                delay(RING_MS)
            }
        }
    }

    private companion object { const val RING_MS = 60_000L; const val HOUR_MS = 3_600_000L }
}

/** Keputusan isi widget, tanpa Android dan database. */
object WidgetMath {
    /** Batas hitungan: lebih dari ini ditulis "30+". */
    const val MAX_COUNT = 30
    private const val BILL_DAYS = 7L

    fun monday(day: String): String = Dates.addDays(day, -Dates.weekdayOf(day).toLong())
    fun count(n: Int): String = if (n >= MAX_COUNT) "$MAX_COUNT+" else "$n"

    fun today(today: String, locked: Boolean, tasks: List<Task>, busyDays: Set<String>, recurring: List<Recurring>): TodayData {
        if (locked) return TodayData(today, true, tasks.size, busyDays = busyDays)
        val bill = recurring.filter { it.active && !it.autoPost && it.kind == TxKind.Expense && it.nextRunOn != null && it.nextRunOn!! <= Dates.addDays(today, BILL_DAYS) }
            .minByOrNull { it.nextRunOn!! }?.let { BillDue(it.title, it.amount, it.nextRunOn!!) }
        return TodayData(today, false, tasks.size, tasks, busyDays, bill)
    }

    fun habits(today: String, locked: Boolean, list: List<HabitProgress>): HabitsData {
        val met = list.count { it.today.status == DayStatus.Met }
        if (locked) return HabitsData(true, emptyList(), met, list.size)
        val monday = monday(today)
        return HabitsData(false, list.map { p ->
            val byDay = p.days.takeLast(8).associateBy { it.day }
            val current = p.today.day
            HabitRow(
                p.habit.id, p.habit.name,
                (0L..6L).map { i ->
                    val day = Dates.addDays(monday, i)
                    when (byDay[day]?.status) {
                        DayStatus.Met -> HabitCell.Met
                        DayStatus.Missed -> HabitCell.Missed
                        else -> if (day == current) HabitCell.Today else HabitCell.Empty
                    }
                },
                p.streak, weekly = p.habit.schedule.perWeek > 0, manual = p.habit.metric == HabitMetric.Manual, doneToday = p.today.status == DayStatus.Met, day = current,
            )
        }, met, list.size)
    }

    /** Anggaran "semua pengeluaran" bila ada; kalau tidak, jumlah anggaran per kategori. */
    fun finance(locked: Boolean, hide: Boolean, budgets: List<BudgetStatus>, monthExpense: Long): FinanceData {
        val hidden = locked || hide
        val whole = budgets.firstOrNull { it.categoryId == null }
        return when {
            whole != null -> FinanceData(hidden, locked, whole.spent, whole.amount)
            budgets.isNotEmpty() -> FinanceData(hidden, locked, budgets.sumOf { it.spent }, budgets.sumOf { it.amount })
            else -> FinanceData(hidden, locked, monthExpense, null)
        }
    }

    fun note(note: Note?): NoteData {
        if (note == null || note.deletedAt != null || note.locked) return NoteData.Missing
        val text = Markdown.plainLines(note.content)
        val title = note.title?.trim().orEmpty()
        return if (title.isNotEmpty()) NoteData.Shown(note.id, title, text)
        else NoteData.Shown(note.id, text.lineSequence().firstOrNull().orEmpty().ifEmpty { "Catatan" }, text.lineSequence().drop(1).joinToString("\n").trim())
    }

    /** "Besok", "Hari ini", atau "28 Des". */
    fun dayLabel(day: String, today: String): String = when {
        day < today -> "Terlambat"
        day == today -> "Hari ini"
        day == Dates.addDays(today, 1) -> "Besok"
        else -> Dates.format(day, "d MMM")
    }

    fun clock(ms: Long): String { val s = (ms + 999) / 1000; return "%02d:%02d".format(s / 60, s % 60) }
    fun phaseName(phase: FocusPhase): String = if (phase == FocusPhase.Focus) "Fokus" else "Istirahat"
}
