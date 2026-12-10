package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.transform.Transformation
import androidx.compose.runtime.produceState
import com.example.data.media.AlbumArtCache
import com.example.data.media.ArtworkPaletteCache
import com.example.data.media.HistoryFormatter
import com.example.data.media.NowPlayingArtworkProcessor
import com.example.data.media.TrackBitrateCache
import com.example.data.media.detectAudioFormatLabel
import com.example.data.model.AudioTrack
import com.example.data.model.PlaylistWithTracks
import com.example.ui.PulseSnackbarMessage
import com.example.ui.nowplaying.MiniRibbonIndicator
import com.example.ui.theme.BadgeChipStyle
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.PulseType
import com.example.ui.theme.SmallInfoTextStyle
import com.example.ui.theme.TabularTimeStyle
import com.example.ui.theme.placeholderBrush
import com.example.ui.theme.pressScale
import com.example.ui.theme.ribbonBrush
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

fun formatRemainingDuration(positionMs: Long, durationMs: Long): String {
    val remaining = (durationMs - positionMs).coerceAtLeast(0L)
    return "-${formatDuration(remaining)}"
}

@Composable
fun rememberIsAppForeground(): Boolean {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    return state.isAtLeast(Lifecycle.State.STARTED)
}

/**
 * Album artwork with exact-size decoding and generated Inter fallback.
 */
@Composable
fun AlbumArtThumb(
    albumArtUri: String?,
    size: Dp,
    cornerRadius: Dp = PulseRadius.Thumb,
    trackUri: String? = null,
    title: String = "Encorde",
    fillContainer: Boolean = false,
    preferCropped: Boolean = false,
    clipShape: Shape? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val baseSizePx = remember(size, density) { with(density) { size.toPx().roundToInt().coerceAtLeast(1) } }
    val useSmallThumb = !preferCropped && !fillContainer && baseSizePx <= 220
    val syncCachedUri = remember(trackUri, albumArtUri, useSmallThumb) {
        trackUri?.let {
            if (useSmallThumb) {
                AlbumArtCache.getCachedSmallThumbUriMemoryOnly(it)
                    ?: NowPlayingArtworkProcessor.getCroppedCachedFileUriMemoryOnly(it)
            } else {
                NowPlayingArtworkProcessor.getCroppedCachedFileUriMemoryOnly(it)
                    ?: AlbumArtCache.getCachedFileUriMemoryOnly(it)
            }
        } ?: albumArtUri
    }
    var resolvedUri by remember(trackUri, albumArtUri, preferCropped, useSmallThumb) {
        mutableStateOf(syncCachedUri)
    }
    LaunchedEffect(trackUri, albumArtUri, preferCropped, useSmallThumb) {
        resolvedUri = if (useSmallThumb) {
            AlbumArtCache.resolveSmallThumbForTrack(
                context = context,
                trackUri = trackUri,
                fallbackArtUri = albumArtUri,
                targetPx = baseSizePx.coerceAtLeast(144)
            )
        } else {
            NowPlayingArtworkProcessor.resolveCroppedCoverUri(
                context = context,
                trackUri = trackUri,
                fallbackArtUri = albumArtUri,
                ensureProcessed = preferCropped
            )
        }
    }

    val shape = clipShape ?: RoundedCornerShape(cornerRadius)
    val containerModifier = (if (fillContainer) modifier else modifier.size(size)).clip(shape)

    @Composable
    fun RenderArtworkBox(targetWidthPx: Int, targetHeightPx: Int) {
        val uriToLoad = resolvedUri
        if (!uriToLoad.isNullOrBlank()) {
            val targetMaxPx = maxOf(targetWidthPx, targetHeightPx).coerceAtLeast(1)
            val cacheKey = trackUri?.ifBlank { null } ?: uriToLoad
            val origMin = remember(cacheKey, uriToLoad, useSmallThumb) {
                if (useSmallThumb) null else NowPlayingArtworkProcessor.getOrigMinDimMemoryOnly(cacheKey)
            }
            val upscaleTransformation = remember(cacheKey, origMin, targetMaxPx, useSmallThumb) {
                if (useSmallThumb) {
                    null
                } else {
                    object : Transformation {
                        override val cacheKey: String =
                            "encorde_hd_${cacheKey.hashCode()}_${origMin ?: -1}_$targetMaxPx"

                        override suspend fun transform(
                            input: android.graphics.Bitmap,
                            size: coil.size.Size
                        ): android.graphics.Bitmap {
                            val effectiveOrigMin = NowPlayingArtworkProcessor.getOrigMinDim(context, cacheKey)
                                ?: origMin
                                ?: minOf(input.width, input.height)
                            return if (effectiveOrigMin < NowPlayingArtworkProcessor.SMALL_SOURCE_THRESHOLD &&
                                targetMaxPx > input.width
                            ) {
                                val softwareInput = if (
                                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                                    input.config == android.graphics.Bitmap.Config.HARDWARE
                                ) {
                                    input.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                                } else {
                                    input
                                }
                                NowPlayingArtworkProcessor.upscaleSmallSourceOnce(
                                    source = softwareInput,
                                    origShorterSide = effectiveOrigMin,
                                    targetSizePx = targetMaxPx
                                )
                            } else {
                                input
                            }
                        }
                    }
                }
            }
            val imageRequest = remember(context, uriToLoad, targetWidthPx, targetHeightPx, upscaleTransformation, useSmallThumb) {
                ImageRequest.Builder(context)
                    .data(uriToLoad)
                    .size(targetWidthPx.coerceAtLeast(1), targetHeightPx.coerceAtLeast(1))
                    .precision(Precision.EXACT)
                    .allowHardware(upscaleTransformation == null)
                    .crossfade(120)
                    .apply {
                        if (upscaleTransformation != null) {
                            transformations(upscaleTransformation)
                        }
                    }
                    .build()
            }
            key(trackUri, uriToLoad) {
                SubcomposeAsyncImage(
                    model = imageRequest,
                    contentDescription = "Album artwork for $title",
                    contentScale = ContentScale.Crop,
                    filterQuality = if (useSmallThumb) FilterQuality.Medium else FilterQuality.High,
                    modifier = Modifier.fillMaxSize(),
                    loading = {
                        GeneratedTitleCover(title = title, sizeHint = size)
                    },
                    error = {
                        GeneratedTitleCover(title = title, sizeHint = size)
                    }
                )
            }
        } else {
            GeneratedTitleCover(title = title, sizeHint = size)
        }
    }

    if (fillContainer) {
        BoxWithConstraints(modifier = containerModifier) {
            val exactW = if (constraints.hasBoundedWidth) {
                with(density) { maxWidth.toPx().roundToInt().coerceAtLeast(1) }
            } else {
                baseSizePx
            }
            val exactH = if (constraints.hasBoundedHeight) {
                with(density) { maxHeight.toPx().roundToInt().coerceAtLeast(1) }
            } else {
                exactW
            }
            RenderArtworkBox(targetWidthPx = exactW, targetHeightPx = exactH)
        }
    } else {
        Box(modifier = containerModifier) {
            RenderArtworkBox(targetWidthPx = baseSizePx, targetHeightPx = baseSizePx)
        }
    }
}

