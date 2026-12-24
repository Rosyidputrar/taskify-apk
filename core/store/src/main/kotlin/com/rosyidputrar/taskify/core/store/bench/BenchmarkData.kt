package com.rosyidputrar.taskify.core.store.bench

import com.powersync.PowerSyncDatabase
import kotlin.random.Random

/**
 * Data sintetis BESAR untuk build `benchmark` (Macrobenchmark di CI). Ukurannya sengaja di atas
 * pemakaian wajar satu orang selama bertahun-tahun, supaya jank karena volume data ketahuan:
 * daftar yang tidak dibatasi, pengelompokan di thread UI, query tanpa indeks, dsb.
 *
 * Deterministik (seed tetap) → hasil benchmark antar-run bisa dibandingkan. Ditulis langsung ke
 * tabel PowerSync dalam transaksi bertahap. Database benchmark tidak pernah tersambung ke server,
 * jadi antrean upload yang ikut terisi tidak pernah dikirim ke mana pun.
 */
object BenchmarkData {
    const val USER_ID = "00000000-0000-4000-8000-00000000be0c"

    data class Size(
        val tasks: Int = 4_000,
        val subtasksPerTenTasks: Int = 4,
        val journal: Int = 1_500,
        val notes: Int = 2_000,
        val transactions: Int = 12_000,
        val snippets: Int = 400,
        val projects: Int = 40,
        val tags: Int = 80,
    )

    /** true bila database sudah berisi data benchmark (seeding cukup sekali per instalasi). */
    suspend fun isSeeded(db: PowerSyncDatabase): Boolean =
        db.get("SELECT count(*) FROM tasks WHERE user_id = ?", listOf(USER_ID)) { it.getLong(0) ?: 0L } > 0

