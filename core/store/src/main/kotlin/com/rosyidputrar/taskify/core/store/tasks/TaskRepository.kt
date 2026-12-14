package com.rosyidputrar.taskify.core.store.tasks

import com.powersync.PowerSyncDatabase
import com.powersync.db.SqlCursor
import com.powersync.db.internal.ConnectionContext
import com.rosyidputrar.taskify.core.common.Ids
import com.rosyidputrar.taskify.core.common.Limits
import com.rosyidputrar.taskify.core.common.Timestamps
import com.rosyidputrar.taskify.core.domain.tasks.Task
import com.rosyidputrar.taskify.core.domain.tasks.TaskStatus
import com.rosyidputrar.taskify.core.domain.tasks.nextDueAfterCompletion
import com.rosyidputrar.taskify.core.domain.tasks.shiftRemindAt
import com.rosyidputrar.taskify.core.domain.time.Dates
import com.rosyidputrar.taskify.core.store.UserIdProvider
import com.rosyidputrar.taskify.core.store.require
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class SmartView(
    val label: String,
) {
    Today("Hari ini"),
    Upcoming("Mendatang"),
    Overdue("Terlambat"),
    All("Semua"),
    Done("Selesai"),
    Trash("Sampah"),
}

/** Tampilan daftar tugas: tampilan pintar atau satu daftar (`task_lists`). */
sealed interface TaskView {
    data class Smart(
        val view: SmartView,
    ) : TaskView

    data class List(
        val listId: String,
    ) : TaskView
}

data class TaskList(
    val id: String,
    val name: String,
    val color: String?,
    val position: Double,
    val archived: Boolean = false,
)

data class Progress(
    val done: Int,
    val total: Int,
) {
    val fraction: Float get() = if (total == 0) 0f else done.toFloat() / total
}

/**
 * Batas jumlah baris yang dimuat [TaskRepository.watchView] (bukan batas data). Hitungan di
 * [ViewCounts] tetap memakai seluruh tabel, jadi pemanggil bisa tahu bahwa daftar terpotong.
 */
const val VIEW_ROW_LIMIT = 1000
const val DONE_ROW_LIMIT = 300
const val TRASH_ROW_LIMIT = 300

/**
 * [today]/[upcoming]/[overdue]/[all]/[done]/[trash] = jumlah baris di seluruh tabel.
 * Flag `*Capped` true bila [TaskRepository.watchView] untuk tampilan itu memotong hasilnya
 * (mis. 1005 tugas aktif → [all] = 1005, [allCapped] = true). UI bisa memberi indikator tanpa
 * harus menebak batas yang dipakai repository.
 */
data class ViewCounts(
    val today: Int = 0,
    /** Jumlah baris yang benar-benar tampil di daftar "Hari ini" (termasuk selesai, tanpa cancelled). */
    val todayShown: Int = 0,
    val upcoming: Int = 0,
    val overdue: Int = 0,
    val all: Int = 0,
    val trash: Int = 0,
    val done: Int = 0,
    val todayCapped: Boolean = false,
    val upcomingCapped: Boolean = false,
    val overdueCapped: Boolean = false,
    val allCapped: Boolean = false,
    val doneCapped: Boolean = false,
    val trashCapped: Boolean = false,
)

data class NewTask(
    val title: String,
    val listId: String? = null,
    val parentId: String? = null,
    val dueDate: String? = null,
    val dueTime: String? = null,
    val priority: Int = 0,
    val notes: String? = null,
    val remindAt: String? = null,
    val rrule: String? = null,
)

/** Hasil centang tugas: pesan untuk snackbar + aksi Urungkan. */
data class ToggleOutcome(
    val message: String?,
    val undo: (suspend () -> Unit)?,
)

internal const val TASK_COLUMNS =
    "id, user_id, list_id, parent_id, series_id, title, notes, status, priority, due_date, due_time, remind_at, rrule, completed_at, position, created_at, updated_at, deleted_at"

internal fun SqlCursor.toTask() =
    Task(
        id = getString(0)!!,
        userId = getString(1) ?: "",
        listId = getString(2),
        parentId = getString(3),
        seriesId = getString(4),
        title = getString(5) ?: "",
        notes = getString(6),
        status = TaskStatus.from(getString(7)),
        priority = getLong(8)?.toInt() ?: 0,
        dueDate = getString(9),
        dueTime = getString(10),
        remindAt = getString(11),
        rrule = getString(12),
        completedAt = getString(13),
        position = getDouble(14) ?: 0.0,
        createdAt = getString(15) ?: "",
        updatedAt = getString(16) ?: "",
        deletedAt = getString(17),
    )

