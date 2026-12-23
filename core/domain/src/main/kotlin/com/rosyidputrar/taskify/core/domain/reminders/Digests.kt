package com.rosyidputrar.taskify.core.domain.reminders

import com.rosyidputrar.taskify.core.domain.agents.AgentCall
import com.rosyidputrar.taskify.core.domain.agents.AgentText
import com.rosyidputrar.taskify.core.domain.habits.DayStatus
import com.rosyidputrar.taskify.core.domain.habits.HabitGoal
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.habits.HabitProgress
import com.rosyidputrar.taskify.core.domain.habits.habitAmount
import com.rosyidputrar.taskify.core.domain.review.PeriodStats
import com.rosyidputrar.taskify.core.domain.review.Range
import com.rosyidputrar.taskify.core.domain.time.Dates
import java.time.Instant
import java.time.LocalTime

/** Rentang tanpa gangguan (WIB), boleh melewati tengah malam. Awal = akhir berarti tidak ada. */
data class QuietHours(val from: String, val to: String) {
    operator fun contains(now: Long): Boolean {
        val start = LocalTime.parse(from)
        val end = LocalTime.parse(to)
        val t = Instant.ofEpochMilli(now).atOffset(Dates.WIB).toLocalTime()
        return if (start <= end) t >= start && t < end else t >= start || t < end
    }

    /** Jeda (ms) sampai jam tenang berakhir. */
    fun endsIn(now: Long): Long = ContextReminders.delayUntil(to, now)
}

/**
 * Isi notifikasi ringkasan.
 * @param summary hanya jumlah, jadi tetap boleh tampil saat isi notifikasi disembunyikan.
 * @param lines memuat nama & nominal: jangan ditampilkan saat isi disembunyikan.
 */
data class Digest(val title: String, val summary: String, val lines: List<String>)

object Digests {
    private const val NAMES = 3
    /** Notifikasi yang terlambat sekian lama (HP mati, hemat baterai) sudah tidak ada gunanya. */
    private const val STALE_DAILY = 4 * 3_600_000L
    private const val STALE_WEEKLY = 36 * 3_600_000L

    /** null = tidak ada apa pun hari ini: tidak perlu mengganggu. */
    fun morning(tasks: List<String>, taskCount: Int, overdue: Int, bills: List<String>, habits: List<HabitProgress>): Digest? {
        val todo = open(habits)
        val counts = listOfNotNull(
            count(taskCount, "tugas"), count(overdue, "tugas terlambat"), count(bills.size, "tagihan"), count(todo.size, "kebiasaan"),
        )
        if (counts.isEmpty()) return null
        return Digest(
            "Hari ini", counts.joinToString(", "),
            listOfNotNull(
                names("Tugas", tasks, taskCount), if (overdue > 0) "Terlambat: $overdue tugas" else null,
                names("Tagihan", bills, bills.size), names("Kebiasaan", todo.map { it.habit.name }, todo.size),
            ),
        )
    }

    /** Kebiasaan yang masih bisa dikejar hari ini. Batas maksimal tidak perlu "dikerjakan"; tidur semalam sudah lewat. */
    fun open(habits: List<HabitProgress>): List<HabitProgress> =
        habits.filter { it.habit.goal == HabitGoal.AtLeast && it.habit.metric != HabitMetric.Sleep && it.today.status == DayStatus.Pending }

    /** "Sekian kali seminggu" baru ditagih saat sisa harinya tinggal pas. */
    private fun lastChance(p: HabitProgress): Boolean =
        !p.habit.schedule.weekly || p.habit.schedule.perWeek - p.weekDone >= 7 - Dates.weekdayOf(p.today.day)

    /** Yang diingatkan malam ini, mengikuti saklar notifikasi masing-masing kebiasaan. */
    fun remaining(habits: List<HabitProgress>): List<HabitProgress> = open(habits).filter { it.habit.notify && lastChance(it) }

    fun evening(habits: List<HabitProgress>): Digest? {
        val left = remaining(habits)
        if (left.isEmpty()) return null
        return Digest(
            "Kebiasaan hari ini", "${left.size} belum tercapai",
            left.map { p -> "${p.habit.name}: ${habitAmount(p.habit.metric, p.today.value ?: 0)} dari ${habitAmount(p.habit.metric, p.habit.target)}" },
        )
    }

