package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.example.data.model.AudioTrack
import com.example.data.search.SearchEngine
import com.example.data.search.SearchFilter
import com.example.data.search.SearchResults
import com.example.ui.screens.SearchInputField
import com.example.ui.screens.SearchScreen
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.PulseWaveTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class SearchFieldInputTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class SpyKeyboardController : SoftwareKeyboardController {
        var hideCount = 0
        var showCount = 0

        override fun show() {
            showCount++
        }

        override fun hide() {
            hideCount++
        }
    }

    private val tracks = (1..15).map { i ->
        AudioTrack(
            id = i.toLong(),
            contentUri = "content://media/external/audio/media/$i",
            title = if (i == 1) "abc anthem" else "Song Number $i",
            artist = "Artist $i",
            album = "Album $i",
            folderName = "Music",
            mimeType = "audio/mpeg",
            durationMs = 190_000L,
            sizeBytes = 4_000_000L,
            albumArtUri = null,
            dateAddedSec = 1_700_000_000L + i
        )
    }

    @Test
    fun `typing abc updates field immediately and keyboard resize or layout recomposition never clears focus or hides keyboard`() {
        val spyKeyboard = SpyKeyboardController()
        val preNorm = SearchEngine.preNormalizeSongs(tracks)
        var debouncedQuery by mutableStateOf("")
        var results by mutableStateOf(SearchResults())
        var simulatedImeBottomShrinkDp by mutableStateOf(900.dp)

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides spyKeyboard) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                    ) {
                        SearchInputField(
                            initialQuery = "",
                            externalQueryCommand = null,
                            onDebouncedQueryChange = { q ->
                                debouncedQuery = q
                                results = SearchEngine.search(
                                    q,
                                    preNorm,
                                    emptyList(),
                                    emptyList(),
                                    emptyList()
                                )
                            },
                            onSubmitSearch = {}
                        )
                        Box(modifier = Modifier.height(simulatedImeBottomShrinkDp)) {
                            SearchScreen(
                                query = debouncedQuery,
                                results = results,
                                activeFilter = SearchFilter.ALL,
                                recentSearches = listOf("abc"),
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
                                onRescanAudio = {}
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val inputNode = composeRule.onNodeWithTag("search_input")
        inputNode.assertIsFocused()

        // Simulate typing "abc"
        inputNode.performTextInput("abc")
        composeRule.waitForIdle()
        inputNode.assertTextContains("abc")
        inputNode.assertIsFocused()

        // Simulate keyboard opening / adjustResize shrinking available viewport height + ViewModel results update
        simulatedImeBottomShrinkDp = 420.dp
        composeRule.mainClock.advanceTimeBy(150L)
        composeRule.waitForIdle()

        assertEquals("abc", debouncedQuery)
        inputNode.assertTextContains("abc")
        inputNode.assertIsFocused()
        assertEquals(
            "Layout resize, query update, and list switch must NOT call keyboardController.hide()",
            0,
            spyKeyboard.hideCount
        )
    }
}
