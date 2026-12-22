package com.rosyidputrar.taskify

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.domain.habits.HabitEntry
import com.rosyidputrar.taskify.core.domain.habits.HabitGoal
import com.rosyidputrar.taskify.core.domain.habits.HabitMath
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.habits.HabitDraft
import com.rosyidputrar.taskify.feature.habits.HabitDetail
import com.rosyidputrar.taskify.feature.habits.HabitEditor
import com.rosyidputrar.taskify.feature.habits.HabitsActions
import com.rosyidputrar.taskify.feature.habits.HabitsContent
import com.rosyidputrar.taskify.feature.habits.HabitsUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class HabitsScreenTest {
    @get:Rule val compose = createComposeRule()
    private val today = "2026-12-22"

    private fun progress(id: String, name: String, metric: HabitMetric, target: Int, vararg values: Int, device: String = "hp") = HabitMath.progress(
        Habit(id, name, metric, metric.defaultGoal, target, createdDay = "2026-11-01"), today,
        values.mapIndexed { i, v -> HabitEntry(id, Dates.addDays(today, -(values.size - 1L - i)), device, v) }, emptyMap(), null,
    )
    private val social = progress("a", "Batasi media sosial", HabitMetric.Social, 60, 70, 45, 30, 90, 50, 20, 75)
    private val learn = progress("b", "Belajar", HabitMetric.Learn, 30, 30, 40, 35, 20)
    private val water = progress("c", "Minum air cukup", HabitMetric.Manual, 1, 1, 1, 0, device = HabitEntry.MANUAL)
    private val state = HabitsUiState(true, today, listOf(social, learn, water), access = true)

    private fun show(s: HabitsUiState, actions: HabitsActions = HabitsActions.None, dark: Boolean = false) =
        compose.setContent { TaskifyTheme(darkTheme = dark) { Surface { HabitsContent(s, actions, PaddingValues(vertical = 40.dp())) } } }
    private fun Int.dp() = androidx.compose.ui.unit.Dp(toFloat())

    @Test fun cardsShowAmountAndDistanceToTarget() {
        show(state)
        compose.onNodeWithText("1 j 15 m").assertIsDisplayed()
        compose.onNodeWithText("Lewat 15 m").assertIsDisplayed()
        compose.onNodeWithText("Kurang 10 m · beruntun 3 hari").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/habits/list.png")
    }

    @Test fun manualHabitIsTickedFromTheList() {
        val calls = mutableListOf<Triple<String, String, Int?>>()
        show(state, object : HabitsActions { override fun setManual(habitId: String, day: String, value: Int?) { calls += Triple(habitId, day, value) } }, dark = true)
        compose.onNodeWithContentDescription("Tandai Minum air cukup selesai hari ini").performClick()
        assertEquals(listOf(Triple<String, String, Int?>("c", today, 1)), calls)
        compose.onRoot().captureRoboImage("build/habits/list-dark.png")
    }

    @Test fun missingPermissionIsExplained() {
        show(state.copy(access = false))
        compose.onNodeWithText("Izinkan Akses penggunaan").assertIsDisplayed()
    }

    @Test fun ideaCreatesHabitInOneTap() {
        val saved = mutableListOf<HabitDraft>()
        show(HabitsUiState(true, today), object : HabitsActions { override fun save(id: String?, draft: HabitDraft) { saved += draft } })
        compose.onNodeWithText("Tanpa doomscrolling").performClick()
        assertEquals(HabitMetric.Doomscroll, saved.single().metric)
        assertEquals(0, saved.single().target)
    }

    @Test fun detailLetsAWrongDayBeCorrected() {
        val calls = mutableListOf<Pair<String, Int?>>()
        compose.setContent { TaskifyTheme { Surface { HabitDetail(social, today, object : HabitsActions { override fun setManual(habitId: String, day: String, value: Int?) { calls += day to value } }, {}, {}) } } }
        compose.onRoot().captureRoboImage("build/habits/detail.png")
        compose.onNodeWithContentDescription("Sabtu, 19 Desember, 1 j 30 m, tidak tercapai").performClick()
        compose.onNodeWithContentDescription("Kurangi nilai").performScrollTo().performClick()
        assertEquals(listOf<Pair<String, Int?>>("2026-12-19" to 85), calls)
    }

    @Test fun keywordHabitNeedsAKeyword() {
        var saved: HabitDraft? = null
        compose.setContent { TaskifyTheme { Surface { HabitEditor(null) { saved = it } } } }
        compose.onRoot().captureRoboImage("build/habits/editor.png")
        compose.onNodeWithText("Disebut di tulisan").performClick()
        compose.onNodeWithText("Simpan").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Kata kunci, pisahkan dengan koma").performScrollTo().performTextInput("Merokok, rokok")
        compose.onNodeWithText("Ingin dikurangi").performScrollTo().performClick()
        compose.onNodeWithText("Simpan").performScrollTo().performClick()
        assertEquals(HabitDraft("Disebut di tulisan", HabitMetric.Mention, HabitGoal.AtMost, 0, listOf("merokok", "rokok")), saved)
    }
}
