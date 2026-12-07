package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.core.content.res.ResourcesCompat
import androidx.palette.graphics.Palette
import com.example.R
import com.example.ui.theme.DarkAccent
import com.example.ui.theme.SignatureGradientEnd
import com.example.ui.theme.SignatureGradientStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min

data class ExtractedArtworkColors(
    val dominant: Color,
    val muted: Color,
    val hasCoverArt: Boolean
)

object ArtworkPaletteCache {

    private val paletteCache = ConcurrentHashMap<String, ExtractedArtworkColors>()
    private val generatedCoverCache = ConcurrentHashMap<String, Bitmap>()

    fun getCachedColors(trackKey: String): ExtractedArtworkColors? = paletteCache[trackKey]

    suspend fun extractOrGetColors(
        context: Context,
        trackUri: String?,
        fallbackArtUri: String?,
        fallbackAccent: Color = DarkAccent
    ): ExtractedArtworkColors {
        val key = trackUri?.ifBlank { null } ?: fallbackArtUri?.ifBlank { null }
            ?: return ExtractedArtworkColors(fallbackAccent, fallbackAccent, hasCoverArt = false)

        paletteCache[key]?.let { return it }

        return withContext(Dispatchers.Default) {
            val resolvedUri = AlbumArtCache.resolveCoverForTrack(context, trackUri, fallbackArtUri)
            if (resolvedUri.isNullOrBlank()) {
                val fallback = ExtractedArtworkColors(
                    dominant = fallbackAccent,
                    muted = fallbackAccent,
                    hasCoverArt = false
                )
                paletteCache[key] = fallback
                return@withContext fallback
            }

            val smallBitmap = decodeForPalette(context, Uri.parse(resolvedUri))
            if (smallBitmap == null) {
                val fallback = ExtractedArtworkColors(
                    dominant = fallbackAccent,
                    muted = fallbackAccent,
                    hasCoverArt = false
                )
                paletteCache[key] = fallback
                return@withContext fallback
            }

            val palette = Palette.from(smallBitmap).maximumColorCount(16).generate()
            val dominantInt = palette.dominantSwatch?.rgb
                ?: palette.vibrantSwatch?.rgb
                ?: palette.mutedSwatch?.rgb
            val mutedInt = palette.mutedSwatch?.rgb
                ?: palette.darkMutedSwatch?.rgb
                ?: dominantInt

            val result = ExtractedArtworkColors(
                dominant = dominantInt?.let { Color(it) } ?: fallbackAccent,
                muted = mutedInt?.let { Color(it) } ?: fallbackAccent,
                hasCoverArt = true
            )
            smallBitmap.recycle()
            paletteCache[key] = result
            result
        }
    }

    /**
     * Ensures at least 4.5:1 contrast for both textPrimary and textSecondary when
     * `muted` is layered at 55% opacity over `bg`.
     */
    fun contrastSafeMutedTop(
        muted: Color,
        bg: Color,
        textPrimary: Color,
        textSecondary: Color,
        isDark: Boolean
    ): Color {
        var candidate = muted
        repeat(12) {
            val composited = candidate.copy(alpha = 0.55f).compositeOver(bg)
            val cPrimary = contrastRatio(textPrimary, composited)
            val cSecondary = contrastRatio(textSecondary, composited)
            if (cPrimary >= 4.5f && cSecondary >= 4.5f) {
                return candidate
            }
            candidate = if (isDark) {
                Color(
                    red = candidate.red * 0.82f,
                    green = candidate.green * 0.82f,
                    blue = candidate.blue * 0.82f,
                    alpha = 1f
                )
            } else {
                Color(
                    red = candidate.red + (1f - candidate.red) * 0.22f,
                    green = candidate.green + (1f - candidate.green) * 0.22f,
                    blue = candidate.blue + (1f - candidate.blue) * 0.22f,
                    alpha = 1f
                )
            }
        }
        return candidate
    }

    private fun contrastRatio(fg: Color, bg: Color): Float {
        val l1 = fg.luminance() + 0.05f
        val l2 = bg.luminance() + 0.05f
        return max(l1, l2) / min(l1, l2)
    }

