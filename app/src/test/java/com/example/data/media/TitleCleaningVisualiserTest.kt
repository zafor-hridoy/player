package com.example.data.media

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PulseWaveDatabase
import com.example.data.local.SongEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TitleCleaningVisualiserTest {

    private lateinit var db: PulseWaveDatabase
    private lateinit var repository: MusicRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PulseWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = MusicRepository(db.musicDao(), MediaStoreScanner(context))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `cleans Baar Official Lyric Visualiser and all required visualiser and lyric video phrases`() {
        assertEquals(
            "Baar",
            TrackMetadataParser.parse(rawTitle = "Baar (Official Lyric Visualiser).mp3").title
        )

        val bracketCases = listOf(
            "Baar (Official Lyric Visualiser).mp3",
            "Baar [OFFICIAL LYRIC VISUALIZER].mp3",
            "Baar (Lyric Visualiser).m4a",
            "Baar [Lyric Visualizer].flac",
            "Baar (Visualiser).mp3",
            "Baar (Official Visualiser).mp3",
            "Baar (Official Lyric Video).mp3",
            "Baar [Lyric Video].mp3"
        )
        bracketCases.forEach { raw ->
            assertEquals("Failed on bracket case: $raw", "Baar", TrackMetadataParser.parse(rawTitle = raw).title)
        }

        val trailingCases = listOf(
            "Baar Official Lyric Visualiser.mp3",
            "Baar Official Lyric Visualizer",
            "Baar Lyric Visualiser.mp3",
            "Baar Lyric Visualizer",
            "Baar Visualiser.mp3",
            "Baar Official Visualiser.mp3",
            "Baar Official Lyric Video.mp3",
            "Baar Lyric Video.mp3",
            "Baar Official Lyric Visualiser - Artist Name.mp3" to "Baar"
        )
        trailingCases.forEach { entry ->
            when (entry) {
                is String -> assertEquals(
                    "Failed on trailing case: $entry",
                    "Baar",
                    TrackMetadataParser.parse(rawTitle = entry).title
                )
                is Pair<*, *> -> {
                    val raw = entry.first as String
                    val expectedTitle = entry.second as String
                    val parsed = TrackMetadataParser.parse(
                        rawTitle = raw,
                        knownArtists = setOf("Artist Name")
                    )
                    assertEquals(expectedTitle, parsed.title)
                    assertEquals("Artist Name", parsed.artist)
                }
            }
        }
    }

    @Test
    fun `respects useOriginalTitle flag and backfills existing songs in Room`() = runTest {
        val cleanedUri = "content://media/external/audio/media/901"
        val originalUri = "content://media/external/audio/media/902"

        db.musicDao().upsertSongsPreservingStats(
            listOf(
                SongEntity(
                    contentUri = cleanedUri,
                    mediaStoreId = 901L,
                    rawTitle = "Baar (Official Lyric Visualiser).mp3",
                    rawArtist = "<unknown>",
                    displayTitle = "Baar (Official Lyric Visualiser)",
                    displayArtist = "Unknown artist",
                    album = "Album",
                    folderName = "Music",
                    mimeType = "audio/mpeg",
                    durationMs = 190_000L,
                    sizeBytes = 4_000_000L,
                    albumArtUri = null,
                    dateAddedSec = 1_700_000_000L,
                    relativePath = "Music/",
                    metadataVersion = 2,
                    useOriginalTitle = false
                ),
                SongEntity(
                    contentUri = originalUri,
                    mediaStoreId = 902L,
                    rawTitle = "Baar Official Lyric Visualiser",
                    rawArtist = "<unknown>",
                    displayTitle = "Baar Official Lyric Visualiser",
                    displayArtist = "Unknown artist",
                    album = "Album",
                    folderName = "Music",
                    mimeType = "audio/mpeg",
                    durationMs = 190_000L,
                    sizeBytes = 4_000_000L,
                    albumArtUri = null,
                    dateAddedSec = 1_700_000_001L,
                    relativePath = "Music/",
                    metadataVersion = 2,
                    useOriginalTitle = true
                )
            )
        )

        repository.backfillSongMetadata()

        val stored = db.musicDao().getAllSongsSync().associateBy { it.contentUri }
        val updatedCleaned = stored.getValue(cleanedUri)
        assertEquals("Baar", updatedCleaned.displayTitle)
        assertEquals(TrackMetadataParser.METADATA_VERSION, updatedCleaned.metadataVersion)
        assertFalse(updatedCleaned.useOriginalTitle)

        val preservedOriginal = stored.getValue(originalUri)
        assertEquals("Baar Official Lyric Visualiser", preservedOriginal.displayTitle)
        assertEquals(TrackMetadataParser.METADATA_VERSION, preservedOriginal.metadataVersion)
    }
}
