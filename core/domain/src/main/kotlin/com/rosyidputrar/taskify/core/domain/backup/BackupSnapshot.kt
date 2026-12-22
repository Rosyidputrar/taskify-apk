package com.rosyidputrar.taskify.core.domain.backup

import com.rosyidputrar.taskify.core.common.Ids
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** Satu baris dari berkas backup (kolom → nilai, tipe persis seperti tersinkron). */
class BackupRow(val id: String, val values: Map<String, JsonElement>) {
    fun text(column: String): String? = (values[column] as? JsonPrimitive)?.contentOrNull
}

/** Isi JSON ekspor/backup (format 1) — dari APK ini maupun "Ekspor" webapp. */
class BackupSnapshot(val userId: String?, val exportedAt: String?, val tables: Map<String, List<BackupRow>>) {
    fun rows(table: String): List<BackupRow> = tables[table].orEmpty()

    companion object {
        const val FORMAT = 1

        fun parse(bytes: ByteArray): BackupSnapshot {
            val root = try {
                Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)) as? JsonObject
            } catch (_: Exception) {
                null
            }
            if (root == null || root.string("app") != "taskify") {
                throw BackupFileException(BackupFileException.Kind.NotBackup, "Ini bukan berkas backup atau ekspor Taskify.")
            }
            val format = (root["format"] as? JsonPrimitive)?.intOrNull ?: 0
            if (format != FORMAT) {
                throw BackupFileException(BackupFileException.Kind.Unsupported, "Format backup ini tidak didukung. Perbarui Taskify lalu coba lagi.")
            }
            val tables = (root["tables"] as? JsonObject)
                ?: throw BackupFileException(BackupFileException.Kind.Corrupt, "Isi berkas backup rusak.")
            val rows = tables.mapValues { (_, list) ->
                (list as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { o ->
                    o.string("id")?.takeIf(Ids::isUuid)?.let { BackupRow(it, o - "id") }
                }.distinctBy { it.id }
            }
            val owner = root.string("user_id") ?: rows.values.firstNotNullOfOrNull { it.firstOrNull()?.text("user_id") }
            return BackupSnapshot(owner, root.string("exported_at"), rows)
        }

        private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}
