package com.rosyidputrar.taskify.feature.habits

import com.rosyidputrar.taskify.core.device.DeviceAccess
import com.rosyidputrar.taskify.core.device.HabitLens
import com.rosyidputrar.taskify.core.device.HabitRecorder
import com.rosyidputrar.taskify.core.device.UsageCollector
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val habitsFeatureModule = module {
    viewModel {
        val context = androidContext()
        val collector = get<UsageCollector>()
        val recorder = get<HabitRecorder>()
        HabitsViewModel(
            get(), get(), get(),
            hasAccess = { DeviceAccess.usageAccess(context) },
            groupOf = recorder::groupOf,
            pattern = get<HabitLens>()::pattern,
            sync = { collector.sync(); recorder.sync() },
        )
    }
}
