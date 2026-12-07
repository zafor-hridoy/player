package com.example.data.media

import android.net.Uri
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.EqPresetEntity
import com.example.data.local.FavoriteTrackEntity
import com.example.data.local.MusicDao
import com.example.data.local.PlayHistoryEntity
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistTrackEntity
import kotlinx.coroutines.flow.Flow

data class DeletedPlaylistSnapshot(
    val playlist: PlaylistEntity,
    val tracks: List<PlaylistTrackEntity>
)

class MusicRepository(
    private val dao: MusicDao,
    private val scanner: MediaStoreScanner
) {
    val playlistsFlow: Flow<List<PlaylistEntity>> = dao.observePlaylists()
    val playlistTracksFlow: Flow<List<PlaylistTrackEntity>> = dao.observeAllPlaylistTracks()
    val favoriteUrisFlow: Flow<List<String>> = dao.observeFavoriteUris()
    val eqPresetsFlow: Flow<List<EqPresetEntity>> = dao.observeEqPresets()
    val importedTracksFlow = dao.observeImportedTracks()
    val downloadRecordsFlow: Flow<List<DownloadRecordEntity>> = dao.observeDownloadRecords()
    val playHistoryFlow: Flow<List<PlayHistoryEntity>> = dao.observePlayHistory()

    suspend fun scanDeviceTracks(excludedFolders: Set<String> = emptySet()): ScanResult =
        scanner.scanDeviceAudio(excludedFolders)

    suspend fun importAudioFile(uri: Uri): Boolean {
        val entity = scanner.extractSafTrack(uri) ?: return false
        dao.insertImportedTrack(entity)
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

    suspend fun saveCustomEqPreset(
        name: String,
        bandLevels: List<Int>,
        bassBoost: Int,
        virtualizer: Int
    ) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        dao.insertEqPreset(
            EqPresetEntity(
                name = clean,
                bandLevelsCsv = bandLevels.joinToString(","),
                bassBoost = bassBoost,
                virtualizer = virtualizer
            )
        )
    }

    suspend fun deleteCustomEqPreset(presetId: Long) {
        dao.deleteEqPreset(presetId)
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
}
