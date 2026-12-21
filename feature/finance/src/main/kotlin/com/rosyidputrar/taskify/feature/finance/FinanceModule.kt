package com.rosyidputrar.taskify.feature.finance

import com.rosyidputrar.taskify.feature.finance.receipt.AndroidReceiptIntake
import com.rosyidputrar.taskify.feature.finance.receipt.ReceiptIntake
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val financeFeatureModule = module {
    viewModel { FinanceViewModel(get(), get(), get()) }
    // Scan struk: lampiran opsional (getOrNull) — build tanpa lampiran tetap bisa membaca struk.
    single<ReceiptIntake> { AndroidReceiptIntake(androidContext(), getOrNull()) }
    // SavedStateHandle: draf transaksi bertahan saat proses dimatikan sistem.
    viewModel { params -> TxEditorViewModel(params.get(), get(), get(), get(), getOrNull()) }
}
