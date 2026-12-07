package com.example.ui.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp

/**
 * Single source of truth for PulseWave visual design tokens.
 * LIGHT — "Paper" (warm, quiet, monochrome)
 * DARK  — "Night Glass" (obsidian depth, floating translucent glass, top aurora glow)
 */
object LightTokens {
    val canvas = Color(0xFFE7E5E1)
    val surface = Color(0xFFEFEDE9)
    val surfaceRaised = Color(0xFFF6F4F1)
    val outline = Color(0xFFD3CFC9)
    val outlineStrong = Color(0xFFB9B4AD)
    val ink = Color(0xFF121212)
    val inkSecondary = Color(0xFF6F6B66)
    val inkTertiary = Color(0xFF9A958F)
    val onInk = Color(0xFFF6F4F1)
    val accent = ink
    val danger = Color(0xFFB3261E)
    val success = Color(0xFF2E6B4F)
    val scrim = Color(0x66121212) // #121212 @ 40%
}

object DarkTokens {
    val canvas = Color(0xFF060509)
    val glowPrimary = Color(0xFF9A5CC6)
    val glowSecondary = Color(0xFFC77AD8)
    val glowDeep = Color(0xFF2A1838)
    val glass = Color(0x0FFFFFFF)        // #FFFFFF @ 6%
    val glassStrong = Color(0x1AFFFFFF)  // #FFFFFF @ 10%
    val glassBorder = Color(0x1FFFFFFF)  // #FFFFFF @ 12%
    val textPrimary = Color(0xFFF5F3FA)
    val textSecondary = Color(0xFFA7A1B8)
    val textTertiary = Color(0xFF6E6880)
    val accent = Color(0xFFB98CFF)
    val accentCool = Color(0xFFA9C8FF)
    val onAccent = Color(0xFF160B24)
    val danger = Color(0xFFFF8A8A)
    val success = Color(0xFF7FE0B4)
    val scrim = Color(0x99000000)        // #000000 @ 60%
}

/** Internal helper tokens for gradients/masks confined strictly inside ui/theme/. */
internal object ThemeInternalColors {
    val Transparent = Color(0x00000000)
    val OpaqueMask = Color(0xFF000000)
}

@Immutable
data class PulseTokens(
    val isDark: Boolean,
    val canvas: Color,
    val bg: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val menuSurface: Color,
    val sheetBase: Color,
    val glass: Color,
    val glassStrong: Color,
    val glassBorder: Color,
    val outline: Color,
    val outlineStrong: Color,
    val ink: Color,
    val onInk: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentCool: Color,
    val accentAlt: Color,
    val onAccent: Color,
    val glowPrimary: Color,
    val glowSecondary: Color,
    val glowDeep: Color,
    val danger: Color,
    val success: Color,
    val scrim: Color,
    val shadowInk: Color,
    val ringStroke: Color,
    val unplayedTrack: Color,
    val playButtonBg: Color,
    val playButtonIcon: Color,
    val scrubBubbleBg: Color,
    val scrubBubbleText: Color,
    val transparent: Color,
    val fadeMaskOpaque: Color
) {
    /** Composites translucent glass over canvas for contrast math and opaque popup containers. */
    fun compositeOverCanvas(layer: Color = surface): Color = layer.compositeOver(canvas)
}

