package com.example.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.example.data.media.BeatEvent
import com.example.data.media.BeatType
import com.example.data.media.NowPlayingAudioSync
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.BeatVisualColorMath
import com.example.ui.theme.DarkTokens
import com.example.ui.theme.LightTokens
import com.example.ui.theme.PulseWaveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class FrequencyHaloAndEncoreRingsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `halo band mapping mirrors 16 bands with bass at bottom highs at top and smooth interpolation`() {
        val bands = FloatArray(16) { idx -> idx / 15f }
        val barValues = computeHaloBarBandValues(bands)
        assertEquals(64, barValues.size)

        // Bar 0 is at the bottom (6 o'clock, angle +PI/2) -> band 0 (bass = 0f)
        val bottomAngle = haloBarBaseAngleRad(0, 64)
        assertEquals(0f, cos(bottomAngle), 1e-4f)
        assertEquals(1f, sin(bottomAngle), 1e-4f)
        assertEquals(0f, barValues[0], 1e-4f)

        // Bar 32 is at the top (12 o'clock, angle 3*PI/2) -> band 15 (highs = 1f)
        val topAngle = haloBarBaseAngleRad(32, 64)
        assertEquals(0f, cos(topAngle), 1e-4f)
        assertEquals(-1f, sin(topAngle), 1e-4f)
        assertEquals(1f, barValues[32], 1e-4f)

        // Exact left/right mirror symmetry and monotonic rise from bottom (0) to top (32)
        var prev = barValues[0]
        for (step in 1..32) {
            val leftSideVal = barValues[step]
            val rightSideVal = barValues[64 - step]
            assertEquals("Left and right side must be mirrored at step $step", leftSideVal, rightSideVal, 1e-5f)
            assertTrue("Halo band mapping must rise smoothly from bottom bass to top highs", leftSideVal > prev)
            val expectedInterpolated = step / 32f
            assertEquals(expectedInterpolated, leftSideVal, 1e-4f)
            prev = leftSideVal
        }
    }

    @Test
    fun `halo bar length opacity and theme colors follow specification`() {
        // Bar length = 2dp + 22dp * bandValue
        assertEquals(2f, computeHaloBarLengthPx(0f, minBarLengthPx = 2f, dynamicBarLengthPx = 22f), 1e-4f)
        assertEquals(13f, computeHaloBarLengthPx(0.5f, minBarLengthPx = 2f, dynamicBarLengthPx = 22f), 1e-4f)
        assertEquals(24f, computeHaloBarLengthPx(1.0f, minBarLengthPx = 2f, dynamicBarLengthPx = 22f), 1e-4f)

        // Light mode opacity: 0.22 + 0.23 * value (0.22..0.45)
        assertEquals(0.22f, computeHaloBarAlpha(0f, isDark = false), 1e-4f)
        assertEquals(0.335f, computeHaloBarAlpha(0.5f, isDark = false), 1e-4f)
        assertEquals(0.45f, computeHaloBarAlpha(1.0f, isDark = false), 1e-4f)

        // Dark mode opacity: 0.40 + 0.40 * value (0.40..0.80)
        assertEquals(0.40f, computeHaloBarAlpha(0f, isDark = true), 1e-4f)
        assertEquals(0.60f, computeHaloBarAlpha(0.5f, isDark = true), 1e-4f)
        assertEquals(0.80f, computeHaloBarAlpha(1.0f, isDark = true), 1e-4f)

        // Dark mode colors: gradient from visual color to accentCool (style.secondaryColor), SrcOver
        val darkStyle = BeatVisualColorMath.resolveThemeStyle(isDark = true, songAccent = Color(0xFFFF6B4A))
        val darkResolved = resolveHaloAndEncoreColors(darkStyle)
        assertEquals(darkStyle.primaryColor, darkResolved.haloInnerColor)
        assertEquals(darkStyle.secondaryColor, darkResolved.haloOuterColor)
        assertEquals(darkStyle.primaryColor, darkResolved.encoreRingColor)
        assertEquals(BlendMode.SrcOver, darkResolved.blendMode)
    }

    @Test
    fun `halo sizing shrinks start offset and max bar length together on narrow 360dp screens`() {
        val density = 3f // xxhdpi
        val screenWidthPx = 360f * density // 1080px
        val edgeMarginPx = 8f * density // 24px
        val maxAllowedOuterPx = BeatVisualSizing.maxAllowedOuterRadiusPx(screenWidthPx, edgeMarginPx) // 516px

        // Wide enough ring radius so halo fits without shrinking
        val comfortableSizing = computeHaloSizing(
            ringRadiusPx = 350f,
            nominalStartOffsetPx = 10f * density,
            nominalMinBarLengthPx = 2f * density,
            nominalDynamicBarLengthPx = 22f * density,
            strokeWidthPx = 3f * density,
            screenWidthPx = screenWidthPx,
            edgeMarginPx = edgeMarginPx
        )
        assertEquals(1.0f, comfortableSizing.radialScale, 1e-4f)
        assertTrue(comfortableSizing.maxOuterRadiusPx <= maxAllowedOuterPx + 1e-3f)

        // Narrow screen where ringRadius + 10dp + 24dp + 1.5dp would exceed (screenWidth / 2 - 8dp)
        val largeRingRadiusPx = 460f
        val narrowSizing = computeHaloSizing(
            ringRadiusPx = largeRingRadiusPx,
            nominalStartOffsetPx = 10f * density,
            nominalMinBarLengthPx = 2f * density,
            nominalDynamicBarLengthPx = 22f * density,
            strokeWidthPx = 3f * density,
            screenWidthPx = screenWidthPx,
            edgeMarginPx = edgeMarginPx
        )
        assertTrue("Radial scale must shrink below 1.0 on narrow screen", narrowSizing.radialScale < 1.0f)
        assertTrue(
            "Halo outer radius (${narrowSizing.maxOuterRadiusPx}) must never exceed screenWidth/2 - 8dp ($maxAllowedOuterPx)",
            narrowSizing.maxOuterRadiusPx <= maxAllowedOuterPx + 1e-3f
        )
        // Start offset (10dp) and max bar length (24dp) must shrink by the exact same proportional factor
        val startOffsetRatio = narrowSizing.startOffsetPx / (10f * density)
        val maxBarLenRatio = narrowSizing.maxBarLengthPx / (24f * density)
        assertEquals(startOffsetRatio, maxBarLenRatio, 1e-4f)
    }

    @Test
    fun `encore ring pool spawns on bass strength at least 0_6 caps at 3 dropping oldest and respects gates`() {
        val pool = EncoreRingPool()

        // Non-bass beats or weak bass (< 0.6) do not spawn
        assertNull(
            pool.trySpawnOnBeat(
                beat = BeatEvent(timeMs = 100L, type = BeatType.MID, strength = 0.9f),
                isPlaying = true,
                isScrubbing = false,
                isScreenVisible = true,
                depthFraction = 0.08f,
                spinAngleRad = 0.5f
            )
        )
        assertNull(
            pool.trySpawnOnBeat(
                beat = BeatEvent(timeMs = 200L, type = BeatType.HIGH, strength = 0.95f),
                isPlaying = true,
                isScrubbing = false,
                isScreenVisible = true,
                depthFraction = 0.08f,
                spinAngleRad = 0.5f
            )
        )
        assertNull(
            pool.trySpawnOnBeat(
                beat = BeatEvent(timeMs = 300L, type = BeatType.BASS, strength = 0.59f),
                isPlaying = true,
                isScrubbing = false,
                isScreenVisible = true,
                depthFraction = 0.08f,
                spinAngleRad = 0.5f
            )
        )
        assertEquals(0, pool.size)

        // Paused, scrubbing, or invisible screen prevents spawning
        val validBass = BeatEvent(timeMs = 400L, type = BeatType.BASS, strength = 0.75f)
        assertNull(
            pool.trySpawnOnBeat(
                beat = validBass,
                isPlaying = false,
                isScrubbing = false,
                isScreenVisible = true,
                depthFraction = 0.08f,
                spinAngleRad = 0.5f
            )
        )
        assertNull(
            pool.trySpawnOnBeat(
                beat = validBass,
                isPlaying = true,
                isScrubbing = true,
                isScreenVisible = true,
                depthFraction = 0.08f,
                spinAngleRad = 0.5f
            )
        )
        assertNull(
            pool.trySpawnOnBeat(
                beat = validBass,
                isPlaying = true,
                isScrubbing = false,
                isScreenVisible = false,
                depthFraction = 0.08f,
                spinAngleRad = 0.5f
            )
        )
        assertEquals(0, pool.size)

        // Spawn 4 valid bass rings -> max 3 kept, oldest (id=1) dropped
        val r1 = pool.trySpawnOnBeat(
            beat = BeatEvent(timeMs = 500L, type = BeatType.BASS, strength = 0.60f),
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            depthFraction = 0.06f,
            spinAngleRad = 0.1f
        )
        val r2 = pool.trySpawnOnBeat(
            beat = BeatEvent(timeMs = 600L, type = BeatType.BASS, strength = 0.75f),
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            depthFraction = 0.07f,
            spinAngleRad = 0.2f
        )
        val r3 = pool.trySpawnOnBeat(
            beat = BeatEvent(timeMs = 700L, type = BeatType.BASS, strength = 0.90f),
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            depthFraction = 0.08f,
            spinAngleRad = 0.3f
        )
        assertNotNull(r1)
        assertNotNull(r2)
        assertNotNull(r3)
        assertEquals(3, pool.size)

        val r4 = pool.trySpawnOnBeat(
            beat = BeatEvent(timeMs = 800L, type = BeatType.BASS, strength = 1.0f),
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            depthFraction = 0.09f,
            spinAngleRad = 0.4f
        )
        assertNotNull(r4)
        assertEquals(3, pool.size)
        assertEquals(listOf(r2!!.id, r3!!.id, r4!!.id), pool.activeRings.map { it.id })
    }

    @Test
    fun `encore ring expansion stroke opacity and early edge fade follow specification`() {
        val pool = EncoreRingPool()
        val ring = pool.trySpawnOnBeat(
            beat = BeatEvent(timeMs = 1000L, type = BeatType.BASS, strength = 1.0f),
            isPlaying = true,
            isScrubbing = false,
            isScreenVisible = true,
            depthFraction = 0.08f,
            spinAngleRad = 0.6f
        )!!

        // At spawn (t = 0ms): scale = 1.0x, stroke = 2.0dp, light alpha = 0.40, dark alpha = 0.55
        assertEquals(1.0f, ring.currentScale, 1e-4f)
        assertEquals(2.0f, ring.currentStrokeDp, 1e-4f)
        assertEquals(0.40f, ring.currentAlpha(isDark = false), 1e-4f)
        assertEquals(0.55f, ring.currentAlpha(isDark = true), 1e-4f)

        // Mid-flight (t = 450ms): scale between 1.0 and 1.55, stroke between 2.0 and 0.5
        pool.advance(450f)
        assertEquals(1, pool.size)
        assertTrue(ring.currentScale > 1.20f && ring.currentScale < 1.55f)
        assertTrue(ring.currentStrokeDp < 2.0f && ring.currentStrokeDp > 0.5f)

        // Near completion (t = 899ms): scale ~ 1.55x, stroke ~ 0.5dp, alpha ~ 0
        pool.advance(449f)
        assertEquals(1.55f, ring.currentScale, 0.01f)
        assertEquals(0.5f, ring.currentStrokeDp, 0.01f)
        assertTrue(ring.currentAlpha(isDark = true) < 0.01f)

        // At 900ms: ring finishes naturally and is removed
        pool.advance(2f)
        assertEquals(0, pool.size)

        // Early edge fade: fades to 0 as radius approaches Canvas edge / maxOuterRadius
        val center = Offset(180f, 180f)
        val spawnRadius = 110f
        val maxOuter = 172f // 360/2 - 8
        val innerFade = computeEncoreRingEdgeFadeFactor(
            currentRadiusPx = 115f,
            spawnRadiusPx = spawnRadius,
            center = center,
            canvasWidthPx = 360f,
            canvasHeightPx = 360f,
            maxAllowedOuterRadiusPx = maxOuter
        )
        val nearEdgeFade = computeEncoreRingEdgeFadeFactor(
            currentRadiusPx = 165f,
            spawnRadiusPx = spawnRadius,
            center = center,
            canvasWidthPx = 360f,
            canvasHeightPx = 360f,
            maxAllowedOuterRadiusPx = maxOuter
        )
        val atEdgeFade = computeEncoreRingEdgeFadeFactor(
            currentRadiusPx = 172f,
            spawnRadiusPx = spawnRadius,
            center = center,
            canvasWidthPx = 360f,
            canvasHeightPx = 360f,
            maxAllowedOuterRadiusPx = maxOuter
        )
        assertEquals(1.0f, innerFade, 1e-4f)
        assertTrue("Ring approaching edge must fade early (< 1.0)", nearEdgeFade in 0.01f..0.60f)
        assertEquals("Ring at edge limit must be fully faded (0.0) before clipping", 0.0f, atEdgeFade, 1e-4f)
    }

    @Test
    fun `halo counter-rotates while playing eases to 2dp dots over 500ms on pause and grows back over 400ms on play`() {
        val sync = NowPlayingAudioSync(initialTrackKey = "halo_motion_test")
        var playingState by mutableStateOf(true)
        var beatState by mutableStateOf<BeatEvent?>(null)
        val style = BeatVisualColorMath.resolveThemeStyle(isDark = true, songAccent = DarkTokens.accent)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                Box(modifier = Modifier.requiredSize(360.dp, 640.dp)) {
                    NowPlayingBeatVisualsCanvas(
                        artworkDiameter = 240.dp,
                        screenWidth = 360.dp,
                        audioSync = sync,
                        energyProvider = { 0.6f },
                        latestBeatProvider = { beatState },
                        themeStyleProvider = { style },
                        reducedMotion = false,
                        isPlaying = playingState,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(100L)
        val initialSnap = OrbitDebugProbe.lastSnapshot!!
        assertEquals(1.0f, initialSnap.haloActiveFactor, 0.05f)
        val rot0 = initialSnap.haloRotationRad

        // Advance 1000ms while playing -> halo counter-rotates by ~ -6 deg (-0.1047 rad)
        for (step in 0 until 20) {
            composeRule.mainClock.advanceTimeBy(50L)
        }
        val playingSnap = OrbitDebugProbe.lastSnapshot!!
        assertTrue(
            "Halo must counter-rotate (negative angle delta) while playing",
            playingSnap.haloRotationRad < rot0 - 0.05f
        )

        // Spawn an encore ring just before pausing
        beatState = BeatEvent(timeMs = 1200L, type = BeatType.BASS, strength = 0.85f)
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeBy(32L)
        assertEquals(1, OrbitDebugProbe.lastSnapshot!!.activeEncoreRingCount)

        // Pause playback -> halo eases down to 0 over 500ms, rotation stops, existing encore ring finishes at 900ms
        playingState = false
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeBy(250L)
        val midPauseSnap = OrbitDebugProbe.lastSnapshot!!
        assertTrue(
            "At 250ms into 500ms pause ease-down, haloActiveFactor (${midPauseSnap.haloActiveFactor}) must be mid-transition",
            midPauseSnap.haloActiveFactor in 0.1f..0.9f
        )

        composeRule.mainClock.advanceTimeBy(300L) // total 550ms paused -> halo ease-down complete
        val pausedSnap = OrbitDebugProbe.lastSnapshot!!
        assertEquals(0.0f, pausedSnap.haloActiveFactor, 0.02f)
        val pausedRot = pausedSnap.haloRotationRad

        // Advance another 450ms -> existing encore ring finishes naturally (> 900ms total), rotation stays frozen
        composeRule.mainClock.advanceTimeBy(450L)
        val afterRingFinishSnap = OrbitDebugProbe.lastSnapshot!!
        assertEquals(0, afterRingFinishSnap.activeEncoreRingCount)
        assertEquals(pausedRot, afterRingFinishSnap.haloRotationRad, 1e-4f)

        // Resume play -> halo grows back over 400ms
        playingState = true
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(200L)
        val midPlaySnap = OrbitDebugProbe.lastSnapshot!!
        assertTrue(
            "At 200ms into 400ms play grow-back, haloActiveFactor (${midPlaySnap.haloActiveFactor}) must be mid-transition",
            midPlaySnap.haloActiveFactor in 0.1f..0.9f
        )
        composeRule.mainClock.advanceTimeBy(250L) // total 450ms -> fully grown back
        val resumedSnap = OrbitDebugProbe.lastSnapshot!!
        assertEquals(1.0f, resumedSnap.haloActiveFactor, 0.02f)
    }
}
