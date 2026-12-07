package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface MusicDao {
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

    @Query("DELETE FROM favorite_tracks WHERE trackUri = :trackUri")
    suspend fun removeFavorite(trackUri: String)

    @Query("SELECT * FROM eq_presets ORDER BY id DESC")
    fun observeEqPresets(): Flow<List<EqPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEqPreset(preset: EqPresetEntity)

    @Query("DELETE FROM eq_presets WHERE id = :presetId")
    suspend fun deleteEqPreset(presetId: Long)

    @Query("SELECT * FROM imported_tracks ORDER BY addedAt DESC")
    fun observeImportedTracks(): Flow<List<ImportedTrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertImportedTrack(track: ImportedTrackEntity)

    @Query("SELECT * FROM download_records ORDER BY completedAt DESC")
    fun observeDownloadRecords(): Flow<List<DownloadRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownloadRecord(record: DownloadRecordEntity)

    @Query("SELECT * FROM play_history ORDER BY lastPlayedAt DESC")
    fun observePlayHistory(): Flow<List<PlayHistoryEntity>>

    @Query("SELECT * FROM play_history WHERE trackUri = :trackUri LIMIT 1")
    suspend fun getPlayHistorySync(trackUri: String): PlayHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlayHistory(entry: PlayHistoryEntity)

    @Transaction
    suspend fun recordPlay(trackUri: String, playedAtMs: Long) {
        val existing = getPlayHistorySync(trackUri)
        val next = PlayHistoryEntity(
            trackUri = trackUri,
            playCount = (existing?.playCount ?: 0) + 1,
            lastPlayedAt = playedAtMs
        )
        upsertPlayHistory(next)
    }
}
