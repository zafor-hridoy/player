package com.example.data.local

import androidx.compose.runtime.Immutable
import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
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

    @Query("SELECT * FROM songs")
    suspend fun getAllSongsSync(): List<SongEntity>

    @Query("SELECT * FROM songs WHERE contentUri = :contentUri LIMIT 1")
    suspend fun getSongByUriSync(contentUri: String): SongEntity?

    @Query("SELECT DISTINCT rawArtist FROM songs WHERE rawArtist != ''")
    suspend fun getDistinctRawArtistsSync(): List<String>

    @Query("SELECT contentUri FROM songs")
    suspend fun getAllSongUrisSync(): List<String>

    @Query(
        "UPDATE songs SET useOriginalTitle = :useOriginalTitle, " +
            "displayTitle = :displayTitle, displayArtist = :displayArtist, " +
            "metadataVersion = :metadataVersion WHERE contentUri = :contentUri"
    )
    suspend fun updateSongOriginalTitlePreference(
        contentUri: String,
        useOriginalTitle: Boolean,
        displayTitle: String,
        displayArtist: String,
        metadataVersion: Int
    )

    @Query(
        "UPDATE songs SET swapTitleArtist = :swapTitleArtist, " +
            "displayTitle = :displayTitle, displayArtist = :displayArtist, " +
            "metadataVersion = :metadataVersion WHERE contentUri = :contentUri"
    )
    suspend fun updateSongTitleArtistSwap(
        contentUri: String,
        swapTitleArtist: Boolean,
        displayTitle: String,
        displayArtist: String,
        metadataVersion: Int
    )

    @Query("SELECT * FROM songs WHERE groupId = :groupId")
    suspend fun getSongsByGroupIdSync(groupId: String): List<SongEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSongs(songs: List<SongEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSong(song: SongEntity)

    @Query(
        "SELECT songId AS trackUri, COUNT(*) AS playCount, COALESCE(MAX(playedAt), 0) AS lastPlayedAt " +
            "FROM play_events GROUP BY songId"
    )
    suspend fun getAllPlayEventStatsSync(): List<PlayHistoryEntity>

    @Transaction
    suspend fun upsertSongsPreservingStats(songs: List<SongEntity>) {
        if (songs.isEmpty()) return
        val existingByUri = HashMap<String, SongEntity>(songs.size * 2)
        for (existing in getAllSongsSync()) {
            existingByUri[com.example.data.model.canonicalContentUri(existing.contentUri)] = existing
        }
        val playStatsByUri = HashMap<String, PlayHistoryEntity>()
        for (stat in getAllPlayEventStatsSync()) {
            val canonical = com.example.data.model.canonicalContentUri(stat.trackUri)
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
            val canonicalUri = com.example.data.model.canonicalContentUri(rawSong.contentUri)
            val song = if (canonicalUri == rawSong.contentUri) rawSong else rawSong.copy(contentUri = canonicalUri)
            val prev = existingByUri[canonicalUri]
            val resolvedGroupId = song.groupId.ifBlank {
                prev?.groupId?.ifBlank { canonicalUri } ?: canonicalUri
            }
            val resolvedUseOriginalTitle = song.useOriginalTitle || (prev?.useOriginalTitle == true)
            val resolvedSwapTitleArtist = song.swapTitleArtist || (prev?.swapTitleArtist == true)
            val keepPrevDisplay = ((prev?.useOriginalTitle == true && !song.useOriginalTitle) ||
                (prev?.swapTitleArtist == true && !song.swapTitleArtist))
            val resolvedDisplayTitle = if (keepPrevDisplay && !prev?.displayTitle.isNullOrBlank()) {
                prev!!.displayTitle
            } else {
                song.displayTitle
            }
            val resolvedDisplayArtist = if (keepPrevDisplay && !prev?.displayArtist.isNullOrBlank()) {
                prev!!.displayArtist
            } else {
                song.displayArtist
            }
            val playStat = playStatsByUri[canonicalUri]
            if (playStat != null && playStat.playCount > 0) {
                song.copy(
                    playCount = playStat.playCount,
                    lastPlayedAt = playStat.lastPlayedAt,
                    groupId = resolvedGroupId,
                    useOriginalTitle = resolvedUseOriginalTitle,
                    swapTitleArtist = resolvedSwapTitleArtist,
                    displayTitle = resolvedDisplayTitle,
                    displayArtist = resolvedDisplayArtist
                )
            } else if (prev != null && (prev.playCount > 0 || prev.lastPlayedAt > 0L)) {
                song.copy(
                    playCount = prev.playCount,
                    lastPlayedAt = prev.lastPlayedAt,
                    groupId = resolvedGroupId,
                    useOriginalTitle = resolvedUseOriginalTitle,
                    swapTitleArtist = resolvedSwapTitleArtist,
                    displayTitle = resolvedDisplayTitle,
                    displayArtist = resolvedDisplayArtist
                )
            } else {
                song.copy(
                    groupId = resolvedGroupId,
                    useOriginalTitle = resolvedUseOriginalTitle,
                    swapTitleArtist = resolvedSwapTitleArtist,
                    displayTitle = resolvedDisplayTitle,
                    displayArtist = resolvedDisplayArtist
                )
            }
        }
        upsertSongs(merged)
    }

    @Transaction
    suspend fun syncScannedSongsTransaction(
        groupedSongs: List<SongEntity>,
        urisToDelete: List<String>
    ) {
        if (groupedSongs.isNotEmpty()) {
            upsertSongsPreservingStats(groupedSongs)
        }
        if (urisToDelete.isNotEmpty()) {
            urisToDelete.chunked(500).forEach { chunk ->
                deleteSongsByUris(chunk)
            }
        }
    }

    @Query("DELETE FROM songs WHERE contentUri IN (:trackUris)")
    suspend fun deleteSongsByUris(trackUris: List<String>)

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
    suspend fun insertPlaylistTracks(entries: List<PlaylistTrackEntity>)

    @Query("UPDATE playlists SET name = :name WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTrack(entry: PlaylistTrackEntity)

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :playlistId AND trackUri = :trackUri")
    suspend fun countTrackInPlaylist(playlistId: Long, trackUri: String): Int

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getMaxPlaylistPosition(playlistId: Long): Int

    @Transaction
    suspend fun addTracksToPlaylistBatch(playlistId: Long, trackUris: List<String>): Int {
        if (trackUris.isEmpty()) return 0
        val existingUris = getPlaylistTracksSync(playlistId).mapTo(HashSet()) { it.trackUri }
        var nextPos = getMaxPlaylistPosition(playlistId) + 1
        val now = System.currentTimeMillis()
        val toInsert = mutableListOf<PlaylistTrackEntity>()
        for (uri in trackUris) {
            if (existingUris.add(uri)) {
                toInsert += PlaylistTrackEntity(
                    playlistId = playlistId,
                    trackUri = uri,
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

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackUri = :trackUri")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackUri: String)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Transaction
    suspend fun reorderPlaylistTracks(playlistId: Long, orderedTrackUris: List<String>) {
        val existing = getPlaylistTracksSync(playlistId).associateBy { it.trackUri }
        clearPlaylistTracks(playlistId)
        val reordered = orderedTrackUris.mapIndexed { idx, uri ->
            val old = existing[uri]
            PlaylistTrackEntity(
                playlistId = playlistId,
                trackUri = uri,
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
            insertPlaylistTracks(entries.map { it.copy(id = 0) })
        }
    }

    @Query("SELECT trackUri FROM favorite_tracks ORDER BY addedAt DESC")
    fun observeFavoriteUris(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(favorite: FavoriteTrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavoritesBatch(favorites: List<FavoriteTrackEntity>)

    @Query("DELETE FROM favorite_tracks WHERE trackUri = :trackUri")
    suspend fun removeFavorite(trackUri: String)

    @Transaction
    suspend fun setFavoritesBatch(trackUris: List<String>, makeFavorite: Boolean) {
        if (trackUris.isEmpty()) return
        if (makeFavorite) {
            val now = System.currentTimeMillis()
            addFavoritesBatch(trackUris.map { FavoriteTrackEntity(trackUri = it, addedAt = now) })
        } else {
            trackUris.chunked(500).forEach { chunk ->
                deleteFavoritesByUris(chunk)
            }
        }
    }

    @Query("SELECT * FROM imported_tracks ORDER BY addedAt DESC")
    fun observeImportedTracks(): Flow<List<ImportedTrackEntity>>

    @Query("SELECT trackUri FROM imported_tracks")
    suspend fun getAllImportedTrackUrisSync(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertImportedTrack(track: ImportedTrackEntity)

    @Transaction
    suspend fun insertImportedTrackAndSong(imported: ImportedTrackEntity, song: SongEntity) {
        insertImportedTrack(imported)
        upsertSongsPreservingStats(listOf(song))
    }

    @Query("SELECT * FROM download_records ORDER BY completedAt DESC")
    fun observeDownloadRecords(): Flow<List<DownloadRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownloadRecord(record: DownloadRecordEntity)

    @Query(
        "SELECT songId AS trackUri, COUNT(*) AS playCount, MAX(playedAt) AS lastPlayedAt " +
            "FROM play_events " +
            "WHERE songId NOT IN (SELECT trackUri FROM hidden_tracks) " +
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
            "AND pe.songId NOT IN (SELECT trackUri FROM hidden_tracks) " +
            "ORDER BY pe.playedAt DESC, pe.id DESC"
    )
    fun pagingSourceHistory(): PagingSource<Int, PlayEventHistoryRow>

    @Query("SELECT * FROM play_events WHERE songId = :songId ORDER BY playedAt DESC")
    suspend fun getPlayEventsForSongSync(songId: String): List<PlayEventEntity>

    @Insert
    suspend fun insertPlayEvent(event: PlayEventEntity): Long

    @Query("SELECT COUNT(*) FROM play_events WHERE songId = :songId")
    suspend fun countPlayEventsForSong(songId: String): Int

    @Query("SELECT COALESCE(MAX(playedAt), 0) FROM play_events WHERE songId = :songId")
    suspend fun maxPlayedAtForSong(songId: String): Long

    @Query(
        "SELECT COUNT(*) FROM play_events " +
            "WHERE songId IN (SELECT contentUri FROM songs WHERE groupId = :groupId)"
    )
    suspend fun countPlayEventsForGroup(groupId: String): Int

    @Query(
        "SELECT COALESCE(MAX(playedAt), 0) FROM play_events " +
            "WHERE songId IN (SELECT contentUri FROM songs WHERE groupId = :groupId)"
    )
    suspend fun maxPlayedAtForGroup(groupId: String): Long

    @Query("UPDATE songs SET playCount = :playCount, lastPlayedAt = :lastPlayedAt WHERE contentUri = :songId")
    suspend fun updateSongPlayStats(songId: String, playCount: Int, lastPlayedAt: Long)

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
        val canonicalUri = com.example.data.model.canonicalContentUri(trackUri)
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
    suspend fun insertHiddenTracks(tracks: List<HiddenTrackEntity>)

    @Query("DELETE FROM hidden_tracks WHERE trackUri IN (:trackUris)")
    suspend fun deleteHiddenTracks(trackUris: List<String>)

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

    @Transaction
    suspend fun deleteTracksCompletely(trackUris: List<String>) {
        if (trackUris.isEmpty()) return
        trackUris.chunked(500).forEach { chunk ->
            deleteSongsByUris(chunk)
            deleteImportedTracksByUris(chunk)
            deleteHiddenTracks(chunk)
            deleteDownloadRecordsByUris(chunk)
            deletePlaylistTracksByUris(chunk)
            deleteFavoritesByUris(chunk)
            deletePlayEventsByUris(chunk)
            deleteSearchIndexByUris(chunk)
        }
    }

    // Room FTS4 search index (synced via SQLite triggers on search_index)
    @Query("DELETE FROM search_index")
    suspend fun clearSearchIndex()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSearchIndexEntries(entries: List<SearchIndexEntity>)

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
