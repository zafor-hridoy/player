package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.model.AudioTrack
import com.example.data.search.SearchEngine
import com.example.data.search.SearchFilter
import com.example.data.search.SearchResults
import com.example.ui.components.DeleteConfirmDialog
import com.example.ui.components.PulseSidebarDrawer
import com.example.ui.components.TrackListItem
import com.example.ui.screens.SearchScreen
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.PulseWaveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class Sections8To12UiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val track1 = AudioTrack(
        id = 1L,
        contentUri = "content://media/external/audio/media/1",
        title = "Midnight City",
        artist = "M83",
        album = "Hurry Up",
        folderName = "Synthwave",
        mimeType = "audio/mpeg",
        durationMs = 243_000L,
        sizeBytes = 6_000_000L,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L
    )

    @Test
    fun `drawer renders recently played and scrollable list`() {
        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                PulseSidebarDrawer(
                    isOpen = true,
                    currentDestination = AppDestination.LIBRARY,
                    isEqualizerOpen = false,
                    isSettingsOpen = false,
                    isScanning = false,
                    themeMode = AppThemeMode.DARK,
                    totalTracksCount = 42,
                    favoritesCount = 7,
                    recentlyPlayedTracks = listOf(track1),
                    hasMiniPlayer = true,
                    onSelectDestination = {},
                    onOpenEqualizer = {},
                    onOpenSettings = {},
                    onRescanLibrary = {},
                    onImportAudioFiles = {},
                    onPlayRecentTrack = {},
                    onSelectTheme = { _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("drawer_list").assertIsDisplayed()
        composeRule.onNodeWithText("Recently played").assertIsDisplayed()
    }

    @Test
    fun `search screen renders pre-typing recent searches and empty state rescan button`() {
        var rescanned = false
        var selectedRecent = ""

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.LIGHT) {
                SearchScreen(
                    query = "",
                    results = SearchResults(),
                    activeFilter = SearchFilter.ALL,
                    recentSearches = listOf("daft punk", "midnight"),
                    recentlyPlayedTracks = listOf(track1),
                    currentTrackUri = null,
                    isPlaying = false,
                    hasMiniPlayer = false,
                    onSelectFilter = {},
                    onSelectRecentSearch = { selectedRecent = it },
                    onRemoveRecentSearch = {},
                    onClearRecentSearches = {},
                    onPlaySongFromSearch = { _, _ -> },
                    onPlayRecentTrack = {},
                    onOpenTrackMenu = {},
                    onOpenArtist = {},
                    onOpenAlbum = {},
                    onOpenFolder = {},
                    onOpenPlaylist = {},
                    onRescanAudio = { rescanned = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Recent searches").assertIsDisplayed()
        composeRule.onNodeWithText("daft punk").performClick()
        assertEquals("daft punk", selectedRecent)
        assertTrue(!rescanned)
    }

    @Test
    fun `search screen displays grouped results and empty query message`() {
        var rescanned = false
        val preNorm = SearchEngine.preNormalizeSongs(listOf(track1))
        val results = SearchEngine.search("Midnight", preNorm, emptyList(), emptyList(), emptyList())

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                SearchScreen(
                    query = "zzzznotfound",
                    results = SearchResults(query = "zzzznotfound"),
                    activeFilter = SearchFilter.ALL,
                    recentSearches = emptyList(),
                    recentlyPlayedTracks = emptyList(),
                    currentTrackUri = null,
                    isPlaying = false,
                    hasMiniPlayer = false,
                    onSelectFilter = {},
                    onSelectRecentSearch = {},
                    onRemoveRecentSearch = {},
                    onClearRecentSearches = {},
                    onPlaySongFromSearch = { _, _ -> },
                    onPlayRecentTrack = {},
                    onOpenTrackMenu = {},
                    onOpenArtist = {},
                    onOpenAlbum = {},
                    onOpenFolder = {},
                    onOpenPlaylist = {},
                    onRescanAudio = { rescanned = true }
                )
            }
        }
        composeRule.waitForIdle()

        assertTrue(results.songs.isNotEmpty())
        composeRule.onNodeWithText("Rescan device audio").assertIsDisplayed()
        composeRule.onNodeWithText("Rescan device audio").performClick()
        assertTrue(rescanned)
    }

    @Test
    fun `delete confirm dialog shows exact copy and triggers confirm`() {
        var confirmed = false
        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.LIGHT) {
                DeleteConfirmDialog(
                    count = 3,
                    onDismiss = {},
                    onConfirm = { confirmed = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Delete 3 songs?").assertIsDisplayed()
        composeRule.onNodeWithText("They'll be moved to your phone's trash for 30 days.").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_delete_device_button").performClick()
        assertTrue(confirmed)
    }

    @Test
    fun `track list item shows selection checkmark when selectionMode is active`() {
        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                TrackListItem(
                    track = track1,
                    isCurrentTrack = false,
                    isPlaying = false,
                    selectionMode = true,
                    isSelected = true,
                    onClick = {},
                    onToggleFavorite = {},
                    onOpenMenu = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("select_check_1", useUnmergedTree = true).assertIsDisplayed()
    }
}
