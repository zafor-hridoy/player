package com.example.data.model

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Immutable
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
    val isFavorite: Boolean = false,
    val relativePath: String = "",
    val displayTitle: String = title,
    val displayArtist: String = artist,
    val groupId: String = contentUri,
    val bitrateKbps: Int = 0,
    val useOriginalTitle: Boolean = false,
    val swapTitleArtist: Boolean = false
) {
    val formattedDuration: String = formatTrackDuration(durationMs)
    val titleInitial: String = extractInitial(title)
    val artistInitial: String = extractInitial(artist)
    val albumInitial: String = extractInitial(album)
    val addedMonthYear: String = formatEpochMonthYear(dateAddedSec)
}

internal fun formatTrackDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L)) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

internal fun extractInitial(value: String): String {
    val first = value.trim().firstOrNull { it.isLetterOrDigit() } ?: return "#"
    return if (first.isLetter()) first.uppercaseChar().toString() else "#"
}

private val monthYearThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("MMM ''yy", Locale.US)
}

internal fun formatEpochMonthYear(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return "#"
    val fmt = monthYearThreadLocal.get() ?: SimpleDateFormat("MMM ''yy", Locale.US)
    return fmt.format(Date(epochSeconds * 1000L))
}

/**
 * Single canonical key for every song across MediaStore, Room (`songs`, `play_events`),
 * Media3 queue (`MediaItem.mediaId`), and all UI play-count lookups.
 */
fun canonicalContentUri(uri: String): String {
    if (uri.isEmpty()) return uri
    return uri.replace("content://media/external_primary/", "content://media/external/")
}

/**
 * Formats play count caption shown next to song duration ("1 play", "3 plays"); null when 0.
 */
fun formatPlayCountCaption(playCount: Int): String? {
    if (playCount <= 0) return null
    return if (playCount == 1) "1 play" else "$playCount plays"
}

enum class AutoPlaylistKind(val title: String, val subtitle: String) {
    FAVORITES("Favorites", "Liked songs"),
    RECENTLY_ADDED("Recently added", "Added in the last 30 days"),
    RECENTLY_PLAYED("Recently played", "Played history"),
    MOST_PLAYED("Most played", "Top tracks on device")
}

@Immutable
data class AutoPlaylist(
    val kind: AutoPlaylistKind,
    val tracks: ImmutableList<AudioTrack>
) {
    constructor(
        kind: AutoPlaylistKind,
        tracks: List<AudioTrack>
    ) : this(
        kind = kind,
        tracks = tracks.toImmutableList()
    )
}

@Immutable
data class AlbumGroup(
    val name: String,
    val artist: String,
    val albumArtUri: String?,
    val tracks: ImmutableList<AudioTrack>
) {
    val nameInitial: String = extractInitial(name)
    val artistInitial: String = extractInitial(artist)
    val totalDurationFormatted: String = formatTrackDuration(tracks.sumOf { it.durationMs })
    val formattedTotalDuration: String = totalDurationFormatted
    val latestAddedMonthYear: String = formatEpochMonthYear(tracks.maxOfOrNull { it.dateAddedSec } ?: 0L)
    val addedMonthYear: String = latestAddedMonthYear

    constructor(
        name: String,
        artist: String,
        albumArtUri: String?,
        tracks: List<AudioTrack>
    ) : this(
        name = name,
        artist = artist,
        albumArtUri = albumArtUri,
        tracks = tracks.toImmutableList()
    )
}

@Immutable
data class ArtistGroup(
    val name: String,
    val tracks: ImmutableList<AudioTrack>
) {
    constructor(
        name: String,
        tracks: List<AudioTrack>
    ) : this(
        name = name,
        tracks = tracks.toImmutableList()
    )
}

@Immutable
data class FolderGroup(
    val folderName: String,
    val tracks: ImmutableList<AudioTrack>
) {
    val nameInitial: String = extractInitial(folderName)
    val totalDurationFormatted: String = formatTrackDuration(tracks.sumOf { it.durationMs })
    val formattedTotalDuration: String = totalDurationFormatted
    val latestAddedMonthYear: String = formatEpochMonthYear(tracks.maxOfOrNull { it.dateAddedSec } ?: 0L)
    val addedMonthYear: String = latestAddedMonthYear

    constructor(
        folderName: String,
        tracks: List<AudioTrack>
    ) : this(
        folderName = folderName,
        tracks = tracks.toImmutableList()
    )
}

@Immutable
data class PlaylistWithTracks(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val tracks: ImmutableList<AudioTrack>
) {
    val nameInitial: String = extractInitial(name)
    val totalDurationMs: Long = tracks.sumOf { it.durationMs }
    val totalDurationFormatted: String = formatTrackDuration(totalDurationMs)
    val formattedTotalDuration: String = totalDurationFormatted
    val createdMonthYear: String = formatEpochMonthYear(createdAt / 1000L)

    constructor(
        id: Long,
        name: String,
        createdAt: Long,
        tracks: List<AudioTrack>
    ) : this(
        id = id,
        name = name,
        createdAt = createdAt,
        tracks = tracks.toImmutableList()
    )
}

enum class DownloadStatus {
    DOWNLOADING,
    SAVED,
    FAILED
}

@Immutable
data class DownloadTask(
    val id: String,
    val fileName: String,
    val progressPercent: Int,
    val status: DownloadStatus,
    val savedUri: String? = null,
    val errorMessage: String? = null,
    val thumbnailUrl: String? = null,
    val statusDetail: String? = null,
    val isBuiltInEngine: Boolean = false,
    val downloadEngine: com.example.downloader.DownloadEngine =
        if (isBuiltInEngine) com.example.downloader.DownloadEngine.BUILT_IN else com.example.downloader.DownloadEngine.WEBSITE,
    val sourceUrl: String? = null,
    val errorReason: String? = null,
    val rawErrorDetails: String? = null
)
