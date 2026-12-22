package com.rosyidputrar.taskify.core.device

import com.rosyidputrar.taskify.core.domain.device.UsageMath
import com.rosyidputrar.taskify.core.domain.device.UsageSession
import com.rosyidputrar.taskify.core.domain.habits.AppGroup
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.habits.HabitPatterns
import com.rosyidputrar.taskify.core.domain.habits.LocalPattern
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.habits.HabitUsageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Jam rawan, aplikasi penyumbang, dan perkiraan hari ini dari sesi di HP ini. Hasilnya tidak pernah disimpan. */
class HabitLens(
    private val store: HabitUsageStore,
    private val prefs: DeviceModulePrefs,
    private val label: (String) -> String,
    private val groupOf: (String) -> AppGroup,
) {
    suspend fun pattern(metric: HabitMetric, now: Long = System.currentTimeMillis()): LocalPattern? = withContext(Dispatchers.IO) {
        if (!HabitPatterns.covers(metric)) return@withContext null
        val settings = prefs.usage.value
        val today = UsageMath.dayOf(now, settings.dayStartHour)
        val from = Dates.addDays(today, -minOf(DAYS, settings.sessionRetentionDays - 1).toLong())
        val partial = prefs.partialDays + prefs.collectionGaps.map { UsageMath.dayOf(it, settings.dayStartHour) }
        val past = store.usageDays(from).keys.filter { it < today && it !in partial }.associateWith { store.sessions(it) }.filterValues { it.isNotEmpty() }
        fun counted(l: List<UsageSession>) = l.filter { it.pkg !in settings.excluded }
        val groups = HashMap<String, AppGroup>()
        HabitPatterns.of(metric, past.mapValues { counted(it.value) }, today, counted(store.sessions(today)), now, settings.dayStartHour, { groups.getOrPut(it) { groupOf(it) } }, label)
    }

    private companion object { const val DAYS = 14 }
}