@Composable
fun GeneratedTitleCover(
    title: String,
    sizeHint: Dp,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val glyph = remember(title) { ArtworkPaletteCache.firstTitleGlyph(title) }
    val fontSize = remember(sizeHint) { (sizeHint.value * 0.42f).coerceIn(16f, 112f).sp }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.placeholderBrush()),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = glyph,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = fontSize,
            color = if (tokens.isDark) tokens.textPrimary else tokens.ink,
            maxLines = 1
        )
    }
}

/**
 * Custom vector Play <-> Pause icon that smoothly morphs two vertical bars <-> triangle
 * over 180ms with spring(0.8f, 400f).
 */
@Composable
fun MorphingPlayPauseIcon(
    isPlaying: Boolean,
    tint: Color,
    size: Dp = 28.dp,
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalReducedMotion.current
    val progress by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = if (reducedMotion) {
            tween(MotionTokens.ReducedFade)
        } else {
            MotionTokens.springSpec()
        },
        label = "play_pause_morph"
    )
    val leftPath = remember { Path() }
    val rightPath = remember { Path() }

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val t = progress.coerceIn(0f, 1f)

        // Left half: triangle left half (t=0) -> left pause bar (t=1)
        val lTopX = lerp(w * 0.24f, w * 0.22f, t)
        val lTopY = lerp(h * 0.16f, h * 0.18f, t)
        val lRightTopX = lerp(w * 0.56f, w * 0.42f, t)
        val lRightTopY = lerp(h * 0.34f, h * 0.18f, t)
        val lRightBotX = lerp(w * 0.56f, w * 0.42f, t)
        val lRightBotY = lerp(h * 0.66f, h * 0.82f, t)
        val lBotX = lerp(w * 0.24f, w * 0.22f, t)
        val lBotY = lerp(h * 0.84f, h * 0.82f, t)

        leftPath.reset()
        leftPath.moveTo(lTopX, lTopY)
        leftPath.lineTo(lRightTopX, lRightTopY)
        leftPath.lineTo(lRightBotX, lRightBotY)
        leftPath.lineTo(lBotX, lBotY)
        leftPath.close()

        // Right half: triangle tip (t=0) -> right pause bar (t=1)
        val rLeftTopX = lerp(w * 0.55f, w * 0.58f, t)
        val rLeftTopY = lerp(h * 0.335f, h * 0.18f, t)
        val rRightTopX = lerp(w * 0.85f, w * 0.78f, t)
        val rRightTopY = lerp(h * 0.50f, h * 0.18f, t)
        val rRightBotX = lerp(w * 0.85f, w * 0.78f, t)
        val rRightBotY = lerp(h * 0.50f, h * 0.82f, t)
        val rLeftBotX = lerp(w * 0.55f, w * 0.58f, t)
        val rLeftBotY = lerp(h * 0.665f, h * 0.82f, t)

        rightPath.reset()
        rightPath.moveTo(rLeftTopX, rLeftTopY)
        rightPath.lineTo(rRightTopX, rRightTopY)
        rightPath.lineTo(rRightBotX, rRightBotY)
        rightPath.lineTo(rLeftBotX, rLeftBotY)
        rightPath.close()

        drawPath(path = leftPath, color = tint)
        drawPath(path = rightPath, color = tint)
    }
}

