package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.example.data.model.AudioTrack
import com.example.playback.PlayerUiState
import com.example.playback.UpNextState
import com.example.ui.components.SongInfoDialog
import com.example.ui.nowplaying.NowPlayingSpring
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseSpace
import com.example.ui.theme.PulseType
import com.example.ui.theme.pressScale
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/**
 * Single-line marquee title using Inter:
 * If truncated: wait 2s -> scroll once at 30dp/s -> pause 2s at end -> smoothly settle back,
 * with a 16dp gradient fade mask on edges while scrolling/overflowing.
 */
@Composable
internal fun OnceMarqueeTitleText(
    text: String,
    color: Color,
    textStyle: TextStyle,
    reducedMotion: Boolean,
    isForeground: Boolean,
    modifier: Modifier = Modifier
) {
    val npTokens = EncordeThemeTokens
    val style = textStyle
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val edgeFadePx = with(density) { 16.dp.toPx() }
    val velocityPxPerSec = with(density) { 30.dp.toPx() }.coerceAtLeast(1f)

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val viewportPx = with(density) { maxWidth.toPx() }
        val measuredWidthPx = remember(text, style) {
            textMeasurer.measure(text = text, style = style, maxLines = 1, softWrap = false).size.width.toFloat()
        }
        val overflowPx = (measuredWidthPx - viewportPx + with(density) { 8.dp.toPx() }).coerceAtLeast(0f)
        val isTruncated = measuredWidthPx > viewportPx && overflowPx > 2f

        val scrollX = remember(text) { Animatable(0f) }

        LaunchedEffect(text, isTruncated, reducedMotion, isForeground) {
            scrollX.snapTo(0f)
            if (isTruncated && !reducedMotion && isForeground) {
                delay(2000L)
                val durationMs = ((overflowPx / velocityPxPerSec) * 1000f).toInt().coerceIn(500, 14_000)
                scrollX.animateTo(
                    targetValue = overflowPx,
                    animationSpec = tween(durationMillis = durationMs, easing = LinearEasing)
                )
                delay(2000L)
                scrollX.animateTo(
                    targetValue = 0f,
                    animationSpec = MotionTokens.standardTween(MotionTokens.Slow)
                )
            }
        }

        val currentOffset = scrollX.value
        val showLeftFade = currentOffset > 1f
        val showRightFade = isTruncated && (overflowPx - currentOffset) > 1f

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    if (showLeftFade && size.width > edgeFadePx) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(npTokens.transparent, npTokens.fadeMaskOpaque),
                                startX = 0f,
                                endX = edgeFadePx
                            ),
                            topLeft = Offset.Zero,
                            size = Size(edgeFadePx, size.height),
                            blendMode = BlendMode.DstIn
                        )
                    }
                    if (showRightFade && size.width > edgeFadePx) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(npTokens.fadeMaskOpaque, npTokens.transparent),
                                startX = size.width - edgeFadePx,
                                endX = size.width
                            ),
                            topLeft = Offset(size.width - edgeFadePx, 0f),
                            size = Size(edgeFadePx, size.height),
                            blendMode = BlendMode.DstIn
                        )
                    }
                }
        ) {
            if (!isTruncated || reducedMotion) {
                Text(
                    text = text,
                    style = style,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = text,
                    style = style,
                    color = color,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                    modifier = Modifier.graphicsLayer {
                        translationX = -currentOffset
                    }
                )
            }
        }
    }
}

