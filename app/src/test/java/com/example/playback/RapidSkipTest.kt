package com.example.playback

import android.content.Context
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AudioTrack
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RapidSkipTest {

    private class RapidFakePlayer(initialItems: List<MediaItem>) : SimpleBasePlayer(Looper.getMainLooper()) {
        private val items = initialItems.toMutableList()
        var index = 0
        var playing = true
        var positionMs = 0L
        var skipCommandsReceived = 0

        override fun getState(): State {
            val itemData = items.mapIndexed { idx, item ->
                MediaItemData.Builder(item.mediaId.ifBlank { "id_$idx" })
                    .setMediaItem(item)
                    .setMediaMetadata(item.mediaMetadata)
                    .build()
            }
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
                .setCurrentMediaItemIndex(index.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
                .setContentPositionMs(positionMs)
                .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(Player.STATE_READY)
                .build()
        }

        override fun handleSeek(
            mediaItemIndex: Int,
            positionMs: Long,
            seekCommand: Int
        ): ListenableFuture<*> {
            skipCommandsReceived++
            if (mediaItemIndex in items.indices) {
                index = mediaItemIndex
            }
            this.positionMs = positionMs.coerceAtLeast(0L)
            return Futures.immediateVoidFuture()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            playing = playWhenReady
            return Futures.immediateVoidFuture()
        }
    }

    @Test
    fun twentySkipCommandsInTwoSeconds_uiStateMatchesPlayerStateAtEnd() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tracks = (0 until 30).map { i ->
            AudioTrack(
                id = i.toLong() + 1L,
                contentUri = "content://media/external/audio/media/${i + 1}",
                title = "Song $i",
                artist = "Artist $i",
                album = "Album",
                folderName = "Music",
                mimeType = "audio/mpeg",
                durationMs = 200_000L,
                sizeBytes = 3_000_000L,
                albumArtUri = null,
                dateAddedSec = 1_700_000_000L + i,
                displayTitle = "Song $i",
                displayArtist = "Artist $i"
            )
        }
        val builder = QueueMediaItemBuilder(context.packageName)
        val mediaItems = tracks.map { builder.buildMediaItem(it, "Songs") }

        val fakePlayer = RapidFakePlayer(mediaItems)
        val persistCount = AtomicInteger(0)
        val controller = PlaybackController(context)
        controller.onSessionPersist = { _, _, _, _, _, _ ->
            persistCount.incrementAndGet()
        }

        try {
            controller.attachPlayerForTest(fakePlayer, tracks, "Songs")
            shadowOf(Looper.getMainLooper()).idle()

            // Fire 20 skip commands across ~2 seconds (10 taps/second = 100ms apart),
            // mixing skipNext, skipPrevious, and interleaved play/pause taps.
            for (step in 0 until 20) {
                when {
                    step == 5 || step == 12 -> controller.skipPrevious()
                    else -> controller.skipNext()
                }
                if (step == 7 || step == 8) {
                    controller.togglePlayPause()
                }
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(100L)
            }

            // Drain any pending main-thread callbacks and debounced persistence
            shadowOf(Looper.getMainLooper()).idle()

            // All 20 skip commands were dispatched immediately without dropping or freezing
            assertEquals(20, fakePlayer.skipCommandsReceived)

            // Final UI state MUST strictly match the player's authoritative state
            val ui = controller.uiState.value
            assertEquals(fakePlayer.currentMediaItemIndex, ui.currentIndex)
            assertEquals(fakePlayer.currentMediaItem?.mediaId, ui.currentTrack?.contentUri)
            assertEquals(fakePlayer.isPlaying, ui.isPlaying)
            assertEquals(fakePlayer.shuffleModeEnabled, ui.shuffleEnabled)
            assertEquals(fakePlayer.repeatMode, ui.repeatMode)
            assertEquals(tracks.size, ui.queue.size)

            // 18 nexts - 2 prevs = index 16
            assertEquals(16, fakePlayer.currentMediaItemIndex)
            assertEquals(16, ui.currentIndex)
            assertEquals(tracks[16].contentUri, ui.currentTrack?.contentUri)

            // Rapid input persistence was debounced (far fewer than 20 full queue writes)
            assertTrue("Expected debounced persistence (< 20 writes), got ${persistCount.get()}", persistCount.get() < 20)
        } finally {
            controller.release()
            fakePlayer.release()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
