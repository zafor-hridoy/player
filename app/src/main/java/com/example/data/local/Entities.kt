package com.example.data.local

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Immutable
@Entity(
    tableName = "songs",
    indices = [
        Index(value = ["displayTitle"]),
        Index(value = ["displayArtist"]),
        Index(value = ["groupId"]),
        Index(value = ["folderName"]),
        Index(value = ["lastPlayedAt"]),
        Index(value = ["playCount"]),
        Index(value = ["dateAddedSec"]),
        Index(value = ["isTrashed"])
    ]
)
data class SongEntity(
    @PrimaryKey val contentUri: String,
    val mediaStoreId: Long = 0L,
    val rawTitle: String,
    val rawArtist: String,
    val displayTitle: String,
    val displayArtist: String,
    val album: String,
    val folderName: String,
    val mimeType: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val albumArtUri: String?,
    val dateAddedSec: Long,
    val relativePath: String = "",
    val metadataVersion: Int = 1,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val groupId: String = "",
    val useOriginalTitle: Boolean = false,
    val swapTitleArtist: Boolean = false,
    val isTrashed: Boolean = false,
    val displayName: String = ""
)

@Immutable
@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "playlist_tracks",
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["playlistId"]),
        Index(value = ["trackUri"]),
        Index(value = ["playlistId", "position"])
    ]
)
data class PlaylistTrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val trackUri: String,
    val position: Int,
    val addedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "favorite_tracks")
data class FavoriteTrackEntity(
    @PrimaryKey val trackUri: String,
    val addedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "eq_presets")
data class EqPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val bandLevelsCsv: String,
    val bassBoost: Int,
    val virtualizer: Int
)

@Immutable
@Entity(tableName = "imported_tracks")
data class ImportedTrackEntity(
    @PrimaryKey val trackUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val folderName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val mimeType: String,
    val addedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "download_records",
    indices = [Index(value = ["savedUri"])]
)
data class DownloadRecordEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val savedUri: String,
    val sourceUrl: String,
    val completedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "play_events",
    indices = [
        Index(value = ["songId"]),
        Index(value = ["playedAt"])
    ]
)
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val songId: String,
    val playedAt: Long,
    val listenedMs: Long,
    val source: String
)

@Immutable
data class PlayHistoryEntity(
    val trackUri: String,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L
)

@Immutable
@Entity(
    tableName = "hidden_tracks",
    indices = [
        Index(value = ["trackUri"]),
        Index(value = ["hiddenAt"])
    ]
)
data class HiddenTrackEntity(
    @PrimaryKey val trackUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val hiddenAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "search_index",
    indices = [Index(value = ["trackUri"], unique = true)]
)
data class SearchIndexEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "rowid")
    val rowId: Int = 0,
    val trackUri: String,
    val displayTitle: String,
    val displayArtist: String,
    val album: String,
    val folderName: String,
    val playlistNames: String,
    val normalizedTitle: String,
    val normalizedArtist: String,
    val normalizedAlbum: String,
    val normalizedFolder: String,
    val normalizedPlaylists: String
)

@Immutable
@Fts4(contentEntity = SearchIndexEntity::class)
@Entity(tableName = "search_index_fts")
data class SearchIndexFtsEntity(
    val displayTitle: String,
    val displayArtist: String,
    val album: String,
    val folderName: String,
    val playlistNames: String,
    val normalizedTitle: String,
    val normalizedArtist: String,
    val normalizedAlbum: String,
    val normalizedFolder: String,
    val normalizedPlaylists: String
)
