package com.example.data.media

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PulseWaveDatabase
import com.example.data.local.SongEntity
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
class TitleArtistOrderTest {

    @Test
    fun `decides artist and title order using exact priority rules and no-separator known artist splitting`() {
        // 1. Known artist on left side
        val knownLeft = TrackMetadataParser.parse(
            rawTitle = "Murtaza Qizilbash - Hum.mp3",
            knownArtists = setOf("Murtaza Qizilbash")
        )
        assertEquals("Hum", knownLeft.title)
        assertEquals("Murtaza Qizilbash", knownLeft.artist)

        // Also works when known artist is on right side and ignoring & / , spacing
        val knownRightSpacing = TrackMetadataParser.parse(
            rawTitle = "Khasara - Abdul Hannan&Samar Jafri.mp3",
            knownArtists = setOf("Abdul Hannan & Samar Jafri")
        )
        assertEquals("Khasara", knownRightSpacing.title)
        assertEquals("Abdul Hannan&Samar Jafri", knownRightSpacing.artist)

        // 2. Collab marker ("&") identifies right side as artist
        val collabRight = TrackMetadataParser.parse(
            rawTitle = "Khasara – Abdul Hannan & Samar Jafri.mp3"
        )
        assertEquals("Khasara", collabRight.title)
        assertEquals("Abdul Hannan & Samar Jafri", collabRight.artist)

        // 3. No known artist and no hints -> default "Artist – Title" (left = artist, right = title)
        val defaultArtistTitle = TrackMetadataParser.parse(
            rawTitle = "Arijit Singh - Kesariya.mp3"
        )
        assertEquals("Kesariya", defaultArtistTitle.title)
        assertEquals("Arijit Singh", defaultArtistTitle.artist)

        // 4. No separator with known library artist prefix -> splits artist off
        val noSepKnownPrefix = TrackMetadataParser.parse(
            rawTitle = "Murtaza Qizilbash Hum (Official Audio).mp3",
            knownArtists = setOf("Murtaza Qizilbash")
        )
        assertEquals("Hum", noSepKnownPrefix.title)
        assertEquals("Murtaza Qizilbash", noSepKnownPrefix.artist)

        // 5. Real ID3/MediaStore tags preserved directly
        val tagged = TrackMetadataParser.parse(
            rawTitle = "Skin",
            rawArtist = "Flume"
        )
        assertEquals("Skin", tagged.title)
        assertEquals("Flume", tagged.artist)

        // Channel suffix rule (d)
        val channelSuffix = TrackMetadataParser.parse(
            rawTitle = "Blinding Lights - TheWeekndVEVO.mp3"
        )
        assertEquals("Blinding Lights", channelSuffix.title)
        assertEquals("TheWeekndVEVO", channelSuffix.artist)

        // 6. swapTitleArtist flag exchanges title and artist
        val swapped = TrackMetadataParser.parse(
            rawTitle = "Arijit Singh - Kesariya.mp3",
            swapTitleArtist = true
        )
        assertEquals("Arijit Singh", swapped.title)
        assertEquals("Kesariya", swapped.artist)

        val swappedTagged = TrackMetadataParser.parse(
            rawTitle = "Skin",
            rawArtist = "Flume",
            swapTitleArtist = true
        )
        assertEquals("Flume", swappedTagged.title)
        assertEquals("Skin", swappedTagged.artist)
    }

