package com.rosyidputrar.taskify.feature.wellbeing

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.component.IndexCard
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.device.ui.AppIcon
import com.rosyidputrar.taskify.core.domain.device.ListenPlay
import com.rosyidputrar.taskify.core.domain.device.UsageMath
import com.rosyidputrar.taskify.core.domain.device.formatClockTime
import com.rosyidputrar.taskify.core.domain.device.formatDuration
import com.rosyidputrar.taskify.core.domain.time.Dates
import kotlin.math.abs

private val cardModifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)

@Composable
private fun CardLabel(text: String) =
    Text(text, style = TaskifyTextStyles.indexLabel, color = TaskifyTheme.modules.accent(TaskifyModule.Wellbeing))

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)

/** Jeda HP terpanjang semalam. Sengaja tidak disebut "tidur": yang diketahui hanya kapan HP tidak dipakai. */
@Composable
internal fun RestCard(state: WellbeingUiState) {
    if (state.range == WbRange.Day) {
        val rest = state.rests[state.day] ?: return
        IndexCard(TaskifyModule.Wellbeing, modifier = cardModifier) {
            CardLabel("ISTIRAHAT DARI HP")
            Text(formatDuration(rest.last - rest.first), style = MaterialTheme.typography.titleLarge)
            Hint("${formatClockTime(rest.first)}–${formatClockTime(rest.last)}" + (state.usualRest?.let { " · biasanya ${formatDuration(it)}" } ?: ""))
        }
    } else {
        val nights = state.weekDays.mapNotNull { state.rests[it] }
        if (nights.isEmpty()) return
        IndexCard(TaskifyModule.Wellbeing, modifier = cardModifier) {
            CardLabel("ISTIRAHAT DARI HP")
            Text(formatDuration(nights.sumOf { it.last - it.first } / nights.size), style = MaterialTheme.typography.titleLarge)
            Hint("rata-rata per malam · ${nights.size} dari 7 malam terukur")
        }
    }
}

/** Musik dari semua aplikasi, termasuk saat layar mati. Tidak dijumlahkan ke waktu layar. */
@Composable
internal fun ListeningCard(state: WellbeingUiState, onOpen: () -> Unit, onOpenNotifications: () -> Unit) {
    if (!state.settings.listening) return
    val s = state.listening
    val week = state.range == WbRange.Week
    val label = when {
        week -> "MENDENGARKAN · 7 HARI"
        state.day == state.today -> "MENDENGARKAN HARI INI"
        else -> "MENDENGARKAN · " + Dates.relativeDayLabel(state.day, state.today).uppercase()
    }
    if (s.ms <= 0) {
        IndexCard(TaskifyModule.Wellbeing, modifier = cardModifier) {
            CardLabel(label)
            if (state.mediaAccess) {
                Hint("Belum ada musik yang tercatat. Pencatatan dimulai sejak fitur ini terpasang.", Modifier.padding(top = 4.dp))
            } else {
                Hint("Musik dari ArchiveTune, Spotify, dan pemutar lain bisa dihitung setelah Akses notifikasi dinyalakan.", Modifier.padding(top = 4.dp))
                TextButton(onClick = onOpenNotifications, contentPadding = PaddingValues(0.dp)) { Text("Nyalakan di Notifikasi") }
            }
        }
        return
    }
    IndexCard(TaskifyModule.Wellbeing, onClick = onOpen, onClickLabel = "Lihat lagu", modifier = cardModifier) {
        CardLabel(label)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(formatDuration(s.ms), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            Text("${s.plays} lagu", style = MaterialTheme.typography.titleMedium)
        }
        if (!week) state.listeningAverage7?.let { avg ->
            val diff = s.ms - avg
            Hint(
                when {
                    abs(diff) < 60_000 -> "sama dengan rata-rata 7 hari"
                    diff > 0 -> "↑ ${formatDuration(diff)} dari rata-rata 7 hari"
                    else -> "↓ ${formatDuration(-diff)} dari rata-rata 7 hari"
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        s.songs.firstOrNull()?.let { top ->
            Line("Paling sering", listOfNotNull(top.name, top.sample.track.artist.ifBlank { null }, "${top.plays}×").joinToString(" · "))
        }
        if (week) s.artists.firstOrNull()?.let { Line("Artis teratas", "${it.name} · ${it.plays}×") }
        // Spasi tak terputus: nama aplikasi dan lamanya tidak boleh terpisah baris.
        Line("Lewat", s.apps.take(2).joinToString(" · ") { "${it.label} ${formatDuration(it.ms)}".replace(' ', '\u00A0') })
        if (s.offMs >= 60_000) Line("Layar mati", formatDuration(s.offMs))
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(min = 104.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

/** Hari: semua lagu per jam. Minggu: peringkat lagu dan artis. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ListeningSheet(state: WellbeingUiState, onOpenSong: (ListenPlay) -> Unit, onDismiss: () -> Unit) {
    val s = state.listening
    val window = UsageMath.window(state.day, state.settings.dayStartHour)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            item(key = "title") {
                Text("Yang kamu dengarkan", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                Hint("${formatDuration(s.ms)} · ${s.plays} lagu. Ketuk lagu untuk membukanya di Musik Taskify.", Modifier.padding(bottom = 8.dp))
            }
            if (state.range == WbRange.Day) {
                state.listens.filter { it.start in window }.sortedByDescending { it.start }.groupBy { (it.start - window.first) / UsageMath.HOUR }.forEach { (slot, plays) ->
                    item(key = "h$slot") { SheetLabel(formatClockTime(window.first + slot * UsageMath.HOUR)) }
                    items(plays, key = { it.id }) { SongRow(it, it.track.title, it.track.artist, formatDuration(it.listenedMs), onOpenSong) }
                }
            } else {
                item(key = "songs") { SheetLabel("LAGU TERATAS") }
                items(s.songs.take(TOP), key = { "s-" + it.sample.id }) { SongRow(it.sample, it.name, it.sample.track.artist, "${it.plays}×", onOpenSong) }
                if (s.artists.isNotEmpty()) item(key = "artists") { SheetLabel("ARTIS TERATAS") }
                items(s.artists.take(TOP), key = { "a-" + it.name.lowercase() }) { a ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(a.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("${a.plays}× · ${formatDuration(a.ms)}", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetLabel(text: String) =
    Text(text, style = TaskifyTextStyles.indexLabel, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))

@Composable
private fun SongRow(play: ListenPlay, title: String, artist: String, trailing: String, onOpen: (ListenPlay) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Buka di Musik") { onOpen(play) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(play.pkg, play.label, size = 28.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (artist.isNotBlank()) Text(artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(trailing, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp))
    }
}

private const val TOP = 10
