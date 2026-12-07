package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.example.data.media.ArtworkPaletteCache
import com.example.data.media.ExtractedArtworkColors
import com.example.data.model.AudioTrack
import com.example.playback.OutputDeviceType
import com.example.playback.PlayerUiState
import com.example.ui.components.AlbumArtThumb
import com.example.ui.components.AuroraSeekBar
import com.example.ui.components.MorphingPlayPauseIcon
import com.example.ui.components.SongInfoDialog
import com.example.ui.components.formatDuration
import com.example.ui.components.rememberIsAppForeground
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseThemeTokens
import com.example.ui.theme.pressScale
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 4.2 Now Playing full-screen surface:
 * - Shared-element expand/collapse from Mini Player (artwork, title, artist, play button)
 * - Drag down anywhere to collapse 1:1 with finger, settling via spring(0.8, 400)
 * - Vertical artwork-extracted muted gradient (55% top -> bg bottom, 4.5:1 contrast safe, 600ms crossfade)
 * - Square artwork (full width - 32dp, radius 28dp), static soft colored shadow breathing 30%-40% opacity over 4s only while playing
 * - Artwork resting scale: 1.0 playing / 0.92 paused (380ms standard); horizontal swipe next/prev
 * - Sora 600 22sp title + Inter 400 15sp artist + heart spring 1 -> 1.2 -> 1
 * - Seek bar + transport controls (72dp solid accent play/pause circle with morphing icon)
 * - Bottom row: Equalizer shortcut, output device indicator, Queue button
 */
