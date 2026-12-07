package com.example.data.model

data class AudioTrack(
    val id: Long,
    val contentUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val folderName: String,
    val mimeType: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val albumArtUri: String?,
    val dateAddedSec: Long,
    val isFavorite: Boolean = false
)

data class AlbumGroup(
    val name: String,
    val artist: String,
    val albumArtUri: String?,
    val tracks: List<AudioTrack>
)

data class FolderGroup(
    val folderName: String,
    val tracks: List<AudioTrack>
)

data class PlaylistWithTracks(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val tracks: List<AudioTrack>
)

enum class DownloadStatus {
    DOWNLOADING,
    SAVED,
    FAILED
}

data class DownloadTask(
    val id: String,
    val fileName: String,
    val progressPercent: Int,
    val status: DownloadStatus,
    val savedUri: String? = null,
    val errorMessage: String? = null
)
