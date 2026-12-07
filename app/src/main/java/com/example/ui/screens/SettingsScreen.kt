package com.example.ui.screens

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.PlayerPreferences
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseSpace
import com.example.ui.theme.PulseThemeTokens
import com.example.ui.theme.PulseType
import com.example.ui.theme.pressScale

@Composable
fun SettingsScreen(
    preferences: PlayerPreferences,
    discoveredFolders: List<String>,
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
    onCrossfadeChange: (Int) -> Unit,
    onEvenOutVolumeChange: (Boolean) -> Unit,
    onHideShortAudioChange: (Boolean) -> Unit,
    onAddExcludedFolder: (String) -> Unit,
    onRemoveExcludedFolder: (String) -> Unit,
    onRescanLibrary: () -> Unit
) {
    BackHandler(onBack = onBack)
    val tokens = PulseThemeTokens
    val haptic = LocalHapticFeedback.current
    var showExcludedDialog by remember { mutableStateOf(false) }

    val bottomClearance = if (hasMiniPlayer) 96.dp else 24.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.canvas)
    ) {
        if (tokens.isDark) {
            PulseSignatureGlowBackdrop()
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onBack()
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .pressScale()
                        .testTag("settings_back_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (tokens.isDark) tokens.glass else tokens.surfaceRaised)
                            .border(1.dp, if (tokens.isDark) tokens.glassBorder else tokens.outline, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = tokens.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Settings",
                    style = PulseType.title,
                    color = tokens.textPrimary
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = PulseSpace.Screen, end = PulseSpace.Screen, top = 8.dp, bottom = bottomClearance),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // Section 1: Playback
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Playback",
                        style = PulseType.heading,
                        color = tokens.textPrimary,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(PulseRadius.Card))
                            .background(tokens.surface)
                            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Crossfade (Off, 2s, 4s, 6s, 8s)
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column {
                                Text(
                                    text = "Crossfade",
                                    style = PulseType.bodyStrong,
                                    color = tokens.textPrimary
                                )
                                Text(
                                    text = "Blend transitions seamlessly except on the same album",
                                    style = PulseType.caption,
                                    color = tokens.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                        CrossfadeSelector(
                            selectedSeconds = preferences.crossfadeSeconds,
                            onSelect = { sec ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onCrossfadeChange(sec)
                            }
                        )
                    }

                    HorizontalDivider(color = tokens.outline)

                    // Even out volume (ReplayGain <= 0 dB)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onEvenOutVolumeChange(!preferences.evenOutVolume)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Even out volume",
                                style = PulseType.bodyStrong,
                                color = tokens.textPrimary
                            )
                            Text(
                                text = "Balance track loudness with ReplayGain tags",
                                style = PulseType.caption,
                                color = tokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        PulseSwitch(
                            checked = preferences.evenOutVolume,
                            onCheckedChange = { checked ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onEvenOutVolumeChange(checked)
                            },
                            modifier = Modifier.testTag("switch_even_out_volume")
                        )
                    }
                }
            }

            // Section 2: Library
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Library",
                    style = PulseType.heading,
                    color = tokens.textPrimary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(PulseRadius.Card))
                        .background(tokens.surface)
                        .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Hide short audio (< 30s)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onHideShortAudioChange(!preferences.hideShortAudio)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Hide short audio",
                                style = PulseType.bodyStrong,
                                color = tokens.textPrimary
                            )
                            Text(
                                text = "Hide clips under 30 seconds from Songs",
                                style = PulseType.caption,
                                color = tokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        PulseSwitch(
                            checked = preferences.hideShortAudio,
                            onCheckedChange = { checked ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onHideShortAudioChange(checked)
                            },
                            modifier = Modifier.testTag("switch_hide_short_audio")
                        )
                    }

                    HorizontalDivider(color = tokens.outline)

                    // Excluded folders
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(PulseRadius.ListRow))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showExcludedDialog = true
                            }
                            .padding(vertical = 2.dp)
                            .testTag("settings_excluded_folders_row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Excluded folders",
                                style = PulseType.bodyStrong,
                                color = tokens.textPrimary
                            )
                            val count = preferences.excludedFolders.size
                            Text(
                                text = if (count == 0) {
                                    "Choose folders ignored on rescan"
                                } else {
                                    "$count ${if (count == 1) "folder" else "folders"} excluded on rescan"
                                },
                                style = PulseType.caption,
                                color = tokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Icon(
                            imageVector = Icons.Rounded.FolderOff,
                            contentDescription = "Manage excluded folders",
                            tint = tokens.accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
        }
    }

    if (showExcludedDialog) {
        ExcludedFoldersDialog(
            excludedFolders = preferences.excludedFolders,
            discoveredFolders = discoveredFolders,
            onDismiss = { showExcludedDialog = false },
            onAddFolder = onAddExcludedFolder,
            onRemoveFolder = onRemoveExcludedFolder,
            onRescan = {
                showExcludedDialog = false
                onRescanLibrary()
            }
        )
    }
}

