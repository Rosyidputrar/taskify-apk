package com.rosyidputrar.taskify.feature.vps

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.vps.VpsHealth
import kotlin.math.roundToInt

/**
 * Tiruan visual widget 4×2 (Glance tidak bisa dirender di Robolectric). Radius, padding, dan
 * ketebalan bar mengikuti `NotesWidget`: 20dp, 14dp, 4dp.
 *
 * Anggaran tinggi nyata: bingkai 152dp − padding 2×14dp = **124dp** isi. Judul 19dp + tiga baris
 * 12dp = 55dp tetap; sisanya dibagi bobot, jadi widget tetap seimbang pada tinggi 110–155dp.
 * Versi pertama memakai baris subjudul terpisah dan baris ketiga terpotong; karena itu nama host
 * pindah ke baris judul.
 */
@Composable
fun VpsWidgetPreview(
    host: String = "vps-jakarta",
    age: String = "12 dtk",
    cpu: Float = 0.12f,
    mem: Float = 0.48f,
    disk: Float = 0.39f,
    modifier: Modifier = Modifier,
) {
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Server)
    Surface(
        modifier = modifier.width(320.dp).height(152.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(Modifier.fillMaxSize().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    TaskifyModule.Server.icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    host,
                    fontSize = 15.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                StatusDot(VpsHealth.Online, size = 6.dp)
                Spacer(Modifier.width(4.dp))
                Text(
                    age,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Jarak memakai bobot, bukan tinggi tetap: launcher memberi tinggi berbeda-beda
            // (4×2 berkisar 110–155dp), dan baris tidak boleh menggantung di atas atau terpotong.
            Spacer(Modifier.weight(0.5f))
            WidgetBar("CPU", cpu, accent)
            Spacer(Modifier.weight(1f))
            WidgetBar("MEM", mem, accent)
            Spacer(Modifier.weight(1f))
            WidgetBar("DSK", disk, accent)
            Spacer(Modifier.weight(0.5f))
        }
    }
}

/** Satu baris widget. Nilai dihitung dari fraksinya supaya mock tidak bisa berbohong. */
@Composable
private fun WidgetBar(label: String, fraction: Float, color: Color) {
    val pct = (fraction.coerceIn(0f, 1f) * 100).roundToInt()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            fontSize = 9.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(26.dp),
        )
        MetricBar(fraction, color, Modifier.weight(1f), height = 4.dp)
        Spacer(Modifier.width(6.dp))
        Text(
            "$pct%",
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.width(30.dp),
        )
    }
}
