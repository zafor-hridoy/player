package com.example.playback

import androidx.media3.common.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single-source-of-truth holder for player shuffle and repeat modes.
 *
 * StateFlows are initialized from the connected [Player] and mutated ONLY inside
 * [Player.Listener.onShuffleModeEnabledChanged] and [Player.Listener.onRepeatModeChanged].
 * UI commands never set local state directly.
 */
class PlaybackModeStateHolder {

    private var attachedPlayer: Player? = null
    private var listener: Player.Listener? = null

    private val _shuffleEnabled = MutableStateFlow(false)
    val shuffleEnabled: StateFlow<Boolean> = _shuffleEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    fun attach(player: Player) {
        detach()
        attachedPlayer = player
        _shuffleEnabled.value = player.shuffleModeEnabled
        _repeatMode.value = player.repeatMode
        val modeListener = object : Player.Listener {
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                _shuffleEnabled.value = shuffleModeEnabled
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                _repeatMode.value = repeatMode
            }
        }
        listener = modeListener
        player.addListener(modeListener)
    }

    fun detach() {
        val currentListener = listener
        if (currentListener != null) {
            attachedPlayer?.removeListener(currentListener)
        }
        listener = null
        attachedPlayer = null
    }

    fun sendToggleShuffle(): Boolean {
        val player = attachedPlayer ?: return false
        player.shuffleModeEnabled = !player.shuffleModeEnabled
        return true
    }

    fun sendCycleRepeatMode(): Boolean {
        val player = attachedPlayer ?: return false
        player.repeatMode = nextRepeatMode(player.repeatMode)
        return true
    }

    companion object {
        fun nextRepeatMode(current: Int): Int = when (current) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
}

/**
 * Pure helper to remove all queue indices matching [urisToRemove] from highest index to lowest,
 * preventing index shifts and out-of-bounds crashes.
 */
fun computeDescendingRemovalIndices(queueUris: List<String>, urisToRemove: Set<String>): List<Int> {
    if (queueUris.isEmpty() || urisToRemove.isEmpty()) return emptyList()
    val indices = ArrayList<Int>()
    for (i in queueUris.lastIndex downTo 0) {
        if (queueUris[i] in urisToRemove) {
            indices.add(i)
        }
    }
    return indices
}
