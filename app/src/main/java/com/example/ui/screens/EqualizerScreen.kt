package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.SpatialAudio
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.EqPresetEntity
import com.example.playback.AudioEffectManager
import com.example.playback.EqualizerUiState
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseSpace
import com.example.ui.theme.PulseThemeTokens
import com.example.ui.theme.PulseType
import com.example.ui.theme.TabularTimeStyle
import com.example.ui.theme.pressScale
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Equalizer & FX Bottom Sheet (Section 5F):
 * - Opens as a bottom sheet (surface color, 24dp top radius)
 * - EQ sliders follow the finger with zero delay during drag
 * - Preset change animates all bands smoothly to new values with spring(0.8, 400)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerBottomSheet(
    eqState: EqualizerUiState,
    customPresets: List<EqPresetEntity>,
    onDismiss: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onResetClean: () -> Unit,
    onBandLevelChange: (Int, Int) -> Unit,
    onSelectBuiltInPreset: (String) -> Unit,
    onSelectCustomPreset: (EqPresetEntity) -> Unit,
    onSavePreset: (String) -> Unit,
    onDeleteCustomPreset: (Long) -> Unit,
    onBassBoostChange: (Int) -> Unit,
    onVirtualizerChange: (Int) -> Unit
) {
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showSaveDialog by remember { mutableStateOf(false) }

    // Track whether user is actively dragging a band fader so drag has zero delay while preset changes spring
    var draggingBandIndex by remember { mutableStateOf(-1) }

    val animatedBands = eqState.bandLevelsMb.mapIndexed { idx, targetMb ->
        if (draggingBandIndex == idx || reducedMotion) {
            targetMb.toFloat()
        } else {
            val anim by animateFloatAsState(
                targetValue = targetMb.toFloat(),
                animationSpec = MotionTokens.springSpec(),
                label = "eq_band_$idx"
            )
            anim
        }
    }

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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
        ) {
            if (tokens.isDark) {
                PulseSignatureGlowBackdrop(alpha = 0.55f)
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp)
            ) {
                // Header row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PulseSpace.Screen, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Equalizer & FX",
                            style = PulseType.title,
                            color = tokens.textPrimary
                        )
                        Text(
                            text = if (eqState.isEnabled) "Active" else "Bypassed • original audio",
                            style = PulseType.caption,
                            color = if (eqState.isEnabled) tokens.accentAlt else tokens.textSecondary
                        )
                    }
                    TextButton(
                        onClick = onResetClean,
                        modifier = Modifier.testTag("eq_reset_clean_btn")
                    ) {
                        Text("Reset", style = PulseType.label, color = tokens.textSecondary)
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Switch(
                        checked = eqState.isEnabled,
                        onCheckedChange = onToggleEnabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = tokens.onAccent,
                            checkedTrackColor = tokens.accent,
                            uncheckedThumbColor = tokens.textSecondary,
                            uncheckedTrackColor = tokens.surfaceRaised,
                            uncheckedBorderColor = tokens.outline
                        ),
                        modifier = Modifier.testTag("eq_master_switch")
                    )
                }

                eqState.hardwareNote?.let { note ->
                    Text(
                        text = note,
                        style = PulseType.caption,
                        color = tokens.textSecondary,
                        modifier = Modifier.padding(horizontal = PulseSpace.Screen, vertical = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Presets row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = PulseSpace.Screen),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AudioEffectManager.builtInPresets.keys.forEach { presetName ->
                        val selected = eqState.activePresetName == presetName
                        PresetPill(
                            label = presetName,
                            selected = selected,
                            onClick = { onSelectBuiltInPreset(presetName) },
                            modifier = Modifier.testTag("eq_preset_$presetName")
                        )
                    }

                    customPresets.forEach { custom ->
                        val selected = eqState.activePresetName == custom.name
                        PresetPill(
                            label = custom.name,
                            selected = selected,
                            onClick = { onSelectCustomPreset(custom) },
                            onDelete = { onDeleteCustomPreset(custom.id) }
                        )
                    }

                    Row(
                        modifier = Modifier
                            .pressScale()
                            .height(30.dp)
                            .clip(RoundedCornerShape(PulseRadius.Chip))
                            .background(tokens.surface)
                            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Chip))
                            .clickable { showSaveDialog = true }
                            .padding(horizontal = 12.dp)
                            .testTag("eq_save_preset_chip"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = tokens.accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Save preset",
                            style = PulseType.label,
                            color = tokens.textPrimary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Frequency Bands Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PulseSpace.Screen)
                        .clip(RoundedCornerShape(PulseRadius.Card))
                        .background(tokens.surface)
                        .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                        .padding(16.dp)
                ) {
                    Text(
                        text = "Frequency bands",
                        style = PulseType.heading,
                        color = tokens.textPrimary
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                // Frequency Curve Preview
                val curveColor = if (eqState.isEnabled) tokens.accent else tokens.outline
                val gridColor = tokens.outline
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                ) {
                    val midY = size.height / 2f
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, midY),
                        end = Offset(size.width, midY),
                        strokeWidth = 1.dp.toPx()
                    )

                    if (animatedBands.isNotEmpty()) {
                        val range = (eqState.maxLevelMb - eqState.minLevelMb).coerceAtLeast(1).toFloat()
                        val points = animatedBands.mapIndexed { idx, mb ->
                            val x = if (animatedBands.size == 1) size.width / 2f
                            else (idx.toFloat() / (animatedBands.size - 1)) * size.width
                            val norm = ((mb - eqState.minLevelMb) / range).coerceIn(0f, 1f)
                            val y = size.height - (norm * (size.height - 16f) + 8f)
                            Offset(x, y)
                        }

                        val linePath = Path().apply {
                            moveTo(points.first().x, points.first().y)
                            for (i in 0 until points.lastIndex) {
                                val p0 = points[i]
                                val p1 = points[i + 1]
                                val cx = (p0.x + p1.x) / 2f
                                cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                            }
                        }

                        drawPath(
                            path = linePath,
                            color = curveColor,
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    animatedBands.forEachIndexed { idx, animatedMb ->
                        val freqHz = eqState.bandFrequenciesHz.getOrElse(idx) { 1000 }
                        val freqLabel = when {
                            freqHz >= 1000 && freqHz % 1000 == 0 -> "${freqHz / 1000}k"
                            freqHz >= 1000 -> String.format(Locale.US, "%.1fk", freqHz / 1000f)
                            else -> "$freqHz"
                        }
                        val dbText = String.format(Locale.US, "%+.0f", animatedMb / 100f)

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "${dbText}dB",
                                style = TabularTimeStyle,
                                color = if (eqState.isEnabled) tokens.accent else tokens.textSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            VerticalEqFader(
                                value = animatedMb,
                                minValue = eqState.minLevelMb,
                                maxValue = eqState.maxLevelMb,
                                enabled = eqState.isEnabled,
                                onDragStateChanged = { dragging ->
                                    draggingBandIndex = if (dragging) idx else -1
                                },
                                onValueChange = { newMb -> onBandLevelChange(idx, newMb) },
                                modifier = Modifier
                                    .height(164.dp)
                                    .width(48.dp)
                                    .testTag("eq_band_slider_$idx")
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        Text(
                                text = freqLabel,
                                style = PulseType.caption,
                                color = tokens.textSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            EffectControlCard(
                title = "Bass boost",
                subtitle = "Low-frequency punch",
                icon = Icons.Rounded.GraphicEq,
                strength = eqState.bassBoostStrength,
                enabled = eqState.isEnabled,
                testTag = "bass_boost_slider",
                onStrengthChange = onBassBoostChange
            )

            Spacer(modifier = Modifier.height(12.dp))

            EffectControlCard(
                title = "Spatial virtualizer",
                subtitle = "Stereo stage width",
                icon = Icons.Rounded.SpatialAudio,
                strength = eqState.virtualizerStrength,
                enabled = eqState.isEnabled,
                testTag = "virtualizer_slider",
                onStrengthChange = onVirtualizerChange
            )
            }
        }
    }

    if (showSaveDialog) {
        var presetName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = tokens.menuSurface,
            title = { Text("Save custom preset", style = PulseType.heading, color = tokens.textPrimary) },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    placeholder = { Text("Preset name", color = tokens.textSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(PulseRadius.Field),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (presetName.isNotBlank()) {
                            onSavePreset(presetName.trim())
                            showSaveDialog = false
                        }
                    },
                    enabled = presetName.isNotBlank()
                ) {
                    Text("Save", style = PulseType.label, color = tokens.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Cancel", style = PulseType.label, color = tokens.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun PresetPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tokens = PulseThemeTokens
    Row(
        modifier = modifier
            .pressScale()
            .height(30.dp)
            .clip(RoundedCornerShape(PulseRadius.Chip))
            .background(if (selected) tokens.accent else tokens.surface)
            .border(1.dp, if (selected) tokens.transparent else tokens.outline, RoundedCornerShape(PulseRadius.Chip))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = PulseType.label,
            color = if (selected) tokens.onAccent else tokens.textPrimary
        )
        if (onDelete != null) {
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Delete preset",
                tint = if (selected) tokens.onAccent else tokens.textSecondary,
                modifier = Modifier
                    .size(14.dp)
                    .clickable(onClick = onDelete)
            )
        }
    }
}

@Composable
private fun VerticalEqFader(
    value: Float,
    minValue: Int,
    maxValue: Int,
    enabled: Boolean,
    onDragStateChanged: (Boolean) -> Unit,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = PulseThemeTokens
    val activeColor = if (enabled) tokens.accent else tokens.outline
    val trackColor = tokens.outline
    val range = (maxValue - minValue).coerceAtLeast(1).toFloat()
    val norm = ((value - minValue) / range).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .pointerInput(minValue, maxValue) {
                detectTapGestures { offset ->
                    val frac = 1f - (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                    onValueChange((minValue + frac * range).roundToInt())
                }
            }
            .pointerInput(minValue, maxValue) {
                detectVerticalDragGestures(
                    onDragStart = { onDragStateChanged(true) },
                    onDragEnd = { onDragStateChanged(false) },
                    onDragCancel = { onDragStateChanged(false) },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        val frac = 1f - (change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                        onValueChange((minValue + frac * range).roundToInt())
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerX = size.width / 2f
            val padY = 10.dp.toPx()
            val trackHeight = (size.height - padY * 2).coerceAtLeast(1f)
            val trackWidth = 4.dp.toPx()

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(centerX - trackWidth / 2f, padY),
                size = Size(trackWidth, trackHeight),
                cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
            )

            val thumbY = padY + (1f - norm) * trackHeight
            val midY = padY + trackHeight / 2f
            val fillTop = minOf(thumbY, midY)
            val fillHeight = abs(thumbY - midY)

            drawRoundRect(
                color = activeColor,
                topLeft = Offset(centerX - trackWidth / 2f, fillTop),
                size = Size(trackWidth, fillHeight.coerceAtLeast(2f)),
                cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
            )

            drawCircle(
                color = if (enabled) tokens.onAccent else tokens.textSecondary,
                radius = 7.dp.toPx(),
                center = Offset(centerX, thumbY)
            )
            drawCircle(
                color = activeColor,
                radius = 7.dp.toPx(),
                center = Offset(centerX, thumbY),
                style = Stroke(width = 2.dp.toPx())
            )
        }
    }
}

@Composable
private fun EffectControlCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    strength: Int,
    enabled: Boolean,
    testTag: String,
    onStrengthChange: (Int) -> Unit
) {
    val tokens = PulseThemeTokens
    val percent = ((strength / 1000f) * 100).roundToInt()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PulseSpace.Screen)
            .clip(RoundedCornerShape(PulseRadius.Card))
            .background(tokens.surface)
            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(PulseRadius.Thumb))
                    .background(tokens.accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = PulseType.bodyStrong, color = tokens.textPrimary)
                Text(subtitle, style = PulseType.caption, color = tokens.textSecondary)
            }
            Text(
                text = "$percent%",
                style = TabularTimeStyle,
                color = if (enabled) tokens.accent else tokens.textSecondary
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Slider(
            value = strength.toFloat(),
            onValueChange = { onStrengthChange(it.roundToInt()) },
            valueRange = 0f..1000f,
            colors = SliderDefaults.colors(
                thumbColor = if (enabled) tokens.accent else tokens.textSecondary,
                activeTrackColor = if (enabled) tokens.accent else tokens.outline,
                inactiveTrackColor = tokens.outline
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag)
        )
    }
}
