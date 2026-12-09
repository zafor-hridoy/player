package com.example.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.example.data.local.BeatVisualsMode
import com.example.data.local.PlayerPreferences
import com.example.data.media.BeatEvent
import com.example.data.media.BeatType
import com.example.data.media.NowPlayingAudioSync
import com.example.ui.theme.BeatVisualColorMath
import com.example.ui.theme.DarkTokens
import com.example.ui.theme.LightTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.exp

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ParticlePoolTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun oneThousandSpawns_neverAllocateBeyond96Slots_andRecycleOldestParticleFirst() {
        val pool = SplashParticlePool()
        assertEquals(96, SPLASH_PARTICLE_POOL_CAPACITY)
        assertEquals(96, pool.capacity)

        // Capture primitive FloatArray references before any spawns
        val xRef = pool.x
        val yRef = pool.y
        val vxRef = pool.vx
        val vyRef = pool.vy
        val lifeRef = pool.life
        val sizeRef = pool.size
        val rotationRef = pool.rotation
        val typeRef = pool.type
        val colorIndexRef = pool.colorIndex

        assertEquals(96, xRef.size)
        assertEquals(96, yRef.size)
        assertEquals(96, vxRef.size)
        assertEquals(96, vyRef.size)
        assertEquals(96, lifeRef.size)
        assertEquals(96, sizeRef.size)
        assertEquals(96, rotationRef.size)
        assertEquals(96, typeRef.size)
        assertEquals(96, colorIndexRef.size)

        // Spawn 1,000 particles sequentially without advancing time so the pool fills at 96 and recycles 904 times
        for (spawnIdx in 0 until 1_000) {
            val slot = pool.spawnSingleParticle(
                spawnX = spawnIdx.toFloat(),
                spawnY = (spawnIdx * 2).toFloat(),
                velX = 100f,
                velY = -50f,
                sizeDp = 7f,
                initialRotationDeg = (spawnIdx % 360).toFloat(),
                angularVelDegPerSec = 120f,
                particleType = PARTICLE_TYPE_BASS_CIRCLE,
                colorIdx = (spawnIdx % 3).toFloat(),
                lifetimeMs = 900f,
                alphaRand = 0.5f
            )

            assertTrue("Allocated slot $slot must be within 0..95", slot in 0 until 96)
            assertTrue("Active count must never exceed 96", pool.activeCount <= 96)

            if (spawnIdx < 96) {
                // First 96 spawns fill slots 0..95 in order with no recycling
                assertEquals(spawnIdx, slot)
                assertEquals(spawnIdx + 1, pool.activeCount)
                assertEquals(0L, pool.lastRecycledSequence)
            } else {
                // Spawns 96..999 must always recycle the oldest active particle first
                val expectedRecycledSlot = (spawnIdx - 96) % 96
                val expectedOldestSequence = (spawnIdx - 95).toLong() // 1-based sequence number of the oldest slot
                assertEquals(96, pool.activeCount)
                assertEquals(
                    "Spawn #$spawnIdx should recycle oldest slot $expectedRecycledSlot",
                    expectedRecycledSlot,
                    slot
                )
                assertEquals(
                    "Spawn #$spawnIdx should replace oldest sequence $expectedOldestSequence",
                    expectedOldestSequence,
                    pool.lastRecycledSequence
                )
            }
        }

        // Verify primitive array references and capacities never changed or reallocated across 1,000 spawns
        assertSame(xRef, pool.x)
        assertSame(yRef, pool.y)
        assertSame(vxRef, pool.vx)
        assertSame(vyRef, pool.vy)
        assertSame(lifeRef, pool.life)
        assertSame(sizeRef, pool.size)
        assertSame(rotationRef, pool.rotation)
        assertSame(typeRef, pool.type)
        assertSame(colorIndexRef, pool.colorIndex)
        assertEquals(96, pool.x.size)
        assertEquals(96, pool.y.size)
        assertEquals(96, pool.vx.size)
        assertEquals(96, pool.vy.size)
        assertEquals(96, pool.life.size)
        assertEquals(96, pool.size.size)
        assertEquals(96, pool.rotation.size)
        assertEquals(96, pool.type.size)
        assertEquals(96, pool.colorIndex.size)
        assertEquals(96, pool.activeCount)
        assertEquals(1_000L, pool.totalSpawnedCount)

        // The 96 slots must now contain sequences 905..1000 (the 96 newest spawns)
        val remainingSequences = pool.spawnSequence.sorted()
        assertEquals(905L, remainingSequences.first())
        assertEquals(1_000L, remainingSequences.last())
    }

    @Test
    fun beatSpawnCountsShapesPhysicsAndFrameBudgetSkip_matchSpecification() {
        // Count formula: bass = 4 + round(6 * strength); mid = 3; high = 2
        assertEquals(4, computeBeatParticleSpawnCount(BeatType.BASS, 0.0f))
        assertEquals(7, computeBeatParticleSpawnCount(BeatType.BASS, 0.5f))
        assertEquals(10, computeBeatParticleSpawnCount(BeatType.BASS, 1.0f))
        assertEquals(3, computeBeatParticleSpawnCount(BeatType.MID, 0.9f))
        assertEquals(2, computeBeatParticleSpawnCount(BeatType.HIGH, 0.9f))

        val pool = SplashParticlePool()
        val bassCount = pool.trySpawnOnBeat(
            beat = BeatEvent(timeMs = 100L, type = BeatType.BASS, strength = 1.0f),
            beatVisualsMode = BeatVisualsMode.FULL,
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            reducedMotion = false,
            centerX = 200f,
            centerY = 200f,
            artworkRadiusPx = 120f,
            depthFraction = 0.08f,
            spinAngleRad = 0.2f,
            spinSpeedDegPerSec = 18f,
            densityPxPerDp = 2f
        )
        assertEquals(10, bassCount)
        for (i in 0 until 10) {
            assertEquals(PARTICLE_TYPE_BASS_CIRCLE, pool.type[i], 1e-4f)
            assertTrue("Bass circle size ${pool.size[i]} must be in 6..10dp", pool.size[i] in 6.0f..10.0f)
            assertTrue(
                "Lifetime ${pool.durationMs[i]} must be in 700..1100ms",
                pool.durationMs[i] in PARTICLE_MIN_LIFETIME_MS..PARTICLE_MAX_LIFETIME_MS
            )
        }

        val midCount = pool.trySpawnOnBeat(
            beat = BeatEvent(timeMs = 200L, type = BeatType.MID, strength = 0.8f),
            beatVisualsMode = BeatVisualsMode.FULL,
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            reducedMotion = false,
            centerX = 200f,
            centerY = 200f,
            artworkRadiusPx = 120f,
            depthFraction = 0.08f,
            spinAngleRad = 0.3f,
            spinSpeedDegPerSec = 18f,
            densityPxPerDp = 2f
        )
        assertEquals(3, midCount)
        for (i in 10 until 13) {
            assertEquals(PARTICLE_TYPE_MID_ROUNDED_SQUARE, pool.type[i], 1e-4f)
            assertTrue("Mid square size ${pool.size[i]} must be in 5..8dp", pool.size[i] in 5.0f..8.0f)
            assertTrue(
                "Mid angular velocity ${pool.angularVelocityDegPerSec[i]} must be in 90..180 deg/s",
                pool.angularVelocityDegPerSec[i] in 90.0f..180.0f
            )
        }

        // High: 2 per beat; 1 in 3 high particles is a 4-lobe mini cookie at 5dp, others are 3dp dots
        pool.trySpawnOnBeat(
            beat = BeatEvent(timeMs = 300L, type = BeatType.HIGH, strength = 0.7f),
            beatVisualsMode = BeatVisualsMode.FULL,
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            reducedMotion = false,
            centerX = 200f,
            centerY = 200f,
            artworkRadiusPx = 120f,
            depthFraction = 0.08f,
            spinAngleRad = 0.4f,
            spinSpeedDegPerSec = 18f,
            densityPxPerDp = 2f
        )
        pool.trySpawnOnBeat(
            beat = BeatEvent(timeMs = 400L, type = BeatType.HIGH, strength = 0.7f),
            beatVisualsMode = BeatVisualsMode.FULL,
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            reducedMotion = false,
            centerX = 200f,
            centerY = 200f,
            artworkRadiusPx = 120f,
            depthFraction = 0.08f,
            spinAngleRad = 0.5f,
            spinSpeedDegPerSec = 18f,
            densityPxPerDp = 2f
        )
        // High particles are in slots 13, 14, 15, 16 (4 high particles total -> index 15 is the 3rd high particle)
        assertEquals(PARTICLE_TYPE_HIGH_DOT, pool.type[13], 1e-4f)
        assertEquals(3.0f, pool.size[13], 1e-4f)
        assertEquals(PARTICLE_TYPE_HIGH_DOT, pool.type[14], 1e-4f)
        assertEquals(3.0f, pool.size[14], 1e-4f)
        assertEquals(PARTICLE_TYPE_HIGH_MINI_COOKIE, pool.type[15], 1e-4f)
        assertEquals(5.0f, pool.size[15], 1e-4f)

        // Verify drag (2.5/s) and over-budget (> 2ms) skipping physics for particles past 80% of their life
        pool.clear()
        val earlySlot = pool.spawnSingleParticle(
            spawnX = 100f,
            spawnY = 100f,
            velX = 200f,
            velY = 0f,
            sizeDp = 8f,
            initialRotationDeg = 0f,
            angularVelDegPerSec = 100f,
            particleType = PARTICLE_TYPE_MID_ROUNDED_SQUARE,
            colorIdx = 0f,
            lifetimeMs = 1000f
        )
        val lateSlot = pool.spawnSingleParticle(
            spawnX = 100f,
            spawnY = 100f,
            velX = 200f,
            velY = 0f,
            sizeDp = 8f,
            initialRotationDeg = 0f,
            angularVelDegPerSec = 100f,
            particleType = PARTICLE_TYPE_MID_ROUNDED_SQUARE,
            colorIdx = 1f,
            lifetimeMs = 1000f
        )
        pool.life[earlySlot] = 0.20f // 20% life -> physics must run
        pool.life[lateSlot] = 0.85f  // 85% life (> 80%) -> physics skipped when previous frame ran over 2ms budget

        // Report a frame that exceeded the 2ms (2,000,000ns) budget
        pool.reportFrameDurationNs(PARTICLE_FRAME_BUDGET_NS + 500_000L)
        assertTrue(pool.skipLateLifePhysicsFramesRemaining > 0)

        pool.advance(dtMs = 50f) // 50ms = 0.05s

        // Early particle moved and had drag applied
        assertEquals(110f, pool.x[earlySlot], 1e-3f)
        assertEquals(200f * exp(-PARTICLE_DRAG_PER_SEC * 0.05f), pool.vx[earlySlot], 1e-2f)
        // Late particle (> 80% life) advanced life to 0.90f, but skipped position/velocity physics
        assertEquals(0.90f, pool.life[lateSlot], 1e-3f)
        assertEquals(100f, pool.x[lateSlot], 1e-3f)
        assertEquals(200f, pool.vx[lateSlot], 1e-3f)
    }

    @Test
    fun lightAndDarkParticleColorsBlendModesAndSettingModes_behaveAsSpecified() {
        assertEquals(BeatVisualsMode.FULL, PlayerPreferences().beatVisualsMode)

        val lightStyle = BeatVisualColorMath.resolveThemeStyle(
            isDark = false,
            songAccent = Color(0xFFFF3366)
        )
        val darkStyle = BeatVisualColorMath.resolveThemeStyle(
            isDark = true,
            songAccent = Color(0xFFFF3366)
        )

        // Light: ink only, spawn opacity 0.30..0.50, SrcOver
        assertEquals(LightTokens.ink, resolveSplashParticleColor(lightStyle, 0))
        assertEquals(LightTokens.ink, resolveSplashParticleColor(lightStyle, 1))
        assertEquals(LightTokens.ink, resolveSplashParticleColor(lightStyle, 2))
        assertEquals(BlendMode.SrcOver, resolveSplashParticleBlendMode(lightStyle))
        assertEquals(0.30f, computeSplashParticleSpawnAlpha(0f, isDark = false), 1e-4f)
        assertEquals(0.50f, computeSplashParticleSpawnAlpha(1f, isDark = false), 1e-4f)

        // Dark: random among visual color, accentCool, and textPrimary; spawn opacity 0.55..0.85; additive blending (Plus)
        assertEquals(darkStyle.primaryColor, resolveSplashParticleColor(darkStyle, 0))
        assertEquals(darkStyle.secondaryColor, resolveSplashParticleColor(darkStyle, 1))
        assertEquals(darkStyle.highlightColor, resolveSplashParticleColor(darkStyle, 2))
        assertEquals(DarkTokens.textPrimary, resolveSplashParticleColor(darkStyle, 2))
        assertEquals(BlendMode.Plus, resolveSplashParticleBlendMode(darkStyle))
        assertEquals(0.55f, computeSplashParticleSpawnAlpha(0f, isDark = true), 1e-4f)
        assertEquals(0.85f, computeSplashParticleSpawnAlpha(1f, isDark = true), 1e-4f)

        // Setting mode transitions (Full -> Subtle -> Off) apply with a 200ms fade while orbit ring stays visible
        composeRule.mainClock.autoAdvance = false
        var modeState by mutableStateOf(BeatVisualsMode.FULL)
        var beatState by mutableStateOf<BeatEvent?>(null)
        val sync = NowPlayingAudioSync()

        composeRule.setContent {
            Box(modifier = Modifier.size(360.dp)) {
                NowPlayingBeatVisualsCanvas(
                    audioSync = sync,
                    energyProvider = { 0.7f },
                    latestBeatProvider = { beatState },
                    themeStyleProvider = { darkStyle },
                    artworkDiameter = 220.dp,
                    screenWidth = 360.dp,
                    traceProgressProvider = { 0.45f },
                    dotProgressProvider = { 0.45f },
                    beatVisualsMode = modeState,
                    isPlaying = true,
                    isScrubbingProvider = { false },
                    isScreenVisible = true,
                    reducedMotion = false,
                    modifier = Modifier.size(360.dp)
                )
            }
        }

        composeRule.mainClock.advanceTimeByFrame()
        beatState = BeatEvent(timeMs = 100L, type = BeatType.BASS, strength = 0.9f)
        Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(32L)

        val fullSnap = OrbitDebugProbe.lastSnapshot
        assertNotNull(fullSnap)
        assertEquals(BeatVisualsMode.FULL, fullSnap!!.beatVisualsMode)
        assertEquals(1.0f, fullSnap.subtleVisualsAlpha, 0.05f)
        assertEquals(1.0f, fullSnap.fullParticlesAlpha, 0.05f)
        assertTrue("Particles should spawn in Full mode", fullSnap.activeSplashParticleCount > 0)

        // Switch to Subtle: particles fade out over 200ms, halo + encore rings stay at 1.0, orbit trace stays visible
        modeState = BeatVisualsMode.SUBTLE
        Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(250L)

        val subtleSnap = OrbitDebugProbe.lastSnapshot!!
        assertEquals(BeatVisualsMode.SUBTLE, subtleSnap.beatVisualsMode)
        assertEquals(1.0f, subtleSnap.subtleVisualsAlpha, 0.05f)
        assertEquals(0.0f, subtleSnap.fullParticlesAlpha, 0.05f)
        assertEquals(0.45f, subtleSnap.traceProgress, 1e-4f)

        // Switch to Off: halo + encore rings + particles fade to 0 over 200ms, orbit ring trace & dot remain visible
        modeState = BeatVisualsMode.OFF
        Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(250L)

        val offSnap = OrbitDebugProbe.lastSnapshot!!
        assertEquals(BeatVisualsMode.OFF, offSnap.beatVisualsMode)
        assertEquals(0.0f, offSnap.subtleVisualsAlpha, 0.05f)
        assertEquals(0.0f, offSnap.fullParticlesAlpha, 0.05f)
        assertEquals(0.45f, offSnap.traceProgress, 1e-4f)
        assertEquals(0.45f, offSnap.dotProgress, 1e-4f)
    }
}
