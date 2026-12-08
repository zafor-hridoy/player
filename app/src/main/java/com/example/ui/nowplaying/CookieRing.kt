package com.example.ui.nowplaying

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.components.GeneratedTitleCover
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

const val COOKIE_LOBES = 12
private const val COOKIE_BASE_DEPTH = 0.044f
private const val COOKIE_BEAT_DEPTH = 0.028f

/**
 * Shared cookie depth formula used by BOTH the spinning cookie artwork edge
 * and the surrounding decorative [CookieRing] so they ripple in lockstep.
 */
fun cookieDepthFraction(energy: Float, reducedMotion: Boolean): Float {
    val e = if (reducedMotion) 0f else energy.coerceIn(0f, 1f)
    return COOKIE_BASE_DEPTH + COOKIE_BEAT_DEPTH * e
}

/**
 * Reuses [path] (`rewind()`, never reallocates) to trace the scalloped 12-lobe cookie contour
 * starting at 12 o'clock (`-PI / 2`) and progressing clockwise.
 */
fun buildCookiePath(
    path: Path,
    centerX: Float,
    centerY: Float,
    radiusPx: Float,
    depthFraction: Float,
    steps: Int = 144,
    rotationAngleRad: Float = 0f
) {
    path.rewind()
    if (radiusPx <= 0f || steps < 12) return
    val d = depthFraction.coerceIn(0f, 0.25f)
    val twoPi = (2.0 * PI).toFloat()
    val startAngle = (-PI / 2.0).toFloat() + rotationAngleRad
    for (i in 0 until steps) {
        val u = i.toFloat() / steps.toFloat()
        val theta = startAngle + twoPi * u
        val lobePhase = twoPi * COOKIE_LOBES * u
        val r = radiusPx * (1f - d * (0.5f - 0.5f * cos(lobePhase)))
        val x = centerX + r * cos(theta)
        val y = centerY + r * sin(theta)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
}

/**
 * Static scalloped 12-lobe cookie [androidx.compose.ui.graphics.Shape] used on thumbnails in the
 * drawer header, floating mini player, and Up Next card.
 */
class CookieShape(private val depthFraction: Float = 0.07f) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density
    ): androidx.compose.ui.graphics.Outline {
        val path = Path()
        buildCookiePath(
            path = path,
            centerX = size.width / 2f,
            centerY = size.height / 2f,
            radiusPx = size.minDimension / 2f,
            depthFraction = depthFraction
        )
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}

/**
 * Decorative cookie ring around the Now Playing centerpiece:
 * - Same cookie shape & depth formula as the artwork edge, rippling in sync.
 * - Does NOT rotate.
 */
@Composable
fun CookieRing(
    strokeColor: Color,
    energyProvider: () -> Float,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    morphFractionProvider: () -> Float = { 1f },
    strokeWidth: Dp = 1.5.dp
) {
    Canvas(
        modifier = modifier.drawWithCache {
            val path = Path()
            val strokePx = strokeWidth.toPx()
            val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            onDrawBehind {
                val r = (size.minDimension / 2f) - strokePx * 0.5f - 1.dp.toPx()
                if (r > 4f) {
                    val morph = morphFractionProvider().coerceIn(0f, 1f)
                    val depth = cookieDepthFraction(energyProvider(), reducedMotion) * morph
                    buildCookiePath(
                        path = path,
                        centerX = size.width / 2f,
                        centerY = size.height / 2f,
                        radiusPx = r,
                        depthFraction = depth
                    )
                    drawPath(path = path, color = strokeColor, style = stroke)
                }
            }
        }
    ) {}
}

/**
 * Spinning cookie-clipped album artwork + optional DARK-only accent glow.
 * The surrounding non-rotating decorative orbit ring is rendered by [NowPlayingBeatVisualsCanvas]
 * (`drawOrbitRingSlot`). All transforms read inside `graphicsLayer` with zero per-frame allocations.
 */
@Composable
fun CookieArtworkCenterpiece(
    artworkBitmap: ImageBitmap?,
    fallbackTitle: String,
    fallbackSizeHint: Dp,
    glowBitmap: ImageBitmap?,
    isDark: Boolean,
    songAccent: Color,
    @Suppress("UNUSED_PARAMETER") ringStrokeColor: Color,
    energyProvider: () -> Float,
    spinAngleDegProvider: () -> Float,
    totalScaleProvider: () -> Float,
    dragXProvider: () -> Float,
    artAlphaProvider: () -> Float,
    glowAlphaProvider: () -> Float,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    morphFractionProvider: () -> Float = { 1f }
) {
    val artPath = remember { Path() }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        // Artwork glow (DARK mode only; LIGHT is strictly monochrome around the artwork)
        if (isDark && !reducedMotion && glowBitmap != null) {
            Image(
                bitmap = glowBitmap,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                colorFilter = ColorFilter.tint(songAccent),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val s = 1.24f * totalScaleProvider()
                        scaleX = s
                        scaleY = s
                        translationX = dragXProvider() * 0.5f
                        translationY = 8.dp.toPx()
                        alpha = glowAlphaProvider().coerceIn(0f, 0.85f)
                    }
            )
        }

        // Spinning + pulsing container for the cookie-clipped artwork
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = totalScaleProvider()
                    val dragX = dragXProvider()
                    scaleX = s
                    scaleY = s
                    translationX = dragX
                    rotationZ = spinAngleDegProvider() + if (reducedMotion) 0f else (dragX / 30f).coerceIn(-8f, 8f)
                    alpha = artAlphaProvider()
                },
            contentAlignment = Alignment.Center
        ) {
            // Spinning cookie-clipped artwork inset cleanly inside the orbit ring
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        val r = size.minDimension / 2f
                        if (r > 2f) {
                            val morph = morphFractionProvider().coerceIn(0f, 1f)
                            val depth = cookieDepthFraction(energyProvider(), reducedMotion) * morph
                            buildCookiePath(
                                path = artPath,
                                centerX = size.width / 2f,
                                centerY = size.height / 2f,
                                radiusPx = r,
                                depthFraction = depth
                            )
                            clipPath(artPath) {
                                this@drawWithContent.drawContent()
                            }
                        } else {
                            drawContent()
                        }
                    }
            ) {
                if (artworkBitmap != null) {
                    Image(
                        bitmap = artworkBitmap,
                        contentDescription = "Album artwork for $fallbackTitle",
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    GeneratedTitleCover(
                        title = fallbackTitle,
                        sizeHint = fallbackSizeHint
                    )
                }
            }
        }
    }
}
