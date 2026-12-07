package com.example.ui.theme

import android.app.Activity
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class AppThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("Auto")
}

@Immutable
data class PulseTokens(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val accentAlt: Color,
    val danger: Color
) {
    /** Signature gradient (linear 135°, #8B7CFF -> #3FE0C5). Use ONLY in max 3 designated places. */
    fun signatureGradientBrush(width: Float = 600f, height: Float = 600f): Brush =
        Brush.linearGradient(
            colors = listOf(SignatureGradientStart, SignatureGradientEnd),
            start = Offset.Zero,
            end = Offset(width, height)
        )

    val signatureHorizontalBrush: Brush
        get() = Brush.horizontalGradient(
            colors = listOf(SignatureGradientStart, SignatureGradientEnd)
        )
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

    fun <T> standardTween(durationMillis: Int = Base): TweenSpec<T> =
        tween(durationMillis = durationMillis, easing = StandardEasing)

    fun <T> exitTween(enterDurationMillis: Int = Base): TweenSpec<T> =
        tween(durationMillis = (enterDurationMillis * 0.7f).toInt().coerceAtLeast(80), easing = ExitEasing)

    fun <T> emphasizedTween(durationMillis: Int = Slow): TweenSpec<T> =
        tween(durationMillis = durationMillis, easing = EmphasizedEasing)
}

object PulseRadius {
    val NowPlayingArt = 28.dp
    val SheetTop = 24.dp
    val Card = 20.dp
    val MiniPlayer = 16.dp
    val Button = 14.dp
    val Field = 12.dp
    val ListRow = 12.dp
    val MiniPlayerArt = 10.dp
    val Badge = 8.dp
}

private val DarkPulseTokens = PulseTokens(
    isDark = true,
    bg = DarkBg,
    surface = DarkSurface,
    surfaceRaised = DarkSurfaceRaised,
    outline = DarkOutline,
    textPrimary = DarkTextPrimary,
    textSecondary = DarkTextSecondary,
    accent = DarkAccent,
    accentAlt = DarkAccentAlt,
    danger = DarkDanger
)

private val LightPulseTokens = PulseTokens(
    isDark = false,
    bg = LightBg,
    surface = LightSurface,
    surfaceRaised = LightSurfaceRaised,
    outline = LightOutline,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    accent = LightAccent,
    accentAlt = LightAccentAlt,
    danger = LightDanger
)

val LocalPulseTokens = staticCompositionLocalOf { DarkPulseTokens }
val LocalReducedMotion = staticCompositionLocalOf { false }

val PulseThemeTokens: PulseTokens
    @Composable get() = LocalPulseTokens.current

private val PulseDarkColorScheme = darkColorScheme(
    primary = DarkAccent,
    onPrimary = Color.White,
    primaryContainer = DarkAccent.copy(alpha = 0.16f),
    onPrimaryContainer = DarkAccent,
    secondary = DarkAccentAlt,
    onSecondary = DarkBg,
    secondaryContainer = DarkAccentAlt.copy(alpha = 0.16f),
    onSecondaryContainer = DarkAccentAlt,
    tertiary = DarkAccentAlt,
    onTertiary = DarkBg,
    background = DarkBg,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceRaised,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerLowest = DarkBg,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkSurfaceRaised,
    surfaceContainerHighest = DarkSurfaceRaised,
    outline = DarkOutline,
    outlineVariant = DarkOutline,
    error = DarkDanger,
    onError = Color.White
)

private val PulseLightColorScheme = lightColorScheme(
    primary = LightAccent,
    onPrimary = Color.White,
    primaryContainer = LightAccent.copy(alpha = 0.14f),
    onPrimaryContainer = LightAccent,
    secondary = LightAccentAlt,
    onSecondary = Color.White,
    secondaryContainer = LightAccentAlt.copy(alpha = 0.14f),
    onSecondaryContainer = LightAccentAlt,
    tertiary = LightAccentAlt,
    onTertiary = Color.White,
    background = LightBg,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceRaised,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = LightBg,
    surfaceContainerLow = LightSurface,
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightSurfaceRaised,
    surfaceContainerHighest = LightSurfaceRaised,
    outline = LightOutline,
    outlineVariant = LightOutline,
    error = LightDanger,
    onError = Color.White
)

val PulseShapes = Shapes(
    extraSmall = RoundedCornerShape(PulseRadius.Badge),
    small = RoundedCornerShape(PulseRadius.Field),
    medium = RoundedCornerShape(PulseRadius.MiniPlayer),
    large = RoundedCornerShape(PulseRadius.Card),
    extraLarge = RoundedCornerShape(PulseRadius.NowPlayingArt)
)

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
    val tokens = if (isDark) DarkPulseTokens else LightPulseTokens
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
        LocalPulseTokens provides tokens,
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
