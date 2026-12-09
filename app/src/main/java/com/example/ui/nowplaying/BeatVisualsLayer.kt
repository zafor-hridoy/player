package com.example.ui.nowplaying

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.local.BeatVisualsMode
import com.example.data.media.BeatEvent
import com.example.data.media.BeatType
import com.example.data.media.NowPlayingAudioSync
import com.example.ui.theme.BeatVisualThemeStyle
import com.example.ui.theme.DarkTokens
import com.example.ui.theme.LightTokens
import com.example.ui.theme.NowPlayingColorMath
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

const val ORBIT_TRACK_STROKE_DP = 1.5f
const val ORBIT_TRACE_STROKE_DP = 2.5f
const val ORBIT_DARK_GLOW_STROKE_DP = 8.0f
const val ORBIT_DARK_GLOW_ALPHA = 0.20f
const val ORBIT_DOT_DIAMETER_DP = 10.0f
const val ORBIT_COMET_TAIL_FRACTION = 0.08f
const val ORBIT_TRACE_LIGHT_NORMAL_ALPHA = 0.75f
const val ORBIT_TRACE_DARK_NORMAL_ALPHA = 0.70f
const val ORBIT_TRACE_NORMAL_ALPHA = ORBIT_TRACE_LIGHT_NORMAL_ALPHA
const val ORBIT_TRACE_DOT_ALPHA = 1.0f
const val ORBIT_DARK_MIN_CONTRAST_RATIO = 3.0f
const val ORBIT_COMET_STEPS = 8
const val ORBIT_BASS_PULSE_DURATION_MS = 280
const val ORBIT_PAUSE_BREATH_LOOP_MS = 1800
const val ORBIT_SCRUB_RELEASE_MS = 200
const val ORBIT_TRACK_REWIND_MS = 450
const val MIN_ORBIT_REBUILD_INTERVAL_NS = 33_333_333L // max 30 rebuilds per second
private const val DEPTH_CHANGE_EPSILON = 0.0002f
private const val COOKIE_RING_STEPS = 144

// Frequency Halo constants
const val HALO_BAR_COUNT = 64
const val HALO_SPECTRUM_BAND_COUNT = 16
const val HALO_START_OFFSET_DP = 10.0f
const val HALO_MIN_BAR_LENGTH_DP = 2.0f
const val HALO_DYNAMIC_BAR_LENGTH_DP = 22.0f
const val HALO_MAX_BAR_LENGTH_DP = HALO_MIN_BAR_LENGTH_DP + HALO_DYNAMIC_BAR_LENGTH_DP // 24dp
const val HALO_STROKE_WIDTH_DP = 3.0f
const val HALO_COUNTER_ROTATION_PERIOD_SEC = 60.0f
const val HALO_COUNTER_ROTATION_DEG_PER_SEC = -6.0f // one counter-turn per 60s against artwork spin
const val HALO_PAUSE_EASE_DOWN_MS = 500
const val HALO_PLAY_GROW_BACK_MS = 400
const val HALO_LIGHT_MIN_ALPHA = 0.22f
const val HALO_LIGHT_ALPHA_RANGE = 0.23f // 0.22 + 0.23 * value -> [0.22, 0.45]
const val HALO_DARK_MIN_ALPHA = 0.40f
const val HALO_DARK_ALPHA_RANGE = 0.40f // 0.40 + 0.40 * value -> [0.40, 0.80]

// Encore Rings constants
const val ENCORE_RING_MIN_BASS_STRENGTH = 0.6f
const val ENCORE_RING_MAX_CONCURRENT = 3
const val ENCORE_RING_DURATION_MS = 900.0f
const val ENCORE_RING_START_SCALE = 1.0f
const val ENCORE_RING_END_SCALE = 1.55f
const val ENCORE_RING_START_STROKE_DP = 2.0f
const val ENCORE_RING_END_STROKE_DP = 0.5f
const val ENCORE_RING_LIGHT_MIN_SPAWN_ALPHA = 0.30f
const val ENCORE_RING_LIGHT_MAX_SPAWN_ALPHA = 0.40f
const val ENCORE_RING_DARK_MIN_SPAWN_ALPHA = 0.45f
const val ENCORE_RING_DARK_MAX_SPAWN_ALPHA = 0.55f

// Splash Particles constants
const val SPLASH_PARTICLE_POOL_CAPACITY = 96
const val PARTICLE_TYPE_BASS_CIRCLE = 0f
const val PARTICLE_TYPE_MID_ROUNDED_SQUARE = 1f
const val PARTICLE_TYPE_HIGH_DOT = 2f
const val PARTICLE_TYPE_HIGH_MINI_COOKIE = 3f
const val PARTICLE_MIN_OUTWARD_SPEED_DP_PER_SEC = 60.0f
const val PARTICLE_MAX_OUTWARD_SPEED_DP_PER_SEC = 160.0f
const val PARTICLE_DRAG_PER_SEC = 2.5f
const val PARTICLE_MIN_LIFETIME_MS = 700.0f
const val PARTICLE_MAX_LIFETIME_MS = 1100.0f
const val PARTICLE_END_SIZE_FRACTION = 0.40f // shrinks to 40% over life
const val PARTICLE_LIGHT_MIN_SPAWN_ALPHA = 0.30f
const val PARTICLE_LIGHT_MAX_SPAWN_ALPHA = 0.50f
const val PARTICLE_DARK_MIN_SPAWN_ALPHA = 0.55f
const val PARTICLE_DARK_MAX_SPAWN_ALPHA = 0.85f
const val PARTICLE_LIGHT_MIN_SIZE_DP = 3.0f
const val PARTICLE_MID_CORNER_RADIUS_DP = 2.0f
const val PARTICLE_EDGE_FADE_MARGIN_DP = 24.0f
const val PARTICLE_FRAME_BUDGET_NS = 2_000_000L // < 2ms per frame budget
const val PARTICLE_LATE_LIFE_SKIP_THRESHOLD = 0.80f // skip physics past 80% life when over budget
const val BEAT_VISUALS_MODE_FADE_MS = 200

private val OrbitEmphasizedEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

/**
 * Extension on Compose [PathMeasure] matching `PathMeasure.getPosTan(distance, pos, tan)`
 * using pre-allocated [pos] and [tan] `FloatArray(2)` buffers with zero per-frame allocations.
 */
fun PathMeasure.getPosTan(
    distance: Float,
    pos: FloatArray?,
    tan: FloatArray?
): Boolean {
    val total = length
    if (total <= 0f) return false
    val clamped = distance.coerceIn(0f, total)
    if (pos != null && pos.size >= 2) {
        val p = getPosition(clamped)
        pos[0] = p.x
        pos[1] = p.y
    }
    if (tan != null && tan.size >= 2) {
        val t = getTangent(clamped)
        tan[0] = t.x
        tan[1] = t.y
    }
    return true
}

/**
 * Resolved per-theme colors for the Orbit Progress ring.
 * - Light: track = outline, trace = ink (normal opacity 0.75, ramping to 1.0 at dot), dot = ink, no glows, no accent color.
 * - Dark: track = glassBorder, trace = visual color (normal opacity 0.70 with >= 3:1 contrast against canvas, ramping to 1.0 at dot, + 8dp 20% glow), dot = textPrimary (+ additive visual-color glow).
 */
@Immutable
data class OrbitRingResolvedColors(
    val trackColor: Color,
    val traceColor: Color,
    val traceGlowColor: Color?,
    val dotColor: Color,
    val dotGlowColor: Color?,
    val dotGlowBlendMode: BlendMode,
    val normalTraceAlpha: Float = ORBIT_TRACE_LIGHT_NORMAL_ALPHA
)

/**
 * Resolves the normal played-trace opacity for [style]:
 * - Light: `0.75f`
 * - Dark: `0.70f`, raised if necessary so the trace composited at that opacity over [canvasColor]
 *   maintains `>= 3:1` contrast against [canvasColor].
 */
fun resolveOrbitTraceNormalAlpha(
    style: BeatVisualThemeStyle,
    canvasColor: Color = DarkTokens.canvas
): Float {
    if (!style.isDark) return ORBIT_TRACE_LIGHT_NORMAL_ALPHA
    var alpha = ORBIT_TRACE_DARK_NORMAL_ALPHA
    while (alpha < ORBIT_TRACE_DOT_ALPHA) {
        val composited = style.primaryColor.copy(alpha = alpha).compositeOver(canvasColor)
        if (NowPlayingColorMath.contrastRatio(composited, canvasColor) >= ORBIT_DARK_MIN_CONTRAST_RATIO) {
            break
        }
        alpha = (alpha + 0.01f).coerceAtMost(ORBIT_TRACE_DOT_ALPHA)
    }
    return alpha
}

fun resolveOrbitRingColors(style: BeatVisualThemeStyle): OrbitRingResolvedColors {
    val normalAlpha = resolveOrbitTraceNormalAlpha(style)
    return if (!style.isDark) {
        OrbitRingResolvedColors(
            trackColor = LightTokens.outline,
            traceColor = LightTokens.ink,
            traceGlowColor = null,
            dotColor = LightTokens.ink,
            dotGlowColor = null,
            dotGlowBlendMode = BlendMode.SrcOver,
            normalTraceAlpha = normalAlpha
        )
    } else {
        OrbitRingResolvedColors(
            trackColor = DarkTokens.glassBorder,
            traceColor = style.primaryColor,
            traceGlowColor = if (style.allowGlow) style.primaryColor else null,
            dotColor = DarkTokens.textPrimary,
            dotGlowColor = if (style.allowGlow) style.primaryColor else null,
            dotGlowBlendMode = BlendMode.Plus,
            normalTraceAlpha = normalAlpha
        )
    }
}

/**
 * Resolved per-theme colors for the Frequency Halo and Encore Rings.
 * - Light mode: ink only, SrcOver.
 * - Dark mode: halo gradient from visual color to accentCool (SrcOver); encore rings use visual color (SrcOver).
 */
@Immutable
data class HaloAndEncoreResolvedColors(
    val haloInnerColor: Color,
    val haloOuterColor: Color,
    val encoreRingColor: Color,
    val blendMode: BlendMode
)

fun resolveHaloAndEncoreColors(style: BeatVisualThemeStyle): HaloAndEncoreResolvedColors {
    return if (!style.isDark) {
        HaloAndEncoreResolvedColors(
            haloInnerColor = LightTokens.ink,
            haloOuterColor = LightTokens.ink,
            encoreRingColor = LightTokens.ink,
            blendMode = BlendMode.SrcOver
        )
    } else {
        HaloAndEncoreResolvedColors(
            haloInnerColor = style.primaryColor,
            haloOuterColor = style.secondaryColor,
            encoreRingColor = style.primaryColor,
            blendMode = BlendMode.SrcOver
        )
    }
}

/**
 * Resolved per-theme color & blendMode for a Splash Particle with [colorIndex] (`0`, `1`, or `2`).
 * - Light mode: `LightTokens.ink`, `BlendMode.SrcOver`.
 * - Dark mode: `0 -> visual color`, `1 -> accentCool`, `2 -> textPrimary`, `BlendMode.Plus`.
 */
fun resolveSplashParticleColor(
    style: BeatVisualThemeStyle,
    colorIndex: Int
): Color {
    if (!style.isDark) return LightTokens.ink
    return when (((colorIndex % 3) + 3) % 3) {
        0 -> style.primaryColor
        1 -> style.secondaryColor
        else -> style.highlightColor
    }
}

fun resolveSplashParticleBlendMode(style: BeatVisualThemeStyle): BlendMode =
    if (!style.isDark) BlendMode.SrcOver else BlendMode.Plus

/**
 * Computes the opacity of sub-segment [stepIndex] (`0 until stepCount`) along the last 8% comet tail,
 * ramping from [normalAlpha] at the tail start (`stepIndex = 0`) up to [dotAlpha] (`1.0f` at the dot, `stepIndex = stepCount - 1`).
 */
fun computeCometTailSliceAlpha(
    stepIndex: Int,
    stepCount: Int = ORBIT_COMET_STEPS,
    normalAlpha: Float = ORBIT_TRACE_NORMAL_ALPHA,
    dotAlpha: Float = ORBIT_TRACE_DOT_ALPHA
): Float {
    if (stepCount <= 1) return dotAlpha
    val t = (stepIndex.toFloat() / (stepCount - 1).toFloat()).coerceIn(0f, 1f)
    return (normalAlpha + (dotAlpha - normalAlpha) * t).coerceIn(0f, 1f)
}

fun computeCometTailSliceAlpha(
    stepIndex: Int,
    stepCount: Int = ORBIT_COMET_STEPS,
    isDark: Boolean
): Float = computeCometTailSliceAlpha(
    stepIndex = stepIndex,
    stepCount = stepCount,
    normalAlpha = if (isDark) ORBIT_TRACE_DARK_NORMAL_ALPHA else ORBIT_TRACE_LIGHT_NORMAL_ALPHA,
    dotAlpha = ORBIT_TRACE_DOT_ALPHA
)

