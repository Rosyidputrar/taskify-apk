package com.rosyidputrar.taskify.core.device

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import androidx.core.content.edit
import com.rosyidputrar.taskify.core.common.Hashes
import com.rosyidputrar.taskify.core.domain.device.UsageMath
import com.rosyidputrar.taskify.core.domain.habits.AppGroup
import com.rosyidputrar.taskify.core.domain.habits.AppGroups
import com.rosyidputrar.taskify.core.domain.habits.DayStatus
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.domain.habits.HabitEntry
import com.rosyidputrar.taskify.core.domain.habits.HabitGoal
import com.rosyidputrar.taskify.core.domain.habits.HabitMath
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.habits.HabitUnit
import com.rosyidputrar.taskify.core.domain.habits.HabitUsage
import com.rosyidputrar.taskify.core.domain.reminders.LimitWatch
import com.rosyidputrar.taskify.core.domain.habits.UsageDay
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.UserIdProvider
import com.rosyidputrar.taskify.core.store.habits.HabitUsageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Memberi tahu batas kebiasaan yang terlewati (notifikasinya di modul app). */
fun interface HabitAlerts {
    /** @return true bila benar-benar ditampilkan. */
    fun exceeded(habit: Habit, value: Int): Boolean

    /** Jatah hampir habis. @return true bila benar-benar ditampilkan. */
    fun near(habit: Habit, value: Int): Boolean = false

    /** Perlu memeriksa lebih sering dari tiap jam supaya [near] sempat tampil? */
    val watchesNear: Boolean get() = false
}

/**
 * Mengubah data pemakaian lokal menjadi SATU angka per kebiasaan per hari. Hanya angka itu yang masuk
 * tabel tersinkron; nama aplikasi, sesi, dan pengelompokannya tetap di HP.
 */
