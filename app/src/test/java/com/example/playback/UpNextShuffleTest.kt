package com.example.playback

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AudioTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpNextShuffleTest {

    private fun track(index: Int): AudioTrack = AudioTrack(
        id = index.toLong(),
        contentUri = "content://media/external/audio/media/$index",
        title = "Song $index",
        artist = "Artist $index",
        album = "Album",
        folderName = "Music",
        mimeType = "audio/mpeg",
        durationMs = 180_000L,
        sizeBytes = 3_000_000L,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L,
        displayTitle = "Song $index",
        displayArtist = "Artist $index"
    )

    private class OrderedFakeTimeline(
        private val tracks: List<AudioTrack>,
        var shuffleOrder: IntArray
    ) : Timeline() {

        override fun getWindowCount(): Int = tracks.size

        override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window {
            val item = MediaItem.Builder().setMediaId(tracks[windowIndex].contentUri).build()
            return window.set(
                tracks[windowIndex].contentUri,
                item,
                null,
                C.TIME_UNSET,
                C.TIME_UNSET,
                C.TIME_UNSET,
                true,
                false,
                null,
                0L,
                tracks[windowIndex].durationMs * 1000L,
                windowIndex,
                windowIndex,
                0L
            )
        }

        override fun getPeriodCount(): Int = tracks.size

        override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period {
            return period.set(
                periodIndex,
                tracks[periodIndex].contentUri,
                periodIndex,
                tracks[periodIndex].durationMs * 1000L,
                0L
            )
        }

        override fun getIndexOfPeriod(uid: Any): Int =
            tracks.indexOfFirst { it.contentUri == uid }

        override fun getUidOfPeriod(periodIndex: Int): Any = tracks[periodIndex].contentUri

        override fun getFirstWindowIndex(shuffleModeEnabled: Boolean): Int {
            if (tracks.isEmpty()) return C.INDEX_UNSET
            return if (shuffleModeEnabled) shuffleOrder.firstOrNull() ?: C.INDEX_UNSET else 0
        }

        override fun getLastWindowIndex(shuffleModeEnabled: Boolean): Int {
            if (tracks.isEmpty()) return C.INDEX_UNSET
            return if (shuffleModeEnabled) shuffleOrder.lastOrNull() ?: C.INDEX_UNSET else tracks.lastIndex
        }

        override fun getNextWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int {
            if (repeatMode == Player.REPEAT_MODE_ONE) return windowIndex
            if (!shuffleModeEnabled) {
                return when {
                    windowIndex < tracks.lastIndex -> windowIndex + 1
                    repeatMode == Player.REPEAT_MODE_ALL && tracks.isNotEmpty() -> 0
                    else -> C.INDEX_UNSET
                }
            }
            val pos = shuffleOrder.indexOf(windowIndex)
            if (pos == -1) return C.INDEX_UNSET
            val nextPos = pos + 1
            return when {
                nextPos < shuffleOrder.size -> shuffleOrder[nextPos]
                repeatMode == Player.REPEAT_MODE_ALL && shuffleOrder.isNotEmpty() -> shuffleOrder[0]
                else -> C.INDEX_UNSET
            }
        }
    }

    private class FakeQueuePlayer(
        private val tracks: List<AudioTrack>,
        initialIndex: Int = 0,
        initialShuffle: Boolean = false,
        initialRepeat: Int = Player.REPEAT_MODE_OFF,
        shuffleOrder: IntArray = intArrayOf(0, 3, 1, 2)
    ) {
        var currentIndex: Int = initialIndex
        var shuffleEnabled: Boolean = initialShuffle
        var repeatMode: Int = initialRepeat
        val timeline = OrderedFakeTimeline(tracks, shuffleOrder)
        val listeners = mutableListOf<Player.Listener>()

        val player: Player = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getMediaItemCount" -> tracks.size
                "getCurrentMediaItemIndex" -> currentIndex
                "getCurrentMediaItem" -> tracks.getOrNull(currentIndex)?.let {
                    MediaItem.Builder().setMediaId(it.contentUri).build()
                }
                "getNextMediaItemIndex" -> timeline.getNextWindowIndex(currentIndex, repeatMode, shuffleEnabled)
                "getCurrentTimeline" -> timeline
                "getShuffleModeEnabled" -> shuffleEnabled
                "setShuffleModeEnabled" -> {
                    val v = args?.get(0) as Boolean
                    shuffleEnabled = v
                    listeners.toList().forEach { it.onShuffleModeEnabledChanged(v) }
                    null
                }
                "getRepeatMode" -> repeatMode
                "setRepeatMode" -> {
                    val v = args?.get(0) as Int
                    repeatMode = v
                    listeners.toList().forEach { it.onRepeatModeChanged(v) }
                    null
                }
                "getCurrentPosition" -> 0L
                "getDuration" -> tracks.getOrNull(currentIndex)?.durationMs ?: 0L
                "isPlaying" -> true
                "getPlaybackState" -> Player.STATE_READY
                "addListener" -> {
                    listeners.add(args?.get(0) as Player.Listener)
                    null
                }
                "removeListener" -> {
                    listeners.remove(args?.get(0) as Player.Listener)
                    null
                }
                else -> when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Float::class.javaPrimitiveType -> 0f
                    else -> null
                }
            }
        } as Player

        fun setShuffleAndNotify(enabled: Boolean) {
            shuffleEnabled = enabled
            listeners.toList().forEach { it.onShuffleModeEnabledChanged(enabled) }
        }

        fun setRepeatAndNotify(mode: Int) {
            repeatMode = mode
            listeners.toList().forEach { it.onRepeatModeChanged(mode) }
        }

        fun moveToIndex(index: Int) {
            currentIndex = index
            val item = tracks.getOrNull(index)?.let { MediaItem.Builder().setMediaId(it.contentUri).build() }
            listeners.toList().forEach {
                it.onMediaItemTransition(item, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
            }
        }
    }

    @Test
    fun `upNextState follows shuffle order and updates immediately on shuffle repeat and transitions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val queue = (0..3).map { track(it) }
        val fake = FakeQueuePlayer(
            tracks = queue,
            initialIndex = 0,
            initialShuffle = true,
            initialRepeat = Player.REPEAT_MODE_OFF,
            shuffleOrder = intArrayOf(0, 3, 1, 2)
        )
        val controller = PlaybackController(context)
        controller.attachPlayerForTest(fake.player, queue)

        // Shuffle ON, order [0 -> 3 -> 1 -> 2], at index 0 -> Up Next is Song 3 and visible queue is [3, 1, 2]
        val initial = controller.upNextState.value
        assertEquals(queue[3], initial.nextTrack)
        assertEquals(3, initial.nextQueueIndex)
        assertFalse(initial.isRepeatingCurrent)
        assertFalse(initial.isEndOfQueue)
        assertEquals(listOf(3, 1, 2), initial.orderedUpNext.map { it.queueIndex })

        // Toggle shuffle OFF -> immediately switches to linear order [1, 2, 3]
        fake.setShuffleAndNotify(false)
        val linear = controller.upNextState.value
        assertEquals(queue[1], linear.nextTrack)
        assertEquals(1, linear.nextQueueIndex)
        assertEquals(listOf(1, 2, 3), linear.orderedUpNext.map { it.queueIndex })

        // Turn shuffle back ON -> back to shuffled order [3, 1, 2]
        fake.setShuffleAndNotify(true)
        assertEquals(listOf(3, 1, 2), controller.upNextState.value.orderedUpNext.map { it.queueIndex })

        // Repeat ONE -> Up next shows same song with isRepeatingCurrent = true
        fake.setRepeatAndNotify(Player.REPEAT_MODE_ONE)
        val repeating = controller.upNextState.value
        assertTrue(repeating.isRepeatingCurrent)
        assertFalse(repeating.isEndOfQueue)
        assertEquals(queue[0], repeating.nextTrack)
        assertEquals(0, repeating.nextQueueIndex)

        // Back to Repeat OFF at last shuffled index (index 2 in [0, 3, 1, 2]) -> end of queue
        fake.setRepeatAndNotify(Player.REPEAT_MODE_OFF)
        fake.moveToIndex(2)
        val endOfQueue = controller.upNextState.value
        assertTrue(endOfQueue.isEndOfQueue)
        assertNull(endOfQueue.nextTrack)
        assertEquals(C.INDEX_UNSET, endOfQueue.nextQueueIndex)
        assertTrue(endOfQueue.orderedUpNext.isEmpty())

        controller.release()
    }

    @Test
    fun `reordering visible shuffled Up Next moves items in visible play order and updates ExplicitShuffleOrder`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val queue = (0..3).map { track(it) }
        val fake = FakeQueuePlayer(
            tracks = queue,
            initialIndex = 0,
            initialShuffle = true,
            initialRepeat = Player.REPEAT_MODE_OFF,
            shuffleOrder = intArrayOf(0, 3, 1, 2)
        )
        val controller = PlaybackController(context)
        controller.attachPlayerForTest(fake.player, queue)

        // Visible Up Next is [3, 1, 2]; move visible index 0 (queueIndex 3) to visible index 2 -> [1, 2, 3]
        controller.moveUpNextItem(fromVisibleIndex = 0, toVisibleIndex = 2)
        val afterMove = controller.upNextState.value
        assertEquals(listOf(1, 2, 3), afterMove.orderedUpNext.map { it.queueIndex })
        assertEquals(queue[1], afterMove.nextTrack)

        // Verify ExplicitShuffleOrder matches the reordered timeline walk
        val newOrder = UpNextCalculator.computeReorderedPlayOrder(
            playOrder = listOf(0, 3, 1, 2),
            fromQueueIndex = 3,
            toQueueIndex = 2
        )
        val shuffleOrder = ExplicitShuffleOrder(newOrder)
        assertEquals(1, shuffleOrder.getNextIndex(0))
        assertEquals(2, shuffleOrder.getNextIndex(1))
        assertEquals(3, shuffleOrder.getNextIndex(2))
        assertEquals(C.INDEX_UNSET, shuffleOrder.getNextIndex(3))

        controller.release()
    }
}
