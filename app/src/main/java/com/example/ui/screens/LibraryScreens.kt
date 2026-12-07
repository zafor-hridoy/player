package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.AlbumGroup
import com.example.data.model.AudioTrack
import com.example.data.model.FolderGroup
import com.example.data.model.PlaylistWithTracks
import com.example.ui.LibraryUiState
import com.example.ui.components.AlbumArtThumb
import com.example.ui.components.CreatePlaylistDialog
import com.example.ui.components.SkeletonTrackRow
import com.example.ui.components.TrackListItem
import com.example.ui.components.rememberIsAppForeground
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseThemeTokens
import com.example.ui.theme.pressScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun PermissionPromptCard(
    onGrantPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onImportFiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = PulseThemeTokens
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp)
            .clip(RoundedCornerShape(PulseRadius.Card))
            .background(tokens.surface)
            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CalmVinylDiscArtwork(size = 84.dp)
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Allow audio access",
            style = MaterialTheme.typography.titleLarge,
            color = tokens.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Scan MP3 and audio files on your device for offline playback.",
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onGrantPermission()
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = tokens.accent,
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(PulseRadius.Button),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .pressScale()
                .testTag("grant_audio_permission_button")
        ) {
            Text("Allow audio access", style = MaterialTheme.typography.titleSmall)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SecondaryPulseButton(
                label = "Settings",
                onClick = onOpenSettings,
                modifier = Modifier.weight(1f)
            )
            SecondaryPulseButton(
                label = "Import MP3s",
                onClick = onImportFiles,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun SongsTabContent(
    libraryState: LibraryUiState,
    currentTrackUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    isSearchActive: Boolean,
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onShuffleAll: (List<AudioTrack>) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit,
    onGrantPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onImportFiles: () -> Unit,
    onOpenDownloader: () -> Unit
) {
    val tokens = PulseThemeTokens
    val haptic = LocalHapticFeedback.current
    val bottomPad = if (hasMiniPlayer) 88.dp else 16.dp

    if (!libraryState.hasAudioPermission && libraryState.allTracks.isEmpty() && libraryState.hasLoadedOnce) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            PermissionPromptCard(
                onGrantPermission = onGrantPermission,
                onOpenSettings = onOpenSettings,
                onImportFiles = onImportFiles
            )
        }
        return
    }

    // Skeleton loading state (Section 7: skeleton rows in surfaceRaised with 1.2s shimmer, no spinner)
    if (libraryState.isScanning && libraryState.allTracks.isEmpty()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 12.dp, bottom = bottomPad)
        ) {
            items(8) {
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = bottomPad)
    ) {
        if (!isSearchActive) {
            item(key = "songs_header_actions") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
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
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.textPrimary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${libraryState.albums.size} albums  •  ${libraryState.folders.size} folders",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textSecondary
                            )
                        }
                        IconButton(
                            onClick = onOpenDownloader,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .pressScale()
                                .clip(RoundedCornerShape(PulseRadius.Field))
                                .background(tokens.surfaceRaised)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = "Download songs",
                                tint = tokens.accent
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPlayTrack(libraryState.filteredTracks.first(), libraryState.filteredTracks, "Songs")
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.accent,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(PulseRadius.Button),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .pressScale()
                                .testTag("play_all_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Play all", style = MaterialTheme.typography.titleSmall)
                        }
                        SecondaryPulseButton(
                            label = "Shuffle",
                            icon = Icons.Rounded.Shuffle,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onShuffleAll(libraryState.filteredTracks)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("shuffle_all_button")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        itemsIndexed(
            items = libraryState.filteredTracks,
            key = { _, track -> track.contentUri }
        ) { idx, track ->
            TrackListItem(
                track = track,
                trackNumber = idx + 1,
                staggerIndex = idx,
                staggerStepMs = if (isSearchActive) 20 else 25,
                maxStaggerItems = 8,
                isCurrentTrack = track.contentUri == currentTrackUri,
                isPlaying = isPlaying,
                onClick = { onPlayTrack(track, libraryState.filteredTracks, "Songs") },
                onToggleFavorite = { onToggleFavorite(track) },
                onOpenMenu = { onOpenTrackMenu(track) },
                modifier = Modifier.animateItem(placementSpec = MotionTokens.springSpec())
            )
        }
    }
}

