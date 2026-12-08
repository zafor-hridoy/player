package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.ui.theme.DarkTokens
import com.example.ui.theme.LightTokens
import java.util.concurrent.ConcurrentHashMap

/**
 * Generated fallback cover renderer (theme disc colors + large first letter in Inter).
 * Real album artwork cropping, caching, and palette extraction live solely in [NowPlayingArtworkProcessor].
 */
object ArtworkPaletteCache {

    private val generatedCoverCache = ConcurrentHashMap<String, Bitmap>()

    fun renderGeneratedCoverBitmap(
        context: Context,
        title: String,
        sizePx: Int = 1024,
        isDark: Boolean = true
    ): Bitmap {
        val initial = firstTitleGlyph(title)
        val cacheKey = "${initial}_${sizePx}_${if (isDark) "dark" else "light"}"
        generatedCoverCache[cacheKey]?.let { if (!it.isRecycled) return it }

        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = if (isDark) {
                LinearGradient(
                    0f,
                    0f,
                    sizePx.toFloat(),
                    sizePx.toFloat(),
                    intArrayOf(
                        DarkTokens.glowPrimary.toArgb(),
                        DarkTokens.glowDeep.toArgb(),
                        DarkTokens.glowSecondary.toArgb()
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            } else {
                LinearGradient(
                    0f,
                    0f,
                    sizePx.toFloat(),
                    sizePx.toFloat(),
                    intArrayOf(
                        LightTokens.outlineStrong.toArgb(),
                        LightTokens.surfaceRaised.toArgb()
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
        }
        canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), bgPaint)

        val interBase = runCatching { ResourcesCompat.getFont(context, R.font.inter) }.getOrNull()
        val typeface = if (interBase != null) {
            Typeface.create(interBase, Typeface.BOLD)
        } else {
            Typeface.DEFAULT_BOLD
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) DarkTokens.textPrimary.toArgb() else LightTokens.ink.toArgb()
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
        return (firstAlphaNum ?: trimmed.firstOrNull() ?: 'E').uppercase()
    }
}
