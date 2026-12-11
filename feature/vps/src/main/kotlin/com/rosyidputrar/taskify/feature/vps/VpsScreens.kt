package com.rosyidputrar.taskify.feature.vps

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * Titik sambung layar ↔ ViewModel. Semua aksi yang butuh clipboard diselesaikan di sini,
 * supaya ViewModel tetap murni dan bisa diuji tanpa Android.
 */
@Composable
fun ServerListScreen(
    contentPadding: PaddingValues,
    onOpenHost: (String) -> Unit,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    viewModel: VpsListViewModel = koinViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val actions = remember(viewModel, onOpenHost, onAdd, onEdit) {
        VpsListActions(
            openHost = onOpenHost,
            add = onAdd,
            refresh = viewModel::refresh,
            longPress = viewModel::openSheet,
            dismissSheet = viewModel::dismissSheet,
            edit = onEdit,
            rotate = viewModel::rotate,
            dismissRotated = viewModel::dismissRotated,
            askDelete = viewModel::askDelete,
            cancelDelete = viewModel::cancelDelete,
            confirmDelete = viewModel::confirmDelete,
            dismissError = viewModel::dismissError,
        )
    }
    VpsListContent(ui, actions, contentPadding = contentPadding)
}

@Composable
fun ServerAddScreen(
    contentPadding: PaddingValues,
    hostId: String?,
    onBack: (() -> Unit)?,
    onFinished: () -> Unit,
    viewModel: VpsAddViewModel = koinViewModel { parametersOf(hostId) },
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val actions = remember(viewModel, clipboard) {
        VpsAddActions(
            back = { onBack?.invoke() },
            name = viewModel::setName,
            interval = viewModel::setInterval,
            alerts = viewModel::setAlerts,
            copy = { text -> clipboard.setText(AnnotatedString(text)) },
            save = viewModel::save,
            done = {
                viewModel.done()
                onFinished()
            },
            dismissError = viewModel::dismissError,
        )
    }
    VpsAddContent(ui, actions, contentPadding = contentPadding)
}

@Composable
fun ServerDetailScreen(
    contentPadding: PaddingValues,
    hostId: String,
    onBack: (() -> Unit)?,
    onTerminal: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onSetupSsh: (() -> Unit)? = null,
    onDeleted: () -> Unit = {},
    viewModel: VpsDetailViewModel = koinViewModel { parametersOf(hostId) },
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val state = ui
    // Penghapusan selesai → kembali ke daftar. Dijalankan sekali saat `deleted` berubah.
    LaunchedEffect(state?.deleted) {
        if (state?.deleted == true) onDeleted()
    }
    if (state == null) {
        VpsLoadingScreen(Modifier.padding(contentPadding))
        return
    }
    VpsDetailContent(
        state = state,
        onBack = { onBack?.invoke() },
        onTerminal = onTerminal,
        onRefresh = viewModel::refresh,
        onRange = viewModel::setRange,
        onScrub = viewModel::scrub,
        onDismissError = viewModel::dismissError,
        contentPadding = contentPadding,
        onEdit = onEdit,
        onSetupSsh = onSetupSsh,
        onDelete = viewModel::delete,
        deleting = state.deleting,
    )
}

/**
 * Pengaturan SSH. Setelah tersimpan, pemanggil membuka terminal — satu langkah lebih sedikit
 * daripada kembali ke detail lalu menekan Buka terminal lagi.
 */
@Composable
fun ServerSshScreen(
    contentPadding: PaddingValues,
    hostId: String,
    onBack: (() -> Unit)?,
    onSaved: () -> Unit,
    viewModel: SshSettingsViewModel = koinViewModel { parametersOf(hostId) },
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val saved = ui.saved
    LaunchedEffect(saved) {
        if (saved) onSaved()
    }
    SshSettingsContent(
        ui = ui,
        onBack = { onBack?.invoke() },
        onAddress = viewModel::setAddress,
        onPort = viewModel::setPort,
        onUser = viewModel::setUser,
        onCopy = { text -> clipboard.setText(AnnotatedString(text)) },
        onSave = viewModel::save,
        onClearSsh = viewModel::clearSsh,
        onDismissError = viewModel::dismissError,
        onRetryKey = viewModel::retryKey,
        contentPadding = contentPadding,
    )
}

@Composable
private fun VpsLoadingScreen(modifier: Modifier) {
    androidx.compose.foundation.layout.Box(
        modifier = modifier,
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        androidx.compose.material3.Text("Memuat server…")
    }
}
