package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import com.example.data.local.BeatVisualsMode
import com.example.data.media.AudioFftSpectrumBeatAnalyzer
import com.example.data.media.BeatEvent
import com.example.data.media.BeatType
import com.example.data.media.LoudnessEnvelope
import com.example.data.media.NowPlayingArtworkBundle
import com.example.data.media.NowPlayingArtworkProcessor
import com.example.data.media.NowPlayingAudioSync
import com.example.data.media.OfflineAudioAnalysis
import com.example.data.media.TrackAnalysisCoordinator
import com.example.data.media.TrackBitrateCache
import com.example.data.media.WaveformAnalyzer
import com.example.data.media.buildNowPlayingInfoChips
import com.example.data.model.AudioTrack
import com.example.playback.OutputDeviceType
import com.example.playback.PlayerUiState
import com.example.playback.UpNextState
import com.example.ui.components.AlbumArtThumb
import com.example.ui.components.formatDuration
import com.example.ui.components.rememberIsAppForeground
import com.example.ui.nowplaying.CookieArtworkCenterpiece
import com.example.ui.nowplaying.CookieShape
import com.example.ui.nowplaying.NowPlayingBeatVisualsCanvas
import com.example.ui.nowplaying.NowPlayingSpring
import com.example.ui.nowplaying.RibbonTimeline
import com.example.ui.nowplaying.rememberOrbitProgressVisualState
import com.example.ui.theme.DarkTokens
import com.example.ui.theme.LightPaperGrainBackdrop
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.NowPlayingColorMath
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseSpace
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.PulseType
import com.example.ui.theme.pressScale
import com.example.ui.theme.rememberAnimatedBeatVisualThemeStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun NowPlayingSheet(
    playerState: PlayerUiState,
    playbackPositionFlow: StateFlow<Long>,
    eqEnabled: Boolean,
    playCount: Int = 0,
    lastPlayedAtMs: Long = 0L,
    fileLocation: String? = null,
    upNextStateFlow: StateFlow<UpNextState>? = null,
    shuffleEnabledFlow: StateFlow<Boolean>? = null,
    repeatModeFlow: StateFlow<Int>? = null,
    beatVisualsMode: BeatVisualsMode = BeatVisualsMode.FULL,
    onBeatVisualsModeChange: (BeatVisualsMode) -> Unit = {},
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
    onSetSleepTimerEndOfTrack: () -> Unit,
    onToggleUseOriginalTitle: (AudioTrack) -> Unit = {},
    onSwapTitleArtist: (AudioTrack) -> Unit = {},
    onShuffleAll: () -> Unit = {},
    readPlayerPositionMs: () -> Long = { playbackPositionFlow.value }
) {
    BackHandler(onBack = onCollapse)
    val track = playerState.currentTrack ?: return
    val isPlaying = playerState.isPlaying
    val liveShuffleEnabled = if (shuffleEnabledFlow != null) {
        shuffleEnabledFlow.collectAsStateWithLifecycle().value
    } else {
        playerState.shuffleEnabled
    }
    val liveRepeatMode = if (repeatModeFlow != null) {
        repeatModeFlow.collectAsStateWithLifecycle().value
    } else {
        playerState.repeatMode
    }
    val context = LocalContext.current
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val isForeground = rememberIsAppForeground()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val latestReadPos by rememberUpdatedState(readPlayerPositionMs)

    if (!view.isInEditMode) {
        DisposableEffect(view, tokens.isDark) {
            val window = (view.context as? Activity)?.window
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            controller?.isAppearanceLightStatusBars = !tokens.isDark
            controller?.isAppearanceLightNavigationBars = !tokens.isDark
            onDispose {
                controller?.isAppearanceLightStatusBars = !tokens.isDark
                controller?.isAppearanceLightNavigationBars = !tokens.isDark
            }
        }
    }

    var showOverflowMenu by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showSongInfoDialog by remember { mutableStateOf(false) }
    var isScrubbingTimeline by remember { mutableStateOf(false) }
    var timelineScrubProgress by remember { mutableFloatStateOf(0f) }
    var timelineScrubReleaseSeq by remember { mutableIntStateOf(0) }
    var timelineScrubReleaseTarget by remember { mutableFloatStateOf(0f) }

    // Frame-updated playback position + spin angle + fallback detector (zero per-frame allocations)
    val framePositionMs = remember(track.contentUri) { mutableLongStateOf(latestReadPos()) }
    val isFallbackPulseState = remember(track.contentUri) { mutableStateOf(true) }
    val spinAngleDegState = remember(track.contentUri) { mutableFloatStateOf(0f) }

    LaunchedEffect(playbackPositionFlow, isPlaying) {
        if (!isPlaying) {
            playbackPositionFlow.collect { pos ->
                framePositionMs.longValue = pos
            }
        }
    }

    val loudnessEnvelope by produceState(
        initialValue = WaveformAnalyzer.getCachedEnvelope(track.contentUri) ?: LoudnessEnvelope.Empty,
        key1 = track.contentUri
    ) {
        value = WaveformAnalyzer.getOrComputeEnvelope(
            context = context,
            trackUri = track.contentUri,
            durationHintMs = playerState.durationMs
        )
    }

    val offlineAudioAnalysis by produceState<OfflineAudioAnalysis?>(
        initialValue = AudioFftSpectrumBeatAnalyzer.getCached(track.contentUri),
        key1 = track.contentUri
    ) {
        val cacheId = if (track.id > 0L) {
            track.id.toString()
        } else {
            AudioFftSpectrumBeatAnalyzer.resolveSongCacheFileKey(track.contentUri)
        }
        value = AudioFftSpectrumBeatAnalyzer.getOrAnalyze(
            context = context,
            trackUri = track.contentUri,
            songId = cacheId,
            durationHintMs = playerState.durationMs
        )
    }

    val audioSync = remember(track.contentUri) {
        NowPlayingAudioSync(initialTrackKey = track.contentUri).apply {
            onTrackChanged(
                trackKey = track.contentUri,
                initialPositionMs = latestReadPos(),
                analysis = AudioFftSpectrumBeatAnalyzer.getCached(track.contentUri)
            )
        }
    }
    val latestBeatHolder = remember(track.contentUri) { arrayOfNulls<BeatEvent>(1) }
    val bassBeatSignal = remember(track.contentUri) { mutableIntStateOf(0) }

    LaunchedEffect(track.contentUri, offlineAudioAnalysis) {
        audioSync.setOfflineAnalysis(
            analysis = offlineAudioAnalysis,
            currentPositionMs = latestReadPos()
        )
    }

    LaunchedEffect(
        track.contentUri,
        isPlaying,
        isForeground,
        isScrubbingTimeline,
        loudnessEnvelope,
        offlineAudioAnalysis,
        reducedMotion
    ) {
        val initialPos = latestReadPos()
        framePositionMs.longValue = initialPos
        if (loudnessEnvelope.samples.isEmpty()) {
            isFallbackPulseState.value = true
        }
        if (!isPlaying || !isForeground || isScrubbingTimeline) {
            val envSample = if (loudnessEnvelope.samples.isEmpty()) 0f else loudnessEnvelope.sampleAt(initialPos)
            audioSync.updateFrame(
                positionMs = initialPos,
                dtMs = 16f,
                isPlaying = isPlaying,
                isScrubbing = isScrubbingTimeline,
                isScreenVisible = isForeground,
                envelopeEnergy = envSample
            )
        }
        if (isPlaying && isForeground) {
            var lowStartNs = 0L
            var prevFrameNs = 0L
            while (isActive) {
                withFrameNanos { nowNs ->
                    val pos = latestReadPos()
                    framePositionMs.longValue = pos
                    val dtSec = if (prevFrameNs == 0L) 0f else ((nowNs - prevFrameNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    if (!reducedMotion) {
                        spinAngleDegState.floatValue = (spinAngleDegState.floatValue + 12f * dtSec) % 360f
                    }
                    prevFrameNs = nowNs

                    val envSample = if (loudnessEnvelope.samples.isEmpty()) {
                        lowStartNs = 0L
                        if (!isFallbackPulseState.value) isFallbackPulseState.value = true
                        0f
                    } else {
                        val sample = loudnessEnvelope.sampleAt(pos)
                        if (sample < 0.05f) {
                            if (lowStartNs == 0L) {
                                lowStartNs = nowNs
                            } else if (nowNs - lowStartNs >= 1_000_000_000L) {
                                if (!isFallbackPulseState.value) isFallbackPulseState.value = true
                            }
                        } else {
                            lowStartNs = 0L
                            if (isFallbackPulseState.value) isFallbackPulseState.value = false
                        }
                        sample
                    }

                    audioSync.updateFrame(
                        positionMs = pos,
                        dtMs = if (dtSec <= 0f) 16f else dtSec * 1000f,
                        isPlaying = isPlaying,
                        isScrubbing = isScrubbingTimeline,
                        isScreenVisible = isForeground,
                        envelopeEnergy = envSample,
                        onBeatFired = { beat ->
                            latestBeatHolder[0] = beat
                            if (beat.type == BeatType.BASS) {
                                bassBeatSignal.intValue += 1
                            }
                        }
                    )
                }
            }
        }
    }

    val maxCenterpiecePx = remember(density) {
        with(density) { 300.dp.toPx().roundToInt().coerceAtLeast(1) }
    }
    var artworkBundle by remember(track.contentUri, tokens.accent) {
        val cachedBundle = NowPlayingArtworkProcessor.getCached(track.contentUri)
        val cachedColors = cachedBundle?.toColors() ?: NowPlayingArtworkProcessor.getCachedColors(track.contentUri)
        mutableStateOf(
            cachedBundle
                ?: NowPlayingArtworkBundle(
                    trackKey = track.contentUri,
                    croppedBitmap = null,
                    blurredBackground = null,
                    dominant = cachedColors?.dominant ?: DarkTokens.noArtFallbackAccent,
                    vibrant = cachedColors?.vibrant ?: DarkTokens.noArtFallbackAccent,
                    darkMuted = cachedColors?.darkMuted ?: tokens.canvas,
                    muted = cachedColors?.muted ?: DarkTokens.noArtFallbackAccent,
                    hasCoverArt = cachedColors?.hasCoverArt ?: false,
                    hasVibrantSwatch = cachedColors?.hasVibrantSwatch ?: false
                )
        )
    }
    LaunchedEffect(track.contentUri, tokens.accent, maxCenterpiecePx) {
        val loaded = NowPlayingArtworkProcessor.loadOrProcess(
            context = context,
            trackUri = track.contentUri,
            fallbackArtUri = track.albumArtUri,
            fallbackAccent = DarkTokens.noArtFallbackAccent,
            targetDisplayPx = maxCenterpiecePx
        )
        NowPlayingArtworkProcessor.rememberLastOpenedColors(track.contentUri, loaded.toColors())
        artworkBundle = loaded
    }

    val glowBitmap by produceState<ImageBitmap?>(
        initialValue = NowPlayingArtworkProcessor.getCachedGlowBitmap()
    ) {
        value = NowPlayingArtworkProcessor.getOrCreateGlowBitmap(context)
    }

    // Accent & top aurora glow safety for DARK ONLY (#8FB4FF no-art fallback); LIGHT is Paper monochrome.
    val safeDarkAccent = remember(
        artworkBundle.dominant,
        artworkBundle.vibrant,
        artworkBundle.hasCoverArt,
        artworkBundle.hasVibrantSwatch,
        tokens.isDark
    ) {
        if (!tokens.isDark || !artworkBundle.hasCoverArt) {
            DarkTokens.noArtFallbackAccent
        } else {
            NowPlayingColorMath.adjustDarkSongAccent(
                extracted = artworkBundle.dominant,
                vibrantSwatch = if (artworkBundle.hasVibrantSwatch) artworkBundle.vibrant else null
            )
        }
    }

    val safeDarkSecondary = remember(
        safeDarkAccent,
        artworkBundle.vibrant,
        artworkBundle.hasCoverArt,
        artworkBundle.hasVibrantSwatch,
        tokens.isDark
    ) {
        if (!tokens.isDark || !artworkBundle.hasCoverArt) {
            NowPlayingColorMath.adjustDarkSecondaryGlow(DarkTokens.noArtFallbackAccent)
        } else {
            NowPlayingColorMath.adjustDarkSecondaryGlow(
                primaryAccent = safeDarkAccent,
                vibrantSwatch = if (artworkBundle.hasVibrantSwatch) artworkBundle.vibrant else null
            )
        }
    }

    val animatedDarkAccentState = animateColorAsState(
        targetValue = if (tokens.isDark) safeDarkAccent else tokens.accent,
        animationSpec = tween(durationMillis = if (reducedMotion) MotionTokens.ReducedFade else 700),
        label = "np_dark_accent_crossfade"
    )

    val rawSongAccentForVisuals = remember(
        artworkBundle.dominant,
        artworkBundle.vibrant,
        artworkBundle.hasCoverArt,
        artworkBundle.hasVibrantSwatch
    ) {
        when {
            !artworkBundle.hasCoverArt -> DarkTokens.accent
            artworkBundle.hasVibrantSwatch -> artworkBundle.vibrant
            else -> artworkBundle.dominant
        }
    }
    val beatVisualThemeStyleState = rememberAnimatedBeatVisualThemeStyle(
        isDark = tokens.isDark,
        rawSongAccent = rawSongAccentForVisuals,
        reducedMotion = reducedMotion
    )

    val safeOrbitDurationMs = playerState.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
    val latestOrbitDurationMs by rememberUpdatedState(safeOrbitDurationMs)
    val orbitVisualState = rememberOrbitProgressVisualState(
        trackUri = track.contentUri,
        playbackProgressProvider = {
            val posMs = if (isPlaying) framePositionMs.longValue else playbackPositionFlow.value
            (posMs.toFloat() / latestOrbitDurationMs.toFloat()).coerceIn(0f, 1f)
        },
        isPlaying = isPlaying,
        isForeground = isForeground,
        isScrubbingProvider = { isScrubbingTimeline },
        scrubProgressProvider = { timelineScrubProgress },
        scrubReleaseSequence = timelineScrubReleaseSeq,
        scrubReleaseTargetProvider = { timelineScrubReleaseTarget },
        latestBeatEvent = null,
        reducedMotion = reducedMotion,
        bassBeatSignal = bassBeatSignal
    )

    LaunchedEffect(isScrubbingTimeline) {
        TrackAnalysisCoordinator.setInteractionActive(isScrubbingTimeline, "timeline_scrub")
    }
    DisposableEffect(Unit) {
        onDispose {
            TrackAnalysisCoordinator.setInteractionActive(false, "timeline_scrub")
        }
    }

    val staticOneState = remember { mutableFloatStateOf(1.0f) }
    val infTransition = if (isPlaying && !reducedMotion && isForeground) {
        rememberInfiniteTransition(label = "np_living_loop")
    } else {
        null
    }

    val breathScaleState: State<Float> = if (infTransition != null) {
        infTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.05f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "np_breath_scale"
        )
    } else {
        staticOneState
    }

    val playActiveBlendState: State<Float> = animateFloatAsState(
        targetValue = if (isPlaying && !reducedMotion) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (reducedMotion) MotionTokens.ReducedFade else 450,
            easing = FastOutSlowInEasing
        ),
        label = "np_play_active_blend"
    )

    val artPauseScaleState: State<Float> = animateFloatAsState(
        targetValue = when {
            reducedMotion -> 1f
            isScrubbingTimeline -> 0.96f
            isPlaying -> 1f
            else -> 0.90f
        },
        animationSpec = tween(
            durationMillis = if (reducedMotion) MotionTokens.ReducedFade else 450,
            easing = FastOutSlowInEasing
        ),
        label = "np_art_pause_scale"
    )

    val artScrubAlphaState: State<Float> = animateFloatAsState(
        targetValue = if (isScrubbingTimeline) 0.85f else 1f,
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "np_art_scrub_alpha"
    )

    // Screen-open choreography (0.80 -> 1.0 spring artwork, 500ms bg/glow fade, 5 staggered items 40dp->0)
    val openRisePx = with(density) { 40.dp.toPx() }
    val bgOpenAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val artOpenScale = remember { Animatable(if (reducedMotion) 1f else 0.80f) }
    val artOpenAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val rowAlpha = remember { List(5) { Animatable(if (reducedMotion) 1f else 0f) } }
    val rowOffsetY = remember { List(5) { Animatable(if (reducedMotion) 0f else openRisePx) } }

    LaunchedEffect(Unit) {
        if (reducedMotion) {
            bgOpenAlpha.snapTo(1f)
            artOpenScale.snapTo(1f)
            artOpenAlpha.snapTo(1f)
            rowAlpha.forEach { it.snapTo(1f) }
            rowOffsetY.forEach { it.snapTo(0f) }
        } else {
            launch { bgOpenAlpha.animateTo(1f, tween(durationMillis = 500, easing = FastOutSlowInEasing)) }
            launch { artOpenAlpha.animateTo(1f, tween(durationMillis = 350, easing = FastOutSlowInEasing)) }
            launch { artOpenScale.animateTo(1f, NowPlayingSpring) }
            rowAlpha.indices.forEach { idx ->
                launch {
                    delay(idx * 60L)
                    launch { rowAlpha[idx].animateTo(1f, tween(durationMillis = 400, easing = FastOutSlowInEasing)) }
                    launch { rowOffsetY[idx].animateTo(0f, tween(durationMillis = 400, easing = FastOutSlowInEasing)) }
                }
            }
        }
    }

    val dismissOffsetY = remember { Animatable(0f) }
    var artworkWidthPx by remember { mutableFloatStateOf(900f) }
    val swipeOffsetX = remember(track.contentUri) { Animatable(0f) }

    // Play/Pause button press scale (0.88) & 90° toggle rotation
    val playInteractionSource = remember { MutableInteractionSource() }
    val isPlayPressed by playInteractionSource.collectIsPressedAsState()
    val playPressScaleState: State<Float> = animateFloatAsState(
        targetValue = if (isPlayPressed && !reducedMotion) 0.88f else 1f,
        animationSpec = if (isPlayPressed) tween(durationMillis = 80) else NowPlayingSpring,
        label = "np_play_press_scale"
    )
    var lastPlayingState by remember { mutableStateOf(isPlaying) }
    val playIconRotateDelta = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        if (isPlaying != lastPlayingState) {
            val startAngle = if (isPlaying) -90f else 90f
            lastPlayingState = isPlaying
            if (!reducedMotion) {
                playIconRotateDelta.snapTo(startAngle)
                playIconRotateDelta.animateTo(0f, NowPlayingSpring)
            } else {
                playIconRotateDelta.snapTo(0f)
            }
        }
    }

    val prevNudgePx = remember { Animatable(0f) }
    val nextNudgePx = remember { Animatable(0f) }
    val nudgeDistPx = with(density) { 8.dp.toPx() }

    val heartScale = remember { Animatable(1f) }
    val favBurstProgress = remember { Animatable(1f) }
    var favBurstNonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(favBurstNonce) {
        if (favBurstNonce > 0 && !reducedMotion) {
            launch {
                heartScale.snapTo(1f)
                heartScale.animateTo(
                    targetValue = 1f,
                    animationSpec = keyframes {
                        durationMillis = 400
                        1.0f at 0
                        1.35f at 160
                        1.0f at 400
                    }
                )
            }
            launch {
                favBurstProgress.snapTo(0f)
                favBurstProgress.animateTo(1f, tween(durationMillis = 400, easing = FastOutSlowInEasing))
            }
        }
    }

    val upNextState = if (upNextStateFlow != null) {
        upNextStateFlow.collectAsStateWithLifecycle().value
    } else {
        val queue = playerState.queue
        when {
            liveRepeatMode == Player.REPEAT_MODE_ONE -> UpNextState(
                nextTrack = track,
                nextQueueIndex = playerState.currentIndex,
                isRepeatingCurrent = true,
                isEndOfQueue = false
            )
            playerState.nextIndex != C.INDEX_UNSET && playerState.nextIndex in queue.indices -> UpNextState(
                nextTrack = queue[playerState.nextIndex],
                nextQueueIndex = playerState.nextIndex,
                isRepeatingCurrent = false,
                isEndOfQueue = false
            )
            else -> UpNextState(
                nextTrack = null,
                nextQueueIndex = C.INDEX_UNSET,
                isRepeatingCurrent = false,
                isEndOfQueue = true
            )
        }
    }
    val upNextTrack = upNextState.nextTrack

    val bitrateKbps by produceState<Int?>(
        initialValue = TrackBitrateCache.getCached(track.contentUri),
        key1 = track.contentUri
    ) {
        value = TrackBitrateCache.getOrLoad(context, track.contentUri)
    }

    val infoChips = remember(
        track.contentUri,
        track.mimeType,
        bitrateKbps,
        playCount,
        track.isFavorite
    ) {
        buildNowPlayingInfoChips(
            mimeType = track.mimeType,
            contentUri = track.contentUri,
            bitrateKbps = bitrateKbps,
            playCount = playCount,
            isFavorite = track.isFavorite
        )
    }

    val energyProvider: () -> Float = remember(loudnessEnvelope, track.contentUri, reducedMotion, isPlaying) {
        {
            if (reducedMotion || !isPlaying) {
                0f
            } else if (!isFallbackPulseState.value && loudnessEnvelope.samples.isNotEmpty()) {
                loudnessEnvelope.sampleAt(framePositionMs.longValue)
            } else {
                ((breathScaleState.value - 1f) / 0.05f).coerceIn(0f, 1f)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = dismissOffsetY.value.coerceAtLeast(0f)
            }
            .background(tokens.canvas)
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
                            scope.launch { dismissOffsetY.animateTo(0f, NowPlayingSpring) }
                        }
                    },
                    onDragCancel = {
                        scope.launch { dismissOffsetY.animateTo(0f, NowPlayingSpring) }
                    }
                )
            }
    ) {
        if (tokens.isDark) {
            PulseSignatureGlowBackdrop(
                primaryColor = safeDarkAccent,
                secondaryColor = safeDarkSecondary,
                deepColor = tokens.glowDeep,
                alphaProvider = { bgOpenAlpha.value },
                crossfadeMs = if (reducedMotion) 0 else 700
            )
        } else {
            LightPaperGrainBackdrop()
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = PulseSpace.Screen, vertical = PulseSpace.Grid2)
        ) {
            val availableHeight = maxHeight
            val screenWidth = maxWidth + PulseSpace.Screen * 2
            val desiredCenterpiece = minOf(300.dp, screenWidth - 80.dp, availableHeight * 0.38f)
                .coerceAtLeast(110.dp)

            val artGap = if (availableHeight < 660.dp) 12.dp else 18.dp
            val sectionGap = if (availableHeight < 660.dp) 10.dp else 12.dp

            // Small-screen progressive adaptation:
            // full chrome height (~476dp), hide info chips first (-38dp), then shrink up-next to 52dp (-8dp)
            val fullChromeDp = 476.dp
            val noChipsChromeDp = fullChromeDp - 38.dp
            val showInfoChips = infoChips.isNotEmpty() && availableHeight >= fullChromeDp + desiredCenterpiece
            val compactUpNext = availableHeight < noChipsChromeDp + desiredCenterpiece

            val topCircleBg = if (tokens.isDark) tokens.glass else tokens.surfaceRaised
            val topCircleBorder = if (tokens.isDark) tokens.glassBorder else tokens.outline

            Column(modifier = Modifier.fillMaxSize()) {
                // 1. Top row: chevron (40dp circle) | "Playing from {source}" | overflow (40dp circle)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("now_playing_top_row"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .pressScale()
                            .clickable(onClick = onCollapse)
                            .testTag("now_playing_collapse"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(topCircleBg)
                                .border(1.dp, topCircleBorder, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Collapse Now Playing",
                                tint = tokens.textPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Text(
                        text = "Playing from ${playerState.sourceLabel}",
                        style = PulseType.caption,
                        color = tokens.textSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    )

                    Box {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .pressScale()
                                .clickable { showOverflowMenu = true }
                                .testTag("now_playing_overflow_btn"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(topCircleBg)
                                    .border(1.dp, topCircleBorder, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "More options",
                                    tint = tokens.textPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                            containerColor = tokens.menuSurface
                        ) {
                            DropdownMenuItem(
                                text = { Text("Add to playlist", style = PulseType.label, color = tokens.textPrimary) },
                                leadingIcon = {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.PlaylistAdd,
                                        contentDescription = null,
                                        tint = tokens.textSecondary
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onAddToPlaylist(track)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Go to album", style = PulseType.label, color = tokens.textPrimary) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Album,
                                        contentDescription = null,
                                        tint = tokens.textSecondary
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onCollapse()
                                    onGoToAlbum(track.album)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Share file", style = PulseType.label, color = tokens.textPrimary) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Share,
                                        contentDescription = null,
                                        tint = tokens.textSecondary
                                    )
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
                                text = { Text("Sleep timer", style = PulseType.label, color = tokens.textPrimary) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Timer,
                                        contentDescription = null,
                                        tint = tokens.textSecondary
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    showSleepTimerSheet = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Song info", style = PulseType.label, color = tokens.textPrimary) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Info,
                                        contentDescription = null,
                                        tint = tokens.textSecondary
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    showSongInfoDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (track.useOriginalTitle) "Use cleaned title" else "Use original title",
                                        style = PulseType.label,
                                        color = tokens.textPrimary
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Info,
                                        contentDescription = null,
                                        tint = tokens.textSecondary
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onToggleUseOriginalTitle(track)
                                },
                                modifier = Modifier.testTag("now_playing_overflow_toggle_original_title")
                            )
                            HorizontalDivider(
                                color = tokens.outline,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                            Text(
                                text = "Beat visuals",
                                style = PulseType.caption,
                                color = tokens.textSecondary,
                                modifier = Modifier
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .testTag("now_playing_overflow_beat_visuals_header")
                            )
                            BeatVisualsMode.entries.forEach { mode ->
                                val isSelected = mode == beatVisualsMode
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = mode.label,
                                            style = PulseType.label,
                                            color = if (isSelected) tokens.accent else tokens.textPrimary
                                        )
                                    },
                                    leadingIcon = {
                                        RadioButton(
                                            selected = isSelected,
                                            onClick = null,
                                            colors = RadioButtonDefaults.colors(
                                                selectedColor = tokens.accent,
                                                unselectedColor = tokens.textSecondary
                                            )
                                        )
                                    },
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onBeatVisualsModeChange(mode)
                                        showOverflowMenu = false
                                    },
                                    modifier = Modifier
                                        .semantics {
                                            role = Role.RadioButton
                                            selected = isSelected
                                        }
                                        .testTag("now_playing_beat_visuals_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(artGap))

                // 2. Centerpiece: spinning cookie artwork + decorative CookieRing
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onSizeChanged { sz ->
                            if (sz.width > 0) artworkWidthPx = sz.width.toFloat()
                        }
                        .testTag("now_playing_centerpiece"),
                    contentAlignment = Alignment.Center
                ) {
                    val slotSize = minOf(desiredCenterpiece, maxHeight, maxWidth)
                    val slotSizePx = with(density) { slotSize.toPx().roundToInt().coerceAtLeast(1) }

                    val centerTotalScaleProvider: () -> Float = {
                        val activeBlend = playActiveBlendState.value
                        val useFallback = isFallbackPulseState.value || loudnessEnvelope.samples.isEmpty()
                        val beatScale = if (!isScrubbingTimeline && !reducedMotion) {
                            if (useFallback) {
                                1f + (breathScaleState.value - 1f) * activeBlend
                            } else {
                                1f + (0.04f * loudnessEnvelope.sampleAt(framePositionMs.longValue)) * activeBlend
                            }
                        } else {
                            1f
                        }
                        artOpenScale.value * artPauseScaleState.value * beatScale
                    }
                    val centerArtAlphaProvider: () -> Float = {
                        val maxDrag = (artworkWidthPx * 0.72f).coerceAtLeast(1f)
                        val dragProgress = (abs(swipeOffsetX.value) / maxDrag).coerceIn(0f, 1f)
                        artOpenAlpha.value * artScrubAlphaState.value * (1f - 0.40f * dragProgress).coerceIn(0.6f, 1f)
                    }
                    val centerMorphFractionProvider: () -> Float = {
                        if (reducedMotion) 1f else playActiveBlendState.value
                    }

                    NowPlayingBeatVisualsCanvas(
                        artworkDiameter = slotSize,
                        screenWidth = screenWidth,
                        audioSync = audioSync,
                        energyProvider = energyProvider,
                        latestBeatProvider = { latestBeatHolder[0] },
                        themeStyleProvider = { beatVisualThemeStyleState.value },
                        reducedMotion = reducedMotion,
                        beatVisualsMode = beatVisualsMode,
                        isPlaying = isPlaying,
                        isScrubbingProvider = { isScrubbingTimeline },
                        isScreenVisible = isForeground,
                        artworkSpinAngleDegProvider = { if (reducedMotion) 0f else spinAngleDegState.floatValue },
                        traceProgressProvider = orbitVisualState.traceProgressProvider,
                        dotProgressProvider = orbitVisualState.dotProgressProvider,
                        dotScaleProvider = orbitVisualState.dotScaleProvider,
                        morphFractionProvider = centerMorphFractionProvider,
                        ringScaleProvider = centerTotalScaleProvider,
                        ringTranslationXProvider = { swipeOffsetX.value },
                        ringAlphaProvider = centerArtAlphaProvider,
                        modifier = Modifier
                            .requiredWidth(screenWidth)
                            .fillMaxHeight()
                    )

                    AnimatedContent(
                        targetState = track,
                        transitionSpec = {
                            val dir = if (playerState.lastSkipDirection >= 0) 1 else -1
                            if (reducedMotion) {
                                fadeIn(tween(MotionTokens.ReducedFade)) togetherWith
                                    fadeOut(tween(MotionTokens.ReducedFade))
                            } else {
                                (slideInHorizontally(tween(durationMillis = 380, easing = FastOutSlowInEasing)) { dir * it } +
                                    scaleIn(
                                        initialScale = 0.85f,
                                        animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing)
                                    ) +
                                    fadeIn(tween(durationMillis = 380, easing = FastOutSlowInEasing))) togetherWith
                                    (slideOutHorizontally(tween(durationMillis = 380, easing = FastOutSlowInEasing)) { -dir * it } +
                                        fadeOut(tween(durationMillis = 380, easing = FastOutSlowInEasing)))
                            }
                        },
                        contentKey = { it.contentUri },
                        modifier = Modifier
                            .size(slotSize)
                            .pointerInput(track.contentUri) {
                                val velocityTracker = VelocityTracker()
                                detectHorizontalDragGestures(
                                    onDragStart = { velocityTracker.resetTracking() },
                                    onHorizontalDrag = { change, amount ->
                                        change.consume()
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        val limit = artworkWidthPx * 0.72f
                                        scope.launch {
                                            swipeOffsetX.snapTo((swipeOffsetX.value + amount).coerceIn(-limit, limit))
                                        }
                                    },
                                    onDragEnd = {
                                        val vx = velocityTracker.calculateVelocity().x
                                        val currentX = swipeOffsetX.value
                                        val threshold = artworkWidthPx * 0.30f
                                        when {
                                            currentX < -threshold || vx < -750f -> {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onNext()
                                                scope.launch { swipeOffsetX.animateTo(0f, NowPlayingSpring) }
                                            }
                                            currentX > threshold || vx > 750f -> {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onPrevious()
                                                scope.launch { swipeOffsetX.animateTo(0f, NowPlayingSpring) }
                                            }
                                            else -> {
                                                scope.launch { swipeOffsetX.animateTo(0f, NowPlayingSpring) }
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        scope.launch { swipeOffsetX.animateTo(0f, NowPlayingSpring) }
                                    }
                                )
                            },
                        label = "np_artwork_skip"
                    ) { activeTrack ->
                        var activeBundle by remember(activeTrack.contentUri, slotSizePx) {
                            mutableStateOf(
                                if (activeTrack.contentUri == track.contentUri) {
                                    artworkBundle
                                } else {
                                    NowPlayingArtworkProcessor.getCached(activeTrack.contentUri)
                                        ?: NowPlayingArtworkBundle(
                                            trackKey = activeTrack.contentUri,
                                            croppedBitmap = null,
                                            blurredBackground = null,
                                            dominant = DarkTokens.noArtFallbackAccent,
                                            vibrant = DarkTokens.noArtFallbackAccent,
                                            darkMuted = tokens.canvas,
                                            muted = DarkTokens.noArtFallbackAccent,
                                            hasCoverArt = false,
                                            hasVibrantSwatch = false
                                        )
                                }
                            )
                        }
                        LaunchedEffect(activeTrack.contentUri, slotSizePx) {
                            activeBundle = NowPlayingArtworkProcessor.loadOrProcess(
                                context = context,
                                trackUri = activeTrack.contentUri,
                                fallbackArtUri = activeTrack.albumArtUri,
                                fallbackAccent = DarkTokens.noArtFallbackAccent,
                                targetDisplayPx = slotSizePx
                            )
                        }

                        CookieArtworkCenterpiece(
                            artworkBitmap = activeBundle.croppedBitmap,
                            fallbackTitle = activeTrack.displayTitle,
                            fallbackSizeHint = slotSize,
                            glowBitmap = glowBitmap,
                            isDark = tokens.isDark,
                            songAccent = if (tokens.isDark) safeDarkAccent else tokens.accent,
                            ringStrokeColor = tokens.ringStroke,
                            energyProvider = energyProvider,
                            spinAngleDegProvider = {
                                if (reducedMotion) 0f else spinAngleDegState.floatValue
                            },
                            totalScaleProvider = {
                                val activeBlend = playActiveBlendState.value
                                val useFallback = isFallbackPulseState.value || loudnessEnvelope.samples.isEmpty()
                                val beatScale = if (!isScrubbingTimeline && !reducedMotion) {
                                    if (useFallback) {
                                        1f + (breathScaleState.value - 1f) * activeBlend
                                    } else {
                                        1f + (0.04f * loudnessEnvelope.sampleAt(framePositionMs.longValue)) * activeBlend
                                    }
                                } else {
                                    1f
                                }
                                artOpenScale.value * artPauseScaleState.value * beatScale
                            },
                            dragXProvider = { swipeOffsetX.value },
                            artAlphaProvider = {
                                val maxDrag = (artworkWidthPx * 0.72f).coerceAtLeast(1f)
                                val dragProgress = (abs(swipeOffsetX.value) / maxDrag).coerceIn(0f, 1f)
                                artOpenAlpha.value * artScrubAlphaState.value * (1f - 0.40f * dragProgress).coerceIn(0.6f, 1f)
                            },
                            glowAlphaProvider = {
                                val activeBlend = playActiveBlendState.value
                                val e = energyProvider()
                                val baseGlow = 0.30f + 0.40f * e
                                (baseGlow * activeBlend * artScrubAlphaState.value).coerceIn(0f, 0.85f)
                            },
                            reducedMotion = reducedMotion,
                            morphFractionProvider = {
                                if (reducedMotion) 1f else playActiveBlendState.value
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(artGap))

                // 3. Title + artist (left) | favorite heart (right)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("now_playing_title_row"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = rowAlpha[0].value
                                    translationY = rowOffsetY[0].value
                                }
                        ) {
                            AnimatedContent(
                                targetState = track,
                                transitionSpec = {
                                    if (reducedMotion) {
                                        fadeIn(tween(MotionTokens.ReducedFade)) togetherWith
                                            fadeOut(tween(MotionTokens.ReducedFade))
                                    } else {
                                        (slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it / 2 } +
                                            fadeIn(tween(380, easing = FastOutSlowInEasing))) togetherWith
                                            (slideOutVertically(tween(380, easing = FastOutSlowInEasing)) { -it / 2 } +
                                                fadeOut(tween(380, easing = FastOutSlowInEasing)))
                                    }
                                },
                                contentKey = { it.contentUri },
                                label = "np_title_transition"
                            ) { activeTrack ->
                                OnceMarqueeTitleText(
                                    text = activeTrack.displayTitle,
                                    color = tokens.textPrimary,
                                    textStyle = if (tokens.isDark) PulseType.displayTitle else PulseType.title,
                                    reducedMotion = reducedMotion,
                                    isForeground = isForeground
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(2.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = rowAlpha[1].value
                                    translationY = rowOffsetY[1].value
                                }
                        ) {
                            AnimatedContent(
                                targetState = track,
                                transitionSpec = {
                                    if (reducedMotion) {
                                        fadeIn(tween(MotionTokens.ReducedFade)) togetherWith
                                            fadeOut(tween(MotionTokens.ReducedFade))
                                    } else {
                                        (slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it / 2 } +
                                            fadeIn(tween(380, easing = FastOutSlowInEasing))) togetherWith
                                            (slideOutVertically(tween(380, easing = FastOutSlowInEasing)) { -it / 2 } +
                                                fadeOut(tween(380, easing = FastOutSlowInEasing)))
                                    }
                                },
                                contentKey = { it.contentUri },
                                label = "np_artist_transition"
                            ) { activeTrack ->
                                Text(
                                    text = activeTrack.displayArtist,
                                    style = PulseType.body,
                                    color = tokens.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .graphicsLayer {
                                alpha = rowAlpha[0].value
                                translationY = rowOffsetY[0].value
                            }
                    ) {
                        if (!reducedMotion) {
                            val burstColor = tokens.ink
                            Canvas(modifier = Modifier.size(48.dp)) {
                                val t = favBurstProgress.value
                                if (t >= 0.99f) return@Canvas
                                val dist = 16.dp.toPx() * t
                                val dotAlpha = (1f - t).coerceIn(0f, 1f)
                                val dotRadius = 2.2.dp.toPx() * (1f - t * 0.35f)
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val baseRadius = 10.dp.toPx()
                                for (i in 0 until 8) {
                                    val angle = (i * 45.0) * PI / 180.0
                                    val r = baseRadius + dist
                                    val dx = cx + (cos(angle) * r).toFloat()
                                    val dy = cy + (sin(angle) * r).toFloat()
                                    drawCircle(
                                        color = burstColor.copy(alpha = dotAlpha),
                                        radius = dotRadius,
                                        center = Offset(dx, dy)
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (!track.isFavorite) {
                                    favBurstNonce++
                                }
                                onToggleFavorite(track)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .minimumInteractiveComponentSize()
                                .pressScale()
                                .testTag("now_playing_fav_btn")
                        ) {
                            AnimatedContent(
                                targetState = track.isFavorite,
                                transitionSpec = {
                                    fadeIn(tween(durationMillis = 200)) togetherWith
                                        fadeOut(tween(durationMillis = 200))
                                },
                                label = "np_fav_icon"
                            ) { fav ->
                                Icon(
                                    imageVector = if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (fav) "Remove favorite" else "Favorite",
                                    tint = if (fav) tokens.textPrimary else tokens.textSecondary,
                                    modifier = Modifier
                                        .size(24.dp)
                                        .graphicsLayer {
                                            scaleX = heartScale.value
                                            scaleY = heartScale.value
                                        }
                                )
                            }
                        }
                    }
                }

                // 4. Track info chips (max 3: codec+kbps, play count, favorite; hidden first on small screens)
                if (showInfoChips) {
                    Spacer(modifier = Modifier.height(sectionGap))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                            .graphicsLayer {
                                alpha = rowAlpha[1].value
                                translationY = rowOffsetY[1].value
                            }
                            .testTag("now_playing_info_chips"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        infoChips.forEachIndexed { idx, chipLabel ->
                            Box(
                                modifier = Modifier
                                    .height(26.dp)
                                    .then(if (idx == infoChips.lastIndex) Modifier.widthIn(max = 170.dp) else Modifier)
                                    .clip(RoundedCornerShape(PulseRadius.Chip))
                                    .background(tokens.surface)
                                    .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Chip))
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = chipLabel,
                                    style = PulseType.tabularCaption,
                                    color = tokens.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(sectionGap))

                // 5. 5-strand Ribbon timeline + tabular times
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = rowAlpha[2].value
                            translationY = rowOffsetY[2].value
                        }
                ) {
                    RibbonTimeline(
                        playbackPositionFlow = playbackPositionFlow,
                        durationMs = safeOrbitDurationMs,
                        trackUri = track.contentUri,
                        isPlaying = isPlaying,
                        isForeground = isForeground,
                        songAccent = animatedDarkAccentState.value,
                        onSeekTo = { targetMs ->
                            audioSync.onSeek(targetMs)
                            onSeekTo(targetMs)
                        },
                        onScrubStateChanged = { scrubbing -> isScrubbingTimeline = scrubbing },
                        onScrubProgressChanged = { prog -> timelineScrubProgress = prog },
                        onScrubReleased = { finalProg ->
                            timelineScrubReleaseTarget = finalProg
                            timelineScrubReleaseSeq++
                        },
                        framePositionState = framePositionMs,
                        reactiveEnergyProvider = energyProvider
                    )
                }

                Spacer(modifier = Modifier.height(sectionGap))

                // 6. Controls row: shuffle | previous | 64dp play/pause | next | repeat
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = rowAlpha[3].value
                            translationY = rowOffsetY[3].value
                        }
                        .testTag("now_playing_controls_row"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val activeModeColor = if (tokens.isDark) tokens.accent else tokens.ink
                    ShuffleControlButton(
                        active = liveShuffleEnabled,
                        activeColor = activeModeColor,
                        secondaryColor = tokens.textSecondary,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleShuffle()
                        }
                    )

                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (!reducedMotion) {
                                scope.launch {
                                    prevNudgePx.animateTo(-nudgeDistPx, tween(durationMillis = 80, easing = FastOutSlowInEasing))
                                    prevNudgePx.animateTo(0f, NowPlayingSpring)
                                }
                            }
                            onPrevious()
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .minimumInteractiveComponentSize()
                            .pressScale()
                            .testTag("now_playing_prev")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous song",
                            tint = tokens.textPrimary,
                            modifier = Modifier
                                .size(24.dp)
                                .graphicsLayer { translationX = prevNudgePx.value }
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .graphicsLayer {
                                val s = playPressScaleState.value
                                scaleX = s
                                scaleY = s
                            }
                            .clip(CircleShape)
                            .background(tokens.playButtonBg)
                            .clickable(
                                interactionSource = playInteractionSource,
                                indication = null
                            ) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onTogglePlayPause()
                            }
                            .testTag("now_playing_play_pause"),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = isPlaying,
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(tween(MotionTokens.ReducedFade)) togetherWith
                                        fadeOut(tween(MotionTokens.ReducedFade))
                                } else {
                                    (scaleIn(initialScale = 0.5f, animationSpec = tween(220)) +
                                        fadeIn(tween(220))) togetherWith
                                        (scaleOut(targetScale = 0.5f, animationSpec = tween(180)) +
                                            fadeOut(tween(180)))
                                }
                            },
                            label = "np_play_pause_icon"
                        ) { playing ->
                            Icon(
                                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playing) "Pause" else "Play",
                                tint = tokens.playButtonIcon,
                                modifier = Modifier
                                    .size(28.dp)
                                    .graphicsLayer {
                                        rotationZ = playIconRotateDelta.value
                                    }
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (!reducedMotion) {
                                scope.launch {
                                    nextNudgePx.animateTo(nudgeDistPx, tween(durationMillis = 80, easing = FastOutSlowInEasing))
                                    nextNudgePx.animateTo(0f, NowPlayingSpring)
                                }
                            }
                            onNext()
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .minimumInteractiveComponentSize()
                            .pressScale()
                            .testTag("now_playing_next")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next song",
                            tint = tokens.textPrimary,
                            modifier = Modifier
                                .size(24.dp)
                                .graphicsLayer { translationX = nextNudgePx.value }
                        )
                    }

                    RepeatControlButton(
                        repeatMode = liveRepeatMode,
                        activeColor = activeModeColor,
                        badgeBgColor = activeModeColor,
                        badgeTextColor = if (tokens.isDark) tokens.onAccent else tokens.onInk,
                        secondaryColor = tokens.textSecondary,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCycleRepeat()
                        }
                    )
                }

                Spacer(modifier = Modifier.height(sectionGap))

                // 7. Up next card (static CookieShape(0.07f) thumb or "End of queue" + "Shuffle all songs")
                val upNextHeight = if (compactUpNext) 52.dp else 60.dp
                val upNextThumbSize = if (compactUpNext) 36.dp else 44.dp
                val upNextCookieShape = remember { CookieShape(0.07f) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(upNextHeight)
                        .graphicsLayer {
                            alpha = rowAlpha[4].value
                            translationY = rowOffsetY[4].value
                        }
                        .clip(RoundedCornerShape(PulseRadius.Card))
                        .background(tokens.surface)
                        .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (upNextTrack != null) {
                                if (!upNextState.isRepeatingCurrent && upNextTrack.contentUri != track.contentUri) {
                                    onNext()
                                } else {
                                    showQueueSheet = true
                                }
                            } else {
                                onShuffleAll()
                            }
                        }
                        .padding(horizontal = 12.dp)
                        .testTag("now_playing_up_next"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AnimatedContent(
                        targetState = Triple(
                            upNextTrack?.contentUri,
                            upNextState.isRepeatingCurrent,
                            liveShuffleEnabled
                        ),
                        transitionSpec = {
                            val dur = if (reducedMotion) MotionTokens.ReducedFade else 150
                            fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = "np_up_next_crossfade"
                    ) { _ ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (upNextTrack != null) {
                                AlbumArtThumb(
                                    albumArtUri = upNextTrack.albumArtUri,
                                    size = upNextThumbSize,
                                    clipShape = upNextCookieShape,
                                    trackUri = upNextTrack.contentUri,
                                    title = upNextTrack.displayTitle,
                                    preferCropped = true
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (upNextState.isRepeatingCurrent) "Repeating" else "Up next",
                                        style = PulseType.caption,
                                        color = tokens.textSecondary,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "${upNextTrack.displayTitle} · ${upNextTrack.displayArtist}",
                                        style = PulseType.bodyStrong,
                                        color = tokens.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Play next song",
                                    tint = tokens.textSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = null,
                                    tint = tokens.textPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "End of queue",
                                        style = PulseType.caption,
                                        color = tokens.textSecondary,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "Shuffle all songs",
                                        style = PulseType.bodyStrong,
                                        color = tokens.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(if (availableHeight < 660.dp) 6.dp else 10.dp))

                // 8. Bottom row: equalizer | output device | queue
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .graphicsLayer {
                            alpha = rowAlpha[4].value
                            translationY = rowOffsetY[4].value
                        }
                        .testTag("now_playing_bottom_row"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenEqualizerSheet()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .minimumInteractiveComponentSize()
                            .pressScale()
                            .testTag("now_playing_eq_btn")
                    ) {
                        BouncingEqualizerIcon(
                            isPlaying = isPlaying,
                            isForeground = isForeground,
                            tint = if (eqEnabled) tokens.textPrimary else tokens.textSecondary
                        )
                    }

                    AnimatedContent(
                        targetState = Triple(
                            playerState.outputDevice,
                            playerState.sleepTimerRemainingMs,
                            playerState.sleepAfterCurrentTrack
                        ),
                        transitionSpec = {
                            fadeIn(MotionTokens.standardTween(MotionTokens.Fast)) togetherWith
                                fadeOut(MotionTokens.exitTween(MotionTokens.Fast))
                        },
                        contentKey = { it.first },
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        label = "np_output_device"
                    ) { (device, sleepRem, sleepEnd) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val deviceIcon = when (device.type) {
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
                                append(device.label)
                                sleepRem?.let { rem ->
                                    append("  ·  ${formatDuration(rem)}")
                                }
                                if (sleepEnd) {
                                    append("  ·  End of track")
                                }
                            }
                            Text(
                                text = deviceLabel,
                                style = PulseType.caption,
                                color = tokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showQueueSheet = true
                        },
                        modifier = Modifier
                            .size(48.dp)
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

    NowPlayingDialogs(
        track = track,
        playerState = playerState,
        upNextState = upNextState,
        playCount = playCount,
        lastPlayedAtMs = lastPlayedAtMs,
        fileLocation = fileLocation,
        shuffleEnabled = liveShuffleEnabled,
        repeatMode = liveRepeatMode,
        showQueueSheet = showQueueSheet,
        showSleepTimerSheet = showSleepTimerSheet,
        showSongInfoDialog = showSongInfoDialog,
        onDismissQueue = { showQueueSheet = false },
        onDismissSleepTimer = { showSleepTimerSheet = false },
        onDismissSongInfo = { showSongInfoDialog = false },
        onSelectQueueIndex = onSelectQueueIndex,
        onMoveQueueItem = onMoveQueueItem,
        onRemoveQueueIndex = onRemoveQueueIndex,
        onToggleShuffle = onToggleShuffle,
        onCycleRepeat = onCycleRepeat,
        onSetSleepTimerMinutes = onSetSleepTimerMinutes,
        onSetSleepTimerEndOfTrack = onSetSleepTimerEndOfTrack,
        onToggleUseOriginalTitle = onToggleUseOriginalTitle,
        onSwapTitleArtist = onSwapTitleArtist
    )
}
