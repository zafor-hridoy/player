package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.data.local.SortDirection
import com.example.data.local.SortField
import com.example.data.local.TabSortOrder
import com.example.data.model.AlbumGroup
import com.example.data.model.AudioTrack
import com.example.data.model.AutoPlaylist
import com.example.data.model.AutoPlaylistKind
import com.example.data.model.FolderGroup
import com.example.data.model.PlaylistWithTracks
import com.example.ui.LibraryUiState
import com.example.ui.components.AlbumArtThumb
import com.example.ui.components.CreatePlaylistDialog
import com.example.ui.components.GeneratedTitleCover
import com.example.ui.components.LazyGridFastScrollerOverlay
import com.example.ui.components.LazyListFastScrollerOverlay
import com.example.ui.components.PulseBadgeChip
import com.example.ui.components.SkeletonTrackRow
import com.example.ui.components.TopBarScrollBorder
import com.example.ui.components.TrackListItem
import com.example.ui.components.encordeAnimateItem
import com.example.ui.components.encordeGridAnimateItem
import com.example.ui.components.fastScrollAlbumKey
import com.example.ui.components.fastScrollFolderKey
import com.example.ui.components.fastScrollInitial
import com.example.ui.components.fastScrollPlaylistKey
import com.example.ui.components.fastScrollTrackKey
import com.example.ui.components.formatDuration
import com.example.ui.components.rememberIsAppForeground
import com.example.ui.nowplaying.MiniRibbonIndicator
import com.example.ui.sortTracks
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSpace
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.PulseType
import com.example.ui.theme.TabularTimeStyle
import com.example.ui.theme.pressScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun SongsTabContent(
    libraryState: LibraryUiState,
    sortOrder: TabSortOrder,
    onChangeSort: (SortField, SortDirection) -> Unit,
    currentTrackUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    isSearchActive: Boolean,
    selectionMode: Boolean = false,
    selectedTrackUris: Set<String> = emptySet(),
    onLongPressTrack: (AudioTrack) -> Unit = {},
    onToggleSelectTrack: (AudioTrack) -> Unit = {},
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onPlayAll: (List<AudioTrack>) -> Unit,
    onShuffleAll: (List<AudioTrack>) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit,
    onGrantPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onImportFiles: () -> Unit,
    onOpenDownloader: () -> Unit,
    listState: LazyListState = rememberLazyListState()
) {
    val tokens = EncordeThemeTokens
    val haptic = LocalHapticFeedback.current
    val bottomPad = if (hasMiniPlayer) 88.dp else 16.dp

    // Section 12: Skeleton rows shown for max 300ms
    var showSkeletonWindow by remember { mutableStateOf(true) }
    LaunchedEffect(libraryState.isScanning) {
        if (libraryState.isScanning && libraryState.allTracks.isEmpty()) {
            showSkeletonWindow = true
            delay(300L)
            showSkeletonWindow = false
        } else {
            showSkeletonWindow = false
        }
    }

    if (!libraryState.hasAudioPermission) {
        PermissionScreen(
            phase = PermissionScreenPhase.PROMPT,
            discoveredSongCount = libraryState.scanProgressCount,
            onAllowOrRetryClick = onGrantPermission,
            onOpenSettingsClick = onOpenSettings
        )
        return
    }

    // Skeleton loading state (max 300ms per Section 12)
    if (libraryState.isScanning && libraryState.allTracks.isEmpty() && showSkeletonWindow) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 12.dp, bottom = bottomPad)
        ) {
            items(
                count = 8,
                key = { idx -> "skeleton_$idx" },
                contentType = { "skeleton_row" }
            ) {
                SkeletonTrackRow()
            }
        }
        return
    }

    if (libraryState.filteredTracks.isEmpty()) {
        EmptyLibraryState(
            title = if (libraryState.searchQuery.isNotBlank()) "No matching songs" else "No songs yet",
            subtitle = if (libraryState.searchQuery.isNotBlank()) {
                "Try a different song title, artist, or folder."
            } else {
                "Import MP3s from your device or download one from a link."
            },
            onOpenDownloader = onOpenDownloader,
            onImportFiles = onImportFiles
        )
        return
    }

    val hasHeaderActionCard = !isSearchActive && !selectionMode
    val headerOffset = if (hasHeaderActionCard) 1 else 0
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("songs_list"),
            contentPadding = PaddingValues(top = 12.dp, bottom = bottomPad)
        ) {
            if (hasHeaderActionCard) {
                item(key = "songs_header_actions", contentType = "songs_header_card") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = PulseSpace.Screen, vertical = 4.dp)
                            .clip(RoundedCornerShape(PulseRadius.Card))
                            .background(tokens.surface)
                            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${libraryState.filteredTracks.size} offline songs",
                                    style = PulseType.heading,
                                    color = tokens.textPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${libraryState.albums.size} albums  •  ${libraryState.folders.size} folders",
                                    style = PulseType.caption,
                                    color = tokens.textSecondary
                                )
                            }
                            SortMenuButton(
                                currentSort = sortOrder,
                                onSelectSort = onChangeSort,
                                testTag = "songs_sort_button"
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            IconButton(
                                onClick = onOpenDownloader,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .pressScale()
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
                                        imageVector = Icons.Rounded.CloudDownload,
                                        contentDescription = "Download songs",
                                        tint = tokens.accent,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        PlayAndShuffleRow(
                            onPlayAll = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPlayAll(libraryState.filteredTracks)
                            },
                            onShuffle = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onShuffleAll(libraryState.filteredTracks)
                            },
                            playTestTag = "play_all_button",
                            shuffleTestTag = "shuffle_all_button"
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            itemsIndexed(
                items = libraryState.filteredTracks,
                key = { _, track -> track.contentUri },
                contentType = { _, _ -> "track_row" }
            ) { idx, track ->
                val isSelected = track.contentUri in selectedTrackUris
                val rowPlayCount = libraryState.playCountByUri[
                    com.example.data.model.canonicalContentUri(track.contentUri)
                ] ?: libraryState.playCountByUri[track.contentUri] ?: 0
                TrackListItem(
                    track = track,
                    trackNumber = idx + 1,
                    isCurrentTrack = track.contentUri == currentTrackUri,
                    isPlaying = isPlaying,
                    playCount = rowPlayCount,
                    selectionMode = selectionMode,
                    isSelected = isSelected,
                    onClick = {
                        if (selectionMode) {
                            onToggleSelectTrack(track)
                        } else {
                            onPlayTrack(track, libraryState.filteredTracks, "Songs")
                        }
                    },
                    onToggleFavorite = { onToggleFavorite(track) },
                    onOpenMenu = { onOpenTrackMenu(track) },
                    onLongClick = { onLongPressTrack(track) },
                    modifier = Modifier.then(encordeAnimateItem())
                )
            }
        }

        if (libraryState.filteredTracks.size > 50) {
            LazyListFastScrollerOverlay(
                listState = listState,
                itemCount = libraryState.filteredTracks.size + headerOffset,
                labelForIndex = { rawIdx ->
                    val trackIdx = (rawIdx - headerOffset).coerceIn(0, (libraryState.filteredTracks.size - 1).coerceAtLeast(0))
                    libraryState.filteredTracks.getOrNull(trackIdx)?.let { fastScrollTrackKey(it, sortOrder) } ?: "#"
                }
            )
        }
    }
}

