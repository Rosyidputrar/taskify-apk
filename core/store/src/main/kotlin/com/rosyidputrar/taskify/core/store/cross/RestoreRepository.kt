package com.rosyidputrar.taskify.core.store.cross

import com.powersync.PowerSyncDatabase
import com.rosyidputrar.taskify.core.domain.backup.PlannedRow
import com.rosyidputrar.taskify.core.domain.backup.RestorePlan
import com.rosyidputrar.taskify.core.domain.backup.RestoreTarget
import com.rosyidputrar.taskify.core.store.NotSignedInException
import com.rosyidputrar.taskify.core.store.TaskifySchema
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Menulis hasil pemulihan ke SQLite lokal lewat view PowerSync, sehingga baris yang dipulihkan masuk
 * antrean unggah seperti data yang baru dibuat. Hanya INSERT; tidak ada baris yang ditimpa.
 */
class RestoreRepository(private val db: PowerSyncDatabase) {

    suspend fun target(userId: String): RestoreTarget = db.readTransactionAsync { tx ->
        val ids = ExportRepository.TABLES.associateWith { table ->
            tx.getAllAsync("SELECT id FROM $table", emptyList()) { it.getString(0)!! }.toHashSet()
        }
        val key = tx.getAllAsync("SELECT wrapped_key, labels_required_at FROM pw_keys ORDER BY created_at LIMIT 1", emptyList()) {
            it.getString(0) to (it.getString(1) != null)
        }.firstOrNull()
        val tags = tx.getAllAsync("SELECT name, id FROM tags WHERE deleted_at IS NULL", emptyList()) { nameKey(it.getString(0)) to it.getString(1)!! }.toMap()
        val categories = tx.getAllAsync("SELECT name, kind, id FROM categories WHERE deleted_at IS NULL", emptyList()) {
            (nameKey(it.getString(0)) to it.getString(1).orEmpty()) to it.getString(2)!!
        }.toMap()
        RestoreTarget(userId, ids, key?.first, key?.second == true, tags, categories)
    }

    private fun nameKey(name: String?) = name.orEmpty().trim().lowercase()

    /** Tiap grup satu transaksi. Terputus di tengah = sebagian masuk; ulangi pemulihan untuk sisanya. */
    suspend fun apply(plan: RestorePlan, stillSignedIn: () -> Boolean = { true }, onProgress: (Float) -> Unit = {}) {
        val total = plan.total.coerceAtLeast(1)
        var done = 0
        for (group in plan.groups) {
            db.writeTransactionAsync { tx ->
                // Diperiksa di dalam transaksi: data tidak boleh masuk lagi setelah database dikosongkan.
                if (!stillSignedIn()) throw NotSignedInException()
                for (row in group) {
                    val (sql, args) = insert(row)
                    tx.executeAsync(sql, args)
                }
            }
            done += group.size
            onProgress(done.toFloat() / total)
        }
    }

    /** Kolom yang tidak dikenal versi ini diabaikan. `NOT EXISTS`: baris bisa saja baru tiba lewat sinkron. */
    private fun insert(row: PlannedRow): Pair<String, List<Any?>> {
        val known = COLUMNS.getValue(row.table)
        val values = row.values.filter { (c, v) -> c in known && v !is JsonNull }
        val columns = listOf("id") + values.keys
        val sql = "INSERT INTO ${row.table} (${columns.joinToString()}) SELECT ${columns.joinToString { "?" }} WHERE NOT EXISTS (SELECT 1 FROM ${row.table} WHERE id = ?)"
        return sql to (listOf<Any?>(row.id) + values.values.map(::sqlValue) + row.id)
    }

    private fun sqlValue(value: JsonElement): Any? {
        val p = value as? JsonPrimitive ?: return value.toString()
        if (p.isString) return p.content
        return p.longOrNull ?: p.doubleOrNull ?: p.booleanOrNull?.let { if (it) 1L else 0L }
    }

    private companion object {
        val COLUMNS: Map<String, Set<String>> = TaskifySchema.all.associate { t -> t.name to t.columns.map { it.name }.toSet() }
    }
}
