package com.rosyidputrar.taskify.core.store.habits

import com.powersync.PowerSyncDatabase
import com.powersync.db.internal.ConnectionContext
import com.rosyidputrar.taskify.core.common.Timestamps
import com.rosyidputrar.taskify.core.domain.device.UsageSession
import com.rosyidputrar.taskify.core.domain.finance.deterministicUuid
import com.rosyidputrar.taskify.core.domain.habits.Habit
import com.rosyidputrar.taskify.core.domain.habits.HabitEntry
import com.rosyidputrar.taskify.core.domain.habits.HabitGoal
import com.rosyidputrar.taskify.core.domain.habits.HabitMath
import com.rosyidputrar.taskify.core.domain.habits.HabitMetric
import com.rosyidputrar.taskify.core.domain.habits.HabitProgress
import com.rosyidputrar.taskify.core.domain.habits.HabitSchedule
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.UserIdProvider
import com.rosyidputrar.taskify.core.store.require
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID

/** Isian editor. */
data class HabitDraft(
    val name: String, val metric: HabitMetric, val goal: HabitGoal = metric.defaultGoal, val target: Int = metric.defaultTarget,
    val keywords: List<String> = emptyList(), val notify: Boolean = true, val schedule: HabitSchedule = HabitSchedule(),
)

/**
 * Hari → jumlah dari data tersinkron. [since] = hari pertama ada isinya (null = belum pernah).
 * [blind] = hari dengan jurnal terkunci, yang panjangnya tidak bisa dihitung.
 */
data class ContentCounts(val byDay: Map<String, Int> = emptyMap(), val since: String? = null, val blind: Set<String> = emptySet())

/** Yang dibutuhkan pencatat pemakaian di HP (dipisah supaya bisa diuji tanpa database). */
interface HabitUsageStore {
    suspend fun habits(): List<Habit>
    suspend fun entries(from: String): List<HabitEntry>
    /** Hari yang terukur sejak [from] → berapa kali HP dibuka kuncinya. */
    suspend fun usageDays(from: String): Map<String, Int>
    suspend fun sessions(day: String): List<UsageSession>
    suspend fun focus(from: String): List<LongRange>
    suspend fun putUsage(device: String, values: List<HabitEntry>)
    /** Tarik hasil perangkat ini (habitId → hari) yang ternyata tidak lengkap. */
    suspend fun dropUsage(device: String, days: List<Pair<String, String>>)
}

/** Kebiasaan tersinkron (`habits`, `habit_days`) + hitungan dari jurnal, tugas, dan catatan. */
class HabitRepository(private val db: PowerSyncDatabase, private val users: UserIdProvider) : HabitUsageStore {

    fun watchHabits(): Flow<List<Habit>> = db.watch(HABITS_SQL) { listOfNotNull(it.toHabit()) }.map { it.flatten() }

    override suspend fun habits(): List<Habit> = db.getAll(HABITS_SQL) { listOfNotNull(it.toHabit()) }.flatten()

    private fun com.powersync.db.SqlCursor.toHabit(): Habit? {
        // Sumber dari versi aplikasi yang lebih baru: lewati, jangan ditebak.
        val metric = HabitMetric.of(getString(2)) ?: return null
        return Habit(
            id = getString(0)!!, name = getString(1).orEmpty(), metric = metric,
            goal = HabitGoal.entries.firstOrNull { it.value == getString(3) } ?: metric.defaultGoal,
            target = getLong(4)?.toInt() ?: 0, keywords = HabitMath.parseKeywords(getString(5).orEmpty()),
            notify = getLong(6) != 0L, position = getDouble(7) ?: 0.0, createdDay = getString(8)!!, schedule = HabitSchedule.of(getLong(9)?.toInt(), getLong(10)?.toInt()),
        )
    }

    /** Baris kembar (dua perangkat offline, atau hasil pemulihan) → yang terbaru. */
    fun watchEntries(from: String): Flow<List<HabitEntry>> = db.watch(ENTRIES_SQL, listOf(from), mapper = ::entry).map(::latest)

    override suspend fun entries(from: String): List<HabitEntry> = latest(db.getAll(ENTRIES_SQL, listOf(from), ::entry))

