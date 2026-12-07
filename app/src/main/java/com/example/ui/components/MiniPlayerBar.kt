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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.playback.PlayerUiState
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseThemeTokens
import com.example.ui.theme.SignatureGradientEnd
import com.example.ui.theme.SignatureGradientStart
import com.example.ui.theme.pressScale
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * 4.1 Mini Player:
 * - Height 64dp, surfaceRaised, radius 16, 8dp margin from screen edges
 * - 44dp artwork (radius 10), Inter 500 14sp title (marquee after 1.5s if truncated),
 *   textSecondary 12sp artist, morphing play/pause, next
 * - 2dp signature-gradient progress line along the bottom edge (isolated recomposition)
 * - Swipe left/right = next/previous following finger; swipe down = stop and hide (Undo snackbar)
 * - Tap = shared-element expand into Now Playing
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
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current

    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    // 0 = undecided, 1 = horizontal, 2 = vertical-down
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

    with(sharedTransitionScope) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .height(64.dp)
                .graphicsLayer {
                    translationY = animDragY.coerceAtLeast(0f)
                    alpha = (1f - (animDragY / 180f)).coerceIn(0.25f, 1f)
                }
                .clip(RoundedCornerShape(PulseRadius.MiniPlayer))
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
            shape = RoundedCornerShape(PulseRadius.MiniPlayer),
            color = tokens.surfaceRaised,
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
                    // Swipeable track content area (artwork + title + artist)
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
                                cornerRadius = PulseRadius.MiniPlayerArt,
                                trackUri = activeTrack.contentUri,
                                title = activeTrack.title,
                                modifier = Modifier.sharedElement(
                                    state = rememberSharedContentState(key = "player_artwork"),
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    boundsTransform = boundsTransform
                                )
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeTrack.title,
                                    style = MaterialTheme.typography.titleSmall,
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
                                    text = activeTrack.artist,
                                    style = MaterialTheme.typography.bodySmall,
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
                            .minimumInteractiveComponentSize()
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
                            size = 22.dp
                        )
                    }

                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNext()
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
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

                // 2dp signature-gradient progress line along the bottom edge (isolated recomposition)
                MiniPlayerProgressLine(
                    playbackPositionFlow = playbackPositionFlow,
                    durationMs = playerState.durationMs,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(2.dp)
                )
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
    val tokens = PulseThemeTokens
    val positionMs by playbackPositionFlow.collectAsStateWithLifecycle()
    val fraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Canvas(modifier = modifier) {
        drawRect(color = tokens.outline.copy(alpha = 0.5f))
        val filledW = size.width * fraction
        if (filledW > 0.5f) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(SignatureGradientStart, SignatureGradientEnd),
                    startX = 0f,
                    endX = size.width
                ),
                size = Size(filledW, size.height)
            )
        }
    }
}