val LightPulseTokens = PulseTokens(
    isDark = false,
    canvas = LightTokens.canvas,
    bg = LightTokens.canvas,
    surface = LightTokens.surface,
    surfaceRaised = LightTokens.surfaceRaised,
    menuSurface = LightTokens.surfaceRaised,
    sheetBase = LightTokens.surfaceRaised,
    glass = LightTokens.surface,
    glassStrong = LightTokens.surfaceRaised,
    glassBorder = LightTokens.outline,
    outline = LightTokens.outline,
    outlineStrong = LightTokens.outlineStrong,
    ink = LightTokens.ink,
    onInk = LightTokens.onInk,
    textPrimary = LightTokens.ink,
    textSecondary = LightTokens.inkSecondary,
    textTertiary = LightTokens.inkTertiary,
    accent = LightTokens.accent,
    accentCool = LightTokens.ink,
    accentAlt = LightTokens.success,
    onAccent = LightTokens.onInk,
    glowPrimary = LightTokens.surface,
    glowSecondary = LightTokens.surfaceRaised,
    glowDeep = LightTokens.canvas,
    danger = LightTokens.danger,
    success = LightTokens.success,
    scrim = LightTokens.scrim,
    shadowInk = LightTokens.ink.copy(alpha = 0.08f),
    ringStroke = LightTokens.outline,
    unplayedTrack = LightTokens.outline,
    playButtonBg = LightTokens.ink,
    playButtonIcon = LightTokens.onInk,
    scrubBubbleBg = LightTokens.ink,
    scrubBubbleText = LightTokens.onInk,
    transparent = ThemeInternalColors.Transparent,
    fadeMaskOpaque = ThemeInternalColors.OpaqueMask
)

val DarkPulseTokens = PulseTokens(
    isDark = true,
    canvas = DarkTokens.canvas,
    bg = DarkTokens.canvas,
    surface = DarkTokens.glass,
    surfaceRaised = DarkTokens.glassStrong,
    menuSurface = DarkTokens.glassStrong.compositeOver(DarkTokens.canvas),
    sheetBase = DarkTokens.canvas,
    glass = DarkTokens.glass,
    glassStrong = DarkTokens.glassStrong,
    glassBorder = DarkTokens.glassBorder,
    outline = DarkTokens.glassBorder,
    outlineStrong = DarkTokens.glassBorder,
    ink = DarkTokens.textPrimary,
    onInk = DarkTokens.onAccent,
    textPrimary = DarkTokens.textPrimary,
    textSecondary = DarkTokens.textSecondary,
    textTertiary = DarkTokens.textTertiary,
    accent = DarkTokens.accent,
    accentCool = DarkTokens.accentCool,
    accentAlt = DarkTokens.success,
    onAccent = DarkTokens.onAccent,
    glowPrimary = DarkTokens.glowPrimary,
    glowSecondary = DarkTokens.glowSecondary,
    glowDeep = DarkTokens.glowDeep,
    danger = DarkTokens.danger,
    success = DarkTokens.success,
    scrim = DarkTokens.scrim,
    shadowInk = ThemeInternalColors.Transparent,
    ringStroke = DarkTokens.glassBorder,
    unplayedTrack = DarkTokens.glassBorder,
    playButtonBg = DarkTokens.textPrimary,
    playButtonIcon = DarkTokens.onAccent,
    scrubBubbleBg = DarkTokens.textPrimary,
    scrubBubbleText = DarkTokens.onAccent,
    transparent = ThemeInternalColors.Transparent,
    fadeMaskOpaque = ThemeInternalColors.OpaqueMask
)

/** Shape & 4dp grid spacing constants. */
object PulseSpace {
    val Screen = 20.dp
    val Grid1 = 4.dp
    val Grid2 = 8.dp
    val Grid3 = 12.dp
    val Grid4 = 16.dp
    val Grid5 = 20.dp
    val Grid6 = 24.dp
    val Grid7 = 28.dp
}

object PulseRadius {
    val Thumb = 12.dp
    val Card = 18.dp
    val Row = 18.dp
    val MiniPlayer = 22.dp
    val SheetTop = 28.dp
    val Chip = 13.dp
    val Button = 50.dp
    val Field = 14.dp
    val Badge = 13.dp
    val ListRow = 18.dp
    val MiniPlayerArt = 12.dp
    val NowPlayingArt = 28.dp
}

private data class GlowBitmapKey(
    val width: Int,
    val height: Int,
    val primaryArgb: Int,
    val secondaryArgb: Int,
    val deepArgb: Int
)

