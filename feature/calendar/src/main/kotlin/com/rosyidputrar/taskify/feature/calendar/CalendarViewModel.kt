package com.rosyidputrar.taskify.feature.calendar

import com.rosyidputrar.taskify.core.designsystem.component.launchSafe
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.domain.calendar.CalendarTaskItem
import com.rosyidputrar.taskify.core.domain.calendar.DayActivity
import com.rosyidputrar.taskify.core.domain.calendar.MonthCell
import com.rosyidputrar.taskify.core.domain.calendar.buildMonthGrid
import com.rosyidputrar.taskify.core.domain.calendar.calendarTasks
import com.rosyidputrar.taskify.core.domain.calendar.firstOfMonth
import com.rosyidputrar.taskify.core.domain.calendar.mergeActivity
import com.rosyidputrar.taskify.core.domain.calendar.shiftMonth
import com.rosyidputrar.taskify.core.domain.tasks.Task
import com.rosyidputrar.taskify.core.domain.tasks.parseQuickAdd
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.domain.time.todayFlow
import com.rosyidputrar.taskify.core.store.calendar.CalendarRepository
import com.rosyidputrar.taskify.core.store.calendar.DayAgenda
import com.rosyidputrar.taskify.core.store.tasks.NewTask
import com.rosyidputrar.taskify.core.store.tasks.TagRepository
import com.rosyidputrar.taskify.core.store.tasks.TaskRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Modul yang bisa disaring di legenda kalender. */
enum class CalendarKind(val label: String) { Tasks("Tugas"), Journal("Jurnal"), Notes("Catatan"), Finance("Keuangan"), Vault("Vault") }

data class CalendarUiState(
    val today: String = Dates.today(),
    val month: String = firstOfMonth(Dates.today()),
    val selected: String = Dates.today(),
    val grid: List<MonthCell> = emptyList(),
    val activity: Map<String, DayActivity> = emptyMap(),
    val tasksByDay: Map<String, List<CalendarTaskItem>> = emptyMap(),
    val agenda: DayAgenda = DayAgenda(),
    val visible: Set<CalendarKind> = CalendarKind.entries.toSet(),
    val loaded: Boolean = false,
    /** Query pertama gagal: tampilkan galat + "Coba lagi", bukan kerangka selamanya. */
    val loadError: Boolean = false,
) {
    val selectedActivity: DayActivity get() = activity[selected] ?: DayActivity()
    val selectedTasks: List<CalendarTaskItem> get() = tasksByDay[selected].orEmpty()
}

/** Hasil catat cepat di Kalender: tugas (dengan pengingat bawaan) + tag yang dikenali. */
internal data class CalendarQuickAdd(val task: NewTask, val tags: List<String>)

/**
 * Ringkasan aktivitas yang hanya memuat jenis yang sedang terlihat di legenda. Dulu [DayHeading]
 * memakai aktivitas mentah, sehingga kalender bisa meringkas "3 tugas" padahal chip Tugas dimatikan.
 */
internal fun visibleActivity(a: DayActivity, visible: Set<CalendarKind>): DayActivity = DayActivity(
    tasks = if (CalendarKind.Tasks in visible) a.tasks else 0,
    tasksDone = if (CalendarKind.Tasks in visible) a.tasksDone else 0,
    journal = if (CalendarKind.Journal in visible) a.journal else 0,
    notes = if (CalendarKind.Notes in visible) a.notes else 0,
    mood = if (CalendarKind.Journal in visible) a.mood else null,
    expense = if (CalendarKind.Finance in visible) a.expense else 0,
    income = if (CalendarKind.Finance in visible) a.income else 0,
    transactions = if (CalendarKind.Finance in visible) a.transactions else 0,
    vault = if (CalendarKind.Vault in visible) a.vault else 0,
)

/**
 * Tanggal default = hari yang sedang dipilih di kalender (bukan hari ini), dan pemicu
 * "ingatkan …" harus menghasilkan `remind_at` seperti di Tugas/Home/Capture.
 */
