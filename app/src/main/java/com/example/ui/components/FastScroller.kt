package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.data.local.SortField
import com.example.data.local.TabSortOrder
import com.example.data.model.AlbumGroup
import com.example.data.model.AudioTrack
import com.example.data.model.FolderGroup
import com.example.data.model.PlaylistWithTracks
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.PulseType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private const val FAST_SCROLLER_MIN_ITEMS = 50
private const val FAST_SCROLLER_HIDE_DELAY_MS = 1200L

@Composable
fun LazyListFastScrollerOverlay(
    listState: LazyListState,
    itemCount: Int,
    labelForIndex: (Int) -> String,
    modifier: Modifier = Modifier
) {
    if (itemCount <= FAST_SCROLLER_MIN_ITEMS) return

    val firstVisibleIndex by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex }
    }
    val visibleCount by remember(listState) {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.size }
    }
    val totalCount by remember(listState, itemCount) {
        derivedStateOf { listState.layoutInfo.totalItemsCount.coerceAtLeast(itemCount) }
    }
    val scope = rememberCoroutineScope()

    FastScrollerCore(
        isScrollInProgress = listState.isScrollInProgress,
        firstVisibleIndex = firstVisibleIndex,
        visibleCount = visibleCount,
        totalCount = totalCount,
        itemCount = itemCount,
        labelForIndex = labelForIndex,
        onScrollToItem = { targetIdx ->
            scope.launch {
                listState.scrollToItem(targetIdx.coerceIn(0, (itemCount - 1).coerceAtLeast(0)))
            }
        },
        modifier = modifier
    )
}

@Composable
fun LazyGridFastScrollerOverlay(
    gridState: LazyGridState,
    itemCount: Int,
    labelForIndex: (Int) -> String,
    modifier: Modifier = Modifier
) {
    if (itemCount <= FAST_SCROLLER_MIN_ITEMS) return

    val firstVisibleIndex by remember(gridState) {
        derivedStateOf { gridState.firstVisibleItemIndex }
    }
    val visibleCount by remember(gridState) {
        derivedStateOf { gridState.layoutInfo.visibleItemsInfo.size }
    }
    val totalCount by remember(gridState, itemCount) {
        derivedStateOf { gridState.layoutInfo.totalItemsCount.coerceAtLeast(itemCount) }
    }
    val scope = rememberCoroutineScope()

    FastScrollerCore(
        isScrollInProgress = gridState.isScrollInProgress,
        firstVisibleIndex = firstVisibleIndex,
        visibleCount = visibleCount,
        totalCount = totalCount,
        itemCount = itemCount,
        labelForIndex = labelForIndex,
        onScrollToItem = { targetIdx ->
            scope.launch {
                gridState.scrollToItem(targetIdx.coerceIn(0, (itemCount - 1).coerceAtLeast(0)))
            }
        },
        modifier = modifier
    )
}

