package com.example.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.example.data.model.AudioTrack
import com.example.playback.AudioOutputInfo
import com.example.playback.OutputDeviceType
import com.example.playback.PlayerUiState
import com.example.ui.screens.NowPlayingSheet
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.PulseWaveTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w430dp-h940dp-xxhdpi")
class NowPlayingLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val longTrack = AudioTrack(
        id = 1L,
        contentUri = "content://media/external/audio/media/99901",
        title = "A Very Long Symphonic Electronic Ballad Title That Tests Truncation And Marquee Safety Without Overflow",
        artist = "Very Long Featured Orchestra & Electronic Producers Collective",
        album = "Extended Midnight Sessions Deluxe Edition",
        folderName = "Music",
        mimeType = "audio/flac",
        durationMs = 245_000L,
        sizeBytes = 28_400_000L,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L,
        isFavorite = true
    )

    private val upNextTrack = longTrack.copy(
        id = 2L,
        contentUri = "content://media/external/audio/media/99902",
        title = "Next Ambient Horizon Track With Another Long Title",
        artist = "Second Artist Ensemble"
    )

    private val testPlayerState = PlayerUiState(
        currentTrack = longTrack,
        queue = listOf(longTrack, upNextTrack),
        currentIndex = 0,
        nextIndex = 1,
        isPlaying = false,
        positionMs = 74_000L,
        durationMs = 245_000L,
        shuffleEnabled = true,
        repeatMode = Player.REPEAT_MODE_ALL,
        sourceLabel = "Long Playlist Name Source Header",
        outputDevice = AudioOutputInfo(OutputDeviceType.BLUETOOTH, "Studio Headphones Pro")
    )

    @Test
    fun `360x640dp light fits without overlap or off-screen clipping`() {
        verifyLayoutAtSize(widthDp = 360, heightDp = 640, themeMode = AppThemeMode.LIGHT, expectChips = false)
    }

    @Test
    fun `360x640dp dark fits without overlap or off-screen clipping`() {
        verifyLayoutAtSize(widthDp = 360, heightDp = 640, themeMode = AppThemeMode.DARK, expectChips = false)
    }

    @Test
    fun `393x851dp light fits without overlap or off-screen clipping`() {
        verifyLayoutAtSize(widthDp = 393, heightDp = 851, themeMode = AppThemeMode.LIGHT, expectChips = true)
    }

    @Test
    fun `393x851dp dark fits without overlap or off-screen clipping`() {
        verifyLayoutAtSize(widthDp = 393, heightDp = 851, themeMode = AppThemeMode.DARK, expectChips = true)
    }

    @Test
    fun `412x915dp light fits without overlap or off-screen clipping`() {
        verifyLayoutAtSize(widthDp = 412, heightDp = 915, themeMode = AppThemeMode.LIGHT, expectChips = true)
    }

    @Test
    fun `412x915dp dark fits without overlap or off-screen clipping`() {
        verifyLayoutAtSize(widthDp = 412, heightDp = 915, themeMode = AppThemeMode.DARK, expectChips = true)
    }

    @Test
    fun `empty queue renders End of queue and Shuffle all songs action`() {
        val posFlow = MutableStateFlow(12_000L)
        var shuffledAllClicked = false
        val singleQueueState = testPlayerState.copy(
            queue = listOf(longTrack),
            currentIndex = 0,
            nextIndex = -1,
            repeatMode = Player.REPEAT_MODE_OFF
        )

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                Box(modifier = Modifier.requiredSize(393.dp, 851.dp)) {
                    NowPlayingSheet(
                        playerState = singleQueueState,
                        playbackPositionFlow = posFlow,
                        eqEnabled = false,
                        playCount = 4,
                        onCollapse = {},
                        onTogglePlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeekTo = {},
                        onToggleShuffle = {},
                        onCycleRepeat = {},
                        onToggleFavorite = {},
                        onAddToPlaylist = {},
                        onGoToAlbum = {},
                        onOpenEqualizerSheet = {},
                        onSelectQueueIndex = {},
                        onMoveQueueItem = { _, _ -> },
                        onRemoveQueueIndex = {},
                        onSetSleepTimerMinutes = {},
                        onSetSleepTimerEndOfTrack = {},
                        onShuffleAll = { shuffledAllClicked = true }
                    )
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(800L)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("End of queue").assertIsDisplayed()
        composeRule.onNodeWithText("Shuffle all songs").assertIsDisplayed()
        composeRule.onNodeWithTag("now_playing_up_next").performClick()
        assertTrue(shuffledAllClicked)
    }

    private fun verifyLayoutAtSize(
        widthDp: Int,
        heightDp: Int,
        themeMode: AppThemeMode,
        expectChips: Boolean
    ) {
        val posFlow = MutableStateFlow(74_000L)

        composeRule.setContent {
            PulseWaveTheme(themeMode = themeMode) {
                Box(modifier = Modifier.requiredSize(widthDp.dp, heightDp.dp)) {
                    NowPlayingSheet(
                        playerState = testPlayerState,
                        playbackPositionFlow = posFlow,
                        eqEnabled = true,
                        playCount = 3,
                        onCollapse = {},
                        onTogglePlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeekTo = {},
                        onToggleShuffle = {},
                        onCycleRepeat = {},
                        onToggleFavorite = {},
                        onAddToPlaylist = {},
                        onGoToAlbum = {},
                        onOpenEqualizerSheet = {},
                        onSelectQueueIndex = {},
                        onMoveQueueItem = { _, _ -> },
                        onRemoveQueueIndex = {},
                        onSetSleepTimerMinutes = {},
                        onSetSleepTimerEndOfTrack = {}
                    )
                }
            }
        }

        // Advance past opening stagger choreography (400ms + 240ms)
        composeRule.mainClock.advanceTimeBy(800L)
        composeRule.waitForIdle()

        val density = composeRule.density
        val maxWidthPx = with(density) { widthDp.dp.toPx() }
        val maxHeightPx = with(density) { heightDp.dp.toPx() }
        val minTouchPx = with(density) { 48.dp.toPx() }

        val tags = buildList {
            add("now_playing_top_row")
            add("now_playing_centerpiece")
            add("now_playing_title_row")
            if (expectChips) add("now_playing_info_chips")
            add("now_playing_timeline")
            add("now_playing_controls_row")
            add("now_playing_up_next")
            add("now_playing_bottom_row")
        }

        val rects = tags.map { tag ->
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            val b = node.fetchSemanticsNode().boundsInRoot
            assertTrue(
                "$tag out of screen bounds ($widthDp x $heightDp $themeMode): $b vs ($maxWidthPx x $maxHeightPx)",
                b.left >= -1f && b.top >= -1f && b.right <= maxWidthPx + 1f && b.bottom <= maxHeightPx + 1f
            )
            tag to b
        }

        // Pairwise non-intersection check across all rendered groups
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                val (tagA, rectA) = rects[i]
                val (tagB, rectB) = rects[j]
                val overlap = rectsOverlap(rectA, rectB)
                assertTrue(
                    "Overlap detected between $tagA $rectA and $tagB $rectB at $widthDp x $heightDp $themeMode",
                    !overlap
                )
            }
        }

        // Every interactive button touch target >= 48dp
        val buttonTags = listOf(
            "now_playing_collapse",
            "now_playing_overflow_btn",
            "now_playing_fav_btn",
            "now_playing_shuffle",
            "now_playing_prev",
            "now_playing_play_pause",
            "now_playing_next",
            "now_playing_repeat",
            "now_playing_up_next",
            "now_playing_eq_btn",
            "now_playing_queue_btn"
        )
        buttonTags.forEach { btnTag ->
            val node = composeRule.onNodeWithTag(btnTag)
            node.assertIsDisplayed()
            val b = node.fetchSemanticsNode().boundsInRoot
            assertTrue(
                "$btnTag touch target too small at $widthDp x $heightDp: w=${b.width} h=${b.height} min=$minTouchPx",
                b.width >= minTouchPx - 1f && b.height >= minTouchPx - 1f
            )
        }
    }

    private fun rectsOverlap(a: Rect, b: Rect): Boolean {
        val tol = 0.5f
        val horiz = a.left + tol < b.right && b.left + tol < a.right
        val vert = a.top + tol < b.bottom && b.top + tol < a.bottom
        return horiz && vert
    }
}
