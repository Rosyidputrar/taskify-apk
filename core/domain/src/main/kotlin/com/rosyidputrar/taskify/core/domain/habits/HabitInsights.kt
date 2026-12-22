package com.rosyidputrar.taskify.core.domain.habits

import com.rosyidputrar.taskify.core.domain.device.formatDuration
import com.rosyidputrar.taskify.core.domain.time.Dates
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** "45 m", "1 j 30 m", "3 kali", "120 kata". */
fun habitAmount(metric: HabitMetric, value: Int): String = when (metric.unit) {
    HabitUnit.Minutes -> formatDuration(value * 60_000L)
    HabitUnit.Count -> "$value kali"
    HabitUnit.Words -> "$value kata"
}

enum class InsightKind { Trend, Weekday, Link, Mood, NextDay }

/** @param good true = kabar baik, false = perlu perhatian, null = netral. @param weight untuk mengurutkan. */
data class HabitInsight(val kind: InsightKind, val habitId: String, val text: String, val good: Boolean?, val weight: Double)

/** Usulan target dari kebiasaan nyata. */
data class TargetAdvice(val target: Int, val reason: String)

/**
 * Pola dari riwayat kebiasaan. Dihitung di HP, tidak disimpan.
 *
 * Banyak pasangan dibandingkan sekaligus, jadi kebetulan pasti muncul: setiap temuan harus punya cukup
 * hari di KEDUA kelompok, selisih yang berarti, dan lolos uji-t Welch dengan ambang ketat. Kalimatnya
 * menyebut "bersamaan", bukan sebab-akibat.
 */
object HabitInsights {
    private const val WINDOW = 84
    private const val MIN_GROUP = 7
    private const val T_WEEKDAY = 3.0
    private const val T_LINK = 3.0
    private const val MAX = 6
    private val DAY_NAMES = listOf("Senin", "Selasa", "Rabu", "Kamis", "Jumat", "Sabtu", "Minggu")

    /** Sumber yang saling memuat (sosmed ada di waktu layar, dst.): berhubungan karena cara menghitungnya. */
    private val PHONE = setOf(HabitMetric.Social, HabitMetric.Doomscroll, HabitMetric.Games, HabitMetric.Video, HabitMetric.Screen, HabitMetric.Unlocks, HabitMetric.Night, HabitMetric.Sleep)
    private val WRITING = setOf(HabitMetric.Journal, HabitMetric.Words, HabitMetric.Mention, HabitMetric.Notes, HabitMetric.Tasks)

    private fun overlaps(a: HabitMetric, b: HabitMetric): Boolean =
        a == b || (a in PHONE && b in PHONE) || (a in WRITING && b in WRITING) || (HabitMetric.Learn in setOf(a, b) && HabitMetric.Screen in setOf(a, b))

    /** @param mood hari → rata-rata mood jurnal (1–5). */
    fun find(items: List<HabitProgress>, mood: Map<String, Double> = emptyMap()): List<HabitInsight> {
        val all = items.flatMap { listOfNotNull(trend(it), weekday(it), withMood(it, mood)) + items.flatMap { other -> links(it, other) } }
        // Satu temuan terkuat per jenis per kebiasaan, supaya daftarnya tidak dikuasai satu kebiasaan.
        return all.sortedByDescending { it.weight }.distinctBy { it.kind to it.habitId }.take(MAX)
    }

    /** Hari selesai yang ada datanya, terbaru di akhir. */
    private fun known(p: HabitProgress, days: Int = WINDOW) = p.days.dropLast(1).takeLast(days).filter { it.value != null }

    /**
     * Hari yang memang dijadwalkan. Tanpa ini hari libur terbaca sebagai "tidak tercapai". Jadwal mingguan
     * tidak punya hari libur tetap, jadi semua harinya ikut.
     */
    private fun scheduled(p: HabitProgress) = known(p).filter { p.habit.schedule.includes(it.day) }

    /** Selisih yang terasa, per satuan. */
    private fun noticeable(p: HabitProgress, count: Double) = if (p.habit.metric.unit == HabitUnit.Count) count else 10.0

    private fun better(habit: Habit, higher: Boolean) = higher == (habit.goal == HabitGoal.AtLeast)

