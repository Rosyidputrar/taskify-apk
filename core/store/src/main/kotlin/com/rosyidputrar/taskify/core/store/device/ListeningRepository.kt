package com.rosyidputrar.taskify.core.store.device

import com.powersync.PowerSyncDatabase
import com.rosyidputrar.taskify.core.domain.device.ListenPlay
import com.rosyidputrar.taskify.core.domain.device.MediaTrack
import kotlinx.coroutines.flow.Flow

/** Yang ditulis pembaca sesi media (dipisah supaya bisa diganti di tes). */
interface ListeningStore {
    /** Simpan atau perbarui satu putaran (id sama = lagu yang masih berjalan). */
    suspend fun save(p: ListenPlay)
    suspend fun clearAll()
}

/** Riwayat dengar lokal (`listen_log`); tidak pernah disinkronkan. */
class ListeningRepository(private val db: PowerSyncDatabase) : ListeningStore {

    override suspend fun save(p: ListenPlay) {
        db.writeTransaction { tx ->
            tx.execute("DELETE FROM listen_log WHERE id = ?", listOf(p.id))
            tx.execute(
                """INSERT INTO listen_log (id, package, app_label, media_id, title, artist, album, duration_ms, start_ms, end_ms, listened_ms, off_ms)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                listOf(p.id, p.pkg, p.label, p.track.mediaId, p.track.title, p.track.artist, p.track.album, p.track.durationMs, p.start, p.end, p.listenedMs, p.offMs),
            )
        }
    }

    /** Putaran yang menyentuh [window], terbaru dulu. */
    fun watch(window: LongRange): Flow<List<ListenPlay>> = db.watch(
        """SELECT id, package, app_label, media_id, title, artist, album, duration_ms, start_ms, end_ms, listened_ms, off_ms
           FROM listen_log WHERE start_ms <= ? AND end_ms >= ? ORDER BY start_ms DESC""",
        listOf(window.last, window.first),
    ) { c ->
        val pkg = c.getString(1)!!
        ListenPlay(
            id = c.getString(0)!!, pkg = pkg, label = c.getString(2) ?: pkg,
            track = MediaTrack(c.getString(4).orEmpty(), c.getString(5).orEmpty(), c.getString(6).orEmpty(), c.getString(3).orEmpty(), c.getLong(7) ?: 0),
            start = c.getLong(8) ?: 0, end = c.getLong(9) ?: 0, listenedMs = c.getLong(10) ?: 0, offMs = c.getLong(11) ?: 0,
        )
    }

    suspend fun prune(beforeMs: Long) {
        db.execute("DELETE FROM listen_log WHERE end_ms < ?", listOf(beforeMs))
    }

    override suspend fun clearAll() {
        db.execute("DELETE FROM listen_log")
    }
}
