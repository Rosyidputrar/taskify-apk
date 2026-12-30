package com.rosyidputrar.taskify.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.component.IndexCard
import com.rosyidputrar.taskify.core.designsystem.component.rememberHaptics
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.device.NowPlaying
import com.rosyidputrar.taskify.core.device.NowPlayingControls

/** Musik dari aplikasi lain; hanya ada selama sesinya hidup, jadi bukan bagian susunan Beranda. */
@Composable
fun NowPlayingCard(now: NowPlaying, controls: NowPlayingControls, onOpenInTaskify: () -> Unit, modifier: Modifier = Modifier) {
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Music)
    val haptics = rememberHaptics()
    IndexCard(TaskifyModule.Music, modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp), contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(9.dp)).background(accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                val art = now.art
                if (art == null) Icon(Icons.Rounded.MusicNote, null, tint = accent)
                else Image(art.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text((if (now.playing) "DIPUTAR DI " else "DIJEDA DI ") + now.label.uppercase(), style = TaskifyTextStyles.indexLabel, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(now.track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (now.track.artist.isNotBlank()) {
                    Text(now.track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onOpenInTaskify, contentPadding = PaddingValues(0.dp)) { Text("Buka di Taskify") }
            Spacer(Modifier.weight(1f))
            if (now.canPrevious) IconButton(onClick = { haptics.tick(); controls.previous() }) { Icon(Icons.Rounded.SkipPrevious, "Lagu sebelumnya") }
            IconButton(onClick = { haptics.tick(); controls.togglePlay() }) {
                if (now.playing) Icon(Icons.Rounded.Pause, "Jeda") else Icon(Icons.Rounded.PlayArrow, "Putar")
            }
            if (now.canNext) IconButton(onClick = { haptics.tick(); controls.next() }) { Icon(Icons.Rounded.SkipNext, "Lagu berikutnya") }
        }
    }
}
