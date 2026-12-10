package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.example.data.media.HistoryFormatter
import com.example.data.media.HistoryPagingItem
import com.example.data.media.WeeklyHistorySummary
import com.example.data.model.AudioTrack
import com.example.ui.components.AlbumArtThumb
import com.example.ui.components.LazyListFastScrollerOverlay
import com.example.ui.components.TopBarScrollBorder
import com.example.ui.components.encordeAnimateItem
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseType
import com.example.ui.theme.pressScale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(
    historyItems: LazyPagingItems<HistoryPagingItem>,
    weeklySummary: WeeklyHistorySummary,
    playCountByUri: Map<String, Int> = emptyMap(),
    currentTrackUri: String?,
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
    onPlayTrack: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit,
    onShuffleAll: () -> Unit,
    onClearHistory: () -> Unit
) {
    BackHandler(onBack = onBack)

    val tokens = EncordeThemeTokens
    val haptic = LocalHapticFeedback.current
    val bottomPad = if (hasMiniPlayer) 88.dp else 16.dp
    val listState = rememberLazyListState()
    val isScrolled by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        }
    }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }

    val topCircleBg = if (tokens.isDark) tokens.glass else tokens.surfaceRaised
    val topCircleBorder = if (tokens.isDark) tokens.glassBorder else tokens.outline

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("history_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .pressScale()
                    .testTag("history_back_button")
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

            Text(
                text = "History",
                style = PulseType.title,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            Box {
                IconButton(
                    onClick = { showOverflowMenu = true },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .pressScale()
                        .testTag("history_overflow_button")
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
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "History options",
                            tint = tokens.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false },
                    containerColor = tokens.menuSurface
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Clear history",
                                style = PulseType.body,
                                color = tokens.textPrimary
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                tint = tokens.danger
                            )
                        },
                        onClick = {
                            showOverflowMenu = false
                            showClearDialog = true
                        },
                        modifier = Modifier.testTag("history_clear_menu_item")
                    )
                }
            }
        }

        TopBarScrollBorder(isScrolled = isScrolled)

        val isEmpty = historyItems.itemCount == 0 &&
            historyItems.loadState.refresh !is LoadState.Loading

        if (isEmpty) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomPad),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = tokens.textSecondary,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Songs you play will show up here.",
                        style = PulseType.body,
                        color = tokens.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("history_empty_text")
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onShuffleAll()
                        },
                        modifier = Modifier.testTag("history_shuffle_all_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = null,
                            tint = if (tokens.isDark) tokens.accent else tokens.ink,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Shuffle all songs",
                            style = PulseType.bodyStrong,
                            color = if (tokens.isDark) tokens.accent else tokens.ink
                        )
                    }
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("history_list"),
                    contentPadding = PaddingValues(top = 4.dp, bottom = bottomPad)
                ) {
                    item(key = "history_weekly_summary", contentType = "history_summary") {
                        WeeklySummaryCard(
                            summary = weeklySummary,
                            onPlayTopTrack = { topTrack ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPlayTrack(topTrack)
                            }
                        )
                    }

                    val itemCount = historyItems.itemCount
                    for (index in 0 until itemCount) {
                        when (val peeked = historyItems.peek(index)) {
                            is HistoryPagingItem.Header -> {
                                stickyHeader(
                                    key = "hdr_${peeked.dayKey}",
                                    contentType = "history_day_header"
                                ) {
                                    val loaded = (historyItems[index] as? HistoryPagingItem.Header) ?: peeked
                                    HistoryDayHeaderRow(label = loaded.label)
                                }
                            }

                            is HistoryPagingItem.Event -> {
                                item(
                                    key = "evt_${peeked.row.eventId}",
                                    contentType = "history_event_row"
                                ) {
                                    val loaded = (historyItems[index] as? HistoryPagingItem.Event) ?: peeked
                                    val livePlayCount = playCountByUri[
                                        com.example.data.model.canonicalContentUri(loaded.track.contentUri)
                                    ] ?: loaded.row.playCount ?: 0
                                    HistoryEventRow(
                                        item = loaded,
                                        playCount = livePlayCount,
                                        isCurrentTrack = loaded.track.contentUri == currentTrackUri,
                                        modifier = Modifier.then(encordeAnimateItem()),
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onPlayTrack(loaded.track)
                                        },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onOpenTrackMenu(loaded.track)
                                        }
                                    )
                                }
                            }

                            null -> Unit
                        }
                    }
                }

                val pagingTotal = historyItems.itemCount
                LazyListFastScrollerOverlay(
                    listState = listState,
                    itemCount = pagingTotal + 1,
                    labelForIndex = { rawIdx ->
                        if (rawIdx <= 0) {
                            "Week"
                        } else {
                            val itemIdx = (rawIdx - 1).coerceIn(0, (pagingTotal - 1).coerceAtLeast(0))
                            when (val peeked = if (pagingTotal > 0) historyItems.peek(itemIdx) else null) {
                                is HistoryPagingItem.Header -> peeked.label
                                is HistoryPagingItem.Event -> HistoryFormatter.formatDayHeader(
                                    peeked.row.playedAt,
                                    System.currentTimeMillis()
                                )
                                null -> "History"
                            }
                        }
                    }
                )
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = tokens.menuSurface,
            title = {
                Text(
                    text = "Clear listening history?",
                    style = PulseType.heading,
                    color = tokens.textPrimary
                )
            },
            text = {
                Text(
                    text = "Play counts will reset to 0.",
                    style = PulseType.body,
                    color = tokens.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClearHistory()
                    },
                    modifier = Modifier.testTag("history_confirm_clear_button")
                ) {
                    Text("Clear", style = PulseType.bodyStrong, color = tokens.danger)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearDialog = false },
                    modifier = Modifier.testTag("history_cancel_clear_button")
                ) {
                    Text("Cancel", style = PulseType.bodyStrong, color = tokens.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun WeeklySummaryCard(
    summary: WeeklyHistorySummary,
    onPlayTopTrack: (AudioTrack) -> Unit
) {
    val tokens = EncordeThemeTokens
    val summaryBg = if (tokens.isDark) tokens.glass else tokens.surface
    val summaryBorder = if (tokens.isDark) tokens.glassBorder else tokens.outline
    val summaryText = remember(summary.playCount, summary.totalListenedMs) {
        HistoryFormatter.formatWeeklySummaryText(summary.playCount, summary.totalListenedMs)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(PulseRadius.Card))
            .background(summaryBg)
            .border(1.dp, summaryBorder, RoundedCornerShape(PulseRadius.Card))
            .padding(16.dp)
            .testTag("history_weekly_summary_card"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "This week",
                style = PulseType.caption,
                color = tokens.textSecondary
            )
            Text(
                text = summaryText,
                style = PulseType.bodyStrong,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        val topTrack = summary.topTrack
        if (topTrack != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(PulseRadius.Row))
                    .background(if (tokens.isDark) tokens.surface else tokens.surfaceRaised)
                    .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Row))
                    .clickable { onPlayTopTrack(topTrack) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AlbumArtThumb(
                    albumArtUri = topTrack.albumArtUri,
                    size = 44.dp,
                    cornerRadius = PulseRadius.Thumb,
                    trackUri = topTrack.contentUri,
                    title = topTrack.displayTitle
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Most played this week",
                        style = PulseType.caption,
                        color = tokens.textSecondary,
                        maxLines = 1
                    )
                    Text(
                        text = topTrack.displayTitle,
                        style = PulseType.bodyStrong,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (summary.topSongPlaysThisWeek > 0) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${summary.topSongPlaysThisWeek}×",
                        style = PulseType.tabularCaption,
                        color = if (tokens.isDark) tokens.accent else tokens.ink
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryDayHeaderRow(label: String) {
    val tokens = EncordeThemeTokens
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.canvas)
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .testTag("history_day_header_$label")
    ) {
        Text(
            text = label,
            style = PulseType.label,
            color = tokens.textSecondary,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryEventRow(
    item: HistoryPagingItem.Event,
    playCount: Int,
    isCurrentTrack: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val tokens = EncordeThemeTokens
    val track = item.track
    val rowBg = if (isCurrentTrack) tokens.surface else tokens.transparent
    val playCountCaption = remember(playCount) {
        com.example.data.model.formatPlayCountCaption(playCount)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(PulseRadius.Row))
            .background(rowBg)
            .then(
                if (isCurrentTrack && tokens.isDark) {
                    Modifier.border(1.dp, tokens.glassBorder, RoundedCornerShape(PulseRadius.Row))
                } else {
                    Modifier
                }
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag("history_event_row_${item.row.eventId}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AlbumArtThumb(
            albumArtUri = track.albumArtUri,
            size = 52.dp,
            cornerRadius = PulseRadius.Thumb,
            trackUri = track.contentUri,
            title = track.displayTitle
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.displayTitle,
                style = PulseType.bodyStrong,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = track.displayArtist,
                style = PulseType.caption,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = item.listenedLabel,
                style = PulseType.caption,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = item.timeLabel,
                style = PulseType.tabularCaption,
                color = tokens.textTertiary,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = track.formattedDuration,
                    style = PulseType.tabularCaption,
                    color = tokens.textSecondary,
                    maxLines = 1
                )
                if (playCountCaption != null) {
                    Text(
                        text = playCountCaption,
                        style = PulseType.caption,
                        color = tokens.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
