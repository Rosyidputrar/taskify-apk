package com.rosyidputrar.taskify.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.di.APP_SCOPE_QUALIFIER
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Memilih isi widget Catatan, Satu kebiasaan, atau Keuangan. Dibuka dari ikon di pojok widget, dari Pengaturan › Widget,
 * atau oleh launcher saat memasang.
 */
class WidgetPickActivity : ComponentActivity() {
    private val source: WidgetSource by inject()
    private val prefs: WidgetPrefs by inject()
    private val appScope: CoroutineScope by inject(APP_SCOPE_QUALIFIER)
    private var kind: WidgetKind? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className
        // Diekspor untuk launcher: hanya widget Taskify yang benar-benar ada yang dilayani.
        val target = WidgetKind.entries.firstOrNull { it.pickTitle != null && it.receiver.name == provider }
        if (target == null) { finish(); return }
        kind = target
        // Ditutup tanpa memilih = tetap dipasang dengan pilihan bawaan.
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        enableEdgeToEdge()
        setContent {
            TaskifyTheme(darkTheme = isSystemInDarkTheme()) {
                val choices by remember { source.choices(target) }.collectAsState(WidgetChoices(null))
                Surface(Modifier.fillMaxSize()) {
                    WidgetPicker(target.pickTitle.orEmpty(), choices, prefs.picked(id), Modifier.safeDrawingPadding().padding(horizontal = 20.dp, vertical = 16.dp)) { item ->
                        prefs.pick(id, item.ifEmpty { null })
                        finish()
                    }
                }
            }
        }
    }

    /** Android 11 ke bawah tidak menggambar widget baru sebelum layar ini selesai, termasuk saat ditutup tanpa memilih. */
    override fun onDestroy() {
        super.onDestroy()
        val done = kind ?: return
        if (isFinishing) appScope.launch { done.refresh(applicationContext) }
    }
}

/** @param current id yang sedang dipakai; null = bawaan. */
@Composable
internal fun WidgetPicker(title: String, choices: WidgetChoices, current: String?, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        val items = choices.items
        when {
            items == null -> Text("Memuat…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            choices.notice != null -> Text(choices.notice)
            else -> {
                if (items.size > SEARCH_FROM) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Cari") }, singleLine = true)
                val shown = remember(items, query) { query.trim().let { q -> if (q.isEmpty()) items else items.filter { it.first.isNotEmpty() && it.second.contains(q, ignoreCase = true) } } }
                if (shown.isEmpty()) Text("Tidak ada yang cocok.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn {
                    items(shown, key = { it.first }) { (id, name) ->
                        val selected = id == current.orEmpty()
                        Row(
                            Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { onPick(id) }.heightIn(min = 52.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected, onClick = null)
                            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

private const val SEARCH_FROM = 8
