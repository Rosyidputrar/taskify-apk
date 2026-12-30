package com.rosyidputrar.taskify.core.domain.device

import com.rosyidputrar.taskify.core.domain.habits.AppGroup
import com.rosyidputrar.taskify.core.domain.habits.AppGroups

/**
 * Musik yang diputar aplikasi lain (ArchiveTune, Spotify, …), dibaca dari sesi media sistem.
 * Penghitungan & ringkasannya murni di sini → bisa diuji; pembacaan sistemnya di `core:device`.
 */

/** Lagu yang diumumkan sebuah pemutar. */
data class MediaTrack(
    val title: String,
    val artist: String = "",
    val album: String = "",
    /** Id dari pemutar asal; hanya bermakna untuk pemutar yang dikenal, lihat [MusicApps.videoId]. */
    val mediaId: String = "",
    val durationMs: Long = 0,
) {
    /** Lagu yang sama walau album/durasi/sampulnya baru menyusul. */
    val key: String get() = "${title.trim().lowercase()}\u001F${artist.trim().lowercase()}"
}

/** Satu kali memutar satu lagu. */
data class ListenPlay(
    val id: String,
    val pkg: String,
    val label: String,
    val track: MediaTrack,
    val start: Long,
    /** Terakhir kali terdengar (jeda di tengah termasuk dalam rentang ini, tetapi tidak dalam [listenedMs]). */
    val end: Long,
    val listenedMs: Long,
    /** Bagian [listenedMs] saat layar mati. */
    val offMs: Long,
)

object MusicApps {
    private const val ARCHIVE_TUNE = "moe.rukamori.archivetune"
    private const val TASKIFY = "com.rosyidputrar.taskify"
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
    private val NOT_MUSIC = setOf("Video", "Sosial", "Game", "Foto", "Berita", "Peta", "Produktivitas")
    /** Peramban mengumumkan video & audio situs apa pun; sebagian tidak menyatakan kategorinya. */
    private val BROWSERS = setOf(
        "com.android.chrome", "org.mozilla.firefox", "com.sec.android.app.sbrowser", "com.mi.globalbrowser", "com.android.browser",
        "com.microsoft.emmx", "com.opera.browser", "com.opera.mini.native", "com.brave.browser", "com.duckduckgo.mobile.android",
    )

    /**
     * Id video YouTube lagu ini. HANYA untuk pemutar yang id-nya terbukti id YouTube: id pemutar lain
     * bisa kebetulan berbentuk sama dan akan membuka lagu yang salah.
     */
    fun videoId(pkg: String, mediaId: String): String? =
        mediaId.takeIf { (pkg == ARCHIVE_TUNE || pkg.startsWith("$ARCHIVE_TUNE.") || pkg == TASKIFY || pkg.startsWith("$TASKIFY.")) && VIDEO_ID.matches(it) }

    /**
     * Dihitung sebagai musik? Aplikasi video, sosmed, game, dan peramban juga mengumumkan sesi media,
     * padahal waktunya sudah terhitung sebagai waktu layar. [override] = pilihan pengguna.
     */
    fun counts(pkg: String, category: String?, override: Boolean?): Boolean =
        override ?: (category == "Audio" || (category !in NOT_MUSIC && pkg !in BROWSERS && AppGroups.default(pkg, category) == AppGroup.Other))
}

/**
 * Menyusun kejadian sesi media menjadi [ListenPlay]. Satu lagu per aplikasi. Hanya waktu yang benar-benar
 * BERBUNYI yang dihitung; lagu yang terdengar kurang dari [MIN_LISTEN_MS] tidak pernah dikeluarkan.
 * Tidak aman lintas thread: panggil dari satu thread.
 */
class ListenTracker(private val newId: () -> String) {
    private class Open(val id: String, val pkg: String, val label: String, var track: MediaTrack, val start: Long) {
        var end = start
        /** Sampai kapan waktu dengarnya sudah dihitung. */
        var at = start
        var listened = 0L
        var off = 0L
        var playing = true
        var position = 0L
        var positionAt = start
        var saved = 0L
        var savedTrack: MediaTrack? = null
    }

    private val open = LinkedHashMap<String, Open>()
    private var screenOn = true

    val anyPlaying: Boolean get() = open.values.any { it.playing }

    /**
     * Keadaan terbaru pemutar [pkg]; [track] null = sesinya hilang. [positionMs] = posisi putar pada [now].
     * @return putaran yang perlu disimpan (lagu sebelumnya bila berganti, atau lagu ini bila sudah layak).
     */
    fun update(pkg: String, label: String, track: MediaTrack?, playing: Boolean, now: Long, positionMs: Long? = null): List<ListenPlay> {
        val out = mutableListOf<ListenPlay>()
        var o = open[pkg]
        if (o != null) {
            accrue(o, now)
            val changed = track != null && track.key != o.track.key
            val stale = !o.playing && playing && now - o.end > RESUME_GAP_MS
            if (changed || stale || restarted(o, track, positionMs, now)) {
                take(o)?.let(out::add)
                open.remove(pkg)
                o = null
            }
        }
        if (track == null) {
            o?.playing = false
        } else if (o == null) {
            if (playing) open[pkg] = Open(newId(), pkg, label, track, now).also { it.position = positionMs ?: 0 }
        } else {
            o.track = track
            o.playing = playing
            if (positionMs != null) { o.position = positionMs; o.positionAt = now }
        }
        o?.let(::take)?.let(out::add)
        return out
    }

