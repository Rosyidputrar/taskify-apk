package com.rosyidputrar.taskify

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.rosyidputrar.taskify.SampleData.TODAY
import com.rosyidputrar.taskify.core.designsystem.component.DockDestination
import com.rosyidputrar.taskify.core.designsystem.component.TaskifyDock
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.designsystem.theme.ThemeMode
import com.rosyidputrar.taskify.core.domain.editor.SaveState
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.ui.SaveIndicator
import com.rosyidputrar.taskify.feature.ai.AiChatContent
import com.rosyidputrar.taskify.feature.ai.ChatActions
import com.rosyidputrar.taskify.feature.files.FilesContent
import com.rosyidputrar.taskify.feature.finance.FinanceContent
import com.rosyidputrar.taskify.feature.journal.JournalDraftUi
import com.rosyidputrar.taskify.feature.journal.JournalEditorContent
import com.rosyidputrar.taskify.feature.media.MusicContent
import com.rosyidputrar.taskify.feature.notes.NoteDraftUi
import com.rosyidputrar.taskify.feature.notes.NoteEditorContent
import com.rosyidputrar.taskify.feature.organize.TrashContent
import com.rosyidputrar.taskify.feature.organize.TrashUiState
import com.rosyidputrar.taskify.feature.review.ReviewContent
import com.rosyidputrar.taskify.feature.review.ReviewNav
import com.rosyidputrar.taskify.feature.sandi.SandiContent
import com.rosyidputrar.taskify.feature.sandi.SandiTab
import com.rosyidputrar.taskify.feature.vault.VaultContent
import com.rosyidputrar.taskify.feature.wellbeing.WbRange
import com.rosyidputrar.taskify.feature.wellbeing.WellbeingActions
import com.rosyidputrar.taskify.feature.wellbeing.WellbeingContent
import com.rosyidputrar.taskify.feature.wellbeing.WellbeingUiState
import com.rosyidputrar.taskify.ui.home.HomeContent
import com.rosyidputrar.taskify.ui.spotlight.Spotlight
import com.rosyidputrar.taskify.ui.spotlight.rememberSpotlightSheetState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.assertTrue

