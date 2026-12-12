package com.example.data.local

import androidx.compose.runtime.Immutable
import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.data.model.canonicalTrackUri
import com.example.data.model.contentUriVariants
import com.example.data.model.expandContentUriVariants
import kotlinx.coroutines.flow.Flow

@Immutable
data class PlayEventHistoryRow(
    val eventId: Long,
    val songId: String,
    val playedAt: Long,
    val listenedMs: Long,
    val source: String,
    val mediaStoreId: Long?,
    val displayTitle: String?,
    val rawTitle: String?,
    val displayArtist: String?,
    val rawArtist: String?,
    val album: String?,
    val folderName: String?,
    val mimeType: String?,
    val durationMs: Long?,
    val sizeBytes: Long?,
    val albumArtUri: String?,
    val dateAddedSec: Long?,
    val relativePath: String?,
    val playCount: Int?,
    val lastPlayedAt: Long?,
    val groupId: String? = null,
    val useOriginalTitle: Boolean? = null,
    val swapTitleArtist: Boolean? = null
)

@Dao
interface MusicDao {
    @Query("SELECT * FROM songs ORDER BY dateAddedSec DESC")
    fun observeSongs(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE isTrashed = 0 ORDER BY dateAddedSec DESC")
    fun observeActiveSongs(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs")
    suspend fun getAllSongsSync(): List<SongEntity>

    @Query("SELECT * FROM songs WHERE isTrashed = 0")
    suspend fun getActiveSongsSync(): List<SongEntity>

    @Query("SELECT * FROM songs WHERE contentUri = :contentUri LIMIT 1")
    suspend fun getSongByUriRaw(contentUri: String): SongEntity?

    suspend fun getSongByUriSync(contentUri: String): SongEntity? =
        getSongByUriRaw(canonicalTrackUri(contentUri))

    @Query("SELECT DISTINCT rawArtist FROM songs WHERE rawArtist != ''")
    suspend fun getDistinctRawArtistsSync(): List<String>

    @Query("SELECT contentUri FROM songs")
    suspend fun getAllSongUrisSync(): List<String>

    @Query(
        "UPDATE songs SET useOriginalTitle = :useOriginalTitle, " +
            "displayTitle = :displayTitle, displayArtist = :displayArtist, " +
            "metadataVersion = :metadataVersion WHERE contentUri = :contentUri"
    )
    suspend fun updateSongOriginalTitlePreferenceRaw(
        contentUri: String,
        useOriginalTitle: Boolean,
        displayTitle: String,
        displayArtist: String,
        metadataVersion: Int
    )

    suspend fun updateSongOriginalTitlePreference(
        contentUri: String,
        useOriginalTitle: Boolean,
        displayTitle: String,
        displayArtist: String,
        metadataVersion: Int
    ) = updateSongOriginalTitlePreferenceRaw(
        contentUri = canonicalTrackUri(contentUri),
        useOriginalTitle = useOriginalTitle,
        displayTitle = displayTitle,
        displayArtist = displayArtist,
        metadataVersion = metadataVersion
    )

    @Query(
        "UPDATE songs SET swapTitleArtist = :swapTitleArtist, " +
            "displayTitle = :displayTitle, displayArtist = :displayArtist, " +
            "metadataVersion = :metadataVersion WHERE contentUri = :contentUri"
    )
    suspend fun updateSongTitleArtistSwapRaw(
        contentUri: String,
        swapTitleArtist: Boolean,
        displayTitle: String,
        displayArtist: String,
        metadataVersion: Int
    )

    suspend fun updateSongTitleArtistSwap(
        contentUri: String,
        swapTitleArtist: Boolean,
        displayTitle: String,
        displayArtist: String,
        metadataVersion: Int
    ) = updateSongTitleArtistSwapRaw(
        contentUri = canonicalTrackUri(contentUri),
        swapTitleArtist = swapTitleArtist,
        displayTitle = displayTitle,
        displayArtist = displayArtist,
        metadataVersion = metadataVersion
    )

    @Query("SELECT * FROM songs WHERE groupId = :groupId")
    suspend fun getSongsByGroupIdRaw(groupId: String): List<SongEntity>

    suspend fun getSongsByGroupIdSync(groupId: String): List<SongEntity> =
        getSongsByGroupIdRaw(canonicalTrackUri(groupId))

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSongsRaw(songs: List<SongEntity>)

    suspend fun upsertSongs(songs: List<SongEntity>) {
        if (songs.isEmpty()) return
        upsertSongsRaw(
            songs.map { song ->
                val canonicalUri = canonicalTrackUri(song.contentUri)
                val canonicalGroup = canonicalTrackUri(song.groupId)
                if (canonicalUri == song.contentUri && canonicalGroup == song.groupId) {
                    song
                } else {
                    song.copy(contentUri = canonicalUri, groupId = canonicalGroup)
                }
            }
        )
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSongRaw(song: SongEntity)

    suspend fun upsertSong(song: SongEntity) {
        val canonicalUri = canonicalTrackUri(song.contentUri)
        val canonicalGroup = canonicalTrackUri(song.groupId)
        upsertSongRaw(
            if (canonicalUri == song.contentUri && canonicalGroup == song.groupId) {
                song
            } else {
                song.copy(contentUri = canonicalUri, groupId = canonicalGroup)
            }
        )
    }

    @Query(
        "SELECT songId AS trackUri, COUNT(*) AS playCount, COALESCE(MAX(playedAt), 0) AS lastPlayedAt " +
            "FROM play_events GROUP BY songId"
    )
    suspend fun getAllPlayEventStatsSync(): List<PlayHistoryEntity>

    @Transaction
    suspend fun upsertSongsPreservingStats(songs: List<SongEntity>) {
        if (songs.isEmpty()) return
        val existingSongs = getAllSongsSync()
        val existingByUri = HashMap<String, SongEntity>(existingSongs.size * 2)
        for (existing in existingSongs) {
            val canonical = canonicalTrackUri(existing.contentUri)
            existingByUri[canonical] = existing
        }
        val playStatsByUri = HashMap<String, PlayHistoryEntity>()
        for (stat in getAllPlayEventStatsSync()) {
            val canonical = canonicalTrackUri(stat.trackUri)
            val prevStat = playStatsByUri[canonical]
            playStatsByUri[canonical] = if (prevStat == null) {
                stat.copy(trackUri = canonical)
            } else {
                PlayHistoryEntity(
                    trackUri = canonical,
                    playCount = prevStat.playCount + stat.playCount,
                    lastPlayedAt = maxOf(prevStat.lastPlayedAt, stat.lastPlayedAt)
                )
            }
        }

        val merged = songs.map { rawSong ->
            val canonicalUri = canonicalTrackUri(rawSong.contentUri)
            val song = if (canonicalUri == rawSong.contentUri) rawSong else rawSong.copy(contentUri = canonicalUri)
            val prev = existingByUri[canonicalUri]
            val resolvedGroupId = canonicalTrackUri(
                song.groupId.ifBlank {
                    prev?.groupId?.ifBlank { canonicalUri } ?: canonicalUri
                }
            )
            val resolvedDisplayName = song.displayName.ifBlank { prev?.displayName.orEmpty() }
            val resolvedDateAddedSec = if (prev != null && !prev.isTrashed && prev.dateAddedSec > 0L) {
                prev.dateAddedSec
            } else if (song.dateAddedSec > 0L) {
                song.dateAddedSec
            } else {
                prev?.dateAddedSec ?: 0L
            }
            val resolvedUseOriginalTitle = song.useOriginalTitle || (prev?.useOriginalTitle == true)
            val resolvedSwapTitleArtist = song.swapTitleArtist || (prev?.swapTitleArtist == true)
            val keepPrevDisplay = prev != null && (
                (prev.useOriginalTitle && !song.useOriginalTitle) ||
                    (prev.swapTitleArtist && !song.swapTitleArtist)
                )
            val resolvedDisplayTitle = if (keepPrevDisplay && prev.displayTitle.isNotBlank()) {
                prev.displayTitle
            } else {
                song.displayTitle
            }
            val resolvedDisplayArtist = if (keepPrevDisplay && prev.displayArtist.isNotBlank()) {
                prev.displayArtist
            } else {
                song.displayArtist
            }
            val playStat = playStatsByUri[canonicalUri]
            if (playStat != null && playStat.playCount > 0) {
                song.copy(
                    isTrashed = song.isTrashed,
                    dateAddedSec = resolvedDateAddedSec,
                    playCount = playStat.playCount,
                    lastPlayedAt = playStat.lastPlayedAt,
                    groupId = resolvedGroupId,
                    useOriginalTitle = resolvedUseOriginalTitle,
                    swapTitleArtist = resolvedSwapTitleArtist,
                    displayTitle = resolvedDisplayTitle,
                    displayArtist = resolvedDisplayArtist,
                    displayName = resolvedDisplayName
                )
            } else if (prev != null && (prev.playCount > 0 || prev.lastPlayedAt > 0L)) {
                song.copy(
                    isTrashed = song.isTrashed,
                    dateAddedSec = resolvedDateAddedSec,
                    playCount = prev.playCount,
                    lastPlayedAt = prev.lastPlayedAt,
                    groupId = resolvedGroupId,
                    useOriginalTitle = resolvedUseOriginalTitle,
                    swapTitleArtist = resolvedSwapTitleArtist,
                    displayTitle = resolvedDisplayTitle,
                    displayArtist = resolvedDisplayArtist,
                    displayName = resolvedDisplayName
                )
            } else {
                song.copy(
                    isTrashed = song.isTrashed,
                    dateAddedSec = resolvedDateAddedSec,
                    groupId = resolvedGroupId,
                    useOriginalTitle = resolvedUseOriginalTitle,
                    swapTitleArtist = resolvedSwapTitleArtist,
                    displayTitle = resolvedDisplayTitle,
                    displayArtist = resolvedDisplayArtist,
                    displayName = resolvedDisplayName
                )
            }
        }
        upsertSongs(merged)
    }

    @Transaction
    suspend fun syncScannedSongsTransaction(
        groupedSongs: List<SongEntity>,
        urisToDelete: List<String>,
        urisToPurgeCompletely: List<String> = emptyList()
    ) {
        if (groupedSongs.isNotEmpty()) {
            upsertSongsPreservingStats(groupedSongs)
        }
        if (urisToDelete.isNotEmpty()) {
            val expanded = expandContentUriVariants(urisToDelete)
            expanded.chunked(500).forEach { chunk ->
                deleteSongsByUris(chunk)
            }
        }
        if (urisToPurgeCompletely.isNotEmpty()) {
            deleteTracksCompletely(urisToPurgeCompletely)
        }
    }

    @Query("DELETE FROM songs WHERE contentUri IN (:trackUris)")
    suspend fun deleteSongsByUris(trackUris: List<String>)

    @Query("UPDATE songs SET isTrashed = :trashed WHERE contentUri IN (:trackUris)")
    suspend fun updateSongsTrashedByUris(trackUris: List<String>, trashed: Boolean)

    @Transaction
    suspend fun setSongsTrashed(trackUris: List<String>, trashed: Boolean) {
        if (trackUris.isEmpty()) return
        val expanded = expandContentUriVariants(trackUris)
        expanded.chunked(500).forEach { chunk ->
            updateSongsTrashedByUris(chunk, trashed)
        }
    }

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlist_tracks ORDER BY position ASC, addedAt ASC")
    fun observeAllPlaylistTracks(): Flow<List<PlaylistTrackEntity>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: Long): PlaylistEntity?

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC, addedAt ASC")
    suspend fun getPlaylistTracksSync(playlistId: Long): List<PlaylistTrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTracksRaw(entries: List<PlaylistTrackEntity>)

    suspend fun insertPlaylistTracks(entries: List<PlaylistTrackEntity>) {
        if (entries.isEmpty()) return
        insertPlaylistTracksRaw(
            entries.map { entry ->
                val canonical = canonicalTrackUri(entry.trackUri)
                if (canonical == entry.trackUri) entry else entry.copy(trackUri = canonical)
            }
        )
    }

    @Query("UPDATE playlists SET name = :name WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTrackRaw(entry: PlaylistTrackEntity)

    suspend fun insertPlaylistTrack(entry: PlaylistTrackEntity) {
        val canonical = canonicalTrackUri(entry.trackUri)
        insertPlaylistTrackRaw(if (canonical == entry.trackUri) entry else entry.copy(trackUri = canonical))
    }

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :playlistId AND trackUri = :trackUri")
    suspend fun countTrackInPlaylistRaw(playlistId: Long, trackUri: String): Int

    suspend fun countTrackInPlaylist(playlistId: Long, trackUri: String): Int =
        countTrackInPlaylistRaw(playlistId, canonicalTrackUri(trackUri))

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getMaxPlaylistPosition(playlistId: Long): Int

    @Transaction
    suspend fun addTracksToPlaylistBatch(playlistId: Long, trackUris: List<String>): Int {
        if (trackUris.isEmpty()) return 0
        val existingUris = getPlaylistTracksSync(playlistId).mapTo(HashSet()) { canonicalTrackUri(it.trackUri) }
        var nextPos = getMaxPlaylistPosition(playlistId) + 1
        val now = System.currentTimeMillis()
        val toInsert = mutableListOf<PlaylistTrackEntity>()
        for (rawUri in trackUris) {
            val canonical = canonicalTrackUri(rawUri)
            if (existingUris.add(canonical)) {
                toInsert += PlaylistTrackEntity(
                    playlistId = playlistId,
                    trackUri = canonical,
                    position = nextPos++,
                    addedAt = now
                )
            }
        }
        if (toInsert.isNotEmpty()) {
            insertPlaylistTracks(toInsert)
        }
        return toInsert.size
    }

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackUri IN (:trackUris)")
    suspend fun removeTrackFromPlaylistByUrisRaw(playlistId: Long, trackUris: List<String>)

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackUri: String) {
        val variants = contentUriVariants(trackUri)
        if (variants.isNotEmpty()) {
            removeTrackFromPlaylistByUrisRaw(playlistId, variants)
        }
    }

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Transaction
    suspend fun reorderPlaylistTracks(playlistId: Long, orderedTrackUris: List<String>) {
        val existing = getPlaylistTracksSync(playlistId).associateBy { canonicalTrackUri(it.trackUri) }
        clearPlaylistTracks(playlistId)
        val reordered = orderedTrackUris.mapIndexed { idx, rawUri ->
            val canonical = canonicalTrackUri(rawUri)
            val old = existing[canonical]
            PlaylistTrackEntity(
                playlistId = playlistId,
                trackUri = canonical,
                position = idx,
                addedAt = old?.addedAt ?: System.currentTimeMillis()
            )
        }
        if (reordered.isNotEmpty()) {
            insertPlaylistTracks(reordered)
        }
    }

    @Transaction
    suspend fun restorePlaylistWithTracks(playlist: PlaylistEntity, entries: List<PlaylistTrackEntity>) {
        insertPlaylist(playlist)
        if (entries.isNotEmpty()) {
            insertPlaylistTracks(entries.map { it.copy(id = 0, trackUri = canonicalTrackUri(it.trackUri)) })
        }
    }

    @Query("SELECT trackUri FROM favorite_tracks ORDER BY addedAt DESC")
    fun observeFavoriteUris(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavoriteRaw(favorite: FavoriteTrackEntity)

    suspend fun addFavorite(favorite: FavoriteTrackEntity) {
        val canonical = canonicalTrackUri(favorite.trackUri)
        addFavoriteRaw(if (canonical == favorite.trackUri) favorite else favorite.copy(trackUri = canonical))
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavoritesBatchRaw(favorites: List<FavoriteTrackEntity>)

    suspend fun addFavoritesBatch(favorites: List<FavoriteTrackEntity>) {
        if (favorites.isEmpty()) return
        addFavoritesBatchRaw(
            favorites.map { fav ->
                val canonical = canonicalTrackUri(fav.trackUri)
                if (canonical == fav.trackUri) fav else fav.copy(trackUri = canonical)
            }
        )
    }

    suspend fun removeFavorite(trackUri: String) {
        val variants = contentUriVariants(trackUri)
        if (variants.isNotEmpty()) {
            deleteFavoritesByUris(variants)
        }
    }

    @Transaction
    suspend fun setFavoritesBatch(trackUris: List<String>, makeFavorite: Boolean) {
        if (trackUris.isEmpty()) return
        if (makeFavorite) {
            val now = System.currentTimeMillis()
            val canonicalDistinct = trackUris.map { canonicalTrackUri(it) }.distinct()
            addFavoritesBatch(canonicalDistinct.map { FavoriteTrackEntity(trackUri = it, addedAt = now) })
        } else {
            val expanded = expandContentUriVariants(trackUris)
            expanded.chunked(500).forEach { chunk ->
                deleteFavoritesByUris(chunk)
            }
        }
    }

    @Query("SELECT * FROM imported_tracks ORDER BY addedAt DESC")
    fun observeImportedTracks(): Flow<List<ImportedTrackEntity>>

    @Query("SELECT trackUri FROM imported_tracks")
    suspend fun getAllImportedTrackUrisSync(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertImportedTrackRaw(track: ImportedTrackEntity)

    suspend fun insertImportedTrack(track: ImportedTrackEntity) {
        val canonical = canonicalTrackUri(track.trackUri)
        insertImportedTrackRaw(if (canonical == track.trackUri) track else track.copy(trackUri = canonical))
    }

    @Transaction
    suspend fun insertImportedTrackAndSong(imported: ImportedTrackEntity, song: SongEntity) {
        insertImportedTrack(imported)
        upsertSongsPreservingStats(listOf(song))
    }

    @Query("SELECT * FROM download_records ORDER BY completedAt DESC")
    fun observeDownloadRecords(): Flow<List<DownloadRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownloadRecordRaw(record: DownloadRecordEntity)

    suspend fun insertDownloadRecord(record: DownloadRecordEntity) {
        val canonical = canonicalTrackUri(record.savedUri)
        insertDownloadRecordRaw(if (canonical == record.savedUri) record else record.copy(savedUri = canonical))
    }

    @Query(
        "SELECT songId AS trackUri, COUNT(*) AS playCount, MAX(playedAt) AS lastPlayedAt " +
            "FROM play_events " +
            "WHERE songId NOT IN (SELECT trackUri FROM hidden_tracks) " +
            "AND songId NOT IN (SELECT contentUri FROM songs WHERE isTrashed = 1) " +
            "GROUP BY songId " +
            "ORDER BY MAX(playedAt) DESC"
    )
    fun observePlayHistory(): Flow<List<PlayHistoryEntity>>

    @Query("SELECT * FROM play_events ORDER BY playedAt DESC, id DESC")
    fun observePlayEvents(): Flow<List<PlayEventEntity>>

    @Query(
        "SELECT pe.* FROM play_events pe " +
            "INNER JOIN songs s ON pe.songId = s.contentUri " +
            "WHERE s.contentUri IS NOT NULL " +
            "AND s.isTrashed = 0 " +
            "AND pe.songId NOT IN (SELECT trackUri FROM hidden_tracks) " +
            "ORDER BY pe.playedAt DESC, pe.id DESC"
    )
    fun observeVisiblePlayEvents(): Flow<List<PlayEventEntity>>

    @Query(
        "SELECT pe.id AS eventId, pe.songId AS songId, pe.playedAt AS playedAt, " +
            "pe.listenedMs AS listenedMs, pe.source AS source, " +
            "s.mediaStoreId AS mediaStoreId, s.displayTitle AS displayTitle, s.rawTitle AS rawTitle, " +
            "s.displayArtist AS displayArtist, s.rawArtist AS rawArtist, s.album AS album, " +
            "s.folderName AS folderName, s.mimeType AS mimeType, s.durationMs AS durationMs, " +
            "s.sizeBytes AS sizeBytes, s.albumArtUri AS albumArtUri, s.dateAddedSec AS dateAddedSec, " +
            "s.relativePath AS relativePath, s.playCount AS playCount, s.lastPlayedAt AS lastPlayedAt, " +
            "s.groupId AS groupId, s.useOriginalTitle AS useOriginalTitle, s.swapTitleArtist AS swapTitleArtist " +
            "FROM play_events pe " +
            "INNER JOIN songs s ON pe.songId = s.contentUri " +
            "WHERE s.contentUri IS NOT NULL " +
            "AND s.isTrashed = 0 " +
            "AND pe.songId NOT IN (SELECT trackUri FROM hidden_tracks) " +
            "ORDER BY pe.playedAt DESC, pe.id DESC"
    )
    fun pagingSourceHistory(): PagingSource<Int, PlayEventHistoryRow>

    @Query("SELECT * FROM play_events WHERE songId = :songId ORDER BY playedAt DESC")
    suspend fun getPlayEventsForSongRaw(songId: String): List<PlayEventEntity>

    suspend fun getPlayEventsForSongSync(songId: String): List<PlayEventEntity> =
        getPlayEventsForSongRaw(canonicalTrackUri(songId))

    @Insert
    suspend fun insertPlayEventRaw(event: PlayEventEntity): Long

    suspend fun insertPlayEvent(event: PlayEventEntity): Long {
        val canonical = canonicalTrackUri(event.songId)
        return insertPlayEventRaw(if (canonical == event.songId) event else event.copy(songId = canonical))
    }

    @Query("SELECT COUNT(*) FROM play_events WHERE songId = :songId")
    suspend fun countPlayEventsForSongRaw(songId: String): Int

    suspend fun countPlayEventsForSong(songId: String): Int =
        countPlayEventsForSongRaw(canonicalTrackUri(songId))

    @Query("SELECT COALESCE(MAX(playedAt), 0) FROM play_events WHERE songId = :songId")
    suspend fun maxPlayedAtForSongRaw(songId: String): Long

    suspend fun maxPlayedAtForSong(songId: String): Long =
        maxPlayedAtForSongRaw(canonicalTrackUri(songId))

    @Query(
        "SELECT COUNT(*) FROM play_events " +
            "WHERE songId IN (SELECT contentUri FROM songs WHERE groupId = :groupId)"
    )
    suspend fun countPlayEventsForGroupRaw(groupId: String): Int

    suspend fun countPlayEventsForGroup(groupId: String): Int =
        countPlayEventsForGroupRaw(canonicalTrackUri(groupId))

    @Query(
        "SELECT COALESCE(MAX(playedAt), 0) FROM play_events " +
            "WHERE songId IN (SELECT contentUri FROM songs WHERE groupId = :groupId)"
    )
    suspend fun maxPlayedAtForGroupRaw(groupId: String): Long

    suspend fun maxPlayedAtForGroup(groupId: String): Long =
        maxPlayedAtForGroupRaw(canonicalTrackUri(groupId))

    @Query("UPDATE songs SET playCount = :playCount, lastPlayedAt = :lastPlayedAt WHERE contentUri = :songId")
    suspend fun updateSongPlayStatsRaw(songId: String, playCount: Int, lastPlayedAt: Long)

    suspend fun updateSongPlayStats(songId: String, playCount: Int, lastPlayedAt: Long) =
        updateSongPlayStatsRaw(canonicalTrackUri(songId), playCount, lastPlayedAt)

    @Query("DELETE FROM play_events")
    suspend fun deleteAllPlayEvents()

    @Query("UPDATE songs SET playCount = 0, lastPlayedAt = 0")
    suspend fun resetAllSongPlayStats()

    @Transaction
    suspend fun clearListeningHistory() {
        deleteAllPlayEvents()
        resetAllSongPlayStats()
    }

    @Transaction
    suspend fun recordPlay(
        trackUri: String,
        playedAtMs: Long,
        listenedMs: Long = 0L,
        source: String = "library"
    ) {
        val canonicalUri = canonicalTrackUri(trackUri)
        insertPlayEvent(
            PlayEventEntity(
                songId = canonicalUri,
                playedAt = playedAtMs,
                listenedMs = listenedMs,
                source = source.ifBlank { "library" }
            )
        )
        val totalCount = countPlayEventsForSong(canonicalUri)
        val latestPlayedAt = maxPlayedAtForSong(canonicalUri)
        updateSongPlayStats(canonicalUri, totalCount, latestPlayedAt)
    }

    // Hidden tracks ("Remove from library" without deleting files)
    @Query("SELECT * FROM hidden_tracks ORDER BY hiddenAt DESC")
    fun observeHiddenTracks(): Flow<List<HiddenTrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHiddenTracksRaw(tracks: List<HiddenTrackEntity>)

    suspend fun insertHiddenTracks(tracks: List<HiddenTrackEntity>) {
        if (tracks.isEmpty()) return
        insertHiddenTracksRaw(
            tracks.map { item ->
                val canonical = canonicalTrackUri(item.trackUri)
                if (canonical == item.trackUri) item else item.copy(trackUri = canonical)
            }
        )
    }

    @Query("DELETE FROM hidden_tracks WHERE trackUri IN (:trackUris)")
    suspend fun deleteHiddenTracksRaw(trackUris: List<String>)

    suspend fun deleteHiddenTracks(trackUris: List<String>) {
        if (trackUris.isEmpty()) return
        val expanded = expandContentUriVariants(trackUris)
        expanded.chunked(500).forEach { chunk ->
            deleteHiddenTracksRaw(chunk)
        }
    }

    @Query("DELETE FROM hidden_tracks")
    suspend fun clearHiddenTracks()

    // Atomic single-transaction permanent cleanup after system trash/delete
    @Query("DELETE FROM imported_tracks WHERE trackUri IN (:trackUris)")
    suspend fun deleteImportedTracksByUris(trackUris: List<String>)

    @Query("DELETE FROM download_records WHERE savedUri IN (:trackUris)")
    suspend fun deleteDownloadRecordsByUris(trackUris: List<String>)

    @Query("DELETE FROM playlist_tracks WHERE trackUri IN (:trackUris)")
    suspend fun deletePlaylistTracksByUris(trackUris: List<String>)

    @Query("DELETE FROM favorite_tracks WHERE trackUri IN (:trackUris)")
    suspend fun deleteFavoritesByUris(trackUris: List<String>)

    @Query("DELETE FROM play_events WHERE songId IN (:trackUris)")
    suspend fun deletePlayEventsByUris(trackUris: List<String>)

    @Query("DELETE FROM search_index WHERE trackUri IN (:trackUris)")
    suspend fun deleteSearchIndexByUris(trackUris: List<String>)

    @Query("SELECT DISTINCT songId FROM play_events")
    suspend fun getAllPlayEventSongIdsSync(): List<String>

    @Query("SELECT trackUri FROM favorite_tracks")
    suspend fun getAllFavoriteUrisSync(): List<String>

    @Query("SELECT DISTINCT trackUri FROM playlist_tracks")
    suspend fun getAllPlaylistTrackUrisSync(): List<String>

    @Query("SELECT trackUri FROM hidden_tracks")
    suspend fun getAllHiddenTrackUrisSync(): List<String>

    @Query("SELECT * FROM download_records")
    suspend fun getAllDownloadRecordsSync(): List<DownloadRecordEntity>

    @Query("SELECT trackUri FROM search_index")
    suspend fun getAllSearchIndexUrisSync(): List<String>

    @Transaction
    suspend fun deleteTracksCompletely(trackUris: List<String>) {
        if (trackUris.isEmpty()) return
        val expanded = expandContentUriVariants(trackUris)
        expanded.chunked(500).forEach { chunk ->
            deleteSongsByUris(chunk)
            deleteImportedTracksByUris(chunk)
            deleteHiddenTracksRaw(chunk)
            deleteDownloadRecordsByUris(chunk)
            deletePlaylistTracksByUris(chunk)
            deleteFavoritesByUris(chunk)
            deletePlayEventsByUris(chunk)
            deleteSearchIndexByUris(chunk)
        }
    }

    @Transaction
    suspend fun resetReaddedTrack(
        trackUri: String,
        fileName: String = "",
        relativePath: String = ""
    ) {
        val canonical = canonicalTrackUri(trackUri)
        val toReset = LinkedHashSet<String>()
        toReset.addAll(contentUriVariants(canonical))
        val targetPathKey = com.example.data.model.normalizeTrackPathKey(relativePath, fileName)
        if (targetPathKey.isNotEmpty()) {
            for (existing in getAllSongsSync()) {
                val existingPathKey = com.example.data.model.normalizeTrackPathKey(
                    existing.relativePath,
                    existing.displayName
                )
                if (existing.isTrashed && existingPathKey == targetPathKey) {
                    toReset.add(existing.contentUri)
                }
            }
        }
        val list = toReset.toList()
        list.chunked(500).forEach { chunk ->
            deleteSongsByUris(chunk)
            deleteHiddenTracksRaw(chunk)
            deletePlayEventsByUris(chunk)
            deleteFavoritesByUris(chunk)
            deletePlaylistTracksByUris(chunk)
            deleteSearchIndexByUris(chunk)
        }
    }

    // Room FTS4 search index (synced via SQLite triggers on search_index)
    @Query("DELETE FROM search_index")
    suspend fun clearSearchIndex()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSearchIndexEntriesRaw(entries: List<SearchIndexEntity>)

    suspend fun insertSearchIndexEntries(entries: List<SearchIndexEntity>) {
        if (entries.isEmpty()) return
        insertSearchIndexEntriesRaw(
            entries.map { entry ->
                val canonical = canonicalTrackUri(entry.trackUri)
                if (canonical == entry.trackUri) entry else entry.copy(trackUri = canonical)
            }
        )
    }

    @Transaction
    suspend fun replaceSearchIndex(entries: List<SearchIndexEntity>) {
        clearSearchIndex()
        if (entries.isNotEmpty()) {
            insertSearchIndexEntries(entries)
        }
    }

    @Query(
        "SELECT search_index.* FROM search_index " +
            "JOIN search_index_fts ON search_index.rowid = search_index_fts.docid " +
            "WHERE search_index_fts MATCH :ftsQuery"
    )
    suspend fun searchIndexFts(ftsQuery: String): List<SearchIndexEntity>

    @Query("SELECT * FROM search_index")
    suspend fun getAllSearchIndexEntries(): List<SearchIndexEntity>
}
