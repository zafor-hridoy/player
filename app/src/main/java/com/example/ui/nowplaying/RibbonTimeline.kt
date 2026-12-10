package com.example.ui.nowplaying

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import com.example.data.media.NowPlayingArtworkProcessor
import com.example.ui.components.formatDuration
import com.example.ui.components.formatRemainingDuration
import com.example.ui.components.rememberIsAppForeground
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.PulseType
import com.example.ui.theme.ribbonBrush
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.foundation.layout.padding

internal const val RIBBON_STRAND_COUNT = 5
internal val RIBBON_WAVELENGTHS_DP = floatArrayOf(34f, 27f, 41f, 22f, 48f)
internal val RIBBON_AMPLITUDE_FACTORS = floatArrayOf(1.00f, 0.80f, 0.62f, 0.45f, 0.30f)
internal val RIBBON_PHASE_OFFSETS_RAD = floatArrayOf(0f, 1.1f, 2.3f, 3.4f, 4.6f)
internal val RIBBON_SPEED_CYCLES_PER_SEC = floatArrayOf(0.9f, 1.15f, 0.75f, 1.35f, 0.6f)
internal val RIBBON_STROKE_WIDTHS_DP = floatArrayOf(2.2f, 1.8f, 1.5f, 1.2f, 1.0f)
internal val RIBBON_STROKE_ALPHAS = floatArrayOf(1.0f, 0.72f, 0.52f, 0.36f, 0.22f)

internal const val RIBBON_BASE_AMPLITUDE_DP = 1.5f
internal const val RIBBON_BEAT_AMPLITUDE_DP = 9f
internal const val RIBBON_SAMPLE_STEP_DP = 2f
internal const val RIBBON_START_TAPER_DP = 12f
internal const val RIBBON_END_TAPER_DP = 20f
internal const val RIBBON_ATTACK_MS = 60f
internal const val RIBBON_RELEASE_MS = 240f
internal const val RIBBON_PAUSE_SETTLE_MS = 450f
internal const val RIBBON_PLAY_GROW_MS = 500f
internal const val RIBBON_SCRUB_FLATTEN_MS = 150f

val NowPlayingSpring = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.75f, stiffness = 380f)

@Immutable
internal data class RibbonMotionState(
    val smoothedEnergy: Float = 0f,
    val activeGate: Float = 0f,
    val amplitudeDp: Float = 0f,
    val strandPhasesRad: FloatArray = FloatArray(RIBBON_STRAND_COUNT)
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RibbonMotionState) return false
        return smoothedEnergy == other.smoothedEnergy &&
            activeGate == other.activeGate &&
            amplitudeDp == other.amplitudeDp &&
            strandPhasesRad.contentEquals(other.strandPhasesRad)
    }

    override fun hashCode(): Int {
        var result = smoothedEnergy.hashCode()
        result = 31 * result + activeGate.hashCode()
        result = 31 * result + amplitudeDp.hashCode()
        result = 31 * result + strandPhasesRad.contentHashCode()
        return result
    }
}

/**
 * Maps pointer [x] onto normalized [0f, 1f] progress between [startX] and [startX] + [width].
 */
internal fun computeScrubProgress(x: Float, startX: Float, width: Float): Float {
    if (width <= 0f) return 0f
    return ((x - startX) / width).coerceIn(0f, 1f)
}

/**
 * Smoothstep taper T(x): 0 -> 1 over first [startTaperPx] (12dp) and 1 -> 0 over last [endTaperPx] (20dp).
 */
internal fun computeRibbonTaper(
    dx: Float,
    playedLengthPx: Float,
    startTaperPx: Float,
    endTaperPx: Float
): Float {
    if (playedLengthPx <= 0f || dx <= 0f || dx >= playedLengthPx) return 0f
    val startLinear = if (startTaperPx > 0f) (dx / startTaperPx).coerceIn(0f, 1f) else 1f
    val endLinear = if (endTaperPx > 0f) ((playedLengthPx - dx) / endTaperPx).coerceIn(0f, 1f) else 1f
    val s = startLinear * startLinear * (3f - 2f * startLinear)
    val e = endLinear * endLinear * (3f - 2f * endLinear)
    return (s * e).coerceIn(0f, 1f)
}

