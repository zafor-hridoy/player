package com.example.playback

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MusicDao
import com.example.data.local.PulseWaveDatabase
import com.example.data.local.SongEntity
import com.example.data.model.AudioTrack
import com.example.data.model.canonicalContentUri
import com.example.data.model.formatPlayCountCaption
import com.example.ui.components.TrackListItem
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.PulseWaveTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class PlayCountLiveTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: PulseWaveDatabase
    private lateinit var dao: MusicDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PulseWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.musicDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `canonical contentUri key matches across QueueMediaItemBuilder PlayHistoryTracker and Room Flow live updates`() = runTest {
        val rawUri = "content://media/external_primary/audio/media/8801"
        val canonicalKey = canonicalContentUri(rawUri)
        assertEquals("content://media/external/audio/media/8801", canonicalKey)

        val track = AudioTrack(
            id = 8801L,
            contentUri = rawUri,
            title = "Live Track",
            artist = "Artist",
            album = "Album",
            folderName = "Music",
            mimeType = "audio/mpeg",
            durationMs = 200_000L, // 50% = 100s -> 30s comes first
            sizeBytes = 5_000_000L,
            albumArtUri = null,
            dateAddedSec = 1_700_000_000L
        )
        val mediaItem = QueueMediaItemBuilder("com.example").buildMediaItem(track, "Songs")
        assertEquals(canonicalKey, mediaItem.mediaId)

        dao.upsertSongsPreservingStats(
            listOf(
                SongEntity(
                    contentUri = rawUri,
                    mediaStoreId = 8801L,
                    rawTitle = "Live Track",
                    rawArtist = "Artist",
                    displayTitle = "Live Track",
                    displayArtist = "Artist",
                    album = "Album",
                    folderName = "Music",
                    mimeType = "audio/mpeg",
                    durationMs = 200_000L,
                    sizeBytes = 5_000_000L,
                    albumArtUri = null,
                    dateAddedSec = 1_700_000_000L,
                    relativePath = "Music/"
                )
            )
        )

        val tracker = PlayHistoryTracker()
        assertFalse(tracker.onPlaybackTick(mediaItem.mediaId, 29_000L, track.durationMs))
        assertTrue(tracker.onPlaybackTick(mediaItem.mediaId, 1_000L, track.durationMs))

        val initial = dao.observeSongs().first { it.isNotEmpty() }.single()
        assertEquals(canonicalKey, initial.contentUri)
        assertEquals(0, initial.playCount)

        dao.recordPlay(
            trackUri = mediaItem.mediaId,
            playedAtMs = 123_456L,
            listenedMs = tracker.currentAccumulatedMs(),
            source = "Songs"
        )

        val updated = dao.observeSongs().first { list -> list.singleOrNull()?.playCount == 1 }.single()
        assertEquals(1, updated.playCount)
        assertEquals(123_456L, updated.lastPlayedAt)
        val events = dao.getPlayEventsForSongSync(canonicalKey)
        assertEquals(1, events.size)
        assertEquals(canonicalKey, events.single().songId)

        // Also check short track: 50% (10s) triggers before 30s
        val shortTracker = PlayHistoryTracker()
        assertFalse(shortTracker.onPlaybackTick("content://media/external/audio/media/8802", 9_900L, 20_000L))
        assertTrue(shortTracker.onPlaybackTick("content://media/external/audio/media/8802", 100L, 20_000L))
    }

    @Test
    fun `song row displays live play count caption next to duration and hides when 0`() {
        var livePlayCount by mutableIntStateOf(0)
        val track = AudioTrack(
            id = 42L,
            contentUri = "content://media/external/audio/media/42",
            title = "Midnight",
            artist = "Singer",
            album = "Night",
            folderName = "Music",
            mimeType = "audio/mpeg",
            durationMs = 215_000L,
            sizeBytes = 4_000_000L,
            albumArtUri = null,
            dateAddedSec = 1_700_000_000L
        )

        assertEquals(null, formatPlayCountCaption(0))
        assertEquals("1 play", formatPlayCountCaption(1))
        assertEquals("3 plays", formatPlayCountCaption(3))

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                TrackListItem(
                    track = track,
                    trackNumber = 1,
                    isCurrentTrack = false,
                    isPlaying = false,
                    playCount = livePlayCount,
                    onClick = {},
                    onToggleFavorite = {},
                    onOpenMenu = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Hidden when 0 plays
        composeRule.onNodeWithTag("track_play_count_42", useUnmergedTree = true).assertDoesNotExist()

        // Updates live to 1 play and 3 plays
        livePlayCount = 1
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("track_play_count_42", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("1 play", substring = true, useUnmergedTree = true).assertIsDisplayed()

        livePlayCount = 3
        composeRule.waitForIdle()
        composeRule.onNodeWithText("3 plays", substring = true, useUnmergedTree = true).assertIsDisplayed()
    }
}