    /** @param insight temuan terkuat dari Wawasan. null = minggu itu tidak ada catatan sama sekali. */
    fun weekly(range: Range, now: PeriodStats, before: PeriodStats, habits: List<HabitProgress>, insight: String?, money: (Long) -> String): Digest? {
        val judged = habits.flatMap { p -> p.days.filter { it.day in range } }.filter { it.status == DayStatus.Met || it.status == DayStatus.Missed }
        val rate = if (judged.isEmpty()) null else judged.count { it.status == DayStatus.Met } * 100 / judged.size
        if (now.tasksDone == 0 && now.journalDays == 0 && now.txCount == 0 && rate == null) return null
        return Digest(
            "Minggu lalu",
            listOfNotNull("${now.tasksDone} tugas selesai", "jurnal ${now.journalDays} hari", rate?.let { "kebiasaan $it%" }).joinToString(", "),
            listOfNotNull(
                "Tugas selesai: ${now.tasksDone} (sebelumnya ${before.tasksDone})",
                "Jurnal: ${now.journalDays} dari 7 hari",
                if (now.txCount > 0) "Pengeluaran: ${money(now.expense)} (sebelumnya ${money(before.expense)})" else null,
                rate?.let { "Kebiasaan tercapai: $it%" },
                insight,
            ),
        )
    }

    /** Jeda (ms) sampai Senin jam [time] berikutnya. */
    fun delayUntilMonday(time: String, now: Long): Long {
        val first = ContextReminders.delayUntil(time, now)
        val weekday = Dates.weekdayOf(Dates.today(now + first))
        return first + (7 - weekday) % 7 * DAY_MS
    }

    /** Perubahan agen AI pada [today] (WIB). Yang sudah diurungkan tidak dihitung; null = tidak ada. */
    fun agents(calls: List<AgentCall>, today: String): Digest? {
        val mine = calls.filter { !it.undone && Dates.parseTimestampMillis(it.createdAt)?.let(Dates::today) == today }
        if (mine.isEmpty()) return null
        val lines = mine.groupBy { it.agentName }.map { (name, l) -> "$name membuat ${l.size} perubahan" } +
            mine.take(NAMES).map { "• ${AgentText.action(it.tool)} ${it.title ?: "(sudah dihapus)"}" } +
            listOfNotNull("+${mine.size - NAMES} lagi".takeIf { mine.size > NAMES })
        return Digest("Agen AI hari ini", "${mine.size} perubahan", lines)
    }

    /** Masih layak tampil? Terlambat jauh, berganti hari, atau terlambat sampai masuk jam tenang = tidak. */
    fun timely(due: Long, now: Long, weekly: Boolean, quiet: QuietHours?): Boolean = when {
        now - due > (if (weekly) STALE_WEEKLY else STALE_DAILY) -> false
        !weekly && Dates.today(due) != Dates.today(now) -> false
        // Jam yang dipilih sendiri di dalam jam tenang memang disengaja.
        quiet != null && now in quiet && due !in quiet -> false
        else -> true
    }

    private fun count(n: Int, what: String) = if (n > 0) "$n $what" else null

    private fun names(label: String, names: List<String>, total: Int): String? {
        if (total == 0) return null
        val shown = names.take(NAMES)
        if (shown.isEmpty()) return "$label: $total"
        return "$label: " + shown.joinToString(", ") + if (total > shown.size) ", +${total - shown.size} lagi" else ""
    }

    private const val DAY_MS = 86_400_000L
}

/**
 * Peringatan "hampir lewat batas". Pemakaian hanya dibaca tiap jam, jadi pemeriksaan berikutnya
 * dimajukan ke saat PALING CEPAT jatahnya bisa tersisa [near]: pemakaian tidak mungkin lebih cepat dari jam.
 */
object LimitWatch {
    private const val HOURLY = 60
    private const val BUSY = 5
    private const val IDLE = 15

    /** Sisa menit yang sudah dianggap "hampir": 10 menit, atau separuh jatah untuk batas yang kecil. */
    fun near(target: Int): Int = minOf(10, target / 2)

    fun isNear(value: Int, target: Int): Boolean = target - value in 0..near(target) && near(target) > 0

    /** Menit sampai pemeriksaan berikutnya; null = cukup menunggu pemeriksaan tiap jam. */
    fun nextCheck(value: Int, target: Int, growing: Boolean): Int? =
        (target - value - near(target)).coerceAtLeast(if (growing) BUSY else IDLE).takeIf { it < HOURLY && near(target) > 0 }
}
