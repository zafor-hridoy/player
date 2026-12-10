package com.example.playback

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.test.utils.FakeClock
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AudioTrack
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RealMp3SeekTest {

    private val targetSeekMs = 191_000L // 3:11
    private val toleranceMs = 1_500L

    private fun extractResourceToTempFile(context: Context, resourcePath: String, outName: String): File {
        val stream = javaClass.classLoader?.getResourceAsStream(resourcePath)
        assertNotNull("Missing test MP3 resource: $resourcePath", stream)
        val outFile = File(context.cacheDir, outName)
        stream!!.use { input ->
            outFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        assertTrue("Extracted MP3 must be non-empty: $outName", outFile.length() > 100_000L)
        return outFile
    }

    private fun verifyRealExoPlayerSeek(resourcePath: String, label: String) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mp3File = extractResourceToTempFile(context, resourcePath, "test_$label.mp3")
        val extractorsFactory = PlaybackService.createExtractorsFactory()
        val renderersFactory = PlaybackService.createRenderersFactory(context)
        val mediaSourceFactory = DefaultMediaSourceFactory(context, extractorsFactory)

        val clock = FakeClock(/* isAutoAdvancing= */ true)
        val player = ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setClock(clock)
            .build()

        try {
            val mediaItem = MediaItem.Builder()
                .setMediaId(Uri.fromFile(mp3File).toString())
                .setUri(Uri.fromFile(mp3File))
                .build()

            player.setMediaItem(mediaItem)
            player.playWhenReady = true
            player.prepare()

            TestPlayerRunHelper.runUntilPlaybackState(player, Player.STATE_READY)

            assertTrue(
                "$label: isCurrentMediaItemSeekable must be true (duration=${player.duration}ms)",
                player.isCurrentMediaItemSeekable
            )
            assertTrue(
                "$label: COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM must be available",
                player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            )
            assertTrue(
                "$label: duration should be ~240s, got ${player.duration}ms",
                player.duration >= 220_000L
            )

            // Seek to 3:11 (191_000 ms)
            player.seekTo(targetSeekMs)
            TestPlayerRunHelper.runUntilPlaybackState(player, Player.STATE_READY)

            val landedPosMs = player.currentPosition
            val deltaMs = abs(landedPosMs - targetSeekMs)
            println("REAL_SEEK_RESULT[$label]: duration=${player.duration}ms landed=${landedPosMs}ms delta=${deltaMs}ms")
            assertTrue(
                "$label: seek to ${targetSeekMs}ms landed at ${landedPosMs}ms (delta=${deltaMs}ms > ${toleranceMs}ms)",
                deltaMs <= toleranceMs
            )

            // Advance playback past 2 seconds after seek (account for 1s PCM buffer)
            // and verify it stayed there without snapping back
            val targetAdvanceMs = landedPosMs + 3_000L
            TestPlayerRunHelper.advance(player).untilPosition(/* mediaItemIndex= */ 0, targetAdvanceMs)
            val posAfter2s = player.currentPosition
            println("REAL_SEEK_AFTER_2S[$label]: after2s=${posAfter2s}ms (landed=${landedPosMs}ms)")
            assertTrue(
                "$label: position after 2s (${posAfter2s}ms) snapped back below ${landedPosMs + 1_500L}ms",
                posAfter2s >= landedPosMs + 1_500L
            )
            assertTrue(
                "$label: position after 2s (${posAfter2s}ms) stayed near target+2s",
                posAfter2s >= targetSeekMs - toleranceMs
            )
        } finally {
            player.release()
            mp3File.delete()
        }
    }

    @Test
    fun realExoPlayer_seekTo3m11s_cbrNoXingMp3_landsAccuratelyAndDoesNotSnapBack() {
        verifyRealExoPlayerSeek("seek/cbr_no_xing.mp3", "cbr_no_xing")
    }

    @Test
    fun realExoPlayer_seekTo3m11s_vbrWithXingMp3_landsAccuratelyAndDoesNotSnapBack() {
        verifyRealExoPlayerSeek("seek/vbr_with_xing.mp3", "vbr_with_xing")
    }

    @Test
    fun realExoPlayer_seekTo3m11s_vbrNoHeaderMp3_landsAccuratelyAndDoesNotSnapBack() {
        verifyRealExoPlayerSeek("seek/vbr_no_header.mp3", "vbr_no_header")
    }

    private class SessionSeekFakePlayer(
        private val item: MediaItem,
        var durationMs: Long = 240_000L
    ) : SimpleBasePlayer(Looper.getMainLooper()) {
        var seekEnabled = false
        var posMs = 15_000L
        var playing = true
        val receivedSeeks = mutableListOf<Long>()
        var setMediaItemsCount = 0

        fun enableSeekCommand() {
            seekEnabled = true
            invalidateState()
        }

        fun simulatePositionUpdate(newPosMs: Long) {
            posMs = newPosMs
            invalidateState()
        }

        override fun getState(): State {
            val cmds = Player.Commands.Builder()
                .addAll(
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_PREPARE,
                    Player.COMMAND_STOP,
                    Player.COMMAND_SET_MEDIA_ITEM,
                    Player.COMMAND_CHANGE_MEDIA_ITEMS,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_TIMELINE,
                    Player.COMMAND_GET_METADATA
                )
            if (seekEnabled) {
                cmds.add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            }
            val itemData = MediaItemData.Builder(item.mediaId)
                .setMediaItem(item)
                .setMediaMetadata(item.mediaMetadata)
                .setIsSeekable(seekEnabled)
                .setDurationUs(durationMs * 1_000L)
                .build()
            return State.Builder()
                .setAvailableCommands(cmds.build())
                .setPlaylist(listOf(itemData))
                .setCurrentMediaItemIndex(0)
                .setContentPositionMs(posMs)
                .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(Player.STATE_READY)
                .build()
        }

        override fun handleSeek(
            mediaItemIndex: Int,
            positionMs: Long,
            seekCommand: Int
        ): ListenableFuture<*> {
            receivedSeeks.add(positionMs)
            posMs = positionMs.coerceAtLeast(0L)
            return Futures.immediateVoidFuture()
        }

        override fun handleSetMediaItems(
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<*> {
            setMediaItemsCount++
            posMs = startPositionMs.coerceAtLeast(0L)
            return Futures.immediateVoidFuture()
        }
    }

    @Test
    fun pulseSessionForwardingPlayer_propagatesOnAvailableCommandsChanged_andControllerSeekDoesNotSnapBack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val track = AudioTrack(
            id = 42L,
            contentUri = "content://media/external/audio/media/42",
            title = "Long Track",
            artist = "Test Artist",
            album = "Album",
            folderName = "Music",
            mimeType = "audio/mpeg",
            durationMs = 240_000L,
            sizeBytes = 4_000_000L,
            albumArtUri = null,
            dateAddedSec = 1_700_000_000L,
            displayTitle = "Long Track",
            displayArtist = "Test Artist"
        )
        val item = MediaItem.Builder()
            .setMediaId(track.contentUri)
            .setUri(track.contentUri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.displayTitle)
                    .setArtist(track.displayArtist)
                    .setDurationMs(track.durationMs)
                    .build()
            )
            .build()

        val underlying = SessionSeekFakePlayer(item)
        val seekCallbackTargets = mutableListOf<Long>()
        val forwarding = PulseSessionForwardingPlayer(
            delegate = underlying,
            onSeekRequested = { pos -> seekCallbackTargets.add(pos) }
        )

        // 1. Verify onAvailableCommandsChanged propagates through PulseSessionForwardingPlayer
        val commandsChangedCount = AtomicInteger(0)
        var lastSawSeekCommand = false
        val probeListener = object : Player.Listener {
            override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                commandsChangedCount.incrementAndGet()
                lastSawSeekCommand = availableCommands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            }
        }
        forwarding.addListener(probeListener)
        assertFalse(forwarding.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))

        underlying.enableSeekCommand()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(
            "PulseSessionForwardingPlayer MUST forward onAvailableCommandsChanged to MediaSession",
            commandsChangedCount.get() >= 1 && lastSawSeekCommand
        )
        assertTrue(forwarding.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))

        // 2. Bind PlaybackController to the forwarding player and seek to 191_000ms
        val controller = PlaybackController(context)
        try {
            controller.attachPlayerForTest(forwarding, listOf(track), "Songs")
            shadowOf(Looper.getMainLooper()).idle()

            controller.seekTo(targetSeekMs)
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(listOf(targetSeekMs), seekCallbackTargets)
            assertEquals(listOf(targetSeekMs), underlying.receivedSeeks)
            assertEquals(targetSeekMs, controller.playbackPositionMs.value)

            // 3. A delayed startup restorePausedSession after user interaction MUST NOT overwrite position
            val setMediaItemsBefore = underlying.setMediaItemsCount
            controller.restorePausedSession(
                tracks = listOf(track),
                startIndex = 0,
                positionMs = 12_000L,
                sourceLabel = "Songs"
            )
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(
                "restorePausedSession must be ignored after user has interacted with playback",
                setMediaItemsBefore,
                underlying.setMediaItemsCount
            )
            assertEquals(targetSeekMs, underlying.currentPosition)
            assertEquals(targetSeekMs, controller.playbackPositionMs.value)
        } finally {
            forwarding.removeListener(probeListener)
            controller.release()
        }
    }
}
