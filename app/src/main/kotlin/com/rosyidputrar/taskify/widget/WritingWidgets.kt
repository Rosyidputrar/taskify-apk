package com.rosyidputrar.taskify.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import com.rosyidputrar.taskify.R
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.domain.files.EntityType
import com.rosyidputrar.taskify.core.domain.journal.moodLabel
import kotlinx.coroutines.flow.Flow

private val MOODS = listOf(R.drawable.ic_widget_mood_1, R.drawable.ic_widget_mood_2, R.drawable.ic_widget_mood_3, R.drawable.ic_widget_mood_4, R.drawable.ic_widget_mood_5)

/** Ketuk wajah untuk memulai jurnal hari ini dengan mood itu. */
class MoodWidget : TaskifyWidget<JournalData>(TaskifyModule.Journal, "Jurnal", bar = true) {
    override fun data(source: WidgetSource, widgetId: Int): Flow<JournalData> = source.journal()

    @Composable
    override fun Content(data: JournalData) {
        val context = LocalContext.current
        BarWidget(WidgetIntents.journal(context, null)) {
            Box(GlanceModifier.defaultWeight(), contentAlignment = Alignment.CenterStart) { Ink("Harimu?", 18f, WidgetColors.ink) }
            MOODS.forEachIndexed { i, icon ->
                Box(
                    GlanceModifier.width(42.dp).fillMaxHeight().clickable(WidgetIntents.journal(context, i + 1)).semantics { contentDescription = "Mood ${moodLabel(i + 1)}" },
                    contentAlignment = Alignment.Center,
                ) { Glyph(icon, 32.dp, WidgetColors.of(TaskifyModule.Journal)) }
            }
        }
    }
}

/** Runtutan jurnal. Wajahnya hiasan: terlalu rapat untuk diketuk satu per satu, jadi seluruh kartu membuka jurnal. */
class JournalWidget : TaskifyWidget<JournalData>(TaskifyModule.Journal, "Jurnal") {
    override fun data(source: WidgetSource, widgetId: Int): Flow<JournalData> = source.journal()

    @Composable
    override fun Content(data: JournalData) {
        val width = LocalSize.current.width.value - 36
        val accent = WidgetColors.of(TaskifyModule.Journal)
        IndexWidget(TaskifyModule.Journal, "Jurnal", WidgetIntents.journal(LocalContext.current, null)) {
            if (data.writtenToday) { Ink("Sudah ditulis", 18f, WidgetColors.ink, maxWidth = width.dp); Small("Tambah cerita lain?") }
            else { Ink("Bagaimana", 18f, WidgetColors.ink); Ink("harimu?", 18f, WidgetColors.ink) }
            Spacer(GlanceModifier.defaultWeight())
            Row(GlanceModifier.fillMaxWidth()) {
                MOODS.forEach { Box(GlanceModifier.defaultWeight(), contentAlignment = Alignment.CenterStart) { Glyph(it, 22.dp, accent) } }
            }
            Spacer(GlanceModifier.height(6.dp))
            Small(if (data.streak > 0) "Runtut ${data.streak} hari" else "Mulai runtutan baru")
        }
    }
}

/** Satu catatan pilihan; belum dipilih = catatan tersemat terakhir. */
class NoteWidget : TaskifyWidget<NoteData>(TaskifyModule.Notes, "Catatan", pickable = true) {
    override fun data(source: WidgetSource, widgetId: Int): Flow<NoteData> = source.note(widgetId)

    @Composable
    override fun Content(data: NoteData) {
        val context = LocalContext.current
        val size = LocalSize.current
        val open = if (data is NoteData.Shown) WidgetIntents.entity(context, EntityType.Note, data.id) else WidgetIntents.module(context, TaskifyModule.Notes)
        IndexWidget(TaskifyModule.Notes, "Catatan", open) {
            when (data) {
                NoteData.Locked -> Notice("Catatan tersembunyi", "Taskify terkunci PIN.", R.drawable.ic_widget_lock, TaskifyModule.Notes)
                is NoteData.Missing -> if (data.gone) Notice("Catatan tidak tersedia", "Dihapus atau dikunci. Ketuk ikon di atas untuk memilih lagi.", module = TaskifyModule.Notes)
                else Notice("Belum ada catatan", "Ketuk untuk menulis di Taskify.", module = TaskifyModule.Notes)
                is NoteData.Shown -> {
                    Ink(data.title, 18f, WidgetColors.ink, maxWidth = (size.width.value - 36).dp)
                    Spacer(GlanceModifier.height(4.dp))
                    Body(data.text, color = WidgetColors.soft, lines = ((size.height.value - 82) / 19).toInt().coerceIn(1, 14))
                }
            }
        }
    }
}

class MoodWidgetReceiver : TaskifyWidgetReceiver(MoodWidget())
class JournalWidgetReceiver : TaskifyWidgetReceiver(JournalWidget())
class NoteWidgetReceiver : TaskifyWidgetReceiver(NoteWidget())