/** Satu baris lampiran yang disalin saat rollover; hanya metadata — objek R2 tetap satu. */
private data class CopiedAttachment(
    val storageKey: String,
    val fileName: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val sha256: String?,
    val versionLabel: String?,
    val note: String?,
    val uploadedAt: String?,
    val createdAt: String,
)

private const val ACTIVE = "status IN ('todo','in_progress')"
private const val ACTIVE_ORDER = "due_date IS NULL, due_date, due_time IS NULL, due_time, priority DESC, position"

/** Halaman baca pengingat saat menyelaraskan alarm (bukan batas total). */
internal const val REMINDER_PAGE_SIZE = 400

/**
 * `remind_at` lokal ditulis `…T…Z`, baris hasil sinkron memakai pemisah spasi `… …Z`.
 * Dua bentuk batas ini membuat perbandingan tetap pada kolom (bisa memakai index
 * `tasks_remind_at`), bukan `replace(remind_at, …)` yang memaksa pindai penuh.
 */
private fun reminderBounds(fromIso: String): Pair<String, String> {
    if (fromIso.length <= 10) return fromIso to fromIso
    val withT = if (fromIso[10] == 'T') fromIso else fromIso.replaceRange(10, 11, "T")
    val withSpace = if (fromIso[10] == ' ') fromIso else fromIso.replaceRange(10, 11, " ")
    return withT to withSpace
}

/**
 * Semua baca & tulis modul Tugas — port dari `task-queries.ts` + `task-actions.ts`.
 * Baca = query reaktif ke SQLite lokal; tulis = SQLite lokal → antrean sync. Operasi multi-baris
 * dibungkus satu transaksi (terunggah sebagai satu unit).
 */