    private fun decodeForPalette(context: Context, uri: Uri): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            if (maxDim <= 0) return null
            var sampleSize = 1
            while (maxDim / sampleSize > 128) sampleSize *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        }.getOrNull()
    }

    /**
     * Loads a crisp 512x512 bitmap for system notifications & lock screen.
     * Never upscales tiny cover art (<512px) — falls back to the generated signature-gradient cover.
     */
    suspend fun loadNotificationArtworkBitmap(
        context: Context,
        trackUri: String?,
        fallbackArtUri: String?,
        title: String
    ): Bitmap = withContext(Dispatchers.IO) {
        val resolvedUri = AlbumArtCache.resolveCoverForTrack(context, trackUri, fallbackArtUri)
        if (!resolvedUri.isNullOrBlank()) {
            val decoded = runCatching {
                val uri = Uri.parse(resolvedUri)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                val minDim = minOf(bounds.outWidth, bounds.outHeight)
                // Do not upscale tiny covers on the lock screen; require at least 512px
                if (minDim < 512) return@runCatching null

                var sampleSize = 1
                while ((bounds.outWidth / (sampleSize * 2)) >= 512 &&
                    (bounds.outHeight / (sampleSize * 2)) >= 512
                ) {
                    sampleSize *= 2
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val raw = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                } ?: return@runCatching null

                if (raw.width == 512 && raw.height == 512) {
                    raw
                } else {
                    val cropSize = minOf(raw.width, raw.height)
                    val x = (raw.width - cropSize) / 2
                    val y = (raw.height - cropSize) / 2
                    val cropped = Bitmap.createBitmap(raw, x, y, cropSize, cropSize)
                    val scaled = Bitmap.createScaledBitmap(cropped, 512, 512, true)
                    if (cropped !== raw) cropped.recycle()
                    if (scaled !== raw) raw.recycle()
                    scaled
                }
            }.getOrNull()

            if (decoded != null) return@withContext decoded
        }

        renderGeneratedCoverBitmap(context, title, 512)
    }

    /**
     * Renders the signature 135° gradient (#8B7CFF -> #3FE0C5) + large first letter in Sora 600.
     */
    fun renderGeneratedCoverBitmap(context: Context, title: String, sizePx: Int = 512): Bitmap {
        val initial = firstTitleGlyph(title)
        val cacheKey = "${initial}_$sizePx"
        generatedCoverCache[cacheKey]?.let { if (!it.isRecycled) return it }

        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                sizePx.toFloat(),
                sizePx.toFloat(),
                intArrayOf(
                    android.graphics.Color.rgb(
                        (SignatureGradientStart.red * 255).toInt(),
                        (SignatureGradientStart.green * 255).toInt(),
                        (SignatureGradientStart.blue * 255).toInt()
                    ),
                    android.graphics.Color.rgb(
                        (SignatureGradientEnd.red * 255).toInt(),
                        (SignatureGradientEnd.green * 255).toInt(),
                        (SignatureGradientEnd.blue * 255).toInt()
                    )
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), bgPaint)

        val soraBase = runCatching { ResourcesCompat.getFont(context, R.font.sora) }.getOrNull()
        val typeface = if (soraBase != null) {
            Typeface.create(soraBase, Typeface.BOLD)
        } else {
            Typeface.DEFAULT_BOLD
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = sizePx * 0.44f
            this.typeface = typeface
        }
        val fm = textPaint.fontMetrics
        val baseline = (sizePx / 2f) - (fm.ascent + fm.descent) / 2f
        canvas.drawText(initial, sizePx / 2f, baseline, textPaint)

        generatedCoverCache[cacheKey] = bmp
        return bmp
    }

    fun firstTitleGlyph(title: String): String {
        val trimmed = title.trim()
        val firstAlphaNum = trimmed.firstOrNull { it.isLetterOrDigit() }
        return (firstAlphaNum ?: trimmed.firstOrNull() ?: 'P').uppercase()
    }
}
