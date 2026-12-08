package com.example.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cylindrical OKLCH representation (Lightness L in 0..1, Chroma C >= 0, Hue hDeg in 0..360).
 */
@Immutable
data class OklchColor(
    val l: Float,
    val c: Float,
    val hDeg: Float
)

/**
 * Single exposed object holding all per-theme visual colors, blending modes, and opacity rules
 * for the Now Playing beat-visuals layer (orbit ring, frequency halo, encore rings, splash particles).
 */
@Immutable
data class BeatVisualThemeStyle(
    val isDark: Boolean,
    val primaryColor: Color,
    val secondaryColor: Color,
    val highlightColor: Color,
    val topGlowAtArtworkColor: Color,
    val haloAndRingBlendMode: BlendMode,
    val particleAndGlowBlendMode: BlendMode,
    val allowGlow: Boolean,
    val maxGlowAlpha: Float,
    val orbitTraceAlpha: Float,
    val haloMinAlpha: Float,
    val haloMaxAlpha: Float,
    val encoreRingSpawnMinAlpha: Float,
    val particleSpawnMinAlpha: Float,
    val particleMaxAlpha: Float,
    val particleMinSizeDp: Dp = 3.dp,
    val particleCrispEdges: Boolean
)

/**
 * OKLCH color math and per-theme visual color derivation for Now Playing beat visuals.
 */
object BeatVisualColorMath {

    const val MIN_DARK_LIGHTNESS = 0.74f
    const val MIN_DARK_CHROMA = 0.10f
    const val MAX_DARK_CHROMA = 0.20f
    const val NEUTRAL_CHROMA_CUTOFF = 0.04f
    const val MIN_CONTRAST_RATIO = 3.0f
    const val LIGHTNESS_STEP = 0.02f
    const val MIN_HUE_SEPARATION_DEG = 30f
    const val COOL_HUE_SHIFT_DEG = 40f
    const val VISUAL_COLOR_CROSSFADE_MS = 600

    private fun srgbChannelToLinear(c: Float): Double {
        val v = c.coerceIn(0f, 1f).toDouble()
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun linearChannelToSrgb(c: Double): Float {
        val v = c.coerceIn(0.0, 1.0)
        val srgb = if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1.0 / 2.4) - 0.055
        return srgb.toFloat().coerceIn(0f, 1f)
    }

    /**
     * Converts an sRGB [Color] to [OklchColor].
     */
    fun colorToOklch(color: Color): OklchColor {
        val lr = srgbChannelToLinear(color.red)
        val lg = srgbChannelToLinear(color.green)
        val lb = srgbChannelToLinear(color.blue)

        val l = 0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb
        val m = 0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb
        val s = 0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb

        val lRoot = cbrt(l)
        val mRoot = cbrt(m)
        val sRoot = cbrt(s)

        val okL = 0.2104542553 * lRoot + 0.7936177850 * mRoot - 0.0040720468 * sRoot
        val okA = 1.9779984951 * lRoot - 2.4285922050 * mRoot + 0.4505937099 * sRoot
        val okB = 0.0259040371 * lRoot + 0.7827717662 * mRoot - 0.8086757660 * sRoot

        val chroma = sqrt(okA * okA + okB * okB).toFloat()
        val hueDeg = if (chroma < 1e-5f) {
            0f
        } else {
            val deg = (atan2(okB, okA) * (180.0 / PI)).toFloat()
            ((deg % 360f) + 360f) % 360f
        }
        return OklchColor(
            l = okL.toFloat().coerceIn(0f, 1f),
            c = chroma.coerceAtLeast(0f),
            hDeg = hueDeg
        )
    }

    private fun oklchToLinearRgbUnclamped(l: Float, c: Float, hDeg: Float): DoubleArray {
        val hRad = hDeg.toDouble() * (PI / 180.0)
        val okL = l.toDouble()
        val okA = c.toDouble() * cos(hRad)
        val okB = c.toDouble() * sin(hRad)

        val lRoot = okL + 0.3963377774 * okA + 0.2158037573 * okB
        val mRoot = okL - 0.1055613458 * okA - 0.0638541728 * okB
        val sRoot = okL - 0.0894841775 * okA - 1.2914855480 * okB

        val lLin = lRoot * lRoot * lRoot
        val mLin = mRoot * mRoot * mRoot
        val sLin = sRoot * sRoot * sRoot

        val lr = +4.0767416621 * lLin - 3.3077115913 * mLin + 0.2309699292 * sLin
        val lg = -1.2684380046 * lLin + 2.6097574011 * mLin - 0.3413193965 * sLin
        val lb = -0.0041960863 * lLin - 0.7034186147 * mLin + 1.7076147010 * sLin
        return doubleArrayOf(lr, lg, lb)
    }

