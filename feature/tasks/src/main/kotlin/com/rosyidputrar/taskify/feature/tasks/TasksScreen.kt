package com.rosyidputrar.taskify.feature.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosyidputrar.taskify.core.designsystem.component.ApplyOnce
import com.rosyidputrar.taskify.core.designsystem.component.EmptyState
import com.rosyidputrar.taskify.core.designsystem.component.ListSkeleton
import com.rosyidputrar.taskify.core.designsystem.component.ModuleHeader
import com.rosyidputrar.taskify.core.designsystem.component.TaskifyHaptics
import com.rosyidputrar.taskify.core.designsystem.component.fadingEdges
import com.rosyidputrar.taskify.core.designsystem.component.rememberHaptics
import com.rosyidputrar.taskify.core.designsystem.theme.ContentWidth
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import com.rosyidputrar.taskify.core.designsystem.theme.namedColor
import com.rosyidputrar.taskify.core.domain.tasks.GroupTone
import com.rosyidputrar.taskify.core.store.tasks.SmartView
import com.rosyidputrar.taskify.core.store.tasks.TaskView
import com.rosyidputrar.taskify.feature.tasks.component.ListDialog
import com.rosyidputrar.taskify.feature.tasks.component.QuickAddBar
import com.rosyidputrar.taskify.feature.tasks.component.TaskRow
import org.koin.compose.viewmodel.koinViewModel

private val SMART_CHIPS = listOf(SmartView.All, SmartView.Today, SmartView.Upcoming, SmartView.Overdue)

@Composable
fun TasksScreen(
    contentPadding: PaddingValues,
    openTaskId: String? = null,
    onBack: (() -> Unit)? = null,
    backButton: @Composable (() -> Unit) -> Unit = {},
    /** Modifier tambahan per baris tugas (aplikasi memasang elemen bersama `task-{id}` di sini). */
    taskModifier: (taskId: String) -> Modifier = { Modifier },
    viewModel: TasksViewModel = koinViewModel(),
    /** Tampilan awal dari pintasan: nama `SmartView` atau "list:<id>". */
    initialView: String? = null,
    /** Naik setiap event "buka detail", termasuk saat tugas yang sama diketuk lagi. */
    openTaskNonce: Long = 0L,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ApplyOnce(initialView) { taskViewFrom(initialView)?.let(viewModel::setView) }
    TasksContent(state, viewModel, contentPadding, openTaskId, onBack, backButton, taskModifier, openTaskNonce)
}

/** Aksi layar Tugas — dipisah agar konten bisa dirender tanpa database (tes tangkapan layar). */
interface TasksActions {
    /** Muat ulang setelah galat query pertama (default: tidak ada efek, untuk pratinjau). */
    fun retryLoad() {}

    fun quickAdd(text: String)

    fun setSegment(segment: Segment)

    fun setView(view: TaskView)

    fun toggleHighPriority()

    fun toggle(task: com.rosyidputrar.taskify.core.domain.tasks.Task)

    fun remove(task: com.rosyidputrar.taskify.core.domain.tasks.Task)

    fun createList(
        name: String,
        color: String,
    )

    fun renameList(
        id: String,
        name: String,
        color: String,
    )

    fun removeList(id: String)

    /** Arsipkan/pulihkan daftar (`is_archived` dari webapp) tanpa menghapus tugasnya. */
    fun setListArchived(
        id: String,
        archived: Boolean,
    )
}

