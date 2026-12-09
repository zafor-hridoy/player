package com.example.playback

import android.content.Context
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AudioTrack
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerErrorTest {

    private class FakeErroringPlayer(
        private val failingUris: Set<String>
    ) : SimpleBasePlayer(Looper.getMainLooper()) {
        val items = mutableListOf<MediaItem>()
        var currentIndex = 0
        var playWhenReadyState = false
        var repeatModeState = Player.REPEAT_MODE_OFF
        var shuffleEnabledState = false
        var activeError: PlaybackException? = null
        var playbackStateValue = Player.STATE_IDLE
        var seekCalls = 0
        var pauseCalls = 0

        fun loadQueue(tracks: List<AudioTrack>, startIdx: Int = 0) {
            items.clear()
            tracks.forEach { t ->
                items.add(
                    MediaItem.Builder()
                        .setMediaId(t.contentUri)
                        .setUri(t.contentUri)
                        .setMediaMetadata(
                            androidx.media3.common.MediaMetadata.Builder()
                                .setTitle(t.displayTitle)
                                .setArtist(t.displayArtist)
                                .build()
                        )
                        .build()
                )
            }
            currentIndex = startIdx.coerceIn(0, (items.size - 1).coerceAtLeast(0))
            activeError = null
            playbackStateValue = Player.STATE_READY
            playWhenReadyState = false
            invalidateState()
        }

        fun triggerErrorOnCurrent(code: Int = PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND) {
            activeError = PlaybackException("Unplayable file", null, code)
            playbackStateValue = Player.STATE_IDLE
            invalidateState()
        }

        private fun evaluateCurrentItem() {
            val curId = items.getOrNull(currentIndex)?.mediaId
            if (curId != null && curId in failingUris) {
                activeError = PlaybackException(
                    "Missing file: $curId",
                    null,
                    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
                )
                playbackStateValue = Player.STATE_IDLE
            } else {
                activeError = null
                playbackStateValue = if (items.isEmpty()) Player.STATE_IDLE else Player.STATE_READY
            }
        }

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
                .setRepeatMode(repeatModeState)
                .setShuffleModeEnabled(shuffleEnabledState)
                .setPlayWhenReady(playWhenReadyState, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(playbackStateValue)
                .setPlayerError(activeError)
                .build()
        }

        override fun handlePrepare(): ListenableFuture<*> {
            evaluateCurrentItem()
            return Futures.immediateVoidFuture()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            if (!playWhenReady) pauseCalls++
            playWhenReadyState = playWhenReady
            return Futures.immediateVoidFuture()
        }

        override fun handleSeek(
            mediaItemIndex: Int,
            positionMs: Long,
            seekCommand: Int
        ): ListenableFuture<*> {
            seekCalls++
            if (items.isNotEmpty()) {
                currentIndex = mediaItemIndex.coerceIn(0, items.lastIndex)
            }
            activeError = null
            return Futures.immediateVoidFuture()
        }

        override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
            repeatModeState = repeatMode
            return Futures.immediateVoidFuture()
        }

        override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
            shuffleEnabledState = shuffleModeEnabled
            return Futures.immediateVoidFuture()
        }
    }

    @Test
    fun `missing file emits Couldn't play snackbar and skips to next playable track`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tracks = listOf(
            track(1, "Ghost Song"),
            track(2, "Working Song"),
            track(3, "Third Song")
        )
        val fakePlayer = FakeErroringPlayer(failingUris = setOf("content://media/1"))
        fakePlayer.loadQueue(tracks, startIdx = 0)

        val controller = PlaybackController(context, queueBuildDispatcher = Dispatchers.Unconfined)
        val snackbars = mutableListOf<String>()
        val job = launch(Dispatchers.Unconfined) {
            controller.playerErrorEvents.collect { snackbars.add(it) }
        }

        controller.attachPlayerForTest(fakePlayer, tracks)
        shadowOf(Looper.getMainLooper()).idle()

        // Simulate PlaybackException on missing track 0
        fakePlayer.triggerErrorOnCurrent()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf("Couldn't play Ghost Song"), snackbars)
        assertEquals(1, fakePlayer.currentIndex)
        assertEquals("content://media/2", controller.uiState.value.currentTrack?.contentUri)
        assertTrue("Playback should recover and play next valid song", controller.uiState.value.isPlaying)

        job.cancel()
        controller.release()
    }

    @Test
    fun `all broken files with repeat-all stop cleanly without an infinite error loop`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tracks = listOf(
            track(1, "Broken One"),
            track(2, "Broken Two"),
            track(3, "Broken Three")
        )
        val fakePlayer = FakeErroringPlayer(
            failingUris = setOf("content://media/1", "content://media/2", "content://media/3")
        )
        fakePlayer.loadQueue(tracks, startIdx = 0)
        fakePlayer.repeatMode = Player.REPEAT_MODE_ALL

        val controller = PlaybackController(context, queueBuildDispatcher = Dispatchers.Unconfined)
        val snackbars = mutableListOf<String>()
        val job = launch(Dispatchers.Unconfined) {
            controller.playerErrorEvents.collect { snackbars.add(it) }
        }

        controller.attachPlayerForTest(fakePlayer, tracks)
        shadowOf(Looper.getMainLooper()).idle()

        fakePlayer.triggerErrorOnCurrent()
        shadowOf(Looper.getMainLooper()).idle()

        // Each broken song tried at most once, then paused with zero infinite loop
        assertEquals(
            listOf("Couldn't play Broken One", "Couldn't play Broken Two", "Couldn't play Broken Three"),
            snackbars
        )
        assertFalse("Player must pause after all tracks fail", controller.uiState.value.isPlaying)
        assertTrue("Pause must be invoked when queue is exhausted", fakePlayer.pauseCalls >= 1)
        assertTrue("Seek count must be bounded (< queue size)", fakePlayer.seekCalls == 2)

        job.cancel()
        controller.release()
    }

    @Test
    fun `single broken file with REPEAT_MODE_ONE stops immediately without looping`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tracks = listOf(track(1, "Corrupt Solo"))
        val fakePlayer = FakeErroringPlayer(failingUris = setOf("content://media/1"))
        fakePlayer.loadQueue(tracks, startIdx = 0)
        fakePlayer.repeatMode = Player.REPEAT_MODE_ONE

        val controller = PlaybackController(context, queueBuildDispatcher = Dispatchers.Unconfined)
        val snackbars = mutableListOf<String>()
        val job = launch(Dispatchers.Unconfined) {
            controller.playerErrorEvents.collect { snackbars.add(it) }
        }

        controller.attachPlayerForTest(fakePlayer, tracks)
        shadowOf(Looper.getMainLooper()).idle()

        fakePlayer.triggerErrorOnCurrent()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf("Couldn't play Corrupt Solo"), snackbars)
        assertEquals(0, fakePlayer.seekCalls)
        assertFalse(controller.uiState.value.isPlaying)

        job.cancel()
        controller.release()
    }

    private fun track(id: Long, title: String): AudioTrack = AudioTrack(
        id = id,
        contentUri = "content://media/$id",
        title = title,
        artist = "Artist",
        album = "Album",
        folderName = "Music",
        mimeType = "audio/mpeg",
        durationMs = 180_000L,
        sizeBytes = 3_000_000L,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L,
        displayTitle = title,
        displayArtist = "Artist"
    )
}
