package com.example.playback

import android.content.Context
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.Timeline
import androidx.test.core.app.ApplicationProvider
import com.example.data.media.NowPlayingArtworkProcessor
import com.example.data.model.AudioTrack
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QueueBuildTest {

    private class RecordingQueueFileLayer : QueueFileLayer {
        val callCount = AtomicInteger(0)
        val recordedCalls = CopyOnWriteArrayList<String>()

        override fun fileExists(path: String): Boolean {
            callCount.incrementAndGet()
            recordedCalls.add("exists:$path")
            return false
        }

        override fun readFileBytes(path: String): ByteArray? {
            callCount.incrementAndGet()
            recordedCalls.add("read:$path")
            return null
        }

        override fun writeFileBytes(path: String, bytes: ByteArray) {
            callCount.incrementAndGet()
            recordedCalls.add("write:$path")
        }
    }

    private class RecordingFakePlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        val items = mutableListOf<MediaItem>()
        var currentIndex = 0
        var playing = false
        var prepared = false
        var firstSetMediaItemsCount = -1
        var firstSetMediaItemId: String? = null
        var firstPlayWhenReadyMediaItemCount = -1
        var addMediaItemsCalls = 0

        override fun getState(): State {
            val itemData = items.mapIndexed { idx, item ->
                MediaItemData.Builder(item.mediaId.ifBlank { "id_$idx" })
                    .setMediaItem(item)
                    .setMediaMetadata(item.mediaMetadata)
                    .build()
            }
            val safeIdx = if (items.isEmpty()) 0 else currentIndex.coerceIn(0, items.lastIndex)
            return State.Builder()
                .setAvailableCommands(
                    Player.Commands.Builder()
                        .addAll(
                            Player.COMMAND_PLAY_PAUSE,
                            Player.COMMAND_PREPARE,
                            Player.COMMAND_STOP,
                            Player.COMMAND_SEEK_TO_NEXT,
                            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                            Player.COMMAND_SEEK_TO_PREVIOUS,
                            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                            Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
                            Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                            Player.COMMAND_SET_MEDIA_ITEM,
                            Player.COMMAND_CHANGE_MEDIA_ITEMS,
                            Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                            Player.COMMAND_GET_TIMELINE,
                            Player.COMMAND_GET_METADATA,
                            Player.COMMAND_SET_SHUFFLE_MODE,
                            Player.COMMAND_SET_REPEAT_MODE
                        )
                        .build()
                )
                .setPlaylist(itemData)
                .setCurrentMediaItemIndex(safeIdx)
                .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(if (items.isEmpty()) Player.STATE_IDLE else Player.STATE_READY)
                .build()
        }

        override fun handleSetMediaItems(
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<*> {
            if (firstSetMediaItemsCount < 0) {
                firstSetMediaItemsCount = mediaItems.size
                firstSetMediaItemId = mediaItems.getOrNull(startIndex.coerceAtLeast(0))?.mediaId
            }
            items.clear()
            items.addAll(mediaItems)
            currentIndex = if (items.isEmpty()) 0 else startIndex.coerceIn(0, items.lastIndex)
            return Futures.immediateVoidFuture()
        }

        override fun handleAddMediaItems(index: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> {
            addMediaItemsCalls++
            val safeInsert = index.coerceIn(0, items.size)
            items.addAll(safeInsert, mediaItems)
            if (safeInsert <= currentIndex && items.size > mediaItems.size) {
                currentIndex += mediaItems.size
            }
            return Futures.immediateVoidFuture()
        }

        override fun handlePrepare(): ListenableFuture<*> {
            prepared = true
            return Futures.immediateVoidFuture()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            playing = playWhenReady
            if (playWhenReady && firstPlayWhenReadyMediaItemCount < 0) {
                firstPlayWhenReadyMediaItemCount = items.size
            }
            return Futures.immediateVoidFuture()
        }
    }

    private fun makeTracks(count: Int): List<AudioTrack> =
        (0 until count).map { i ->
            AudioTrack(
                id = i.toLong() + 1L,
                contentUri = "content://media/external/audio/media/${i + 1}",
                title = "Track $i",
                artist = "Artist ${i % 20}",
                album = "Album ${i % 10}",
                folderName = "Music",
                mimeType = "audio/mpeg",
                durationMs = 180_000L + (i * 100L),
                sizeBytes = 4_000_000L,
                albumArtUri = null,
                dateAddedSec = 1_700_000_000L + i,
                displayTitle = "Track $i",
                displayArtist = "Artist ${i % 20}"
            )
        }

    private fun countFilesRecursively(dir: File): Int {
        if (!dir.exists()) return 0
        return dir.walkTopDown().count { it.isFile }
    }

    @Test
    fun building500SongQueue_performsZeroFileIO_andStartsTappedSongFirstAtStartIndex() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recordingFileLayer = RecordingQueueFileLayer()
        val tracks = makeTracks(500)
        val tappedIndex = 247
        val tappedTrack = tracks[tappedIndex]

        val filesBefore = countFilesRecursively(context.filesDir)

        // 1. Direct QueueMediaItemBuilder check (500 songs on Dispatchers.Default, 0 file I/O)
        val builder = QueueMediaItemBuilder(context.packageName, recordingFileLayer)
        val builtItems = runBlocking {
            builder.buildQueueMediaItems(tracks, sourceLabel = "Songs", dispatcher = Dispatchers.Default)
        }
        assertEquals(500, builtItems.size)
        assertEquals(tappedTrack.contentUri, builtItems[tappedIndex].mediaId)
        assertEquals(0, recordingFileLayer.callCount.get())
        assertEquals(filesBefore, countFilesRecursively(context.filesDir))
        assertEquals(
            NowPlayingArtworkProcessor.deterministicNotificationCoverUri(context.packageName, tappedTrack.contentUri),
            builtItems[tappedIndex].mediaMetadata.artworkUri?.toString()
        )

        // 2. End-to-end PlaybackController.playQueue check: tapped song starts FIRST,
        //    optimistic UI updates immediately, and full 500-item queue splices around startIndex
        //    with zero file I/O.
        val fakePlayer = RecordingFakePlayer()
        val controller = PlaybackController(
            context = context,
            queueFileLayer = recordingFileLayer,
            queueBuildDispatcher = Dispatchers.Default
        )
        try {
            controller.attachPlayerForTest(fakePlayer, emptyList(), "Songs")
            controller.playQueue(tracks = tracks, startIndex = tappedIndex, sourceLabel = "Songs")
            shadowOf(Looper.getMainLooper()).idle()

            // Tapped song started FIRST on player (single item before splicing the other 499)
            assertEquals(1, fakePlayer.firstSetMediaItemsCount)
            assertEquals(tappedTrack.contentUri, fakePlayer.firstSetMediaItemId)
            assertEquals(1, fakePlayer.firstPlayWhenReadyMediaItemCount)

            // Optimistic UI already reflects tapped song and playing state immediately
            assertEquals(tappedTrack.contentUri, controller.uiState.value.currentTrack?.contentUri)
            assertEquals(tappedIndex, controller.uiState.value.currentIndex)
            assertTrue(controller.uiState.value.isPlaying)

            // Pump Main Looper while Dispatchers.Default finishes building the surrounding 499 items
            val deadlineNs = System.nanoTime() + 5_000_000_000L
            while (controller.isQueueBuildActiveForTest() && System.nanoTime() < deadlineNs) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5L)
            }
            shadowOf(Looper.getMainLooper()).idle()

            // Full 500-song queue is now loaded with tapped song strictly at tappedIndex (247)
            assertEquals(500, fakePlayer.mediaItemCount)
            assertEquals(tappedIndex, fakePlayer.currentMediaItemIndex)
            assertEquals(tappedTrack.contentUri, fakePlayer.getMediaItemAt(tappedIndex).mediaId)
            assertEquals(tracks.first().contentUri, fakePlayer.getMediaItemAt(0).mediaId)
            assertEquals(tracks.last().contentUri, fakePlayer.getMediaItemAt(499).mediaId)
            assertNotNull(fakePlayer.getMediaItemAt(tappedIndex).mediaMetadata.artworkUri)
            assertEquals(tappedIndex, controller.uiState.value.currentIndex)
            assertEquals(tappedTrack.contentUri, controller.uiState.value.currentTrack?.contentUri)

            // Zero file I/O occurred during the entire 500-song queue build
            assertEquals(0, recordingFileLayer.callCount.get())
            assertEquals(filesBefore, countFilesRecursively(context.filesDir))
        } finally {
            controller.release()
            fakePlayer.release()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
