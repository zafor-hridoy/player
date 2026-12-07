package com.example.ui.nowplaying

import androidx.compose.ui.graphics.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RibbonTimelineTest {

    @Test
    fun `five strands use distinct wavelengths, decreasing amplitudes, and right-moving phase speeds`() {
        assertEquals(5, RIBBON_STRAND_COUNT)
        assertEquals(listOf(34f, 27f, 41f, 22f, 48f), RIBBON_WAVELENGTHS_DP.toList())
        assertEquals(listOf(1.00f, 0.80f, 0.62f, 0.45f, 0.30f), RIBBON_AMPLITUDE_FACTORS.toList())
        assertEquals(5, RIBBON_WAVELENGTHS_DP.distinct().size)
        assertTrue(RIBBON_STROKE_WIDTHS_DP.toList().zipWithNext().all { (a, b) -> a > b })
        assertTrue(RIBBON_STROKE_ALPHAS.toList().zipWithNext().all { (a, b) -> a > b })

        val state0 = RibbonMotionState(activeGate = 1f)
        val state1 = stepRibbonMotion(
            state = state0,
            rawEnergy = 0.5f,
            isPlaying = true,
            isScrubbing = false,
            dtMs = 50f
        )
        // Subtracting positive phase shifts waves right over time
        for (i in 0 until RIBBON_STRAND_COUNT) {
            assertTrue("Strand $i phase should step negatively for rightward travel", state1.strandPhasesRad[i] < 0f)
        }
    }

    @Test
    fun `amplitude follows 1_5 plus 9 times E with 60ms attack faster than 240ms release`() {
        var attack = RibbonMotionState(smoothedEnergy = 0f, activeGate = 1f)
        attack = stepRibbonMotion(attack, rawEnergy = 1f, isPlaying = true, isScrubbing = false, dtMs = 60f)

        var release = RibbonMotionState(smoothedEnergy = 1f, activeGate = 1f)
        release = stepRibbonMotion(release, rawEnergy = 0f, isPlaying = true, isScrubbing = false, dtMs = 60f)

        val attackDelta = attack.smoothedEnergy
        val releaseDelta = 1f - release.smoothedEnergy
        assertTrue("Attack delta ($attackDelta) should exceed release delta ($releaseDelta) over 60ms", attackDelta > releaseDelta)

        // Drive energy near 1.0 and verify ceiling approaches 10.5dp (= 1.5 + 9 * 1.0)
        var steady = RibbonMotionState(smoothedEnergy = 1f, activeGate = 1f)
        steady = stepRibbonMotion(steady, rawEnergy = 1f, isPlaying = true, isScrubbing = false, dtMs = 16f)
        assertEquals(10.5f, steady.amplitudeDp, 0.05f)
    }

    @Test
    fun `pause settle 450ms, play grow 500ms, scrub flatten 150ms, and reduced motion flatten`() {
        // Pause settles smoothly over 450ms
        var s = RibbonMotionState(smoothedEnergy = 0.5f, activeGate = 1f)
        repeat(10) {
            s = stepRibbonMotion(s, rawEnergy = 0f, isPlaying = false, isScrubbing = false, dtMs = 50f)
        }
        assertEquals(0f, s.activeGate, 0.001f)
        assertEquals(0f, s.amplitudeDp, 0.001f)

        // Play grows smoothly back over 500ms
        repeat(10) {
            s = stepRibbonMotion(s, rawEnergy = 0.5f, isPlaying = true, isScrubbing = false, dtMs = 50f)
        }
        assertEquals(1f, s.activeGate, 0.001f)
        assertTrue(s.amplitudeDp > 1.5f)

        // Scrubbing flattens over 150ms
        repeat(4) {
            s = stepRibbonMotion(s, rawEnergy = 0.8f, isPlaying = true, isScrubbing = true, dtMs = 40f)
        }
        assertEquals(0f, s.activeGate, 0.001f)
        assertEquals(0f, s.amplitudeDp, 0.001f)

        // Reduced motion zeroes amplitude immediately
        val reduced = stepRibbonMotion(
            RibbonMotionState(smoothedEnergy = 0.8f, activeGate = 1f, amplitudeDp = 8f),
            rawEnergy = 1f,
            isPlaying = true,
            isScrubbing = false,
            dtMs = 16f,
            reducedMotion = true
        )
        assertEquals(0f, reduced.amplitudeDp, 0.0001f)
    }

    @Test
    fun `taper is zero at endpoints and unity in middle over 12dp start and 20dp end`() {
        val playedLen = 200f
        assertEquals(0f, computeRibbonTaper(0f, playedLen, 12f, 20f), 0.0001f)
        assertEquals(0f, computeRibbonTaper(playedLen, playedLen, 12f, 20f), 0.0001f)
        assertEquals(1f, computeRibbonTaper(60f, playedLen, 12f, 20f), 0.0001f)
        assertTrue(computeRibbonTaper(6f, playedLen, 12f, 20f) in 0.45f..0.55f)
        assertTrue(computeRibbonTaper(190f, playedLen, 12f, 20f) in 0.45f..0.55f)
    }

    @Test
    fun `scrub progress clamps cleanly and strand path builder reuses path safely`() {
        assertEquals(0f, computeScrubProgress(-20f, 10f, 100f), 0.0001f)
        assertEquals(0.5f, computeScrubProgress(60f, 10f, 100f), 0.0001f)
        assertEquals(1f, computeScrubProgress(200f, 10f, 100f), 0.0001f)

        val yStart = computeRibbonStrandY(0, 40f, 0f, 120f, 6f, 34f, 0f, 12f, 20f)
        val yEnd = computeRibbonStrandY(0, 40f, 120f, 120f, 6f, 34f, 0f, 12f, 20f)
        assertEquals(40f, yStart, 0.001f)
        assertEquals(40f, yEnd, 0.001f)

        val path = Path()
        buildRibbonStrandPath(
            path = path,
            strandIndex = 0,
            startX = 0f,
            centerY = 40f,
            playedLengthPx = 120f,
            stepPx = 2f,
            baseAmplitudePx = 6f,
            wavelengthPx = 34f,
            dynamicPhaseRad = 0f,
            startTaperPx = 12f,
            endTaperPx = 20f
        )
        val bounds = path.getBounds()
        assertTrue(bounds.width in 119f..121f)
        assertTrue(bounds.height > 1f)
    }
}
