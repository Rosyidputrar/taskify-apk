package com.rosyidputrar.taskify.core.domain.habits

import com.rosyidputrar.taskify.core.domain.device.UsageMath
import com.rosyidputrar.taskify.core.domain.device.UsageSession

/** Kelompok aplikasi untuk kebiasaan. Pilihan pengguna per aplikasi hanya disimpan di HP. */
enum class AppGroup(val label: String) { Social("Sosmed"), Video("Video"), Game("Game"), Learn("Belajar"), Other("Lainnya") }

object AppGroups {
    private val SOCIAL = setOf(
        "com.instagram.android", "com.instagram.barcelona", "com.instagram.lite", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
        "com.zhiliaoapp.musically.go", "com.ss.android.ugc.tiktok.lite", "com.facebook.katana", "com.facebook.lite", "com.twitter.android",
        "com.twitter.android.lite", "com.reddit.frontpage", "com.snapchat.android", "com.pinterest", "com.linkedin.android", "com.tumblr",
        "xyz.blueskyweb.app", "org.joinmastodon.android", "com.kwai.video", "com.kwai.bulldog", "sg.bigo.live", "video.like", "com.lemon8.android", "com.bd.nproject",
    )
    /** Pesan pribadi: sistem menandainya "Sosial", tetapi membalas chat bukan membuka sosmed. */
    private val CHAT = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thunderdog.challegram", "com.facebook.orca", "com.facebook.mlite",
        "jp.naver.line.android", "com.discord", "org.thoughtcrime.securesms", "com.google.android.apps.messaging", "com.google.android.gm",
        "com.google.android.dialer", "com.google.android.contacts", "com.Slack", "com.microsoft.teams", "us.zoom.videomeetings", "com.google.android.apps.tachyon",
    )
    private val VIDEO = setOf(
        "com.google.android.youtube", "com.netflix.mediaclient", "com.disney.disneyplus", "in.startv.hotstar.dplus", "com.vidio.android",
        "com.iqiyi.i18n", "com.tencent.qqlivei18n", "com.vuclip.viu", "com.bstar.intl", "tv.twitch.android.app", "com.amazon.avod.thirdpartyclient",
        "com.google.android.apps.youtube.kids", "app.revanced.android.youtube", "org.schabi.newpipe",
    )
    private val LEARN = setOf(
        "com.duolingo", "com.ruangguru.livestudents", "com.zenius", "com.quipper.school.assignment", "org.khanacademy.android", "org.coursera.android",
        "com.udemy.android", "org.edx.mobile", "com.google.android.apps.classroom", "com.quizlet.quizletandroid", "com.ichi2.anki", "com.brainly",
        "com.microblink.photomath", "com.sololearn", "com.getmimo", "org.brilliant.android", "com.memrise.android.memrisecompanion", "com.amazon.kindle",
        "com.google.android.apps.books", "com.moodle.moodlemobile", "com.busuu.android.enc", "com.instructure.candroid", "id.co.perpusnas.ipusnas",
    )

    /** @param systemCategory hasil `ApplicationInfo.category`: "Game", "Sosial", "Video", … */
    fun default(pkg: String, systemCategory: String?): AppGroup = when {
        pkg in SOCIAL -> AppGroup.Social
        pkg in CHAT -> AppGroup.Other
        pkg in VIDEO -> AppGroup.Video
        pkg in LEARN -> AppGroup.Learn
        systemCategory == "Game" -> AppGroup.Game
        systemCategory == "Sosial" -> AppGroup.Social
        systemCategory == "Video" -> AppGroup.Video
        else -> AppGroup.Other
    }
}

/**
 * Bahan satu hari. [sessions] & [focus] sudah dipotong pada batas [window]; [around] = sesi kemarin s.d.
 * besok, supaya rentetan yang melewati pergantian hari tidak terbelah.
 */
class UsageDay(
    val window: LongRange, val sessions: List<UsageSession>, val focus: List<LongRange> = emptyList(), val around: List<UsageSession> = sessions,
    val unlocks: Int? = null,
    /** Kemarin / besok juga terukur (hari ini dianggap terukur): syarat angka yang melewati tengah malam. */
    val previousKnown: Boolean = false, val nextKnown: Boolean = false,
    /** Pukul 00.00 tanggal kalender hari ini (bukan jam ganti hari). */
    val midnight: Long = window.first,
    val now: Long = Long.MAX_VALUE,
)

/** Angka pemakaian satu hari di HP ini, per sumber kebiasaan. */
object HabitUsage {
    /** Menggulir sosmed tanpa jeda berarti selama ini = satu kali doomscrolling. */
    const val DOOMSCROLL_MS = 20 * 60_000L
    /** Jeda sependek ini (balas chat, layar mati sebentar) masih rentetan yang sama. */
    const val DOOMSCROLL_GAP_MS = 60_000L

