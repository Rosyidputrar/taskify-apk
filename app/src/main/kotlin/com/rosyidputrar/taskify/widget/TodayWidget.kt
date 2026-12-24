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
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import com.rosyidputrar.taskify.MainActivity
import com.rosyidputrar.taskify.R
import com.rosyidputrar.taskify.core.common.Rupiah
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.domain.files.EntityType
import com.rosyidputrar.taskify.core.domain.tasks.Task
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.tasks.TaskRepository
import com.rosyidputrar.taskify.di.APP_SCOPE_QUALIFIER
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

/** Tanggal besar + tugas yang bisa dicentang. Ditinggikan: minggu berjalan dan tagihan terdekat ikut tampil. */
class TodayWidget : TaskifyWidget<TodayData>(TaskifyModule.Home, LABEL) {
    override fun data(source: WidgetSource, widgetId: Int): Flow<TodayData> = source.today()

    @Composable
    override fun Content(data: TodayData) {
        val context = LocalContext.current
        val size = LocalSize.current
        val tall = size.height >= 250.dp && size.width >= 230.dp
        IndexWidget(TaskifyModule.Home, LABEL, WidgetIntents.app(context)) { if (tall) Tall(data, size.height.value) else Short(data, size.width.value, size.height.value) }
    }

    @Composable
    private fun Short(data: TodayData, width: Float, height: Float) = Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        val accent = WidgetColors.of(TaskifyModule.Home)
        Column(verticalAlignment = Alignment.CenterVertically) {
            // Pendek: tiga baris tidak muat, jadi nama hari mengalah pada jumlah tugas.
            val short = height < 140
            if (!short) Body(Dates.format(data.today, "EEEE"), strong = true)
            Ink(Dates.format(data.today, "d"), if (short) 34f else 58f, accent, spacing = -0.02f)
            Small(if (short || width < 230) "${WidgetMath.count(data.count)} tugas" else Dates.format(data.today, "MMMM"))
        }
        if (width >= 230) {
            Spacer(GlanceModifier.width(16.dp)); HairLine(); Spacer(GlanceModifier.width(14.dp))
            Column(GlanceModifier.defaultWeight().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) { Tasks(data, ((height - 54) / ROW).toInt().coerceIn(1, 4)) }
        }
    }

    @Composable
    private fun androidx.glance.layout.ColumnScope.Tall(data: TodayData, height: Float) {
        val context = LocalContext.current
        val accent = WidgetColors.of(TaskifyModule.Home)
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Ink(Dates.format(data.today, "d"), 54f, accent, spacing = -0.02f)
            Spacer(GlanceModifier.width(12.dp))
            Column(GlanceModifier.defaultWeight()) {
                Ink(Dates.format(data.today, "EEEE"), 18f, WidgetColors.ink)
                Small("${Dates.format(data.today, "MMMM")} · ${WidgetMath.count(data.count)} tugas")
            }
            RoundButton(R.drawable.ic_widget_add, "Tangkap", accent, WidgetIntents.action(context, MainActivity.ACTION_CAPTURE))
        }
        Spacer(GlanceModifier.height(8.dp))
        Row(GlanceModifier.fillMaxWidth()) {
            val monday = WidgetMath.monday(data.today)
            for (i in 0L..6L) WeekDay(Dates.addDays(monday, i), data, GlanceModifier.defaultWeight())
        }
        Spacer(GlanceModifier.height(8.dp))
        // Kepala, tanggal, minggu, dan tagihan menempati sekitar 210dp; sisanya untuk tugas.
        Column(GlanceModifier.fillMaxWidth().defaultWeight()) { Tasks(data, ((height - if (data.bill != null) 222 else 172) / ROW).toInt().coerceIn(1, 9)) }
        data.bill?.let { bill ->
            Row(
                GlanceModifier.fillMaxWidth().shape(R.drawable.widget_panel, WidgetColors.panel).padding(horizontal = 14.dp, vertical = 9.dp).clickable(WidgetIntents.module(context, TaskifyModule.Finance)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Small("${bill.title} · ${WidgetMath.dayLabel(bill.day, data.today).lowercase()}", GlanceModifier.defaultWeight(), WidgetColors.ink)
                Body(Rupiah.format(bill.amount), color = WidgetColors.of(TaskifyModule.Finance), strong = true)
            }
        }
    }

    @Composable
    private fun WeekDay(day: String, data: TodayData, modifier: GlanceModifier) {
        val now = day == data.today
        val busy = day in data.busyDays
        val color = if (now) WidgetColors.onAccent else WidgetColors.ink
        Column(
            (if (now) modifier.shape(R.drawable.widget_panel, WidgetColors.of(TaskifyModule.Home)) else modifier).padding(vertical = 5.dp)
                .semantics { contentDescription = Dates.format(day, "EEEE d MMMM") + if (busy) ", ada tugas" else "" },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Small(Dates.format(day, "EEE"), color = if (now) WidgetColors.onAccent else WidgetColors.soft)
            Ink(Dates.format(day, "d"), 18f, color)
            Box(GlanceModifier.size(4.dp)) { if (busy) Spacer(GlanceModifier.size(4.dp).shape(R.drawable.widget_circle, if (now) WidgetColors.onAccent else WidgetColors.of(TaskifyModule.Tasks))) }
        }
    }

    @Composable
    private fun Tasks(data: TodayData, space: Int) {
        if (data.undo != null) UndoLine(data.undo)
        val room = if (data.undo != null) space - 1 else space
        when {
            data.undo != null && room < 1 -> Unit
            data.locked && data.count == 0 -> Notice("Tidak ada tugas mendesak", "Taskify terkunci PIN.", R.drawable.ic_widget_lock)
            data.locked -> Notice("${WidgetMath.count(data.count)} tugas menunggu", "Buka Taskify untuk melihatnya", R.drawable.ic_widget_lock)
            data.tasks.isEmpty() -> Column(GlanceModifier.clickable(WidgetIntents.action(LocalContext.current, MainActivity.ACTION_NEW_TASK))) {
                Ink("Hari ini lapang", 18f, WidgetColors.ink)
                Small("Ketuk untuk menambah tugas")
            }
            else -> {
                // Baris terakhir dipakai untuk "+n lagi" bila tidak semuanya muat.
                val shown = if (data.tasks.size > room && room > 1) room - 1 else room
                data.tasks.take(shown).forEach { TaskLine(it, data.today) }
                val rest = data.count - shown
                if (rest > 0 && room > 1) Small("+${WidgetMath.count(rest)} lagi", GlanceModifier.padding(start = 34.dp, top = 2.dp))
            }
        }
    }

    /** Tampil beberapa detik setelah mencentang, untuk salah sentuh. */
    @Composable
    private fun UndoLine(title: String) = Row(GlanceModifier.fillMaxWidth().height(ROW.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(GlanceModifier.width(34.dp), contentAlignment = Alignment.CenterStart) { Glyph(R.drawable.ic_widget_check, 20.dp, WidgetColors.of(TaskifyModule.Finance)) }
        Body(title, GlanceModifier.defaultWeight(), WidgetColors.soft)
        Box(GlanceModifier.height(ROW.dp).padding(start = 10.dp).clickable(actionRunCallback<UndoTaskAction>()), contentAlignment = Alignment.CenterEnd) {
            Small("Urungkan", color = WidgetColors.of(TaskifyModule.Home))
        }
    }

    @Composable
    private fun TaskLine(task: Task, today: String) {
        val context = LocalContext.current
        val late = task.dueDate?.let { it < today } == true
        Row(GlanceModifier.fillMaxWidth().height(ROW.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                GlanceModifier.width(34.dp).height(ROW.dp).clickable(actionRunCallback<CompleteTaskAction>(actionParametersOf(TASK_ID to task.id))).semantics { contentDescription = "Selesaikan ${task.title}" },
                contentAlignment = Alignment.CenterStart,
            ) { Spacer(GlanceModifier.size(22.dp).shape(R.drawable.widget_check, WidgetColors.of(TaskifyModule.Tasks))) }
            Row(GlanceModifier.defaultWeight().height(ROW.dp).clickable(WidgetIntents.entity(context, EntityType.Task, task.id)), verticalAlignment = Alignment.CenterVertically) {
                Body(task.title, GlanceModifier.defaultWeight(), strong = true)
                val meta = if (late) "Terlambat" else task.dueTime?.take(5)?.replace(':', '.')
                if (meta != null) Small(meta, GlanceModifier.padding(start = 8.dp), if (late) WidgetColors.error else WidgetColors.soft)
            }
        }
    }

    companion object {
        private const val LABEL = "Hari ini"
        private const val ROW = 36f
        val TASK_ID = ActionParameters.Key<String>("task_id")
    }
}

