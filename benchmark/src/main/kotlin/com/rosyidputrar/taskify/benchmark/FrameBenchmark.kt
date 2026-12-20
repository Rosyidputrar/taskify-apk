package com.rosyidputrar.taskify.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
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
            // TANPA startupMode: StartupMode.COLD membunuh proses SETELAH setupBlock (mode itu
            // untuk mengukur startup), sehingga blok pengukuran berjalan di atas launcher. Proses
            // dimatikan sendiri di awal setup → tiap iterasi tetap mulai dari proses baru.
            startupMode = null,
            iterations = ITERATIONS,
            setupBlock = {
                killProcess()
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
        openModule("Tugas", ROOM_MODULES.first { it.first == "Tugas" }.second)
    }) { repeat(3) { openTaskDetail() } }

    @Test fun journalEditorProfile() = measure(profile, setup = {
        goToRoom()
        openModule("Jurnal", ROOM_MODULES.first { it.first == "Jurnal" }.second)
    }) { repeat(3) { openJournalEditor() } }

    @Test fun scrollTasksProfile() = measure(profile, setup = {
        goToRoom()
        openModule("Tugas", ROOM_MODULES.first { it.first == "Tugas" }.second)
    }) { flingList() }

    @Test fun calendarMonthsProfile() = measure(profile, setup = { openCalendar() }) { swipeCalendarMonths() }

    /** Membuka tab Kalender dari Hari Ini (dulu tak sengaja ikut terukur di calendarMonths). */
    @Test fun calendarOpenProfile() = measure(profile) { openCalendar() }

    private companion object {
        const val ITERATIONS = 5
    }
}
