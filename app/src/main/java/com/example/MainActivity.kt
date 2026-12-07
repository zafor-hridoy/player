package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.PlayerAnimationStyle
import com.example.data.model.AudioTrack
import com.example.ui.AppDestination
import com.example.ui.LibraryTab
import com.example.ui.MainViewModel
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.CreatePlaylistDialog
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.PulseSidebarDrawer
import com.example.ui.components.PulseSplashIntro
import com.example.ui.screens.AlbumsTabContent
import com.example.ui.screens.EqualizerScreen
import com.example.ui.screens.FavoritesScreen
import com.example.ui.screens.FoldersTabContent
import com.example.ui.screens.NowPlayingSheet
import com.example.ui.screens.PlaylistsTabContent
import com.example.ui.screens.PortalDownloaderScreen
import com.example.ui.screens.SongsTabContent
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.PulseWaveTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = viewModel()
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()

            PulseWaveTheme(themeMode = prefs.themeMode) {
                PulseWaveRoot(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun PulseWaveRoot(viewModel: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }

    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val eqState by viewModel.equalizerState.collectAsStateWithLifecycle()
    val customPresets by viewModel.customEqPresets.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val destination by viewModel.currentDestination.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val downloadTasks by viewModel.downloadTasks.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    var showSplash by remember { mutableStateOf(true) }
    var isSearchVisible by remember { mutableStateOf(false) }
    var isNowPlayingExpanded by remember { mutableStateOf(false) }
    var trackForPlaylistDialog by remember { mutableStateOf<AudioTrack?>(null) }
    var showCreatePlaylistForTrack by remember { mutableStateOf(false) }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val audioGranted = results[audioPermission] == true ||
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        viewModel.onPermissionUpdated(audioGranted)
    }

    val safImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        viewModel.importAudioFiles(uris)
    }

    fun requestAudioAndNotificationPermissions() {
        val perms = buildList {
            add(audioPermission)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(perms)
    }

    // Re-check audio permission whenever user returns from Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(context, audioPermission) ==
                    PackageManager.PERMISSION_GRANTED
                if (granted && !libraryState.hasAudioPermission) {
                    viewModel.onPermissionUpdated(true)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        val audioGranted = ContextCompat.checkSelfPermission(context, audioPermission) ==
            PackageManager.PERMISSION_GRANTED
        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true

        if (audioGranted) {
            viewModel.onPermissionUpdated(true)
            if (!notifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
        } else {
            requestAudioAndNotificationPermissions()
        }
    }

    LaunchedEffect(statusMessage) {
        statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    LaunchedEffect(playerState.playbackError) {
        playerState.playbackError?.let { err ->
            snackbarHostState.showSnackbar(err)
            viewModel.playbackController.clearError()
        }
    }

    if (drawerState.isOpen) {
        BackHandler {
            scope.launch { drawerState.close() }
        }
    }

    val isCurrentlyDark = when (prefs.themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val hasMiniPlayer = playerState.currentTrack != null && !isNowPlayingExpanded

    Box(modifier = Modifier.fillMaxSize()) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = destination == AppDestination.LIBRARY && !isNowPlayingExpanded && !showSplash,
            drawerContent = {
                PulseSidebarDrawer(
                    currentDestination = destination,
                    themeMode = prefs.themeMode,
                    totalTracksCount = libraryState.allTracks.size,
                    favoritesCount = libraryState.favoriteTracks.size,
                    onSelectDestination = { dest ->
                        viewModel.navigateTo(dest)
                        scope.launch { drawerState.close() }
                    },
                    onRescanLibrary = {
                        viewModel.refreshLibrary()
                        scope.launch {
                            drawerState.close()
                            snackbarHostState.showSnackbar("Rescanning device audio…")
                        }
                    },
                    onImportAudioFiles = {
                        scope.launch { drawerState.close() }
                        safImportLauncher.launch(arrayOf("audio/*"))
                    },
                    onSelectTheme = { mode ->
                        viewModel.setThemeMode(mode)
                    }
                )
            }
        ) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.09f),
                                    MaterialTheme.colorScheme.background,
                                    MaterialTheme.colorScheme.background
                                )
                            )
                        )
                        .padding(top = innerPadding.calculateTopPadding())
                ) {
                    when (destination) {
                        AppDestination.LIBRARY -> {
                            val tabs = LibraryTab.entries
                            val pagerState = rememberPagerState(
                                initialPage = selectedTab.ordinal,
                                pageCount = { tabs.size }
                            )

                            LaunchedEffect(selectedTab) {
                                if (pagerState.currentPage != selectedTab.ordinal) {
                                    pagerState.animateScrollToPage(selectedTab.ordinal)
                                }
                            }
                            LaunchedEffect(pagerState.currentPage) {
                                viewModel.selectTab(tabs[pagerState.currentPage])
                            }

                            Column(modifier = Modifier.fillMaxSize()) {
                                // Top Bar
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = { scope.launch { drawerState.open() } },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("open_drawer_button")
                                    ) {
                                        Icon(Icons.Rounded.Menu, contentDescription = "Open menu")
                                    }

                                    if (isSearchVisible) {
                                        OutlinedTextField(
                                            value = libraryState.searchQuery,
                                            onValueChange = viewModel::setSearchQuery,
                                            placeholder = { Text("Search songs, artists…") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(14.dp),
                                            trailingIcon = {
                                                IconButton(onClick = {
                                                    viewModel.setSearchQuery("")
                                                    isSearchVisible = false
                                                }) {
                                                    Icon(Icons.Rounded.Close, contentDescription = "Close search")
                                                }
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 8.dp)
                                                .testTag("search_input")
                                        )
                                    } else {
                                        Text(
                                            text = "PulseWave",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(horizontal = 4.dp)
                                        )
                                        IconButton(
                                            onClick = {
                                                viewModel.setThemeMode(
                                                    if (isCurrentlyDark) AppThemeMode.LIGHT else AppThemeMode.DARK
                                                )
                                            },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("topbar_theme_toggle")
                                        ) {
                                            Icon(
                                                imageVector = if (isCurrentlyDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                                contentDescription = "Switch theme",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = { isSearchVisible = true },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("search_toggle_button")
                                        ) {
                                            Icon(Icons.Rounded.Search, contentDescription = "Search library")
                                        }
                                        var animMenuExpanded by remember { mutableStateOf(false) }
                                        Box {
                                            IconButton(
                                                onClick = { animMenuExpanded = true },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("topbar_anim_button")
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Waves,
                                                    contentDescription = "Playing animation: ${prefs.animationStyle.label}",
                                                    tint = if (prefs.animationStyle != PlayerAnimationStyle.OFF) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    }
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = animMenuExpanded,
                                                onDismissRequest = { animMenuExpanded = false }
                                            ) {
                                                PlayerAnimationStyle.entries.forEach { style ->
                                                    DropdownMenuItem(
                                                        text = { Text(style.label) },
                                                        trailingIcon = {
                                                            if (style == prefs.animationStyle) {
                                                                Icon(
                                                                    Icons.Rounded.Check,
                                                                    contentDescription = "Active",
                                                                    tint = MaterialTheme.colorScheme.primary
                                                                )
                                                            }
                                                        },
                                                        onClick = {
                                                            viewModel.setAnimationStyle(style)
                                                            animMenuExpanded = false
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                        IconButton(
                                            onClick = { viewModel.navigateTo(AppDestination.EQUALIZER) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("topbar_eq_button")
                                        ) {
                                            Icon(
                                                Icons.Rounded.Equalizer,
                                                contentDescription = "Equalizer",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }

                                // Mi Music-style Top Tabs
                                TabRow(
                                    selectedTabIndex = pagerState.currentPage,
                                    containerColor = Color.Transparent,
                                    contentColor = MaterialTheme.colorScheme.primary,
                                    indicator = { tabPositions ->
                                        if (pagerState.currentPage < tabPositions.size) {
                                            Box(
                                                modifier = Modifier
                                                    .tabIndicatorOffset(tabPositions[pagerState.currentPage])
                                                    .padding(horizontal = 18.dp)
                                                    .height(3.5.dp)
                                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                                    .background(MaterialTheme.colorScheme.primary)
                                            )
                                        }
                                    }
                                ) {
                                    tabs.forEachIndexed { idx, tab ->
                                        Tab(
                                            selected = pagerState.currentPage == idx,
                                            onClick = {
                                                viewModel.selectTab(tab)
                                                scope.launch { pagerState.animateScrollToPage(idx) }
                                            },
                                            text = {
                                                Text(
                                                    text = tab.title,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = if (pagerState.currentPage == idx) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            },
                                            modifier = Modifier.testTag("tab_${tab.name.lowercase()}")
                                        )
                                    }
                                }

                                HorizontalPager(
                                    state = pagerState,
                                    modifier = Modifier.weight(1f)
                                ) { page ->
                                    when (tabs[page]) {
                                        LibraryTab.SONGS -> SongsTabContent(
                                            libraryState = libraryState,
                                            currentTrackUri = playerState.currentTrack?.contentUri,
                                            isPlaying = playerState.isPlaying,
                                            hasMiniPlayer = hasMiniPlayer,
                                            onPlayTrack = viewModel::playTrack,
                                            onShuffleAll = { tracks ->
                                                if (tracks.isNotEmpty()) {
                                                    if (!playerState.shuffleEnabled) {
                                                        viewModel.toggleShuffle()
                                                    }
                                                    viewModel.playTrack(tracks.random(), tracks)
                                                }
                                            },
                                            onToggleFavorite = viewModel::toggleFavorite,
                                            onAddToPlaylist = { trackForPlaylistDialog = it },
                                            onGrantPermission = { requestAudioAndNotificationPermissions() },
                                            onOpenSettings = {
                                                val intent = Intent(
                                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    Uri.fromParts("package", context.packageName, null)
                                                )
                                                context.startActivity(intent)
                                            },
                                            onImportFiles = { safImportLauncher.launch(arrayOf("audio/*")) },
                                            onOpenDownloader = { viewModel.navigateTo(AppDestination.PORTAL_DOWNLOADER) }
                                        )

                                        LibraryTab.PLAYLISTS -> PlaylistsTabContent(
                                            playlists = libraryState.playlists,
                                            currentTrackUri = playerState.currentTrack?.contentUri,
                                            isPlaying = playerState.isPlaying,
                                            hasMiniPlayer = hasMiniPlayer,
                                            onCreatePlaylist = viewModel::createPlaylist,
                                            onRenamePlaylist = viewModel::renamePlaylist,
                                            onDeletePlaylist = viewModel::deletePlaylist,
                                            onRemoveTrackFromPlaylist = viewModel::removeTrackFromPlaylist,
                                            onPlayTrack = viewModel::playTrack,
                                            onToggleFavorite = viewModel::toggleFavorite,
                                            onAddToPlaylist = { trackForPlaylistDialog = it }
                                        )

                                        LibraryTab.ALBUMS -> AlbumsTabContent(
                                            albums = libraryState.albums,
                                            currentTrackUri = playerState.currentTrack?.contentUri,
                                            isPlaying = playerState.isPlaying,
                                            hasMiniPlayer = hasMiniPlayer,
                                            onPlayTrack = viewModel::playTrack,
                                            onToggleFavorite = viewModel::toggleFavorite,
                                            onAddToPlaylist = { trackForPlaylistDialog = it }
                                        )

                                        LibraryTab.FOLDERS -> FoldersTabContent(
                                            folders = libraryState.folders,
                                            currentTrackUri = playerState.currentTrack?.contentUri,
                                            isPlaying = playerState.isPlaying,
                                            hasMiniPlayer = hasMiniPlayer,
                                            onPlayTrack = viewModel::playTrack,
                                            onToggleFavorite = viewModel::toggleFavorite,
                                            onAddToPlaylist = { trackForPlaylistDialog = it }
                                        )
                                    }
                                }
                            }
                        }

                        AppDestination.PORTAL_DOWNLOADER -> PortalDownloaderScreen(
                            downloadManager = viewModel.downloadManager,
                            downloadTasks = downloadTasks,
                            hasMiniPlayer = hasMiniPlayer,
                            onBack = { viewModel.navigateTo(AppDestination.LIBRARY) },
                            onPlayDownloadedUri = { savedUri, fileName ->
                                viewModel.playSavedDownloadUri(savedUri, fileName)
                            }
                        )

                        AppDestination.EQUALIZER -> EqualizerScreen(
                            eqState = eqState,
                            customPresets = customPresets,
                            hasMiniPlayer = hasMiniPlayer,
                            onBack = { viewModel.navigateTo(AppDestination.LIBRARY) },
                            onToggleEnabled = viewModel::setEqEnabled,
                            onResetClean = viewModel::resetEqToClean,
                            onBandLevelChange = viewModel::setEqBandLevel,
                            onSelectBuiltInPreset = viewModel::applyBuiltInPreset,
                            onSelectCustomPreset = viewModel::applyCustomPreset,
                            onSavePreset = viewModel::saveCurrentEqAsPreset,
                            onDeleteCustomPreset = viewModel::deleteCustomEqPreset,
                            onBassBoostChange = viewModel::setBassBoost,
                            onVirtualizerChange = viewModel::setVirtualizer
                        )

                        AppDestination.FAVORITES -> FavoritesScreen(
                            favoriteTracks = libraryState.favoriteTracks,
                            currentTrackUri = playerState.currentTrack?.contentUri,
                            isPlaying = playerState.isPlaying,
                            hasMiniPlayer = hasMiniPlayer,
                            onBack = { viewModel.navigateTo(AppDestination.LIBRARY) },
                            onPlayTrack = viewModel::playTrack,
                            onToggleFavorite = viewModel::toggleFavorite,
                            onAddToPlaylist = { trackForPlaylistDialog = it }
                        )
                    }
                }
            }
        }

        // Persistent Mini-Player
        AnimatedVisibility(
            visible = hasMiniPlayer && !showSplash,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            MiniPlayerBar(
                playerState = playerState,
                animationStyle = prefs.animationStyle,
                onTogglePlay = { viewModel.playbackController.togglePlayPause() },
                onNext = { viewModel.playbackController.skipNext() },
                onExpand = { isNowPlayingExpanded = true }
            )
        }

        // Expandable Full-Screen Now Playing Sheet
        AnimatedVisibility(
            visible = isNowPlayingExpanded && playerState.currentTrack != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
        ) {
            NowPlayingSheet(
                playerState = playerState,
                animationStyle = prefs.animationStyle,
                onCollapse = { isNowPlayingExpanded = false },
                onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                onNext = { viewModel.playbackController.skipNext() },
                onPrevious = { viewModel.playbackController.skipPrevious() },
                onSeekTo = { viewModel.playbackController.seekTo(it) },
                onToggleShuffle = { viewModel.toggleShuffle() },
                onCycleRepeat = { viewModel.cycleRepeatMode() },
                onToggleFavorite = viewModel::toggleFavorite,
                onAddToPlaylist = { trackForPlaylistDialog = it },
                onSelectAnimationStyle = viewModel::setAnimationStyle,
                onOpenEqualizer = {
                    isNowPlayingExpanded = false
                    viewModel.navigateTo(AppDestination.EQUALIZER)
                },
                onSelectQueueIndex = { idx -> viewModel.playbackController.playIndex(idx) }
            )
        }

        // Modern Animated Startup Intro
        AnimatedVisibility(
            visible = showSplash,
            exit = fadeOut(animationSpec = tween(380)) + scaleOut(targetScale = 1.06f, animationSpec = tween(380))
        ) {
            PulseSplashIntro(onFinished = { showSplash = false })
        }
    }

    // Add to Playlist Dialog
    trackForPlaylistDialog?.let { targetTrack ->
        AddToPlaylistDialog(
            track = targetTrack,
            playlists = libraryState.playlists,
            onDismiss = { trackForPlaylistDialog = null },
            onSelectPlaylist = { pl ->
                viewModel.addTrackToPlaylist(pl.id, pl.name, targetTrack)
                trackForPlaylistDialog = null
            },
            onCreateNewPlaylist = {
                showCreatePlaylistForTrack = true
            }
        )
    }

    if (showCreatePlaylistForTrack) {
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylistForTrack = false },
            onConfirm = { newName ->
                viewModel.createPlaylist(newName)
                showCreatePlaylistForTrack = false
            }
        )
    }
}