    private fun isInSrgbGamut(linearRgb: DoubleArray): Boolean =
        linearRgb[0] in 0.0..1.0 && linearRgb[1] in 0.0..1.0 && linearRgb[2] in 0.0..1.0

    /**
     * Converts OKLCH `(l, c, hDeg)` to an in-gamut sRGB [Color] while keeping chroma within
     * `[minChroma..maxChroma]` and lightness `>= minLightness` after sRGB conversion.
     */
    fun oklchToColorInGamut(
        l: Float,
        c: Float,
        hDeg: Float,
        minLightness: Float = MIN_DARK_LIGHTNESS,
        minChroma: Float = MIN_DARK_CHROMA,
        maxChroma: Float = MAX_DARK_CHROMA
    ): Color {
        val safeMinL = minLightness + 0.002f
        val safeMinC = minChroma + 0.003f
        val safeMaxC = maxChroma - 0.003f

        val targetL = max(l, safeMinL).coerceIn(0f, 0.96f)
        val desiredC = c.coerceIn(safeMinC, safeMaxC)
        val directLinear = oklchToLinearRgbUnclamped(targetL, desiredC, hDeg)
        if (isInSrgbGamut(directLinear)) {
            return Color(
                red = linearChannelToSrgb(directLinear[0]),
                green = linearChannelToSrgb(directLinear[1]),
                blue = linearChannelToSrgb(directLinear[2]),
                alpha = 1f
            )
        }

        // 1. Check if safeMinC fits in sRGB gamut at targetL; if so, binary-search largest C in [safeMinC, desiredC]
        val minChromaAtTargetL = oklchToLinearRgbUnclamped(targetL, safeMinC, hDeg)
        if (isInSrgbGamut(minChromaAtTargetL)) {
            var lowC = safeMinC
            var highC = desiredC
            var bestRgb = minChromaAtTargetL
            for (iter in 0 until 18) {
                val midC = (lowC + highC) * 0.5f
                val rgb = oklchToLinearRgbUnclamped(targetL, midC, hDeg)
                if (isInSrgbGamut(rgb)) {
                    bestRgb = rgb
                    lowC = midC
                } else {
                    highC = midC
                }
            }
            return Color(
                red = linearChannelToSrgb(bestRgb[0]),
                green = linearChannelToSrgb(bestRgb[1]),
                blue = linearChannelToSrgb(bestRgb[2]),
                alpha = 1f
            )
        }

        // 2. targetL is near the white cusp where C >= safeMinC exceeds sRGB [0, 1];
        // find the highest L in [safeMinL, targetL] that keeps safeMinC strictly in sRGB gamut.
        var lowL = safeMinL
        var highL = targetL
        var bestRgb = oklchToLinearRgbUnclamped(safeMinL, safeMinC, hDeg)
        for (iter in 0 until 18) {
            val midL = (lowL + highL) * 0.5f
            val rgb = oklchToLinearRgbUnclamped(midL, safeMinC, hDeg)
            if (isInSrgbGamut(rgb)) {
                bestRgb = rgb
                lowL = midL
            } else {
                highL = midL
            }
        }
        return Color(
            red = linearChannelToSrgb(bestRgb[0]),
            green = linearChannelToSrgb(bestRgb[1]),
            blue = linearChannelToSrgb(bestRgb[2]),
            alpha = 1f
        )
    }

    /**
     * Shortest circular angular distance in degrees `[0, 180]`.
     */
    fun hueDistanceDeg(hueA: Float, hueB: Float): Float {
        val diff = abs(hueA - hueB) % 360f
        return if (diff > 180f) 360f - diff else diff
    }

    /**
     * Computes the dark top-glow backdrop color at the vertical height of the artwork center (~28% from top),
     * matching [PulseBackdropRenderer.getOrRenderTopGlowBitmap]'s radial falloff over [DarkTokens.canvas].
     */
    fun computeTopGlowColorAtArtworkHeight(
        songAccent: Color,
        canvasColor: Color = DarkTokens.canvas,
        deepColor: Color = DarkTokens.glowDeep
    ): Color {
        val midStopPrimary = songAccent.copy(alpha = 0.24f).compositeOver(canvasColor)
        return deepColor.copy(alpha = 0.22f).compositeOver(midStopPrimary)
    }