@Composable
fun PlaylistsTabContent(
    playlists: List<PlaylistWithTracks>,
    autoPlaylists: List<AutoPlaylist>,
    playCountByUri: Map<String, Int> = emptyMap(),
    mostPlayedCountByUri: Map<String, Int> = emptyMap(),
    sortOrder: TabSortOrder,
    onChangeSort: (SortField, SortDirection) -> Unit,
    requestedPlaylistId: Long? = null,
    onClearRequestedPlaylist: () -> Unit = {},
    requestedAutoPlaylistKind: AutoPlaylistKind? = null,
    onClearRequestedAutoPlaylist: () -> Unit = {},
    currentTrackUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onRemoveTrackFromPlaylist: (Long, String) -> Unit,
    onReorderPlaylistTracks: (Long, List<String>) -> Unit,
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onPlayAllTracks: (List<AudioTrack>, String) -> Unit,
    onShuffleTracks: (List<AudioTrack>, String) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack, String?, (() -> Unit)?) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    scrollToTopTrigger: Int = 0
) {
    val tokens = EncordeThemeTokens
    val haptic = LocalHapticFeedback.current
    var selectedPlaylistId by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedAutoKind by rememberSaveable { mutableStateOf<AutoPlaylistKind?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renamingPlaylist by remember { mutableStateOf<PlaylistWithTracks?>(null) }
    val bottomPad = if (hasMiniPlayer) 88.dp else 16.dp

    LaunchedEffect(requestedPlaylistId) {
        if (requestedPlaylistId != null) {
            selectedAutoKind = null
            selectedPlaylistId = requestedPlaylistId
            onClearRequestedPlaylist()
        }
    }

    LaunchedEffect(requestedAutoPlaylistKind) {
        if (requestedAutoPlaylistKind != null) {
            selectedPlaylistId = null
            selectedAutoKind = requestedAutoPlaylistKind
            onClearRequestedAutoPlaylist()
        }
    }

    val activePlaylist = playlists.firstOrNull { it.id == selectedPlaylistId }
    if (activePlaylist != null) {
        BackHandler { selectedPlaylistId = null }
        val totalDurationMs = remember(activePlaylist.tracks) {
            activePlaylist.tracks.sumOf { it.durationMs }
        }
        UserPlaylistDetailView(
            playlist = activePlaylist,
            totalDurationMs = totalDurationMs,
            playCountByUri = playCountByUri,
            currentTrackUri = currentTrackUri,
            isPlaying = isPlaying,
            bottomPad = bottomPad,
            scrollToTopTrigger = scrollToTopTrigger,
            onBack = { selectedPlaylistId = null },
            onPlayTrack = onPlayTrack,
            onPlayAllTracks = onPlayAllTracks,
            onShuffleTracks = onShuffleTracks,
            onReorderTracks = { orderedUris ->
                onReorderPlaylistTracks(activePlaylist.id, orderedUris)
            },
            onToggleFavorite = onToggleFavorite,
            onOpenTrackMenu = { track ->
                onOpenTrackMenu(
                    track,
                    "Remove from playlist",
                    { onRemoveTrackFromPlaylist(activePlaylist.id, track.contentUri) }
                )
            }
        )
        return
    }

    val activeAuto = autoPlaylists.firstOrNull { it.kind == selectedAutoKind }
    if (activeAuto != null) {
        BackHandler { selectedAutoKind = null }
        val totalMs = remember(activeAuto.tracks) { activeAuto.tracks.sumOf { it.durationMs } }
        val activeCounts = if (activeAuto.kind == AutoPlaylistKind.MOST_PLAYED && mostPlayedCountByUri.isNotEmpty()) {
            mostPlayedCountByUri
        } else {
            playCountByUri
        }
        DetailTrackListView(
            title = activeAuto.kind.title,
            subtitle = "${activeAuto.tracks.size} ${if (activeAuto.tracks.size == 1) "song" else "songs"}  •  ${formatDuration(totalMs)}",
            sourceLabel = activeAuto.kind.title,
            tracks = activeAuto.tracks,
            sortOrder = null,
            onChangeSort = null,
            currentTrackUri = currentTrackUri,
            isPlaying = isPlaying,
            bottomPad = bottomPad,
            scrollToTopTrigger = scrollToTopTrigger,
            playCountByUri = activeCounts,
            onBack = { selectedAutoKind = null },
            onPlayTrack = onPlayTrack,
            onPlayAllTracks = onPlayAllTracks,
            onShuffleTracks = onShuffleTracks,
            onToggleFavorite = onToggleFavorite,
            onOpenTrackMenu = { track -> onOpenTrackMenu(track, null, null) }
        )
        return
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            listState.animateScrollToItem(0)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = PulseSpace.Screen, end = PulseSpace.Screen, top = 12.dp, bottom = bottomPad),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
        item(key = "playlists_header", contentType = "playlists_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${playlists.size} ${if (playlists.size == 1) "playlist" else "playlists"}",
                        style = PulseType.heading,
                        color = tokens.textPrimary
                    )
                    Text(
                        text = "Includes ${autoPlaylists.size} auto-playlists",
                        style = PulseType.caption,
                        color = tokens.textSecondary
                    )
                }
                SortMenuButton(
                    currentSort = sortOrder,
                    onSelectSort = onChangeSort,
                    testTag = "playlists_sort_button"
                )
            }
        }

        item(key = "create_playlist_cta", contentType = "playlists_cta") {
            Button(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    showCreateDialog = true
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = tokens.accent,
                    contentColor = tokens.onAccent
                ),
                shape = RoundedCornerShape(PulseRadius.Button),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .pressScale()
                    .testTag("create_playlist_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("New playlist", style = PulseType.bodyStrong)
            }
        }

        // Built-in local read-only auto-playlists
        item(key = "auto_playlists_heading", contentType = "section_heading") {
            Text(
                text = "Auto-playlists",
                style = MaterialTheme.typography.labelLarge,
                color = tokens.textSecondary,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
            )
        }

        itemsIndexed(
            items = autoPlaylists,
            key = { _, ap -> "auto_${ap.kind.name}" },
            contentType = { _, _ -> "auto_playlist_card" }
        ) { _, autoPl ->
            val totalMs = remember(autoPl.tracks) { autoPl.tracks.sumOf { it.durationMs } }
            val kindIcon = when (autoPl.kind) {
                AutoPlaylistKind.FAVORITES -> Icons.Rounded.Favorite
                AutoPlaylistKind.RECENTLY_ADDED -> Icons.Rounded.LibraryAdd
                AutoPlaylistKind.RECENTLY_PLAYED -> Icons.Rounded.History
                AutoPlaylistKind.MOST_PLAYED -> Icons.Rounded.TrendingUp
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressScale()
                    .clip(RoundedCornerShape(PulseRadius.Card))
                    .background(tokens.surface)
                    .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                    .clickable { selectedAutoKind = autoPl.kind }
                    .padding(12.dp)
                    .testTag("auto_playlist_${autoPl.kind.name}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (autoPl.tracks.isNotEmpty()) {
                    PlaylistCollageThumb(
                        tracks = autoPl.tracks,
                        fallbackTitle = autoPl.kind.title,
                        size = 52.dp
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(PulseRadius.MiniPlayerArt))
                            .background(tokens.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(kindIcon, contentDescription = null, tint = tokens.accent)
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = autoPl.kind.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        PulseBadgeChip(text = "Auto")
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${autoPl.tracks.size} ${if (autoPl.tracks.size == 1) "song" else "songs"}  •  ${formatDuration(totalMs)}",
                        style = TabularTimeStyle,
                        color = tokens.textSecondary
                    )
                }
            }
        }

        item(key = "your_playlists_heading", contentType = "section_heading") {
            Text(
                text = "Your playlists",
                style = MaterialTheme.typography.labelLarge,
                color = tokens.textSecondary,
                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
            )
        }

        if (playlists.isEmpty()) {
            item(key = "empty_playlists", contentType = "empty_playlists") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = null,
                            tint = tokens.accent,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("No custom playlists yet", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Tap New playlist above to build your own mix.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            itemsIndexed(
                items = playlists,
                key = { _, pl -> pl.id },
                contentType = { _, _ -> "user_playlist_card" }
            ) { _, playlist ->
                val totalMs = remember(playlist.tracks) { playlist.tracks.sumOf { it.durationMs } }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(encordeAnimateItem())
                        .pressScale()
                        .clip(RoundedCornerShape(PulseRadius.Card))
                        .background(tokens.surface)
                        .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                        .clickable { selectedPlaylistId = playlist.id }
                        .padding(12.dp)
                        .testTag("playlist_card_${playlist.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlaylistCollageThumb(
                        tracks = playlist.tracks,
                        fallbackTitle = playlist.name,
                        size = 52.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playlist.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${playlist.tracks.size} ${if (playlist.tracks.size == 1) "song" else "songs"}  •  ${formatDuration(totalMs)}",
                            style = TabularTimeStyle,
                            color = tokens.textSecondary
                        )
                    }
                    IconButton(
                        onClick = { renamingPlaylist = playlist },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Rename playlist", tint = tokens.textSecondary)
                    }
                    IconButton(
                        onClick = { onDeletePlaylist(playlist.id) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete playlist", tint = tokens.danger)
                    }
                }
            }
        }
    }

        if (playlists.size > 50) {
            val prefixItems = 3 + autoPlaylists.size + 1
            LazyListFastScrollerOverlay(
                listState = listState,
                itemCount = playlists.size + prefixItems,
                labelForIndex = { rawIdx ->
                    val plIdx = (rawIdx - prefixItems).coerceIn(0, (playlists.size - 1).coerceAtLeast(0))
                    playlists.getOrNull(plIdx)?.let { fastScrollPlaylistKey(it, sortOrder) } ?: "#"
                }
            )
        }
    }

    if (showCreateDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                onCreatePlaylist(name)
                showCreateDialog = false
            }
        )
    }

    renamingPlaylist?.let { target ->
        CreatePlaylistDialog(
            initialName = target.name,
            title = "Rename playlist",
            confirmLabel = "Save",
            onDismiss = { renamingPlaylist = null },
            onConfirm = { newName ->
                onRenamePlaylist(target.id, newName)
                renamingPlaylist = null
            }
        )
    }
}

