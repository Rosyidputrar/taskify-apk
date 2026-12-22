package com.rosyidputrar.taskify.feature.habits

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.core.designsystem.component.launchSafe
import com.rosyidputrar.taskify.core.device.DeviceModulePrefs
import com.rosyidputrar.taskify.core.domain.habits.AppGroup
import com.rosyidputrar.taskify.core.domain.habits.DayStatus
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.domain.habits.HabitInsight
import com.rosyidputrar.taskify.core.domain.habits.HabitInsights
import com.rosyidputrar.taskify.core.domain.habits.HabitMath
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.habits.HabitProgress
import com.rosyidputrar.taskify.core.domain.habits.LocalPattern
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.habits.ContentCounts
import com.rosyidputrar.taskify.core.store.habits.HabitDraft
import com.rosyidputrar.taskify.core.store.habits.HabitRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class AppChoice(val pkg: String, val label: String, val group: AppGroup)

data class HabitsUiState(
    val loaded: Boolean = false,
    val items: List<HabitProgress> = emptyList(),
    /** Izin Akses penggunaan sudah diberikan. */
    val access: Boolean = true,
    val apps: List<AppChoice> = emptyList(),
    val insights: List<HabitInsight> = emptyList(),
) {
    /** Yang dinilai hari ini (hari libur jadwal tidak ikut dihitung). */
    val dueToday: Int get() = items.count { it.today.status != DayStatus.Rest }
    /** Rata-rata kekuatan semua kebiasaan. */
    val strength: Int? get() = items.mapNotNull { it.strength }.takeIf { it.isNotEmpty() }?.average()?.toInt()
    val metToday: Int get() = items.count { it.today.status == DayStatus.Met || (it.today.status == DayStatus.Pending && HabitMath.meets(it.habit, it.today.value ?: 0)) }
    val needsAccess: Boolean get() = !access && items.any { it.habit.metric.usage }
}

interface HabitsActions {
    fun save(id: String?, draft: HabitDraft) {}
    fun delete(habit: Habit) {}
    fun setManual(habitId: String, day: String, value: Int?) {}
    fun setGroup(pkg: String, group: AppGroup) {}
    companion object { val None = object : HabitsActions {} }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HabitsViewModel(
    private val habits: HabitRepository,
    private val prefs: DeviceModulePrefs,
    private val messenger: Messenger,
    private val hasAccess: () -> Boolean,
    private val groupOf: (String) -> AppGroup,
    private val pattern: suspend (HabitMetric, Long) -> LocalPattern?,
    private val sync: suspend () -> Unit,
) : ViewModel(), HabitsActions {
    private data class Local(val now: Long, val access: Boolean)
    private val local = MutableStateFlow(Local(System.currentTimeMillis(), hasAccess()))

    val state: StateFlow<HabitsUiState> = local.flatMapLatest { l ->
        val today = Dates.today(l.now)
        combine(
            prefs.usage.map { it.dayStartHour }.distinctUntilChanged().flatMapLatest { start -> progress(l.now, start) },
            habits.watchUsedApps(Dates.addDays(today, -APP_DAYS)),
            prefs.usage,
            habits.watchMood(Dates.addDays(today, -MOOD_DAYS)),
        ) { items, apps, usage, mood ->
            HabitsUiState(true, items, l.access, apps.filter { it.first !in usage.excluded }.map { (pkg, label) -> AppChoice(pkg, label, groupOf(pkg)) }, HabitInsights.find(items, mood))
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HabitsUiState(access = local.value.access))

    private fun progress(now: Long, dayStartHour: Int): Flow<List<HabitProgress>> {
        val from = Dates.addDays(Dates.today(now), -HabitMath.HISTORY_DAYS.toLong())
        return habits.watchHabits().flatMapLatest { list ->
            if (list.isEmpty()) return@flatMapLatest flowOf(emptyList())
            val contents: Flow<List<ContentCounts>> = combine(list.map { habits.watchContent(it, from) }) { it.toList() }
            combine(contents, habits.watchEntries(from)) { counts, entries ->
                val byHabit = entries.groupBy { it.habitId }
                list.mapIndexed { i, h -> HabitMath.progress(h, HabitMath.today(h.metric, now, dayStartHour), byHabit[h.id].orEmpty(), counts[i].byDay, counts[i].since, counts[i].blind) }
            }
        }
    }

    /** Rincian dari sesi di HP ini, dihitung saat layar rincian dibuka. */
    suspend fun pattern(habit: Habit): LocalPattern? = pattern(habit.metric, System.currentTimeMillis())

    private var syncJob: Job? = null

    /** Layar dibuka lagi: hari bisa sudah berganti, izin bisa baru diberikan. */
    fun refresh() {
        local.update { Local(System.currentTimeMillis(), hasAccess()) }
        if (syncJob?.isActive == true) return
        syncJob = launchSafe { sync() }
    }

    /** Hitung ulang setelah kebiasaan/kelompok berubah, sesudah perhitungan yang sedang berjalan. */
    private fun resync() {
        val running = syncJob
        syncJob = launchSafe { running?.join(); sync() }
    }

    override fun save(id: String?, draft: HabitDraft) {
        launchSafe {
            habits.save(id, draft)
            if (draft.metric.usage) resync()
        }
    }

    override fun delete(habit: Habit) {
        launchSafe {
            habits.setDeleted(habit.id, true)
            messenger.undoable("\"${habit.name}\" dihapus") { habits.setDeleted(habit.id, false) }
        }
    }

    override fun setManual(habitId: String, day: String, value: Int?) { launchSafe { habits.setManual(habitId, day, value) } }

    override fun setGroup(pkg: String, group: AppGroup) {
        prefs.updateUsage { it.copy(groups = it.groups + (pkg to group)) }
        resync()
    }

    private companion object { const val APP_DAYS = 14L; const val MOOD_DAYS = 90L }
}