    /** Layar menyala/mati: waktu sebelum perubahan dihitung dengan keadaan layar yang lama. */
    fun screen(on: Boolean, now: Long) {
        open.values.forEach { accrue(it, now) }
        screenOn = on
    }

    /** Panggil berkala selagi memutar, supaya yang sudah terdengar tidak hilang bila proses dimatikan. */
    fun tick(now: Long): List<ListenPlay> = open.values.mapNotNull { accrue(it, now); take(it) }

    fun clear() = open.clear()

    private fun accrue(o: Open, now: Long) {
        // Jam HP dimundurkan → selisih negatif: abaikan, lalu mulai menghitung lagi dari sekarang.
        if (o.playing && now > o.at) {
            o.listened += now - o.at
            if (!screenOn) o.off += now - o.at
            o.end = now
        }
        o.at = now
    }

    /** Mode ulang satu lagu: posisi kembali ke awal SETELAH lagunya sampai ujung (bukan digeser pengguna). */
    private fun restarted(o: Open, track: MediaTrack?, positionMs: Long?, now: Long): Boolean {
        val duration = track?.durationMs ?: 0
        if (positionMs == null || duration <= 0 || positionMs > RESTART_HEAD_MS || o.listened < MIN_LISTEN_MS) return false
        val reached = o.position + if (o.playing) now - o.positionAt else 0
        return reached >= duration - RESTART_TAIL_MS
    }

    private fun take(o: Open): ListenPlay? {
        if (o.listened < MIN_LISTEN_MS || (o.listened == o.saved && o.track == o.savedTrack)) return null
        o.saved = o.listened
        o.savedTrack = o.track
        return ListenPlay(o.id, o.pkg, o.label, o.track, o.start, o.end, o.listened, o.off)
    }

    companion object {
        const val MIN_LISTEN_MS = 30_000L
        /** Dilanjutkan setelah jeda selama ini = memutar lagi, bukan lanjutan putaran yang sama. */
        const val RESUME_GAP_MS = 10 * 60_000L
        private const val RESTART_HEAD_MS = 5_000L
        private const val RESTART_TAIL_MS = 10_000L
    }
}

/** Satu lagu/artis beserta berapa kali dan berapa lama terdengar. */
data class ListenRank(val name: String, val plays: Int, val ms: Long, val sample: ListenPlay)

data class AppListen(val pkg: String, val label: String, val ms: Long)

data class ListenSummary(
    val ms: Long = 0,
    val offMs: Long = 0,
    /** Berapa kali lagu diputar (lagu yang sama dua kali = 2). */
    val plays: Int = 0,
    val songs: List<ListenRank> = emptyList(),
    val artists: List<ListenRank> = emptyList(),
    val apps: List<AppListen> = emptyList(),
)

object ListenMath {
    /** Ringkasan putaran di dalam [window]; yang melewati batasnya dibagi menurut waktunya, dan lagunya dihitung di hari ia dimulai. */
    fun summary(plays: List<ListenPlay>, window: LongRange): ListenSummary {
        val inside = plays.mapNotNull { p -> share(p, window).takeIf { it > 0 }?.let { p to it } }
        if (inside.isEmpty()) return ListenSummary()
        val started = inside.filter { it.first.start in window }
        return ListenSummary(
            ms = inside.sumOf { (p, f) -> (p.listenedMs * f).toLong() },
            offMs = inside.sumOf { (p, f) -> (p.offMs * f).toLong() },
            plays = started.size,
            songs = rank(started.map { it.first }, { it.track.key }, { it.track.title }),
            artists = rank(started.map { it.first }.filter { it.track.artist.isNotBlank() }, { it.track.artist.trim().lowercase() }, { it.track.artist }),
            apps = inside.groupBy { it.first.pkg }.map { (pkg, l) -> AppListen(pkg, l.last().first.label, l.sumOf { (p, f) -> (p.listenedMs * f).toLong() }) }
                .sortedByDescending { it.ms },
        )
    }

    private fun share(p: ListenPlay, window: LongRange): Double {
        val span = p.end - p.start
        if (span <= 0) return if (p.start in window) 1.0 else 0.0
        val overlap = minOf(p.end, window.last + 1) - maxOf(p.start, window.first)
        return (overlap.toDouble() / span).coerceIn(0.0, 1.0)
    }

    private fun rank(plays: List<ListenPlay>, key: (ListenPlay) -> String, name: (ListenPlay) -> String): List<ListenRank> =
        plays.groupBy(key).values.map { l -> ListenRank(name(l.last()), l.size, l.sumOf { it.listenedMs }, l.last()) }
            .sortedWith(compareByDescending<ListenRank> { it.plays }.thenByDescending { it.ms }.thenBy { it.name })
}