/**
 * Pre-renders and caches dark-mode top aurora glow bitmaps once per (screen size, colors).
 * Ellipse: 140% screen width × 55% screen height centered at the top edge, radial stops:
 * glowPrimary (55%) -> glowSecondary (25%, offset 20% right) -> glowDeep -> transparent.
 */
object PulseBackdropRenderer {
    private val glowCache = LruCache<GlowBitmapKey, ImageBitmap>(12)
    @Volatile
    private var paperGrainBitmap: ImageBitmap? = null

    fun getOrRenderTopGlowBitmap(
        widthPx: Int,
        heightPx: Int,
        primaryColor: Color = DarkTokens.glowPrimary,
        secondaryColor: Color = DarkTokens.glowSecondary,
        deepColor: Color = DarkTokens.glowDeep
    ): ImageBitmap? {
        if (widthPx <= 0 || heightPx <= 0) return null
        // Scale down to a smooth 1/2-res buffer capped cleanly for fast single-pass bitmap creation
        val w = (widthPx / 2).coerceIn(180, 720)
        val h = ((w.toFloat() / widthPx.toFloat()) * heightPx.toFloat()).toInt().coerceIn(220, 1440)
        val key = GlowBitmapKey(
            width = w,
            height = h,
            primaryArgb = primaryColor.toArgb(),
            secondaryArgb = secondaryColor.toArgb(),
            deepArgb = deepColor.toArgb()
        )
        glowCache.get(key)?.let { return it }

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val p55 = primaryColor.copy(alpha = 0.55f).toArgb()
        val s25 = secondaryColor.copy(alpha = 0.25f).toArgb()
        val deep38 = deepColor.copy(alpha = 0.38f).toArgb()
        val deep12 = deepColor.copy(alpha = 0.12f).toArgb()
        val clear = deepColor.copy(alpha = 0f).toArgb()

        // Main elliptical glow: width = 140% (rx = 0.70*w), height = 55% (ry = 0.55*h), centered at top edge
        val rx1 = (w * 0.70f).coerceAtLeast(1f)
        val ry1 = (h * 0.55f).coerceAtLeast(1f)
        val mainShader = RadialGradient(
            w * 0.5f,
            0f,
            rx1,
            intArrayOf(p55, deep38, deep12, clear),
            floatArrayOf(0f, 0.45f, 0.76f, 1f),
            Shader.TileMode.CLAMP
        )
        val mainMatrix = Matrix().apply {
            setScale(1f, ry1 / rx1, w * 0.5f, 0f)
        }
        mainShader.setLocalMatrix(mainMatrix)
        paint.shader = mainShader
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)

        // Secondary glow stop offset 20% right from center (x = 0.70*w, y = 0)
        val rx2 = (w * 0.52f).coerceAtLeast(1f)
        val ry2 = (h * 0.46f).coerceAtLeast(1f)
        val secondaryShader = RadialGradient(
            w * 0.70f,
            0f,
            rx2,
            intArrayOf(s25, deep12, clear),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        val secMatrix = Matrix().apply {
            setScale(1f, ry2 / rx2, w * 0.70f, 0f)
        }
        secondaryShader.setLocalMatrix(secMatrix)
        paint.shader = secondaryShader
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_OVER)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)

        val img = bmp.asImageBitmap()
        glowCache.put(key, img)
        return img
    }

    /** Pre-rendered 160x160 tileable 3% paper grain texture for Light Now Playing. */
    fun getOrCreatePaperGrainBitmap(): ImageBitmap {
        paperGrainBitmap?.let { return it }
        val size = 160
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        var seed = 0x51A7F319
        val inkRgb = LightTokens.ink.toArgb() and 0x00FFFFFF
        for (i in pixels.indices) {
            seed = seed * 1664525 + 1013904223
            val v = (seed ushr 24) and 0xFF
            // Subtle deterministic 0..8 (~3% max opacity) monochrome paper grain
            val alpha = ((v * 8) / 255).coerceIn(0, 8)
            pixels[i] = (alpha shl 24) or inkRgb
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return bmp.asImageBitmap().also { paperGrainBitmap = it }
    }
}