@Composable
fun PlaylistsTabContent(
    playlists: List<PlaylistWithTracks>,
    currentTrackUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onRemoveTrackFromPlaylist: (Long, String) -> Unit,
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack, String?, (() -> Unit)?) -> Unit
) {
    val tokens = PulseThemeTokens
    val haptic = LocalHapticFeedback.current
    var selectedPlaylistId by remember { mutableStateOf<Long?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renamingPlaylist by remember { mutableStateOf<PlaylistWithTracks?>(null) }
    val bottomPad = if (hasMiniPlayer) 88.dp else 16.dp

    val activePlaylist = playlists.firstOrNull { it.id == selectedPlaylistId }
    if (activePlaylist != null) {
        BackHandler { selectedPlaylistId = null }
        DetailTrackListView(
            title = activePlaylist.name,
            subtitle = "${activePlaylist.tracks.size} ${if (activePlaylist.tracks.size == 1) "song" else "songs"}",
            sourceLabel = activePlaylist.name,
            tracks = activePlaylist.tracks,
            currentTrackUri = currentTrackUri,
            isPlaying = isPlaying,
            bottomPad = bottomPad,
            onBack = { selectedPlaylistId = null },
            onPlayTrack = onPlayTrack,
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPad),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "create_playlist_cta") {
            Button(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    showCreateDialog = true
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = tokens.accent,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(PulseRadius.Button),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .pressScale()
                    .testTag("create_playlist_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("New playlist", style = MaterialTheme.typography.titleSmall)
            }
        }

        if (playlists.isEmpty()) {
            item(key = "empty_playlists") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = null,
                            tint = tokens.accent,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("No playlists yet", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Create a playlist to organize your offline songs.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            itemsIndexed(playlists, key = { _, pl -> pl.id }) { _, playlist ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressScale()
                        .clip(RoundedCornerShape(PulseRadius.Card))
                        .background(tokens.surface)
                        .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                        .clickable { selectedPlaylistId = playlist.id }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AlbumArtThumb(
                        albumArtUri = playlist.tracks.firstOrNull()?.albumArtUri,
                        size = 48.dp,
                        cornerRadius = PulseRadius.MiniPlayerArt,
                        trackUri = playlist.tracks.firstOrNull()?.contentUri,
                        title = playlist.name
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
                        Text(
                            text = "${playlist.tracks.size} ${if (playlist.tracks.size == 1) "song" else "songs"}",
                            style = MaterialTheme.typography.bodySmall,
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
fun AlbumsTabContent(
    albums: List<AlbumGroup>,
    requestedAlbumName: String?,
    onClearRequestedAlbum: () -> Unit,
    currentTrackUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit
) {
    val tokens = PulseThemeTokens
    var selectedAlbumName by remember { mutableStateOf<String?>(null) }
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
        DetailTrackListView(
            title = activeAlbum.name,
            subtitle = "${activeAlbum.artist}  •  ${activeAlbum.tracks.size} songs",
            sourceLabel = activeAlbum.name,
            tracks = activeAlbum.tracks,
            currentTrackUri = currentTrackUri,
            isPlaying = isPlaying,
            bottomPad = bottomPad,
            onBack = { selectedAlbumName = null },
            onPlayTrack = onPlayTrack,
            onToggleFavorite = onToggleFavorite,
            onOpenTrackMenu = onOpenTrackMenu
        )
        return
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

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 156.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(albums, key = { it.name }) { album ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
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
}

@Composable
fun FoldersTabContent(
    folders: List<FolderGroup>,
    currentTrackUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit
) {
    val tokens = PulseThemeTokens
    var selectedFolderName by remember { mutableStateOf<String?>(null) }
    val bottomPad = if (hasMiniPlayer) 88.dp else 16.dp

    val activeFolder = folders.firstOrNull { it.folderName == selectedFolderName }
    if (activeFolder != null) {
        BackHandler { selectedFolderName = null }
        DetailTrackListView(
            title = activeFolder.folderName,
            subtitle = "${activeFolder.tracks.size} audio files",
            sourceLabel = activeFolder.folderName,
            tracks = activeFolder.tracks,
            currentTrackUri = currentTrackUri,
            isPlaying = isPlaying,
            bottomPad = bottomPad,
            onBack = { selectedFolderName = null },
            onPlayTrack = onPlayTrack,
            onToggleFavorite = onToggleFavorite,
            onOpenTrackMenu = onOpenTrackMenu
        )
        return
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPad),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(folders, key = { _, f -> f.folderName }) { _, folder ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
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
}

@Composable
fun FavoritesScreen(
    favoriteTracks: List<AudioTrack>,
    currentTrackUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit
) {
    val tokens = PulseThemeTokens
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
        currentTrackUri = currentTrackUri,
        isPlaying = isPlaying,
        bottomPad = bottomPad,
        onBack = onBack,
        onPlayTrack = onPlayTrack,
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
    currentTrackUri: String?,
    isPlaying: Boolean,
    bottomPad: Dp,
    onBack: () -> Unit,
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit
) {
    val tokens = PulseThemeTokens
    Column(modifier = Modifier.fillMaxSize()) {
        DetailHeader(
            title = title,
            subtitle = subtitle,
            onBack = onBack,
            trailingAction = if (tracks.isNotEmpty()) {
                {
                    Button(
                        onClick = { onPlayTrack(tracks.first(), tracks, sourceLabel) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.accent,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(PulseRadius.Button),
                        modifier = Modifier
                            .height(40.dp)
                            .pressScale()
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Play", style = MaterialTheme.typography.labelLarge)
                    }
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
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = bottomPad)
            ) {
                itemsIndexed(tracks, key = { _, track -> track.contentUri }) { idx, track ->
                    TrackListItem(
                        track = track,
                        trackNumber = idx + 1,
                        staggerIndex = idx,
                        isCurrentTrack = track.contentUri == currentTrackUri,
                        isPlaying = isPlaying,
                        onClick = { onPlayTrack(track, tracks, sourceLabel) },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onOpenMenu = { onOpenTrackMenu(track) },
                        modifier = Modifier.animateItem(placementSpec = MotionTokens.springSpec())
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    trailingAction: (@Composable () -> Unit)? = null
) {
    val tokens = PulseThemeTokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .pressScale()
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = tokens.textPrimary)
        }
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary
            )
        }
        if (trailingAction != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailingAction.invoke()
            Spacer(modifier = Modifier.width(8.dp))
        }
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
    val tokens = PulseThemeTokens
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
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(PulseRadius.Button),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .graphicsLayer { alpha = btn1Alpha.value }
                    .pressScale()
                    .testTag("empty_download_btn")
            ) {
                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Download songs from link", style = MaterialTheme.typography.titleSmall)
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
    val tokens = PulseThemeTokens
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
    val tokens = PulseThemeTokens
    Row(
        modifier = modifier
            .height(48.dp)
            .pressScale()
            .clip(RoundedCornerShape(PulseRadius.Button))
            .background(tokens.surfaceRaised)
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
            style = MaterialTheme.typography.titleSmall,
            color = tokens.textPrimary,
            maxLines = 1
        )
    }
}