/**
 * Bass beat pulse scale: `1.0 -> 1.5 -> 1.0` over `280ms` (`1.0` when [reducedMotion] is true).
 */
fun computeBassBeatPulseScale(
    elapsedSinceBassBeatMs: Float,
    reducedMotion: Boolean
): Float {
    if (reducedMotion || elapsedSinceBassBeatMs < 0f || elapsedSinceBassBeatMs >= ORBIT_BASS_PULSE_DURATION_MS) {
        return 1.0f
    }
    val phase = (elapsedSinceBassBeatMs / ORBIT_BASS_PULSE_DURATION_MS.toFloat()).coerceIn(0f, 1f)
    return 1.0f + 0.5f * sin(PI.toFloat() * phase)
}

/**
 * Paused breathing scale: `1.0 <-> 1.12` over a `1.8s` (`1800ms`) loop (`1.0` when playing or [reducedMotion] is true).
 */
fun computePausedBreathingScale(
    elapsedMs: Float,
    isPlaying: Boolean,
    reducedMotion: Boolean
): Float {
    if (isPlaying || reducedMotion) return 1.0f
    val phase = ((elapsedMs % ORBIT_PAUSE_BREATH_LOOP_MS) / ORBIT_PAUSE_BREATH_LOOP_MS.toFloat()).coerceIn(0f, 1f)
    return 1.0f + 0.12f * (0.5f - 0.5f * cos((2.0 * PI * phase).toFloat()))
}

/**
 * Base angle (in radians) for halo bar [barIndex] (`0 until barCount`).
 * Bar 0 is at the bottom (6 o'clock, `+PI / 2`), and bar `barCount / 2` (32) is at the top (12 o'clock, `3 * PI / 2`).
 */
fun haloBarBaseAngleRad(
    barIndex: Int,
    barCount: Int = HALO_BAR_COUNT
): Float {
    if (barCount <= 0) return (PI / 2.0).toFloat()
    val norm = ((barIndex % barCount) + barCount) % barCount
    return (PI / 2.0 + 2.0 * PI * (norm.toDouble() / barCount.toDouble())).toFloat()
}

/**
 * Band mapping for the 64-bar Frequency Halo:
 * Mirrors the 16 spectrum bands around the circle (bass band 0 at the bottom `barIndex = 0`,
 * rising to the highs band 15 at the top `barIndex = 32`, mirrored left/right), linearly
 * interpolating between neighboring bands so the shape is smooth.
 */
fun sampleMirroredHaloBandValue(
    bands: FloatArray,
    barIndex: Int,
    barCount: Int = HALO_BAR_COUNT
): Float {
    if (bands.isEmpty() || barCount <= 0) return 0f
    val halfCount = (barCount / 2).coerceAtLeast(1)
    val normIndex = ((barIndex % barCount) + barCount) % barCount
    val mirroredStep = if (normIndex <= halfCount) normIndex else (barCount - normIndex)
    val lastBandIndex = (bands.size - 1).coerceAtLeast(0)
    if (lastBandIndex == 0) return bands[0].coerceIn(0f, 1f)

    val bandPos = (mirroredStep.toFloat() / halfCount.toFloat()) * lastBandIndex.toFloat()
    val idx0 = bandPos.toInt().coerceIn(0, lastBandIndex)
    val idx1 = (idx0 + 1).coerceAtMost(lastBandIndex)
    val frac = (bandPos - idx0.toFloat()).coerceIn(0f, 1f)
    val v0 = bands[idx0].coerceIn(0f, 1f)
    val v1 = bands[idx1].coerceIn(0f, 1f)
    return (v0 + (v1 - v0) * frac).coerceIn(0f, 1f)
}

/**
 * Fills [outValues] (size 64) with the mirrored and linearly interpolated band values in `[0f, 1f]`.
 */
fun computeHaloBarBandValues(
    bands: FloatArray,
    outValues: FloatArray = FloatArray(HALO_BAR_COUNT)
): FloatArray {
    val count = outValues.size
    for (i in 0 until count) {
        outValues[i] = sampleMirroredHaloBandValue(bands, i, count)
    }
    return outValues
}

/**
 * Computes the Frequency Halo bar opacity for an [effectiveValue] in `[0f, 1f]`:
 * - Light mode: `0.22 + 0.23 * value` (`0.22..0.45`)
 * - Dark mode: `0.40 + 0.40 * value` (`0.40..0.80`)
 */
fun computeHaloBarAlpha(
    effectiveValue: Float,
    isDark: Boolean
): Float {
    val v = effectiveValue.coerceIn(0f, 1f)
    return if (!isDark) {
        (HALO_LIGHT_MIN_ALPHA + HALO_LIGHT_ALPHA_RANGE * v).coerceIn(HALO_LIGHT_MIN_ALPHA, 0.45f)
    } else {
        (HALO_DARK_MIN_ALPHA + HALO_DARK_ALPHA_RANGE * v).coerceIn(HALO_DARK_MIN_ALPHA, 0.80f)
    }
}

/**
 * Computes the Frequency Halo bar length in pixels given [effectiveValue] (`bandValue * activeFactor`):
 * `minBarLengthPx + dynamicBarLengthPx * effectiveValue` (nominally `2dp + 22dp * effectiveValue`).
 */
fun computeHaloBarLengthPx(
    effectiveValue: Float,
    minBarLengthPx: Float,
    dynamicBarLengthPx: Float
): Float {
    val v = effectiveValue.coerceIn(0f, 1f)
    return minBarLengthPx + dynamicBarLengthPx * v
}

/**
 * Sizing metrics for the Frequency Halo, shrunk proportionally on narrow screens so the halo's
 * outer extent never exceeds `(screenWidth / 2 - 8dp)`.
 */
@Immutable
data class HaloSizingMetrics(
    val startOffsetPx: Float,
    val minBarLengthPx: Float,
    val dynamicBarLengthPx: Float,
    val maxBarLengthPx: Float,
    val strokeWidthPx: Float,
    val radialScale: Float,
    val maxOuterRadiusPx: Float
)

/**
 * Computes [HaloSizingMetrics] using [BeatVisualSizing] so that the halo never exceeds
 * `(screenWidth / 2 - 8dp)`; on narrow screens the start offset (`10dp`) and max bar length (`24dp`)
 * shrink together by the same proportional factor.
 */
fun computeHaloSizing(
    ringRadiusPx: Float,
    nominalStartOffsetPx: Float,
    nominalMinBarLengthPx: Float,
    nominalDynamicBarLengthPx: Float,
    strokeWidthPx: Float,
    screenWidthPx: Float,
    edgeMarginPx: Float
): HaloSizingMetrics {
    val maxAllowedOuterPx = BeatVisualSizing.maxAllowedOuterRadiusPx(
        screenWidthPx = screenWidthPx,
        edgeMarginPx = edgeMarginPx
    )
    val halfStrokePx = strokeWidthPx * 0.5f
    val nominalMaxBarLenPx = nominalMinBarLengthPx + nominalDynamicBarLengthPx
    val nominalSpanPx = nominalStartOffsetPx + nominalMaxBarLenPx
    val availableSpanPx = (maxAllowedOuterPx - ringRadiusPx - halfStrokePx).coerceAtLeast(0f)

    val radialScale = if (nominalSpanPx > 0f && nominalSpanPx > availableSpanPx) {
        (availableSpanPx / nominalSpanPx).coerceIn(0f, 1f)
    } else {
        1.0f
    }

    val startOffsetPx = nominalStartOffsetPx * radialScale
    val minBarLengthPx = nominalMinBarLengthPx * radialScale
    val dynamicBarLengthPx = nominalDynamicBarLengthPx * radialScale
    val maxBarLengthPx = minBarLengthPx + dynamicBarLengthPx
    val maxOuterPx = ringRadiusPx + startOffsetPx + maxBarLengthPx + halfStrokePx

    return HaloSizingMetrics(
        startOffsetPx = startOffsetPx,
        minBarLengthPx = minBarLengthPx,
        dynamicBarLengthPx = dynamicBarLengthPx,
        maxBarLengthPx = maxBarLengthPx,
        strokeWidthPx = strokeWidthPx,
        radialScale = radialScale,
        maxOuterRadiusPx = maxOuterPx
    )
}

/**
 * Computes the spawn opacity for an Encore Ring triggered by a bass beat with [strength] (`>= 0.6f`):
 * - Light mode: `0.30..0.40`, scaled by strength.
 * - Dark mode: `0.45..0.55`, scaled by strength.
 */
fun computeEncoreRingSpawnAlpha(
    strength: Float,
    isDark: Boolean
): Float {
    val norm = ((strength.coerceIn(ENCORE_RING_MIN_BASS_STRENGTH, 1.0f) - ENCORE_RING_MIN_BASS_STRENGTH) /
        (1.0f - ENCORE_RING_MIN_BASS_STRENGTH)).coerceIn(0f, 1f)
    return if (!isDark) {
        (ENCORE_RING_LIGHT_MIN_SPAWN_ALPHA +
            (ENCORE_RING_LIGHT_MAX_SPAWN_ALPHA - ENCORE_RING_LIGHT_MIN_SPAWN_ALPHA) * norm)
            .coerceIn(ENCORE_RING_LIGHT_MIN_SPAWN_ALPHA, ENCORE_RING_LIGHT_MAX_SPAWN_ALPHA)
    } else {
        (ENCORE_RING_DARK_MIN_SPAWN_ALPHA +
            (ENCORE_RING_DARK_MAX_SPAWN_ALPHA - ENCORE_RING_DARK_MIN_SPAWN_ALPHA) * norm)
            .coerceIn(ENCORE_RING_DARK_MIN_SPAWN_ALPHA, ENCORE_RING_DARK_MAX_SPAWN_ALPHA)
    }
}

/**
 * Computes early edge-fade multiplier in `[0f, 1f]` as an expanding Encore Ring approaches the
 * Canvas edges or the maximum unclipped radius `(screenWidth / 2 - 8dp)`, fading smoothly to `0f`
 * before clipping can occur.
 */
fun computeEncoreRingEdgeFadeFactor(
    currentRadiusPx: Float,
    spawnRadiusPx: Float,
    center: Offset,
    canvasWidthPx: Float,
    canvasHeightPx: Float,
    maxAllowedOuterRadiusPx: Float
): Float {
    val distLeft = center.x
    val distRight = canvasWidthPx - center.x
    val distTop = center.y
    val distBottom = canvasHeightPx - center.y
    val nearestCanvasEdgePx = min(min(distLeft, distRight), min(distTop, distBottom)).coerceAtLeast(1f)
    val hardEdgeLimitPx = min(nearestCanvasEdgePx, maxAllowedOuterRadiusPx).coerceAtLeast(1f)

    if (currentRadiusPx >= hardEdgeLimitPx) return 0f

    val totalExpandRoomPx = (hardEdgeLimitPx - spawnRadiusPx).coerceAtLeast(1f)
    val fadeZoneWidthPx = max(16f, totalExpandRoomPx * 0.35f)
    val fadeStartRadiusPx = max(spawnRadiusPx, hardEdgeLimitPx - fadeZoneWidthPx)

    if (currentRadiusPx <= fadeStartRadiusPx) return 1f
    val denom = (hardEdgeLimitPx - fadeStartRadiusPx).coerceAtLeast(1e-3f)
    return ((hardEdgeLimitPx - currentRadiusPx) / denom).coerceIn(0f, 1f)
}

/**
 * Represents a single active Encore Ring spawned on a bass beat (`strength >= 0.6`).
 */
@Stable
data class EncoreRingInstance(
    val id: Long,
    val spawnStrength: Float,
    val spawnDepthFraction: Float,
    val spawnSpinAngleRad: Float,
    var elapsedMs: Float = 0f
) {
    val linearProgress: Float
        get() = (elapsedMs / ENCORE_RING_DURATION_MS).coerceIn(0f, 1f)

    val easedProgress: Float
        get() = FastOutSlowInEasing.transform(linearProgress).coerceIn(0f, 1f)

    val currentScale: Float
        get() = ENCORE_RING_START_SCALE + (ENCORE_RING_END_SCALE - ENCORE_RING_START_SCALE) * easedProgress

    val currentStrokeDp: Float
        get() = ENCORE_RING_START_STROKE_DP + (ENCORE_RING_END_STROKE_DP - ENCORE_RING_START_STROKE_DP) * easedProgress

    fun currentAlpha(
        isDark: Boolean,
        edgeFadeFactor: Float = 1f
    ): Float {
        val spawnAlpha = computeEncoreRingSpawnAlpha(spawnStrength, isDark)
        val lifecycleAlpha = spawnAlpha * (1f - easedProgress)
        return (lifecycleAlpha * edgeFadeFactor.coerceIn(0f, 1f)).coerceIn(0f, 1f)
    }
}

/**
 * Pool managing up to [ENCORE_RING_MAX_CONCURRENT] (3) active Encore Rings.
 */