/**
 * Advances 5-strand ribbon amplitude (`A = 1.5dp + 9dp * E_smooth`, 60ms attack / 240ms release,
 * 450ms pause settle, 500ms play regrow, 150ms scrub flatten) and rightward phase progression.
 */
internal fun stepRibbonMotion(
    state: RibbonMotionState,
    rawEnergy: Float,
    isPlaying: Boolean,
    isScrubbing: Boolean,
    dtMs: Float,
    reducedMotion: Boolean = false
): RibbonMotionState {
    if (reducedMotion) {
        return RibbonMotionState(
            smoothedEnergy = 0f,
            activeGate = 0f,
            amplitudeDp = 0f,
            strandPhasesRad = state.strandPhasesRad.copyOf()
        )
    }
    val dt = dtMs.coerceIn(0f, 100f)
    val clampedRaw = rawEnergy.coerceIn(0f, 1f)

    val tauMs = if (clampedRaw >= state.smoothedEnergy) RIBBON_ATTACK_MS else RIBBON_RELEASE_MS
    val alpha = if (dt <= 0f) 0f else (1f - exp(-dt / tauMs)).coerceIn(0f, 1f)
    val nextEnergy = (state.smoothedEnergy + alpha * (clampedRaw - state.smoothedEnergy)).coerceIn(0f, 1f)

    val nextGate = when {
        isScrubbing -> (state.activeGate - dt / RIBBON_SCRUB_FLATTEN_MS).coerceIn(0f, 1f)
        !isPlaying -> (state.activeGate - dt / RIBBON_PAUSE_SETTLE_MS).coerceIn(0f, 1f)
        else -> (state.activeGate + dt / RIBBON_PLAY_GROW_MS).coerceIn(0f, 1f)
    }

    val nextAmplitudeDp = (RIBBON_BASE_AMPLITUDE_DP + RIBBON_BEAT_AMPLITUDE_DP * nextEnergy) * nextGate
    val twoPi = (2.0 * PI).toFloat()
    val nextPhases = state.strandPhasesRad.copyOf()
    if (isPlaying && !isScrubbing && dt > 0f) {
        val dtSec = dt / 1000f
        for (i in 0 until RIBBON_STRAND_COUNT) {
            var p = nextPhases[i] - twoPi * RIBBON_SPEED_CYCLES_PER_SEC[i] * dtSec
            while (p <= -twoPi) p += twoPi
            while (p > 0f) p -= twoPi
            nextPhases[i] = p
        }
    }

    return RibbonMotionState(
        smoothedEnergy = nextEnergy,
        activeGate = nextGate,
        amplitudeDp = nextAmplitudeDp,
        strandPhasesRad = nextPhases
    )
}

internal fun computeRibbonStrandY(
    strandIndex: Int,
    centerY: Float,
    dx: Float,
    playedLengthPx: Float,
    baseAmplitudePx: Float,
    wavelengthPx: Float,
    dynamicPhaseRad: Float,
    startTaperPx: Float,
    endTaperPx: Float
): Float {
    val taper = computeRibbonTaper(dx, playedLengthPx, startTaperPx, endTaperPx)
    val k = RIBBON_AMPLITUDE_FACTORS[strandIndex]
    val strandAmp = baseAmplitudePx * k
    if (taper <= 0f || strandAmp <= 0f || wavelengthPx <= 0f) return centerY
    val staticPhi = RIBBON_PHASE_OFFSETS_RAD[strandIndex]
    val angle = (2.0 * PI * dx / wavelengthPx + staticPhi + dynamicPhaseRad).toFloat()
    return centerY + strandAmp * taper * sin(angle)
}

/**
 * Reuses [path] (`rewind()`, never reallocates) to trace strand [strandIndex], sampled every [stepPx] (2dp).
 */