@Composable
private fun UserPlaylistDetailView(
    playlist: PlaylistWithTracks,
    totalDurationMs: Long,
    playCountByUri: Map<String, Int> = emptyMap(),
    currentTrackUri: String?,
    isPlaying: Boolean,
    bottomPad: Dp,
    scrollToTopTrigger: Int = 0,
    onBack: () -> Unit,
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onPlayAllTracks: (List<AudioTrack>, String) -> Unit,
    onShuffleTracks: (List<AudioTrack>, String) -> Unit,
    onReorderTracks: (List<String>) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit
) {
    val tokens = EncordeThemeTokens
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val rowHeightPx = remember(density) { with(density) { 68.dp.toPx() } }
    val detailListState = rememberLazyListState()
    val detailScrolled by remember(detailListState) {
        derivedStateOf {
            detailListState.firstVisibleItemIndex > 0 || detailListState.firstVisibleItemScrollOffset > 0
        }
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            detailListState.animateScrollToItem(0)
        }
    }

    val workingTracks = remember { mutableStateListOf<AudioTrack>() }
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragAccumY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(playlist.tracks) {
        if (draggingIndex == -1) {
            workingTracks.clear()
            workingTracks.addAll(playlist.tracks)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        DetailHeader(
            title = playlist.name,
            subtitle = "${workingTracks.size} ${if (workingTracks.size == 1) "song" else "songs"}  •  ${formatDuration(totalDurationMs)}",
            onBack = onBack,
            isScrolled = detailScrolled
        )

        if (workingTracks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No songs in this playlist yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
            }
        } else {
            PlayAndShuffleRow(
                onPlayAll = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPlayAllTracks(workingTracks.toList(), playlist.name)
                },
                onShuffle = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onShuffleTracks(workingTracks.toList(), playlist.name)
                },
                playTestTag = "playlist_play_all_button",
                shuffleTestTag = "playlist_shuffle_button",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )

            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = detailListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = bottomPad)
                ) {
                    itemsIndexed(
                        items = workingTracks,
                        key = { _, track -> track.contentUri },
                        contentType = { _, _ -> "playlist_reorder_row" }
                    ) { idx, track ->
                        val isLifted = draggingIndex == idx
                        val liftedScale by animateFloatAsState(
                            targetValue = if (isLifted) 1.02f else 1f,
                            animationSpec = MotionTokens.springSpec(),
                            label = "pl_reorder_scale"
                        )
                        val rowBg by animateColorAsState(
                            targetValue = when {
                                isLifted -> tokens.surfaceRaised
                                track.contentUri == currentTrackUri -> tokens.surface
                                else -> tokens.transparent
                            },
                            animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                            label = "pl_reorder_bg"
                        )
                        val titleColor by animateColorAsState(
                            targetValue = if (track.contentUri == currentTrackUri) tokens.textPrimary else tokens.textPrimary,
                            animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                            label = "pl_title_color"
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(encordeAnimateItem())
                                .zIndex(if (isLifted) 2f else 0f)
                            .graphicsLayer {
                                scaleX = liftedScale
                                scaleY = liftedScale
                                translationY = if (isLifted) dragAccumY * 0.35f else 0f
                            }
                            .padding(horizontal = PulseSpace.Screen, vertical = 2.dp)
                            .clip(RoundedCornerShape(PulseRadius.Row))
                            .background(rowBg)
                            .clickable {
                                onPlayTrack(track, workingTracks.toList(), playlist.name)
                            }
                            .padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.width(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (track.contentUri == currentTrackUri) {
                                MiniRibbonIndicator(
                                    isPlaying = isPlaying,
                                    modifier = Modifier.size(width = 16.dp, height = 12.dp)
                                )
                            } else {
                                Text(
                                    text = "${idx + 1}",
                                    style = TabularTimeStyle,
                                    color = tokens.textSecondary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        AlbumArtThumb(
                            albumArtUri = track.albumArtUri,
                            size = 44.dp,
                            cornerRadius = PulseRadius.MiniPlayerArt,
                            trackUri = track.contentUri,
                            title = track.title
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onPlayTrack(track, workingTracks.toList(), playlist.name) }
                        ) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = titleColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val rowPlayCount = playCountByUri[
                                com.example.data.model.canonicalContentUri(track.contentUri)
                            ] ?: playCountByUri[track.contentUri] ?: 0
                            val playCountCaption = remember(rowPlayCount) {
                                com.example.data.model.formatPlayCountCaption(rowPlayCount)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${track.artist}  •  ${formatDuration(track.durationMs)}",
                                    style = TabularTimeStyle,
                                    color = tokens.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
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
                        IconButton(
                            onClick = { onToggleFavorite(track) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = if (track.isFavorite) "Remove favorite" else "Favorite",
                                tint = if (track.isFavorite) tokens.accent else tokens.textSecondary.copy(alpha = 0.45f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = { onOpenTrackMenu(track) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Song actions",
                                tint = tokens.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .pointerInput(track.contentUri) {
                                    detectDragGestures(
                                        onDragStart = {
                                            val startIdx = workingTracks.indexOfFirst { it.contentUri == track.contentUri }
                                            if (startIdx >= 0) {
                                                draggingIndex = startIdx
                                                dragAccumY = 0f
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            }
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            if (draggingIndex >= 0) {
                                                dragAccumY += dragAmount.y
                                                val step = rowHeightPx * 0.72f
                                                if (dragAccumY > step && draggingIndex < workingTracks.lastIndex) {
                                                    val next = draggingIndex + 1
                                                    val moved = workingTracks.removeAt(draggingIndex)
                                                    workingTracks.add(next, moved)
                                                    draggingIndex = next
                                                    dragAccumY -= step
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                } else if (dragAccumY < -step && draggingIndex > 0) {
                                                    val prev = draggingIndex - 1
                                                    val moved = workingTracks.removeAt(draggingIndex)
                                                    workingTracks.add(prev, moved)
                                                    draggingIndex = prev
                                                    dragAccumY += step
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            if (draggingIndex >= 0) {
                                                draggingIndex = -1
                                                dragAccumY = 0f
                                                onReorderTracks(workingTracks.map { it.contentUri })
                                            }
                                        },
                                        onDragCancel = {
                                            draggingIndex = -1
                                            dragAccumY = 0f
                                        }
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
                }
                if (workingTracks.size > 50) {
                    LazyListFastScrollerOverlay(
                        listState = detailListState,
                        itemCount = workingTracks.size,
                        labelForIndex = { idx ->
                            workingTracks.getOrNull(idx)?.let { fastScrollInitial(it.title) } ?: "#"
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun AlbumsTabContent(
    albums: List<AlbumGroup>,
    playCountByUri: Map<String, Int> = emptyMap(),
    sortOrder: TabSortOrder,
    onChangeSort: (SortField, SortDirection) -> Unit,
    requestedAlbumName: String?,
    onClearRequestedAlbum: () -> Unit,
    currentTrackUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onPlayAllTracks: (List<AudioTrack>, String) -> Unit,
    onShuffleTracks: (List<AudioTrack>, String) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit,
    gridState: LazyGridState = rememberLazyGridState(),
    scrollToTopTrigger: Int = 0
) {
    val tokens = EncordeThemeTokens
    var selectedAlbumName by rememberSaveable { mutableStateOf<String?>(null) }
    val bottomPad = if (hasMiniPlayer) 88.dp else 16.dp

    LaunchedEffect(requestedAlbumName) {
        if (!requestedAlbumName.isNullOrBlank()) {
            selectedAlbumName = requestedAlbumName
            onClearRequestedAlbum()
        }
    }

    val activeAlbum = albums.firstOrNull { it.name == selectedAlbumName }
    if (activeAlbum != null) {
        BackHandler { selectedAlbumName = null }
        val sortedTracks = remember(activeAlbum.tracks, sortOrder) {
            sortTracks(activeAlbum.tracks, sortOrder)
        }
        DetailTrackListView(
            title = activeAlbum.name,
            subtitle = "${activeAlbum.artist}  •  ${activeAlbum.tracks.size} songs",
            sourceLabel = activeAlbum.name,
            tracks = sortedTracks,
            sortOrder = sortOrder,
            onChangeSort = onChangeSort,
            currentTrackUri = currentTrackUri,
            isPlaying = isPlaying,
            bottomPad = bottomPad,
            scrollToTopTrigger = scrollToTopTrigger,
            playCountByUri = playCountByUri,
            onBack = { selectedAlbumName = null },
            onPlayTrack = onPlayTrack,
            onPlayAllTracks = onPlayAllTracks,
            onShuffleTracks = onShuffleTracks,
            onToggleFavorite = onToggleFavorite,
            onOpenTrackMenu = onOpenTrackMenu
        )
        return
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            gridState.animateScrollToItem(0)
        }
    }

    if (albums.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Album, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(44.dp))
                Spacer(modifier = Modifier.height(8.dp))
                Text("No albums yet", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PulseSpace.Screen, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${albums.size} ${if (albums.size == 1) "album" else "albums"}",
                style = PulseType.heading,
                color = tokens.textPrimary
            )
            SortMenuButton(
                currentSort = sortOrder,
                onSelectSort = onChangeSort,
                testTag = "albums_sort_button"
            )
        }

        Box(modifier = Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 156.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = PulseSpace.Screen, end = PulseSpace.Screen, top = 4.dp, bottom = bottomPad),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(
                    items = albums,
                    key = { it.name },
                    contentType = { "album_grid_card" }
                ) { album ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(encordeGridAnimateItem())
                            .pressScale()
                            .clip(RoundedCornerShape(PulseRadius.Card))
                            .background(tokens.surface)
                            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                            .clickable { selectedAlbumName = album.name }
                            .padding(12.dp)
                    ) {
                        AlbumArtThumb(
                            albumArtUri = album.albumArtUri,
                            size = 140.dp,
                            cornerRadius = PulseRadius.ListRow,
                            trackUri = album.tracks.firstOrNull()?.contentUri,
                            title = album.name,
                            fillContainer = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = album.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${album.tracks.size} ${if (album.tracks.size == 1) "song" else "songs"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary,
                            maxLines = 1
                        )
                    }
                }
            }

            if (albums.size > 50) {
                LazyGridFastScrollerOverlay(
                    gridState = gridState,
                    itemCount = albums.size,
                    labelForIndex = { idx ->
                        albums.getOrNull(idx)?.let { fastScrollAlbumKey(it, sortOrder) } ?: "#"
                    }
                )
            }
        }
    }
}

@Composable
fun FoldersTabContent(
    folders: List<FolderGroup>,
    playCountByUri: Map<String, Int> = emptyMap(),
    sortOrder: TabSortOrder,
    onChangeSort: (SortField, SortDirection) -> Unit,
    requestedFolderName: String? = null,
    onClearRequestedFolder: () -> Unit = {},
    currentTrackUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onPlayAllTracks: (List<AudioTrack>, String) -> Unit,
    onShuffleTracks: (List<AudioTrack>, String) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    scrollToTopTrigger: Int = 0
) {
    val tokens = EncordeThemeTokens
    var selectedFolderName by rememberSaveable { mutableStateOf<String?>(null) }
    val bottomPad = if (hasMiniPlayer) 88.dp else 16.dp

    LaunchedEffect(requestedFolderName) {
        if (!requestedFolderName.isNullOrBlank()) {
            selectedFolderName = requestedFolderName
            onClearRequestedFolder()
        }
    }

    val activeFolder = folders.firstOrNull { it.folderName == selectedFolderName }
    if (activeFolder != null) {
        BackHandler { selectedFolderName = null }
        val sortedTracks = remember(activeFolder.tracks, sortOrder) {
            sortTracks(activeFolder.tracks, sortOrder)
        }
        DetailTrackListView(
            title = activeFolder.folderName,
            subtitle = "${activeFolder.tracks.size} audio files",
            sourceLabel = activeFolder.folderName,
            tracks = sortedTracks,
            sortOrder = sortOrder,
            onChangeSort = onChangeSort,
            currentTrackUri = currentTrackUri,
            isPlaying = isPlaying,
            bottomPad = bottomPad,
            scrollToTopTrigger = scrollToTopTrigger,
            playCountByUri = playCountByUri,
            onBack = { selectedFolderName = null },
            onPlayTrack = onPlayTrack,
            onPlayAllTracks = onPlayAllTracks,
            onShuffleTracks = onShuffleTracks,
            onToggleFavorite = onToggleFavorite,
            onOpenTrackMenu = onOpenTrackMenu
        )
        return
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            listState.animateScrollToItem(0)
        }
    }

    if (folders.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Folder, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(44.dp))
                Spacer(modifier = Modifier.height(8.dp))
                Text("No folders found", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
            }
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = PulseSpace.Screen, end = PulseSpace.Screen, top = 8.dp, bottom = bottomPad),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "folders_header", contentType = "folders_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${folders.size} ${if (folders.size == 1) "folder" else "folders"}",
                        style = PulseType.heading,
                        color = tokens.textPrimary
                    )
                    SortMenuButton(
                        currentSort = sortOrder,
                        onSelectSort = onChangeSort,
                        testTag = "folders_sort_button"
                    )
                }
            }

            itemsIndexed(
                items = folders,
                key = { _, f -> f.folderName },
                contentType = { _, _ -> "folder_card" }
            ) { _, folder ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(encordeAnimateItem())
                        .pressScale()
                        .clip(RoundedCornerShape(PulseRadius.Card))
                        .background(tokens.surface)
                        .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                        .clickable { selectedFolderName = folder.folderName }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(PulseRadius.MiniPlayerArt))
                            .background(tokens.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Folder, contentDescription = null, tint = tokens.accent)
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(folder.folderName, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                        Text(
                            text = "${folder.tracks.size} ${if (folder.tracks.size == 1) "song" else "songs"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary
                        )
                    }
                }
            }
        }

        if (folders.size > 50) {
            LazyListFastScrollerOverlay(
                listState = listState,
                itemCount = folders.size + 1,
                labelForIndex = { rawIdx ->
                    val folderIdx = (rawIdx - 1).coerceIn(0, (folders.size - 1).coerceAtLeast(0))
                    folders.getOrNull(folderIdx)?.let { fastScrollFolderKey(it, sortOrder) } ?: "#"
                }
            )
        }
    }
}

@Composable
fun FavoritesScreen(
    favoriteTracks: List<AudioTrack>,
    playCountByUri: Map<String, Int> = emptyMap(),
    currentTrackUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onPlayAllTracks: (List<AudioTrack>, String) -> Unit,
    onShuffleTracks: (List<AudioTrack>, String) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit
) {
    val tokens = EncordeThemeTokens
    BackHandler(onBack = onBack)
    val bottomPad = if (hasMiniPlayer) 88.dp else 16.dp

    if (favoriteTracks.isEmpty()) {
        Column(modifier = Modifier.fillMaxSize()) {
            DetailHeader(title = "Favorites", subtitle = "0 liked songs", onBack = onBack)
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = tokens.accent,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("No favorites yet", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Tap the heart on any song to keep it here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
        return
    }

    DetailTrackListView(
        title = "Favorites",
        subtitle = "${favoriteTracks.size} liked ${if (favoriteTracks.size == 1) "song" else "songs"}",
        sourceLabel = "Favorites",
        tracks = favoriteTracks,
        sortOrder = null,
        onChangeSort = null,
        currentTrackUri = currentTrackUri,
        isPlaying = isPlaying,
        bottomPad = bottomPad,
        playCountByUri = playCountByUri,
        onBack = onBack,
        onPlayTrack = onPlayTrack,
        onPlayAllTracks = onPlayAllTracks,
        onShuffleTracks = onShuffleTracks,
        onToggleFavorite = onToggleFavorite,
        onOpenTrackMenu = onOpenTrackMenu
    )
}

@Composable
private fun DetailTrackListView(
    title: String,
    subtitle: String,
    sourceLabel: String,
    tracks: List<AudioTrack>,
    sortOrder: TabSortOrder?,
    onChangeSort: ((SortField, SortDirection) -> Unit)?,
    currentTrackUri: String?,
    isPlaying: Boolean,
    bottomPad: Dp,
    scrollToTopTrigger: Int = 0,
    playCountByUri: Map<String, Int> = emptyMap(),
    onBack: () -> Unit,
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onPlayAllTracks: (List<AudioTrack>, String) -> Unit,
    onShuffleTracks: (List<AudioTrack>, String) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit
) {
    val tokens = EncordeThemeTokens
    val haptic = LocalHapticFeedback.current
    val detailListState = rememberLazyListState()
    val detailScrolled by remember(detailListState) {
        derivedStateOf {
            detailListState.firstVisibleItemIndex > 0 || detailListState.firstVisibleItemScrollOffset > 0
        }
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            detailListState.animateScrollToItem(0)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        DetailHeader(
            title = title,
            subtitle = subtitle,
            onBack = onBack,
            isScrolled = detailScrolled,
            trailingAction = if (sortOrder != null && onChangeSort != null) {
                {
                    SortMenuButton(
                        currentSort = sortOrder,
                        onSelectSort = onChangeSort,
                        testTag = "detail_sort_button"
                    )
                }
            } else null
        )

        if (tracks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No songs in this collection yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
            }
        } else {
            PlayAndShuffleRow(
                onPlayAll = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPlayAllTracks(tracks, sourceLabel)
                },
                onShuffle = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onShuffleTracks(tracks, sourceLabel)
                },
                playTestTag = "detail_play_all_button",
                shuffleTestTag = "detail_shuffle_button",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )

            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = detailListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = bottomPad)
                ) {
                    itemsIndexed(
                        items = tracks,
                        key = { _, track -> track.contentUri },
                        contentType = { _, _ -> "detail_track_row" }
                    ) { idx, track ->
                        val rowPlayCount = playCountByUri[
                            com.example.data.model.canonicalContentUri(track.contentUri)
                        ] ?: playCountByUri[track.contentUri] ?: 0
                        TrackListItem(
                            track = track,
                            trackNumber = idx + 1,
                            isCurrentTrack = track.contentUri == currentTrackUri,
                            isPlaying = isPlaying,
                            playCount = rowPlayCount,
                            onClick = { onPlayTrack(track, tracks, sourceLabel) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onOpenMenu = { onOpenTrackMenu(track) },
                            modifier = Modifier.then(encordeAnimateItem())
                        )
                    }
                }
                if (tracks.size > 50) {
                    LazyListFastScrollerOverlay(
                        listState = detailListState,
                        itemCount = tracks.size,
                        labelForIndex = { idx ->
                            val tr = tracks.getOrNull(idx)
                            if (tr == null) {
                                "#"
                            } else if (sortOrder != null) {
                                fastScrollTrackKey(tr, sortOrder)
                            } else {
                                fastScrollInitial(tr.title)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayAndShuffleRow(
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    playTestTag: String,
    shuffleTestTag: String,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onPlayAll,
            colors = ButtonDefaults.buttonColors(
                containerColor = tokens.accent,
                contentColor = tokens.onAccent
            ),
            shape = RoundedCornerShape(PulseRadius.Button),
            modifier = Modifier
                .weight(1f)
                .height(52.dp)
                .pressScale()
                .testTag(playTestTag)
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Play all", style = PulseType.bodyStrong)
        }
        SecondaryPulseButton(
            label = "Shuffle",
            icon = Icons.Rounded.Shuffle,
            onClick = onShuffle,
            modifier = Modifier
                .weight(1f)
                .testTag(shuffleTestTag)
        )
    }
}

@Composable
fun SortMenuButton(
    currentSort: TabSortOrder,
    onSelectSort: (SortField, SortDirection) -> Unit,
    testTag: String = "sort_menu_button"
) {
    val tokens = EncordeThemeTokens
    val haptic = LocalHapticFeedback.current
    var expanded by remember { mutableStateOf(false) }

    Box {
        IconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                expanded = true
            },
            modifier = Modifier
                .size(48.dp)
                .pressScale()
                .testTag(testTag)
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
                    imageVector = Icons.AutoMirrored.Rounded.Sort,
                    contentDescription = "Sort list",
                    tint = tokens.textPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = tokens.menuSurface
        ) {
            SortField.entries.forEach { field ->
                val isSelectedField = currentSort.field == field
                DropdownMenuItem(
                    text = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = field.label,
                                style = PulseType.label,
                                color = if (isSelectedField) tokens.accent else tokens.textPrimary
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                val ascActive = isSelectedField && currentSort.direction == SortDirection.ASC
                                val descActive = isSelectedField && currentSort.direction == SortDirection.DESC
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(PulseRadius.Chip))
                                        .background(if (ascActive) tokens.accent.copy(alpha = 0.16f) else tokens.transparent)
                                        .clickable {
                                            expanded = false
                                            onSelectSort(field, SortDirection.ASC)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = "${field.label} ascending",
                                        tint = if (ascActive) tokens.accent else tokens.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(PulseRadius.Chip))
                                        .background(if (descActive) tokens.accent.copy(alpha = 0.16f) else tokens.transparent)
                                        .clickable {
                                            expanded = false
                                            onSelectSort(field, SortDirection.DESC)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDownward,
                                        contentDescription = "${field.label} descending",
                                        tint = if (descActive) tokens.accent else tokens.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    },
                    onClick = {
                        val nextDir = if (isSelectedField) {
                            if (currentSort.direction == SortDirection.ASC) SortDirection.DESC else SortDirection.ASC
                        } else {
                            if (field == SortField.DATE_ADDED || field == SortField.DURATION) SortDirection.DESC else SortDirection.ASC
                        }
                        expanded = false
                        onSelectSort(field, nextDir)
                    }
                )
            }
        }
    }
}

@Composable
private fun PlaylistCollageThumb(
    tracks: List<AudioTrack>,
    fallbackTitle: String,
    size: Dp
) {
    val tokens = EncordeThemeTokens
    val shape = RoundedCornerShape(PulseRadius.MiniPlayerArt)
    if (tracks.isEmpty()) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(shape)
        ) {
            GeneratedTitleCover(title = fallbackTitle, sizeHint = size)
        }
        return
    }

    val tileSize = size / 2f
    Column(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(tokens.surfaceRaised)
    ) {
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            CollageCell(track = tracks.getOrNull(0), cellSize = tileSize, modifier = Modifier.weight(1f))
            Spacer(modifier = Modifier.width(1.dp))
            CollageCell(track = tracks.getOrNull(1), cellSize = tileSize, modifier = Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(1.dp))
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            CollageCell(track = tracks.getOrNull(2), cellSize = tileSize, modifier = Modifier.weight(1f))
            Spacer(modifier = Modifier.width(1.dp))
            CollageCell(track = tracks.getOrNull(3), cellSize = tileSize, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun CollageCell(
    track: AudioTrack?,
    cellSize: Dp,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    Box(
        modifier = modifier
            .fillMaxHeight()
            .background(tokens.surfaceRaised),
        contentAlignment = Alignment.Center
    ) {
        if (track != null) {
            AlbumArtThumb(
                albumArtUri = track.albumArtUri,
                size = cellSize,
                cornerRadius = 0.dp,
                trackUri = track.contentUri,
                title = track.title,
                fillContainer = true,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = tokens.textSecondary.copy(alpha = 0.25f),
                modifier = Modifier.size(12.dp)
            )
        }
    }
}

@Composable
private fun DetailHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    isScrolled: Boolean = false,
    trailingAction: (@Composable () -> Unit)? = null
) {
    val tokens = EncordeThemeTokens
    Column(modifier = Modifier.fillMaxWidth()) {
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
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = tokens.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = PulseType.title,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = PulseType.caption,
                    color = tokens.textSecondary
                )
            }
            if (trailingAction != null) {
                Spacer(modifier = Modifier.width(8.dp))
                trailingAction.invoke()
                Spacer(modifier = Modifier.width(4.dp))
            }
        }
        TopBarScrollBorder(isScrolled = isScrolled)
    }
}