@Composable
private fun FastScrollerCore(
    isScrollInProgress: Boolean,
    firstVisibleIndex: Int,
    visibleCount: Int,
    totalCount: Int,
    itemCount: Int,
    labelForIndex: (Int) -> String,
    onScrollToItem: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    var isDragging by remember { mutableStateOf(false) }
    var isThumbVisible by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var activeIndex by remember { mutableIntStateOf(0) }
    var lastHapticLabel by remember { mutableStateOf("") }

    val latestLabelForIndex by rememberUpdatedState(labelForIndex)
    val latestOnScrollToItem by rememberUpdatedState(onScrollToItem)

    LaunchedEffect(isScrollInProgress, isDragging) {
        if (isScrollInProgress || isDragging) {
            isThumbVisible = true
        } else if (isThumbVisible) {
            delay(FAST_SCROLLER_HIDE_DELAY_MS)
            isThumbVisible = false
        }
    }

    val thumbAlpha by animateFloatAsState(
        targetValue = if (isThumbVisible || isDragging) 1f else 0f,
        animationSpec = if (reducedMotion) {
            tween(durationMillis = 0)
        } else {
            tween(durationMillis = if (isThumbVisible || isDragging) 120 else 220)
        },
        label = "fast_scroller_alpha"
    )

    val maxFirstIndex = (totalCount - visibleCount.coerceAtLeast(1)).coerceAtLeast(1)
    val scrollFraction = (firstVisibleIndex.toFloat() / maxFirstIndex.toFloat()).coerceIn(0f, 1f)
    val displayFraction = if (isDragging) dragFraction else scrollFraction

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(vertical = 8.dp)
            .testTag("fast_scroller_container")
    ) {
        val trackHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val thumbHeightDp = 44.dp
        val thumbHeightPx = with(density) { thumbHeightDp.toPx() }
        val bubbleHeightPx = with(density) { 48.dp.toPx() }
        val availableSlidePx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
        val thumbTopPx = (displayFraction * availableSlidePx).roundToInt()

        // Bubble next to thumb while dragging (48dp height, 48dp min width)
        if (isDragging) {
            val activeLabel = remember(activeIndex, latestLabelForIndex) {
                latestLabelForIndex(activeIndex).ifBlank { "#" }
            }
            val bubbleY = (thumbTopPx - ((bubbleHeightPx - thumbHeightPx) / 2f))
                .roundToInt()
                .coerceIn(0, (trackHeightPx - bubbleHeightPx).roundToInt().coerceAtLeast(0))
            val bubbleBg = if (tokens.isDark) tokens.menuSurface else tokens.ink
            val bubbleTextColor = if (tokens.isDark) tokens.textPrimary else tokens.onInk
            val bubbleBorder = if (tokens.isDark) tokens.glassBorder else tokens.ink

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 36.dp)
                    .offset { IntOffset(0, bubbleY) }
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(bubbleBg)
                    .border(1.dp, bubbleBorder, RoundedCornerShape(24.dp))
                    .padding(horizontal = 12.dp)
                    .testTag("fast_scroller_bubble"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = activeLabel,
                    style = if (activeLabel.length <= 2) PulseType.heading else PulseType.label,
                    color = bubbleTextColor,
                    maxLines = 1
                )
            }
        }

        // Interactive right-edge touch strip with 4dp visual thumb
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxHeight()
                .width(28.dp)
                .graphicsLayer { alpha = thumbAlpha }
                .pointerInput(itemCount, trackHeightPx, availableSlidePx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        isDragging = true
                        val initialFrac = ((down.position.y - thumbHeightPx * 0.5f) / availableSlidePx)
                            .coerceIn(0f, 1f)
                        dragFraction = initialFrac
                        val firstTarget = (initialFrac * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
                        activeIndex = firstTarget
                        val initialLabel = latestLabelForIndex(firstTarget)
                        lastHapticLabel = initialLabel
                        latestOnScrollToItem(firstTarget)

                        verticalDrag(down.id) { change ->
                            change.consume()
                            val y = (change.position.y - thumbHeightPx * 0.5f)
                            val frac = (y / availableSlidePx).coerceIn(0f, 1f)
                            dragFraction = frac
                            val target = (frac * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
                            if (target != activeIndex) {
                                activeIndex = target
                                latestOnScrollToItem(target)
                            }
                            val nextLabel = latestLabelForIndex(target)
                            if (nextLabel != lastHapticLabel && change.positionChange().y != 0f) {
                                lastHapticLabel = nextLabel
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                        isDragging = false
                    }
                }
                .testTag("fast_scroller_track"),
            contentAlignment = Alignment.TopEnd
        ) {
            val thumbColor = if (isDragging) {
                if (tokens.isDark) tokens.accent else tokens.ink
            } else {
                if (tokens.isDark) tokens.textSecondary.copy(alpha = 0.72f) else tokens.ink.copy(alpha = 0.55f)
            }
            Box(
                modifier = Modifier
                    .padding(end = 4.dp)
                    .offset { IntOffset(0, thumbTopPx) }
                    .width(4.dp)
                    .height(thumbHeightDp)
                    .clip(CircleShape)
                    .background(thumbColor)
                    .testTag("fast_scroller_thumb")
            )
        }
    }
}

fun fastScrollInitial(value: String): String {
    val first = value.trim().firstOrNull { it.isLetterOrDigit() } ?: return "#"
    return if (first.isLetter()) first.uppercaseChar().toString() else "#"
}

fun fastScrollMonthYear(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return "#"
    return SimpleDateFormat("MMM ''yy", Locale.US).format(Date(epochSeconds * 1000L))
}

fun fastScrollTrackKey(track: AudioTrack, sortOrder: TabSortOrder): String = when (sortOrder.field) {
    SortField.TITLE -> fastScrollInitial(track.title)
    SortField.ARTIST -> fastScrollInitial(track.artist)
    SortField.ALBUM -> fastScrollInitial(track.album)
    SortField.DATE_ADDED -> fastScrollMonthYear(track.dateAddedSec)
    SortField.DURATION -> formatDuration(track.durationMs)
}

fun fastScrollAlbumKey(album: AlbumGroup, sortOrder: TabSortOrder): String = when (sortOrder.field) {
    SortField.TITLE, SortField.ALBUM -> fastScrollInitial(album.name)
    SortField.ARTIST -> fastScrollInitial(album.artist)
    SortField.DATE_ADDED -> fastScrollMonthYear(album.tracks.maxOfOrNull { it.dateAddedSec } ?: 0L)
    SortField.DURATION -> formatDuration(album.tracks.sumOf { it.durationMs })
}

fun fastScrollFolderKey(folder: FolderGroup, sortOrder: TabSortOrder): String = when (sortOrder.field) {
    SortField.TITLE -> fastScrollInitial(folder.folderName)
    SortField.ARTIST -> fastScrollInitial(folder.tracks.firstOrNull()?.artist ?: folder.folderName)
    SortField.ALBUM -> fastScrollInitial(folder.tracks.firstOrNull()?.album ?: folder.folderName)
    SortField.DATE_ADDED -> fastScrollMonthYear(folder.tracks.maxOfOrNull { it.dateAddedSec } ?: 0L)
    SortField.DURATION -> formatDuration(folder.tracks.sumOf { it.durationMs })
}

fun fastScrollPlaylistKey(playlist: PlaylistWithTracks, sortOrder: TabSortOrder): String = when (sortOrder.field) {
    SortField.TITLE -> fastScrollInitial(playlist.name)
    SortField.ARTIST -> fastScrollInitial(playlist.tracks.firstOrNull()?.artist ?: playlist.name)
    SortField.ALBUM -> fastScrollInitial(playlist.tracks.firstOrNull()?.album ?: playlist.name)
    SortField.DATE_ADDED -> fastScrollMonthYear(playlist.createdAt / 1000L)
    SortField.DURATION -> formatDuration(playlist.tracks.sumOf { it.durationMs })
}
