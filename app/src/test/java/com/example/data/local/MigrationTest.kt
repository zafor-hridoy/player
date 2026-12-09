package com.example.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.media.MediaStoreScanner
import com.example.data.media.MusicRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MigrationTest {

    private fun createVersion7Schema(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `songs` (" +
                "`contentUri` TEXT NOT NULL, " +
                "`mediaStoreId` INTEGER NOT NULL, " +
                "`rawTitle` TEXT NOT NULL, " +
                "`rawArtist` TEXT NOT NULL, " +
                "`displayTitle` TEXT NOT NULL, " +
                "`displayArtist` TEXT NOT NULL, " +
                "`album` TEXT NOT NULL, " +
                "`folderName` TEXT NOT NULL, " +
                "`mimeType` TEXT NOT NULL, " +
                "`durationMs` INTEGER NOT NULL, " +
                "`sizeBytes` INTEGER NOT NULL, " +
                "`albumArtUri` TEXT, " +
                "`dateAddedSec` INTEGER NOT NULL, " +
                "`relativePath` TEXT NOT NULL, " +
                "`metadataVersion` INTEGER NOT NULL, " +
                "`playCount` INTEGER NOT NULL, " +
                "`lastPlayedAt` INTEGER NOT NULL, " +
                "`groupId` TEXT NOT NULL, " +
                "`useOriginalTitle` INTEGER NOT NULL, " +
                "PRIMARY KEY(`contentUri`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_groupId` ON `songs` (`groupId`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlists` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`createdAt` INTEGER NOT NULL)"
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlist_tracks` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`playlistId` INTEGER NOT NULL, " +
                "`trackUri` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, " +
                "`addedAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_playlistId` ON `playlist_tracks` (`playlistId`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `favorite_tracks` (" +
                "`trackUri` TEXT NOT NULL, " +
                "`addedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`trackUri`))"
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `eq_presets` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`bandLevelsCsv` TEXT NOT NULL, " +
                "`bassBoost` INTEGER NOT NULL, " +
                "`virtualizer` INTEGER NOT NULL)"
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `imported_tracks` (" +
                "`trackUri` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, " +
                "`artist` TEXT NOT NULL, " +
                "`album` TEXT NOT NULL, " +
                "`folderName` TEXT NOT NULL, " +
                "`durationMs` INTEGER NOT NULL, " +
                "`sizeBytes` INTEGER NOT NULL, " +
                "`mimeType` TEXT NOT NULL, " +
                "`addedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`trackUri`))"
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `download_records` (" +
                "`id` TEXT NOT NULL, " +
                "`fileName` TEXT NOT NULL, " +
                "`savedUri` TEXT NOT NULL, " +
                "`sourceUrl` TEXT NOT NULL, " +
                "`completedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `play_events` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`songId` TEXT NOT NULL, " +
                "`playedAt` INTEGER NOT NULL, " +
                "`listenedMs` INTEGER NOT NULL, " +
                "`source` TEXT NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_play_events_songId` ON `play_events` (`songId`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `hidden_tracks` (" +
                "`trackUri` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, " +
                "`artist` TEXT NOT NULL, " +
                "`album` TEXT NOT NULL, " +
                "`hiddenAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`trackUri`))"
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `search_index` (" +
                "`rowid` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`trackUri` TEXT NOT NULL, " +
                "`displayTitle` TEXT NOT NULL, " +
                "`displayArtist` TEXT NOT NULL, " +
                "`album` TEXT NOT NULL, " +
                "`folderName` TEXT NOT NULL, " +
                "`playlistNames` TEXT NOT NULL, " +
                "`normalizedTitle` TEXT NOT NULL, " +
                "`normalizedArtist` TEXT NOT NULL, " +
                "`normalizedAlbum` TEXT NOT NULL, " +
                "`normalizedFolder` TEXT NOT NULL, " +
                "`normalizedPlaylists` TEXT NOT NULL)"
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_search_index_trackUri` ON `search_index` (`trackUri`)")

        db.execSQL(
            "CREATE VIRTUAL TABLE IF NOT EXISTS `search_index_fts` USING FTS4(" +
                "`displayTitle` TEXT NOT NULL, " +
                "`displayArtist` TEXT NOT NULL, " +
                "`album` TEXT NOT NULL, " +
                "`folderName` TEXT NOT NULL, " +
                "`playlistNames` TEXT NOT NULL, " +
                "`normalizedTitle` TEXT NOT NULL, " +
                "`normalizedArtist` TEXT NOT NULL, " +
                "`normalizedAlbum` TEXT NOT NULL, " +
                "`normalizedFolder` TEXT NOT NULL, " +
                "`normalizedPlaylists` TEXT NOT NULL, " +
                "content=`search_index`)"
        )
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_search_index_fts_BEFORE_UPDATE " +
                "BEFORE UPDATE ON `search_index` BEGIN " +
                "DELETE FROM `search_index_fts` WHERE `docid`=OLD.`rowid`; END"
        )
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_search_index_fts_BEFORE_DELETE " +
                "BEFORE DELETE ON `search_index` BEGIN " +
                "DELETE FROM `search_index_fts` WHERE `docid`=OLD.`rowid`; END"
        )
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_search_index_fts_AFTER_UPDATE " +
                "AFTER UPDATE ON `search_index` BEGIN " +
                "INSERT INTO `search_index_fts`(`docid`, `displayTitle`, `displayArtist`, `album`, `folderName`, `playlistNames`, `normalizedTitle`, `normalizedArtist`, `normalizedAlbum`, `normalizedFolder`, `normalizedPlaylists`) " +
                "VALUES (NEW.`rowid`, NEW.`displayTitle`, NEW.`displayArtist`, NEW.`album`, NEW.`folderName`, NEW.`playlistNames`, NEW.`normalizedTitle`, NEW.`normalizedArtist`, NEW.`normalizedAlbum`, NEW.`normalizedFolder`, NEW.`normalizedPlaylists`); END"
        )
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_search_index_fts_AFTER_INSERT " +
                "AFTER INSERT ON `search_index` BEGIN " +
                "INSERT INTO `search_index_fts`(`docid`, `displayTitle`, `displayArtist`, `album`, `folderName`, `playlistNames`, `normalizedTitle`, `normalizedArtist`, `normalizedAlbum`, `normalizedFolder`, `normalizedPlaylists`) " +
                "VALUES (NEW.`rowid`, NEW.`displayTitle`, NEW.`displayArtist`, NEW.`album`, NEW.`folderName`, NEW.`playlistNames`, NEW.`normalizedTitle`, NEW.`normalizedArtist`, NEW.`normalizedAlbum`, NEW.`normalizedFolder`, NEW.`normalizedPlaylists`); END"
        )
    }

    @Test
    fun `migration 7 to 8 creates all required indexes and preserves existing user data`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_7_8_${System.nanoTime()}.db"

        val songUri = "content://media/external/audio/media/501"
        val hiddenUri = "content://media/external/audio/media/502"

        // 1. Create a real SQLite DB at schema version 7 and seed all user-facing tables
        val v7Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(7) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        createVersion7Schema(db)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        v7Helper.use { helper ->
            val db = helper.writableDatabase
            db.execSQL(
                "INSERT INTO `songs` (`contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, `album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, `dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`, `groupId`, `useOriginalTitle`) " +
                    "VALUES ('$songUri', 501, 'Starlight - Muse.mp3', 'Muse', 'Starlight', 'Muse', 'Black Holes', 'Music', 'audio/mpeg', 240000, 6200000, NULL, 1700000100, 'Music/', 6, 7, 1700005000, 'grp_501', 1)"
            )
            db.execSQL("INSERT INTO `playlists` (`id`, `name`, `createdAt`) VALUES (10, 'Night Drive', 1700000200)")
            db.execSQL("INSERT INTO `playlist_tracks` (`id`, `playlistId`, `trackUri`, `position`, `addedAt`) VALUES (1, 10, '$songUri', 0, 1700000300)")
            db.execSQL("INSERT INTO `favorite_tracks` (`trackUri`, `addedAt`) VALUES ('$songUri', 1700000400)")
            db.execSQL("INSERT INTO `play_events` (`id`, `songId`, `playedAt`, `listenedMs`, `source`) VALUES (1, '$songUri', 1700005000, 180000, 'library')")
            db.execSQL("INSERT INTO `hidden_tracks` (`trackUri`, `title`, `artist`, `album`, `hiddenAt`) VALUES ('$hiddenUri', 'Voice Note', 'Unknown artist', 'Recordings', 1700000600)")
            db.execSQL("INSERT INTO `download_records` (`id`, `fileName`, `savedUri`, `sourceUrl`, `completedAt`) VALUES ('dl_1', 'starlight.mp3', '$songUri', 'https://example.test/dl', 1700000700)")
        }

        // 2. Open with Room at version 8 using ALL_MIGRATIONS (validates exact schema + indexes)
        val roomDb = Room.databaseBuilder(context, PulseWaveDatabase::class.java, dbName)
            .addMigrations(*PulseWaveDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            val dao = roomDb.musicDao()

            // Verify all data survived migration intact
            val songs = dao.getAllSongsSync()
            assertEquals(1, songs.size)
            assertEquals(songUri, songs.single().contentUri)
            assertEquals("Starlight", songs.single().displayTitle)
            assertEquals("Muse", songs.single().displayArtist)
            assertEquals(7, songs.single().playCount)
            assertEquals(1700005000L, songs.single().lastPlayedAt)
            assertEquals("grp_501", songs.single().groupId)
            assertTrue(songs.single().useOriginalTitle)

            val playlists = dao.observePlaylists().first()
            assertEquals(1, playlists.size)
            assertEquals("Night Drive", playlists.single().name)

            val playlistTracks = dao.observeAllPlaylistTracks().first()
            assertEquals(1, playlistTracks.size)
            assertEquals(songUri, playlistTracks.single().trackUri)

            val favorites = dao.observeFavoriteUris().first()
            assertEquals(listOf(songUri), favorites)

            val playEvents = dao.observeVisiblePlayEvents().first()
            assertEquals(1, playEvents.size)
            assertEquals(songUri, playEvents.single().songId)
            assertEquals(180000L, playEvents.single().listenedMs)

            val hidden = dao.observeHiddenTracks().first()
            assertEquals(1, hidden.size)
            assertEquals(hiddenUri, hidden.single().trackUri)

            // Verify every required index exists in sqlite_master
            val sqliteDb = roomDb.openHelper.writableDatabase
            val indexNames = mutableSetOf<String>()
            sqliteDb.query("SELECT name FROM sqlite_master WHERE type = 'index'").use { cursor ->
                while (cursor.moveToNext()) {
                    indexNames.add(cursor.getString(0))
                }
            }

            val expectedIndexes = listOf(
                "index_songs_displayTitle",
                "index_songs_displayArtist",
                "index_songs_groupId",
                "index_songs_folderName",
                "index_songs_lastPlayedAt",
                "index_songs_playCount",
                "index_songs_dateAddedSec",
                "index_play_events_songId",
                "index_play_events_playedAt",
                "index_playlist_tracks_playlistId",
                "index_playlist_tracks_trackUri",
                "index_playlist_tracks_playlistId_position",
                "index_hidden_tracks_trackUri",
                "index_hidden_tracks_hiddenAt",
                "index_download_records_savedUri"
            )
            expectedIndexes.forEach { expected ->
                assertTrue("Expected index '$expected' to exist in sqlite_master; found=$indexNames", expected in indexNames)
            }
        } finally {
            roomDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `transactional batch playlist and favorite operations persist atomically`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PulseWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.musicDao()
            val repo = MusicRepository(dao, MediaStoreScanner(context))

            val playlistId = repo.createPlaylist("Focus")
            val uris = listOf(
                "content://media/external/audio/media/1",
                "content://media/external/audio/media/2",
                "content://media/external/audio/media/3"
            )

            // Batch add 3 tracks in a single transaction, then re-adding skips duplicates
            val firstAdded = repo.addTracksToPlaylist(playlistId, uris)
            assertEquals(3, firstAdded)
            val duplicateAdded = repo.addTracksToPlaylist(playlistId, uris)
            assertEquals(0, duplicateAdded)

            val storedTracks = dao.getPlaylistTracksSync(playlistId)
            assertEquals(uris, storedTracks.map { it.trackUri })
            assertEquals(listOf(0, 1, 2), storedTracks.map { it.position })

            // Batch favorite + batch un-favorite in single transactions
            repo.setFavoritesBatch(uris, makeFavorite = true)
            assertEquals(uris.toSet(), dao.observeFavoriteUris().first().toSet())

            repo.setFavoritesBatch(uris.take(2), makeFavorite = false)
            val remainingFavs = dao.observeFavoriteUris().first().toSet()
            assertFalse(uris[0] in remainingFavs)
            assertFalse(uris[1] in remainingFavs)
            assertTrue(uris[2] in remainingFavs)
        } finally {
            db.close()
        }
    }
}