private fun lerp(start: Float, end: Float, fraction: Float): Float =
    start + (end - start) * fraction

/**
 * Mini 3-bar equalizer indicator in accentAlt (#3FE0C5 / #12A890).
 * Pauses automatically when playback pauses, app is backgrounded, or reduced motion is on.
 */
@Composable
fun AnimatedWaveformIndicator(
    isPlaying: Boolean,
    color: Color = EncordeThemeTokens.accentAlt,
    useSignatureGradient: Boolean = false,
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalReducedMotion.current
    val isForeground = rememberIsAppForeground()
    val shouldAnimate = isPlaying && isForeground && !reducedMotion
    val tokens = EncordeThemeTokens

    val bar1: Float
    val bar2: Float
    val bar3: Float
    if (shouldAnimate) {
        val transition = rememberInfiniteTransition(label = "mini_eq_bars")
        val b1 by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(420, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "b1"
        )
        val b2 by transition.animateFloat(
            initialValue = 0.92f,
            targetValue = 0.24f,
            animationSpec = infiniteRepeatable(
                animation = tween(540, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "b2"
        )
        val b3 by transition.animateFloat(
            initialValue = 0.32f,
            targetValue = 0.88f,
            animationSpec = infiniteRepeatable(
                animation = tween(460, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "b3"
        )
        bar1 = b1
        bar2 = b2
        bar3 = b3
    } else {
        bar1 = 0.42f
        bar2 = 0.72f
        bar3 = 0.34f
    }

    Canvas(modifier = modifier.size(16.dp)) {
        val bars = listOf(bar1, bar2, bar3)
        val barWidth = (size.width / 5f).coerceAtLeast(2.dp.toPx())
        val gap = (size.width - barWidth * 3f) / 2f
        val brush = if (useSignatureGradient) {
            tokens.ribbonBrush(startX = 0f, endX = size.width)
        } else null
        bars.forEachIndexed { idx, frac ->
            val h = (size.height * frac).coerceAtLeast(barWidth)
            val x = idx * (barWidth + gap)
            if (brush != null) {
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(x, size.height - h),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                )
            } else {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, size.height - h),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                )
            }
        }
    }
}

/**
 * 26dp radius-13 chip for "y2mate", "In-App Only", and "Auto".
 */
@Composable
fun PulseBadgeChip(
    text: String,
    leadingIcon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val chipBg = if (tokens.isDark) tokens.glass else tokens.surface
    val chipBorder = if (tokens.isDark) tokens.glassBorder else tokens.outline
    val chipFg = if (tokens.isDark) tokens.accent else tokens.ink
    Row(
        modifier = modifier
            .height(26.dp)
            .clip(RoundedCornerShape(PulseRadius.Chip))
            .background(chipBg)
            .border(1.dp, chipBorder, RoundedCornerShape(PulseRadius.Chip))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = chipFg,
                modifier = Modifier.size(12.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        Text(
            text = text,
            style = BadgeChipStyle,
            color = chipFg,
            maxLines = 1
        )
    }
}

/**
 * Small info line ("Original source audio...", "Saved to Music/Encorde"):
 * Inter 400 11sp, textSecondary, small leading icon in accent.
 */
@Composable
fun PulseSmallInfoLine(
    text: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tokens.accent,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = text,
            style = SmallInfoTextStyle,
            color = tokens.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Skeleton loading row in surfaceRaised with slow 1.2s shimmer (opacity-only).
 */
@Composable
fun SkeletonTrackRow(modifier: Modifier = Modifier) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val isForeground = rememberIsAppForeground()
    val alpha = if (!reducedMotion && isForeground) {
        val transition = rememberInfiniteTransition(label = "skeleton_shimmer")
        val a by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(1200, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "skeleton_alpha"
        )
        a
    } else {
        0.7f
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .graphicsLayer { this.alpha = alpha },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(PulseRadius.MiniPlayerArt))
                .background(tokens.surfaceRaised)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.65f)
                    .height(14.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(tokens.surfaceRaised)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.42f)
                    .height(11.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(tokens.surfaceRaised)
            )
        }
    }
}

