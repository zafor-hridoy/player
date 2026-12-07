package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun PulseSplashIntro(
    onFinished: () -> Unit
) {
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val logoAlpha = remember { Animatable(0f) }
    val logoScale = remember { Animatable(if (reducedMotion) 1f else 0.94f) }
    val textAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        if (reducedMotion) {
            logoAlpha.animateTo(1f, tween(MotionTokens.ReducedFade))
            textAlpha.animateTo(1f, tween(MotionTokens.ReducedFade))
            delay(450L)
            onFinished()
        } else {
            launch { logoAlpha.animateTo(1f, MotionTokens.standardTween(MotionTokens.Base)) }
            launch { logoScale.animateTo(1f, MotionTokens.emphasizedTween(MotionTokens.Slow)) }
            delay(140L)
            textAlpha.animateTo(1f, MotionTokens.standardTween(MotionTokens.Base))
            delay(520L)
            onFinished()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.canvas),
        contentAlignment = Alignment.Center
    ) {
        if (tokens.isDark) {
            PulseSignatureGlowBackdrop(modifier = Modifier.fillMaxSize())
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .graphicsLayer {
                        alpha = logoAlpha.value
                        scaleX = logoScale.value
                        scaleY = logoScale.value
                    }
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (tokens.isDark) tokens.glassStrong else tokens.surfaceRaised),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(40.dp)) {
                    val w = size.width
                    val h = size.height
                    val path = Path().apply {
                        moveTo(w * 0.08f, h * 0.50f)
                        cubicTo(w * 0.18f, h * 0.50f, w * 0.21f, h * 0.30f, w * 0.30f, h * 0.30f)
                        cubicTo(w * 0.39f, h * 0.30f, w * 0.42f, h * 0.72f, w * 0.50f, h * 0.72f)
                        cubicTo(w * 0.58f, h * 0.72f, w * 0.61f, h * 0.22f, w * 0.70f, h * 0.22f)
                        cubicTo(w * 0.79f, h * 0.22f, w * 0.82f, h * 0.64f, w * 0.88f, h * 0.64f)
                        cubicTo(w * 0.92f, h * 0.64f, w * 0.94f, h * 0.50f, w * 0.96f, h * 0.50f)
                    }
                    drawPath(
                        path = path,
                        color = tokens.accent,
                        style = Stroke(
                            width = 3.2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "PulseWave",
                style = MaterialTheme.typography.headlineMedium,
                color = tokens.textPrimary,
                modifier = Modifier.graphicsLayer { alpha = textAlpha.value }
            )
        }
    }
}
