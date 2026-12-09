package com.example.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.example.LibraryTopBar
import com.example.data.local.SortDirection
import com.example.data.local.SortField
import com.example.data.local.TabSortOrder
import com.example.data.model.AudioTrack
import com.example.playback.PlayerUiState
import com.example.ui.components.TrackListItem
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.PulseWaveTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class RecompositionGuardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun advancingPlaybackPosition60Times_doesNotRecomposeTopBarOrSongRows() {
        val sampleTracks: ImmutableList<AudioTrack> = (1..25).map { idx ->
            AudioTrack(
                id = idx.toLong(),
                contentUri = "content://media/external/audio/media/$idx",
                title = "Track $idx",
                artist = "Artist $idx",
                album = "Album $idx",
                folderName = "Music",
                mimeType = "audio/mpeg",
                durationMs = 240_000L,
                sizeBytes = 5_000_000L,
                albumArtUri = null,
                dateAddedSec = 1_700_000_000L + idx,
                isFavorite = idx % 3 == 0
            )
        }.toImmutableList()

        val activeTrack = sampleTracks.first()
        val playerStateFlow = MutableStateFlow(
            PlayerUiState(
                currentTrack = activeTrack,
                queue = sampleTracks,
                currentIndex = 0,
                isPlaying = true,
                durationMs = 240_000L
            )
        )
        val playbackPositionFlow = MutableStateFlow(0L)

        val topBarRecomposeCount = AtomicInteger(0)
        val rowRecomposeCounts = ConcurrentRowCounters()
        val progressDrawCount = AtomicInteger(0)

        composeTestRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                RecompositionGuardHarness(
                    tracks = sampleTracks,
                    playerStateFlow = playerStateFlow,
                    playbackPositionFlow = playbackPositionFlow,
                    onTopBarComposed = { topBarRecomposeCount.incrementAndGet() },
                    onRowComposed = { trackId -> rowRecomposeCounts.increment(trackId) },
                    onProgressDrawn = { progressDrawCount.incrementAndGet() }
                )
            }
        }

        composeTestRule.waitForIdle()

        val baselineTopBarCount = topBarRecomposeCount.get()
        val baselineRowTotalCount = rowRecomposeCounts.totalCount()
        assertTrue("Top bar must compose at least once initially", baselineTopBarCount >= 1)
        assertTrue("Visible song rows must compose initially", baselineRowTotalCount >= 1)

        // Advance playback position 60 times (simulating 60 frames/ticks of playback progress)
        for (tick in 1..60) {
            playbackPositionFlow.value = tick * 1_000L
            composeTestRule.waitForIdle()
        }

        val afterTopBarCount = topBarRecomposeCount.get()
        val afterRowTotalCount = rowRecomposeCounts.totalCount()

        assertEquals(
            "LibraryTopBar must NOT recompose when playback position advances 60 times",
            baselineTopBarCount,
            afterTopBarCount
        )
        assertEquals(
            "Song list item composables must NOT recompose when playback position advances 60 times",
            baselineRowTotalCount,
            afterRowTotalCount
        )
        assertTrue(
            "Leaf progress line must update across all 60 playback position ticks (actual=${progressDrawCount.get()})",
            progressDrawCount.get() >= 61
        )
    }
}

private class ConcurrentRowCounters {
    private val map = ConcurrentHashMap<Long, AtomicInteger>()

    fun increment(trackId: Long) {
        map.computeIfAbsent(trackId) { AtomicInteger(0) }.incrementAndGet()
    }

    fun totalCount(): Int = map.values.sumOf { it.get() }
}