/**
 * Empty-State Card (Section 5D):
 * - Ambient disc rotation (1 turn / 14s, linear) + wave drift ±12dp over 8s, stopped under reduced motion
 * - First load only: card fades + scales 0.96 -> 1 (slow 380ms), buttons follow 60ms apart
 * - Copy: "No songs yet" / "Import MP3s from your device or download one from a link."
 */
@Composable
private fun EmptyLibraryState(
    title: String,
    subtitle: String,
    onOpenDownloader: () -> Unit,
    onImportFiles: () -> Unit
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val isForeground = rememberIsAppForeground()
    val haptic = LocalHapticFeedback.current

    var hasAnimatedEntrance by rememberSaveable { mutableStateOf(false) }
    val cardAlpha = remember { Animatable(if (hasAnimatedEntrance || reducedMotion) 1f else 0f) }
    val cardScale = remember { Animatable(if (hasAnimatedEntrance || reducedMotion) 1f else 0.96f) }
    val btn1Alpha = remember { Animatable(if (hasAnimatedEntrance || reducedMotion) 1f else 0f) }
    val btn2Alpha = remember { Animatable(if (hasAnimatedEntrance || reducedMotion) 1f else 0f) }

    LaunchedEffect(Unit) {
        if (!hasAnimatedEntrance && !reducedMotion) {
            hasAnimatedEntrance = true
            launch { cardAlpha.animateTo(1f, MotionTokens.standardTween(MotionTokens.Slow)) }
            launch { cardScale.animateTo(1f, MotionTokens.standardTween(MotionTokens.Slow)) }
            delay(180L)
            launch { btn1Alpha.animateTo(1f, MotionTokens.standardTween(MotionTokens.Base)) }
            delay(60L)
            btn2Alpha.animateTo(1f, MotionTokens.standardTween(MotionTokens.Base))
        }
    }

    val waveDriftDp = if (!reducedMotion && isForeground) {
        val inf = rememberInfiniteTransition(label = "empty_wave_drift")
        val drift by inf.animateFloat(
            initialValue = -12f,
            targetValue = 12f,
            animationSpec = infiniteRepeatable(
                animation = tween(8000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "wave_drift_x"
        )
        drift
    } else 0f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = cardAlpha.value
                    scaleX = cardScale.value
                    scaleY = cardScale.value
                }
                .clip(RoundedCornerShape(PulseRadius.Card))
                .background(tokens.surface)
                .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(128.dp),
                contentAlignment = Alignment.Center
            ) {
                // Subtle wave drift ±12dp over 8s
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .graphicsLayer { translationX = waveDriftDp.dp.toPx() }
                ) {
                    val w = size.width
                    val h = size.height
                    val path = Path()
                    val steps = 36
                    for (i in 0..steps) {
                        val t = i.toFloat() / steps
                        val x = t * w
                        val y = h * 0.5f + sin(t * 2.5f * PI).toFloat() * h * 0.28f
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = tokens.outline,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                CalmVinylDiscArtwork(size = 88.dp)
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = tokens.textPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenDownloader()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = tokens.accent,
                    contentColor = tokens.onAccent
                ),
                shape = RoundedCornerShape(PulseRadius.Button),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .graphicsLayer { alpha = btn1Alpha.value }
                    .pressScale()
                    .testTag("empty_download_btn")
            ) {
                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Download songs from link", style = PulseType.bodyStrong)
            }

            Spacer(modifier = Modifier.height(8.dp))

            SecondaryPulseButton(
                label = "Import local MP3 files",
                icon = Icons.Rounded.FolderOpen,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onImportFiles()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = btn2Alpha.value }
                    .testTag("empty_import_btn")
            )
        }
    }
}

