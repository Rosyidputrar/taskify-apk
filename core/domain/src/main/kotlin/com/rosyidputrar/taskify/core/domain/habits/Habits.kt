package com.rosyidputrar.taskify.core.domain.habits

import com.rosyidputrar.taskify.core.domain.device.UsageMath
import com.rosyidputrar.taskify.core.domain.time.Dates
import kotlin.math.pow
import kotlin.math.roundToInt

/** Arah target: capai paling sedikit, atau jangan lewati. */
enum class HabitGoal(val value: String) { AtLeast("min"), AtMost("max") }

/** [step] = langkah tombol +/- pada target. */
enum class HabitUnit(val step: Int) { Count(1), Minutes(15), Words(25) }

/**
 * Sumber angka sebuah kebiasaan. [value] tersimpan di server: JANGAN diubah.
 * @param usage dihitung dari pemakaian HP ini (satu angka per hari per perangkat disinkronkan);
 *   selain itu dihitung langsung dari data tersinkron, atau diisi manual.
 */
enum class HabitMetric(
    val value: String, val label: String, val source: String, val unit: HabitUnit, val defaultGoal: HabitGoal,
    val defaultTarget: Int, val usage: Boolean = false, val goalChoice: Boolean = false,
) {
    Journal("journal", "Menulis jurnal", "Jurnal", HabitUnit.Count, HabitGoal.AtLeast, 1),
    Tasks("tasks", "Tugas selesai", "Tugas", HabitUnit.Count, HabitGoal.AtLeast, 3),
    Notes("notes", "Membuat catatan", "Catatan", HabitUnit.Count, HabitGoal.AtLeast, 1),
    Words("words", "Panjang jurnal", "Jurnal", HabitUnit.Words, HabitGoal.AtLeast, 100),
    Spending("spending", "Transaksi belanja", "Keuangan", HabitUnit.Count, HabitGoal.AtMost, 2),
    Mention("mention", "Disebut di tulisan", "Jurnal, tugas, catatan", HabitUnit.Count, HabitGoal.AtLeast, 1, goalChoice = true),
    Learn("learn", "Belajar & fokus", "Mode Fokus, aplikasi belajar", HabitUnit.Minutes, HabitGoal.AtLeast, 30, usage = true),
    Social("social", "Media sosial", "Kesehatan Digital", HabitUnit.Minutes, HabitGoal.AtMost, 60, usage = true),
    Doomscroll("doomscroll", "Doomscrolling", "Kesehatan Digital", HabitUnit.Count, HabitGoal.AtMost, 0, usage = true),
    Games("games", "Main game", "Kesehatan Digital", HabitUnit.Minutes, HabitGoal.AtMost, 60, usage = true),
    Video("video", "Nonton video", "Kesehatan Digital", HabitUnit.Minutes, HabitGoal.AtMost, 60, usage = true),
    Screen("screen", "Waktu layar", "Kesehatan Digital", HabitUnit.Minutes, HabitGoal.AtMost, 240, usage = true),
    Unlocks("unlocks", "Buka kunci HP", "Kesehatan Digital", HabitUnit.Count, HabitGoal.AtMost, 60, usage = true),
    Night("night", "HP larut malam", "Kesehatan Digital, 23.00–04.00", HabitUnit.Minutes, HabitGoal.AtMost, 15, usage = true),
    Sleep("sleep", "Tidur (perkiraan)", "Jeda HP semalam", HabitUnit.Minutes, HabitGoal.AtLeast, 420, usage = true),
    Manual("manual", "Dicentang sendiri", "Manual", HabitUnit.Count, HabitGoal.AtLeast, 1, goalChoice = true),
    ;

    companion object {
        fun of(value: String?) = entries.firstOrNull { it.value == value }
    }
}

/**
 * Kapan kebiasaan dinilai. [weekdays] = bit 0 Senin … bit 6 Minggu. [perWeek] > 0 = cukup sekian hari
 * dalam seminggu, hari mana saja ([weekdays] diabaikan).
 */
data class HabitSchedule(val weekdays: Int = EVERY_DAY, val perWeek: Int = 0) {
    val weekly: Boolean get() = perWeek > 0
    fun includes(day: String): Boolean = weekly || weekdays shr Dates.weekdayOf(day) and 1 == 1

