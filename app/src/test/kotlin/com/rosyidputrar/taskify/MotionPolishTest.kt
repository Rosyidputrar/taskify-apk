package com.rosyidputrar.taskify

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.designsystem.component.SWIPE_REMOVAL_TIMEOUT_MS
import com.rosyidputrar.taskify.core.designsystem.component.SwipeToDelete
import com.rosyidputrar.taskify.core.designsystem.component.bleedStart
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.editor.SaveState
import com.rosyidputrar.taskify.core.domain.tasks.Task
import com.rosyidputrar.taskify.core.domain.tasks.TaskStatus
import com.rosyidputrar.taskify.core.ui.SaveIndicator
import com.rosyidputrar.taskify.feature.tasks.component.TaskCheck
import com.rosyidputrar.taskify.feature.tasks.component.TaskCheckInset
import com.rosyidputrar.taskify.ui.shell.MiniPlayerSpace
import com.rosyidputrar.taskify.ui.shell.shellBottomPadding
import android.os.Looper
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SpaceDashboard
import com.rosyidputrar.taskify.core.designsystem.component.DockDestination
import com.rosyidputrar.taskify.core.designsystem.component.TaskifyDock
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import androidx.compose.ui.test.swipeRight
import com.rosyidputrar.taskify.feature.tasks.component.TaskRow
import com.rosyidputrar.taskify.feature.journal.component.MoodSlider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Regresi untuk perbaikan review animasi & layout 19 Des 2026. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class MotionPolishTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val task = Task(
        id = "t1", userId = "u", listId = null, parentId = null, seriesId = null, title = "Bayar listrik", notes = null,
        status = TaskStatus.Todo, priority = 0, dueDate = null, dueTime = null, remindAt = null, rrule = null,
        completedAt = null, position = 0.0, createdAt = "2026-10-07T00:00:00Z", updatedAt = "2026-10-07T00:00:00Z", deletedAt = null,
    )

    /** C9: area sentuh yang menjorok ke padding induk (bleedStart) tetap menerima ketukan. */
    @Test fun bleedingCheckReceivesTapsInsideParentPadding() {
        var toggles = 0
        var opens = 0
        compose.setContent {
            TaskifyTheme {
                Column(Modifier.padding(horizontal = 20.dp).testTag("card")) {
                    Text("LALU", Modifier.testTag("label"))
                    // Seperti Beranda: barisnya sendiri bisa diketuk (buka tugas).
                    Row(Modifier.fillMaxWidth().bleedStart(TaskCheckInset).clickable { opens++ }) {
                        TaskCheck(task, onToggle = { toggles++ })
                        Text(task.title)
                    }
                }
            }
        }
        // Node semantik centang = lingkaran 26 dp; area 48 dp di sekelilingnya dipesan oleh
        // minimumInteractiveComponentSize. Posisi diukur TANPA dipotong induk.
        val density = compose.density
        val labelX = compose.onNodeWithTag("label").fetchSemanticsNode().positionInRoot.x
        val circle = compose.onNodeWithContentDescription("Tandai selesai").fetchSemanticsNode()
        with(density) {
            // Lingkaran sejajar tepi konten (label seksi), bukan menjorok 11 dp ke kanan.
            assertEquals(labelX.toInt(), circle.positionInRoot.x.toInt())
            assertEquals(26.dp.roundToPx(), circle.size.width)
        }
        // Ketuk 9 dp di KIRI lingkaran — di dalam padding induk, masih di area sentuh 48 dp.
        compose.onNodeWithContentDescription("Tandai selesai").performTouchInput { click(Offset(-9.dp.toPx(), centerY)) }
        compose.runOnIdle {
            assertEquals(1, toggles)
            assertEquals(0, opens, "ketukan di area sentuh centang tidak boleh membuka tugas")
        }
    }

    /** A3: setelah geser-hapus baris TIDAK memantul kembali; hanya dikembalikan bila tetap ada. */
    @Test fun swipeDeleteKeepsRowDismissedUntilRemovedOrTimeout() {
        var deletes = 0
        compose.setContent {
            TaskifyTheme {
                Box(Modifier.width(393.dp)) {
                    SwipeToDelete(onDelete = { deletes++ }, modifier = Modifier.testTag("row")) {
                        Text("Catatan rapat", Modifier.fillMaxWidth().padding(16.dp))
                    }
                }
            }
        }
        val start = compose.onNodeWithText("Catatan rapat").getBoundsInRoot().left
        compose.onNodeWithTag("row").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, deletes) }
        // Masih tergeser (belum kembali ke posisi awal) sesaat setelah aksi.
        advance(300)
        val during = compose.onNodeWithText("Catatan rapat").getBoundsInRoot().left
        assertTrue(during < start - 100.dp, "baris harus tetap tergeser, posisi=$during awal=$start")
        // Aksi tidak menghapus baris (mis. ditolak) → setelah batas waktu baris kembali.
        advance(SWIPE_REMOVAL_TIMEOUT_MS + 1_000)
        assertEquals(start, compose.onNodeWithText("Catatan rapat").getBoundsInRoot().left)
    }

    /**
     * Review PR #29 #1: tugas yang dicentang lewat geser TETAP tampil (selesai hari ini tetap di
     * daftar Aktif) → baris kembali begitu statusnya berubah, tidak menggantung sampai batas waktu.
     */
    @Test fun swipeCompleteReturnsAsSoonAsTaskDataChanges() {
        var current by mutableStateOf(task)
        compose.setContent {
            TaskifyTheme {
                Box(Modifier.width(393.dp)) {
                    TaskRow(
                        task = current, today = "2026-10-07", progress = null, tags = emptyList(), list = null,
                        onToggle = { current = current.copy(status = TaskStatus.Done, completedAt = "2026-10-07T03:00:00Z") },
                        onOpen = {}, onDelete = {}, modifier = Modifier.testTag("row"),
                    )
                }
            }
        }
        val start = compose.onNodeWithText("Bayar listrik").getBoundsInRoot().left
        compose.onNodeWithTag("row").performTouchInput { swipeRight() }
        advance(600) // jauh di bawah SWIPE_REMOVAL_TIMEOUT_MS
        compose.runOnIdle { assertEquals(TaskStatus.Done, current.status) }
        assertEquals(start, compose.onNodeWithText("Bayar listrik").getBoundsInRoot().left, "baris harus sudah kembali setelah statusnya berubah")
    }

    /** Review PR #29 #2: membuka entri dengan mood terisi → manik langsung di ikonnya, tidak meluncur dari kiri. */
    @Test fun moodBeadStartsAtSavedMood() {
        compose.mainClock.autoAdvance = false
        compose.setContent { TaskifyTheme { Box(Modifier.width(393.dp)) { MoodSlider(value = 4, onChange = {}) } } }
        compose.mainClock.advanceTimeByFrame()
        val bead = compose.onNodeWithTag("mood-bead", useUnmergedTree = true).fetchSemanticsNode()
        val slot = 393f / 5f
        val expectedLeftDp = slot * 3 + (slot - 48f) / 2
        with(compose.density) {
            val leftDp = bead.positionInRoot.x.toDp().value
            assertTrue(kotlin.math.abs(leftDp - expectedLeftDp) < 1f, "manik di x=$leftDp dp, seharusnya ±$expectedLeftDp dp (ikon ke-4) sejak frame pertama")
        }
        compose.mainClock.autoAdvance = true
    }

    /** B2: simpan lokal yang cepat tidak pernah memunculkan "Menyimpan…" (label tidak berkedip). */
    @Test fun quickSaveNeverShowsSavingLabel() {
        var state by mutableStateOf(SaveState.Pending)
        compose.setContent { TaskifyTheme { SaveIndicator(state, onRetry = {}) } }
        compose.runOnIdle { state = SaveState.Saving }
        advance(50)
        compose.runOnIdle { state = SaveState.Saved }
        repeat(40) {
            advance(16)
            // Penahan lebar tidak punya semantik; label tampil tidak boleh "Menyimpan…".
            compose.onNodeWithText("Menyimpan…").assertDoesNotExistCompat()
        }
        compose.onNodeWithText("Tersimpan").assertExistsCompat()
    }

    /** B2: simpan yang lama tetap menampilkan "Menyimpan…". */
    @Test fun slowSaveShowsSavingLabel() {
        var state by mutableStateOf(SaveState.Pending)
        compose.setContent { TaskifyTheme { SaveIndicator(state, onRetry = {}) } }
        compose.runOnIdle { state = SaveState.Saving }
        advance(800)
        compose.onNodeWithText("Menyimpan…").assertExistsCompat()
    }

    /** B5: lebar dok & posisi ✚ tidak berubah saat pindah tab; label aktif tidak terpotong di huruf 160%. */
    @Test fun dockKeepsCaptureButtonFixedAcrossTabs() {
        var selected by mutableStateOf("home")
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.6f)) {
                TaskifyTheme {
                    TaskifyDock(
                        leading = listOf(
                            DockDestination("home", "Hari Ini", TaskifyModule.Home.icon, Color.Blue),
                            DockDestination("pin", "Keuangan", TaskifyModule.Finance.icon, Color.Blue),
                        ),
                        trailing = listOf(
                            DockDestination("calendar", "Kalender", TaskifyModule.Calendar.icon, Color.Blue),
                            DockDestination("room", "Ruang", Icons.Outlined.SpaceDashboard, Color.Blue),
                        ),
                        selectedKey = selected,
                        onSelect = {}, onCapture = {}, onCaptureLongPress = {}, onPull = {}, onPullEnd = {}, onOpenSearch = {},
                    )
                }
            }
        }
        fun captureX() = compose.onNodeWithContentDescription("Tangkap cepat").fetchSemanticsNode().positionInRoot.x
        val first = captureX()
        for (key in listOf("calendar", "room", "pin", "home")) {
            compose.runOnIdle { selected = key }
            compose.waitForIdle()
            assertEquals(first, captureX(), "✚ bergeser saat tab '$key' aktif")
        }
        // Label aktif tampil utuh (tidak terpotong tinggi baris yang tetap).
        val label = compose.onNodeWithText("Hari Ini").fetchSemanticsNode()
        assertEquals(label.size.height.toFloat(), label.boundsInRoot.height, "label dok terpotong pada huruf 160%")
    }

    /** B3: padding bawah satu fungsi — keyboard menggantikan dok & bilah mini. */
    @Test fun shellBottomPaddingRules() {
        assertEquals(16.dp, shellBottomPadding(imeVisible = true, navBottom = 48.dp, dockSpace = 112.dp, showMini = true))
        assertEquals(48.dp + 112.dp, shellBottomPadding(imeVisible = false, navBottom = 48.dp, dockSpace = 112.dp, showMini = false))
        assertEquals(48.dp + 112.dp + MiniPlayerSpace, shellBottomPadding(imeVisible = false, navBottom = 48.dp, dockSpace = 112.dp, showMini = true))
    }

    /** Maju [ms]: jam Compose (animasi) DAN looper utama Robolectric (tempat `delay` berjalan). */
    private fun advance(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(16L, left)
            compose.mainClock.advanceTimeBy(step)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(step))
            left -= step
        }
        compose.waitForIdle()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistCompat() = assertDoesNotExist()
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsCompat() = assertExists()
}
