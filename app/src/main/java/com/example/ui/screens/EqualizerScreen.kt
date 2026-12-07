package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.SpatialAudio
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.EqPresetEntity
import com.example.playback.AudioEffectManager
import com.example.playback.EqualizerUiState
import kotlin.math.roundToInt

@Composable
fun EqualizerScreen(
    eqState: EqualizerUiState,
    customPresets: List<EqPresetEntity>,
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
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
    BackHandler(onBack = onBack)
    var showSaveDialog by remember { mutableStateOf(false) }
    val bottomPad = if (hasMiniPlayer) 96.dp else 24.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = bottomPad)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("eq_back_btn")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Equalizer & FX", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = if (eqState.isEnabled) {
                        "Active • Zero-Clip Studio EQ"
                    } else {
                        "Bypassed • Pure Original Audio"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (eqState.isEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            TextButton(
                onClick = onResetClean,
                modifier = Modifier.testTag("eq_reset_clean_btn")
            ) {
                Text("Reset")
            }
            Spacer(modifier = Modifier.width(4.dp))
            Switch(
                checked = eqState.isEnabled,
                onCheckedChange = onToggleEnabled,
                modifier = Modifier.testTag("eq_master_switch")
            )
        }

        eqState.hardwareNote?.let { note ->
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Presets Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AudioEffectManager.builtInPresets.keys.forEach { presetName ->
                val selected = eqState.activePresetName == presetName
                FilterChip(
                    selected = selected,
                    onClick = { onSelectBuiltInPreset(presetName) },
                    label = { Text(presetName) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.testTag("eq_preset_$presetName")
                )
            }

            customPresets.forEach { custom ->
                val selected = eqState.activePresetName == custom.name
                FilterChip(
                    selected = selected,
                    onClick = { onSelectCustomPreset(custom) },
                    label = { Text(custom.name) },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Delete preset",
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { onDeleteCustomPreset(custom.id) }
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    )
                )
            }

            FilterChip(
                selected = false,
                onClick = { showSaveDialog = true },
                leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Save Preset") },
                modifier = Modifier.testTag("eq_save_preset_chip")
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Multi-band Visualizer + Vertical Faders Card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 3.dp
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Frequency Bands",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(10.dp))

                // Frequency Curve Preview
                val primaryColor = MaterialTheme.colorScheme.primary
                val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(78.dp)
                ) {
                    val midY = size.height / 2f
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, midY),
                        end = Offset(size.width, midY),
                        strokeWidth = 2f
                    )

                    val levels = eqState.bandLevelsMb
                    if (levels.isNotEmpty()) {
                        val range = (eqState.maxLevelMb - eqState.minLevelMb).coerceAtLeast(1).toFloat()
                        val points = levels.mapIndexed { idx, mb ->
                            val x = if (levels.size == 1) size.width / 2f
                            else (idx.toFloat() / (levels.size - 1)) * size.width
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
                        val fillPath = Path().apply {
                            addPath(linePath)
                            lineTo(points.last().x, size.height)
                            lineTo(points.first().x, size.height)
                            close()
                        }

                        val activeAlpha = if (eqState.isEnabled) 1f else 0.35f
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    primaryColor.copy(alpha = 0.32f * activeAlpha),
                                    Color.Transparent
                                )
                            )
                        )
                        drawPath(
                            path = linePath,
                            color = primaryColor.copy(alpha = activeAlpha),
                            style = Stroke(width = 5f, cap = StrokeCap.Round)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    eqState.bandLevelsMb.forEachIndexed { idx, levelMb ->
                        val freqHz = eqState.bandFrequenciesHz.getOrElse(idx) { 1000 }
                        val freqLabel = when {
                            freqHz >= 1000 && freqHz % 1000 == 0 -> "${freqHz / 1000}kHz"
                            freqHz >= 1000 -> String.format(java.util.Locale.US, "%.1fkHz", freqHz / 1000f)
                            else -> "${freqHz}Hz"
                        }
                        val dbText = String.format(java.util.Locale.US, "%+.1fdB", levelMb / 100f)

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = dbText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (eqState.isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            VerticalEqFader(
                                value = levelMb,
                                minValue = eqState.minLevelMb,
                                maxValue = eqState.maxLevelMb,
                                enabled = eqState.isEnabled,
                                onValueChange = { newMb -> onBandLevelChange(idx, newMb) },
                                modifier = Modifier
                                    .height(172.dp)
                                    .width(44.dp)
                                    .testTag("eq_band_slider_$idx")
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = freqLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Bass Boost & Virtualizer
        EffectControlCard(
            title = "Bass Boost",
            subtitle = "Deep sub-bass punch enhancement",
            icon = Icons.Rounded.GraphicEq,
            strength = eqState.bassBoostStrength,
            enabled = eqState.isEnabled,
            testTag = "bass_boost_slider",
            onStrengthChange = onBassBoostChange
        )

        Spacer(modifier = Modifier.height(12.dp))

        EffectControlCard(
            title = "3D Virtualizer",
            subtitle = "Spatial stereo stage widening",
            icon = Icons.Rounded.SpatialAudio,
            strength = eqState.virtualizerStrength,
            enabled = eqState.isEnabled,
            testTag = "virtualizer_slider",
            onStrengthChange = onVirtualizerChange
        )
    }

    if (showSaveDialog) {
        var presetName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save Custom EQ Preset") },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    placeholder = { Text("e.g., Late Night Bass") },
                    singleLine = true,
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
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun VerticalEqFader(
    value: Int,
    minValue: Int,
    maxValue: Int,
    enabled: Boolean,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeColor = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val thumbInner = MaterialTheme.colorScheme.onPrimary

    val range = (maxValue - minValue).coerceAtLeast(1).toFloat()
    val norm = ((value - minValue) / range).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .pointerInput(minValue, maxValue, enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val frac = 1f - (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                    onValueChange((minValue + frac * range).roundToInt())
                }
            }
            .pointerInput(minValue, maxValue, enabled) {
                if (!enabled) return@pointerInput
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    val frac = 1f - (change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                    onValueChange((minValue + frac * range).roundToInt())
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerX = size.width / 2f
            val padY = 12.dp.toPx()
            val trackHeight = (size.height - padY * 2).coerceAtLeast(1f)
            val trackWidth = 6.dp.toPx()

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(centerX - trackWidth / 2f, padY),
                size = Size(trackWidth, trackHeight),
                cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
            )

            val thumbY = padY + (1f - norm) * trackHeight
            val midY = padY + trackHeight / 2f
            val fillTop = minOf(thumbY, midY)
            val fillHeight = kotlin.math.abs(thumbY - midY)

            drawRoundRect(
                color = activeColor,
                topLeft = Offset(centerX - trackWidth / 2f, fillTop),
                size = Size(trackWidth, fillHeight.coerceAtLeast(2f)),
                cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
            )

            drawCircle(
                color = activeColor,
                radius = 10.dp.toPx(),
                center = Offset(centerX, thumbY)
            )
            drawCircle(
                color = thumbInner,
                radius = 4.dp.toPx(),
                center = Offset(centerX, thumbY)
            )
        }
    }
}

@Composable
private fun EffectControlCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    strength: Int,
    enabled: Boolean,
    testTag: String,
    onStrengthChange: (Int) -> Unit
) {
    val percent = ((strength / 1000f) * 100).roundToInt()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "$percent%",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Slider(
                value = strength.toFloat(),
                onValueChange = { onStrengthChange(it.roundToInt()) },
                valueRange = 0f..1000f,
                enabled = enabled,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(testTag)
            )
        }
    }
}