@Stable
class EncoreRingPool {
    private val rings = ArrayList<EncoreRingInstance>(ENCORE_RING_MAX_CONCURRENT + 1)
    private var nextId: Long = 1L

    val activeRings: List<EncoreRingInstance>
        get() = rings

    val size: Int
        get() = rings.size

    fun hasActiveRings(): Boolean = rings.isNotEmpty()

    fun clear() {
        rings.clear()
    }

    fun trySpawnOnBeat(
        beat: BeatEvent?,
        isPlaying: Boolean,
        isScrubbing: Boolean,
        isScreenVisible: Boolean,
        reducedMotion: Boolean = false,
        depthFraction: Float,
        spinAngleRad: Float
    ): EncoreRingInstance? {
        if (beat == null) return null
        if (!isPlaying || isScrubbing || !isScreenVisible || reducedMotion) return null
        if (beat.type != BeatType.BASS || beat.strength < ENCORE_RING_MIN_BASS_STRENGTH) return null

        while (rings.size >= ENCORE_RING_MAX_CONCURRENT) {
            rings.removeAt(0) // drop the oldest
        }

        val spawned = EncoreRingInstance(
            id = nextId++,
            spawnStrength = beat.strength.coerceIn(ENCORE_RING_MIN_BASS_STRENGTH, 1.0f),
            spawnDepthFraction = depthFraction.coerceIn(0f, 0.25f),
            spawnSpinAngleRad = spinAngleRad,
            elapsedMs = 0f
        )
        rings.add(spawned)
        return spawned
    }

    fun advance(dtMs: Float) {
        if (dtMs <= 0f || rings.isEmpty()) return
        var i = 0
        while (i < rings.size) {
            val ring = rings[i]
            ring.elapsedMs += dtMs
            if (ring.elapsedMs >= ENCORE_RING_DURATION_MS) {
                rings.removeAt(i)
            } else {
                i++
            }
        }
    }
}

/**
 * Computes how many Splash Particles to emit on a beat:
 * - Bass: `4 + round(6 * strength)` (`4..10`)
 * - Mid: `3`
 * - High: `2`
 */
fun computeBeatParticleSpawnCount(
    beatType: BeatType,
    strength: Float
): Int {
    return when (beatType) {
        BeatType.BASS -> (4 + (6f * strength.coerceIn(0f, 1f)).roundToInt()).coerceIn(4, 10)
        BeatType.MID -> 3
        BeatType.HIGH -> 2
    }
}

/**
 * Computes Splash Particle spawn opacity from a random factor [alphaRand] in `[0f, 1f]`:
 * - Light mode: `0.30..0.50`
 * - Dark mode: `0.55..0.85`
 */
fun computeSplashParticleSpawnAlpha(
    alphaRand: Float,
    isDark: Boolean
): Float {
    val r = alphaRand.coerceIn(0f, 1f)
    return if (!isDark) {
        (PARTICLE_LIGHT_MIN_SPAWN_ALPHA +
            (PARTICLE_LIGHT_MAX_SPAWN_ALPHA - PARTICLE_LIGHT_MIN_SPAWN_ALPHA) * r)
            .coerceIn(PARTICLE_LIGHT_MIN_SPAWN_ALPHA, PARTICLE_LIGHT_MAX_SPAWN_ALPHA)
    } else {
        (PARTICLE_DARK_MIN_SPAWN_ALPHA +
            (PARTICLE_DARK_MAX_SPAWN_ALPHA - PARTICLE_DARK_MIN_SPAWN_ALPHA) * r)
            .coerceIn(PARTICLE_DARK_MIN_SPAWN_ALPHA, PARTICLE_DARK_MAX_SPAWN_ALPHA)
    }
}

/**
 * Computes early edge-fade multiplier in `[0f, 1f]` so particles stay inside the Canvas area
 * between the top row (`y = 0`) and the title row (`y = canvasHeightPx`), fading out early near
 * those edges and never drawing over text or buttons.
 */
fun computeSplashParticleEdgeFade(
    px: Float,
    py: Float,
    radiusPx: Float,
    canvasWidthPx: Float,
    canvasHeightPx: Float,
    fadeMarginPx: Float
): Float {
    if (canvasWidthPx <= 0f || canvasHeightPx <= 0f) return 0f
    val leftDist = px - radiusPx
    val rightDist = canvasWidthPx - (px + radiusPx)
    val topDist = py - radiusPx
    val bottomDist = canvasHeightPx - (py + radiusPx)
    val minDist = min(min(leftDist, rightDist), min(topDist, bottomDist))
    if (minDist <= 0f) return 0f
    val margin = fadeMarginPx.coerceAtLeast(1f)
    return if (minDist >= margin) 1f else (minDist / margin).coerceIn(0f, 1f)
}

/**
 * Preallocated 96-slot particle pool backed strictly by primitive [FloatArray]s:
 * `x`, `y`, `vx`, `vy`, `life`, `size`, `rotation`, `type`, `colorIndex`.
 *
 * - Zero heap allocations per spawn or per frame.
 * - When full (all 96 slots active), recycles the oldest particle first (lowest [spawnSequence]).
 * - If a frame exceeds the 2ms budget ([PARTICLE_FRAME_BUDGET_NS]), subsequent frames skip
 *   physics updates for particles past 80% of their life ([PARTICLE_LATE_LIFE_SKIP_THRESHOLD]).
 */
@Stable
class SplashParticlePool(
    val capacity: Int = SPLASH_PARTICLE_POOL_CAPACITY
) {
    val x: FloatArray = FloatArray(capacity)
    val y: FloatArray = FloatArray(capacity)
    val vx: FloatArray = FloatArray(capacity)
    val vy: FloatArray = FloatArray(capacity)
    val life: FloatArray = FloatArray(capacity) { 1.0f } // 0.0 at spawn -> 1.0 at end of life
    val size: FloatArray = FloatArray(capacity) // initial size in dp
    val rotation: FloatArray = FloatArray(capacity) // current rotation in degrees
    val type: FloatArray = FloatArray(capacity)
    val colorIndex: FloatArray = FloatArray(capacity)

    // Preallocated primitive auxiliary arrays (fixed capacity, never reallocated)
    val durationMs: FloatArray = FloatArray(capacity) { PARTICLE_MIN_LIFETIME_MS }
    val angularVelocityDegPerSec: FloatArray = FloatArray(capacity)
    val spawnAlphaFactor: FloatArray = FloatArray(capacity)
    val spawnSequence: LongArray = LongArray(capacity)
    val active: BooleanArray = BooleanArray(capacity)

    var activeCount: Int = 0
        private set

    var totalSpawnedCount: Long = 0L
        private set

    var lastAllocatedSlot: Int = -1
        private set

    var lastRecycledSequence: Long = 0L
        private set

    var skipLateLifePhysicsFramesRemaining: Int = 0
        private set

    private var highParticleCounter: Int = 0
    private var rngState: Int = 0x5DEECE66

    fun hasActiveParticles(): Boolean = activeCount > 0

    fun isSlotActive(slot: Int): Boolean = slot in 0 until capacity && active[slot] && life[slot] < 1.0f

    private fun nextRandom01(): Float {
        var s = rngState
        s = s xor (s shl 13)
        s = s xor (s ushr 17)
        s = s xor (s shl 5)
        if (s == 0) s = 0x5DEECE66
        rngState = s
        return ((s ushr 8) and 0x00FFFFFF).toFloat() / 16777216.0f
    }

    private fun nextRandomColorIdx(): Int {
        var s = rngState
        s = s xor (s shl 13)
        s = s xor (s ushr 17)
        s = s xor (s shl 5)
        if (s == 0) s = 0x5DEECE66
        rngState = s
        return ((s ushr 1) % 3)
    }

    /**
     * Finds a free slot in `0 until capacity`, or when full (all 96 slots active), recycles
     * the slot holding the oldest particle (smallest [spawnSequence]).
     */
    private fun acquireSlotForSpawn(): Int {
        if (activeCount < capacity) {
            for (i in 0 until capacity) {
                if (!active[i]) {
                    lastRecycledSequence = 0L
                    return i
                }
            }
        }
        var oldestSlot = 0
        var oldestSeq = spawnSequence[0]
        for (i in 1 until capacity) {
            if (spawnSequence[i] < oldestSeq) {
                oldestSeq = spawnSequence[i]
                oldestSlot = i
            }
        }
        lastRecycledSequence = oldestSeq
        return oldestSlot
    }

    /**
     * Spawns a single particle directly into the preallocated primitive arrays.
     * Returns the slot index (`0 until 96`) used.
     */
    fun spawnSingleParticle(
        spawnX: Float,
        spawnY: Float,
        velX: Float,
        velY: Float,
        sizeDp: Float,
        initialRotationDeg: Float,
        angularVelDegPerSec: Float,
        particleType: Float,
        colorIdx: Float,
        lifetimeMs: Float,
        alphaRand: Float = 0.5f
    ): Int {
        val slot = acquireSlotForSpawn()
        if (!active[slot]) {
            active[slot] = true
            activeCount++
        }
        val seq = ++totalSpawnedCount
        spawnSequence[slot] = seq
        x[slot] = spawnX
        y[slot] = spawnY
        vx[slot] = velX
        vy[slot] = velY
        life[slot] = 0.0f
        size[slot] = sizeDp
        rotation[slot] = initialRotationDeg
        angularVelocityDegPerSec[slot] = angularVelDegPerSec
        type[slot] = particleType
        colorIndex[slot] = colorIdx
        durationMs[slot] = lifetimeMs.coerceIn(PARTICLE_MIN_LIFETIME_MS, PARTICLE_MAX_LIFETIME_MS)
        spawnAlphaFactor[slot] = alphaRand.coerceIn(0f, 1f)
        lastAllocatedSlot = slot
        return slot
    }

    /**
     * Emits splash particles on [beat] from random points on the artwork's 12-lobe cookie edge.
     * - Count: bass = `4 + round(6 * strength)`; mid = `3`; high = `2`.
     * - Initial velocity: outward `60..160 dp/s` + tangential component in the spin direction
     *   proportional to [spinSpeedDegPerSec].
     * - Gated off when not in [BeatVisualsMode.FULL], paused, scrubbing, screen invisible, or reducedMotion.
     * Returns the number of particles spawned.
     */
    fun trySpawnOnBeat(
        beat: BeatEvent?,
        beatVisualsMode: BeatVisualsMode,
        isPlaying: Boolean,
        isScrubbing: Boolean,
        isScreenVisible: Boolean,
        reducedMotion: Boolean,
        centerX: Float,
        centerY: Float,
        artworkRadiusPx: Float,
        depthFraction: Float,
        spinAngleRad: Float,
        spinSpeedDegPerSec: Float,
        densityPxPerDp: Float
    ): Int {
        if (beat == null) return 0
        if (beatVisualsMode != BeatVisualsMode.FULL) return 0
        if (!isPlaying || isScrubbing || !isScreenVisible || reducedMotion) return 0
        if (artworkRadiusPx <= 1f || densityPxPerDp <= 0f) return 0

        val count = computeBeatParticleSpawnCount(beat.type, beat.strength)
        val twoPi = (2.0 * PI).toFloat()
        val startAngle = (-PI / 2.0).toFloat() + spinAngleRad
        val d = depthFraction.coerceIn(0f, 0.25f)
        val spinRadPerSec = spinSpeedDegPerSec * (PI.toFloat() / 180.0f)

        for (n in 0 until count) {
            val theta = nextRandom01() * twoPi
            val lobePhase = COOKIE_LOBES * (theta - startAngle)
            val edgeRadiusPx = artworkRadiusPx * (1f - d * (0.5f - 0.5f * cos(lobePhase)))
            val cosT = cos(theta)
            val sinT = sin(theta)

            val spawnX = centerX + edgeRadiusPx * cosT
            val spawnY = centerY + edgeRadiusPx * sinT

            // Outward 60-160 dp/s + tangential component in spin direction proportional to current spin speed
            val outwardDpPerSec = PARTICLE_MIN_OUTWARD_SPEED_DP_PER_SEC +
                nextRandom01() * (PARTICLE_MAX_OUTWARD_SPEED_DP_PER_SEC - PARTICLE_MIN_OUTWARD_SPEED_DP_PER_SEC)
            val outwardPxPerSec = outwardDpPerSec * densityPxPerDp
            val tangentialPxPerSec = edgeRadiusPx * spinRadPerSec * 1.5f

            val velX = outwardPxPerSec * cosT + tangentialPxPerSec * (-sinT)
            val velY = outwardPxPerSec * sinT + tangentialPxPerSec * cosT

            val pType: Float
            val sizeDp: Float
            val initRotDeg: Float
            val rotSpeedDegPerSec: Float

            when (beat.type) {
                BeatType.BASS -> {
                    pType = PARTICLE_TYPE_BASS_CIRCLE
                    sizeDp = 6.0f + nextRandom01() * 4.0f // 6-10dp circles
                    initRotDeg = 0f
                    rotSpeedDegPerSec = 0f
                }
                BeatType.MID -> {
                    pType = PARTICLE_TYPE_MID_ROUNDED_SQUARE
                    sizeDp = 5.0f + nextRandom01() * 3.0f // 5-8dp rounded squares (corner 2dp)
                    initRotDeg = nextRandom01() * 360.0f
                    rotSpeedDegPerSec = 90.0f + nextRandom01() * 90.0f // rotating 90-180 deg/s
                }
                BeatType.HIGH -> {
                    val isMiniCookie = (highParticleCounter++ % 3 == 2) // 1 in 3 is 4-lobe mini cookie at 5dp
                    if (isMiniCookie) {
                        pType = PARTICLE_TYPE_HIGH_MINI_COOKIE
                        sizeDp = 5.0f
                        initRotDeg = nextRandom01() * 360.0f
                    } else {
                        pType = PARTICLE_TYPE_HIGH_DOT
                        sizeDp = 3.0f // 3dp dots
                        initRotDeg = 0f
                    }
                    rotSpeedDegPerSec = 0f
                }
            }

            val colorIdx = nextRandomColorIdx().toFloat()
            val lifetimeMs = PARTICLE_MIN_LIFETIME_MS +
                nextRandom01() * (PARTICLE_MAX_LIFETIME_MS - PARTICLE_MIN_LIFETIME_MS)
            val alphaRand = nextRandom01()

            spawnSingleParticle(
                spawnX = spawnX,
                spawnY = spawnY,
                velX = velX,
                velY = velY,
                sizeDp = sizeDp,
                initialRotationDeg = initRotDeg,
                angularVelDegPerSec = rotSpeedDegPerSec,
                particleType = pType,
                colorIdx = colorIdx,
                lifetimeMs = lifetimeMs,
                alphaRand = alphaRand
            )
        }
        return count
    }

    /**
     * Reports the previous frame's particle processing duration in nanoseconds.
     * If a frame exceeds the 2ms budget ([PARTICLE_FRAME_BUDGET_NS]), the next frames skip
     * physics updates for particles past 80% of their life instead of dropping frames.
     */
    fun reportFrameDurationNs(elapsedNs: Long) {
        if (elapsedNs > PARTICLE_FRAME_BUDGET_NS) {
            skipLateLifePhysicsFramesRemaining = 3
        }
    }

    /**
     * Advances all active particles by [dtMs] milliseconds.
     * Applies drag `2.5/s`, advances rotation, and expires particles whose normalized [life] reaches `1.0f`.
     * When [forceSkipLateLifePhysics] is true or [skipLateLifePhysicsFramesRemaining] > 0, skips
     * position/velocity/rotation physics for particles with `life > 0.80f`.
     */
    fun advance(
        dtMs: Float,
        forceSkipLateLifePhysics: Boolean = false
    ) {
        if (dtMs <= 0f || activeCount <= 0) return
        val dtSec = dtMs / 1000.0f
        val dragFactor = exp(-PARTICLE_DRAG_PER_SEC * dtSec)
        val skipLatePhysics = forceSkipLateLifePhysics || skipLateLifePhysicsFramesRemaining > 0
        if (skipLateLifePhysicsFramesRemaining > 0) {
            skipLateLifePhysicsFramesRemaining--
        }

        for (i in 0 until capacity) {
            if (!active[i]) continue
            val curLife = life[i]
            val dur = durationMs[i].coerceAtLeast(1.0f)
            val nextLife = curLife + (dtMs / dur)
            if (nextLife >= 1.0f) {
                life[i] = 1.0f
                active[i] = false
                activeCount = (activeCount - 1).coerceAtLeast(0)
                continue
            }

            life[i] = nextLife
            if (skipLatePhysics && curLife > PARTICLE_LATE_LIFE_SKIP_THRESHOLD) {
                continue
            }

            x[i] += vx[i] * dtSec
            y[i] += vy[i] * dtSec
            vx[i] *= dragFactor
            vy[i] *= dragFactor
            val angVel = angularVelocityDegPerSec[i]
            if (angVel != 0f) {
                rotation[i] = (rotation[i] + angVel * dtSec) % 360.0f
            }
        }
    }

    fun clear() {
        for (i in 0 until capacity) {
            active[i] = false
            life[i] = 1.0f
            spawnSequence[i] = 0L
        }
        activeCount = 0
        skipLateLifePhysicsFramesRemaining = 0
    }
}