/**
 * Song list row (Section 5G):
 * - First-load stagger fade + 8dp up (25ms stagger, max 8)
 * - Playing row: title in accentAlt + mini 3-bar equalizer instead of track number
 * - Tap briefly tints accent 10% (fast)
 * - Long-press or overflow opens bottom-sheet menu
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackListItem(
    track: AudioTrack,
    trackNumber: Int? = null,
    staggerIndex: Int = 0,
    staggerStepMs: Int = 25,
    maxStaggerItems: Int = 8,
    animateEntrance: Boolean = true,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    playCount: Int? = null,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenMenu: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current

    var tapFlash by remember { mutableStateOf(false) }
    LaunchedEffect(tapFlash) {
        if (tapFlash) {
            delay(MotionTokens.Fast.toLong())
            tapFlash = false
        }
    }

    // No scroll-in entrance animation: rows stay calm and immediate during scrolling.

    val rowBg by animateColorAsState(
        targetValue = when {
            isSelected -> tokens.accent.copy(alpha = 0.14f)
            tapFlash -> if (tokens.isDark) tokens.glassStrong else tokens.surface
            isCurrentTrack -> tokens.surface
            else -> tokens.transparent
        },
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "row_bg_tint"
    )
    val titleColor by animateColorAsState(
        targetValue = if (isCurrentTrack) {
            if (tokens.isDark) tokens.textPrimary else tokens.ink
        } else tokens.textPrimary,
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "row_title_color"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 2.dp)
            .pressScale()
            .clip(RoundedCornerShape(PulseRadius.Row))
            .background(rowBg)
            .then(
                if (isSelected) {
                    Modifier.border(1.dp, tokens.accent.copy(alpha = 0.5f), RoundedCornerShape(PulseRadius.Row))
                } else if (isCurrentTrack && tokens.isDark) {
                    Modifier.border(1.dp, tokens.glassBorder, RoundedCornerShape(PulseRadius.Row))
                } else Modifier
            )
            .combinedClickable(
                onClick = {
                    tapFlash = true
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    (onLongClick ?: onOpenMenu).invoke()
                }
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Box(
                modifier = Modifier
                    .width(28.dp)
                    .testTag("select_check_${track.id}"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (isSelected) "Selected" else "Not selected",
                    tint = if (isSelected) tokens.accent else tokens.textSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        } else if (trackNumber != null) {
            Box(
                modifier = Modifier.width(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = trackNumber.toString(),
                    style = PulseType.tabularCaption,
                    color = if (isCurrentTrack) tokens.textPrimary else tokens.textTertiary,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }

        AlbumArtThumb(
            albumArtUri = track.albumArtUri,
            size = 52.dp,
            cornerRadius = PulseRadius.Thumb,
            trackUri = track.contentUri,
            title = track.title
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = PulseType.bodyStrong,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = track.artist,
                style = PulseType.caption,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        val resolvedPlayCount = playCount ?: 0
        val playCountCaption = remember(resolvedPlayCount) {
            com.example.data.model.formatPlayCountCaption(resolvedPlayCount)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isCurrentTrack && !selectionMode) {
                MiniRibbonIndicator(
                    isPlaying = isPlaying,
                    modifier = Modifier.padding(end = 2.dp)
                )
            }
            Text(
                text = track.formattedDuration,
                style = PulseType.tabularLabel,
                color = tokens.textSecondary,
                maxLines = 1
            )
            if (playCountCaption != null) {
                Text(
                    text = playCountCaption,
                    style = PulseType.caption,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    modifier = Modifier.testTag("track_play_count_${track.id}")
                )
            }
        }

        if (!selectionMode) {
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleFavorite()
                },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("fav_btn_${track.id}")
            ) {
                AnimatedContent(
                    targetState = track.isFavorite,
                    transitionSpec = {
                        fadeIn(MotionTokens.standardTween(MotionTokens.Fast)) togetherWith
                            fadeOut(MotionTokens.exitTween(MotionTokens.Fast))
                    },
                    label = "row_fav_crossfade"
                ) { fav ->
                    Icon(
                        imageVector = if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (fav) "Remove from favorites" else "Add to favorites",
                        tint = if (fav) tokens.accent else tokens.textSecondary
                    )
                }
            }

            IconButton(
                onClick = onOpenMenu,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Song actions",
                    tint = tokens.textSecondary
                )
            }
        }
    }
}

/**
 * Long-press / overflow bottom-sheet menu for a track:
 * Play next, Add to queue, Add to playlist, Favorite, Song info, Delete.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackActionsBottomSheet(
    track: AudioTrack,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSongInfo: () -> Unit,
    onRemoveFromLibrary: () -> Unit,
    onDeleteFromDevice: () -> Unit,
    onToggleUseOriginalTitle: () -> Unit = {},
    onSwapTitleArtist: () -> Unit = {},
    copyCount: Int = 1,
    onOpenCopies: (() -> Unit)? = null,
    extraActionLabel: String? = null,
    onExtraAction: (() -> Unit)? = null
) {
    val tokens = EncordeThemeTokens
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = tokens.sheetBase,
        shape = RoundedCornerShape(topStart = PulseRadius.SheetTop, topEnd = PulseRadius.SheetTop),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(if (tokens.isDark) tokens.glassBorder else tokens.outlineStrong)
            )
        }
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (tokens.isDark) {
                PulseSignatureGlowBackdrop(alpha = 0.55f, modifier = Modifier.matchParentSize())
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AlbumArtThumb(
                    albumArtUri = track.albumArtUri,
                    size = 44.dp,
                    cornerRadius = PulseRadius.MiniPlayerArt,
                    trackUri = track.contentUri,
                    title = track.title
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${track.artist}  •  ${track.formattedDuration}",
                        style = TabularTimeStyle,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = tokens.outline
            )

            SheetActionItem(
                icon = Icons.Rounded.QueuePlayNext,
                label = "Play next",
                onClick = {
                    onDismiss()
                    onPlayNext()
                }
            )
            SheetActionItem(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                label = "Add to queue",
                onClick = {
                    onDismiss()
                    onAddToQueue()
                }
            )
            SheetActionItem(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = "Add to playlist",
                onClick = {
                    onDismiss()
                    onAddToPlaylist()
                }
            )
            SheetActionItem(
                icon = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                label = if (track.isFavorite) "Remove favorite" else "Favorite",
                tint = if (track.isFavorite) tokens.accent else tokens.textPrimary,
                onClick = {
                    onDismiss()
                    onToggleFavorite()
                }
            )
            if (copyCount > 1 && onOpenCopies != null) {
                SheetActionItem(
                    icon = Icons.Rounded.ContentCopy,
                    label = "$copyCount copies",
                    modifier = Modifier.testTag("sheet_action_copies"),
                    onClick = {
                        onDismiss()
                        onOpenCopies()
                    }
                )
            }
            SheetActionItem(
                icon = Icons.Rounded.Info,
                label = "Song info",
                onClick = {
                    onDismiss()
                    onSongInfo()
                }
            )
            SheetActionItem(
                icon = Icons.Rounded.Info,
                label = if (track.useOriginalTitle) "Use cleaned title" else "Use original title",
                modifier = Modifier.testTag("sheet_action_toggle_original_title"),
                onClick = {
                    onDismiss()
                    onToggleUseOriginalTitle()
                }
            )
            SheetActionItem(
                icon = Icons.Rounded.SwapVert,
                label = "Swap title and artist",
                modifier = Modifier.testTag("sheet_action_swap_title_artist"),
                onClick = {
                    onDismiss()
                    onSwapTitleArtist()
                }
            )
            if (extraActionLabel != null && onExtraAction != null) {
                SheetActionItem(
                    icon = Icons.Rounded.DeleteOutline,
                    label = extraActionLabel,
                    tint = tokens.danger,
                    onClick = {
                        onDismiss()
                        onExtraAction()
                    }
                )
            }
            SheetActionItem(
                icon = Icons.Rounded.VisibilityOff,
                label = "Remove from library",
                onClick = {
                    onDismiss()
                    onRemoveFromLibrary()
                }
            )
            SheetActionItem(
                icon = Icons.Rounded.DeleteOutline,
                label = "Delete from device",
                tint = tokens.danger,
                onClick = {
                    onDismiss()
                    onDeleteFromDevice()
                }
            )
        }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CopiesBottomSheet(
    copies: List<AudioTrack>,
    onDismiss: () -> Unit,
    onPlayCopy: (AudioTrack) -> Unit,
    onDeleteCopy: (AudioTrack) -> Unit
) {
    val tokens = EncordeThemeTokens
    val context = LocalContext.current
    val sortedCopies = remember(copies) {
        com.example.data.media.DuplicateSongGrouper.sortCopiesPrimacyFirst(copies)
    }
    val primaryCopy = sortedCopies.firstOrNull()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = tokens.sheetBase,
        shape = RoundedCornerShape(topStart = PulseRadius.SheetTop, topEnd = PulseRadius.SheetTop),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(if (tokens.isDark) tokens.glassBorder else tokens.outlineStrong)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
                .testTag("copies_bottom_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Copies",
                    style = PulseType.heading,
                    color = tokens.textPrimary,
                    modifier = Modifier.testTag("copies_sheet_title")
                )
                if (primaryCopy != null) {
                    Text(
                        text = "${primaryCopy.displayTitle} · ${primaryCopy.displayArtist}",
                        style = PulseType.caption,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            HorizontalDivider(color = tokens.outline)

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(
                    items = sortedCopies,
                    key = { _, item -> item.contentUri }
                ) { index, copy ->
                    val isPrimary = index == 0
                    val loadedBitrate by produceState<Int?>(
                        initialValue = TrackBitrateCache.getCached(copy.contentUri),
                        key1 = copy.contentUri
                    ) {
                        value = TrackBitrateCache.getOrLoad(context, copy.contentUri)
                    }
                    val effectiveBitrate = loadedBitrate?.takeIf { it > 0 }
                        ?: com.example.data.media.DuplicateSongGrouper.effectiveBitrateKbps(copy)
                    val bitrateText = if (effectiveBitrate > 0) "$effectiveBitrate kbps" else "Unknown bitrate"
                    val sizeText = formatFileSize(copy.sizeBytes)
                    val folderPath = copy.relativePath.trim().ifBlank { copy.folderName.ifBlank { "Device Storage" } }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(PulseRadius.Card))
                            .background(tokens.surfaceRaised)
                            .border(
                                width = 1.dp,
                                color = if (isPrimary) {
                                    if (tokens.isDark) tokens.accent.copy(alpha = 0.55f) else tokens.ink.copy(alpha = 0.35f)
                                } else {
                                    tokens.outline
                                },
                                shape = RoundedCornerShape(PulseRadius.Card)
                            )
                            .padding(14.dp)
                            .testTag("copy_row_$index"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = folderPath,
                                style = PulseType.caption,
                                color = tokens.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isPrimary) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(PulseRadius.Badge))
                                        .background(if (tokens.isDark) tokens.accent.copy(alpha = 0.16f) else tokens.ink)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                        .testTag("copy_primary_badge")
                                ) {
                                    Text(
                                        text = "Primary",
                                        style = PulseType.caption,
                                        color = if (tokens.isDark) tokens.accent else tokens.onInk
                                    )
                                }
                            }
                        }

                        Text(
                            text = "$sizeText · $bitrateText",
                            style = PulseType.tabularCaption,
                            color = tokens.textSecondary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    onDismiss()
                                    onPlayCopy(copy)
                                },
                                modifier = Modifier.testTag("copy_play_button_$index")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = if (tokens.isDark) tokens.accent else tokens.ink,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Play this copy",
                                    style = PulseType.label,
                                    color = if (tokens.isDark) tokens.accent else tokens.ink
                                )
                            }

                            TextButton(
                                onClick = {
                                    onDeleteCopy(copy)
                                },
                                modifier = Modifier.testTag("copy_delete_button_$index")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = tokens.danger,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Delete from device",
                                    style = PulseType.label,
                                    color = tokens.danger
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DeleteConfirmDialog(
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val tokens = EncordeThemeTokens
    val title = "Delete $count ${if (count == 1) "song" else "songs"}?"
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.menuSurface,
        title = {
            Text(
                text = title,
                style = PulseType.heading,
                color = tokens.textPrimary
            )
        },
        text = {
            Text(
                text = "They'll be moved to your phone's trash for 30 days.",
                style = PulseType.body,
                color = tokens.textSecondary
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("confirm_delete_device_button")
            ) {
                Text("Delete", style = PulseType.bodyStrong, color = tokens.danger)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_delete_device_button")
            ) {
                Text("Cancel", style = PulseType.bodyStrong, color = tokens.textSecondary)
            }
        }
    )
}

@Composable
private fun SheetActionItem(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    tint: Color = EncordeThemeTokens.textPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = tint
        )
    }
}

@Composable
fun SongInfoDialog(
    track: AudioTrack,
    playCount: Int = 0,
    lastPlayedAtMs: Long = 0L,
    fileLocation: String? = null,
    onToggleUseOriginalTitle: () -> Unit = {},
    onSwapTitleArtist: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val tokens = EncordeThemeTokens
    val context = LocalContext.current
    val bitrateKbps by produceState<Int?>(
        initialValue = TrackBitrateCache.getCached(track.contentUri),
        key1 = track.contentUri
    ) {
        value = TrackBitrateCache.getOrLoad(context, track.contentUri)
    }

    val formatLabel = detectAudioFormatLabel(track.mimeType, track.contentUri)
    val bitrateLabel = bitrateKbps?.let { "$it kbps" } ?: "Unknown"
    val playsSummary = remember(playCount, lastPlayedAtMs) {
        HistoryFormatter.formatSongInfoPlaysSummary(playCount, lastPlayedAtMs)
    }
    val resolvedLocation = remember(fileLocation, track.relativePath, track.folderName, track.contentUri) {
        val rel = fileLocation?.trim().orEmpty().ifBlank { track.relativePath.trim() }
        when {
            rel.isNotBlank() -> rel
            track.folderName.isNotBlank() -> track.folderName
            else -> track.contentUri
        }
    }
    val titleToggleLabel = if (track.useOriginalTitle) "Use cleaned title" else "Use original title"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.menuSurface,
        title = {
            Text(
                text = "Song info",
                style = MaterialTheme.typography.titleLarge,
                color = tokens.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                InfoMetaRow("Title", track.displayTitle)
                InfoMetaRow("Artist", track.displayArtist)
                InfoMetaRow("Album", track.album)
                InfoMetaRow("Playback", playsSummary, tabular = true)
                InfoMetaRow("Format", formatLabel)
                InfoMetaRow("Bitrate", bitrateLabel, tabular = true)
                InfoMetaRow("Duration", formatDuration(track.durationMs), tabular = true)
                InfoMetaRow("File location", resolvedLocation)
                TextButton(
                    onClick = onSwapTitleArtist,
                    modifier = Modifier.testTag("song_info_swap_title_artist")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapVert,
                        contentDescription = null,
                        tint = tokens.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Swap title and artist", color = tokens.accent)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onToggleUseOriginalTitle,
                modifier = Modifier.testTag("song_info_toggle_original_title")
            ) {
                Text(titleToggleLabel, color = tokens.accent)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = tokens.accent)
            }
        }
    )
}

@Composable
private fun InfoMetaRow(label: String, value: String, tabular: Boolean = false) {
    val tokens = EncordeThemeTokens
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tokens.textSecondary
        )
        Text(
            text = value,
            style = if (tabular) TabularTimeStyle else MaterialTheme.typography.bodyMedium,
            color = tokens.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Custom snackbar (Section 5J):
 * Slides up 16dp + fade (base 260ms), sits above the mini player when visible,
 * auto-dismisses after 3s, swipe to dismiss.
 */
