package com.rosyidputrar.taskify.feature.finance.receipt

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.feature.finance.TxDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Ukuran gambar mini struk di editor. */
private val THUMB = 56.dp

/**
 * Kartu struk di editor transaksi BARU:
 * - belum ada struk → ajakan "Scan struk";
 * - sedang dibaca → indikator;
 * - sudah ada → gambar mini + keterangan bahwa foto ikut dilampirkan saat disimpan, ganti/lepas.
 */
@Composable
fun ReceiptCard(d: TxDraft, canAttach: Boolean, onScan: () -> Unit, onClear: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Finance)
    Surface(color = colors.surfaceContainerLow, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val path = d.receiptPath
            when {
                d.scanning -> {
                    Box(Modifier.size(THUMB), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), color = accent) }
                    Text("Membaca struk…", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
                path != null -> {
                    ReceiptThumb(path)
                    Column(Modifier.weight(1f)) {
                        Text(if (canAttach) "Struk terlampir" else "Struk terbaca", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (canAttach) "Foto ikut disimpan sebagai lampiran transaksi." else "Foto tidak dilampirkan di perangkat ini.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onScan) { Text("Scan ulang") }
                    IconButton(onClick = onClear) { Icon(Icons.Outlined.Close, contentDescription = "Lepas foto struk") }
                }
                else -> {
                    Icon(Icons.Outlined.DocumentScanner, contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Scan struk", style = MaterialTheme.typography.titleSmall)
                        Text("Nominal, tanggal & toko terisi otomatis", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    TextButton(onClick = onScan) { Text("Scan") }
                }
            }
        }
    }
}

/** Gambar mini dari berkas lokal, di-decode kecil di luar thread UI. */
@Composable
private fun ReceiptThumb(path: String) {
    val bitmap by produceState<Bitmap?>(null, path) { value = withContext(Dispatchers.IO) { decodeThumb(path) } }
    val shape = RoundedCornerShape(10.dp)
    Box(Modifier.size(THUMB).clip(shape), contentAlignment = Alignment.Center) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = shape, modifier = Modifier.size(THUMB)) {}
        bitmap?.let { Image(it.asImageBitmap(), contentDescription = "Foto struk", contentScale = ContentScale.Crop, modifier = Modifier.size(THUMB)) }
    }
}

private fun decodeThumb(path: String, target: Int = 256): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) sample *= 2
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
}.getOrNull()
