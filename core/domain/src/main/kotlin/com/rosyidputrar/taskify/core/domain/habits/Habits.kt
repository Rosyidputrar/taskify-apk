package com.rosyidputrar.taskify.core.domain.habits

import com.rosyidputrar.taskify.core.domain.device.UsageMath
import com.rosyidputrar.taskify.core.domain.time.Dates

/** Arah target: capai paling sedikit, atau jangan lewati. */
enum class HabitGoal(val value: String) { AtLeast("min"), AtMost("max") }

enum class HabitUnit { Count, Minutes }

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
    Mention("mention", "Disebut di tulisan", "Jurnal, tugas, catatan", HabitUnit.Count, HabitGoal.AtLeast, 1, goalChoice = true),
    Learn("learn", "Belajar & fokus", "Mode Fokus, aplikasi belajar", HabitUnit.Minutes, HabitGoal.AtLeast, 30, usage = true),
    Social("social", "Media sosial", "Kesehatan Digital", HabitUnit.Minutes, HabitGoal.AtMost, 60, usage = true),
    Doomscroll("doomscroll", "Doomscrolling", "Kesehatan Digital", HabitUnit.Count, HabitGoal.AtMost, 0, usage = true),
    Games("games", "Main game", "Kesehatan Digital", HabitUnit.Minutes, HabitGoal.AtMost, 60, usage = true),
    Video("video", "Nonton video", "Kesehatan Digital", HabitUnit.Minutes, HabitGoal.AtMost, 60, usage = true),
    Screen("screen", "Waktu layar", "Kesehatan Digital", HabitUnit.Minutes, HabitGoal.AtMost, 240, usage = true),
    Manual("manual", "Dicentang sendiri", "Manual", HabitUnit.Count, HabitGoal.AtLeast, 1, goalChoice = true),
    ;

    companion object {
        fun of(value: String?) = entries.firstOrNull { it.value == value }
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
}

/** @param value null = tidak ada data. @param manual nilainya diisi/dikoreksi pengguna. */
data class HabitDay(val day: String, val value: Int?, val status: DayStatus, val manual: Boolean = false)

data class HabitProgress(val habit: Habit, val days: List<HabitDay>, val streak: Int, val best: Int, val rate30: Int?) {
    val today: HabitDay get() = days.last()
}

object HabitMath {
    /** Riwayat yang dinilai (hari). */
    const val HISTORY_DAYS = 366
    const val MAX_NAME = 80
    const val MAX_KEYWORDS = 300
    const val MAX_TARGET = 1440

    /** "Hari ini" sebuah kebiasaan: pemakaian HP mengikuti jam ganti hari di Kesehatan Digital, tulisan memakai kalender. */
    fun today(metric: HabitMetric, now: Long, dayStartHour: Int): String = UsageMath.dayOf(now, if (metric.usage) dayStartHour else 0)

    fun meets(habit: Habit, value: Int): Boolean = if (habit.goal == HabitGoal.AtLeast) value >= habit.target else value <= habit.target

    fun status(habit: Habit, value: Int?, isToday: Boolean): DayStatus = when {
        value == null -> DayStatus.Unknown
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
     */
    fun progress(habit: Habit, today: String, entries: List<HabitEntry>, content: Map<String, Int>, contentSince: String?): HabitProgress {
        val byDay = entries.groupBy { it.day }
        val fromContent = !habit.metric.usage && habit.metric != HabitMetric.Manual
        val days = (HISTORY_DAYS - 1 downTo 0).map { back ->
            val day = Dates.addDays(today, -back.toLong())
            val (raw, manual) = value(habit, day, byDay[day].orEmpty(), content[day])
            val before = fromContent && !manual && (contentSince == null || day < contentSince) && day != today
            val v = if (before) null else raw
            HabitDay(day, v, status(habit, v, day == today), manual)
        }
        val runs = runs(days)
        val last30 = days.takeLast(30).filter { it.status == DayStatus.Met || it.status == DayStatus.Missed }
        return HabitProgress(
            habit, days, streak = runs.last(), best = runs.max(),
            rate30 = if (last30.isEmpty()) null else last30.count { it.status == DayStatus.Met } * 100 / last30.size,
        )
    }

    /** Panjang rentetan; elemen terakhir = yang sedang berjalan. Hari tanpa data tidak menambah maupun memutus. */
    private fun runs(days: List<HabitDay>): List<Int> {
        val out = mutableListOf(0)
        for (d in days) when (d.status) {
            DayStatus.Met -> out[out.lastIndex] = out.last() + 1
            DayStatus.Missed -> out += 0
            DayStatus.Pending, DayStatus.Unknown -> Unit
        }
        return out
    }

    /** "olahraga, lari pagi" → kata kunci bersih, tanpa kembar. */
    fun parseKeywords(text: String): List<String> =
        text.split(',', '\n').map { it.trim().lowercase().replace(Regex("\\s+"), " ") }.filter { it.isNotEmpty() }.distinct()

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
data class HabitIdea(val name: String, val metric: HabitMetric, val target: Int = metric.defaultTarget, val keywords: List<String> = emptyList()) {
    companion object {
        val all = listOf(
            HabitIdea("Batasi media sosial", HabitMetric.Social),
            HabitIdea("Tanpa doomscrolling", HabitMetric.Doomscroll),
            HabitIdea("Batasi main game", HabitMetric.Games),
            HabitIdea("Belajar", HabitMetric.Learn),
            HabitIdea("Menulis jurnal", HabitMetric.Journal),
            HabitIdea("Selesaikan tugas", HabitMetric.Tasks),
            HabitIdea("Olahraga", HabitMetric.Mention, keywords = listOf("olahraga", "lari", "gym", "jogging", "senam", "push up", "badminton", "futsal", "bersepeda")),
            HabitIdea("Minum air cukup", HabitMetric.Manual),
        )
    }
}