internal fun buildRibbonStrandPath(
    path: Path,
    strandIndex: Int,
    startX: Float,
    centerY: Float,
    playedLengthPx: Float,
    stepPx: Float,
    baseAmplitudePx: Float,
    wavelengthPx: Float,
    dynamicPhaseRad: Float,
    startTaperPx: Float,
    endTaperPx: Float
) {
    path.rewind()
    if (playedLengthPx <= 0.5f) return
    path.moveTo(startX, centerY)
    val k = RIBBON_AMPLITUDE_FACTORS[strandIndex]
    if (baseAmplitudePx * k <= 0.05f) {
        path.lineTo(startX + playedLengthPx, centerY)
        return
    }
    val safeStep = stepPx.coerceAtLeast(1f)
    var dx = safeStep
    while (dx < playedLengthPx) {
        val y = computeRibbonStrandY(
            strandIndex = strandIndex,
            centerY = centerY,
            dx = dx,
            playedLengthPx = playedLengthPx,
            baseAmplitudePx = baseAmplitudePx,
            wavelengthPx = wavelengthPx,
            dynamicPhaseRad = dynamicPhaseRad,
            startTaperPx = startTaperPx,
            endTaperPx = endTaperPx
        )
        path.lineTo(startX + dx, y)
        dx += safeStep
    }
    path.lineTo(startX + playedLengthPx, centerY)
}

/**
 * Now Playing 5-Strand Ribbon Timeline seek bar:
 * - 1 Canvas with `drawWithCache`, 5 reused `Path` objects (`rewind()`), 40dp visual height inside 48dp touch target
 * - Played part: 5 smooth sine strands moving right (`A = 1.5dp + 9dp * E_smooth`), Light = ink, Dark = gradient `accent -> accentCool`
 * - Unplayed: flat 2dp (`outline` / `glassBorder`); Scrub flattens 150ms to 4dp line + 22dp playhead + time bubble + 10s haptic
 * - Seeks ONCE on drag release or tap; never during drag or from playback position updates.
 */