@Composable
private fun RecompositionGuardHarness(
    tracks: ImmutableList<AudioTrack>,
    playerStateFlow: StateFlow<PlayerUiState>,
    playbackPositionFlow: StateFlow<Long>,
    onTopBarComposed: () -> Unit,
    onRowComposed: (Long) -> Unit,
    onProgressDrawn: () -> Unit
) {
    val playerState by playerStateFlow.collectAsState(context = kotlinx.coroutines.Dispatchers.Main.immediate)
    val currentTrackUri = playerState.currentTrack?.contentUri
    val isPlaying = playerState.isPlaying
    val hasCurrentTrack by remember {
        derivedStateOf { playerState.currentTrack != null }
    }
    val sortOrder = remember { TabSortOrder(SortField.TITLE, SortDirection.ASC) }
    val noopUnit = remember { {} }
    val noopString = remember { { _: String -> } }
    val noopSort = remember { { _: SortField, _: SortDirection -> } }

    Column(modifier = Modifier.fillMaxSize()) {
        TopBarRecompositionProbe(
            hasCurrentTrack = hasCurrentTrack,
            sortOrder = sortOrder,
            onSelectSort = noopSort,
            onSearchQueryChange = noopString,
            onNoop = noopUnit,
            onTopBarComposed = onTopBarComposed
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            items(
                items = tracks,
                key = { it.contentUri },
                contentType = { "song_row" }
            ) { track ->
                val isCurrentTrack by remember(track.contentUri, currentTrackUri) {
                    derivedStateOf { track.contentUri == currentTrackUri }
                }
                val onClickRow = remember(track.id) { {} }
                val onLongClickRow = remember(track.id) { {} }
                val onToggleFavRow = remember(track.id) { {} }
                val onOpenMenuRow = remember(track.id) { {} }

                SongRowRecompositionProbe(
                    track = track,
                    isCurrentTrack = isCurrentTrack,
                    isPlaying = isPlaying && isCurrentTrack,
                    onClick = onClickRow,
                    onLongClick = onLongClickRow,
                    onToggleFavorite = onToggleFavRow,
                    onOpenMenu = onOpenMenuRow,
                    onRowComposed = onRowComposed
                )
            }
        }

        // Tiny leaf progress line reads playbackPositionFlow strictly in its own leaf scope
        PlaybackProgressLineLeaf(
            playbackPositionFlow = playbackPositionFlow,
            durationMs = playerState.durationMs,
            onProgressUpdated = onProgressDrawn
        )
    }
}

@Composable
private fun TopBarRecompositionProbe(
    hasCurrentTrack: Boolean,
    sortOrder: TabSortOrder,
    onSelectSort: (SortField, SortDirection) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onNoop: () -> Unit,
    onTopBarComposed: () -> Unit
) {
    SideEffect {
        onTopBarComposed()
    }
    LibraryTopBar(
        isDrawerOpen = false,
        isSearchVisible = false,
        searchQuery = "",
        isCurrentlyDark = true,
        hasCurrentTrack = hasCurrentTrack,
        eqEnabled = false,
        currentSort = sortOrder,
        onSelectSort = onSelectSort,
        onOpenDrawer = onNoop,
        onSearchQueryChange = onSearchQueryChange,
        onSubmitSearch = onNoop,
        onOpenSearch = onNoop,
        onCloseSearch = onNoop,
        onToggleTheme = {},
        onOpenNowPlaying = onNoop,
        onOpenEqualizer = onNoop,
        onOpenSettings = onNoop
    )
}

@Composable
private fun SongRowRecompositionProbe(
    track: AudioTrack,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenMenu: () -> Unit,
    onRowComposed: (Long) -> Unit
) {
    SideEffect {
        onRowComposed(track.id)
    }
    TrackListItem(
        track = track,
        isCurrentTrack = isCurrentTrack,
        isPlaying = isPlaying,
        onClick = onClick,
        onLongClick = onLongClick,
        onToggleFavorite = onToggleFavorite,
        onOpenMenu = onOpenMenu
    )
}

@Composable
private fun PlaybackProgressLineLeaf(
    playbackPositionFlow: StateFlow<Long>,
    durationMs: Long,
    onProgressUpdated: () -> Unit
) {
    val pos by playbackPositionFlow.collectAsState(context = kotlinx.coroutines.Dispatchers.Main.immediate)
    val fraction = if (durationMs > 0L) {
        (pos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    SideEffect {
        onProgressUpdated()
    }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(2.dp)
    ) {
        drawRect(
            color = Color.White,
            size = Size(width = size.width * fraction, height = size.height)
        )
    }
}
