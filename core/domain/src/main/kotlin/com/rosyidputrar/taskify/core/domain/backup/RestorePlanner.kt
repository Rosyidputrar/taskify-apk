package com.rosyidputrar.taskify.core.domain.backup

import com.rosyidputrar.taskify.core.common.Ids
import com.rosyidputrar.taskify.core.domain.finance.deterministicUuid
import com.rosyidputrar.taskify.core.domain.habits.HabitEntry
import com.rosyidputrar.taskify.core.domain.sandi.SandiCrypto
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/** Keadaan akun saat ini yang menentukan apa yang boleh dan perlu dipulihkan. */
class RestoreTarget(
    val userId: String,
    /** Semua id yang sudah ada per tabel, termasuk Sampah. */
    val ids: Map<String, Set<String>>,
    /** `wrapped_key` brankas saat ini; null = akun belum punya brankas Sandi. */
    val wrappedKey: String?,
    /** Server sudah menolak ciphertext tanpa label kunci (pernah rotasi). */
    val labelsRequired: Boolean,
    /** nama kecil → id, hanya yang aktif. Dipakai saat memulihkan ke akun lain agar tidak kembar. */
    val tagsByName: Map<String, String> = emptyMap(),
    /** (nama kecil, jenis) → id, hanya yang aktif. */
    val categoriesByName: Map<Pair<String, String>, String> = emptyMap(),
)

class PlannedRow(val table: String, val id: String, val values: Map<String, JsonElement>)

/**
 * Rencana pemulihan. [groups] = satuan transaksi lokal, urut sesuai ketergantungan di server; tiap
 * grup dikirim utuh, dan pemulihan yang terputus aman diulang (yang sudah masuk dilewati).
 */
class RestorePlan(
    val groups: List<List<PlannedRow>>,
    /** Baris baru per tabel. */
    val added: Map<String, Int>,
    /** Baris yang sudah ada di akun ini (tidak disentuh). */
    val existing: Int,
    /** Item terenkripsi yang butuh master password dari saat backup dibuat. */
    val needsOldVault: Int,
    /** Lampiran dari akun lain (berkasnya milik akun itu). */
    val foreignAttachments: Int,
    /** Baris yang acuannya hilang dari backup. */
    val broken: Int,
    val otherAccount: Boolean,
    /** Perlu brankas dibuat dulu di akun ini sebelum item terenkripsi bisa dipindahkan. */
    val needsVaultHere: Boolean,
) {
    val total: Int get() = groups.sumOf { it.size }
}

/**
 * Enkripsi ulang satu baris dari brankas di dalam backup ke brankas akun ini. Mengembalikan null
 * bila tidak bisa dibuka.
 */
fun interface VaultTransfer {
    fun reseal(table: String, oldId: String, newId: String, oldFileId: String?, newFileId: String?, enc: String): String?
}

/**
 * Menyusun pemulihan. Prinsip:
 *  - HANYA menambah yang hilang. Data yang ada (termasuk di Sampah) tidak pernah ditimpa/dihapus.
 *  - Tag, tautan, dan versi konfigurasi yang terhapus dari item yang MASIH ADA tidak dikembalikan:
 *    itu keputusan pengguna sesudah backup, bukan kehilangan data.
 *  - Ciphertext hanya masuk bila bisa dibuka brankas akun ini (server juga menolaknya bila tidak).
 *  - Akun berbeda: semua id diganti id turunan yang tetap (baris aslinya bisa masih ada di server
 *    milik akun lama), sehingga mengulang pemulihan tidak menggandakan data.
 */
class RestorePlanner(private val snapshot: BackupSnapshot, private val target: RestoreTarget, private val transfer: VaultTransfer? = null) {
    private val otherAccount = snapshot.userId != target.userId
    private val merged = HashMap<String, String>()
    private val added = LinkedHashMap<String, LinkedHashMap<String, PlannedRow>>()
    private var existing = 0
    private var locked = 0
    private var foreignAttachments = 0
    private var broken = 0

    private val backupWrappedKey = snapshot.rows("pw_keys").firstOrNull()?.text("wrapped_key")
    /** Akun yang sama kehilangan brankasnya: record kuncinya dipulihkan bersama isinya. */
    private val restoresVault = !otherAccount && target.wrappedKey == null && backupWrappedKey != null

