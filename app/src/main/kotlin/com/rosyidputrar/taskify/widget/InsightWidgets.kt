package com.rosyidputrar.taskify.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import com.rosyidputrar.taskify.R
import com.rosyidputrar.taskify.core.common.Rupiah
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.store.habits.HabitRepository
import kotlinx.coroutines.flow.Flow
import org.koin.core.context.GlobalContext

private const val HABITS = "Kebiasaan"
private const val FINANCE = "Keuangan"

@Composable
private fun EmptyHabits(data: HabitsData) =
    if (data.gone) Notice("Kebiasaan sudah dihapus", "Ketuk ikon di atas untuk memilih lagi", module = TaskifyModule.Habits)
    else if (data.locked) Notice("${data.met} dari ${data.total} tercapai", "Buka Taskify untuk melihatnya", R.drawable.ic_widget_lock, TaskifyModule.Habits)
    else Notice("Belum ada kebiasaan", "Ketuk untuk membuat", module = TaskifyModule.Habits)

/** Minggu berjalan (Senin–Minggu) tiap kebiasaan. */
class HabitsWidget : TaskifyWidget<HabitsData>(TaskifyModule.Habits, HABITS) {
    override fun data(source: WidgetSource, widgetId: Int): Flow<HabitsData> = source.habits()

    @Composable
    override fun Content(data: HabitsData) {
        val size = LocalSize.current
        IndexWidget(TaskifyModule.Habits, HABITS, WidgetIntents.module(LocalContext.current, TaskifyModule.Habits)) {
            if (data.rows.isEmpty()) EmptyHabits(data)
            else Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                data.rows.take(((size.height.value - 54) / ROW).toInt().coerceIn(1, 8)).forEach { HabitLine(it, week = size.width >= 250.dp) }
            }
        }
    }

    @Composable
    private fun HabitLine(row: HabitRow, week: Boolean) {
        val accent = WidgetColors.of(TaskifyModule.Habits)
        val unit = if (row.weekly) "minggu" else "hari"
        // Kebiasaan otomatis dihitung dari aktivitas, jadi hanya yang manual yang bisa diketuk.
        val tick = if (row.manual) GlanceModifier.clickable(tickAction(row)).semantics { contentDescription = tickLabel(row) }
        else GlanceModifier.semantics { contentDescription = "${row.name}, runtut ${row.streak} $unit" }
        Row(GlanceModifier.fillMaxWidth().height(ROW.dp), verticalAlignment = Alignment.CenterVertically) {
            Body(row.name, GlanceModifier.defaultWeight(), strong = true)
            Row(tick.height(ROW.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (week) row.week.forEach { Cell(it, accent) } else Cell(if (row.doneToday) HabitCell.Met else HabitCell.Today, accent)
                Box(GlanceModifier.width(32.dp), contentAlignment = Alignment.CenterEnd) { Ink("${row.streak}", 19f, accent) }
            }
        }
    }

    @Composable
    private fun Cell(cell: HabitCell, accent: androidx.glance.unit.ColorProvider) = Box(GlanceModifier.size(21.dp), contentAlignment = Alignment.Center) {
        val (shape, color) = when (cell) {
            HabitCell.Met -> R.drawable.widget_cell to accent
            HabitCell.Missed -> R.drawable.widget_cell to WidgetColors.line
            HabitCell.Today -> R.drawable.widget_cell_today to accent
            HabitCell.Empty -> R.drawable.widget_cell_empty to WidgetColors.line
        }
        Spacer(GlanceModifier.size(17.dp).shape(shape, color))
    }

    private companion object { const val ROW = 36f }
}

/** Satu kebiasaan pilihan; ikon di pojoknya membuka pemilih. */
class HabitWidget : TaskifyWidget<HabitsData>(TaskifyModule.Habits, HABITS, pickable = true) {
    override fun data(source: WidgetSource, widgetId: Int): Flow<HabitsData> = source.habit(widgetId)

    @Composable
    override fun Content(data: HabitsData) {
        val accent = WidgetColors.of(TaskifyModule.Habits)
        val size = LocalSize.current
        IndexWidget(TaskifyModule.Habits, HABITS, WidgetIntents.module(LocalContext.current, TaskifyModule.Habits)) {
            val row = data.rows.firstOrNull()
            if (row == null) EmptyHabits(data) else {
                Body(row.name, strong = true)
                // Pendek: tombol lebar tidak muat, diganti centang bulat di samping angkanya.
                val short = size.height < 140.dp
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Ink("${row.streak}", if (short) 30f else 42f, accent, spacing = -0.02f)
                    Spacer(GlanceModifier.width(6.dp))
                    Small(if (short && row.manual) "" else if (row.weekly) "minggu" else "hari", GlanceModifier.defaultWeight())
                    if (short && row.manual) Box(
                        GlanceModifier.size(40.dp).shape(R.drawable.widget_circle, if (row.doneToday) WidgetColors.panel else accent).clickable(tickAction(row)).semantics { contentDescription = tickLabel(row) },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(R.drawable.ic_widget_check, 20.dp, if (row.doneToday) WidgetColors.ink else WidgetColors.onAccent) }
                }
                Spacer(GlanceModifier.defaultWeight())
                if (short) Unit else if (row.manual) Row(
                    GlanceModifier.fillMaxWidth().height(36.dp).shape(R.drawable.widget_pill, if (row.doneToday) WidgetColors.panel else accent)
                        .clickable(tickAction(row)).semantics { contentDescription = tickLabel(row) },
                    verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val on = if (row.doneToday) WidgetColors.ink else WidgetColors.onAccent
                    Glyph(R.drawable.ic_widget_check, 16.dp, on); Spacer(GlanceModifier.width(6.dp))
                    Small(if (row.doneToday) "Selesai" else "Centang", color = on)
                } else Small(if (row.doneToday) "Tercapai hari ini" else "Belum tercapai hari ini")
            }
        }
    }
}