/**
 * Reuses [path] (`rewind()`) to build a 4-lobe mini cookie outline centered at `(centerX, centerY)`
 * with outer radius [radiusPx].
 */
fun buildFourLobeMiniCookiePath(
    path: Path,
    centerX: Float,
    centerY: Float,
    radiusPx: Float,
    rotationAngleRad: Float = 0f,
    steps: Int = 32
) {
    path.rewind()
    if (radiusPx <= 0f || steps < 8) return
    val twoPi = (2.0 * PI).toFloat()
    val depth = 0.14f
    for (i in 0 until steps) {
        val u = i.toFloat() / steps.toFloat()
        val theta = rotationAngleRad + twoPi * u
        val lobePhase = twoPi * 4f * u
        val r = radiusPx * (1f - depth * (0.5f - 0.5f * cos(lobePhase)))
        val px = centerX + r * cos(theta)
        val py = centerY + r * sin(theta)
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
}

/**
 * SIZING RULE helpers for Now Playing beat visuals:
 * Any visual whose outer radius would exceed `(screenWidth / 2 - 8dp)` is scaled down
 * proportionally so nothing is clipped at the left or right edge on 360dp-wide phones.
 */
object BeatVisualSizing {

    val EDGE_SAFETY_MARGIN: Dp = 8.dp

    /**
     * Maximum unclipped radius `(screenWidthPx / 2f - edgeMarginPx)`.
     */
    fun maxAllowedOuterRadiusPx(
        screenWidthPx: Float,
        edgeMarginPx: Float
    ): Float = (screenWidthPx * 0.5f - edgeMarginPx).coerceAtLeast(1f)

    /**
     * Returns the proportional scale factor in `(0f..1f]` so that a visual with desired
     * outer radius [desiredOuterRadiusPx] never exceeds `(screenWidthPx / 2f - edgeMarginPx)`.
     */
    fun proportionalRadiusScale(
        desiredOuterRadiusPx: Float,
        screenWidthPx: Float,
        edgeMarginPx: Float
    ): Float {
        if (desiredOuterRadiusPx <= 0f) return 1f
        val maxRadius = maxAllowedOuterRadiusPx(screenWidthPx, edgeMarginPx)
        return if (desiredOuterRadiusPx > maxRadius) {
            (maxRadius / desiredOuterRadiusPx).coerceIn(0f, 1f)
        } else {
            1f
        }
    }

    /**
     * Scales [radiusPx] proportionally when [desiredOuterRadiusPx] would exceed `(screenWidthPx / 2f - edgeMarginPx)`.
     */
    fun scaleRadiusPx(
        radiusPx: Float,
        desiredOuterRadiusPx: Float,
        screenWidthPx: Float,
        edgeMarginPx: Float
    ): Float = radiusPx * proportionalRadiusScale(desiredOuterRadiusPx, screenWidthPx, edgeMarginPx)
}

/**
 * Snapshot of the most recent Orbit Progress, Frequency Halo, Encore Rings, and Splash Particles frame rendered.
 */
@Immutable
data class OrbitRenderSnapshot(
    val ringCenter: Offset,
    val ringRadiusPx: Float,
    val dotCenter: Offset,
    val traceProgress: Float,
    val dotProgress: Float,
    val dotScale: Float,
    val colors: OrbitRingResolvedColors,
    val pathRebuildCount: Int,
    val haloAndEncoreColors: HaloAndEncoreResolvedColors = HaloAndEncoreResolvedColors(
        haloInnerColor = LightTokens.ink,
        haloOuterColor = LightTokens.ink,
        encoreRingColor = LightTokens.ink,
        blendMode = BlendMode.SrcOver
    ),
    val haloActiveFactor: Float = 0f,
    val haloRotationRad: Float = 0f,
    val haloMaxOuterRadiusPx: Float = 0f,
    val activeEncoreRingCount: Int = 0,
    val activeSplashParticleCount: Int = 0,
    val beatVisualsMode: BeatVisualsMode = BeatVisualsMode.FULL,
    val subtleVisualsAlpha: Float = 1f,
    val fullParticlesAlpha: Float = 1f
)

object OrbitDebugProbe {
    @Volatile
    private var cachedSnapshot: OrbitRenderSnapshot? = null

    @Volatile
    internal var activeEvaluator: (() -> OrbitRenderSnapshot?)? = null

    var lastSnapshot: OrbitRenderSnapshot?
        get() = activeEvaluator?.invoke()?.also { cachedSnapshot = it } ?: cachedSnapshot
        internal set(value) {
            cachedSnapshot = value
        }
}

/**
 * Reusable cached paths, path measures, and buffers allocated once inside `drawWithCache`.
 * The orbit ring path is rebuilt ONLY when depth changes (throttled to at most 30 times per second)
 * or when canvas dimensions change.
 */
@Stable
class BeatVisualCachedGeometry {
    val orbitRingPath: Path = Path()
    val orbitPathMeasure: PathMeasure = PathMeasure()
    val orbitSegmentPath: Path = Path()
    val orbitCometSegmentPath: Path = Path()
    val frequencyHaloPath: Path = Path()
    val encoreRingPath: Path = Path()
    val splashParticlePath: Path = Path()

    val posOut: FloatArray = FloatArray(2)
    val tanOut: FloatArray = FloatArray(2)
    val haloBarBandValues: FloatArray = FloatArray(HALO_BAR_COUNT)

    private val vertexX: FloatArray = FloatArray(COOKIE_RING_STEPS + 1)
    private val vertexY: FloatArray = FloatArray(COOKIE_RING_STEPS + 1)
    private val cumulativeLen: FloatArray = FloatArray(COOKIE_RING_STEPS + 1)
    private var polygonTotalLength: Float = 0f

    var orbitRingLength: Float = 0f
        private set
    var orbitPathRebuildCount: Int = 0
        private set

    private var lastCenterX: Float = Float.NaN
    private var lastCenterY: Float = Float.NaN
    private var lastRadiusPx: Float = Float.NaN
    private var lastDepthFraction: Float = Float.NaN
    private var lastRebuildTimeNs: Long = 0L

    fun updateOrbitRingPathIfNeeded(
        centerX: Float,
        centerY: Float,
        radiusPx: Float,
        depthFraction: Float,
        nowNs: Long
    ): Boolean {
        val geometryChanged = lastCenterX.isNaN() ||
            abs(centerX - lastCenterX) > 0.25f ||
            abs(centerY - lastCenterY) > 0.25f ||
            abs(radiusPx - lastRadiusPx) > 0.25f
        val depthChanged = lastDepthFraction.isNaN() ||
            abs(depthFraction - lastDepthFraction) >= DEPTH_CHANGE_EPSILON
        val throttleElapsed = lastRebuildTimeNs == 0L ||
            (nowNs - lastRebuildTimeNs) >= MIN_ORBIT_REBUILD_INTERVAL_NS

        if (!geometryChanged && (!depthChanged || !throttleElapsed)) {
            return false
        }

        buildCookiePath(
            path = orbitRingPath,
            centerX = centerX,
            centerY = centerY,
            radiusPx = radiusPx,
            depthFraction = depthFraction,
            steps = COOKIE_RING_STEPS
        )
        orbitPathMeasure.setPath(orbitRingPath, false)

        val d = depthFraction.coerceIn(0f, 0.25f)
        val twoPi = (2.0 * PI).toFloat()
        val startAngle = (-PI / 2.0).toFloat()
        var runningLen = 0f
        for (i in 0..COOKIE_RING_STEPS) {
            val idx = i % COOKIE_RING_STEPS
            val u = idx.toFloat() / COOKIE_RING_STEPS.toFloat()
            val theta = startAngle + twoPi * u
            val lobePhase = twoPi * COOKIE_LOBES * u
            val r = radiusPx * (1f - d * (0.5f - 0.5f * cos(lobePhase)))
            val x = centerX + r * cos(theta)
            val y = centerY + r * sin(theta)
            vertexX[i] = x
            vertexY[i] = y
            if (i == 0) {
                cumulativeLen[0] = 0f
            } else {
                runningLen += hypot(x - vertexX[i - 1], y - vertexY[i - 1])
                cumulativeLen[i] = runningLen
            }
        }
        polygonTotalLength = runningLen

        val measuredLen = orbitPathMeasure.length
        orbitRingLength = if (measuredLen > 0f) measuredLen else polygonTotalLength
        lastCenterX = centerX
        lastCenterY = centerY
        lastRadiusPx = radiusPx
        lastDepthFraction = depthFraction
        lastRebuildTimeNs = nowNs
        orbitPathRebuildCount++
        return true
    }

    fun getOrbitSegment(
        startDist: Float,
        stopDist: Float,
        dstPath: Path
    ): Boolean {
        dstPath.rewind()
        if (stopDist <= startDist || orbitRingLength <= 0f) return false
        if (orbitPathMeasure.length > 0f) {
            return orbitPathMeasure.getSegment(startDist, stopDist, dstPath, true)
        }
        if (polygonTotalLength <= 0f) return false
        val s = startDist.coerceIn(0f, polygonTotalLength)
        val e = stopDist.coerceIn(0f, polygonTotalLength)
        if (e <= s) return false

        evalPolygonPosTan(s, posOut, null)
        dstPath.moveTo(posOut[0], posOut[1])
        for (i in 1 until COOKIE_RING_STEPS) {
            val d = cumulativeLen[i]
            if (d > s && d < e) {
                dstPath.lineTo(vertexX[i], vertexY[i])
            }
        }
        evalPolygonPosTan(e, posOut, null)
        dstPath.lineTo(posOut[0], posOut[1])
        return true
    }

    fun getOrbitPosTan(
        distance: Float,
        pos: FloatArray = posOut,
        tan: FloatArray = tanOut
    ): Boolean {
        if (orbitRingLength <= 0f) return false
        if (orbitPathMeasure.length > 0f && orbitPathMeasure.getPosTan(distance, pos, tan)) {
            return true
        }
        return evalPolygonPosTan(distance, pos, tan)
    }

    private fun evalPolygonPosTan(
        distance: Float,
        pos: FloatArray?,
        tan: FloatArray?
    ): Boolean {
        if (polygonTotalLength <= 0f) return false
        val clamped = distance.coerceIn(0f, polygonTotalLength)
        var segIdx = 0
        while (segIdx < COOKIE_RING_STEPS - 1 && cumulativeLen[segIdx + 1] < clamped) {
            segIdx++
        }
        val segStart = cumulativeLen[segIdx]
        val segEnd = cumulativeLen[segIdx + 1]
        val segLen = (segEnd - segStart).coerceAtLeast(1e-5f)
        val t = ((clamped - segStart) / segLen).coerceIn(0f, 1f)
        val x0 = vertexX[segIdx]
        val y0 = vertexY[segIdx]
        val x1 = vertexX[segIdx + 1]
        val y1 = vertexY[segIdx + 1]
        if (pos != null && pos.size >= 2) {
            pos[0] = x0 + (x1 - x0) * t
            pos[1] = y0 + (y1 - y0) * t
        }
        if (tan != null && tan.size >= 2) {
            val dx = x1 - x0
            val dy = y1 - y0
            val len = hypot(dx, dy).coerceAtLeast(1e-5f)
            tan[0] = dx / len
            tan[1] = dy / len
        }
        return true
    }

    fun computeDotOffsetAtProgress(progress: Float): Offset {
        val total = orbitRingLength
        if (total <= 0f) return Offset(lastCenterX, lastCenterY)
        val dist = (progress.coerceIn(0f, 1f) * total).coerceIn(0f, total)
        getOrbitPosTan(dist, posOut, tanOut)
        return Offset(posOut[0], posOut[1])
    }

    fun rewindDynamicLayerPaths() {
        orbitSegmentPath.rewind()
        orbitCometSegmentPath.rewind()
        frequencyHaloPath.rewind()
        encoreRingPath.rewind()
        splashParticlePath.rewind()
    }
}

/**
 * Helper that builds the cookie ring path for `(centerX, centerY, radiusPx, depthFraction)`
 * into [geometry] and returns the dot [Offset] at [progress] (`0..1`, where `0` = 12 o'clock,
 * `0.25` = 3 o'clock, `0.5` = 6 o'clock, `0.75` = 9 o'clock).
 */
fun computeOrbitDotPositionOnRing(
    centerX: Float,
    centerY: Float,
    radiusPx: Float,
    depthFraction: Float,
    progress: Float,
    geometry: BeatVisualCachedGeometry = BeatVisualCachedGeometry(),
    nowNs: Long = 100_000_000L
): Offset {
    geometry.updateOrbitRingPathIfNeeded(
        centerX = centerX,
        centerY = centerY,
        radiusPx = radiusPx,
        depthFraction = depthFraction,
        nowNs = nowNs
    )
    return geometry.computeDotOffsetAtProgress(progress)
}

/**
 * Holds animated orbit progress & dot scale states read strictly inside the draw lambda.
 */
@Stable
class OrbitProgressVisualState(
    val traceProgressProvider: () -> Float,
    val dotProgressProvider: () -> Float,
    val dotScaleProvider: () -> Float
)

@Composable
fun rememberOrbitProgressVisualState(
    trackUri: String,
    playbackProgressProvider: () -> Float,
    isPlaying: Boolean,
    isForeground: Boolean,
    isScrubbingProvider: () -> Boolean,
    scrubProgressProvider: () -> Float,
    scrubReleaseSequence: Int,
    scrubReleaseTargetProvider: () -> Float,
    latestBeatEvent: BeatEvent?,
    reducedMotion: Boolean,
    bassBeatSignal: State<Int>? = null
): OrbitProgressVisualState {
    val latestPlaybackProgressProvider by rememberUpdatedState(playbackProgressProvider)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestIsScrubbingProvider by rememberUpdatedState(isScrubbingProvider)
    val latestScrubProgressProvider by rememberUpdatedState(scrubProgressProvider)
    val latestScrubReleaseTargetProvider by rememberUpdatedState(scrubReleaseTargetProvider)
    val latestReducedMotion by rememberUpdatedState(reducedMotion)

    var activeTrackUri by remember { mutableStateOf(trackUri) }
    var lastRenderedTraceProgress by remember { mutableFloatStateOf(playbackProgressProvider().coerceIn(0f, 1f)) }
    var preScrubTraceProgress by remember { mutableFloatStateOf(lastRenderedTraceProgress) }
    var wasScrubbing by remember { mutableStateOf(false) }

    var isRewindingTrack by remember { mutableStateOf(false) }
    val rewindAnim = remember { Animatable(0f) }

    var isReleaseAnimating by remember { mutableStateOf(false) }
    val releaseTraceAnim = remember { Animatable(0f) }
    var heldReleaseDotProgress by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(scrubReleaseSequence) {
        if (scrubReleaseSequence > 0) {
            val target = latestScrubReleaseTargetProvider().coerceIn(0f, 1f)
            heldReleaseDotProgress = target
            if (latestReducedMotion) {
                releaseTraceAnim.snapTo(target)
                lastRenderedTraceProgress = target
                isReleaseAnimating = false
            } else {
                isReleaseAnimating = true
                releaseTraceAnim.snapTo(preScrubTraceProgress.coerceIn(0f, 1f))
                releaseTraceAnim.animateTo(
                    targetValue = target,
                    animationSpec = tween(
                        durationMillis = ORBIT_SCRUB_RELEASE_MS,
                        easing = FastOutSlowInEasing
                    )
                )
                lastRenderedTraceProgress = target
                isReleaseAnimating = false
            }
        }
    }

    LaunchedEffect(trackUri) {
        if (trackUri != activeTrackUri) {
            val startFrom = lastRenderedTraceProgress.coerceIn(0f, 1f)
            activeTrackUri = trackUri
            heldReleaseDotProgress = null
            isReleaseAnimating = false
            if (!latestReducedMotion && startFrom > 0.001f) {
                isRewindingTrack = true
                rewindAnim.snapTo(startFrom)
                rewindAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = ORBIT_TRACK_REWIND_MS,
                        easing = OrbitEmphasizedEasing
                    )
                )
                lastRenderedTraceProgress = 0f
                isRewindingTrack = false
            } else {
                rewindAnim.snapTo(0f)
                lastRenderedTraceProgress = 0f
                isRewindingTrack = false
            }
        }
    }

    val bassPulseAnim = remember { Animatable(1.0f) }
    LaunchedEffect(latestBeatEvent, reducedMotion) {
        val beat = latestBeatEvent
        if (beat != null && beat.type == BeatType.BASS && !reducedMotion) {
            bassPulseAnim.snapTo(1.0f)
            bassPulseAnim.animateTo(
                targetValue = 1.0f,
                animationSpec = keyframes {
                    durationMillis = ORBIT_BASS_PULSE_DURATION_MS
                    1.0f at 0 using FastOutSlowInEasing
                    1.5f at (ORBIT_BASS_PULSE_DURATION_MS / 2) using FastOutSlowInEasing
                    1.0f at ORBIT_BASS_PULSE_DURATION_MS
                }
            )
        } else if (reducedMotion) {
            bassPulseAnim.snapTo(1.0f)
        }
    }
    LaunchedEffect(bassBeatSignal, reducedMotion) {
        if (bassBeatSignal != null && !reducedMotion) {
            var lastSeenSignal = bassBeatSignal.value
            snapshotFlow { bassBeatSignal.value }.collect { currentSignal ->
                if (currentSignal != lastSeenSignal && currentSignal > 0 && !latestReducedMotion) {
                    lastSeenSignal = currentSignal
                    bassPulseAnim.snapTo(1.0f)
                    bassPulseAnim.animateTo(
                        targetValue = 1.0f,
                        animationSpec = keyframes {
                            durationMillis = ORBIT_BASS_PULSE_DURATION_MS
                            1.0f at 0 using FastOutSlowInEasing
                            1.5f at (ORBIT_BASS_PULSE_DURATION_MS / 2) using FastOutSlowInEasing
                            1.0f at ORBIT_BASS_PULSE_DURATION_MS
                        }
                    )
                }
            }
        }
    }

    val shouldBreathe = !isPlaying && !reducedMotion && isForeground
    val breathTransition = if (shouldBreathe) {
        rememberInfiniteTransition(label = "orbit_dot_pause_breath")
    } else {
        null
    }
    val pauseBreathScaleState = if (breathTransition != null) {
        breathTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.12f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = ORBIT_PAUSE_BREATH_LOOP_MS / 2,
                    easing = FastOutSlowInEasing
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "orbit_dot_breath_scale"
        )
    } else {
        null
    }
    val latestPauseBreathState by rememberUpdatedState(pauseBreathScaleState)

    return remember {
        OrbitProgressVisualState(
            traceProgressProvider = {
                val live = latestPlaybackProgressProvider().coerceIn(0f, 1f)
                val scrubbingNow = latestIsScrubbingProvider()
                if (scrubbingNow && !wasScrubbing) {
                    preScrubTraceProgress = lastRenderedTraceProgress
                    heldReleaseDotProgress = null
                }
                wasScrubbing = scrubbingNow

                val held = heldReleaseDotProgress
                if (held != null && !scrubbingNow && !isReleaseAnimating && abs(live - held) < 0.02f) {
                    heldReleaseDotProgress = null
                }
                val traceProg = when {
                    isRewindingTrack -> rewindAnim.value.coerceIn(0f, 1f)
                    scrubbingNow -> preScrubTraceProgress.coerceIn(0f, 1f)
                    isReleaseAnimating -> releaseTraceAnim.value.coerceIn(0f, 1f)
                    held != null -> held.coerceIn(0f, 1f)
                    else -> live
                }
                lastRenderedTraceProgress = traceProg
                traceProg
            },
            dotProgressProvider = {
                val live = latestPlaybackProgressProvider().coerceIn(0f, 1f)
                val scrubbingNow = latestIsScrubbingProvider()
                val heldDot = heldReleaseDotProgress
                when {
                    isRewindingTrack -> rewindAnim.value.coerceIn(0f, 1f)
                    scrubbingNow -> latestScrubProgressProvider().coerceIn(0f, 1f)
                    isReleaseAnimating -> latestScrubReleaseTargetProvider().coerceIn(0f, 1f)
                    heldDot != null -> heldDot.coerceIn(0f, 1f)
                    else -> live
                }
            },
            dotScaleProvider = {
                if (latestReducedMotion) {
                    1.0f
                } else if (latestIsPlaying) {
                    bassPulseAnim.value
                } else {
                    latestPauseBreathState?.value ?: 1.0f
                }
            }
        )
    }
}

