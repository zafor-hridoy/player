package com.example.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class MaterialMappingTest {

    @Test
    fun `light color scheme maps exact Paper Light tokens`() {
        assertEquals(LightTokens.ink, PulseLightColorScheme.primary)
        assertEquals(LightTokens.onInk, PulseLightColorScheme.onPrimary)
        assertEquals(LightTokens.surface, PulseLightColorScheme.primaryContainer)
        assertEquals(LightTokens.ink, PulseLightColorScheme.onPrimaryContainer)
        assertEquals(LightTokens.canvas, PulseLightColorScheme.background)
        assertEquals(LightTokens.ink, PulseLightColorScheme.onBackground)
        assertEquals(LightTokens.canvas, PulseLightColorScheme.surface)
        assertEquals(LightTokens.ink, PulseLightColorScheme.onSurface)
        assertEquals(LightTokens.surface, PulseLightColorScheme.surfaceVariant)
        assertEquals(LightTokens.inkSecondary, PulseLightColorScheme.onSurfaceVariant)
        assertEquals(LightTokens.surface, PulseLightColorScheme.surfaceContainer)
        assertEquals(LightTokens.surfaceRaised, PulseLightColorScheme.surfaceContainerHigh)
        assertEquals(LightTokens.outlineStrong, PulseLightColorScheme.outline)
        assertEquals(LightTokens.outline, PulseLightColorScheme.outlineVariant)
        assertEquals(LightTokens.danger, PulseLightColorScheme.error)
        assertEquals(LightTokens.onInk, PulseLightColorScheme.onError)
        assertEquals(LightTokens.scrim, PulseLightColorScheme.scrim)
    }

    @Test
    fun `dark color scheme maps exact Night Glass Dark tokens`() {
        assertEquals(DarkTokens.accent, PulseDarkColorScheme.primary)
        assertEquals(DarkTokens.onAccent, PulseDarkColorScheme.onPrimary)
        assertEquals(DarkTokens.glassStrong, PulseDarkColorScheme.primaryContainer)
        assertEquals(DarkTokens.textPrimary, PulseDarkColorScheme.onPrimaryContainer)
        assertEquals(DarkTokens.accentCool, PulseDarkColorScheme.secondary)
        assertEquals(DarkTokens.canvas, PulseDarkColorScheme.background)
        assertEquals(DarkTokens.textPrimary, PulseDarkColorScheme.onBackground)
        assertEquals(DarkTokens.canvas, PulseDarkColorScheme.surface)
        assertEquals(DarkTokens.textPrimary, PulseDarkColorScheme.onSurface)
        assertEquals(DarkTokens.glass, PulseDarkColorScheme.surfaceVariant)
        assertEquals(DarkTokens.textSecondary, PulseDarkColorScheme.onSurfaceVariant)
        assertEquals(DarkTokens.glassBorder, PulseDarkColorScheme.outline)
        assertEquals(DarkTokens.glassBorder, PulseDarkColorScheme.outlineVariant)
        assertEquals(DarkTokens.danger, PulseDarkColorScheme.error)
        assertEquals(DarkTokens.onAccent, PulseDarkColorScheme.onError)
        assertEquals(DarkTokens.scrim, PulseDarkColorScheme.scrim)
    }
}