@Composable
internal fun ShuffleControlButton(
    active: Boolean,
    activeColor: Color,
    secondaryColor: Color,
    testTag: String = "now_playing_shuffle",
    onClick: () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    var prevActive by remember { mutableStateOf(active) }
    var targetRotationDeg by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(active) {
        if (active != prevActive) {
            prevActive = active
            if (!reducedMotion) {
                targetRotationDeg += 180f
            }
        }
    }

    val tint by animateColorAsState(
        targetValue = if (active) activeColor else secondaryColor,
        animationSpec = tween(durationMillis = if (reducedMotion) MotionTokens.ReducedFade else 300),
        label = "shuffle_tint"
    )
    val rotationDeg by animateFloatAsState(
        targetValue = if (reducedMotion) 0f else targetRotationDeg,
        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else NowPlayingSpring,
        label = "shuffle_rotate"
    )
    val dotScale by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else NowPlayingSpring,
        label = "shuffle_dot"
    )

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(48.dp)
                .minimumInteractiveComponentSize()
                .pressScale()
                .testTag(testTag)
        ) {
            Icon(
                imageVector = Icons.Rounded.Shuffle,
                contentDescription = if (active) "Shuffle on" else "Shuffle off",
                tint = tint,
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer { rotationZ = rotationDeg }
            )
        }
        Box(
            modifier = Modifier
                .size(5.dp)
                .graphicsLayer {
                    scaleX = dotScale
                    scaleY = dotScale
                    alpha = dotScale
                }
                .clip(CircleShape)
                .background(activeColor)
        )
    }
}

@Composable
internal fun RepeatControlButton(
    repeatMode: Int,
    activeColor: Color,
    badgeBgColor: Color,
    badgeTextColor: Color,
    secondaryColor: Color,
    testTag: String = "now_playing_repeat",
    onClick: () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val active = repeatMode != Player.REPEAT_MODE_OFF
    val isOne = repeatMode == Player.REPEAT_MODE_ONE

    var prevMode by remember { mutableIntStateOf(repeatMode) }
    var targetRotationDeg by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(repeatMode) {
        if (repeatMode != prevMode) {
            prevMode = repeatMode
            if (!reducedMotion) {
                targetRotationDeg += 360f
            }
        }
    }

    val tint by animateColorAsState(
        targetValue = if (active) activeColor else secondaryColor,
        animationSpec = tween(durationMillis = if (reducedMotion) MotionTokens.ReducedFade else 300),
        label = "repeat_tint"
    )
    val rotationDeg by animateFloatAsState(
        targetValue = if (reducedMotion) 0f else targetRotationDeg,
        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else NowPlayingSpring,
        label = "repeat_rotate_360"
    )
    val dotScale by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else NowPlayingSpring,
        label = "repeat_dot"
    )
    val badgeOneScale by animateFloatAsState(
        targetValue = if (isOne) 1f else 0f,
        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else NowPlayingSpring,
        label = "repeat_one_badge"
    )

    val repeatDesc = when (repeatMode) {
        Player.REPEAT_MODE_ALL -> "Repeat all"
        Player.REPEAT_MODE_ONE -> "Repeat one"
        else -> "Repeat off"
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(48.dp)
                .minimumInteractiveComponentSize()
                .pressScale()
                .testTag(testTag)
        ) {
            Box(
                modifier = Modifier.size(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Repeat,
                    contentDescription = repeatDesc,
                    tint = tint,
                    modifier = Modifier
                        .size(24.dp)
                        .graphicsLayer { rotationZ = rotationDeg }
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-1).dp)
                        .size(13.dp)
                        .graphicsLayer {
                            scaleX = badgeOneScale
                            scaleY = badgeOneScale
                            alpha = badgeOneScale
                        }
                        .clip(CircleShape)
                        .background(badgeBgColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "1",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 8.sp,
                        lineHeight = 9.sp,
                        color = badgeTextColor
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .size(5.dp)
                .graphicsLayer {
                    scaleX = dotScale
                    scaleY = dotScale
                    alpha = dotScale
                }
                .clip(CircleShape)
                .background(activeColor)
        )
    }
}

/**
 * 3-bar Equalizer icon whose bars bounce gently ONLY while playing & foreground.
 */