private val HABIT_ID = ActionParameters.Key<String>("habit_id")
private val HABIT_DAY = ActionParameters.Key<String>("habit_day")
private fun tickAction(row: HabitRow) = actionRunCallback<TickHabitAction>(actionParametersOf(HABIT_ID to row.id, HABIT_DAY to row.day))
private fun tickLabel(row: HabitRow) = if (row.doneToday) "Batalkan centang ${row.name}" else "Centang ${row.name}, runtut ${row.streak} ${if (row.weekly) "minggu" else "hari"}"

/** Centang kebiasaan manual; ketuk lagi untuk membatalkan salah sentuh. */
class TickHabitAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[HABIT_ID] ?: return
        val day = parameters[HABIT_DAY] ?: return
        val repo = GlobalContext.getOrNull()?.getOrNull<HabitRepository>() ?: return
        runCatching {
            // Kebiasaannya bisa sudah dihapus atau targetnya diubah sejak widget digambar.
            val habit = repo.habits().firstOrNull { it.id == id && it.metric == HabitMetric.Manual } ?: return@runCatching
            val done = repo.entries(day).any { it.habitId == id && it.day == day && it.device == com.rosyidputrar.taskify.core.domain.habits.HabitEntry.MANUAL && it.value >= habit.target }
            repo.setManual(id, day, if (done) null else habit.target)
        }
        WidgetKind.Habits.refresh(context); WidgetKind.Habit.refresh(context)
        WidgetSync.now(context)
    }
}

/** Sisa anggaran bulan ini. Ketuk nominalnya untuk menyembunyikan atau menampilkannya. */
class FinanceWidget : TaskifyWidget<FinanceData>(TaskifyModule.Finance, FINANCE, pickable = true) {
    override fun data(source: WidgetSource, widgetId: Int): Flow<FinanceData> = source.finance(widgetId)

    @Composable
    override fun Content(data: FinanceData) {
        val width = LocalSize.current.width.value - 36
        val short = LocalSize.current.height < 140.dp
        val left = data.left
        val over = left != null && left < 0
        val shown = if (left == null) data.spent else kotlin.math.abs(left)
        IndexWidget(TaskifyModule.Finance, FINANCE, WidgetIntents.module(LocalContext.current, TaskifyModule.Finance)) {
            // Selama PIN aktif nominal selalu tersembunyi, jadi tidak ada yang bisa ditukar.
            val toggle = if (data.locked) GlanceModifier else GlanceModifier.clickable(actionRunCallback<ToggleAmountAction>())
            Column(toggle.fillMaxWidth()) {
                val name = data.name ?: "anggaran"
                Small(if (left == null) "Keluar bulan ini" else if (over) "Lewat $name" else "Sisa $name")
                Ink(if (data.hidden) "Rp •••" else "Rp${Rupiah.compact(shown)}", if (short) 24f else 28f, if (over) WidgetColors.error else WidgetColors.ink, maxWidth = width.dp, shrink = true)
            }
            Spacer(GlanceModifier.defaultWeight())
            val percent = data.percent
            if (percent != null) {
                Meter(width.dp, percent / 100f, if (over) WidgetColors.error else WidgetColors.of(TaskifyModule.Finance))
                if (!short) {
                    Spacer(GlanceModifier.height(6.dp))
                    Small(if (data.hidden) "$percent% terpakai" else "Rp${Rupiah.compact(data.spent)} dari Rp${Rupiah.compact(data.budget!!)}")
                }
            } else Small("Belum ada anggaran", lines = 2)
        }
    }
}

class ToggleAmountAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val prefs = GlobalContext.getOrNull()?.getOrNull<WidgetPrefs>() ?: return
        prefs.hideAmount = !prefs.hideAmount
        WidgetKind.Finance.refresh(context)
    }
}

class HabitsWidgetReceiver : TaskifyWidgetReceiver(HabitsWidget())
class HabitWidgetReceiver : TaskifyWidgetReceiver(HabitWidget())
class FinanceWidgetReceiver : TaskifyWidgetReceiver(FinanceWidget())
