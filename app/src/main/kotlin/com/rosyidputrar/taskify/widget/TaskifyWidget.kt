package com.rosyidputrar.taskify.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.glance.GlanceId
import androidx.glance.LocalContext
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import com.rosyidputrar.taskify.R
import com.rosyidputrar.taskify.core.data.DevicePrefs
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.koin.core.context.GlobalContext

sealed interface WidgetState<out T> {
    data object SignedOut : WidgetState<Nothing>
    /** Gagal memuat. Dibedakan dari kosong: jangan meyakinkan pengguna bahwa harinya lapang. */
    data object Failed : WidgetState<Nothing>
    data class Ready<T>(val data: T) : WidgetState<T>
}

/** Galat menjadi [WidgetState.Failed]; widget tidak boleh hilang karena databasenya bermasalah. */
internal fun <T> Flow<T>.asWidgetState(): Flow<WidgetState<T>> = map<T, WidgetState<T>> { WidgetState.Ready(it) }.catch { e ->
    if (e is CancellationException) throw e
    Log.w("Taskify", "Widget gagal memuat", e)
    emit(WidgetState.Failed)
}

/** Menunggu masuk akun selama sesi widget masih hidup, supaya pesan "Belum masuk" tidak tertinggal sesudahnya. */
private fun <T> signedIn(ready: () -> Boolean, data: () -> Flow<T>): Flow<WidgetState<T>> = flow {
    if (!ready()) {
        emit(WidgetState.SignedOut)
        while (!ready()) delay(SIGN_IN_CHECK_MS)
    }
    emitAll(data().asWidgetState())
}
private const val SIGN_IN_CHECK_MS = 2_000L

/**
 * Dasar semua widget. Data DIIKUTI di dalam komposisi: selama sesi Glance hidup, `update` hanya menggambar ulang dan
 * tidak memanggil [provideGlance] lagi, jadi data yang dimuat sekali di luar akan tampil basi (mis. setelah dicentang).
 */
abstract class TaskifyWidget<T : Any>(private val module: TaskifyModule, private val label: String, private val bar: Boolean = false, private val pickable: Boolean = false) : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    protected abstract fun data(source: WidgetSource, widgetId: Int): Flow<T>
    @Composable abstract fun Content(data: T)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val widgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val koin = GlobalContext.getOrNull()
        val flow = if (koin == null) flowOf(WidgetState.SignedOut) else signedIn({ koin.get<DevicePrefs>().dbOwner != null }) { data(koin.get(), widgetId) }
        val first = flow.first()
        provideContent {
            val state by remember { flow }.collectAsState(first)
            val pick = if (pickable) WidgetIntents.pick(context, widgetId) else null
            CompositionLocalProvider(LocalWidgetPick provides pick) { Render(state) }
        }
    }

    @Composable
    fun Render(state: WidgetState<T>) = when (state) {
        is WidgetState.Ready -> Content(state.data)
        WidgetState.SignedOut -> Message("Belum masuk", "Ketuk untuk masuk ke Taskify.")
        WidgetState.Failed -> Message("Tidak bisa dimuat", "Ketuk untuk membuka Taskify.")
    }

    @Composable
    private fun Message(title: String, detail: String) {
        val open = WidgetIntents.app(LocalContext.current)
        if (bar) BarWidget(open) { Body("$title. $detail", lines = 2) } else IndexWidget(module, label, open) { Notice(title, detail) }
    }
}

/** Semua widget, untuk pembaruan dan pembersihan sekaligus. */
enum class WidgetKind(
    val receiver: Class<out TaskifyWidgetReceiver>, val create: () -> TaskifyWidget<*>, val label: Int, val description: Int, val preview: Int,
    /** Judul pemilih isi; null = widget ini tidak punya pilihan. */
    val pickTitle: String? = null,
) {
    Today(TodayWidgetReceiver::class.java, ::TodayWidget, R.string.widget_today_label, R.string.widget_today_description, R.drawable.widget_preview_today),
    Capture(CaptureWidgetReceiver::class.java, ::CaptureWidget, R.string.widget_capture_label, R.string.widget_capture_description, R.drawable.widget_preview_capture),
    Focus(FocusWidgetReceiver::class.java, ::FocusWidget, R.string.widget_focus_label, R.string.widget_focus_description, R.drawable.widget_preview_focus),
    Habits(HabitsWidgetReceiver::class.java, ::HabitsWidget, R.string.widget_habits_label, R.string.widget_habits_description, R.drawable.widget_preview_habits),
    Habit(HabitWidgetReceiver::class.java, ::HabitWidget, R.string.widget_habit_label, R.string.widget_habit_description, R.drawable.widget_preview_habit, "Pilih kebiasaan"),
    Finance(FinanceWidgetReceiver::class.java, ::FinanceWidget, R.string.widget_finance_label, R.string.widget_finance_description, R.drawable.widget_preview_finance, "Pilih anggaran"),
    Mood(MoodWidgetReceiver::class.java, ::MoodWidget, R.string.widget_mood_label, R.string.widget_mood_description, R.drawable.widget_preview_mood),
    Journal(JournalWidgetReceiver::class.java, ::JournalWidget, R.string.widget_journal_label, R.string.widget_journal_description, R.drawable.widget_preview_journal),
    Note(NoteWidgetReceiver::class.java, ::NoteWidget, R.string.widget_note_label, R.string.widget_note_description, R.drawable.widget_preview_note, "Pilih catatan"),
    ;

    fun ids(context: Context): List<Int> = runCatching { AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, receiver)).toList() }.getOrDefault(emptyList())
    fun installed(context: Context): Boolean = ids(context).isNotEmpty()
    suspend fun refresh(context: Context) { if (installed(context)) runCatching { create().updateAll(context) }.onFailure { if (it is CancellationException) throw it } }

    companion object { suspend fun refreshAll(context: Context) = entries.forEach { it.refresh(context) } }
}

abstract class TaskifyWidgetReceiver(final override val glanceAppWidget: GlanceAppWidget) : GlanceAppWidgetReceiver() {
    override fun onEnabled(context: Context) { super.onEnabled(context); WidgetUpdater.recheck() }
    override fun onDisabled(context: Context) { super.onDisabled(context); WidgetUpdater.recheck() }
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        GlobalContext.getOrNull()?.getOrNull<WidgetPrefs>()?.let { p -> appWidgetIds.forEach { p.pick(it, null) } }
    }
}
