package com.example.data.media

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.paging.PagingSource
import com.example.data.local.PreferencesRepository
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
import com.example.data.model.canonicalContentUri
import com.example.data.model.canonicalTrackUri
import com.example.data.model.contentUriVariants
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException

@Immutable
data class DeletedPlaylistSnapshot(
    val playlist: PlaylistEntity,
    val tracks: List<PlaylistTrackEntity>
)

data class FallbackAudioMetadata(
    val displayName: String,
    val rawTitle: String,
    val rawArtist: String = "",
    val album: String = "Single / Unknown",
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val mimeType: String = "audio/mpeg",
    val relativePath: String = "Music/Encorde",
    val folderName: String = "Encorde"
)

data class StorageVolumeSnapshot(
    val isPrimary: Boolean,
    val state: String,
    val mediaStoreVolumeName: String? = null,
    val uuid: String? = null,
    val directoryPath: String? = null
) {
    val isMounted: Boolean
        get() = state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY

    fun normalizedVolumeKeys(): Set<String> = buildSet {
        if (isPrimary) {
            add("external_primary")
            add("primary")
        }
        mediaStoreVolumeName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        uuid?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { add(it) }
    }
}

@Stable
class MusicRepository(
    private val dao: MusicDao,
    private val scanner: MediaStoreScanner
) {
    val songsFlow: Flow<List<SongEntity>> = dao.observeActiveSongs().distinctUntilChanged()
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
        hasAudioPermission: Boolean = true,
        trashedUris: Set<String> = emptySet(),
        mediaStoreQueryFailed: Boolean = false
    ) {
        if (mediaStoreQueryFailed || !hasAudioPermission) return
        val existingSongs = dao.getAllSongsSync()
        val existingByUri = existingSongs.associateBy { canonicalContentUri(it.contentUri) }
        val normalizedTrashed = trashedUris.mapTo(HashSet(trashedUris.size)) { canonicalContentUri(it) }
        val grouped = if (songs.isNotEmpty()) {
            val knownArtists = TrackMetadataParser.collectKnownArtists(
                songs.map { it.rawTitle.ifBlank { it.displayTitle } to it.rawArtist }
            )
            cachedKnownArtists = knownArtists
            val reconciled = songs.map { rawSong ->
                val canonical = canonicalContentUri(rawSong.contentUri)
                val song = if (canonical == rawSong.contentUri) rawSong else rawSong.copy(contentUri = canonical)
                val prev = existingByUri[canonical]
                // Preserve user metadata overrides across rescans and restores from Trash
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

        val urisToDelete = excludedUris.toList()
        val urisToMarkTrashed = mutableListOf<String>()

        existingSongs.forEach { existing ->
            val uri = canonicalContentUri(existing.contentUri)
            if (uri in normalizedTrashed && !existing.isTrashed) {
                urisToMarkTrashed.add(uri)
            }
        }

        dao.syncScannedSongsTransaction(
            groupedSongs = grouped,
            urisToDelete = urisToDelete,
            urisToPurgeCompletely = emptyList()
        )
        if (urisToMarkTrashed.isNotEmpty()) {
            dao.setSongsTrashed(urisToMarkTrashed, trashed = true)
        }
    }

    /**
     * Backfills displayTitle and displayArtist in Room for any existing songs or imported tracks
     * whose stored metadata is missing, uses old casing, or was parsed with an older parser version,
     * while respecting each song's [SongEntity.useOriginalTitle] and [SongEntity.swapTitleArtist] flags.
     */
    suspend fun backfillSongMetadata() {
        val existingSongs = dao.getAllSongsSync()
        val imported = dao.observeImportedTracks().first()
        val byUri = existingSongs.associateBy { canonicalTrackUri(it.contentUri) }.toMutableMap()

        val activeSongs = existingSongs.filterNot { it.isTrashed }
        val knownArtists = TrackMetadataParser.collectKnownArtists(
            activeSongs.map { it.rawTitle.ifBlank { it.displayTitle } to it.rawArtist } +
                imported.map { it.title to it.artist }
        )
        cachedKnownArtists = knownArtists

        val toUpsert = mutableListOf<SongEntity>()

        activeSongs.forEach { song ->
            val canonical = canonicalTrackUri(song.contentUri)
            val parsed = TrackMetadataParser.parse(
                rawTitle = song.rawTitle.ifBlank { song.displayTitle },
                rawArtist = song.rawArtist,
                album = song.album,
                folderName = song.folderName,
                knownArtists = knownArtists,
                useOriginalTitle = song.useOriginalTitle,
                swapTitleArtist = song.swapTitleArtist
            )
            val needsUpdate = song.contentUri != canonical ||
                song.displayTitle != parsed.title ||
                song.displayArtist != parsed.artist ||
                song.metadataVersion < TrackMetadataParser.METADATA_VERSION ||
                song.groupId.isBlank()
            if (needsUpdate) {
                val updated = song.copy(
                    contentUri = canonical,
                    displayTitle = parsed.title,
                    displayArtist = parsed.artist,
                    metadataVersion = TrackMetadataParser.METADATA_VERSION
                )
                byUri[canonical] = updated
                toUpsert.add(updated)
            }
        }

        imported.forEach { imp ->
            val canonicalImpUri = canonicalTrackUri(imp.trackUri)
            val existingImpSong = byUri[canonicalImpUri]
            if (existingImpSong == null) {
                val parsed = TrackMetadataParser.parse(
                    rawTitle = imp.title,
                    rawArtist = imp.artist,
                    album = imp.album,
                    folderName = imp.folderName,
                    knownArtists = knownArtists
                )
                val entity = SongEntity(
                    contentUri = canonicalImpUri,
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
                byUri[canonicalImpUri] = entity
                toUpsert.add(entity)
            }
        }

        val activeForGrouping = byUri.values.filterNot { it.isTrashed }
        if (activeForGrouping.isNotEmpty()) {
            val allRegrouped = DuplicateSongGrouper.assignSongEntityGroupIds(activeForGrouping)
            val existingByUri = activeSongs.associateBy { canonicalTrackUri(it.contentUri) }
            val needsSave = allRegrouped.filter { regrouped ->
                existingByUri[canonicalTrackUri(regrouped.contentUri)] != regrouped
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
        val canonicalUri = canonicalTrackUri(contentUri)
        val knownArtists = getOrLoadKnownArtists()
        val existing = dao.getSongByUriSync(canonicalUri)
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
                contentUri = canonicalUri,
                useOriginalTitle = useOriginalTitle,
                displayTitle = parsed.title,
                displayArtist = parsed.artist,
                metadataVersion = TrackMetadataParser.METADATA_VERSION
            )
            return existing.copy(
                contentUri = canonicalUri,
                useOriginalTitle = useOriginalTitle,
                displayTitle = parsed.title,
                displayArtist = parsed.artist,
                metadataVersion = TrackMetadataParser.METADATA_VERSION
            )
        } else if (fallbackTrack != null) {
            val fallbackCanonical = canonicalTrackUri(fallbackTrack.contentUri)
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
                contentUri = fallbackCanonical,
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
                groupId = fallbackTrack.groupId.ifBlank { fallbackCanonical },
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
        val canonicalUri = canonicalTrackUri(contentUri)
        val knownArtists = getOrLoadKnownArtists()
        val existing = dao.getSongByUriSync(canonicalUri)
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
                contentUri = canonicalUri,
                swapTitleArtist = swapTitleArtist,
                displayTitle = parsed.title,
                displayArtist = parsed.artist,
                metadataVersion = TrackMetadataParser.METADATA_VERSION
            )
            return existing.copy(
                contentUri = canonicalUri,
                swapTitleArtist = swapTitleArtist,
                displayTitle = parsed.title,
                displayArtist = parsed.artist,
                metadataVersion = TrackMetadataParser.METADATA_VERSION
            )
        } else if (fallbackTrack != null) {
            val fallbackCanonical = canonicalTrackUri(fallbackTrack.contentUri)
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
                contentUri = fallbackCanonical,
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
                groupId = fallbackTrack.groupId.ifBlank { fallbackCanonical },
                useOriginalTitle = fallbackTrack.useOriginalTitle,
                swapTitleArtist = swapTitleArtist
            )
            dao.upsertSong(created)
            return created
        }
        return null
    }

    private suspend fun findSongByAnyUriVariant(trackUri: String): SongEntity? {
        for (variant in contentUriVariants(trackUri)) {
            val found = dao.getSongByUriSync(variant)
            if (found != null) return found
        }
        return null
    }

    suspend fun importAudioFile(uri: Uri): Boolean {
        val extracted = scanner.extractSafTrack(uri) ?: return false
        val existing = findSongByAnyUriVariant(extracted.second.contentUri)
        if (existing != null && !existing.isTrashed) {
            // Re-importing an already-active track changes nothing and keeps its stats/favorites/playlists.
            return false
        }
        dao.resetReaddedTrack(
            trackUri = extracted.second.contentUri,
            fileName = extracted.second.displayName,
            relativePath = extracted.second.relativePath
        )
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

    suspend fun recordDownload(
        id: String,
        fileName: String,
        savedUri: String,
        sourceUrl: String,
        completedAt: Long = System.currentTimeMillis()
    ) {
        dao.insertDownloadRecord(
            DownloadRecordEntity(
                id = id,
                fileName = fileName,
                savedUri = canonicalTrackUri(savedUri),
                sourceUrl = sourceUrl,
                completedAt = completedAt
            )
        )
    }

    suspend fun hideTracks(tracks: List<HiddenTrackEntity>) {
        if (tracks.isEmpty()) return
        dao.insertHiddenTracks(
            tracks.map { it.copy(trackUri = canonicalTrackUri(it.trackUri)) }
        )
    }

    suspend fun unhideTracks(trackUris: List<String>) {
        if (trackUris.isEmpty()) return
        val normalized = trackUris.flatMap { uri ->
            val canonical = canonicalTrackUri(uri)
            if (canonical == uri) listOf(canonical) else listOf(uri, canonical)
        }.distinct()
        normalized.chunked(500).forEach { chunk ->
            dao.deleteHiddenTracks(chunk)
        }
    }

    suspend fun restoreAllHiddenTracks() {
        dao.clearHiddenTracks()
    }

    suspend fun markTracksTrashed(trackUris: List<String>, trashed: Boolean) {
        if (trackUris.isEmpty()) return
        dao.setSongsTrashed(trackUris, trashed)
    }

    suspend fun prepareFreshReaddition(
        trackUri: String,
        fileName: String = "",
        relativePath: String = "Music/Encorde",
        context: Context? = scanner.context
    ) {
        if (trackUri.isBlank()) return
        val canonical = canonicalTrackUri(trackUri)
        val existing = findSongByAnyUriVariant(canonical)
        if (existing != null && !existing.isTrashed) {
            return
        }
        dao.resetReaddedTrack(
            trackUri = canonical,
            fileName = fileName,
            relativePath = relativePath
        )
        TrackBitrateCache.deleteForTrack(canonical)
        if (context != null) {
            TrackCacheCleaner.purgeTracks(
                context = context,
                trackUris = listOf(canonical)
            )
        }
    }

    /**
     * Persists a completed download directly into Room (`songs` + `download_records`) without
     * requiring any UI observer. Retries MediaStore lookup up to [maxRetries] times ([retryDelayMs]
     * apart) when MediaStore has not filled `SIZE > 0` yet right after `IS_PENDING = 0`, then falls
     * back to inserting a [SongEntity] from the file's own [fallbackMetadata].
     *
     * Always stores canonical URIs and sets `dateAddedSec` to Encorde's [importTimeMs] (seconds)
     * for newly inserted tracks so MediaStore `DATE_ADDED` never clobbers import order.
     */
    suspend fun persistCompletedDownload(
        taskId: String,
        fileName: String,
        savedUri: String,
        sourceUrl: String,
        importTimeMs: Long = System.currentTimeMillis(),
        fallbackMetadata: FallbackAudioMetadata? = null,
        mediaStoreQuery: (suspend (String) -> SongEntity?)? = null,
        retryDelayMs: Long = 500L,
        maxRetries: Int = 3
    ): SongEntity {
        val canonicalUri = canonicalTrackUri(savedUri)
        val importTimeSec = (importTimeMs / 1000L).coerceAtLeast(1L)
        val effectiveRelPath = fallbackMetadata?.relativePath?.takeIf { it.isNotBlank() } ?: "Music/Encorde"
        val effectiveFolder = fallbackMetadata?.folderName?.takeIf { it.isNotBlank() } ?: "Encorde"

        // Safe: only resets stale/trashed records and purges stale caches; does nothing for active rows.
        prepareFreshReaddition(
            trackUri = canonicalUri,
            fileName = fileName,
            relativePath = effectiveRelPath
        )

        val queryFn: suspend (String) -> SongEntity? = mediaStoreQuery ?: { scanner.querySingleTrackByUri(it) }
        var mediaStoreEntity: SongEntity? = null
        val totalAttempts = maxRetries.coerceAtLeast(0) + 1
        for (attempt in 0 until totalAttempts) {
            val queried = runCatching { queryFn(savedUri) }.getOrNull()
            if (queried != null && queried.sizeBytes > 0L) {
                mediaStoreEntity = queried
                break
            }
            if (attempt < totalAttempts - 1) {
                AppDiagnosticsLog.log(
                    DiagCategory.DOWNLOAD,
                    "download_mediastore_retry attempt=${attempt + 1}/$maxRetries size=${queried?.sizeBytes ?: -1L}"
                )
                if (retryDelayMs > 0L) {
                    delay(retryDelayMs)
                }
            }
        }

        val entityToSave = if (mediaStoreEntity != null) {
            mediaStoreEntity.copy(
                contentUri = canonicalUri,
                dateAddedSec = importTimeSec,
                playCount = 0,
                lastPlayedAt = 0L,
                isTrashed = false,
                displayName = mediaStoreEntity.displayName.ifBlank { fileName },
                relativePath = mediaStoreEntity.relativePath.ifBlank { effectiveRelPath },
                folderName = mediaStoreEntity.folderName.ifBlank { effectiveFolder },
                durationMs = if (mediaStoreEntity.durationMs > 0L) {
                    mediaStoreEntity.durationMs
                } else {
                    fallbackMetadata?.durationMs?.coerceAtLeast(0L) ?: 0L
                },
                groupId = mediaStoreEntity.groupId.ifBlank { canonicalUri }
            )
        } else {
            AppDiagnosticsLog.log(
                DiagCategory.DOWNLOAD,
                "download_mediastore_fallback attempts=$totalAttempts file=${fileName.take(60)}"
            )
            val metaDisplayName = fallbackMetadata?.displayName?.ifBlank { fileName } ?: fileName
            val metaRawTitle = fallbackMetadata?.rawTitle?.ifBlank { metaDisplayName.substringBeforeLast('.') }
                ?: metaDisplayName.substringBeforeLast('.').ifBlank { "Encorde track" }
            val metaRawArtist = fallbackMetadata?.rawArtist.orEmpty()
            val metaAlbum = fallbackMetadata?.album?.ifBlank { "Single / Unknown" } ?: "Single / Unknown"
            val parsed = TrackMetadataParser.parse(
                rawTitle = metaRawTitle,
                rawArtist = metaRawArtist,
                album = metaAlbum,
                folderName = effectiveFolder
            )
            val mediaId = runCatching {
                Uri.parse(canonicalUri).lastPathSegment?.toLongOrNull() ?: 0L
            }.getOrDefault(0L)
            SongEntity(
                contentUri = canonicalUri,
                mediaStoreId = mediaId,
                rawTitle = metaRawTitle,
                rawArtist = metaRawArtist,
                displayTitle = parsed.title,
                displayArtist = parsed.artist,
                album = metaAlbum,
                folderName = effectiveFolder,
                mimeType = fallbackMetadata?.mimeType?.ifBlank { "audio/mpeg" } ?: "audio/mpeg",
                durationMs = fallbackMetadata?.durationMs?.coerceAtLeast(0L) ?: 0L,
                sizeBytes = fallbackMetadata?.sizeBytes?.coerceAtLeast(0L) ?: 0L,
                albumArtUri = null,
                dateAddedSec = importTimeSec,
                relativePath = effectiveRelPath,
                playCount = 0,
                lastPlayedAt = 0L,
                metadataVersion = TrackMetadataParser.METADATA_VERSION,
                groupId = canonicalUri,
                displayName = metaDisplayName,
                isTrashed = false
            )
        }

        dao.upsertSongsPreservingStats(listOf(entityToSave))
        recordDownload(
            id = taskId,
            fileName = fileName,
            savedUri = canonicalUri,
            sourceUrl = sourceUrl,
            completedAt = importTimeMs
        )
        return entityToSave
    }

    suspend fun deleteTracksCompletely(trackUris: List<String>) {
        if (trackUris.isEmpty()) return
        val normalized = trackUris.flatMap { uri ->
            val canonical = canonicalTrackUri(uri)
            if (canonical == uri) listOf(canonical) else listOf(uri, canonical)
        }.distinct()
        dao.deleteTracksCompletely(normalized)
    }

    /**
     * Startup and post-scan repair pass: removes DB and cache leftovers of any tracks whose file
     * is confirmed missing (FileNotFoundException on content URI AND path does not exist on a
     * mounted volume) and is not currently in Recently deleted (MediaStore Trash).
     *
     * Safety guards abort the entire repair (and log the reason to Diagnostics) when:
     * - Storage/audio permission is not granted
     * - A full scan has not yet completed since the 9 -> 10 migration
     * - External storage or any storage volume that held library songs is not mounted
     * - The MediaStore query failed/threw or returned 0 songs
     * - More than 10% of active library songs (or more than 20 songs/orphans) would be removed
     */
    suspend fun repairOrphanedLibraryData(
        context: Context,
        knownPresentMediaUris: Set<String>? = null,
        knownTrashedUris: Set<String>? = null,
        hasAudioPermission: Boolean = true,
        mediaStoreQueryFailed: Boolean = false,
        hasCompletedPostMigrationScan: Boolean? = null,
        recordedLibraryVolumes: Set<String>? = null,
        storageVolumesProvider: ((Context) -> List<StorageVolumeSnapshot>)? = null
    ): Int = withContext(Dispatchers.IO) {
        if (!hasAudioPermission) {
            AppDiagnosticsLog.log(
                DiagCategory.METADATA,
                "orphan_repair_skipped reason=no_audio_permission"
            )
            return@withContext 0
        }

        val appContext = context.applicationContext ?: context
        val postMigrationScanDone = hasCompletedPostMigrationScan ?: runCatching {
            PreferencesRepository(appContext).isPostMigrationV10ScanCompleted()
        }.getOrDefault(false)
        if (!postMigrationScanDone) {
            AppDiagnosticsLog.log(
                DiagCategory.METADATA,
                "orphan_repair_skipped reason=post_migration_scan_not_completed"
            )
            return@withContext 0
        }

        val storageState = Environment.getExternalStorageState()
        if (storageState != Environment.MEDIA_MOUNTED &&
            storageState != Environment.MEDIA_MOUNTED_READ_ONLY
        ) {
            AppDiagnosticsLog.log(
                DiagCategory.METADATA,
                "orphan_repair_skipped reason=external_storage_not_mounted state=$storageState"
            )
            return@withContext 0
        }

        if (mediaStoreQueryFailed) {
            AppDiagnosticsLog.log(
                DiagCategory.METADATA,
                "orphan_repair_skipped reason=mediastore_query_failed"
            )
            return@withContext 0
        }

        val allSongs = dao.getAllSongsSync()
        val importedEntities = dao.observeImportedTracks().first()
        val hiddenEntities = dao.observeHiddenTracks().first()
        val downloadRecords = dao.getAllDownloadRecordsSync()

        val knownVolumes = (recordedLibraryVolumes ?: runCatching {
            PreferencesRepository(appContext).getLibraryStorageVolumes()
        }.getOrDefault(emptySet()))
            .mapTo(HashSet()) { it.trim().lowercase() }

        val storageVolumes = (storageVolumesProvider ?: ::readStorageVolumes)(appContext)
        val unmountedLibraryVolume = findUnmountedLibraryVolume(
            storageVolumes = storageVolumes,
            recordedLibraryVolumes = knownVolumes,
            songs = allSongs,
            importedUris = importedEntities.map { it.trackUri }
        )
        if (unmountedLibraryVolume != null) {
            AppDiagnosticsLog.log(
                DiagCategory.METADATA,
                "orphan_repair_skipped reason=storage_volume_not_mounted volume=${unmountedLibraryVolume.first} state=${unmountedLibraryVolume.second}"
            )
            return@withContext 0
        }

        val trashedSet: Set<String> = if (knownTrashedUris != null) {
            knownTrashedUris.mapTo(HashSet(knownTrashedUris.size)) { canonicalContentUri(it) }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val queriedTrashed = AndroidDeviceDeleteGateway.queryTrashedSongsOrNull(appContext)
            if (queriedTrashed == null) {
                AppDiagnosticsLog.log(
                    DiagCategory.METADATA,
                    "orphan_repair_skipped reason=mediastore_trash_query_failed"
                )
                return@withContext 0
            }
            queriedTrashed.mapTo(HashSet(queriedTrashed.size)) { canonicalContentUri(it.contentUri) }
        } else {
            emptySet()
        }

        val presentMediaSet: Set<String> = if (knownPresentMediaUris != null) {
            knownPresentMediaUris.mapTo(HashSet(knownPresentMediaUris.size)) { canonicalContentUri(it) }
        } else {
            queryPresentMediaStoreUris(appContext) ?: run {
                AppDiagnosticsLog.log(
                    DiagCategory.METADATA,
                    "orphan_repair_skipped reason=mediastore_query_failed"
                )
                return@withContext 0
            }
        }

        val songsByUri = allSongs.associateBy { canonicalContentUri(it.contentUri) }

        val toMarkTrashed = mutableListOf<String>()
        allSongs.forEach { song ->
            val canonical = canonicalContentUri(song.contentUri)
            if (canonical in trashedSet && !song.isTrashed) {
                toMarkTrashed.add(song.contentUri)
            }
        }
        if (toMarkTrashed.isNotEmpty()) {
            dao.setSongsTrashed(toMarkTrashed, trashed = true)
        }

        val activeLibrarySongs = allSongs.filterNot { song ->
            song.isTrashed || canonicalContentUri(song.contentUri) in trashedSet
        }
        if (presentMediaSet.isEmpty()) {
            val reason = if (activeLibrarySongs.isNotEmpty()) {
                "mediastore_empty_with_library library_count=${activeLibrarySongs.size}"
            } else {
                "mediastore_empty_scan"
            }
            AppDiagnosticsLog.log(
                DiagCategory.METADATA,
                "orphan_repair_skipped reason=$reason"
            )
            return@withContext 0
        }

        val importedByUri = importedEntities.associateBy { canonicalContentUri(it.trackUri) }
        val hiddenByUri = hiddenEntities.associateBy { canonicalContentUri(it.trackUri) }
        val downloadByUri = downloadRecords.associateBy { canonicalContentUri(it.savedUri) }

        val candidateUris = LinkedHashSet<String>()
        allSongs.forEach { candidateUris.add(canonicalContentUri(it.contentUri)) }
        importedEntities.forEach { candidateUris.add(canonicalContentUri(it.trackUri)) }
        hiddenEntities.forEach { candidateUris.add(canonicalContentUri(it.trackUri)) }
        dao.getAllPlayEventSongIdsSync().forEach { candidateUris.add(canonicalContentUri(it)) }
        dao.getAllFavoriteUrisSync().forEach { candidateUris.add(canonicalContentUri(it)) }
        dao.getAllPlaylistTrackUrisSync().forEach { candidateUris.add(canonicalContentUri(it)) }
        dao.getAllSearchIndexUrisSync().forEach { candidateUris.add(canonicalContentUri(it)) }
        downloadRecords.forEach { candidateUris.add(canonicalContentUri(it.savedUri)) }

        val mountedVolumeRoots = collectMountedVolumeRoots(appContext, storageVolumes)

        val orphanUris = LinkedHashSet<String>()
        for (uri in candidateUris) {
            if (uri.isBlank() || uri in trashedSet) continue
            if (uri.startsWith("content://media/", ignoreCase = true) && uri in presentMediaSet) {
                continue
            }
            if (isConfirmedMissingFromDevice(appContext, uri, songsByUri[uri], mountedVolumeRoots)) {
                orphanUris.add(uri)
            }
        }

        if (orphanUris.isEmpty()) return@withContext 0

        val librarySongCount = activeLibrarySongs.size
        val removedSongCount = orphanUris.count { uri ->
            val song = songsByUri[uri]
            song != null && !song.isTrashed && uri !in trashedSet
        }
        val exceedsPercent = librarySongCount > 0 && (removedSongCount * 10 > librarySongCount)
        val exceedsAbsolute = orphanUris.size > 20 || removedSongCount > 20
        if (exceedsPercent || exceedsAbsolute) {
            AppDiagnosticsLog.log(
                DiagCategory.METADATA,
                "orphan_repair_skipped reason=threshold_exceeded orphans=${orphanUris.size} removed_songs=$removedSongCount library_songs=$librarySongCount"
            )
            return@withContext 0
        }

        val previewTitles = orphanUris.take(20).map { uri ->
            songsByUri[uri]?.let { s ->
                s.displayTitle.ifBlank { s.rawTitle }.ifBlank { s.displayName }
            }?.takeIf { it.isNotBlank() }
                ?: importedByUri[uri]?.title?.takeIf { it.isNotBlank() }
                ?: downloadByUri[uri]?.fileName?.takeIf { it.isNotBlank() }
                ?: hiddenByUri[uri]?.title?.takeIf { it.isNotBlank() }
                ?: uri.substringAfterLast('/')
        }
        AppDiagnosticsLog.log(
            DiagCategory.METADATA,
            "orphan_repair_removing count=${orphanUris.size} titles=${previewTitles.joinToString(", ")}"
        )

        val extraArtUris = ArrayList<String>()
        val songIdsByUri = HashMap<String, Long>()
        orphanUris.forEach { uri ->
            songsByUri[uri]?.let { song ->
                if (!song.albumArtUri.isNullOrBlank()) extraArtUris.add(song.albumArtUri)
                if (song.mediaStoreId > 0L) songIdsByUri[uri] = song.mediaStoreId
            }
        }
        dao.deleteTracksCompletely(orphanUris.toList())
        TrackCacheCleaner.purgeTracks(
            context = appContext,
            trackUris = orphanUris,
            extraAlbumArtUris = extraArtUris,
            songIdsByUri = songIdsByUri
        )
        AppDiagnosticsLog.log(
            DiagCategory.METADATA,
            "orphan_repair removed=${orphanUris.size}"
        )
        orphanUris.size
    }

    private fun readStorageVolumes(context: Context): List<StorageVolumeSnapshot> {
        val storageManager = context.getSystemService(StorageManager::class.java) ?: return emptyList()
        return runCatching {
            storageManager.storageVolumes.map { vol ->
                val mediaStoreName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    runCatching { vol.mediaStoreVolumeName }.getOrNull()
                } else {
                    if (vol.isPrimary) MediaStore.VOLUME_EXTERNAL_PRIMARY else vol.uuid?.lowercase()
                }
                val dirPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    runCatching { vol.directory?.absolutePath }.getOrNull()
                } else {
                    null
                }
                StorageVolumeSnapshot(
                    isPrimary = vol.isPrimary,
                    state = vol.state,
                    mediaStoreVolumeName = mediaStoreName,
                    uuid = vol.uuid,
                    directoryPath = dirPath
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun findUnmountedLibraryVolume(
        storageVolumes: List<StorageVolumeSnapshot>,
        recordedLibraryVolumes: Set<String>,
        songs: List<SongEntity>,
        importedUris: List<String>
    ): Pair<String, String>? {
        val hasLibraryMediaStoreSongs = songs.any {
            it.contentUri.startsWith("content://media/", ignoreCase = true)
        }
        val allLibraryUris = buildList(songs.size + importedUris.size) {
            songs.forEach { add(it.contentUri.lowercase()) }
            importedUris.forEach { add(it.lowercase()) }
        }
        val mountedVolumeKeys = HashSet<String>()
        for (vol in storageVolumes) {
            val keys = vol.normalizedVolumeKeys()
            if (vol.isMounted) {
                mountedVolumeKeys.addAll(keys)
                continue
            }
            val label = vol.mediaStoreVolumeName ?: vol.uuid ?: if (vol.isPrimary) "primary" else "secondary"
            val matchedRecorded = keys.any { it in recordedLibraryVolumes }
            val matchedUri = allLibraryUris.any { uri ->
                val uuidMatch = vol.uuid?.lowercase()?.takeIf { it.isNotEmpty() }?.let { uuid ->
                    uri.contains("/$uuid/") || uri.contains("$uuid:") || uri.contains("${uuid}%3a")
                } ?: false
                val volNameMatch = vol.mediaStoreVolumeName?.lowercase()?.takeIf { it.isNotEmpty() }?.let { vn ->
                    uri.contains("content://media/$vn/")
                } ?: false
                val dirMatch = vol.directoryPath?.lowercase()?.takeIf { it.isNotEmpty() }?.let { dir ->
                    uri.contains(dir)
                } ?: false
                uuidMatch || volNameMatch || dirMatch
            }
            val couldHoldExternalSongs = recordedLibraryVolumes.isEmpty() && hasLibraryMediaStoreSongs
            val primaryWithSongs = vol.isPrimary && (songs.isNotEmpty() || importedUris.isNotEmpty())
            if (primaryWithSongs || matchedRecorded || matchedUri || couldHoldExternalSongs) {
                return label to vol.state
            }
        }
        if (recordedLibraryVolumes.isNotEmpty()) {
            for (recorded in recordedLibraryVolumes) {
                val isPrimaryKey = recorded == "external_primary" || recorded == "primary"
                if (isPrimaryKey) {
                    if (storageVolumes.isNotEmpty() && recorded !in mountedVolumeKeys) {
                        return recorded to "not_mounted"
                    }
                } else if (recorded !in mountedVolumeKeys) {
                    return recorded to "not_mounted"
                }
            }
        }
        return null
    }

    private fun collectMountedVolumeRoots(
        context: Context,
        storageVolumes: List<StorageVolumeSnapshot>
    ): List<File> {
        val roots = LinkedHashMap<String, File>()
        fun addRoot(file: File?) {
            if (file == null) return
            val path = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
            if (path.isNotBlank()) {
                roots[path] = file
            }
        }
        @Suppress("DEPRECATION")
        addRoot(Environment.getExternalStorageDirectory())
        for (vol in storageVolumes) {
            if (vol.isMounted && !vol.directoryPath.isNullOrBlank()) {
                addRoot(File(vol.directoryPath))
            }
        }
        addRoot(context.filesDir)
        addRoot(context.cacheDir)
        return roots.values.toList()
    }

    private fun isPathOnMountedVolume(file: File, mountedRoots: List<File>): Boolean {
        val targetPath = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
        return mountedRoots.any { root ->
            val rootPath = runCatching { root.canonicalPath }.getOrElse { root.absolutePath }.trimEnd('/')
            rootPath.isNotEmpty() && (targetPath == rootPath || targetPath.startsWith("$rootPath/"))
        }
    }

    private fun queryPresentMediaStoreUris(context: Context): Set<String>? {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        return runCatching {
            val cursor = context.contentResolver.query(
                collection,
                arrayOf(MediaStore.Audio.Media._ID),
                null,
                null,
                null
            ) ?: return null
            val ids = HashSet<String>()
            cursor.use {
                val idCol = it.getColumnIndex(MediaStore.Audio.Media._ID)
                if (idCol >= 0) {
                    while (it.moveToNext()) {
                        val id = it.getLong(idCol)
                        val uri = ContentUris.withAppendedId(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            id
                        ).toString()
                        ids.add(canonicalContentUri(uri))
                    }
                }
            }
            ids
        }.getOrNull()
    }

    private fun isConfirmedMissingFromDevice(
        context: Context,
        uri: String,
        song: SongEntity?,
        mountedVolumeRoots: List<File>
    ): Boolean {
        val parsed = runCatching { Uri.parse(uri) }.getOrNull() ?: return false

        if (parsed.scheme.equals("content", ignoreCase = true)) {
            var sawFileNotFound = false
            for (variant in contentUriVariants(uri)) {
                when (probeContentUri(context, Uri.parse(variant))) {
                    ContentUriProbe.EXISTS -> return false
                    ContentUriProbe.UNKNOWN -> return false
                    ContentUriProbe.MISSING -> sawFileNotFound = true
                }
            }
            if (!sawFileNotFound) return false
        } else if (parsed.scheme.equals("file", ignoreCase = true)) {
            val path = parsed.path?.takeIf { it.isNotBlank() } ?: return false
            val file = File(path)
            if (runCatching { file.exists() && file.isFile }.getOrDefault(false)) {
                return false
            }
            return isPathOnMountedVolume(file, mountedVolumeRoots)
        } else {
            return false
        }

        val candidatePaths = LinkedHashSet<String>()
        queryMediaStoreDataPath(context, parsed)?.takeIf { it.isNotBlank() }?.let {
            candidatePaths.add(it)
        }
        if (song != null && song.relativePath.isNotBlank() && song.displayName.isNotBlank()) {
            val rel = song.relativePath.replace('\\', '/').trim('/')
            val name = song.displayName.trim()
            if (rel.isNotEmpty() && name.isNotEmpty()) {
                for (root in mountedVolumeRoots) {
                    candidatePaths.add(File(root, "$rel/$name").absolutePath)
                }
            }
        }

        val anyFileExists = candidatePaths.any { path ->
            runCatching { File(path).let { it.exists() && it.isFile } }.getOrDefault(false)
        }
        return !anyFileExists
    }

    private enum class ContentUriProbe {
        EXISTS,
        MISSING,
        UNKNOWN
    }

    private fun probeContentUri(context: Context, uri: Uri): ContentUriProbe {
        return try {
            val afd = context.contentResolver.openAssetFileDescriptor(uri, "r")
            if (afd != null) {
                afd.close()
                ContentUriProbe.EXISTS
            } else {
                ContentUriProbe.UNKNOWN
            }
        } catch (_: FileNotFoundException) {
            ContentUriProbe.MISSING
        } catch (_: IllegalArgumentException) {
            ContentUriProbe.UNKNOWN
        } catch (_: SecurityException) {
            ContentUriProbe.UNKNOWN
        } catch (_: Throwable) {
            ContentUriProbe.UNKNOWN
        }
    }

    @Suppress("DEPRECATION")
    private fun queryMediaStoreDataPath(context: Context, uri: Uri): String? {
        if (!uri.toString().startsWith("content://media/", ignoreCase = true)) return null
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Audio.Media.DATA),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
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