/** Centang dari widget = selesaikan tugas (berulang → kejadian berikutnya dibuat seperti di aplikasi). */
class CompleteTaskAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[TodayWidget.TASK_ID] ?: return
        val koin = GlobalContext.getOrNull() ?: return
        val repo = koin.get<TaskRepository>()
        runCatching {
            // Widget bisa tertinggal: tugas yang sudah selesai di perangkat lain tidak boleh terbuka lagi.
            val task = repo.get(id)?.takeIf { !it.isDone && it.deletedAt == null } ?: return@runCatching
            val undo = repo.toggle(task).undo ?: return@runCatching
            val done = WidgetUndo.Done(task.title, undo)
            val last = koin.get<WidgetUndo>().last
            last.value = done
            koin.get<CoroutineScope>(APP_SCOPE_QUALIFIER).launch { delay(UNDO_MS); last.compareAndSet(done, null) }
        }
        WidgetKind.Today.refresh(context)
        WidgetSync.now(context)
    }

    private companion object { const val UNDO_MS = 10_000L }
}

class UndoTaskAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val last = GlobalContext.getOrNull()?.getOrNull<WidgetUndo>()?.last ?: return
        val done = last.value
        if (done != null && last.compareAndSet(done, null)) runCatching { done.undo() }
        WidgetKind.Today.refresh(context)
        WidgetSync.now(context)
    }
}

class TodayWidgetReceiver : TaskifyWidgetReceiver(TodayWidget())