@Composable
fun RibbonTimeline(
    playbackPositionFlow: StateFlow<Long>,
    durationMs: Long,
    trackUri: String,
    isPlaying: Boolean,
    isForeground: Boolean,
    songAccent: Color,
    onSeekTo: (Long) -> Unit,
    onScrubStateChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    framePositionState: State<Long>? = null,
    reactiveEnergyProvider: () -> Float = { 0f },
    onScrubProgressChanged: (Float) -> Unit = {},
    onScrubReleased: (Float) -> Unit = {}
) {
    val context = LocalContext.current
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val safeDuration = durationMs.coerceAtLeast(1L)
    val latestDuration by rememberUpdatedState(safeDuration)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val latestOnScrubChanged by rememberUpdatedState(onScrubStateChanged)
    val latestOnScrubProgressChanged by rememberUpdatedState(onScrubProgressChanged)
    val latestOnScrubReleased by rememberUpdatedState(onScrubReleased)
    val latestEnergyProvider by rememberUpdatedState(reactiveEnergyProvider)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestAccentState = rememberUpdatedState(songAccent)

    val playheadGlowBmp by produceState<ImageBitmap?>(
        initialValue = NowPlayingArtworkProcessor.getCachedPlayheadGlowBitmap()
    ) {
        value = NowPlayingArtworkProcessor.getOrCreatePlayheadGlowBitmap(context)
    }

    // Throttled position collector for numeric elapsed/remaining labels (no seek side effects)
    val positionMs by produceState(initialValue = playbackPositionFlow.value, key1 = playbackPositionFlow) {
        var lastEmitNs = 0L
        playbackPositionFlow.collect { ms ->
            val now = System.nanoTime()
            val isJump = abs(ms - value) > 200L
            if (isJump || ms == 0L || now - lastEmitNs >= 33_333_333L) {
                lastEmitNs = now
                value = ms
            }
        }
    }

    var isScrubbing by remember(trackUri) { mutableStateOf(false) }
    var scrubProgress by remember(trackUri) { mutableFloatStateOf(0f) }
    var lastHapticBucket by remember(trackUri) { mutableLongStateOf(-1L) }
    var holdSeekTargetMs by remember(trackUri) { mutableStateOf<Long?>(null) }
    var holdSeekSetAtMs by remember(trackUri) { mutableLongStateOf(0L) }

    val tapAnimProgress = remember(trackUri) { Animatable(0f) }
    var isTapAnimating by remember(trackUri) { mutableStateOf(false) }

    // Continuous 60fps 5-strand motion state (read ONLY inside drawWithCache so Canvas never recomposes)
    val motionState = remember(trackUri) {
        mutableStateOf(
            RibbonMotionState(
                smoothedEnergy = 0f,
                activeGate = if (isPlaying && !reducedMotion) 1f else 0f,
                amplitudeDp = if (isPlaying && !reducedMotion) RIBBON_BASE_AMPLITUDE_DP else 0f
            )
        )
    }

    LaunchedEffect(trackUri, isPlaying, isScrubbing, isForeground, reducedMotion) {
        if (reducedMotion) {
            motionState.value = stepRibbonMotion(
                state = motionState.value,
                rawEnergy = 0f,
                isPlaying = false,
                isScrubbing = false,
                dtMs = 100f,
                reducedMotion = true
            )
            return@LaunchedEffect
        }
        var prevNs = 0L
        while (isActive) {
            withFrameNanos { nowNs ->
                val dtMs = if (prevNs == 0L) 16.67f else ((nowNs - prevNs) / 1_000_000f)
                prevNs = nowNs
                val rawE = if (latestIsPlaying && !isScrubbing) latestEnergyProvider() else 0f
                val next = stepRibbonMotion(
                    state = motionState.value,
                    rawEnergy = rawE,
                    isPlaying = latestIsPlaying && isForeground,
                    isScrubbing = isScrubbing,
                    dtMs = dtMs,
                    reducedMotion = false
                )
                motionState.value = next
            }
            val cur = motionState.value
            val settledFlat = (!latestIsPlaying || isScrubbing) && cur.activeGate <= 0f && cur.amplitudeDp <= 0f
            if (!isForeground || settledFlat) {
                break
            }
        }
    }

    val scrubFlatWidthDp by animateDpAsState(
        targetValue = if (isScrubbing) 4.dp else 2.2.dp,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "ribbon_scrub_width"
    )
    val playheadDiameterDp by animateDpAsState(
        targetValue = if (isScrubbing) 22.dp else 14.dp,
        animationSpec = if (isScrubbing) tween(durationMillis = 120) else MotionTokens.tabSpringSpec(),
        label = "ribbon_playhead_size"
    )

    val scrubFlatWidthState = rememberUpdatedState(scrubFlatWidthDp)
    val playheadSizeState = rememberUpdatedState(playheadDiameterDp)
    val isScrubbingState = rememberUpdatedState(isScrubbing)

    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    var trackHeightPx by remember { mutableFloatStateOf(1f) }
    val trackInsetPx = with(density) { 8.dp.toPx() }
    val fingerBubbleGapPx = with(density) { 12.dp.toPx() }

    val activePlaybackProgress = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    val heldTargetMs = holdSeekTargetMs
    val heldProgress = heldTargetMs?.let { (it.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f) }
    val shownProgress = when {
        isScrubbing -> scrubProgress
        isTapAnimating -> tapAnimProgress.value
        heldProgress != null -> heldProgress
        else -> activePlaybackProgress
    }
    val displayedPosMs = if (isScrubbing || isTapAnimating || heldTargetMs != null) {
        heldTargetMs?.takeIf { !isScrubbing && !isTapAnimating }
            ?: (shownProgress * safeDuration).toLong().coerceIn(0L, safeDuration)
    } else {
        positionMs.coerceIn(0L, safeDuration)
    }

    LaunchedEffect(positionMs, holdSeekTargetMs) {
        val held = holdSeekTargetMs ?: return@LaunchedEffect
        val elapsedSinceRelease = android.os.SystemClock.elapsedRealtime() - holdSeekSetAtMs
        // Require brief settle grace (200ms) so optimistic frame-0 writes don't clear the hold prematurely;
        // once the player actually reports within 1s of target, release the hold.
        if (elapsedSinceRelease >= 200L && abs(positionMs - held) <= 1_000L) {
            holdSeekTargetMs = null
        }
    }
    LaunchedEffect(holdSeekTargetMs, holdSeekSetAtMs) {
        if (holdSeekTargetMs != null) {
            kotlinx.coroutines.delay(3_000L)
            holdSeekTargetMs = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("now_playing_timeline")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onSizeChanged { sz ->
                    if (sz.width > 0) trackWidthPx = sz.width.toFloat()
                    if (sz.height > 0) trackHeightPx = sz.height.toFloat()
                }
                .focusable()
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown) {
                        val stepMs = 5_000L
                        val curMs = (shownProgress * latestDuration).toLong()
                        when (ev.key) {
                            Key.DirectionRight -> {
                                latestOnSeekTo((curMs + stepMs).coerceIn(0L, latestDuration))
                                true
                            }
                            Key.DirectionLeft -> {
                                latestOnSeekTo((curMs - stepMs).coerceIn(0L, latestDuration))
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                }
                .semantics(mergeDescendants = true) {
                    contentDescription = "Seek"
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = shownProgress,
                        range = 0f..1f
                    )
                    setProgress { target ->
                        val clamped = target.coerceIn(0f, 1f)
                        val delta = clamped - shownProgress
                        val targetMs = if (abs(delta) in 0.001f..0.06f && latestDuration > 25_000L) {
                            val step = if (delta > 0f) 5_000L else -5_000L
                            ((shownProgress * latestDuration).toLong() + step).coerceIn(0L, latestDuration)
                        } else {
                            (clamped * latestDuration).toLong().coerceIn(0L, latestDuration)
                        }
                        holdSeekTargetMs = targetMs
                        holdSeekSetAtMs = android.os.SystemClock.elapsedRealtime()
                        com.example.diagnostics.AppDiagnosticsLog.log(
                            com.example.diagnostics.DiagCategory.SEEK,
                            "ui a11y seek target=${targetMs}ms dur=${latestDuration}ms"
                        )
                        latestOnSeekTo(targetMs)
                        true
                    }
                }
                .pointerInput(trackInsetPx) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // Claim touches inside the 48dp timeline area immediately so parent
                        // NowPlayingSheet drag-to-close never steals horizontal timeline drags.
                        down.consume()
                        val startPos = down.position
                        val usableW = (size.width.toFloat() - 2f * trackInsetPx).coerceAtLeast(1f)
                        var dragged = false
                        var latestX = startPos.x

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break

                            if (!change.pressed) {
                                change.consume()
                                if (dragged) {
                                    val finalProg = computeScrubProgress(latestX, trackInsetPx, usableW)
                                    val targetMs = (finalProg * latestDuration).toLong().coerceIn(0L, latestDuration)
                                    holdSeekTargetMs = targetMs
                                    holdSeekSetAtMs = android.os.SystemClock.elapsedRealtime()
                                    isScrubbing = false
                                    com.example.diagnostics.AppDiagnosticsLog.log(
                                        com.example.diagnostics.DiagCategory.SEEK,
                                        "ui drag release target=${targetMs}ms dur=${latestDuration}ms"
                                    )
                                    latestOnScrubProgressChanged(finalProg)
                                    latestOnScrubChanged(false)
                                    latestOnScrubReleased(finalProg)
                                    latestOnSeekTo(targetMs)
                                } else {
                                    // Tap without dragging: glide playhead smoothly (200ms) and seek once
                                    val tapProg = computeScrubProgress(latestX, trackInsetPx, usableW)
                                    val targetMs = (tapProg * latestDuration).toLong().coerceIn(0L, latestDuration)
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    holdSeekTargetMs = targetMs
                                    holdSeekSetAtMs = android.os.SystemClock.elapsedRealtime()
                                    com.example.diagnostics.AppDiagnosticsLog.log(
                                        com.example.diagnostics.DiagCategory.SEEK,
                                        "ui tap seek target=${targetMs}ms dur=${latestDuration}ms"
                                    )
                                    latestOnScrubProgressChanged(tapProg)
                                    latestOnScrubReleased(tapProg)
                                    latestOnSeekTo(targetMs)
                                    scope.launch {
                                        isTapAnimating = true
                                        tapAnimProgress.snapTo(shownProgress)
                                        tapAnimProgress.animateTo(
                                            targetValue = tapProg,
                                            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                                        )
                                        isTapAnimating = false
                                    }
                                }
                                break
                            }

                            change.consume()
                            val moveDist = abs(change.position.x - startPos.x)
                            if (!dragged && moveDist > slop) {
                                dragged = true
                                isScrubbing = true
                                val initProg = computeScrubProgress(change.position.x, trackInsetPx, usableW)
                                scrubProgress = initProg
                                latestOnScrubChanged(true)
                                latestOnScrubProgressChanged(initProg)
                                lastHapticBucket = (initProg * latestDuration).toLong() / 10_000L
                            }

                            if (dragged) {
                                latestX = change.position.x
                                val nextProg = computeScrubProgress(latestX, trackInsetPx, usableW)
                                scrubProgress = nextProg
                                latestOnScrubProgressChanged(nextProg)
                                val bucket = (nextProg * latestDuration).toLong() / 10_000L
                                if (bucket != lastHapticBucket) {
                                    lastHapticBucket = bucket
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            } else {
                                latestX = change.position.x
                            }
                        }
                    }
                }
                .testTag("ribbon_timeline"),
            contentAlignment = Alignment.Center
        ) {
            if (isScrubbing && trackWidthPx > 1f) {
                val usableW = (trackWidthPx - 2f * trackInsetPx).coerceAtLeast(1f)
                val fingerX = trackInsetPx + scrubProgress * usableW
                val targetMs = (scrubProgress * safeDuration).toLong().coerceIn(0L, safeDuration)
                val bubbleLabel = formatDuration(targetMs)
                val approxHalfBubblePx = with(density) { 28.dp.toPx() }
                val bubbleCenterOffsetY = -(trackHeightPx * 0.5f + fingerBubbleGapPx).roundToInt()
                val clampedOffsetX = (fingerX - trackWidthPx * 0.5f)
                    .coerceIn(
                        -trackWidthPx * 0.5f + approxHalfBubblePx,
                        trackWidthPx * 0.5f - approxHalfBubblePx
                    )
                    .roundToInt()

                Popup(
                    alignment = Alignment.Center,
                    offset = IntOffset(x = clampedOffsetX, y = bubbleCenterOffsetY)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(tokens.scrubBubbleBg)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = bubbleLabel,
                            style = PulseType.tabularLabel,
                            color = tokens.scrubBubbleText,
                            maxLines = 1
                        )
                    }
                }
            }

            // Visual ribbon canvas (40dp visual height centered inside 48dp touch area)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .drawWithCache {
                        val strandPaths = Array(RIBBON_STRAND_COUNT) { Path() }
                        val wavelengthsPx = FloatArray(RIBBON_STRAND_COUNT) { i ->
                            RIBBON_WAVELENGTHS_DP[i].dp.toPx()
                        }
                        val strandStrokes = Array(RIBBON_STRAND_COUNT) { i ->
                            Stroke(
                                width = RIBBON_STROKE_WIDTHS_DP[i].dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        }
                        val stepPx = RIBBON_SAMPLE_STEP_DP.dp.toPx()
                        val startTaperPx = RIBBON_START_TAPER_DP.dp.toPx()
                        val endTaperPx = RIBBON_END_TAPER_DP.dp.toPx()
                        val unplayedWidthPx = 2.dp.toPx()
                        val glowPadPx = 10.dp.toPx()

                        onDrawBehind {
                            val usableW = (size.width - 2f * trackInsetPx).coerceAtLeast(1f)
                            val startX = trackInsetPx
                            val endX = startX + usableW
                            val centerY = size.height / 2f

                            val heldLive = holdSeekTargetMs?.let {
                                (it.toFloat() / latestDuration.toFloat()).coerceIn(0f, 1f)
                            }
                            val liveProgress = when {
                                isScrubbingState.value -> scrubProgress
                                isTapAnimating -> tapAnimProgress.value
                                heldLive != null -> heldLive
                                framePositionState != null ->
                                    (framePositionState.value.toFloat() / latestDuration.toFloat()).coerceIn(0f, 1f)
                                else -> activePlaybackProgress
                            }

                            val playheadX = startX + usableW * liveProgress.coerceIn(0f, 1f)
                            val motion = motionState.value

                            // 1) Unplayed flat 2dp track (right of playhead)
                            if (endX - playheadX > 0.5f) {
                                drawLine(
                                    color = tokens.unplayedTrack,
                                    start = Offset(playheadX, centerY),
                                    end = Offset(endX, centerY),
                                    strokeWidth = unplayedWidthPx,
                                    cap = StrokeCap.Round
                                )
                            }

                            // 2) Played 5-strand ribbon (or flattened 4dp line when scrubbing)
                            val playedLen = (playheadX - startX).coerceAtLeast(0f)
                            if (playedLen > 0.5f) {
                                val scrubLineW = scrubFlatWidthState.value.toPx()
                                if (isScrubbingState.value && motion.amplitudeDp <= 0.05f) {
                                    if (tokens.isDark) {
                                        drawLine(
                                            brush = tokens.ribbonBrush(
                                                startX = startX,
                                                endX = playheadX,
                                                songAccent = latestAccentState.value
                                            ),
                                            start = Offset(startX, centerY),
                                            end = Offset(playheadX, centerY),
                                            strokeWidth = scrubLineW,
                                            cap = StrokeCap.Round
                                        )
                                    } else {
                                        drawLine(
                                            color = tokens.ink,
                                            start = Offset(startX, centerY),
                                            end = Offset(playheadX, centerY),
                                            strokeWidth = scrubLineW,
                                            cap = StrokeCap.Round
                                        )
                                    }
                                } else {
                                    val baseAmpPx = motion.amplitudeDp.dp.toPx()
                                    val darkBrush: Brush? = if (tokens.isDark) {
                                        tokens.ribbonBrush(
                                            startX = startX,
                                            endX = playheadX,
                                            songAccent = latestAccentState.value
                                        )
                                    } else null

                                    // Draw back-to-front so primary strand 0 (alpha 1.0) sits crisply on top
                                    for (i in RIBBON_STRAND_COUNT - 1 downTo 0) {
                                        buildRibbonStrandPath(
                                            path = strandPaths[i],
                                            strandIndex = i,
                                            startX = startX,
                                            centerY = centerY,
                                            playedLengthPx = playedLen,
                                            stepPx = stepPx,
                                            baseAmplitudePx = baseAmpPx,
                                            wavelengthPx = wavelengthsPx[i],
                                            dynamicPhaseRad = motion.strandPhasesRad[i],
                                            startTaperPx = startTaperPx,
                                            endTaperPx = endTaperPx
                                        )
                                        val strandAlpha = RIBBON_STROKE_ALPHAS[i]
                                        if (darkBrush != null) {
                                            drawPath(
                                                path = strandPaths[i],
                                                brush = darkBrush,
                                                alpha = strandAlpha,
                                                style = strandStrokes[i]
                                            )
                                        } else {
                                            drawPath(
                                                path = strandPaths[i],
                                                color = tokens.ink.copy(alpha = strandAlpha),
                                                style = strandStrokes[i]
                                            )
                                        }
                                    }
                                }
                            }

                            // 3) Playhead (14dp -> 22dp scrub, scale = 1.0 + 0.18 * E) + Dark accent glow
                            val ePulse = if (latestIsPlaying && !isScrubbingState.value && !reducedMotion) {
                                motion.smoothedEnergy
                            } else 0f
                            val pulseScale = 1f + 0.18f * ePulse
                            val baseRadius = (playheadSizeState.value.toPx() * 0.5f) * pulseScale

                            if (tokens.isDark) {
                                val gBmp = playheadGlowBmp
                                val glowAlpha = (0.35f + 0.40f * ePulse).coerceIn(0f, 1f)
                                if (gBmp != null) {
                                    val drawSize = ((baseRadius + glowPadPx) * 2f).roundToInt().coerceAtLeast(4)
                                    drawImage(
                                        image = gBmp,
                                        dstOffset = IntOffset(
                                            x = (playheadX - drawSize * 0.5f).roundToInt(),
                                            y = (centerY - drawSize * 0.5f).roundToInt()
                                        ),
                                        dstSize = IntSize(drawSize, drawSize),
                                        alpha = glowAlpha,
                                        colorFilter = ColorFilter.tint(latestAccentState.value)
                                    )
                                } else {
                                    drawCircle(
                                        color = latestAccentState.value.copy(alpha = glowAlpha * 0.45f),
                                        radius = baseRadius + glowPadPx,
                                        center = Offset(playheadX, centerY)
                                    )
                                }
                            }

                            drawCircle(
                                color = if (tokens.isDark) tokens.textPrimary else tokens.ink,
                                radius = baseRadius,
                                center = Offset(playheadX, centerY)
                            )
                        }
                    }
            ) {}
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("now_playing_times"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatDuration(displayedPosMs),
                style = PulseType.tabularCaption,
                color = tokens.textSecondary,
                maxLines = 1
            )
            Text(
                text = formatRemainingDuration(displayedPosMs, safeDuration),
                style = PulseType.tabularCaption,
                color = tokens.textSecondary,
                maxLines = 1
            )
        }
    }
}

