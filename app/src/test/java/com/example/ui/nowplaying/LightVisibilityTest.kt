package com.example.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.example.data.model.AudioTrack
import com.example.playback.PlayerUiState
import com.example.ui.screens.NowPlayingSheet
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.BeatVisualColorMath
import com.example.ui.theme.DarkTokens
import com.example.ui.theme.LightTokens
import com.example.ui.theme.PulseWaveTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class LightVisibilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testAccents = listOf(
        Color(0xFF0B1A40),
        Color(0xFF000000),
        Color(0xFF3B2A20),
        Color(0xFF808080),
        Color(0xFF39FF14),
        Color(0xFFF4C2D7),
        Color(0xFF7A0A0A),
        DarkTokens.accent,
        DarkTokens.accentCool
    )

    @Test
    fun `in light mode orbit ring trace and dot use only ink and no accent color ever appears`() {
        for (accent in testAccents) {
            val lightStyle = BeatVisualColorMath.resolveThemeStyle(
                isDark = false,
                songAccent = accent
            )
            val resolved = resolveOrbitRingColors(lightStyle)

            assertEquals("Light track must be LightTokens.outline", LightTokens.outline, resolved.trackColor)
            assertEquals("Light trace must be LightTokens.ink", LightTokens.ink, resolved.traceColor)
            assertEquals("Light dot must be LightTokens.ink", LightTokens.ink, resolved.dotColor)
            assertNull("Light mode must have no trace glow color", resolved.traceGlowColor)
            assertNull("Light mode must have no dot glow color", resolved.dotGlowColor)

            if (accent != LightTokens.ink) {
                assertNotEquals("Song accent must never appear as light trace color", accent, resolved.traceColor)
                assertNotEquals("Song accent must never appear as light dot color", accent, resolved.dotColor)
                assertNotEquals("Song accent must never appear as light track color", accent, resolved.trackColor)
            }
            assertNotEquals("Brand dark accent must never appear in light mode", DarkTokens.accent, resolved.traceColor)
            assertNotEquals("Brand dark accent must never appear in light mode", DarkTokens.accent, resolved.dotColor)
            assertNotEquals("Dark accentCool must never appear in light mode", DarkTokens.accentCool, resolved.traceColor)
            assertNotEquals("Dark accentCool must never appear in light mode", DarkTokens.accentCool, resolved.dotColor)
        }
    }

    @Test
    fun `rendered NowPlaying in light mode draws orbit trace and dot strictly with ink`() {
        val track = AudioTrack(
            id = 202L,
            contentUri = "content://media/external/audio/media/202",
            title = "Light Paper Orbit Test",
            artist = "Encorde Monochrome",
            album = "Paper Edition",
            folderName = "Music",
            mimeType = "audio/flac",
            durationMs = 180_000L,
            sizeBytes = 12_000_000L,
            albumArtUri = null,
            dateAddedSec = 1_700_000_000L,
            isFavorite = false
        )
        val posFlow = MutableStateFlow(60_000L)
        val playerState = PlayerUiState(
            currentTrack = track,
            queue = listOf(track),
            currentIndex = 0,
            nextIndex = -1,
            isPlaying = false,
            positionMs = 60_000L,
            durationMs = 180_000L,
            shuffleEnabled = false,
            repeatMode = Player.REPEAT_MODE_OFF
        )

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.LIGHT) {
                Box(modifier = Modifier.requiredSize(412.dp, 915.dp)) {
                    NowPlayingSheet(
                        playerState = playerState,
                        playbackPositionFlow = posFlow,
                        eqEnabled = false,
                        onCollapse = {},
                        onTogglePlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeekTo = {},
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

        val snapshot = OrbitDebugProbe.lastSnapshot
        assertNotNull(snapshot)
        snapshot!!
        assertEquals(LightTokens.outline, snapshot.colors.trackColor)
        assertEquals(LightTokens.ink, snapshot.colors.traceColor)
        assertEquals(LightTokens.ink, snapshot.colors.dotColor)
        assertNull(snapshot.colors.traceGlowColor)
        assertNull(snapshot.colors.dotGlowColor)
        assertEquals(LightTokens.ink, snapshot.haloAndEncoreColors.haloInnerColor)
        assertEquals(LightTokens.ink, snapshot.haloAndEncoreColors.haloOuterColor)
        assertEquals(LightTokens.ink, snapshot.haloAndEncoreColors.encoreRingColor)
    }

    @Test
    fun `in light mode frequency halo and encore rings use ink only with SrcOver and required opacities`() {
        for (accent in testAccents) {
            val lightStyle = BeatVisualColorMath.resolveThemeStyle(
                isDark = false,
                songAccent = accent
            )
            val resolved = resolveHaloAndEncoreColors(lightStyle)
            assertEquals(LightTokens.ink, resolved.haloInnerColor)
            assertEquals(LightTokens.ink, resolved.haloOuterColor)
            assertEquals(LightTokens.ink, resolved.encoreRingColor)
            assertEquals(androidx.compose.ui.graphics.BlendMode.SrcOver, resolved.blendMode)
        }

        assertEquals(0.22f, computeHaloBarAlpha(effectiveValue = 0f, isDark = false), 1e-4f)
        assertEquals(0.45f, computeHaloBarAlpha(effectiveValue = 1f, isDark = false), 1e-4f)
        assertEquals(0.30f, computeEncoreRingSpawnAlpha(strength = 0.6f, isDark = false), 1e-4f)
        assertEquals(0.40f, computeEncoreRingSpawnAlpha(strength = 1.0f, isDark = false), 1e-4f)
    }

    @Test
    fun `orbit comet tail ramps from normal opacity 0_75 light and 0_70 dark to 1_0 at dot with at least 3 to 1 dark contrast`() {
        for (accent in testAccents) {
            val lightStyle = BeatVisualColorMath.resolveThemeStyle(isDark = false, songAccent = accent)
            val lightColors = resolveOrbitRingColors(lightStyle)
            assertEquals(0.75f, lightColors.normalTraceAlpha, 1e-4f)
            assertEquals(
                0.75f,
                computeCometTailSliceAlpha(0, ORBIT_COMET_STEPS, normalAlpha = lightColors.normalTraceAlpha),
                1e-4f
            )
            assertEquals(
                1.0f,
                computeCometTailSliceAlpha(ORBIT_COMET_STEPS - 1, ORBIT_COMET_STEPS, normalAlpha = lightColors.normalTraceAlpha),
                1e-4f
            )

            val darkStyle = BeatVisualColorMath.resolveThemeStyle(isDark = true, songAccent = accent)
            val darkColors = resolveOrbitRingColors(darkStyle)
            assertEquals(0.70f, darkColors.normalTraceAlpha, 1e-4f)
            assertEquals(
                0.70f,
                computeCometTailSliceAlpha(0, ORBIT_COMET_STEPS, normalAlpha = darkColors.normalTraceAlpha),
                1e-4f
            )
            assertEquals(
                1.0f,
                computeCometTailSliceAlpha(ORBIT_COMET_STEPS - 1, ORBIT_COMET_STEPS, normalAlpha = darkColors.normalTraceAlpha),
                1e-4f
            )

            val compositedDarkTrace = darkColors.traceColor
                .copy(alpha = darkColors.normalTraceAlpha)
                .compositeOver(DarkTokens.canvas)
            org.junit.Assert.assertTrue(
                "Dark trace at ${darkColors.normalTraceAlpha} opacity must have >= 3:1 contrast against DarkTokens.canvas",
                com.example.ui.theme.NowPlayingColorMath.contrastRatio(compositedDarkTrace, DarkTokens.canvas) >= 3.0f
            )
        }
    }
}

