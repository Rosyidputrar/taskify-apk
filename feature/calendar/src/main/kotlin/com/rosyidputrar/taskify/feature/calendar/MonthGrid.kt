package com.rosyidputrar.taskify.feature.calendar

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyMotion
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyModule
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.designsystem.theme.onSurfaceMuted
import com.rosyidputrar.taskify.core.domain.calendar.DayActivity
import com.rosyidputrar.taskify.core.domain.calendar.MonthCell
import com.rosyidputrar.taskify.core.domain.calendar.WEEKDAY_LABELS
import com.rosyidputrar.taskify.core.domain.calendar.buildMonthGrid
import com.rosyidputrar.taskify.core.domain.calendar.describeActivity
import com.rosyidputrar.taskify.core.domain.calendar.shiftMonth
import com.rosyidputrar.taskify.core.domain.time.Dates

internal fun CalendarKind.module(): TaskifyModule =
    when (this) {
        CalendarKind.Tasks -> TaskifyModule.Tasks
        CalendarKind.Journal -> TaskifyModule.Journal
        CalendarKind.Notes -> TaskifyModule.Notes
        CalendarKind.Finance -> TaskifyModule.Finance
        CalendarKind.Vault -> TaskifyModule.Vault
    }

internal fun DayActivity.has(kind: CalendarKind): Boolean =
    when (kind) {
        CalendarKind.Tasks -> tasks > 0
        CalendarKind.Journal -> journal > 0
        CalendarKind.Notes -> notes > 0
        CalendarKind.Finance -> transactions > 0
        CalendarKind.Vault -> vault > 0
    }