    /**
     * Isi database. [today] = "yyyy-MM-dd" (tanggal hari ini perangkat), supaya tugas jatuh tempo,
     * jurnal, dan transaksi tersebar di sekitar hari ini seperti data sungguhan.
     */
    suspend fun seed(db: PowerSyncDatabase, today: String, size: Size = Size()) {
        val rnd = Random(20261219)
        val now = "${today}T08:00:00.000Z"
        val baseDay = java.time.LocalDate.parse(today)
        fun day(offset: Long) = baseDay.plusDays(offset).toString()
        fun uuid(prefix: Int, n: Int) = "%08x-0000-4000-8000-%012x".format(prefix, n)

        // ---- pengaturan, dompet, kategori, list, tag
        insert(db, "user_settings", listOf("id", "user_id", "created_at", "updated_at", "display_name", "currency", "locale", "timezone", "week_start"),
            listOf(listOf(uuid(1, 0), USER_ID, now, now, "Benchmark", "IDR", "id-ID", "Asia/Jakarta", 1)))
        val walletTypes = listOf("cash", "bank", "bank", "ewallet", "ewallet", "investment")
        val wallets = walletTypes.mapIndexed { i, type -> uuid(2, i) to type }
        insert(db, "wallets", listOf("id", "user_id", "created_at", "updated_at", "name", "type", "currency", "initial_balance", "color", "icon", "position", "is_archived"),
            wallets.mapIndexed { i, (id, type) -> listOf(id, USER_ID, now, now, "Dompet ${i + 1}", type, "IDR", 1_000_000L * (i + 1), PALETTE[i % PALETTE.size], "wallet", i.toDouble(), 0) })
        val categories = (0 until 24).map { i -> Triple(uuid(3, i), if (i < 18) "expense" else "income", "Kategori ${i + 1}") }
        insert(db, "categories", listOf("id", "user_id", "created_at", "updated_at", "parent_id", "name", "kind", "color", "icon", "position", "is_archived"),
            categories.mapIndexed { i, (id, kind, name) -> listOf(id, USER_ID, now, now, null, name, kind, PALETTE[i % PALETTE.size], "tag", i.toDouble(), 0) })
        val lists = (0 until 8).map { uuid(4, it) }
        insert(db, "task_lists", listOf("id", "user_id", "created_at", "updated_at", "name", "color", "icon", "position", "is_archived"),
            lists.mapIndexed { i, id -> listOf(id, USER_ID, now, now, "List ${i + 1}", PALETTE[i % PALETTE.size], "list", i.toDouble(), 0) })
        val tags = (0 until size.tags).map { uuid(5, it) }
        insert(db, "tags", listOf("id", "user_id", "created_at", "updated_at", "name", "color"),
            tags.mapIndexed { i, id -> listOf(id, USER_ID, now, now, "tag${i + 1}", PALETTE[i % PALETTE.size]) })

        // ---- tugas (+ subtugas), tersebar 2 tahun ke belakang s.d. 3 bulan ke depan
        val taskRows = ArrayList<List<Any?>>()
        val taggingRows = ArrayList<List<Any?>>()
        var sub = 0
        for (n in 0 until size.tasks) {
            val id = uuid(6, n)
            val offset = rnd.nextLong(-730, 90)
            val status = when {
                offset < -14 -> if (rnd.nextInt(10) < 9) "done" else "todo"
                else -> if (rnd.nextInt(10) < 2) "done" else "todo"
            }
            val due = if (rnd.nextInt(10) < 8) day(offset) else null
            taskRows += listOf(
                id, USER_ID, now, now, null, lists[n % lists.size], null, null, "Tugas ${n + 1} · ${WORDS.random(rnd)} ${WORDS.random(rnd)}",
                if (n % 5 == 0) LOREM else null, status, rnd.nextInt(4), due, if (due != null && n % 3 == 0) "09:00" else null, null,
                if (n % 50 == 0) "FREQ=WEEKLY" else null, if (status == "done") "${due ?: today}T10:00:00.000Z" else null, n.toDouble(),
            )
            if (n % 3 == 0) taggingRows += listOf(uuid(7, taggingRows.size), USER_ID, now, now, tags[n % tags.size], "task", id)
            if (n % 10 < size.subtasksPerTenTasks) {
                repeat(3) { k ->
                    taskRows += listOf(
                        uuid(8, sub++), USER_ID, now, now, null, null, id, null, "Langkah ${k + 1}", null,
                        if (k == 0) "done" else "todo", 0, null, null, null, null, if (k == 0) now else null, k.toDouble(),
                    )
                }
            }
        }
        insert(db, "tasks", TASK_COLUMNS, taskRows)

        // ---- jurnal (≈ satu per hari ke belakang), catatan Markdown panjang
        insert(db, "journal_entries", listOf("id", "user_id", "created_at", "updated_at", "deleted_at", "entry_date", "title", "content", "mood", "is_pinned"),
            (0 until size.journal).map { n ->
                val id = uuid(9, n)
                if (n % 4 == 0) taggingRows += listOf(uuid(7, taggingRows.size), USER_ID, now, now, tags[n % tags.size], "journal_entry", id)
                listOf(id, USER_ID, now, now, null, day(-n.toLong()), "Hari ke-${n + 1}", MARKDOWN, 1 + n % 5, if (n < 3) 1 else 0)
            })
        insert(db, "notes", listOf("id", "user_id", "created_at", "updated_at", "deleted_at", "note_date", "title", "content", "is_pinned"),
            (0 until size.notes).map { n -> listOf(uuid(10, n), USER_ID, now, now, null, if (n % 2 == 0) day(-(n / 2).toLong()) else null, "Catatan ${n + 1}", MARKDOWN, if (n < 4) 1 else 0) })

        // ---- transaksi 3 tahun ke belakang
        insert(db, "transactions", listOf("id", "user_id", "created_at", "updated_at", "deleted_at", "kind", "amount", "wallet_id", "to_wallet_id", "category_id", "occurred_on", "occurred_time", "title", "note", "task_id", "recurring_id", "debt_id"),
            (0 until size.transactions).map { n ->
                val kind = when (n % 20) { 0 -> "transfer"; 1, 2 -> "income"; else -> "expense" }
                val category = when (kind) {
                    "income" -> categories.filter { it.second == "income" }[n % 6].first
                    "expense" -> categories.filter { it.second == "expense" }[n % 18].first
                    else -> null
                }
                listOf(
                    uuid(11, n), USER_ID, now, now, null, kind, (rnd.nextInt(1, 500) * 1_000L), wallets[n % wallets.size].first,
                    if (kind == "transfer") wallets[(n + 1) % wallets.size].first else null, category,
                    day(-(n.toLong() * 1095 / size.transactions)), "%02d:%02d".format(8 + n % 12, n % 60), "Transaksi ${n + 1}", null, null, null, null,
                )
            })
        insert(db, "budgets", listOf("id", "user_id", "created_at", "updated_at", "deleted_at", "category_id", "amount", "start_month", "end_month", "alert_pct"),
            categories.filter { it.second == "expense" }.take(10).mapIndexed { i, c -> listOf(uuid(12, i), USER_ID, now, now, null, c.first, 2_000_000L, "${today.take(7)}-01", null, 80) })

        // ---- kebiasaan: satu dicentang sendiri, satu otomatis dari jurnal
        val habitDay = uuid(17, 0)
        insert(db, "habits", listOf("id", "user_id", "created_at", "updated_at", "name", "metric", "goal", "target", "notify", "position", "weekdays", "per_week"),
            listOf(listOf(habitDay, USER_ID, "${day(-30)}T08:00:00.000Z", now, "Minum air", "manual", "min", 1, 0, 0.0, 127, 0), listOf(uuid(17, 1), USER_ID, "${day(-30)}T08:00:00.000Z", now, "Tulis jurnal", "journal", "min", 1, 0, 1.0, 127, 0)))
        insert(db, "habit_days", listOf("id", "user_id", "created_at", "updated_at", "habit_id", "day", "device", "value"),
            (1..12).map { n -> listOf(uuid(18, n), USER_ID, now, now, habitDay, day(-n.toLong()), "manual", 1) })

        // ---- Vault: snippet multi-berkas & project
        insert(db, "snippets", listOf("id", "user_id", "created_at", "updated_at", "deleted_at", "title", "language", "code", "description", "is_favorite"),
            (0 until size.snippets).map { n -> listOf(uuid(13, n), USER_ID, now, now, null, "Snippet ${n + 1}", "kotlin", CODE, "Contoh potongan kode", if (n % 7 == 0) 1 else 0) })
        insert(db, "snippet_files", listOf("id", "user_id", "created_at", "updated_at", "deleted_at", "snippet_id", "name", "language", "code", "position"),
            (0 until size.snippets).flatMap { n -> (0 until 2).map { k -> listOf(uuid(14, n * 2 + k), USER_ID, now, now, null, uuid(13, n), "file$k.kt", "kotlin", CODE, k.toDouble()) } })
        insert(db, "code_projects", listOf("id", "user_id", "created_at", "updated_at", "deleted_at", "name", "description", "repo_url", "is_favorite", "position"),
            (0 until size.projects).map { n -> listOf(uuid(15, n), USER_ID, now, now, null, "Project ${n + 1}", "Deskripsi project", "https://example.com/repo$n", 0, n.toDouble()) })

        insert(db, "taggings", listOf("id", "user_id", "created_at", "updated_at", "tag_id", "entity_type", "entity_id"), taggingRows)
    }

