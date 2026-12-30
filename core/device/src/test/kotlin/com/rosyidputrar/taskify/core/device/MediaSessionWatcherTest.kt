package com.rosyidputrar.taskify.core.device

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Binder
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.domain.device.ListenPlay
import com.rosyidputrar.taskify.core.store.UserIdProvider
import com.rosyidputrar.taskify.core.store.device.ListeningStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@RunWith(AndroidJUnit4::class)
class MediaSessionWatcherTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val saved = ConcurrentHashMap<String, ListenPlay>()
    private val repo = object : ListeningStore {
        override suspend fun save(p: ListenPlay) { saved[p.id] = p }
        override suspend fun clearAll() = saved.clear()
    }
    private val prefs = DeviceModulePrefs(context).also { it.clear() }
    private val archive = "moe.rukamori.archivetune"
    private var user: String? = "u1"
    private var now = 1_000_000_000L
    private val watcher = MediaSessionWatcher(
        context, prefs, AppInfo(context), repo, UserIdProvider { user },
        looper = Looper.getMainLooper(), scope = scope, clock = { now }, elapsed = { now },
    )
    private val sessions = shadowOf(context.getSystemService(MediaSessionManager::class.java))

    @After fun tearDown() = runBlocking<Unit> {
        watcher.stop(); idle()
        scope.cancel()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Pemutar tiruan; [commands] = perintah yang benar-benar dikirim ke sesinya. */
    private inner class Player(pkg: String) {
        val commands = mutableListOf<String>()
        val controller: MediaController
        private val shadow get() = shadowOf(controller)

        init {
            val binder = Binder()
            val type = Class.forName("android.media.session.ISessionController")
            val proxy = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
                if (method.name == "asBinder") return@newProxyInstance binder
                commands += method.name
                ReflectionHelpers.defaultValueForType(method.returnType.name)
            }
            val token = ReflectionHelpers.callConstructor(
                MediaSession.Token::class.java, ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, 1), ReflectionHelpers.ClassParameter(type as Class<Any>, proxy),
            )
            controller = MediaController(context, token)
            shadow.setPackageName(pkg)
        }

        fun song(title: String, artist: String = "Tulus", id: String = "dQw4w9WgXcQ") {
            val m = MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, id).putLong(MediaMetadata.METADATA_KEY_DURATION, 240_000).build()
            shadow.setMetadata(m); shadow.executeOnMetadataChanged(m); idle()
        }

        fun state(state: Int, position: Long = 0) {
            val s = PlaybackState.Builder().setState(state, position, 1f, now)
                .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT).build()
            shadow.setPlaybackState(s); shadow.executeOnPlaybackStateChanged(s); idle()
        }
    }

    private fun plays() = runBlocking {
        idle()
        delay(150) // tulisan antre di thread lain
        saved.values.sortedByDescending { it.start }
    }

    @Test fun showsAndRecordsAnotherAppsMusicAcrossSongChanges() {
        watcher.start(); idle()
        val p = Player(archive)
        p.song("Gajah"); p.state(PlaybackState.STATE_PLAYING)
        sessions.addController(p.controller); idle()
        val shown = assertNotNull(watcher.nowPlaying.value)
        assertEquals("Gajah" to true, shown.track.title to shown.playing)
        assertEquals("dQw4w9WgXcQ", shown.track.mediaId)
        assertEquals(false to true, shown.canPrevious to shown.canNext)
        // Lagu berganti tanpa perubahan daftar sesi: hanya callback sesinya yang memberi tahu.
        now += 120_000
        p.song("Monokrom")
        assertEquals("Monokrom", watcher.nowPlaying.value?.track?.title)
        now += 60_000
        p.state(PlaybackState.STATE_PAUSED)
        assertEquals(listOf("Monokrom" to 60_000L, "Gajah" to 120_000L), plays().map { it.track.title to it.listenedMs })
    }

    @Test fun activeButSilentSessionIsNotListening() {
        val p = Player(archive)
        p.song("Gajah"); p.state(PlaybackState.STATE_STOPPED)
        sessions.addController(p.controller)
        watcher.start(); idle()
        now += 600_000
        p.state(PlaybackState.STATE_STOPPED)
        assertNull(watcher.nowPlaying.value)
        assertEquals(emptyList(), plays())
    }

    @Test fun ownMusicIsRecordedButNotShownAndVideoIsNeither() {
        watcher.start(); idle()
        val own = Player(context.packageName).apply { song("Punya sendiri"); state(PlaybackState.STATE_PLAYING) }
        val video = Player("com.google.android.youtube").apply { song("Video"); state(PlaybackState.STATE_PLAYING) }
        sessions.addController(own.controller); sessions.addController(video.controller); idle()
        assertNull(watcher.nowPlaying.value)
        now += 60_000
        own.state(PlaybackState.STATE_PAUSED); video.state(PlaybackState.STATE_PAUSED)
        assertEquals(listOf("Punya sendiri"), plays().map { it.track.title })
        assertEquals(true, "com.google.android.youtube" in prefs.mediaApps.value, "bisa dipilih di pengaturan")
    }

    @Test fun turningItOffStopsReadingImmediately() {
        watcher.start(); idle()
        val p = Player(archive).apply { song("Gajah"); state(PlaybackState.STATE_PLAYING) }
        sessions.addController(p.controller); idle()
        assertNotNull(watcher.nowPlaying.value)
        prefs.updateUsage { it.copy(listening = false) }
        runBlocking { withTimeout(5_000) { while (watcher.nowPlaying.value != null) { idle(); delay(20) } } }
        now += 600_000
        p.state(PlaybackState.STATE_PAUSED)
        assertEquals(emptyList(), plays())
        prefs.updateUsage { it.copy(listening = true) }
        runBlocking { withTimeout(5_000) { while (watcher.nowPlaying.value == null) { idle(); delay(20) } } }
    }

    @Test fun pausedCardGoesAwayAndDisconnectClearsIt() {
        watcher.start(); idle()
        val p = Player(archive).apply { song("Gajah"); state(PlaybackState.STATE_PLAYING) }
        sessions.addController(p.controller); idle()
        p.state(PlaybackState.STATE_PAUSED)
        assertEquals(false, watcher.nowPlaying.value?.playing)
        now += MediaSessionWatcher.PAUSED_VISIBLE_MS + 1
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(MediaSessionWatcher.PAUSED_VISIBLE_MS + 1))
        assertNull(watcher.nowPlaying.value)
        p.state(PlaybackState.STATE_PLAYING)
        assertNotNull(watcher.nowPlaying.value)
        watcher.stop(); idle()
        assertNull(watcher.nowPlaying.value)
    }

    @Test fun controlsReachTheOtherApp() {
        watcher.start(); idle()
        val p = Player(archive).apply { song("Gajah"); state(PlaybackState.STATE_PLAYING) }
        sessions.addController(p.controller); idle()
        p.commands.clear()
        watcher.next(); watcher.togglePlay(); idle()
        assertEquals(listOf("next", "pause"), p.commands.filter { it in setOf("next", "pause", "play") })
        p.state(PlaybackState.STATE_PAUSED)
        p.commands.clear()
        watcher.pause(); watcher.togglePlay(); idle()
        assertEquals(listOf("play"), p.commands.filter { it in setOf("next", "pause", "play") })
    }

    @Test fun historyFollowsTheAccountAndClearingRestartsTheCount() {
        watcher.start(); idle()
        val p = Player(archive).apply { song("Gajah"); state(PlaybackState.STATE_PLAYING) }
        sessions.addController(p.controller); idle()
        now += 120_000
        user = "u2"
        p.state(PlaybackState.STATE_PLAYING, 120_000)
        assertEquals(emptyList(), plays(), "waktu dengar akun lama tidak ikut")
        now += 60_000
        p.state(PlaybackState.STATE_PLAYING, 180_000)
        assertEquals(listOf(60_000L), plays().map { it.listenedMs })
        runBlocking {
            val done = async(Dispatchers.IO) { watcher.clearHistory() }
            withTimeout(5_000) { while (!done.isCompleted) { idle(); delay(10) } }
        }
        assertEquals(emptyList(), plays())
        now += 40_000
        p.state(PlaybackState.STATE_PAUSED)
        assertEquals(listOf(40_000L), plays().map { it.listenedMs })
        user = null
        p.state(PlaybackState.STATE_PLAYING); now += 60_000; p.state(PlaybackState.STATE_PAUSED)
        assertEquals(1, plays().size)
    }
}
