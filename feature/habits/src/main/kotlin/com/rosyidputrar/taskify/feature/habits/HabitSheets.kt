package com.rosyidputrar.taskify.feature.habits

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.component.rememberHaptics
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.device.ui.AppIcon
import com.rosyidputrar.taskify.core.domain.habits.AppGroup
import com.rosyidputrar.taskify.core.domain.habits.DayStatus
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.domain.habits.HabitGoal
import com.rosyidputrar.taskify.core.domain.habits.HabitMath
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.habits.HabitProgress
import com.rosyidputrar.taskify.core.domain.habits.HabitInsights
import com.rosyidputrar.taskify.core.domain.habits.HabitSchedule
import com.rosyidputrar.taskify.core.domain.habits.HabitUnit
import com.rosyidputrar.taskify.core.domain.habits.LocalPattern
import com.rosyidputrar.taskify.core.domain.habits.TargetAdvice
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.habits.HabitDraft

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable () -> Unit) =
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { content() }

@Composable
private fun Muted(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

// ============================================================ rincian

@Composable
internal fun HabitDetailSheet(p: HabitProgress, actions: HabitsActions, pattern: suspend (Habit) -> LocalPattern?, onEdit: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) =
    Sheet(onDismiss) {
        // Dihitung ulang saat angka hari ini berubah.
        val local by produceState<LocalPattern?>(null, p.habit.id, p.habit.metric, p.today.value) { value = pattern(p.habit) }
        HabitDetail(p, actions, onEdit, onDelete, local)
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitDetail(p: HabitProgress, actions: HabitsActions, onEdit: () -> Unit, onDelete: () -> Unit, local: LocalPattern? = null) {
    val h = p.habit
    val today = p.today.day
    var selected by rememberSaveable(h.id) { mutableStateOf(today) }
    val day = p.days.firstOrNull { it.day == selected } ?: p.today
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(h.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Muted(listOfNotNull(h.metric.source, habitTarget(h), scheduleText(h.schedule)).joinToString(" · "))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat(p.strength?.toString() ?: "–", "Kekuatan")
            Stat(streakText(p), "Beruntun")
            Stat("${p.best} ${if (h.schedule.weekly) "minggu" else "hari"}", "Terbaik")
            Stat(p.rate30?.let { "$it%" } ?: "–", if (h.schedule.weekly) "5 minggu terakhir" else "30 hari terakhir")
        }
        local?.forecast?.takeIf { f -> h.goal == HabitGoal.AtMost && !p.today.manual && p.today.status != DayStatus.Rest && p.today.value?.let { f > it } == true }?.let { f ->
            Text(
                "Dengan pola biasanya, hari ini bisa sampai sekitar ${habitAmount(h, f)}" + if (f > h.target) ", melewati batas." else ", masih di bawah batas.",
                style = MaterialTheme.typography.bodyMedium, color = if (f > h.target) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
        }
        History(p, day.day) { selected = it }
        Text(
            Dates.relativeDayLabel(day.day, today) + ": " + (day.value?.let { habitAmount(h, it) + " · " + statusLabel(day) } ?: "tidak ada data") + if (day.manual) " (diisi manual)" else "",
            style = MaterialTheme.typography.titleSmall,
        )
        // Hasil otomatis bisa keliru ("tidak jadi olahraga" tetap memuat kata olahraga) → bisa dikoreksi.
        val step = when (h.metric.unit) { HabitUnit.Minutes -> 5; HabitUnit.Words -> 10; HabitUnit.Count -> 1 }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stepper(day.value ?: 0, step, HabitMath.MAX_TARGET, { habitAmount(h, it) }, "nilai") { actions.setManual(h.id, day.day, it) }
            Spacer(Modifier.weight(1f))
            if (day.manual) TextButton(onClick = { actions.setManual(h.id, day.day, null) }) { Text(if (h.metric == HabitMetric.Manual) "Kosongkan" else "Pakai otomatis") }
        }
        if (h.metric == HabitMetric.Doomscroll) Muted("Dihitung satu kali setiap menggulir sosmed 20 menit atau lebih tanpa jeda berarti, pada hari mulainya. Aplikasi video tidak ikut; pindahkan ke Sosmed di Kelompok aplikasi bila perlu.")
        if (!h.metric.usage && h.goal == HabitGoal.AtMost) Muted("Hari tanpa catatan dianggap tidak dilakukan, jadi tercapai.")
        if (h.metric == HabitMetric.Mention) Muted("Kata kunci: ${h.keywords.joinToString()}. Isi catatan dan jurnal yang terkunci tidak dibaca.")
        if (h.metric == HabitMetric.Learn) Muted("Gabungan Mode Fokus dan aplikasi belajar di HP. Waktu yang bertumpuk tidak dihitung dua kali.")
        if (h.metric == HabitMetric.Sleep) Muted("Jeda terpanjang tanpa HP antara pukul 20.00 dan 12.00. Hanya perkiraan: HP yang ditinggal tidak selalu berarti tidur.")
        if (h.metric == HabitMetric.Night) Muted("Pemakaian HP pukul 23.00–04.00, dicatat pada malam mulainya.")
        if (h.metric == HabitMetric.Words) Muted("Jurnal terkunci tidak bisa dihitung; harinya ditandai tidak ada data, kecuali jurnal lain hari itu sudah cukup.")
        HabitInsights.advice(p)?.let { a -> Advice(a) { actions.save(h.id, h.draft().copy(target = a.target)) } }
        local?.let { LocalDetail(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onEdit) { Text("Ubah") }
            TextButton(onDelete) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
        }
    }
}

internal fun Habit.draft() = HabitDraft(name, metric, goal, target, keywords, notify, schedule)

@Composable
private fun Advice(advice: TargetAdvice, onUse: () -> Unit) = Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text("Saran target", style = MaterialTheme.typography.titleSmall)
        Text(advice.reason, style = MaterialTheme.typography.bodyMedium)
        Muted("Riwayat ikut dinilai dengan target baru.")
        TextButton(onUse) { Text("Pakai target ini") }
    }
}

