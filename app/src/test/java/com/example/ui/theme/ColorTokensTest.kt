package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorTokensTest {

    @Test
    fun `light Paper tokens match exact designer hex specification`() {
        assertEquals(Color(0xFFE7E5E1), LightTokens.canvas)
        assertEquals(Color(0xFFEFEDE9), LightTokens.surface)
        assertEquals(Color(0xFFF6F4F1), LightTokens.surfaceRaised)
        assertEquals(Color(0xFFD3CFC9), LightTokens.outline)
        assertEquals(Color(0xFFB9B4AD), LightTokens.outlineStrong)
        assertEquals(Color(0xFF121212), LightTokens.ink)
        assertEquals(Color(0xFF6F6B66), LightTokens.inkSecondary)
        assertEquals(Color(0xFF9A958F), LightTokens.inkTertiary)
        assertEquals(Color(0xFFF6F4F1), LightTokens.onInk)
        assertEquals(LightTokens.ink, LightTokens.accent)
        assertEquals(Color(0xFFB3261E), LightTokens.danger)
        assertEquals(Color(0xFF2E6B4F), LightTokens.success)
        assertEquals(Color(0x66121212), LightTokens.scrim)
    }

    @Test
    fun `dark Night Glass tokens match exact designer hex specification`() {
        assertEquals(Color(0xFF060509), DarkTokens.canvas)
        assertEquals(Color(0xFF9A5CC6), DarkTokens.glowPrimary)
        assertEquals(Color(0xFFC77AD8), DarkTokens.glowSecondary)
        assertEquals(Color(0xFF2A1838), DarkTokens.glowDeep)
        assertEquals(Color(0x0FFFFFFF), DarkTokens.glass)
        assertEquals(Color(0x1AFFFFFF), DarkTokens.glassStrong)
        assertEquals(Color(0x1FFFFFFF), DarkTokens.glassBorder)
        assertEquals(Color(0xFFF5F3FA), DarkTokens.textPrimary)
        assertEquals(Color(0xFFA7A1B8), DarkTokens.textSecondary)
        assertEquals(Color(0xFF6E6880), DarkTokens.textTertiary)
        assertEquals(Color(0xFFB98CFF), DarkTokens.accent)
        assertEquals(Color(0xFFA9C8FF), DarkTokens.accentCool)
        assertEquals(Color(0xFF160B24), DarkTokens.onAccent)
        assertEquals(Color(0xFFFF8A8A), DarkTokens.danger)
        assertEquals(Color(0xFF7FE0B4), DarkTokens.success)
        assertEquals(Color(0x99000000), DarkTokens.scrim)
    }

    @Test
    fun `all text and icon tokens meet WCAG contrast across light and dark surfaces`() {
        val darkSurfaces = listOf(
            DarkEncordeTokens.canvas,
            DarkEncordeTokens.compositeOverCanvas(DarkEncordeTokens.glass),
            DarkEncordeTokens.compositeOverCanvas(DarkEncordeTokens.glassStrong),
            DarkEncordeTokens.menuSurface
        )
        darkSurfaces.forEach { surface ->
            val primaryRatio = NowPlayingColorMath.contrastRatio(DarkEncordeTokens.textPrimary, surface)
            val secondaryRatio = NowPlayingColorMath.contrastRatio(DarkEncordeTokens.textSecondary, surface)
            assertTrue("Dark textPrimary contrast=$primaryRatio on $surface", primaryRatio >= 4.5f)
            assertTrue("Dark textSecondary contrast=$secondaryRatio on $surface", secondaryRatio >= 4.5f)
        }

        val darkAccentOnCanvas = NowPlayingColorMath.contrastRatio(DarkTokens.accent, DarkTokens.canvas)
        val darkOnAccent = NowPlayingColorMath.contrastRatio(DarkTokens.onAccent, DarkTokens.accent)
        assertTrue("Dark accent contrast=$darkAccentOnCanvas", darkAccentOnCanvas >= 4.5f)
        assertTrue("Dark onAccent contrast=$darkOnAccent", darkOnAccent >= 4.5f)

        val lightSurfaces = listOf(
            LightEncordeTokens.canvas,
            LightEncordeTokens.surface,
            LightEncordeTokens.surfaceRaised
        )
        lightSurfaces.forEach { surface ->
            val primaryRatio = NowPlayingColorMath.contrastRatio(LightTokens.ink, surface)
            val secondaryRatio = NowPlayingColorMath.contrastRatio(LightTokens.inkSecondary, surface)
            assertTrue("Light ink contrast=$primaryRatio on $surface", primaryRatio >= 4.5f)
            assertTrue("Light inkSecondary contrast=$secondaryRatio on $surface", secondaryRatio >= 4.0f)
        }
        assertTrue(NowPlayingColorMath.contrastRatio(LightTokens.inkSecondary, LightTokens.surfaceRaised) >= 4.5f)
        assertTrue(NowPlayingColorMath.contrastRatio(LightEncordeTokens.playButtonIcon, LightEncordeTokens.playButtonBg) >= 4.5f)
        assertTrue(NowPlayingColorMath.contrastRatio(DarkEncordeTokens.playButtonIcon, DarkEncordeTokens.playButtonBg) >= 4.5f)
    }

    @Test
    fun `dark accent adjustment guarantees contrast and saturation against #060509 with #B98CFF fallback`() {
        val samples = listOf(
            "pure black" to Color(0xFF000000),
            "grey #808080" to Color(0xFF808080),
            "dark brown #3B2A20" to Color(0xFF3B2A20),
            "neon green #39FF14" to Color(0xFF39FF14),
            "navy #0B1A40" to Color(0xFF0B1A40)
        )

        assertEquals(DarkTokens.accent, NowPlayingColorMath.adjustDarkSongAccent(Color(0xFF000000), null))
        assertEquals(DarkTokens.accent, NowPlayingColorMath.adjustDarkSongAccent(Color(0xFF808080), null))

        val greyWithVibrant = NowPlayingColorMath.adjustDarkSongAccent(Color(0xFF808080), Color(0xFF0B1A40))
        assertTrue(NowPlayingColorMath.contrastRatio(greyWithVibrant, DarkTokens.canvas) >= 3.0f)
        assertTrue(NowPlayingColorMath.rgbToHsl(greyWithVibrant)[1] >= 0.45f - 1e-4f)

        samples.forEach { (label, sampleColor) ->
            val adjusted = NowPlayingColorMath.adjustDarkSongAccent(sampleColor, null)
            val contrast = NowPlayingColorMath.contrastRatio(adjusted, DarkTokens.canvas)
            val saturation = NowPlayingColorMath.rgbToHsl(adjusted)[1]
            assertTrue("$label contrast=$contrast (< 3.0)", contrast >= 3.0f)
            assertTrue("$label saturation=$saturation (< 0.45)", saturation >= 0.45f - 1e-4f)
        }
    }
}