class TaskRepository(
    private val db: PowerSyncDatabase,
    private val users: UserIdProvider,
) {
    // ------------------------------------------------------------------ baca

    fun watchView(
        view: TaskView,
        today: String,
    ): Flow<List<Task>> {
        // Daftar dibatasi 1000 baris (sama seperti Catatan/Jurnal): akun dengan ribuan tugas
        // tidak lagi memuat seluruh tabel ke memori + recomposition besar di LazyColumn.
        val base = "SELECT $TASK_COLUMNS FROM tasks WHERE parent_id IS NULL"
        val (sql, params) =
            when (view) {
                is TaskView.List ->
                    "$base AND deleted_at IS NULL AND $ACTIVE AND list_id = ? ORDER BY $ACTIVE_ORDER LIMIT $VIEW_ROW_LIMIT" to
                        listOf(view.listId)
                is TaskView.Smart ->
                    when (view.view) {
                        SmartView.Today ->
                            "$base AND deleted_at IS NULL AND status <> 'cancelled' AND due_date = ? " +
                                "ORDER BY status = 'done', $ACTIVE_ORDER LIMIT $VIEW_ROW_LIMIT" to
                                listOf(today)
                        SmartView.Upcoming ->
                            "$base AND deleted_at IS NULL AND $ACTIVE AND due_date > ? ORDER BY $ACTIVE_ORDER LIMIT $VIEW_ROW_LIMIT" to
                                listOf(today)
                        SmartView.Overdue ->
                            "$base AND deleted_at IS NULL AND $ACTIVE AND due_date < ? ORDER BY $ACTIVE_ORDER LIMIT $VIEW_ROW_LIMIT" to
                                listOf(today)
                        SmartView.All ->
                            "$base AND deleted_at IS NULL AND $ACTIVE ORDER BY $ACTIVE_ORDER LIMIT $VIEW_ROW_LIMIT" to
                                emptyList()
                        SmartView.Done ->
                            "$base AND deleted_at IS NULL AND status IN ('done','cancelled') " +
                                "ORDER BY COALESCE(completed_at, updated_at) DESC LIMIT $DONE_ROW_LIMIT" to
                                emptyList()
                        SmartView.Trash ->
                            "$base AND deleted_at IS NOT NULL " +
                                "ORDER BY deleted_at DESC LIMIT $TRASH_ROW_LIMIT" to
                                emptyList()
                    }
            }
        return db.watch(sql, params) { it.toTask() }
    }

    fun watchCounts(today: String): Flow<ViewCounts> =
        db
            .watch(
                // Hitungan badge memakai seluruh tabel; dua hitungan terakhir khusus untuk batas baris
                // tampilan (Today menyertakan tugas selesai, Done/Trash punya batas lebih kecil).
                """SELECT
             COALESCE(SUM(CASE WHEN deleted_at IS NULL AND $ACTIVE AND due_date = ?1 THEN 1 ELSE 0 END), 0),
             COALESCE(SUM(CASE WHEN deleted_at IS NULL AND $ACTIVE AND due_date > ?1 THEN 1 ELSE 0 END), 0),
             COALESCE(SUM(CASE WHEN deleted_at IS NULL AND $ACTIVE AND due_date < ?1 THEN 1 ELSE 0 END), 0),
             COALESCE(SUM(CASE WHEN deleted_at IS NULL AND $ACTIVE THEN 1 ELSE 0 END), 0),
             (SELECT COUNT(*) FROM tasks WHERE deleted_at IS NOT NULL),
             COALESCE(SUM(CASE WHEN deleted_at IS NULL AND status IN ('done','cancelled') THEN 1 ELSE 0 END), 0),
             COALESCE(SUM(CASE WHEN deleted_at IS NULL AND status <> 'cancelled' AND due_date = ?1 THEN 1 ELSE 0 END), 0),
             (SELECT COUNT(*) FROM tasks WHERE deleted_at IS NOT NULL AND parent_id IS NULL)
           FROM tasks WHERE parent_id IS NULL""",
                listOf(today),
            ) { c ->
                val today = c.int(0)
                val upcoming = c.int(1)
                val overdue = c.int(2)
                val all = c.int(3)
                val trash = c.int(4)
                val done = c.int(5)
                val todayRows = c.int(6)
                val trashRows = c.int(7)
                ViewCounts(
                    today = today,
                    todayShown = todayRows.coerceAtMost(VIEW_ROW_LIMIT),
                    upcoming = upcoming,
                    overdue = overdue,
                    all = all,
                    trash = trash,
                    done = done,
                    todayCapped = todayRows > VIEW_ROW_LIMIT,
                    upcomingCapped = upcoming > VIEW_ROW_LIMIT,
                    overdueCapped = overdue > VIEW_ROW_LIMIT,
                    allCapped = all > VIEW_ROW_LIMIT,
                    doneCapped = done > DONE_ROW_LIMIT,
                    trashCapped = trashRows > TRASH_ROW_LIMIT,
                )
            }.map { it.firstOrNull() ?: ViewCounts() }

    /** [includeArchived] = true memasukkan daftar yang diarsipkan (untuk pengelolaan/pemulihan). */
    fun watchLists(includeArchived: Boolean = false): Flow<List<TaskList>> =
        db.watch(
            """SELECT id, name, color, position, COALESCE(is_archived, 0) FROM task_lists
            WHERE deleted_at IS NULL AND (?1 = 1 OR COALESCE(is_archived, 0) = 0)
            ORDER BY COALESCE(is_archived, 0), position, created_at""",
            listOf(if (includeArchived) 1 else 0),
        ) { c -> TaskList(c.getString(0)!!, c.getString(1) ?: "", c.getString(2), c.getDouble(3) ?: 0.0, c.int(4) == 1) }

    fun watchListCounts(): Flow<Map<String, Int>> =
        db
            .watch(
                """SELECT list_id, COUNT(*) FROM tasks WHERE deleted_at IS NULL AND parent_id IS NULL AND list_id IS NOT NULL
           AND $ACTIVE GROUP BY list_id""",
            ) { c -> c.getString(0)!! to c.int(1) }
            .map { it.toMap() }

    fun watchTask(id: String): Flow<Task?> =
        db.watch("SELECT $TASK_COLUMNS FROM tasks WHERE id = ? LIMIT 1", listOf(id)) { it.toTask() }.map { it.firstOrNull() }

    fun watchSubtasks(parentId: String): Flow<List<Task>> =
        db.watch(
            "SELECT $TASK_COLUMNS FROM tasks WHERE parent_id = ? AND deleted_at IS NULL ORDER BY position, created_at",
            listOf(parentId),
        ) { it.toTask() }

    /** Progres subtask per tugas induk. */
    fun watchSubtaskProgress(): Flow<Map<String, Progress>> =
        db
            .watch(
                """SELECT parent_id, COUNT(*), SUM(CASE WHEN status = 'done' THEN 1 ELSE 0 END)
           FROM tasks WHERE deleted_at IS NULL AND parent_id IS NOT NULL AND status <> 'cancelled' GROUP BY parent_id""",
            ) { c -> c.getString(0)!! to Progress(done = c.int(2), total = c.int(1)) }
            .map { it.toMap() }

    /** Fokus: tugas aktif jatuh tempo hari ini atau terlambat. */
    fun watchFocus(
        today: String,
        limit: Int = 7,
    ): Flow<List<Task>> =
        db.watch(
            """SELECT $TASK_COLUMNS FROM tasks WHERE parent_id IS NULL AND deleted_at IS NULL AND $ACTIVE AND due_date <= ?
           ORDER BY due_date, due_time IS NULL, due_time, priority DESC LIMIT ?""",
            listOf(today, limit),
        ) { it.toTask() }

    /**
     * Tugas dengan pengingat yang belum lewat — pemicu reaktif penjadwalan alarm lokal.
     * Dibatasi [REMINDER_PAGE_SIZE] karena hasilnya hanya pemicu; [upcomingReminders] membaca
     * SEMUA halaman saat menyelaraskan alarm.
     */
    fun watchUpcomingReminders(fromIso: String): Flow<List<Task>> {
        val (withT, withSpace) = reminderBounds(fromIso)
        return db.watch(
            """SELECT $TASK_COLUMNS FROM tasks WHERE deleted_at IS NULL AND $ACTIVE AND remind_at IS NOT NULL
               AND ((remind_at >= ? AND substr(remind_at, 11, 1) = 'T')
                    OR (remind_at >= ? AND substr(remind_at, 11, 1) <> 'T'))
               ORDER BY remind_at, id LIMIT $REMINDER_PAGE_SIZE""",
            listOf(withT, withSpace),
        ) { it.toTask() }
    }

    /**
     * `id → remind_at` tugas aktif yang pengingatnya ≥ [fromIso], urut paling dekat. Dibaca per
     * halaman [REMINDER_PAGE_SIZE] sampai habis: sebelumnya `LIMIT 400` membuat pengingat ke-401+
     * tidak pernah terpasang sebagai alarm (kegagalan senyap).
     */
    suspend fun upcomingReminders(fromIso: String): Map<String, String> {
        val all = LinkedHashMap<String, String>()
        var offset = 0
        while (true) {
            val page = reminderPage(fromIso, REMINDER_PAGE_SIZE, offset)
            all.putAll(page)
            if (page.size < REMINDER_PAGE_SIZE) break
            offset += REMINDER_PAGE_SIZE
        }
        return all
    }

    private suspend fun reminderPage(
        fromIso: String,
        limit: Int,
        offset: Int,
    ): Map<String, String> {
        val (withT, withSpace) = reminderBounds(fromIso)
        return db
            .getAll(
                """SELECT id, remind_at FROM tasks WHERE deleted_at IS NULL AND $ACTIVE AND remind_at IS NOT NULL
               AND ((remind_at >= ? AND substr(remind_at, 11, 1) = 'T')
                    OR (remind_at >= ? AND substr(remind_at, 11, 1) <> 'T'))
               ORDER BY remind_at, id LIMIT ? OFFSET ?""",
                listOf(withT, withSpace, limit, offset),
            ) { it.getString(0)!! to it.getString(1)!! }
            .toMap()
    }

    suspend fun get(id: String): Task? = db.getOptional("SELECT $TASK_COLUMNS FROM tasks WHERE id = ?", listOf(id)) { it.toTask() }

    // ------------------------------------------------------------------ tulis

    suspend fun create(input: NewTask): String {
        val userId = users.require()
        val id = Ids.newId()
        db.writeTransactionAsync { tx -> tx.insertTask(id, userId, input, seriesId = null, status = TaskStatus.Todo) }
        return id
    }

    /**
     * Perbarui kolom tugas. Aturan sama dengan webapp: judul dipotong, jam dinormalkan ke
     * `HH:MM:00`, dan tanpa tanggal → tidak boleh ada jam, pengulangan, atau pengingat.
     */
    suspend fun update(
        id: String,
        patch: Map<String, Any?>,
    ) {
        if (patch.isEmpty()) return
        // Allowlist kolom (sama seperti Note/Journal): kunci di luar ini ditolak dengan pesan
        // yang jelas, bukan error SQL mentah — nama kolom diinterpolasi ke SQL di bawah.
        val allowed = setOf("title", "notes", "priority", "list_id", "rrule", "due_date", "due_time", "remind_at")
        patch.keys.firstOrNull { it !in allowed }?.let { throw IllegalArgumentException("Kolom tugas tidak dikenal: $it") }
        val values = LinkedHashMap(patch)
        (values["title"] as? String)?.let { values["title"] = Limits.clip(it.trim(), Limits.TASK_TITLE) }
        if (values.containsKey("due_time")) values["due_time"] = Dates.toDbTime(values["due_time"] as String?)
        if (values.containsKey("due_date") && values["due_date"] == null) {
            values["due_time"] = null
            values["rrule"] = null
            values["remind_at"] = null
        }
        values["updated_at"] = Timestamps.nowIso()
        val columns = values.keys.joinToString(", ") { "$it = ?" }
        db.execute("UPDATE tasks SET $columns WHERE id = ?", values.values.toList() + id)
    }

    /**
     * Lepas tanggal tugas. Pengulangan & pengingat ikut hilang (tidak ada tanggal untuknya), jadi
     * hasilnya membawa aksi Urungkan yang mengembalikan ketiganya sekaligus.
     */
    suspend fun clearSchedule(task: Task): ToggleOutcome {
        val now = Timestamps.nowIso()
        db.execute(
            "UPDATE tasks SET due_date = NULL, due_time = NULL, rrule = NULL, remind_at = NULL, updated_at = ? WHERE id = ?",
            listOf(now, task.id),
        )
        return ToggleOutcome("Tanggal dihapus · pengulangan & pengingat ikut dihapus") {
            db.execute(
                "UPDATE tasks SET due_date = ?, due_time = ?, rrule = ?, remind_at = ?, updated_at = ? WHERE id = ?",
                listOf(task.dueDate, task.dueTime, task.rrule, task.remindAt, Timestamps.nowIso(), task.id),
            )
        }
    }

    private suspend fun setStatus(
        id: String,
        status: TaskStatus,
    ) {
        val now = Timestamps.nowIso()
        db.execute(
            "UPDATE tasks SET status = ?, completed_at = ?, updated_at = ? WHERE id = ?",
            listOf(status.db, if (status == TaskStatus.Done) now else null, now, id),
        )
    }

    /** Centang / batal centang. Tugas berulang → buat kejadian berikutnya (model bergulir). */
    suspend fun toggle(
        task: Task,
        today: String = Dates.today(),
    ): ToggleOutcome {
        if (task.status == TaskStatus.Done || task.status == TaskStatus.Cancelled) {
            setStatus(task.id, TaskStatus.Todo)
            return ToggleOutcome(null, null)
        }
        if (task.isRecurring && task.dueDate != null && task.parentId == null) return completeRecurring(task, today)
        setStatus(task.id, TaskStatus.Done)
        return if (task.parentId == null) {
            ToggleOutcome("Tugas selesai") { setStatus(task.id, task.status) }
        } else {
            ToggleOutcome(null, null)
        }
    }

    /**
     * Baris ini → riwayat (done, rrule = null); baris baru → kejadian berikutnya. Pengingat digeser
     * sejumlah hari yang sama, subtask disalin dalam keadaan belum selesai, dan tag/tautan/lampiran
     * ikut pindah supaya kejadian berikutnya tidak kehilangan metadata seri.
     *
     * Lampiran yang disalin HANYA yang sudah terunggah (`status = 'uploaded'`): baris baru memakai
     * `storage_key` yang sama sehingga objek R2 tidak diduplikasi. Baris pending/failed tidak
     * disalin (objeknya belum tentu ada) dan lampiran subtask tetap milik subtask-nya. Undo
     * menghapus baris salinan tanpa menyentuh objek R2 karena baris asli masih hidup.
     */
    private suspend fun completeRecurring(
        task: Task,
        today: String,
    ): ToggleOutcome {
        val userId = users.require()
        val now = Timestamps.nowIso()
        val seriesId = task.seriesId ?: task.id
        val next = nextDueAfterCompletion(task.rrule!!, task.dueDate!!, today)
        val nextId = if (next != null) Ids.newId() else null
        val copiedAttachmentIds = mutableListOf<String>()
        var completed = false

        db.writeTransactionAsync { tx ->
            // Idempoten terhadap dua ketukan/aksi berbarengan (UI + notifikasi + widget): hanya
            // transaksi pertama yang boleh menandai selesai dan membuat kejadian berikutnya.
            // Transaksi tulis SQLite diserialkan, jadi pembacaan status di dalam transaksi aman.
            val current =
                tx.getOptionalAsync<String>(
                    "SELECT status FROM tasks WHERE id = ?",
                    listOf(task.id),
                ) { it.getString(0) ?: "" }
            if (current == null || current == TaskStatus.Done.db || current == TaskStatus.Cancelled.db) return@writeTransactionAsync
            tx.executeAsync(
                "UPDATE tasks SET status = 'done', completed_at = ?, rrule = NULL, series_id = ?, updated_at = ? WHERE id = ?",
                listOf(now, seriesId, now, task.id),
            )
            completed = true
            if (next != null && nextId != null) {
                tx.insertTask(
                    nextId,
                    userId,
                    NewTask(
                        title = task.title,
                        listId = task.listId,
                        parentId = task.parentId,
                        dueDate = next,
                        dueTime = task.dueTime,
                        priority = task.priority,
                        notes = task.notes,
                        remindAt = shiftRemindAt(task.remindAt, Dates.diffDays(task.dueDate!!, next)),
                        rrule = task.rrule,
                    ),
                    seriesId = seriesId,
                    status = TaskStatus.Todo,
                    position = task.position,
                )
                val subs =
                    tx.getAllAsync(
                        "SELECT $TASK_COLUMNS FROM tasks WHERE parent_id = ? AND deleted_at IS NULL",
                        listOf(task.id),
                    ) { it.toTask() }
                subs.forEach { s ->
                    tx.insertTask(
                        Ids.newId(),
                        userId,
                        NewTask(s.title, s.listId, nextId, null, s.dueTime, s.priority, s.notes),
                        seriesId = null,
                        status = TaskStatus.Todo,
                        position = s.position,
                    )
                }
                val tagIds =
                    tx.getAllAsync(
                        "SELECT tag_id FROM taggings WHERE entity_type = 'task' AND entity_id = ?",
                        listOf(task.id),
                    ) { it.getString(0)!! }
                tagIds.forEach { tagId ->
                    tx.executeAsync(
                        "INSERT INTO taggings (id, user_id, created_at, updated_at, tag_id, entity_type, entity_id) VALUES (?, ?, ?, ?, ?, 'task', ?)",
                        listOf(Ids.newId(), userId, now, now, tagId, nextId),
                    )
                }
                val links =
                    tx.getAllAsync(
                        "SELECT source_type, source_id, target_type, target_id FROM entity_links " +
                            "WHERE (source_type = 'task' AND source_id = ?) OR (target_type = 'task' AND target_id = ?)",
                        listOf(task.id, task.id),
                    ) { l -> listOf(l.getString(0)!!, l.getString(1)!!, l.getString(2)!!, l.getString(3)!!) }
                links.forEach { (sourceType, sourceId, targetType, targetId) ->
                    tx.executeAsync(
                        "INSERT INTO entity_links (id, user_id, created_at, updated_at, source_type, source_id, target_type, target_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                        listOf(
                            Ids.newId(),
                            userId,
                            now,
                            now,
                            sourceType,
                            if (sourceType == "task" && sourceId == task.id) nextId else sourceId,
                            targetType,
                            if (targetType == "task" && targetId == task.id) nextId else targetId,
                        ),
                    )
                }
                // Salin metadata lampiran yang sudah ada di R2. `created_at` asli dipertahankan agar
                // urutan versi di kejadian berikutnya sama; `updated_at` menandai baris baru.
                val attachments =
                    tx.getAllAsync(
                        "SELECT storage_key, file_name, mime_type, size_bytes, sha256, version_label, note, uploaded_at, created_at " +
                            "FROM attachments WHERE entity_type = 'task' AND entity_id = ? AND deleted_at IS NULL " +
                            "AND status = 'uploaded' AND storage_key IS NOT NULL AND storage_key <> '' " +
                            "ORDER BY datetime(created_at), created_at, id",
                        listOf(task.id),
                    ) { a ->
                        CopiedAttachment(
                            storageKey = a.getString(0)!!,
                            fileName = a.getString(1) ?: "file",
                            mimeType = a.getString(2),
                            sizeBytes = a.getLong(3) ?: 0L,
                            sha256 = a.getString(4),
                            versionLabel = a.getString(5),
                            note = a.getString(6),
                            uploadedAt = a.getString(7),
                            createdAt = a.getString(8) ?: now,
                        )
                    }
                attachments.forEach { a ->
                    val copyId = Ids.newId()
                    tx.executeAsync(
                        """INSERT INTO attachments (id, user_id, created_at, updated_at, entity_type, entity_id, storage_key,
                              file_name, mime_type, size_bytes, sha256, version_label, note, status, uploaded_at)
                           VALUES (?, ?, ?, ?, 'task', ?, ?, ?, ?, ?, ?, ?, ?, 'uploaded', ?)""",
                        listOf(
                            copyId,
                            userId,
                            a.createdAt,
                            now,
                            nextId,
                            a.storageKey,
                            a.fileName,
                            a.mimeType,
                            a.sizeBytes,
                            a.sha256,
                            a.versionLabel,
                            a.note,
                            a.uploadedAt,
                        ),
                    )
                    copiedAttachmentIds += copyId
                }
            }
        }

        if (!completed) return ToggleOutcome(null, null)

        val undo: suspend () -> Unit = {
            db.writeTransactionAsync { tx ->
                if (nextId != null) {
                    tx.executeAsync("DELETE FROM taggings WHERE entity_type = 'task' AND entity_id = ?", listOf(nextId))
                    tx.executeAsync(
                        "DELETE FROM entity_links WHERE (source_type = 'task' AND source_id = ?) OR (target_type = 'task' AND target_id = ?)",
                        listOf(nextId, nextId),
                    )
                    // Baris salinan dihapus permanen (bukan soft-delete) supaya server tidak
                    // menganggap objek R2 yatim; objeknya tetap dipakai baris asli kejadian selesai.
                    copiedAttachmentIds.forEach { copyId ->
                        tx.executeAsync("DELETE FROM attachments WHERE id = ?", listOf(copyId))
                    }
                    tx.executeAsync("DELETE FROM tasks WHERE parent_id = ?", listOf(nextId))
                    tx.executeAsync("DELETE FROM tasks WHERE id = ?", listOf(nextId))
                }
                tx.executeAsync(
                    "UPDATE tasks SET status = ?, completed_at = NULL, rrule = ?, updated_at = ? WHERE id = ?",
                    listOf(task.status.db, task.rrule, Timestamps.nowIso(), task.id),
                )
            }
        }
        val message =
            if (next !=
                null
            ) {
                "Selesai · berikutnya ${Dates.relativeDayLabel(next, today).lowercase()}"
            } else {
                "Selesai · seri berakhir"
            }
        return ToggleOutcome(message, undo)
    }

    suspend fun cancel(task: Task): ToggleOutcome {
        val now = Timestamps.nowIso()
        db.execute("UPDATE tasks SET status = 'cancelled', completed_at = NULL, updated_at = ? WHERE id = ?", listOf(now, task.id))
        return ToggleOutcome("Tugas dibatalkan") { setStatus(task.id, task.status) }
    }

    /** Pindahkan ke Sampah beserta subtask-nya. */
    suspend fun remove(task: Task): ToggleOutcome {
        val now = Timestamps.nowIso()
        db.writeTransactionAsync { tx ->
            tx.executeAsync("UPDATE tasks SET deleted_at = ?, updated_at = ? WHERE id = ?", listOf(now, now, task.id))
            tx.executeAsync(
                "UPDATE tasks SET deleted_at = ?, updated_at = ? WHERE parent_id = ? AND deleted_at IS NULL",
                listOf(now, now, task.id),
            )
        }
        // Subtask juga bisa dipulihkan dari Sampah (lihat watchTrash) dan langsung lewat undo ini.
        return if (task.parentId == null) {
            ToggleOutcome("Dipindahkan ke Sampah") { restore(task.id) }
        } else {
            ToggleOutcome("Subtask dipindahkan ke Sampah") { restore(task.id) }
        }
    }

    suspend fun restore(id: String) {
        val now = Timestamps.nowIso()
        db.writeTransactionAsync { tx ->
            // Hanya subtask yang terhapus BERSAMA induk (timestamp sama) yang ikut dipulihkan;
            // subtask yang sengaja dihapus lebih dulu tetap di Sampah.
            val deletedAt =
                tx.getOptionalAsync<String>(
                    "SELECT deleted_at FROM tasks WHERE id = ? AND deleted_at IS NOT NULL",
                    listOf(id),
                ) { it.getString(0) ?: "" }
            tx.executeAsync("UPDATE tasks SET deleted_at = NULL, updated_at = ? WHERE id = ?", listOf(now, id))
            if (deletedAt != null) {
                tx.executeAsync(
                    "UPDATE tasks SET deleted_at = NULL, updated_at = ? WHERE parent_id = ? AND deleted_at = ?",
                    listOf(now, id, deletedAt),
                )
            }
        }
    }

    /** Tunda pengingat N menit dari sekarang (aksi notifikasi). */
    suspend fun snoozeReminder(
        id: String,
        minutes: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        update(id, mapOf("remind_at" to Dates.millisToIso(nowMillis + minutes * 60_000L)))
    }

    // ------------------------------------------------------------------ daftar

    suspend fun createList(
        name: String,
        color: String,
    ): String {
        val userId = users.require()
        val id = Ids.newId()
        val now = Timestamps.nowIso()
        db.execute(
            "INSERT INTO task_lists (id, user_id, created_at, updated_at, name, color, icon, position, is_archived) VALUES (?, ?, ?, ?, ?, ?, NULL, ?, 0)",
            listOf(id, userId, now, now, name.trim().take(80), color, System.currentTimeMillis().toDouble()),
        )
        return id
    }

    suspend fun updateList(
        id: String,
        name: String,
        color: String,
    ) {
        db.execute(
            "UPDATE task_lists SET name = ?, color = ?, updated_at = ? WHERE id = ?",
            listOf(name.trim().take(80), color, Timestamps.nowIso(), id),
        )
    }

    /** Arsipkan / pulihkan daftar tanpa menyentuh tugasnya (padanan `is_archived` webapp). */
    suspend fun archiveList(
        id: String,
        archived: Boolean,
    ) {
        db.execute(
            "UPDATE task_lists SET is_archived = ?, updated_at = ? WHERE id = ?",
            listOf(if (archived) 1 else 0, Timestamps.nowIso(), id),
        )
    }

    /**
     * Hapus daftar; tugas di dalamnya pindah ke "Tanpa daftar". Aksi Urungkan mengembalikan daftar
     * sekaligus `list_id` setiap tugas yang tadi dilepas (bukan hanya membuat daftar kosong).
     */
    suspend fun removeList(id: String): ToggleOutcome {
        val now = Timestamps.nowIso()
        val assigned = mutableListOf<String>()
        db.writeTransactionAsync { tx ->
            assigned += tx.getAllAsync("SELECT id FROM tasks WHERE list_id = ?", listOf(id)) { it.getString(0)!! }
            tx.executeAsync("UPDATE tasks SET list_id = NULL, updated_at = ? WHERE list_id = ?", listOf(now, id))
            tx.executeAsync("UPDATE task_lists SET deleted_at = ?, updated_at = ? WHERE id = ?", listOf(now, now, id))
        }
        return ToggleOutcome("Daftar dihapus. Tugasnya pindah ke Tanpa daftar.") {
            db.writeTransactionAsync { tx ->
                tx.executeAsync(
                    "UPDATE task_lists SET deleted_at = NULL, updated_at = ? WHERE id = ?",
                    listOf(Timestamps.nowIso(), id),
                )
                assigned.forEach { taskId ->
                    tx.executeAsync(
                        "UPDATE tasks SET list_id = ?, updated_at = ? WHERE id = ? AND list_id IS NULL",
                        listOf(id, Timestamps.nowIso(), taskId),
                    )
                }
            }
        }
    }

    private suspend fun ConnectionContext.insertTask(
        id: String,
        userId: String,
        input: NewTask,
        seriesId: String?,
        status: TaskStatus,
        position: Double = System.currentTimeMillis().toDouble(),
    ) {
        val now = Timestamps.nowIso()
        executeAsync(
            """INSERT INTO tasks (id, user_id, created_at, updated_at, list_id, parent_id, series_id, title, notes, status,
                 priority, due_date, due_time, remind_at, rrule, completed_at, position)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?)""",
            listOf(
                id,
                userId,
                now,
                now,
                input.listId,
                input.parentId,
                seriesId,
                Limits.clip(input.title.trim(), Limits.TASK_TITLE),
                input.notes,
                status.db,
                input.priority,
                input.dueDate,
                if (input.dueDate != null) Dates.toDbTime(input.dueTime) else null,
                if (input.dueDate != null) input.remindAt else null,
                if (input.dueDate != null) input.rrule else null,
                position,
            ),
        )
    }
}

internal fun SqlCursor.int(index: Int): Int = getLong(index)?.toInt() ?: 0
