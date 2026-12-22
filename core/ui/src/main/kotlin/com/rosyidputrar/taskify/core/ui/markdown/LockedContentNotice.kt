package com.rosyidputrar.taskify.core.ui.markdown

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Isi catatan/jurnal terkunci yang belum dibuka. [error] = brankas terbuka tapi isinya tidak bisa
 * didekripsi (kunci lain / data rusak) — tombol buka tidak ditawarkan karena tidak akan membantu.
 */
@Composable
fun LockedContentNotice(what: String, error: String?, onOpenSandi: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(32.dp))
            Text("Isi $what terkunci dengan Sandi", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(
                error ?: "Buka brankas Sandi untuk membaca dan mengubah isinya. Judul tetap terlihat.",
                style = MaterialTheme.typography.bodyMedium,
                color = if (error != null) colors.error else colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (error == null) {
                Button(onClick = onOpenSandi) {
                    Icon(Icons.Outlined.Lock, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Buka brankas")
                }
            }
        }
    }
}