@Composable
fun WeekdayHeader(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth()) {
        WEEKDAY_LABELS.forEach {
            Text(
                it,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(vertical = 6.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

/**
 * Grid bulan. Geser horizontal = bulan sebelumnya/berikutnya (pola CompactCalendarView).
 * Tiap sel: angka hari, tint mood jurnal, dan batang warna bertumpuk per modul — bukan titik.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MonthGrid(
    month: String,
    grid: List<MonthCell>,
    today: String,
    selected: String,
    activity: Map<String, DayActivity>,
    visible: Set<CalendarKind>,
    onSelect: (String) -> Unit,
    onShift: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Pager berpusat di bulan saat layar pertama dibuka; geser mengikuti jari, bukan hanya
    // setelah gesture selesai. Halaman tetangga memakai grid tanggal tanpa data aktivitas
    // (data bulan itu baru dimuat setelah halaman berhenti).
    // Harus saveable: pagerState juga di-restore. Kalau anchor dihitung ulang dari bulan sekarang
    // saat item LazyColumn dipasang lagi, offset halaman relatif ke anchor lama akan dihitung dua
    // kali dan kalender melompat satu bulan.
    val anchor = rememberSaveable { month }
    val base = PAGE_BASE
    val pager = rememberPagerState(initialPage = base, pageCount = { PAGE_COUNT })
    // Halaman terakhir yang sudah kita sinkronkan dengan state. Delta swipe dihitung dari sini,
    // bukan dari `month` yang bisa tertinggal satu emisi (dua swipe cepat = +2, bukan +1).
    var lastHandled by remember { mutableStateOf(month) }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(month) {
        val target = (base + monthOffset(anchor, month)).coerceIn(0, PAGE_COUNT - 1)
        // Jangan timpa penanda halaman saat jari masih menggeser: perubahan bulan dari luar
        // (mis. tombol Hari ini) di tengah swipe bisa membuat delta settled dihitung dari titik
        // yang salah.
        if (!pager.isScrollInProgress) {
            lastHandled = month
            if (pager.currentPage != target) pager.animateScrollToPage(target)
        }
        ready = true
    }
    LaunchedEffect(pager.settledPage) {
        if (!ready) return@LaunchedEffect
        val pageMonth = shiftMonth(anchor, (pager.settledPage - base).toLong())
        val delta = monthOffset(lastHandled, pageMonth).toLong()
        if (delta != 0L) {
            lastHandled = pageMonth
            onShift(delta)
        }
    }
    HorizontalPager(
        state = pager,
        // Bulan 5 vs 6 baris membuat tinggi pager berubah saat swipe; animasikan agar agenda
        // di bawahnya tidak melompat seketika.
        modifier = modifier.fillMaxWidth().animateContentSize(TaskifyMotion.chromeExpand),
    ) { page ->
        val pageMonth = shiftMonth(anchor, (page - base).toLong())
        val cells = remember(pageMonth) { if (pageMonth == month) grid else buildMonthGrid(pageMonth) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            cells.chunked(7).forEach { week ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    week.forEach { cell ->
                        DayCell(
                            cell = cell,
                            isToday = cell.date == today,
                            isSelected = cell.date == selected,
                            activity = if (pageMonth == month) activity[cell.date] else null,
                            visible = visible,
                            onClick = { onSelect(cell.date) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

private const val PAGE_BASE = 1200
private const val PAGE_COUNT = 2400

private fun monthOffset(
    from: String,
    to: String,
): Int =
    java.time.temporal.ChronoUnit.MONTHS
        .between(java.time.YearMonth.from(Dates.parse(from)), java.time.YearMonth.from(Dates.parse(to)))
        .toInt()

@Composable
fun DayCell(
    cell: MonthCell,
    isToday: Boolean,
    isSelected: Boolean,
    activity: DayActivity?,
    visible: Set<CalendarKind>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val modules = TaskifyTheme.modules
    // Tint mood: makin baik mood-nya makin pekat tint jurnal.
    val moodTint =
        activity?.mood?.takeIf { CalendarKind.Journal in visible }?.let {
            modules.accent(TaskifyModule.Journal).copy(alpha = 0.04f + 0.035f * it)
        }
    val background =
        when {
            isSelected -> colors.primary
            moodTint != null -> moodTint
            else -> colors.surfaceContainerLow
        }
    val shape = RoundedCornerShape(10.dp)
    val description =
        buildString {
            append(Dates.format(cell.date, "EEEE, d MMMM"))
            if (isToday) append(", hari ini")
            activity?.let { describeActivity(it) }?.takeIf { it.isNotEmpty() }?.let { append(". ").append(it) }
        }
    Column(
        modifier
            .let { if (compact) it.height(56.dp) else it.aspectRatio(0.78f) }
            .clip(shape)
            .background(background)
            .border(if (isToday && !isSelected) 2.dp else 0.dp, if (isToday) colors.primary else Color.Transparent, shape)
            .semantics {
                role = Role.Button
                selected = isSelected
                contentDescription = description
            }.clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            cell.day.toString(),
            style = MaterialTheme.typography.titleMedium,
            color =
                when {
                    isSelected -> colors.onPrimary
                    !cell.inMonth -> colors.onSurfaceMuted
                    else -> colors.onSurface
                },
        )
        androidx.compose.foundation.layout
            .Spacer(Modifier.weight(1f))
        // Batang aktivitas bertumpuk, satu per modul yang punya aktivitas.
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CalendarKind.entries.filter { it in visible && activity?.has(it) == true }.take(if (compact) 3 else 5).forEach { kind ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (isSelected) colors.onPrimary.copy(alpha = 0.85f) else modules.accent(kind.module())),
                )
            }
        }
    }
}

/** Strip satu minggu — tampil di atas saat grid bulan tergulir keluar layar. */
@Composable
fun WeekStrip(
    week: List<String>,
    today: String,
    selected: String,
    activity: Map<String, DayActivity>,
    visible: Set<CalendarKind>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        week.forEach { date ->
            DayCell(
                cell = MonthCell(date, Dates.parse(date).dayOfMonth, inMonth = true),
                isToday = date == today,
                isSelected = date == selected,
                activity = activity[date],
                visible = visible,
                onClick = { onSelect(date) },
                modifier = Modifier.weight(1f),
                compact = true,
            )
        }
    }
}