@Composable
fun PulseSnackbarOverlay(
    message: PulseSnackbarMessage?,
    hasMiniPlayer: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    var dragX by remember(message?.id) { mutableFloatStateOf(0f) }
    var dragY by remember(message?.id) { mutableFloatStateOf(0f) }

    LaunchedEffect(message?.id) {
        if (message != null) {
            delay(3000L)
            onDismiss()
        }
    }

    val bottomClearance = if (hasMiniPlayer) 88.dp else 16.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = bottomClearance),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visible = message != null,
            enter = if (reducedMotion) {
                fadeIn(tween(MotionTokens.ReducedFade))
            } else {
                slideInVertically(
                    animationSpec = MotionTokens.standardTween(MotionTokens.Base),
                    initialOffsetY = { 48 }
                ) + fadeIn(MotionTokens.standardTween(MotionTokens.Base))
            },
            exit = if (reducedMotion) {
                fadeOut(tween(MotionTokens.ReducedFade))
            } else {
                slideOutVertically(
                    animationSpec = MotionTokens.exitTween(MotionTokens.Base),
                    targetOffsetY = { 40 }
                ) + fadeOut(MotionTokens.exitTween(MotionTokens.Base))
            }
        ) {
            message?.let { msg ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            translationX = dragX
                            translationY = dragY.coerceAtLeast(0f)
                            alpha = (1f - (abs(dragX) / 360f)).coerceIn(0.3f, 1f)
                        }
                        .pointerInput(msg.id) {
                            detectHorizontalDragGestures(
                                onHorizontalDrag = { change, amount ->
                                    change.consume()
                                    dragX += amount
                                },
                                onDragEnd = {
                                    if (abs(dragX) > 100f) onDismiss() else dragX = 0f
                                },
                                onDragCancel = { dragX = 0f }
                            )
                        }
                        .pointerInput(msg.id) {
                            detectVerticalDragGestures(
                                onVerticalDrag = { change, amount ->
                                    if (amount > 0) {
                                        change.consume()
                                        dragY += amount
                                    }
                                },
                                onDragEnd = {
                                    if (dragY > 56f) onDismiss() else dragY = 0f
                                },
                                onDragCancel = { dragY = 0f }
                            )
                        }
                        .then(
                            if (tokens.isDark) {
                                Modifier.border(1.dp, tokens.glassBorder, RoundedCornerShape(PulseRadius.Card))
                            } else Modifier
                        ),
                    shape = RoundedCornerShape(PulseRadius.Card),
                    color = if (tokens.isDark) tokens.menuSurface else tokens.ink
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = msg.text,
                            style = PulseType.body,
                            color = if (tokens.isDark) tokens.textPrimary else tokens.onInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (msg.actionLabel != null && msg.onAction != null) {
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = msg.actionLabel,
                                style = PulseType.label,
                                color = if (tokens.isDark) tokens.accent else tokens.onInk,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(PulseRadius.Chip))
                                    .clickable {
                                        msg.onAction.invoke()
                                        onDismiss()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CreatePlaylistDialog(
    initialName: String = "",
    title: String = "New playlist",
    confirmLabel: String = "Create",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val tokens = EncordeThemeTokens
    var text by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.menuSurface,
        title = { Text(title, style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Playlist name") },
                singleLine = true,
                shape = RoundedCornerShape(PulseRadius.Field),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("playlist_name_input")
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (text.isNotBlank()) onConfirm(text.trim()) },
                enabled = text.isNotBlank(),
                modifier = Modifier.testTag("confirm_playlist_button")
            ) {
                Text(confirmLabel, color = tokens.accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = tokens.textSecondary)
            }
        }
    )
}