internal fun calendarQuickAdd(text: String, today: String, selected: String): CalendarQuickAdd {
    val parsed = parseQuickAdd(text, today)
    val dueDate = parsed.dueDate ?: selected
    return CalendarQuickAdd(
        task = NewTask(
            title = parsed.title,
            dueDate = dueDate,
            dueTime = parsed.dueTime,
            priority = parsed.priority ?: 0,
            remindAt = parsed.defaultRemindAt(dueDate),
        ),
        tags = parsed.tags,
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModel(
    initialDate: String?,
    private val calendar: CalendarRepository,
    private val tasks: TaskRepository,
    private val tags: TagRepository,
    private val messenger: Messenger,
) : ViewModel() {
    private val today = todayFlow().stateIn(viewModelScope, SharingStarted.Eagerly, Dates.today())
    private val selected = MutableStateFlow(initialDate ?: Dates.today())
    private val visible = MutableStateFlow(CalendarKind.entries.toSet())

    private data class MonthData(
        val month: String,
        val grid: List<MonthCell>,
        val activity: Map<String, DayActivity>,
        val tasksByDay: Map<String, List<CalendarTaskItem>>,
    )

    /** Data satu bulan (rentang grid penuh, termasuk hari bulan tetangga yang tampil). */
    // Tap tanggal di bulan yang sama tidak perlu mengulang tiga query bulanan.
    private val monthKey = selected.map { firstOfMonth(it) }.distinctUntilChanged()
    private val monthData = combine(monthKey, today) { m, t -> m to t }.flatMapLatest { (month, t) ->
        val grid = buildMonthGrid(month)
        val from = grid.first().date
        val to = grid.last().date
        combine(
            calendar.watchActivity(from, to),
            calendar.watchTasksInRange(from, to),
            calendar.watchActiveRecurring(to),
        ) { other, real, recurring ->
            val byDay = calendarTasks(real, recurring, from, to, t)
            MonthData(month, grid, mergeActivity(other, byDay), byDay)
        }
    }

    private val agenda = selected.flatMapLatest { date ->
        combine(calendar.watchJournal(date), calendar.watchNotes(date), calendar.watchTransactions(date), calendar.watchVault(date)) { j, n, t, v ->
            // Tanggal menempel pada agenda supaya agenda hari sebelumnya tidak tampil di bawah
            // tanggal yang baru dipilih.
            date to DayAgenda(j, n, t, v)
        }
    }

    /** "Coba lagi" dari galat pemuatan: mulai ulang flow data dari awal. */
    private val retryTrigger = MutableStateFlow(0)

    /** Retry yang sudah menampilkan kerangka — supaya resubscribe tidak mengosongkan grid. */
    private var lastRetryEmitted = 0

    val state: StateFlow<CalendarUiState> = retryTrigger.flatMapLatest { attempt ->
        combine(monthData, agenda, visible, today) { m, (date, a), v, t ->
            CalendarUiState(t, m.month, date, m.grid, m.activity, m.tasksByDay, a, v, loaded = true)
        }
            // Kerangka hanya saat "Coba lagi"; resubscribe memakai state terakhir.
            .onStart {
                if (attempt > lastRetryEmitted) {
                    lastRetryEmitted = attempt
                    emit(CalendarUiState(selected = selected.value, month = firstOfMonth(selected.value), grid = buildMonthGrid(firstOfMonth(selected.value))))
                }
            }
            .catch { error ->
                if (error is CancellationException) throw error
                emit(CalendarUiState(selected = selected.value, month = firstOfMonth(selected.value), grid = buildMonthGrid(firstOfMonth(selected.value)), loadError = true))
            }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(60_000), CalendarUiState(selected = selected.value, month = firstOfMonth(selected.value), grid = buildMonthGrid(firstOfMonth(selected.value))))

    fun retryLoad() { retryTrigger.value += 1 }

    fun select(date: String) { selected.value = date }

    fun shift(months: Long) {
        val current = selected.value
        val target = shiftMonth(current, months)
        // Pindah bulan → pilih hari ini bila bulannya bulan ini, selain itu tanggal 1.
        selected.value = if (firstOfMonth(today.value) == target) today.value else target
    }

    fun goToday() { selected.value = today.value }

    fun toggleKind(kind: CalendarKind) {
        val current = visible.value
        visible.value = if (kind in current && current.size > 1) current - kind else current + kind
    }

    /** Catat cepat di hari terpilih: tanpa tanggal di teks → tanggal yang sedang dibuka. */
    fun quickAdd(text: String) {
        if (text.isBlank()) return
        launchSafe {
            val input = calendarQuickAdd(text, today.value, selected.value)
            val id = tasks.create(input.task)
            if (input.tags.isNotEmpty()) tags.addByName("task", id, input.tags)
            messenger.undoable("Tugas ditambahkan") { tasks.get(id)?.let { tasks.remove(it) } }
        }
    }

    fun toggle(task: Task) {
        launchSafe {
            val outcome = tasks.toggle(task, today.value)
            val undo = outcome.undo
            if (outcome.message != null && undo != null) messenger.undoable(outcome.message!!, undo)
        }
    }
}
