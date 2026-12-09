package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.brand.EncordeWordmark
import com.example.ui.components.rememberIsAppForeground
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseSpace
import com.example.ui.theme.PulseType
import com.example.ui.theme.pressScale
import kotlin.math.PI
import kotlin.math.sin

enum class PermissionScreenPhase {
    PROMPT,
    DENIED_ONCE,
    PERMANENTLY_DENIED,
    SCANNING
}

@Stable
class PermissionFlowController(
    initialGranted: Boolean
) {
    var hasPermission by mutableStateOf(initialGranted)
        private set

    var phase by mutableStateOf(
        if (initialGranted) PermissionScreenPhase.SCANNING else PermissionScreenPhase.PROMPT
    )
        private set

    var isScreenActive by mutableStateOf(!initialGranted)
        private set

    var hasSeenScanningPhase by mutableStateOf(false)
        private set

    fun onPermissionResult(granted: Boolean, shouldShowRationale: Boolean) {
        if (granted) {
            hasPermission = true
            if (isScreenActive) {
                phase = PermissionScreenPhase.SCANNING
                hasSeenScanningPhase = true
            }
        } else {
            hasPermission = false
            isScreenActive = true
            phase = if (shouldShowRationale) {
                PermissionScreenPhase.DENIED_ONCE
            } else {
                PermissionScreenPhase.PERMANENTLY_DENIED
            }
        }
    }

    fun onResumePermissionCheck(granted: Boolean) {
        if (granted && !hasPermission) {
            hasPermission = true
            if (isScreenActive) {
                phase = PermissionScreenPhase.SCANNING
                hasSeenScanningPhase = true
            }
        } else if (!granted && hasPermission) {
            // Permission was revoked later -> show permission screen instead of an empty list
            hasPermission = false
            isScreenActive = true
            hasSeenScanningPhase = false
            phase = PermissionScreenPhase.PROMPT
        }
    }

    fun markTransitionToLibraryComplete() {
        isScreenActive = false
    }
}

@Composable
fun rememberPermissionFlowController(initialGranted: Boolean): PermissionFlowController {
    return remember { PermissionFlowController(initialGranted = initialGranted) }
}

/**
 * Host composable that manages:
 * - Skipping the permission screen entirely when permission is already granted at launch
 * - Showing the permission screen on first launch or if permission is revoked later
 * - Transitioning to the live scanning state when permission is granted from the screen or Settings
 * - Running the 400ms transition (permission screen fades out + Library slides up 24dp) when scanning finishes
 */
@Composable
fun PermissionFlowHost(
    controller: PermissionFlowController,
    hasAudioPermission: Boolean,
    isScanning: Boolean,
    discoveredSongCount: Int,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    libraryContent: @Composable () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val slideDistancePx = with(density) { 24.dp.toPx() }

    LaunchedEffect(hasAudioPermission) {
        if (hasAudioPermission != controller.hasPermission) {
            controller.onResumePermissionCheck(hasAudioPermission)
        }
    }

    // Track whether a scan has started or completed during the SCANNING phase
    var scanObserved by remember(controller.phase) {
        mutableStateOf(false)
    }
    LaunchedEffect(controller.phase, isScanning) {
        if (controller.phase == PermissionScreenPhase.SCANNING && isScanning) {
            scanObserved = true
        }
    }

    val readyToExitPermissionScreen = controller.isScreenActive &&
        controller.hasPermission &&
        controller.phase == PermissionScreenPhase.SCANNING &&
        !isScanning &&
        (scanObserved || discoveredSongCount > 0)

    val transitionProgress = remember {
        Animatable(if (!controller.isScreenActive) 1f else 0f)
    }

    LaunchedEffect(controller.isScreenActive, readyToExitPermissionScreen, reducedMotion) {
        if (!controller.isScreenActive) {
            transitionProgress.snapTo(1f)
        } else if (readyToExitPermissionScreen) {
            if (reducedMotion) {
                transitionProgress.snapTo(1f)
            } else {
                transitionProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing)
                )
            }
            controller.markTransitionToLibraryComplete()
        } else {
            transitionProgress.snapTo(0f)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Library layer: slides up 24dp and fades in over 400ms when permission flow finishes
        val showLibraryLayer = !controller.isScreenActive || transitionProgress.value > 0f
        if (showLibraryLayer) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = if (!controller.isScreenActive) 1f else transitionProgress.value
                        alpha = p
                        translationY = (1f - p) * slideDistancePx
                    }
                    .testTag("permission_host_library_layer")
            ) {
                libraryContent()
            }
        }

        // Permission Screen layer: fades out over 400ms into Library
        if (controller.isScreenActive && transitionProgress.value < 1f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = 1f - transitionProgress.value
                    }
            ) {
                PermissionScreen(
                    phase = controller.phase,
                    discoveredSongCount = discoveredSongCount,
                    onAllowOrRetryClick = onRequestPermission,
                    onOpenSettingsClick = onOpenSettings
                )
            }
        }
    }
}

