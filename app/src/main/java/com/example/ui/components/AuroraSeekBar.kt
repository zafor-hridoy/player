package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseThemeTokens
import com.example.ui.theme.SignatureGradientEnd
import com.example.ui.theme.SignatureGradientStart
import com.example.ui.theme.TabularTimeStyle
import kotlinx.coroutines.flow.StateFlow

/**
 * Calm, precision Now Playing seek bar (Section 4.2):
 * - 4dp track (outline color), signature-gradient fill (#8B7CFF -> #3FE0C5)
 * - 14dp thumb that grows to 20dp while dragging
 * - Time bubble above thumb while dragging
 * - Elapsed time left ("0:00") and remaining time right ("-1:24") in Inter 12sp tabular
 * - Only this composable observes playbackPositionFlow so the rest of Now Playing never recomposes
 */
@Composable
fun AuroraSeekBar(
    playbackPositionFlow: StateFlow<Long>,
    durationMs: Long,
    trackKey: Any?,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val positionMs by playbackPositionFlow.collectAsStateWithLifecycle()

    val safeDuration = durationMs.coerceAtLeast(1L)
    val latestDuration by rememberUpdatedState(safeDuration)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(trackKey) {
        isDragging = false
    }

    val rawProgress = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    val animatedFill by animateFloatAsState(
        targetValue = if (isDragging) dragFraction else rawProgress,
        animationSpec = if (isDragging) {
            tween(durationMillis = 16)
        } else {
            MotionTokens.standardTween(MotionTokens.Fast)
        },
        label = "seek_fill"
    )
    val thumbDiameterDp by animateFloatAsState(
        targetValue = if (isDragging) 20f else 14f,
        animationSpec = if (reducedMotion) {
            tween(MotionTokens.ReducedFade)
        } else {
            MotionTokens.springSpec()
        },
        label = "seek_thumb_size"
    )

    val displayedMs = if (isDragging) {
        (dragFraction * safeDuration).toLong().coerceIn(0L, safeDuration)
    } else {
        positionMs.coerceIn(0L, safeDuration)
    }

    val density = LocalDensity.current
    val trackBg = tokens.outline

    Column(modifier = modifier.fillMaxWidth()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            val totalWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val horizontalInsetPx = with(density) { 10.dp.toPx() }
            val usableWidthPx = (totalWidthPx - horizontalInsetPx * 2f).coerceAtLeast(1f)
            val thumbCenterX = horizontalInsetPx + animatedFill * usableWidthPx

            val bubbleWidthDp = 64.dp
            val bubbleWidthPx = with(density) { bubbleWidthDp.toPx() }
            val clampedBubbleX = (thumbCenterX - bubbleWidthPx / 2f)
                .coerceIn(0f, (totalWidthPx - bubbleWidthPx).coerceAtLeast(0f))

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .width(bubbleWidthDp)
                    .graphicsLayer { translationX = clampedBubbleX },
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = isDragging,
                    enter = if (reducedMotion) {
                        fadeIn(tween(MotionTokens.ReducedFade))
                    } else {
                        fadeIn(MotionTokens.standardTween(MotionTokens.Instant)) +
                            scaleIn(initialScale = 0.88f, animationSpec = MotionTokens.springSpec())
                    },
                    exit = if (reducedMotion) {
                        fadeOut(tween(MotionTokens.ReducedFade))
                    } else {
                        fadeOut(MotionTokens.exitTween(MotionTokens.Fast)) +
                            scaleOut(targetScale = 0.9f, animationSpec = MotionTokens.exitTween(MotionTokens.Fast))
                    }
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(PulseRadius.Badge))
                            .background(tokens.surfaceRaised)
                            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Badge))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = formatDuration(displayedMs),
                            style = TabularTimeStyle,
                            color = tokens.textPrimary,
                            maxLines = 1
                        )
                    }
                }
            }

            // Generous 40dp touch target for drag + tap seeking
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .align(Alignment.BottomCenter)
                    .pointerInput(trackKey) {
                        detectTapGestures { offset ->
                            val inset = 10.dp.toPx()
                            val usable = (size.width - inset * 2f).coerceAtLeast(1f)
                            val frac = ((offset.x - inset) / usable).coerceIn(0f, 1f)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            latestOnSeekTo((frac * latestDuration).toLong())
                        }
                    }
                    .pointerInput(trackKey) {
                        detectHorizontalDragGestures(
                            onDragStart = { startOffset ->
                                val inset = 10.dp.toPx()
                                val usable = (size.width - inset * 2f).coerceAtLeast(1f)
                                dragFraction = ((startOffset.x - inset) / usable).coerceIn(0f, 1f)
                                isDragging = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val inset = 10.dp.toPx()
                                val usable = (size.width - inset * 2f).coerceAtLeast(1f)
                                dragFraction = ((change.position.x - inset) / usable).coerceIn(0f, 1f)
                            },
                            onDragEnd = {
                                val targetMs = (dragFraction * latestDuration).toLong()
                                isDragging = false
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                latestOnSeekTo(targetMs)
                            },
                            onDragCancel = { isDragging = false }
                        )
                    }
                    .testTag("now_playing_seek_slider")
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val inset = 10.dp.toPx()
                    val usable = (size.width - inset * 2f).coerceAtLeast(1f)
                    val centerY = size.height / 2f
                    val trackH = 4.dp.toPx()
                    val corner = trackH / 2f
                    val thumbX = inset + animatedFill * usable
                    val filledW = (thumbX - inset).coerceAtLeast(0f)

                    // 4dp track in outline color
                    drawRoundRect(
                        color = trackBg,
                        topLeft = Offset(inset, centerY - trackH / 2f),
                        size = Size(usable, trackH),
                        cornerRadius = CornerRadius(corner, corner)
                    )

                    // Signature-gradient fill (#8B7CFF -> #3FE0C5)
                    if (filledW > 0.5f) {
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(SignatureGradientStart, SignatureGradientEnd),
                                startX = inset,
                                endX = inset + usable
                            ),
                            topLeft = Offset(inset, centerY - trackH / 2f),
                            size = Size(filledW, trackH),
                            cornerRadius = CornerRadius(corner, corner)
                        )
                    }

                    // 14dp thumb (grows to 20dp while dragging)
                    val thumbRadiusPx = (thumbDiameterDp.dp.toPx()) / 2f
                    drawCircle(
                        color = Color.White,
                        radius = thumbRadiusPx,
                        center = Offset(thumbX, centerY)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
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
