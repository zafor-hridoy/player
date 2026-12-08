package com.example.playback

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MusicDao
import com.example.data.local.PulseWaveDatabase
import com.example.data.local.SongEntity
import kotlinx.coroutines.flow.first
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
@Config(sdk = [36])
class PlayCountTest {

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

    private fun song(uri: String, title: String = "Track") = SongEntity(
        contentUri = uri,
        mediaStoreId = uri.hashCode().toLong(),
        rawTitle = title,
        rawArtist = "Artist",
        displayTitle = title,
        displayArtist = "Artist",
        album = "Album",
        folderName = "Music",
        mimeType = "audio/mpeg",
        durationMs = 200_000L,
        sizeBytes = 4_000_000L,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L,
        relativePath = "Music/"
    )

    @Test
    fun `seeking forward does not count and seeking back under 2s after counting starts a new instance`() {
        val tracker = PlayHistoryTracker()
        val uri = "content://media/external/audio/media/501"
        val durationMs = 240_000L

        // Listen 10s, then seek forward to 120s (seek discontinuity does NOT add play time or reset)
        assertFalse(tracker.onPlaybackTick(uri, 10_000L, durationMs))
        tracker.onPositionDiscontinuity(
            oldTrackUri = uri,
            newTrackUri = uri,
            isAutoTransition = false,
            isSeek = true,
            newPositionMs = 120_000L
        )
        assertFalse(tracker.isTrackCounted(uri))

        // Seeking back to < 2s BEFORE counting does not count or clear accumulated time prematurely
        tracker.onPositionDiscontinuity(
            oldTrackUri = uri,
            newTrackUri = uri,
            isAutoTransition = false,
            isSeek = true,
            newPositionMs = 500L
        )
        assertEquals(10_000L, tracker.currentAccumulatedMs())

        // Reaching 30s counts once
        assertTrue(tracker.onPlaybackTick(uri, 20_000L, durationMs))
        assertTrue(tracker.isTrackCounted(uri))
        assertFalse(tracker.onPlaybackTick(uri, 10_000L, durationMs))

        // Now seek back to < 2s AFTER already counted -> new playback instance
        tracker.onPositionDiscontinuity(
            oldTrackUri = uri,
            newTrackUri = uri,
            isAutoTransition = false,
            isSeek = true,
            newPositionMs = 1_200L
        )
        assertFalse(tracker.isTrackCounted(uri))
        assertFalse(tracker.onPlaybackTick(uri, 25_000L, durationMs))
        assertTrue(tracker.onPlaybackTick(uri, 5_000L, durationMs))
    }

    @Test
    fun `repeat one auto transition starts a new playback instance even for short songs`() {
        val tracker = PlayHistoryTracker()
        val uri = "content://media/external/audio/media/502"
        val shortDurationMs = 14_000L // 50% = 7_000ms (< 10_000ms)

        assertTrue(tracker.onPlaybackTick(uri, 7_000L, shortDurationMs))
        assertTrue(tracker.isTrackCounted(uri))

        tracker.onPositionDiscontinuity(
            oldTrackUri = uri,
            newTrackUri = uri,
            isAutoTransition = true,
            isSeek = false,
            newPositionMs = 0L
        )
        assertFalse(tracker.isTrackCounted(uri))
        assertTrue(tracker.onPlaybackTick(uri, 7_000L, shortDurationMs))
    }

    @Test
    fun `recordPlay writes play_events row and updates SongEntity atomically and survives rescan`() = runTest {
        val uri = "content://media/external/audio/media/503"
        dao.upsertSongsPreservingStats(listOf(song(uri, "Rescan Song")))

        dao.recordPlay(trackUri = uri, playedAtMs = 10_000L, listenedMs = 30_200L, source = "Songs")
        dao.recordPlay(trackUri = uri, playedAtMs = 20_000L, listenedMs = 31_000L, source = "notification")

        val events = dao.getPlayEventsForSongSync(uri)
        assertEquals(2, events.size)
        assertEquals("notification", events.first().source)
        assertEquals(31_000L, events.first().listenedMs)

        val storedSong = dao.observeSongs().first().single { it.contentUri == uri }
        assertEquals(events.size, storedSong.playCount)
        assertEquals(20_000L, storedSong.lastPlayedAt)

        // Library rescan inserts fresh SongEntity with default playCount = 0 -> stats must be preserved
        dao.upsertSongsPreservingStats(listOf(song(uri, "Rescan Song")))
        val afterRescan = dao.observeSongs().first().single { it.contentUri == uri }
        assertEquals(2, afterRescan.playCount)
        assertEquals(20_000L, afterRescan.lastPlayedAt)
    }

    @Test
    fun `migration 4 to 5 preserves existing play_history counts and creates play_events table`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        helper.use {
            val sqlDb = it.writableDatabase
            PulseWaveDatabase.MIGRATION_1_2.migrate(sqlDb)
            PulseWaveDatabase.MIGRATION_2_3.migrate(sqlDb)
            PulseWaveDatabase.MIGRATION_3_4.migrate(sqlDb)

            sqlDb.execSQL(
                "INSERT INTO `songs` VALUES ('content://media/42', 42, 'Old', 'Artist', 'Old', 'Artist', 'Alb', 'Music', 'audio/mpeg', 120000, 1000, NULL, 100, 'Music/', 1)"
            )
            sqlDb.execSQL(
                "INSERT INTO `play_history` (`trackUri`, `playCount`, `lastPlayedAt`) VALUES ('content://media/42', 4, 99999)"
            )

            PulseWaveDatabase.MIGRATION_4_5.migrate(sqlDb)

            sqlDb.query("SELECT `playCount`, `lastPlayedAt` FROM `songs` WHERE `contentUri` = 'content://media/42'")
                .use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(4, cursor.getInt(0))
                    assertEquals(99999L, cursor.getLong(1))
                }

            val eventColumns = mutableSetOf<String>()
            sqlDb.query("PRAGMA table_info(`play_events`)").use { cursor ->
                val nameCol = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    eventColumns.add(cursor.getString(nameCol))
                }
            }
            assertTrue(eventColumns.containsAll(listOf("id", "songId", "playedAt", "listenedMs", "source")))
        }
    }
}
