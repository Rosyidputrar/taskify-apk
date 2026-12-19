package com.rosyidputrar.taskify.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Kelancaran animasi (FrameTimingMetric: frameDurationCpuMs, frameOverrunMs) pada alur yang
 * memuat data sambil beranimasi, dengan data besar. Dua mode kompilasi:
 * - None: kode belum dikompilasi sama sekali (kasus terburuk, mis. tepat setelah instal tanpa profil).
 * - Profil: memakai baseline profile yang dibundel (kondisi pengguna yang memasang APK rilis).
 */
@RunWith(AndroidJUnit4::class)
class FrameBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    private fun measure(compilation: CompilationMode, setup: androidx.benchmark.macro.MacrobenchmarkScope.() -> Unit = {}, block: androidx.benchmark.macro.MacrobenchmarkScope.() -> Unit) =
        rule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = compilation,
            startupMode = StartupMode.COLD,
            iterations = ITERATIONS,
            setupBlock = {
                openApp()
                setup()
            },
            measureBlock = block,
        )

    private val none = CompilationMode.None()
    private val profile = CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.UseIfAvailable)

    @Test fun openModulesNone() = measure(none, setup = { goToRoom() }) { ROOM_MODULES.forEach { (m, loaded) -> openModuleFromRoom(m, loaded) } }
    @Test fun openModulesProfile() = measure(profile, setup = { goToRoom() }) { ROOM_MODULES.forEach { (m, loaded) -> openModuleFromRoom(m, loaded) } }

    @Test fun taskDetailSheetProfile() = measure(profile, setup = {
        goToRoom()
        device.findObject(By.text("Tugas")).click()
        device.wait(Until.hasObject(By.textStartsWith("Tugas ")), 10_000)
    }) { repeat(3) { openTaskDetail() } }

    @Test fun journalEditorProfile() = measure(profile, setup = {
        goToRoom()
        device.findObject(By.text("Jurnal")).click()
        device.wait(Until.hasObject(By.textStartsWith("Hari ke-")), 10_000)
    }) { repeat(3) { openJournalEditor() } }

    @Test fun scrollTasksProfile() = measure(profile, setup = {
        goToRoom()
        device.findObject(By.text("Tugas")).click()
        device.wait(Until.hasObject(By.textStartsWith("Tugas ")), 10_000)
    }) { flingList() }

    @Test fun calendarMonthsProfile() = measure(profile) { swipeCalendarMonths() }

    private companion object {
        const val ITERATIONS = 5
    }
}