/** Jam rawan & aplikasi penyumbang; hanya dari data di HP ini. */
@Composable
private fun LocalDetail(p: LocalPattern) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (p.apps.isEmpty()) return@Column
    Text("Pola ${p.days} hari terakhir di HP ini", style = MaterialTheme.typography.titleSmall)
    fun clock(h: Int) = "%02d.00".format(h)
    p.peak?.let { Text("Paling banyak pukul ${clock(it.first)}–${clock(it.last)}", style = MaterialTheme.typography.bodyMedium) }
    val top = p.hours.max().coerceAtLeast(0.1)
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Habits)
    Row(Modifier.fillMaxWidth().height(56.dp).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        p.hours.forEach { v -> Box(Modifier.weight(1f).fillMaxHeight((v / top).toFloat().coerceIn(0.03f, 1f)).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)).background(accent)) }
    }
    Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.SpaceBetween) { listOf(0, 6, 12, 18, 24).forEach { Muted(clock((it + p.dayStartHour) % 24)) } }
    p.apps.forEach { a ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.semantics(mergeDescendants = true) {}) {
            AppIcon(a.pkg, a.label, size = 28.dp)
            Text(a.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Muted("${a.percent}% · ${a.minutesPerDay} m/hari")
        }
    }
}

@Composable
private fun Stat(value: String, label: String) = Column(Modifier.semantics(mergeDescendants = true) {}) {
    Text(value, style = MaterialTheme.typography.titleLarge)
    Muted(label)
}

private const val WEEKS = 5
private val CELL_GAP = 3.dp

