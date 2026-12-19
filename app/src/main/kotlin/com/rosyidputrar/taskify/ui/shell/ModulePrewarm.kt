package com.rosyidputrar.taskify.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.rosyidputrar.taskify.core.ui.LocalSessionViewModelStoreOwner
import com.rosyidputrar.taskify.feature.files.FilesViewModel
import com.rosyidputrar.taskify.feature.finance.FinanceViewModel
import com.rosyidputrar.taskify.feature.journal.JournalViewModel
import com.rosyidputrar.taskify.feature.notes.NotesViewModel
import com.rosyidputrar.taskify.feature.review.ReviewViewModel
import com.rosyidputrar.taskify.feature.tasks.TasksViewModel
import com.rosyidputrar.taskify.feature.vault.VaultViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.compose.viewmodel.koinViewModel

/** Jeda setelah shell tampil sebelum memanaskan modul (layar pertama & animasinya didahulukan). */
private const val PREWARM_START_MS = 1_500L

/** Jeda antar-modul: query berat (ribuan transaksi/entri) tidak dijalankan bersamaan. */
private const val PREWARM_GAP_MS = 150L

/** Batas tunggu satu modul; sisanya dimuat seperti biasa saat dibuka. */
private const val PREWARM_TIMEOUT_MS = 4_000L

/**
 * Memanaskan ViewModel modul utama (pemilik sesi, lihat LocalSessionViewModelStoreOwner) di latar
 * setelah shell tampil: query & pengolahannya berjalan di thread latar (flowOn), hasilnya tersimpan
 * di StateFlow ViewModel. Membuka modul untuk PERTAMA kali pun langsung menampilkan isinya di frame
 * pertama animasi masuk. Setelah langganan pemanasan selesai, upstream berhenti sendiri
 * (WhileSubscribed) — tidak ada query yang terus berjalan di latar.
 */
@Composable
internal fun ModulePrewarm() {
    // Hanya di aplikasi sungguhan (gerbang terbuka = database siap untuk akun ini). Shell yang
    // dirender langsung (tes, pratinjau) tidak memanaskan apa pun.
    val owner = LocalSessionViewModelStoreOwner.current ?: return
    val loads: List<suspend () -> Unit> = listOf(
        koinViewModel<TasksViewModel>(viewModelStoreOwner = owner).state.untilLoaded { it.loaded },
        koinViewModel<JournalViewModel>(viewModelStoreOwner = owner).state.untilLoaded { it.loaded },
        koinViewModel<NotesViewModel>(viewModelStoreOwner = owner).state.untilLoaded { it.loaded },
        koinViewModel<FinanceViewModel>(viewModelStoreOwner = owner).state.untilLoaded { it.loaded },
        koinViewModel<VaultViewModel>(viewModelStoreOwner = owner).state.untilLoaded { it.loaded },
        koinViewModel<ReviewViewModel>(viewModelStoreOwner = owner).state.untilLoaded { it.now != null },
        koinViewModel<FilesViewModel>(viewModelStoreOwner = owner).state.untilLoaded { it.loaded },
    )
    LaunchedEffect(Unit) {
        delay(PREWARM_START_MS)
        for (load in loads) {
            withTimeoutOrNull(PREWARM_TIMEOUT_MS) { load() }
            delay(PREWARM_GAP_MS)
        }
    }
}

private fun <T> Flow<T>.untilLoaded(loaded: (T) -> Boolean): suspend () -> Unit = { first(loaded) }
