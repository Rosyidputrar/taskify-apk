package com.rosyidputrar.taskify.ui.settings.widgets

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.component.Messenger
import com.rosyidputrar.taskify.ui.placeholder.BackButton
import com.rosyidputrar.taskify.core.designsystem.component.ModuleHeader
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.ui.settings.SettingsSection
import com.rosyidputrar.taskify.widget.WidgetChoices
import com.rosyidputrar.taskify.widget.WidgetIntents
import com.rosyidputrar.taskify.widget.WidgetKind
import com.rosyidputrar.taskify.widget.WidgetPicker
import com.rosyidputrar.taskify.widget.WidgetPin
import com.rosyidputrar.taskify.widget.WidgetPrefs
import com.rosyidputrar.taskify.widget.WidgetSource
import com.rosyidputrar.taskify.widget.WidgetUpdater
import org.koin.compose.koinInject

/** Satu widget yang sudah di layar utama. [content] = isi pilihannya. */
data class PlacedWidget(val id: Int, val content: String?)

/** Pasang widget dari dalam aplikasi dan ganti isi widget yang sudah terpasang. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetsScreen(contentPadding: PaddingValues, onBack: () -> Unit, source: WidgetSource = koinInject(), prefs: WidgetPrefs = koinInject(), messenger: Messenger = koinInject()) {
    val context = LocalContext.current
    val changes by prefs.changes.collectAsState()
    val installed by WidgetUpdater.installed.collectAsState()
    var picking by remember { mutableStateOf<WidgetKind?>(null) }
    // Tidak ada kabar balik kalau launcher diam saja (umum di Xiaomi), jadi petunjuknya selalu ada di bawah daftar.
    fun pin(kind: WidgetKind, item: String?) {
        if (!WidgetPin.request(context, kind, item)) messenger.show("Launcher ini tidak mengizinkan pemasangan dari aplikasi. Pasang lewat menu Widget di layar utama.")
    }
    val placed = WidgetKind.entries.associateWith { kind ->
        val choices by remember(kind) { if (kind.pickTitle == null) kotlinx.coroutines.flow.flowOf(WidgetChoices(null)) else source.choices(kind) }.collectAsState(WidgetChoices(null))
        remember(choices, changes, installed) {
            kind.ids(context).map { id -> PlacedWidget(id, choices.items?.let { list -> prefs.picked(id)?.let { p -> list.firstOrNull { it.first == p }?.second ?: "Pilihan lama sudah tidak ada" } ?: "Otomatis" }) }
        }
    }
    WidgetsContent(
        contentPadding, placed, WidgetPin.supported(context), onBack,
        onAdd = { if (it.pickTitle != null) picking = it else pin(it, null) },
        onChange = { context.startActivity(WidgetIntents.pickIntent(context, it)) },
        onAppInfo = { openAppInfo(context) },
    )
    picking?.let { kind ->
        val choices by remember(kind) { source.choices(kind) }.collectAsState(WidgetChoices(null))
        ModalBottomSheet(onDismissRequest = { picking = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            WidgetPicker(kind.pickTitle.orEmpty(), choices, current = null, Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) { item -> picking = null; pin(kind, item) }
        }
    }
}

@Composable
fun WidgetsContent(
    contentPadding: PaddingValues, placed: Map<WidgetKind, List<PlacedWidget>>, canPin: Boolean, onBack: () -> Unit,
    onAdd: (WidgetKind) -> Unit, onChange: (Int) -> Unit, onAppInfo: () -> Unit,
) = LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(20.dp)) {
    item(key = "header") { ModuleHeader(TaskifyModule.Settings, title = "Widget", subtitle = "Taskify di layar utama HP", navigation = { BackButton(onBack) }) }
    if (!canPin) item(key = "manual") {
        SettingsSection("Cara memasang") { Text("Launcher HP ini tidak mendukung pemasangan dari aplikasi. Tekan lama layar utama, buka Widget, lalu cari Taskify.") }
    }
    items(WidgetKind.entries, key = { it.name }) { kind ->
        val label = stringResource(kind.label).removePrefix("Taskify · ")
        SettingsSection(label) {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Image(painterResource(kind.preview), contentDescription = null, Modifier.fillMaxWidth().padding(12.dp).heightIn(max = 130.dp), contentScale = ContentScale.Inside)
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(kind.description), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val mine = placed[kind].orEmpty()
            if (kind.pickTitle != null) mine.forEach { w ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(w.content ?: "Sudah terpasang", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { onChange(w.id) }) { Text("Ganti isi") }
                }
            } else if (mine.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text("Sudah terpasang", style = MaterialTheme.typography.titleSmall) }
            if (canPin) {
                Spacer(Modifier.height(10.dp))
                if (mine.isEmpty()) Button(onClick = { onAdd(kind) }) { Text("Pasang $label") } else OutlinedButton(onClick = { onAdd(kind) }) { Text("Pasang lagi") }
            }
        }
    }
    item(key = "help") {
        SettingsSection("Kalau tidak berhasil") {
            Text("Setelah menekan Pasang tidak muncul apa-apa? Di Xiaomi, izinkan Pintasan layar utama di Info aplikasi › Izin lainnya, lalu coba lagi. Bisa juga tekan lama layar utama › Widget › Taskify.")
            Spacer(Modifier.height(8.dp))
            Text("Data widget disinkronkan sekitar tiap 30 menit selagi Taskify tertutup. Kalau sering terlambat, nyalakan Mulai otomatis dan matikan penghemat baterai untuk Taskify.")
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onAppInfo) { Text("Buka info aplikasi") }
        }
    }
}

private fun openAppInfo(context: Context) {
    runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
