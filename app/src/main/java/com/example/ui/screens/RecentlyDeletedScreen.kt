package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.media.TrashedSong
import com.example.ui.components.TopBarScrollBorder
import com.example.ui.components.encordeAnimateItem
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseSpace
import com.example.ui.theme.PulseType
import com.example.ui.theme.pressScale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecentlyDeletedScreen(
    trashedSongs: List<TrashedSong>,
    isLoading: Boolean,
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRestoreSongs: (List<String>) -> Unit,
    onPermanentDeleteSongs: (List<String>) -> Unit
) {
    var selectedUris by remember { mutableStateOf(emptySet<String>()) }
    var pendingPermanentDeleteUris by remember { mutableStateOf<List<String>>(emptyList()) }
    var isEmptyingAll by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onRefresh()
    }

    LaunchedEffect(trashedSongs) {
        val valid = trashedSongs.mapTo(HashSet()) { it.contentUri }
        selectedUris = selectedUris.intersect(valid)
    }

    val selectionMode = selectedUris.isNotEmpty()
    BackHandler {
        if (selectionMode) {
            selectedUris = emptySet()
        } else {
            onBack()
        }
    }

    val tokens = EncordeThemeTokens
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val isScrolled by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        }
    }
    val bottomClearance = if (hasMiniPlayer) 96.dp else 24.dp
    val topCircleBg = if (tokens.isDark) tokens.glass else tokens.surfaceRaised
    val topCircleBorder = if (tokens.isDark) tokens.glassBorder else tokens.outline

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.canvas)
            .testTag("recently_deleted_screen")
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
            if (selectionMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("trash_selection_bar"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { selectedUris = emptySet() },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("trash_selection_close")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear selection",
                            tint = tokens.textPrimary
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${selectedUris.size} selected",
                        style = PulseType.heading,
                        color = tokens.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            val uris = selectedUris.toList()
                            selectedUris = emptySet()
                            onRestoreSongs(uris)
                        },
                        modifier = Modifier.testTag("trash_batch_restore")
                    ) {
                        Text("Restore", style = PulseType.bodyStrong, color = tokens.accent)
                    }
                    IconButton(
                        onClick = {
                            isEmptyingAll = false
                            pendingPermanentDeleteUris = selectedUris.toList()
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("trash_batch_delete")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteForever,
                            contentDescription = "Delete permanently",
                            tint = tokens.danger
                        )
                    }
                }
            } else {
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
                            .testTag("recently_deleted_back_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(topCircleBg)
                                .border(1.dp, topCircleBorder, CircleShape),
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Recently deleted",
                            style = PulseType.title,
                            color = tokens.textPrimary
                        )
                        Text(
                            text = "${trashedSongs.size} ${if (trashedSongs.size == 1) "song" else "songs"} in trash",
                            style = PulseType.caption,
                            color = tokens.textSecondary
                        )
                    }
                    if (trashedSongs.isNotEmpty()) {
                        var headerOverflow by remember { mutableStateOf(false) }
                        Box {
                            IconButton(
                                onClick = { headerOverflow = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("recently_deleted_overflow_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Trash actions",
                                    tint = tokens.textPrimary
                                )
                            }
                            DropdownMenu(
                                expanded = headerOverflow,
                                onDismissRequest = { headerOverflow = false },
                                containerColor = tokens.menuSurface
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text("Select all", style = PulseType.body, color = tokens.textPrimary)
                                    },
                                    onClick = {
                                        headerOverflow = false
                                        selectedUris = trashedSongs.mapTo(HashSet()) { it.contentUri }
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text("Empty Recently deleted", style = PulseType.body, color = tokens.danger)
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteForever,
                                            contentDescription = null,
                                            tint = tokens.danger
                                        )
                                    },
                                    onClick = {
                                        headerOverflow = false
                                        isEmptyingAll = true
                                        pendingPermanentDeleteUris = trashedSongs.map { it.contentUri }
                                    },
                                    modifier = Modifier.testTag("empty_recently_deleted_menu_item")
                                )
                            }
                        }
                    }
                }
            }

            TopBarScrollBorder(isScrolled = isScrolled)

            if (trashedSongs.isEmpty() && !isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 32.dp, vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = tokens.textSecondary,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No recently deleted songs",
                            style = PulseType.heading,
                            color = tokens.textPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Songs you delete appear here until removed from device trash.",
                            style = PulseType.body,
                            color = tokens.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("recently_deleted_list"),
                    contentPadding = PaddingValues(
                        start = PulseSpace.Screen,
                        end = PulseSpace.Screen,
                        top = 12.dp,
                        bottom = bottomClearance
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = trashedSongs,
                        key = { it.contentUri },
                        contentType = { "trashed_song_row" }
                    ) { song ->
                        val isSelected = song.contentUri in selectedUris
                        val rowBg by animateColorAsState(
                            targetValue = if (isSelected) tokens.accent.copy(alpha = 0.14f) else tokens.surface,
                            animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                            label = "trash_row_bg"
                        )
                        var itemMenuExpanded by remember { mutableStateOf(false) }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(encordeAnimateItem())
                                .clip(RoundedCornerShape(PulseRadius.Card))
                                .background(rowBg)
                                .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                                .combinedClickable(
                                    onClick = {
                                        if (selectionMode) {
                                            selectedUris = if (isSelected) {
                                                selectedUris - song.contentUri
                                            } else {
                                                selectedUris + song.contentUri
                                            }
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        selectedUris = selectedUris + song.contentUri
                                    }
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("trashed_song_row_${song.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selectionMode) {
                                Icon(
                                    imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = if (isSelected) "Selected" else "Not selected",
                                    tint = if (isSelected) tokens.accent else tokens.textSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(PulseRadius.Thumb))
                                        .background(tokens.surfaceRaised),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = tokens.textSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = song.title,
                                    style = PulseType.bodyStrong,
                                    color = tokens.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = song.artist,
                                        style = PulseType.caption,
                                        color = tokens.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Text(
                                        text = song.expiresLabel,
                                        style = PulseType.caption,
                                        color = tokens.textSecondary,
                                        maxLines = 1
                                    )
                                }
                            }

                            if (!selectionMode) {
                                TextButton(
                                    onClick = { onRestoreSongs(listOf(song.contentUri)) },
                                    modifier = Modifier.testTag("restore_trashed_${song.id}")
                                ) {
                                    Text("Restore", style = PulseType.label, color = tokens.accent)
                                }
                                Box {
                                    IconButton(
                                        onClick = { itemMenuExpanded = true },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("trashed_menu_${song.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = "Song actions",
                                            tint = tokens.textSecondary
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = itemMenuExpanded,
                                        onDismissRequest = { itemMenuExpanded = false },
                                        containerColor = tokens.menuSurface
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text("Restore", style = PulseType.body, color = tokens.textPrimary)
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.RestoreFromTrash,
                                                    contentDescription = null,
                                                    tint = tokens.accent
                                                )
                                            },
                                            onClick = {
                                                itemMenuExpanded = false
                                                onRestoreSongs(listOf(song.contentUri))
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text("Delete permanently", style = PulseType.body, color = tokens.danger)
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteForever,
                                                    contentDescription = null,
                                                    tint = tokens.danger
                                                )
                                            },
                                            onClick = {
                                                itemMenuExpanded = false
                                                isEmptyingAll = false
                                                pendingPermanentDeleteUris = listOf(song.contentUri)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (pendingPermanentDeleteUris.isNotEmpty()) {
        val targets = pendingPermanentDeleteUris
        val count = targets.size
        val emptying = isEmptyingAll
        AlertDialog(
            onDismissRequest = {
                pendingPermanentDeleteUris = emptyList()
                isEmptyingAll = false
            },
            containerColor = tokens.menuSurface,
            title = {
                Text(
                    text = when {
                        emptying -> "Empty Recently deleted?"
                        count == 1 -> "Delete permanently?"
                        else -> "Delete $count songs permanently?"
                    },
                    style = PulseType.heading,
                    color = tokens.textPrimary
                )
            },
            text = {
                Text(
                    text = if (emptying) {
                        "All $count ${if (count == 1) "song" else "songs"} in Recently deleted will be permanently removed from your device and cannot be recovered."
                    } else {
                        "These audio files will be permanently removed from your device and cannot be recovered."
                    },
                    style = PulseType.body,
                    color = tokens.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingPermanentDeleteUris = emptyList()
                        isEmptyingAll = false
                        selectedUris = emptySet()
                        onPermanentDeleteSongs(targets)
                    },
                    modifier = Modifier.testTag("confirm_permanent_delete_button")
                ) {
                    Text(
                        text = if (emptying) "Empty trash" else "Delete permanently",
                        style = PulseType.bodyStrong,
                        color = tokens.danger
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingPermanentDeleteUris = emptyList()
                        isEmptyingAll = false
                    },
                    modifier = Modifier.testTag("cancel_permanent_delete_button")
                ) {
                    Text("Cancel", style = PulseType.bodyStrong, color = tokens.textSecondary)
                }
            }
        )
    }
}
