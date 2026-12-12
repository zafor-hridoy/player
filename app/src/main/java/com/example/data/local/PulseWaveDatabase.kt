package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.canonicalTrackUri
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory

@Database(
    entities = [
        SongEntity::class,
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        FavoriteTrackEntity::class,
        EqPresetEntity::class,
        ImportedTrackEntity::class,
        DownloadRecordEntity::class,
        PlayEventEntity::class,
        HiddenTrackEntity::class,
        SearchIndexEntity::class,
        SearchIndexFtsEntity::class
    ],
    version = 11,
    exportSchema = false
)
abstract class PulseWaveDatabase : RoomDatabase() {
    abstract fun musicDao(): MusicDao

    companion object {
        private const val PRIMARY_URI_PREFIX = "content://media/external_primary/"
        private const val CANONICAL_URI_PREFIX = "content://media/external/"
        private const val PRIMARY_URI_PREFIX_LEN = PRIMARY_URI_PREFIX.length
        private const val PRIMARY_URI_SUBSTR_START = PRIMARY_URI_PREFIX_LEN + 1

        @Volatile
        private var INSTANCE: PulseWaveDatabase? = null

        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `play_history` (" +
                        "`trackUri` TEXT NOT NULL, " +
                        "`playCount` INTEGER NOT NULL, " +
                        "`lastPlayedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`trackUri`))"
                )
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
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
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_search_index_trackUri` ON `search_index` (`trackUri`)"
                )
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

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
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
                        "PRIMARY KEY(`contentUri`))"
                )
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `play_events` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`songId` TEXT NOT NULL, " +
                        "`playedAt` INTEGER NOT NULL, " +
                        "`listenedMs` INTEGER NOT NULL, " +
                        "`source` TEXT NOT NULL)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_play_events_songId` ON `play_events` (`songId`)"
                )
                db.execSQL("ALTER TABLE `songs` ADD COLUMN `playCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `songs` ADD COLUMN `lastPlayedAt` INTEGER NOT NULL DEFAULT 0")

                val hasLegacyPlayHistory = db.query(
                    "SELECT 1 FROM sqlite_master WHERE type='table' AND name='play_history'"
                ).use { it.moveToFirst() }
                if (hasLegacyPlayHistory) {
                    db.execSQL(
                        "UPDATE `songs` SET " +
                            "`playCount` = COALESCE((SELECT `playCount` FROM `play_history` WHERE `trackUri` = `songs`.`contentUri`), 0), " +
                            "`lastPlayedAt` = COALESCE((SELECT `lastPlayedAt` FROM `play_history` WHERE `trackUri` = `songs`.`contentUri`), 0)"
                    )
                }

