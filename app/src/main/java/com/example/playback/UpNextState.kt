package com.example.playback

import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ShuffleOrder
import com.example.data.model.AudioTrack
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

@Immutable
data class UpNextEntry(
    val queueIndex: Int,
    val track: AudioTrack
)

@Immutable
data class UpNextState(
    val nextTrack: AudioTrack? = null,
    val nextQueueIndex: Int = C.INDEX_UNSET,
    val isRepeatingCurrent: Boolean = false,
    val isEndOfQueue: Boolean = true,
    val orderedUpNext: ImmutableList<UpNextEntry> = persistentListOf()
) {
    constructor(
        nextTrack: AudioTrack? = null,
        nextQueueIndex: Int = C.INDEX_UNSET,
        isRepeatingCurrent: Boolean = false,
        isEndOfQueue: Boolean = true,
        orderedUpNext: List<UpNextEntry>
    ) : this(
        nextTrack = nextTrack,
        nextQueueIndex = nextQueueIndex,
        isRepeatingCurrent = isRepeatingCurrent,
        isEndOfQueue = isEndOfQueue,
        orderedUpNext = orderedUpNext.toImmutableList()
    )
}

object UpNextCalculator {

    fun compute(player: Player, queue: List<AudioTrack>): UpNextState {
        if (queue.isEmpty() || player.mediaItemCount == 0) {
            return UpNextState()
        }

        val currentIdx = player.currentMediaItemIndex
        val timeline = player.currentTimeline
        val shuffleEnabled = player.shuffleModeEnabled
        val repeatMode = player.repeatMode

        val orderedUpNext = computeOrderedUpNext(
            timeline = timeline,
            currentIndex = currentIdx,
            shuffleEnabled = shuffleEnabled,
            queue = queue
        )

        if (repeatMode == Player.REPEAT_MODE_ONE && currentIdx in queue.indices) {
            return UpNextState(
                nextTrack = queue[currentIdx],
                nextQueueIndex = currentIdx,
                isRepeatingCurrent = true,
                isEndOfQueue = false,
                orderedUpNext = orderedUpNext
            )
        }

        val nextIdx = player.nextMediaItemIndex
        val nextTrack = if (nextIdx != C.INDEX_UNSET && nextIdx in queue.indices) {
            queue[nextIdx]
        } else {
            null
        }

        return UpNextState(
            nextTrack = nextTrack,
            nextQueueIndex = if (nextTrack != null) nextIdx else C.INDEX_UNSET,
            isRepeatingCurrent = false,
            isEndOfQueue = nextTrack == null,
            orderedUpNext = orderedUpNext
        )
    }

    fun computeOrderedUpNext(
        timeline: Timeline,
        currentIndex: Int,
        shuffleEnabled: Boolean,
        queue: List<AudioTrack>
    ): List<UpNextEntry> {
        if (queue.isEmpty() || timeline.isEmpty) return emptyList()
        val windowCount = timeline.windowCount.coerceAtMost(queue.size)
        if (windowCount <= 0) return emptyList()

        val entries = ArrayList<UpNextEntry>(windowCount)
        val visited = HashSet<Int>(windowCount)

        if (currentIndex !in 0 until windowCount) {
            var cursor = timeline.getFirstWindowIndex(shuffleEnabled)
            while (cursor != C.INDEX_UNSET && cursor in queue.indices && visited.add(cursor)) {
                entries.add(UpNextEntry(queueIndex = cursor, track = queue[cursor]))
                cursor = timeline.getNextWindowIndex(cursor, Player.REPEAT_MODE_OFF, shuffleEnabled)
            }
            return entries
        }

        visited.add(currentIndex)
        var cursor = timeline.getNextWindowIndex(currentIndex, Player.REPEAT_MODE_OFF, shuffleEnabled)
        while (cursor != C.INDEX_UNSET && cursor in queue.indices && visited.add(cursor)) {
            entries.add(UpNextEntry(queueIndex = cursor, track = queue[cursor]))
            cursor = timeline.getNextWindowIndex(cursor, Player.REPEAT_MODE_OFF, shuffleEnabled)
        }
        return entries
    }

