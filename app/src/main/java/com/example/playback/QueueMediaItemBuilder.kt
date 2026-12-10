package com.example.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.example.data.media.NowPlayingArtworkProcessor
import com.example.data.model.AudioTrack
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Abstraction over any file operations that queue building might ever attempt.
 * Queue building MUST remain strictly zero-I/O (never invoking this layer);
 * tests pass a recording implementation to assert zero disk touches.
 */
interface QueueFileLayer {
    fun fileExists(path: String): Boolean
    fun readFileBytes(path: String): ByteArray?
    fun writeFileBytes(path: String, bytes: ByteArray)
}

/**
 * Builds Media3 [MediaItem] queues purely in memory on [Dispatchers.Default] with zero disk I/O.
 *
 * Each item receives a deterministic FileProvider `artworkUri` derived solely from the app's
 * package name, the track's normalized contentUri key, and the artwork cache version. The actual
 * cover file is created/verified lazily off the main thread by [PlaybackService] (protected by
 * [MediaSessionArtworkCoordinator]'s `mediaId` guard so notifications never show another song's art).
 */
class QueueMediaItemBuilder(
    private val packageName: String,
    @Suppress("unused")
    private val fileLayer: QueueFileLayer? = null
) {

    fun buildMediaItem(
        track: AudioTrack,
        sourceLabel: String
    ): MediaItem {
        val canonicalUri = com.example.data.model.canonicalContentUri(track.contentUri)
        val deterministicCoverUri = NowPlayingArtworkProcessor.deterministicNotificationCoverUri(
            packageName = packageName,
            trackKey = canonicalUri
        )
        val extrasBundle = Bundle().apply {
            putString(PlaybackService.EXTRA_PLAY_SOURCE, sourceLabel)
            if (!track.albumArtUri.isNullOrBlank()) {
                putString(PlaybackService.EXTRA_FALLBACK_ART_URI, track.albumArtUri)
            }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.displayTitle)
            .setArtist(track.displayArtist)
            .setAlbumTitle(track.album)
            .setArtworkUri(Uri.parse(deterministicCoverUri))
            .setExtras(extrasBundle)
            .apply {
                if (track.durationMs > 0L) setDurationMs(track.durationMs)
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(canonicalUri)
            .setUri(Uri.parse(track.contentUri))
            .setMediaMetadata(metadata)
            .build()
    }

    suspend fun buildQueueMediaItems(
        tracks: List<AudioTrack>,
        sourceLabel: String,
        dispatcher: CoroutineDispatcher = Dispatchers.Default
    ): List<MediaItem> = withContext(dispatcher) {
        ArrayList<MediaItem>(tracks.size).apply {
            for (track in tracks) {
                add(buildMediaItem(track, sourceLabel))
            }
        }
    }

    data class SurroundingMediaItems(
        val before: List<MediaItem>,
        val after: List<MediaItem>
    )

    suspend fun buildSurroundingMediaItems(
        tracks: List<AudioTrack>,
        pivotIndex: Int,
        sourceLabel: String,
        dispatcher: CoroutineDispatcher = Dispatchers.Default
    ): SurroundingMediaItems = withContext(dispatcher) {
        val safePivot = pivotIndex.coerceIn(0, tracks.lastIndex)
        val before = ArrayList<MediaItem>(safePivot).apply {
            for (i in 0 until safePivot) {
                add(buildMediaItem(tracks[i], sourceLabel))
            }
        }
        val afterCount = (tracks.size - safePivot - 1).coerceAtLeast(0)
        val after = ArrayList<MediaItem>(afterCount).apply {
            for (i in (safePivot + 1) until tracks.size) {
                add(buildMediaItem(tracks[i], sourceLabel))
            }
        }
        SurroundingMediaItems(before = before, after = after)
    }
}
