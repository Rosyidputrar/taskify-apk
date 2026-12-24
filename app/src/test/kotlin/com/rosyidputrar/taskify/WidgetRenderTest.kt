package com.rosyidputrar.taskify

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.view.children
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.domain.focus.FocusRun
import com.rosyidputrar.taskify.core.domain.tasks.Task
import com.rosyidputrar.taskify.core.domain.tasks.TaskStatus
import com.rosyidputrar.taskify.widget.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.roundToInt
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Menggambar tiap widget lewat RemoteViews sungguhan, sama seperti yang diterima launcher. */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi", application = Application::class)
class WidgetRenderTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val today = "2026-12-24"

    private fun task(id: String, title: String, due: String = today, time: String? = null) = Task(
        id = id, userId = "u", listId = null, parentId = null, seriesId = null, title = title, notes = null, status = TaskStatus.Todo, priority = 0,
        dueDate = due, dueTime = time, remindAt = null, rrule = null, completedAt = null, position = 0.0, createdAt = "", updatedAt = "", deletedAt = null,
    )
    private val tasks = listOf(task("1", "Kirim laporan", "2026-12-23"), task("2", "Bayar internet", time = "09:00:00"), task("3", "Beli kado untuk Ibu", time = "16:30:00"))
    private val day = TodayData(today, false, 3, tasks, setOf("2026-12-21", "2026-12-23", today, "2026-12-26"), BillDue("Listrik", 350_000, "2026-12-25"))
    private val met = HabitCell.Met; private val miss = HabitCell.Missed; private val now = HabitCell.Today; private val none = HabitCell.Empty
    private val habits = HabitsData(false, listOf(
        HabitRow("a", "Minum air", listOf(met, met, met, now, none, none, none), 12, false, true, false, today),
        HabitRow("b", "Batas sosmed", listOf(met, miss, met, now, none, none, none), 4, false, false, false, today),
        HabitRow("c", "Tulis jurnal", listOf(met, met, met, met, none, none, none), 8, false, false, true, today),
    ), 1, 3)
    private val t0 = 1_766_500_000_000L
    private val run = FocusRun.start("t", "Rahasia", t0)

    private fun <T : Any> draw(widget: TaskifyWidget<T>, state: WidgetState<T>, w: Int, h: Int, name: String, pick: Boolean = false): View {
        val density = context.resources.displayMetrics.density
        val views = runBlocking { GlanceRemoteViews().compose(context, DpSize(w.dp, h.dp)) { androidx.compose.runtime.CompositionLocalProvider(LocalWidgetPick provides if (pick) WidgetIntents.pick(context, 1) else null) { widget.Render(state) } } }.remoteViews
        val host = FrameLayout(context)
        host.addView(views.apply(context, host))
        val (pw, ph) = (w * density).roundToInt() to (h * density).roundToInt()
        repeat(2) { host.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY)); host.layout(0, 0, pw, ph) }
        val bitmap = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888); host.draw(Canvas(bitmap))
        File("build/outputs/widgets").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return host
    }
    private fun View.all(): List<View> = listOf(this) + ((this as? ViewGroup)?.children?.flatMap { it.all() } ?: emptySequence())
    /** Teks yang tampil atau dibacakan pembaca layar. */
    private fun View.words() = all().filter { it.visibility == View.VISIBLE }.flatMap { listOfNotNull((it as? TextView)?.text?.toString(), it.contentDescription?.toString()) }.joinToString("|")
    private fun <T : Any> ready(data: T) = WidgetState.Ready(data)

    private fun drawAll(suffix: String) {
        draw(TodayWidget(), ready(day), 356, 172, "today$suffix"); draw(TodayWidget(), ready(day), 356, 356, "today_tall$suffix")
        draw(CaptureWidget(), ready(Unit), 356, 72, "capture$suffix"); draw(FocusWidget(), ready(FocusData(run, t0 + 7 * 60_000, 25)), 170, 172, "focus$suffix")
        draw(HabitsWidget(), ready(habits), 356, 172, "habits$suffix"); draw(HabitWidget(), ready(habits.copy(rows = habits.rows.take(1))), 170, 172, "habit$suffix")
        draw(FinanceWidget(), ready(FinanceData(false, false, 2_800_000, 4_000_000)), 170, 172, "finance$suffix")
        draw(MoodWidget(), ready(JournalData(8, false)), 356, 72, "mood$suffix"); draw(JournalWidget(), ready(JournalData(8, false)), 170, 172, "journal$suffix")
        draw(NoteWidget(), ready(NoteData.Shown("n", "Belanja Natal", "Cokelat, kertas kado, lampu hias, dan kartu ucapan untuk keluarga di rumah")), 170, 172, "note$suffix")
    }
    @Test fun light() = drawAll("")
    @Test @Config(qualifiers = "w411dp-h891dp-night-xhdpi") fun dark() = drawAll("_dark")

    @Test fun smallAndLongContentStaysUsable() {
        val many = day.copy(count = 9, tasks = List(9) { task("$it", "Tugas dengan judul yang sangat panjang sekali nomor $it", time = "10:00:00") })
        assertTrue("9 tugas" in draw(TodayWidget(), ready(many), 260, 110, "x_today_small").words())
        draw(TodayWidget(), ready(many), 180, 110, "x_today_narrow"); draw(TodayWidget(), ready(many), 356, 356, "x_today_many")
        draw(CaptureWidget(), ready(Unit), 200, 56, "x_capture_narrow"); draw(HabitsWidget(), ready(habits), 200, 110, "x_habits_small")
        draw(FocusWidget(), ready(FocusData(null, t0, 25)), 120, 116, "x_focus_small"); draw(FocusWidget(), ready(FocusData(run.pause(t0 + 60_000), t0 + 90_000, 25)), 170, 172, "x_focus_paused")
        assertTrue("Rp250 jt" in draw(FinanceWidget(), ready(FinanceData(false, false, 1_250_000_000, 1_000_000_000)), 130, 120, "x_finance_over").words()); draw(FinanceWidget(), ready(FinanceData(false, false, 850_000, null)), 170, 172, "x_finance_none")
        draw(HabitWidget(), ready(habits.copy(rows = listOf(habits.rows[0].copy(doneToday = true)))), 170, 172, "x_habit_done")
    }

    @Test fun lockedAndSpecialStates() {
        val locked = draw(TodayWidget(), ready(day.copy(locked = true, tasks = emptyList(), bill = null)), 356, 172, "x_today_locked").words()
        assertTrue("3 tugas menunggu" in locked); assertFalse("Kirim laporan" in locked)
        val money = draw(FinanceWidget(), ready(FinanceData(true, true, 2_800_000, 4_000_000)), 170, 172, "x_finance_hidden").words()
        assertTrue("70% terpakai" in money); assertFalse("2,8" in money || "1,2" in money || "4 jt" in money)
        draw(TodayWidget(), ready(day.copy(count = 0, tasks = emptyList())), 356, 172, "x_today_empty"); draw(HabitsWidget(), ready(HabitsData(true, emptyList(), 2, 3)), 356, 172, "x_habits_locked")
        draw(NoteWidget(), ready(NoteData.Locked), 170, 172, "x_note_locked"); draw(NoteWidget(), ready(NoteData.Missing(true)), 170, 172, "x_note_missing")
        for (w in WidgetKind.entries.map { it.create() }) for (s in listOf(WidgetState.SignedOut, WidgetState.Failed)) assertTrue("Ketuk untuk" in draw(w, s, 356, 172, "x_state").words())
    }

    @Test fun choosingAndUndoAreReachable() {
        assertTrue("Pilih isi widget" in draw(NoteWidget(), ready(NoteData.Shown("n", "Belanja Natal", "Cokelat")), 170, 172, "x_pick_note", pick = true).words())
        draw(HabitWidget(), ready(habits.copy(rows = habits.rows.take(1))), 130, 120, "x_pick_habit_small", pick = true)
        assertTrue("dihapus" in draw(HabitWidget(), ready(HabitsData(false, emptyList(), 0, 2, gone = true)), 170, 172, "x_pick_habit_gone", pick = true).words())
        assertTrue("Sisa Makan" in draw(FinanceWidget(), ready(FinanceData(false, false, 900_000, 1_000_000, "Makan")), 170, 172, "x_pick_finance", pick = true).words())
        assertTrue("Urungkan" in draw(TodayWidget(), ready(day.copy(tasks = tasks.drop(1), count = 2, undo = "Kirim laporan")), 356, 172, "x_pick_undo").words())
    }

    @Test fun everythingTappableIsNamed() {
        assertTrue("Selesaikan Bayar internet" in draw(TodayWidget(), ready(day), 356, 172, "today").words())
        val capture = draw(CaptureWidget(), ready(Unit), 356, 72, "capture").words(); for (n in listOf("Scan struk", "Jurnal baru", "Tugas baru")) assertTrue(n in capture, n)
        val focus = draw(FocusWidget(), ready(FocusData(run, t0, 25)), 170, 172, "x_f").words(); assertTrue("Jeda" in focus); assertFalse("Rahasia" in focus)
        assertTrue("Centang Minum air" in draw(HabitsWidget(), ready(habits), 356, 172, "habits").words())
        assertTrue("Mood" in draw(MoodWidget(), ready(JournalData(0, false)), 356, 72, "mood").words())
    }
}
