package com.rosyidputrar.taskify.ui.gate

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.AppConfig
import com.rosyidputrar.taskify.BuildConfig
import com.rosyidputrar.taskify.core.designsystem.component.TaskifyLoadingIndicator
import com.rosyidputrar.taskify.feature.auth.component.AuthScaffold

/** Konfigurasi server belum lengkap: aplikasi tetap terbuka dengan penjelasan, bukan crash. */
@Composable
fun ConfigMissingScreen(onPreview: (() -> Unit)?) {
    AuthScaffold(
        tab = "Konfigurasi",
        title = "Server belum diatur",
        subtitle = "APK ini dibangun tanpa alamat server, jadi belum bisa masuk atau menyinkronkan data.",
    ) {
        AppConfig.entries.filter { it.required && !it.isSet }.forEach {
            Text("• ${it.key} — ${it.description}", style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            "Isi GitHub Secrets repo (atau local.properties saat build lokal), lalu build ulang APK.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (onPreview != null && BuildConfig.DEBUG) {
            OutlinedButton(onClick = onPreview) { Text("Lihat tampilan tanpa akun") }
        }
    }
}

/**
 * Menyiapkan database setelah masuk. Bila gagal, galat aslinya ditampilkan (bukan berputar
 * selamanya) dengan pilihan Coba lagi atau Keluar.
 */
@Composable
fun PreparingScreen(
    error: String? = null,
    onRetry: () -> Unit = {},
    onSignOut: () -> Unit = {},
) {
    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(24.dp),
            ) {
                if (error == null) {
                    TaskifyLoadingIndicator(size = 48.dp)
                    Text("Menyiapkan data di perangkat…", style = MaterialTheme.typography.titleMedium)
                } else {
                    Text("Data di perangkat gagal disiapkan", style = MaterialTheme.typography.titleMedium)
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    androidx.compose.material3.Button(onClick = onRetry) { Text("Coba lagi") }
                    OutlinedButton(onClick = onSignOut) { Text("Keluar") }
                }
            }
        }
    }
}

/**
 * Sesi lama tidak kunjung terbaca (mis. penyimpanan lambat/rusak). Splash dilepas supaya
 * pengguna tidak menghadapi layar beku tanpa pesan; beri jalan keluar yang jelas.
 */
@Composable
fun StalledScreen(
    onRetry: () -> Unit,
    onSignOut: () -> Unit,
) {
    var confirmSignOut by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(24.dp),
            ) {
                TaskifyLoadingIndicator(size = 48.dp)
                Text("Memuat sesi lebih lama dari biasanya…", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Coba lagi menunggu sesi satu putaran lagi. Keluar akan menghapus data lokal di perangkat ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Button(onClick = onRetry) { Text("Coba lagi") }
                OutlinedButton(onClick = { confirmSignOut = true }) { Text("Keluar…") }
            }
        }
    }
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Keluar dari akun?") },
            text = {
                Text(
                    "Data lokal di perangkat ini (database, lampiran, dan brankas Sandi yang tersalin) " +
                        "akan dihapus. Data akun di server tidak berubah.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    onSignOut()
                }) { Text("Keluar & hapus data lokal") }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Batal") } },
        )
    }
}

/**
 * Logout berjalan. Shell sudah dilepas supaya pengguna tidak bisa menyentuh data yang sedang
 * dibersihkan; layar ini menjelaskan bahwa prosesnya memang menghapus data lokal.
 */
@Composable
fun SigningOutScreen() {
    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(24.dp),
            ) {
                TaskifyLoadingIndicator(size = 48.dp)
                Text("Keluar & menghapus data…", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Database, lampiran, dan salinan brankas Sandi di perangkat ini sedang dibersihkan. " +
                        "Data akun di server tidak diubah.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

/**
 * Layar Masuk dengan pemberitahuan bila logout terakhir gagal membersihkan sebagian data.
 * Snackbar shell tidak bisa dipakai di sini karena shell sudah dilepas saat logout.
 */
@Composable
fun SignedOutGate(
    failure: String?,
    onDismissFailure: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        Column(Modifier.fillMaxSize()) {
            if (failure != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(failure, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = onDismissFailure) {
                            Icon(Icons.Rounded.Close, contentDescription = "Tutup pemberitahuan")
                        }
                    }
                }
            }
            Box(Modifier.weight(1f)) { content() }
        }
    }
}
