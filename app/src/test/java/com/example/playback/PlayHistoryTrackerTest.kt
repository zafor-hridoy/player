package com.example.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayHistoryTrackerTest {

    @Test
    fun `long song counts once at 30 seconds`() {
        val tracker = PlayHistoryTracker()
        val uri = "content://media/external/audio/media/101"
        val durationMs = 240_000L

        assertEquals(30_000L, PlayHistoryTracker.playThresholdMs(durationMs))
        assertFalse(tracker.onPlaybackTick(uri, 15_000L, durationMs))
        assertFalse(tracker.onPlaybackTick(uri, 14_999L, durationMs))
        assertTrue(tracker.onPlaybackTick(uri, 1L, durationMs))
        // Subsequent ticks during the same playback do not double-count
        assertFalse(tracker.onPlaybackTick(uri, 30_000L, durationMs))
    }

    @Test
    fun `short song counts once at 50 percent of duration`() {
        val tracker = PlayHistoryTracker()
        val uri = "content://media/external/audio/media/102"
        val durationMs = 20_000L

        assertEquals(10_000L, PlayHistoryTracker.playThresholdMs(durationMs))
        assertFalse(tracker.onPlaybackTick(uri, 9_500L, durationMs))
        assertTrue(tracker.onPlaybackTick(uri, 500L, durationMs))
        assertFalse(tracker.onPlaybackTick(uri, 5_000L, durationMs))
    }

    @Test
    fun `restarting track allows counting a second play`() {
        val tracker = PlayHistoryTracker()
        val uri = "content://media/external/audio/media/103"
        val durationMs = 40_000L

        assertTrue(tracker.onPlaybackTick(uri, 20_000L, durationMs))
        assertFalse(tracker.onPlaybackTick(uri, 5_000L, durationMs))

        tracker.onPlaybackRestarted(uri)
        assertFalse(tracker.onPlaybackTick(uri, 10_000L, durationMs))
        assertTrue(tracker.onPlaybackTick(uri, 10_000L, durationMs))
    }

    @Test
    fun `switching tracks resets accumulated playback time`() {
        val tracker = PlayHistoryTracker()
        val uriA = "content://media/external/audio/media/104"
        val uriB = "content://media/external/audio/media/105"

        assertFalse(tracker.onPlaybackTick(uriA, 25_000L, 200_000L))
        // Switching to uriB must reset accumulated time to 0
        assertFalse(tracker.onPlaybackTick(uriB, 10_000L, 200_000L))
        assertFalse(tracker.onPlaybackTick(uriB, 19_000L, 200_000L))
        assertTrue(tracker.onPlaybackTick(uriB, 1_000L, 200_000L))
    }

    @Test
    fun `unknown duration falls back to 30 seconds and blank uri never counts`() {
        val tracker = PlayHistoryTracker()
        assertEquals(30_000L, PlayHistoryTracker.playThresholdMs(0L))
        assertFalse(tracker.onPlaybackTick(null, 60_000L, 120_000L))
        assertFalse(tracker.onPlaybackTick("   ", 60_000L, 120_000L))
    }
}
