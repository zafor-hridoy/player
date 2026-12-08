package com.example.ui.screens

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.SpatialAudio
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.playback.EqualizerUiState
import com.example.ui.PulseSnackbarMessage
import com.example.ui.components.PulseSnackbarOverlay
import com.example.ui.components.PulseSwitch
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseSpace
import com.example.ui.theme.PulseType
import com.example.ui.theme.TabularTimeStyle
import com.example.ui.theme.pressScale
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val LIVE_DRAG_INTERVAL_MS = 33L // ~30 updates/sec
private const val SNAP_ZERO_THRESHOLD_MB = 50   // +/- 0.5 dB

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerBottomSheet(
    eqState: EqualizerUiState,
    onDismiss: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onResetClean: () -> Unit,
    onBandLevelChange: (Int, Int) -> Unit,
    onSelectBuiltInPreset: (String) -> Unit,
    onBassBoostChange: (Int) -> Unit,
    onVirtualizerChange: (Int) -> Unit,
    onLoudnessChange: (Int) -> Unit,
    snackbarMessage: PulseSnackbarMessage? = null,
    onDismissSnackbar: () -> Unit = {}
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.sheetBase,
        shape = RoundedCornerShape(topStart = PulseRadius.SheetTop, topEnd = PulseRadius.SheetTop),
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(tokens.outlineStrong)
                )
            }
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val maxSheetHeight = maxHeight * 0.90f
            EqualizerSheetContent(
                eqState = eqState,
                onToggleEnabled = onToggleEnabled,
                onResetClean = onResetClean,
                onBandLevelChange = onBandLevelChange,
                onSelectBuiltInPreset = onSelectBuiltInPreset,
                onBassBoostChange = onBassBoostChange,
                onVirtualizerChange = onVirtualizerChange,
                onLoudnessChange = onLoudnessChange,
                snackbarMessage = snackbarMessage,
                onDismissSnackbar = onDismissSnackbar,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxSheetHeight)
            )
        }
    }
}

