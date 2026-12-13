package com.rosyidputrar.taskify.core.store.tasks

import com.rosyidputrar.taskify.core.common.Ids
import com.rosyidputrar.taskify.core.common.Timestamps
import com.powersync.PowerSyncDatabase
import com.powersync.db.internal.ConnectionContext
import com.rosyidputrar.taskify.core.store.UserIdProvider
import com.rosyidputrar.taskify.core.store.require
import com.rosyidputrar.taskify.core.domain.tags.PALETTE_NAMES
import com.rosyidputrar.taskify.core.domain.tags.normalizeTagName
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.rosyidputrar.taskify.core.store.search.entityRowOrNull
import com.rosyidputrar.taskify.core.store.search.ENTITY_UNION

private val NO_ROW = com.rosyidputrar.taskify.core.domain.search.EntityRow(com.rosyidputrar.taskify.core.domain.files.EntityType.Task, "", "", null)

data class TagRef(val id: String, val name: String, val color: String?, val count: Int = 0)

/**
 * Tag global lintas modul (`tags` + `taggings` polimorfik). Nama unik tanpa membedakan huruf
 * besar-kecil — dijaga di aplikasi, bukan UNIQUE di DB (UNIQUE bisa membuang perubahan offline).
 */
class TagRepository(private val db: PowerSyncDatabase, private val users: UserIdProvider) {

    /**
     * Tulis tag/tagging diserialkan dalam proses ini, dan pembacaan penentu duplikat dilakukan
     * DI DALAM transaksi tulis yang sama. Sebelumnya `ensureTags`/`addTags` membaca di luar
     * transaksi sehingga dua pemanggil bersamaan bisa membuat tag (atau baris `taggings`) ganda.
     */
    private val writeLock = Mutex()

    fun watchAll(): Flow<List<TagRef>> = db.watch(
        // Hitungan hanya entitas yang masih hidup (bukan yang di Sampah), sama dengan isi
        // halaman tag (`watchTagged`). Tanpa join ini hitungan dan daftar saling bertentangan.
        """WITH entities AS ($ENTITY_UNION)
           SELECT t.id, t.name, t.color,
             (SELECT COUNT(*) FROM taggings g
                JOIN entities e ON e.type = g.entity_type AND e.id = g.entity_id
               WHERE g.tag_id = t.id AND e.deleted_at IS NULL)
           FROM tags t WHERE t.deleted_at IS NULL ORDER BY 4 DESC, t.name""",
    ) { c -> TagRef(c.getString(0)!!, c.getString(1) ?: "", c.getString(2), c.int(3)) }

    fun watchEntityTags(entityType: String, entityId: String): Flow<List<TagRef>> = db.watch(
        """SELECT t.id, t.name, t.color FROM taggings g JOIN tags t ON t.id = g.tag_id
           WHERE g.entity_type = ? AND g.entity_id = ? AND t.deleted_at IS NULL ORDER BY t.name""",
        listOf(entityType, entityId),
    ) { c -> TagRef(c.getString(0)!!, c.getString(1) ?: "", c.getString(2)) }

    /** entity_id → tag, untuk chip di daftar. */
    fun watchTagMap(entityType: String): Flow<Map<String, List<TagRef>>> = db.watch(
        """SELECT g.entity_id, t.id, t.name, t.color FROM taggings g JOIN tags t ON t.id = g.tag_id
           WHERE g.entity_type = ? AND t.deleted_at IS NULL ORDER BY t.name""",
        listOf(entityType),
    ) { c -> c.getString(0)!! to TagRef(c.getString(1)!!, c.getString(2) ?: "", c.getString(3)) }
        .map { rows -> rows.groupBy({ it.first }, { it.second }) }

    /** Cari tag berdasarkan nama; buat bila belum ada. */
    suspend fun ensureTags(names: List<String>): List<String> {
        val clean = names.map(::normalizeTagName).filter { it.isNotEmpty() }.distinct()
        if (clean.isEmpty()) return emptyList()
        val userId = users.require()
        return writeLock.withLock {
            val ids = mutableListOf<String>()
            db.writeTransactionAsync { tx -> ids += tx.ensureTagIds(clean, userId) }
            ids
        }
    }

    suspend fun addTags(entityType: String, entityId: String, tagIds: List<String>) {
        if (tagIds.isEmpty()) return
        val userId = users.require()
        writeLock.withLock {
            db.writeTransactionAsync { tx -> tx.addTaggings(entityType, entityId, tagIds, userId) }
        }
    }

    /** Pastikan tag ada lalu pasang ke entitas dalam SATU transaksi (tidak ada celah duplikat). */
    suspend fun addByName(entityType: String, entityId: String, names: List<String>) {
        val clean = names.map(::normalizeTagName).filter { it.isNotEmpty() }.distinct()
        if (clean.isEmpty()) return
        val userId = users.require()
        writeLock.withLock {
            db.writeTransactionAsync { tx ->
                tx.addTaggings(entityType, entityId, tx.ensureTagIds(clean, userId), userId)
            }
        }
    }

