package com.example.ui.nowplaying

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import com.example.playback.PlaybackController
import com.example.ui.theme.PulseWaveTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TimelineSeekForwardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `dragging timeline forward 0_10 to 2_00 and backward calls seekTo once on release and updates position`() {
        val durationMs = 240_000L // 4:00
        val positionFlow = MutableStateFlow(10_000L) // 0:10
        val seekCalls = mutableListOf<Long>()
        var parentVerticalDragCount = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            PulseWaveTheme {
                // Wrap inside a parent vertical drag container mimicking NowPlayingSheet drag-to-close
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .pointerInput(Unit) {
                            detectVerticalDragGestures { _, _ ->
                                parentVerticalDragCount++
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                ) {
                    RibbonTimeline(
                        playbackPositionFlow = positionFlow,
                        durationMs = durationMs,
                        trackUri = "content://media/external/audio/media/77",
                        isPlaying = true,
                        isForeground = true,
                        songAccent = Color(0xFF7B61FF),
                        onSeekTo = { targetMs ->
                            seekCalls.add(targetMs)
                            positionFlow.value = targetMs
                        },
                        onScrubStateChanged = {},
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(100L)
        val timeline = composeRule.onNodeWithTag("ribbon_timeline")
        val bounds = timeline.fetchSemanticsNode().boundsInRoot
        val insetPx = 8f * composeRule.density.density
        val usableW = (bounds.width - 2f * insetPx).coerceAtLeast(1f)
        val centerY = bounds.height / 2f

        // Drag forward from 0:10 (~4.17%) to 2:00 (50.0% = 120_000ms) with slight vertical drift
        val startX = insetPx + (10_000f / durationMs.toFloat()) * usableW
        val targetForwardX = insetPx + 0.5f * usableW

        timeline.performTouchInput {
            down(Offset(startX, centerY))
            moveTo(Offset((startX + targetForwardX) * 0.5f, centerY + 6f))
            moveTo(Offset(targetForwardX, centerY + 8f))
            up()
        }
        composeRule.mainClock.advanceTimeBy(100L)

        assertEquals("Parent drag-to-close must not steal drags inside timeline", 0, parentVerticalDragCount)
        assertEquals("seekTo must be called once on release for forward drag", 1, seekCalls.size)
        assertTrue(
            "Forward seek target (${seekCalls[0]}ms) should be near 120000ms (2:00)",
            abs(seekCalls[0] - 120_000L) <= 2_500L
        )
        assertTrue(
            "Playback position (${positionFlow.value}ms) should end near 2:00",
            abs(positionFlow.value - 120_000L) <= 2_500L
        )
        composeRule.onNodeWithText("2:00").assertExists()

        // Drag backward from 2:00 (50%) to 0:30 (12.5% = 30_000ms)
        val targetBackwardX = insetPx + 0.125f * usableW
        timeline.performTouchInput {
            down(Offset(targetForwardX, centerY))
            moveTo(Offset((targetForwardX + targetBackwardX) * 0.5f, centerY - 5f))
            moveTo(Offset(targetBackwardX, centerY))
            up()
        }
        composeRule.mainClock.advanceTimeBy(100L)

        assertEquals("seekTo must be called once more on release for backward drag", 2, seekCalls.size)
        assertTrue(
            "Backward seek target (${seekCalls[1]}ms) should be near 30000ms (0:30)",
            abs(seekCalls[1] - 30_000L) <= 2_500L
        )
        composeRule.onNodeWithText("0:30").assertExists()
    }

    @Test
    fun `PlaybackController clampSeekPosition never clamps forward seek to zero when duration is unknown`() {
        assertEquals(
            120_000L,
            PlaybackController.clampSeekPosition(
                positionMs = 120_000L,
                playerDurationMs = C.TIME_UNSET,
                uiDurationMs = 0L,
                trackDurationMs = 240_000L
            )
        )
        assertEquals(
            120_000L,
            PlaybackController.clampSeekPosition(
                positionMs = 120_000L,
                playerDurationMs = C.TIME_UNSET,
                uiDurationMs = 0L,
                trackDurationMs = 0L
            )
        )
        assertEquals(
            240_000L,
            PlaybackController.clampSeekPosition(
                positionMs = 300_000L,
                playerDurationMs = 240_000L,
                uiDurationMs = 240_000L,
                trackDurationMs = 240_000L
            )
        )
        assertEquals(
            0L,
            PlaybackController.clampSeekPosition(
                positionMs = -5_000L,
                playerDurationMs = 240_000L,
                uiDurationMs = 240_000L,
                trackDurationMs = 240_000L
            )
        )
    }

    @Test
    fun `PlaybackService enables CBR seeking instead of index-only MP3 seeking`() {
        val candidates = listOf(File("app/src/main/java"), File("src/main/java"))
        val mainJavaDir = candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("Could not locate main/java")
        val serviceSource = File(mainJavaDir, "com/example/playback/PlaybackService.kt").readText()
        assertFalse(
            "FLAG_ENABLE_INDEX_SEEKING blocks forward seeking past decoded MP3 frames",
            serviceSource.contains("FLAG_ENABLE_INDEX_SEEKING")
        )
        assertTrue(serviceSource.contains("setConstantBitrateSeekingEnabled(true)"))
        assertTrue(serviceSource.contains("setConstantBitrateSeekingAlwaysEnabled(true)"))
    }
}
