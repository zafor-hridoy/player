package com.example.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AudioTrack
import com.example.data.search.SearchEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MusicDaoSection9To11Test {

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
    fun `play history orders by lastPlayedAt DESC and excludes hidden tracks`() = runTest {
        dao.recordPlay("content://track/1", playedAtMs = 1_000L)
        dao.recordPlay("content://track/2", playedAtMs = 2_000L)
        dao.recordPlay("content://track/1", playedAtMs = 3_000L)

        val initial = dao.observePlayHistory().first()
        assertEquals(listOf("content://track/1", "content://track/2"), initial.map { it.trackUri })
        assertEquals(2, initial.first().playCount)

        dao.insertHiddenTracks(
            listOf(
                HiddenTrackEntity(
                    trackUri = "content://track/1",
                    title = "Track 1",
                    artist = "Artist 1",
                    album = "Album 1"
                )
            )
        )
        val afterHide = dao.observePlayHistory().first()
        assertEquals(listOf("content://track/2"), afterHide.map { it.trackUri })

        dao.deleteHiddenTracks(listOf("content://track/1"))
        val afterRestore = dao.observePlayHistory().first()
        assertEquals(listOf("content://track/1", "content://track/2"), afterRestore.map { it.trackUri })
    }

    @Test
    fun `deleteTracksCompletely atomically purges all tables including FTS search index`() = runTest {
        val uri = "content://track/delete-me"
        val playlistId = dao.insertPlaylist(PlaylistEntity(name = "Roadtrip"))
        dao.insertPlaylistTrack(PlaylistTrackEntity(playlistId = playlistId, trackUri = uri, position = 0))
        dao.addFavorite(FavoriteTrackEntity(trackUri = uri))
        dao.recordPlay(uri, playedAtMs = 5_000L)
        dao.insertImportedTrack(
            ImportedTrackEntity(
                trackUri = uri,
                title = "Temporary",
                artist = "Artist",
                album = "Album",
                folderName = "Downloads",
                durationMs = 120_000L,
                sizeBytes = 2_000_000L,
                mimeType = "audio/mpeg"
            )
        )
        val sampleTrack = AudioTrack(
            id = 77L,
            contentUri = uri,
            title = "Temporary",
            artist = "Artist",
            album = "Album",
            folderName = "Downloads",
            mimeType = "audio/mpeg",
            durationMs = 120_000L,
            sizeBytes = 2_000_000L,
            albumArtUri = null,
            dateAddedSec = 1_700_000_000L
        )
        dao.replaceSearchIndex(SearchEngine.buildIndexEntities(listOf(sampleTrack), emptyList()))
        assertEquals(1, dao.searchIndexFts("temp*").size)

        dao.deleteTracksCompletely(listOf(uri))

        assertTrue(dao.observeAllPlaylistTracks().first().isEmpty())
        assertTrue(dao.observeFavoriteUris().first().isEmpty())
        assertTrue(dao.observePlayHistory().first().isEmpty())
        assertTrue(dao.observeImportedTracks().first().isEmpty())
        assertTrue(dao.getAllSearchIndexEntries().isEmpty())
        assertTrue(dao.searchIndexFts("temp*").isEmpty())
    }
}
