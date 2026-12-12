package com.example.data.media

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PulseWaveDatabase
import com.example.data.local.SongEntity
import com.example.data.model.AudioTrack
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DuplicateGroupingTest {

    private lateinit var db: PulseWaveDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PulseWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun track(
        id: Long,
        uri: String = "content://media/external/audio/media/$id",
        title: String = "Midnight City",
        artist: String = "M83",
        durationMs: Long = 243_000L,
        sizeBytes: Long = 8_000_000L,
        folderName: String = "Music",
        relativePath: String = "Music",
        dateAddedSec: Long = 1_700_000_000L,
        bitrateKbps: Int = 0
    ): AudioTrack = AudioTrack(
        id = id,
        contentUri = uri,
        title = title,
        artist = artist,
        album = "Hurry Up, We're Dreaming",
        folderName = folderName,
        mimeType = "audio/mpeg",
        durationMs = durationMs,
        sizeBytes = sizeBytes,
        albumArtUri = null,
        dateAddedSec = dateAddedSec,
        relativePath = relativePath,
        displayTitle = title,
        displayArtist = artist,
        bitrateKbps = bitrateKbps
    )

    @Test
    fun exactCopy_identicalSizeAndDurationWithinHalfSecond_groupsTogether() {
        val copyA = track(
            id = 1L,
            title = "Track_01_Final",
            artist = "Unknown Artist",
            sizeBytes = 9_437_184L,
            durationMs = 210_000L
        )
        val copyB = track(
            id = 2L,
            title = "Different File Name",
            artist = "Other Tag",
            sizeBytes = 9_437_184L,
            durationMs = 210_450L // +0.45s (<= 0.5s tolerance)
        )
        val sameAudioFingerprint: (AudioTrack) -> String? = { "sha256_identical_audio_payload" }

        val assigned = DuplicateSongGrouper.assignGroupIds(
            tracks = listOf(copyA, copyB),
            audioFingerprintProvider = sameAudioFingerprint
        )
        assertEquals(assigned[0].groupId, assigned[1].groupId)

        val groups = DuplicateSongGrouper.groupTracks(
            tracks = listOf(copyA, copyB),
            audioFingerprintProvider = sameAudioFingerprint
        )
        assertEquals(1, groups.size)
        assertEquals(2, groups.first().copies.size)
    }

    @Test
    fun likelyCopy_sameNormalizedTitleArtistWith0_8sDifference_groupsTogether() {
        val copyA = track(
            id = 10L,
            title = "Nights - Frank Ocean",
            artist = "Frank Ocean",
            sizeBytes = 12_500_000L,
            durationMs = 307_000L
        ).copy(displayTitle = "Nights", displayArtist = "Frank Ocean")

        val copyB = track(
            id = 11L,
            title = "nights",
            artist = "FRANK  OCEAN!",
            sizeBytes = 6_200_000L, // different size/bitrate
            durationMs = 307_800L // +0.8s (<= 1.0s tolerance)
        ).copy(displayTitle = "nights", displayArtist = "FRANK  OCEAN!")

        val groups = DuplicateSongGrouper.groupTracks(listOf(copyA, copyB))
        assertEquals(1, groups.size)
        assertEquals(2, groups.first().copies.size)
    }

    @Test
    fun sameTitleArtistWith5sDifference_doesNotGroup() {
        val studioVersion = track(
            id = 20L,
            title = "Starlight",
            artist = "Muse",
            sizeBytes = 8_100_000L,
            durationMs = 240_000L
        )
        val radioEdit = track(
            id = 21L,
            title = "Starlight",
            artist = "Muse",
            sizeBytes = 7_500_000L,
            durationMs = 245_000L // 5.0s difference (> 1.0s tolerance)
        )

        val assigned = DuplicateSongGrouper.assignGroupIds(listOf(studioVersion, radioEdit))
        assertNotEquals(assigned[0].groupId, assigned[1].groupId)

        val groups = DuplicateSongGrouper.groupTracks(listOf(studioVersion, radioEdit))
        assertEquals(2, groups.size)
    }

    @Test
    fun primarySelection_followsBitrateThenFolderThenNewestExistingCopy() {
        // 1. Highest bitrate wins over folder and age
        val lowBitrateMusicOld = track(
            id = 101L,
            title = "Pyramid Song",
            artist = "Radiohead",
            durationMs = 289_000L,
            sizeBytes = 4_624_000L, // ~128 kbps
            folderName = "Music",
            relativePath = "Music/Radiohead",
            dateAddedSec = 1_600_000_000L,
            bitrateKbps = 128
        )
        val highBitrateOtherNew = track(
            id = 102L,
            title = "Pyramid Song",
            artist = "Radiohead",
            durationMs = 289_000L,
            sizeBytes = 11_560_000L, // ~320 kbps
            folderName = "Archive",
            relativePath = "Archive/Audio",
            dateAddedSec = 1_700_000_000L,
            bitrateKbps = 320
        )
        val groupBitrate = DuplicateSongGrouper.groupTracks(listOf(lowBitrateMusicOld, highBitrateOtherNew)).single()
        assertEquals(highBitrateOtherNew.contentUri, groupBitrate.primary.contentUri)

        // 2. Tie on bitrate -> Music/ beats Download/ beats other folders
        val inOtherFolder = track(
            id = 201L,
            title = "Everything In Its Right Place",
            artist = "Radiohead",
            durationMs = 251_000L,
            sizeBytes = 10_040_000L,
            folderName = "Backups",
            relativePath = "Backups/Songs",
            dateAddedSec = 1_500_000_000L,
            bitrateKbps = 320
        )
        val inDownloadFolder = track(
            id = 202L,
            title = "Everything In Its Right Place",
            artist = "Radiohead",
            durationMs = 251_000L,
            sizeBytes = 10_040_000L,
            folderName = "Download",
            relativePath = "Download",
            dateAddedSec = 1_600_000_000L,
            bitrateKbps = 320
        )
        val inMusicFolder = track(
            id = 203L,
            title = "Everything In Its Right Place",
            artist = "Radiohead",
            durationMs = 251_000L,
            sizeBytes = 10_040_000L,
            folderName = "Music",
            relativePath = "Music/Kid A",
            dateAddedSec = 1_700_000_000L,
            bitrateKbps = 320
        )

        val groupMusicVsDownload = DuplicateSongGrouper.groupTracks(
            listOf(inOtherFolder, inDownloadFolder, inMusicFolder)
        ).single()
        assertEquals(inMusicFolder.contentUri, groupMusicVsDownload.primary.contentUri)

        val groupDownloadVsOther = DuplicateSongGrouper.groupTracks(
            listOf(inOtherFolder, inDownloadFolder)
        ).single()
        assertEquals(inDownloadFolder.contentUri, groupDownloadVsOther.primary.contentUri)

        // 3. Tie on bitrate and folder -> newest existing file (largest dateAddedSec) wins
        val newerInMusic = track(
            id = 301L,
            title = " Idioteque ",
            artist = "Radiohead",
            durationMs = 309_000L,
            sizeBytes = 12_360_000L,
            folderName = "Music",
            relativePath = "Music",
            dateAddedSec = 1_710_000_000L,
            bitrateKbps = 320
        )
        val olderInMusic = track(
            id = 302L,
            title = "Idioteque",
            artist = "Radiohead",
            durationMs = 309_000L,
            sizeBytes = 12_360_000L,
            folderName = "Music",
            relativePath = "Music",
            dateAddedSec = 1_650_000_000L,
            bitrateKbps = 320
        )

        val groupAge = DuplicateSongGrouper.groupTracks(listOf(newerInMusic, olderInMusic)).single()
        assertEquals(newerInMusic.contentUri, groupAge.primary.contentUri)
    }

    @Test
    fun groupTracks_excludesTrashedAndMissingFiles_andNeverHidesSingleExistingCopy() {
        val trashedOld = track(
            id = 601L,
            uri = "content://media/external/audio/media/601",
            title = "Reckoner",
            artist = "Radiohead",
            dateAddedSec = 1_600_000_000L
        )
        val nonExistentFile = track(
            id = 602L,
            uri = "file:///nonexistent/encorde_missing_602.mp3",
            title = "Reckoner",
            artist = "Radiohead",
            dateAddedSec = 1_650_000_000L
        )
        val singleLive = track(
            id = 603L,
            uri = "content://media/external_primary/audio/media/603",
            title = "Reckoner",
            artist = "Radiohead",
            dateAddedSec = 1_710_000_000L
        )

        val groups = DuplicateSongGrouper.groupTracks(
            tracks = listOf(trashedOld, nonExistentFile, singleLive),
            trashedUris = setOf("content://media/external_primary/audio/media/601")
        )
        assertEquals(1, groups.size)
        val group = groups.single()
        assertEquals("content://media/external_primary/audio/media/603", group.primary.contentUri)
        assertEquals(1, group.copies.size)
    }

    @Test
    fun playingSecondaryCopy_incrementsGroupPlayCount() = runBlocking {
        val dao = db.musicDao()
        val primaryTrack = track(
            id = 401L,
            title = "Teardrop",
            artist = "Massive Attack",
            durationMs = 330_000L,
            sizeBytes = 13_200_000L,
            folderName = "Music",
            relativePath = "Music",
            bitrateKbps = 320
        )
        val secondaryTrack = track(
            id = 402L,
            title = "Teardrop",
            artist = "Massive Attack",
            durationMs = 330_400L,
            sizeBytes = 7_920_000L,
            folderName = "Download",
            relativePath = "Download",
            bitrateKbps = 192
        )

        val entities = DuplicateSongGrouper.assignSongEntityGroupIds(
            listOf(primaryTrack, secondaryTrack).map { t ->
                SongEntity(
                    contentUri = t.contentUri,
                    mediaStoreId = t.id,
                    rawTitle = t.title,
                    rawArtist = t.artist,
                    displayTitle = t.displayTitle,
                    displayArtist = t.displayArtist,
                    album = t.album,
                    folderName = t.folderName,
                    mimeType = t.mimeType,
                    durationMs = t.durationMs,
                    sizeBytes = t.sizeBytes,
                    albumArtUri = null,
                    dateAddedSec = t.dateAddedSec,
                    relativePath = t.relativePath
                )
            }
        )
        dao.upsertSongsPreservingStats(entities)
        val sharedGroupId = entities.first().groupId
        assertTrue(sharedGroupId.isNotBlank())
        assertEquals(sharedGroupId, entities[1].groupId)

        // Play primary once and secondary twice
        dao.recordPlay(primaryTrack.contentUri, playedAtMs = 1_000L, listenedMs = 60_000L, source = "Songs")
        dao.recordPlay(secondaryTrack.contentUri, playedAtMs = 2_000L, listenedMs = 75_000L, source = "Folders")
        dao.recordPlay(secondaryTrack.contentUri, playedAtMs = 3_000L, listenedMs = 90_000L, source = "Search")

        // DAO group count reflects all plays across primary + secondary copies
        assertEquals(3, dao.countPlayEventsForGroup(sharedGroupId))
        assertEquals(3_000L, dao.maxPlayedAtForGroup(sharedGroupId))

        // Grouper aggregation used by LibraryUiState also sums play counts across copies
        val storedSongs = dao.getAllSongsSync()
        val playCountByUri = storedSongs.associate { it.contentUri to it.playCount }
        val lastPlayedByUri = storedSongs.associate { it.contentUri to it.lastPlayedAt }

        val grouped = DuplicateSongGrouper.groupTracks(
            tracks = listOf(primaryTrack, secondaryTrack),
            playCountByUri = playCountByUri,
            lastPlayedAtByUri = lastPlayedByUri
        ).single()

        assertEquals(primaryTrack.contentUri, grouped.primary.contentUri)
        assertEquals(3, grouped.totalPlayCount)
        assertEquals(3_000L, grouped.maxLastPlayedAt)
    }

    @Test
    fun deletingOneCopy_keepsOtherAndReElectsPrimary() = runBlocking {
        val dao = db.musicDao()
        val primaryCopy = track(
            id = 501L,
            title = "Veridis Quo",
            artist = "Daft Punk",
            durationMs = 345_000L,
            sizeBytes = 13_800_000L,
            folderName = "Music",
            relativePath = "Music/Discovery",
            bitrateKbps = 320
        )
        val secondaryCopy = track(
            id = 502L,
            title = "Veridis Quo",
            artist = "Daft Punk",
            durationMs = 345_200L,
            sizeBytes = 8_280_000L,
            folderName = "Download",
            relativePath = "Download",
            bitrateKbps = 192
        )

        val entities = DuplicateSongGrouper.assignSongEntityGroupIds(
            listOf(primaryCopy, secondaryCopy).map { t ->
                SongEntity(
                    contentUri = t.contentUri,
                    mediaStoreId = t.id,
                    rawTitle = t.title,
                    rawArtist = t.artist,
                    displayTitle = t.displayTitle,
                    displayArtist = t.displayArtist,
                    album = t.album,
                    folderName = t.folderName,
                    mimeType = t.mimeType,
                    durationMs = t.durationMs,
                    sizeBytes = t.sizeBytes,
                    albumArtUri = null,
                    dateAddedSec = t.dateAddedSec,
                    relativePath = t.relativePath
                )
            }
        )
        dao.upsertSongsPreservingStats(entities)

        // Delete the primary copy from device
        dao.deleteTracksCompletely(listOf(primaryCopy.contentUri))

        // Remaining songs in DB must still contain secondaryCopy
        val remainingInDb = dao.getAllSongsSync()
        assertEquals(1, remainingInDb.size)
        assertEquals(secondaryCopy.contentUri, remainingInDb.single().contentUri)

        // Re-grouping remaining tracks elects secondaryCopy as the new primary
        val remainingGroup = DuplicateSongGrouper.groupTracks(listOf(secondaryCopy)).single()
        assertEquals(secondaryCopy.contentUri, remainingGroup.primary.contentUri)
        assertEquals(1, remainingGroup.copies.size)
    }

    @Test
    fun ghostContentRow_notInLatestScanAndNotOpenable_neverBecomesPrimaryOrHidesRealSong() {
        val ghostHigherQuality = track(
            id = 701L,
            uri = "content://media/external/audio/media/701",
            title = "Windowlicker",
            artist = "Aphex Twin",
            durationMs = 367_000L,
            sizeBytes = 14_680_000L,
            folderName = "Music",
            relativePath = "Music/Encorde",
            dateAddedSec = 1_750_000_000L,
            bitrateKbps = 320
        )
        val realScannedSong = track(
            id = 702L,
            uri = "content://media/external/audio/media/702",
            title = "Windowlicker",
            artist = "Aphex Twin",
            durationMs = 367_200L,
            sizeBytes = 5_872_000L,
            folderName = "Download",
            relativePath = "Download",
            dateAddedSec = 1_700_000_000L,
            bitrateKbps = 128
        )

        val groups = DuplicateSongGrouper.groupTracks(
            tracks = listOf(ghostHigherQuality, realScannedSong),
            latestScanPresentUris = setOf(realScannedSong.contentUri),
            canOpenContentUri = { it.contentUri == realScannedSong.contentUri }
        )

        assertEquals(1, groups.size)
        val group = groups.single()
        assertEquals(realScannedSong.contentUri, group.primary.contentUri)
        assertEquals(listOf(realScannedSong.contentUri), group.copies.map { it.contentUri })
    }

    @Test
    fun unseenContentRows_neverHideAnotherSongWhenNotInLatestScan() {
        val ghost = track(
            id = 711L,
            uri = "content://media/external/audio/media/711",
            title = "Breathe",
            artist = "Pink Floyd",
            folderName = "Music",
            relativePath = "Music",
            dateAddedSec = 1_760_000_000L,
            bitrateKbps = 320
        )
        val seenSong = track(
            id = 712L,
            uri = "content://media/external/audio/media/712",
            title = "Breathe",
            artist = "Pink Floyd",
            folderName = "Download",
            relativePath = "Download",
            dateAddedSec = 1_700_000_000L,
            bitrateKbps = 128
        )

        // Even when canOpenContentUri is null, a row absent from latestScanPresentUris cannot hide a seen song
        val groupsWithSeen = DuplicateSongGrouper.groupTracks(
            tracks = listOf(ghost, seenSong),
            latestScanPresentUris = setOf(seenSong.contentUri),
            canOpenContentUri = null
        )
        assertEquals(1, groupsWithSeen.size)
        assertEquals(seenSong.contentUri, groupsWithSeen.single().primary.contentUri)

        // When neither row was seen in the latest scan and no open-check is supplied, neither hides the other
        val unverifiedA = track(
            id = 713L,
            uri = "content://media/external/audio/media/713",
            title = "Time",
            artist = "Pink Floyd",
            bitrateKbps = 320
        )
        val unverifiedB = track(
            id = 714L,
            uri = "content://media/external/audio/media/714",
            title = "Time",
            artist = "Pink Floyd",
            bitrateKbps = 128
        )
        val groupsBothUnseen = DuplicateSongGrouper.groupTracks(
            tracks = listOf(unverifiedA, unverifiedB),
            latestScanPresentUris = setOf("content://media/external/audio/media/999"),
            canOpenContentUri = null
        )
        assertEquals(2, groupsBothUnseen.size)
        assertEquals(
            setOf(unverifiedA.contentUri, unverifiedB.contentUri),
            groupsBothUnseen.map { it.primary.contentUri }.toSet()
        )
    }

    @Test
    fun contentRowNotInLatestScan_canOnlyBePrimaryIfConfirmedOpenable() {
        val openableTrack = track(
            id = 721L,
            uri = "content://media/external/audio/media/721",
            title = "Eclipse",
            artist = "Pink Floyd",
            bitrateKbps = 320
        )
        val seenLowerBitrate = track(
            id = 722L,
            uri = "content://media/external/audio/media/722",
            title = "Eclipse",
            artist = "Pink Floyd",
            bitrateKbps = 128
        )

        val groups = DuplicateSongGrouper.groupTracks(
            tracks = listOf(openableTrack, seenLowerBitrate),
            latestScanPresentUris = setOf(seenLowerBitrate.contentUri),
            canOpenContentUri = { it.contentUri == openableTrack.contentUri }
        )

        assertEquals(1, groups.size)
        assertEquals(openableTrack.contentUri, groups.single().primary.contentUri)
        assertEquals(2, groups.single().copies.size)
    }
}

