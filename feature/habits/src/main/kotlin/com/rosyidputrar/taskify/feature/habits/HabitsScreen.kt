package com.rosyidputrar.taskify.feature.habits

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosyidputrar.taskify.core.designsystem.component.EmptyState
import com.rosyidputrar.taskify.core.designsystem.component.IndexCard
import com.rosyidputrar.taskify.core.designsystem.component.ListSkeleton
import com.rosyidputrar.taskify.core.designsystem.component.ModuleHeader
import com.rosyidputrar.taskify.core.designsystem.component.rememberHaptics
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.device.DeviceAccess
import com.rosyidputrar.taskify.core.domain.habits.DayStatus
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.domain.habits.HabitDay
import com.rosyidputrar.taskify.core.domain.habits.HabitGoal
import com.rosyidputrar.taskify.core.domain.habits.HabitIdea
import com.rosyidputrar.taskify.core.domain.habits.HabitMath
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.habits.HabitProgress
import com.rosyidputrar.taskify.core.domain.habits.HabitInsight
import com.rosyidputrar.taskify.core.domain.habits.HabitSchedule
import com.rosyidputrar.taskify.core.domain.habits.InsightKind
import com.rosyidputrar.taskify.core.domain.habits.LocalPattern
import com.rosyidputrar.taskify.core.store.habits.HabitDraft
import com.rosyidputrar.taskify.core.ui.sessionViewModelStoreOwner
import org.koin.compose.viewmodel.koinViewModel

fun habitAmount(habit: Habit, value: Int): String = com.rosyidputrar.taskify.core.domain.habits.habitAmount(habit.metric, value)

private val SHORT_DAYS = listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min")

/** "3x seminggu", "Sen, Rab, Jum", atau null untuk setiap hari. */
fun scheduleText(s: HabitSchedule): String? = when {
    s.weekly -> "${s.perWeek}x seminggu"
    s.weekdays == HabitSchedule.EVERY_DAY -> null
    else -> SHORT_DAYS.filterIndexed { i, _ -> s.weekdays shr i and 1 == 1 }.joinToString()
}

internal fun streakText(p: HabitProgress): String = "${p.streak} ${if (p.habit.schedule.weekly) "minggu" else "hari"}"

/** "minimal 30 m" / "maksimal 1 j". */
fun habitTarget(habit: Habit): String = when {
    habit.goal == HabitGoal.AtLeast -> "minimal " + habitAmount(habit, habit.target)
    habit.target == 0 -> "tidak sama sekali"
    else -> "maksimal " + habitAmount(habit, habit.target)
}

internal fun statusText(p: HabitProgress): String {
    val h = p.habit
    val v = p.today.value
    val weekly = h.schedule.weekly
    return when (p.today.status) {
        DayStatus.Rest -> if (weekly) "Target minggu ini tercapai · ${p.weekDone} dari ${h.schedule.perWeek}" else "Tidak dijadwalkan hari ini"
        DayStatus.Unknown -> "Belum ada data hari ini"
        DayStatus.Met -> if (weekly) "Tercapai · ${p.weekDone} dari ${h.schedule.perWeek} minggu ini" else "Tercapai"
        DayStatus.Missed -> if (h.target == 0) "Terlewati" else "Lewat " + habitAmount(h, (v ?: 0) - h.target)
        DayStatus.Pending -> if (weekly) "${p.weekDone} dari ${h.schedule.perWeek} hari minggu ini" else if (h.goal == HabitGoal.AtLeast) "Kurang " + habitAmount(h, h.target - (v ?: 0)) else if (h.target == 0) "Aman sejauh ini" else "Sisa " + habitAmount(h, h.target - (v ?: 0))
    }
}

