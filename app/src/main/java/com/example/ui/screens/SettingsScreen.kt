package com.example.ui.screens

import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.local.BeatVisualsMode
import com.example.data.local.HiddenTrackEntity
import com.example.data.local.PlayerPreferences
import com.example.data.media.MessagingAudioFilter
import com.example.downloader.BuiltInDownloadEngine
import com.example.downloader.DownloadEngineChoice
import com.example.downloader.YtDlpUpdateCoordinator
import com.example.ui.brand.EncordeWordmark
import com.example.ui.components.PulseSwitch
import com.example.ui.components.TopBarScrollBorder
import com.example.ui.components.encordeAnimateItem
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseSpace
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.PulseType
import com.example.ui.theme.pressScale

@Composable
fun SettingsScreen(
    preferences: PlayerPreferences,
    discoveredFolders: List<String>,
    hiddenTracks: List<HiddenTrackEntity> = emptyList(),
    hasMiniPlayer: Boolean,
    isEngineUpdating: Boolean = false,
    engineUpdateMessage: String? = null,
    onBack: () -> Unit,
    onCrossfadeChange: (Int) -> Unit,
    onEvenOutVolumeChange: (Boolean) -> Unit,
    onBeatVisualsModeChange: (BeatVisualsMode) -> Unit = {},
    onHideShortAudioChange: (Boolean) -> Unit,
    onHideMessagingAudioChange: (Boolean) -> Unit = {},
    onShowDuplicatesOnceChange: (Boolean) -> Unit = {},
    onAddExcludedFolder: (String) -> Unit,
    onRemoveExcludedFolder: (String) -> Unit,
    onRestoreDefaultExcludedFolders: () -> Unit = {},
    onRestoreHiddenTrack: (String) -> Unit = {},
    onRestoreAllHiddenTracks: () -> Unit = {},
    onOpenRecentlyDeleted: () -> Unit = {},
    onRescanLibrary: () -> Unit,
    onUpdateEngineNow: () -> Unit = {},
    onAutoUpdateEngineChange: (Boolean) -> Unit = {},
    onDownloadEngineChoiceChange: (DownloadEngineChoice) -> Unit = {},
    engineCacheMessage: String? = null,
    onClearEngineCache: () -> Unit = {},
    onSpeedOptimizationsChange: (Boolean) -> Unit = {}
) {
    BackHandler(onBack = onBack)
    val tokens = EncordeThemeTokens
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val haptic = LocalHapticFeedback.current
    val scrollState = rememberScrollState()
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }
    var showExcludedDialog by remember { mutableStateOf(false) }
    var showHiddenSongsDialog by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var versionTapCount by remember { mutableStateOf(0) }
    var lastVersionTapMs by remember { mutableStateOf(0L) }

    if (showDiagnostics) {
        DiagnosticsScreen(
            onBack = { showDiagnostics = false },
            speedOptimizationsEnabled = preferences.speedOptimizations,
            onSpeedOptimizationsChange = onSpeedOptimizationsChange
        )
        return
    }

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

            TopBarScrollBorder(isScrolled = isScrolled)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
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

                    HorizontalDivider(color = tokens.outline)

                    // Beat visuals (Off / Subtle / Full)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column {
                            Text(
                                text = "Beat visuals",
                                style = PulseType.bodyStrong,
                                color = tokens.textPrimary
                            )
                            Text(
                                text = "Frequency halo, encore rings, and splash particles",
                                style = PulseType.caption,
                                color = tokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        BeatVisualsSelector(
                            selectedMode = preferences.beatVisualsMode,
                            onSelect = { mode ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onBeatVisualsModeChange(mode)
                            }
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
                    // Show duplicates once (Section 10)
                    SettingsLibraryRow(
                        title = "Show duplicates once",
                        description = "Group identical and duplicate copies under the highest-quality file",
                        rowTestTag = "settings_show_duplicates_row",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onShowDuplicatesOnceChange(!preferences.showDuplicatesOnce)
                        },
                        trailing = {
                            PulseSwitch(
                                checked = preferences.showDuplicatesOnce,
                                onCheckedChange = { checked ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onShowDuplicatesOnceChange(checked)
                                },
                                modifier = Modifier.testTag("switch_show_duplicates_once")
                            )
                        }
                    )

                    HorizontalDivider(color = tokens.outline)

                    // Hide short audio (< 30s)
                    SettingsLibraryRow(
                        title = "Hide short audio",
                        description = "Hide clips under 30 seconds from Songs",
                        rowTestTag = "settings_hide_short_audio_row",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onHideShortAudioChange(!preferences.hideShortAudio)
                        },
                        trailing = {
                            PulseSwitch(
                                checked = preferences.hideShortAudio,
                                onCheckedChange = { checked ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onHideShortAudioChange(checked)
                                },
                                modifier = Modifier.testTag("switch_hide_short_audio")
                            )
                        }
                    )

                    HorizontalDivider(color = tokens.outline)

                    // Hide audio from messaging apps
                    SettingsLibraryRow(
                        title = "Hide audio from messaging apps",
                        description = "Hide WhatsApp, Telegram, voice notes, and system sounds",
                        rowTestTag = "settings_hide_messaging_audio_row",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onHideMessagingAudioChange(!preferences.hideMessagingAudio)
                        },
                        trailing = {
                            PulseSwitch(
                                checked = preferences.hideMessagingAudio,
                                onCheckedChange = { checked ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onHideMessagingAudioChange(checked)
                                },
                                modifier = Modifier.testTag("switch_hide_messaging_audio")
                            )
                        }
                    )

                    HorizontalDivider(color = tokens.outline)

                    // Excluded folders
                    val excludedCount = preferences.excludedFolders.size
                    SettingsLibraryRow(
                        title = "Excluded folders",
                        description = if (excludedCount == 0) {
                            "Choose folders ignored on rescan"
                        } else {
                            "$excludedCount ${if (excludedCount == 1) "folder" else "folders"} excluded on rescan"
                        },
                        rowTestTag = "settings_excluded_folders_row",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showExcludedDialog = true
                        },
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.FolderOff,
                                contentDescription = "Manage excluded folders",
                                tint = tokens.accent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    )

                    HorizontalDivider(color = tokens.outline)

                    // Hidden songs (Section 10a)
                    val hiddenCount = hiddenTracks.size
                    SettingsLibraryRow(
                        title = "Hidden songs",
                        description = if (hiddenCount == 0) {
                            "No songs hidden from library"
                        } else {
                            "$hiddenCount ${if (hiddenCount == 1) "song" else "songs"} hidden · Tap to restore"
                        },
                        rowTestTag = "settings_hidden_songs_row",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showHiddenSongsDialog = true
                        },
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = "Manage hidden songs",
                                tint = tokens.accent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    )

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        HorizontalDivider(color = tokens.outline)

                        // Recently deleted (API 30+ MediaStore Trash)
                        SettingsLibraryRow(
                            title = "Recently deleted",
                            description = "Restore or permanently delete trashed songs",
                            rowTestTag = "settings_recently_deleted_row",
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenRecentlyDeleted()
                            },
                            trailing = {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Open recently deleted",
                                    tint = tokens.accent,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        )
                    }
                }
            }

            // Section 3: Downloads
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Downloads",
                    style = PulseType.heading,
                    color = tokens.textPrimary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                val displayYtDlpVersion = remember(preferences.ytDlpVersion) {
                    preferences.ytDlpVersion.trim().ifBlank {
                        BuiltInDownloadEngine.currentYtDlpVersion(context)
                    }
                }
                val relativeCheckTime = remember(preferences.ytDlpUpdateTimeMs) {
                    YtDlpUpdateCoordinator.formatRelativeCheckTime(preferences.ytDlpUpdateTimeMs)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(PulseRadius.Card))
                        .background(tokens.surface)
                        .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                        .padding(16.dp)
                        .testTag("settings_downloads_card"),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_engine_version_row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Download engine: yt-dlp $displayYtDlpVersion, checked $relativeCheckTime",
                                style = PulseType.bodyStrong,
                                color = tokens.textPrimary,
                                modifier = Modifier.testTag("settings_engine_status_text")
                            )
                            Text(
                                text = engineUpdateMessage ?: "STABLE channel · keeps built-in extraction current",
                                style = PulseType.caption,
                                color = if (engineUpdateMessage != null) tokens.accent else tokens.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("settings_update_engine_result")
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        OutlinedButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onUpdateEngineNow()
                            },
                            enabled = !isEngineUpdating,
                            border = androidx.compose.foundation.BorderStroke(1.dp, tokens.outline),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = tokens.surfaceRaised,
                                contentColor = tokens.textPrimary
                            ),
                            shape = RoundedCornerShape(PulseRadius.Button),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_update_engine_btn")
                        ) {
                            if (isEngineUpdating) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .testTag("settings_update_engine_spinner"),
                                    strokeWidth = 2.dp,
                                    color = tokens.accent
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = if (isEngineUpdating) "Updating" else "Update now",
                                style = PulseType.label,
                                maxLines = 1
                            )
                        }
                    }

                    HorizontalDivider(color = tokens.outline)

                    SettingsLibraryRow(
                        title = "Update engine automatically",
                        description = "Check for STABLE yt-dlp updates daily on network connection when idle",
                        rowTestTag = "settings_auto_update_engine_row",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onAutoUpdateEngineChange(!preferences.autoUpdateEngine)
                        },
                        trailing = {
                            PulseSwitch(
                                checked = preferences.autoUpdateEngine,
                                onCheckedChange = { checked ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onAutoUpdateEngineChange(checked)
                                },
                                modifier = Modifier.testTag("switch_auto_update_engine")
                            )
                        }
                    )

                    HorizontalDivider(color = tokens.outline)

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column {
                            Text(
                                text = "Downloader mode",
                                style = PulseType.bodyStrong,
                                color = tokens.textPrimary
                            )
                            Text(
                                text = "Shared with the Downloads screen for pasted and shared links",
                                style = PulseType.caption,
                                color = tokens.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SettingsDownloadEngineSelector(
                            selectedChoice = preferences.downloadEngineChoice,
                            onSelect = { choice ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onDownloadEngineChoiceChange(choice)
                            }
                        )
                    }

                    HorizontalDivider(color = tokens.outline)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_clear_engine_cache_row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Engine cache",
                                style = PulseType.bodyStrong,
                                color = tokens.textPrimary
                            )
                            Text(
                                text = engineCacheMessage ?: "Cached extractor and player data",
                                style = PulseType.caption,
                                color = if (engineCacheMessage != null) tokens.accent else tokens.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("settings_clear_engine_cache_result")
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        OutlinedButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onClearEngineCache()
                            },
                            border = androidx.compose.foundation.BorderStroke(1.dp, tokens.outline),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = tokens.surfaceRaised,
                                contentColor = tokens.textPrimary
                            ),
                            shape = RoundedCornerShape(PulseRadius.Button),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_clear_engine_cache_btn")
                        ) {
                            Text(
                                text = "Clear engine cache",
                                style = PulseType.label,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Section 4: About
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "About",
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
                        .padding(16.dp)
                        .testTag("settings_about_card"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        EncordeWordmark(height = 24.dp)
                    }
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} · built ${BuildConfig.BUILD_TIME}",
                        style = PulseType.tabularCaption,
                        color = tokens.textSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(PulseRadius.Chip))
                            .clickable(role = Role.Button) {
                                val now = android.os.SystemClock.elapsedRealtime()
                                val nextCount = if (now - lastVersionTapMs <= 2_500L) versionTapCount + 1 else 1
                                lastVersionTapMs = now
                                if (nextCount >= 5) {
                                    versionTapCount = 0
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showDiagnostics = true
                                } else {
                                    versionTapCount = nextCount
                                }
                            }
                            .padding(vertical = 4.dp)
                            .testTag("settings_about_version")
                    )
                    Text(
                        text = "Every chord played well earns an encore.",
                        style = PulseType.body,
                        color = tokens.textSecondary
                    )

                    HorizontalDivider(
                        color = tokens.outline,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_about_credits"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Credits",
                            style = PulseType.bodyStrong,
                            color = tokens.textPrimary
                        )
                        OPEN_SOURCE_CREDITS.forEach { credit ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(PulseRadius.Field))
                                    .background(tokens.surfaceRaised)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        runCatching { uriHandler.openUri(credit.url) }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("credit_link_${credit.id}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${credit.name} (${credit.license})",
                                        style = PulseType.label,
                                        color = tokens.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = credit.url,
                                        style = PulseType.caption,
                                        color = tokens.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = "Open ${credit.name} project page",
                                    tint = tokens.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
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
            onRestoreDefaults = onRestoreDefaultExcludedFolders,
            onRescan = {
                showExcludedDialog = false
                onRescanLibrary()
            }
        )
    }

    if (showHiddenSongsDialog) {
        HiddenSongsDialog(
            hiddenTracks = hiddenTracks,
            onDismiss = { showHiddenSongsDialog = false },
            onRestoreTrack = onRestoreHiddenTrack,
            onRestoreAll = {
                onRestoreAllHiddenTracks()
                showHiddenSongsDialog = false
            }
        )
    }
}