/** Lima minggu terakhir, Senin di kiri; ketuk satu hari untuk melihat/mengoreksinya. */
@Composable
private fun History(p: HabitProgress, selected: String, onSelect: (String) -> Unit) {
    val today = p.today.day
    val start = Dates.addDays(today, -(Dates.weekdayOf(today) + 7L * (WEEKS - 1)))
    val days = p.days.associateBy { it.day }
    Column(verticalArrangement = Arrangement.spacedBy(CELL_GAP)) {
        Row(horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
            listOf("S", "S", "R", "K", "J", "S", "M").forEach { Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        repeat(WEEKS) { w ->
            Row(horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                repeat(7) { d ->
                    val date = Dates.addDays(start, w * 7L + d)
                    val day = days[date]
                    if (day == null) Spacer(Modifier.weight(1f).aspectRatio(1f)) else {
                        val shape = RoundedCornerShape(8.dp)
                        Box(
                            Modifier.weight(1f).aspectRatio(1f).clip(shape).background(dayColor(day.status))
                                .then(if (date == selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier)
                                .clickable(role = Role.Button) { onSelect(date) }
                                .semantics { contentDescription = Dates.format(date, "EEEE, d MMMM") + ", " + (day.value?.let { habitAmount(p.habit, it) + ", " } ?: "") + statusLabel(day) },
                            contentAlignment = Alignment.Center,
                        ) {
                            // Tercapai/tidak juga dibedakan bentuk, bukan warna saja.
                            when (day.status) {
                                DayStatus.Met -> Icon(Icons.Rounded.Check, null, tint = TaskifyTheme.modules.onAccent(TaskifyModule.Habits), modifier = Modifier.size(18.dp))
                                DayStatus.Missed -> Icon(Icons.Rounded.Close, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stepper(value: Int, step: Int, max: Int, label: (Int) -> String, what: String, min: Int = 0, onChange: (Int) -> Unit) {
    val haptics = rememberHaptics()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilledTonalIconButton(onClick = { haptics.tick(); onChange((value - step).coerceAtLeast(min)) }, enabled = value > min) { Icon(Icons.Rounded.Remove, contentDescription = "Kurangi $what") }
        Text(label(value), style = MaterialTheme.typography.titleMedium)
        FilledTonalIconButton(onClick = { haptics.tick(); onChange((value + step).coerceAtMost(max)) }, enabled = value < max) { Icon(Icons.Rounded.Add, contentDescription = "Tambah $what") }
    }
}

// ============================================================ editor

@Composable
internal fun HabitEditorSheet(habit: Habit?, onSave: (HabitDraft) -> Unit, onDismiss: () -> Unit) = Sheet(onDismiss) { HabitEditor(habit, onSave) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitEditor(habit: Habit?, onSave: (HabitDraft) -> Unit) {
    var name by rememberSaveable { mutableStateOf(habit?.name.orEmpty()) }
    var metric by rememberSaveable { mutableStateOf(habit?.metric ?: HabitMetric.Social) }
    var goal by rememberSaveable { mutableStateOf(habit?.goal ?: metric.defaultGoal) }
    var target by rememberSaveable { mutableIntStateOf(habit?.target ?: metric.defaultTarget) }
    var words by rememberSaveable { mutableStateOf(habit?.keywords.orEmpty().joinToString(", ")) }
    var notify by rememberSaveable { mutableStateOf(habit?.notify ?: true) }
    var weekdays by rememberSaveable { mutableIntStateOf(habit?.schedule?.weekdays ?: HabitSchedule.EVERY_DAY) }
    var perWeek by rememberSaveable { mutableIntStateOf(habit?.schedule?.perWeek ?: 0) }
    var pickDays by rememberSaveable { mutableStateOf(weekdays != HabitSchedule.EVERY_DAY && perWeek == 0) }
    // "Sekian kali seminggu" tidak berlaku untuk batas maksimal: hari lain jadi bebas tanpa batas.
    val schedule = when { perWeek > 0 && goal == HabitGoal.AtLeast -> HabitSchedule(perWeek = perWeek); pickDays -> HabitSchedule(weekdays); else -> HabitSchedule() }
    val keywords = HabitMath.parseKeywords(words)
    // "Minimal 0" selalu tercapai: tidak ada artinya.
    val valid = (metric != HabitMetric.Mention || keywords.isNotEmpty()) && (goal == HabitGoal.AtMost || target > 0) && schedule.weekdays != 0
    val draft = { HabitDraft(name.trim().ifEmpty { metric.label }, metric, goal, target, if (metric == HabitMetric.Mention) keywords else emptyList(), notify, schedule) }
    val preview = Habit("", "", metric, goal, target, createdDay = "")
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (habit == null) "Kebiasaan baru" else "Ubah kebiasaan", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        OutlinedTextField(
            name, { name = it.take(HabitMath.MAX_NAME) }, label = { Text("Nama") }, placeholder = { Text(metric.label) }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth(),
        )
        Text("Dihitung dari", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HabitMetric.entries.forEach { m ->
                FilterChip(selected = m == metric, onClick = { if (m != metric) { metric = m; goal = m.defaultGoal; target = m.defaultTarget } }, label = { Text(m.label) })
            }
        }
        Muted("Sumber: ${metric.source}")
        if (metric == HabitMetric.Mention) OutlinedTextField(
            words, { words = it.take(HabitMath.MAX_KEYWORDS) }, label = { Text("Kata kunci, pisahkan dengan koma") }, placeholder = { Text("olahraga, lari, gym") },
            supportingText = { Text("Dicari di jurnal, catatan, dan tugas yang selesai pada hari itu.") }, modifier = Modifier.fillMaxWidth(),
        )
        if (metric.goalChoice) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(goal == HabitGoal.AtLeast, onClick = { goal = HabitGoal.AtLeast; target = target.coerceAtLeast(1) }, label = { Text("Ingin dilakukan") })
            FilterChip(goal == HabitGoal.AtMost, onClick = { goal = HabitGoal.AtMost; target = 0 }, label = { Text("Ingin dikurangi") })
        }
        Text("Target per hari", style = MaterialTheme.typography.labelLarge)
        Stepper(target, metric.unit.step, HabitMath.MAX_TARGET, { habitTarget(preview.copy(target = it)) }, "target") { target = it }
        Text("Jadwal", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val weekly = perWeek > 0 && goal == HabitGoal.AtLeast
            FilterChip(!weekly && !pickDays, onClick = { perWeek = 0; pickDays = false; weekdays = HabitSchedule.EVERY_DAY }, label = { Text("Setiap hari") })
            FilterChip(!weekly && pickDays, onClick = { perWeek = 0; pickDays = true }, label = { Text("Hari tertentu") })
            if (goal == HabitGoal.AtLeast) FilterChip(weekly, onClick = { perWeek = 3; pickDays = false }, label = { Text("Beberapa kali seminggu") })
        }
        if (perWeek > 0 && goal == HabitGoal.AtLeast) Stepper(perWeek, 1, 6, { "$it hari seminggu" }, "hari per minggu", min = 1) { perWeek = it }
        else if (pickDays) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Senin", "Selasa", "Rabu", "Kamis", "Jumat", "Sabtu", "Minggu").forEachIndexed { i, d ->
                FilterChip(weekdays shr i and 1 == 1, onClick = { weekdays = weekdays xor (1 shl i) }, label = { Text(d) })
            }
        }
        if (metric.usage && goal == HabitGoal.AtMost) Row(
            Modifier.fillMaxWidth().toggleable(notify, role = Role.Switch, onValueChange = { notify = it }).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Beri tahu saat terlewati", style = MaterialTheme.typography.titleSmall)
                Muted("Paling banyak sekali sehari. Pemakaian dicek kira-kira tiap jam, jadi bisa terlambat.")
            }
            Switch(notify, onCheckedChange = null)
        }
        Button(onClick = { onSave(draft()) }, enabled = valid, modifier = Modifier.fillMaxWidth()) { Text("Simpan") }
    }
}

// ============================================================ kelompok aplikasi

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppGroupsSheet(apps: List<AppChoice>, actions: HabitsActions, onDismiss: () -> Unit) = Sheet(onDismiss) {
    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("Kelompok aplikasi", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Muted("Menentukan aplikasi mana yang dihitung sebagai sosmed, video, game, atau belajar. Daftar ini hanya ada di HP ini.")
        }
        items(apps, key = { it.pkg }) { app ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppIcon(app.pkg, app.label)
                Column {
                    Text(app.label, style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppGroup.entries.forEach { g -> FilterChip(app.group == g, onClick = { actions.setGroup(app.pkg, g) }, label = { Text(g.label) }) }
                    }
                }
            }
        }
        item { Spacer(Modifier.padding(bottom = 16.dp)) }
    }
}
