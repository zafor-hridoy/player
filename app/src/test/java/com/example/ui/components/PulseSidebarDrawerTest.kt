package com.example.ui.components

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
import com.example.data.model.AudioTrack
import com.example.ui.AppDestination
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
class PulseSidebarDrawerTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun recentTrack(id: Long) = AudioTrack(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        title = "raw_file_$id.mp3",
        artist = "<unknown>",
        album = "Album $id",
        folderName = "Music",
        mimeType = "audio/mpeg",
        durationMs = 190_000L,
        sizeBytes = 4_000_000L,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L + id,
        displayTitle = "Clean Song $id",
        displayArtist = "Artist $id"
    )

    @Test
    fun `drawer shows Encorde wordmark, primary order, and Appearance above Recently played`() {
        var selectedMode: AppThemeMode? = null
        var seeAllClicked = false

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                Box(modifier = Modifier.requiredSize(360.dp, 800.dp)) {
                    PulseSidebarDrawer(
                        isOpen = true,
                        currentDestination = AppDestination.LIBRARY,
                        isEqualizerOpen = false,
                        isSettingsOpen = false,
                        isScanning = false,
                        themeMode = AppThemeMode.DARK,
                        totalTracksCount = 24,
                        favoritesCount = 3,
                        recentlyPlayedTracks = List(5) { recentTrack(it.toLong() + 1L) },
                        hasMiniPlayer = true,
                        onSelectDestination = {},
                        onOpenEqualizer = {},
                        onOpenSettings = {},
                        onRescanLibrary = {},
                        onImportAudioFiles = {},
                        onPlayRecentTrack = {},
                        onSeeAllRecentlyPlayed = { seeAllClicked = true },
                        onSelectTheme = { mode, _ -> selectedMode = mode }
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(600L)
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Encorde").assertIsDisplayed()
        composeRule.onNodeWithText("24 songs offline").assertIsDisplayed()

        val libBounds = composeRule.onNodeWithTag("drawer_library").fetchSemanticsNode().boundsInRoot
        val dlBounds = composeRule.onNodeWithTag("drawer_download_songs").fetchSemanticsNode().boundsInRoot
        val eqBounds = composeRule.onNodeWithTag("drawer_equalizer").fetchSemanticsNode().boundsInRoot
        val favBounds = composeRule.onNodeWithTag("drawer_favorites").fetchSemanticsNode().boundsInRoot
        val settingsBounds = composeRule.onNodeWithTag("drawer_settings").fetchSemanticsNode().boundsInRoot
        val appearanceBounds = composeRule.onNodeWithTag("drawer_appearance_card").fetchSemanticsNode().boundsInRoot
        val recentBounds = composeRule.onNodeWithTag("drawer_recently_played").fetchSemanticsNode().boundsInRoot

        assertTrue(libBounds.bottom <= dlBounds.top + 1f)
        assertTrue(dlBounds.bottom <= eqBounds.top + 1f)
        assertTrue(eqBounds.bottom <= favBounds.top + 1f)
        assertTrue(favBounds.bottom <= settingsBounds.top + 1f)
        assertTrue(settingsBounds.bottom <= appearanceBounds.top + 1f)
        assertTrue(
            "Appearance card must appear above Recently played",
            appearanceBounds.bottom <= recentBounds.top + 1f
        )

        composeRule.onNodeWithTag("drawer_appearance_card").assertIsDisplayed()
        composeRule.onNodeWithTag("theme_light_chip").performClick()
        assertEquals(AppThemeMode.LIGHT, selectedMode)

        composeRule.onNodeWithText("Clean Song 1").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_recent_see_all").performClick()
        assertTrue(seeAllClicked)
    }

    @Test
    fun `drawer shows empty state copy when no play history exists`() {
        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.LIGHT) {
                Box(modifier = Modifier.requiredSize(412.dp, 915.dp)) {
                    PulseSidebarDrawer(
                        isOpen = true,
                        currentDestination = AppDestination.LIBRARY,
                        isEqualizerOpen = false,
                        isSettingsOpen = false,
                        isScanning = false,
                        themeMode = AppThemeMode.LIGHT,
                        totalTracksCount = 0,
                        favoritesCount = 0,
                        recentlyPlayedTracks = emptyList(),
                        hasMiniPlayer = false,
                        onSelectDestination = {},
                        onOpenEqualizer = {},
                        onOpenSettings = {},
                        onRescanLibrary = {},
                        onImportAudioFiles = {},
                        onSelectTheme = { _, _ -> }
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(600L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("drawer_recent_empty").assertIsDisplayed()
        composeRule.onNodeWithText("Songs you play will appear here.").assertIsDisplayed()
    }
}
