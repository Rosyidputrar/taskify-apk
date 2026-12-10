package com.rosyidputrar.taskify.feature.vps

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.vps.VpsHealth

/**
 * Tiruan visual widget 4×2 (Glance tidak bisa dirender di Robolectric). Ukuran dan padding
 * mengikuti `NotesWidget`: radius 20dp, padding 14dp, tiga bar tipis, satu titik status.
 */
@Composable
fun VpsWidgetPreview(
    host: String = "vps-jakarta",
    age: String = "2 mnt lalu",
    cpu: Float = 0.12f,
    mem: Float = 0.48f,
    disk: Float = 0.39f,
    modifier: Modifier = Modifier,
) {
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Server)
    Surface(
        modifier.width(320.dp).height(152.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(Modifier.fillMaxSize().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Server", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.weight(1f))
                StatusDot(VpsHealth.Online, size = 7.dp)
                Spacer(Modifier.width(5.dp))
                Text("online", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                "$host · $age",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Spacer(Modifier.height(10.dp))
            WidgetBar("CPU", cpu, accent, "12%")
            Spacer(Modifier.height(7.dp))
            WidgetBar("MEM", mem, accent, "48%")
            Spacer(Modifier.height(7.dp))
            WidgetBar("DSK", disk, accent, "39%")
        }
    }
}

@Composable
private fun WidgetBar(label: String, fraction: Float, color: androidx.compose.ui.graphics.Color, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(30.dp))
        MetricBar(fraction, color, Modifier.weight(1f), height = 4.dp)
        Spacer(Modifier.width(8.dp))
        Text(value, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.width(34.dp))
    }
}
