package com.rosyidputrar.taskify

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rosyidputrar.taskify.core.designsystem.theme.TaskifyTheme
import com.rosyidputrar.taskify.core.device.NowPlaying
import com.rosyidputrar.taskify.core.device.NowPlayingControls
import com.rosyidputrar.taskify.core.domain.device.MediaTrack
import com.rosyidputrar.taskify.navigation.MusicRoute
import com.rosyidputrar.taskify.navigation.songRoute
import com.rosyidputrar.taskify.ui.home.HomeContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class NowPlayingCardTest {
    @get:Rule val compose = createComposeRule()
    private val archive = "moe.rukamori.archivetune"
    private val now = NowPlaying(archive, "ArchiveTune", MediaTrack("Gajah", "Tulus", mediaId = "dQw4w9WgXcQ"), playing = true, canNext = true)

    @Test fun cardControlsTheOtherPlayerAndDisappearsWithIt() {
        val calls = mutableListOf<String>()
        val controls = object : NowPlayingControls {
            override fun togglePlay() { calls += "toggle" }
            override fun next() { calls += "next" }
        }
        var shown by mutableStateOf<NowPlaying?>(now)
        compose.setContent {
            TaskifyTheme { HomeContent(SampleData.homeState(), "Rosyid", PaddingValues(), {}, {}, {}, {}, nowPlaying = shown, mediaControls = controls, onOpenSong = { calls += "open ${it.track.title}" }) }
        }
        compose.onNodeWithText("DIPUTAR DI ARCHIVETUNE").assertExists()
        compose.onNodeWithContentDescription("Lagu sebelumnya").assertDoesNotExist() // pemutarnya tidak mendukung
        compose.onNodeWithContentDescription("Jeda").performClick()
        compose.onNodeWithContentDescription("Lagu berikutnya").performClick()
        compose.onNodeWithText("Buka di Taskify").performClick()
        assertEquals(listOf("toggle", "next", "open Gajah"), calls)
        shown = null
        compose.waitForIdle()
        compose.onNodeWithText("Gajah").assertDoesNotExist()
    }

    @Test fun opensTheExactSongOnlyWhenTheIdIsTrusted() {
        assertEquals(MusicRoute(link = "https://music.youtube.com/watch?v=dQw4w9WgXcQ"), songRoute(archive, now.track))
        assertEquals(MusicRoute(query = "Gajah Tulus"), songRoute("com.spotify.music", now.track))
        assertEquals(MusicRoute(query = "Gajah"), songRoute(archive, MediaTrack("Gajah", mediaId = "content://media/1")))
    }
}
