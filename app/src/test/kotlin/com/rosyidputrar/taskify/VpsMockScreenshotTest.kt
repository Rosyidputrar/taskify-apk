package com.rosyidputrar.taskify

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.domain.vps.VpsDisk
import com.rosyidputrar.taskify.core.domain.vps.VpsHealth
import com.rosyidputrar.taskify.core.domain.vps.VpsHost
import com.rosyidputrar.taskify.core.domain.vps.VpsRange
import com.rosyidputrar.taskify.core.domain.vps.VpsSample
import com.rosyidputrar.taskify.feature.vps.TerminalMockContent
import com.rosyidputrar.taskify.feature.vps.VpsAddContent
import com.rosyidputrar.taskify.feature.vps.VpsDetailContent
import com.rosyidputrar.taskify.feature.vps.VpsDetailUi
import com.rosyidputrar.taskify.feature.vps.VpsHostUi
import com.rosyidputrar.taskify.feature.vps.VpsListContent
import com.rosyidputrar.taskify.feature.vps.VpsWidgetPreview
import java.time.Instant
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Data contoh deterministik (jam tetap: 14.02 WIB). Angka dibuat masuk akal, bukan acak, supaya
 * grafik punya bentuk yang benar: gelombang beban, satu celah karena agent mati, dan disk /var
 * yang mendekati ambang.
 */
object SampleVps {
    val NOW: Instant = Instant.parse("2026-12-10T07:02:00Z")

    private const val MEM_TOTAL = 3_904_753_664L

    val jakarta = VpsHost(
        id = "h1",
        name = "VPS Jakarta",
        intervalS = 60,
        lastSeenAt = NOW.minusSeconds(12),
        disks = listOf(
            VpsDisk("/", 24_920_000_000L, 63_290_000_000L),
            VpsDisk("/var", 41_230_000_000L, 50_000_000_000L),
        ),
    )

    val frankfurt = VpsHost(
        id = "h2",
        name = "VPS Frankfurt",
        intervalS = 60,
        lastSeenAt = NOW.minusSeconds(7_400),
        disks = listOf(VpsDisk("/", 44_040_000_000L, 48_000_000_000L)),
    )

    private fun series(
        range: VpsRange,
        count: Int,
        step: Long,
        gap: IntRange?,
        base: Double,
        end: Instant,
    ): List<VpsSample> {
        val from = end.minusSeconds(range.seconds)
        return List(count) { i ->
            val cpu = if (gap != null && i in gap) {
                null
            } else {
                (base + 11 * sin(i / 6.0) + 6 * sin(i / 2.3) + 3 * sin(i / 11.0)).coerceIn(1.0, 97.0)
            }
            VpsSample(
                ts = from.plusSeconds(step * i),
                cpuPct = cpu,
                load1 = cpu?.div(40.0),
                uptimeS = 1_036_800L + step * i,
                memUsed = (1_820_000_000 + 220_000_000 * sin(i / 5.0)).toLong(),
                memTotal = MEM_TOTAL,
                diskMount = "/var",
                diskUsed = 41_230_000_000L,
                diskTotal = 50_000_000_000L,
                netRxBps = (7_000 + 26_000 * abs(sin(i / 3.1))).toLong(),
                netTxBps = (3_000 + 18_000 * abs(sin(i / 4.7 + 1.2))).toLong(),
            )
        }
    }

    fun day(end: Instant = NOW, gap: Boolean = true, base: Double = 34.0): List<VpsSample> =
        series(VpsRange.Day, 96, 900, if (gap) 41..47 else null, base, end)

    fun spark(end: Instant = NOW, base: Double = 12.0): List<VpsSample> =
        series(VpsRange.Hour, 60, 60, null, base, end)

    fun hosts(): List<VpsHostUi> = listOf(
        VpsHostUi(jakarta, VpsHealth.Online, 12, spark().last(), spark()),
        VpsHostUi(frankfurt, VpsHealth.Offline, 7_400, null, emptyList()),
    )

    fun detailOnline(): VpsDetailUi = VpsDetailUi(
        host = jakarta,
        range = VpsRange.Day,
        points = day(),
        health = VpsHealth.Online,
        ageSeconds = 12,
        disks = jakarta.disks,
        scrubAt = 60,
    )

    fun detailOffline(): VpsDetailUi = VpsDetailUi(
        host = frankfurt,
        range = VpsRange.Day,
        points = day(end = NOW.minusSeconds(7_400), gap = false, base = 58.0),
        health = VpsHealth.Offline,
        ageSeconds = 7_400,
        disks = frankfurt.disks,
        error = "Tidak dapat memperbarui",
    )
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VpsMockScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            TaskifyTheme(darkTheme = dark) {
                Surface(color = MaterialTheme.colorScheme.background) { content() }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("screenshots/$name.png")
    }

    @Config(qualifiers = "w393dp-h852dp-xxhdpi")
    @Test
    fun listLight() = shot("vps_list_light") {
        VpsListContent(SampleVps.hosts(), onOpenHost = {}, onAdd = {})
    }

    @Config(qualifiers = "w393dp-h852dp-xxhdpi")
    @Test
    fun listDark() = shot("vps_list_dark", dark = true) {
        VpsListContent(SampleVps.hosts(), onOpenHost = {}, onAdd = {})
    }

    @Config(qualifiers = "w393dp-h852dp-xxhdpi")
    @Test
    fun listEmpty() = shot("vps_list_empty_light") {
        VpsListContent(emptyList(), onOpenHost = {}, onAdd = {})
    }

    @Config(qualifiers = "w393dp-h940dp-xxhdpi")
    @Test
    fun detailLight() = shot("vps_detail_light") {
        VpsDetailContent(
            state = SampleVps.detailOnline(),
            onBack = {},
            onTerminal = {},
            onRefresh = {},
            onRange = {},
        )
    }

    @Config(qualifiers = "w393dp-h940dp-xxhdpi")
    @Test
    fun detailOfflineDark() = shot("vps_detail_offline_dark", dark = true) {
        VpsDetailContent(SampleVps.detailOffline(), onBack = {}, onTerminal = {}, onRefresh = {}, onRange = {})
    }

    @Config(qualifiers = "w393dp-h880dp-xxhdpi")
    @Test
    fun addLight() = shot("vps_add_light") {
        VpsAddContent(onBack = {}, onCopyCommand = {}, onCopyToken = {})
    }

    @Config(qualifiers = "w393dp-h780dp-xxhdpi")
    @Test
    fun terminal() = shot("vps_terminal_dark", dark = true) {
        TerminalMockContent()
    }

    @Config(qualifiers = "w400dp-h240dp-xxhdpi")
    @Test
    fun widget() = shot("vps_widget_light") {
        VpsWidgetPreview()
    }
}
