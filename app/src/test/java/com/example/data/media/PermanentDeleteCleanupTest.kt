package com.example.data.media

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.FavoriteTrackEntity
import com.example.data.local.HiddenTrackEntity
import com.example.data.local.ImportedTrackEntity
import com.example.data.local.PlaylistEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.PulseWaveDatabase
import com.example.data.local.SearchIndexEntity
import com.example.data.local.SongEntity
import com.example.data.model.AudioTrack
import com.example.data.model.canonicalContentUri
import com.example.diagnostics.AppDiagnosticsLog
import com.example.ui.PermanentDeleteGuard
import com.example.ui.screens.RecentlyDeletedScreen
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.PulseWaveTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowEnvironment
import java.io.File
import java.io.FileNotFoundException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class PermanentDeleteCleanupTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: PulseWaveDatabase
    private lateinit var repo: MusicRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        AppDiagnosticsLog.clearForTesting()
        db = Room.inMemoryDatabaseBuilder(context, PulseWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = MusicRepository(db.musicDao(), MediaStoreScanner(context))
    }

    @After
    fun tearDown() {
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        db.close()
    }

    private fun sampleEntity(
        uri: String,
        mediaStoreId: Long,
        title: String = "Midnight Echo",
        artist: String = "Pulse Artist",
        displayName: String = "Pulse Artist - Midnight Echo.mp3",
        relativePath: String = "Music/Encorde/",
        dateAddedSec: Long = 1_700_000_000L,
        isTrashed: Boolean = false
    ) = SongEntity(
        contentUri = uri,
        mediaStoreId = mediaStoreId,
        rawTitle = "$title.mp3",
        rawArtist = artist,
        displayTitle = title,
        displayArtist = artist,
        album = "Encorde",
        folderName = "Encorde",
        mimeType = "audio/mpeg",
        durationMs = 215_000L,
        sizeBytes = 6_500_000L,
        albumArtUri = null,
        dateAddedSec = dateAddedSec,
        relativePath = relativePath,
        metadataVersion = TrackMetadataParser.METADATA_VERSION,
        groupId = canonicalContentUri(uri),
        displayName = displayName,
        isTrashed = isTrashed
    )

    @Test
    fun deleteTracksCompletely_andTrackCacheCleaner_wipesAll8TablesAndAllCaches() = runBlocking {
        val dao = db.musicDao()
        val rawPrimaryUri = "content://media/external_primary/audio/media/701"
        val canonicalUri = canonicalContentUri(rawPrimaryUri)
        val songId = 701L

        dao.upsertSong(sampleEntity(uri = canonicalUri, mediaStoreId = songId))
        dao.insertImportedTrack(
            ImportedTrackEntity(
                trackUri = canonicalUri,
                title = "Midnight Echo",
                artist = "Pulse Artist",
                album = "Encorde",
                folderName = "Encorde",
                durationMs = 215_000L,
                sizeBytes = 6_500_000L,
                mimeType = "audio/mpeg",
                addedAt = 1_700_000_000_000L
            )
        )
        dao.insertHiddenTracks(
            listOf(
                HiddenTrackEntity(
                    trackUri = canonicalUri,
                    title = "Midnight Echo",
                    artist = "Pulse Artist",
                    album = "Encorde",
                    hiddenAt = 1_700_000_100L
                )
            )
        )
        dao.recordPlay(canonicalUri, playedAtMs = 1_700_000_500L, listenedMs = 120_000L, source = "Songs")
        dao.addFavorite(FavoriteTrackEntity(trackUri = canonicalUri, addedAt = 1_700_000_200L))
        val playlistId = dao.insertPlaylist(PlaylistEntity(name = "Favs", createdAt = 1_700_000_000L))
        dao.addTracksToPlaylistBatch(playlistId, listOf(canonicalUri))
        dao.insertDownloadRecord(
            DownloadRecordEntity(
                id = "dl_701",
                fileName = "Pulse Artist - Midnight Echo.mp3",
                savedUri = canonicalUri,
                sourceUrl = "https://example.test/watch?v=abc",
                completedAt = 1_700_000_000L
            )
        )
        dao.replaceSearchIndex(
            listOf(
                SearchIndexEntity(
                    trackUri = canonicalUri,
                    displayTitle = "Midnight Echo",
                    displayArtist = "Pulse Artist",
                    album = "Encorde",
                    folderName = "Encorde",
                    playlistNames = "Favs",
                    normalizedTitle = "midnight echo",
                    normalizedArtist = "pulse artist",
                    normalizedAlbum = "encorde",
                    normalizedFolder = "encorde",
                    normalizedPlaylists = "favs"
                )
            )
        )

        // Populate disk caches matching this song
        val createdFiles = mutableListOf<File>()
        AlbumArtCache.getCandidateCoverFileUris(context, canonicalUri).forEach { fileUri ->
            Uri.parse(fileUri).path?.let { path ->
                File(path).apply { parentFile?.mkdirs(); writeText("cover"); createdFiles.add(this) }
            }
        }
        NowPlayingArtworkProcessor.getCandidateArtworkFileUris(context, canonicalUri).forEach { uriStr ->
            val parsed = Uri.parse(uriStr)
            if (parsed.scheme == "file") {
                parsed.path?.let { path ->
                    File(path).apply { parentFile?.mkdirs(); writeText("art"); createdFiles.add(this) }
                }
            }
        }
        val specFile = AudioFftSpectrumBeatAnalyzer.spectrumCacheFile(context, songId.toString()).apply {
            parentFile?.mkdirs(); writeText("spec"); createdFiles.add(this)
        }
        val beatFile = AudioFftSpectrumBeatAnalyzer.beatsCacheFile(context, songId.toString()).apply {
            parentFile?.mkdirs(); writeText("beat"); createdFiles.add(this)
        }
        assertTrue(createdFiles.all { it.exists() })

        // Perform atomic delete + cache purge using the non-canonical external_primary URI variant
        repo.deleteTracksCompletely(listOf(rawPrimaryUri))
        TrackCacheCleaner.purgeTracks(
            context = context,
            trackUris = listOf(rawPrimaryUri),
            songIdsByUri = mapOf(canonicalUri to songId)
        )

        assertTrue(dao.getAllSongsSync().isEmpty())
        assertTrue(dao.getAllImportedTrackUrisSync().isEmpty())
        assertTrue(dao.getAllHiddenTrackUrisSync().isEmpty())
        assertTrue(dao.getAllPlayEventSongIdsSync().isEmpty())
        assertTrue(dao.getAllFavoriteUrisSync().isEmpty())
        assertTrue(dao.getAllPlaylistTrackUrisSync().isEmpty())
        assertTrue(dao.getAllDownloadRecordsSync().isEmpty())
        assertTrue(dao.getAllSearchIndexUrisSync().isEmpty())
        assertTrue(dao.searchIndexFts("midnight*").isEmpty())
        assertFalse(specFile.exists())
        assertFalse(beatFile.exists())
        createdFiles.forEach { file ->
            assertFalse("Expected cache file ${file.name} to be deleted", file.exists())
        }
    }

    @Test
    fun websiteToTrashToPermanentDelete_thenBuiltinRedownload_startsFreshAndRemainsVisibleWithDedupOn() = runBlocking {
        val dao = db.musicDao()
        val firstUri = "content://media/external/audio/media/801"
        val secondUri = "content://media/external/audio/media/802"

        // 1. Download via website, play 3 times, move to trash, then delete permanently
        val initialEntity = sampleEntity(uri = firstUri, mediaStoreId = 801L, dateAddedSec = 1_700_000_000L)
        repo.syncScannedSongs(listOf(initialEntity), hasAudioPermission = true)
        dao.recordPlay(firstUri, playedAtMs = 1_700_001_000L, listenedMs = 90_000L, source = "Songs")
        dao.recordPlay(firstUri, playedAtMs = 1_700_002_000L, listenedMs = 90_000L, source = "Songs")
        dao.recordPlay(firstUri, playedAtMs = 1_700_003_000L, listenedMs = 90_000L, source = "Songs")
        assertEquals(3, dao.getActiveSongsSync().single().playCount)

        // Move to trash -> hidden from active songs & history, stats kept for Restore
        repo.markTracksTrashed(listOf(firstUri), trashed = true)
        assertTrue(dao.observeActiveSongs().first().isEmpty())
        assertTrue(dao.observeVisiblePlayEvents().first().isEmpty())

        // Permanent delete -> complete purge
        repo.deleteTracksCompletely(listOf(firstUri))
        TrackCacheCleaner.purgeTracks(context, listOf(firstUri), songIdsByUri = mapOf(firstUri to 801L))

        // 2. Re-download same song via built-in engine -> fresh metadata, 0 plays, visible with dedup ON
        val freshTimeSec = 1_750_000_000L
        repo.prepareFreshReaddition(secondUri, "Pulse Artist - Midnight Echo.mp3", "Music/Encorde")
        val redownloaded = sampleEntity(uri = secondUri, mediaStoreId = 802L, dateAddedSec = freshTimeSec)
        repo.syncScannedSongs(listOf(redownloaded), hasAudioPermission = true)

        val activeSongs = dao.observeActiveSongs().first()
        assertEquals(1, activeSongs.size)
        assertEquals(secondUri, activeSongs.single().contentUri)
        assertEquals(0, activeSongs.single().playCount)
        assertEquals(freshTimeSec, activeSongs.single().dateAddedSec)

        // Grouping with "hide duplicates" yields the re-downloaded song cleanly
        val track = AudioTrack(
            id = 802L,
            contentUri = secondUri,
            title = "Midnight Echo",
            artist = "Pulse Artist",
            album = "Encorde",
            folderName = "Encorde",
            mimeType = "audio/mpeg",
            durationMs = 215_000L,
            sizeBytes = 6_500_000L,
            albumArtUri = null,
            dateAddedSec = freshTimeSec,
            displayTitle = "Midnight Echo",
            displayArtist = "Pulse Artist"
        )
        val grouped = DuplicateSongGrouper.groupTracks(listOf(track))
        assertEquals(1, grouped.size)
        assertEquals(secondUri, grouped.single().primary.contentUri)
    }

    @Test
    fun trashThenRestore_preservesPlayCountsHistoryFavoritesAndPlaylists() = runBlocking {
        val dao = db.musicDao()
        val songUri = "content://media/external/audio/media/810"
        repo.syncScannedSongs(listOf(sampleEntity(uri = songUri, mediaStoreId = 810L)), hasAudioPermission = true)
        dao.recordPlay(songUri, playedAtMs = 1_700_001_000L, listenedMs = 150_000L, source = "Songs")
        dao.addFavorite(FavoriteTrackEntity(trackUri = songUri))
        val playlistId = dao.insertPlaylist(PlaylistEntity(name = "Keep Me"))
        dao.addTracksToPlaylistBatch(playlistId, listOf(songUri))

        // Trash -> invisible in active library & history, still in playlists/favorites/play_events until permanent delete
        repo.markTracksTrashed(listOf(songUri), trashed = true)
        assertTrue(dao.observeActiveSongs().first().isEmpty())
        assertTrue(dao.observeVisiblePlayEvents().first().isEmpty())

        // Restore -> visible again with stats, favorite, playlist intact
        repo.markTracksTrashed(listOf(songUri), trashed = false)
        val restored = dao.observeActiveSongs().first().single()
        assertEquals(1, restored.playCount)
        assertFalse(restored.isTrashed)
        assertEquals(1, dao.observeVisiblePlayEvents().first().size)
        assertEquals(listOf(songUri), dao.observeFavoriteUris().first())
        assertEquals(listOf(songUri), dao.getPlaylistTracksSync(playlistId).map { it.trackUri })
    }

    @Test
    fun copyBackSamePathAfterTrashedRow_keepsNewTrackFreshWithoutDestroyingTrashedRow() = runBlocking {
        val dao = db.musicDao()
        val oldUri = "content://media/external/audio/media/820"
        val newUri = "content://media/external/audio/media/821"
        dao.upsertSong(
            sampleEntity(
                uri = oldUri,
                mediaStoreId = 820L,
                displayName = "Copied Back Song.mp3",
                relativePath = "Music/Encorde/",
                isTrashed = true
            ).copy(playCount = 9, lastPlayedAt = 1_700_009_000L)
        )
        dao.recordPlay(oldUri, playedAtMs = 1_700_009_000L, listenedMs = 60_000L, source = "Songs")
        dao.addFavorite(FavoriteTrackEntity(trackUri = oldUri))

        // Same path/filename re-added on new MediaStore URI via copy-back
        val copiedBack = sampleEntity(
            uri = newUri,
            mediaStoreId = 821L,
            displayName = "Copied Back Song.mp3",
            relativePath = "Music/Encorde/",
            dateAddedSec = 1_760_000_000L
        )
        dao.upsertSongsPreservingStats(listOf(copiedBack))

        val songs = dao.observeActiveSongs().first()
        assertEquals(1, songs.size)
        assertEquals(newUri, songs.single().contentUri)
        assertEquals(0, songs.single().playCount)
        assertEquals(1_760_000_000L, songs.single().dateAddedSec)
        assertTrue(dao.observeVisiblePlayEvents().first().isEmpty())
        assertFalse(newUri in dao.observeFavoriteUris().first())
        // upsertSongsPreservingStats must NEVER call deleteTracksCompletely on the trashed row
        val oldRow = dao.getSongByUriSync(oldUri)
        assertTrue(oldRow != null && oldRow.isTrashed)
        assertEquals(1, oldRow!!.playCount)
        assertTrue(oldUri in dao.getAllPlayEventSongIdsSync())
        assertTrue(oldUri in dao.getAllFavoriteUrisSync())
    }

    @Test
    fun restoreAfterTrash_evenIfScanRunsFirst_keepsPlayCountHistoryFavoritesAndPlaylists() = runBlocking {
        val dao = db.musicDao()
        val songUri = "content://media/external/audio/media/825"
        val initial = sampleEntity(uri = songUri, mediaStoreId = 825L, displayName = "Restore Me.mp3")
        repo.syncScannedSongs(listOf(initial), hasAudioPermission = true)
        dao.recordPlay(songUri, playedAtMs = 1_700_001_000L, listenedMs = 140_000L, source = "Songs")
        dao.recordPlay(songUri, playedAtMs = 1_700_002_000L, listenedMs = 160_000L, source = "Songs")
        dao.addFavorite(FavoriteTrackEntity(trackUri = songUri))
        val playlistId = dao.insertPlaylist(PlaylistEntity(name = "Road Trip"))
        dao.addTracksToPlaylistBatch(playlistId, listOf(songUri))

        // Move to Recently deleted -> isTrashed = true
        repo.markTracksTrashed(listOf(songUri), trashed = true)
        assertTrue(dao.getSongByUriSync(songUri)!!.isTrashed)

        // Simulate MediaStore untrash completing and a scan running BEFORE markTracksTrashed(false)
        repo.syncScannedSongs(
            songs = listOf(initial.copy(isTrashed = false)),
            hasAudioPermission = true,
            trashedUris = emptySet()
        )

        val restored = dao.observeActiveSongs().first().single()
        assertEquals(songUri, restored.contentUri)
        assertFalse(restored.isTrashed)
        assertEquals(2, restored.playCount)
        assertEquals(1_700_002_000L, restored.lastPlayedAt)
        assertEquals(2, dao.observeVisiblePlayEvents().first().size)
        assertEquals(listOf(songUri), dao.observeFavoriteUris().first())
        assertEquals(listOf(songUri), dao.getPlaylistTracksSync(playlistId).map { it.trackUri })
    }

    @Test
    fun pickerReimportOfActiveTrack_keepsStatsFavoritesAndPlaylists_whileTrashedTrackResetsFresh() = runBlocking {
        val dao = db.musicDao()
        val activeUriStr = "content://com.example.test.saf/audio/830"
        val trashedUriStr = "content://com.example.test.saf/audio/831"

        val safProvider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?
            ): Cursor {
                val name = if (uri.toString().endsWith("/830")) "Active Picked.mp3" else "Trashed Picked.mp3"
                return MatrixCursor(arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE)).apply {
                    addRow(arrayOf<Any>(name, 4_200_000L))
                }
            }

            override fun getType(uri: Uri): String = "audio/mpeg"
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
        }
        safProvider.attachInfo(context, ProviderInfo().apply { authority = "com.example.test.saf" })
        ShadowContentResolver.registerProviderInternal("com.example.test.saf", safProvider)

        // Seed an active track with plays, favorite, and playlist membership
        dao.upsertSong(sampleEntity(uri = activeUriStr, mediaStoreId = 0L, displayName = "Active Picked.mp3"))
        dao.recordPlay(activeUriStr, playedAtMs = 1_700_005_000L, listenedMs = 110_000L, source = "Songs")
        dao.addFavorite(FavoriteTrackEntity(trackUri = activeUriStr))
        val playlistId = dao.insertPlaylist(PlaylistEntity(name = "Picked Mix"))
        dao.addTracksToPlaylistBatch(playlistId, listOf(activeUriStr))

        // Re-importing the active track via picker or prepareFreshReaddition must change nothing
        repo.prepareFreshReaddition(activeUriStr, "Active Picked.mp3", "Imported")
        val importedActive = repo.importAudioFile(Uri.parse(activeUriStr))
        assertFalse(importedActive)

        val stillActive = dao.getSongByUriSync(activeUriStr)!!
        assertEquals(1, stillActive.playCount)
        assertEquals(1, dao.observeVisiblePlayEvents().first().size)
        assertEquals(listOf(activeUriStr), dao.observeFavoriteUris().first())
        assertEquals(listOf(activeUriStr), dao.getPlaylistTracksSync(playlistId).map { it.trackUri })

        // By contrast, a trashed track imported again resets fresh
        dao.upsertSong(
            sampleEntity(uri = trashedUriStr, mediaStoreId = 0L, displayName = "Trashed Picked.mp3", isTrashed = true)
        )
        dao.recordPlay(trashedUriStr, playedAtMs = 1_700_006_000L, listenedMs = 80_000L, source = "Songs")
        dao.addFavorite(FavoriteTrackEntity(trackUri = trashedUriStr))

        val importedTrashed = repo.importAudioFile(Uri.parse(trashedUriStr))
        assertTrue(importedTrashed)
        val freshSong = dao.getSongByUriSync(trashedUriStr)!!
        assertFalse(freshSong.isTrashed)
        assertEquals(0, freshSong.playCount)
        assertFalse(trashedUriStr in dao.observeFavoriteUris().first())
    }

    @Test
    fun permanentDeleteGuard_refusesActiveUriAndActivePathKey_whileAllowingTrueOrphans() {
        val activeSong = sampleEntity(
            uri = "content://media/external/audio/media/901",
            mediaStoreId = 901L,
            displayName = "Active Hit.mp3",
            relativePath = "Music/Encorde/"
        )
        val samePathTrashed = TrashedSong(
            id = 902L,
            contentUri = "content://media/external/audio/media/902",
            title = "Active Hit",
            artist = "Pulse Artist",
            durationMs = 200_000L,
            dateExpiresSec = 0L,
            expiresLabel = "29 days left",
            relativePath = "Music/Encorde",
            displayName = "Active Hit.mp3"
        )
        val trulyDeadTrashed = TrashedSong(
            id = 903L,
            contentUri = "content://media/external/audio/media/903",
            title = "Old Deleted",
            artist = "Pulse Artist",
            durationMs = 200_000L,
            dateExpiresSec = 0L,
            expiresLabel = "29 days left",
            relativePath = "Music/Encorde",
            displayName = "Old Deleted.mp3"
        )

        val decision = PermanentDeleteGuard.filterTargets(
            requestedUris = listOf(
                "content://media/external_primary/audio/media/901",
                samePathTrashed.contentUri,
                trulyDeadTrashed.contentUri
            ),
            trashedSongs = listOf(samePathTrashed, trulyDeadTrashed),
            activeDbSongs = listOf(activeSong),
            activeTracks = emptyList()
        )

        assertEquals(2, decision.blockedUris.size)
        assertEquals(listOf(trulyDeadTrashed.contentUri), decision.safeUris)
    }

    @Test
    fun permanentDeleteGuard_usesFileDisplayNameNotTitle_andComparesUriOnlyWhenDisplayNameBlank() {
        val activeTrackWithDisplayName = AudioTrack(
            id = 910L,
            contentUri = "content://media/external/audio/media/910",
            title = "Clean Display Title",
            artist = "Artist",
            album = "Album",
            folderName = "Encorde",
            mimeType = "audio/mpeg",
            durationMs = 200_000L,
            sizeBytes = 5_000_000L,
            albumArtUri = null,
            dateAddedSec = 1_700_000_000L,
            relativePath = "Music/Encorde/",
            displayName = "real_file_name.mp3"
        )
        val activeTrackBlankDisplayName = AudioTrack(
            id = 911L,
            contentUri = "content://media/external/audio/media/911",
            title = "Shared Title Only",
            artist = "Artist",
            album = "Album",
            folderName = "Encorde",
            mimeType = "audio/mpeg",
            durationMs = 200_000L,
            sizeBytes = 5_000_000L,
            albumArtUri = null,
            dateAddedSec = 1_700_000_000L,
            relativePath = "Music/Encorde/",
            displayName = ""
        )

        // Matches activeTrackWithDisplayName by relativePath + file displayName -> MUST block
        val trashedSameFileName = TrashedSong(
            id = 912L,
            contentUri = "content://media/external/audio/media/912",
            title = "Different Title",
            artist = "Artist",
            durationMs = 200_000L,
            dateExpiresSec = 0L,
            expiresLabel = "29 days left",
            relativePath = "Music/Encorde",
            displayName = "real_file_name.mp3"
        )
        // Matches only track.title (not displayName) -> MUST NOT falsely block
        val trashedMatchingTitleOnly = TrashedSong(
            id = 913L,
            contentUri = "content://media/external/audio/media/913",
            title = "Clean Display Title",
            artist = "Artist",
            durationMs = 200_000L,
            dateExpiresSec = 0L,
            expiresLabel = "29 days left",
            relativePath = "Music/Encorde",
            displayName = "Clean Display Title"
        )
        // Blank displayName on trashed song -> compare by canonical URI only (different URI is safe)
        val trashedBlankDisplayNameDifferentUri = TrashedSong(
            id = 914L,
            contentUri = "content://media/external/audio/media/914",
            title = "Shared Title Only",
            artist = "Artist",
            durationMs = 200_000L,
            dateExpiresSec = 0L,
            expiresLabel = "29 days left",
            relativePath = "Music/Encorde",
            displayName = ""
        )
        // Blank displayName on active track, but same canonical URI -> MUST block
        val activeBlankSameCanonicalUri = "content://media/external_primary/audio/media/911"

        val decision = PermanentDeleteGuard.filterTargets(
            requestedUris = listOf(
                activeBlankSameCanonicalUri,
                trashedSameFileName.contentUri,
                trashedMatchingTitleOnly.contentUri,
                trashedBlankDisplayNameDifferentUri.contentUri
            ),
            trashedSongs = listOf(
                trashedSameFileName,
                trashedMatchingTitleOnly,
                trashedBlankDisplayNameDifferentUri
            ),
            activeDbSongs = emptyList(),
            activeTracks = listOf(activeTrackWithDisplayName, activeTrackBlankDisplayName)
        )

        assertEquals(
            listOf(activeBlankSameCanonicalUri, trashedSameFileName.contentUri),
            decision.blockedUris
        )
        assertEquals(
            listOf(trashedMatchingTitleOnly.contentUri, trashedBlankDisplayNameDifferentUri.contentUri),
            decision.safeUris
        )
    }

    @Test
    fun repairOrphanedLibraryData_skipsWhenAudioPermissionMissing() = runBlocking {
        val dao = db.musicDao()
        val missingFile = File(context.cacheDir, "missing_perm_track.mp3").apply { delete() }
        val missingFileUri = Uri.fromFile(missingFile).toString()
        val missingContentUri = "content://media/external/audio/media/950"

        dao.upsertSong(sampleEntity(uri = missingContentUri, mediaStoreId = 950L))
        dao.recordPlay(missingContentUri, playedAtMs = 1_700_000_000L, listenedMs = 30_000L, source = "Songs")
        dao.insertImportedTrack(
            ImportedTrackEntity(
                trackUri = missingFileUri,
                title = "Gone File",
                artist = "Artist",
                album = "Album",
                folderName = "Folder",
                durationMs = 120_000L,
                sizeBytes = 1000L,
                mimeType = "audio/mpeg",
                addedAt = 1_700_000_000_000L
            )
        )

        val removed = repo.repairOrphanedLibraryData(
            context = context,
            knownPresentMediaUris = emptySet(),
            knownTrashedUris = emptySet(),
            hasAudioPermission = false
        )

        assertEquals(0, removed)
        assertEquals(1, dao.getAllSongsSync().size)
        assertEquals(1, dao.getAllImportedTrackUrisSync().size)
        assertEquals(1, dao.getAllPlayEventSongIdsSync().size)
        val logs = AppDiagnosticsLog.formatAllForCopy()
        assertTrue("Expected permission skip log, got:\n$logs", logs.contains("orphan_repair_skipped reason=no_audio_permission"))
    }

    @Test
    fun repairOrphanedLibraryData_skipsWhenExternalStorageNotMounted() = runBlocking {
        val dao = db.musicDao()
        val missingUri = "content://media/external/audio/media/951"
        dao.upsertSong(sampleEntity(uri = missingUri, mediaStoreId = 951L))
        dao.addFavorite(FavoriteTrackEntity(trackUri = missingUri))

        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_UNMOUNTED)

        val removed = repo.repairOrphanedLibraryData(
            context = context,
            knownPresentMediaUris = setOf("content://media/external/audio/media/999"),
            knownTrashedUris = emptySet(),
            hasAudioPermission = true,
            hasCompletedPostMigrationScan = true
        )

        assertEquals(0, removed)
        assertEquals(1, dao.getAllSongsSync().size)
        assertEquals(1, dao.getAllFavoriteUrisSync().size)
        val logs = AppDiagnosticsLog.formatAllForCopy()
        assertTrue("Expected unmounted storage skip log, got:\n$logs", logs.contains("orphan_repair_skipped reason=external_storage_not_mounted"))
    }

    @Test
    fun repairOrphanedLibraryData_skipsWhenScanReturnsZeroSongsWhileLibraryHasSongsOrQueryFails() = runBlocking {
        val dao = db.musicDao()
        val songs = (1..5).map { idx ->
            sampleEntity(uri = "content://media/external/audio/media/${960 + idx}", mediaStoreId = (960 + idx).toLong())
        }
        dao.upsertSongs(songs)

        // 1. Scan returns 0 songs while library has 5 songs
        val removedOnEmptyScan = repo.repairOrphanedLibraryData(
            context = context,
            knownPresentMediaUris = emptySet(),
            knownTrashedUris = emptySet(),
            hasAudioPermission = true,
            hasCompletedPostMigrationScan = true
        )
        assertEquals(0, removedOnEmptyScan)
        assertEquals(5, dao.getAllSongsSync().size)
        assertTrue(
            AppDiagnosticsLog.formatAllForCopy().contains("orphan_repair_skipped reason=mediastore_empty_with_library")
        )

        // 2. MediaStore query flagged as failed/threw
        AppDiagnosticsLog.clearForTesting()
        val removedOnFailedFlag = repo.repairOrphanedLibraryData(
            context = context,
            knownPresentMediaUris = setOf("content://media/external/audio/media/961"),
            knownTrashedUris = emptySet(),
            hasAudioPermission = true,
            mediaStoreQueryFailed = true,
            hasCompletedPostMigrationScan = true
        )
        assertEquals(0, removedOnFailedFlag)
        assertEquals(5, dao.getAllSongsSync().size)
        assertTrue(
            AppDiagnosticsLog.formatAllForCopy().contains("orphan_repair_skipped reason=mediastore_query_failed")
        )

        // 3. Real MediaStore query throws / returns null
        AppDiagnosticsLog.clearForTesting()
        val failingProvider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?
            ): Cursor? = throw IllegalStateException("Simulated MediaStore failure")

            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                queryArgs: Bundle?,
                cancellationSignal: CancellationSignal?
            ): Cursor? = throw IllegalStateException("Simulated MediaStore failure")

            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
        }
        failingProvider.attachInfo(context, ProviderInfo().apply { authority = "media" })
        ShadowContentResolver.registerProviderInternal("media", failingProvider)

        val removedOnNullCursor = repo.repairOrphanedLibraryData(
            context = context,
            knownPresentMediaUris = null,
            knownTrashedUris = emptySet(),
            hasAudioPermission = true,
            hasCompletedPostMigrationScan = true
        )
        assertEquals(0, removedOnNullCursor)
        assertEquals(5, dao.getAllSongsSync().size)
        val logsCase3 = AppDiagnosticsLog.formatAllForCopy()
        assertTrue(
            "Expected mediastore_query_failed skip log, got:\n$logsCase3",
            logsCase3.contains("orphan_repair_skipped reason=mediastore_query_failed")
        )
    }

    @Test
    fun repairOrphanedLibraryData_skipsWhenMoreThanTenPercentOrMoreThanTwentySongsWouldBeRemoved() = runBlocking {
        val dao = db.musicDao()
        // 10 active songs, 2 missing -> 20% (> 10%)
        val tenSongs = (1..10).map { idx ->
            sampleEntity(uri = "content://media/external/audio/media/${1000 + idx}", mediaStoreId = (1000 + idx).toLong())
        }
        dao.upsertSongs(tenSongs)
        val presentEight = (1..8).map { "content://media/external/audio/media/${1000 + it}" }.toSet()

        val removedOverTenPercent = repo.repairOrphanedLibraryData(
            context = context,
            knownPresentMediaUris = presentEight,
            knownTrashedUris = emptySet(),
            hasAudioPermission = true,
            hasCompletedPostMigrationScan = true
        )
        assertEquals(0, removedOverTenPercent)
        assertEquals(10, dao.getAllSongsSync().size)
        assertTrue(
            AppDiagnosticsLog.formatAllForCopy().contains("orphan_repair_skipped reason=threshold_exceeded")
        )

        // 250 active songs, 21 missing -> 8.4% (<= 10%), but 21 > 20 songs
        AppDiagnosticsLog.clearForTesting()
        val manySongs = (1..250).map { idx ->
            sampleEntity(uri = "content://media/external/audio/media/${2000 + idx}", mediaStoreId = (2000 + idx).toLong())
        }
        dao.upsertSongs(manySongs)
        val exactPresent = tenSongs.map { it.contentUri }.toSet() +
            manySongs.take(229).map { it.contentUri }.toSet()

        val removedOverTwenty = repo.repairOrphanedLibraryData(
            context = context,
            knownPresentMediaUris = exactPresent,
            knownTrashedUris = emptySet(),
            hasAudioPermission = true,
            hasCompletedPostMigrationScan = true
        )
        assertEquals(0, removedOverTwenty)
        assertEquals(260, dao.getAllSongsSync().size)
        assertTrue(
            AppDiagnosticsLog.formatAllForCopy().contains("orphan_repair_skipped reason=threshold_exceeded")
        )
    }

    @Test
    fun repairOrphanedLibraryData_directCheckProtectsOpenableContentUrisAndExistingFilesAndTrashedSongs() = runBlocking {
        val dao = db.musicDao()
        val liveUris = (1..10).map { "content://media/external/audio/media/${1100 + it}" }
        val openableContentUri = "content://media/external/audio/media/1190"
        val existingFile = File(context.cacheDir, "existing_direct_check_1191.mp3").apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val existingFileUri = Uri.fromFile(existingFile).toString()
        val trashedUri = "content://media/external/audio/media/1192"

        val mediaProvider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?
            ): Cursor? = null

            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                queryArgs: Bundle?,
                cancellationSignal: CancellationSignal?
            ): Cursor? = null

            override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
                if (uri.toString().endsWith("/1190")) {
                    val pfd = ParcelFileDescriptor.open(existingFile, ParcelFileDescriptor.MODE_READ_ONLY)
                    return AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
                }
                throw FileNotFoundException("Not found: $uri")
            }

            override fun getType(uri: Uri): String = "audio/mpeg"
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
        }
        mediaProvider.attachInfo(context, ProviderInfo().apply { authority = "media" })
        ShadowContentResolver.registerProviderInternal("media", mediaProvider)

        try {
            dao.upsertSongs(
                liveUris.mapIndexed { idx, uri -> sampleEntity(uri = uri, mediaStoreId = (1101 + idx).toLong()) } +
                    listOf(
                        sampleEntity(uri = openableContentUri, mediaStoreId = 1190L, title = "Openable Direct"),
                        sampleEntity(uri = trashedUri, mediaStoreId = 1192L, title = "In Trash")
                    )
            )
            dao.insertImportedTrack(
                ImportedTrackEntity(
                    trackUri = existingFileUri,
                    title = "Existing Local",
                    artist = "Artist",
                    album = "Album",
                    folderName = "Folder",
                    durationMs = 120_000L,
                    sizeBytes = 3L,
                    mimeType = "audio/mpeg",
                    addedAt = 1_700_000_000_000L
                )
            )
            dao.recordPlay(trashedUri, playedAtMs = 1_700_000_000L, listenedMs = 30_000L, source = "Songs")

            // Omit openableContentUri from knownPresentMediaUris -> direct openAssetFileDescriptor must save it
            val removed = repo.repairOrphanedLibraryData(
                context = context,
                knownPresentMediaUris = liveUris.toSet(),
                knownTrashedUris = setOf(trashedUri),
                hasAudioPermission = true,
                hasCompletedPostMigrationScan = true
            )

            assertEquals(0, removed)
            val allSongs = dao.getAllSongsSync().associateBy { it.contentUri }
            assertEquals(12, allSongs.size)
            assertTrue(openableContentUri in allSongs)
            assertTrue(allSongs.getValue(trashedUri).isTrashed)
            assertTrue(existingFileUri in dao.getAllImportedTrackUrisSync())
            assertEquals(listOf(trashedUri), dao.getAllPlayEventSongIdsSync())
        } finally {
            existingFile.delete()
        }
    }

    @Test
    fun repairOrphanedLibraryData_cleansSingleGenuinelyMissingFileAndLogsPreviewBeforeRemoval() = runBlocking {
        val dao = db.musicDao()
        val liveUris = (1..9).map { "content://media/external/audio/media/${1200 + it}" }
        val trashedUri = "content://media/external/audio/media/1250"
        val orphanUri = "content://media/external/audio/media/1299"

        dao.upsertSongs(
            liveUris.mapIndexed { idx, uri ->
                sampleEntity(uri = uri, mediaStoreId = (1201 + idx).toLong(), title = "Live Track $idx")
            } + listOf(
                sampleEntity(uri = trashedUri, mediaStoreId = 1250L, title = "Recently Deleted Track"),
                sampleEntity(uri = orphanUri, mediaStoreId = 1299L, title = "Gone Missing Track")
            )
        )
        dao.recordPlay(orphanUri, playedAtMs = 1_700_000_000L, listenedMs = 30_000L, source = "Songs")
        dao.addFavorite(FavoriteTrackEntity(trackUri = orphanUri))
        val playlistId = dao.insertPlaylist(PlaylistEntity(name = "Mix"))
        dao.addTracksToPlaylistBatch(playlistId, listOf(liveUris.first(), orphanUri))

        // 1 missing out of 10 active songs = 10% (within <= 10% and <= 20 limits),
        // content URI cannot be opened and file does not exist
        val removed = repo.repairOrphanedLibraryData(
            context = context,
            knownPresentMediaUris = liveUris.toSet(),
            knownTrashedUris = setOf(trashedUri),
            hasAudioPermission = true,
            hasCompletedPostMigrationScan = true
        )

        assertEquals(1, removed)
        val remaining = dao.getAllSongsSync().associateBy { it.contentUri }
        assertEquals(10, remaining.size)
        assertFalse(orphanUri in remaining)
        assertTrue(remaining.getValue(trashedUri).isTrashed)
        assertTrue(dao.getAllFavoriteUrisSync().isEmpty())
        assertTrue(dao.getAllPlayEventSongIdsSync().isEmpty())
        assertEquals(listOf(liveUris.first()), dao.getPlaylistTracksSync(playlistId).map { it.trackUri })

        val events = AppDiagnosticsLog.events.value
        val removingEv = events.firstOrNull {
            it.message.contains("orphan_repair_removing count=1 titles=Gone Missing Track")
        }
        val removedEv = events.firstOrNull { it.message.contains("orphan_repair removed=1") }
        assertTrue("Expected pre-removal Diagnostics log, got: $events", removingEv != null)
        assertTrue("Expected post-removal Diagnostics log, got: $events", removedEv != null)
        assertTrue(
            "Expected pre-removal line to be logged before removal line",
            removingEv!!.id < removedEv!!.id
        )
    }

    @Test
    fun repairOrphanedLibraryData_skipsBeforeFirstPostMigrationScan_thenProceedsOnceMarkedComplete() = runBlocking {
        val dao = db.musicDao()
        val prefs = PreferencesRepository(context)
        prefs.markPostMigrationV10ScanCompleted(false)

        val liveUris = (1..9).map { "content://media/external/audio/media/${1300 + it}" }
        val orphanUri = "content://media/external/audio/media/1399"
        dao.upsertSongs(
            liveUris.mapIndexed { idx, uri ->
                sampleEntity(uri = uri, mediaStoreId = (1301 + idx).toLong(), title = "Live $idx")
            } + sampleEntity(uri = orphanUri, mediaStoreId = 1399L, title = "Orphan Before First Scan")
        )

        // Default DataStore flag is false -> must skip and leave all 10 songs untouched
        val removedBefore = repo.repairOrphanedLibraryData(
            context = context,
            knownPresentMediaUris = liveUris.toSet(),
            knownTrashedUris = emptySet(),
            hasAudioPermission = true
        )
        assertEquals(0, removedBefore)
        assertEquals(10, dao.getAllSongsSync().size)
        assertTrue(
            AppDiagnosticsLog.formatAllForCopy().contains("orphan_repair_skipped reason=post_migration_scan_not_completed")
        )

        // After the first post-migration full scan completes, repair can clean the confirmed orphan
        prefs.markPostMigrationV10ScanCompleted(true)
        val removedAfter = repo.repairOrphanedLibraryData(
            context = context,
            knownPresentMediaUris = liveUris.toSet(),
            knownTrashedUris = emptySet(),
            hasAudioPermission = true
        )
        assertEquals(1, removedAfter)
        assertEquals(9, dao.getAllSongsSync().size)
        assertFalse(orphanUri in dao.getAllSongsSync().map { it.contentUri })
    }

    @Test
    fun repairOrphanedLibraryData_skipsWhenAnyLibraryStorageVolumeIsUnmounted() = runBlocking {
        val dao = db.musicDao()
        val liveUris = (1..9).map { "content://media/external/audio/media/${1400 + it}" }
        val sdCardSongUri = "content://media/external/audio/media/1499"
        dao.upsertSongs(
            liveUris.mapIndexed { idx, uri ->
                sampleEntity(uri = uri, mediaStoreId = (1401 + idx).toLong(), title = "Primary Track $idx")
            } + sampleEntity(uri = sdCardSongUri, mediaStoreId = 1499L, title = "SD Card Song")
        )

        // 1. SD card volume is present in StorageManager but in UNMOUNTED state
        val removedUnmountedSd = repo.repairOrphanedLibraryData(
            context = context,
            knownPresentMediaUris = liveUris.toSet(),
            knownTrashedUris = emptySet(),
            hasAudioPermission = true,
            hasCompletedPostMigrationScan = true,
            recordedLibraryVolumes = setOf("external_primary", "1234-5678"),
            storageVolumesProvider = {
                listOf(
                    StorageVolumeSnapshot(
                        isPrimary = true,
                        state = Environment.MEDIA_MOUNTED,
                        mediaStoreVolumeName = "external_primary",
                        uuid = null,
                        directoryPath = "/storage/emulated/0"
                    ),
                    StorageVolumeSnapshot(
                        isPrimary = false,
                        state = Environment.MEDIA_UNMOUNTED,
                        mediaStoreVolumeName = "1234-5678",
                        uuid = "1234-5678",
                        directoryPath = "/storage/1234-5678"
                    )
                )
            }
        )
        assertEquals(0, removedUnmountedSd)
        assertEquals(10, dao.getAllSongsSync().size)
        assertTrue(
            AppDiagnosticsLog.formatAllForCopy().contains("orphan_repair_skipped reason=storage_volume_not_mounted")
        )

        // 2. SD card volume was physically ejected (absent from StorageManager.storageVolumes)
        AppDiagnosticsLog.clearForTesting()
        val removedEjectedSd = repo.repairOrphanedLibraryData(
            context = context,
            knownPresentMediaUris = liveUris.toSet(),
            knownTrashedUris = emptySet(),
            hasAudioPermission = true,
            hasCompletedPostMigrationScan = true,
            recordedLibraryVolumes = setOf("external_primary", "1234-5678"),
            storageVolumesProvider = {
                listOf(
                    StorageVolumeSnapshot(
                        isPrimary = true,
                        state = Environment.MEDIA_MOUNTED,
                        mediaStoreVolumeName = "external_primary",
                        uuid = null,
                        directoryPath = "/storage/emulated/0"
                    )
                )
            }
        )
        assertEquals(0, removedEjectedSd)
        assertEquals(10, dao.getAllSongsSync().size)
        assertTrue(
            AppDiagnosticsLog.formatAllForCopy().contains("orphan_repair_skipped reason=storage_volume_not_mounted")
        )
    }

    @Test
    fun repairOrphanedLibraryData_treatsProviderErrorsAsUnknown_andOnlyRemovesConfirmedFileNotFound() = runBlocking {
        val dao = db.musicDao()
        val liveUris = (1..15).map { "content://media/external/audio/media/${1500 + it}" }
        val illegalArgUri = "content://media/external/audio/media/1591"
        val securityErrUri = "content://media/external/audio/media/1592"
        val genericErrUri = "content://media/external/audio/media/1593"
        val nullAfdUri = "content://media/external/audio/media/1594"
        val genuineMissingUri = "content://media/external/audio/media/1595"

        val errorProvider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?
            ): Cursor? = null

            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                queryArgs: Bundle?,
                cancellationSignal: CancellationSignal?
            ): Cursor? = null

            override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
                val str = uri.toString()
                return when {
                    str.endsWith("/1591") -> throw IllegalArgumentException("Bad volume")
                    str.endsWith("/1592") -> throw SecurityException("Permission temporarily revoked")
                    str.endsWith("/1593") -> throw IllegalStateException("Transient provider failure")
                    str.endsWith("/1594") -> null
                    str.endsWith("/1595") -> throw FileNotFoundException("Really deleted")
                    else -> throw FileNotFoundException("Not found")
                }
            }

            override fun getType(uri: Uri): String = "audio/mpeg"
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
        }
        errorProvider.attachInfo(context, ProviderInfo().apply { authority = "media" })
        ShadowContentResolver.registerProviderInternal("media", errorProvider)

        dao.upsertSongs(
            liveUris.mapIndexed { idx, uri ->
                sampleEntity(uri = uri, mediaStoreId = (1501 + idx).toLong(), title = "Live $idx")
            } + listOf(
                sampleEntity(uri = illegalArgUri, mediaStoreId = 1591L, title = "IllegalArg Track"),
                sampleEntity(uri = securityErrUri, mediaStoreId = 1592L, title = "SecurityErr Track"),
                sampleEntity(uri = genericErrUri, mediaStoreId = 1593L, title = "GenericErr Track"),
                sampleEntity(uri = nullAfdUri, mediaStoreId = 1594L, title = "NullAfd Track"),
                sampleEntity(uri = genuineMissingUri, mediaStoreId = 1595L, title = "Genuine Missing Track")
            )
        )

        val removed = repo.repairOrphanedLibraryData(
            context = context,
            knownPresentMediaUris = liveUris.toSet(),
            knownTrashedUris = emptySet(),
            hasAudioPermission = true,
            hasCompletedPostMigrationScan = true
        )

        assertEquals(1, removed)
        val remainingUris = dao.getAllSongsSync().map { it.contentUri }.toSet()
        assertTrue(illegalArgUri in remainingUris)
        assertTrue(securityErrUri in remainingUris)
        assertTrue(genericErrUri in remainingUris)
        assertTrue(nullAfdUri in remainingUris)
        assertFalse(genuineMissingUri in remainingUris)
    }

    @Test
    fun recentlyDeleted_emptyTrashAction_confirmsAndDeletesAllTrashedSongs() {
        var permanentDeleteCalledWith: List<String> = emptyList()
        val trashed = listOf(
            TrashedSong(
                id = 1L,
                contentUri = "content://media/external/audio/media/1",
                title = "Track One",
                artist = "Artist One",
                durationMs = 180_000L,
                dateExpiresSec = 1_800_000_000L,
                expiresLabel = "29 days left"
            ),
            TrashedSong(
                id = 2L,
                contentUri = "content://media/external/audio/media/2",
                title = "Track Two",
                artist = "Artist Two",
                durationMs = 200_000L,
                dateExpiresSec = 1_800_000_000L,
                expiresLabel = "29 days left"
            )
        )

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                RecentlyDeletedScreen(
                    trashedSongs = trashed,
                    isLoading = false,
                    hasMiniPlayer = false,
                    onBack = {},
                    onRefresh = {},
                    onRestoreSongs = {},
                    onPermanentDeleteSongs = { uris -> permanentDeleteCalledWith = uris }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("recently_deleted_overflow_button").performClick()
        composeRule.onNodeWithTag("empty_recently_deleted_menu_item").performClick()
        composeRule.onNodeWithText("Empty Recently deleted?").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_permanent_delete_button").performClick()

        assertEquals(
            listOf(
                "content://media/external/audio/media/1",
                "content://media/external/audio/media/2"
            ),
            permanentDeleteCalledWith
        )
    }
}