@Composable
fun HabitsScreen(
    contentPadding: PaddingValues,
    onBack: (() -> Unit)? = null,
    backButton: @Composable (() -> Unit) -> Unit = {},
    viewModel: HabitsViewModel = koinViewModel(viewModelStoreOwner = sessionViewModelStoreOwner()),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    HabitsContent(state, viewModel, contentPadding, onBack, backButton, viewModel::pattern)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitsContent(
    state: HabitsUiState,
    actions: HabitsActions,
    contentPadding: PaddingValues,
    onBack: (() -> Unit)? = null,
    backButton: @Composable (() -> Unit) -> Unit = {},
    pattern: suspend (Habit) -> LocalPattern? = { null },
) {
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var showApps by rememberSaveable { mutableStateOf(false) }
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Habits)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "header") {
            ModuleHeader(
                TaskifyModule.Habits, "Kebiasaan",
                subtitle = if (state.items.isEmpty()) "Terisi otomatis dari aktivitasmu" else "${state.metToday} dari ${state.dueToday} sesuai target hari ini" + (state.strength?.let { " · kekuatan $it" } ?: ""),
                navigation = onBack?.let { { backButton(it) } },
                actions = {
                    if (state.apps.isNotEmpty()) IconButton(onClick = { showApps = true }) { Icon(Icons.Outlined.Apps, contentDescription = "Kelompok aplikasi") }
                    FilledTonalIconButton(onClick = { creating = true }) { Icon(Icons.Rounded.Add, contentDescription = "Kebiasaan baru") }
                },
            )
        }
        if (!state.loaded) {
            item(key = "skeleton") { ListSkeleton(TaskifyModule.Habits, rows = 4, lines = 2) }
            return@LazyColumn
        }
        if (state.needsAccess) item(key = "access") { AccessCard() }
        if (state.items.isEmpty()) item(key = "empty") {
            EmptyState(TaskifyModule.Habits, "Belum ada kebiasaan", "Pilih satu untuk mulai. Hasilnya diisi sendiri dari jurnal, tugas, catatan, dan pemakaian HP-mu.")
        }
        items(state.items, key = { it.habit.id }) { p ->
            HabitCard(p, onToggle = { on -> actions.setManual(p.habit.id, p.today.day, if (on) p.habit.target.coerceAtLeast(1) else 0) }, onClick = { openId = p.habit.id }, modifier = Modifier.animateItem())
        }
        if (state.insights.isNotEmpty()) item(key = "insights") { InsightsCard(state.insights, onOpen = { openId = it }) }
        val ideas = HabitIdea.all.filter { idea -> state.items.none { it.habit.metric == idea.metric && it.habit.name == idea.name } }
        if (ideas.isNotEmpty() && state.items.size < MAX_FOR_IDEAS) item(key = "ideas") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text("Usulan", style = MaterialTheme.typography.labelLarge, color = accent)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ideas.forEach { i -> SuggestionChip(onClick = { actions.save(null, HabitDraft(i.name, i.metric, target = i.target, keywords = i.keywords, schedule = i.schedule)) }, label = { Text(i.name) }) }
                }
            }
        }
        item(key = "note") {
            Text(
                "ⓘ Nama aplikasi dan jam bukanya tetap di HP ini. Yang disinkronkan hanya angka per hari, misalnya \"sosmed 45 menit\".",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
    val byId = { id: String? -> state.items.firstOrNull { it.habit.id == id } }
    byId(openId)?.let { p ->
        HabitDetailSheet(p, actions, pattern, onEdit = { editId = p.habit.id; openId = null }, onDelete = { openId = null; actions.delete(p.habit) }, onDismiss = { openId = null })
    }
    if (creating) HabitEditorSheet(null, onSave = { actions.save(null, it); creating = false }, onDismiss = { creating = false })
    byId(editId)?.let { p -> HabitEditorSheet(p.habit, onSave = { actions.save(p.habit.id, it); editId = null }, onDismiss = { editId = null }) }
    if (showApps) AppGroupsSheet(state.apps, actions, onDismiss = { showApps = false })
}

private const val MAX_FOR_IDEAS = 6

/** Pola yang ditemukan dari riwayat; ketuk untuk membuka kebiasaannya. */
@Composable
private fun InsightsCard(insights: List<HabitInsight>, onOpen: (String) -> Unit) {
    IndexCard(TaskifyModule.Habits, tinted = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text("Wawasan", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        insights.forEach { i ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { onOpen(i.habitId) }.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    when (i.kind) {
                        InsightKind.Trend -> if (i.good == true) Icons.Outlined.ThumbUp else Icons.Outlined.Timeline
                        InsightKind.Weekday -> Icons.Outlined.DateRange
                        InsightKind.Mood -> Icons.Outlined.Mood
                        InsightKind.Link, InsightKind.NextDay -> Icons.Outlined.Link
                    },
                    contentDescription = null, modifier = Modifier.size(20.dp),
                    tint = if (i.good == false) MaterialTheme.colorScheme.error else TaskifyTheme.modules.accent(TaskifyModule.Habits),
                )
                Text(i.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text("Yang terjadi bersamaan belum tentu saling menyebabkan.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AccessCard() {
    val context = LocalContext.current
    IndexCard(TaskifyModule.Habits, tinted = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Text("Izinkan Akses penggunaan", style = MaterialTheme.typography.titleMedium)
        Text(
            "Dibutuhkan untuk menghitung sosmed, game, video, dan waktu layar. Tanpa izin ini kebiasaan tersebut tampil \"belum ada data\".",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = { DeviceAccess.open(context, DeviceAccess.usageSettings(context), Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) { Text("Buka Akses penggunaan") }
    }
}

@Composable
private fun HabitCard(p: HabitProgress, onToggle: (Boolean) -> Unit, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val h = p.habit
    val haptics = rememberHaptics()
    val missed = p.today.status == DayStatus.Missed
    IndexCard(TaskifyModule.Habits, onClick = onClick, onClickLabel = "Buka rincian", modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(h.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(h.metric.source, habitTarget(h), scheduleText(h.schedule)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (h.metric == HabitMetric.Manual && h.target <= 1 && h.goal == HabitGoal.AtLeast) {
                val done = p.today.status == DayStatus.Met
                Checkbox(done, onCheckedChange = { haptics.toggle(it); onToggle(it) }, modifier = Modifier.semantics { contentDescription = "Tandai ${h.name} selesai hari ini" })
            } else p.today.value?.let { Text(habitAmount(h, it), style = MaterialTheme.typography.titleLarge, color = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
        }
        if (h.target > 0 && p.today.value != null && h.metric != HabitMetric.Manual) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { (p.today.value!!.toFloat() / h.target).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                color = if (missed) MaterialTheme.colorScheme.error else TaskifyTheme.modules.accent(TaskifyModule.Habits), drawStopIndicator = {},
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                statusText(p) + if (p.streak > 1) " · beruntun ${streakText(p)}" else "",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                color = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val week = p.days.takeLast(7)
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.clearAndSetSemantics { contentDescription = "7 hari terakhir: ${week.count { it.status == DayStatus.Met }} tercapai" },
            ) { week.forEach { DayDot(it, 12.dp) } }
        }
    }
}

@Composable
internal fun dayColor(status: DayStatus): Color = when (status) {
    DayStatus.Met -> TaskifyTheme.modules.accent(TaskifyModule.Habits)
    DayStatus.Missed -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
    DayStatus.Pending -> TaskifyTheme.modules.accent(TaskifyModule.Habits).copy(alpha = 0.35f)
    DayStatus.Unknown, DayStatus.Rest -> MaterialTheme.colorScheme.surfaceContainerHighest
}

@Composable
internal fun DayDot(day: HabitDay, size: Dp) = Box(Modifier.size(size).clip(RoundedCornerShape(3.dp)).background(dayColor(day.status)))

internal fun statusLabel(day: HabitDay): String = when (day.status) {
    DayStatus.Met -> "tercapai"
    DayStatus.Missed -> "tidak tercapai"
    DayStatus.Pending -> "sedang berjalan"
    DayStatus.Unknown -> "tidak ada data"
    DayStatus.Rest -> "tidak dijadwalkan"
}