@Composable
internal fun EqualizerSheetContent(
    eqState: EqualizerUiState,
    onToggleEnabled: (Boolean) -> Unit,
    onResetClean: () -> Unit,
    onBandLevelChange: (Int, Int) -> Unit,
    onSelectBuiltInPreset: (String) -> Unit,
    onBassBoostChange: (Int) -> Unit,
    onVirtualizerChange: (Int) -> Unit,
    onLoudnessChange: (Int) -> Unit,
    snackbarMessage: PulseSnackbarMessage? = null,
    onDismissSnackbar: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current

    val presetItems = remember(eqState.builtInPresetNames) {
        buildList {
            add("Flat")
            eqState.builtInPresetNames.forEach { name ->
                if (none { it.equals(name, ignoreCase = true) }) add(name)
            }
            if (none { it.equals("Custom", ignoreCase = true) }) add("Custom")
        }
    }

    val bodyAlpha by animateFloatAsState(
        targetValue = if (eqState.isEnabled) 1f else 0.40f,
        animationSpec = if (reducedMotion) tween(0) else MotionTokens.standardTween(MotionTokens.Fast),
        label = "eq_body_alpha"
    )

    Box(modifier = modifier) {
        if (tokens.isDark) {
            PulseSignatureGlowBackdrop(alpha = 0.55f)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 20.dp)
        ) {
            // 1. Header row: "Equalizer" + On/Off token switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PulseSpace.Screen, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Equalizer",
                    style = PulseType.heading,
                    color = tokens.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                PulseSwitch(
                    checked = eqState.isEnabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("eq_master_switch")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Everything below header dims to 40% opacity and disables when Off
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = bodyAlpha }
                    .then(
                        if (!eqState.isEnabled) {
                            Modifier.pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        } else {
                            Modifier
                        }
                    )
                    .testTag("eq_controls_container")
            ) {
                // 2. Preset chips (horizontal LazyRow, selected = tab pill style)
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("eq_preset_row"),
                    contentPadding = PaddingValues(horizontal = PulseSpace.Screen),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(
                        items = presetItems,
                        key = { it },
                        contentType = { "eq_preset_chip" }
                    ) { presetName ->
                        val selected = eqState.activePresetName.equals(presetName, ignoreCase = true)
                        EncordePresetTabPill(
                            label = presetName,
                            selected = selected,
                            enabled = eqState.isEnabled,
                            onClick = { onSelectBuiltInPreset(presetName) },
                            modifier = Modifier.testTag("eq_preset_$presetName")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 3. EQ curve centerpiece (200dp tall, full width)
                if (eqState.eqSupported && eqState.bandLevelsMb.isNotEmpty()) {
                    EqSplineCurveEditor(
                        bandLevelsMb = eqState.bandLevelsMb,
                        bandFrequenciesHz = eqState.bandFrequenciesHz,
                        minLevelMb = eqState.minLevelMb,
                        maxLevelMb = eqState.maxLevelMb,
                        enabled = eqState.isEnabled,
                        onBandLevelChange = onBandLevelChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .testTag("eq_curve_editor")
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                }

                // 4. Effects cards (only render supported effects)
                if (eqState.bassBoostSupported) {
                    EffectSliderCard(
                        title = "Bass boost",
                        subtitle = null,
                        icon = Icons.Rounded.GraphicEq,
                        value = eqState.bassBoostStrength,
                        valueRange = 0f..1000f,
                        valueLabel = if (eqState.bassBoostStrength <= 0) {
                            "Off"
                        } else {
                            "${((eqState.bassBoostStrength / 1000f) * 100f).roundToInt()}%"
                        },
                        enabled = eqState.isEnabled,
                        sliderTestTag = "bass_boost_slider",
                        cardTestTag = "eq_card_bass_boost",
                        onValueChangeThrottled = onBassBoostChange
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }

                if (eqState.virtualizerSupported) {
                    EffectSliderCard(
                        title = "Virtualizer",
                        subtitle = "3D surround",
                        icon = Icons.Rounded.SpatialAudio,
                        value = eqState.virtualizerStrength,
                        valueRange = 0f..1000f,
                        valueLabel = if (eqState.virtualizerStrength <= 0) {
                            "Off"
                        } else {
                            "${((eqState.virtualizerStrength / 1000f) * 100f).roundToInt()}%"
                        },
                        enabled = eqState.isEnabled,
                        sliderTestTag = "virtualizer_slider",
                        cardTestTag = "eq_card_virtualizer",
                        onValueChangeThrottled = onVirtualizerChange
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }

                if (eqState.loudnessSupported) {
                    EffectSliderCard(
                        title = "Loudness",
                        subtitle = null,
                        icon = Icons.AutoMirrored.Rounded.VolumeUp,
                        value = eqState.loudnessGainMb,
                        valueRange = 0f..600f,
                        valueLabel = if (eqState.loudnessGainMb <= 0) {
                            "Off"
                        } else {
                            String.format(Locale.US, "+%.1f dB", eqState.loudnessGainMb / 100f)
                        },
                        enabled = eqState.isEnabled,
                        sliderTestTag = "loudness_slider",
                        cardTestTag = "eq_card_loudness",
                        onValueChangeThrottled = onLoudnessChange
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }

                // 5. Footer: Reset text button
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PulseSpace.Screen, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    TextButton(
                        onClick = onResetClean,
                        enabled = eqState.isEnabled,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("eq_reset_clean_btn")
                    ) {
                        Text(
                            text = "Reset",
                            style = PulseType.label,
                            color = tokens.textSecondary
                        )
                    }
                }
            }
        }

        PulseSnackbarOverlay(
            message = snackbarMessage,
            hasMiniPlayer = false,
            onDismiss = onDismissSnackbar,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
private fun EncordePresetTabPill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val pillBg by animateColorAsState(
        targetValue = when {
            selected && tokens.isDark -> tokens.glassStrong
            selected -> tokens.ink
            else -> tokens.surface
        },
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "eq_chip_bg"
    )
    val pillBorder = when {
        selected && tokens.isDark -> tokens.glassBorder
        selected -> tokens.transparent
        else -> tokens.outline
    }
    val textColor by animateColorAsState(
        targetValue = when {
            selected && tokens.isDark -> tokens.textPrimary
            selected -> tokens.onInk
            else -> tokens.textSecondary
        },
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "eq_chip_text"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .pressScale(enabled = enabled)
            .height(36.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(pillBg)
            .border(1.dp, pillBorder, RoundedCornerShape(19.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = PulseType.label,
            color = textColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun EqSplineCurveEditor(
    bandLevelsMb: List<Int>,
    bandFrequenciesHz: List<Int>,
    minLevelMb: Int,
    maxLevelMb: Int,
    enabled: Boolean,
    onBandLevelChange: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    var draggingBandIndex by remember { mutableIntStateOf(-1) }
    var draggingLevelMb by remember { mutableFloatStateOf(0f) }
    var lastDispatchMs by remember { mutableLongStateOf(0L) }
    var lastSnappedZero by remember { mutableStateOf(false) }

    // Sheet open animation: curve draws left -> right over 400ms
    val curveReveal = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            curveReveal.snapTo(1f)
        } else {
            curveReveal.snapTo(0f)
            curveReveal.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing)
            )
        }
    }

    // Per-band morphing animation (spring 0.8 / 300 on preset switch; instant under finger while dragging)
    val animatedBands = bandLevelsMb.mapIndexed { idx, targetMb ->
        val anim by animateFloatAsState(
            targetValue = targetMb.toFloat(),
            animationSpec = spring(dampingRatio = 0.8f, stiffness = 300f),
            label = "eq_curve_band_$idx"
        )
        when {
            draggingBandIndex == idx -> draggingLevelMb
            reducedMotion -> targetMb.toFloat()
            else -> anim
        }
    }

    // Per-handle staggered 30ms pop-in animation
    val handleScales = List(bandLevelsMb.size) { idx ->
        val scale = remember(idx, reducedMotion) { Animatable(if (reducedMotion) 1f else 0f) }
        LaunchedEffect(idx, reducedMotion) {
            if (reducedMotion) {
                scale.snapTo(1f)
            } else {
                scale.snapTo(0f)
                delay(idx * 30L)
                scale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f)
                )
            }
        }
        scale.value
    }

    val curveColor = if (tokens.isDark) tokens.accent else tokens.ink
    val areaColor = if (tokens.isDark) tokens.accent.copy(alpha = 0.12f) else tokens.ink.copy(alpha = 0.06f)
    val gridColor = if (tokens.isDark) tokens.glassBorder else tokens.outline
    val handleCoreColor = if (tokens.isDark) tokens.textPrimary else tokens.ink
    val handleGlowColor = tokens.accent
    val splinePath = remember { Path() }
    val areaPath = remember { Path() }

    BoxWithConstraints(modifier = modifier) {
        val totalWidthPx = with(density) { maxWidth.toPx() }
        val totalHeightPx = with(density) { maxHeight.toPx() }
        val horizPadPx = with(density) { 28.dp.toPx() }
        val plotTopPx = with(density) { 26.dp.toPx() }
        val plotBottomPx = (totalHeightPx - with(density) { 28.dp.toPx() }).coerceAtLeast(plotTopPx + 40f)
        val plotHeightPx = (plotBottomPx - plotTopPx).coerceAtLeast(1f)
        val levelRange = (maxLevelMb - minLevelMb).coerceAtLeast(1).toFloat()
        val zeroNorm = ((0f - minLevelMb) / levelRange).coerceIn(0f, 1f)
        val zeroYPx = plotBottomPx - zeroNorm * plotHeightPx

        val bandCount = animatedBands.size.coerceAtLeast(1)
        val usableWidthPx = (totalWidthPx - horizPadPx * 2f).coerceAtLeast(1f)

        val handlePoints = animatedBands.mapIndexed { idx, mb ->
            val x = if (bandCount == 1) {
                totalWidthPx / 2f
            } else {
                horizPadPx + (idx.toFloat() / (bandCount - 1)) * usableWidthPx
            }
            val norm = ((mb - minLevelMb) / levelRange).coerceIn(0f, 1f)
            val y = plotBottomPx - norm * plotHeightPx
            Offset(x, y)
        }

        // 1. Subtle 3-line grid (max / 0 / min dB) + Catmull-Rom spline + area + handles
        Canvas(modifier = Modifier.fillMaxSize()) {
            val gridStroke = 1.dp.toPx()
            // Max dB line
            drawLine(
                color = gridColor,
                start = Offset(horizPadPx * 0.5f, plotTopPx),
                end = Offset(size.width - horizPadPx * 0.5f, plotTopPx),
                strokeWidth = gridStroke
            )
            // 0 dB line
            drawLine(
                color = gridColor,
                start = Offset(horizPadPx * 0.5f, zeroYPx),
                end = Offset(size.width - horizPadPx * 0.5f, zeroYPx),
                strokeWidth = gridStroke
            )
            // Min dB line
            drawLine(
                color = gridColor,
                start = Offset(horizPadPx * 0.5f, plotBottomPx),
                end = Offset(size.width - horizPadPx * 0.5f, plotBottomPx),
                strokeWidth = gridStroke
            )

            if (handlePoints.isNotEmpty()) {
                buildCatmullRomPath(
                    path = splinePath,
                    points = handlePoints,
                    minY = plotTopPx,
                    maxY = plotBottomPx
                )
                areaPath.rewind()
                areaPath.addPath(splinePath)
                areaPath.lineTo(handlePoints.last().x, plotBottomPx)
                areaPath.lineTo(handlePoints.first().x, plotBottomPx)
                areaPath.close()

                val revealRight = if (curveReveal.value >= 0.999f) {
                    size.width
                } else {
                    val startX = handlePoints.first().x
                    val endX = handlePoints.last().x
                    startX + (endX - startX) * curveReveal.value
                }

                clipRect(
                    left = 0f,
                    top = 0f,
                    right = revealRight,
                    bottom = size.height
                ) {
                    drawPath(path = areaPath, color = areaColor)
                    drawPath(
                        path = splinePath,
                        color = curveColor,
                        style = Stroke(
                            width = 2.5.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                // Handles: 20dp circles (radius 10dp)
                val handleRadiusPx = 10.dp.toPx()
                val glowRadiusPx = 22.dp.toPx()
                handlePoints.forEachIndexed { idx, pt ->
                    val s = handleScales.getOrElse(idx) { 1f }
                    if (s > 0.01f) {
                        if (tokens.isDark) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        handleGlowColor.copy(alpha = 0.50f * s),
                                        handleGlowColor.copy(alpha = 0.16f * s),
                                        tokens.transparent
                                    ),
                                    center = pt,
                                    radius = glowRadiusPx * s
                                ),
                                radius = glowRadiusPx * s,
                                center = pt
                            )
                        }
                        drawCircle(
                            color = handleCoreColor,
                            radius = handleRadiusPx * s,
                            center = pt
                        )
                        if (tokens.isDark) {
                            drawCircle(
                                color = handleGlowColor.copy(alpha = 0.65f),
                                radius = handleRadiusPx * s,
                                center = pt,
                                style = Stroke(width = 1.5.dp.toPx())
                            )
                        }
                    }
                }
            }
        }

        // 2. 48dp touch areas per handle + drag/tap vertical control
        val touchSizeDp = 48.dp
        val touchSizePx = with(density) { touchSizeDp.toPx() }
        handlePoints.forEachIndexed { idx, pt ->
            val currentMb = bandLevelsMb.getOrElse(idx) { 0 }
            fun computeMbFromLocalY(localY: Float): Int {
                val canvasY = (pt.y - touchSizePx / 2f) + localY
                val frac = ((plotBottomPx - canvasY) / plotHeightPx).coerceIn(0f, 1f)
                val rawMb = (minLevelMb + frac * levelRange).roundToInt()
                return if (abs(rawMb) <= SNAP_ZERO_THRESHOLD_MB) 0 else rawMb.coerceIn(minLevelMb, maxLevelMb)
            }

            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (pt.x - touchSizePx / 2f).roundToInt(),
                            y = (pt.y - touchSizePx / 2f).roundToInt()
                        )
                    }
                    .size(touchSizeDp)
                    .pointerInput(enabled, idx, minLevelMb, maxLevelMb) {
                        if (!enabled) return@pointerInput
                        detectTapGestures { offset ->
                            val snappedMb = computeMbFromLocalY(offset.y)
                            if (snappedMb == 0) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onBandLevelChange(idx, snappedMb)
                        }
                    }
                    .pointerInput(enabled, idx, minLevelMb, maxLevelMb) {
                        if (!enabled) return@pointerInput
                        detectVerticalDragGestures(
                            onDragStart = {
                                draggingBandIndex = idx
                                draggingLevelMb = currentMb.toFloat()
                                lastSnappedZero = abs(currentMb) <= SNAP_ZERO_THRESHOLD_MB
                                lastDispatchMs = 0L
                            },
                            onDragEnd = {
                                val finalMb = draggingLevelMb.roundToInt().coerceIn(minLevelMb, maxLevelMb)
                                draggingBandIndex = -1
                                onBandLevelChange(idx, finalMb)
                            },
                            onDragCancel = {
                                val finalMb = draggingLevelMb.roundToInt().coerceIn(minLevelMb, maxLevelMb)
                                draggingBandIndex = -1
                                onBandLevelChange(idx, finalMb)
                            },
                            onVerticalDrag = { change, _ ->
                                change.consume()
                                val nextMb = computeMbFromLocalY(change.position.y)
                                if (nextMb == 0 && !lastSnappedZero) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    lastSnappedZero = true
                                } else if (nextMb != 0) {
                                    lastSnappedZero = false
                                }
                                draggingLevelMb = nextMb.toFloat()
                                val now = SystemClock.uptimeMillis()
                                if (now - lastDispatchMs >= LIVE_DRAG_INTERVAL_MS) {
                                    lastDispatchMs = now
                                    onBandLevelChange(idx, nextMb)
                                }
                            }
                        )
                    }
                    .testTag("eq_band_slider_$idx")
            )
        }

        // 3. Floating dB label above active handle while dragging
        if (draggingBandIndex in handlePoints.indices) {
            val pt = handlePoints[draggingBandIndex]
            val dbValue = draggingLevelMb / 100f
            val dbLabel = if (abs(draggingLevelMb) < 5f) {
                "0.0 dB"
            } else {
                String.format(Locale.US, "%+.1f dB", dbValue)
            }
            val pillWidthPx = with(density) { 64.dp.toPx() }
            val labelY = (pt.y - with(density) { 36.dp.toPx() }).coerceAtLeast(0f)
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (pt.x - pillWidthPx / 2f).roundToInt()
                                .coerceIn(0, (totalWidthPx - pillWidthPx).toInt().coerceAtLeast(0)),
                            y = labelY.roundToInt()
                        )
                    }
                    .width(64.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = dbLabel,
                    style = TabularTimeStyle,
                    color = if (tokens.isDark) tokens.accent else tokens.ink,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center
                )
            }
        }

        // 4. Frequency caption labels under each handle
        val labelWidthDp = 56.dp
        val labelWidthPx = with(density) { labelWidthDp.toPx() }
        handlePoints.forEachIndexed { idx, pt ->
            val freqHz = bandFrequenciesHz.getOrElse(idx) { 1000 }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (pt.x - labelWidthPx / 2f).roundToInt()
                                .coerceIn(0, (totalWidthPx - labelWidthPx).toInt().coerceAtLeast(0)),
                            y = (plotBottomPx + with(density) { 6.dp.toPx() }).roundToInt()
                        )
                    }
                    .width(labelWidthDp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = formatFrequencyLabel(freqHz),
                    style = PulseType.caption,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

private fun buildCatmullRomPath(
    path: Path,
    points: List<Offset>,
    minY: Float,
    maxY: Float
) {
    path.rewind()
    if (points.isEmpty()) return
    path.moveTo(points.first().x, points.first().y)
    if (points.size == 1) return
    for (i in 0 until points.lastIndex) {
        val p0 = points[(i - 1).coerceAtLeast(0)]
        val p1 = points[i]
        val p2 = points[i + 1]
        val p3 = points[(i + 2).coerceAtMost(points.lastIndex)]
        val c1x = p1.x + (p2.x - p0.x) / 6f
        val c1y = (p1.y + (p2.y - p0.y) / 6f).coerceIn(minY, maxY)
        val c2x = p2.x - (p3.x - p1.x) / 6f
        val c2y = (p2.y - (p3.y - p1.y) / 6f).coerceIn(minY, maxY)
        path.cubicTo(c1x, c1y, c2x, c2y, p2.x, p2.y)
    }
}

internal fun formatFrequencyLabel(freqHz: Int): String = when {
    freqHz >= 1000 && freqHz % 1000 == 0 -> "${freqHz / 1000} kHz"
    freqHz >= 1000 -> String.format(Locale.US, "%.1f kHz", freqHz / 1000f)
    else -> "$freqHz Hz"
}

@Composable
private fun EffectSliderCard(
    title: String,
    subtitle: String?,
    icon: ImageVector,
    value: Int,
    valueRange: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    enabled: Boolean,
    sliderTestTag: String,
    cardTestTag: String,
    onValueChangeThrottled: (Int) -> Unit
) {
    val tokens = EncordeThemeTokens
    var isDragging by remember { mutableStateOf(false) }
    var localFloatValue by remember(value) { mutableFloatStateOf(value.toFloat()) }
    var lastDispatchMs by remember { mutableLongStateOf(0L) }

    val displayedValue = if (isDragging) localFloatValue else value.toFloat()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PulseSpace.Screen)
            .clip(RoundedCornerShape(PulseRadius.Card))
            .background(tokens.surface)
            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(cardTestTag)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(PulseRadius.Thumb))
                    .background(
                        if (tokens.isDark) tokens.accent.copy(alpha = 0.14f) else tokens.surfaceRaised
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (tokens.isDark) tokens.accent else tokens.ink,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = PulseType.bodyStrong,
                    color = tokens.textPrimary
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = PulseType.caption,
                        color = tokens.textSecondary
                    )
                }
            }
            Text(
                text = valueLabel,
                style = TabularTimeStyle,
                color = if (enabled && value > 0) tokens.accent else tokens.textSecondary
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Slider(
            value = displayedValue.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = { next ->
                isDragging = true
                localFloatValue = next
                val now = SystemClock.uptimeMillis()
                if (now - lastDispatchMs >= LIVE_DRAG_INTERVAL_MS) {
                    lastDispatchMs = now
                    onValueChangeThrottled(next.roundToInt())
                }
            },
            onValueChangeFinished = {
                isDragging = false
                onValueChangeThrottled(localFloatValue.roundToInt())
            },
            valueRange = valueRange,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = if (enabled) tokens.accent else tokens.textSecondary,
                activeTrackColor = if (enabled) tokens.accent else tokens.outline,
                inactiveTrackColor = tokens.outline,
                disabledThumbColor = tokens.textSecondary,
                disabledActiveTrackColor = tokens.outline,
                disabledInactiveTrackColor = tokens.outline
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(sliderTestTag)
        )
    }
}
