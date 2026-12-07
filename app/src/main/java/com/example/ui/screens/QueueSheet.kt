package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import com.example.data.model.AudioTrack
import com.example.playback.PlayerUiState
import com.example.ui.components.AlbumArtThumb
import com.example.ui.nowplaying.MiniRibbonIndicator
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseThemeTokens
import com.example.ui.theme.PulseType
import kotlin.math.abs

/**
 * 4.3 Queue Sheet:
 * - Bottom sheet up to 85% height, surface color, radius 24 on top, drag handle
 * - Sections: "Now playing" (one row with 3-bar equalizer in accentAlt) and "Up next"
 * - Drag handle on right to reorder (lifted row scales 1.02 + surfaceRaised bg, others slide with spring)
 * - Swipe row left to remove it (Undo snackbar)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueBottomSheet(
    playerState: PlayerUiState,
    onDismiss: () -> Unit,
    onSelectIndex: (Int) -> Unit,
    onMoveItem: (fromIndex: Int, toIndex: Int) -> Unit,
    onRemoveIndex: (Int) -> Unit
) {
    val tokens = PulseThemeTokens
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val rowHeightPx = remember(density) { with(density) { 64.dp.toPx() } }

    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragAccumY by remember { mutableFloatStateOf(0f) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.sheetBase,
        shape = RoundedCornerShape(topStart = PulseRadius.SheetTop, topEnd = PulseRadius.SheetTop),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(if (tokens.isDark) tokens.glassBorder else tokens.outlineStrong)
            )
        }
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (tokens.isDark) {
                PulseSignatureGlowBackdrop(alpha = 0.55f, modifier = Modifier.matchParentSize())
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.85f)
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Queue",
                        style = PulseType.title,
                        color = tokens.textPrimary
                    )
                    Text(
                        text = "${playerState.queue.size} ${if (playerState.queue.size == 1) "song" else "songs"}",
                        style = PulseType.body,
                        color = tokens.textSecondary
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                val currentTrack = playerState.currentTrack
                if (currentTrack != null) {
                    Text(
                        text = "Now playing",
                        style = PulseType.label,
                        color = tokens.textSecondary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(PulseRadius.Row))
                            .background(tokens.surface)
                            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Row))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AlbumArtThumb(
                            albumArtUri = currentTrack.albumArtUri,
                            size = 44.dp,
                            cornerRadius = PulseRadius.Thumb,
                            trackUri = currentTrack.contentUri,
                            title = currentTrack.title
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentTrack.title,
                                style = PulseType.bodyStrong,
                                color = if (tokens.isDark) tokens.textPrimary else tokens.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = currentTrack.artist,
                                style = PulseType.caption,
                                color = tokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        MiniRibbonIndicator(isPlaying = playerState.isPlaying)
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        color = tokens.outline
                    )
                }

            Text(
                text = "Up next",
                style = MaterialTheme.typography.labelLarge,
                color = tokens.textSecondary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            val upNextItems = remember(playerState.queue, playerState.currentIndex) {
                if (playerState.currentIndex in playerState.queue.indices) {
                    playerState.queue.mapIndexed { idx, track -> idx to track }
                        .filter { it.first > playerState.currentIndex }
                } else {
                    playerState.queue.mapIndexed { idx, track -> idx to track }
                }
            }

            if (upNextItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No upcoming songs in queue.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("queue_up_next_list"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(
                        items = upNextItems,
                        key = { _, pair -> "${pair.first}_${pair.second.contentUri}" }
                    ) { _, (queueIdx, item) ->
                        val isLifted = draggingIndex == queueIdx
                        val liftedScale by animateFloatAsState(
                            targetValue = if (isLifted) 1.02f else 1f,
                            animationSpec = MotionTokens.springSpec(),
                            label = "queue_lift_scale"
                        )
                        val rowBg by animateColorAsState(
                            targetValue = if (isLifted) tokens.surfaceRaised else tokens.transparent,
                            animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                            label = "queue_row_bg"
                        )
                        var swipeLeftX by remember(queueIdx, item.contentUri) { mutableFloatStateOf(0f) }
                        val animSwipeX by animateFloatAsState(
                            targetValue = swipeLeftX,
                            animationSpec = MotionTokens.springSpec(),
                            label = "queue_swipe_x"
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem(
                                    placementSpec = MotionTokens.springSpec()
                                )
                                .zIndex(if (isLifted) 2f else 0f)
                        ) {
                            // Swipe-left delete reveal background
                            if (animSwipeX < -8f) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .clip(RoundedCornerShape(PulseRadius.ListRow))
                                        .background(tokens.danger.copy(alpha = 0.16f))
                                        .padding(end = 16.dp),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remove from queue",
                                        tint = tokens.danger
                                    )
                                }
                            }

                            QueueUpNextRow(
                                track = item,
                                backgroundColor = rowBg,
                                onTap = {
                                    onSelectIndex(queueIdx)
                                    onDismiss()
                                },
                                onDragStart = {
                                    draggingIndex = queueIdx
                                    dragAccumY = 0f
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDragDeltaY = { dy ->
                                    if (draggingIndex >= 0) {
                                        dragAccumY += dy
                                        val stepThreshold = rowHeightPx * 0.72f
                                        if (dragAccumY > stepThreshold && draggingIndex < playerState.queue.lastIndex) {
                                            val nextIdx = draggingIndex + 1
                                            onMoveItem(draggingIndex, nextIdx)
                                            draggingIndex = nextIdx
                                            dragAccumY -= stepThreshold
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        } else if (dragAccumY < -stepThreshold && draggingIndex > playerState.currentIndex + 1) {
                                            val prevIdx = draggingIndex - 1
                                            onMoveItem(draggingIndex, prevIdx)
                                            draggingIndex = prevIdx
                                            dragAccumY += stepThreshold
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                },
                                onDragEnd = {
                                    draggingIndex = -1
                                    dragAccumY = 0f
                                },
                                modifier = Modifier
                                    .graphicsLayer {
                                        scaleX = liftedScale
                                        scaleY = liftedScale
                                        translationY = if (isLifted) dragAccumY * 0.35f else 0f
                                        translationX = animSwipeX
                                    }
                                    .pointerInput(queueIdx, item.contentUri) {
                                        detectHorizontalDragGestures(
                                            onHorizontalDrag = { change, amount ->
                                                if (draggingIndex == -1 && (amount < 0f || swipeLeftX < 0f)) {
                                                    change.consume()
                                                    swipeLeftX = (swipeLeftX + amount).coerceIn(-180f, 0f)
                                                }
                                            },
                                            onDragEnd = {
                                                if (abs(swipeLeftX) > 96f) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onRemoveIndex(queueIdx)
                                                }
                                                swipeLeftX = 0f
                                            },
                                            onDragCancel = { swipeLeftX = 0f }
                                        )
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

@Composable
private fun QueueUpNextRow(
    track: AudioTrack,
    backgroundColor: Color,
    onTap: () -> Unit,
    onDragStart: () -> Unit,
    onDragDeltaY: (Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = PulseThemeTokens
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PulseRadius.ListRow))
            .background(backgroundColor)
            .clickable(onClick = onTap)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AlbumArtThumb(
            albumArtUri = track.albumArtUri,
            size = 42.dp,
            cornerRadius = PulseRadius.MiniPlayerArt,
            trackUri = track.contentUri,
            title = track.title
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .pointerInput(track.contentUri) {
                    detectDragGestures(
                        onDragStart = { onDragStart() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            onDragDeltaY(dragAmount.y)
                        },
                        onDragEnd = { onDragEnd() },
                        onDragCancel = { onDragEnd() }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.DragHandle,
                contentDescription = "Drag to reorder",
                tint = tokens.textSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
