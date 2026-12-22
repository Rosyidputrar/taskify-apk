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
import com.rosyidputrar.taskify.core.domain.habits.HabitUsage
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
            if (list.isEmpty()) return@withContext
            val settings = prefs.usage.value
            val today = UsageMath.dayOf(now, settings.dayStartHour)
            val signature = (list.map { it.id + it.metric.value }.sorted() + settings.groups.map { "${it.key}=${it.value}" }.sorted() +
                settings.excluded.sorted() + settings.dayStartHour.toString()).joinToString("|").let(Hashes::sha256Hex16)
            val full = signature != store.getString(K_SIGNATURE, null)
            val span = if (full) settings.sessionRetentionDays - 1 else RECENT_DAYS
            val from = Dates.addDays(today, -span.toLong())
            val measured = habits.usageDays(from).toSet()
            val groups = HashMap<String, AppGroup>()
            val out = mutableListOf<HabitEntry>()
            for (back in span downTo 0) {
                val day = Dates.addDays(today, -back.toLong())
                val focus = habits.focus(day)
                val sessions = if (day in measured) habits.sessions(day).filter { it.pkg !in settings.excluded } else emptyList()
                for (h in list) {
                    // Tanpa izin Akses penggunaan tidak ada angka (bukan 0 menit); belajar masih bisa dari Mode Fokus.
                    if (day !in measured && (h.metric != HabitMetric.Learn || focus.isEmpty())) continue
                    HabitUsage.value(h.metric, sessions, { groups.getOrPut(it) { groupOf(it) } }, focus)?.let { out += HabitEntry(h.id, day, device(user), it) }
                }
            }
            if (users.currentUserId() != user) return@withContext
            habits.putUsage(device(user), out)
            store.edit { putString(K_SIGNATURE, signature) }
        }
    }

    /** Satu notifikasi per kebiasaan per hari, hanya untuk batas maksimal yang sudah terlewati hari ini. */
    suspend fun alert(now: Long = System.currentTimeMillis()) {
        val today = UsageMath.dayOf(now, prefs.usage.value.dayStartHour)
        val limits = habits.habits().filter { it.metric.usage && it.notify && it.goal == HabitGoal.AtMost }
        if (limits.isEmpty()) return
        val entries = habits.entries(today).filter { it.day == today }.groupBy { it.habitId }
        val told = store.getStringSet(K_TOLD, emptySet()).orEmpty().filter { it.startsWith(today) }.toMutableSet()
        for (h in limits) {
            val value = HabitMath.value(h, today, entries[h.id].orEmpty(), null).first
            if (value == null || HabitMath.status(h, value, isToday = true) != DayStatus.Missed || "$today|${h.id}" in told) continue
            if (alerts.exceeded(h, value)) told += "$today|${h.id}"
        }
        store.edit { putStringSet(K_TOLD, told) }
    }

    /** Keluar akun. */
    fun clear() = store.edit { clear() }

    private companion object {
        const val K_SIGNATURE = "signature"
        const val K_TOLD = "told"
        const val RECENT_DAYS = 10

        @SuppressLint("HardwareIds") // di-hash bersama id akun; tidak pernah dikirim mentah
        fun readAndroidId(context: Context): String = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
    }
}