    private fun entry(c: com.powersync.db.SqlCursor) = HabitEntry(c.getString(0)!!, c.getString(1)!!, c.getString(2)!!, c.getLong(3)?.toInt() ?: 0)
    private fun latest(rows: List<HabitEntry>) = rows.associateBy { Triple(it.habitId, it.day, it.device) }.values.toList()

    // ------------------------------------------------------------------ dari data tersinkron

    fun watchContent(habit: Habit, from: String): Flow<ContentCounts> = when (habit.metric) {
        HabitMetric.Journal -> counts("SELECT entry_date FROM journal_entries WHERE deleted_at IS NULL AND entry_date IS NOT NULL", from)
        HabitMetric.Tasks -> counts("SELECT date(completed_at, '+7 hours') FROM tasks WHERE deleted_at IS NULL AND parent_id IS NULL AND status = 'done' AND completed_at IS NOT NULL", from)
        HabitMetric.Notes -> counts("SELECT date(created_at, '+7 hours') FROM notes WHERE deleted_at IS NULL", from)
        HabitMetric.Spending -> counts("SELECT occurred_on FROM transactions WHERE deleted_at IS NULL AND kind = 'expense' AND occurred_on IS NOT NULL", from)
        HabitMetric.Words -> words(from)
        HabitMetric.Mention -> mentions(habit.keywords, from)
        else -> flowOf(ContentCounts())
    }

    private fun words(from: String): Flow<ContentCounts> = db.watch(
        """SELECT entry_date, content, enc IS NOT NULL, (SELECT MIN(entry_date) FROM journal_entries WHERE deleted_at IS NULL)
           FROM journal_entries WHERE deleted_at IS NULL AND entry_date >= ?""",
        listOf(from),
    ) { c -> Triple(c.getString(0)!!, if (c.getLong(2) == 1L) null else HabitMath.countWords(c.getString(1).orEmpty()), c.getString(3)) }.map { rows ->
        ContentCounts(
            rows.groupBy { it.first }.mapValues { (_, l) -> l.sumOf { it.second ?: 0 } }, rows.firstOrNull()?.third,
            rows.filter { it.second == null }.map { it.first }.toSet(),
        )
    }

    /** Rata-rata mood jurnal per hari (jurnal terkunci tidak menyimpan mood yang terbaca). */
    fun watchMood(from: String): Flow<Map<String, Double>> = db.watch(
        "SELECT entry_date, AVG(mood) FROM journal_entries WHERE deleted_at IS NULL AND mood IS NOT NULL AND entry_date >= ? GROUP BY entry_date", listOf(from),
    ) { c -> c.getString(0)!! to (c.getDouble(1) ?: 0.0) }.map { it.toMap() }

    private fun counts(daysSql: String, from: String): Flow<ContentCounts> = db.watch(
        "WITH d(day) AS ($daysSql) SELECT day, COUNT(*), (SELECT MIN(day) FROM d) FROM d GROUP BY day HAVING day >= ? OR day = (SELECT MIN(day) FROM d)",
        listOf(from),
    ) { c -> Triple(c.getString(0)!!, c.getLong(1)?.toInt() ?: 0, c.getString(2)) }
        .map { rows -> ContentCounts(rows.associate { it.first to it.second }, rows.firstOrNull()?.third) }

    /**
     * Berapa tulisan pada hari itu yang menyebut salah satu kata kunci. Isi yang TERKUNCI tidak dibaca
     * (kolom isinya memang kosong), hanya judulnya. Penyaringan kasar di SQL, kata utuh di Kotlin.
     */
    private fun mentions(keywords: List<String>, from: String): Flow<ContentCounts> {
        val words = keywords.take(MAX_WORDS)
        if (words.isEmpty()) return flowOf(ContentCounts())
        val like = words.joinToString(" OR ") { "txt LIKE ? ESCAPE '\\'" }
        val patterns = words.map { "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" }
        return db.watch(
            """WITH w(day, txt) AS (
                 SELECT entry_date, COALESCE(title, '') || char(10) || COALESCE(content, '') FROM journal_entries WHERE deleted_at IS NULL
                 UNION ALL
                 SELECT date(completed_at, '+7 hours'), COALESCE(title, '') || char(10) || COALESCE(notes, '') FROM tasks
                   WHERE deleted_at IS NULL AND status = 'done' AND completed_at IS NOT NULL
                 UNION ALL
                 SELECT COALESCE(note_date, date(created_at, '+7 hours')), COALESCE(title, '') || char(10) || COALESCE(content, '') FROM notes WHERE deleted_at IS NULL
               )
               SELECT day, txt, NULL FROM w WHERE day >= ? AND ($like)
               UNION ALL SELECT NULL, NULL, MIN(day) FROM w""",
            listOf(from) + patterns,
        ) { c -> Triple(c.getString(0), c.getString(1), c.getString(2)) }.map { rows ->
            ContentCounts(
                rows.filter { it.first != null && HabitMath.mentions(it.second.orEmpty(), words) }.groupingBy { it.first!! }.eachCount(),
                rows.firstNotNullOfOrNull { it.third },
            )
        }
    }

