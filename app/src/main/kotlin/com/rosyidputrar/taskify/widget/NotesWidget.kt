package com.rosyidputrar.taskify.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.rosyidputrar.taskify.MainActivity
import com.rosyidputrar.taskify.core.auth.LockManager
import com.rosyidputrar.taskify.core.data.DevicePrefs
import com.rosyidputrar.taskify.core.domain.notes.Note
import com.rosyidputrar.taskify.core.domain.text.Markdown
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.notes.NoteRepository
import kotlinx.coroutines.flow.first
import org.koin.core.context.GlobalContext

/** Isi widget yang sudah diputuskan (tanpa membaca database di dalam komposisi). */
sealed interface NotesWidgetState {
    data object SignedOut : NotesWidgetState

    /** PIN aktif: judul catatan tidak ditampilkan di layar utama. */
    data class Locked(
        val count: Int,
    ) : NotesWidgetState

    data class Ready(
        val notes: List<Note>,
    ) : NotesWidgetState

    /** Gagal memuat (bukan "tidak ada catatan"): jangan meyakinkan pengguna bahwa tidak ada catatan. */
    data object Error : NotesWidgetState
}

/** Judul baris: judul catatan, atau baris pertama isi bila tanpa judul. */
internal fun noteDisplayTitle(note: Note): String =
    note.title?.takeIf { it.isNotBlank() }
        // plainLines (bukan plainExcerpt): excerpt menggabungkan semua baris jadi satu
        // kalimat, sehingga "baris pertama" tidak ada — widget akan menampilkan isi penuh.
        ?: Markdown
            .plainLines(note.content)
            .lineSequence()
            .firstOrNull()
            ?.takeIf { it.isNotBlank() }
        ?: "Catatan tanpa judul"

/**
 * Putuskan state widget dari hasil muat: galat dibedakan dari kosong. Dipisah supaya bisa
 * diuji tanpa Koin/database.
 */
internal fun resolveNotesWidgetState(
    result: Result<List<Note>>,
    locked: Boolean,
): NotesWidgetState {
    val notes = result.getOrNull() ?: return NotesWidgetState.Error
    return if (locked) NotesWidgetState.Locked(notes.size) else NotesWidgetState.Ready(notes)
}

/**
 * Widget "Catatan" (Fase 4, MIUI Notes: widget daftar catatan): 6 catatan terbaru, ketuk untuk
 * membuka, tombol "+ Baru" membuat catatan di tanggal hari ini. Bila kunci PIN aktif, hanya
 * jumlahnya yang tampil — isi tetap di balik PIN.
 */
class NotesWidget : GlanceAppWidget() {
    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        val state = load()
        provideContent { GlanceTheme { Content(context, state) } }
    }

    private suspend fun load(): NotesWidgetState {
        val koin = GlobalContext.getOrNull() ?: return NotesWidgetState.SignedOut
        if (koin.get<DevicePrefs>().dbOwner == null) return NotesWidgetState.SignedOut
        val result =
            runCatching {
                koin
                    .get<NoteRepository>()
                    .watchNotes()
                    .first()
                    .take(6)
            }
        return resolveNotesWidgetState(
            result,
            koin
                .get<LockManager>()
                .state.value.config != null,
        )
    }

    @Composable
    private fun Content(
        context: Context,
        state: NotesWidgetState,
    ) {
        val open = Intent(context, MainActivity::class.java)
        val newNote = Intent(Intent.ACTION_VIEW, Uri.parse("taskify://note?date=${Dates.today()}"), context, MainActivity::class.java)
        Column(
            GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.widgetBackground)
                .cornerRadius(20.dp)
                .padding(14.dp),
        ) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight().clickable(actionStartActivity(open))) {
                    Text("Catatan", style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp, color = GlanceTheme.colors.onSurface))
                    Text("Terbaru", style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onSurfaceVariant))
                }
                Box(
                    GlanceModifier
                        .background(
                            GlanceTheme.colors.primary,
                        ).cornerRadius(16.dp)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .clickable(actionStartActivity(newNote)),
                ) {
                    Text(
                        "+ Baru",
                        style = TextStyle(color = GlanceTheme.colors.onPrimary, fontWeight = FontWeight.Medium, fontSize = 13.sp),
                    )
                }
            }
            Spacer(GlanceModifier.height(8.dp))
            when (state) {
                NotesWidgetState.SignedOut -> Message("Masuk ke Taskify untuk melihat catatan.", open)
                NotesWidgetState.Error -> Message("Tidak dapat memuat catatan. Ketuk untuk membuka aplikasi.", open)
                is NotesWidgetState.Locked ->
                    Message(
                        if (state.count ==
                            0
                        ) {
                            "Tidak ada catatan. Taskify terkunci PIN."
                        } else {
                            "${state.count} catatan · buka Taskify untuk melihat (terkunci PIN)."
                        },
                        open,
                    )
                is NotesWidgetState.Ready ->
                    if (state.notes.isEmpty()) {
                        Message("Belum ada catatan.", open)
                    } else {
                        LazyColumn {
                            items(state.notes, itemId = { it.id.hashCode().toLong() }) { n -> NoteLine(context, n) }
                        }
                    }
            }
        }
    }

    @Composable
    private fun Message(
        text: String,
        open: Intent,
    ) {
        Text(
            text,
            style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurfaceVariant),
            modifier = GlanceModifier.fillMaxWidth().clickable(actionStartActivity(open)),
        )
    }

    @Composable
    private fun NoteLine(
        context: Context,
        note: Note,
    ) {
        val openNote = Intent(Intent.ACTION_VIEW, Uri.parse("taskify://note/${note.id}"), context, MainActivity::class.java)
        Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(GlanceModifier.defaultWeight().clickable(actionStartActivity(openNote))) {
                Text(noteDisplayTitle(note), maxLines = 1, style = TextStyle(fontSize = 14.sp, color = GlanceTheme.colors.onSurface))
                val meta =
                    listOfNotNull(
                        note.noteDate?.let { Dates.format(it, "d MMM yyyy") },
                        if (note.pinned) "Disematkan" else null,
                    ).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.onSurfaceVariant))
            }
        }
    }

    companion object {
        suspend fun refresh(context: Context) = runCatching { NotesWidget().updateAll(context) }
    }
}

class NotesWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NotesWidget()

    // Sama seperti TodayWidgetReceiver: keberadaan widget menentukan apakah WidgetUpdater
    // perlu mengamati database.
    override fun onUpdate(
        context: Context,
        appWidgetManager: android.appwidget.AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WidgetPresence.refresh(context)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetPresence.refresh(context)
    }

    override fun onDeleted(
        context: Context,
        appWidgetIds: IntArray,
    ) {
        super.onDeleted(context, appWidgetIds)
        WidgetPresence.refresh(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetPresence.refresh(context)
    }
}
