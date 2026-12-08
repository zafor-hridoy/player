package com.example.ui.theme

import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import com.example.ui.nowplaying.BeatVisualSizing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualColorTest {

    private val darkTestAccents = listOf(
        "#0B1A40" to Color(0xFF0B1A40),
        "#000000" to Color(0xFF000000),
        "#3B2A20" to Color(0xFF3B2A20),
        "#808080" to Color(0xFF808080),
        "#39FF14" to Color(0xFF39FF14),
        "#F4C2D7" to Color(0xFFF4C2D7),
        "#7A0A0A" to Color(0xFF7A0A0A)
    )

    @Test
    fun `dark visual colors meet OKLCH lightness chroma contrast and hue separation rules for all specified accents`() {
        val brandAccentOklch = BeatVisualColorMath.colorToOklch(DarkTokens.accent)

        for ((hex, rawAccent) in darkTestAccents) {
            val rawOklch = BeatVisualColorMath.colorToOklch(rawAccent)
            val topGlowAtArtwork = BeatVisualColorMath.computeTopGlowColorAtArtworkHeight(rawAccent)
            val style = BeatVisualColorMath.resolveThemeStyle(
                isDark = true,
                songAccent = rawAccent,
                topGlowAtArtworkColor = topGlowAtArtwork
            )

            val visualColor = style.primaryColor
            val visualOklch = BeatVisualColorMath.colorToOklch(visualColor)

            // 1. Lightness >= 0.74
            assertTrue(
                "Accent $hex visual lightness ${visualOklch.l} must be >= 0.74",
                visualOklch.l >= 0.74f - 1e-3f
            )

            // 2. Chroma in 0.10..0.20 (or brand accent for neutral inputs)
            assertTrue(
                "Accent $hex visual chroma ${visualOklch.c} must be in [0.10, 0.20]",
                visualOklch.c in (0.10f - 1e-3f)..(0.20f + 1e-3f)
            )
            if (rawOklch.c < BeatVisualColorMath.NEUTRAL_CHROMA_CUTOFF) {
                val hueDiffToBrand = BeatVisualColorMath.hueDistanceDeg(visualOklch.hDeg, brandAccentOklch.hDeg)
                assertTrue(
                    "Neutral accent $hex should fall back to brand accent #B98CFF hue (diff=$hueDiffToBrand)",
                    hueDiffToBrand < 3.0f
                )
            }

            // 3. Contrast >= 3:1 against #060509 and against top-glow color at artwork height
            val contrastAgainstCanvas = NowPlayingColorMath.contrastRatio(visualColor, DarkTokens.canvas)
            val contrastAgainstTopGlow = NowPlayingColorMath.contrastRatio(visualColor, topGlowAtArtwork)
            assertTrue(
                "Accent $hex contrast against #060509 ($contrastAgainstCanvas) must be >= 3.0",
                contrastAgainstCanvas >= 3.0f
            )
            assertTrue(
                "Accent $hex contrast against top-glow ($contrastAgainstTopGlow) must be >= 3.0",
                contrastAgainstTopGlow >= 3.0f
            )

            // 4. Second color (accentCool #A9C8FF adjusted the same way) stays >= 30 deg apart in hue
            val secondaryColor = style.secondaryColor
            val secondaryOklch = BeatVisualColorMath.colorToOklch(secondaryColor)
            val hueSeparation = BeatVisualColorMath.hueDistanceDeg(visualOklch.hDeg, secondaryOklch.hDeg)
            assertTrue(
                "Accent $hex secondary accentCool hue separation ($hueSeparation deg) must be >= 30 deg",
                hueSeparation >= 30.0f - 0.5f
            )
            assertTrue(
                "Accent $hex secondary accentCool lightness (${secondaryOklch.l}) must be >= 0.74",
                secondaryOklch.l >= 0.74f - 1e-3f
            )
            assertTrue(
                "Accent $hex secondary accentCool chroma (${secondaryOklch.c}) must be in [0.10, 0.20]",
                secondaryOklch.c in (0.10f - 1e-3f)..(0.20f + 1e-3f)
            )
            val secondaryContrastCanvas = NowPlayingColorMath.contrastRatio(secondaryColor, DarkTokens.canvas)
            val secondaryContrastGlow = NowPlayingColorMath.contrastRatio(secondaryColor, topGlowAtArtwork)
            assertTrue(
                "Accent $hex secondary contrast against #060509 ($secondaryContrastCanvas) must be >= 3.0",
                secondaryContrastCanvas >= 3.0f
            )
            assertTrue(
                "Accent $hex secondary contrast against top-glow ($secondaryContrastGlow) must be >= 3.0",
                secondaryContrastGlow >= 3.0f
            )

            // 5. Dark mode highlights, blending, and opacity rules
            assertEquals(DarkTokens.textPrimary, style.highlightColor)
            assertEquals(BlendMode.SrcOver, style.haloAndRingBlendMode)
            assertEquals(BlendMode.Plus, style.particleAndGlowBlendMode)
            assertTrue(style.allowGlow)
            assertTrue(style.maxGlowAlpha <= 0.35f)
            assertTrue(style.haloMinAlpha >= 0.40f)
            assertTrue(style.encoreRingSpawnMinAlpha >= 0.45f)
            assertTrue(style.particleSpawnMinAlpha >= 0.55f)
            assertEquals(1.0f, style.orbitTraceAlpha, 1e-4f)
        }
    }

    @Test
    fun `accentCool shifts hue by 40 degrees when primary visual color is within 30 degrees of accentCool`() {
        // Use accentCool (#A9C8FF) itself as the song accent so primary hue is ~0 deg away from accentCool
        val style = BeatVisualColorMath.resolveThemeStyle(
            isDark = true,
            songAccent = DarkTokens.accentCool
        )
        val primaryOklch = BeatVisualColorMath.colorToOklch(style.primaryColor)
        val secondaryOklch = BeatVisualColorMath.colorToOklch(style.secondaryColor)
        val separation = BeatVisualColorMath.hueDistanceDeg(primaryOklch.hDeg, secondaryOklch.hDeg)
        assertTrue(
            "When song accent matches accentCool hue, secondary hue must shift to remain >= 30 deg apart (was $separation)",
            separation >= 30.0f - 0.5f
        )
    }

    @Test
    fun `light theme style enforces monochrome ink SrcOver no glow and opacity bounds`() {
        for ((_, rawAccent) in darkTestAccents) {
            val lightStyle = BeatVisualColorMath.resolveThemeStyle(
                isDark = false,
                songAccent = rawAccent
            )
            assertFalse(lightStyle.isDark)
            assertEquals(LightTokens.ink, lightStyle.primaryColor)
            assertEquals(LightTokens.ink, lightStyle.secondaryColor)
            assertEquals(LightTokens.ink, lightStyle.highlightColor)
            assertEquals(BlendMode.SrcOver, lightStyle.haloAndRingBlendMode)
            assertEquals(BlendMode.SrcOver, lightStyle.particleAndGlowBlendMode)
            assertFalse(lightStyle.allowGlow)
            assertEquals(0f, lightStyle.maxGlowAlpha, 1e-4f)
            assertTrue(lightStyle.haloMinAlpha >= 0.22f)
            assertTrue(lightStyle.haloMaxAlpha <= 0.45f)
            assertTrue(lightStyle.encoreRingSpawnMinAlpha >= 0.30f)
            assertTrue(lightStyle.particleSpawnMinAlpha >= 0.30f)
            assertTrue(lightStyle.particleMaxAlpha <= 0.50f)
            assertTrue(lightStyle.particleCrispEdges)
        }
    }

    @Test
    fun `sizing rule scales down outer radius exceeding half screen width minus 8dp on 360dp phone`() {
        val screenWidthPx = 360f
        val edgeMarginPx = 8f
        val maxAllowed = BeatVisualSizing.maxAllowedOuterRadiusPx(screenWidthPx, edgeMarginPx)
        assertEquals(172f, maxAllowed, 1e-4f)

        // Visual that fits inside 172px is unscaled (scale = 1.0)
        assertEquals(1.0f, BeatVisualSizing.proportionalRadiusScale(160f, screenWidthPx, edgeMarginPx), 1e-4f)

        // Visual with desired outer radius 200px is scaled proportionally to 172px
        val scaledOuter = BeatVisualSizing.scaleRadiusPx(200f, 200f, screenWidthPx, edgeMarginPx)
        assertEquals(172f, scaledOuter, 1e-3f)
    }
}