/**
 * Per-frame read-only context passed into the 4 visual layer draw slots inside `onDrawBehind`.
 */
@Stable
data class BeatVisualDrawFrame(
    val center: Offset,
    val canvasWidthPx: Float,
    val canvasHeightPx: Float,
    val artworkRadiusPx: Float,
    val ringRadiusPx: Float,
    val ringScale: Float,
    val ringAlpha: Float,
    val morphFraction: Float,
    val traceProgress: Float,
    val dotProgress: Float,
    val dotScale: Float,
    val trackStroke: Stroke,
    val traceStroke: Stroke,
    val glowStroke: Stroke,
    val baseDotRadiusPx: Float,
    val nominalHaloStartOffsetPx: Float,
    val nominalHaloMinBarLenPx: Float,
    val nominalHaloDynamicBarLenPx: Float,
    val haloStrokeWidthPx: Float,
    val haloActiveFactor: Float,
    val haloRotationRad: Float,
    val densityPxPerDp: Float,
    val encoreRings: List<EncoreRingInstance>,
    val particlePool: SplashParticlePool,
    val beatVisualsMode: BeatVisualsMode,
    val subtleVisualsAlpha: Float,
    val fullParticlesAlpha: Float,
    val maxOuterRadiusPx: Float,
    val screenWidthPx: Float,
    val edgeMarginPx: Float,
    val energy: Float,
    val smoothedBands: FloatArray,
    val latestBeat: BeatEvent?,
    val style: BeatVisualThemeStyle,
    val reducedMotion: Boolean,
    val nowNs: Long
) {
    fun scaleForOuterRadius(desiredOuterRadiusPx: Float): Float =
        BeatVisualSizing.proportionalRadiusScale(
            desiredOuterRadiusPx = desiredOuterRadiusPx,
            screenWidthPx = screenWidthPx,
            edgeMarginPx = edgeMarginPx
        )
}