    companion object {
        const val EVERY_DAY = 127
        /** Nilai dari server/versi lain dirapikan, bukan dipercaya. */
        fun of(weekdays: Int?, perWeek: Int?) = HabitSchedule(weekdays?.takeIf { it in 1..EVERY_DAY } ?: EVERY_DAY, perWeek?.takeIf { it in 1..7 } ?: 0)
    }
}

data class Habit(
    val id: String,
    val name: String,
    val metric: HabitMetric,
    val goal: HabitGoal,
    val target: Int,
    val keywords: List<String> = emptyList(),
    val notify: Boolean = true,
    val position: Double = 0.0,
    /** Tanggal dibuat (yyyy-MM-dd): isian manual sebelum itu tidak dianggap gagal. */
    val createdDay: String,
    val schedule: HabitSchedule = HabitSchedule(),
)

/** Satu baris tersimpan. [device] = [MANUAL] untuk isian/koreksi pengguna. */
data class HabitEntry(val habitId: String, val day: String, val device: String, val value: Int) {
    /** Hasil pemulihan backup dari akun lain. */
    val restored: Boolean get() = device.startsWith(RESTORED)

    companion object {
        const val MANUAL = "manual"
        const val RESTORED = "restored:"
    }
}

enum class DayStatus {
    Met, Missed,
    /** Hari ini, belum bisa dinilai (target minimal belum tercapai / batas belum terlewati). */
    Pending,
    /** Tidak ada data: izin belum ada, HP lain, atau sebelum kebiasaan dibuat. BUKAN keberhasilan. */
    Unknown,
    /** Tidak dijadwalkan (atau jatah mingguan masih bebas): tidak menambah maupun memutus. */
    Rest,
}

/** @param value null = tidak ada data. @param manual nilainya diisi/dikoreksi pengguna. */
data class HabitDay(val day: String, val value: Int?, val status: DayStatus, val manual: Boolean = false)

/**
 * @param streak dalam hari, atau minggu bila jadwalnya mingguan.
 * @param strength 0–100: seberapa mapan kebiasaan ini. Naik perlahan dan turun perlahan, jadi satu hari
 *   gagal tidak menghapus berbulan-bulan seperti pada rentetan. null = belum ada hari yang dinilai.
 * @param weekDone hari tercapai minggu ini.
 */
data class HabitProgress(
    val habit: Habit, val days: List<HabitDay>, val streak: Int, val best: Int, val rate30: Int?, val strength: Int? = null, val weekDone: Int = 0,
) {
    val today: HabitDay get() = days.last()
}

object HabitMath {
    /** Riwayat yang dinilai (hari). */
    const val HISTORY_DAYS = 366
    const val MAX_NAME = 80
    const val MAX_KEYWORDS = 300
    const val MAX_TARGET = 1440

    /** "Hari ini" sebuah kebiasaan: pemakaian HP mengikuti jam ganti hari di Kesehatan Digital, tulisan memakai kalender. */
    fun today(metric: HabitMetric, now: Long, dayStartHour: Int): String = UsageMath.dayOf(
        now,
        // Malam belum selesai sebelum pukul 04.00.
        when { metric == HabitMetric.Night -> HabitUsage.NIGHT_END_HOUR; metric.usage -> dayStartHour; else -> 0 },
    )

    fun meets(habit: Habit, value: Int): Boolean = if (habit.goal == HabitGoal.AtLeast) value >= habit.target else value <= habit.target

    fun status(habit: Habit, day: String, value: Int?, isToday: Boolean): DayStatus = when {
        // Bonus yang disengaja: dikerjakan di luar jadwal tetap tercatat tercapai; tidak dikerjakan = libur.
        !habit.schedule.includes(day) -> if (value != null && habit.goal == HabitGoal.AtLeast && meets(habit, value)) DayStatus.Met else DayStatus.Rest
        value == null -> DayStatus.Unknown
        habit.schedule.weekly && !isToday && !meets(habit, value) -> DayStatus.Rest
        !isToday -> if (meets(habit, value)) DayStatus.Met else DayStatus.Missed
        habit.goal == HabitGoal.AtLeast -> if (meets(habit, value)) DayStatus.Met else DayStatus.Pending
        // Batas maksimal baru pasti tercapai setelah harinya lewat; terlewati sudah pasti gagal.
        else -> if (meets(habit, value)) DayStatus.Pending else DayStatus.Missed
    }

