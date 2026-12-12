package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.data.local.LibraryBackupManager
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagEvent
import com.example.ui.components.PulseSwitch
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSpace
import com.example.ui.theme.PulseType
import kotlinx.coroutines.delay

@Composable
fun DiagnosticsScreen(
    onBack: () -> Unit,
    speedOptimizationsEnabled: Boolean = true,
    onSpeedOptimizationsChange: (Boolean) -> Unit = {},
    onRestoreLibraryBackup: (() -> Unit)? = null
) {
    BackHandler(onBack = onBack)
    val tokens = EncordeThemeTokens
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val events by AppDiagnosticsLog.events.collectAsStateWithLifecycle()
    var copiedFeedback by remember { mutableStateOf(false) }
    var showRestoreBackupConfirm by remember { mutableStateOf(false) }
    val hasV10Backup = remember { LibraryBackupManager.hasBackup(context) }
    val backupSummary = remember(hasV10Backup) {
        if (!hasV10Backup) {
            null
        } else {
            val counts = LibraryBackupManager.readBackupCounts(context)
            if (counts != null) {
                val songs = counts["songs"] ?: 0L
                val playlists = counts["playlists"] ?: 0L
                val favs = counts["favorite_tracks"] ?: 0L
                val plays = counts["play_events"] ?: 0L
                "$songs songs · $favs favorites · $playlists playlists · $plays plays"
            } else {
                "Pre-upgrade v10 backup available"
            }
        }
    }

    LaunchedEffect(Unit) {
        AppDiagnosticsLog.loadFromCacheIfNeeded()
    }
    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1800L)
            copiedFeedback = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("diagnostics_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("diagnostics_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = tokens.textPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Diagnostics",
                    style = PulseType.heading,
                    color = tokens.textPrimary
                )
                Text(
                    text = "v${BuildConfig.VERSION_NAME} · built ${BuildConfig.BUILD_TIME}",
                    style = PulseType.tabularCaption,
                    color = tokens.textSecondary
                )
            }
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(AppDiagnosticsLog.formatAllForCopy()))
                    copiedFeedback = true
                },
                modifier = Modifier.testTag("diagnostics_copy_all_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy all diagnostics",
                    tint = tokens.accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (copiedFeedback) "Copied" else "Copy all",
                    style = PulseType.label,
                    color = tokens.accent
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PulseSpace.Screen, vertical = 4.dp)
                .clip(RoundedCornerShape(PulseRadius.Row))
                .background(tokens.surface)
                .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Row))
                .clickable { onSpeedOptimizationsChange(!speedOptimizationsEnabled) }
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("diagnostics_speed_optimizations_row"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Speed optimizations",
                    style = PulseType.bodyStrong,
                    color = tokens.textPrimary
                )
                Text(
                    text = "Cache yt-dlp extractor data, reuse info JSON, and chunk HTTP downloads",
                    style = PulseType.caption,
                    color = tokens.textSecondary
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            PulseSwitch(
                checked = speedOptimizationsEnabled,
                onCheckedChange = onSpeedOptimizationsChange,
                modifier = Modifier.testTag("switch_speed_optimizations")
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PulseSpace.Screen, vertical = 4.dp)
                .clip(RoundedCornerShape(PulseRadius.Row))
                .background(tokens.surface)
                .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Row))
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("diagnostics_restore_v10_backup_row"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Restore library backup (v10)",
                    style = PulseType.bodyStrong,
                    color = tokens.textPrimary
                )
                Text(
                    text = backupSummary ?: "No v10 backup saved on this device",
                    style = PulseType.caption,
                    color = tokens.textSecondary
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            OutlinedButton(
                onClick = { showRestoreBackupConfirm = true },
                enabled = hasV10Backup || onRestoreLibraryBackup != null,
                modifier = Modifier.testTag("diagnostics_restore_v10_backup_button")
            ) {
                Text(
                    text = "Restore",
                    style = PulseType.label,
                    color = if (hasV10Backup || onRestoreLibraryBackup != null) tokens.accent else tokens.textSecondary
                )
            }
        }

        if (events.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(PulseSpace.Screen),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No diagnostic events yet.",
                    style = PulseType.body,
                    color = tokens.textSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("diagnostics_list"),
                contentPadding = PaddingValues(horizontal = PulseSpace.Screen, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = events,
                    key = { it.id }
                ) { event ->
                    DiagnosticEventRow(event = event)
                }
            }
        }
    }

    if (showRestoreBackupConfirm) {
        AlertDialog(
            onDismissRequest = { showRestoreBackupConfirm = false },
            containerColor = tokens.menuSurface,
            title = {
                Text(
                    text = "Restore library backup (v10)?",
                    style = PulseType.heading,
                    color = tokens.textPrimary
                )
            },
            text = {
                Text(
                    text = "This closes the database, restores your saved v10 library backup, and restarts Encorde.",
                    style = PulseType.body,
                    color = tokens.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRestoreBackupConfirm = false
                        if (onRestoreLibraryBackup != null) {
                            onRestoreLibraryBackup()
                        } else {
                            LibraryBackupManager.restoreV10Backup(context)
                        }
                    },
                    modifier = Modifier.testTag("diagnostics_restore_v10_confirm_button")
                ) {
                    Text(
                        text = "Restore",
                        style = PulseType.label,
                        color = tokens.accent
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showRestoreBackupConfirm = false },
                    modifier = Modifier.testTag("diagnostics_restore_v10_cancel_button")
                ) {
                    Text(
                        text = "Cancel",
                        style = PulseType.label,
                        color = tokens.textSecondary
                    )
                }
            }
        )
    }
}

@Composable
private fun DiagnosticEventRow(event: DiagEvent) {
    val tokens = EncordeThemeTokens
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PulseRadius.Row))
            .background(tokens.surface)
            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Row))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = event.category.name,
                style = PulseType.caption,
                color = tokens.accent
            )
            Text(
                text = DiagEvent.formatTime(event.timestampMs),
                style = PulseType.tabularCaption,
                color = tokens.textSecondary
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = event.message,
            style = PulseType.caption,
            color = tokens.textPrimary
        )
    }
}