@Composable
fun PermissionScreen(
    phase: PermissionScreenPhase,
    discoveredSongCount: Int,
    onAllowOrRetryClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current

    // Live counting up animation for "Finding your music… {n} songs"
    var targetCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(discoveredSongCount) {
        targetCount = discoveredSongCount.coerceAtLeast(0)
    }
    val animatedCount by animateIntAsState(
        targetValue = targetCount,
        animationSpec = if (reducedMotion) {
            tween(durationMillis = 0)
        } else {
            tween(durationMillis = 220, easing = FastOutSlowInEasing)
        },
        label = "permission_song_counter"
    )
    val displayedCount = if (reducedMotion) discoveredSongCount.coerceAtLeast(0) else animatedCount

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = PulseSpace.Screen)
            .testTag("first_launch_permission_screen"),
        contentAlignment = Alignment.Center
    ) {
        if (tokens.isDark) {
            PulseSignatureGlowBackdrop()
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Logo mark ic_mark_light / ic_mark_dark at 96dp with its strings gently strumming once
            EncordeStrummingMark(
                modifier = Modifier
                    .size(96.dp)
                    .testTag("permission_logo_mark")
            )

            Spacer(modifier = Modifier.height(18.dp))

            EncordeWordmark(height = 28.dp)

            Spacer(modifier = Modifier.height(28.dp))

            if (phase == PermissionScreenPhase.SCANNING) {
                ScanningThreeStrandRibbon(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 24.dp)
                        .testTag("permission_scanning_ribbon")
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Finding your music… $displayedCount songs",
                    style = PulseType.bodyStrong,
                    color = tokens.textPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("permission_scanning_text")
                )
            } else {
                Text(
                    text = "Your music, offline and beautiful",
                    style = PulseType.title,
                    color = tokens.textPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("permission_title")
                )

                Spacer(modifier = Modifier.height(12.dp))

                val bodyText = when (phase) {
                    PermissionScreenPhase.PROMPT ->
                        "Encorde needs access to the music on this phone to build your library. Nothing leaves your device."
                    PermissionScreenPhase.DENIED_ONCE,
                    PermissionScreenPhase.PERMANENTLY_DENIED ->
                        "Encorde can't show your songs without this permission."
                    PermissionScreenPhase.SCANNING -> ""
                }

                Text(
                    text = bodyText,
                    style = PulseType.body,
                    color = tokens.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("permission_body")
                )

                Spacer(modifier = Modifier.height(28.dp))

                val buttonLabel = when (phase) {
                    PermissionScreenPhase.PROMPT -> "Allow access to music"
                    PermissionScreenPhase.DENIED_ONCE -> "Try again"
                    PermissionScreenPhase.PERMANENTLY_DENIED -> "Open settings"
                    PermissionScreenPhase.SCANNING -> ""
                }

                Button(
                    onClick = {
                        when (phase) {
                            PermissionScreenPhase.PROMPT,
                            PermissionScreenPhase.DENIED_ONCE -> onAllowOrRetryClick()
                            PermissionScreenPhase.PERMANENTLY_DENIED -> onOpenSettingsClick()
                            PermissionScreenPhase.SCANNING -> Unit
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (tokens.isDark) tokens.accent else tokens.ink,
                        contentColor = if (tokens.isDark) tokens.onAccent else tokens.onInk
                    ),
                    shape = RoundedCornerShape(PulseRadius.Button),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .pressScale()
                        .testTag("permission_primary_button")
                ) {
                    Text(
                        text = buttonLabel,
                        style = PulseType.bodyStrong
                    )
                }
            }
        }
    }
}

/**
 * Renders the 96dp Encorde logo mark (ic_mark_light / ic_mark_dark geometry in 108x108 viewport)
 * with its 3 strings gently strumming once on entrance.
 */
