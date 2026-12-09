package com.example.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.example.data.model.AudioTrack
import com.example.playback.AudioOutputInfo
import com.example.playback.OutputDeviceType
import com.example.playback.PlayerUiState
import com.example.ui.screens.NowPlayingSheet
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.PulseWaveTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class OrbitProgressTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testTrack = AudioTrack(
        id = 101L,
        contentUri = "content://media/external/audio/media/101",
        title = "Orbit Progress Test Song",
        artist = "Encorde Studio",
        album = "Orbit Sessions",
        folderName = "Music",
        mimeType = "audio/flac",
        durationMs = 200_000L,
        sizeBytes = 15_000_000L,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L,
        isFavorite = false
    )

    @Test
    fun `progress 0 is 12 o'clock, 0_25 is 3 o'clock, 0_5 is 6 o'clock, 0_75 is 9 o'clock within 2px on ring path`() {
        val centerX = 200f
        val centerY = 200f
        val radiusPx = 120f
        val geometry = BeatVisualCachedGeometry()

        for (depth in listOf(0f, cookieDepthFraction(0f, false), cookieDepthFraction(1f, false))) {
            val pos12 = computeOrbitDotPositionOnRing(
                centerX = centerX,
                centerY = centerY,
                radiusPx = radiusPx,
                depthFraction = depth,
                progress = 0.0f,
                geometry = geometry,
                nowNs = 100_000_000L
            )
            assertEquals("12 o'clock X (depth=$depth)", centerX, pos12.x, 2.0f)
            assertEquals("12 o'clock Y (depth=$depth)", centerY - radiusPx, pos12.y, 2.0f)

            val pos3 = computeOrbitDotPositionOnRing(
                centerX = centerX,
                centerY = centerY,
                radiusPx = radiusPx,
                depthFraction = depth,
                progress = 0.25f,
                geometry = geometry,
                nowNs = 200_000_000L
            )
            assertEquals("3 o'clock X (depth=$depth)", centerX + radiusPx, pos3.x, 2.0f)
            assertEquals("3 o'clock Y (depth=$depth)", centerY, pos3.y, 2.0f)

            val pos6 = computeOrbitDotPositionOnRing(
                centerX = centerX,
                centerY = centerY,
                radiusPx = radiusPx,
                depthFraction = depth,
                progress = 0.50f,
                geometry = geometry,
                nowNs = 300_000_000L
            )
            assertEquals("6 o'clock X (depth=$depth)", centerX, pos6.x, 2.0f)
            assertEquals("6 o'clock Y (depth=$depth)", centerY + radiusPx, pos6.y, 2.0f)

            val pos9 = computeOrbitDotPositionOnRing(
                centerX = centerX,
                centerY = centerY,
                radiusPx = radiusPx,
                depthFraction = depth,
                progress = 0.75f,
                geometry = geometry,
                nowNs = 400_000_000L
            )
            assertEquals("9 o'clock X (depth=$depth)", centerX - radiusPx, pos9.x, 2.0f)
            assertEquals("9 o'clock Y (depth=$depth)", centerY, pos9.y, 2.0f)
        }
    }

    @Test
    fun `rendered NowPlaying orbit dot aligns with 12, 3, 6, and 9 o'clock and follows ribbon scrub position`() {
        val posFlow = MutableStateFlow(0L)
        val state = PlayerUiState(
            currentTrack = testTrack,
            queue = listOf(testTrack),
            currentIndex = 0,
            nextIndex = -1,
            isPlaying = false,
            positionMs = 0L,
            durationMs = 200_000L,
            shuffleEnabled = false,
            repeatMode = Player.REPEAT_MODE_OFF,
            sourceLabel = "All songs"
        )

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                Box(modifier = Modifier.requiredSize(412.dp, 915.dp)) {
                    NowPlayingSheet(
                        playerState = state,
                        playbackPositionFlow = posFlow,
                        eqEnabled = false,
                        onCollapse = {},
                        onTogglePlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeekTo = { targetMs -> posFlow.value = targetMs },
                        onToggleShuffle = {},
                        onCycleRepeat = {},
                        onToggleFavorite = {},
                        onAddToPlaylist = {},
                        onGoToAlbum = {},
                        onOpenEqualizerSheet = {},
                        onSelectQueueIndex = {},
                        onMoveQueueItem = { _, _ -> },
                        onRemoveQueueIndex = {},
                        onSetSleepTimerMinutes = {},
                        onSetSleepTimerEndOfTrack = {}
                    )
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(800L)
        composeRule.waitForIdle()

        // 0.0 -> 12 o'clock
        val snap0 = OrbitDebugProbe.lastSnapshot
        assertNotNull(snap0)
        snap0!!
        assertEquals(snap0.ringCenter.x, snap0.dotCenter.x, 2.0f)
        assertEquals(snap0.ringCenter.y - snap0.ringRadiusPx, snap0.dotCenter.y, 2.0f)

        // 0.25 -> 3 o'clock
        posFlow.value = 50_000L
        composeRule.mainClock.advanceTimeBy(100L)
        composeRule.waitForIdle()
        val snap25 = OrbitDebugProbe.lastSnapshot!!
        assertEquals(0.25f, snap25.dotProgress, 0.01f)
        assertEquals(snap25.ringCenter.x + snap25.ringRadiusPx, snap25.dotCenter.x, 2.0f)
        assertEquals(snap25.ringCenter.y, snap25.dotCenter.y, 2.0f)

        // 0.50 -> 6 o'clock
        posFlow.value = 100_000L
        composeRule.mainClock.advanceTimeBy(100L)
        composeRule.waitForIdle()
        val snap50 = OrbitDebugProbe.lastSnapshot!!
        assertEquals(0.50f, snap50.dotProgress, 0.01f)
        assertEquals(snap50.ringCenter.x, snap50.dotCenter.x, 2.0f)
        assertEquals(snap50.ringCenter.y + snap50.ringRadiusPx, snap50.dotCenter.y, 2.0f)

        // 0.75 -> 9 o'clock
        posFlow.value = 150_000L
        composeRule.mainClock.advanceTimeBy(100L)
        composeRule.waitForIdle()
        val snap75 = OrbitDebugProbe.lastSnapshot!!
        assertEquals(0.75f, snap75.dotProgress, 0.01f)
        assertEquals(snap75.ringCenter.x - snap75.ringRadiusPx, snap75.dotCenter.x, 2.0f)
        assertEquals(snap75.ringCenter.y, snap75.dotCenter.y, 2.0f)

        // Scrub the ribbon timeline from 75% back toward 25% without releasing yet:
        // verify the dot immediately follows the scrub position while scrubbing
        val timelineNode = composeRule.onNodeWithTag("ribbon_timeline")
        val timelineBounds = timelineNode.fetchSemanticsNode().boundsInRoot
        val w = timelineBounds.width
        val h = timelineBounds.height

        composeRule.mainClock.autoAdvance = false
        timelineNode.performTouchInput {
            down(Offset(w * 0.75f, h * 0.5f))
            moveTo(Offset(w * 0.25f, h * 0.5f))
        }
        composeRule.mainClock.advanceTimeBy(50L)

        val snapDuringScrub = OrbitDebugProbe.lastSnapshot!!
        // Dot follows scrub position (~0.25, near 3 o'clock on the right side of the ring)
        assertTrue(
            "During scrub to ~25%, dotProgress (${snapDuringScrub.dotProgress}) should follow scrub position",
            snapDuringScrub.dotProgress in 0.18f..0.32f
        )
        assertTrue(
            "During scrub to ~25% (3 o'clock), dot X (${snapDuringScrub.dotCenter.x}) should be right of ring center (${snapDuringScrub.ringCenter.x})",
            snapDuringScrub.dotCenter.x > snapDuringScrub.ringCenter.x + snapDuringScrub.ringRadiusPx * 0.7f
        )

        // Release scrub -> trace animates over 200ms to final position
        timelineNode.performTouchInput {
            up()
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.mainClock.advanceTimeBy(250L)
        composeRule.waitForIdle()

        val snapAfterRelease = OrbitDebugProbe.lastSnapshot!!
        assertEquals(snapAfterRelease.dotProgress, snapAfterRelease.traceProgress, 0.01f)
    }

    @Test
    fun `orbit ring canvas has no click drag or seek semantics and does not trigger seeks`() {
        val posFlow = MutableStateFlow(40_000L)
        var seekInvocations = 0
        val state = PlayerUiState(
            currentTrack = testTrack,
            queue = listOf(testTrack),
            currentIndex = 0,
            nextIndex = -1,
            isPlaying = false,
            positionMs = 40_000L,
            durationMs = 200_000L,
            shuffleEnabled = false,
            repeatMode = Player.REPEAT_MODE_OFF
        )

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                Box(modifier = Modifier.requiredSize(412.dp, 915.dp)) {
                    NowPlayingSheet(
                        playerState = state,
                        playbackPositionFlow = posFlow,
                        eqEnabled = false,
                        onCollapse = {},
                        onTogglePlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeekTo = { seekInvocations++ },
                        onToggleShuffle = {},
                        onCycleRepeat = {},
                        onToggleFavorite = {},
                        onAddToPlaylist = {},
                        onGoToAlbum = {},
                        onOpenEqualizerSheet = {},
                        onSelectQueueIndex = {},
                        onMoveQueueItem = { _, _ -> },
                        onRemoveQueueIndex = {},
                        onSetSleepTimerMinutes = {},
                        onSetSleepTimerEndOfTrack = {}
                    )
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(800L)
        composeRule.waitForIdle()

        val ringCanvasNode = composeRule.onNodeWithTag("now_playing_beat_visuals_canvas")
        val semanticsConfig = ringCanvasNode.fetchSemanticsNode().config
        assertFalse(
            "Orbit ring must not have OnClick semantics",
            semanticsConfig.contains(SemanticsActions.OnClick)
        )
        assertFalse(
            "Orbit ring must not have SetProgress semantics",
            semanticsConfig.contains(SemanticsActions.SetProgress)
        )
        assertFalse(
            "Orbit ring must not expose ProgressBarRangeInfo semantics",
            semanticsConfig.contains(SemanticsProperties.ProgressBarRangeInfo)
        )

        // Clicking or dragging on the orbit ring edge must never trigger a seek
        ringCanvasNode.performClick()
        ringCanvasNode.performTouchInput {
            swipeRight(startX = 10f, endX = 120f, durationMillis = 120L)
        }
        composeRule.waitForIdle()
        assertEquals("Interacting with orbit ring must never seek", 0, seekInvocations)
    }

    @Test
    fun `comet tail fades from normal trace opacity to full opacity at the dot and path rebuild throttles to 30Hz`() {
        // Light mode: normal opacity = 0.75 at tail start, 1.0 at the dot
        val lightTailStartAlpha = computeCometTailSliceAlpha(
            stepIndex = 0,
            stepCount = ORBIT_COMET_STEPS,
            normalAlpha = ORBIT_TRACE_LIGHT_NORMAL_ALPHA
        )
        val lightDotAlpha = computeCometTailSliceAlpha(
            stepIndex = ORBIT_COMET_STEPS - 1,
            stepCount = ORBIT_COMET_STEPS,
            normalAlpha = ORBIT_TRACE_LIGHT_NORMAL_ALPHA
        )
        assertEquals(0.75f, lightTailStartAlpha, 1e-4f)
        assertEquals(1.0f, lightDotAlpha, 1e-4f)

        // Dark mode: normal opacity = 0.70 at tail start, 1.0 at the dot, with >= 3:1 contrast against canvas
        val darkTailStartAlpha = computeCometTailSliceAlpha(
            stepIndex = 0,
            stepCount = ORBIT_COMET_STEPS,
            normalAlpha = ORBIT_TRACE_DARK_NORMAL_ALPHA
        )
        val darkDotAlpha = computeCometTailSliceAlpha(
            stepIndex = ORBIT_COMET_STEPS - 1,
            stepCount = ORBIT_COMET_STEPS,
            normalAlpha = ORBIT_TRACE_DARK_NORMAL_ALPHA
        )
        assertEquals(0.70f, darkTailStartAlpha, 1e-4f)
        assertEquals(1.0f, darkDotAlpha, 1e-4f)

        val darkStyle = com.example.ui.theme.BeatVisualColorMath.resolveThemeStyle(
            isDark = true,
            songAccent = com.example.ui.theme.DarkTokens.accent
        )
        val darkResolved = resolveOrbitRingColors(darkStyle)
        assertEquals(0.70f, darkResolved.normalTraceAlpha, 1e-4f)
        val darkTraceOnCanvas = Color(
            darkResolved.traceColor.red,
            darkResolved.traceColor.green,
            darkResolved.traceColor.blue,
            darkResolved.normalTraceAlpha
        ).compositeOver(com.example.ui.theme.DarkTokens.canvas)
        assertTrue(
            com.example.ui.theme.NowPlayingColorMath.contrastRatio(
                darkTraceOnCanvas,
                com.example.ui.theme.DarkTokens.canvas
            ) >= 3.0f
        )

        // Bass beat pulse: 1.0 -> 1.5 -> 1.0 over 280ms
        assertEquals(1.0f, computeBassBeatPulseScale(0f, reducedMotion = false), 1e-3f)
        assertEquals(1.5f, computeBassBeatPulseScale(140f, reducedMotion = false), 1e-3f)
        assertEquals(1.0f, computeBassBeatPulseScale(280f, reducedMotion = false), 1e-3f)
        assertEquals(1.0f, computeBassBeatPulseScale(140f, reducedMotion = true), 1e-3f)

        // Path rebuild throttling: same depth never rebuilds; changing depth rebuilds at most 30 times/sec
        val geometry = BeatVisualCachedGeometry()
        assertTrue(geometry.updateOrbitRingPathIfNeeded(100f, 100f, 80f, 0.05f, nowNs = 100_000_000L))
        assertFalse(
            "Unchanged depth should not rebuild path",
            geometry.updateOrbitRingPathIfNeeded(100f, 100f, 80f, 0.05f, nowNs = 200_000_000L)
        )
        assertFalse(
            "Depth change within 10ms (< 33.3ms) should be throttled",
            geometry.updateOrbitRingPathIfNeeded(100f, 100f, 80f, 0.06f, nowNs = 110_000_000L)
        )
        assertTrue(
            "Depth change after >= 33.33ms should rebuild path",
            geometry.updateOrbitRingPathIfNeeded(100f, 100f, 80f, 0.06f, nowNs = 140_000_000L)
        )
    }
}