@Composable
private fun CrossfadeSelector(
    selectedSeconds: Int,
    onSelect: (Int) -> Unit
) {
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val options = listOf(0, 2, 4, 6, 8)
    val selectedIdx = options.indexOf(selectedSeconds).coerceAtLeast(0)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(PulseRadius.Field))
            .background(tokens.surfaceRaised)
            .padding(4.dp)
    ) {
        val segWidth = maxWidth / options.size.toFloat()
        val thumbOffset by animateDpAsState(
            targetValue = segWidth * selectedIdx,
            animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else MotionTokens.springSpec(),
            label = "crossfade_thumb"
        )

        Box(
            modifier = Modifier
                .width(segWidth)
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = with(density) { thumbOffset.toPx() }
                }
                .clip(RoundedCornerShape(PulseRadius.Badge))
                .background(tokens.accent)
        )

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEach { sec ->
                val active = sec == selectedSeconds
                val labelColor by animateColorAsState(
                    targetValue = if (active) tokens.onAccent else tokens.textSecondary,
                    animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                    label = "crossfade_label"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(PulseRadius.Chip))
                        .clickable { onSelect(sec) }
                        .testTag("crossfade_${sec}s"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (sec == 0) "Off" else "${sec}s",
                        style = PulseType.label,
                        color = labelColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Custom PulseSwitch: thumb slides with MotionTokens.springSpec(),
 * track color crossfades to accent with MotionTokens.Fast (180ms).
 */
@Composable
fun PulseSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current

    val trackColor by animateColorAsState(
        targetValue = if (checked) tokens.accent else tokens.surfaceRaised,
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "pulse_switch_track"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) tokens.accent else tokens.outline,
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "pulse_switch_border"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 0.dp,
        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else MotionTokens.springSpec(),
        label = "pulse_switch_thumb"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(50.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(trackColor)
                .border(1.dp, borderColor, RoundedCornerShape(14.dp))
                .padding(3.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer {
                        translationX = with(density) { thumbOffset.toPx() }
                    }
                    .clip(CircleShape)
                    .background(if (checked) tokens.onAccent else tokens.textSecondary)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExcludedFoldersDialog(
    excludedFolders: Set<String>,
    discoveredFolders: List<String>,
    onDismiss: () -> Unit,
    onAddFolder: (String) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onRescan: () -> Unit
) {
    val tokens = PulseThemeTokens
    var folderInput by remember { mutableStateOf("") }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            val extracted = extractReadableFolderFromTreeUri(treeUri)
            if (extracted.isNotBlank()) {
                onAddFolder(extracted)
            }
        }
    }

    val suggestions = remember(discoveredFolders, excludedFolders) {
        discoveredFolders.filter { cand ->
            excludedFolders.none { it.equals(cand, ignoreCase = true) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.menuSurface,
        title = {
            Text(
                text = "Excluded folders",
                style = PulseType.heading,
                color = tokens.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Folders added here are skipped on the next rescan.",
                    style = PulseType.body,
                    color = tokens.textSecondary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = folderInput,
                        onValueChange = { folderInput = it },
                        placeholder = { Text("Folder name or path", color = tokens.textSecondary) },
                        singleLine = true,
                        shape = RoundedCornerShape(PulseRadius.Field),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            val clean = folderInput.trim()
                            if (clean.isNotEmpty()) {
                                onAddFolder(clean)
                                folderInput = ""
                            }
                        },
                        enabled = folderInput.isNotBlank(),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(PulseRadius.Field))
                            .background(tokens.accent.copy(alpha = 0.14f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add folder",
                            tint = tokens.accent
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .pressScale()
                        .clip(RoundedCornerShape(PulseRadius.Field))
                        .background(tokens.surface)
                        .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Field))
                        .clickable { folderPickerLauncher.launch(null) }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = tokens.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Pick folder from device",
                        style = PulseType.label,
                        color = tokens.textPrimary
                    )
                }

                if (excludedFolders.isNotEmpty()) {
                    Text(
                        text = "Ignored on rescan",
                        style = PulseType.label,
                        color = tokens.textSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        excludedFolders.sortedBy { it.lowercase() }.forEach { folder ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(PulseRadius.Chip))
                                    .background(tokens.danger.copy(alpha = 0.14f))
                                    .clickable { onRemoveFolder(folder) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = folder,
                                    style = PulseType.caption,
                                    color = tokens.textPrimary,
                                    maxLines = 1
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove $folder",
                                    tint = tokens.danger,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }

                if (suggestions.isNotEmpty()) {
                    Text(
                        text = "Device folders",
                        style = PulseType.label,
                        color = tokens.textSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        suggestions.take(12).forEach { cand ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(PulseRadius.Chip))
                                    .background(tokens.surface)
                                    .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Chip))
                                    .clickable { onAddFolder(cand) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = tokens.accent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = cand,
                                    style = PulseType.caption,
                                    color = tokens.textPrimary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = onRescan,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.accent,
                        contentColor = tokens.onAccent
                    ),
                    shape = RoundedCornerShape(PulseRadius.Button),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .pressScale()
                        .testTag("excluded_rescan_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Rescan library", style = PulseType.bodyStrong)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", style = PulseType.label, color = tokens.accent)
            }
        }
    )
}

private fun extractReadableFolderFromTreeUri(uri: Uri): String {
    val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        ?: uri.lastPathSegment.orEmpty()
    val cleaned = docId.substringAfter(':', docId).trim('/')
    return cleaned.ifBlank { docId }
}