@Composable
internal fun BouncingEqualizerIcon(
    isPlaying: Boolean,
    isForeground: Boolean,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalReducedMotion.current
    val active = isPlaying && isForeground && !reducedMotion

    val phase = if (active) {
        val inf = rememberInfiniteTransition(label = "eq_bars_loop")
        val p by inf.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1100, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "eq_bars_phase"
        )
        p
    } else {
        0f
    }

    Canvas(modifier = modifier.size(22.dp)) {
        val barW = 3.dp.toPx()
        val gap = 2.5.dp.toPx()
        val totalW = barW * 3f + gap * 2f
        val startX = (size.width - totalW) / 2f
        val bottomY = size.height * 0.86f
        val maxH = size.height * 0.72f
        val minH = size.height * 0.28f
        val corner = CornerRadius(barW / 2f, barW / 2f)

        val h0 = if (active) {
            minH + (maxH - minH) * (0.5f + 0.45f * sin(phase))
        } else {
            maxH * 0.62f
        }
        val h1 = if (active) {
            minH + (maxH - minH) * (0.55f + 0.45f * sin(phase + 2.1f))
        } else {
            maxH * 0.95f
        }
        val h2 = if (active) {
            minH + (maxH - minH) * (0.5f + 0.45f * sin(phase + 4.2f))
        } else {
            maxH * 0.48f
        }

        val heights = floatArrayOf(h0, h1, h2)
        for (i in 0..2) {
            val h = heights[i]
            drawRoundRect(
                color = tint,
                topLeft = Offset(startX + i * (barW + gap), bottomY - h),
                size = Size(barW, h),
                cornerRadius = corner
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NowPlayingDialogs(
    track: AudioTrack,
    playerState: PlayerUiState,
    upNextState: UpNextState,
    playCount: Int = 0,
    lastPlayedAtMs: Long = 0L,
    fileLocation: String? = null,
    shuffleEnabled: Boolean,
    repeatMode: Int,
    showQueueSheet: Boolean,
    showSleepTimerSheet: Boolean,
    showSongInfoDialog: Boolean,
    onDismissQueue: () -> Unit,
    onDismissSleepTimer: () -> Unit,
    onDismissSongInfo: () -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSetSleepTimerMinutes: (Int?) -> Unit,
    onSetSleepTimerEndOfTrack: () -> Unit,
    onToggleUseOriginalTitle: (AudioTrack) -> Unit = {},
    onSwapTitleArtist: (AudioTrack) -> Unit = {}
) {
    val npTokens = EncordeThemeTokens

    if (showQueueSheet) {
        QueueBottomSheet(
            playerState = playerState,
            orderedUpNext = upNextState.orderedUpNext,
            shuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
            onDismiss = onDismissQueue,
            onSelectIndex = onSelectQueueIndex,
            onMoveItem = onMoveQueueItem,
            onRemoveIndex = onRemoveQueueIndex,
            onToggleShuffle = onToggleShuffle,
            onCycleRepeat = onCycleRepeat
        )
    }

    if (showSleepTimerSheet) {
        ModalBottomSheet(
            onDismissRequest = onDismissSleepTimer,
            containerColor = npTokens.sheetBase,
            shape = RoundedCornerShape(topStart = PulseRadius.SheetTop, topEnd = PulseRadius.SheetTop),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(npTokens.outlineStrong)
                    )
                }
            }
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                if (npTokens.isDark) {
                    PulseSignatureGlowBackdrop(alpha = 0.50f)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = PulseSpace.Screen, vertical = 8.dp)
                ) {
                    Text(
                        text = "Sleep timer",
                        style = PulseType.heading,
                        color = npTokens.textPrimary,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                    listOf(
                        "Off" to { onSetSleepTimerMinutes(null) },
                        "15 minutes" to { onSetSleepTimerMinutes(15) },
                        "30 minutes" to { onSetSleepTimerMinutes(30) },
                        "45 minutes" to { onSetSleepTimerMinutes(45) },
                        "60 minutes" to { onSetSleepTimerMinutes(60) },
                        "End of current song" to { onSetSleepTimerEndOfTrack() }
                    ).forEach { (label, action) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(PulseRadius.Row))
                                .clickable {
                                    action()
                                    onDismissSleepTimer()
                                }
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                style = PulseType.bodyStrong,
                                color = npTokens.textPrimary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    if (showSongInfoDialog) {
        SongInfoDialog(
            track = track,
            playCount = playCount,
            lastPlayedAtMs = lastPlayedAtMs,
            fileLocation = fileLocation,
            onToggleUseOriginalTitle = { onToggleUseOriginalTitle(track) },
            onSwapTitleArtist = { onSwapTitleArtist(track) },
            onDismiss = onDismissSongInfo
        )
    }
}