    private suspend fun ConnectionContext.ensureTagIds(clean: List<String>, userId: String): List<String> {
        val existing = getAllAsync("SELECT id, lower(name) FROM tags WHERE deleted_at IS NULL") { c ->
            c.getString(1)!! to c.getString(0)!!
        }.toMap()
        val total = getOptionalAsync("SELECT count(*) FROM tags") { it.int(0) } ?: 0
        val now = Timestamps.nowIso()
        return clean.mapIndexed { i, name ->
            existing[name] ?: Ids.newId().also { id ->
                executeAsync(
                    "INSERT INTO tags (id, user_id, created_at, updated_at, name, color) VALUES (?, ?, ?, ?, ?, ?)",
                    listOf(id, userId, now, now, name, PALETTE_NAMES[(total + i) % PALETTE_NAMES.size]),
                )
            }
        }
    }

    private suspend fun ConnectionContext.addTaggings(entityType: String, entityId: String, tagIds: List<String>, userId: String) {
        val have = getAllAsync(
            "SELECT tag_id FROM taggings WHERE entity_type = ? AND entity_id = ?",
            listOf(entityType, entityId),
        ) { it.getString(0)!! }.toSet()
        val now = Timestamps.nowIso()
        tagIds.filterNot { it in have }.distinct().forEach { tagId ->
            executeAsync(
                "INSERT INTO taggings (id, user_id, created_at, updated_at, tag_id, entity_type, entity_id) VALUES (?, ?, ?, ?, ?, ?, ?)",
                listOf(Ids.newId(), userId, now, now, tagId, entityType, entityId),
            )
        }
    }

    fun watchTag(tagId: String): Flow<TagRef?> = db.watch(
        """WITH entities AS ($ENTITY_UNION)
           SELECT t.id, t.name, t.color,
             (SELECT COUNT(*) FROM taggings g
                JOIN entities e ON e.type = g.entity_type AND e.id = g.entity_id
               WHERE g.tag_id = t.id AND e.deleted_at IS NULL)
           FROM tags t WHERE t.id = ? AND t.deleted_at IS NULL""",
        listOf(tagId),
    ) { c -> TagRef(c.getString(0)!!, c.getString(1) ?: "", c.getString(2), c.int(3)) }.map { it.firstOrNull() }

    /** Item bertag (tidak termasuk yang di Sampah), terbaru dulu. */
    fun watchTagged(tagId: String): Flow<List<com.rosyidputrar.taskify.core.domain.search.EntityRow>> = db.watch(
        """WITH entities AS (${com.rosyidputrar.taskify.core.store.search.ENTITY_UNION})
           SELECT e.type, e.id, e.title, e.subtitle, e.deleted_at FROM taggings g
             JOIN entities e ON e.type = g.entity_type AND e.id = g.entity_id
            WHERE g.tag_id = ?1 AND e.deleted_at IS NULL ORDER BY e.updated_at DESC""",
        listOf(tagId),
    ) { c -> c.entityRowOrNull() ?: NO_ROW }.map { rows -> rows.filter { it !== NO_ROW } }

    /** Ganti nama; ditolak (false) bila kosong atau sudah dipakai tag lain. */
    suspend fun rename(tagId: String, name: String): Boolean {
        val clean = normalizeTagName(name)
        if (clean.isEmpty()) return false
        val taken = db.get("SELECT count(*) FROM tags WHERE deleted_at IS NULL AND lower(name) = ? AND id <> ?", listOf(clean, tagId)) { it.int(0) } > 0
        if (taken) return false
        db.execute("UPDATE tags SET name = ?, updated_at = ? WHERE id = ?", listOf(clean, Timestamps.nowIso(), tagId))
        return true
    }

    suspend fun setColor(tagId: String, color: String) {
        db.execute("UPDATE tags SET color = ?, updated_at = ? WHERE id = ?", listOf(color, Timestamps.nowIso(), tagId))
    }

    /** Hapus tag dari semua item (itemnya sendiri tetap). */
    suspend fun deleteTag(tagId: String) {
        val now = Timestamps.nowIso()
        db.writeTransaction { tx ->
            tx.execute("DELETE FROM taggings WHERE tag_id = ?", listOf(tagId))
            tx.execute("UPDATE tags SET deleted_at = ?, updated_at = ? WHERE id = ?", listOf(now, now, tagId))
        }
    }

    suspend fun remove(entityType: String, entityId: String, tagId: String) {
        db.execute("DELETE FROM taggings WHERE entity_type = ? AND entity_id = ? AND tag_id = ?", listOf(entityType, entityId, tagId))
    }
}