    fun extractPlayOrder(timeline: Timeline, shuffleEnabled: Boolean): List<Int> {
        if (timeline.isEmpty) return emptyList()
        val count = timeline.windowCount
        val order = ArrayList<Int>(count)
        val visited = HashSet<Int>(count)
        var cursor = timeline.getFirstWindowIndex(shuffleEnabled)
        while (cursor != C.INDEX_UNSET && cursor in 0 until count && visited.add(cursor)) {
            order.add(cursor)
            cursor = timeline.getNextWindowIndex(cursor, Player.REPEAT_MODE_OFF, shuffleEnabled)
        }
        for (i in 0 until count) {
            if (visited.add(i)) {
                order.add(i)
            }
        }
        return order
    }

    fun computeReorderedPlayOrder(
        playOrder: List<Int>,
        fromQueueIndex: Int,
        toQueueIndex: Int
    ): IntArray {
        if (playOrder.isEmpty() || fromQueueIndex == toQueueIndex) return playOrder.toIntArray()
        val mutable = playOrder.toMutableList()
        val fromPos = mutable.indexOf(fromQueueIndex)
        val toPos = mutable.indexOf(toQueueIndex)
        if (fromPos !in mutable.indices || toPos !in mutable.indices || fromPos == toPos) {
            return mutable.toIntArray()
        }
        val moved = mutable.removeAt(fromPos)
        mutable.add(toPos, moved)
        return mutable.toIntArray()
    }
}

@Stable
@OptIn(UnstableApi::class)
class ExplicitShuffleOrder(order: IntArray) : ShuffleOrder {

    private val shuffled: IntArray = order.copyOf()
    private val indexInShuffled: IntArray = IntArray(order.size).apply {
        fill(C.INDEX_UNSET)
        for (i in shuffled.indices) {
            val itemIdx = shuffled[i]
            if (itemIdx in indices) {
                this[itemIdx] = i
            }
        }
    }

    override fun getLength(): Int = shuffled.size

    override fun getNextIndex(index: Int): Int {
        if (index !in indexInShuffled.indices) return C.INDEX_UNSET
        val nextPos = indexInShuffled[index] + 1
        return if (nextPos in shuffled.indices) shuffled[nextPos] else C.INDEX_UNSET
    }

    override fun getPreviousIndex(index: Int): Int {
        if (index !in indexInShuffled.indices) return C.INDEX_UNSET
        val prevPos = indexInShuffled[index] - 1
        return if (prevPos in shuffled.indices) shuffled[prevPos] else C.INDEX_UNSET
    }

    override fun getLastIndex(): Int =
        if (shuffled.isEmpty()) C.INDEX_UNSET else shuffled[shuffled.lastIndex]

    override fun getFirstIndex(): Int =
        if (shuffled.isEmpty()) C.INDEX_UNSET else shuffled[0]

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        if (insertionCount <= 0) return ExplicitShuffleOrder(shuffled)
        val newOrder = IntArray(shuffled.size + insertionCount)
        var outPos = 0
        for (oldValue in shuffled) {
            newOrder[outPos++] = if (oldValue >= insertionIndex) oldValue + insertionCount else oldValue
        }
        for (i in 0 until insertionCount) {
            newOrder[outPos++] = insertionIndex + i
        }
        return ExplicitShuffleOrder(newOrder)
    }

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder {
        val removeCount = (indexToExclusive - indexFrom).coerceAtLeast(0)
        if (removeCount == 0) return ExplicitShuffleOrder(shuffled)
        val newOrder = IntArray((shuffled.size - removeCount).coerceAtLeast(0))
        var outPos = 0
        for (oldValue in shuffled) {
            if (oldValue < indexFrom || oldValue >= indexToExclusive) {
                if (outPos < newOrder.size) {
                    newOrder[outPos++] = if (oldValue >= indexToExclusive) oldValue - removeCount else oldValue
                }
            }
        }
        return ExplicitShuffleOrder(newOrder)
    }

    override fun cloneAndClear(): ShuffleOrder = ExplicitShuffleOrder(IntArray(0))
}
