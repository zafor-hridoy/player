package com.example.data.search

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PulseWaveDatabase
import com.example.data.media.MediaStoreScanner
import com.example.data.media.MusicRepository
import com.example.data.model.AudioTrack
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FtsEscapingTest {

    private lateinit var db: PulseWaveDatabase
    private lateinit var repository: MusicRepository
    private lateinit var sampleTracks: List<AudioTrack>

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PulseWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = MusicRepository(db.musicDao(), MediaStoreScanner(context))

        sampleTracks = listOf(
            track(1, "Bohemian Rhapsody", "Queen"),
            track(2, "And Justice For All", "Metallica"),
            track(3, "Not Alone Or Afraid", "Linkin Park"),
            track(4, "বাংলা গান", "প্রীতম হাসান"),
            track(5, "🎵 أغنية عربية 🔥", "Arabic Artist")
        )
        val indexEntries = SearchEngine.buildIndexEntities(sampleTracks, emptyList())
        repository.replaceSearchIndex(indexEntries)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `special FTS operators, punctuation, trailing spaces, emoji, Bangla, and 300-char queries never crash`() = runTest {
        val preNormalized = SearchEngine.preNormalizeSongs(sampleTracks)

        val adversarialQueries = listOf(
            "\"",
            "*",
            "-",
            "^",
            "(",
            ")",
            "( )",
            "\" * - ^ ( )",
            "AND",
            "OR",
            "NOT",
            "NEAR",
            "AND OR NOT",
            "\" * - ^ ( ) AND OR NOT   ",
            "bohemian   ",
            "   ",
            "--- *** ^^^ \"\"\" ((( )))",
            "title:bohemian NOT queen",
            "🎵🔥🎧",
            "🎵 Bohemian 🔥   ",
            "বাংলা",
            "বাংলা গান   ",
            "أغنية عربية",
            "a".repeat(320),
            (1..60).joinToString(" ") { "word$it" } + "   "
        )

        for (raw in adversarialQueries) {
            val ftsQuery = SearchEngine.buildFtsPrefixQuery(raw)
            val ftsHits = if (ftsQuery.isNotEmpty()) {
                db.musicDao().searchIndexFts(ftsQuery)
            } else {
                emptyList()
            }
            val repoHits = repository.searchIndexFts(ftsQuery)
            assertEquals("Repo and DAO hits should match for query: $raw", ftsHits.size, repoHits.size)

            val results = SearchEngine.search(
                rawQuery = raw,
                preNormalizedSongs = preNormalized,
                albums = emptyList(),
                folders = emptyList(),
                playlists = emptyList(),
                ftsMatchedUris = ftsHits.map { it.trackUri }.toSet()
            )
            assertTrue("Search should complete cleanly for query: $raw", results.songs.size <= sampleTracks.size)
        }
    }

    @Test
    fun `Bangla and boolean-word queries match real tracks via FTS4 and SearchEngine`() = runTest {
        val preNormalized = SearchEngine.preNormalizeSongs(sampleTracks)

        // Bangla query with vowel sign (া)
        val banglaFts = SearchEngine.buildFtsPrefixQuery("বাংলা গান   ")
        assertFalse("Bangla FTS query should not be blank", banglaFts.isBlank())
        val banglaFtsHits = repository.searchIndexFts(banglaFts)
        assertTrue(
            "Room FTS4 should match Bangla song",
            banglaFtsHits.any { it.trackUri == "content://media/4" }
        )
        val banglaSearch = SearchEngine.search(
            rawQuery = "বাংলা গান",
            preNormalizedSongs = preNormalized,
            albums = emptyList(),
            folders = emptyList(),
            playlists = emptyList(),
            ftsMatchedUris = banglaFtsHits.map { it.trackUri }.toSet()
        )
        assertEquals("content://media/4", banglaSearch.songs.firstOrNull()?.contentUri)

        // Uppercase boolean keywords AND / OR / NOT treated safely as ordinary words
        val notFts = SearchEngine.buildFtsPrefixQuery("NOT OR")
        assertEquals("not* or*", notFts)
        val notHits = repository.searchIndexFts(notFts)
        assertTrue(
            "Room FTS4 should safely match literal words 'Not' and 'Or'",
            notHits.any { it.trackUri == "content://media/3" }
        )

        // Pure punctuation/emoji produces empty FTS query and returns empty safely
        assertEquals("", SearchEngine.buildFtsPrefixQuery("\" * - ^ ( )   "))
        assertEquals("", SearchEngine.buildFtsPrefixQuery("🎵🔥"))
        assertTrue(repository.searchIndexFts("").isEmpty())
    }

    @Test
    fun `300-character query is bounded in FTS token count and length`() {
        val longSingleWord = "z".repeat(350)
        val ftsSingle = SearchEngine.buildFtsPrefixQuery(longSingleWord)
        assertTrue("Single long token should be capped", ftsSingle.length <= 50)

        val manyWords = (1..80).joinToString(" ") { "token$it" }
        assertTrue(manyWords.length > 300)
        val ftsMany = SearchEngine.buildFtsPrefixQuery(manyWords)
        val emittedTokens = ftsMany.split(" ").filter { it.isNotBlank() }
        assertTrue("Token count should be capped to prevent FTS overflow", emittedTokens.size <= 16)
    }

    private fun track(id: Long, title: String, artist: String): AudioTrack = AudioTrack(
        id = id,
        contentUri = "content://media/$id",
        title = title,
        artist = artist,
        album = "Album",
        folderName = "Music",
        mimeType = "audio/mpeg",
        durationMs = 180_000L,
        sizeBytes = 3_000_000L,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L,
        displayTitle = title,
        displayArtist = artist
    )
}
