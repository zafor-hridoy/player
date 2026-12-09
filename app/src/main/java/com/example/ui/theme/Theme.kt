package com.example.ui.theme

import android.app.Activity
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.foundation.Canvas

enum class AppThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("Auto")
}

object MotionTokens {
    const val Instant = 100
    const val Fast = 180
    const val Base = 260
    const val Slow = 380
    const val Theme = 450
    const val ReducedFade = 120

    val StandardEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val ExitEasing = CubicBezierEasing(0.3f, 0f, 1f, 1f)
    val EmphasizedEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    fun <T> springSpec(): SpringSpec<T> = spring(dampingRatio = 0.8f, stiffness = 400f)

    fun <T> tabSpringSpec(): SpringSpec<T> = spring(dampingRatio = 0.75f, stiffness = 380f)

    fun <T> standardTween(durationMillis: Int = Base): TweenSpec<T> =
        tween(durationMillis = durationMillis, easing = StandardEasing)

    fun <T> exitTween(enterDurationMillis: Int = Base): TweenSpec<T> =
        tween(durationMillis = (enterDurationMillis * 0.7f).toInt().coerceAtLeast(80), easing = ExitEasing)

    fun <T> emphasizedTween(durationMillis: Int = Slow): TweenSpec<T> =
        tween(durationMillis = durationMillis, easing = EmphasizedEasing)

    fun listPlacementSpec(): SpringSpec<androidx.compose.ui.unit.IntOffset> =
        spring(dampingRatio = 0.9f, stiffness = 500f)

    fun listFadeSpec(): TweenSpec<Float> =
        tween(durationMillis = 150, easing = StandardEasing)
}

/** Exact Material 3 ColorScheme mapping from designer Paper Light tokens. */
val PulseLightColorScheme: ColorScheme = lightColorScheme(
    primary = LightTokens.ink,
    onPrimary = LightTokens.onInk,
    primaryContainer = LightTokens.surface,
    onPrimaryContainer = LightTokens.ink,
    secondary = LightTokens.ink,
    onSecondary = LightTokens.onInk,
    secondaryContainer = LightTokens.surface,
    onSecondaryContainer = LightTokens.ink,
    tertiary = LightTokens.success,
    onTertiary = LightTokens.onInk,
    background = LightTokens.canvas,
    onBackground = LightTokens.ink,
    surface = LightTokens.canvas,
    onSurface = LightTokens.ink,
    surfaceVariant = LightTokens.surface,
    onSurfaceVariant = LightTokens.inkSecondary,
    surfaceDim = LightTokens.canvas,
    surfaceBright = LightTokens.surfaceRaised,
    surfaceContainerLowest = LightTokens.canvas,
    surfaceContainerLow = LightTokens.canvas,
    surfaceContainer = LightTokens.surface,
    surfaceContainerHigh = LightTokens.surfaceRaised,
    surfaceContainerHighest = LightTokens.surfaceRaised,
    outline = LightTokens.outlineStrong,
    outlineVariant = LightTokens.outline,
    error = LightTokens.danger,
    onError = LightTokens.onInk,
    scrim = LightTokens.scrim
)

/** Exact Material 3 ColorScheme mapping from designer Night Glass Dark tokens. */
val PulseDarkColorScheme: ColorScheme = darkColorScheme(
    primary = DarkTokens.accent,
    onPrimary = DarkTokens.onAccent,
    primaryContainer = DarkTokens.glassStrong,
    onPrimaryContainer = DarkTokens.textPrimary,
    secondary = DarkTokens.accentCool,
    onSecondary = DarkTokens.onAccent,
    secondaryContainer = DarkTokens.glassStrong.compositeOver(DarkTokens.canvas),
    onSecondaryContainer = DarkTokens.textPrimary,
    tertiary = DarkTokens.success,
    onTertiary = DarkTokens.onAccent,
    background = DarkTokens.canvas,
    onBackground = DarkTokens.textPrimary,
    surface = DarkTokens.canvas,
    onSurface = DarkTokens.textPrimary,
    surfaceVariant = DarkTokens.glass,
    onSurfaceVariant = DarkTokens.textSecondary,
    surfaceDim = DarkTokens.canvas,
    surfaceBright = DarkTokens.canvas,
    surfaceContainerLowest = DarkTokens.canvas,
    surfaceContainerLow = DarkTokens.canvas,
    surfaceContainer = DarkTokens.canvas,
    surfaceContainerHigh = DarkTokens.canvas,
    surfaceContainerHighest = DarkTokens.canvas,
    outline = DarkTokens.glassBorder,
    outlineVariant = DarkTokens.glassBorder,
    error = DarkTokens.danger,
    onError = DarkTokens.onAccent,
    scrim = DarkTokens.scrim
)

val LocalEncordeTokens = staticCompositionLocalOf { DarkEncordeTokens }
val LocalReducedMotion = staticCompositionLocalOf { false }

/** Single source of truth accessor referencing [LocalEncordeTokens]. */
val EncordeThemeTokens: EncordeTokens
    @Composable get() = LocalEncordeTokens.current