    /**
     * Derives the per-song dark-mode "visual color" from [songAccent]:
     * 1. Converts [songAccent] to OKLCH.
     * 2. If original chroma < 0.04 (grey/black/white/neutral cover), uses the brand accent `#B98CFF` instead.
     * 3. Raises lightness to at least 0.74.
     * 4. Clamps chroma to 0.10–0.20.
     * 5. Ensures contrast is >= 3:1 against BOTH `#060509` and [topGlowAtArtworkColor]; if not,
     *    raises lightness in 0.02 steps until it passes.
     */
    fun deriveDarkVisualColor(
        songAccent: Color,
        topGlowAtArtworkColor: Color = computeTopGlowColorAtArtworkHeight(songAccent),
        canvasColor: Color = DarkTokens.canvas
    ): Color {
        val rawOklch = colorToOklch(songAccent)
        val isNeutral = rawOklch.c < NEUTRAL_CHROMA_CUTOFF
        val baseOklch = if (isNeutral) {
            colorToOklch(DarkTokens.accent)
        } else {
            rawOklch
        }

        val hue = baseOklch.hDeg
        val clampedChroma = baseOklch.c.coerceIn(MIN_DARK_CHROMA, MAX_DARK_CHROMA)
        var targetL = max(baseOklch.l, MIN_DARK_LIGHTNESS)

        var candidate = oklchToColorInGamut(
            l = targetL,
            c = clampedChroma,
            hDeg = hue,
            minLightness = MIN_DARK_LIGHTNESS,
            minChroma = MIN_DARK_CHROMA,
            maxChroma = MAX_DARK_CHROMA
        )

        var steps = 0
        while (steps < 20) {
            val verifiedOklch = colorToOklch(candidate)
            val contrastCanvas = NowPlayingColorMath.contrastRatio(candidate, canvasColor)
            val contrastGlow = NowPlayingColorMath.contrastRatio(candidate, topGlowAtArtworkColor)
            if (verifiedOklch.l >= MIN_DARK_LIGHTNESS &&
                contrastCanvas >= MIN_CONTRAST_RATIO &&
                contrastGlow >= MIN_CONTRAST_RATIO
            ) {
                break
            }
            targetL = (targetL + LIGHTNESS_STEP).coerceAtMost(0.95f)
            candidate = oklchToColorInGamut(
                l = targetL,
                c = clampedChroma,
                hDeg = hue,
                minLightness = MIN_DARK_LIGHTNESS,
                minChroma = MIN_DARK_CHROMA,
                maxChroma = MAX_DARK_CHROMA
            )
            steps++
        }
        return candidate
    }

    /**
     * Derives the second dark-mode visual color from `accentCool` (`#A9C8FF`), adjusted the same way
     * as the primary visual color and kept `>= 30°` apart in hue from [primaryVisualColor]
     * (if closer, shifts `accentCool`'s hue by `+40°`).
     */
    fun deriveDarkSecondaryVisualColor(
        primaryVisualColor: Color,
        topGlowAtArtworkColor: Color,
        baseAccentCool: Color = DarkTokens.accentCool,
        canvasColor: Color = DarkTokens.canvas
    ): Color {
        val primaryOklch = colorToOklch(primaryVisualColor)
        val coolOklch = colorToOklch(baseAccentCool)

        var coolHue = coolOklch.hDeg
        if (hueDistanceDeg(coolHue, primaryOklch.hDeg) < MIN_HUE_SEPARATION_DEG) {
            coolHue = (coolHue + COOL_HUE_SHIFT_DEG) % 360f
        }

        val targetChroma = coolOklch.c.coerceIn(MIN_DARK_CHROMA, MAX_DARK_CHROMA)
        var targetL = max(coolOklch.l, MIN_DARK_LIGHTNESS)

        var candidate = oklchToColorInGamut(
            l = targetL,
            c = targetChroma,
            hDeg = coolHue,
            minLightness = MIN_DARK_LIGHTNESS,
            minChroma = MIN_DARK_CHROMA,
            maxChroma = MAX_DARK_CHROMA
        )

        var steps = 0
        while (steps < 20) {
            val verifiedOklch = colorToOklch(candidate)
            val contrastCanvas = NowPlayingColorMath.contrastRatio(candidate, canvasColor)
            val contrastGlow = NowPlayingColorMath.contrastRatio(candidate, topGlowAtArtworkColor)
            if (verifiedOklch.l >= MIN_DARK_LIGHTNESS &&
                contrastCanvas >= MIN_CONTRAST_RATIO &&
                contrastGlow >= MIN_CONTRAST_RATIO
            ) {
                break
            }
            targetL = (targetL + LIGHTNESS_STEP).coerceAtMost(0.95f)
            candidate = oklchToColorInGamut(
                l = targetL,
                c = targetChroma,
                hDeg = coolHue,
                minLightness = MIN_DARK_LIGHTNESS,
                minChroma = MIN_DARK_CHROMA,
                maxChroma = MAX_DARK_CHROMA
            )
            steps++
        }
        return candidate
    }

