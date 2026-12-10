package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = 9,
    exportSchema = false
)
abstract class PulseWaveDatabase : RoomDatabase() {
    abstract fun musicDao(): MusicDao

    companion object {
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

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9
        )

        fun getInstance(context: Context): PulseWaveDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PulseWaveDatabase::class.java,
                    "pulsewave_db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
