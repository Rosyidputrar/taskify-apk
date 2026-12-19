package com.rosyidputrar.taskify.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner

/**
 * Pemilik ViewModel selama SESI shell (disediakan gerbang aplikasi; dibersihkan saat keluar akun).
 *
 * ViewModel layar akar modul (Tugas, Jurnal, Catatan, Keuangan, Vault, Review, Berkas, …) disimpan
 * di sini, bukan di entri navigasi: membuka modul lagi langsung menampilkan data terakhir di
 * frame PERTAMA animasi masuk (lalu diperbarui dari database), bukan kerangka yang diganti isi di
 * tengah geser. JANGAN untuk ViewModel yang memegang rahasia terdekripsi (Sandi) atau yang
 * bergantung pada argumen rute — itu tetap per entri navigasi.
 */
val LocalSessionViewModelStoreOwner = staticCompositionLocalOf<ViewModelStoreOwner?> { null }

/** Pemilik sesi bila ada (aplikasi); selain itu pemilik terdekat (pratinjau, tes). */
@Composable
fun sessionViewModelStoreOwner(): ViewModelStoreOwner =
    LocalSessionViewModelStoreOwner.current
        ?: checkNotNull(LocalViewModelStoreOwner.current) { "Tidak ada ViewModelStoreOwner" }
