package com.rosyidputrar.taskify

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.calendar.buildMonthGrid
import com.rosyidputrar.taskify.core.domain.calendar.shiftMonth
import com.rosyidputrar.taskify.feature.calendar.MonthGrid
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

/** Restore komposisi tidak boleh menggeser bulan sekali lagi hanya karena pager menyimpan halaman. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class MonthGridRestoreTest {
    @get:Rule val compose = createComposeRule()

    @Test fun stateRestoreDoesNotShiftAnotherMonth() {
        val month = mutableStateOf("2026-10-01")
        val shifts = mutableListOf<Long>()
        val tester = StateRestorationTester(compose)
        tester.setContent {
            TaskifyTheme {
                // Simulasi ViewModel yang tetap hidup saat komposisi dipulihkan.
                val current = month.value
                MonthGrid(
                    month = current,
                    grid = buildMonthGrid(current),
                    today = "2026-10-07",
                    selected = "2026-10-07",
                    activity = emptyMap(),
                    visible = emptySet(),
                    onSelect = {},
                    onShift = { delta ->
                        shifts += delta
                        month.value = shiftMonth(month.value, delta)
                    },
                )
            }
        }
        compose.waitForIdle()

        // Panah header: bulan berubah tanpa memanggil onShift.
        compose.runOnIdle { month.value = "2026-11-01" }
        compose.waitForIdle()

        tester.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        assertTrue(shifts.isEmpty(), "restore memicu pergeseran bulan tambahan: $shifts")
    }
}
