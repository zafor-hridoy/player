package com.example.data.local

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.provider.MediaStore
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.media.AndroidDeviceDeleteGateway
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
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowEnvironment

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

    @Test
    fun `migration 9 to 10 preserves songs play counts history playlists favorites and recently deleted`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        val dbName = "migration_9_10_${System.nanoTime()}.db"
        val activeUri = "content://media/external/audio/media/910"
        val trashedWithRowUri = "content://media/external/audio/media/911"
        val trashedMediaOnlyUri = "content://media/external/audio/media/912"

        val mediaProvider = object : ContentProvider() {
            override fun onCreate(): Boolean = true

            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?
            ): Cursor = query(uri, projection, null, null)

            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                queryArgs: Bundle?,
                cancellationSignal: CancellationSignal?
            ): Cursor {
                val matchTrashed = queryArgs?.getInt(
                    MediaStore.QUERY_ARG_MATCH_TRASHED,
                    MediaStore.MATCH_EXCLUDE
                ) ?: MediaStore.MATCH_EXCLUDE

                val cols = projection?.toList()?.toTypedArray() ?: arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.DURATION,
                    MediaStore.Audio.Media.DATE_EXPIRES,
                    MediaStore.Audio.Media.RELATIVE_PATH
                )
                val cursor = MatrixCursor(cols)
                fun addAudioRow(id: Long, title: String, artist: String, displayName: String, exp: Long) {
                    val values = Array<Any?>(cols.size) { idx ->
                        when (cols[idx]) {
                            MediaStore.Audio.Media._ID -> id
                            MediaStore.Audio.Media.TITLE -> title
                            MediaStore.Audio.Media.ARTIST -> artist
                            MediaStore.Audio.Media.DISPLAY_NAME -> displayName
                            MediaStore.Audio.Media.DURATION -> 240_000L
                            MediaStore.Audio.Media.DATE_EXPIRES -> exp
                            MediaStore.Audio.Media.RELATIVE_PATH -> "Music/Encorde/"
                            else -> null
                        }
                    }
                    cursor.addRow(values)
                }

                if (matchTrashed == MediaStore.MATCH_ONLY) {
                    addAudioRow(911L, "Deleted Before Upgrade", "Artist A", "Artist A - Deleted Before Upgrade.mp3", 1_900_000_000L)
                    addAudioRow(912L, "Trashed Only In MediaStore", "Artist B", "Artist B - Trashed Only.mp3", 1_900_000_100L)
                } else {
                    addAudioRow(910L, "Kids", "MGMT", "MGMT - Kids.mp3", 0L)
                }
                return cursor
            }

            override fun getType(uri: Uri): String = "audio/mpeg"
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
        }
        mediaProvider.attachInfo(context, ProviderInfo().apply { authority = "media" })
        ShadowContentResolver.registerProviderInternal("media", mediaProvider)

        val v9Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(9) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        createVersion7Schema(db)
                        PulseWaveDatabase.MIGRATION_7_8.migrate(db)
                        PulseWaveDatabase.MIGRATION_8_9.migrate(db)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        v9Helper.use { helper ->
            val db = helper.writableDatabase
            db.execSQL(
                "INSERT INTO `songs` (`contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, `album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, `dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`, `groupId`, `useOriginalTitle`, `swapTitleArtist`) " +
                    "VALUES ('$activeUri', 910, 'Kids - MGMT.mp3', 'MGMT', 'Kids', 'MGMT', 'Oracular Spectacular', 'Encorde', 'audio/mpeg', 302000, 7400000, NULL, 1700000100, 'Music/Encorde/', 6, 12, 1700009000, 'grp_910', 0, 0)"
            )
            db.execSQL(
                "INSERT INTO `songs` (`contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, `album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, `dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`, `groupId`, `useOriginalTitle`, `swapTitleArtist`) " +
                    "VALUES ('$trashedWithRowUri', 911, 'Deleted Before Upgrade.mp3', 'Artist A', 'Deleted Before Upgrade', 'Artist A', 'Encorde', 'Encorde', 'audio/mpeg', 240000, 5000000, NULL, 1700000050, 'Music/Encorde/', 6, 4, 1700008000, 'grp_911', 0, 0)"
            )
            db.execSQL("INSERT INTO `playlists` (`id`, `name`, `createdAt`) VALUES (20, 'Indie Hits', 1700000200)")
            db.execSQL("INSERT INTO `playlist_tracks` (`id`, `playlistId`, `trackUri`, `position`, `addedAt`) VALUES (1, 20, '$activeUri', 0, 1700000300)")
            db.execSQL("INSERT INTO `playlist_tracks` (`id`, `playlistId`, `trackUri`, `position`, `addedAt`) VALUES (2, 20, '$trashedWithRowUri', 1, 1700000350)")
            db.execSQL("INSERT INTO `favorite_tracks` (`trackUri`, `addedAt`) VALUES ('$activeUri', 1700000400)")
            db.execSQL("INSERT INTO `favorite_tracks` (`trackUri`, `addedAt`) VALUES ('$trashedWithRowUri', 1700000450)")
            db.execSQL("INSERT INTO `play_events` (`id`, `songId`, `playedAt`, `listenedMs`, `source`) VALUES (1, '$activeUri', 1700009000, 290000, 'Songs')")
            db.execSQL("INSERT INTO `play_events` (`id`, `songId`, `playedAt`, `listenedMs`, `source`) VALUES (2, '$trashedWithRowUri', 1700008000, 180000, 'Songs')")
        }

        val roomDb = Room.databaseBuilder(context, PulseWaveDatabase::class.java, dbName)
            .addMigrations(*PulseWaveDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            val dao = roomDb.musicDao()
            val allSongsAfterMigration = dao.getAllSongsSync().associateBy { it.contentUri }
            assertEquals(2, allSongsAfterMigration.size)
            assertEquals(12, allSongsAfterMigration.getValue(activeUri).playCount)
            assertEquals(1700009000L, allSongsAfterMigration.getValue(activeUri).lastPlayedAt)
            assertFalse(allSongsAfterMigration.getValue(activeUri).isTrashed)
            assertEquals("", allSongsAfterMigration.getValue(activeUri).displayName)

            assertEquals(4, allSongsAfterMigration.getValue(trashedWithRowUri).playCount)
            assertEquals(1700008000L, allSongsAfterMigration.getValue(trashedWithRowUri).lastPlayedAt)
            assertFalse(allSongsAfterMigration.getValue(trashedWithRowUri).isTrashed)

            val playlists = dao.observePlaylists().first()
            assertEquals(listOf("Indie Hits"), playlists.map { it.name })
            val playlistTracks = dao.getPlaylistTracksSync(20L)
            assertEquals(listOf(activeUri, trashedWithRowUri), playlistTracks.map { it.trackUri })
            assertEquals(setOf(activeUri, trashedWithRowUri), dao.observeFavoriteUris().first().toSet())
            val historyAfterMigration = dao.observeVisiblePlayEvents().first()
            assertEquals(setOf(activeUri, trashedWithRowUri), historyAfterMigration.map { it.songId }.toSet())

            // Songs in Recently deleted before upgrade still appear in Recently deleted after migration
            val trashedAfterMigration = AndroidDeviceDeleteGateway.queryTrashedSongs(context)
            assertEquals(
                setOf(trashedWithRowUri, trashedMediaOnlyUri),
                trashedAfterMigration.map { it.contentUri }.toSet()
            )

            // Immediately after migration (before the first post-migration scan), repair must skip safely
            val repo = MusicRepository(dao, MediaStoreScanner(context))
            val removedBeforeFirstScan = repo.repairOrphanedLibraryData(
                context = context,
                hasAudioPermission = true
            )
            assertEquals(0, removedBeforeFirstScan)
            assertEquals(2, dao.getAllSongsSync().size)

            // Once the first post-migration scan completes, repair marks pre-upgrade trashed row
            // isTrashed=true without removing it or stats
            val removed = repo.repairOrphanedLibraryData(
                context = context,
                hasAudioPermission = true,
                hasCompletedPostMigrationScan = true
            )
            assertEquals(0, removed)

            val trashedAfterRepair = AndroidDeviceDeleteGateway.queryTrashedSongs(context)
            assertEquals(
                setOf(trashedWithRowUri, trashedMediaOnlyUri),
                trashedAfterRepair.map { it.contentUri }.toSet()
            )
            val songsAfterRepair = dao.getAllSongsSync().associateBy { it.contentUri }
            assertFalse(songsAfterRepair.getValue(activeUri).isTrashed)
            assertTrue(songsAfterRepair.getValue(trashedWithRowUri).isTrashed)
            assertEquals(12, songsAfterRepair.getValue(activeUri).playCount)
            assertEquals(4, songsAfterRepair.getValue(trashedWithRowUri).playCount)
            assertEquals(listOf(activeUri, trashedWithRowUri), dao.getPlaylistTracksSync(20L).map { it.trackUri })
            assertEquals(setOf(activeUri, trashedWithRowUri), dao.getAllFavoriteUrisSync().toSet())
            assertEquals(listOf(activeUri), dao.observeActiveSongs().first().map { it.contentUri })
        } finally {
            roomDb.close()
            context.deleteDatabase(dbName)
        }
    }
}