val PulseShapes = Shapes(
    extraSmall = RoundedCornerShape(PulseRadius.Chip),
    small = RoundedCornerShape(PulseRadius.Thumb),
    medium = RoundedCornerShape(PulseRadius.Card),
    large = RoundedCornerShape(PulseRadius.MiniPlayer),
    extraLarge = RoundedCornerShape(PulseRadius.SheetTop)
)

fun EncordeTokens.ribbonBrush(
    startX: Float,
    endX: Float,
    songAccent: Color = accent
): Brush = Brush.horizontalGradient(
    colors = listOf(songAccent, accentCool),
    startX = startX,
    endX = endX.coerceAtLeast(startX + 1f)
)

fun EncordeTokens.placeholderBrush(): Brush =
    Brush.linearGradient(
        colors = if (isDark) {
            listOf(glowPrimary, glowDeep, accentCool.copy(alpha = 0.55f))
        } else {
            listOf(outlineStrong, surfaceRaised)
        }
    )

/** Renders the signature Night Glass top aurora glow behind dark screens, pre-rendered once per size. */
@Composable
fun PulseSignatureGlowBackdrop(
    primaryColor: Color = DarkTokens.glowPrimary,
    secondaryColor: Color = DarkTokens.glowSecondary,
    deepColor: Color = DarkTokens.glowDeep,
    alpha: Float = 1f,
    alphaProvider: () -> Float = { alpha },
    crossfadeMs: Int = 0,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    if (!tokens.isDark) return

    val density = LocalDensity.current
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val wPx = with(density) { maxWidth.roundToPx().coerceAtLeast(1) }
        val hPx = with(density) { maxHeight.roundToPx().coerceAtLeast(1) }

        val targetBitmap = remember(wPx, hPx, primaryColor.toArgb(), secondaryColor.toArgb(), deepColor.toArgb()) {
            PulseBackdropRenderer.getOrRenderTopGlowBitmap(
                widthPx = wPx,
                heightPx = hPx,
                primaryColor = primaryColor,
                secondaryColor = secondaryColor,
                deepColor = deepColor
            )
        }

        if (crossfadeMs <= 0) {
            targetBitmap?.let { bmp ->
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { this.alpha = alphaProvider().coerceIn(0f, 1f) }
                )
            }
        } else {
            var currentBmp by remember { mutableStateOf<ImageBitmap?>(targetBitmap) }
            var previousBmp by remember { mutableStateOf<ImageBitmap?>(null) }
            val blend = remember { Animatable(1f) }

            LaunchedEffect(targetBitmap) {
                if (targetBitmap != null && targetBitmap != currentBmp) {
                    previousBmp = currentBmp
                    currentBmp = targetBitmap
                    blend.snapTo(0f)
                    blend.animateTo(1f, tween(durationMillis = crossfadeMs))
                    previousBmp = null
                } else if (currentBmp == null) {
                    currentBmp = targetBitmap
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                previousBmp?.let { prev ->
                    Image(
                        bitmap = prev,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                this.alpha = (alphaProvider() * (1f - blend.value)).coerceIn(0f, 1f)
                            }
                    )
                }
                currentBmp?.let { cur ->
                    Image(
                        bitmap = cur,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                this.alpha = (alphaProvider() * blend.value).coerceIn(0f, 1f)
                            }
                    )
                }
            }
        }
    }
}

/** Pre-rendered tiled 3% paper grain texture for Light Now Playing. */
@Composable
fun LightPaperGrainBackdrop(modifier: Modifier = Modifier) {
    val grainBrush = remember {
        ShaderBrush(
            ImageShader(
                image = PulseBackdropRenderer.getOrCreatePaperGrainBitmap(),
                tileModeX = TileMode.Repeated,
                tileModeY = TileMode.Repeated
            )
        )
    }
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(brush = grainBrush)
    }
}

@Composable
fun rememberSystemReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale == 0f
        }.getOrDefault(false)
    }
}

/** Scales pressable element to 0.97 on press (100ms), springs back on release (0.8, 400). */
fun Modifier.pressScale(enabled: Boolean = true): Modifier = composed {
    val reducedMotion = LocalReducedMotion.current
    if (!enabled || reducedMotion) return@composed this
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = if (pressed) {
            MotionTokens.standardTween(MotionTokens.Instant)
        } else {
            MotionTokens.springSpec()
        },
        label = "press_scale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .pointerInput(enabled) {
            awaitPointerEventScope {
                while (true) {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    waitForUpOrCancellation()
                    pressed = false
                }
            }
        }
}

@Composable
fun PulseWaveTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val tokens = if (isDark) DarkEncordeTokens else LightEncordeTokens
    val colorScheme = if (isDark) PulseDarkColorScheme else PulseLightColorScheme
    val reducedMotion = rememberSystemReducedMotion()

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    CompositionLocalProvider(
        LocalEncordeTokens provides tokens,
        LocalReducedMotion provides reducedMotion
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = PulseShapes,
            content = content
        )
    }
}
