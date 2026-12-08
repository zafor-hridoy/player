package com.example.data.media

import android.net.Uri
import androidx.paging.PagingSource
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.FavoriteTrackEntity
import com.example.data.local.HiddenTrackEntity
import com.example.data.local.MusicDao
import com.example.data.local.PlayEventEntity
import com.example.data.local.PlayEventHistoryRow
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistTrackEntity
import com.example.data.local.SearchIndexEntity
import com.example.data.local.SongEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

data class DeletedPlaylistSnapshot(
    val playlist: PlaylistEntity,
    val tracks: List<PlaylistTrackEntity>
)

class MusicRepository(
    private val dao: MusicDao,
    private val scanner: MediaStoreScanner
) {
    val songsFlow: Flow<List<SongEntity>> = dao.observeSongs()
    val playlistsFlow: Flow<List<PlaylistEntity>> = dao.observePlaylists()
    val playlistTracksFlow: Flow<List<PlaylistTrackEntity>> = dao.observeAllPlaylistTracks()
    val favoriteUrisFlow: Flow<List<String>> = dao.observeFavoriteUris()
    val importedTracksFlow = dao.observeImportedTracks()
    val downloadRecordsFlow: Flow<List<DownloadRecordEntity>> = dao.observeDownloadRecords()
    val visiblePlayEventsFlow: Flow<List<PlayEventEntity>> = dao.observeVisiblePlayEvents()
    val hiddenTracksFlow: Flow<List<HiddenTrackEntity>> = dao.observeHiddenTracks()

    fun historyPagingSource(): PagingSource<Int, PlayEventHistoryRow> = dao.pagingSourceHistory()

    suspend fun clearListeningHistory() {
        dao.clearListeningHistory()
    }

    suspend fun scanDeviceTracks(
        excludedFolders: Set<String> = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET,
        hideMessagingAudio: Boolean = true,
        onProgressCount: ((Int) -> Unit)? = null
    ): ScanResult =
        scanner.scanDeviceAudio(
            excludedFolders = excludedFolders,
            hideMessagingAudio = hideMessagingAudio,
            onProgressCount = onProgressCount
        )

    suspend fun upsertSongs(songs: List<SongEntity>) {
        if (songs.isEmpty()) return
        val grouped = DuplicateSongGrouper.assignSongEntityGroupIds(songs)
        dao.upsertSongsPreservingStats(grouped)
    }

    suspend fun syncScannedSongs(
        songs: List<SongEntity>,
        excludedUris: Set<String> = emptySet(),
        hasAudioPermission: Boolean = true
    ) {
        if (songs.isNotEmpty()) {
            val grouped = DuplicateSongGrouper.assignSongEntityGroupIds(songs)
            dao.upsertSongsPreservingStats(grouped)
        }
        if (excludedUris.isNotEmpty()) {
            excludedUris.chunked(500).forEach { chunk ->
                dao.deleteSongsByUris(chunk)
            }
        }
        if (hasAudioPermission) {
            val importedUris = dao.observeImportedTracks().first().mapTo(HashSet()) { it.trackUri }
            val activeScannedUris = songs.mapTo(HashSet(songs.size)) { it.contentUri }
            val staleUris = dao.getAllSongsSync()
                .asSequence()
                .map { it.contentUri }
                .filter { uri -> uri !in activeScannedUris && uri !in importedUris }
                .toList()
            if (staleUris.isNotEmpty()) {
                staleUris.chunked(500).forEach { chunk ->
                    dao.deleteSongsByUris(chunk)
                }
            }
        }
    }

    /**
     * Backfills displayTitle and displayArtist in Room for any existing songs or imported tracks
     * whose stored metadata is missing, uses old casing, or was parsed with an older parser version.
     */
    suspend fun backfillSongMetadata() {
        val existingSongs = dao.getAllSongsSync()
        val imported = dao.observeImportedTracks().first()
        val byUri = existingSongs.associateBy { it.contentUri }.toMutableMap()

        val knownArtists = buildSet {
            existingSongs.forEach { song ->
                if (!TrackMetadataParser.isMissingArtist(song.rawArtist)) add(song.rawArtist)
            }
            imported.forEach { imp ->
                if (!TrackMetadataParser.isMissingArtist(imp.artist)) add(imp.artist)
            }
        }

        val toUpsert = mutableListOf<SongEntity>()

        existingSongs.forEach { song ->
            val needsParse = song.displayTitle.isBlank() ||
                song.displayArtist.isBlank() ||
                song.displayArtist == "Unknown Artist" ||
                song.metadataVersion < TrackMetadataParser.METADATA_VERSION ||
                song.groupId.isBlank()
            if (needsParse) {
                val parsed = TrackMetadataParser.parse(
                    rawTitle = song.rawTitle.ifBlank { song.displayTitle },
                    rawArtist = song.rawArtist,
                    album = song.album,
                    folderName = song.folderName,
                    knownArtists = knownArtists
                )
                val updated = song.copy(
                    displayTitle = parsed.title,
                    displayArtist = parsed.artist,
                    metadataVersion = TrackMetadataParser.METADATA_VERSION
                )
                byUri[updated.contentUri] = updated
                toUpsert.add(updated)
            }
        }

        imported.forEach { imp ->
            if (!byUri.containsKey(imp.trackUri)) {
                val parsed = TrackMetadataParser.parse(
                    rawTitle = imp.title,
                    rawArtist = imp.artist,
                    album = imp.album,
                    folderName = imp.folderName,
                    knownArtists = knownArtists
                )
                val entity = SongEntity(
                    contentUri = imp.trackUri,
                    mediaStoreId = 0L,
                    rawTitle = imp.title,
                    rawArtist = imp.artist,
                    displayTitle = parsed.title,
                    displayArtist = parsed.artist,
                    album = imp.album,
                    folderName = imp.folderName,
                    mimeType = imp.mimeType,
                    durationMs = imp.durationMs,
                    sizeBytes = imp.sizeBytes,
                    albumArtUri = null,
                    dateAddedSec = imp.addedAt / 1000L,
                    relativePath = "",
                    metadataVersion = TrackMetadataParser.METADATA_VERSION
                )
                byUri[entity.contentUri] = entity
                toUpsert.add(entity)
            }
        }

        if (byUri.isNotEmpty()) {
            val allRegrouped = DuplicateSongGrouper.assignSongEntityGroupIds(byUri.values.toList())
            val needsSave = allRegrouped.filter { regrouped ->
                val orig = existingSongs.firstOrNull { it.contentUri == regrouped.contentUri }
                orig != regrouped
            }
            if (needsSave.isNotEmpty()) {
                dao.upsertSongsPreservingStats(needsSave)
            }
        } else if (toUpsert.isNotEmpty()) {
            dao.upsertSongsPreservingStats(DuplicateSongGrouper.assignSongEntityGroupIds(toUpsert))
        }
    }

    suspend fun importAudioFile(uri: Uri): Boolean {
        val extracted = scanner.extractSafTrack(uri) ?: return false
        dao.insertImportedTrack(extracted.first)
        dao.upsertSongsPreservingStats(listOf(extracted.second))
        return true
    }

    suspend fun createPlaylist(name: String): Long {
        val clean = name.trim()
        if (clean.isEmpty()) return -1L
        return dao.insertPlaylist(PlaylistEntity(name = clean))
    }

    suspend fun renamePlaylist(playlistId: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isNotEmpty()) {
            dao.renamePlaylist(playlistId, clean)
        }
    }

    suspend fun deletePlaylistWithSnapshot(playlistId: Long): DeletedPlaylistSnapshot? {
        val playlist = dao.getPlaylistById(playlistId) ?: return null
        val tracks = dao.getPlaylistTracksSync(playlistId)
        dao.deletePlaylist(playlistId)
        return DeletedPlaylistSnapshot(playlist = playlist, tracks = tracks)
    }

    suspend fun restorePlaylist(snapshot: DeletedPlaylistSnapshot) {
        dao.restorePlaylistWithTracks(snapshot.playlist, snapshot.tracks)
    }

    suspend fun addTrackToPlaylist(playlistId: Long, trackUri: String): Boolean {
        val exists = dao.countTrackInPlaylist(playlistId, trackUri) > 0
        if (exists) return false
        val nextPos = dao.getMaxPlaylistPosition(playlistId) + 1
        dao.insertPlaylistTrack(
            PlaylistTrackEntity(
                playlistId = playlistId,
                trackUri = trackUri,
                position = nextPos
            )
        )
        return true
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackUri: String) {
        dao.removeTrackFromPlaylist(playlistId, trackUri)
    }

    suspend fun reorderPlaylistTracks(playlistId: Long, orderedTrackUris: List<String>) {
        dao.reorderPlaylistTracks(playlistId, orderedTrackUris)
    }

    suspend fun toggleFavorite(trackUri: String, currentlyFavorite: Boolean) {
        if (currentlyFavorite) {
            dao.removeFavorite(trackUri)
        } else {
            dao.addFavorite(FavoriteTrackEntity(trackUri = trackUri))
        }
    }

    suspend fun recordDownload(id: String, fileName: String, savedUri: String, sourceUrl: String) {
        dao.insertDownloadRecord(
            DownloadRecordEntity(
                id = id,
                fileName = fileName,
                savedUri = savedUri,
                sourceUrl = sourceUrl
            )
        )
    }

    suspend fun hideTracks(tracks: List<HiddenTrackEntity>) {
        if (tracks.isEmpty()) return
        dao.insertHiddenTracks(tracks)
    }

    suspend fun unhideTracks(trackUris: List<String>) {
        if (trackUris.isEmpty()) return
        dao.deleteHiddenTracks(trackUris)
    }

    suspend fun restoreAllHiddenTracks() {
        dao.clearHiddenTracks()
    }

    suspend fun deleteTracksCompletely(trackUris: List<String>) {
        dao.deleteTracksCompletely(trackUris)
    }

    suspend fun replaceSearchIndex(entries: List<SearchIndexEntity>) {
        dao.replaceSearchIndex(entries)
    }

    suspend fun searchIndexFts(ftsQuery: String): List<SearchIndexEntity> =
        dao.searchIndexFts(ftsQuery)

    suspend fun getAllSearchIndexEntries(): List<SearchIndexEntity> =
        dao.getAllSearchIndexEntries()
}