    fun trend(p: HabitProgress): HabitInsight? {
        val recent = p.days.dropLast(1).takeLast(7).mapNotNull { it.value }
        val before = p.days.dropLast(8).takeLast(28).mapNotNull { it.value }
        if (recent.size < 4 || before.size < 10) return null
        val now = recent.average(); val then = before.average()
        val diff = now - then
        if (abs(diff) < noticeable(p, 1.0) || then == 0.0 || abs(diff) / then < 0.2) return null
        val percent = (abs(diff) / then * 100).roundToInt()
        val direction = if (diff > 0) "naik" else "turun"
        val change = if (percent > 300) "jauh lebih banyak dari" else "$direction $percent% dari"
        return HabitInsight(
            InsightKind.Trend, p.habit.id, "${measured(p)}: 7 hari terakhir rata-rata ${amount(p, now)} per hari, $change 4 minggu sebelumnya.",
            better(p.habit, diff > 0), 2.0 + minOf(abs(diff) / then, 2.0),
        )
    }

    fun weekday(p: HabitProgress): HabitInsight? {
        if (p.habit.schedule.weekly) return null // hari mana pun boleh, jadi tidak ada "hari terberat"
        val byDay = scheduled(p).groupBy { Dates.weekdayOf(it.day) }.mapValues { (_, l) -> l.map { it.value!!.toDouble() } }
        // Yang dicari hari terberat: terbanyak untuk batas, tersedikit untuk target minimal.
        val worst = byDay.filterValues { it.size >= 5 }.maxByOrNull { (_, v) -> if (p.habit.goal == HabitGoal.AtMost) v.average() else -v.average() } ?: return null
        val rest = byDay.filterKeys { it != worst.key }.values.flatten()
        if (rest.size < 20) return null
        val t = welch(worst.value, rest)
        if (t < T_WEEKDAY || abs(worst.value.average() - rest.average()) < noticeable(p, 0.5) || better(p.habit, worst.value.average() > rest.average())) return null
        return HabitInsight(
            InsightKind.Weekday, p.habit.id, "${measured(p)} paling berat di hari ${DAY_NAMES[worst.key]}: rata-rata ${amount(p, worst.value.average())}, hari lain ${amount(p, rest.average())}.",
            null, t,
        )
    }

    private fun withMood(p: HabitProgress, mood: Map<String, Double>): HabitInsight? {
        val (yes, no) = split(p) { mood[it] } ?: return null
        val diff = yes.average() - no.average()
        val t = welch(yes, no)
        if (t < T_LINK || abs(diff) < 0.4) return null
        return HabitInsight(
            InsightKind.Mood, p.habit.id,
            "Mood jurnalmu rata-rata ${decimal(yes.average())} dari 5 saat \"${p.habit.name}\" tercapai, dan ${decimal(no.average())} saat tidak.", diff > 0, t + 1,
        )
    }

    private fun links(a: HabitProgress, b: HabitProgress): List<HabitInsight> {
        if (a.habit.id == b.habit.id || overlaps(a.habit.metric, b.habit.metric)) return emptyList()
        val values = known(b, WINDOW + 1).associate { it.day to it.value!!.toDouble() }
        val same = split(a) { values[it] }?.let { (yes, no) -> link(a, b, yes, no, InsightKind.Link) }
        // Malam & tidur wajar terasa keesokan harinya. Tidur sudah dicatat di pagi harinya sendiri.
        val next = if (a.habit.metric != HabitMetric.Night && a.habit.metric != HabitMetric.Doomscroll) null
        else split(a) { values[Dates.addDays(it, 1)] }?.let { (yes, no) -> link(a, b, yes, no, InsightKind.NextDay) }
        return listOfNotNull(same, next)
    }

    private fun link(a: HabitProgress, b: HabitProgress, yes: List<Double>, no: List<Double>, kind: InsightKind): HabitInsight? {
        val diff = yes.average() - no.average()
        val t = welch(yes, no)
        if (t < T_LINK || abs(diff) < noticeable(b, 0.5)) return null
        val whenText = if (kind == InsightKind.NextDay) "Sehari setelah" else "Di hari"
        return HabitInsight(
            kind, a.habit.id,
            "$whenText \"${a.habit.name}\" tercapai, ${midSentence(measured(b))} rata-rata ${amount(b, yes.average())}; saat tidak tercapai ${amount(b, no.average())}.",
            better(b.habit, diff > 0), t,
        )
    }

