package com.rosyidputrar.taskify.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.di.APP_SCOPE_QUALIFIER
import com.rosyidputrar.taskify.core.auth.LockManager
import com.rosyidputrar.taskify.core.data.DevicePrefs
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.notes.Note
import com.rosyidputrar.taskify.core.store.habits.HabitRepository
import com.rosyidputrar.taskify.core.store.notes.NoteRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** Pilihan untuk satu widget. [items] null = belum dimuat. [notice] mengganti daftarnya. */
data class WidgetChoices(val title: String, val items: List<Pair<String, String>>?, val notice: String? = null)

/**
 * Pengaturan widget Catatan dan satu Kebiasaan. Boleh dilewati saat memasang (widget memakai pilihan bawaan), dan
 * bisa dibuka lagi lewat "atur ulang" di launcher.
 */
class WidgetPickActivity : ComponentActivity() {
    private val notes: NoteRepository by inject()
    private val habits: HabitRepository by inject()
    private val lock: LockManager by inject()
    private val device: DevicePrefs by inject()
    private val prefs: WidgetPrefs by inject()
    private val appScope: CoroutineScope by inject(APP_SCOPE_QUALIFIER)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className
        val kind = listOf(WidgetKind.Note, WidgetKind.Habit).firstOrNull { it.receiver.name == provider }
        // Diekspor untuk launcher: hanya widget Taskify yang benar-benar ada yang dilayani.
        if (kind == null) { finish(); return }
        // Ditutup tanpa memilih = tetap dipasang dengan pilihan bawaan.
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        enableEdgeToEdge()
        val choices = choices(kind)
        setContent {
            TaskifyTheme(darkTheme = isSystemInDarkTheme()) {
                val state by choices.collectAsState(WidgetChoices(title(kind), null))
                WidgetPicker(state) { item ->
                    prefs.pick(id, item)
                    finish()
                }
            }
        }
    }

    /** Android 11 ke bawah tidak menggambar widget baru sebelum layar ini selesai, termasuk saat ditutup tanpa memilih. */
    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) appScope.launch { WidgetKind.Note.refresh(applicationContext); WidgetKind.Habit.refresh(applicationContext) }
    }

    private fun title(kind: WidgetKind) = if (kind == WidgetKind.Note) "Pilih catatan" else "Pilih kebiasaan"

    private fun choices(kind: WidgetKind): Flow<WidgetChoices> {
        val title = title(kind)
        fun notice(text: String) = flowOf(WidgetChoices(title, emptyList(), text))
        return when {
            device.dbOwner == null -> notice("Masuk ke Taskify dulu, lalu atur ulang widget ini.")
            // Layar ini terbuka tanpa PIN, jadi judulnya tidak boleh terlihat di sini.
            lock.state.value.config != null -> notice("Taskify terkunci PIN, jadi isinya tidak tampil di layar utama. Matikan PIN di Pengaturan bila ingin memilih.")
            kind == WidgetKind.Note -> notes.watchNotes().map { list -> WidgetChoices(title, noteItems(list), "Belum ada catatan yang bisa dipilih. Catatan terkunci tidak ditampilkan.".takeIf { list.none { n -> !n.locked } }) }
            else -> habits.watchHabits().map { list -> WidgetChoices(title, list.map { it.id to it.name }, "Belum ada kebiasaan.".takeIf { list.isEmpty() }) }
        }
    }

    private fun noteItems(list: List<Note>) = list.filter { !it.locked }.map { n -> n.id to ((WidgetMath.note(n) as? NoteData.Shown)?.title ?: "Catatan") }
}

@Composable
internal fun WidgetPicker(choices: WidgetChoices, onPick: (String) -> Unit) = Surface(Modifier.fillMaxSize()) {
    Column(Modifier.safeDrawingPadding().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(choices.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        when {
            choices.items == null -> Text("Memuat…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            choices.notice != null -> Text(choices.notice)
            else -> LazyColumn {
                items(choices.items, key = { it.first }) { (id, name) ->
                    Text(name, Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(id) }.heightIn(min = 48.dp).padding(vertical = 14.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2)
                }
            }
        }
    }
}