/**
 * Compact 3-strand ribbon indicator (16x12dp, no playhead) for active playing song rows
 * and the Queue sheet "Now playing" row.
 */
@Composable
fun MiniRibbonIndicator(
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val isForeground = rememberIsAppForeground()
    val active = isPlaying && isForeground && !reducedMotion

    val phase = if (active) {
        val transition = rememberInfiniteTransition(label = "mini_ribbon_phase")
        val p by transition.animateFloat(
            initialValue = 0f,
            targetValue = -(2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "mini_ribbon_p"
        )
        p
    } else {
        0f
    }

    Canvas(
        modifier = modifier
            .size(width = 16.dp, height = 12.dp)
            .drawWithCache {
                val paths = Array(3) { Path() }
                val strokes = Array(3) { i ->
                    Stroke(
                        width = when (i) {
                            0 -> 1.6.dp.toPx()
                            1 -> 1.25.dp.toPx()
                            else -> 0.95.dp.toPx()
                        },
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                }
                val alphas = floatArrayOf(1.0f, 0.65f, 0.36f)
                val phaseOffsets = floatArrayOf(0f, 1.4f, 2.9f)
                val ampFactors = floatArrayOf(1.0f, 0.72f, 0.45f)

                onDrawBehind {
                    val w = size.width
                    val centerY = size.height / 2f
                    val ampPx = if (active) size.height * 0.34f else size.height * 0.14f
                    val stepPx = 1.5.dp.toPx().coerceAtLeast(1f)
                    val brush = if (tokens.isDark) {
                        tokens.ribbonBrush(startX = 0f, endX = w)
                    } else null

                    for (i in 2 downTo 0) {
                        val p = paths[i]
                        p.rewind()
                        var x = 0f
                        var first = true
                        while (x <= w + 0.1f) {
                            val cx = x.coerceAtMost(w)
                            val t = (cx / w).coerceIn(0f, 1f)
                            val taper = sin(t * PI).toFloat()
                            val y = centerY + (ampPx * ampFactors[i]) * taper *
                                sin((2.0 * PI * t * 1.35 + phaseOffsets[i] + phase).toFloat())
                            if (first) {
                                p.moveTo(cx, y)
                                first = false
                            } else {
                                p.lineTo(cx, y)
                            }
                            if (cx >= w) break
                            x += stepPx
                        }
                        if (brush != null) {
                            drawPath(
                                path = p,
                                brush = brush,
                                alpha = alphas[i],
                                style = strokes[i]
                            )
                        } else {
                            drawPath(
                                path = p,
                                color = tokens.ink.copy(alpha = alphas[i]),
                                style = strokes[i]
                            )
                        }
                    }
                }
            }
    ) {}
}