/**
 * Single Canvas layer behind the Now Playing artwork, covering the area from below the top row
 * to above the title row at full screen width.
 *
 * Layer order from the artwork outward:
 *   artwork (unchanged) -> 1. orbit ring -> 2. frequency halo -> 3. encore rings -> 4. splash particles.
 *
 * Uses [Modifier.drawWithCache], reuses every [Path] and [PathMeasure], and reads animated state
 * strictly inside the `onDrawBehind` draw lambda so no recomposition occurs per frame.
 * The ring is NOT interactive (no touch handling, no semantics).
 */
@Composable
fun NowPlayingBeatVisualsCanvas(
    artworkDiameter: Dp,
    screenWidth: Dp,
    audioSync: NowPlayingAudioSync,
    energyProvider: () -> Float,
    latestBeatProvider: () -> BeatEvent?,
    themeStyleProvider: () -> BeatVisualThemeStyle,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    beatVisualsMode: BeatVisualsMode = BeatVisualsMode.FULL,
    isPlaying: Boolean = true,
    isScrubbingProvider: () -> Boolean = { false },
    isScreenVisible: Boolean = true,
    artworkSpinAngleDegProvider: () -> Float = { 0f },
    artworkSpinSpeedDegPerSecProvider: () -> Float = { if (isPlaying && !reducedMotion) 12f else 0f },
    encoreRingPool: EncoreRingPool = remember { EncoreRingPool() },
    splashParticlePool: SplashParticlePool = remember { SplashParticlePool() },
    traceProgressProvider: () -> Float = { 0f },
    dotProgressProvider: () -> Float = traceProgressProvider,
    dotScaleProvider: () -> Float = { 1f },
    morphFractionProvider: () -> Float = { 1f },
    ringScaleProvider: () -> Float = { 1f },
    ringTranslationXProvider: () -> Float = { 0f },
    ringAlphaProvider: () -> Float = { 1f }
) {
    val cachedGeometry = remember { BeatVisualCachedGeometry() }
    val density = LocalDensity.current
    var measuredWidthPx by remember { mutableFloatStateOf(0f) }
    var measuredHeightPx by remember { mutableFloatStateOf(0f) }

    val latestBeatVisualsMode by rememberUpdatedState(beatVisualsMode)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestIsScrubbingProvider by rememberUpdatedState(isScrubbingProvider)
    val latestIsScreenVisible by rememberUpdatedState(isScreenVisible)
    val latestReducedMotion by rememberUpdatedState(reducedMotion)
    val latestEnergyProvider by rememberUpdatedState(energyProvider)
    val latestMorphFractionProvider by rememberUpdatedState(morphFractionProvider)
    val latestRingScaleProvider by rememberUpdatedState(ringScaleProvider)
    val latestRingTranslationXProvider by rememberUpdatedState(ringTranslationXProvider)
    val latestArtworkSpinAngleDegProvider by rememberUpdatedState(artworkSpinAngleDegProvider)
    val latestArtworkSpinSpeedProvider by rememberUpdatedState(artworkSpinSpeedDegPerSecProvider)

    // 200ms fade when BeatVisualsMode changes (Off / Subtle / Full); under reducedMotion, only orbit ring trace + dot stay visible.
    val subtleVisualsAlphaState = animateFloatAsState(
        targetValue = if (!reducedMotion && (beatVisualsMode == BeatVisualsMode.SUBTLE || beatVisualsMode == BeatVisualsMode.FULL)) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else BEAT_VISUALS_MODE_FADE_MS,
            easing = FastOutSlowInEasing
        ),
        label = "beat_visuals_subtle_alpha"
    )
    val fullParticlesAlphaState = animateFloatAsState(
        targetValue = if (!reducedMotion && beatVisualsMode == BeatVisualsMode.FULL) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else BEAT_VISUALS_MODE_FADE_MS,
            easing = FastOutSlowInEasing
        ),
        label = "beat_visuals_full_particles_alpha"
    )

    // Halo pause/play transition: eases down to 2dp dots over 500ms when paused; grows back over 400ms on play.
    val haloActiveFactorState = animateFloatAsState(
        targetValue = if (isPlaying && !reducedMotion) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else if (isPlaying) HALO_PLAY_GROW_BACK_MS else HALO_PAUSE_EASE_DOWN_MS,
            easing = FastOutSlowInEasing
        ),
        label = "halo_active_factor"
    )

    // Halo counter-rotation (-6 deg/s = one turn per 60s, only while playing)
    val haloRotationRadState = remember { mutableFloatStateOf(0f) }
    var visualSpawnSignal by remember { mutableIntStateOf(0) }
    var frameDrawTick by remember { mutableIntStateOf(0) }
    var lastHandledBeatRef by remember { mutableStateOf<BeatEvent?>(null) }
    val lastLoopFrameNsHolder = remember { LongArray(1) { 0L } }

    val tryHandleBeat: (BeatEvent?) -> Unit = { candidateBeat ->
        if (candidateBeat != null && candidateBeat !== lastHandledBeatRef) {
            lastHandledBeatRef = candidateBeat
            val modeNow = latestBeatVisualsMode
            val energyNow = latestEnergyProvider()
            val morphNow = latestMorphFractionProvider().coerceIn(0f, 1f)
            val depthNow = cookieDepthFraction(energyNow, latestReducedMotion) * morphNow
            val spinRadNow = (latestArtworkSpinAngleDegProvider() * (PI / 180.0)).toFloat()

            var didSpawn = false
            if (modeNow == BeatVisualsMode.SUBTLE || modeNow == BeatVisualsMode.FULL) {
                val spawnedRing = encoreRingPool.trySpawnOnBeat(
                    beat = candidateBeat,
                    isPlaying = latestIsPlaying,
                    isScrubbing = latestIsScrubbingProvider(),
                    isScreenVisible = latestIsScreenVisible,
                    reducedMotion = latestReducedMotion,
                    depthFraction = depthNow,
                    spinAngleRad = spinRadNow
                )
                if (spawnedRing != null) didSpawn = true
            }

            if (modeNow == BeatVisualsMode.FULL) {
                val baseSlotRadiusPx = with(density) { (artworkDiameter.toPx() * 0.5f).coerceAtLeast(1f) }
                val fullScreenWidthPx = with(density) { screenWidth.toPx().coerceAtLeast(measuredWidthPx) }
                val canvasW = if (measuredWidthPx > 0f) measuredWidthPx else fullScreenWidthPx
                val canvasH = if (measuredHeightPx > 0f) measuredHeightPx else (baseSlotRadiusPx * 2f)
                val rScale = latestRingScaleProvider().coerceAtLeast(0.1f)
                val artRadiusPx = baseSlotRadiusPx * rScale
                val centerX = canvasW * 0.5f + latestRingTranslationXProvider()
                val centerY = canvasH * 0.5f
                val pxPerDp = with(density) { 1.dp.toPx() }
                val spawnedParticles = splashParticlePool.trySpawnOnBeat(
                    beat = candidateBeat,
                    beatVisualsMode = modeNow,
                    isPlaying = latestIsPlaying,
                    isScrubbing = latestIsScrubbingProvider(),
                    isScreenVisible = latestIsScreenVisible,
                    reducedMotion = latestReducedMotion,
                    centerX = centerX,
                    centerY = centerY,
                    artworkRadiusPx = artRadiusPx,
                    depthFraction = depthNow,
                    spinAngleRad = spinRadNow,
                    spinSpeedDegPerSec = latestArtworkSpinSpeedProvider(),
                    densityPxPerDp = pxPerDp
                )
                if (spawnedParticles > 0) didSpawn = true
            }

            if (didSpawn) {
                visualSpawnSignal++
            }
        }
    }

    val latestBeatProviderUpdated by rememberUpdatedState(latestBeatProvider)
    LaunchedEffect(Unit) {
        snapshotFlow { latestBeatProviderUpdated() }.collect { beat ->
            tryHandleBeat(beat)
        }
    }

    // Frame loop advances halo counter-rotation (only while playing) and active encore rings + splash particles (until they finish).
    // Stops updating immediately when paused AND all rings/particles have finished.
    LaunchedEffect(isPlaying, isScreenVisible, reducedMotion, beatVisualsMode, visualSpawnSignal) {
        val counterRotRadPerSec = (HALO_COUNTER_ROTATION_DEG_PER_SEC * (PI / 180.0)).toFloat()
        val twoPi = (2.0 * PI).toFloat()
        while (
            isActive &&
            !latestReducedMotion &&
            (
                (latestIsPlaying && latestIsScreenVisible && latestBeatVisualsMode != BeatVisualsMode.OFF) ||
                encoreRingPool.hasActiveRings() ||
                splashParticlePool.hasActiveParticles()
            )
        ) {
            withFrameNanos { nowNs ->
                val prevNs = lastLoopFrameNsHolder[0]
                val rawDtSec = if (prevNs == 0L || nowNs <= prevNs) 0f else ((nowNs - prevNs) / 1_000_000_000f)
                lastLoopFrameNsHolder[0] = nowNs

                tryHandleBeat(latestBeatProviderUpdated())

                if (latestIsPlaying && latestIsScreenVisible && !latestReducedMotion && rawDtSec > 0f) {
                    val rotDtSec = rawDtSec.coerceAtMost(0.25f)
                    var nextRot = (haloRotationRadState.floatValue + counterRotRadPerSec * rotDtSec) % twoPi
                    if (nextRot < -twoPi) nextRot += twoPi
                    haloRotationRadState.floatValue = nextRot
                }

                var updatedDynamicItems = false
                if (encoreRingPool.hasActiveRings() && rawDtSec > 0f) {
                    encoreRingPool.advance(rawDtSec * 1000f)
                    updatedDynamicItems = true
                }
                if (splashParticlePool.hasActiveParticles() && rawDtSec > 0f) {
                    val stepStartNs = System.nanoTime()
                    splashParticlePool.advance(rawDtSec * 1000f)
                    splashParticlePool.reportFrameDurationNs(System.nanoTime() - stepStartNs)
                    updatedDynamicItems = true
                }
                if (updatedDynamicItems) {
                    frameDrawTick++
                }
            }
        }
        lastLoopFrameNsHolder[0] = 0L
    }

    SideEffect {
        OrbitDebugProbe.activeEvaluator = {
            tryHandleBeat(latestBeatProviderUpdated())
            val trackStrokePx = with(density) { ORBIT_TRACK_STROKE_DP.dp.toPx() }
            val ringInsetPx = with(density) { 1.dp.toPx() }
            val baseDotRadiusPx = with(density) { (ORBIT_DOT_DIAMETER_DP.dp.toPx() * 0.5f).coerceAtLeast(1f) }
            val baseSlotRadiusPx = with(density) { (artworkDiameter.toPx() * 0.5f).coerceAtLeast(1f) }
            val baseRingRadiusPx = (baseSlotRadiusPx - trackStrokePx * 0.5f - ringInsetPx).coerceAtLeast(4f)
            val fullScreenWidthPx = with(density) { screenWidth.toPx().coerceAtLeast(measuredWidthPx) }
            val edgeMarginPx = with(density) { BeatVisualSizing.EDGE_SAFETY_MARGIN.toPx() }
            val canvasW = if (measuredWidthPx > 0f) measuredWidthPx else fullScreenWidthPx
            val canvasH = if (measuredHeightPx > 0f) measuredHeightPx else (baseSlotRadiusPx * 2f)

            val rScale = ringScaleProvider().coerceAtLeast(0.1f)
            val rawRingRadiusPx = baseRingRadiusPx * rScale
            val clampedRingRadiusPx = BeatVisualSizing.scaleRadiusPx(
                radiusPx = rawRingRadiusPx,
                desiredOuterRadiusPx = rawRingRadiusPx + baseDotRadiusPx * 1.5f,
                screenWidthPx = fullScreenWidthPx,
                edgeMarginPx = edgeMarginPx
            )
            val ringCenter = Offset(
                x = canvasW * 0.5f + ringTranslationXProvider(),
                y = canvasH * 0.5f
            )
            val style = themeStyleProvider()
            val energy = energyProvider()
            val morph = morphFractionProvider().coerceIn(0f, 1f)
            val depth = cookieDepthFraction(energy, reducedMotion) * morph
            cachedGeometry.updateOrbitRingPathIfNeeded(
                centerX = ringCenter.x,
                centerY = ringCenter.y,
                radiusPx = clampedRingRadiusPx,
                depthFraction = depth,
                nowNs = System.nanoTime()
            )
            val traceProg = traceProgressProvider().coerceIn(0f, 1f)
            val dotProg = dotProgressProvider().coerceIn(0f, 1f)
            val dotCenter = cachedGeometry.computeDotOffsetAtProgress(dotProg)
            val dScale = if (reducedMotion) 1f else dotScaleProvider().coerceAtLeast(0.5f)
            val haloSizing = computeHaloSizing(
                ringRadiusPx = clampedRingRadiusPx,
                nominalStartOffsetPx = with(density) { HALO_START_OFFSET_DP.dp.toPx() },
                nominalMinBarLengthPx = with(density) { HALO_MIN_BAR_LENGTH_DP.dp.toPx() },
                nominalDynamicBarLengthPx = with(density) { HALO_DYNAMIC_BAR_LENGTH_DP.dp.toPx() },
                strokeWidthPx = with(density) { HALO_STROKE_WIDTH_DP.dp.toPx() },
                screenWidthPx = fullScreenWidthPx,
                edgeMarginPx = edgeMarginPx
            )
            OrbitRenderSnapshot(
                ringCenter = ringCenter,
                ringRadiusPx = clampedRingRadiusPx,
                dotCenter = dotCenter,
                traceProgress = traceProg,
                dotProgress = dotProg,
                dotScale = dScale,
                colors = resolveOrbitRingColors(style),
                pathRebuildCount = cachedGeometry.orbitPathRebuildCount,
                haloAndEncoreColors = resolveHaloAndEncoreColors(style),
                haloActiveFactor = haloActiveFactorState.value,
                haloRotationRad = haloRotationRadState.floatValue,
                haloMaxOuterRadiusPx = haloSizing.maxOuterRadiusPx,
                activeEncoreRingCount = encoreRingPool.size,
                activeSplashParticleCount = splashParticlePool.activeCount,
                beatVisualsMode = latestBeatVisualsMode,
                subtleVisualsAlpha = subtleVisualsAlphaState.value,
                fullParticlesAlpha = fullParticlesAlphaState.value
            )
        }
    }

    Canvas(
        modifier = modifier
            .onSizeChanged { sz ->
                if (sz.width > 0) measuredWidthPx = sz.width.toFloat()
                if (sz.height > 0) measuredHeightPx = sz.height.toFloat()
            }
            .testTag("now_playing_beat_visuals_canvas")
            .drawWithCache {
                val trackStrokePx = ORBIT_TRACK_STROKE_DP.dp.toPx()
                val traceStrokePx = ORBIT_TRACE_STROKE_DP.dp.toPx()
                val glowStrokePx = ORBIT_DARK_GLOW_STROKE_DP.dp.toPx()
                val ringInsetPx = 1.dp.toPx()
                val baseDotRadiusPx = (ORBIT_DOT_DIAMETER_DP.dp.toPx() * 0.5f).coerceAtLeast(1f)

                val nominalHaloStartOffsetPx = HALO_START_OFFSET_DP.dp.toPx()
                val nominalHaloMinBarLenPx = HALO_MIN_BAR_LENGTH_DP.dp.toPx()
                val nominalHaloDynamicBarLenPx = HALO_DYNAMIC_BAR_LENGTH_DP.dp.toPx()
                val haloStrokeWidthPx = HALO_STROKE_WIDTH_DP.dp.toPx()
                val densityPxPerDp = 1.dp.toPx()

                val trackStroke = Stroke(width = trackStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val traceStroke = Stroke(width = traceStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val glowStroke = Stroke(width = glowStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)

                val baseSlotRadiusPx = (artworkDiameter.toPx() * 0.5f).coerceAtLeast(1f)
                val baseRingRadiusPx = (baseSlotRadiusPx - trackStrokePx * 0.5f - ringInsetPx).coerceAtLeast(4f)
                val fullScreenWidthPx = screenWidth.toPx().coerceAtLeast(size.width)
                val edgeMarginPx = BeatVisualSizing.EDGE_SAFETY_MARGIN.toPx()
                val maxOuterRadiusPx = BeatVisualSizing.maxAllowedOuterRadiusPx(
                    screenWidthPx = fullScreenWidthPx,
                    edgeMarginPx = edgeMarginPx
                )

                onDrawBehind {
                    // Read frameDrawTick so active ring/particle ticks trigger draw invalidation without recomposition
                    @Suppress("UNUSED_VARIABLE")
                    val tick = frameDrawTick
                    cachedGeometry.rewindDynamicLayerPaths()
                    val rScale = ringScaleProvider().coerceAtLeast(0.1f)
                    val rawRingRadiusPx = baseRingRadiusPx * rScale
                    val clampedRingRadiusPx = BeatVisualSizing.scaleRadiusPx(
                        radiusPx = rawRingRadiusPx,
                        desiredOuterRadiusPx = rawRingRadiusPx + baseDotRadiusPx * 1.5f,
                        screenWidthPx = fullScreenWidthPx,
                        edgeMarginPx = edgeMarginPx
                    )
                    val ringCenter = Offset(
                        x = size.width * 0.5f + ringTranslationXProvider(),
                        y = size.height * 0.5f
                    )

                    val liveBeat = latestBeatProvider()
                    tryHandleBeat(liveBeat)

                    val frame = BeatVisualDrawFrame(
                        center = ringCenter,
                        canvasWidthPx = size.width,
                        canvasHeightPx = size.height,
                        artworkRadiusPx = baseSlotRadiusPx * rScale,
                        ringRadiusPx = clampedRingRadiusPx,
                        ringScale = rScale,
                        ringAlpha = ringAlphaProvider().coerceIn(0f, 1f),
                        morphFraction = morphFractionProvider().coerceIn(0f, 1f),
                        traceProgress = traceProgressProvider().coerceIn(0f, 1f),
                        dotProgress = dotProgressProvider().coerceIn(0f, 1f),
                        dotScale = if (reducedMotion) 1f else dotScaleProvider().coerceAtLeast(0.5f),
                        trackStroke = trackStroke,
                        traceStroke = traceStroke,
                        glowStroke = glowStroke,
                        baseDotRadiusPx = baseDotRadiusPx,
                        nominalHaloStartOffsetPx = nominalHaloStartOffsetPx,
                        nominalHaloMinBarLenPx = nominalHaloMinBarLenPx,
                        nominalHaloDynamicBarLenPx = nominalHaloDynamicBarLenPx,
                        haloStrokeWidthPx = haloStrokeWidthPx,
                        haloActiveFactor = haloActiveFactorState.value.coerceIn(0f, 1f),
                        haloRotationRad = haloRotationRadState.floatValue,
                        densityPxPerDp = densityPxPerDp,
                        encoreRings = encoreRingPool.activeRings,
                        particlePool = splashParticlePool,
                        beatVisualsMode = latestBeatVisualsMode,
                        subtleVisualsAlpha = subtleVisualsAlphaState.value.coerceIn(0f, 1f),
                        fullParticlesAlpha = fullParticlesAlphaState.value.coerceIn(0f, 1f),
                        maxOuterRadiusPx = maxOuterRadiusPx,
                        screenWidthPx = fullScreenWidthPx,
                        edgeMarginPx = edgeMarginPx,
                        energy = energyProvider(),
                        smoothedBands = audioSync.smoothedBands,
                        latestBeat = liveBeat,
                        style = themeStyleProvider(),
                        reducedMotion = reducedMotion,
                        nowNs = System.nanoTime()
                    )

                    // Outward layer order: orbit ring -> frequency halo -> encore rings -> splash particles
                    drawOrbitRingSlot(frame, cachedGeometry)
                    drawFrequencyHaloSlot(frame, cachedGeometry)
                    drawEncoreRingsSlot(frame, cachedGeometry)
                    drawSplashParticlesSlot(frame, cachedGeometry)
                }
            }
    ) {}
}

/**
 * Layer 1 (closest to artwork): Orbit Progress ring around the Now Playing artwork.
 * Stays visible in EVERY "Beat visuals" setting (Off / Subtle / Full) and under reduced motion.
 */
internal fun DrawScope.drawOrbitRingSlot(
    frame: BeatVisualDrawFrame,
    geometry: BeatVisualCachedGeometry
) {
    if (frame.ringRadiusPx <= 4f || frame.ringAlpha <= 0.001f) return

    val depth = cookieDepthFraction(frame.energy, frame.reducedMotion) * frame.morphFraction
    geometry.updateOrbitRingPathIfNeeded(
        centerX = frame.center.x,
        centerY = frame.center.y,
        radiusPx = frame.ringRadiusPx,
        depthFraction = depth,
        nowNs = frame.nowNs
    )

    val totalLength = geometry.orbitRingLength
    if (totalLength <= 1f) return

    val colors = resolveOrbitRingColors(frame.style)
    val layerAlpha = frame.ringAlpha

    // 1. Full ring track (Light: outline 1.5dp; Dark: glassBorder 1.5dp)
    drawPath(
        path = geometry.orbitRingPath,
        color = colors.trackColor,
        alpha = layerAlpha,
        style = frame.trackStroke,
        blendMode = BlendMode.SrcOver
    )

    // 2. Played progress trace from 12 o'clock clockwise using PathMeasure.getSegment + 8% comet tail
    val playedDist = (frame.traceProgress * totalLength).coerceIn(0f, totalLength)
    if (playedDist > 0.5f) {
        if (colors.traceGlowColor != null) {
            if (geometry.getOrbitSegment(0f, playedDist, geometry.orbitSegmentPath)) {
                drawPath(
                    path = geometry.orbitSegmentPath,
                    color = colors.traceGlowColor,
                    alpha = ORBIT_DARK_GLOW_ALPHA * layerAlpha,
                    style = frame.glowStroke,
                    blendMode = frame.style.haloAndRingBlendMode
                )
            }
        }

        val cometTailLen = min(playedDist, totalLength * ORBIT_COMET_TAIL_FRACTION)
        val bodyEndDist = (playedDist - cometTailLen).coerceAtLeast(0f)

        if (bodyEndDist > 0.5f) {
            if (geometry.getOrbitSegment(0f, bodyEndDist, geometry.orbitSegmentPath)) {
                drawPath(
                    path = geometry.orbitSegmentPath,
                    color = colors.traceColor,
                    alpha = colors.normalTraceAlpha * layerAlpha,
                    style = frame.traceStroke,
                    blendMode = frame.style.haloAndRingBlendMode
                )
            }
        }

        if (cometTailLen > 0.2f) {
            val sliceLen = cometTailLen / ORBIT_COMET_STEPS.toFloat()
            for (step in 0 until ORBIT_COMET_STEPS) {
                val segStart = bodyEndDist + step * sliceLen
                val segEnd = if (step == ORBIT_COMET_STEPS - 1) playedDist else (segStart + sliceLen)
                val sliceAlpha = computeCometTailSliceAlpha(
                    stepIndex = step,
                    stepCount = ORBIT_COMET_STEPS,
                    normalAlpha = colors.normalTraceAlpha,
                    dotAlpha = ORBIT_TRACE_DOT_ALPHA
                ) * layerAlpha
                if (geometry.getOrbitSegment(segStart, segEnd, geometry.orbitCometSegmentPath)) {
                    drawPath(
                        path = geometry.orbitCometSegmentPath,
                        color = colors.traceColor,
                        alpha = sliceAlpha,
                        style = frame.traceStroke,
                        blendMode = frame.style.haloAndRingBlendMode
                    )
                }
            }
        }
    }

    // 3. Solid 10dp orbit dot at the progress point via PathMeasure.getPosTan
    val dotDist = (frame.dotProgress * totalLength).coerceIn(0f, totalLength)
    geometry.getOrbitPosTan(dotDist, geometry.posOut, geometry.tanOut)
    val dotCenter = Offset(geometry.posOut[0], geometry.posOut[1])
    val dotRadiusPx = frame.baseDotRadiusPx * frame.dotScale * frame.ringScale

    if (colors.dotGlowColor != null) {
        val glowRadiusPx = (dotRadiusPx * 2.4f).coerceAtLeast(2f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    colors.dotGlowColor.copy(alpha = frame.style.maxGlowAlpha * layerAlpha),
                    colors.dotGlowColor.copy(alpha = (frame.style.maxGlowAlpha * 0.4f) * layerAlpha),
                    colors.dotGlowColor.copy(alpha = 0f)
                ),
                center = dotCenter,
                radius = glowRadiusPx
            ),
            radius = glowRadiusPx,
            center = dotCenter,
            blendMode = colors.dotGlowBlendMode
        )
    }

    drawCircle(
        color = colors.dotColor,
        radius = dotRadiusPx,
        center = dotCenter,
        alpha = layerAlpha,
        blendMode = BlendMode.SrcOver
    )

    val haloSizing = computeHaloSizing(
        ringRadiusPx = frame.ringRadiusPx,
        nominalStartOffsetPx = frame.nominalHaloStartOffsetPx,
        nominalMinBarLengthPx = frame.nominalHaloMinBarLenPx,
        nominalDynamicBarLengthPx = frame.nominalHaloDynamicBarLenPx,
        strokeWidthPx = frame.haloStrokeWidthPx,
        screenWidthPx = frame.screenWidthPx,
        edgeMarginPx = frame.edgeMarginPx
    )

    OrbitDebugProbe.lastSnapshot = OrbitRenderSnapshot(
        ringCenter = frame.center,
        ringRadiusPx = frame.ringRadiusPx,
        dotCenter = dotCenter,
        traceProgress = frame.traceProgress,
        dotProgress = frame.dotProgress,
        dotScale = frame.dotScale,
        colors = colors,
        pathRebuildCount = geometry.orbitPathRebuildCount,
        haloAndEncoreColors = resolveHaloAndEncoreColors(frame.style),
        haloActiveFactor = frame.haloActiveFactor,
        haloRotationRad = frame.haloRotationRad,
        haloMaxOuterRadiusPx = haloSizing.maxOuterRadiusPx,
        activeEncoreRingCount = frame.encoreRings.size,
        activeSplashParticleCount = frame.particlePool.activeCount,
        beatVisualsMode = frame.beatVisualsMode,
        subtleVisualsAlpha = frame.subtleVisualsAlpha,
        fullParticlesAlpha = frame.fullParticlesAlpha
    )
}