    /**
     * Builds the complete [BeatVisualThemeStyle] for either LIGHT ("Paper", monochrome ink `#121212`)
     * or DARK ("Night Glass", OKLCH-adjusted song visual color + `accentCool` + `#F5F3FA` highlights).
     */
    fun resolveThemeStyle(
        isDark: Boolean,
        songAccent: Color,
        topGlowAtArtworkColor: Color = computeTopGlowColorAtArtworkHeight(songAccent)
    ): BeatVisualThemeStyle {
        return if (!isDark) {
            BeatVisualThemeStyle(
                isDark = false,
                primaryColor = LightTokens.ink,
                secondaryColor = LightTokens.ink,
                highlightColor = LightTokens.ink,
                topGlowAtArtworkColor = LightTokens.canvas,
                haloAndRingBlendMode = BlendMode.SrcOver,
                particleAndGlowBlendMode = BlendMode.SrcOver,
                allowGlow = false,
                maxGlowAlpha = 0f,
                orbitTraceAlpha = 0.30f,
                haloMinAlpha = 0.22f,
                haloMaxAlpha = 0.45f,
                encoreRingSpawnMinAlpha = 0.30f,
                particleSpawnMinAlpha = 0.30f,
                particleMaxAlpha = 0.50f,
                particleMinSizeDp = 3.dp,
                particleCrispEdges = true
            )
        } else {
            val primaryVisual = deriveDarkVisualColor(
                songAccent = songAccent,
                topGlowAtArtworkColor = topGlowAtArtworkColor,
                canvasColor = DarkTokens.canvas
            )
            val secondaryVisual = deriveDarkSecondaryVisualColor(
                primaryVisualColor = primaryVisual,
                topGlowAtArtworkColor = topGlowAtArtworkColor,
                baseAccentCool = DarkTokens.accentCool,
                canvasColor = DarkTokens.canvas
            )
            BeatVisualThemeStyle(
                isDark = true,
                primaryColor = primaryVisual,
                secondaryColor = secondaryVisual,
                highlightColor = DarkTokens.textPrimary,
                topGlowAtArtworkColor = topGlowAtArtworkColor,
                haloAndRingBlendMode = BlendMode.SrcOver,
                particleAndGlowBlendMode = BlendMode.Plus,
                allowGlow = true,
                maxGlowAlpha = 0.35f,
                orbitTraceAlpha = 1.0f,
                haloMinAlpha = 0.40f,
                haloMaxAlpha = 0.85f,
                encoreRingSpawnMinAlpha = 0.45f,
                particleSpawnMinAlpha = 0.55f,
                particleMaxAlpha = 0.90f,
                particleMinSizeDp = 3.dp,
                particleCrispEdges = false
            )
        }
    }
}

/**
 * Remembers and crossfades the per-song [BeatVisualThemeStyle] over 600ms on track/accent change.
 * Reading `.value` inside a `drawWithCache` `onDrawBehind` lambda avoids per-frame recomposition.
 */
@Composable
fun rememberAnimatedBeatVisualThemeStyle(
    isDark: Boolean,
    rawSongAccent: Color,
    reducedMotion: Boolean
): State<BeatVisualThemeStyle> {
    val targetStyle = remember(isDark, rawSongAccent) {
        BeatVisualColorMath.resolveThemeStyle(
            isDark = isDark,
            songAccent = rawSongAccent
        )
    }
    val durationMs = if (reducedMotion) MotionTokens.ReducedFade else BeatVisualColorMath.VISUAL_COLOR_CROSSFADE_MS

    val animatedPrimary by animateColorAsState(
        targetValue = targetStyle.primaryColor,
        animationSpec = tween(durationMillis = durationMs),
        label = "beat_visual_primary_color"
    )
    val animatedSecondary by animateColorAsState(
        targetValue = targetStyle.secondaryColor,
        animationSpec = tween(durationMillis = durationMs),
        label = "beat_visual_secondary_color"
    )
    val animatedHighlight by animateColorAsState(
        targetValue = targetStyle.highlightColor,
        animationSpec = tween(durationMillis = durationMs),
        label = "beat_visual_highlight_color"
    )

    return remember(targetStyle) {
        derivedStateOf {
            targetStyle.copy(
                primaryColor = if (isDark) animatedPrimary else LightTokens.ink,
                secondaryColor = if (isDark) animatedSecondary else LightTokens.ink,
                highlightColor = if (isDark) animatedHighlight else LightTokens.ink
            )
        }
    }
}
