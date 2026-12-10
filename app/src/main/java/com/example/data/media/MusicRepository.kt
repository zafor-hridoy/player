package com.example.data.media

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

@Immutable
data class DeletedPlaylistSnapshot(
    val playlist: PlaylistEntity,
    val tracks: List<PlaylistTrackEntity>
)

@Stable
class MusicRepository(
    private val dao: MusicDao,
    private val scanner: MediaStoreScanner
) {
    val songsFlow: Flow<List<SongEntity>> = dao.observeSongs().distinctUntilChanged()
    val playlistsFlow: Flow<List<PlaylistEntity>> = dao.observePlaylists().distinctUntilChanged()
    val playlistTracksFlow: Flow<List<PlaylistTrackEntity>> = dao.observeAllPlaylistTracks().distinctUntilChanged()
    val favoriteUrisFlow: Flow<List<String>> = dao.observeFavoriteUris().distinctUntilChanged()
    val importedTracksFlow = dao.observeImportedTracks().distinctUntilChanged()
    val downloadRecordsFlow: Flow<List<DownloadRecordEntity>> = dao.observeDownloadRecords().distinctUntilChanged()
    val visiblePlayEventsFlow: Flow<List<PlayEventEntity>> = dao.observeVisiblePlayEvents().distinctUntilChanged()
    val hiddenTracksFlow: Flow<List<HiddenTrackEntity>> = dao.observeHiddenTracks().distinctUntilChanged()

    @Volatile
    private var cachedKnownArtists: Set<String>? = null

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
        val existingSongs = dao.getAllSongsSync()
        val existingByUri = existingSongs.associateBy { it.contentUri }
        val grouped = if (songs.isNotEmpty()) {
            val knownArtists = TrackMetadataParser.collectKnownArtists(
                songs.map { it.rawTitle.ifBlank { it.displayTitle } to it.rawArtist }
            )
            cachedKnownArtists = knownArtists
            val reconciled = songs.map { song ->
                val prev = existingByUri[song.contentUri]
                val effectiveUseOriginal = song.useOriginalTitle || (prev?.useOriginalTitle == true)
                val effectiveSwap = song.swapTitleArtist || (prev?.swapTitleArtist == true)
                if (effectiveUseOriginal || effectiveSwap) {
                    val parsed = TrackMetadataParser.parse(
                        rawTitle = song.rawTitle.ifBlank { song.displayTitle },
                        rawArtist = song.rawArtist,
                        album = song.album,
                        folderName = song.folderName,
                        knownArtists = knownArtists,
                        useOriginalTitle = effectiveUseOriginal,
                        swapTitleArtist = effectiveSwap
                    )
                    song.copy(
                        useOriginalTitle = effectiveUseOriginal,
                        swapTitleArtist = effectiveSwap,
                        displayTitle = parsed.title,
                        displayArtist = parsed.artist,
                        metadataVersion = TrackMetadataParser.METADATA_VERSION
                    )
                } else {
                    song
                }
            }
            DuplicateSongGrouper.assignSongEntityGroupIds(reconciled)
        } else {
            emptyList()
        }

        val urisToDelete = buildSet {
            addAll(excludedUris)
            if (hasAudioPermission) {
                val importedUris = dao.getAllImportedTrackUrisSync().toHashSet()
                val activeScannedUris = songs.mapTo(HashSet(songs.size)) { it.contentUri }
                existingSongs.forEach { existing ->
                    val uri = existing.contentUri
                    if (uri !in activeScannedUris && uri !in importedUris) {
                        add(uri)
                    }
                }
            }
        }.toList()

        dao.syncScannedSongsTransaction(
            groupedSongs = grouped,
            urisToDelete = urisToDelete
        )
    }

    /**
     * Backfills displayTitle and displayArtist in Room for any existing songs or imported tracks
     * whose stored metadata is missing, uses old casing, or was parsed with an older parser version,
     * while respecting each song's [SongEntity.useOriginalTitle] and [SongEntity.swapTitleArtist] flags.
     */
    suspend fun backfillSongMetadata() {
        val existingSongs = dao.getAllSongsSync()
        val imported = dao.observeImportedTracks().first()
        val byUri = existingSongs.associateBy { it.contentUri }.toMutableMap()

        val knownArtists = TrackMetadataParser.collectKnownArtists(
            existingSongs.map { it.rawTitle.ifBlank { it.displayTitle } to it.rawArtist } +
                imported.map { it.title to it.artist }
        )
        cachedKnownArtists = knownArtists

        val toUpsert = mutableListOf<SongEntity>()

        existingSongs.forEach { song ->
            val parsed = TrackMetadataParser.parse(
                rawTitle = song.rawTitle.ifBlank { song.displayTitle },
                rawArtist = song.rawArtist,
                album = song.album,
                folderName = song.folderName,
                knownArtists = knownArtists,
                useOriginalTitle = song.useOriginalTitle,
                swapTitleArtist = song.swapTitleArtist
            )
            val needsUpdate = song.displayTitle != parsed.title ||
                song.displayArtist != parsed.artist ||
                song.metadataVersion < TrackMetadataParser.METADATA_VERSION ||
                song.groupId.isBlank()
            if (needsUpdate) {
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
            val existingByUri = existingSongs.associateBy { it.contentUri }
            val needsSave = allRegrouped.filter { regrouped ->
                existingByUri[regrouped.contentUri] != regrouped
            }
            if (needsSave.isNotEmpty()) {
                dao.upsertSongsPreservingStats(needsSave)
            }
        } else if (toUpsert.isNotEmpty()) {
            dao.upsertSongsPreservingStats(DuplicateSongGrouper.assignSongEntityGroupIds(toUpsert))
        }
    }

    private suspend fun getOrLoadKnownArtists(): Set<String> {
        cachedKnownArtists?.let { return it }
        val allSongs = dao.getAllSongsSync()
        val loaded = TrackMetadataParser.collectKnownArtists(
            allSongs.map { it.rawTitle.ifBlank { it.displayTitle } to it.rawArtist }
        )
        cachedKnownArtists = loaded
        return loaded
    }

    /**
     * Sets the per-song [useOriginalTitle] flag in Room and recomputes [SongEntity.displayTitle]
     * and [SongEntity.displayArtist] immediately while preserving [SongEntity.swapTitleArtist].
     */
    suspend fun setUseOriginalTitle(
        contentUri: String,
        useOriginalTitle: Boolean,
        fallbackTrack: com.example.data.model.AudioTrack? = null
    ): SongEntity? {
        val knownArtists = getOrLoadKnownArtists()
        val existing = dao.getSongByUriSync(contentUri)
        if (existing != null) {
            val parsed = TrackMetadataParser.parse(
                rawTitle = existing.rawTitle.ifBlank { existing.displayTitle },
                rawArtist = existing.rawArtist,
                album = existing.album,
                folderName = existing.folderName,
                knownArtists = knownArtists,
                useOriginalTitle = useOriginalTitle,
                swapTitleArtist = existing.swapTitleArtist
            )
            dao.updateSongOriginalTitlePreference(
                contentUri = contentUri,
                useOriginalTitle = useOriginalTitle,
                displayTitle = parsed.title,
                displayArtist = parsed.artist,
                metadataVersion = TrackMetadataParser.METADATA_VERSION
            )
            return existing.copy(
                useOriginalTitle = useOriginalTitle,
                displayTitle = parsed.title,
                displayArtist = parsed.artist,
                metadataVersion = TrackMetadataParser.METADATA_VERSION
            )
        } else if (fallbackTrack != null) {
            val parsed = TrackMetadataParser.parse(
                rawTitle = fallbackTrack.title,
                rawArtist = fallbackTrack.artist,
                album = fallbackTrack.album,
                folderName = fallbackTrack.folderName,
                knownArtists = knownArtists,
                useOriginalTitle = useOriginalTitle,
                swapTitleArtist = fallbackTrack.swapTitleArtist
            )
            val created = SongEntity(
                contentUri = fallbackTrack.contentUri,
                mediaStoreId = fallbackTrack.id.coerceAtLeast(0L),
                rawTitle = fallbackTrack.title,
                rawArtist = fallbackTrack.artist,
                displayTitle = parsed.title,
                displayArtist = parsed.artist,
                album = fallbackTrack.album,
                folderName = fallbackTrack.folderName,
                mimeType = fallbackTrack.mimeType,
                durationMs = fallbackTrack.durationMs,
                sizeBytes = fallbackTrack.sizeBytes,
                albumArtUri = fallbackTrack.albumArtUri,
                dateAddedSec = fallbackTrack.dateAddedSec,
                relativePath = fallbackTrack.relativePath,
                metadataVersion = TrackMetadataParser.METADATA_VERSION,
                groupId = fallbackTrack.groupId.ifBlank { fallbackTrack.contentUri },
                useOriginalTitle = useOriginalTitle,
                swapTitleArtist = fallbackTrack.swapTitleArtist
            )
            dao.upsertSong(created)
            return created
        }
        return null
    }

    /**
     * Sets the per-song [swapTitleArtist] flag in Room and recomputes [SongEntity.displayTitle]
     * and [SongEntity.displayArtist] immediately while respecting [SongEntity.useOriginalTitle].
     */
    suspend fun setSwapTitleArtist(
        contentUri: String,
        swapTitleArtist: Boolean,
        fallbackTrack: com.example.data.model.AudioTrack? = null
    ): SongEntity? {
        val knownArtists = getOrLoadKnownArtists()
        val existing = dao.getSongByUriSync(contentUri)
        if (existing != null) {
            val parsed = TrackMetadataParser.parse(
                rawTitle = existing.rawTitle.ifBlank { existing.displayTitle },
                rawArtist = existing.rawArtist,
                album = existing.album,
                folderName = existing.folderName,
                knownArtists = knownArtists,
                useOriginalTitle = existing.useOriginalTitle,
                swapTitleArtist = swapTitleArtist
            )
            dao.updateSongTitleArtistSwap(
                contentUri = contentUri,
                swapTitleArtist = swapTitleArtist,
                displayTitle = parsed.title,
                displayArtist = parsed.artist,
                metadataVersion = TrackMetadataParser.METADATA_VERSION
            )
            return existing.copy(
                swapTitleArtist = swapTitleArtist,
                displayTitle = parsed.title,
                displayArtist = parsed.artist,
                metadataVersion = TrackMetadataParser.METADATA_VERSION
            )
        } else if (fallbackTrack != null) {
            val parsed = TrackMetadataParser.parse(
                rawTitle = fallbackTrack.title,
                rawArtist = fallbackTrack.artist,
                album = fallbackTrack.album,
                folderName = fallbackTrack.folderName,
                knownArtists = knownArtists,
                useOriginalTitle = fallbackTrack.useOriginalTitle,
                swapTitleArtist = swapTitleArtist
            )
            val created = SongEntity(
                contentUri = fallbackTrack.contentUri,
                mediaStoreId = fallbackTrack.id.coerceAtLeast(0L),
                rawTitle = fallbackTrack.title,
                rawArtist = fallbackTrack.artist,
                displayTitle = parsed.title,
                displayArtist = parsed.artist,
                album = fallbackTrack.album,
                folderName = fallbackTrack.folderName,
                mimeType = fallbackTrack.mimeType,
                durationMs = fallbackTrack.durationMs,
                sizeBytes = fallbackTrack.sizeBytes,
                albumArtUri = fallbackTrack.albumArtUri,
                dateAddedSec = fallbackTrack.dateAddedSec,
                relativePath = fallbackTrack.relativePath,
                metadataVersion = TrackMetadataParser.METADATA_VERSION,
                groupId = fallbackTrack.groupId.ifBlank { fallbackTrack.contentUri },
                useOriginalTitle = fallbackTrack.useOriginalTitle,
                swapTitleArtist = swapTitleArtist
            )
            dao.upsertSong(created)
            return created
        }
        return null
    }

    suspend fun importAudioFile(uri: Uri): Boolean {
        val extracted = scanner.extractSafTrack(uri) ?: return false
        dao.insertImportedTrackAndSong(extracted.first, extracted.second)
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
        return dao.addTracksToPlaylistBatch(playlistId, listOf(com.example.data.model.canonicalContentUri(trackUri))) > 0
    }

    suspend fun addTracksToPlaylist(playlistId: Long, trackUris: List<String>): Int {
        return dao.addTracksToPlaylistBatch(playlistId, trackUris.map { com.example.data.model.canonicalContentUri(it) })
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackUri: String) {
        dao.removeTrackFromPlaylist(playlistId, com.example.data.model.canonicalContentUri(trackUri))
    }

    suspend fun reorderPlaylistTracks(playlistId: Long, orderedTrackUris: List<String>) {
        dao.reorderPlaylistTracks(playlistId, orderedTrackUris.map { com.example.data.model.canonicalContentUri(it) })
    }

    suspend fun toggleFavorite(trackUri: String, currentlyFavorite: Boolean) {
        val canonical = com.example.data.model.canonicalContentUri(trackUri)
        if (currentlyFavorite) {
            dao.removeFavorite(canonical)
            if (canonical != trackUri) dao.removeFavorite(trackUri)
        } else {
            dao.addFavorite(FavoriteTrackEntity(trackUri = canonical))
        }
    }

    suspend fun setFavoritesBatch(trackUris: List<String>, makeFavorite: Boolean) {
        dao.setFavoritesBatch(trackUris.map { com.example.data.model.canonicalContentUri(it) }, makeFavorite)
    }

    suspend fun recordDownload(id: String, fileName: String, savedUri: String, sourceUrl: String) {
        dao.insertDownloadRecord(
            DownloadRecordEntity(
                id = id,
                fileName = fileName,
                savedUri = com.example.data.model.canonicalContentUri(savedUri),
                sourceUrl = sourceUrl
            )
        )
    }

    suspend fun hideTracks(tracks: List<HiddenTrackEntity>) {
        if (tracks.isEmpty()) return
        dao.insertHiddenTracks(
            tracks.map { it.copy(trackUri = com.example.data.model.canonicalContentUri(it.trackUri)) }
        )
    }

    suspend fun unhideTracks(trackUris: List<String>) {
        if (trackUris.isEmpty()) return
        val normalized = trackUris.flatMap { uri ->
            val canonical = com.example.data.model.canonicalContentUri(uri)
            if (canonical == uri) listOf(canonical) else listOf(uri, canonical)
        }.distinct()
        normalized.chunked(500).forEach { chunk ->
            dao.deleteHiddenTracks(chunk)
        }
    }

    suspend fun restoreAllHiddenTracks() {
        dao.clearHiddenTracks()
    }

    suspend fun deleteTracksCompletely(trackUris: List<String>) {
        val normalized = trackUris.flatMap { uri ->
            val canonical = com.example.data.model.canonicalContentUri(uri)
            if (canonical == uri) listOf(canonical) else listOf(uri, canonical)
        }.distinct()
        dao.deleteTracksCompletely(normalized)
    }

    suspend fun replaceSearchIndex(entries: List<SearchIndexEntity>) {
        dao.replaceSearchIndex(entries)
    }

    suspend fun searchIndexFts(ftsQuery: String): List<SearchIndexEntity> {
        val trimmed = ftsQuery.trim()
        if (trimmed.isEmpty()) return emptyList()
        return runCatching { dao.searchIndexFts(trimmed) }.getOrDefault(emptyList())
    }

    suspend fun getAllSearchIndexEntries(): List<SearchIndexEntity> =
        dao.getAllSearchIndexEntries()
}