    @Test
    fun `swapTitleArtist persists via real Room migration 8 to 9 and survives backfill and rescan`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Verify real SQLite MIGRATION_8_9 adds swapTitleArtist without data loss
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : SupportSQLiteOpenHelper.Callback(9) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        helper.use { openHelper ->
            val db = openHelper.writableDatabase
            PulseWaveDatabase.MIGRATION_3_4.migrate(db)
            PulseWaveDatabase.MIGRATION_4_5.migrate(db)
            PulseWaveDatabase.MIGRATION_5_6.migrate(db)
            PulseWaveDatabase.MIGRATION_6_7.migrate(db)
            db.execSQL(
                "INSERT INTO `songs` (`contentUri`, `mediaStoreId`, `rawTitle`, `rawArtist`, `displayTitle`, `displayArtist`, `album`, `folderName`, `mimeType`, `durationMs`, `sizeBytes`, `albumArtUri`, `dateAddedSec`, `relativePath`, `metadataVersion`, `playCount`, `lastPlayedAt`, `groupId`, `useOriginalTitle`) " +
                    "VALUES ('content://media/external/audio/media/801', 801, 'Arijit Singh - Kesariya.mp3', '<unknown>', 'Arijit Singh', 'Kesariya', 'Album', 'Music', 'audio/mpeg', 220000, 5000000, NULL, 1700000000, 'Music/', 3, 2, 1700002000, 'content://media/external/audio/media/801', 0)"
            )
            PulseWaveDatabase.MIGRATION_8_9.migrate(db)

            val cols = mutableSetOf<String>()
            db.query("PRAGMA table_info(`songs`)").use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    cols.add(cursor.getString(nameIdx))
                }
            }
            assertTrue("Expected swapTitleArtist column after MIGRATION_8_9", "swapTitleArtist" in cols)
            db.query("SELECT `swapTitleArtist`, `playCount` FROM `songs` WHERE `contentUri` = 'content://media/external/audio/media/801'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
                assertEquals(2, cursor.getInt(1))
            }
        }

        val roomDb = Room.inMemoryDatabaseBuilder(context, PulseWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = roomDb.musicDao()
            val uri = "content://media/external/audio/media/901"
            val repo = MusicRepository(dao, MediaStoreScanner(context))

            dao.upsertSong(
                SongEntity(
                    contentUri = uri,
                    mediaStoreId = 901L,
                    rawTitle = "Kesariya - Arijit Singh.mp3",
                    rawArtist = "<unknown>",
                    displayTitle = "Arijit Singh",
                    displayArtist = "Kesariya",
                    album = "Brahmastra",
                    folderName = "Music",
                    mimeType = "audio/mpeg",
                    durationMs = 260_000L,
                    sizeBytes = 6_000_000L,
                    albumArtUri = null,
                    dateAddedSec = 1_700_000_000L,
                    relativePath = "Music/",
                    metadataVersion = 3,
                    groupId = uri
                )
            )

            // User swaps title and artist -> exchanges them to "Kesariya" / "Arijit Singh"
            val swapped = repo.setSwapTitleArtist(uri, swapTitleArtist = true)
            assertEquals(true, swapped?.swapTitleArtist)
            assertEquals("Kesariya", swapped?.displayTitle)
            assertEquals("Arijit Singh", swapped?.displayArtist)

            // Backfill must preserve swapTitleArtist and keep "Kesariya" / "Arijit Singh"
            repo.backfillSongMetadata()
            val afterBackfill = dao.observeSongs().first().single()
            assertTrue(afterBackfill.swapTitleArtist)
            assertEquals("Kesariya", afterBackfill.displayTitle)
            assertEquals("Arijit Singh", afterBackfill.displayArtist)
            assertEquals(TrackMetadataParser.METADATA_VERSION, afterBackfill.metadataVersion)

            // Rescan must also preserve swapTitleArtist
            repo.syncScannedSongs(
                songs = listOf(
                    SongEntity(
                        contentUri = uri,
                        mediaStoreId = 901L,
                        rawTitle = "Kesariya - Arijit Singh.mp3",
                        rawArtist = "<unknown>",
                        displayTitle = "Arijit Singh",
                        displayArtist = "Kesariya",
                        album = "Brahmastra",
                        folderName = "Music",
                        mimeType = "audio/mpeg",
                        durationMs = 260_000L,
                        sizeBytes = 6_000_000L,
                        albumArtUri = null,
                        dateAddedSec = 1_700_000_000L,
                        relativePath = "Music/",
                        metadataVersion = TrackMetadataParser.METADATA_VERSION,
                        groupId = uri,
                        swapTitleArtist = false
                    )
                ),
                hasAudioPermission = true
            )
            val afterRescan = dao.observeSongs().first().single()
            assertTrue(afterRescan.swapTitleArtist)
            assertEquals("Kesariya", afterRescan.displayTitle)
            assertEquals("Arijit Singh", afterRescan.displayArtist)

            // Tapping again undoes swap
            val undone = repo.setSwapTitleArtist(uri, swapTitleArtist = false)
            assertFalse(undone?.swapTitleArtist == true)
            assertEquals("Arijit Singh", undone?.displayTitle)
            assertEquals("Kesariya", undone?.displayArtist)
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun `parses pipe separated titles, filler segments, and learned multi-artist prefixes`() {
        // 1. Pipe-separated with trailing Official Audio filler
        val pipeAudio = TrackMetadataParser.parse(
            rawTitle = "Murtaza Qizilbash | Tum | Official Audio"
        )
        assertEquals("Tum", pipeAudio.title)
        assertEquals("Murtaza Qizilbash", pipeAudio.artist)

        // 2. No separator with known multi-artist library string -> learns 2+ word artist prefix
        val knownMulti = TrackMetadataParser.collectKnownArtists(
            items = listOf("Some Track" to "Murtaza Qizilbash Samar Jafri")
        )
        val noSepPrefix = TrackMetadataParser.parse(
            rawTitle = "Murtaza Qizilbash Hum Official Audio.mp3",
            knownArtists = knownMulti
        )
        assertEquals("Hum", noSepPrefix.title)
        assertEquals("Murtaza Qizilbash", noSepPrefix.artist)

        // 3. En-dash with collab "&" on right -> right is artist, left is title
        val collabEnDash = TrackMetadataParser.parse(
            rawTitle = "Khasara – Abdul Hannan & Samar Jafri.mp3"
        )
        assertEquals("Khasara", collabEnDash.title)
        assertEquals("Abdul Hannan & Samar Jafri", collabEnDash.artist)

        // 4. Pipe-separated with collab "&" and Lyrical Video filler segment
        val pipeCollabFiller = TrackMetadataParser.parse(
            rawTitle = "Song | Artist A & Artist B | Lyrical Video"
        )
        assertEquals("Song", pipeCollabFiller.title)
        assertEquals("Artist A & Artist B", pipeCollabFiller.artist)

        // 5. Learned individual artists from multi-artist strings (& / , / feat.)
        val learnedIndividuals = TrackMetadataParser.collectKnownArtists(
            items = listOf(
                "Khasara" to "Abdul Hannan & Samar Jafri",
                "Baarishein" to "Atif Aslam feat. Aima Baig"
            )
        )
        val learnedMatch = TrackMetadataParser.parse(
            rawTitle = "Bikhra - Abdul Hannan.mp3",
            knownArtists = learnedIndividuals
        )
        assertEquals("Bikhra", learnedMatch.title)
        assertEquals("Abdul Hannan", learnedMatch.artist)

        // 6. Three+ non-filler segments where first known-artist segment is artist and next is title
        val threeSegments = TrackMetadataParser.parse(
            rawTitle = "Coke Studio | Atif Aslam | Tajdar-e-Haram | HD",
            knownArtists = learnedIndividuals
        )
        assertEquals("Tajdar-e-Haram", threeSegments.title)
        assertEquals("Atif Aslam", threeSegments.artist)
    }
}