@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingSheet(
    playerState: PlayerUiState,
    playbackPositionFlow: StateFlow<Long>,
    eqEnabled: Boolean,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onAddToPlaylist: (AudioTrack) -> Unit,
    onGoToAlbum: (String) -> Unit,
    onOpenEqualizerSheet: () -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit,
    onSetSleepTimerMinutes: (Int?) -> Unit,
    onSetSleepTimerEndOfTrack: () -> Unit
) {
    BackHandler(onBack = onCollapse)
    val track = playerState.currentTrack ?: return
    val context = LocalContext.current
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val isForeground = rememberIsAppForeground()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var showOverflowMenu by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showSongInfoDialog by remember { mutableStateOf(false) }

    // Background artwork palette extraction (cached once per song)
    val extracted by produceState(
        initialValue = ArtworkPaletteCache.getCachedColors(track.contentUri)
            ?: ExtractedArtworkColors(tokens.accent, tokens.accent, hasCoverArt = false),
        key1 = track.contentUri,
        key2 = tokens.accent
    ) {
        value = ArtworkPaletteCache.extractOrGetColors(
            context = context,
            trackUri = track.contentUri,
            fallbackArtUri = track.albumArtUri,
            fallbackAccent = tokens.accent
        )
    }

    val safeMutedTop = remember(extracted.muted, tokens.bg, tokens.textPrimary, tokens.textSecondary, tokens.isDark) {
        ArtworkPaletteCache.contrastSafeMutedTop(
            muted = extracted.muted,
            bg = tokens.bg,
            textPrimary = tokens.textPrimary,
            textSecondary = tokens.textSecondary,
            isDark = tokens.isDark
        )
    }

    // 600ms crossfade on track change
    val animatedTopColor by animateColorAsState(
        targetValue = safeMutedTop.copy(alpha = 0.55f),
        animationSpec = tween(durationMillis = if (reducedMotion) MotionTokens.ReducedFade else 600),
        label = "np_bg_top_crossfade"
    )
    val animatedShadowColor by animateColorAsState(
        targetValue = extracted.dominant,
        animationSpec = tween(durationMillis = if (reducedMotion) MotionTokens.ReducedFade else 600),
        label = "np_shadow_color"
    )

    // Drag-down anywhere to collapse 1:1
    val dismissOffsetY = remember { Animatable(0f) }

    // Horizontal swipe on artwork to skip
    var artSwipeX by remember { mutableFloatStateOf(0f) }
    val animArtSwipeX by animateFloatAsState(
        targetValue = artSwipeX,
        animationSpec = MotionTokens.springSpec(),
        label = "np_art_swipe_x"
    )

    // Artwork resting scale: 1.0 playing / 0.92 paused (slow 380ms, standard)
    val artPlayScale by animateFloatAsState(
        targetValue = if (playerState.isPlaying || reducedMotion) 1f else 0.92f,
        animationSpec = MotionTokens.standardTween(MotionTokens.Slow),
        label = "np_art_rest_scale"
    )

    // Ambient breathing shadow opacity: 30% <-> 40% over 4s ONLY while playing & foreground
    val shadowOpacity = if (playerState.isPlaying && isForeground && !reducedMotion) {
        val inf = rememberInfiniteTransition(label = "np_shadow_breathe")
        val a by inf.animateFloat(
            initialValue = 0.30f,
            targetValue = 0.40f,
            animationSpec = infiniteRepeatable(
                animation = tween(4000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "np_shadow_alpha"
        )
        a
    } else {
        0.35f
    }

    // Favorite heart spring pulse (1 -> 1.2 -> 1, no particles)
    val heartScale = remember { Animatable(1f) }
    var lastFavState by remember(track.contentUri) { mutableStateOf(track.isFavorite) }
    LaunchedEffect(track.isFavorite) {
        if (track.isFavorite != lastFavState) {
            lastFavState = track.isFavorite
            if (!reducedMotion && track.isFavorite) {
                heartScale.animateTo(1.2f, MotionTokens.standardTween(MotionTokens.Instant))
                heartScale.animateTo(1f, MotionTokens.springSpec())
            }
        }
    }

    val boundsTransform = remember(reducedMotion) {
        BoundsTransform { _, _ ->
            if (reducedMotion) tween(MotionTokens.ReducedFade)
            else MotionTokens.emphasizedTween(MotionTokens.Slow)
        }
    }

    with(sharedTransitionScope) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = dismissOffsetY.value.coerceAtLeast(0f)
                }
                .background(tokens.bg)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(animatedTopColor, tokens.bg)
                    )
                )
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { _, dragAmount ->
                            val next = (dismissOffsetY.value + dragAmount).coerceAtLeast(0f)
                            scope.launch { dismissOffsetY.snapTo(next) }
                        },
                        onDragEnd = {
                            if (dismissOffsetY.value > 220f) {
                                onCollapse()
                            } else {
                                scope.launch {
                                    dismissOffsetY.animateTo(0f, MotionTokens.springSpec())
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                dismissOffsetY.animateTo(0f, MotionTokens.springSpec())
                            }
                        }
                    )
                }
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // 1. Top Row: Chevron-down, "Playing from {source}", Overflow menu
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onCollapse,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .pressScale()
                            .testTag("now_playing_collapse")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Collapse Now Playing",
                            tint = tokens.textPrimary,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Text(
                        text = "Playing from ${playerState.sourceLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    )

                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .pressScale()
                                .testTag("now_playing_overflow_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "More options",
                                tint = tokens.textPrimary
                            )
                        }

                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                            containerColor = tokens.surfaceRaised
                        ) {
                            DropdownMenuItem(
                                text = { Text("Add to playlist", color = tokens.textPrimary) },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, tint = tokens.textSecondary)
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onAddToPlaylist(track)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Go to album", color = tokens.textPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Album, contentDescription = null, tint = tokens.textSecondary)
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onCollapse()
                                    onGoToAlbum(track.album)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Share file", color = tokens.textPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Share, contentDescription = null, tint = tokens.textSecondary)
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    runCatching {
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = track.mimeType.ifBlank { "audio/*" }
                                            putExtra(Intent.EXTRA_STREAM, Uri.parse(track.contentUri))
                                            putExtra(Intent.EXTRA_TITLE, track.title)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, "Share audio file"))
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Sleep timer", color = tokens.textPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Timer, contentDescription = null, tint = tokens.textSecondary)
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    showSleepTimerSheet = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Song info", color = tokens.textPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Info, contentDescription = null, tint = tokens.textSecondary)
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    showSongInfoDialog = true
                                }
                            )
                        }
                    }
                }

                // 2. Square Artwork (full width minus 32dp total screen margins, radius 28dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // Pre-rendered soft colored shadow from dominant color (40dp blur spread, opacity-only breathing)
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .graphicsLayer {
                                alpha = shadowOpacity
                                scaleX = artPlayScale * 1.14f
                                scaleY = artPlayScale * 1.14f
                                translationY = 18.dp.toPx()
                            }
                    ) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = size.minDimension * 0.56f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    animatedShadowColor,
                                    animatedShadowColor.copy(alpha = 0.45f),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = radius
                            ),
                            radius = radius,
                            center = center
                        )
                    }

                    // Swipeable square artwork with 40% slide skip transition
                    AnimatedContent(
                        targetState = track,
                        transitionSpec = {
                            val dir = if (playerState.lastSkipDirection >= 0) 1 else -1
                            if (reducedMotion) {
                                fadeIn(tween(MotionTokens.ReducedFade)) togetherWith
                                    fadeOut(tween(MotionTokens.ReducedFade))
                            } else {
                                (slideInHorizontally(MotionTokens.standardTween(MotionTokens.Base)) { (dir * it * 0.4f).toInt() } +
                                    fadeIn(MotionTokens.standardTween(MotionTokens.Base))) togetherWith
                                    (slideOutHorizontally(MotionTokens.exitTween(MotionTokens.Base)) { (-dir * it * 0.4f).toInt() } +
                                        fadeOut(MotionTokens.exitTween(MotionTokens.Base)))
                            }
                        },
                        contentKey = { it.contentUri },
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .graphicsLayer {
                                scaleX = artPlayScale
                                scaleY = artPlayScale
                                translationX = animArtSwipeX
                            }
                            .pointerInput(track.contentUri) {
                                detectHorizontalDragGestures(
                                    onHorizontalDrag = { change, amount ->
                                        change.consume()
                                        artSwipeX = (artSwipeX + amount).coerceIn(-240f, 240f)
                                    },
                                    onDragEnd = {
                                        when {
                                            artSwipeX < -84f -> {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onNext()
                                            }
                                            artSwipeX > 84f -> {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onPrevious()
                                            }
                                        }
                                        artSwipeX = 0f
                                    },
                                    onDragCancel = { artSwipeX = 0f }
                                )
                            },
                        label = "np_artwork_skip"
                    ) { activeTrack ->
                        AlbumArtThumb(
                            albumArtUri = activeTrack.albumArtUri,
                            size = 340.dp,
                            cornerRadius = PulseRadius.NowPlayingArt,
                            trackUri = activeTrack.contentUri,
                            title = activeTrack.title,
                            fillContainer = true,
                            modifier = Modifier
                                .fillMaxSize()
                                .sharedElement(
                                    state = rememberSharedContentState(key = "player_artwork"),
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    boundsTransform = boundsTransform
                                )
                        )
                    }
                }

                // 3. Metadata + Seek + Controls + Bottom Row
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Title (Sora 600 22sp) + Artist (Inter 400 15sp) left-aligned, Favorite right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AnimatedContent(
                            targetState = track,
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(tween(MotionTokens.ReducedFade)) togetherWith
                                        fadeOut(tween(MotionTokens.ReducedFade))
                                } else {
                                    (fadeIn(MotionTokens.standardTween(MotionTokens.Base)) +
                                        slideInVertically(MotionTokens.standardTween(MotionTokens.Base)) { 18 }) togetherWith
                                        (fadeOut(MotionTokens.exitTween(MotionTokens.Base)) +
                                            slideOutVertically(MotionTokens.exitTween(MotionTokens.Base)) { -18 })
                                }
                            },
                            contentKey = { it.contentUri },
                            modifier = Modifier.weight(1f),
                            label = "np_meta_crossfade"
                        ) { activeTrack ->
                            Column {
                                Text(
                                    text = activeTrack.title,
                                    style = MaterialTheme.typography.headlineSmall, // Sora 600 22sp
                                    color = tokens.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.sharedBounds(
                                        sharedContentState = rememberSharedContentState(key = "player_title"),
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        boundsTransform = boundsTransform
                                    )
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = activeTrack.artist,
                                    style = MaterialTheme.typography.bodyLarge, // Inter 400 15sp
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

                        Spacer(modifier = Modifier.width(8.dp))

                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleFavorite(track)
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .pressScale()
                                .testTag("now_playing_fav_btn")
                        ) {
                            AnimatedContent(
                                targetState = track.isFavorite,
                                transitionSpec = {
                                    fadeIn(MotionTokens.standardTween(MotionTokens.Fast)) togetherWith
                                        fadeOut(MotionTokens.exitTween(MotionTokens.Fast))
                                },
                                label = "np_fav_icon"
                            ) { fav ->
                                Icon(
                                    imageVector = if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (fav) "Remove favorite" else "Favorite",
                                    tint = if (fav) tokens.accent else tokens.textSecondary,
                                    modifier = Modifier
                                        .size(26.dp)
                                        .graphicsLayer {
                                            scaleX = heartScale.value
                                            scaleY = heartScale.value
                                        }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // 4. Seek bar (4dp track, signature fill, 14dp->20dp thumb, tabular times)
                    AuroraSeekBar(
                        playbackPositionFlow = playbackPositionFlow,
                        durationMs = playerState.durationMs,
                        trackKey = track.contentUri,
                        onSeekTo = onSeekTo
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    // 5. Transport Controls Row (shuffle | prev | 72dp play/pause | next | repeat)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ToggleControlWithDot(
                            active = playerState.shuffleEnabled,
                            icon = Icons.Rounded.Shuffle,
                            contentDescription = "Shuffle",
                            testTag = "now_playing_shuffle",
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleShuffle()
                            }
                        )

                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPrevious()
                            },
                            modifier = Modifier
                                .size(52.dp)
                                .pressScale()
                                .testTag("now_playing_prev")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = "Previous song",
                                tint = tokens.textPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        // 72dp circular solid accent Play/Pause button with morphing vector icon
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .pressScale()
                                .sharedBounds(
                                    sharedContentState = rememberSharedContentState(key = "player_play_btn"),
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    boundsTransform = boundsTransform
                                )
                                .clip(CircleShape)
                                .background(tokens.accent)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onTogglePlayPause()
                                }
                                .testTag("now_playing_play_pause"),
                            contentAlignment = Alignment.Center
                        ) {
                            MorphingPlayPauseIcon(
                                isPlaying = playerState.isPlaying,
                                tint = Color.White,
                                size = 32.dp
                            )
                        }

                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onNext()
                            },
                            modifier = Modifier
                                .size(52.dp)
                                .pressScale()
                                .testTag("now_playing_next")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Next song",
                                tint = tokens.textPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        ToggleControlWithDot(
                            active = playerState.repeatMode != Player.REPEAT_MODE_OFF,
                            icon = if (playerState.repeatMode == Player.REPEAT_MODE_ONE) {
                                Icons.Rounded.RepeatOne
                            } else {
                                Icons.Rounded.Repeat
                            },
                            contentDescription = "Repeat mode",
                            testTag = "now_playing_repeat",
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onCycleRepeat()
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // 6. Bottom Row: Equalizer shortcut | Output device indicator | Queue button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenEqualizerSheet()
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .pressScale()
                                .testTag("now_playing_eq_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Equalizer,
                                contentDescription = "Equalizer and FX",
                                tint = if (eqEnabled) tokens.accent else tokens.textSecondary
                            )
                        }

                        // Output device indicator (+ sleep timer badge if active)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp)
                        ) {
                            val deviceIcon = when (playerState.outputDevice.type) {
                                OutputDeviceType.BLUETOOTH -> Icons.Rounded.BluetoothAudio
                                OutputDeviceType.HEADPHONES -> Icons.Rounded.Headphones
                                OutputDeviceType.PHONE -> Icons.Rounded.Smartphone
                            }
                            Icon(
                                imageVector = deviceIcon,
                                contentDescription = null,
                                tint = tokens.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            val deviceLabel = buildString {
                                append(playerState.outputDevice.label)
                                playerState.sleepTimerRemainingMs?.let { rem ->
                                    append("  •  ${formatDuration(rem)}")
                                }
                                if (playerState.sleepAfterCurrentTrack) {
                                    append("  •  End of track")
                                }
                            }
                            Text(
                                text = deviceLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showQueueSheet = true
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .pressScale()
                                .testTag("now_playing_queue_btn")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = "Open queue",
                                tint = tokens.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }

    if (showQueueSheet) {
        QueueBottomSheet(
            playerState = playerState,
            onDismiss = { showQueueSheet = false },
            onSelectIndex = onSelectQueueIndex,
            onMoveItem = onMoveQueueItem,
            onRemoveIndex = onRemoveQueueIndex
        )
    }

    if (showSleepTimerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSleepTimerSheet = false },
            containerColor = tokens.surface,
            shape = RoundedCornerShape(topStart = PulseRadius.SheetTop, topEnd = PulseRadius.SheetTop)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Sleep timer",
                    style = MaterialTheme.typography.titleLarge,
                    color = tokens.textPrimary,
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
                            .clip(RoundedCornerShape(PulseRadius.ListRow))
                            .clickable {
                                action()
                                showSleepTimerSheet = false
                            }
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = tokens.textPrimary
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showSongInfoDialog) {
        SongInfoDialog(
            track = track,
            onDismiss = { showSongInfoDialog = false }
        )
    }
}

@Composable
private fun ToggleControlWithDot(
    active: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val tint by animateColorAsState(
        targetValue = if (active) tokens.accent else tokens.textSecondary,
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "toggle_tint"
    )
    val dotScale by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else MotionTokens.springSpec(),
        label = "toggle_dot_scale"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .pressScale()
                .testTag(testTag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(4.dp)
                .graphicsLayer {
                    scaleX = dotScale
                    scaleY = dotScale
                    alpha = dotScale
                }
                .clip(CircleShape)
                .background(tokens.accent)
        )
    }
}