/**
 * Layer 2: Frequency Halo around the Now Playing artwork (active in Subtle and Full modes; off in Off or reducedMotion).
 */
internal fun DrawScope.drawFrequencyHaloSlot(
    frame: BeatVisualDrawFrame,
    geometry: BeatVisualCachedGeometry
) {
    if (frame.reducedMotion || frame.subtleVisualsAlpha <= 0.001f) return
    if (frame.ringRadiusPx <= 4f || frame.ringAlpha <= 0.001f) return

    val sizing = computeHaloSizing(
        ringRadiusPx = frame.ringRadiusPx,
        nominalStartOffsetPx = frame.nominalHaloStartOffsetPx,
        nominalMinBarLengthPx = frame.nominalHaloMinBarLenPx,
        nominalDynamicBarLengthPx = frame.nominalHaloDynamicBarLenPx,
        strokeWidthPx = frame.haloStrokeWidthPx,
        screenWidthPx = frame.screenWidthPx,
        edgeMarginPx = frame.edgeMarginPx
    )
    if (sizing.maxBarLengthPx <= 0.1f || sizing.strokeWidthPx <= 0.1f) return

    val barValues = computeHaloBarBandValues(
        bands = frame.smoothedBands,
        outValues = geometry.haloBarBandValues
    )
    val haloColors = resolveHaloAndEncoreColors(frame.style)
    val isDark = frame.style.isDark
    val activeFactor = frame.haloActiveFactor.coerceIn(0f, 1f)
    val rotationOffsetRad = frame.haloRotationRad
    val startRadiusPx = frame.ringRadiusPx + sizing.startOffsetPx
    val layerAlpha = frame.ringAlpha * frame.subtleVisualsAlpha

    for (barIndex in 0 until HALO_BAR_COUNT) {
        val rawValue = barValues[barIndex].coerceIn(0f, 1f)
        val effectiveValue = (rawValue * activeFactor).coerceIn(0f, 1f)
        val barLenPx = computeHaloBarLengthPx(
            effectiveValue = effectiveValue,
            minBarLengthPx = sizing.minBarLengthPx,
            dynamicBarLengthPx = sizing.dynamicBarLengthPx
        )
        val barAlpha = (computeHaloBarAlpha(
            effectiveValue = effectiveValue,
            isDark = isDark
        ) * layerAlpha).coerceIn(0f, 1f)

        val angle = haloBarBaseAngleRad(barIndex, HALO_BAR_COUNT) + rotationOffsetRad
        val cosA = cos(angle)
        val sinA = sin(angle)

        val startX = frame.center.x + startRadiusPx * cosA
        val startY = frame.center.y + startRadiusPx * sinA
        val endRadiusPx = startRadiusPx + barLenPx
        val endX = frame.center.x + endRadiusPx * cosA
        val endY = frame.center.y + endRadiusPx * sinA

        val startOffset = Offset(startX, startY)
        val endOffset = Offset(endX, endY)

        if (!isDark) {
            drawLine(
                color = haloColors.haloInnerColor,
                start = startOffset,
                end = endOffset,
                strokeWidth = sizing.strokeWidthPx,
                cap = StrokeCap.Round,
                alpha = barAlpha,
                blendMode = haloColors.blendMode
            )
        } else {
            val gradEndOffset = if (barLenPx >= 0.5f) {
                endOffset
            } else {
                Offset(frame.center.x + (startRadiusPx + 0.5f) * cosA, frame.center.y + (startRadiusPx + 0.5f) * sinA)
            }
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(haloColors.haloInnerColor, haloColors.haloOuterColor),
                    start = startOffset,
                    end = gradEndOffset
                ),
                start = startOffset,
                end = endOffset,
                strokeWidth = sizing.strokeWidthPx,
                cap = StrokeCap.Round,
                alpha = barAlpha,
                blendMode = haloColors.blendMode
            )
        }
    }
}