@Composable
fun EncordeStrummingMark(
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val strumProgress = remember { Animatable(0f) }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            strumProgress.snapTo(1f)
        } else {
            strumProgress.snapTo(0f)
            strumProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 760, easing = FastOutSlowInEasing)
            )
        }
    }

    val discFill = if (tokens.isDark) tokens.canvas else tokens.ink
    val discBorder = if (tokens.isDark) tokens.glassBorder else null
    val backStrandColor = if (tokens.isDark) {
        tokens.accent.copy(alpha = 0.28f)
    } else {
        tokens.onInk.copy(alpha = 0.28f)
    }
    val midStrandColor = if (tokens.isDark) {
        tokens.accent.copy(alpha = 0.56f)
    } else {
        tokens.onInk.copy(alpha = 0.56f)
    }
    val frontStrandColor = if (tokens.isDark) {
        tokens.textPrimary
    } else {
        tokens.onInk
    }

    Canvas(modifier = modifier) {
        val scale = size.minDimension / 108f
        val t = strumProgress.value
        val damping = (1f - t) * (1f - t)
        val backWave = if (t >= 1f || t <= 0f) 0f else sin(t * 2.2f * PI.toFloat()) * damping * 4.5f
        val midWave = if (t >= 1f || t <= 0f) 0f else sin((t - 0.08f).coerceAtLeast(0f) * 2.4f * PI.toFloat()) * damping * 6.0f
        val frontWave = if (t >= 1f || t <= 0f) 0f else sin((t - 0.15f).coerceAtLeast(0f) * 2.6f * PI.toFloat()) * damping * 7.2f

        val discTopLeft = Offset(6f * scale, 6f * scale)
        val discSize = Size(96f * scale, 96f * scale)
        val discRadius = CornerRadius(28f * scale, 28f * scale)

        drawRoundRect(
            color = discFill,
            topLeft = discTopLeft,
            size = discSize,
            cornerRadius = discRadius
        )
        if (discBorder != null) {
            drawRoundRect(
                color = discBorder,
                topLeft = Offset(6.75f * scale, 6.75f * scale),
                size = Size(94.5f * scale, 94.5f * scale),
                cornerRadius = CornerRadius(27.25f * scale, 27.25f * scale),
                style = Stroke(width = 1.5f * scale)
            )
        }

        // Back strand: M18,59 C36,41 58,41 72,54 C80,61 86,61 90,56
        val backPath = Path().apply {
            moveTo(18f * scale, 59f * scale)
            cubicTo(
                36f * scale, (41f - backWave) * scale,
                58f * scale, (41f - backWave) * scale,
                72f * scale, (54f + backWave * 0.35f) * scale
            )
            cubicTo(
                80f * scale, (61f + backWave * 0.5f) * scale,
                86f * scale, (61f + backWave * 0.4f) * scale,
                90f * scale, 56f * scale
            )
        }
        drawPath(
            path = backPath,
            color = backStrandColor,
            style = Stroke(width = 3.2f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Middle strand: M18,51 C35,31 58,31 72,49 C80,59 86,59 90,51
        val midPath = Path().apply {
            moveTo(18f * scale, 51f * scale)
            cubicTo(
                35f * scale, (31f - midWave) * scale,
                58f * scale, (31f - midWave) * scale,
                72f * scale, (49f + midWave * 0.35f) * scale
            )
            cubicTo(
                80f * scale, (59f + midWave * 0.5f) * scale,
                86f * scale, (59f + midWave * 0.4f) * scale,
                90f * scale, 51f * scale
            )
        }
        drawPath(
            path = midPath,
            color = midStrandColor,
            style = Stroke(width = 4.6f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Front primary strand: M18,67 C34,79 53,79 67,58 C78,41 85,39 90,44
        val frontPath = Path().apply {
            moveTo(18f * scale, 67f * scale)
            cubicTo(
                34f * scale, (79f + frontWave) * scale,
                53f * scale, (79f + frontWave) * scale,
                67f * scale, (58f - frontWave * 0.4f) * scale
            )
            cubicTo(
                78f * scale, (41f - frontWave * 0.6f) * scale,
                85f * scale, (39f - frontWave * 0.4f) * scale,
                90f * scale, 44f * scale
            )
        }
        drawPath(
            path = frontPath,
            color = frontStrandColor,
            style = Stroke(width = 6.4f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

/**
 * Animated 3-strand ribbon shown during the first-launch scanning phase.
 */
@Composable
fun ScanningThreeStrandRibbon(
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val isForeground = rememberIsAppForeground()
    val phase = if (reducedMotion || !isForeground) {
        0.35f
    } else {
        val infinite = rememberInfiniteTransition(label = "scanning_ribbon")
        val animated by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "scanning_ribbon_phase"
        )
        animated
    }

    val strandBase = if (tokens.isDark) tokens.accent else tokens.ink
    val primaryColor = if (tokens.isDark) tokens.textPrimary else tokens.ink

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cy = h * 0.5f
        val amp = h * 0.34f
        val steps = 36

        fun buildStrandPath(phaseOffset: Float, ampFactor: Float): Path {
            val path = Path()
            for (i in 0..steps) {
                val frac = i.toFloat() / steps.toFloat()
                val x = frac * w
                val envelope = sin(frac * PI.toFloat())
                val y = cy + sin(frac * 2.2f * PI.toFloat() + phase + phaseOffset) * amp * ampFactor * envelope
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            return path
        }

        drawPath(
            path = buildStrandPath(phaseOffset = 1.6f, ampFactor = 0.65f),
            color = strandBase.copy(alpha = 0.28f),
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = buildStrandPath(phaseOffset = 0.8f, ampFactor = 0.85f),
            color = strandBase.copy(alpha = 0.56f),
            style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = buildStrandPath(phaseOffset = 0f, ampFactor = 1.0f),
            color = primaryColor,
            style = Stroke(width = 4.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}
