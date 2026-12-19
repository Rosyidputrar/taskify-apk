package com.rosyidputrar.taskify.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Merekam baseline profile dari alur utama. Hasilnya (`*-baseline-prof.txt` di output tambahan
 * tes) disalin ke app/src/main/baseline-prof.txt — workflow benchmark mengunggahnya sebagai
 * artifact `baseline-profile`.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test fun generate() = rule.collect(packageName = TARGET_PACKAGE, includeInStartupProfile = true) {
        openApp()
        goToRoom()
        ROOM_MODULES.forEach { (m, loaded) -> openModuleFromRoom(m, loaded) }
        device.findObject(By.text("Tugas")).click()
        device.wait(Until.hasObject(By.textStartsWith("Tugas ")), 10_000)
        openTaskDetail()
        flingList()
        device.pressBack()
        goToRoom()
        device.findObject(By.text("Jurnal")).click()
        device.wait(Until.hasObject(By.textStartsWith("Hari ke-")), 10_000)
        openJournalEditor()
        device.pressBack()
        swipeCalendarMonths()
    }
}
