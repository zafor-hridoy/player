package com.example.playback

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class PlaybackModeStateTest {

    private class FakePlayerController(
        initialShuffle: Boolean = false,
        initialRepeat: Int = Player.REPEAT_MODE_OFF,
        var autoNotifyListeners: Boolean = true
    ) {
        var shuffle: Boolean = initialShuffle
        var repeat: Int = initialRepeat
        val listeners = mutableListOf<Player.Listener>()

        val player: Player = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getShuffleModeEnabled" -> shuffle
                "setShuffleModeEnabled" -> {
                    val value = args?.get(0) as Boolean
                    shuffle = value
                    if (autoNotifyListeners) {
                        listeners.toList().forEach { it.onShuffleModeEnabledChanged(value) }
                    }
                    null
                }
                "getRepeatMode" -> repeat
                "setRepeatMode" -> {
                    val value = args?.get(0) as Int
                    repeat = value
                    if (autoNotifyListeners) {
                        listeners.toList().forEach { it.onRepeatModeChanged(value) }
                    }
                    null
                }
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

        fun emitShuffle(enabled: Boolean) {
            shuffle = enabled
            listeners.toList().forEach { it.onShuffleModeEnabledChanged(enabled) }
        }

        fun emitRepeat(mode: Int) {
            repeat = mode
            listeners.toList().forEach { it.onRepeatModeChanged(mode) }
        }
    }

    @Test
    fun `attach initializes shuffle and repeat from connected player`() {
        val fake = FakePlayerController(initialShuffle = true, initialRepeat = Player.REPEAT_MODE_ONE)
        val holder = PlaybackModeStateHolder()

        holder.attach(fake.player)

        assertTrue(holder.shuffleEnabled.value)
        assertEquals(Player.REPEAT_MODE_ONE, holder.repeatMode.value)
        assertEquals(1, fake.listeners.size)
    }

    @Test
    fun `commands never mutate state locally until player listener fires`() {
        val fake = FakePlayerController(
            initialShuffle = false,
            initialRepeat = Player.REPEAT_MODE_OFF,
            autoNotifyListeners = false
        )
        val holder = PlaybackModeStateHolder()
        holder.attach(fake.player)

        assertTrue(holder.sendToggleShuffle())
        assertTrue(holder.sendCycleRepeatMode())
        // Command reached player, but UI StateFlow stays unchanged until listener callback fires
        assertTrue(fake.shuffle)
        assertEquals(Player.REPEAT_MODE_ALL, fake.repeat)
        assertFalse(holder.shuffleEnabled.value)
        assertEquals(Player.REPEAT_MODE_OFF, holder.repeatMode.value)

        // Once player confirms via listener, StateFlows reflect the real state
        fake.emitShuffle(true)
        fake.emitRepeat(Player.REPEAT_MODE_ALL)
        assertTrue(holder.shuffleEnabled.value)
        assertEquals(Player.REPEAT_MODE_ALL, holder.repeatMode.value)
    }

    @Test
    fun `cycle repeat follows OFF to ALL to ONE to OFF`() {
        val fake = FakePlayerController(initialRepeat = Player.REPEAT_MODE_OFF)
        val holder = PlaybackModeStateHolder()
        holder.attach(fake.player)

        holder.sendCycleRepeatMode()
        assertEquals(Player.REPEAT_MODE_ALL, holder.repeatMode.value)

        holder.sendCycleRepeatMode()
        assertEquals(Player.REPEAT_MODE_ONE, holder.repeatMode.value)

        holder.sendCycleRepeatMode()
        assertEquals(Player.REPEAT_MODE_OFF, holder.repeatMode.value)
    }

    @Test
    fun `external player state changes update StateFlows immediately`() {
        val fake = FakePlayerController(initialShuffle = false, initialRepeat = Player.REPEAT_MODE_OFF)
        val holder = PlaybackModeStateHolder()
        holder.attach(fake.player)

        fake.emitShuffle(true)
        fake.emitRepeat(Player.REPEAT_MODE_ONE)

        assertTrue(holder.shuffleEnabled.value)
        assertEquals(Player.REPEAT_MODE_ONE, holder.repeatMode.value)
    }

    @Test
    fun `detach unregisters listener and ignores subsequent commands`() {
        val fake = FakePlayerController()
        val holder = PlaybackModeStateHolder()
        holder.attach(fake.player)
        holder.detach()

        assertTrue(fake.listeners.isEmpty())
        assertFalse(holder.sendToggleShuffle())
        assertFalse(holder.sendCycleRepeatMode())
    }

    @Test
    fun `computeDescendingRemovalIndices returns indices from highest to lowest`() {
        val queue = listOf("u0", "u1", "u2", "u3", "u4")
        val indices = computeDescendingRemovalIndices(queue, setOf("u1", "u4", "u2"))
        assertEquals(listOf(4, 2, 1), indices)
    }
}