@Composable
fun AddToPlaylistDialog(
    subtitle: String,
    playlists: List<PlaylistWithTracks>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (PlaylistWithTracks) -> Unit,
    onCreateNewPlaylist: () -> Unit
) {
    val tokens = EncordeThemeTokens
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.menuSurface,
        title = {
            Column {
                Text("Add to playlist", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            if (playlists.isEmpty()) {
                Text(
                    text = "No playlists yet. Create one to add songs.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
            } else {
                LazyColumn(
                    modifier = Modifier.height(220.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = playlists,
                        key = { it.id },
                        contentType = { "playlist_picker_row" }
                    ) { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(PulseRadius.ListRow))
                                .background(tokens.surfaceRaised)
                                .clickable { onSelectPlaylist(pl) }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = null,
                                tint = tokens.accent
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pl.name, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                                Text(
                                    "${pl.tracks.size} ${if (pl.tracks.size == 1) "song" else "songs"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCreateNewPlaylist) {
                Text("New playlist", color = tokens.accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = tokens.textSecondary)
            }
        }
    )
}

@Composable
fun TopBarScrollBorder(
    isScrolled: Boolean,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val borderAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 1f else 0f,
        animationSpec = if (reducedMotion) {
            tween(durationMillis = 0)
        } else {
            tween(durationMillis = 120, easing = MotionTokens.StandardEasing)
        },
        label = "topbar_scroll_border_alpha"
    )
    val borderColor = if (tokens.isDark) tokens.glassBorder else tokens.outline
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .graphicsLayer { alpha = borderAlpha }
            .background(borderColor)
            .testTag("topbar_scroll_border")
    )
}

@Composable
fun LazyItemScope.encordeAnimateItem(enabled: Boolean = true): Modifier {
    val reducedMotion = LocalReducedMotion.current
    return if (!enabled || reducedMotion) {
        Modifier
    } else {
        Modifier.animateItem(
            fadeInSpec = MotionTokens.listFadeSpec(),
            placementSpec = MotionTokens.listPlacementSpec(),
            fadeOutSpec = MotionTokens.listFadeSpec()
        )
    }
}

@Composable
fun LazyGridItemScope.encordeGridAnimateItem(enabled: Boolean = true): Modifier {
    val reducedMotion = LocalReducedMotion.current
    return if (!enabled || reducedMotion) {
        Modifier
    } else {
        Modifier.animateItem(
            fadeInSpec = MotionTokens.listFadeSpec(),
            placementSpec = MotionTokens.listPlacementSpec(),
            fadeOutSpec = MotionTokens.listFadeSpec()
        )
    }
}

/**
 * Custom PulseSwitch (Encorde token switch): thumb slides with MotionTokens.springSpec(),
 * track color crossfades to accent with MotionTokens.Fast (180ms).
 */
@Composable
fun PulseSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current

    val trackColor by animateColorAsState(
        targetValue = if (checked) tokens.accent else tokens.surfaceRaised,
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "pulse_switch_track"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) tokens.accent else tokens.outline,
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "pulse_switch_border"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 0.dp,
        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else MotionTokens.springSpec(),
        label = "pulse_switch_thumb"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(50.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(trackColor)
                .border(1.dp, borderColor, RoundedCornerShape(14.dp))
                .padding(3.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer {
                        translationX = with(density) { thumbOffset.toPx() }
                    }
                    .clip(CircleShape)
                    .background(if (checked) tokens.onAccent else tokens.textSecondary)
            )
        }
    }
}

fun formatFileSize(sizeBytes: Long): String {
    if (sizeBytes <= 0L) return "0 KB"
    val kb = sizeBytes / 1024.0
    if (kb < 1024.0) {
        return "${kb.toInt().coerceAtLeast(1)} KB"
    }
    val mb = kb / 1024.0
    return String.format(java.util.Locale.US, "%.1f MB", mb)
}

