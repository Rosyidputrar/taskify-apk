package com.rosyidputrar.taskify.core.domain.habits

import com.rosyidputrar.taskify.core.domain.device.UsageMath
import com.rosyidputrar.taskify.core.domain.device.UsageSession

/** Penyumbang terbesar sebuah kebiasaan pemakaian HP. */
data class AppShare(val pkg: String, val label: String, val minutesPerDay: Int, val percent: Int)

/**
 * Rincian yang HANYA dihitung dari data di HP ini (nama aplikasi, jam): tidak disimpan & tidak disinkronkan.
 * @param hours rata-rata menit per jam (24 slot sejak jam ganti hari).
 * @param forecast perkiraan total hari ini bila sisa harinya seperti biasanya.
 */
data class LocalPattern(val days: Int, val apps: List<AppShare>, val hours: List<Double>, val dayStartHour: Int, val forecast: Int?) {
    /** Tiga jam berurutan yang paling padat, sebagai jam dinding; null bila tidak menonjol. */
    val peak: IntRange?
        get() {
            val total = hours.sum()
            val start = (0..hours.size - PEAK_HOURS).maxByOrNull { i -> hours.subList(i, i + PEAK_HOURS).sum() } ?: return null
            if (total < 5 || hours.subList(start, start + PEAK_HOURS).sum() < total * 0.3) return null
            val clock = (start + dayStartHour) % 24
            return clock..(clock + PEAK_HOURS) % 24
        }

    companion object { const val PEAK_HOURS = 3 }
}

object HabitPatterns {
    private const val MIN_DAYS = 5

    /** Sumber yang tersusun dari menit aplikasi. */
    fun covers(metric: HabitMetric) = metric in setOf(HabitMetric.Social, HabitMetric.Games, HabitMetric.Video, HabitMetric.Screen, HabitMetric.Learn, HabitMetric.Doomscroll)

    private fun counts(metric: HabitMetric, group: AppGroup) = when (metric) {
        HabitMetric.Social, HabitMetric.Doomscroll -> group == AppGroup.Social
        HabitMetric.Games -> group == AppGroup.Game
        HabitMetric.Video -> group == AppGroup.Video
        HabitMetric.Learn -> group == AppGroup.Learn
        else -> true
    }

    /**
     * @param past hari selesai yang datanya lengkap → sesinya. @param today sesi hari ini sejauh ini.
     */
    fun of(
        metric: HabitMetric, past: Map<String, List<UsageSession>>, todayDay: String, today: List<UsageSession>, now: Long, dayStartHour: Int,
        group: (String) -> AppGroup, label: (String) -> String,
    ): LocalPattern? {
        if (!covers(metric) || past.size < MIN_DAYS) return null
        fun own(l: List<UsageSession>) = l.filter { counts(metric, group(it.pkg)) }
        val days = past.mapValues { own(it.value) }
        val total = days.values.sumOf { l -> l.sumOf { it.duration } }
        val apps = days.values.flatten().groupBy { it.pkg }.map { (pkg, l) -> pkg to l.sumOf { it.duration } }.sortedByDescending { it.second }.take(5)
            .map { (pkg, ms) -> AppShare(pkg, label(pkg), (ms / past.size / 60_000).toInt(), if (total == 0L) 0 else (ms * 100 / total).toInt()) }
            .filter { it.percent > 0 }
        val hourly = days.map { (day, l) -> UsageMath.hourly(l, UsageMath.window(day, dayStartHour)) }
        val hours = (0 until 24).map { h -> hourly.sumOf { it[h] } / 60_000.0 / past.size }
        return LocalPattern(past.size, apps, hours, dayStartHour, forecast(metric, days, todayDay, own(today), now, dayStartHour))
    }

    /** Terpakai sekarang + MEDIAN sisa hari dari jam yang sama di hari-hari lalu (tahan terhadap satu hari ekstrem). */
    private fun forecast(metric: HabitMetric, days: Map<String, List<UsageSession>>, todayDay: String, today: List<UsageSession>, now: Long, dayStartHour: Int): Int? {
        if (metric == HabitMetric.Doomscroll || metric == HabitMetric.Learn) return null
        val offset = now - UsageMath.window(todayDay, dayStartHour).first
        if (offset !in 0 until UsageMath.DAY) return null
        val rest = days.map { (day, l) -> UsageMath.window(day, dayStartHour).let { w -> UsageMath.clip(l, w.first + offset..w.last).sumOf { it.duration } } }
        return ((today.sumOf { it.duration } + (UsageMath.median(rest) ?: 0)) / 60_000).toInt()
    }
}