    /**
     * Nilai satu hari. Koreksi manual mengalahkan segalanya; pemakaian HP dijumlah antar perangkat.
     * @param content jumlah dari jurnal/tugas/catatan (null untuk sumber lain).
     */
    fun value(habit: Habit, day: String, entries: List<HabitEntry>, content: Int?): Pair<Int?, Boolean> {
        entries.firstOrNull { it.device == HabitEntry.MANUAL }?.let { return it.value to true }
        val auto = when {
            // Hasil pulihan hanya mengisi yang kosong: HP yang sama sedang mencatat ulang hari itu dengan akun baru.
            habit.metric.usage -> entries.filterNot { it.restored }.ifEmpty { entries }.takeIf { it.isNotEmpty() }?.sumOf { it.value }
            habit.metric == HabitMetric.Manual -> if (day < habit.createdDay) null else 0
            else -> content ?: 0
        }
        return auto to false
    }

    /**
     * @param entries baris tersimpan kebiasaan ini. @param content hari → jumlah dari data tersinkron.
     * @param contentSince hari pertama akun punya tulisan/tugas; sebelum itu "tidak ada data", bukan gagal.
     * @param blind hari yang isinya tidak bisa dibaca penuh (terkunci): hanya dinilai bila tetap tercapai.
     */
    fun progress(
        habit: Habit, today: String, entries: List<HabitEntry>, content: Map<String, Int>, contentSince: String?, blind: Set<String> = emptySet(),
    ): HabitProgress {
        val byDay = entries.groupBy { it.day }
        val fromContent = !habit.metric.usage && habit.metric != HabitMetric.Manual
        val judged = (HISTORY_DAYS - 1 downTo 0).map { back ->
            val day = Dates.addDays(today, -back.toLong())
            val (raw, manual) = value(habit, day, byDay[day].orEmpty(), content[day])
            val before = fromContent && !manual && (contentSince == null || day < contentSince) && day != today
            val unread = !manual && day in blind && raw != null && !meets(habit, raw)
            val v = if (before || unread) null else raw
            HabitDay(day, v, status(habit, day, v, day == today), manual)
        }
        val monday = Dates.addDays(today, -Dates.weekdayOf(today).toLong())
        val weekDone = judged.takeLast(7).count { it.day >= monday && it.status == DayStatus.Met }
        // Jatah minggu ini sudah terpenuhi: sisa minggunya bebas, bukan "belum tercapai".
        val quotaMet = habit.schedule.weekly && weekDone >= habit.schedule.perWeek
        val days = if (quotaMet && judged.last().status == DayStatus.Pending) judged.dropLast(1) + judged.last().copy(status = DayStatus.Rest) else judged
        val runs = runs(if (habit.schedule.weekly) weeks(habit, days) else days.map { it.status })
        val last30 = days.takeLast(30).filter { it.status == DayStatus.Met || it.status == DayStatus.Missed }
        return HabitProgress(
            habit, days, streak = runs.last(), best = runs.max(),
            rate30 = when {
                habit.schedule.weekly -> weeks(habit, days).takeLast(5).filter { it == DayStatus.Met || it == DayStatus.Missed }.let { w -> if (w.isEmpty()) null else w.count { it == DayStatus.Met } * 100 / w.size }
                last30.isEmpty() -> null
                else -> last30.count { it.status == DayStatus.Met } * 100 / last30.size
            },
            strength = strength(habit, days),
            weekDone = weekDone,
        )
    }

    /** Panjang rentetan; elemen terakhir = yang sedang berjalan. Hari tanpa data tidak menambah maupun memutus. */
    private fun runs(statuses: List<DayStatus>): List<Int> {
        val out = mutableListOf(0)
        for (s in statuses) when (s) {
            DayStatus.Met -> out[out.lastIndex] = out.last() + 1
            DayStatus.Missed -> out += 0
            DayStatus.Pending, DayStatus.Unknown, DayStatus.Rest -> Unit
        }
        return out
    }

    /** Status per minggu Senin–Minggu untuk jadwal "sekian kali seminggu"; elemen terakhir = minggu berjalan. */
    private fun weeks(habit: Habit, days: List<HabitDay>): List<DayStatus> {
        val groups = days.groupBy { Dates.addDays(it.day, -Dates.weekdayOf(it.day).toLong()) }.entries.sortedBy { it.key }.map { it.value }
        return groups.mapIndexed { i, week ->
            when {
                week.count { it.status == DayStatus.Met } >= habit.schedule.perWeek -> DayStatus.Met
                i == groups.lastIndex -> DayStatus.Pending
                // Minggu yang datanya tidak lengkap (baru dibuat, HP mati) belum tentu gagal.
                week.size < 7 || week.any { it.status == DayStatus.Unknown } -> DayStatus.Unknown
                else -> DayStatus.Missed
            }
        }
    }