/**
 * Layer 3: Encore Rings behind the Now Playing artwork (active in Subtle and Full modes; off in Off or reducedMotion).
 */
internal fun DrawScope.drawEncoreRingsSlot(
    frame: BeatVisualDrawFrame,
    geometry: BeatVisualCachedGeometry
) {
    if (frame.reducedMotion || frame.subtleVisualsAlpha <= 0.001f) return
    val rings = frame.encoreRings
    if (rings.isEmpty() || frame.ringRadiusPx <= 4f || frame.ringAlpha <= 0.001f) return

    val colors = resolveHaloAndEncoreColors(frame.style)
    val isDark = frame.style.isDark
    val layerAlpha = frame.ringAlpha * frame.subtleVisualsAlpha
    val canvasW = if (frame.canvasWidthPx > 0f) frame.canvasWidthPx else frame.screenWidthPx
    val canvasH = if (frame.canvasHeightPx > 0f) frame.canvasHeightPx else (frame.ringRadiusPx * 2f)

    for (i in rings.indices) {
        val ring = rings[i]
        val currentRadiusPx = frame.ringRadiusPx * ring.currentScale
        val edgeFadeFactor = computeEncoreRingEdgeFadeFactor(
            currentRadiusPx = currentRadiusPx,
            spawnRadiusPx = frame.ringRadiusPx,
            center = frame.center,
            canvasWidthPx = canvasW,
            canvasHeightPx = canvasH,
            maxAllowedOuterRadiusPx = frame.maxOuterRadiusPx
        )
        val alpha = (ring.currentAlpha(isDark = isDark, edgeFadeFactor = edgeFadeFactor) * layerAlpha).coerceIn(0f, 1f)
        if (alpha <= 0.001f) continue

        val strokeWidthPx = (ring.currentStrokeDp * frame.densityPxPerDp).coerceAtLeast(0.5f)
        buildCookiePath(
            path = geometry.encoreRingPath,
            centerX = frame.center.x,
            centerY = frame.center.y,
            radiusPx = currentRadiusPx,
            depthFraction = ring.spawnDepthFraction,
            steps = COOKIE_RING_STEPS,
            rotationAngleRad = ring.spawnSpinAngleRad
        )

        drawPath(
            path = geometry.encoreRingPath,
            color = colors.encoreRingColor,
            alpha = alpha,
            style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round),
            blendMode = colors.blendMode
        )
    }
}

/**
 * Layer 4 (outermost): Splash Particles flung off the spinning disc on beats (active ONLY when BeatVisualsMode is FULL).
 * - Shapes:
 *   - Bass -> circles `6-10dp`
 *   - Mid -> rounded squares `5-8dp` (corner `2dp`) rotating `90-180 deg/s`
 *   - High -> `3dp` dots, or (1 in 3) 4-lobe mini cookies at `5dp`
 * - Colors & Blending:
 *   - Light: `ink`, spawn opacity `0.30-0.50`, `BlendMode.SrcOver`, minimum size `3dp`, crisp edges.
 *   - Dark: random among visual color, `accentCool`, and `textPrimary`, spawn opacity `0.55-0.85`,
 *     additive blending (`BlendMode.Plus`).
 * - Fades and shrinks to 40% over lifetime (`700-1100ms`), fading out early near Canvas edges so particles
 *   stay inside the Canvas area between the top row and the title row.
 */
internal fun DrawScope.drawSplashParticlesSlot(
    frame: BeatVisualDrawFrame,
    geometry: BeatVisualCachedGeometry
) {
    if (frame.reducedMotion || frame.fullParticlesAlpha <= 0.001f) return
    val pool = frame.particlePool
    if (!pool.hasActiveParticles() || frame.ringAlpha <= 0.001f) return

    val drawStartNs = System.nanoTime()
    val isDark = frame.style.isDark
    val blendMode = resolveSplashParticleBlendMode(frame.style)
    val layerAlpha = frame.ringAlpha * frame.fullParticlesAlpha
    val canvasW = if (frame.canvasWidthPx > 0f) frame.canvasWidthPx else frame.screenWidthPx
    val canvasH = if (frame.canvasHeightPx > 0f) frame.canvasHeightPx else (frame.ringRadiusPx * 2f)
    val fadeMarginPx = PARTICLE_EDGE_FADE_MARGIN_DP * frame.densityPxPerDp
    val cornerRadiusPx = PARTICLE_MID_CORNER_RADIUS_DP * frame.densityPxPerDp

    for (slot in 0 until pool.capacity) {
        if (!pool.active[slot]) continue
        val u = pool.life[slot].coerceIn(0f, 1f)
        if (u >= 1.0f) continue

        // Shrink from 100% to 40% over lifetime; light mode enforces minimum size 3dp
        val lifeSizeFactor = 1.0f - (1.0f - PARTICLE_END_SIZE_FRACTION) * u
        val rawSizeDp = pool.size[slot] * lifeSizeFactor
        val effectiveSizeDp = if (!isDark) {
            max(PARTICLE_LIGHT_MIN_SIZE_DP, rawSizeDp)
        } else {
            max(1.2f, rawSizeDp)
        }
        val sizePx = effectiveSizeDp * frame.densityPxPerDp
        val radiusPx = sizePx * 0.5f

        val px = pool.x[slot]
        val py = pool.y[slot]

        val edgeFade = computeSplashParticleEdgeFade(
            px = px,
            py = py,
            radiusPx = radiusPx,
            canvasWidthPx = canvasW,
            canvasHeightPx = canvasH,
            fadeMarginPx = fadeMarginPx
        )
        if (edgeFade <= 0.001f) continue

        val spawnAlpha = computeSplashParticleSpawnAlpha(
            alphaRand = pool.spawnAlphaFactor[slot],
            isDark = isDark
        )
        val alpha = (spawnAlpha * (1.0f - u) * edgeFade * layerAlpha).coerceIn(0f, 1f)
        if (alpha <= 0.001f) continue

        val color = resolveSplashParticleColor(
            style = frame.style,
            colorIndex = pool.colorIndex[slot].toInt()
        )
        val pType = pool.type[slot]

        when (pType) {
            PARTICLE_TYPE_MID_ROUNDED_SQUARE -> {
                val cRad = min(cornerRadiusPx, radiusPx)
                val rotDeg = pool.rotation[slot]
                withTransform({
                    rotate(degrees = rotDeg, pivot = Offset(px, py))
                }) {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(px - radiusPx, py - radiusPx),
                        size = Size(sizePx, sizePx),
                        cornerRadius = CornerRadius(cRad, cRad),
                        alpha = alpha,
                        blendMode = blendMode
                    )
                }
            }
            PARTICLE_TYPE_HIGH_MINI_COOKIE -> {
                val rotRad = (pool.rotation[slot] * (PI / 180.0)).toFloat()
                buildFourLobeMiniCookiePath(
                    path = geometry.splashParticlePath,
                    centerX = px,
                    centerY = py,
                    radiusPx = radiusPx,
                    rotationAngleRad = rotRad
                )
                drawPath(
                    path = geometry.splashParticlePath,
                    color = color,
                    alpha = alpha,
                    blendMode = blendMode
                )
            }
            else -> {
                // PARTICLE_TYPE_BASS_CIRCLE or PARTICLE_TYPE_HIGH_DOT
                drawCircle(
                    color = color,
                    radius = radiusPx,
                    center = Offset(px, py),
                    alpha = alpha,
                    blendMode = blendMode
                )
            }
        }
    }

    pool.reportFrameDurationNs(System.nanoTime() - drawStartNs)
}