@Composable
private fun CalmVinylDiscArtwork(size: Dp) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val isForeground = rememberIsAppForeground()
    val rotationDeg = if (!reducedMotion && isForeground) {
        val inf = rememberInfiniteTransition(label = "empty_disc_spin")
        val deg by inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(14000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "disc_deg"
        )
        deg
    } else 0f

    Canvas(
        modifier = Modifier
            .size(size)
            .graphicsLayer { rotationZ = rotationDeg }
    ) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension / 2f
        drawCircle(color = tokens.surfaceRaised, radius = r, center = c)
        drawCircle(
            color = tokens.outline,
            radius = r - 1.dp.toPx(),
            center = c,
            style = Stroke(width = 1.5.dp.toPx())
        )
        // Concentric grooves
        drawCircle(
            color = tokens.outline.copy(alpha = 0.7f),
            radius = r * 0.78f,
            center = c,
            style = Stroke(width = 1.dp.toPx())
        )
        drawCircle(
            color = tokens.outline.copy(alpha = 0.55f),
            radius = r * 0.62f,
            center = c,
            style = Stroke(width = 1.dp.toPx())
        )
        // Subtle specular notch so the 14s rotation is calmly legible
        drawLine(
            color = tokens.textSecondary.copy(alpha = 0.45f),
            start = Offset(c.x, c.y - r * 0.85f),
            end = Offset(c.x, c.y - r * 0.55f),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
        // Center label in accent + spindle hole
        drawCircle(color = tokens.accent, radius = r * 0.30f, center = c)
        drawCircle(color = tokens.surface, radius = r * 0.10f, center = c)
    }
}

@Composable
private fun SecondaryPulseButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    Row(
        modifier = modifier
            .height(52.dp)
            .pressScale()
            .clip(RoundedCornerShape(PulseRadius.Button))
            .background(tokens.surfaceRaised)
            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Button))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tokens.textPrimary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = label,
            style = PulseType.bodyStrong,
            color = tokens.textPrimary,
            maxLines = 1
        )
    }
}
