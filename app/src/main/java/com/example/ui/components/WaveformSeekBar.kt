package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.media.WaveformAnalyzer
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseThemeTokens
import com.example.ui.theme.SignatureGradientEnd
import com.example.ui.theme.SignatureGradientStart
import com.example.ui.theme.TabularTimeStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

private val ScrubBubbleTextStyle = TextStyle(
    fontFamily = InterFontFamily,
    fontWeight = FontWeight.Medium,
    fontSize = 13.sp,
    lineHeight = 16.sp,
    fontFeatureSettings = "tnum"
)

/**
 * 2 & 4) Signature 60-bar Real-Loudness Waveform Seek Bar for Now Playing:
 * - Draws all 60 vertical rounded bars (3dp wide, 2dp gap, 4..28dp tall, 36dp waveform height)
 *   in ONE single `drawWithCache` canvas pass.
 * - Real audio RMS loudness decoded once in the background and cached to disk per song.
 * - Bars start/collapse at 6dp and animate left-to-right with 15ms stagger (spring 0.8, 400).
 * - Played bars: signature gradient (#8B7CFF -> #3FE0C5); unplayed: textSecondary @ 30%.
 * - Active playhead bar gently pulses scaleY 1.0 <-> 1.15 (600ms loop) only while playing.
 * - Drag/scrub: 1.35x spring scale, ±6 bar bell curve (nearest bar 1.6x), floating time bubble
 *   12dp above finger (surfaceRaised, radius 10dp, Inter 500 13sp tabular), 10s haptic ticks,
 *   live elapsed/remaining updates, and notifies parent to dim/scale artwork.
 * - Tap anywhere animates fill (fast 180ms) and seeks immediately.
 * - Accessible slider ("Seek", TalkBack-adjustable, ±5s arrow/volume keys).
 */