@Composable
private fun HiddenSongsDialog(
    hiddenTracks: List<HiddenTrackEntity>,
    onDismiss: () -> Unit,
    onRestoreTrack: (String) -> Unit,
    onRestoreAll: () -> Unit
) {
    val tokens = EncordeThemeTokens
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.menuSurface,
        title = {
            Text(
                text = "Hidden songs",
                style = PulseType.heading,
                color = tokens.textPrimary
            )
        },
        text = {
            if (hiddenTracks.isEmpty()) {
                Text(
                    text = "Songs you remove from your library stay on your device and appear here so you can restore them anytime.",
                    style = PulseType.body,
                    color = tokens.textSecondary
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = hiddenTracks,
                        key = { it.trackUri },
                        contentType = { "hidden_song_row" }
                    ) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(encordeAnimateItem())
                                .clip(RoundedCornerShape(PulseRadius.Row))
                                .background(tokens.surfaceRaised)
                                .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Row))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = PulseType.bodyStrong,
                                    color = tokens.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.artist,
                                    style = PulseType.caption,
                                    color = tokens.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            TextButton(
                                onClick = { onRestoreTrack(item.trackUri) },
                                modifier = Modifier.testTag("restore_hidden_${item.trackUri.hashCode()}")
                            ) {
                                Text("Restore", style = PulseType.label, color = tokens.accent)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (hiddenTracks.isNotEmpty()) {
                TextButton(
                    onClick = onRestoreAll,
                    modifier = Modifier.testTag("restore_all_hidden_button")
                ) {
                    Text("Restore all", style = PulseType.label, color = tokens.accent)
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Done", style = PulseType.label, color = tokens.accent)
                }
            }
        },
        dismissButton = if (hiddenTracks.isNotEmpty()) {
            {
                TextButton(onClick = onDismiss) {
                    Text("Close", style = PulseType.label, color = tokens.textSecondary)
                }
            }
        } else null
    )
}

