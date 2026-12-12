package com.example.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.media.AlbumArtCache
import com.example.data.media.FallbackAudioMetadata
import com.example.data.media.HistoryFormatter
import com.example.data.media.MediaStoreScanner
import com.example.data.media.MusicRepository
import com.example.data.media.NowPlayingArtworkProcessor
import com.example.data.model.AudioTrack
import com.example.data.model.canonicalTrackUri
import com.example.diagnostics.AppDiagnosticsLog
import com.example.downloader.DownloadCaptureManager
import com.example.playback.PlayHistoryTracker
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.theme.PulseWaveTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UriCanonicalAndDownloadPersistenceTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ---- Task 1: canonicalTrackUri ----

    @Test
    fun `canonicalTrackUri rewrites only leading external_primary and preserves all other URIs`() {
        assertEquals(
            "content://media/external/audio/media/42",
            canonicalTrackUri("content://media/external_primary/audio/media/42")
        )
        assertEquals(
            "content://media/external/audio/media/42",
            canonicalTrackUri("content://media/external/audio/media/42")
        )
        assertEquals(
            "content://media/1234-abcd/audio/media/9",
            canonicalTrackUri("content://media/1234-abcd/audio/media/9")
        )
        val safUri = "content://com.android.externalstorage.documents/document/primary%3AMusic%2Fsong.mp3"
        assertEquals(safUri, canonicalTrackUri(safUri))
        val fileUri = "file:///storage/emulated/0/Music/a.mp3"
        assertEquals(fileUri, canonicalTrackUri(fileUri))
        assertEquals("", canonicalTrackUri(""))
        val nonPrefix = "https://example.com/?ref=content://media/external_primary/audio/media/1"
        assertEquals(nonPrefix, canonicalTrackUri(nonPrefix))
    }

    // ---- Task 2: Migration 10 -> 11 ----

    @Test
    fun `migration 10 to 11 merges duplicate URI variants losslessly across all tables and preserves trashed SD card and SAF rows`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppDiagnosticsLog.clearForTesting()
        val dbName = "migration_10_11_${System.nanoTime()}.db"

        val canonical100 = "content://media/external/audio/media/100"
        val primary100 = "content://media/external_primary/audio/media/100"
        val primary200 = "content://media/external_primary/audio/media/200"
        val canonical200 = "content://media/external/audio/media/200"
        val canonical300 = "content://media/external/audio/media/300"
        val primary300 = "content://media/external_primary/audio/media/300"
        val primaryTrashed400 = "content://media/external_primary/audio/media/400"
        val canonicalTrashed400 = "content://media/external/audio/media/400"
        val sdCardUri = "content://media/1234-abcd/audio/media/9"
        val safUri = "content://com.android.externalstorage.documents/document/primary%3AMusic%2Fsaf.mp3"

        val v10Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(10) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        createVersion10Schema(db)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        v10Helper.use { helper ->
            val db = helper.writableDatabase
            // Song 100 exists under BOTH external (3 plays, active) and external_primary (5 plays, trashed)
            db.execSQL(
                "INSERT INTO `songs` (`contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, `album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, `dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`, `groupId`, `useOriginalTitle`, `swapTitleArtist`, `displayName`, `isTrashed`) " +
                    "VALUES ('$canonical100', 100, 'Midnight City', 'M83', 'Midnight City', 'M83', '', 'Encorde', 'audio/mpeg', 243000, 5800000, NULL, 1700000500, 'Music/Encorde', 6, 3, 1700001000, '$canonical100', 0, 0, 'M83 - Midnight City.mp3', 0)"
            )
            db.execSQL(
                "INSERT INTO `songs` (`contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, `album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, `dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`, `groupId`, `useOriginalTitle`, `swapTitleArtist`, `displayName`, `isTrashed`) " +
                    "VALUES ('$primary100', 100, 'Midnight City', 'M83', 'Midnight City', 'M83', 'Hurry Up', 'Encorde', 'audio/mpeg', 243000, 5800000, NULL, 1700000300, 'Music/Encorde', 6, 5, 1700002000, '$primary100', 1, 0, 'M83 - Midnight City.mp3', 1)"
            )
            // Song 200 exists ONLY under external_primary
            db.execSQL(
                "INSERT INTO `songs` (`contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, `album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, `dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`, `groupId`, `useOriginalTitle`, `swapTitleArtist`, `displayName`, `isTrashed`) " +
                    "VALUES ('$primary200', 200, 'Intro', 'The xx', 'Intro', 'The xx', 'xx', 'Encorde', 'audio/mpeg', 127000, 3200000, NULL, 1700000200, 'Music/Encorde', 6, 2, 1700001500, '$primary200', 0, 0, 'The xx - Intro.mp3', 0)"
            )
            // Trashed song 400 under external_primary
            db.execSQL(
                "INSERT INTO `songs` (`contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, `album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, `dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`, `groupId`, `useOriginalTitle`, `swapTitleArtist`, `displayName`, `isTrashed`) " +
                    "VALUES ('$primaryTrashed400', 400, 'Trashed Track', 'Artist T', 'Trashed Track', 'Artist T', 'Single', 'Encorde', 'audio/mpeg', 180000, 4100000, NULL, 1700000100, 'Music/Encorde', 6, 1, 1700000900, '$primaryTrashed400', 0, 0, 'Trashed.mp3', 1)"
            )
            // SD card song & SAF song
            db.execSQL(
                "INSERT INTO `songs` (`contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, `album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, `dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`, `groupId`, `useOriginalTitle`, `swapTitleArtist`, `displayName`, `isTrashed`) " +
                    "VALUES ('$sdCardUri', 9, 'SD Track', 'SD Artist', 'SD Track', 'SD Artist', 'SD Album', 'Music', 'audio/mpeg', 200000, 4500000, NULL, 1700000050, 'Music', 6, 4, 1700001200, '$sdCardUri', 0, 0, 'sd.mp3', 0)"
            )
            db.execSQL(
                "INSERT INTO `songs` (`contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, `album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, `dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`, `groupId`, `useOriginalTitle`, `swapTitleArtist`, `displayName`, `isTrashed`) " +
                    "VALUES ('$safUri', 0, 'SAF Track', 'SAF Artist', 'SAF Track', 'SAF Artist', 'Imported Audio', 'Imported', 'audio/mpeg', 190000, 4000000, NULL, 1700000040, '', 6, 2, 1700001100, '$safUri', 0, 0, 'saf.mp3', 0)"
            )
            db.execSQL(
                "INSERT INTO `imported_tracks` (`trackUri`, `title`, `artist`, `album`, `folderName`, `durationMs`, `sizeBytes`, `mimeType`, `addedAt`) " +
                    "VALUES ('$safUri', 'SAF Track', 'SAF Artist', 'Imported Audio', 'Imported', 190000, 4000000, 'audio/mpeg', 1700000040000)"
            )

            // Play events across both external & external_primary (5 total)
            db.execSQL("INSERT INTO `play_events` (`id`, `songId`, `playedAt`, `listenedMs`, `source`) VALUES (1, '$canonical100', 1700000600, 120000, 'Songs')")
            db.execSQL("INSERT INTO `play_events` (`id`, `songId`, `playedAt`, `listenedMs`, `source`) VALUES (2, '$canonical100', 1700001000, 140000, 'Songs')")
            db.execSQL("INSERT INTO `play_events` (`id`, `songId`, `playedAt`, `listenedMs`, `source`) VALUES (3, '$primary100', 1700001500, 150000, 'Songs')")
            db.execSQL("INSERT INTO `play_events` (`id`, `songId`, `playedAt`, `listenedMs`, `source`) VALUES (4, '$primary100', 1700001800, 160000, 'Songs')")
            db.execSQL("INSERT INTO `play_events` (`id`, `songId`, `playedAt`, `listenedMs`, `source`) VALUES (5, '$primary100', 1700002000, 170000, 'Songs')")

            // Favorites on both external & external_primary for song 100, and external_primary for song 200
            db.execSQL("INSERT INTO `favorite_tracks` (`trackUri`, `addedAt`) VALUES ('$canonical100', 1700000800)")
            db.execSQL("INSERT INTO `favorite_tracks` (`trackUri`, `addedAt`) VALUES ('$primary100', 1700000400)")
            db.execSQL("INSERT INTO `favorite_tracks` (`trackUri`, `addedAt`) VALUES ('$primary200', 1700000900)")

            // Playlist with 3 entries (including both external & external_primary for song 100)
            db.execSQL("INSERT INTO `playlists` (`id`, `name`, `createdAt`) VALUES (7, 'Roadtrip', 1700000100)")
            db.execSQL("INSERT INTO `playlist_tracks` (`id`, `playlistId`, `trackUri`, `position`, `addedAt`) VALUES (1, 7, '$canonical100', 0, 1700000200)")
            db.execSQL("INSERT INTO `playlist_tracks` (`id`, `playlistId`, `trackUri`, `position`, `addedAt`) VALUES (2, 7, '$primary100', 1, 1700000300)")
            db.execSQL("INSERT INTO `playlist_tracks` (`id`, `playlistId`, `trackUri`, `position`, `addedAt`) VALUES (3, 7, '$primary200', 2, 1700000400)")

            // Download record under external_primary
            db.execSQL("INSERT INTO `download_records` (`id`, `fileName`, `savedUri`, `sourceUrl`, `completedAt`) VALUES ('dl_100', 'M83 - Midnight City.mp3', '$primary100', 'https://youtu.be/abc12345678', 1700000300000)")

            // Hidden tracks duplicate
            db.execSQL("INSERT INTO `hidden_tracks` (`trackUri`, `title`, `artist`, `album`, `hiddenAt`) VALUES ('$canonical300', 'Voice Note', 'Unknown', 'Rec', 1700000500)")
            db.execSQL("INSERT INTO `hidden_tracks` (`trackUri`, `title`, `artist`, `album`, `hiddenAt`) VALUES ('$primary300', 'Voice Note', 'Unknown', 'Rec', 1700000400)")

            // Search index duplicate
            db.execSQL(
                "INSERT INTO `search_index` (`trackUri`, `displayTitle`, `displayArtist`, `album`, `folderName`, `playlistNames`, `normalizedTitle`, `normalizedArtist`, `normalizedAlbum`, `normalizedFolder`, `normalizedPlaylists`) " +
                    "VALUES ('$canonical100', 'Midnight City', 'M83', '', 'Encorde', 'Roadtrip', 'midnight city', 'm83', '', 'encorde', 'roadtrip')"
            )
            db.execSQL(
                "INSERT INTO `search_index` (`trackUri`, `displayTitle`, `displayArtist`, `album`, `folderName`, `playlistNames`, `normalizedTitle`, `normalizedArtist`, `normalizedAlbum`, `normalizedFolder`, `normalizedPlaylists`) " +
                    "VALUES ('$primary100', 'Midnight City', 'M83', 'Hurry Up', 'Encorde', '', 'midnight city', 'm83', 'hurry up', 'encorde', '')"
            )
        }

        val playCountSumBefore = 3 + 5 + 2 + 1 + 4 + 2 // 17
        val roomDb = Room.databaseBuilder(context, PulseWaveDatabase::class.java, dbName)
            .addMigrations(*PulseWaveDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            val dao = roomDb.musicDao()
            val allSongs = dao.getAllSongsSync()
            // 6 before -> 5 after (song 100 merged)
            assertEquals(5, allSongs.size)
            assertEquals(playCountSumBefore, allSongs.sumOf { it.playCount })

            val byUri = allSongs.associateBy { it.contentUri }
            val merged100 = byUri.getValue(canonical100)
            assertEquals(8, merged100.playCount)
            assertEquals(1700002000L, merged100.lastPlayedAt)
            assertEquals(1700000300L, merged100.dateAddedSec)
            assertFalse("Merged song must remain active when either row was active", merged100.isTrashed)
            assertEquals("Hurry Up", merged100.album)
            assertTrue(merged100.useOriginalTitle)
            assertEquals(canonical100, merged100.groupId)

            // Song 200 rewritten to canonical
            assertNotNull(byUri[canonical200])
            assertNull(byUri[primary200])

            // Trashed song 400 remains trashed under canonical URI
            val trashed400 = byUri.getValue(canonicalTrashed400)
            assertTrue(trashed400.isTrashed)

            // SD card & SAF untouched
            assertEquals(4, byUri.getValue(sdCardUri).playCount)
            assertEquals(2, byUri.getValue(safUri).playCount)
            assertEquals(listOf(safUri), dao.observeImportedTracks().first().map { it.trackUri })

            // Play events count unchanged (5 total rows) and all canonical
            val distinctEventSongIds = dao.getAllPlayEventSongIdsSync()
            assertEquals(listOf(canonical100), distinctEventSongIds)
            assertEquals(5, dao.countPlayEventsForSong(canonical100))
            assertEquals(5, dao.observeVisiblePlayEvents().first().size)

            // Favorites kept & deduplicated
            val favs = dao.getAllFavoriteUrisSync().toSet()
            assertEquals(setOf(canonical100, canonical200), favs)

            // Playlist & all 3 entries preserved, all canonical
            assertEquals(listOf("Roadtrip"), dao.observePlaylists().first().map { it.name })
            val plTracks = dao.getPlaylistTracksSync(7L)
            assertEquals(3, plTracks.size)
            assertEquals(listOf(canonical100, canonical100, canonical200), plTracks.map { it.trackUri })

            // Download record canonicalised
            val dlRecords = dao.getAllDownloadRecordsSync()
            assertEquals(1, dlRecords.size)
            assertEquals(canonical100, dlRecords.single().savedUri)

            // Hidden tracks deduplicated to canonical
            val hidden = dao.observeHiddenTracks().first()
            assertEquals(1, hidden.size)
            assertEquals(canonical300, hidden.single().trackUri)

            // Search index deduplicated & FTS rebuilt
            val ftsHits = dao.searchIndexFts("midnight*")
            assertEquals(1, ftsHits.size)
            assertEquals(canonical100, ftsHits.single().trackUri)

            // Diagnostics line logged
            val diagEntries = AppDiagnosticsLog.events.value.map { it.message }
            assertTrue(
                "Expected migration_10_11_complete in diagnostics, got $diagEntries",
                diagEntries.any {
                    it.contains("migration_10_11_complete") &&
                        it.contains("mergedSongs=1") &&
                        it.contains("playCountSumBefore=17") &&
                        it.contains("playCountSumAfter=17")
                }
            )
        } finally {
            roomDb.close()
            context.deleteDatabase(dbName)
        }
    }

    // ---- Task 0: Backup before upgrade & Restore ----

    @Test
    fun `backup runs once before migration 10 to 11 without overwriting and restore brings v10 data back`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppDiagnosticsLog.clearForTesting()
        PulseWaveDatabase.closeAndResetInstance()
        val backupDir = LibraryBackupManager.backupDirectory(context)
        backupDir.deleteRecursively()
        context.deleteDatabase(LibraryBackupManager.DEFAULT_DB_NAME)

        val songUri = "content://media/external_primary/audio/media/55"
        val v10Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(LibraryBackupManager.DEFAULT_DB_NAME)
                .callback(object : SupportSQLiteOpenHelper.Callback(10) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        createVersion10Schema(db)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        v10Helper.use { helper ->
            val db = helper.writableDatabase
            db.execSQL(
                "INSERT INTO `songs` (`contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, `album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, `dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`, `groupId`, `useOriginalTitle`, `swapTitleArtist`, `displayName`, `isTrashed`) " +
                    "VALUES ('$songUri', 55, 'Original v10', 'Artist', 'Original v10', 'Artist', 'Album', 'Encorde', 'audio/mpeg', 200000, 4000000, NULL, 1700000100, 'Music/Encorde', 6, 9, 1700001000, '$songUri', 0, 0, 'Original.mp3', 0)"
            )
            db.execSQL("INSERT INTO `favorite_tracks` (`trackUri`, `addedAt`) VALUES ('$songUri', 1700000200)")
            db.execSQL("INSERT INTO `play_events` (`id`, `songId`, `playedAt`, `listenedMs`, `source`) VALUES (1, '$songUri', 1700001000, 180000, 'Songs')")
        }

        try {
            // Opening PulseWaveDatabase.getInstance backs up v10 BEFORE running migration 10 -> 11
            val db = PulseWaveDatabase.getInstance(context)
            assertTrue(LibraryBackupManager.hasBackup(context))
            val backupDbFile = File(backupDir, LibraryBackupManager.DEFAULT_DB_NAME)
            val countsFile = File(backupDir, "counts.json")
            assertTrue(backupDbFile.exists() && backupDbFile.length() > 0L)
            assertTrue(countsFile.exists())

            val counts = LibraryBackupManager.readBackupCounts(context)
            assertNotNull(counts)
            assertTrue(countsFile.readText().contains("\"dbVersion\": 10"))
            assertEquals(1L, counts?.get("songs"))
            assertEquals(1L, counts?.get("favorite_tracks"))
            assertEquals(1L, counts?.get("play_events"))

            // Confirm the live DB is now migrated to v11 (canonical URI)
            val liveSongs = db.musicDao().getAllSongsSync()
            assertEquals(listOf("content://media/external/audio/media/55"), liveSongs.map { it.contentUri })

            // Verify calling backupBeforeUpgradeIfNeeded again NEVER overwrites existing backup
            val originalBackupBytes = backupDbFile.readBytes()
            val secondRun = LibraryBackupManager.backupBeforeUpgradeIfNeeded(context)
            assertFalse("Second backup attempt must not overwrite existing v10 backup", secondRun)
            assertTrue(originalBackupBytes.contentEquals(backupDbFile.readBytes()))

            // Mutate v11 DB: remove favorite and add a new song
            db.musicDao().removeFavorite("content://media/external/audio/media/55")
            db.musicDao().upsertSong(
                SongEntity(
                    contentUri = "content://media/external/audio/media/999",
                    mediaStoreId = 999L,
                    rawTitle = "Post Upgrade",
                    rawArtist = "Other",
                    displayTitle = "Post Upgrade",
                    displayArtist = "Other",
                    album = "New",
                    folderName = "Encorde",
                    mimeType = "audio/mpeg",
                    durationMs = 150_000L,
                    sizeBytes = 2_000_000L,
                    albumArtUri = null,
                    dateAddedSec = 1700009999L,
                    relativePath = "Music/Encorde",
                    groupId = "content://media/external/audio/media/999"
                )
            )
            assertEquals(2, db.musicDao().getAllSongsSync().size)
            assertTrue(db.musicDao().getAllFavoriteUrisSync().isEmpty())

            // Restore v10 backup
            var closed = false
            var restarted = false
            val restored = LibraryBackupManager.restoreV10Backup(
                context = context,
                onCloseDatabase = {
                    closed = true
                    PulseWaveDatabase.closeAndResetInstance()
                },
                onRestartApp = { restarted = true }
            )
            assertTrue(restored)
            assertTrue(closed)
            assertTrue(restarted)

            // Inspect restored SQLite file directly: must be back at v10 with original 1 song & 1 favorite
            val restoredDbFile = context.getDatabasePath(LibraryBackupManager.DEFAULT_DB_NAME)
            SQLiteDatabase.openDatabase(restoredDbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { sqlDb ->
                val userVersion = sqlDb.rawQuery("PRAGMA user_version", null).use { c ->
                    if (c.moveToFirst()) c.getInt(0) else -1
                }
                assertEquals(10, userVersion)
                val restoredSongUris = mutableListOf<String>()
                sqlDb.rawQuery("SELECT `contentUri` FROM `songs`", null).use { c ->
                    while (c.moveToNext()) restoredSongUris.add(c.getString(0))
                }
                assertEquals(listOf(songUri), restoredSongUris)
                val restoredFavCount = sqlDb.rawQuery("SELECT COUNT(*) FROM `favorite_tracks`", null).use { c ->
                    if (c.moveToFirst()) c.getLong(0) else 0L
                }
                assertEquals(1L, restoredFavCount)
            }

            val diag = AppDiagnosticsLog.events.value.map { it.message }
            assertTrue(diag.any { it.contains("library_backup_v10_created") })
            assertTrue(diag.any { it.contains("library_backup_v10_restored") })

            // Compose check: DiagnosticsScreen displays Restore library backup (v10) button & confirm dialog
            var uiRestoreInvoked = false
            composeRule.setContent {
                PulseWaveTheme {
                    DiagnosticsScreen(
                        onBack = {},
                        onRestoreLibraryBackup = { uiRestoreInvoked = true }
                    )
                }
            }
            composeRule.onNodeWithTag("diagnostics_restore_v10_backup_button").assertIsDisplayed().performClick()
            composeRule.onNodeWithText("Restore library backup (v10)?").assertIsDisplayed()
            composeRule.onNodeWithTag("diagnostics_restore_v10_confirm_button").performClick()
            assertTrue(uiRestoreInvoked)
        } finally {
            PulseWaveDatabase.closeAndResetInstance()
            context.deleteDatabase(LibraryBackupManager.DEFAULT_DB_NAME)
            backupDir.deleteRecursively()
        }
    }

    // ---- Task 3: Cross-variant URI equivalence ----

    @Test
    fun `favorites play counts playlists history preferences and tracker match across external and external_primary`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PulseWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.musicDao()
            val repo = MusicRepository(dao, MediaStoreScanner(context))
            val externalUri = "content://media/external/audio/media/88"
            val primaryUri = "content://media/external_primary/audio/media/88"

            dao.upsertSong(
                SongEntity(
                    contentUri = primaryUri,
                    mediaStoreId = 88L,
                    rawTitle = "Starlight",
                    rawArtist = "Muse",
                    displayTitle = "Starlight",
                    displayArtist = "Muse",
                    album = "Black Holes",
                    folderName = "Encorde",
                    mimeType = "audio/mpeg",
                    durationMs = 240_000L,
                    sizeBytes = 5_000_000L,
                    albumArtUri = null,
                    dateAddedSec = 1700000100L,
                    relativePath = "Music/Encorde",
                    groupId = primaryUri
                )
            )
            // Stored canonically
            assertNotNull(dao.getSongByUriSync(externalUri))
            assertNotNull(dao.getSongByUriSync(primaryUri))
            assertEquals(externalUri, dao.getSongByUriSync(primaryUri)?.contentUri)

            // Record play using external_primary, then again using external -> combined playCount == 2
            dao.recordPlay(primaryUri, playedAtMs = 1_700_001_000L, listenedMs = 120_000L, source = "Songs")
            dao.recordPlay(externalUri, playedAtMs = 1_700_002_000L, listenedMs = 130_000L, source = "Songs")
            assertEquals(2, dao.getSongByUriSync(externalUri)?.playCount)
            assertEquals(2, dao.getSongByUriSync(primaryUri)?.playCount)
            assertEquals(2, dao.countPlayEventsForSong(primaryUri))
            assertEquals(2, dao.countPlayEventsForSong(externalUri))

            // Favorite added via external_primary, queried & removed via external
            dao.addFavorite(FavoriteTrackEntity(trackUri = primaryUri))
            assertEquals(listOf(externalUri), dao.observeFavoriteUris().first())
            dao.removeFavorite(externalUri)
            assertTrue(dao.observeFavoriteUris().first().isEmpty())

            // Batch favorite via external_primary, un-favorite via external
            dao.setFavoritesBatch(listOf(primaryUri), makeFavorite = true)
            assertEquals(listOf(externalUri), dao.observeFavoriteUris().first())
            dao.setFavoritesBatch(listOf(externalUri), makeFavorite = false)
            assertTrue(dao.observeFavoriteUris().first().isEmpty())

            // Playlist add via external_primary, remove via external
            val plId = repo.createPlaylist("Mix")
            assertTrue(repo.addTrackToPlaylist(plId, primaryUri))
            assertEquals(listOf(externalUri), dao.getPlaylistTracksSync(plId).map { it.trackUri })
            repo.removeTrackFromPlaylist(plId, externalUri)
            assertTrue(dao.getPlaylistTracksSync(plId).isEmpty())

            // HistoryFormatter matches external_primary event against external track
            val track = AudioTrack(
                id = 88L,
                contentUri = externalUri,
                title = "Starlight",
                artist = "Muse",
                album = "Black Holes",
                folderName = "Encorde",
                mimeType = "audio/mpeg",
                durationMs = 240_000L,
                sizeBytes = 5_000_000L,
                albumArtUri = null,
                dateAddedSec = 1700000100L
            )
            val nowMs = System.currentTimeMillis()
            val summary = HistoryFormatter.computeWeeklySummary(
                events = listOf(PlayEventEntity(songId = primaryUri, playedAt = nowMs - 10_000L, listenedMs = 120_000L, source = "Songs")),
                visibleTracksByUri = mapOf(externalUri to track),
                nowMs = nowMs
            )
            assertEquals(1, summary.playCount)
            assertEquals(externalUri, summary.topTrack?.contentUri)

            val historyRow = PlayEventHistoryRow(
                eventId = 1L,
                songId = primaryUri,
                playedAt = nowMs,
                listenedMs = 120_000L,
                source = "Songs",
                mediaStoreId = 88L,
                displayTitle = "Starlight",
                rawTitle = "Starlight",
                displayArtist = "Muse",
                rawArtist = "Muse",
                album = "Black Holes",
                folderName = "Encorde",
                mimeType = "audio/mpeg",
                durationMs = 240_000L,
                sizeBytes = 5_000_000L,
                albumArtUri = null,
                dateAddedSec = 1700000100L,
                relativePath = "Music/Encorde",
                playCount = 2,
                lastPlayedAt = nowMs,
                useOriginalTitle = false,
                swapTitleArtist = false
            )
            val mappedTrack = with(HistoryFormatter) {
                historyRow.toAudioTrack(
                    fallbackTracksByUri = mapOf(externalUri to track),
                    favoriteUris = setOf(primaryUri)
                )
            }
            assertEquals(externalUri, mappedTrack.contentUri)
            assertTrue(mappedTrack.isFavorite)

            // PlayHistoryTracker treats external and external_primary as the same active track
            val tracker = PlayHistoryTracker()
            tracker.onTrackChanged(primaryUri)
            assertFalse(tracker.onPlaybackTick(externalUri, playedDeltaMs = 15_000L, durationMs = 240_000L))
            assertTrue(tracker.onPlaybackTick(primaryUri, playedDeltaMs = 16_000L, durationMs = 240_000L))
            assertTrue(tracker.isTrackCounted(externalUri))
            assertTrue(tracker.isTrackCounted(primaryUri))

            // PreferencesRepository canonicalises saved queue URIs
            val prefsRepo = PreferencesRepository(context)
            prefsRepo.savePlaybackSession(
                queueUris = listOf(primaryUri),
                currentIndex = 0,
                positionMs = 12_345L,
                sourceLabel = "Songs",
                shuffleEnabled = false,
                repeatMode = 0
            )
            val savedSession = prefsRepo.preferencesFlow.first().savedSession
            assertEquals(listOf(externalUri), savedSession.queueUris)
        } finally {
            db.close()
        }
    }

    // ---- Task 4: Download persistence without UI + SIZE==0 retry/fallback + dateAddedSec ----

    @Test
    fun `background download persists song and download_record without any UI collector and preserves import dateAddedSec`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PulseWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val tempMp3 = File(context.cacheDir, "bg_download_${System.nanoTime()}.mp3")
        try {
            val dao = db.musicDao()
            val repo = MusicRepository(dao, MediaStoreScanner(context))
            tempMp3.writeBytes(buildValidMp3Bytes(embeddedPngBytes = null))

            val primaryCommittedUri = "content://media/external_primary/audio/media/777"
            val canonicalUri = "content://media/external/audio/media/777"

            val manager = DownloadCaptureManager(context, repositoryProvider = { repo }).apply {
                testRetryDelayMs = 0L
                testMediaStoreCommitter = { _, _, _, _, _ -> primaryCommittedUri }
                // MediaStore returns null -> falls back to probed file metadata
                testMediaStoreQuery = { null }
            }

            // NOTE: ZERO collectors attached to manager.completedEvents!
            val beforeSec = System.currentTimeMillis() / 1000L
            val returnedUri = manager.importVerifiedLocalAudioFile(
                taskId = "task_bg_777",
                sourceFile = tempMp3,
                candidateTitle = "Daft Punk - Instant Crush",
                sourceUrl = "https://youtu.be/a5uQMwRMHcs"
            )
            val afterSec = System.currentTimeMillis() / 1000L

            assertEquals(canonicalUri, returnedUri)
            val persistedSong = dao.getSongByUriSync(canonicalUri)
            assertNotNull("Song must be persisted in Room even with no UI collector", persistedSong)
            assertEquals(canonicalUri, persistedSong!!.contentUri)
            assertEquals(0, persistedSong.playCount)
            assertFalse(persistedSong.isTrashed)
            assertTrue(
                "dateAddedSec should reflect Encorde import time",
                persistedSong.dateAddedSec in beforeSec..afterSec
            )

            val records = dao.getAllDownloadRecordsSync()
            assertEquals(1, records.size)
            assertEquals("task_bg_777", records.single().id)
            assertEquals(canonicalUri, records.single().savedUri)

            // Subsequent MediaStore scan with an old DATE_ADDED must NOT clobber Encorde's dateAddedSec
            val importDateAdded = persistedSong.dateAddedSec
            repo.syncScannedSongs(
                songs = listOf(persistedSong.copy(dateAddedSec = 946684800L)),
                hasAudioPermission = true
            )
            val afterScan = dao.getSongByUriSync(canonicalUri)!!
            assertEquals(importDateAdded, afterScan.dateAddedSec)

            // Idempotent re-run must not duplicate song or download_record
            repo.persistCompletedDownload(
                taskId = "task_bg_777",
                fileName = persistedSong.displayName,
                savedUri = primaryCommittedUri,
                sourceUrl = "https://youtu.be/a5uQMwRMHcs",
                importTimeMs = (importDateAdded + 600L) * 1000L,
                mediaStoreQuery = { null },
                retryDelayMs = 0L
            )
            assertEquals(1, dao.getAllSongsSync().size)
            assertEquals(1, dao.getAllDownloadRecordsSync().size)
            assertEquals(importDateAdded, dao.getSongByUriSync(canonicalUri)!!.dateAddedSec)
        } finally {
            tempMp3.delete()
            db.close()
        }
    }

    @Test
    fun `persistCompletedDownload retries SIZE==0 up to 3 times and falls back cleanly when still unindexed`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PulseWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.musicDao()
            val repo = MusicRepository(dao, MediaStoreScanner(context))

            // Case 1: SIZE == 0 on first 2 queries, valid on 3rd attempt
            val primaryUri1 = "content://media/external_primary/audio/media/801"
            val canonicalUri1 = "content://media/external/audio/media/801"
            var attempts1 = 0
            val importTimeMs = 1_750_000_000_000L
            val saved1 = repo.persistCompletedDownload(
                taskId = "task_retry_ok",
                fileName = "Artist - Retry Song.mp3",
                savedUri = primaryUri1,
                sourceUrl = "https://example.com/retry",
                importTimeMs = importTimeMs,
                fallbackMetadata = FallbackAudioMetadata(
                    displayName = "Artist - Retry Song.mp3",
                    rawTitle = "Retry Song",
                    rawArtist = "Artist",
                    sizeBytes = 3_500_000L
                ),
                mediaStoreQuery = {
                    attempts1++
                    if (attempts1 < 3) {
                        SongEntity(
                            contentUri = canonicalUri1,
                            mediaStoreId = 801L,
                            rawTitle = "Retry Song",
                            rawArtist = "Artist",
                            displayTitle = "Retry Song",
                            displayArtist = "Artist",
                            album = "Encorde",
                            folderName = "Encorde",
                            mimeType = "audio/mpeg",
                            durationMs = 0L,
                            sizeBytes = 0L, // MediaStore has not filled SIZE yet!
                            albumArtUri = null,
                            dateAddedSec = 1000L,
                            relativePath = "Music/Encorde"
                        )
                    } else {
                        SongEntity(
                            contentUri = canonicalUri1,
                            mediaStoreId = 801L,
                            rawTitle = "Retry Song",
                            rawArtist = "Artist",
                            displayTitle = "Retry Song",
                            displayArtist = "Artist",
                            album = "Indexed Album",
                            folderName = "Encorde",
                            mimeType = "audio/mpeg",
                            durationMs = 215_000L,
                            sizeBytes = 5_200_000L,
                            albumArtUri = null,
                            dateAddedSec = 1000L, // Old MediaStore DATE_ADDED should be overridden by import time
                            relativePath = "Music/Encorde"
                        )
                    }
                },
                retryDelayMs = 0L,
                maxRetries = 3
            )
            assertEquals(3, attempts1)
            assertEquals(canonicalUri1, saved1.contentUri)
            assertEquals("Indexed Album", saved1.album)
            assertEquals(5_200_000L, saved1.sizeBytes)
            assertEquals(importTimeMs / 1000L, saved1.dateAddedSec)

            // Case 2: MediaStore stays SIZE == 0 across all 4 attempts -> falls back to file metadata
            val primaryUri2 = "content://media/external_primary/audio/media/802"
            val canonicalUri2 = "content://media/external/audio/media/802"
            var attempts2 = 0
            val saved2 = repo.persistCompletedDownload(
                taskId = "task_retry_fallback",
                fileName = "Fallback Artist - Fallback Track.mp3",
                savedUri = primaryUri2,
                sourceUrl = "https://example.com/fallback",
                importTimeMs = importTimeMs,
                fallbackMetadata = FallbackAudioMetadata(
                    displayName = "Fallback Artist - Fallback Track.mp3",
                    rawTitle = "Fallback Track",
                    rawArtist = "Fallback Artist",
                    album = "Local Tag Album",
                    durationMs = 198_000L,
                    sizeBytes = 4_100_000L
                ),
                mediaStoreQuery = {
                    attempts2++
                    null
                },
                retryDelayMs = 0L,
                maxRetries = 3
            )
            assertEquals(4, attempts2) // initial + 3 retries
            assertEquals(canonicalUri2, saved2.contentUri)
            assertEquals("Local Tag Album", saved2.album)
            assertEquals(4_100_000L, saved2.sizeBytes)
            assertEquals(198_000L, saved2.durationMs)
            assertEquals(importTimeMs / 1000L, saved2.dateAddedSec)
            assertNotNull(dao.getSongByUriSync(canonicalUri2))
        } finally {
            db.close()
        }
    }

    // ---- Task 5: Covers (preserve embedded cover + purge artwork caches on prepareFreshReaddition) ----

    @Test
    fun `downloaded MP3 with embedded cover caches embedded cover and does not overwrite with remote thumbnail`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PulseWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val mp3WithArt = File(context.cacheDir, "with_art_${System.nanoTime()}.mp3")
        val mp3WithoutArt = File(context.cacheDir, "no_art_${System.nanoTime()}.mp3")
        val uriWithArt = "content://media/external/audio/media/901"
        val uriWithoutArt = "content://media/external/audio/media/902"

        try {
            val dao = db.musicDao()
            val repo = MusicRepository(dao, MediaStoreScanner(context))
            val pngBytes = buildSquarePngBytes(Color.MAGENTA)
            mp3WithArt.writeBytes(buildValidMp3Bytes(embeddedPngBytes = pngBytes))
            mp3WithoutArt.writeBytes(buildValidMp3Bytes(embeddedPngBytes = null))

            var remoteCallsForArt = 0
            var ytCallsForArt = 0
            val managerWithArt = DownloadCaptureManager(context, repositoryProvider = { repo }).apply {
                testRetryDelayMs = 0L
                testMediaStoreCommitter = { _, _, _, _, _ -> "content://media/external_primary/audio/media/901" }
                testMediaStoreQuery = { null }
                testRemoteCoverFetcher = { _, _ ->
                    remoteCallsForArt++
                    "file:///should_not_be_called"
                }
                testYoutubeCoverFetcher = { _, _ ->
                    ytCallsForArt++
                    "file:///should_not_be_called"
                }
            }

            managerWithArt.importVerifiedLocalAudioFile(
                taskId = "task_art_901",
                sourceFile = mp3WithArt,
                candidateTitle = "Artist - Embedded Cover Song",
                sourceUrl = "https://youtu.be/dQw4w9WgXcQ",
                thumbnailUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg",
                youtubeVideoId = "dQw4w9WgXcQ"
            )

            assertEquals("Remote thumbnail must NOT be fetched when embedded cover exists", 0, remoteCallsForArt)
            assertEquals("YouTube thumbnail must NOT be fetched when embedded cover exists", 0, ytCallsForArt)
            val cachedUri = AlbumArtCache.getCachedFileUri(context, uriWithArt)
            assertNotNull("Embedded artwork must be cached in covers_v4", cachedUri)
            val cachedFile = File(android.net.Uri.parse(cachedUri).path!!)
            assertTrue(cachedFile.exists())
            assertTrue("Cached file bytes should match embedded cover bytes", pngBytes.contentEquals(cachedFile.readBytes()))

            // Without embedded art -> falls back to remote thumbnail
            var remoteCallsForNoArt = 0
            val managerNoArt = DownloadCaptureManager(context, repositoryProvider = { repo }).apply {
                testRetryDelayMs = 0L
                testMediaStoreCommitter = { _, _, _, _, _ -> "content://media/external_primary/audio/media/902" }
                testMediaStoreQuery = { null }
                testRemoteCoverFetcher = { _, _ ->
                    remoteCallsForNoArt++
                    "file:///remote_fallback"
                }
            }

            managerNoArt.importVerifiedLocalAudioFile(
                taskId = "task_no_art_902",
                sourceFile = mp3WithoutArt,
                candidateTitle = "Artist - No Cover Song",
                sourceUrl = "https://youtu.be/dQw4w9WgXcQ",
                thumbnailUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg",
                youtubeVideoId = "dQw4w9WgXcQ"
            )
            assertEquals("Remote thumbnail must be fetched when embedded cover is absent", 1, remoteCallsForNoArt)

            // prepareFreshReaddition purges artwork caches for a re-added (non-active) URI
            val staleUri = "content://media/external/audio/media/903"
            val staleCover = AlbumArtCache.cacheEmbeddedArtworkBytes(context, staleUri, pngBytes)
            assertNotNull(staleCover)
            val staleCoverFile = File(android.net.Uri.parse(staleCover).path!!)
            assertTrue(staleCoverFile.exists())

            val croppedCandidate = NowPlayingArtworkProcessor.getCandidateArtworkFileUris(context, staleUri)
                .firstNotNullOfOrNull { uriStr ->
                    val parsed = android.net.Uri.parse(uriStr)
                    if (parsed.scheme == "file" && !parsed.path.isNullOrBlank()) File(parsed.path!!) else null
                }!!
            croppedCandidate.parentFile?.mkdirs()
            croppedCandidate.writeBytes(pngBytes)
            assertTrue(croppedCandidate.exists())

            repo.prepareFreshReaddition(
                trackUri = "content://media/external_primary/audio/media/903",
                fileName = "Readded.mp3",
                relativePath = "Music/Encorde",
                context = context
            )
            assertFalse("AlbumArtCache file must be purged on prepareFreshReaddition", staleCoverFile.exists())
            assertFalse("NowPlayingArtworkProcessor file must be purged on prepareFreshReaddition", croppedCandidate.exists())
            assertNull(AlbumArtCache.getCachedFileUri(context, staleUri))
        } finally {
            AlbumArtCache.deleteForTrack(context, uriWithArt)
            AlbumArtCache.deleteForTrack(context, uriWithoutArt)
            mp3WithArt.delete()
            mp3WithoutArt.delete()
            db.close()
        }
    }

    // ---- Helpers ----

    private fun buildSquarePngBytes(color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun buildValidMp3Bytes(embeddedPngBytes: ByteArray?): ByteArray {
        val out = ByteArrayOutputStream()
        if (embeddedPngBytes != null) {
            // ID3v2.3 header + APIC frame containing the PNG bytes
            val framePayload = ByteArrayOutputStream().apply {
                write(0x00) // ISO-8859-1 encoding
                write("image/png".toByteArray(Charsets.US_ASCII))
                write(0x00) // MIME terminator
                write(0x03) // Front cover picture type
                write(0x00) // Empty description terminator
                write(embeddedPngBytes)
            }.toByteArray()

            val frameSize = framePayload.size
            val tagBodySize = 10 + frameSize
            out.write("ID3".toByteArray(Charsets.US_ASCII))
            out.write(3) // major version 2.3
            out.write(0) // minor version
            out.write(0) // flags
            // Synchsafe 4-byte tag size
            out.write((tagBodySize shr 21) and 0x7F)
            out.write((tagBodySize shr 14) and 0x7F)
            out.write((tagBodySize shr 7) and 0x7F)
            out.write(tagBodySize and 0x7F)
            // APIC frame header
            out.write("APIC".toByteArray(Charsets.US_ASCII))
            out.write((frameSize shr 24) and 0xFF)
            out.write((frameSize shr 16) and 0xFF)
            out.write((frameSize shr 8) and 0xFF)
            out.write(frameSize and 0xFF)
            out.write(0)
            out.write(0)
            out.write(framePayload)
        }
        // Minimal valid MPEG-1 Layer III frame header (0xFF 0xFB 0x90 0x00) + padding bytes
        out.write(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00))
        out.write(ByteArray(413))
        return out.toByteArray()
    }

    private fun createVersion10Schema(db: SupportSQLiteDatabase) {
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
                "`swapTitleArtist` INTEGER NOT NULL DEFAULT 0, " +
                "`displayName` TEXT NOT NULL DEFAULT '', " +
                "`isTrashed` INTEGER NOT NULL DEFAULT 0, " +
                "PRIMARY KEY(`contentUri`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_displayTitle` ON `songs` (`displayTitle`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_displayArtist` ON `songs` (`displayArtist`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_groupId` ON `songs` (`groupId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_folderName` ON `songs` (`folderName`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_lastPlayedAt` ON `songs` (`lastPlayedAt`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_playCount` ON `songs` (`playCount`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_dateAddedSec` ON `songs` (`dateAddedSec`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_isTrashed` ON `songs` (`isTrashed`)")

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
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_trackUri` ON `playlist_tracks` (`trackUri`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_playlistId_position` ON `playlist_tracks` (`playlistId`, `position`)")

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
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_records_savedUri` ON `download_records` (`savedUri`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `play_events` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`songId` TEXT NOT NULL, " +
                "`playedAt` INTEGER NOT NULL, " +
                "`listenedMs` INTEGER NOT NULL, " +
                "`source` TEXT NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_play_events_songId` ON `play_events` (`songId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_play_events_playedAt` ON `play_events` (`playedAt`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `hidden_tracks` (" +
                "`trackUri` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, " +
                "`artist` TEXT NOT NULL, " +
                "`album` TEXT NOT NULL, " +
                "`hiddenAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`trackUri`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_hidden_tracks_trackUri` ON `hidden_tracks` (`trackUri`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_hidden_tracks_hiddenAt` ON `hidden_tracks` (`hiddenAt`)")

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
}