@Composable
fun TasksContent(
    state: TasksUiState,
    viewModel: TasksActions,
    contentPadding: PaddingValues,
    openTaskId: String? = null,
    onBack: (() -> Unit)? = null,
    backButton: @Composable (() -> Unit) -> Unit = {},
    taskModifier: (taskId: String) -> Modifier = { Modifier },
    /** Naik setiap event "buka detail" agar ketukan kedua pada tugas yang sama tetap membuka sheet. */
    detailNonce: Long = 0L,
) {
    val haptics = rememberHaptics()

    @Suppress("NAME_SHADOWING")
    val viewModel = remember(viewModel, haptics) { HapticTasksActions(viewModel, haptics) }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    // Disimpan agar rotasi tidak membuka ulang sheet yang sudah ditutup pengguna.
    var handledDetailNonce by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(openTaskId, detailNonce) {
        val id = detailToOpen(openTaskId, detailNonce, handledDetailNonce) ?: return@LaunchedEffect
        handledDetailNonce = detailNonce
        detailId = id
    }
    var listDialog by rememberSaveable { mutableStateOf<String?>(null) } // "new" atau id daftar
    val filter = state.filter
    val selectedList = (filter.view as? TaskView.List)?.listId

    LazyColumn(
        Modifier.fillMaxSize().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = ContentWidth.list),
        contentPadding = contentPadding,
    ) {
        item {
            // Sebelum data lokal termuat, hitungan masih 0 — jangan klaim "0 aktif".
            val subtitle =
                if (!state.loaded) {
                    "Memuat…"
                } else {
                    buildString {
                        append("${state.counts.all} aktif")
                        if (state.counts.overdue > 0) append(" · ${state.counts.overdue} terlambat")
                        if (state.counts.today >
                            0
                        ) {
                            append(" · ${state.counts.today}${if (state.counts.todayCapped) "+" else ""} aktif hari ini")
                        }
                    }
                }
            ModuleHeader(TaskifyModule.Tasks, "Tugas", subtitle = subtitle, navigation = onBack?.let { { backButton(it) } })
        }
        item {
            QuickAddBar(state.today, onSubmit = viewModel::quickAdd, modifier = Modifier.padding(horizontal = 20.dp))
        }
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Segment.entries.forEachIndexed { i, segment ->
                    SegmentedButton(
                        selected = filter.segment == segment,
                        onClick = { viewModel.setSegment(segment) },
                        shape = SegmentedButtonDefaults.itemShape(i, Segment.entries.size),
                        label = { Text(segment.label) },
                    )
                }
            }
        }
        if (filter.segment == Segment.Active) {
            item {
                val chipsScroll = rememberLazyListState()
                LazyRow(
                    state = chipsScroll,
                    modifier = Modifier.fadingEdges(chipsScroll),
                    contentPadding = PaddingValues(start = 20.dp, end = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(SMART_CHIPS) { view ->
                        val count =
                            when (view) {
                                SmartView.All -> state.counts.all
                                SmartView.Today -> state.counts.todayShown
                                SmartView.Upcoming -> state.counts.upcoming
                                SmartView.Overdue -> state.counts.overdue
                                else -> 0
                            }
                        // "Hari ini" bisa terpotong; jumlah penuh tidak tersedia, jadi tandai "+".
                        val approximate = view == SmartView.Today && state.counts.todayCapped
                        FilterChip(
                            selected = filter.view == TaskView.Smart(view),
                            onClick = { viewModel.setView(TaskView.Smart(view)) },
                            label = { Text(if (count > 0) "${view.label} $count${if (approximate) "+" else ""}" else view.label) },
                        )
                    }
                    items(state.lists, key = { it.id }) { list ->
                        FilterChip(
                            selected = selectedList == list.id,
                            onClick = {
                                if (list.archived ||
                                    selectedList == list.id
                                ) {
                                    listDialog = list.id
                                } else {
                                    viewModel.setView(TaskView.List(list.id))
                                }
                            },
                            label = { Text(if (list.archived) "${list.name} · arsip" else list.name) },
                            leadingIcon = { Box(Modifier.size(10.dp).background(namedColor(list.color), CircleShape)) },
                            trailingIcon =
                                if (selectedList == list.id || list.archived) {
                                    {
                                        Icon(
                                            Icons.Outlined.Edit,
                                            contentDescription = if (list.archived) "Pulihkan daftar" else "Ubah daftar",
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                        )
                    }
                    item {
                        FilterChip(selected = false, onClick = {
                            listDialog = "new"
                        }, label = { Text("Daftar") }, leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(16.dp)) })
                    }
                    item {
                        FilterChip(
                            selected = filter.highPriorityOnly,
                            onClick = viewModel::toggleHighPriority,
                            label = { Text("Prioritas tinggi") },
                        )
                    }
                }
            }
        }

        state.capNotice?.let { notice ->
            item(key = "cap-notice") {
                Text(
                    notice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
        }

        // Query pertama gagal: galat + "Coba lagi", bukan kerangka yang tak pernah selesai.
        if (state.loadError) {
            item(key = "load-error") {
                EmptyState(
                    TaskifyModule.Tasks,
                    title = "Tugas gagal dimuat",
                    message = "Periksa koneksi lalu coba lagi. Data di perangkat tetap aman.",
                    action = { Button(onClick = viewModel::retryLoad) { Text("Coba lagi") } },
                )
            }
        } else if (!state.loaded || state.pending) {
            // Data pertama / data untuk segmen baru belum tiba: kerangka daftar, bukan layar kosong.
            item(key = "skeleton") { ListSkeleton(TaskifyModule.Tasks, rows = 6) }
        }
        val groups = state.groups
        val showEmpty =
            state.loaded &&
                !state.pending &&
                !state.loadError &&
                if (filter.segment == Segment.Active) {
                    groups.isEmpty()
                } else {
                    state.doneItems.isEmpty() && state.cancelledItems.isEmpty()
                }
        if (showEmpty) {
            item {
                EmptyState(
                    TaskifyModule.Tasks,
                    title = if (filter.segment == Segment.Done) "Belum ada yang selesai" else "Semua beres",
                    message =
                        if (filter.segment == Segment.Done) {
                            "Tugas yang kamu centang akan tersimpan di sini."
                        } else {
                            "Ketik di atas: \"besok jam 9 rapat #kerja\" langsung jadi tugas bertanggal dan bertag."
                        },
                )
            }
        }
        groups.forEach { group ->
            stickyHeader(key = "h-${group.key}") {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        group.label.uppercase(),
                        style = TaskifyTextStyles.indexLabel,
                        color =
                            when (group.tone) {
                                GroupTone.Danger -> MaterialTheme.colorScheme.error
                                GroupTone.Muted -> MaterialTheme.colorScheme.onSurfaceVariant
                                GroupTone.Normal -> MaterialTheme.colorScheme.onSurface
                            },
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${group.items.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(group.items, key = { it.id }) { task ->
                TaskRow(
                    task = task,
                    today = state.today,
                    progress = state.progress[task.id],
                    tags = state.tags[task.id].orEmpty(),
                    list = task.listId?.let { state.listNames[it] }.takeIf { selectedList == null },
                    onToggle = { viewModel.toggle(task) },
                    onOpen = { detailId = task.id },
                    onDelete = { viewModel.remove(task) },
                    modifier = Modifier.animateItem().then(taskModifier(task.id)),
                )
            }
        }
        if (filter.segment == Segment.Done) {
            items(state.doneItems, key = { it.id }) { task ->
                TaskRow(
                    task = task,
                    today = state.today,
                    progress = state.progress[task.id],
                    tags = state.tags[task.id].orEmpty(),
                    list = task.listId?.let { state.listNames[it] },
                    onToggle = { viewModel.toggle(task) },
                    onOpen = { detailId = task.id },
                    onDelete = { viewModel.remove(task) },
                    modifier = Modifier.animateItem().then(taskModifier(task.id)),
                )
            }
            if (state.cancelledItems.isNotEmpty()) {
                item(key = "cancelled-header") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.background,
                            ).padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "DIBATALKAN",
                            style = TaskifyTextStyles.indexLabel,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { heading() },
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${state.cancelledItems.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(state.cancelledItems, key = { "cancelled-${it.id}" }) { task ->
                    TaskRow(
                        task = task,
                        today = state.today,
                        progress = state.progress[task.id],
                        tags = state.tags[task.id].orEmpty(),
                        list = task.listId?.let { state.listNames[it] },
                        onToggle = { viewModel.toggle(task) },
                        onOpen = { detailId = task.id },
                        onDelete = { viewModel.remove(task) },
                        modifier = Modifier.animateItem().then(taskModifier(task.id)),
                        badge = "Dibatalkan",
                        onRestore = { viewModel.toggle(task) },
                    )
                }
            }
        }
    }

    detailId?.let { id -> TaskDetailSheet(id, state.today, onDismiss = { detailId = null }) }

    when (val target = listDialog) {
        null -> Unit
        "new" ->
            ListDialog("Daftar baru", onSave = { name, color ->
                viewModel.createList(name, color)
                listDialog = null
            }, onDismiss = {
                listDialog =
                    null
            })
        else -> {
            val list = state.listNames[target]
            if (list != null) {
                ListDialog(
                    "Ubah daftar",
                    initialName = list.name,
                    initialColor = list.color ?: "teal",
                    archived = list.archived,
                    onSave = { name, color ->
                        viewModel.renameList(list.id, name, color)
                        listDialog = null
                    },
                    onDismiss = { listDialog = null },
                    onDelete = {
                        viewModel.removeList(list.id)
                        listDialog = null
                    },
                    onToggleArchive = {
                        viewModel.setListArchived(list.id, !list.archived)
                        listDialog = null
                    },
                )
            }
        }
    }
}

/** Getar halus per makna (lihat [TaskifyHaptics]) tanpa mengubah logika aksi. */
private class HapticTasksActions(
    private val a: TasksActions,
    private val h: TaskifyHaptics,
) : TasksActions by a {
    override fun quickAdd(text: String) {
        if (text.isNotBlank()) h.success()
        a.quickAdd(text)
    }

    override fun setSegment(segment: Segment) {
        h.tick()
        a.setSegment(segment)
    }

    override fun setView(view: TaskView) {
        h.tick()
        a.setView(view)
    }

    override fun toggleHighPriority() {
        h.tick()
        a.toggleHighPriority()
    }
}

/**
 * Detail yang harus dibuka untuk event ini. [nonce] naik setiap ketukan baru sehingga tugas yang
 * sama tetap membuka sheet lagi; [handledNonce] mencegah rotasi membuka ulang sheet yang ditutup.
 */
internal fun detailToOpen(
    taskId: String?,
    nonce: Long,
    handledNonce: Long?,
): String? = taskId?.takeIf { nonce != handledNonce }

/** "Overdue" → tampilan pintar; "list:<id>" → satu daftar; selain itu null (abaikan). */
internal fun taskViewFrom(raw: String?): TaskView? {
    if (raw.isNullOrBlank()) return null
    if (raw.startsWith("list:")) return raw.removePrefix("list:").takeIf { it.isNotBlank() }?.let { TaskView.List(it) }
    return SmartView.entries.firstOrNull { it.name == raw }?.let { TaskView.Smart(it) }
}