@Composable
private fun CrossfadeSelector(
    selectedSeconds: Int,
    onSelect: (Int) -> Unit
) {
    val tokens = EncordeThemeTokens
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

@Composable
private fun BeatVisualsSelector(
    selectedMode: BeatVisualsMode,
    onSelect: (BeatVisualsMode) -> Unit
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val options = BeatVisualsMode.entries
    val selectedIdx = options.indexOf(selectedMode).coerceAtLeast(0)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(PulseRadius.Field))
            .background(tokens.surfaceRaised)
            .padding(4.dp)
            .testTag("settings_beat_visuals_selector")
    ) {
        val segWidth = maxWidth / options.size.toFloat()
        val thumbOffset by animateDpAsState(
            targetValue = segWidth * selectedIdx,
            animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else MotionTokens.springSpec(),
            label = "beat_visuals_thumb"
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
            options.forEach { mode ->
                val active = mode == selectedMode
                val labelColor by animateColorAsState(
                    targetValue = if (active) tokens.onAccent else tokens.textSecondary,
                    animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                    label = "beat_visuals_label"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(PulseRadius.Chip))
                        .clickable(role = Role.RadioButton) { onSelect(mode) }
                        .testTag("beat_visuals_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = mode.label,
                        style = PulseType.label,
                        color = labelColor,
                        maxLines = 1
                    )
                }
            }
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
    onRestoreDefaults: () -> Unit,
    onRescan: () -> Unit
) {
    val tokens = EncordeThemeTokens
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
                    val hasMissingDefault = remember(excludedFolders) {
                        MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS.any { def ->
                            excludedFolders.none { it.equals(def, ignoreCase = true) }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Ignored on rescan",
                            style = PulseType.label,
                            color = tokens.textSecondary
                        )
                        if (hasMissingDefault) {
                            TextButton(
                                onClick = onRestoreDefaults,
                                modifier = Modifier.testTag("excluded_restore_defaults")
                            ) {
                                Text("Restore defaults", style = PulseType.caption, color = tokens.accent)
                            }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        excludedFolders.sortedBy { it.lowercase() }.forEach { folder ->
                            val isDefault = MessagingAudioFilter.isDefaultExcludedFolder(folder)
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(PulseRadius.Chip))
                                    .background(if (isDefault) tokens.surface else tokens.danger.copy(alpha = 0.14f))
                                    .then(
                                        if (isDefault) {
                                            Modifier.border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Chip))
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable { onRemoveFolder(folder) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("excluded_folder_chip_${folder.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = folder,
                                    style = PulseType.caption,
                                    color = tokens.textPrimary,
                                    maxLines = 1
                                )
                                if (isDefault) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(PulseRadius.Badge))
                                            .background(tokens.accent.copy(alpha = 0.14f))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "Default",
                                            style = PulseType.caption,
                                            color = if (tokens.isDark) tokens.accent else tokens.ink,
                                            maxLines = 1
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove $folder",
                                    tint = if (isDefault) tokens.textSecondary else tokens.danger,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                } else {
                    TextButton(
                        onClick = onRestoreDefaults,
                        modifier = Modifier.testTag("excluded_restore_defaults")
                    ) {
                        Text("Restore default excluded folders", style = PulseType.label, color = tokens.accent)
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

@Composable
private fun SettingsLibraryRow(
    title: String,
    description: String,
    rowTestTag: String? = null,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit
) {
    val tokens = EncordeThemeTokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .let { mod -> if (rowTestTag != null) mod.testTag(rowTestTag) else mod },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = PulseType.bodyStrong,
                color = tokens.textPrimary
            )
            Text(
                text = description,
                style = PulseType.caption,
                color = tokens.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        trailing()
    }
}

private fun extractReadableFolderFromTreeUri(uri: Uri): String {
    val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        ?: uri.lastPathSegment.orEmpty()
    val cleaned = docId.substringAfter(':', docId).trim('/')
    return cleaned.ifBlank { docId }
}

private data class OpenSourceCredit(
    val id: String,
    val name: String,
    val license: String,
    val url: String
)

private val OPEN_SOURCE_CREDITS = listOf(
    OpenSourceCredit(
        id = "yt_dlp",
        name = "yt-dlp",
        license = "Unlicense",
        url = "https://github.com/yt-dlp/yt-dlp"
    ),
    OpenSourceCredit(
        id = "youtubedl_android",
        name = "youtubedl-android",
        license = "GPL-3.0",
        url = "https://github.com/yausername/youtubedl-android"
    ),
    OpenSourceCredit(
        id = "ffmpeg",
        name = "FFmpeg",
        license = "LGPL/GPL",
        url = "https://ffmpeg.org/"
    ),
    OpenSourceCredit(
        id = "python",
        name = "Python",
        license = "PSF",
        url = "https://www.python.org/"
    ),
    OpenSourceCredit(
        id = "quickjs",
        name = "QuickJS",
        license = "MIT",
        url = "https://bellard.org/quickjs/"
    )
)

@Composable
private fun SettingsDownloadEngineSelector(
    selectedChoice: DownloadEngineChoice,
    onSelect: (DownloadEngineChoice) -> Unit
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val options = DownloadEngineChoice.entries
    val selectedIdx = options.indexOf(selectedChoice).coerceAtLeast(0)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(PulseRadius.Field))
            .background(tokens.surfaceRaised)
            .padding(4.dp)
            .testTag("settings_download_engine_segmented")
    ) {
        val segWidth = maxWidth / options.size.toFloat()
        val thumbOffset by animateDpAsState(
            targetValue = segWidth * selectedIdx,
            animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else MotionTokens.springSpec(),
            label = "download_engine_thumb"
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
            options.forEach { option ->
                val active = option == selectedChoice
                val labelColor by animateColorAsState(
                    targetValue = if (active) tokens.onAccent else tokens.textSecondary,
                    animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                    label = "download_engine_label"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(PulseRadius.Chip))
                        .clickable(role = Role.RadioButton) { onSelect(option) }
                        .testTag("settings_engine_choice_${option.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = option.label,
                        style = PulseType.label,
                        color = labelColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

