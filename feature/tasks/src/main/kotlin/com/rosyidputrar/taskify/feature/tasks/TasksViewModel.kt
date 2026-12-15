package com.rosyidputrar.taskify.feature.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.designsystem.component.launchSafe
import com.rosyidputrar.taskify.core.domain.tasks.Task
import com.rosyidputrar.taskify.core.domain.tasks.TaskGroup
import com.rosyidputrar.taskify.core.domain.tasks.TaskStatus
import com.rosyidputrar.taskify.core.domain.tasks.groupByDate
import com.rosyidputrar.taskify.core.domain.tasks.parseQuickAdd
import com.rosyidputrar.taskify.core.domain.time.todayFlow
import com.rosyidputrar.taskify.core.reminders.ReminderGate
import com.rosyidputrar.taskify.core.store.tasks.NewTask
import com.rosyidputrar.taskify.core.store.tasks.Progress
import com.rosyidputrar.taskify.core.store.tasks.SmartView
import com.rosyidputrar.taskify.core.store.tasks.TagRef
import com.rosyidputrar.taskify.core.store.tasks.TagRepository
import com.rosyidputrar.taskify.core.store.tasks.TaskList
import com.rosyidputrar.taskify.core.store.tasks.TaskRepository
import com.rosyidputrar.taskify.core.store.tasks.TaskView
import com.rosyidputrar.taskify.core.store.tasks.VIEW_ROW_LIMIT
import com.rosyidputrar.taskify.core.store.tasks.ViewCounts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

enum class Segment(
    val label: String,
) {
    Active("Aktif"),
    Done("Selesai"),
}

data class TasksFilter(
    val segment: Segment = Segment.Active,
    val view: TaskView = TaskView.Smart(SmartView.All),
    val highPriorityOnly: Boolean = false,
)

