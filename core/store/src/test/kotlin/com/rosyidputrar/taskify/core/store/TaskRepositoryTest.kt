package com.rosyidputrar.taskify.core.store

import com.powersync.PowerSyncDatabase
import com.powersync.inMemory
import com.rosyidputrar.taskify.core.domain.files.AttachmentStatus
import com.rosyidputrar.taskify.core.domain.files.EntityType
import com.rosyidputrar.taskify.core.domain.tasks.RecurrenceFreq
import com.rosyidputrar.taskify.core.domain.tasks.RecurrenceState
import com.rosyidputrar.taskify.core.domain.tasks.TaskStatus
import com.rosyidputrar.taskify.core.domain.tasks.buildRule
import com.rosyidputrar.taskify.core.store.cross.LinkRepository
import com.rosyidputrar.taskify.core.store.files.AttachmentRepository
import com.rosyidputrar.taskify.core.store.files.NewAttachment
import com.rosyidputrar.taskify.core.store.notes.NoteRepository
import com.rosyidputrar.taskify.core.store.tasks.NewTask
import com.rosyidputrar.taskify.core.store.tasks.SmartView
import com.rosyidputrar.taskify.core.store.tasks.TagRepository
import com.rosyidputrar.taskify.core.store.tasks.TaskRepository
import com.rosyidputrar.taskify.core.store.tasks.TaskView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Repository diuji terhadap PowerSync sungguhan (SQLite + ekstensi PowerSync, di memori):
 * view, trigger antrean upload, dan SQL-nya persis seperti di HP.
 */
class TaskRepositoryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val db: PowerSyncDatabase = PowerSyncDatabase.inMemory(TaskifySchema.schema, scope)
    private val users = UserIdProvider { "user-1" }
    private val tasks = TaskRepository(db, users)
    private val tags = TagRepository(db, users)
    private val files = AttachmentRepository(db, users)
    private val today = "2026-10-07"

    @After fun tearDown() = runBlocking {
        db.close()
        scope.cancel()
    }

    @Test fun watchViewIsCappedAt1000() = runBlocking {
        repeat(1005) { i ->
            db.execute(
                "INSERT INTO tasks (id, user_id, title, status, priority, created_at, updated_at, position) VALUES (?, ?, ?, 'todo', 0, '2026-10-01T00:00:00Z', '2026-10-01T00:00:00Z', ?)",
                listOf("t$i", "user-1", "Tugas $i", i.toDouble()),
            )
        }
        assertEquals(1000, tasks.watchView(TaskView.Smart(SmartView.All), today).first().size)
        val counts = tasks.watchCounts(today).first()
        assertEquals(1005, counts.all, "hitungan tetap memakai seluruh data")
        assertTrue(counts.allCapped, "pemanggil bisa tahu daftar dipotong")
        assertFalse(counts.todayCapped)
    }

    @Test fun todayCapCountsCompletedRowsShownByTheView() = runBlocking {
        // Today menampilkan tugas selesai juga (status <> 'cancelled'), sedangkan badge `today`
        // hanya menghitung tugas aktif. Cap harus mengikuti baris yang benar-benar ditampilkan.
        repeat(1001) { i ->
            db.execute(
                "INSERT INTO tasks (id, user_id, title, status, due_date, completed_at, created_at, updated_at, position) VALUES (?, ?, ?, 'done', ?, '2026-10-01T00:00:00Z', '2026-10-01T00:00:00Z', '2026-10-01T00:00:00Z', ?)",
                listOf("td$i", "user-1", "Selesai hari ini $i", today, i.toDouble()),
            )
        }
        assertEquals(1000, tasks.watchView(TaskView.Smart(SmartView.Today), today).first().size)
        val counts = tasks.watchCounts(today).first()
        assertEquals(0, counts.today, "subjudul tetap menghitung tugas aktif saja")
        assertEquals(1000, counts.todayShown, "chip Hari ini mengikuti baris yang tampil (termasuk selesai)")
        assertTrue(counts.todayCapped)
    }

    @Test fun viewCountsReportDoneAndTrashCaps() = runBlocking {
        repeat(301) { i ->
            db.execute(
                "INSERT INTO tasks (id, user_id, title, status, completed_at, created_at, updated_at, position) VALUES (?, ?, ?, 'done', '2026-10-01T00:00:00Z', '2026-10-01T00:00:00Z', '2026-10-01T00:00:00Z', ?)",
                listOf("d$i", "user-1", "Selesai $i", i.toDouble()),
            )
        }
        repeat(301) { i ->
            db.execute(
                "INSERT INTO tasks (id, user_id, title, status, deleted_at, created_at, updated_at, position) VALUES (?, ?, ?, 'todo', '2026-10-02T00:00:00Z', '2026-10-01T00:00:00Z', '2026-10-01T00:00:00Z', ?)",
                listOf("x$i", "user-1", "Sampah $i", i.toDouble()),
            )
        }
        assertEquals(300, tasks.watchView(TaskView.Smart(SmartView.Done), today).first().size)
        assertEquals(300, tasks.watchView(TaskView.Smart(SmartView.Trash), today).first().size)
        val counts = tasks.watchCounts(today).first()
        assertTrue(counts.doneCapped)
        assertTrue(counts.trashCapped)
        assertEquals(301, counts.done)
        assertEquals(301, counts.trash)
    }

    @Test fun createdTaskAppearsInTodayAndQueuesUpload() = runBlocking {
        val id = tasks.create(NewTask("Bayar listrik", dueDate = today, dueTime = "09:00", priority = 3))
        val rows = tasks.watchView(TaskView.Smart(SmartView.Today), today).first()
        assertEquals(listOf(id), rows.map { it.id })
        assertEquals("09:00:00", rows[0].dueTime)
        assertEquals("user-1", rows[0].userId)
        val queued = db.get("SELECT count(*) FROM ps_crud") { it.getLong(0)!! }
        assertEquals(1L, queued)
        assertEquals(1, tasks.watchCounts(today).first().today)
    }

    @Test fun toggleAndUndo() = runBlocking {
        val id = tasks.create(NewTask("Tulis laporan", dueDate = today))
        val outcome = tasks.toggle(tasks.get(id)!!, today)
        assertEquals("Tugas selesai", outcome.message)
        assertEquals(TaskStatus.Done, tasks.get(id)!!.status)
        assertNotNull(tasks.get(id)!!.completedAt)
        outcome.undo!!.invoke()
        assertEquals(TaskStatus.Todo, tasks.get(id)!!.status)
        assertNull(tasks.get(id)!!.completedAt)
    }

    @Test fun completingRecurringRollsToNextOccurrence() = runBlocking {
        val rule = buildRule(RecurrenceState(RecurrenceFreq.Monthly), "2026-01-31")!!
        val id = tasks.create(NewTask("Bayar sewa", dueDate = "2026-01-31", dueTime = "09:00", remindAt = "2026-01-31T02:00:00.000Z", rrule = rule))
        tasks.create(NewTask("Transfer", parentId = id))
        val sub = tasks.watchSubtasks(id).first().single()
        tasks.toggle(sub, "2026-01-31")

        val outcome = tasks.toggle(tasks.get(id)!!, "2026-01-31")
        assertEquals("Selesai · berikutnya sab, 28 feb", outcome.message)
        val done = tasks.get(id)!!
        assertEquals(TaskStatus.Done, done.status)
        assertNull(done.rrule)
        assertEquals(id, done.seriesId)

        val next = db.getAll("SELECT id FROM tasks WHERE series_id = ? AND id <> ?", listOf(id, id)) { it.getString(0)!! }.single()
        val nextTask = tasks.get(next)!!
        assertEquals("2026-02-28", nextTask.dueDate)
        assertEquals(rule, nextTask.rrule)
        assertEquals("2026-02-28T02:00:00.000Z", nextTask.remindAt)
        val copied = tasks.watchSubtasks(next).first().single()
        assertEquals("Transfer", copied.title)
        assertEquals(TaskStatus.Todo, copied.status)

        outcome.undo!!.invoke()
        assertNull(tasks.get(next))
        assertEquals(rule, tasks.get(id)!!.rrule)
        assertEquals(TaskStatus.Todo, tasks.get(id)!!.status)
    }

    @Test fun recurringNextOccurrenceKeepsTagsAndLinks() = runBlocking {
        val links = LinkRepository(db, users)
        val rule = buildRule(RecurrenceState(RecurrenceFreq.Weekly), "2026-01-05")!!
        val id = tasks.create(NewTask("Laporan mingguan", dueDate = "2026-01-05", rrule = rule))
        val other = tasks.create(NewTask("Bahan laporan"))
        tags.addByName("task", id, listOf("kerja", "#rutin"))
        links.link(EntityType.Task, id, EntityType.Task, other)

        tasks.toggle(tasks.get(id)!!, "2026-01-05")
        val next = db.getAll("SELECT id FROM tasks WHERE series_id = ? AND id <> ?", listOf(id, id)) { it.getString(0)!! }.single()

        assertEquals(listOf("kerja", "rutin"), tags.watchEntityTags("task", next).first().map { it.name }.sorted())
        assertEquals(listOf(other), links.watchLinks(EntityType.Task, next).first().map { it.entity.id })
    }

    @Test fun recurringNextOccurrenceCopiesUploadedAttachmentsOnly() = runBlocking {
        val rule = buildRule(RecurrenceState(RecurrenceFreq.Weekly), "2026-01-05")!!
        val id = tasks.create(NewTask("Laporan mingguan", dueDate = "2026-01-05", rrule = rule))
        val sub = tasks.create(NewTask("Langkah", parentId = id))
        val uploaded = files.create(
            NewAttachment(EntityType.Task, id, "template.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", 1_024, "sha-up", versionLabel = "v1", note = "template"),
        )
        val pending = files.create(NewAttachment(EntityType.Task, id, "draf.docx", "application/msword", 2_048, "sha-pending"))
        val failed = files.create(NewAttachment(EntityType.Task, id, "gagal.docx", "application/msword", 4_096, "sha-failed"))
        files.setStatus(uploaded.id, AttachmentStatus.Uploaded)
        files.setStatus(failed.id, AttachmentStatus.Failed)
        val subAttachment = files.create(NewAttachment(EntityType.Task, sub, "sub.png", "image/png", 50, "sha-sub"))
        files.setStatus(subAttachment.id, AttachmentStatus.Uploaded)

        tasks.toggle(tasks.get(id)!!, "2026-01-05")
        val next = db.getAll("SELECT id FROM tasks WHERE series_id = ? AND id <> ?", listOf(id, id)) { it.getString(0)!! }.single()

        val copies = files.watch(EntityType.Task, next).first()
        val copy = copies.single()
        assertNotEquals(uploaded.id, copy.id)
        assertEquals(uploaded.storageKey, copy.storageKey, "objek R2 yang sama, bukan salinan file")
        assertEquals("template.docx", copy.fileName)
        assertEquals(uploaded.mimeType, copy.mimeType)
        assertEquals(uploaded.sizeBytes, copy.sizeBytes)
        assertEquals(uploaded.sha256, copy.sha256)
        assertEquals("v1", copy.versionLabel)
        assertEquals("template", copy.note)
        assertEquals(AttachmentStatus.Uploaded, copy.status)
        assertEquals(files.get(uploaded.id)!!.uploadedAt, copy.uploadedAt)
        assertTrue(copies.none { it.storageKey == pending.storageKey }, "baris pending belum tentu ada di R2")
        assertTrue(copies.none { it.storageKey == failed.storageKey }, "baris failed belum tentu ada di R2")
        assertTrue(copies.none { it.storageKey == subAttachment.storageKey }, "lampiran subtask tetap milik subtask")
        assertEquals(2, files.liveCountByStorageKey(uploaded.storageKey), "baris asli + salinan")
        val usage = files.watchUsage().first()
        assertEquals(1_024L + 2_048 + 4_096 + 50, usage.bytes, "objek yang dipakai salinan hanya dihitung sekali")
        assertEquals(4, usage.files, "file fisik: template, draf pending, gagal, lampiran subtask")
        assertEquals(5, usage.rows, "jumlah baris hidup tetap informatif")
    }

    @Test fun undoRolloverDeletesAttachmentCopiesButKeepsOriginalRow() = runBlocking {
        val rule = buildRule(RecurrenceState(RecurrenceFreq.Weekly), "2026-01-05")!!
        val id = tasks.create(NewTask("Laporan mingguan", dueDate = "2026-01-05", rrule = rule))
        val uploaded = files.create(NewAttachment(EntityType.Task, id, "template.docx", "application/msword", 1_024, "sha-up"))
        files.setStatus(uploaded.id, AttachmentStatus.Uploaded)

        val outcome = tasks.toggle(tasks.get(id)!!, "2026-01-05")
        val next = db.getAll("SELECT id FROM tasks WHERE series_id = ? AND id <> ?", listOf(id, id)) { it.getString(0)!! }.single()
        assertEquals(1, files.watch(EntityType.Task, next).first().size)

        outcome.undo!!.invoke()
        assertNull(tasks.get(next))
        assertTrue(files.watch(EntityType.Task, next).first().isEmpty(), "baris salinan ikut dihapus saat rollover dibatalkan")
        assertEquals(uploaded.id, files.get(uploaded.id)!!.id, "baris asli tetap hidup")
        assertEquals(1, files.liveCountByStorageKey(uploaded.storageKey), "tinggal baris asli; tidak ada objek R2 yang perlu dihapus")
    }

    @Test fun doubleTapOnRecurringTaskCreatesOnlyOneNextOccurrence() = runBlocking {
        val rule = buildRule(RecurrenceState(RecurrenceFreq.Daily), today)!!
        val id = tasks.create(NewTask("Minum obat", dueDate = today, rrule = rule))
        val stale = tasks.get(id)!!
        // Dua aksi beruntun memakai snapshot yang sama (UI + notifikasi/widget).
        tasks.toggle(stale, today)
        val second = tasks.toggle(stale, today)
        assertNull(second.message, "ketukan kedua tidak boleh melaporkan selesai lagi")
        assertEquals(1, db.get("SELECT count(*) FROM tasks WHERE series_id = ? AND status = 'todo'", listOf(id)) { it.getLong(0)!! })
    }

    @Test fun deletedSubtaskCanBeRestored() = runBlocking {
        val parent = tasks.create(NewTask("Pindahan"))
        val sub = tasks.create(NewTask("Langkah", parentId = parent))
        val outcome = tasks.remove(tasks.get(sub)!!)
        assertEquals("Subtask dipindahkan ke Sampah", outcome.message)
        assertNotNull(outcome.undo)
        assertTrue(tasks.watchSubtasks(parent).first().isEmpty())
        outcome.undo!!.invoke()
        assertEquals(1, tasks.watchSubtasks(parent).first().size)
    }

    @Test fun updateRejectsUnknownColumns() = runBlocking {
        val id = tasks.create(NewTask("Rapat", dueDate = today, priority = 1))
        // Kolom yang salah ketik / di luar allowlist ditolak dengan pesan jelas, bukan error SQL.
        assertFailsWith<IllegalArgumentException> { tasks.update(id, mapOf("titel" to "Salah ketik")) }
        assertFailsWith<IllegalArgumentException> { tasks.update(id, mapOf("deleted_at" to "2026-01-01T00:00:00Z")) }
        assertFailsWith<IllegalArgumentException> { tasks.update(id, mapOf("status" to "done")) }
        // Semua kolom yang dipakai pemanggil tetap jalan.
        tasks.update(id, mapOf("title" to "Rapat tim", "notes" to "bawa laptop", "priority" to 2, "list_id" to null, "rrule" to null, "due_date" to today, "due_time" to "10:00", "remind_at" to null))
        val t = tasks.get(id)!!
        assertEquals("Rapat tim", t.title)
        assertEquals("bawa laptop", t.notes)
        assertEquals(2, t.priority)
        assertEquals("10:00:00", t.dueTime)
    }

    @Test fun clearingDateClearsTimeRuleAndReminder() = runBlocking {
        val id = tasks.create(NewTask("Rapat", dueDate = today, dueTime = "10:00", remindAt = "2026-10-07T02:50:00.000Z", rrule = "FREQ=DAILY;INTERVAL=1"))
        tasks.update(id, mapOf("due_date" to null))
        val t = tasks.get(id)!!
        assertNull(t.dueTime)
        assertNull(t.rrule)
        assertNull(t.remindAt)
        tasks.update(id, mapOf("title" to "x".repeat(400)))
        assertEquals(300, tasks.get(id)!!.title.length)
    }

    @Test fun subtaskProgressAndSoftDeleteWithRestore() = runBlocking {
        val id = tasks.create(NewTask("Pindahan"))
        repeat(3) { tasks.create(NewTask("Langkah $it", parentId = id)) }
        val first = tasks.watchSubtasks(id).first().first()
        tasks.toggle(first)
        val progress = tasks.watchSubtaskProgress().first()[id]!!
        assertEquals(1, progress.done)
        assertEquals(3, progress.total)

        val outcome = tasks.remove(tasks.get(id)!!)
        // Hitungan Sampah = isi yang tampil (induk + 3 subtask), bukan induk saja.
        assertEquals(4, tasks.watchCounts(today).first().trash)
        assertFalse(tasks.watchCounts(today).first().trashCapped, "4 baris Sampah jelas belum terpotong")
        assertTrue(tasks.watchSubtasks(id).first().isEmpty())
        outcome.undo!!.invoke()
        assertEquals(3, tasks.watchSubtasks(id).first().size)
    }

    @Test fun restoringParentDoesNotResurrectIndependentlyDeletedSubtask() = runBlocking {
        val parent = tasks.create(NewTask("Pindahan"))
        val a = tasks.create(NewTask("Langkah A", parentId = parent))
        val b = tasks.create(NewTask("Langkah B", parentId = parent))
        val bTask = tasks.get(b)!!
        tasks.remove(bTask) // dihapus sendiri lebih dulu
        tasks.remove(tasks.get(parent)!!)
        tasks.restore(parent)
        assertEquals(listOf(a), tasks.watchSubtasks(parent).first().map { it.id })
        assertNull(tasks.watchSubtasks(parent).first().firstOrNull { it.id == b })
    }

    @Test fun focusListsOverdueThenToday() = runBlocking {
        tasks.create(NewTask("Nanti", dueDate = "2026-10-09"))
        val late = tasks.create(NewTask("Terlambat", dueDate = "2026-10-01"))
        val now = tasks.create(NewTask("Sekarang", dueDate = today, priority = 3))
        assertEquals(listOf(late, now), tasks.watchFocus(today).first().map { it.id })
    }

    @Test fun tagsAreReusedCaseInsensitively() = runBlocking {
        val a = tasks.create(NewTask("A"))
        val b = tasks.create(NewTask("B"))
        tags.addByName("task", a, listOf("Kerja", "#urgent"))
        tags.addByName("task", b, listOf("kerja"))
        tags.addByName("task", b, listOf("KERJA"))
        val all = tags.watchAll().first()
        assertEquals(listOf("kerja", "urgent"), all.map { it.name })
        assertEquals(2, all.first().count)
        assertEquals(listOf("kerja"), tags.watchTagMap("task").first()[b]!!.map { it.name })
        tags.remove("task", a, all.first().id)
        assertEquals(listOf("urgent"), tags.watchEntityTags("task", a).first().map { it.name })
    }

    @Test fun listsAndReminders() = runBlocking {
        val list = tasks.createList("Rumah", "teal")
        val id = tasks.create(NewTask("Cat pagar", listId = list, dueDate = today, remindAt = "2026-10-07T02:00:00.000Z"))
        assertEquals(mapOf(list to 1), tasks.watchListCounts().first())
        assertEquals(listOf(id), tasks.watchView(TaskView.List(list), today).first().map { it.id })
        assertEquals(listOf(id), tasks.watchUpcomingReminders("2026-10-07T00:00:00.000Z").first().map { it.id })
        assertTrue(tasks.watchUpcomingReminders("2026-10-08T00:00:00.000Z").first().isEmpty())
        assertEquals(mapOf(id to "2026-10-07T02:00:00.000Z"), tasks.upcomingReminders("2026-10-07T00:00:00.000Z"))
        assertTrue(tasks.upcomingReminders("2026-10-08T00:00:00.000Z").isEmpty())
        tasks.removeList(list)
        assertNull(tasks.get(id)!!.listId)
        assertTrue(tasks.watchLists().first().isEmpty())
    }

    @Test fun remindersReadLocalAndSyncedTimestampFormats() = runBlocking {
        val local = tasks.create(NewTask("Lokal", dueDate = today, remindAt = "2026-10-07T02:00:00.000Z"))
        // Baris dari server memakai pemisah spasi + offset, bukan format tulisan lokal.
        db.execute(
            "INSERT INTO tasks (id, user_id, title, status, priority, due_date, remind_at, created_at, updated_at, position) VALUES ('synced', 'user-1', 'Sinkron', 'todo', 0, ?, '2026-10-07 03:00:00+00:00', '2026-10-01T00:00:00Z', '2026-10-01T00:00:00Z', 1)",
            listOf(today),
        )
        assertEquals(setOf(local, "synced"), tasks.upcomingReminders("2026-10-07T00:00:00.000Z").keys)
        assertEquals(setOf(local, "synced"), tasks.watchUpcomingReminders("2026-10-07T00:00:00.000Z").first().map { it.id }.toSet())
        assertTrue(tasks.upcomingReminders("2026-10-08T00:00:00.000Z").isEmpty())
        // Pengingat lokal yang sudah lewat tidak boleh ikut hanya karena pemisahnya 'T'.
        db.execute("UPDATE tasks SET remind_at = '2026-10-07T01:00:00.000Z' WHERE id = ?", listOf(local))
        assertTrue(tasks.watchUpcomingReminders("2026-10-07T01:30:00.000Z").first().none { it.id == local })
        assertEquals(mapOf("synced" to "2026-10-07 03:00:00+00:00"), tasks.upcomingReminders("2026-10-07T02:30:00.000Z"))
    }

    @Test fun upcomingRemindersPaginatesPast400() = runBlocking {
        // 450 pengingat akan datang: batas 400 lama membuat 50 terakhir tidak pernah dipasang
        // sebagai alarm.
        val start = Instant.parse("2026-10-07T00:00:00Z")
        repeat(450) { i ->
            val at = start.plusSeconds(i * 60L)
            db.execute(
                "INSERT INTO tasks (id, user_id, title, status, priority, remind_at, created_at, updated_at, position) VALUES (?, 'user-1', ?, 'todo', 0, ?, '2026-10-01T00:00:00Z', '2026-10-01T00:00:00Z', ?)",
                listOf("r$i", "Pengingat $i", at.toString(), i.toDouble()),
            )
        }
        val all = tasks.upcomingReminders("2026-10-07T00:00:00.000Z")
        assertEquals(450, all.size)
        assertEquals("r0", all.keys.first(), "urut paling dekat dulu")
        assertEquals("r449", all.keys.last())

        // Halaman berikutnya tetap unik (tidak ada baris terlewat/dobel karena offset).
        assertEquals(450, tasks.upcomingReminders("2026-10-07T00:00:00.000Z").keys.distinct().size)
    }

    @Test fun concurrentTagWritesDoNotDuplicateTagsOrTaggings() = runBlocking {
        val ids = (0 until 12).map { tasks.create(NewTask("Tugas $it")) }
        // Sebelum perbaikan, ensureTags membaca di luar transaksi sehingga balapan ini bisa
        // membuat 12 tag "kerja" dan tagging ganda untuk entitas yang sama.
        ids.map { id -> async(Dispatchers.IO) { tags.addByName("task", id, listOf("Kerja", "#kerja")) } }.awaitAll()
        ids.map { id -> async(Dispatchers.IO) { tags.addByName("task", id, listOf("kerja")) } }.awaitAll()
        assertEquals(listOf("kerja"), tags.watchAll().first().map { it.name })
        assertEquals(1, db.get("SELECT count(*) FROM tags") { it.getLong(0)!! })
        assertEquals(12, db.get("SELECT count(*) FROM taggings") { it.getLong(0)!! })
        ids.forEach { assertEquals(1, tags.watchEntityTags("task", it).first().size) }
    }

    @Test fun clearingScheduleUndoRestoresDateRuleAndReminder() = runBlocking {
        val rule = "FREQ=WEEKLY;INTERVAL=1;BYDAY=MO"
        val id = tasks.create(NewTask("Rapat", dueDate = today, dueTime = "09:00", remindAt = "2026-10-07T02:00:00.000Z", rrule = rule))
        val before = tasks.get(id)!!
        val outcome = tasks.clearSchedule(before)
        assertTrue(outcome.message!!.contains("pengulangan & pengingat"))
        assertNull(tasks.get(id)!!.dueDate)
        assertNull(tasks.get(id)!!.dueTime)
        assertNull(tasks.get(id)!!.rrule)
        assertNull(tasks.get(id)!!.remindAt)
        outcome.undo!!.invoke()
        val after = tasks.get(id)!!
        assertEquals(before.dueDate, after.dueDate)
        assertEquals(before.dueTime, after.dueTime)
        assertEquals(rule, after.rrule)
        assertEquals(before.remindAt, after.remindAt)
    }

    @Test fun removingListKeepsConfirmationUndoAndRestoresAssignments() = runBlocking {
        val list = tasks.createList("Rumah", "teal")
        val inside = tasks.create(NewTask("Cat pagar", listId = list))
        val outside = tasks.create(NewTask("Beli sabun"))
        val outcome = tasks.removeList(list)
        assertNull(tasks.get(inside)!!.listId)
        assertNull(tasks.get(outside)!!.listId)
        assertTrue(tasks.watchLists().first().isEmpty())
        outcome.undo!!.invoke()
        assertEquals(list, tasks.get(inside)!!.listId)
        assertNull(tasks.get(outside)!!.listId, "tugas tanpa daftar tidak ikut dipulihkan")
        assertEquals(listOf(list), tasks.watchLists().first().map { it.id })
    }

    @Test fun archivedListsAreHiddenButManageable() = runBlocking {
        val list = tasks.createList("Kerja", "blue")
        tasks.archiveList(list, archived = true)
        assertTrue(tasks.watchLists().first().isEmpty(), "daftar arsip tidak muncul di pemilih biasa")
        val archived = tasks.watchLists(includeArchived = true).first().single()
        assertEquals(list, archived.id)
        assertTrue(archived.archived)
        tasks.archiveList(list, archived = false)
        assertFalse(tasks.watchLists().first().single().archived)
    }

    @Test fun tagCountsIgnoreEntitiesInTrash() = runBlocking {
        val notes = NoteRepository(db, users)
        val noteId = notes.create(date = today, title = "Resep")
        tags.addByName("note", noteId, listOf("masak"))
        assertEquals(1, tags.watchAll().first().single().count)
        assertEquals(1, tags.watchTagged(tags.watchAll().first().single().id).first().size)

        notes.remove(noteId)
        assertEquals(0, tags.watchAll().first().single().count, "hitungan tidak boleh memasukkan Sampah")
        assertTrue(tags.watchTagged(tags.watchAll().first().single().id).first().isEmpty())

        notes.restore(noteId)
        assertEquals(1, tags.watchAll().first().single().count)
    }
}
