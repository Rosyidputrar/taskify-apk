package com.rosyidputrar.taskify.core.domain.device

import com.rosyidputrar.taskify.core.domain.habits.HabitUsage
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListeningTest {
    private val s = 1_000L
    private val m = 60_000L
    private val app = "moe.rukamori.archivetune"
    private var next = 0
    private val tracker = ListenTracker { "p${next++}" }
    private val saved = LinkedHashMap<String, ListenPlay>()
    private fun song(title: String, artist: String = "Tulus", ms: Long = 4 * m) = MediaTrack(title, artist, durationMs = ms)
    private fun go(track: MediaTrack?, playing: Boolean, at: Long, pos: Long? = null, pkg: String = app) =
        tracker.update(pkg, "ArchiveTune", track, playing, at, pos).forEach { saved[it.id] = it }

    @Test fun changingSongsClosesTheOldOneAndIgnoresSkips() {
        go(song("Gajah"), true, 0)
        go(song("Lewat"), true, 4 * m)
        go(song("Monokrom"), true, 4 * m + 10 * s) // "Lewat" cuma 10 detik
        go(song("Monokrom"), false, 6 * m)
        assertEquals(listOf("Gajah" to 4 * m, "Monokrom" to 2 * m - 10 * s), saved.values.map { it.track.title to it.listenedMs })
    }

    @Test fun onlyAudibleTimeCountsAndShortPauseIsTheSamePlay() {
        go(song("Gajah"), true, 0)
        go(song("Gajah"), false, 1 * m)
        go(song("Gajah"), true, 5 * m)
        go(song("Gajah"), false, 6 * m)
        val p = saved.values.single()
        assertEquals(2 * m, p.listenedMs)
        assertEquals(0L to 6 * m, p.start to p.end)
        // Dilanjutkan lama kemudian = memutar lagi.
        go(song("Gajah"), true, 60 * m)
        go(song("Gajah"), false, 62 * m)
        assertEquals(2, saved.size)
    }

    @Test fun metadataArrivingLateIsNotANewSong() {
        go(song("Gajah").copy(durationMs = 0), true, 0)
        go(song("Gajah").copy(album = "Gajah", mediaId = "abcdefghijk"), true, 1 * s)
        go(null, false, 2 * m) // sesi hilang
        val p = saved.values.single()
        assertEquals("abcdefghijk", p.track.mediaId)
        assertEquals(2 * m, p.listenedMs)
        // Sesi muncul lagi dengan lagu yang sama: masih putaran yang sama.
        go(song("Gajah"), true, 3 * m)
        go(song("Gajah"), false, 4 * m)
        assertEquals(3 * m, saved.values.single().listenedMs)
    }

    @Test fun repeatOneCountsEachPlayButSeekingBackDoesNot() {
        go(song("Gajah"), true, 0, 0)
        go(song("Gajah"), true, 2 * m, 0) // digeser ke awal di tengah lagu
        assertEquals(1, saved.size)
        go(song("Gajah"), true, 6 * m, 0) // sampai ujung lalu mengulang
        go(song("Gajah"), false, 7 * m, 1 * m)
        assertEquals(listOf(6 * m, 1 * m), saved.values.map { it.listenedMs })
    }

    @Test fun screenOffTimeIsSplitExactly() {
        go(song("Gajah"), true, 0)
        tracker.screen(false, 1 * m)
        tracker.screen(true, 3 * m)
        go(song("Gajah"), false, 4 * m)
        assertEquals(4 * m to 2 * m, saved.values.single().let { it.listenedMs to it.offMs })
    }

    @Test fun tickSavesWhilePlayingAndClockMovingBackIsHarmless() {
        go(song("Gajah"), true, 10 * m)
        assertTrue(tracker.tick(10 * m + 20 * s).isEmpty(), "belum 30 detik")
        assertEquals(1 * m, tracker.tick(11 * m).single().listenedMs)
        assertTrue(tracker.tick(5 * m).isEmpty())
        assertEquals(2 * m, tracker.tick(6 * m).single().listenedMs)
        go(song("Gajah"), false, 6 * m)
        assertFalse(tracker.anyPlaying)
        assertTrue(tracker.tick(9 * m).isEmpty(), "tidak ada yang berubah")
    }

    private fun play(id: String, title: String, start: Long, end: Long, pkg: String = app, artist: String = "Tulus", listened: Long = end - start) =
        ListenPlay(id, pkg, pkg.substringAfterLast('.'), song(title, artist), start, end, listened, listened / 2)

    @Test fun summaryRanksAndSplitsAcrossMidnight() {
        val day = UsageMath.window("2026-11-16")
        val t = day.first
        val r = ListenMath.summary(
            listOf(
                play("a", "Mix", t - 30 * m, t + 30 * m, artist = ""),
                play("b", "Gajah", t + 60 * m, t + 64 * m),
                play("c", "gajah ", t + 70 * m, t + 74 * m),
                play("d", "Monokrom", t + 80 * m, t + 90 * m, pkg = "com.spotify.music"),
                play("e", "Besok", day.last + 5, day.last + 5 * m),
            ),
            day,
        )
        assertEquals(48 * m, r.ms)
        assertEquals(24 * m, r.offMs)
        assertEquals(3, r.plays) // Mix dimulai kemarin
        assertEquals(listOf("gajah " to 2, "Monokrom" to 1), r.songs.map { it.name to it.plays })
        assertEquals(listOf("Tulus" to 3), r.artists.map { it.name to it.plays })
        assertEquals(listOf(app to 38 * m, "com.spotify.music" to 10 * m), r.apps.map { it.pkg to it.ms })
        assertEquals(ListenSummary(), ListenMath.summary(emptyList(), day))
    }

    @Test fun videoIdOnlyForPlayersKnownToUseYoutubeIds() {
        assertEquals("dQw4w9WgXcQ", MusicApps.videoId(app, "dQw4w9WgXcQ"))
        assertNull(MusicApps.videoId(app, "content://media/external/audio/12"))
        assertNull(MusicApps.videoId("com.spotify.music", "dQw4w9WgXcQ"))
        assertNull(MusicApps.videoId("moe.rukamori.archivetunex", "dQw4w9WgXcQ"))
    }

    @Test fun videoSocialAndBrowsersAreNotMusicUnlessChosen() {
        assertTrue(MusicApps.counts(app, "Audio", null))
        assertTrue(MusicApps.counts("com.pemutar.lokal", null, null))
        for (pkg in listOf("com.google.android.youtube", "com.zhiliaoapp.musically", "com.android.chrome")) assertFalse(MusicApps.counts(pkg, null, null), pkg)
        assertFalse(MusicApps.counts("com.film", "Video", null))
        assertTrue(MusicApps.counts("com.google.android.youtube", "Video", true))
        assertFalse(MusicApps.counts(app, "Audio", false))
    }

    @Test fun restIsTheLongestNightGapBetweenRealUse() {
        val mid = UsageMath.window("2026-11-16").first
        val h = UsageMath.HOUR
        fun use(from: Long, to: Long) = UsageSession("a", mid + from, mid + to)
        val evening = use(-2 * h, -12 * m)
        val morning = use(6 * h + 10 * m, 7 * h)
        // Melirik jam 03.00 tidak memutus; dipakai lewat tengah malam tetap benar.
        assertEquals(mid - 12 * m..mid + 6 * h + 10 * m, HabitUsage.rest(mid, listOf(evening, use(3 * h, 3 * h + m), morning)))
        assertEquals(mid + 30 * m..mid + 6 * h + 10 * m, HabitUsage.rest(mid, listOf(evening, use(10 * m, 30 * m), morning)))
        assertNull(HabitUsage.rest(mid, listOf(evening)), "belum dipegang lagi")
    }
}