    fun plan(): RestorePlan {
        if (otherAccount) mergeByName()
        if (restoresVault) add("pw_keys", snapshot.rows("pw_keys").first(), drop = setOf("rotated_from", "labels_required_at"))
        for (table in PLAIN) snapshot.rows(table).forEach { plain(table, it) }
        for (table in listOf("notes", "journal_entries", "pw_items")) snapshot.rows(table).forEach { sealed(table, it) }
        dropDangling("categories", "tasks")
        for (table in DEPENDENT) snapshot.rows(table).forEach { plain(table, it) }
        configs()
        totpLog()
        attachments()
        joins()
        return RestorePlan(
            groups = groups(),
            added = added.mapValues { it.value.size }.filterValues { it > 0 },
            existing = existing,
            needsOldVault = locked,
            foreignAttachments = foreignAttachments,
            broken = broken,
            otherAccount = otherAccount,
            needsVaultHere = locked > 0 && target.wrappedKey == null,
        )
    }

    // ------------------------------------------------------------------ id

    private fun newId(old: String): String = when {
        !otherAccount -> old
        else -> merged[old] ?: transferredId(target.userId, old)
    }

    private fun mergeByName() {
        snapshot.rows("tags").forEach { r -> target.tagsByName[r.text("name").orEmpty().trim().lowercase()]?.let { merged[r.id] = it } }
        snapshot.rows("categories").forEach { r ->
            target.categoriesByName[r.text("name").orEmpty().trim().lowercase() to r.text("kind").orEmpty()]?.let { merged[r.id] = it }
        }
    }

    private fun exists(table: String, id: String) = target.ids[table]?.contains(id) == true
    private fun isNew(table: String, id: String) = added[table]?.containsKey(id) == true
    private fun present(table: String, id: String) = exists(table, id) || isNew(table, id)

    // ------------------------------------------------------------------ baris

    private fun add(table: String, row: BackupRow, override: Map<String, JsonElement> = emptyMap(), drop: Set<String> = emptySet()) {
        val id = newId(row.id)
        val refs = REFS[table].orEmpty().map { it.column }.toSet() + EXTRA_IDS[table].orEmpty()
        val values = row.values.filterKeys { it !in drop }.mapValues { (column, value) ->
            val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (column in refs && text != null && Ids.isUuid(text)) JsonPrimitive(newId(text)) else value
        }
        added.getOrPut(table) { LinkedHashMap() }[id] = PlannedRow(table, id, values + override + ("user_id" to JsonPrimitive(target.userId)))
    }

    /** false = sudah ada (dihitung) dan tidak perlu ditambahkan. */
    private fun missing(table: String, row: BackupRow): Boolean {
        if (!exists(table, newId(row.id))) return true
        existing++
        return false
    }

    private fun plain(table: String, row: BackupRow) {
        if (!missing(table, row)) return
        val override = HashMap<String, JsonElement>()
        // Sidik perangkat memuat id akun: di akun baru HP yang sama punya sidik lain, dan angkanya jangan terjumlah dua kali.
        val device = row.text("device")
        if (table == "habit_days" && otherAccount && device != null && device != HabitEntry.MANUAL && !device.startsWith(HabitEntry.RESTORED)) {
            override["device"] = JsonPrimitive(HabitEntry.RESTORED + device.take(16))
        }
        // Kategori & tugas mengacu ke tabelnya sendiri → diperiksa setelah semuanya terkumpul.
        for (ref in REFS[table].orEmpty().filter { it.table != table }) {
            val old = row.text(ref.column) ?: continue
            if (present(ref.table, newId(old))) continue
            if (ref.required) { broken++; return }
            override[ref.column] = JsonNull
        }
        add(table, row, override)
    }