    // ------------------------------------------------------------------ ubah

    suspend fun save(id: String?, draft: HabitDraft): String {
        val now = Timestamps.nowIso()
        val values = listOf(
            draft.name.trim().take(HabitMath.MAX_NAME), draft.metric.value, draft.goal.value, draft.target.coerceIn(0, HabitMath.MAX_TARGET),
            HabitMath.joinKeywords(draft.keywords), if (draft.notify) 1 else 0,
            draft.schedule.weekdays, draft.schedule.perWeek,
        )
        if (id != null) {
            db.writeTransactionAsync { tx ->
                // Sumber diganti: angka lama (mis. menit sosmed) tidak boleh dinilai sebagai sumber baru.
                tx.executeAsync(
                    "UPDATE habit_days SET deleted_at = ?, updated_at = ? WHERE habit_id = ? AND deleted_at IS NULL AND EXISTS (SELECT 1 FROM habits WHERE id = ? AND metric <> ?)",
                    listOf(now, now, id, id, draft.metric.value),
                )
                tx.executeAsync("UPDATE habits SET name = ?, metric = ?, goal = ?, target = ?, keywords = ?, notify = ?, weekdays = ?, per_week = ?, updated_at = ? WHERE id = ?", values + now + id)
            }
            return id
        }
        val newId = UUID.randomUUID().toString()
        db.execute(
            """INSERT INTO habits (id, user_id, name, metric, goal, target, keywords, notify, weekdays, per_week, position, created_at, updated_at)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, (SELECT COALESCE(MAX(position), 0) + 1 FROM habits), ?, ?)""",
            listOf<Any?>(newId, users.require()) + values + now + now,
        )
        return newId
    }

    suspend fun setDeleted(id: String, deleted: Boolean) {
        val now = Timestamps.nowIso()
        db.execute("UPDATE habits SET deleted_at = ?, updated_at = ? WHERE id = ?", listOf(if (deleted) now else null, now, id))
    }

    /** Isian/koreksi manual; null = kembali ke hasil otomatis. */
    /** Semua kebiasaan beserta penilaiannya: satu sumber untuk layar dan notifikasi. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun watchProgress(now: Long, dayStartHour: Int): Flow<List<HabitProgress>> {
        val from = Dates.addDays(Dates.today(now), -HabitMath.HISTORY_DAYS.toLong())
        return watchHabits().flatMapLatest { list ->
            if (list.isEmpty()) return@flatMapLatest flowOf(emptyList())
            val contents: Flow<List<ContentCounts>> = combine(list.map { watchContent(it, from) }) { it.toList() }
            combine(contents, watchEntries(from)) { counts, entries ->
                val byHabit = entries.groupBy { it.habitId }
                list.mapIndexed { i, h -> HabitMath.progress(h, HabitMath.today(h.metric, now, dayStartHour), byHabit[h.id].orEmpty(), counts[i].byDay, counts[i].since, counts[i].blind) }
            }
        }
    }

    suspend fun setManual(habitId: String, day: String, value: Int?) {
        val user = users.require()
        db.writeTransactionAsync { tx -> put(tx, user, habitId, day, HabitEntry.MANUAL, value) }
    }

    /** Hasil pemakaian HP ini. Hanya menulis yang berubah, supaya tidak ada unggahan sia-sia tiap jam. */
    override suspend fun putUsage(device: String, values: List<HabitEntry>) {
        if (values.isEmpty()) return
        val user = users.require()
        db.writeTransactionAsync { tx -> values.forEach { put(tx, user, it.habitId, it.day, device, it.value) } }
    }

