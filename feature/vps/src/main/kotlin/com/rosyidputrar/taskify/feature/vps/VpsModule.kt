package com.rosyidputrar.taskify.feature.vps

import org.koin.core.module.dsl.viewModel
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/**
 * ViewModel modul Server. Repositori dan jalur tulis (data layer) didaftarkan di
 * `AppModule` karena butuh `SupabaseClient` yang boleh null — kalau server belum
 * dikonfigurasi, layar menampilkan galat, bukan gagal membuat ViewModel.
 */
val vpsFeatureModule = module {
    viewModel { VpsListViewModel(get(), get()) }
    viewModel { params -> VpsAddViewModel(get(), get(), params.getOrNull<String>()) }
    viewModel { params -> VpsDetailViewModel(get(), get(), params.get<String>()) }
    viewModel { params -> TerminalViewModel(androidContext(), get(), get(), get(), params.get<String>()) }
    viewModel { params ->
        SshSettingsViewModel(
            get(),
            get(),
            { hostId -> get<com.rosyidputrar.taskify.core.ssh.SshKeyStore>().keyFor(hostId).publicKey },
            params.get<String>(),
        )
    }
}