class HabitRecorder(
    context: Context,
    private val habits: HabitUsageStore,
    private val prefs: DeviceModulePrefs,
    private val category: (String) -> String?,
    private val users: UserIdProvider,
    private val alerts: HabitAlerts,
    private val androidId: () -> String = { readAndroidId(context) },
) {
    private val store = context.getSharedPreferences("taskify_habits", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    fun groupOf(pkg: String): AppGroup = prefs.usage.value.groups[pkg] ?: AppGroups.default(pkg, category(pkg))

    /**
     * Sidik perangkat ini, tetap sama setelah aplikasi dipasang ulang: hari yang dihitung ulang menimpa
     * barisnya sendiri, bukan menjadi "perangkat" kedua yang ikut dijumlahkan.
     */
    private fun device(user: String) = Hashes.sha256Hex16("taskify:habit-device:$user:${androidId()}")

    /** Hitung ulang hari-hari terakhir. Setelah kebiasaan/kelompok berubah, seluruh sesi yang masih tersimpan dinilai ulang. */
    suspend fun sync(now: Long = System.currentTimeMillis()) = mutex.withLock {
        val user = users.currentUserId() ?: return@withLock
        withContext(Dispatchers.IO) {
            val list = habits.habits().filter { it.metric.usage }
            if (list.isEmpty()) {
                // Kebiasaan yang muncul lagi nanti dinilai ulang dari awal.
                store.edit { remove(K_SIGNATURE) }
                return@withContext
            }
            val settings = prefs.usage.value
            val start = settings.dayStartHour
            val today = UsageMath.dayOf(now, start)
            val signature = (list.map { it.id + it.metric.value }.sorted() + settings.groups.map { "${it.key}=${it.value}" }.sorted() +
                settings.excluded.sorted() + start.toString()).joinToString("|").let(Hashes::sha256Hex16)
            val kept = settings.sessionRetentionDays - 1
            val span = if (signature != store.getString(K_SIGNATURE, null)) kept else minOf(RECENT_DAYS, kept)
            val from = Dates.addDays(today, -span.toLong())
            val sessions = (span + 1 downTo 0).associate { back -> Dates.addDays(today, -back.toLong()).let { it to habits.sessions(it) } }
            val focus = habits.focus(Dates.addDays(from, -1))
            val stops = prefs.collectionGaps
            val partial = prefs.partialDays + stops.map { UsageMath.dayOf(it, start) }
            val measured = habits.usageDays(Dates.addDays(from, -1))
            val groups = HashMap<String, AppGroup>()
            val out = mutableListOf<HabitEntry>()
            for (back in span downTo 0) {
                val day = Dates.addDays(today, -back.toLong())
                val window = UsageMath.window(day, start)
                val raw = sessions.getValue(day)
                // Ada rekap tapi tanpa sesi = sesinya sudah dibuang atau tidak pernah ada, BUKAN "0 menit".
                fun known(d: String) = d in measured && d !in partial && !sessions[d].isNullOrEmpty()
                val known = known(day)
                val yesterday = Dates.addDays(day, -1)
                val tomorrow = Dates.addDays(day, 1)
                fun counted(d: String) = sessions[d].orEmpty().filter { it.pkg !in settings.excluded }
                val input = UsageDay(
                    window, if (known) counted(day) else emptyList(), HabitUsage.clip(focus, window),
                    around = counted(yesterday) + counted(day) + counted(tomorrow),
                    unlocks = measured[day], previousKnown = known(yesterday),
                    // Besok = hari ini dan belum disentuh: memang belum ada pemakaian, bukan tidak terukur.
                    nextKnown = day == today || tomorrow == today || known(tomorrow),
                    midnight = UsageMath.window(day).first, now = now,
                )
                for (h in list) {
                    // Belajar masih bisa dihitung dari Mode Fokus saja.
                    if (!known && (h.metric != HabitMetric.Learn || input.focus.isEmpty())) continue
                    HabitUsage.value(h.metric, input) { groups.getOrPut(it) { groupOf(it) } }?.let { out += HabitEntry(h.id, day, device(user), it) }
                }
            }
            if (users.currentUserId() != user) return@withContext
            val withdrawn = list.filter { it.goal == HabitGoal.AtMost }.flatMap { h -> unfinishedDays(h.metric, stops + prefs.collectedAt, now, start).map { h.id to it } }
            habits.putUsage(device(user), out.filterNot { (it.habitId to it.day) in withdrawn })
            habits.dropUsage(device(user), withdrawn)
            store.edit { putString(K_SIGNATURE, signature) }
        }
    }

    /**
     * Hari lampau yang penyalinannya berhenti sebelum harinya selesai (izin dicabut siang-siang): angka
     * di bawah batas belum tentu berarti tercapai, jadi ditarik.
     */
    private fun unfinishedDays(metric: HabitMetric, stops: Set<Long>, now: Long, start: Int): List<String> {
        val today = HabitMath.today(metric, now, start)
        return stops.filter { it > 0 }.map { HabitMath.today(metric, it, start) }.filter { it < today }.distinct()
    }

    /** Satu notifikasi per kebiasaan per hari, hanya untuk batas maksimal yang sudah terlewati hari ini. */
    /** @return menit sampai pemeriksaan berikutnya, null = cukup yang tiap jam. */
    suspend fun alert(now: Long = System.currentTimeMillis()): Int? {
        val limits = habits.habits().filter { it.metric.usage && it.notify && it.goal == HabitGoal.AtMost }
        if (limits.isEmpty()) return null
        val oldest = Dates.addDays(Dates.today(now), -1)
        val entries = habits.entries(oldest).groupBy { it.habitId to it.day }
        val told = store.getStringSet(K_TOLD, emptySet()).orEmpty().filter { it.substringBefore('|') >= oldest }.toMutableSet()
        val before = store.getStringSet(K_LAST, emptySet()).orEmpty()
        val last = mutableSetOf<String>()
        val checks = mutableListOf<Int>()
        for (h in limits) {
            val today = HabitMath.today(h.metric, now, prefs.usage.value.dayStartHour)
            val value = HabitMath.value(h, today, entries[h.id to today].orEmpty(), null).first ?: continue
            when (HabitMath.status(h, today, value, isToday = true)) {
                DayStatus.Missed -> if ("$today|${h.id}" !in told && alerts.exceeded(h, value)) told += "$today|${h.id}"
                DayStatus.Pending -> if (h.metric.unit == HabitUnit.Minutes && alerts.watchesNear && "$today|near|${h.id}" !in told) {
                    val seen = "$today|${h.id}|$value"
                    last += seen
                    if (!LimitWatch.isNear(value, h.target)) LimitWatch.nextCheck(value, h.target, growing = seen !in before)?.let(checks::add)
                    else if (alerts.near(h, value)) told += "$today|near|${h.id}"
                }
                else -> Unit
            }
        }
        store.edit { putStringSet(K_TOLD, told); putStringSet(K_LAST, last) }
        return checks.minOrNull()
    }

    /** Keluar akun. */
    fun clear() = store.edit { clear() }

    private companion object {
        const val K_SIGNATURE = "signature"
        const val K_TOLD = "told"
        const val K_LAST = "last"
        const val RECENT_DAYS = 10

        @SuppressLint("HardwareIds") // di-hash bersama id akun; tidak pernah dikirim mentah
        fun readAndroidId(context: Context): String = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
    }
}
