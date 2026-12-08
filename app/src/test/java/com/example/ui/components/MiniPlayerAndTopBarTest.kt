package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.LibraryTopBar
import com.example.data.local.SortDirection
import com.example.data.local.SortField
import com.example.data.local.TabSortOrder
import com.example.data.model.AudioTrack
import com.example.playback.PlayerUiState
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
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class MiniPlayerAndTopBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val trackWithRawAndClean = AudioTrack(
        id = 10L,
        contentUri = "content://media/external/audio/media/10",
        title = "y2mate.com - 03 - Midnight City (Official Video).mp3",
        artist = "<unknown>",
        album = "Hurry Up",
        folderName = "Download",
        mimeType = "audio/mpeg",
        durationMs = 240_000L,
        sizeBytes = 5_000_000L,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L,
        displayTitle = "Midnight City",
        displayArtist = "M83"
    )

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Test
    fun `mini player renders clean metadata clips progress inside 64dp card and triggers controls`() {
        val posFlow = MutableStateFlow(120_000L)
        var togglePlayClicked = false
        var nextClicked = false
        var expandClicked = false

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.LIGHT) {
                Box(modifier = Modifier.requiredSize(400.dp, 120.dp)) {
                    SharedTransitionLayout {
                        AnimatedVisibility(visible = true) {
                            MiniPlayerBar(
                                playerState = PlayerUiState(
                                    currentTrack = trackWithRawAndClean,
                                    queue = listOf(trackWithRawAndClean),
                                    currentIndex = 0,
                                    isPlaying = false,
                                    positionMs = 120_000L,
                                    durationMs = 240_000L
                                ),
                                playbackPositionFlow = posFlow,
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedVisibilityScope = this,
                                onTogglePlay = { togglePlayClicked = true },
                                onNext = { nextClicked = true },
                                onPrevious = {},
                                onSwipeDownStop = {},
                                onExpand = { expandClicked = true }
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Midnight City").assertIsDisplayed()
        composeRule.onNodeWithText("M83").assertIsDisplayed()

        val density = composeRule.density
        val minTouchPx = with(density) { 48.dp.toPx() }
        val expectedMarginPx = with(density) { 8.dp.toPx() }
        val expectedHeightPx = with(density) { 64.dp.toPx() }
        val parentWidthPx = with(density) { 400.dp.toPx() }

        val barBounds = composeRule.onNodeWithTag("mini_player_bar").fetchSemanticsNode().boundsInRoot
        assertTrue(barBounds.left >= expectedMarginPx - 1f)
        assertTrue(barBounds.right <= parentWidthPx - expectedMarginPx + 1f)
        assertTrue(kotlin.math.abs(barBounds.height - expectedHeightPx) <= 2f)

        val progressBounds = composeRule.onNodeWithTag("mini_player_progress", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Progress line ($progressBounds) must stay strictly inside mini player bar ($barBounds)",
            progressBounds.left >= barBounds.left - 0.5f &&
                progressBounds.right <= barBounds.right + 0.5f &&
                progressBounds.top >= barBounds.top - 0.5f &&
                progressBounds.bottom <= barBounds.bottom + 0.5f
        )

        val playBounds = composeRule.onNodeWithTag("mini_player_play_pause").fetchSemanticsNode().boundsInRoot
        val nextBounds = composeRule.onNodeWithTag("mini_player_next").fetchSemanticsNode().boundsInRoot
        assertTrue(playBounds.width >= minTouchPx - 1f && playBounds.height >= minTouchPx - 1f)
        assertTrue(nextBounds.width >= minTouchPx - 1f && nextBounds.height >= minTouchPx - 1f)

        composeRule.onNodeWithTag("mini_player_play_pause").performClick()
        composeRule.onNodeWithTag("mini_player_next").performClick()
        composeRule.onNodeWithTag("mini_player_bar").performClick()
        assertTrue(togglePlayClicked)
        assertTrue(nextClicked)
        assertTrue(expandClicked)
    }

    @Test
    fun `library top bar shows Encorde wordmark and accessible 48dp buttons and opens search`() {
        var drawerOpened = false
        var searchOpened = false

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                Box(modifier = Modifier.requiredSize(400.dp, 80.dp)) {
                    LibraryTopBar(
                        isDrawerOpen = false,
                        isSearchVisible = false,
                        searchQuery = "",
                        isCurrentlyDark = true,
                        hasCurrentTrack = true,
                        eqEnabled = false,
                        currentSort = TabSortOrder(SortField.TITLE, SortDirection.ASC),
                        onSelectSort = { _, _ -> },
                        onOpenDrawer = { drawerOpened = true },
                        onSearchQueryChange = {},
                        onSubmitSearch = {},
                        onOpenSearch = { searchOpened = true },
                        onCloseSearch = {},
                        onToggleTheme = {},
                        onOpenNowPlaying = {},
                        onOpenEqualizer = {},
                        onOpenSettings = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Encorde").assertIsDisplayed()
        val minTouchPx = with(composeRule.density) { 48.dp.toPx() }
        listOf(
            "open_drawer_button",
            "search_toggle_button",
            "topbar_sort_button",
            "topbar_overflow_button"
        ).forEach { tag ->
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            val bounds = node.fetchSemanticsNode().boundsInRoot
            assertTrue(
                "$tag touch target too small: ${bounds.width}x${bounds.height}",
                bounds.width >= minTouchPx - 1f && bounds.height >= minTouchPx - 1f
            )
        }

        composeRule.onNodeWithTag("open_drawer_button").performClick()
        composeRule.onNodeWithTag("search_toggle_button").performClick()
        assertTrue(drawerOpened)
        assertTrue(searchOpened)
    }
}
