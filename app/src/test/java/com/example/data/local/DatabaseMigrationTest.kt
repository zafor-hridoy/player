package com.example.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.media.MediaStoreScanner
import com.example.data.media.MusicRepository
import com.example.data.media.TrackMetadataParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DatabaseMigrationTest {

    private fun resolveMainJavaDir(): File {
        val candidates = listOf(File("app/src/main/java"), File("src/main/java"))
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("Could not locate main/java from ${File(".").absolutePath}")
    }

    @Test
    fun `database never uses fallbackToDestructiveMigration and executes v1 to v4 migrations cleanly`() {
        val dbSource = File(resolveMainJavaDir(), "com/example/data/local/PulseWaveDatabase.kt").readText()
        assertFalse(dbSource.contains("fallbackToDestructiveMigration"))
        assertTrue(dbSource.contains("addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)"))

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
            val db = it.writableDatabase
            PulseWaveDatabase.MIGRATION_1_2.migrate(db)
            PulseWaveDatabase.MIGRATION_2_3.migrate(db)
            PulseWaveDatabase.MIGRATION_3_4.migrate(db)

            val songColumns = mutableSetOf<String>()
            db.query("PRAGMA table_info(`songs`)").use { cursor ->
                val nameCol = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    songColumns.add(cursor.getString(nameCol))
                }
            }
            assertTrue(
                songColumns.containsAll(
                    listOf("contentUri", "rawTitle", "rawArtist", "displayTitle", "displayArtist", "metadataVersion")
                )
            )

            val searchColumns = mutableSetOf<String>()
            db.query("PRAGMA table_info(`search_index`)").use { cursor ->
                val nameCol = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    searchColumns.add(cursor.getString(nameCol))
                }
            }
            assertTrue(searchColumns.containsAll(listOf("trackUri", "displayTitle", "displayArtist")))
        }
    }

    @Test
    fun `backfillSongMetadata cleans old Unknown Artist and raw titles in Room`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PulseWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.musicDao()
            dao.upsertSong(
                SongEntity(
                    contentUri = "content://media/10",
                    mediaStoreId = 10L,
                    rawTitle = "y2mate.com - 01 - Ocean Drive (Official Video) [HD].mp3",
                    rawArtist = "<unknown>",
                    displayTitle = "y2mate.com - 01 - Ocean Drive (Official Video) [HD].mp3",
                    displayArtist = "Unknown Artist",
                    album = "Downloads",
                    folderName = "Download",
                    mimeType = "audio/mpeg",
                    durationMs = 200_000L,
                    sizeBytes = 4_000_000L,
                    albumArtUri = null,
                    dateAddedSec = 1000L,
                    relativePath = "Download/",
                    metadataVersion = 0
                )
            )

            val repo = MusicRepository(dao, MediaStoreScanner(context))
            repo.backfillSongMetadata()

            val updated = dao.observeSongs().first().single()
            assertEquals("Ocean Drive", updated.displayTitle)
            assertEquals("Unknown artist", updated.displayArtist)
            assertEquals(TrackMetadataParser.METADATA_VERSION, updated.metadataVersion)
        } finally {
            db.close()
        }
    }

    @Test
    fun `migration 5 to 6 adds indexed groupId column to songs without data loss`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        helper.use {
            val db = it.writableDatabase
            PulseWaveDatabase.MIGRATION_3_4.migrate(db)
            PulseWaveDatabase.MIGRATION_4_5.migrate(db)
            db.execSQL(
                "INSERT INTO `songs` (`contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, `album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, `dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`) " +
                    "VALUES ('content://media/external/audio/media/99', 99, 'Song', 'Artist', 'Song', 'Artist', 'Album', 'Music', 'audio/mpeg', 180000, 5000000, NULL, 1700000000, 'Music', 2, 4, 1700001000)"
            )
            PulseWaveDatabase.MIGRATION_5_6.migrate(db)

            val songColumns = mutableSetOf<String>()
            db.query("PRAGMA table_info(`songs`)").use { cursor ->
                val nameCol = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    songColumns.add(cursor.getString(nameCol))
                }
            }
            assertTrue(songColumns.contains("groupId"))

            val indexes = mutableSetOf<String>()
            db.query("PRAGMA index_list(`songs`)").use { cursor ->
                val nameCol = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    indexes.add(cursor.getString(nameCol))
                }
            }
            assertTrue(indexes.contains("index_songs_groupId"))

            db.query("SELECT `groupId`, `playCount` FROM `songs` WHERE `contentUri` = 'content://media/external/audio/media/99'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("content://media/external/audio/media/99", cursor.getString(0))
                assertEquals(4, cursor.getInt(1))
            }
        }
    }
}