    private fun dropDangling(vararg tables: String) = tables.forEach { table ->
        val rows = added[table] ?: return@forEach
        rows.values.toList().forEach { r ->
            val parent = (r.values["parent_id"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@forEach
            if (!present(table, parent)) rows[r.id] = PlannedRow(table, r.id, r.values + ("parent_id" to JsonNull))
        }
    }

    // ------------------------------------------------------------------ terenkripsi

    /** Ciphertext yang bisa dipakai di akun ini, atau null (dihitung sebagai butuh brankas lama). */
    private fun usableEnc(table: String, oldId: String, enc: String, oldFileId: String? = null): String? {
        if (!otherAccount) {
            val current = if (restoresVault) backupWrappedKey else target.wrappedKey
            val ref = SandiCrypto.splitEnc(enc).ref
            val sameKey = current != null && if (ref != null) {
                ref == SandiCrypto.keyRef(current)
            } else {
                backupWrappedKey == current && (restoresVault || !target.labelsRequired)
            }
            if (sameKey) return enc
        }
        return transfer?.reseal(table, oldId, newId(oldId), oldFileId, oldFileId?.let(::newId), enc)
    }

    private fun sealed(table: String, row: BackupRow) {
        if (!missing(table, row)) return
        val enc = row.text("enc") ?: return if (table == "pw_items") Unit else add(table, row)
        val usable = usableEnc(table, row.id, enc)
        if (usable == null) locked++ else add(table, row, mapOf("enc" to JsonPrimitive(usable)))
    }

    /** Berkas konfigurasi hanya dipulihkan bersama versinya; berkas kosong tak terbuka tidak berguna. */
    private fun configs() {
        val versions = snapshot.rows("config_versions").groupBy { it.text("file_id") }
        for (file in snapshot.rows("config_files")) {
            if (!missing("config_files", file)) continue
            val own = versions[file.id].orEmpty()
            val usable = own.mapNotNull { v -> usableEnc("config_versions", v.id, v.text("enc").orEmpty(), file.id)?.let { v to it } }
            if (own.isNotEmpty() && usable.isEmpty()) { locked++; continue }
            val project = file.text("project_id")
            add("config_files", file, if (project != null && !present("code_projects", newId(project))) mapOf("project_id" to JsonNull) else emptyMap())
            usable.forEach { (v, enc) -> if (!exists("config_versions", newId(v.id))) add("config_versions", v, mapOf("enc" to JsonPrimitive(enc))) }
        }
    }

    /** Riwayat kode 2FA hanya ikut bila Sandinya sendiri dipulihkan & riwayat di sini masih kosong. */
    private fun totpLog() {
        if (added["pw_items"].isNullOrEmpty() || !target.ids["pw_totp_log"].isNullOrEmpty()) return
        snapshot.rows("pw_totp_log").forEach { r ->
            usableEnc("pw_totp_log", r.id, r.text("enc").orEmpty())?.let { add("pw_totp_log", r, mapOf("enc" to JsonPrimitive(it))) }
        }
    }

    // ------------------------------------------------------------------ acuan ke jenis apa pun

    private fun attachments() = snapshot.rows("attachments").forEach { r ->
        if (r.text("status") != "uploaded") return@forEach // berkasnya hanya pernah ada di HP lama
        if (otherAccount) { foreignAttachments++; return@forEach }
        if (!missing("attachments", r)) return@forEach
        val table = ENTITY_TABLES[r.text("entity_type")]
        if (table == null || !present(table, r.text("entity_id").orEmpty())) broken++ else add("attachments", r)
    }

    private fun joins() {
        for (r in snapshot.rows("taggings")) {
            if (!missing("taggings", r)) continue
            val tag = newId(r.text("tag_id") ?: continue)
            val table = ENTITY_TABLES[r.text("entity_type")] ?: continue
            val entity = newId(r.text("entity_id") ?: continue)
            if (present("tags", tag) && present(table, entity) && (isNew("tags", tag) || isNew(table, entity))) add("taggings", r)
        }
        for (r in snapshot.rows("entity_links")) {
            if (!missing("entity_links", r)) continue
            val source = ENTITY_TABLES[r.text("source_type")] ?: continue
            val dest = ENTITY_TABLES[r.text("target_type")] ?: continue
            val from = newId(r.text("source_id") ?: continue)
            val to = newId(r.text("target_id") ?: continue)
            if (present(source, from) && present(dest, to) && (isNew(source, from) || isNew(dest, to))) add("entity_links", r)
        }
    }

    // ------------------------------------------------------------------ urutan kirim

    private fun rowsOf(table: String): List<PlannedRow> = added[table]?.values?.toList().orEmpty()

    /** Induk selalu sebelum anak: satu grup bisa ditolak server tanpa menyeret grup lain. */
    private fun parentsFirst(rows: List<PlannedRow>): List<PlannedRow> {
        val byId = rows.associateBy { it.id }
        val out = LinkedHashMap<String, PlannedRow>()
        fun visit(r: PlannedRow, path: Set<String>) {
            if (r.id in out || r.id in path) return
            (r.values["parent_id"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { byId[it] }?.let { visit(it, path + r.id) }
            out[r.id] = r
        }
        rows.forEach { visit(it, emptySet()) }
        return out.values.toList()
    }

    private fun groups(): List<List<PlannedRow>> = buildList {
        // 1. Kunci brankas dulu: server menolak semua ciphertext sebelum kuncinya ada.
        add(rowsOf("pw_keys") + rowsOf("pw_totp_log"))
        // 2. Tag, pemasangan tag & tautan SEBELUM itemnya (tidak ada foreign key ke item). Bila
        //    pemulihan terputus sesudah ini, item yang tersisa tetap "hilang" dan ikut di ulangan —
        //    kalau dibalik, tag item yang terlanjur masuk tidak akan pernah kembali.
        add(rowsOf("tags") + rowsOf("taggings") + rowsOf("entity_links"))
        for (table in WRITE_ORDER) {
            val rows = rowsOf(table)
            addAll((if (table == "tasks" || table == "categories") parentsFirst(rows) else rows).chunked(GROUP_ROWS))
        }
        // 3. Berkas konfigurasi bersama semua versinya.
        val versions = rowsOf("config_versions").groupBy { (it.values["file_id"] as? JsonPrimitive)?.content }
        rowsOf("config_files").forEach { add(listOf(it) + versions[it.id].orEmpty()) }
    }.filter { it.isNotEmpty() }

    private class Ref(val column: String, val table: String, val required: Boolean = false)

    companion object {
        /** Id tetap untuk baris yang dipindah ke akun lain. */
        fun transferredId(userId: String, oldId: String): String = deterministicUuid("taskify:restore:$userId:$oldId")

        /** Satu grup = satu permintaan unggah per tabel; kecil supaya satu penolakan tidak meluas. */
        const val GROUP_ROWS = 50

        private val PLAIN = listOf("tags", "task_lists", "tasks", "wallets", "categories", "debts", "snippets", "code_projects", "habits")
        private val DEPENDENT = listOf("recurring_transactions", "transactions", "budgets", "snippet_files", "habit_days")
        private val WRITE_ORDER = listOf(
            "task_lists", "tasks", "journal_entries", "notes", "wallets", "categories", "debts", "recurring_transactions",
            "transactions", "budgets", "snippets", "snippet_files", "code_projects", "attachments", "pw_items",
            "habits", "habit_days",
        )
        /** Sengaja tidak dipulihkan: dibuat server sendiri (pengaturan akun) / tautan publik berbatas waktu. */
        val NOT_RESTORED = setOf("user_settings", "temp_files")
        /** Semua tabel yang ditangani; dites terhadap skema supaya tabel baru tidak diam-diam terlewat. */
        val HANDLED: Set<String> = (WRITE_ORDER + listOf("tags", "taggings", "entity_links", "pw_keys", "pw_totp_log", "config_files", "config_versions")).toSet()

        val ENTITY_TABLES = mapOf(
            "task" to "tasks", "journal_entry" to "journal_entries", "transaction" to "transactions",
            "snippet" to "snippets", "code_project" to "code_projects", "note" to "notes",
        )

        /** Foreign key; `required` = baris tidak bermakna / ditolak server tanpa acuannya. */
        private val REFS = mapOf(
            "tasks" to listOf(Ref("list_id", "task_lists"), Ref("parent_id", "tasks")),
            "categories" to listOf(Ref("parent_id", "categories")),
            "recurring_transactions" to listOf(Ref("wallet_id", "wallets", true), Ref("to_wallet_id", "wallets", true), Ref("category_id", "categories")),
            "transactions" to listOf(
                Ref("wallet_id", "wallets", true), Ref("to_wallet_id", "wallets", true), Ref("category_id", "categories"),
                Ref("task_id", "tasks"), Ref("recurring_id", "recurring_transactions"), Ref("debt_id", "debts"),
            ),
            // Anggaran tanpa kategori = anggaran TOTAL; jangan sampai anggaran kategori berubah arti.
            "budgets" to listOf(Ref("category_id", "categories", true)),
            "snippet_files" to listOf(Ref("snippet_id", "snippets", true)),
            "habit_days" to listOf(Ref("habit_id", "habits", true)),
            "config_files" to listOf(Ref("project_id", "code_projects")),
            "config_versions" to listOf(Ref("file_id", "config_files", true)),
            "taggings" to listOf(Ref("tag_id", "tags", true)),
        )
        /** Kolom id tanpa foreign key yang ikut dipetakan. */
        private val EXTRA_IDS = mapOf(
            "tasks" to setOf("series_id"),
            "taggings" to setOf("entity_id"),
            "entity_links" to setOf("source_id", "target_id"),
        )
    }
}
