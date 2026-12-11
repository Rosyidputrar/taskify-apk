package com.rosyidputrar.taskify.feature.vps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyStatus
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTextStyles
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme

/**
 * Pengaturan SSH untuk satu host (P3c).
 *
 * Dua hal yang harus bisa dilakukan dari sini: mengisi alamat/user/port, dan mengambil kunci
 * publik perangkat untuk ditempel di VPS. Kunci privat tidak pernah ditampilkan maupun dikirim.
 */
@Composable
fun SshSettingsContent(
    ui: SshSettingsUi,
    onBack: () -> Unit,
    onAddress: (String) -> Unit,
    onPort: (String) -> Unit,
    onUser: (String) -> Unit,
    onCopy: (String) -> Unit,
    onSave: () -> Unit,
    onClearSsh: () -> Unit,
    onDismissError: () -> Unit,
    onRetryKey: () -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val accent = TaskifyTheme.modules.accent(TaskifyModule.Server)
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("header") {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali")
                }
                Column(Modifier.weight(1f)) {
                    Text("Akses SSH", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (ui.hostName.isBlank()) "Terminal untuk server ini" else ui.hostName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        ui.error?.let { message ->
            item("error") {
                VpsCacheBanner(
                    message = message,
                    fromCache = false,
                    onRetry = onSave,
                    onDismiss = onDismissError,
                )
            }
        }

        item("form") {
            VpsCard(Modifier.padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("Koneksi", accent)
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Outlined.Terminal, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = ui.address,
                    onValueChange = onAddress,
                    label = { Text("Alamat VPS") },
                    placeholder = { Text("mis. 203.0.113.10 atau vps.domain.id") },
                    singleLine = true,
                    isError = ui.fieldError?.field == SshField.Address,
                    supportingText = (ui.fieldError?.takeIf { it.field == SshField.Address })?.let { { Text(it.message) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = ui.user,
                        onValueChange = onUser,
                        label = { Text("Pengguna") },
                        placeholder = { Text("ubuntu") },
                        singleLine = true,
                        isError = ui.fieldError?.field == SshField.User,
                        supportingText = (ui.fieldError?.takeIf { it.field == SshField.User })?.let { { Text(it.message) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = ui.port,
                        onValueChange = onPort,
                        label = { Text("Port") },
                        singleLine = true,
                        isError = ui.fieldError?.field == SshField.Port,
                        supportingText = (ui.fieldError?.takeIf { it.field == SshField.Port })?.let { { Text(it.message) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        modifier = Modifier.width(112.dp),
                    )
                }
            }
        }

        item("key") {
            VpsCard(Modifier.padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Key, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    SectionLabel("Kunci perangkat ini", accent)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Kunci privat tidak pernah keluar dari HP. Tempel perintah di bawah di VPS (sekali saja) " +
                        "supaya terminal bisa masuk tanpa kata sandi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                if (ui.publicKey.isBlank()) {
                    Text(
                        "Kunci belum bisa dibuat di perangkat ini, jadi terminal tidak bisa dipakai.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TaskifyStatus.warn,
                    )
                    // Sebab teknis ditampilkan, bukan disembunyikan: tanpa ini, satu-satunya cara
                    // mengetahui kenapa Keystore gagal adalah membongkar logcat.
                    ui.keyError?.let { detail ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            detail,
                            style = TaskifyTextStyles.code.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row {
                            TextButton(
                                onClick = onRetryKey,
                                colors = ButtonDefaults.textButtonColors(contentColor = accent),
                            ) { Text("Coba buat lagi", style = MaterialTheme.typography.labelLarge) }
                            TextButton(
                                onClick = { onCopy(detail) },
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                            ) { Text("Salin detail galat", style = MaterialTheme.typography.labelLarge) }
                        }
                    }
                } else {
                    Text(
                        ui.publicKey,
                        style = TaskifyTextStyles.code.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row {
                        TextButton(
                            onClick = { onCopy(ui.keyCommand) },
                            colors = ButtonDefaults.textButtonColors(contentColor = accent),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Salin perintah", style = MaterialTheme.typography.labelLarge)
                        }
                        TextButton(
                            onClick = { onCopy(ui.publicKey) },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                        ) {
                            Text("Salin kunci saja", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }

        item("save") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                androidx.compose.material3.Button(
                    onClick = onSave,
                    enabled = !ui.saving && !ui.clearing,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text(if (ui.saving) "Menyimpan…" else "Simpan dan buka terminal")
                }
                if (ui.configured) {
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        onClick = onClearSsh,
                        enabled = !ui.clearing && !ui.saving,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (ui.clearing) "Menghapus…" else "Hapus pengaturan SSH") }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Host key tidak diisi manual: sidik jari server dicatat saat koneksi pertama, lalu " +
                        "dibandingkan di setiap koneksi berikutnya.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
