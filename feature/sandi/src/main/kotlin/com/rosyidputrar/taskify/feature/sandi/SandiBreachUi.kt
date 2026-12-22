package com.rosyidputrar.taskify.feature.sandi

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import com.rosyidputrar.taskify.core.designsystem.theme.SerifFamily
import com.rosyidputrar.taskify.core.sandi.SandiItem
import com.rosyidputrar.taskify.feature.sandi.component.SandiAvatar

/** Pemeriksaan kebocoran. Hanya di memori; hilang saat brankas dikunci. */
data class BreachState(
    /** 0..1 selama berjalan; null = tidak berjalan. */
    val progress: Float? = null,
    /** Sandi → jumlah kemunculan; null = belum pernah diperiksa. */
    val found: Map<String, Long>? = null,
    /** Sandi yang ikut diperiksa (item yang ditambah/diganti sesudahnya belum dinilai). */
    val checked: Set<String> = emptySet(),
    val error: String? = null,
) {
    /** Item yang sandinya SEKARANG bocor, terparah dulu — sandi yang sudah diganti hilang sendiri. */
    fun leaked(items: List<SandiItem>): List<Pair<SandiItem, Long>> =
        found.orEmpty().let { f -> items.mapNotNull { i -> f[i.payload.password]?.let { i to it } }.sortedByDescending { it.second } }

    fun unchecked(items: List<SandiItem>): Int = items.count { it.payload.password.isNotEmpty() && it.payload.password !in checked }

    /** Jangan pernah menulis isi sandi ke log. */
    override fun toString() = "BreachState(progress=$progress, found=${found?.size}, error=$error)"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BreachSheet(state: SandiUiState, actions: SandiActions, onOpen: (SandiItem) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
    ) { BreachBody(state.breach, state.items.items, actions::checkBreaches, onOpen) }
}

@Composable
fun BreachBody(breach: BreachState, items: List<SandiItem>, onCheck: () -> Unit, onOpen: (SandiItem) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Cek sandi bocor", style = MaterialTheme.typography.titleLarge.copy(fontFamily = SerifFamily))
        Text(
            "Mencocokkan sandimu dengan database kebocoran publik Have I Been Pwned. Sandimu tidak dikirim: hanya 5 dari 40 karakter sidik (hash) sandi yang keluar dari HP.",
            style = MaterialTheme.typography.bodyMedium, color = muted,
        )
        if (breach.progress != null) {
            Text("Memeriksa…", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            LinearProgressIndicator(progress = { breach.progress }, modifier = Modifier.fillMaxWidth())
            return@Column
        }
        breach.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        if (breach.found == null) {
            Button(onCheck, enabled = items.any { it.payload.password.isNotEmpty() }) { Text("Periksa sekarang") }
            return@Column
        }
        val leaked = breach.leaked(items)
        Text(
            if (leaked.isEmpty()) "Tidak ada sandi yang ditemukan di database kebocoran." else "${leaked.size} item memakai sandi yang pernah bocor. Ganti di situsnya, lalu perbarui di sini.",
            style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        leaked.forEach { (item, count) ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { onOpen(item) }.padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                SandiAvatar(item.payload.title, size = 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(item.payload.title.ifBlank { "(tanpa judul)" }, style = MaterialTheme.typography.titleSmall)
                    Text("Muncul ${"%,d".format(count).replace(',', '.')} kali di kebocoran", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
        val rest = breach.unchecked(items)
        if (rest > 0) Text("$rest sandi baru atau yang baru diganti belum diperiksa.", style = MaterialTheme.typography.bodySmall, color = muted)
        OutlinedButton(onCheck) { Text("Periksa lagi") }
    }
}
