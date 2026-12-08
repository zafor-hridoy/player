package com.example.ui.brand

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.EncordeThemeTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Encorde custom wordmark: "enc" + 12-lobe cookie disc 'o' with a tapered 2-wave horizontal line + "rde".
 * Inter Medium (500), -0.01em tracking, cap height ~ height * 0.72, disc diameter ~ font x-height.
 */
@Composable
fun EncordeWordmark(
    height: Dp,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val density = LocalDensity.current

    // In Inter Medium, cap height ≈ 0.727 × em and x-height ≈ 0.545 × em.
    // Using fontSizeSp = height / 0.72 * 0.72 ≈ height gives cap height ≈ height * 0.72.
    val fontSizeSp = with(density) { (height * 0.99f).toSp() }
    val discDiameter = height * 0.56f
    val textColor = if (tokens.isDark) tokens.textPrimary else tokens.ink
    val discColor = if (tokens.isDark) tokens.accent else tokens.ink
    val lineColor = tokens.canvas

    val wordStyle = remember(fontSizeSp, textColor) {
        TextStyle(
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = fontSizeSp,
            lineHeight = fontSizeSp,
            letterSpacing = (-0.01).em,
            color = textColor,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Center,
                trim = LineHeightStyle.Trim.Both
            )
        )
    }

    val discPath = remember { Path() }

    Row(
        modifier = modifier
            .height(height)
            .semantics(mergeDescendants = true) {
                contentDescription = "Encorde"
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "enc",
            style = wordStyle,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.alignByBaseline()
        )
        Canvas(
            modifier = Modifier
                .alignBy { it.measuredHeight }
                .padding(horizontal = (height.value * 0.025f).dp)
                .size(discDiameter)
        ) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val r = minOf(size.width, size.height) * 0.5f

            // 12-lobe cookie disc: r(theta) = R * (1 - 0.07 * (0.5 - 0.5 * cos(12 * theta)))
            discPath.reset()
            val samples = 96
            for (i in 0 until samples) {
                val theta = (2.0 * PI * i) / samples
                val radius = r * (1.0 - 0.07 * (0.5 - 0.5 * cos(12.0 * theta))).toFloat()
                val x = cx + radius * cos(theta).toFloat()
                val y = cy + radius * sin(theta).toFloat()
                if (i == 0) discPath.moveTo(x, y) else discPath.lineTo(x, y)
            }
            discPath.close()
            drawPath(path = discPath, color = discColor)

            // Wavy horizontal line: amplitude 0.08 * R, 2 waves, stroke 0.12 * R tapered to 0 at both ends
            val xStart = cx - r * 0.68f
            val xEnd = cx + r * 0.68f
            val span = xEnd - xStart
            val waveAmp = r * 0.08f
            val maxStroke = r * 0.12f
            val segments = 32
            var prevX = xStart
            var prevY = cy
            for (s in 1..segments) {
                val u = s.toFloat() / segments.toFloat()
                val uMid = (s - 0.5f) / segments.toFloat()
                val x = xStart + span * u
                val envelope = sin(PI * u).toFloat()
                val y = cy + sin(4.0 * PI * u).toFloat() * waveAmp * envelope
                val taper = sin(PI * uMid).toFloat().coerceIn(0f, 1f)
                val strokePx = (maxStroke * taper).coerceAtLeast(0.25f)
                drawLine(
                    color = lineColor,
                    start = Offset(prevX, prevY),
                    end = Offset(x, y),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )
                prevX = x
                prevY = y
            }
        }
        Text(
            text = "rde",
            style = wordStyle,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.alignByBaseline()
        )
    }
}
