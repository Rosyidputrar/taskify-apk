package com.rosyidputrar.taskify.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import com.rosyidputrar.taskify.core.auth.LockManager
import com.rosyidputrar.taskify.core.domain.time.todayFlow
import com.rosyidputrar.taskify.core.store.notes.NoteRepository
import com.rosyidputrar.taskify.core.store.tasks.TaskRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Apakah ada widget Taskify di layar utama. Query [AppWidgetManager] hanya dilakukan saat
 * proses mulai dan saat receiver widget menerima tambah/hapus/update — bukan tiap perubahan
 * data. Dengan begitu, aplikasi tanpa widget tidak membuka dua pengamat database sama sekali.
 */
object WidgetPresence {
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    internal fun anyInstalled(
        today: IntArray,
        notes: IntArray,
    ): Boolean = today.isNotEmpty() || notes.isNotEmpty()

    /** @return true bila setidaknya satu widget Taskify terpasang. */
    fun refresh(context: Context): Boolean {
        val manager = context.getSystemService(AppWidgetManager::class.java)
        val present =
            if (manager == null) {
                false
            } else {
                anyInstalled(
                    manager.getAppWidgetIds(ComponentName(context, TodayWidgetReceiver::class.java)),
                    manager.getAppWidgetIds(ComponentName(context, NotesWidgetReceiver::class.java)),
                )
            }
        _active.value = present
        return present
    }
}

/**
 * Perbarui widget saat data yang ditampilkannya berubah (termasuk yang datang lewat sinkron
 * dari laptop), saat hari berganti, atau saat PIN diaktifkan/dimatikan.
 *
 * Pengamat database hanya hidup selama ada widget terpasang. Sebelumnya keduanya berjalan
 * sepanjang aplikasi hidup meski layar utama tidak punya widget; pada perangkat tanpa widget
 * itu kerja sia-sia (dan membangunkan proses saat sync). Receiver memanggil
 * [WidgetPresence.refresh] pada tambah/hapus/update sehingga pengamat berhenti saat widget
 * terakhir dilepas dan hidup lagi saat widget dipasang.
 *
 * Widget Catatan ikut di sini: `NotesWidget` hanya punya `updatePeriodMillis` 30 menit, jadi
 * tanpa updater ini daftar catatan di layar utama bisa basi sampai setengah jam setelah
 * menulis/menghapus catatan.
 */
@OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WidgetUpdater(
    private val context: Context,
    private val tasks: TaskRepository,
    private val notes: NoteRepository,
    private val lock: LockManager,
    private val scope: CoroutineScope,
) {
    fun start() {
        WidgetPresence.refresh(context)
        scope.launch {
            WidgetPresence.active.collectLatest { active ->
                if (!active) return@collectLatest
                coroutineScope {
                    launch { watchTasks() }
                    launch { watchNotes() }
                }
            }
        }
    }

    private suspend fun watchTasks() {
        combine(
            todayFlow().flatMapLatest { t ->
                tasks.watchFocus(t, 6).map { list -> t to list.map { it.id + it.title + it.dueDate + it.dueTime } }
            },
            lock.state.map { it.config != null },
        ) { a, b -> a to b }
            .distinctUntilChanged()
            .debounce(1_000)
            .collect { TodayWidget.refresh(context) }
    }

    private suspend fun watchNotes() {
        // Enam catatan terbaru = yang tampil di widget; sisanya tidak perlu memicu refresh.
        combine(
            notes.watchNotes().map { list -> list.take(6).map { it.id + it.title + it.content.length + it.updatedAt + it.pinned } },
            lock.state.map { it.config != null },
        ) { list, locked -> list to locked }
            .distinctUntilChanged()
            .debounce(1_000)
            .collect { NotesWidget.refresh(context) }
    }
}
