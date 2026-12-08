package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.playback.PlayerUiState
import com.example.ui.nowplaying.CookieShape
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.PulseType
import com.example.ui.theme.pressScale
import com.example.ui.theme.ribbonBrush
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * Floating Mini Player:
 * - 8dp margin from screen sides & nav bar, radius 22dp, 64dp height
 * - Light: surfaceRaised + subtle y=6dp blur=20dp ink@8% shadow; Dark: glassStrong/menuSurface + 1dp glassBorder
 * - 44dp static 12-lobe cookie thumbnail (depth 0.07), bodyStrong title, caption artist, morphing play/pause, next
 * - 2dp bottom progress bar clipped cleanly inside 22dp corner radius
 */
@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalFoundationApi::class)
@Composable
fun MiniPlayerBar(
    playerState: PlayerUiState,
    playbackPositionFlow: StateFlow<Long>,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSwipeDownStop: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = playerState.currentTrack ?: return
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current

    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var dragAxis by remember { mutableIntStateOf(0) }

    val animDragX by animateFloatAsState(
        targetValue = dragX,
        animationSpec = if (dragAxis == 1) tween(16) else MotionTokens.springSpec(),
        label = "mini_drag_x"
    )
    val animDragY by animateFloatAsState(
        targetValue = dragY,
        animationSpec = if (dragAxis == 2) tween(16) else MotionTokens.springSpec(),
        label = "mini_drag_y"
    )

    val boundsTransform = remember(reducedMotion) {
        androidx.compose.animation.BoundsTransform { _, _ ->
            if (reducedMotion) tween(MotionTokens.ReducedFade)
            else MotionTokens.emphasizedTween(MotionTokens.Slow)
        }
    }

    val shape = RoundedCornerShape(PulseRadius.MiniPlayer)
    val cookieThumbShape = remember { CookieShape(depthFraction = 0.07f) }
    val shadowPaint = remember(tokens.shadowInk) {
        Paint().asFrameworkPaint().apply {
            isAntiAlias = true
            color = android.graphics.Color.TRANSPARENT
        }
    }

    with(sharedTransitionScope) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .graphicsLayer {
                    translationY = animDragY.coerceAtLeast(0f)
                    alpha = (1f - (animDragY / 180f)).coerceIn(0.25f, 1f)
                }
                .then(
                    if (!tokens.isDark) {
                        Modifier.drawBehind {
                            val cornerPx = PulseRadius.MiniPlayer.toPx()
                            val blurPx = 20.dp.toPx()
                            val dyPx = 6.dp.toPx()
                            shadowPaint.setShadowLayer(blurPx, 0f, dyPx, tokens.shadowInk.toArgb())
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.drawRoundRect(
                                    0f,
                                    0f,
                                    size.width,
                                    size.height,
                                    cornerPx,
                                    cornerPx,
                                    shadowPaint
                                )
                            }
                        }
                    } else Modifier
                )
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(shape)
                    .then(
                        if (tokens.isDark) {
                            Modifier
                                .background(tokens.canvas.copy(alpha = 0.84f), shape)
                                .border(1.dp, tokens.glassBorder, shape)
                        } else Modifier
                    )
                    .pointerInput(track.contentUri) {
                        detectDragGestures(
                            onDragStart = { dragAxis = 0 },
                            onDrag = { change, dragAmount ->
                                if (dragAxis == 0) {
                                    dragAxis = if (abs(dragAmount.x) >= abs(dragAmount.y)) 1 else 2
                                }
                                if (dragAxis == 1) {
                                    change.consume()
                                    dragX = (dragX + dragAmount.x).coerceIn(-160f, 160f)
                                } else if (dragAxis == 2 && (dragAmount.y > 0f || dragY > 0f)) {
                                    change.consume()
                                    dragY = (dragY + dragAmount.y).coerceIn(0f, 160f)
                                }
                            },
                            onDragEnd = {
                                if (dragAxis == 1) {
                                    when {
                                        dragX < -64f -> {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onNext()
                                        }
                                        dragX > 64f -> {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onPrevious()
                                        }
                                    }
                                } else if (dragAxis == 2 && dragY > 64f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSwipeDownStop()
                                }
                                dragX = 0f
                                dragY = 0f
                                dragAxis = 0
                            },
                            onDragCancel = {
                                dragX = 0f
                                dragY = 0f
                                dragAxis = 0
                            }
                        )
                    }
                    .clickable(onClick = onExpand)
                    .testTag("mini_player_bar"),
                shape = shape,
                color = if (tokens.isDark) tokens.glass else tokens.surfaceRaised,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 10.dp, end = 4.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AnimatedContent(
                            targetState = track,
                            transitionSpec = {
                                val dir = if (playerState.lastSkipDirection >= 0) 1 else -1
                                if (reducedMotion) {
                                    fadeIn(tween(MotionTokens.ReducedFade)) togetherWith
                                        fadeOut(tween(MotionTokens.ReducedFade))
                                } else {
                                    (slideInHorizontally(MotionTokens.standardTween(MotionTokens.Base)) { dir * it / 2 } +
                                        fadeIn(MotionTokens.standardTween(MotionTokens.Base))) togetherWith
                                        (slideOutHorizontally(MotionTokens.exitTween(MotionTokens.Base)) { -dir * it / 2 } +
                                            fadeOut(MotionTokens.exitTween(MotionTokens.Base)))
                                }
                            },
                            contentKey = { it.contentUri },
                            modifier = Modifier
                                .weight(1f)
                                .graphicsLayer { translationX = animDragX },
                            label = "mini_track_swipe"
                        ) { activeTrack ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AlbumArtThumb(
                                    albumArtUri = activeTrack.albumArtUri,
                                    size = 44.dp,
                                    cornerRadius = PulseRadius.Thumb,
                                    trackUri = activeTrack.contentUri,
                                    title = activeTrack.displayTitle,
                                    preferCropped = true,
                                    clipShape = cookieThumbShape,
                                    modifier = Modifier.sharedElement(
                                        state = rememberSharedContentState(key = "player_artwork"),
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        boundsTransform = boundsTransform
                                    )
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = activeTrack.displayTitle,
                                        style = PulseType.bodyStrong,
                                        color = tokens.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .sharedBounds(
                                                sharedContentState = rememberSharedContentState(key = "player_title"),
                                                animatedVisibilityScope = animatedVisibilityScope,
                                                boundsTransform = boundsTransform
                                            )
                                            .then(
                                                if (!reducedMotion && playerState.isPlaying) {
                                                    Modifier.basicMarquee(initialDelayMillis = 1500)
                                                } else Modifier
                                            )
                                    )
                                    Text(
                                        text = activeTrack.displayArtist,
                                        style = PulseType.caption,
                                        color = tokens.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.sharedBounds(
                                            sharedContentState = rememberSharedContentState(key = "player_artist"),
                                            animatedVisibilityScope = animatedVisibilityScope,
                                            boundsTransform = boundsTransform
                                        )
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onTogglePlay()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .pressScale()
                                .sharedBounds(
                                    sharedContentState = rememberSharedContentState(key = "player_play_btn"),
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    boundsTransform = boundsTransform
                                )
                                .testTag("mini_player_play_pause")
                        ) {
                            MorphingPlayPauseIcon(
                                isPlaying = playerState.isPlaying,
                                tint = tokens.textPrimary,
                                size = 24.dp
                            )
                        }

                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onNext()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .pressScale()
                                .testTag("mini_player_next")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Next song",
                                tint = tokens.textPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    // 2dp bottom progress line inset 16dp horizontally inside the clipped 22dp shape
                    MiniPlayerProgressLine(
                        playbackPositionFlow = playbackPositionFlow,
                        durationMs = playerState.durationMs,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(2.dp)
                            .testTag("mini_player_progress")
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressLine(
    playbackPositionFlow: StateFlow<Long>,
    durationMs: Long,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val positionMs by playbackPositionFlow.collectAsStateWithLifecycle()
    val fraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Canvas(modifier = modifier) {
        drawRect(color = tokens.unplayedTrack)
        val filledW = size.width * fraction
        if (filledW > 0.5f) {
            if (tokens.isDark) {
                drawRect(
                    brush = tokens.ribbonBrush(startX = 0f, endX = size.width),
                    size = Size(filledW, size.height)
                )
            } else {
                drawRect(
                    color = tokens.ink,
                    size = Size(filledW, size.height)
                )
            }
        }
    }
}
