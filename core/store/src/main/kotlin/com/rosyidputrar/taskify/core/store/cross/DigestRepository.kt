package com.rosyidputrar.taskify.core.store.cross

import com.rosyidputrar.taskify.core.common.Rupiah
import com.rosyidputrar.taskify.core.domain.habits.HabitInsights
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.habits.HabitProgress
import com.rosyidputrar.taskify.core.domain.reminders.Digest
import com.rosyidputrar.taskify.core.domain.reminders.Digests
import com.rosyidputrar.taskify.core.domain.review.Review
import com.rosyidputrar.taskify.core.domain.review.ReviewPeriod
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.finance.FinanceRepository
import com.rosyidputrar.taskify.core.store.habits.HabitRepository
import com.rosyidputrar.taskify.core.store.home.ActivityKind
import com.rosyidputrar.taskify.core.store.home.HomeRepository
import com.rosyidputrar.taskify.core.store.review.ReviewRepository
import kotlinx.coroutines.flow.first

/** @param manual yang bisa dicentang langsung; sisanya dihitung otomatis dari datanya sendiri. */
data class EveningDigest(val digest: Digest, val manual: List<HabitProgress>)

/** Mengumpulkan isi notifikasi ringkasan dari data di HP. Angkanya sama dengan Beranda, Kebiasaan, dan Review. */
class DigestRepository(
    private val home: HomeRepository, private val finance: FinanceRepository, private val habits: HabitRepository, private val review: ReviewRepository,
) {
    suspend fun morning(now: Long, dayStartHour: Int): Digest? {
        val today = Dates.today(now)
        val summary = home.watchSummary(today).first()
        val open = home.watchActivity(today).first().filter { it.kind == ActivityKind.Task && !it.done }.map { listOf(it.time, it.title).filter(String::isNotBlank).joinToString(" ") }
        val bills = finance.watchRecurring().first().filter { it.isDue(today) }.map { it.title.ifBlank { "Transaksi berulang" } }
        return Digests.morning(open, summary.tasksToday - summary.tasksTodayDone, summary.tasksOverdue, bills, habits.watchProgress(now, dayStartHour).first())
    }

    suspend fun evening(now: Long, dayStartHour: Int): EveningDigest? {
        val items = habits.watchProgress(now, dayStartHour).first()
        return Digests.evening(items)?.let { d -> EveningDigest(d, Digests.remaining(items).filter { it.habit.metric == HabitMetric.Manual }) }
    }

    /** @param due waktu seharusnya tampil: yang terlambat tetap tentang minggu yang benar. */
    suspend fun weekly(due: Long, now: Long, dayStartHour: Int): Digest? {
        val ranges = Review.periodRange(ReviewPeriod.Week, Dates.addDays(Dates.today(due), -7))
        val items = habits.watchProgress(now, dayStartHour).first()
        val mood = habits.watchMood(Dates.addDays(Dates.today(now), -MOOD_DAYS)).first()
        return Digests.weekly(
            ranges.current, review.watchStats(ranges.current).first(), review.watchStats(ranges.previous).first(),
            items, HabitInsights.find(items, mood).firstOrNull()?.text, Rupiah::format,
        )
    }

    private companion object { const val MOOD_DAYS = 90L }
}