    private val TASK_COLUMNS = listOf(
        "id", "user_id", "created_at", "updated_at", "deleted_at", "list_id", "parent_id", "series_id", "title", "notes", "status",
        "priority", "due_date", "due_time", "remind_at", "rrule", "completed_at", "position",
    )

    /** INSERT bertahap: 400 baris per transaksi (transaksi raksasa menahan writer terlalu lama). */
    private suspend fun insert(db: PowerSyncDatabase, table: String, columns: List<String>, rows: List<List<Any?>>) {
        val sql = "INSERT INTO $table (${columns.joinToString()}) VALUES (${columns.joinToString { "?" }})"
        rows.chunked(400).forEach { chunk ->
            db.writeTransaction { tx -> chunk.forEach { row -> tx.execute(sql, row) } }
        }
    }

    private val PALETTE = listOf("red", "orange", "amber", "green", "teal", "blue", "indigo", "violet", "pink", "slate")
    private val WORDS = listOf("laporan", "rapat", "belanja", "servis", "bayar", "kirim", "baca", "tulis", "telepon", "cek", "siapkan", "rapikan")
    private const val LOREM = "Catatan tugas dengan beberapa kalimat penjelasan agar baris punya isi yang realistis."
    private val MARKDOWN = """
        ## Ringkasan
        Hari ini **cukup padat**: rapat pagi, menulis laporan, lalu _jalan sore_.

        - [x] Rapat sprint
        - [ ] Kirim laporan kuartal
        - [ ] Telepon ibu

        > Pelan-pelan saja, yang penting jalan.

        ```kotlin
        fun total(items: List<Int>) = items.sum()
        ```
    """.trimIndent()
    private val CODE = """
        fun main() {
            val items = listOf(1, 2, 3)
            println(items.map { it * 2 }.filter { it > 2 }.sum())
        }
    """.trimIndent()
}
