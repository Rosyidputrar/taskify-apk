package com.rosyidputrar.taskify.core.device

import com.rosyidputrar.taskify.core.store.device.ListeningRepository
import com.rosyidputrar.taskify.core.store.device.NotifLogCrypto
import com.rosyidputrar.taskify.core.store.device.NotificationLogRepository
import com.rosyidputrar.taskify.core.store.device.UsageRepository
import com.rosyidputrar.taskify.core.store.habits.HabitRepository
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** Koin: semua bagian modul Notifikasi & Kesehatan Digital yang bukan UI. */
val deviceDataModule = module {
    single<NotifLogCrypto> { notifLogCrypto() }
    single { NotificationLogRepository(get(), get()) }
    single { UsageRepository(get()) }
    single { DeviceModulePrefs(androidContext()) }
    single { AppInfo(androidContext()) }
    single { ListeningRepository(get()) }
    single { MediaSessionWatcher(androidContext(), get(), get(), get<ListeningRepository>(), get()) }
    single { UsageCollector(androidContext(), get(), get(), get(), get(), listens = get()) }
    single { HabitRepository(get(), get()) }
    single { HabitRecorder(androidContext(), get<HabitRepository>(), get(), get<AppInfo>()::category, get(), get()) }
    single { HabitLens(get<HabitRepository>(), get(), get<AppInfo>()::label, get<HabitRecorder>()::groupOf) }
    single { DeviceScheduler(androidContext()) }
    single { ListenerWatchdog(androidContext(), get()) }
    single { DeviceSummary(get(), get(), get()) }
    single { DraftApprovalService(androidContext(), get(), get(), get(), get(), get()) }
    single<AccessProbe> { AndroidAccessProbe(androidContext()) }
}
