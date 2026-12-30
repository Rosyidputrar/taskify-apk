package com.rosyidputrar.taskify.feature.wellbeing

import com.rosyidputrar.taskify.core.device.DeviceScheduler
import com.rosyidputrar.taskify.core.device.MediaSessionWatcher
import com.rosyidputrar.taskify.core.device.UsageCollector
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val wellbeingFeatureModule = module {
    viewModel {
        val collector = get<UsageCollector>()
        val scheduler = get<DeviceScheduler>()
        val media = get<MediaSessionWatcher>()
        WellbeingViewModel(get(), get(), get(), get(), sync = { scheduler.schedule(); collector.sync() }, listens = get(), apps = get(), clearListening = media::clearHistory)
    }
}