/**
 * Aksesibilitas: (1) setiap elemen yang bisa diketuk punya nama untuk TalkBack (teks atau
 * contentDescription, sendiri atau tergabung), (2) target sentuh utama minimal 48 dp,
 * (3) tata letak tetap terbaca pada ukuran huruf 160% (setelan "Huruf sangat besar" Android).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class AccessibilityTest {
    @get:Rule val compose = createComposeRule()
    private val padding = PaddingValues(top = 24.dp, bottom = 24.dp)

    private val journalDraft =
        JournalDraftUi(
            loaded = true,
            id = "j1",
            date = TODAY,
            title = "Pagi yang tenang",
            body = TextFieldValue(SampleJournal.BODY),
            mood = 4,
            prompt = "Apa yang paling kamu syukuri hari ini?",
        )
    private val noteDraft =
        NoteDraftUi(
            loaded = true,
            id = "n2",
            date = TODAY,
            title = "Notulen rapat sprint",
            body = TextFieldValue(SampleJournal.notes[1].content),
        )
    private val wellbeing =
        WellbeingUiState(
            today = "2026-11-16",
            day = "2026-11-16",
            range = WbRange.Day,
            access = true,
            loaded = true,
            days = (6 downTo 0).map { Dates.addDays("2026-11-16", -it.toLong()) },
        )

    private val screens: Map<String, @Composable () -> Unit> =
        mapOf(
            "home" to { HomeContent(SampleData.homeState(), "Rosyid", padding, {}, {}, {}, {}, nowMs = SampleData.NOW_MS) },
            "tasks" to {
                com.rosyidputrar.taskify.feature.tasks
                    .TasksContent(SampleData.tasksState(), SampleData.NoActions, padding)
            },
            "finance" to { FinanceContent(SampleFinance.state(), SampleFinance.Actions, padding, {}, {}) },
            "sandi" to { SandiContent(SampleSandi.state(tab = SandiTab.Codes), SampleSandi.Actions, padding) },
            "review" to { ReviewContent(SampleReview.state(), SampleReview.Actions, ReviewNav(), padding) },
            "music" to { MusicContent(SampleCross.music(), SampleCross.Actions, padding) },
            "trash" to { TrashContent(TrashUiState(SampleCross.trash, true, SampleCross.NOW), SampleCross.Actions, padding) },
            "editor-journal" to {
                JournalEditorContent(
                    journalDraft,
                    SaveState.Saved,
                    emptyList(),
                    emptyList(),
                    SampleJournal.Actions,
                    initialPreview = false,
                    today = TODAY,
                )
            },
            "editor-note" to {
                NoteEditorContent(
                    noteDraft,
                    SaveState.Saved,
                    emptyList(),
                    emptyList(),
                    SampleJournal.NoteActions,
                    initialPreview = false,
                    today = TODAY,
                )
            },
            "vault" to { VaultContent(SampleVault.state(), SampleVault.Actions, padding, {}, {}) },
            "files" to { FilesContent(SampleFiles.state(), SampleFiles.Actions, padding) },
            "wellbeing" to { WellbeingContent(wellbeing, WellbeingActions.None, padding) },
            "ai" to {
                AiChatContent(
                    SampleAi.chat(),
                    object : ChatActions {},
                    padding,
                    onBack = null,
                    backButton = {},
                    onSettings = {},
                    onDeleted = {},
                )
            },
            "spotlight" to {
                val state = rememberSpotlightSheetState()
                LaunchedEffect(Unit) { state.open() }
                Spotlight(state, {}, {}, ThemeMode.System, {})
            },
        )

    private fun set(
        content: @Composable () -> Unit,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                TaskifyTheme(darkTheme = false) { Surface(color = MaterialTheme.colorScheme.background) { content() } }
            }
        }
        compose.waitForIdle()
    }

    private fun SemanticsNode.label(): String {
        val cfg = config
        val texts = cfg.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()
        val desc = cfg.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        val state = cfg.getOrNull(SemanticsProperties.StateDescription).orEmpty()
        val editable = cfg.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
        val own = listOf(texts, desc, state, editable).joinToString(" ").trim()
        return own.ifEmpty { children.joinToString(" ") { it.label() }.trim() }
    }

    private fun SemanticsNode.walk(out: MutableList<SemanticsNode>) {
        out += this
        children.forEach { it.walk(out) }
    }

    private fun minTapPx(): Float = with(compose.density) { 48.dp.toPx() }

    private fun assertMinTap(
        node: SemanticsNode,
        label: String,
    ) {
        val b = node.boundsInRoot
        val min = minTapPx()
        assertTrue(
            b.width + 0.5f >= min && b.height + 0.5f >= min,
            "$label: target ${b.width}x${b.height} px < 48 dp (${min}px)",
        )
    }

    @Test fun everyClickableHasAName() {
        val problems = mutableListOf<String>()
        // Satu setContent per tes: layar diganti lewat state.
        val current = mutableStateOf(screens.keys.first())
        set({ androidx.compose.runtime.key(current.value) { screens.getValue(current.value)() } })
        screens.forEach { (name, _) ->
            current.value = name
            compose.waitForIdle()
            val nodes = mutableListOf<SemanticsNode>()
            compose.onRoot(useUnmergedTree = false).fetchSemanticsNode().walk(nodes)
            val root = compose.onRoot(useUnmergedTree = false).fetchSemanticsNode().boundsInRoot
            nodes
                .filter { it.config.contains(SemanticsActions.OnClick) }
                .filter { it.boundsInRoot.width > 0f && it.boundsInRoot.height > 0f }
                // Latar penuh (scrim) hanya menutup panel; bukan target yang perlu nama.
                .filterNot { it.boundsInRoot.width >= root.width * 0.95f && it.boundsInRoot.height >= root.height * 0.95f }
                .forEach { n ->
                    // Tautan di dalam teks Markdown bisa berupa node ketuk tanpa teks sendiri;
                    // nama induknya (paragraf) sudah dibacakan TalkBack.
                    val label = n.label().ifEmpty { n.parent?.label().orEmpty() }
                    if (label.isEmpty()) problems += "$name: elemen tanpa label di ${n.boundsInRoot}"
                }
        }
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    /** Target sentuh yang diperbaiki audit P2: harus >= 48 dp. */
    @Test fun homeSeeAllIs48Dp() {
        set(screens.getValue("home"))
        assertMinTap(compose.onNodeWithText("Semua tugas").fetchSemanticsNode(), "home/Semua tugas")
    }

    @Config(qualifiers = "w393dp-h2400dp-xxhdpi")
    @Test
    fun reviewChartsAre48Dp() {
        set(screens.getValue("review"))
        assertMinTap(compose.onNodeWithTag("heatmap").fetchSemanticsNode(), "review/heatmap")
        assertMinTap(compose.onNodeWithTag("review-daily-chart").fetchSemanticsNode(), "review/grafik 30 hari")
    }

    @Test fun saveRetryIsExplicit48DpButton() {
        compose.setContent {
            TaskifyTheme(darkTheme = false) { SaveIndicator(SaveState.Error, onRetry = {}) }
        }
        compose.waitForIdle()
        assertMinTap(compose.onNodeWithContentDescription("Gagal menyimpan, coba lagi").fetchSemanticsNode(), "editor/retry")
        compose.onNodeWithText("Coba lagi").assertExists()
    }

    /** Tangkap harus tetap di tengah dok saat tab aktif berubah. */
    @Test fun dockCaptureStaysCentered() {
        val selected = mutableStateOf<String?>(null)
        compose.setContent {
            TaskifyTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize()) {
                    TaskifyDock(
                        leading =
                            listOf(
                                DockDestination("home", "Hari Ini", TaskifyModule.Home.icon, MaterialTheme.colorScheme.primary),
                                DockDestination("pin", "Catatan", TaskifyModule.Notes.icon, MaterialTheme.colorScheme.primary),
                            ),
                        trailing =
                            listOf(
                                DockDestination("calendar", "Kalender", TaskifyModule.Calendar.icon, MaterialTheme.colorScheme.primary),
                                DockDestination("room", "Ruang", TaskifyModule.Home.icon, MaterialTheme.colorScheme.primary),
                            ),
                        selectedKey = selected.value,
                        onSelect = { selected.value = it.key },
                        onCapture = {},
                        onCaptureLongPress = {},
                        onPull = {},
                        onPullEnd = {},
                        onOpenSearch = {},
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        compose.waitForIdle()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        listOf(null, "home", "pin", "calendar", "room").forEach { key ->
            selected.value = key
            compose.waitForIdle()
            val capture = compose.onNodeWithContentDescription("Tangkap cepat").fetchSemanticsNode()
            assertMinTap(capture, "dock/Tangkap ($key)")
            val dx = abs(capture.boundsInRoot.center.x - root.center.x)
            assertTrue(dx <= 1.5f, "Tangkap bergeser ${dx}px saat selectedKey=$key")
        }
    }

    private fun largeFontShot(
        screen: String,
        shot: String,
    ) {
        set(screens.getValue(screen), 1.6f)
        val root = compose.onRoot().fetchSemanticsNode()
        assertTrue(root.boundsInRoot.width > 0f && root.boundsInRoot.height > 0f, "$screen: root kosong pada font 160%")
        val nodes = mutableListOf<SemanticsNode>()
        root.walk(nodes)
        assertTrue(nodes.size > 5, "$screen: snapshot/pohon semantik kosong pada font 160%")
        compose.onRoot().captureRoboImage("screenshots/$shot.png")
    }

    /** Bilah atas editor tidak boleh memotong tombol pada font 160%. */
    private fun editorTopBarFits(screen: String) {
        largeFontShot(screen, "a11y_font160_${screen.replace('-', '_')}")
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        listOf("Kembali", "Bagikan", "Lainnya").forEach { label ->
            val n = compose.onNodeWithContentDescription(label).fetchSemanticsNode()
            val b = n.boundsInRoot
            assertTrue(
                b.left >= root.left - 1f && b.right <= root.right + 1f,
                "$screen: $label terpotong keluar root ($b vs $root)",
            )
        }
    }

    @Test fun largeFontHome() {
        set(screens.getValue("home"), 1.6f)
        compose.onRoot().captureRoboImage("screenshots/a11y_font160_home.png")
    }

    /** Angka cincin progres ikut skala 160% (bukan terpotong di cincin 40 dp yang tetap). */
    @Config(qualifiers = "w393dp-h2400dp-xxhdpi")
    @Test
    fun homeRingLabelSurvives160() {
        set(screens.getValue("home"), 1.6f)
        compose.onNodeWithText("2/5", useUnmergedTree = true).assertExists()
    }

    /** Cincin hitung mundur Sandi ikut membesar pada 160% supaya angka tidak menabrak busur. */
    @Test
    fun sandiCountdownRingGrowsAt160() {
        set(screens.getValue("sandi"), 1.6f)
        val rings = compose.onAllNodesWithContentDescription("18 detik lagi", useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(rings.isNotEmpty(), "cincin hitung mundur tidak ditemukan pada tab Kode")
        val base = with(compose.density) { 38.dp.toPx() }
        rings.forEach { ring ->
            assertTrue(
                ring.boundsInRoot.width > base * 1.4f,
                "cincin 160% masih ${ring.boundsInRoot.width}px (dasar ${base}px)",
            )
        }
    }

    @Test fun largeFontTasks() {
        set(screens.getValue("tasks"), 1.6f)
        compose.onRoot().captureRoboImage("screenshots/a11y_font160_tasks.png")
    }

    @Test fun largeFontFinance() {
        set(screens.getValue("finance"), 1.6f)
        compose.onRoot().captureRoboImage("screenshots/a11y_font160_finance.png")
    }

    @Test fun largeFontSandi() {
        set(screens.getValue("sandi"), 1.6f)
        compose.onRoot().captureRoboImage("screenshots/a11y_font160_sandi.png")
    }

    @Test fun largeFontJournalEditor() = editorTopBarFits("editor-journal")

    @Test fun largeFontNoteEditor() = editorTopBarFits("editor-note")

    @Test fun largeFontVault() = largeFontShot("vault", "a11y_font160_vault")

    @Test fun largeFontFiles() = largeFontShot("files", "a11y_font160_files")

    @Test fun largeFontWellbeing() = largeFontShot("wellbeing", "a11y_font160_wellbeing")

    @Test fun largeFontAi() = largeFontShot("ai", "a11y_font160_ai")

    @Test fun largeFontSpotlight() = largeFontShot("spotlight", "a11y_font160_spotlight")
}