                db.execSQL(
                    "UPDATE `songs` SET " +
                        "`playCount` = (SELECT COUNT(*) FROM `play_events` WHERE `songId` = `songs`.`contentUri`), " +
                        "`lastPlayedAt` = COALESCE((SELECT MAX(`playedAt`) FROM `play_events` WHERE `songId` = `songs`.`contentUri`), 0) " +
                        "WHERE EXISTS (SELECT 1 FROM `play_events` WHERE `songId` = `songs`.`contentUri`)"
                )
                db.execSQL("DROP TABLE IF EXISTS `play_history`")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `songs` ADD COLUMN `groupId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `songs` SET `groupId` = `contentUri` WHERE `groupId` = ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_groupId` ON `songs` (`groupId`)")
            }
        }

        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `songs` ADD COLUMN `useOriginalTitle` INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_displayTitle` ON `songs` (`displayTitle`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_displayArtist` ON `songs` (`displayArtist`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_groupId` ON `songs` (`groupId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_folderName` ON `songs` (`folderName`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_lastPlayedAt` ON `songs` (`lastPlayedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_playCount` ON `songs` (`playCount`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_dateAddedSec` ON `songs` (`dateAddedSec`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_play_events_songId` ON `play_events` (`songId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_play_events_playedAt` ON `play_events` (`playedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_playlistId` ON `playlist_tracks` (`playlistId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_trackUri` ON `playlist_tracks` (`trackUri`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_playlistId_position` ON `playlist_tracks` (`playlistId`, `position`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_hidden_tracks_trackUri` ON `hidden_tracks` (`trackUri`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_hidden_tracks_hiddenAt` ON `hidden_tracks` (`hiddenAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_records_savedUri` ON `download_records` (`savedUri`)")
            }
        }

        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `songs` ADD COLUMN `swapTitleArtist` INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `songs` ADD COLUMN `isTrashed` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `songs` ADD COLUMN `displayName` TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_isTrashed` ON `songs` (`isTrashed`)")
            }
        }

        /**
         * Additive, lossless URI canonicalisation migration (runs inside Room's single migration
         * transaction). Rewrites every leading `content://media/external_primary/` URI across all
         * library tables to `content://media/external/` while preserving every play event,
         * summing play counts on merged duplicate rows, preserving non-blank metadata, keeping
         * `isTrashed = 0` if either row is active, and keeping all playlists and entries intact.
         */
        internal val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val trackedTables = listOf(
                    "songs",
                    "playlists",
                    "playlist_tracks",
                    "favorite_tracks",
                    "play_events",
                    "download_records",
                    "hidden_tracks",
                    "imported_tracks",
                    "search_index"
                )
                val beforeCounts = readTableCounts(db, trackedTables)
                val playCountSumBefore = readLongScalar(db, "SELECT COALESCE(SUM(`playCount`), 0) FROM `songs`")

                // 1. Canonicalise `songs` (merging duplicates when both external & external_primary exist)
                val mergedSongsCount = canonicalizeSongsTable(db)

                // 2. Canonicalise `play_events` (keep ALL events)
                db.execSQL(
                    "UPDATE `play_events` " +
                        "SET `songId` = '$CANONICAL_URI_PREFIX' || substr(`songId`, $PRIMARY_URI_SUBSTR_START) " +
                        "WHERE substr(`songId`, 1, $PRIMARY_URI_PREFIX_LEN) = '$PRIMARY_URI_PREFIX'"
                )

                // 3. Canonicalise `favorite_tracks` (keep one row per canonical URI, earliest addedAt)
                canonicalizeFavoriteTracksTable(db)

                // 4. Canonicalise `hidden_tracks` (keep one row per canonical URI, preserving non-blank metadata)
                canonicalizeHiddenTracksTable(db)

                // 5. Canonicalise `imported_tracks` (keep one row per canonical URI, preserving non-blank metadata)
                canonicalizeImportedTracksTable(db)

                // 6. Canonicalise `playlist_tracks` (keep all entries at their playlist/position without dropping any playlist)
                db.execSQL(
                    "UPDATE `playlist_tracks` " +
                        "SET `trackUri` = '$CANONICAL_URI_PREFIX' || substr(`trackUri`, $PRIMARY_URI_SUBSTR_START) " +
                        "WHERE substr(`trackUri`, 1, $PRIMARY_URI_PREFIX_LEN) = '$PRIMARY_URI_PREFIX'"
                )

                // 7. Canonicalise `download_records` (keep ALL records)
                db.execSQL(
                    "UPDATE `download_records` " +
                        "SET `savedUri` = '$CANONICAL_URI_PREFIX' || substr(`savedUri`, $PRIMARY_URI_SUBSTR_START) " +
                        "WHERE substr(`savedUri`, 1, $PRIMARY_URI_PREFIX_LEN) = '$PRIMARY_URI_PREFIX'"
                )

                // 8. Canonicalise `search_index` and rebuild `search_index_fts`
                val searchChanged = canonicalizeSearchIndexTable(db)
                if (searchChanged) {
                    val hasFts = db.query(
                        "SELECT 1 FROM sqlite_master WHERE type='table' AND name='search_index_fts'"
                    ).use { it.moveToFirst() }
                    if (hasFts) {
                        db.execSQL("INSERT INTO `search_index_fts`(`search_index_fts`) VALUES('rebuild')")
                    }
                }

                val afterCounts = readTableCounts(db, trackedTables)
                val playCountSumAfter = readLongScalar(db, "SELECT COALESCE(SUM(`playCount`), 0) FROM `songs`")

                val beforeSummary = beforeCounts.entries.joinToString(",") { "${it.key}=${it.value}" }
                val afterSummary = afterCounts.entries.joinToString(",") { "${it.key}=${it.value}" }
                AppDiagnosticsLog.log(
                    DiagCategory.METADATA,
                    "migration_10_11_complete mergedSongs=$mergedSongsCount " +
                        "playCountSumBefore=$playCountSumBefore playCountSumAfter=$playCountSumAfter " +
                        "before={$beforeSummary} after={$afterSummary}"
                )
            }
        }

        private data class MigrationSongRow(
            val contentUri: String,
            val mediaStoreId: Long,
            val rawTitle: String,
            val rawArtist: String,
            val displayTitle: String,
            val displayArtist: String,
            val album: String,
            val folderName: String,
            val mimeType: String,
            val durationMs: Long,
            val sizeBytes: Long,
            val albumArtUri: String?,
            val dateAddedSec: Long,
            val relativePath: String,
            val metadataVersion: Int,
            val playCount: Int,
            val lastPlayedAt: Long,
            val groupId: String,
            val useOriginalTitle: Int,
            val swapTitleArtist: Int,
            val isTrashed: Int,
            val displayName: String
        )

        private fun readSongRowByUri(db: SupportSQLiteDatabase, uri: String): MigrationSongRow? {
            db.query(
                "SELECT `contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, " +
                    "`album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, " +
                    "`dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`, " +
                    "`groupId`, `useOriginalTitle`, `swapTitleArtist`, `isTrashed`, `displayName` " +
                    "FROM `songs` WHERE `contentUri` = ?",
                arrayOf<Any>(uri)
            ).use { c ->
                if (!c.moveToFirst()) return null
                return MigrationSongRow(
                    contentUri = c.getString(0),
                    mediaStoreId = c.getLong(1),
                    rawTitle = c.getString(2),
                    rawArtist = c.getString(3),
                    displayTitle = c.getString(4),
                    displayArtist = c.getString(5),
                    album = c.getString(6),
                    folderName = c.getString(7),
                    mimeType = c.getString(8),
                    durationMs = c.getLong(9),
                    sizeBytes = c.getLong(10),
                    albumArtUri = if (c.isNull(11)) null else c.getString(11),
                    dateAddedSec = c.getLong(12),
                    relativePath = c.getString(13),
                    metadataVersion = c.getInt(14),
                    playCount = c.getInt(15),
                    lastPlayedAt = c.getLong(16),
                    groupId = c.getString(17),
                    useOriginalTitle = c.getInt(18),
                    swapTitleArtist = c.getInt(19),
                    isTrashed = c.getInt(20),
                    displayName = c.getString(21)
                )
            }
        }

        private fun canonicalizeSongsTable(db: SupportSQLiteDatabase): Int {
            val primaryRows = ArrayList<MigrationSongRow>()
            db.query(
                "SELECT `contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, " +
                    "`album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, " +
                    "`dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`, " +
                    "`groupId`, `useOriginalTitle`, `swapTitleArtist`, `isTrashed`, `displayName` " +
                    "FROM `songs` WHERE substr(`contentUri`, 1, $PRIMARY_URI_PREFIX_LEN) = '$PRIMARY_URI_PREFIX'"
            ).use { c ->
                while (c.moveToNext()) {
                    primaryRows.add(
                        MigrationSongRow(
                            contentUri = c.getString(0),
                            mediaStoreId = c.getLong(1),
                            rawTitle = c.getString(2),
                            rawArtist = c.getString(3),
                            displayTitle = c.getString(4),
                            displayArtist = c.getString(5),
                            album = c.getString(6),
                            folderName = c.getString(7),
                            mimeType = c.getString(8),
                            durationMs = c.getLong(9),
                            sizeBytes = c.getLong(10),
                            albumArtUri = if (c.isNull(11)) null else c.getString(11),
                            dateAddedSec = c.getLong(12),
                            relativePath = c.getString(13),
                            metadataVersion = c.getInt(14),
                            playCount = c.getInt(15),
                            lastPlayedAt = c.getLong(16),
                            groupId = c.getString(17),
                            useOriginalTitle = c.getInt(18),
                            swapTitleArtist = c.getInt(19),
                            isTrashed = c.getInt(20),
                            displayName = c.getString(21)
                        )
                    )
                }
            }

            var mergedCount = 0
            for (primaryRow in primaryRows) {
                val canonicalUri = canonicalTrackUri(primaryRow.contentUri)
                val existing = readSongRowByUri(db, canonicalUri)
                if (existing != null) {
                    mergedCount++
                    val mergedDateAdded = when {
                        existing.dateAddedSec > 0L && primaryRow.dateAddedSec > 0L ->
                            minOf(existing.dateAddedSec, primaryRow.dateAddedSec)
                        existing.dateAddedSec > 0L -> existing.dateAddedSec
                        else -> primaryRow.dateAddedSec
                    }
                    val mergedIsTrashed = if (existing.isTrashed == 0 || primaryRow.isTrashed == 0) 0 else 1
                    val mergedGroupId = canonicalTrackUri(
                        existing.groupId.ifBlank { primaryRow.groupId }.ifBlank { canonicalUri }
                    )
                    val mergedArtUri = existing.albumArtUri?.takeIf { it.isNotBlank() }
                        ?: primaryRow.albumArtUri?.takeIf { it.isNotBlank() }

                    db.execSQL(
                        "UPDATE `songs` SET " +
                            "`mediaStoreId` = ?, `rawTitle` = ?, `rawArtist` = ?, `displayTitle` = ?, `displayArtist` = ?, " +
                            "`album` = ?, `folderName` = ?, `mimeType` = ?, `durationMs` = ?, `sizeBytes` = ?, " +
                            "`albumArtUri` = ?, `dateAddedSec` = ?, `relativePath` = ?, `metadataVersion` = ?, " +
                            "`playCount` = ?, `lastPlayedAt` = ?, `groupId` = ?, `useOriginalTitle` = ?, " +
                            "`swapTitleArtist` = ?, `isTrashed` = ?, `displayName` = ? " +
                            "WHERE `contentUri` = ?",
                        arrayOf<Any?>(
                            if (existing.mediaStoreId > 0L) existing.mediaStoreId else primaryRow.mediaStoreId,
                            existing.rawTitle.ifBlank { primaryRow.rawTitle },
                            existing.rawArtist.ifBlank { primaryRow.rawArtist },
                            existing.displayTitle.ifBlank { primaryRow.displayTitle },
                            existing.displayArtist.ifBlank { primaryRow.displayArtist },
                            existing.album.ifBlank { primaryRow.album },
                            existing.folderName.ifBlank { primaryRow.folderName },
                            existing.mimeType.ifBlank { primaryRow.mimeType },
                            if (existing.durationMs > 0L) existing.durationMs else primaryRow.durationMs,
                            if (existing.sizeBytes > 0L) existing.sizeBytes else primaryRow.sizeBytes,
                            mergedArtUri,
                            mergedDateAdded,
                            existing.relativePath.ifBlank { primaryRow.relativePath },
                            maxOf(existing.metadataVersion, primaryRow.metadataVersion),
                            existing.playCount + primaryRow.playCount,
                            maxOf(existing.lastPlayedAt, primaryRow.lastPlayedAt),
                            mergedGroupId,
                            maxOf(existing.useOriginalTitle, primaryRow.useOriginalTitle),
                            maxOf(existing.swapTitleArtist, primaryRow.swapTitleArtist),
                            mergedIsTrashed,
                            existing.displayName.ifBlank { primaryRow.displayName },
                            canonicalUri
                        )
                    )
                    db.execSQL("DELETE FROM `songs` WHERE `contentUri` = ?", arrayOf<Any>(primaryRow.contentUri))
                } else {
                    val canonicalGroupId = canonicalTrackUri(primaryRow.groupId)
                    db.execSQL(
                        "UPDATE `songs` SET `contentUri` = ?, `groupId` = ? WHERE `contentUri` = ?",
                        arrayOf<Any>(canonicalUri, canonicalGroupId, primaryRow.contentUri)
                    )
                }
            }

            // Ensure any remaining groupId referencing external_primary is canonicalised as well
            db.execSQL(
                "UPDATE `songs` " +
                    "SET `groupId` = '$CANONICAL_URI_PREFIX' || substr(`groupId`, $PRIMARY_URI_SUBSTR_START) " +
                    "WHERE substr(`groupId`, 1, $PRIMARY_URI_PREFIX_LEN) = '$PRIMARY_URI_PREFIX'"
            )
            return mergedCount
        }

        private fun canonicalizeFavoriteTracksTable(db: SupportSQLiteDatabase) {
            val primaryFavs = ArrayList<Pair<String, Long>>()
            db.query(
                "SELECT `trackUri`, `addedAt` FROM `favorite_tracks` " +
                    "WHERE substr(`trackUri`, 1, $PRIMARY_URI_PREFIX_LEN) = '$PRIMARY_URI_PREFIX'"
            ).use { c ->
                while (c.moveToNext()) {
                    primaryFavs.add(c.getString(0) to c.getLong(1))
                }
            }
            for ((rawUri, addedAt) in primaryFavs) {
                val canonical = canonicalTrackUri(rawUri)
                val existingAddedAt: Long? = db.query(
                    "SELECT `addedAt` FROM `favorite_tracks` WHERE `trackUri` = ?",
                    arrayOf<Any>(canonical)
                ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }

                if (existingAddedAt != null) {
                    val earliest = when {
                        existingAddedAt > 0L && addedAt > 0L -> minOf(existingAddedAt, addedAt)
                        existingAddedAt > 0L -> existingAddedAt
                        else -> addedAt
                    }
                    db.execSQL(
                        "UPDATE `favorite_tracks` SET `addedAt` = ? WHERE `trackUri` = ?",
                        arrayOf<Any>(earliest, canonical)
                    )
                    db.execSQL("DELETE FROM `favorite_tracks` WHERE `trackUri` = ?", arrayOf<Any>(rawUri))
                } else {
                    db.execSQL(
                        "UPDATE `favorite_tracks` SET `trackUri` = ? WHERE `trackUri` = ?",
                        arrayOf<Any>(canonical, rawUri)
                    )
                }
            }
        }

        private data class MigrationHiddenRow(
            val trackUri: String,
            val title: String,
            val artist: String,
            val album: String,
            val hiddenAt: Long
        )

        private data class MigrationImportedRow(
            val trackUri: String,
            val title: String,
            val artist: String,
            val album: String,
            val folderName: String,
            val durationMs: Long,
            val sizeBytes: Long,
            val mimeType: String,
            val addedAt: Long
        )

        private data class MigrationSearchRow(
            val rowId: Long,
            val trackUri: String,
            val displayTitle: String,
            val displayArtist: String,
            val album: String,
            val folderName: String,
            val playlistNames: String,
            val normalizedTitle: String,
            val normalizedArtist: String,
            val normalizedAlbum: String,
            val normalizedFolder: String,
            val normalizedPlaylists: String
        )

        private fun canonicalizeHiddenTracksTable(db: SupportSQLiteDatabase) {
            val primaryHidden = ArrayList<MigrationHiddenRow>()
            db.query(
                "SELECT `trackUri`, `title`, `artist`, `album`, `hiddenAt` FROM `hidden_tracks` " +
                    "WHERE substr(`trackUri`, 1, $PRIMARY_URI_PREFIX_LEN) = '$PRIMARY_URI_PREFIX'"
            ).use { c ->
                while (c.moveToNext()) {
                    primaryHidden.add(
                        MigrationHiddenRow(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4))
                    )
                }
            }
            for (row in primaryHidden) {
                val canonical = canonicalTrackUri(row.trackUri)
                val existing: MigrationHiddenRow? = db.query(
                    "SELECT `trackUri`, `title`, `artist`, `album`, `hiddenAt` FROM `hidden_tracks` WHERE `trackUri` = ?",
                    arrayOf<Any>(canonical)
                ).use { c ->
                    if (c.moveToFirst()) {
                        MigrationHiddenRow(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4))
                    } else null
                }
                if (existing != null) {
                    val mergedHiddenAt = when {
                        existing.hiddenAt > 0L && row.hiddenAt > 0L -> minOf(existing.hiddenAt, row.hiddenAt)
                        existing.hiddenAt > 0L -> existing.hiddenAt
                        else -> row.hiddenAt
                    }
                    db.execSQL(
                        "UPDATE `hidden_tracks` SET `title` = ?, `artist` = ?, `album` = ?, `hiddenAt` = ? WHERE `trackUri` = ?",
                        arrayOf<Any>(
                            existing.title.ifBlank { row.title },
                            existing.artist.ifBlank { row.artist },
                            existing.album.ifBlank { row.album },
                            mergedHiddenAt,
                            canonical
                        )
                    )
                    db.execSQL("DELETE FROM `hidden_tracks` WHERE `trackUri` = ?", arrayOf<Any>(row.trackUri))
                } else {
                    db.execSQL(
                        "UPDATE `hidden_tracks` SET `trackUri` = ? WHERE `trackUri` = ?",
                        arrayOf<Any>(canonical, row.trackUri)
                    )
                }
            }
        }

        private fun canonicalizeImportedTracksTable(db: SupportSQLiteDatabase) {
            val primaryImported = ArrayList<MigrationImportedRow>()
            db.query(
                "SELECT `trackUri`, `title`, `artist`, `album`, `folderName`, `durationMs`, `sizeBytes`, `mimeType`, `addedAt` " +
                    "FROM `imported_tracks` WHERE substr(`trackUri`, 1, $PRIMARY_URI_PREFIX_LEN) = '$PRIMARY_URI_PREFIX'"
            ).use { c ->
                while (c.moveToNext()) {
                    primaryImported.add(
                        MigrationImportedRow(
                            c.getString(0), c.getString(1), c.getString(2), c.getString(3),
                            c.getString(4), c.getLong(5), c.getLong(6), c.getString(7), c.getLong(8)
                        )
                    )
                }
            }
            for (row in primaryImported) {
                val canonical = canonicalTrackUri(row.trackUri)
                val existing: MigrationImportedRow? = db.query(
                    "SELECT `trackUri`, `title`, `artist`, `album`, `folderName`, `durationMs`, `sizeBytes`, `mimeType`, `addedAt` " +
                        "FROM `imported_tracks` WHERE `trackUri` = ?",
                    arrayOf<Any>(canonical)
                ).use { c ->
                    if (c.moveToFirst()) {
                        MigrationImportedRow(
                            c.getString(0), c.getString(1), c.getString(2), c.getString(3),
                            c.getString(4), c.getLong(5), c.getLong(6), c.getString(7), c.getLong(8)
                        )
                    } else null
                }
                if (existing != null) {
                    val earliestAdded = when {
                        existing.addedAt > 0L && row.addedAt > 0L -> minOf(existing.addedAt, row.addedAt)
                        existing.addedAt > 0L -> existing.addedAt
                        else -> row.addedAt
                    }
                    db.execSQL(
                        "UPDATE `imported_tracks` SET `title` = ?, `artist` = ?, `album` = ?, `folderName` = ?, " +
                            "`durationMs` = ?, `sizeBytes` = ?, `mimeType` = ?, `addedAt` = ? WHERE `trackUri` = ?",
                        arrayOf<Any>(
                            existing.title.ifBlank { row.title },
                            existing.artist.ifBlank { row.artist },
                            existing.album.ifBlank { row.album },
                            existing.folderName.ifBlank { row.folderName },
                            if (existing.durationMs > 0L) existing.durationMs else row.durationMs,
                            if (existing.sizeBytes > 0L) existing.sizeBytes else row.sizeBytes,
                            existing.mimeType.ifBlank { row.mimeType },
                            earliestAdded,
                            canonical
                        )
                    )
                    db.execSQL("DELETE FROM `imported_tracks` WHERE `trackUri` = ?", arrayOf<Any>(row.trackUri))
                } else {
                    db.execSQL(
                        "UPDATE `imported_tracks` SET `trackUri` = ? WHERE `trackUri` = ?",
                        arrayOf<Any>(canonical, row.trackUri)
                    )
                }
            }
        }

        private fun canonicalizeSearchIndexTable(db: SupportSQLiteDatabase): Boolean {
            val primaryRows = ArrayList<MigrationSearchRow>()
            db.query(
                "SELECT `rowid`, `trackUri`, `displayTitle`, `displayArtist`, `album`, `folderName`, `playlistNames`, " +
                    "`normalizedTitle`, `normalizedArtist`, `normalizedAlbum`, `normalizedFolder`, `normalizedPlaylists` " +
                    "FROM `search_index` WHERE substr(`trackUri`, 1, $PRIMARY_URI_PREFIX_LEN) = '$PRIMARY_URI_PREFIX'"
            ).use { c ->
                while (c.moveToNext()) {
                    primaryRows.add(
                        MigrationSearchRow(
                            c.getLong(0), c.getString(1), c.getString(2), c.getString(3),
                            c.getString(4), c.getString(5), c.getString(6), c.getString(7),
                            c.getString(8), c.getString(9), c.getString(10), c.getString(11)
                        )
                    )
                }
            }
            if (primaryRows.isEmpty()) return false
            for (row in primaryRows) {
                val canonical = canonicalTrackUri(row.trackUri)
                val existing: MigrationSearchRow? = db.query(
                    "SELECT `rowid`, `trackUri`, `displayTitle`, `displayArtist`, `album`, `folderName`, `playlistNames`, " +
                        "`normalizedTitle`, `normalizedArtist`, `normalizedAlbum`, `normalizedFolder`, `normalizedPlaylists` " +
                        "FROM `search_index` WHERE `trackUri` = ?",
                    arrayOf<Any>(canonical)
                ).use { c ->
                    if (c.moveToFirst()) {
                        MigrationSearchRow(
                            c.getLong(0), c.getString(1), c.getString(2), c.getString(3),
                            c.getString(4), c.getString(5), c.getString(6), c.getString(7),
                            c.getString(8), c.getString(9), c.getString(10), c.getString(11)
                        )
                    } else null
                }
                if (existing != null) {
                    val mergedPlaylists = listOf(existing.playlistNames, row.playlistNames)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" ")
                    val mergedNormPlaylists = listOf(existing.normalizedPlaylists, row.normalizedPlaylists)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" ")
                    db.execSQL(
                        "UPDATE `search_index` SET `displayTitle` = ?, `displayArtist` = ?, `album` = ?, `folderName` = ?, " +
                            "`playlistNames` = ?, `normalizedTitle` = ?, `normalizedArtist` = ?, `normalizedAlbum` = ?, " +
                            "`normalizedFolder` = ?, `normalizedPlaylists` = ? WHERE `rowid` = ?",
                        arrayOf<Any>(
                            existing.displayTitle.ifBlank { row.displayTitle },
                            existing.displayArtist.ifBlank { row.displayArtist },
                            existing.album.ifBlank { row.album },
                            existing.folderName.ifBlank { row.folderName },
                            mergedPlaylists,
                            existing.normalizedTitle.ifBlank { row.normalizedTitle },
                            existing.normalizedArtist.ifBlank { row.normalizedArtist },
                            existing.normalizedAlbum.ifBlank { row.normalizedAlbum },
                            existing.normalizedFolder.ifBlank { row.normalizedFolder },
                            mergedNormPlaylists,
                            existing.rowId
                        )
                    )
                    db.execSQL("DELETE FROM `search_index` WHERE `rowid` = ?", arrayOf<Any>(row.rowId))
                } else {
                    db.execSQL(
                        "UPDATE `search_index` SET `trackUri` = ? WHERE `rowid` = ?",
                        arrayOf<Any>(canonical, row.rowId)
                    )
                }
            }
            return true
        }

        private fun readTableCounts(db: SupportSQLiteDatabase, tables: List<String>): Map<String, Long> {
            val out = LinkedHashMap<String, Long>(tables.size)
            for (table in tables) {
                out[table] = readLongScalar(db, "SELECT COUNT(*) FROM `$table`")
            }
            return out
        }

        private fun readLongScalar(db: SupportSQLiteDatabase, sql: String): Long {
            return db.query(sql).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11
        )

        fun getInstance(context: Context): PulseWaveDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appContext = context.applicationContext
                    LibraryBackupManager.backupBeforeUpgradeIfNeeded(
                        context = appContext,
                        dbName = LibraryBackupManager.DEFAULT_DB_NAME
                    )
                    Room.databaseBuilder(
                        appContext,
                        PulseWaveDatabase::class.java,
                        LibraryBackupManager.DEFAULT_DB_NAME
                    )
                        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                        .addMigrations(
                            MIGRATION_4_5,
                            MIGRATION_5_6,
                            MIGRATION_6_7,
                            MIGRATION_7_8,
                            MIGRATION_8_9,
                            MIGRATION_9_10,
                            MIGRATION_10_11
                        )
                        .build()
                        .also { INSTANCE = it }
                }
            }
        }

        fun closeAndResetInstance() {
            synchronized(this) {
                runCatching { INSTANCE?.close() }
                INSTANCE = null
            }
        }
    }
}