@Composable
fun WaveformSeekBar(
    playbackPositionFlow: StateFlow<Long>,
    durationMs: Long,
    trackUri: String,
    isPlaying: Boolean,
    isForeground: Boolean,
    onSeekTo: (Long) -> Unit,
    onScrubStateChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    val safeDuration = durationMs.coerceAtLeast(1L)
    val latestDuration by rememberUpdatedState(safeDuration)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val latestOnScrubChanged by rememberUpdatedState(onScrubStateChanged)

    // Throttled position collector (<= 30 updates/s, isolated strictly to WaveformSeekBar)
    val positionMs by produceState(initialValue = playbackPositionFlow.value, key1 = playbackPositionFlow) {
        var lastEmitNs = 0L
        playbackPositionFlow.collect { ms ->
            val now = System.nanoTime()
            if (now - lastEmitNs >= 33_333_333L || ms == 0L) {
                lastEmitNs = now
                value = ms
            }
        }
    }

    // Real audio RMS peaks loaded once in background & cached to disk
    var targetPeaks by remember(trackUri) { mutableStateOf<FloatArray?>(null) }
    // Single reveal clock (ms) driving all 60 bars with 15ms stagger in one Canvas draw pass
    val revealClockMs = remember { Animatable(0f) }

    LaunchedEffect(trackUri) {
        // Collapse bars to uniform 6dp immediately on track change
        targetPeaks = null
        revealClockMs.snapTo(0f)
        val peaks = WaveformAnalyzer.getOrAnalyze(context, trackUri)
        targetPeaks = peaks
        if (reducedMotion) {
            revealClockMs.snapTo(1500f)
        } else {
            // Brief frame so collapse is visible on fast track skips, then regrow left-to-right
            delay(16L)
            val totalMs = (WaveformAnalyzer.BAR_COUNT - 1) * 15f + 420f
            revealClockMs.animateTo(
                targetValue = totalMs,
                animationSpec = tween(durationMillis = totalMs.toInt(), easing = LinearEasing)
            )
        }
    }

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    var lastTenSecMark by remember { mutableIntStateOf(-1) }

    LaunchedEffect(trackUri) {
        if (isScrubbing) {
            isScrubbing = false
            latestOnScrubChanged(false)
        }
        lastTenSecMark = -1
    }

    DisposableEffect(Unit) {
        onDispose {
            latestOnScrubChanged(false)
        }
    }

    val rawProgress = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    // Single animated progress value: instant follow while scrubbing, fast (180ms) on tap/playback
    val displayedProgress by animateFloatAsState(
        targetValue = if (isScrubbing) scrubFraction else rawProgress,
        animationSpec = when {
            isScrubbing -> tween(durationMillis = 16, easing = LinearEasing)
            reducedMotion -> tween(durationMillis = MotionTokens.ReducedFade)
            else -> MotionTokens.standardTween(MotionTokens.Fast)
        },
        label = "waveform_progress"
    )

    // Whole-waveform vertical scale on touch down: 1.0x -> 1.35x with spring (dropped in reduced motion)
    val scrubScaleY by animateFloatAsState(
        targetValue = if (isScrubbing && !reducedMotion) 1.35f else 1f,
        animationSpec = if (reducedMotion) {
            tween(MotionTokens.ReducedFade)
        } else {
            MotionTokens.springSpec()
        },
        label = "waveform_scrub_scale_y"
    )

    // Bell-curve activation blend (0..1) so lifting bars smoothly engage & settle with spring
    val bellStrength by animateFloatAsState(
        targetValue = if (isScrubbing && !reducedMotion) 1f else 0f,
        animationSpec = if (reducedMotion) {
            tween(MotionTokens.ReducedFade)
        } else {
            MotionTokens.springSpec()
        },
        label = "waveform_bell_strength"
    )

    // Playhead active-bar pulse: ONLY that one bar animates scaleY 1.0 <-> 1.15 over 600ms while playing
    val playheadPulse = if (isPlaying && isForeground && !isScrubbing && !reducedMotion) {
        val inf = rememberInfiniteTransition(label = "waveform_playhead_pulse")
        val v by inf.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.15f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "waveform_playhead_scale"
        )
        v
    } else {
        1.0f
    }

    val displayedMs = if (isScrubbing) {
        (scrubFraction * safeDuration).toLong().coerceIn(0L, safeDuration)
    } else {
        positionMs.coerceIn(0L, safeDuration)
    }

    val unplayedColor = tokens.textSecondary.copy(alpha = 0.30f)
    val bubbleWidthDp = 64.dp
    // Total box height accommodates the 36dp waveform + 1.35x/1.6x lift + 12dp gap + floating bubble
    val totalHeightDp = 82.dp
    val waveformSlotHeightDp = 48.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .focusable()
            .semantics {
                contentDescription = "Seek"
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = displayedProgress.coerceIn(0f, 1f),
                    range = 0f..1f
                )
                setProgress { targetValue ->
                    val clamped = targetValue.coerceIn(0f, 1f)
                    latestOnSeekTo((clamped * latestDuration).toLong())
                    true
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    val deltaMs = when (event.key) {
                        Key.DirectionRight, Key.DirectionUp, Key.VolumeUp -> 5_000L
                        Key.DirectionLeft, Key.DirectionDown, Key.VolumeDown -> -5_000L
                        else -> null
                    }
                    if (deltaMs != null) {
                        val nextMs = (displayedMs + deltaMs).coerceIn(0L, latestDuration)
                        latestOnSeekTo(nextMs)
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(totalHeightDp)
        ) {
            val totalWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val bubbleWidthPx = with(density) { bubbleWidthDp.toPx() }
            val fingerX = (displayedProgress * totalWidthPx).coerceIn(0f, totalWidthPx)
            val clampedBubbleX = (fingerX - bubbleWidthPx / 2f)
                .coerceIn(0f, (totalWidthPx - bubbleWidthPx).coerceAtLeast(0f))

            // Floating time bubble: 12dp above the waveform/finger, surfaceRaised, radius 10dp, Inter 500 13sp tabular
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .width(bubbleWidthDp)
                    .graphicsLayer { translationX = clampedBubbleX },
                contentAlignment = Alignment.Center
            ) {
                AnimatedVisibility(
                    visible = isScrubbing,
                    enter = if (reducedMotion) {
                        fadeIn(tween(MotionTokens.ReducedFade))
                    } else {
                        fadeIn(MotionTokens.standardTween(MotionTokens.Instant)) +
                            scaleIn(initialScale = 0.8f, animationSpec = MotionTokens.springSpec())
                    },
                    exit = if (reducedMotion) {
                        fadeOut(tween(MotionTokens.ReducedFade))
                    } else {
                        fadeOut(MotionTokens.exitTween(MotionTokens.Fast)) +
                            scaleOut(targetScale = 0.85f, animationSpec = MotionTokens.exitTween(MotionTokens.Fast))
                    }
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(tokens.surfaceRaised)
                            .border(1.dp, tokens.outline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = formatDuration(displayedMs),
                            style = ScrubBubbleTextStyle,
                            color = tokens.textPrimary,
                            maxLines = 1
                        )
                    }
                }
            }

            // Single-pass Canvas waveform touch target (48dp touch target, 36dp waveform band)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(waveformSlotHeightDp)
                    .pointerInput(trackUri) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val startX = down.position.x
                            val initialFrac = (startX / w).coerceIn(0f, 1f)
                            var movedBeyondTap = false

                            scrubFraction = initialFrac
                            isScrubbing = true
                            lastTenSecMark = ((initialFrac * latestDuration).toLong() / 10_000L).toInt()
                            latestOnScrubChanged(true)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)

                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break

                                if (!change.pressed) {
                                    // Pointer released: commit seek and settle waveform
                                    val finalFrac = (change.position.x / w).coerceIn(0f, 1f)
                                    scrubFraction = finalFrac
                                    val targetMs = (finalFrac * latestDuration).toLong()
                                    isScrubbing = false
                                    latestOnScrubChanged(false)
                                    if (!movedBeyondTap) {
                                        // Tap anywhere: fast fill animation + immediate seek
                                        latestOnSeekTo(targetMs)
                                    } else {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        latestOnSeekTo(targetMs)
                                    }
                                    break
                                }

                                val dx = abs(change.position.x - startX)
                                if (dx > 6f) {
                                    movedBeyondTap = true
                                }
                                change.consume()

                                val newFrac = (change.position.x / w).coerceIn(0f, 1f)
                                scrubFraction = newFrac
                                val targetMs = (newFrac * latestDuration).toLong()
                                val tenSecMark = (targetMs / 10_000L).toInt()
                                if (tenSecMark != lastTenSecMark) {
                                    lastTenSecMark = tenSecMark
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        }
                    }
                    .testTag("now_playing_seek_slider")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            // Pre-allocate signature gradient brush & geometry metrics once per size change
                            val barCount = WaveformAnalyzer.BAR_COUNT
                            val desiredBarW = 3.dp.toPx()
                            val desiredGap = 2.dp.toPx()
                            val desiredTotalW = barCount * desiredBarW + (barCount - 1) * desiredGap
                            val scaleFit = if (desiredTotalW > size.width && desiredTotalW > 0f) {
                                size.width / desiredTotalW
                            } else {
                                1f
                            }
                            val barW = desiredBarW * scaleFit
                            val gapW = if (desiredTotalW <= size.width) {
                                // Distribute 60 bars cleanly across full width keeping 3dp bar width
                                ((size.width - barCount * barW) / (barCount - 1).coerceAtLeast(1))
                                    .coerceIn(desiredGap, desiredGap * 1.45f)
                            } else {
                                desiredGap * scaleFit
                            }
                            val contentW = barCount * barW + (barCount - 1) * gapW
                            val startX = ((size.width - contentW) * 0.5f).coerceAtLeast(0f)

                            val minBarH = 4.dp.toPx()
                            val maxBarH = 28.dp.toPx()
                            val uniformLoadingH = 6.dp.toPx()
                            val maxCanvasH = size.height
                            val radius = CornerRadius(barW / 2f, barW / 2f)

                            val playedBrush = Brush.horizontalGradient(
                                colors = listOf(SignatureGradientStart, SignatureGradientEnd),
                                startX = startX,
                                endX = startX + contentW
                            )

                            onDrawBehind {
                                val peaks = targetPeaks
                                val clockMs = revealClockMs.value
                                val progress = displayedProgress.coerceIn(0f, 1f)
                                val playheadFloat = progress * (barCount - 1)
                                val playheadIdx = playheadFloat.toInt().coerceIn(0, barCount - 1)
                                val centerY = size.height * 0.54f
                                val globalScale = scrubScaleY
                                val bellAmt = bellStrength
                                val pulse = playheadPulse

                                // Draw all 60 bars in ONE single pass
                                for (i in 0 until barCount) {
                                    val barLeft = startX + i * (barW + gapW)

                                    // Base loudness height (4..28dp) with 15ms left-to-right spring stagger
                                    val targetH = if (peaks != null && i < peaks.size) {
                                        minBarH + peaks[i] * (maxBarH - minBarH)
                                    } else {
                                        uniformLoadingH
                                    }

                                    val revealFactor = if (peaks == null) {
                                        0f
                                    } else if (reducedMotion) {
                                        1f
                                    } else {
                                        evaluateStaggeredSpring(clockMs - i * 15f)
                                    }
                                    var barH = uniformLoadingH + (targetH - uniformLoadingH) * revealFactor

                                    // Playing playhead pulse (ONLY that single bar animates 1.0 <-> 1.15)
                                    if (i == playheadIdx && pulse != 1.0f) {
                                        barH *= pulse
                                    }

                                    // Whole-waveform scrub vertical scale (1.35x) + ±6 bar bell curve (nearest 1.6x)
                                    if (globalScale != 1f || bellAmt > 0.001f) {
                                        val dist = abs(i - playheadFloat)
                                        val bellBoost = if (dist < 6f) {
                                            // Smooth cosine bell curve: 1.6x at distance 0, 1.0x at distance >= 6
                                            val cosine = 0.5f * (1f + cos((PI * dist / 6f).toFloat()))
                                            1f + (0.6f * cosine * bellAmt)
                                        } else {
                                            1f
                                        }
                                        barH *= (globalScale * bellBoost)
                                    }

                                    val clampedH = barH.coerceIn(minBarH * 0.85f, maxCanvasH)
                                    val topY = (centerY - clampedH / 2f).coerceIn(0f, (maxCanvasH - clampedH).coerceAtLeast(0f))

                                    val isPlayed = i <= playheadIdx && progress > 0.001f
                                    if (isPlayed) {
                                        drawRoundRect(
                                            brush = playedBrush,
                                            topLeft = Offset(barLeft, topY),
                                            size = Size(barW, clampedH),
                                            cornerRadius = radius
                                        )
                                    } else {
                                        drawRoundRect(
                                            color = unplayedColor,
                                            topLeft = Offset(barLeft, topY),
                                            size = Size(barW, clampedH),
                                            cornerRadius = radius
                                        )
                                    }
                                }
                            }
                        }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatDuration(displayedMs),
                style = TabularTimeStyle,
                color = tokens.textSecondary
            )
            Text(
                text = formatRemainingDuration(displayedMs, durationMs),
                style = TabularTimeStyle,
                color = tokens.textSecondary
            )
        }
    }
}

/**
 * Exact closed-form underdamped spring response matching `spring(dampingRatio = 0.8f, stiffness = 400f)`.
 * ζ = 0.8, ω₀ = sqrt(400) = 20 rad/s, ωd = ω₀ * sqrt(1 - ζ²) = 12 rad/s.
 */
private fun evaluateStaggeredSpring(localElapsedMs: Float): Float {
    if (localElapsedMs <= 0f) return 0f
    if (localElapsedMs >= 420f) return 1f
    val t = localElapsedMs / 1000f
    val decay = exp(-16f * t) // -ζ * ω₀ * t = -0.8 * 20 * t
    val wdT = 12f * t         // ωd * t
    val response = 1f - decay * (cos(wdT) + (1.3333334f * sin(wdT)))
    return response.coerceIn(0f, 1.15f)
}