    override suspend fun dropUsage(device: String, days: List<Pair<String, String>>) {
        if (days.isEmpty()) return
        val user = users.require()
        db.writeTransactionAsync { tx -> days.forEach { (habit, day) -> put(tx, user, habit, day, device, null) } }
    }

    private suspend fun put(tx: ConnectionContext, user: String, habitId: String, day: String, device: String, value: Int?) {
        val now = Timestamps.nowIso()
        // Dicari lewat kuncinya, bukan id: baris hasil pemulihan ke akun lain ber-id lain.
        val rows = tx.getAllAsync("SELECT id, value, deleted_at FROM habit_days WHERE habit_id = ? AND day = ? AND device = ?", listOf(habitId, day, device)) {
            Triple(it.getString(0)!!, it.getLong(1)?.toInt(), it.getString(2) != null)
        }
        when {
            value == null -> rows.filter { !it.third }.forEach { tx.executeAsync("UPDATE habit_days SET deleted_at = ?, updated_at = ? WHERE id = ?", listOf(now, now, it.first)) }
            rows.isEmpty() -> tx.executeAsync(
                "INSERT INTO habit_days (id, user_id, habit_id, day, device, value, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                // Isian manual memakai id acak: dengan id tetap, isian HP lain yang offline dibuang server sebagai
                // duplikat tanpa pesan. Baris kembar aman, yang terbaru dipakai.
                listOf(if (device == HabitEntry.MANUAL) UUID.randomUUID().toString() else deterministicUuid("taskify:habit-day:$habitId:$day:$device"), user, habitId, day, device, value, now, now),
            )
            else -> rows.filter { it.third || it.second != value }.forEach {
                tx.executeAsync("UPDATE habit_days SET value = ?, deleted_at = NULL, updated_at = ? WHERE id = ?", listOf(value, now, it.first))
            }
        }
    }

    // ------------------------------------------------------------------ bahan pemakaian (lokal)

    /** Hari yang datanya sudah disalin dari sistem sejak [from]. */
    override suspend fun usageDays(from: String): Map<String, Int> =
        db.getAll("SELECT day, unlocks FROM device_daily WHERE day >= ?", listOf(from)) { it.getString(0)!! to (it.getLong(1)?.toInt() ?: 0) }.toMap()

    override suspend fun sessions(day: String): List<UsageSession> =
        db.getAll("SELECT package, start_ms, end_ms FROM usage_sessions WHERE day = ? ORDER BY start_ms", listOf(day)) { UsageSession(it.getString(0)!!, it.getLong(1) ?: 0, it.getLong(2) ?: 0) }

    /** Rentang Mode Fokus sejak [from] (tanggal kalender). Jeda di tengah sesi tidak tercatat, jadi panjangnya memakai menit fokus. */
    override suspend fun focus(from: String): List<LongRange> = db.getAll("SELECT ended_at, minutes FROM focus_sessions WHERE day >= ?", listOf(from)) {
        it.getString(0) to (it.getLong(1) ?: 0)
    }.mapNotNull { (ended, minutes) -> ended?.let(com.rosyidputrar.taskify.core.domain.time.Dates::parseTimestampMillis)?.let { end -> (end - minutes * 60_000)..end } }

    /** Aplikasi yang dipakai sejak [from], terlama dulu (untuk pengelompokan). */
    fun watchUsedApps(from: String): Flow<List<Pair<String, String>>> = db.watch(
        "SELECT package, MAX(app_label), SUM(foreground_ms) AS ms FROM usage_daily WHERE day >= ? GROUP BY package HAVING ms >= 60000 ORDER BY ms DESC LIMIT 60",
        listOf(from),
    ) { c -> c.getString(0)!! to (c.getString(1) ?: c.getString(0)!!) }

    private companion object {
        const val MAX_WORDS = 20
        const val HABITS_SQL = "SELECT id, name, metric, goal, target, keywords, notify, position, date(created_at, '+7 hours'), weekdays, per_week FROM habits WHERE deleted_at IS NULL ORDER BY position, created_at"
        const val ENTRIES_SQL = "SELECT habit_id, day, device, value FROM habit_days WHERE deleted_at IS NULL AND day >= ? ORDER BY datetime(updated_at), id"
    }
}