    /** Nilai [of] dipisah menurut tercapai/tidaknya [p] pada hari itu; null bila salah satu kelompok terlalu kecil. */
    private fun split(p: HabitProgress, of: (String) -> Double?): Pair<List<Double>, List<Double>>? {
        val rows = scheduled(p).mapNotNull { d -> of(d.day)?.let { HabitMath.meets(p.habit, d.value!!) to it } }
        val yes = rows.filter { it.first }.map { it.second }
        val no = rows.filterNot { it.first }.map { it.second }
        return if (yes.size < MIN_GROUP || no.size < MIN_GROUP) null else yes to no
    }

    /** |t| Welch; ragam nol di kedua kelompok = selisih pasti bila rata-ratanya berbeda. */
    internal fun welch(a: List<Double>, b: List<Double>): Double {
        fun variance(x: List<Double>) = x.average().let { m -> x.sumOf { (it - m) * (it - m) } / (x.size - 1) }
        val se = sqrt(variance(a) / a.size + variance(b) / b.size)
        val diff = abs(a.average() - b.average())
        return if (diff == 0.0) 0.0 else if (se == 0.0) MAX_T else minOf(diff / se, MAX_T)
    }
    private const val MAX_T = 10.0

    // ------------------------------------------------------------------ saran target

    /**
     * Target yang hampir selalu gagal membuat menyerah; yang selalu tercapai tidak mengubah apa pun.
     * Diusulkan nilai yang akan tercapai kira-kira 6 dari 10 hari menurut 4 minggu terakhir.
     */
    fun advice(p: HabitProgress): TargetAdvice? {
        val h = p.habit
        if (h.metric == HabitMetric.Manual || h.schedule.weekly) return null
        val values = p.days.dropLast(1).takeLast(28).filter { it.value != null && it.status != DayStatus.Rest }.map { it.value!! }.sorted()
        if (values.size < 14) return null
        val met = values.count { HabitMath.meets(h, it) } * 100 / values.size
        if (met in 35..89) return null
        val index = ((values.size - 1) * if (h.goal == HabitGoal.AtMost) 0.6 else 0.4).roundToInt()
        val step = if (h.metric.unit == HabitUnit.Count) 1 else 5
        val target = (values[index] / step.toDouble()).roundToInt() * step
        val floor = if (h.goal == HabitGoal.AtLeast) 1 else 0
        if (target < floor || target > HabitMath.MAX_TARGET || target == h.target) return null
        val easier = (target > h.target) == (h.goal == HabitGoal.AtMost)
        // Terlalu berat → hanya boleh dilonggarkan; terlalu mudah → hanya boleh diperketat.
        if (easier != (met < 35)) return null
        val amount = habitAmount(h.metric, target)
        return TargetAdvice(target, if (easier) "Target ini baru tercapai $met% dari 4 minggu terakhir. $amount lebih realistis sebagai langkah pertama." else "Target ini tercapai $met% dari 4 minggu terakhir. Coba tantang dirimu dengan $amount.")
    }

    /** Yang diukur, bukan nama kebiasaannya: "Media sosial rata-rata 30 m", bukan "Batasi media sosial rata-rata 30 m". */
    private fun measured(p: HabitProgress) = if (p.habit.metric == HabitMetric.Mention || p.habit.metric == HabitMetric.Manual) p.habit.name else p.habit.metric.label

    /** "Media sosial" → "media sosial"; singkatan ("HP larut malam", "TOEFL") dibiarkan. */
    private fun midSentence(text: String) = if (text.getOrNull(1)?.isLowerCase() == true) text.replaceFirstChar(Char::lowercase) else text

    private fun amount(p: HabitProgress, value: Double) =
        if (p.habit.metric.unit == HabitUnit.Count) decimal(value) + " kali" else habitAmount(p.habit.metric, value.roundToInt())

    private fun decimal(v: Double): String = ((v * 10).roundToInt() / 10.0).let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString().replace('.', ',') }
}