data class TasksUiState(
    val today: String = "",
    val filter: TasksFilter = TasksFilter(),
    val groups: List<TaskGroup> = emptyList(),
    val doneItems: List<Task> = emptyList(),
    /** `cancelled` dipisahkan dari Selesai supaya tidak ikut tercentang ulang tanpa sadar. */
    val cancelledItems: List<Task> = emptyList(),
    /** "Menampilkan 1000 pertama…" bila repository memotong baris; null = tidak terpotong. */
    val capNotice: String? = null,
    val counts: ViewCounts = ViewCounts(),
    val lists: List<TaskList> = emptyList(),
    val progress: Map<String, Progress> = emptyMap(),
    val tags: Map<String, List<TagRef>> = emptyMap(),
    val loaded: Boolean = false,
    /** Query pertama gagal: tampilkan galat + "Coba lagi", bukan kerangka selamanya. */
    val loadError: Boolean = false,
    /** Pilihan baru (segmen/view) sudah tampil, data untuk pilihan itu belum tiba. */
    val pending: Boolean = false,
) {
    val listNames: Map<String, TaskList> get() = lists.associateBy { it.id }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TasksViewModel(
    private val tasks: TaskRepository,
    private val tags: TagRepository,
    private val messenger: Messenger,
    private val reminderGate: ReminderGate,
) : ViewModel(),
    TasksActions {
    private val filter = MutableStateFlow(TasksFilter())
    private val today =
        todayFlow().stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            com.rosyidputrar.taskify.core.domain.time.Dates
                .today(),
        )

    private data class ViewKey(
        val segment: Segment,
        val view: TaskView,
    )

    private val viewKey = filter.map { ViewKey(it.segment, it.view) }.distinctUntilChanged()
    private val rows =
        combine(viewKey, today) { k, t -> k to t }.flatMapLatest { (k, t) ->
            val view = if (k.segment == Segment.Done) TaskView.Smart(SmartView.Done) else k.view
            tasks.watchView(view, t).map { k to it }
        }

    private data class Extras(
        val counts: ViewCounts,
        val lists: List<TaskList>,
        val progress: Map<String, Progress>,
        val tags: Map<String, List<TagRef>>,
        /** Baris "Hari ini" apa adanya (termasuk yang sudah selesai) = definisi yang sama dengan daftar. */
        val todayRows: List<Task>,
    )

    private val extras =
        today.flatMapLatest { t ->
            combine(
                tasks.watchCounts(t),
                tasks.watchLists(includeArchived = true),
                tasks.watchSubtaskProgress(),
                tags.watchTagMap("task"),
                tasks.watchView(TaskView.Smart(SmartView.Today), t),
            ) { c, l, p, g, todayRows -> Extras(c, l, p, g, todayRows) }
        }

    /** "Coba lagi" dari galat pemuatan: mulai ulang flow data dari awal. */
    private val retryTrigger = MutableStateFlow(0)

    /** Retry yang sudah menampilkan kerangka — supaya resubscribe tidak mengosongkan daftar. */
    private var lastRetryEmitted = 0

    val state: StateFlow<TasksUiState> =
        retryTrigger
            .flatMapLatest { attempt ->
                combine(rows, extras, filter, today) { (key, items), ex, f, t ->
                    val pending = key.segment != f.segment || key.view != f.view
                    // Filter "Prioritas tinggi" hanya ada di segmen Aktif; jangan diam-diam ikut
                    // menyaring Selesai setelah pengguna berpindah segmen.
                    val visible =
                        when {
                            pending -> emptyList()
                            f.segment == Segment.Active && f.highPriorityOnly -> items.filter { it.priority >= 3 }
                            else -> items
                        }
                    TasksUiState(
                        today = t,
                        filter = f,
                        pending = pending,
                        groups = if (f.segment == Segment.Active) groupByDate(visible, t) else emptyList(),
                        doneItems = if (f.segment == Segment.Done) visible.filter { it.status == TaskStatus.Done } else emptyList(),
                        cancelledItems =
                            if (f.segment ==
                                Segment.Done
                            ) {
                                visible.filter { it.status == TaskStatus.Cancelled }
                            } else {
                                emptyList()
                            },
                        capNotice = capNotice(f, visible, items, ex),
                        // `counts.today` tetap jumlah aktif (subjudul); chip memakai `todayShown`.
                        counts = ex.counts,
                        lists = ex.lists,
                        progress = ex.progress,
                        tags = ex.tags,
                        loaded = true,
                    )
                }
                    // Kerangka hanya saat tombol "Coba lagi" ditekan. Resubscribe (kembali dari
                    // detail/resume) memakai state terakhir supaya daftar & posisi gulir tidak reset.
                    .onStart {
                        if (attempt > lastRetryEmitted) {
                            lastRetryEmitted = attempt
                            emit(TasksUiState(today = today.value))
                        }
                    }.catch { error ->
                        if (error is CancellationException) throw error
                        emit(TasksUiState(today = today.value, loadError = true))
                    }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(60_000), TasksUiState(today = today.value))

    override fun retryLoad() {
        retryTrigger.value += 1
    }

    /**
     * Teks jujur saat repository memotong daftar. Cap "Hari ini" tidak menyimpan jumlah penuh
     * (hanya flag), jadi di sana kami sebut "masih ada lagi" alih-alih mengarang N.
     */
    private fun capNotice(
        f: TasksFilter,
        visible: List<Task>,
        loaded: List<Task>,
        ex: Extras,
    ): String? {
        if (f.segment == Segment.Done) {
            return if (ex.counts.doneCapped) "Menampilkan ${visible.size} pertama dari ${ex.counts.done}" else null
        }
        if (f.highPriorityOnly) return null
        return when (val view = f.view) {
            is TaskView.List -> if (loaded.size >= VIEW_ROW_LIMIT) "Menampilkan $VIEW_ROW_LIMIT pertama · masih ada lagi" else null
            is TaskView.Smart ->
                when (view.view) {
                    SmartView.Today -> if (ex.counts.todayCapped) "Menampilkan ${ex.todayRows.size} pertama · masih ada lagi" else null
                    SmartView.Upcoming -> capped(ex.counts.upcomingCapped, loaded.size, ex.counts.upcoming)
                    SmartView.Overdue -> capped(ex.counts.overdueCapped, loaded.size, ex.counts.overdue)
                    SmartView.All -> capped(ex.counts.allCapped, loaded.size, ex.counts.all)
                    else -> null
                }
        }
    }

    private fun capped(
        capped: Boolean,
        shown: Int,
        total: Int,
    ): String? = if (capped) "Menampilkan $shown pertama dari $total" else null

    override fun setSegment(segment: Segment) {
        filter.value = filter.value.copy(segment = segment, highPriorityOnly = false)
    }

    override fun setView(view: TaskView) {
        filter.value = filter.value.copy(segment = Segment.Active, view = view)
    }

    override fun toggleHighPriority() {
        filter.value = filter.value.copy(highPriorityOnly = !filter.value.highPriorityOnly)
    }

    /** Catat cepat: "besok jam 9 rapat #kerja !2" → tugas bertanggal, berjam, bertag. */
    override fun quickAdd(text: String) {
        val input = text.trim()
        if (input.isEmpty()) return
        launchSafe {
            val parsed = parseQuickAdd(input, today.value)
            val listId = (filter.value.view as? TaskView.List)?.listId
            // Di tampilan "Hari ini", tugas tanpa tanggal langsung jatuh hari ini.
            val defaultDate = if ((filter.value.view as? TaskView.Smart)?.view == SmartView.Today) today.value else null
            val dueDate = parsed.dueDate ?: defaultDate
            val remindAt = parsed.defaultRemindAt(dueDate)
            val id =
                tasks.create(
                    NewTask(
                        title = parsed.title,
                        listId = listId,
                        dueDate = dueDate,
                        dueTime = parsed.dueTime,
                        priority = parsed.priority ?: 0,
                        remindAt = remindAt,
                    ),
                )
            if (parsed.tags.isNotEmpty()) tags.addByName("task", id, parsed.tags)
            val canNotify = if (remindAt != null) reminderGate.ensure() else true
            val msg =
                when {
                    remindAt == null -> "Tugas ditambahkan"
                    canNotify -> "Tugas & pengingat ditambahkan"
                    else -> "Pengingat tersimpan · izinkan notifikasi agar berbunyi"
                }
            messenger.undoable(msg) { tasks.get(id)?.let { tasks.remove(it) } }
        }
    }

    override fun toggle(task: Task) {
        launchSafe {
            val outcome = tasks.toggle(task, today.value)
            val undo = outcome.undo
            if (outcome.message != null && undo != null) messenger.undoable(outcome.message!!, undo)
        }
    }

    override fun remove(task: Task) {
        launchSafe {
            val outcome = tasks.remove(task)
            outcome.undo?.let { messenger.undoable(outcome.message ?: "Dihapus", it) }
        }
    }

    override fun createList(
        name: String,
        color: String,
    ) {
        if (name.isBlank()) return
        launchSafe {
            val id = tasks.createList(name, color)
            setView(TaskView.List(id))
        }
    }

    override fun renameList(
        id: String,
        name: String,
        color: String,
    ) {
        launchSafe { tasks.updateList(id, name, color) }
    }

    override fun removeList(id: String) {
        launchSafe {
            val outcome = tasks.removeList(id)
            setView(TaskView.Smart(SmartView.All))
            outcome.undo?.let { messenger.undoable(outcome.message ?: "Daftar dihapus", it) }
        }
    }

    override fun setListArchived(
        id: String,
        archived: Boolean,
    ) {
        launchSafe { tasks.archiveList(id, archived) }
    }
}