    /**
     * Rata-rata bergerak eksponensial dengan waktu paruh [HALF_LIFE] kesempatan (hari terjadwal, atau
     * minggu). Hari tanpa data dilewati. Dibagi bobot terkumpul supaya awalnya tidak selalu tampak lemah,
     * tetapi butuh beberapa kesempatan sebelum bisa mendekati 100.
     */
    private fun strength(habit: Habit, days: List<HabitDay>): Int? {
        val judged = (if (habit.schedule.weekly) weeks(habit, days) else days.map { it.status }).filter { it == DayStatus.Met || it == DayStatus.Missed }
        if (judged.isEmpty()) return null
        val halfLife = if (habit.schedule.weekly) HALF_LIFE / 3 else HALF_LIFE
        val keep = 0.5.pow(1.0 / halfLife)
        var score = 0.0
        for (s in judged) score = score * keep + (if (s == DayStatus.Met) 1 - keep else 0.0)
        val warmUp = minOf(1.0, judged.size / halfLife)
        val gathered = 1 - keep.pow(judged.size)
        return (score / gathered * warmUp * 100).roundToInt().coerceIn(0, 100)
    }

    private const val HALF_LIFE = 14.0

    /** "olahraga, lari pagi" → kata kunci bersih, tanpa kembar. */
    fun parseKeywords(text: String): List<String> =
        text.split(',', '\n').map { it.trim().lowercase().replace(Regex("\\s+"), " ") }.filter { it.isNotEmpty() }.distinct()

    /** Kata = rangkaian yang memuat huruf/angka; tanda Markdown (`-`, `#`, `[ ]`) tidak dihitung. */
    fun countWords(text: String): Int = text.split(Regex("\\s+")).count { w -> w.any(Char::isLetterOrDigit) }

    /** Untuk disimpan: kata kunci yang tidak muat dibuang utuh, bukan dipotong di tengah. */
    fun joinKeywords(words: List<String>): String {
        var kept = words
        while (kept.joinToString(", ").length > MAX_KEYWORDS) kept = kept.dropLast(1)
        return kept.joinToString(", ")
    }

    /** Kata utuh, tanpa membedakan huruf besar: "lari" tidak cocok dengan "pelarian". */
    fun mentions(text: String, keywords: List<String>): Boolean {
        val haystack = text.lowercase()
        return keywords.any { k ->
            var i = haystack.indexOf(k)
            while (i >= 0) {
                val before = haystack.getOrNull(i - 1)
                val after = haystack.getOrNull(i + k.length)
                if (before?.isLetterOrDigit() != true && after?.isLetterOrDigit() != true) return@any true
                i = haystack.indexOf(k, i + 1)
            }
            false
        }
    }
}

/** Usulan siap pakai saat layar masih kosong. */
data class HabitIdea(
    val name: String, val metric: HabitMetric, val target: Int = metric.defaultTarget, val keywords: List<String> = emptyList(), val schedule: HabitSchedule = HabitSchedule(),
) {
    companion object {
        val all = listOf(
            HabitIdea("Batasi media sosial", HabitMetric.Social),
            HabitIdea("Tanpa doomscrolling", HabitMetric.Doomscroll),
            HabitIdea("Batasi main game", HabitMetric.Games),
            HabitIdea("Belajar", HabitMetric.Learn),
            HabitIdea("Menulis jurnal", HabitMetric.Journal),
            HabitIdea("Selesaikan tugas", HabitMetric.Tasks),
            HabitIdea("Olahraga", HabitMetric.Mention, keywords = listOf("olahraga", "lari", "gym", "jogging", "senam", "push up", "badminton", "futsal", "bersepeda"), schedule = HabitSchedule(perWeek = 3)),
            HabitIdea("Tidur cukup", HabitMetric.Sleep),
            HabitIdea("Lepas HP larut malam", HabitMetric.Night),
            HabitIdea("Kurangi buka HP", HabitMetric.Unlocks),
            HabitIdea("Minum air cukup", HabitMetric.Manual),
        )
    }
}
