package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// Token aliases sourced directly from EncordeTokens.kt so ui/theme remains single-source-of-truth.
val DarkBg: Color get() = DarkTokens.canvas
val DarkSurface: Color get() = DarkEncordeTokens.compositeOverCanvas(DarkTokens.glass)
val DarkSurfaceRaised: Color get() = DarkEncordeTokens.compositeOverCanvas(DarkTokens.glassStrong)
val DarkOutline: Color get() = DarkTokens.glassBorder
val DarkTextPrimary: Color get() = DarkTokens.textPrimary
val DarkTextSecondary: Color get() = DarkTokens.textSecondary
val DarkAccent: Color get() = DarkTokens.accent
val DarkAccentAlt: Color get() = DarkTokens.success
val DarkDanger: Color get() = DarkTokens.danger

val LightBg: Color get() = LightTokens.canvas
val LightSurface: Color get() = LightTokens.surface
val LightSurfaceRaised: Color get() = LightTokens.surfaceRaised
val LightOutline: Color get() = LightTokens.outline
val LightTextPrimary: Color get() = LightTokens.ink
val LightTextSecondary: Color get() = LightTokens.inkSecondary
val LightAccent: Color get() = LightTokens.accent
val LightAccentAlt: Color get() = LightTokens.success
val LightDanger: Color get() = LightTokens.danger

val NpDarkBg: Color get() = DarkTokens.canvas
val NpDarkDefaultAccent: Color get() = DarkTokens.accent
val NpDarkDefaultSecondaryGlow: Color get() = DarkTokens.glowSecondary

/**
 * Pure Kotlin WCAG luminance, contrast, HSL conversion, and dark-mode accent safety helpers
 * (usable cleanly on both Android and JVM unit tests).
 */
object NowPlayingColorMath {

    private fun linearizeChannel(channel: Float): Float {
        val c = channel.coerceIn(0f, 1f)
        return if (c <= 0.03928f) c / 12.92f else ((c + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
    }

    fun relativeLuminance(color: Color): Float =
        0.2126f * linearizeChannel(color.red) +
            0.7152f * linearizeChannel(color.green) +
            0.0722f * linearizeChannel(color.blue)

    fun contrastRatio(foreground: Color, background: Color): Float {
        val l1 = relativeLuminance(foreground) + 0.05f
        val l2 = relativeLuminance(background) + 0.05f
        return max(l1, l2) / min(l1, l2)
    }

    fun rgbToHsl(color: Color): FloatArray {
        val r = color.red.coerceIn(0f, 1f)
        val g = color.green.coerceIn(0f, 1f)
        val b = color.blue.coerceIn(0f, 1f)
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val l = (maxC + minC) * 0.5f

        val s: Float
        val h: Float
        if (delta <= 1e-6f) {
            s = 0f
            h = 0f
        } else {
            s = (delta / (1f - abs(2f * l - 1f))).coerceIn(0f, 1f)
            val rawH = when (maxC) {
                r -> ((g - b) / delta) % 6f
                g -> (b - r) / delta + 2f
                else -> (r - g) / delta + 4f
            } * 60f
            h = ((rawH % 360f) + 360f) % 360f
        }
        return floatArrayOf(h, s, l)
    }

    fun hslToColor(hue: Float, saturation: Float, lightness: Float, alpha: Float = 1f): Color {
        val h = ((hue % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val l = lightness.coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c * 0.5f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(
            red = (r1 + m).coerceIn(0f, 1f),
            green = (g1 + m).coerceIn(0f, 1f),
            blue = (b1 + m).coerceIn(0f, 1f),
            alpha = alpha.coerceIn(0f, 1f)
        )
    }

    fun isGreyOrBlack(color: Color): Boolean {
        val maxC = max(color.red, max(color.green, color.blue))
        val minC = min(color.red, min(color.green, color.blue))
        val chroma = maxC - minC
        val hsl = rgbToHsl(color)
        return chroma < 0.06f || hsl[1] < 0.08f
    }

    /**
     * Adjusts extracted song accent for DARK Night Glass mode:
     * - If extracted color is grey/black, uses [vibrantSwatch] (if chromatic), else `DarkTokens.accent` (#B98CFF).
     * - Enforces saturation >= 0.45 and lightness adjusted for >= 3.0:1 contrast on `#060509`.
     */
    fun adjustDarkSongAccent(extracted: Color, vibrantSwatch: Color? = null): Color {
        val base = when {
            !isGreyOrBlack(extracted) -> extracted
            vibrantSwatch != null && !isGreyOrBlack(vibrantSwatch) -> vibrantSwatch
            else -> return DarkTokens.accent
        }
        val hsl = rgbToHsl(base)
        val h = hsl[0]
        val s = max(hsl[1], 0.45f)
        var l = hsl[2].coerceIn(0.05f, 0.96f)
        var candidate = hslToColor(h, s, l)
        var guard = 0
        while (contrastRatio(candidate, DarkTokens.canvas) < 3.0f && l < 0.96f && guard < 60) {
            l = (l + 0.02f).coerceAtMost(0.96f)
            candidate = hslToColor(h, s, l)
            guard++
        }
        return if (contrastRatio(candidate, DarkTokens.canvas) >= 3.0f) candidate else DarkTokens.accent
    }

    /** Derives a harmonious secondary glow stop from an adjusted song accent by shifting hue +24 deg. */
    fun adjustDarkSecondaryGlow(primaryAccent: Color, vibrantSwatch: Color? = null): Color {
        if (vibrantSwatch != null && !isGreyOrBlack(vibrantSwatch)) {
            return adjustDarkSongAccent(vibrantSwatch)
        }
        val hsl = rgbToHsl(primaryAccent)
        return hslToColor(
            hue = (hsl[0] + 26f) % 360f,
            saturation = max(hsl[1], 0.48f),
            lightness = hsl[2].coerceIn(0.55f, 0.78f)
        )
    }

    fun lightenColor(color: Color, fraction: Float): Color {
        val f = fraction.coerceIn(0f, 1f)
        return Color(
            red = (color.red + (1f - color.red) * f).coerceIn(0f, 1f),
            green = (color.green + (1f - color.green) * f).coerceIn(0f, 1f),
            blue = (color.blue + (1f - color.blue) * f).coerceIn(0f, 1f),
            alpha = color.alpha
        )
    }
}