    fun value(metric: HabitMetric, day: UsageDay, group: (String) -> AppGroup): Int? = when (metric) {
        HabitMetric.Social -> minutes(day.sessions.filter { group(it.pkg) == AppGroup.Social })
        HabitMetric.Video -> minutes(day.sessions.filter { group(it.pkg) == AppGroup.Video })
        HabitMetric.Games -> minutes(day.sessions.filter { group(it.pkg) == AppGroup.Game })
        HabitMetric.Screen -> minutes(day.sessions)
        // Memakai aplikasi belajar SAAT Mode Fokus tidak dihitung dua kali.
        HabitMetric.Learn -> (union(day.focus + day.sessions.filter { group(it.pkg) == AppGroup.Learn }.map { it.start..it.end }).sumOf { it.last - it.first } / 60_000).toInt()
        HabitMetric.Doomscroll -> doomscrolls(day.around, group).count { it.first in day.window }
        HabitMetric.Unlocks -> day.unlocks
        // Malam yang belum mulai bukan "0 menit".
        HabitMetric.Night -> if (day.nextKnown && day.now >= day.midnight + NIGHT_START_HOUR * UsageMath.HOUR) night(day) else null
        HabitMetric.Sleep -> if (day.previousKnown) sleep(day) else null
        else -> null
    }

    const val NIGHT_START_HOUR = 23
    const val NIGHT_END_HOUR = 4
    /** Melirik jam atau mematikan alarm tidak dianggap bangun. */
    const val GLANCE_MS = 2 * 60_000L
    private const val MIN_SLEEP_MS = 2 * UsageMath.HOUR

    private fun night(day: UsageDay): Int {
        val window = day.midnight + NIGHT_START_HOUR * UsageMath.HOUR until day.midnight + (24 + NIGHT_END_HOUR) * UsageMath.HOUR
        return (clip(day.around.map { it.start..it.end }, window).sumOf { it.last - it.first } / 60_000).toInt()
    }

    /**
     * Jeda terpanjang tanpa HP antara pukul 20.00 kemarin dan 12.00 hari ini, sebagai perkiraan tidur.
     * Harus diapit pemakaian: sebelum HP dipegang lagi, tidurnya belum bisa dihitung. Dipakai juga oleh
     * Kesehatan Digital ("Istirahat dari HP") supaya kedua layar selalu menyebut angka yang sama.
     * @param midnight pukul 00.00 tanggal kalender hari ini; [around] = sesi kemarin & hari ini.
     */
    fun rest(midnight: Long, around: List<UsageSession>): LongRange? {
        val window = midnight - 4 * UsageMath.HOUR until midnight + 12 * UsageMath.HOUR
        val awake = union(around.map { it.start..it.end }, DOOMSCROLL_GAP_MS).filter { it.last - it.first > GLANCE_MS }
        return awake.zipWithNext { a, b -> maxOf(a.last, window.first)..minOf(b.first, window.last + 1) }
            .maxByOrNull { it.last - it.first }?.takeIf { it.last - it.first >= MIN_SLEEP_MS }
    }

    private fun sleep(day: UsageDay): Int? = rest(day.midnight, day.around)?.let { ((it.last - it.first) / 60_000).toInt() }

    private fun minutes(sessions: List<UsageSession>) = (sessions.sumOf { it.duration } / 60_000).toInt()

    /** Hanya sosmed: aplikasi video tidak bisa dibedakan antara film/pelajaran dan video pendek. */
    fun doomscrolls(sessions: List<UsageSession>, group: (String) -> AppGroup): List<LongRange> {
        val feed = sessions.filter { group(it.pkg) == AppGroup.Social }
        return union(feed.map { it.start..it.end }, DOOMSCROLL_GAP_MS).filter { it.last - it.first >= DOOMSCROLL_MS }
    }

    /** Potong rentang pada batas [window]. */
    fun clip(ranges: List<LongRange>, window: LongRange): List<LongRange> =
        ranges.map { maxOf(it.first, window.first)..minOf(it.last, window.last + 1) }.filter { it.last > it.first }

    /** Gabungkan rentang yang tumpang tindih atau berjarak ≤ [gap]. */
    private fun union(ranges: List<LongRange>, gap: Long = 0): List<LongRange> {
        val out = mutableListOf<LongRange>()
        for (r in ranges.filter { it.last > it.first }.sortedBy { it.first }) {
            val last = out.lastOrNull()
            if (last != null && r.first - last.last <= gap) out[out.lastIndex] = last.first..maxOf(last.last, r.last) else out += r
        }
        return out
    }
}
