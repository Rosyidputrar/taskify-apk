package com.rosyidputrar.taskify.widget

import android.content.Context
import android.os.SystemClock
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.layout.wrapContentSize
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import com.rosyidputrar.taskify.MainActivity
import com.rosyidputrar.taskify.R
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.focus.FocusController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.koin.core.context.GlobalContext

/** Tulis cepat, scan struk, jurnal, dan tugas baru. Tidak menampilkan data apa pun. */
class CaptureWidget : TaskifyWidget<Unit>(TaskifyModule.Home, "Tangkap", bar = true) {
    override fun data(source: WidgetSource, widgetId: Int): Flow<Unit> = flowOf(Unit)

    @Composable
    override fun Content(data: Unit) {
        val context = LocalContext.current
        // Sempit: tulisan dan tombol jurnal mengalah supaya tombol lain tetap 48dp.
        val narrow = LocalSize.current.width < 250.dp
        BarWidget(WidgetIntents.action(context, MainActivity.ACTION_CAPTURE)) {
            Glyph(R.drawable.ic_widget_write, 22.dp, WidgetColors.of(TaskifyModule.Home), if (narrow) "Tulis apa saja" else null)
            Spacer(GlanceModifier.width(8.dp))
            Body(if (narrow) "" else "Tulis apa saja", GlanceModifier.defaultWeight(), WidgetColors.soft)
            RoundButton(R.drawable.ic_tile_receipt, "Scan struk", WidgetColors.of(TaskifyModule.Finance), WidgetIntents.action(context, MainActivity.ACTION_SCAN_RECEIPT))
            Spacer(GlanceModifier.width(8.dp))
            if (!narrow) {
                RoundButton(R.drawable.ic_widget_journal, "Jurnal baru", WidgetColors.of(TaskifyModule.Journal), WidgetIntents.journal(context, null))
                Spacer(GlanceModifier.width(8.dp))
            }
            RoundButton(R.drawable.ic_widget_tasks, "Tugas baru", WidgetColors.of(TaskifyModule.Tasks), WidgetIntents.action(context, MainActivity.ACTION_NEW_TASK))
        }
    }
}

/** Mode Fokus. Judul tugasnya tidak ditampilkan, jadi aman walau PIN aktif. */
class FocusWidget : TaskifyWidget<FocusData>(TaskifyModule.Tasks, "Fokus") {
    override fun data(source: WidgetSource, widgetId: Int): Flow<FocusData> = source.focus()

    @Composable
    override fun Content(data: FocusData) {
        val context = LocalContext.current
        val size = LocalSize.current
        val run = data.run
        val accent = WidgetColors.of(TaskifyModule.Tasks)
        // Fase yang habis dilanjutkan alarmnya; sampai itu terjadi tampilkan 00.00, bukan angka minus.
        val left = run?.remaining(data.now) ?: 0L
        IndexWidget(TaskifyModule.Tasks, run?.let { WidgetMath.phaseName(it.phase) } ?: "Fokus", WidgetIntents.action(context, MainActivity.ACTION_FOCUS)) {
            Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val ring = minOf(size.width.value - 40, size.height.value - 50).coerceIn(64f, 160f).dp
                Ring(ring, 8.dp, 1f, WidgetColors.panel)
                if (run != null) Ring(ring, 8.dp, 1f - run.progress(data.now), accent)
                val digits = ring.value * 0.235f
                val action = when { run == null -> "Mulai fokus"; run.isPaused -> "Lanjutkan"; else -> "Jeda" }
                Column(
                    GlanceModifier.size(ring).clickable(actionRunCallback<ToggleFocusAction>()).semantics { contentDescription = action },
                    verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (run != null && !run.isPaused && left > 0) Countdown(left, digits) else Ink(WidgetMath.clock(if (run == null) data.focusMinutes * 60_000L else left), digits, WidgetColors.ink)
                    if (ring >= 90.dp) Glyph(if (run == null || run.isPaused) R.drawable.ic_focus_play else R.drawable.ic_focus_pause, 22.dp, accent)
                }
            }
        }
    }

    /** Detiknya dihitung launcher, jadi widget tidak perlu diperbarui tiap detik. */
    @Composable
    private fun Countdown(leftMs: Long, sizeDp: Float) {
        val views = RemoteViews(LocalContext.current.packageName, R.layout.widget_countdown).apply {
            setChronometer(R.id.widget_countdown, SystemClock.elapsedRealtime() + leftMs, null, true)
            setTextViewTextSize(R.id.widget_countdown, TypedValue.COMPLEX_UNIT_DIP, sizeDp)
            setChronometerCountDown(R.id.widget_countdown, true)
        }
        AndroidRemoteViews(views, GlanceModifier.wrapContentSize())
    }
}

class ToggleFocusAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val focus = GlobalContext.getOrNull()?.getOrNull<FocusController>() ?: return
        val run = focus.run.value
        when { run == null -> focus.start(null, null); run.isPaused -> focus.resume(); else -> focus.pause() }
        WidgetKind.Focus.refresh(context)
    }
}

class CaptureWidgetReceiver : TaskifyWidgetReceiver(CaptureWidget())
class FocusWidgetReceiver : TaskifyWidgetReceiver(FocusWidget())
