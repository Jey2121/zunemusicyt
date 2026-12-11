package com.example

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import com.example.domain.model.AudioFormat
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import com.example.ui.home.FloatingZuneMiniPlayer
import com.example.ui.home.PlaybackUiState
import com.example.ui.theme.ZuneTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FloatingMiniPlayerTouchTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val sampleTrack = Track(
        id = "track_touch_1",
        title = "Pulso Solar",
        artist = "Clubz",
        album = "Destellos",
        durationMs = 222_000L,
        source = TrackSource.YOUTUBE_MUSIC,
        mediaUri = "",
        audioFormat = AudioFormat.OPUS
    )

    private val samplePlayback = PlaybackUiState(
        currentTrack = sampleTrack,
        isPlaying = true,
        positionMs = 45_000L,
        durationMs = 222_000L
    )

    @Test
    fun horizontalSwipesAreCompletelyIgnored() {
        var openCount = 0
        var toggleCount = 0
        var nextCount = 0
        var prevCount = 0

        composeTestRule.setContent {
            ZuneTheme {
                FloatingZuneMiniPlayer(
                    track = sampleTrack,
                    playback = samplePlayback,
                    swipeUpEnabled = true,
                    horizontalSwipeEnabled = true,
                    onOpenNowPlaying = { openCount++ },
                    onTogglePlayPause = { toggleCount++ },
                    onSkipNext = { nextCount++ },
                    onSkipPrevious = { prevCount++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_floating_mini_player").performTouchInput {
            swipeLeft()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_floating_mini_player").performTouchInput {
            swipeRight()
        }
        composeTestRule.waitForIdle()

        assertEquals(0, openCount)
        assertEquals(0, toggleCount)
        assertEquals(0, nextCount)
        assertEquals(0, prevCount)
    }

    @Test
    fun verticalSwipeUpExpandsNowPlayingAndSwipeDownDoesNot() {
        var openCount = 0

        composeTestRule.setContent {
            ZuneTheme {
                FloatingZuneMiniPlayer(
                    track = sampleTrack,
                    playback = samplePlayback,
                    swipeUpEnabled = true,
                    onOpenNowPlaying = { openCount++ },
                    onTogglePlayPause = {},
                    onSkipNext = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_floating_mini_player").performTouchInput {
            swipeDown()
        }
        composeTestRule.waitForIdle()
        assertEquals(0, openCount)

        composeTestRule.onNodeWithTag("home_floating_mini_player").performTouchInput {
            swipeUp(
                startY = bottom,
                endY = top - 220f,
                durationMillis = 120L
            )
        }
        composeTestRule.waitForIdle()
        assertEquals(1, openCount)
    }

    @Test
    fun tapHierarchySeparatesTrackAreaFromTransportControls() {
        var openCount = 0
        var toggleCount = 0
        var nextCount = 0

        composeTestRule.setContent {
            ZuneTheme {
                FloatingZuneMiniPlayer(
                    track = sampleTrack,
                    playback = samplePlayback,
                    swipeUpEnabled = true,
                    onOpenNowPlaying = { openCount++ },
                    onTogglePlayPause = { toggleCount++ },
                    onSkipNext = { nextCount++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("mini_player_play_pause").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, toggleCount)
        assertEquals(0, openCount)
        assertEquals(0, nextCount)

        composeTestRule.onNodeWithTag("mini_player_next").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, nextCount)
        assertEquals(0, openCount)

        composeTestRule.onNodeWithTag("mini_player_track_area").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, openCount)
    }
}
