package com.example.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BeatSyncTest {

    private fun buildTestAnalysis(): OfflineAudioAnalysis {
        val bassTimes = listOf(500L, 1_000L, 1_500L, 2_000L, 2_500L, 3_000L)
        val midTimes = listOf(750L, 1_750L, 2_750L)
        val highTimes = listOf(600L, 1_600L, 2_600L)

        val allBeats = buildList {
            bassTimes.forEach { add(BeatEvent(timeMs = it, strength = 0.9f, type = BeatType.BASS)) }
            midTimes.forEach { add(BeatEvent(timeMs = it, strength = 0.7f, type = BeatType.MID)) }
            highTimes.forEach { add(BeatEvent(timeMs = it, strength = 0.5f, type = BeatType.HIGH)) }
        }
        val spectrum = SpectrumTimeline(
            frameCount = 80,
            packedBands = ByteArray(80 * AudioFftSpectrumBeatAnalyzer.BAND_COUNT) { 128.toByte() }
        )
        return OfflineAudioAnalysis.fromSpectrumAndBeats(
            songId = "sync_test_song",
            spectrum = spectrum,
            beats = allBeats
        )
    }

    @Test
    fun `seeking forward and backward resets beat indexes via binary search without firing past beats`() {
        val analysis = buildTestAnalysis()
        val sync = NowPlayingAudioSync("sync_test_song")
        sync.onTrackChanged("sync_test_song", initialPositionMs = 0L, analysis = analysis)

        val fired = mutableListOf<BeatEvent>()

        // Normal playback: 0ms -> 520ms fires only the 500ms bass beat once
        sync.updateFrame(
            positionMs = 520L,
            dtMs = 16f,
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            onBeatFired = fired::add
        )
        assertEquals(listOf(500L), fired.map { it.timeMs })

        // Subsequent frame at 540ms does NOT re-fire the 500ms beat
        fired.clear()
        sync.updateFrame(
            positionMs = 540L,
            dtMs = 16f,
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            onBeatFired = fired::add
        )
        assertTrue(fired.isEmpty())

        // Explicit seek forward to 2200ms: skips 600, 750, 1000, 1500, 1600, 1750, 2000 without firing them
        sync.onSeek(2_200L)
        assertEquals(4, sync.bassBeatIndex) // points to 2500ms (index 4)
        assertEquals(2, sync.midBeatIndex)  // points to 2750ms (index 2)
        assertEquals(2, sync.highBeatIndex) // points to 2600ms (index 2)

        // Frame at 2220ms fires nothing
        sync.updateFrame(
            positionMs = 2_220L,
            dtMs = 16f,
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            onBeatFired = fired::add
        )
        assertTrue("Expected no past beats fired after forward seek, got $fired", fired.isEmpty())

        // Advancing from 2220ms -> 2350ms -> 2520ms fires ONLY the 2500ms bass beat
        sync.updateFrame(
            positionMs = 2_350L,
            dtMs = 16f,
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            onBeatFired = fired::add
        )
        sync.updateFrame(
            positionMs = 2_520L,
            dtMs = 16f,
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            onBeatFired = fired::add
        )
        assertEquals(listOf(2_500L), fired.map { it.timeMs })

        // Seek backward to 900ms: resets bassBeatIndex to 1000ms (index 1), mid to 1750ms (index 1), high to 1600ms (index 1)
        fired.clear()
        sync.onSeek(900L)
        assertEquals(1, sync.bassBeatIndex)
        assertEquals(1, sync.midBeatIndex)
        assertEquals(1, sync.highBeatIndex)

        // Advancing from 900ms -> 1020ms fires the 1000ms bass beat again without firing 500/600/750
        sync.updateFrame(
            positionMs = 1_020L,
            dtMs = 16f,
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            onBeatFired = fired::add
        )
        assertEquals(listOf(1_000L), fired.map { it.timeMs })
    }

    @Test
    fun `no beats fire while paused scrubbing or screen invisible`() {
        val analysis = buildTestAnalysis()
        val sync = NowPlayingAudioSync("sync_test_song")
        sync.onTrackChanged("sync_test_song", initialPositionMs = 0L, analysis = analysis)

        val fired = mutableListOf<BeatEvent>()

        // 1. Paused: advancing across 500ms, 600ms, 750ms while isPlaying = false fires NO beats
        for (pos in listOf(200L, 400L, 550L, 650L, 800L)) {
            sync.updateFrame(
                positionMs = pos,
                dtMs = 50f,
                isPlaying = false,
                isScrubbing = false,
                isScreenVisible = true,
                onBeatFired = fired::add
            )
        }
        assertTrue("Expected zero beats while paused, got $fired", fired.isEmpty())

        // 2. Scrubbing: advancing across 1000ms, 1500ms, 1600ms while isScrubbing = true fires NO beats
        for (pos in listOf(950L, 1_100L, 1_550L, 1_650L)) {
            sync.updateFrame(
                positionMs = pos,
                dtMs = 50f,
                isPlaying = true,
                isScrubbing = true,
                isScreenVisible = true,
                onBeatFired = fired::add
            )
        }
        assertTrue("Expected zero beats while scrubbing, got $fired", fired.isEmpty())

        // 3. Screen not visible: advancing across 1750ms, 2000ms while isScreenVisible = false fires NO beats
        for (pos in listOf(1_700L, 1_800L, 2_050L)) {
            sync.updateFrame(
                positionMs = pos,
                dtMs = 50f,
                isPlaying = true,
                isScrubbing = false,
                isScreenVisible = false,
                onBeatFired = fired::add
            )
        }
        assertTrue("Expected zero beats while screen is invisible, got $fired", fired.isEmpty())

        // 4. Resuming active visible playback at 2100ms does NOT burst old beats; advancing to 2520ms fires only 2500ms
        sync.updateFrame(
            positionMs = 2_100L,
            dtMs = 16f,
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            onBeatFired = fired::add
        )
        assertTrue("Expected no old beats on resume at 2100ms, got $fired", fired.isEmpty())

        sync.updateFrame(
            positionMs = 2_300L,
            dtMs = 16f,
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            onBeatFired = fired::add
        )
        sync.updateFrame(
            positionMs = 2_520L,
            dtMs = 16f,
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            onBeatFired = fired::add
        )
        assertEquals(listOf(2_500L), fired.map { it.timeMs })
    }
}
