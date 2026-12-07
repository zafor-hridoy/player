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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.model.AudioTrack
import com.example.playback.PlaybackService
import com.example.ui.AppDestination
import com.example.ui.LibraryTab
import com.example.ui.MainViewModel
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.AnimatedWaveformIndicator
import com.example.ui.components.CreatePlaylistDialog
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.PulseSidebarDrawer
import com.example.ui.components.PulseSnackbarOverlay
import com.example.ui.components.PulseSplashIntro
import com.example.ui.components.SongInfoDialog
import com.example.ui.components.TrackActionsBottomSheet
import com.example.ui.screens.AlbumsTabContent
import com.example.ui.screens.EqualizerBottomSheet
import com.example.ui.screens.FavoritesScreen
import com.example.ui.screens.FoldersTabContent
import com.example.ui.screens.NowPlayingSheet
import com.example.ui.screens.PlaylistsTabContent
import com.example.ui.screens.PortalDownloaderScreen
import com.example.ui.screens.SongsTabContent
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.DarkBg
import com.example.ui.theme.LightBg
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseThemeTokens
import com.example.ui.theme.PulseWaveTheme
import com.example.ui.theme.pressScale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.hypot

class MainActivity : ComponentActivity() {

    private val openNowPlayingFromNotif = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.getBooleanExtra(PlaybackService.EXTRA_OPEN_NOW_PLAYING, false) == true) {
            openNowPlayingFromNotif.value = true
        }
        setContent {
            val viewModel: MainViewModel = viewModel()
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            val openNowPlayingRequest by openNowPlayingFromNotif.collectAsStateWithLifecycle()

            PulseWaveTheme(themeMode = prefs.themeMode) {
                PulseWaveRoot(
                    viewModel = viewModel,
                    openNowPlayingRequest = openNowPlayingRequest,
                    onConsumeOpenNowPlayingRequest = { openNowPlayingFromNotif.value = false }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(PlaybackService.EXTRA_OPEN_NOW_PLAYING, false)) {
            openNowPlayingFromNotif.value = true
        }
    }
}

private data class TrackMenuContext(
    val track: AudioTrack,
    val extraLabel: String? = null,
    val extraAction: (() -> Unit)? = null
)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun PulseWaveRoot(
    viewModel: MainViewModel,
    openNowPlayingRequest: Boolean,
    onConsumeOpenNowPlayingRequest: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val eqState by viewModel.equalizerState.collectAsStateWithLifecycle()
    val customPresets by viewModel.customEqPresets.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val destination by viewModel.currentDestination.collectAsStateWithLifecycle()
    val isEqSheetOpen by viewModel.isEqualizerSheetOpen.collectAsStateWithLifecycle()
    val requestedAlbumName by viewModel.requestedAlbumName.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val downloadTasks by viewModel.downloadTasks.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    var showSplash by remember { mutableStateOf(true) }
    var isSearchVisible by remember { mutableStateOf(false) }
    var isNowPlayingExpanded by remember { mutableStateOf(false) }
    var trackMenuContext by remember { mutableStateOf<TrackMenuContext?>(null) }
    var songInfoTrack by remember { mutableStateOf<AudioTrack?>(null) }
    var trackForPlaylistDialog by remember { mutableStateOf<AudioTrack?>(null) }
    var showCreatePlaylistForTrack by remember { mutableStateOf(false) }

    // Theme circular reveal state (450ms emphasized expanding from tap point)
    var revealOrigin by remember { mutableStateOf(Offset.Zero) }
    var revealOldBg by remember { mutableStateOf<Color?>(null) }
    val revealProgress = remember { Animatable(1f) }
    val systemDark = isSystemInDarkTheme()
    val isCurrentlyDark = when (prefs.themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> systemDark
    }

    fun switchThemeWithReveal(nextMode: AppThemeMode, origin: Offset) {
        val nextDark = when (nextMode) {
            AppThemeMode.DARK -> true
            AppThemeMode.LIGHT -> false
            AppThemeMode.SYSTEM -> systemDark
        }
        if (nextDark == isCurrentlyDark || reducedMotion) {
            viewModel.setThemeMode(nextMode)
            return
        }
        revealOldBg = if (isCurrentlyDark) DarkBg else LightBg
        revealOrigin = origin
        viewModel.setThemeMode(nextMode)
        scope.launch {
            revealProgress.snapTo(0f)
            revealProgress.animateTo(1f, MotionTokens.emphasizedTween(MotionTokens.Theme))
            revealOldBg = null
        }
    }

    // Open Now Playing directly when user taps the system media notification
    LaunchedEffect(openNowPlayingRequest, playerState.currentTrack) {
        if (openNowPlayingRequest && playerState.currentTrack != null) {
            isNowPlayingExpanded = true
            showSplash = false
            onConsumeOpenNowPlayingRequest()
        }
    }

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

    val currentHasAudioPermission by rememberUpdatedState(libraryState.hasAudioPermission)

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(context, audioPermission) ==
                    PackageManager.PERMISSION_GRANTED
                if (granted != currentHasAudioPermission) {
                    viewModel.onPermissionUpdated(granted)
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

    LaunchedEffect(playerState.playbackError) {
        playerState.playbackError?.let { err ->
            viewModel.showSnackbar(err)
            viewModel.playbackController.clearError()
        }
    }

    if (isSearchVisible && !drawerState.isOpen && !isNowPlayingExpanded && destination == AppDestination.LIBRARY) {
        BackHandler {
            viewModel.setSearchQuery("")
            isSearchVisible = false
        }
    }

    if (drawerState.isOpen) {
        BackHandler {
            scope.launch { drawerState.close() }
        }
    }

    val hasMiniPlayer = playerState.currentTrack != null && !isNowPlayingExpanded

    SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
        val sharedScope = this

        Box(modifier = Modifier.fillMaxSize()) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                scrimColor = Color.Black.copy(alpha = 0.50f),
                gesturesEnabled = destination == AppDestination.LIBRARY && !isNowPlayingExpanded && !showSplash,
                drawerContent = {
                    PulseSidebarDrawer(
                        isOpen = drawerState.isOpen,
                        currentDestination = destination,
                        isEqualizerOpen = isEqSheetOpen,
                        isScanning = libraryState.isScanning,
                        themeMode = prefs.themeMode,
                        totalTracksCount = libraryState.allTracks.size,
                        favoritesCount = libraryState.favoriteTracks.size,
                        onSelectDestination = { dest ->
                            viewModel.navigateTo(dest)
                            scope.launch { drawerState.close() }
                        },
                        onOpenEqualizer = {
                            scope.launch { drawerState.close() }
                            viewModel.openEqualizerSheet()
                        },
                        onRescanLibrary = {
                            viewModel.refreshLibrary(announceResult = true)
                            scope.launch { drawerState.close() }
                        },
                        onImportAudioFiles = {
                            scope.launch { drawerState.close() }
                            safImportLauncher.launch(arrayOf("audio/*"))
                        },
                        onSelectTheme = { mode, tapOrigin ->
                            switchThemeWithReveal(mode, tapOrigin)
                        }
                    )
                }
            ) {
                Scaffold(
                    containerColor = tokens.bg
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(tokens.bg)
                    ) {
                        AnimatedContent(
                            targetState = destination,
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(tween(MotionTokens.ReducedFade)) togetherWith
                                        fadeOut(tween(MotionTokens.ReducedFade))
                                } else {
                                    fadeIn(MotionTokens.standardTween(MotionTokens.Base)) togetherWith
                                        fadeOut(MotionTokens.exitTween(MotionTokens.Base))
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(
                                    top = innerPadding.calculateTopPadding(),
                                    bottom = if (hasMiniPlayer) 0.dp else innerPadding.calculateBottomPadding()
                                ),
                            label = "destination_transition"
                        ) { activeDestination ->
                            when (activeDestination) {
                                AppDestination.LIBRARY -> {
                                    val tabs = LibraryTab.entries
                                    val pagerState = rememberPagerState(
                                        initialPage = selectedTab.ordinal,
                                        pageCount = { tabs.size }
                                    )

                                    LaunchedEffect(selectedTab) {
                                        if (pagerState.targetPage != selectedTab.ordinal) {
                                            pagerState.animateScrollToPage(selectedTab.ordinal)
                                        }
                                    }
                                    LaunchedEffect(pagerState.settledPage) {
                                        val settledTab = tabs[pagerState.settledPage]
                                        if (settledTab != selectedTab) {
                                            viewModel.selectTab(settledTab)
                                        }
                                    }

                                    Column(modifier = Modifier.fillMaxSize()) {
                                        // Top Bar (Hamburger morphs to back arrow when drawer open; Search expands in place)
                                        LibraryTopBar(
                                            isDrawerOpen = drawerState.isOpen,
                                            isSearchVisible = isSearchVisible,
                                            searchQuery = libraryState.searchQuery,
                                            isCurrentlyDark = isCurrentlyDark,
                                            isPlaying = playerState.isPlaying,
                                            eqEnabled = eqState.isEnabled,
                                            onOpenDrawer = { scope.launch { drawerState.open() } },
                                            onSearchQueryChange = viewModel::setSearchQuery,
                                            onOpenSearch = { isSearchVisible = true },
                                            onCloseSearch = {
                                                viewModel.setSearchQuery("")
                                                isSearchVisible = false
                                            },
                                            onToggleTheme = { origin ->
                                                switchThemeWithReveal(
                                                    if (isCurrentlyDark) AppThemeMode.LIGHT else AppThemeMode.DARK,
                                                    origin
                                                )
                                            },
                                            onOpenNowPlayingOrEq = {
                                                if (playerState.currentTrack != null) {
                                                    isNowPlayingExpanded = true
                                                } else {
                                                    viewModel.openEqualizerSheet()
                                                }
                                            },
                                            onOpenEqualizer = { viewModel.openEqualizerSheet() }
                                        )

                                        // Sliding Pill Tab Bar (accent 16% behind active label, follows swipe smoothly)
                                        SlidingPillTabRow(
                                            tabs = tabs,
                                            currentPage = pagerState.currentPage,
                                            pageOffsetFraction = pagerState.currentPageOffsetFraction,
                                            onSelectTab = { tab ->
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                viewModel.selectTab(tab)
                                            }
                                        )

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
                                                    isSearchActive = isSearchVisible,
                                                    onPlayTrack = viewModel::playTrack,
                                                    onShuffleAll = { tracks ->
                                                        if (tracks.isNotEmpty()) {
                                                            if (!playerState.shuffleEnabled) {
                                                                viewModel.toggleShuffle()
                                                            }
                                                            viewModel.playTrack(tracks.random(), tracks, "Songs")
                                                        }
                                                    },
                                                    onToggleFavorite = viewModel::toggleFavorite,
                                                    onOpenTrackMenu = { track ->
                                                        trackMenuContext = TrackMenuContext(track)
                                                    },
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
                                                    onOpenTrackMenu = { track, extraLabel, extraAction ->
                                                        trackMenuContext = TrackMenuContext(track, extraLabel, extraAction)
                                                    }
                                                )

                                                LibraryTab.ALBUMS -> AlbumsTabContent(
                                                    albums = libraryState.albums,
                                                    requestedAlbumName = requestedAlbumName,
                                                    onClearRequestedAlbum = viewModel::clearRequestedAlbum,
                                                    currentTrackUri = playerState.currentTrack?.contentUri,
                                                    isPlaying = playerState.isPlaying,
                                                    hasMiniPlayer = hasMiniPlayer,
                                                    onPlayTrack = viewModel::playTrack,
                                                    onToggleFavorite = viewModel::toggleFavorite,
                                                    onOpenTrackMenu = { track ->
                                                        trackMenuContext = TrackMenuContext(track)
                                                    }
                                                )

                                                LibraryTab.FOLDERS -> FoldersTabContent(
                                                    folders = libraryState.folders,
                                                    currentTrackUri = playerState.currentTrack?.contentUri,
                                                    isPlaying = playerState.isPlaying,
                                                    hasMiniPlayer = hasMiniPlayer,
                                                    onPlayTrack = viewModel::playTrack,
                                                    onToggleFavorite = viewModel::toggleFavorite,
                                                    onOpenTrackMenu = { track ->
                                                        trackMenuContext = TrackMenuContext(track)
                                                    }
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

                                AppDestination.FAVORITES -> FavoritesScreen(
                                    favoriteTracks = libraryState.favoriteTracks,
                                    currentTrackUri = playerState.currentTrack?.contentUri,
                                    isPlaying = playerState.isPlaying,
                                    hasMiniPlayer = hasMiniPlayer,
                                    onBack = { viewModel.navigateTo(AppDestination.LIBRARY) },
                                    onPlayTrack = viewModel::playTrack,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onOpenTrackMenu = { track ->
                                        trackMenuContext = TrackMenuContext(track)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Shared-Element Mini Player <-> Now Playing
            AnimatedVisibility(
                visible = hasMiniPlayer && !showSplash,
                enter = if (reducedMotion) {
                    fadeIn(tween(MotionTokens.ReducedFade))
                } else {
                    slideInVertically(
                        animationSpec = MotionTokens.emphasizedTween(MotionTokens.Slow),
                        initialOffsetY = { 72 }
                    ) + fadeIn(MotionTokens.emphasizedTween(MotionTokens.Slow))
                },
                exit = if (reducedMotion) {
                    fadeOut(tween(MotionTokens.ReducedFade))
                } else {
                    slideOutVertically(
                        animationSpec = MotionTokens.exitTween(MotionTokens.Base),
                        targetOffsetY = { 72 }
                    ) + fadeOut(MotionTokens.exitTween(MotionTokens.Base))
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                MiniPlayerBar(
                    playerState = playerState,
                    playbackPositionFlow = viewModel.playbackPositionMs,
                    sharedTransitionScope = sharedScope,
                    animatedVisibilityScope = this,
                    onTogglePlay = { viewModel.playbackController.togglePlayPause() },
                    onNext = { viewModel.playbackController.skipNext() },
                    onPrevious = { viewModel.playbackController.skipPrevious() },
                    onSwipeDownStop = { viewModel.stopAndHideMiniPlayerWithUndo() },
                    onExpand = { isNowPlayingExpanded = true }
                )
            }

            AnimatedVisibility(
                visible = isNowPlayingExpanded && playerState.currentTrack != null,
                enter = if (reducedMotion) {
                    fadeIn(tween(MotionTokens.ReducedFade))
                } else {
                    fadeIn(MotionTokens.emphasizedTween(MotionTokens.Slow))
                },
                exit = if (reducedMotion) {
                    fadeOut(tween(MotionTokens.ReducedFade))
                } else {
                    fadeOut(MotionTokens.exitTween(MotionTokens.Slow))
                }
            ) {
                NowPlayingSheet(
                    playerState = playerState,
                    playbackPositionFlow = viewModel.playbackPositionMs,
                    eqEnabled = eqState.isEnabled,
                    sharedTransitionScope = sharedScope,
                    animatedVisibilityScope = this,
                    onCollapse = { isNowPlayingExpanded = false },
                    onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                    onNext = { viewModel.playbackController.skipNext() },
                    onPrevious = { viewModel.playbackController.skipPrevious() },
                    onSeekTo = { viewModel.playbackController.seekTo(it) },
                    onToggleShuffle = { viewModel.toggleShuffle() },
                    onCycleRepeat = { viewModel.cycleRepeatMode() },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onAddToPlaylist = { trackForPlaylistDialog = it },
                    onGoToAlbum = { album -> viewModel.openAlbumFromTrack(album) },
                    onOpenEqualizerSheet = { viewModel.openEqualizerSheet() },
                    onSelectQueueIndex = { idx -> viewModel.playbackController.playIndex(idx) },
                    onMoveQueueItem = { from, to -> viewModel.moveQueueItem(from, to) },
                    onRemoveQueueIndex = { idx -> viewModel.removeQueueItemWithUndo(idx) },
                    onSetSleepTimerMinutes = { mins ->
                        viewModel.playbackController.setSleepTimerMinutes(mins)
                        viewModel.showSnackbar(if (mins == null) "Sleep timer off" else "Sleep timer set for $mins min")
                    },
                    onSetSleepTimerEndOfTrack = {
                        viewModel.playbackController.setSleepTimerEndOfTrack()
                        viewModel.showSnackbar("Stopping after current song")
                    }
                )
            }

            // Custom Calm Snackbar Overlay (sits above Mini Player, swipe to dismiss, 3s auto-dismiss)
            PulseSnackbarOverlay(
                message = snackbarMessage,
                hasMiniPlayer = hasMiniPlayer,
                onDismiss = viewModel::clearSnackbar,
                modifier = Modifier.align(Alignment.BottomCenter)
            )

            // Circular Theme Reveal Mask Overlay (450ms emphasized expanding from tap point)
            revealOldBg?.let { oldBg ->
                if (revealProgress.value < 1f) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val maxR = hypot(
                            maxOf(revealOrigin.x, size.width - revealOrigin.x),
                            maxOf(revealOrigin.y, size.height - revealOrigin.y)
                        )
                        val holeRadius = maxR * revealProgress.value
                        val fullRect = Path().apply {
                            addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
                        }
                        val hole = Path().apply {
                            addOval(
                                androidx.compose.ui.geometry.Rect(
                                    revealOrigin.x - holeRadius,
                                    revealOrigin.y - holeRadius,
                                    revealOrigin.x + holeRadius,
                                    revealOrigin.y + holeRadius
                                )
                            )
                        }
                        val mask = Path.combine(PathOperation.Difference, fullRect, hole)
                        drawPath(path = mask, color = oldBg)
                    }
                }
            }

            // Calm Startup Splash
            AnimatedVisibility(
                visible = showSplash,
                exit = fadeOut(MotionTokens.standardTween(MotionTokens.Base))
            ) {
                PulseSplashIntro(onFinished = { showSplash = false })
            }
        }
    }

    // Equalizer & FX Bottom Sheet (Interaction F)
    if (isEqSheetOpen) {
        EqualizerBottomSheet(
            eqState = eqState,
            customPresets = customPresets,
            onDismiss = { viewModel.closeEqualizerSheet() },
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
    }

    // Long-press / Overflow Track Action Bottom Sheet (Interaction G)
    trackMenuContext?.let { ctx ->
        TrackActionsBottomSheet(
            track = ctx.track,
            onDismiss = { trackMenuContext = null },
            onPlayNext = { viewModel.playNext(ctx.track) },
            onAddToQueue = { viewModel.addToQueue(ctx.track) },
            onAddToPlaylist = { trackForPlaylistDialog = ctx.track },
            onToggleFavorite = { viewModel.toggleFavorite(ctx.track) },
            onSongInfo = { songInfoTrack = ctx.track },
            onDelete = { viewModel.removeTrackWithUndo(ctx.track) },
            extraActionLabel = ctx.extraLabel,
            onExtraAction = ctx.extraAction
        )
    }

    songInfoTrack?.let { infoTarget ->
        SongInfoDialog(
            track = infoTarget,
            onDismiss = { songInfoTrack = null }
        )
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
            onCreateNewPlaylist = { showCreatePlaylistForTrack = true }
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

@Composable
private fun LibraryTopBar(
    isDrawerOpen: Boolean,
    isSearchVisible: Boolean,
    searchQuery: String,
    isCurrentlyDark: Boolean,
    isPlaying: Boolean,
    eqEnabled: Boolean,
    onOpenDrawer: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onToggleTheme: (Offset) -> Unit,
    onOpenNowPlayingOrEq: () -> Unit,
    onOpenEqualizer: () -> Unit
) {
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val focusRequester = remember { FocusRequester() }
    var themeBtnCenter by remember { mutableStateOf(Offset.Zero) }

    // Sun <-> Moon rotates 90° and crossfades (380ms)
    val themeIconRotation by animateFloatAsState(
        targetValue = if (isCurrentlyDark) 0f else 90f,
        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else MotionTokens.standardTween(MotionTokens.Slow),
        label = "theme_icon_rot"
    )
    // Hamburger morphs toward back arrow when drawer opens
    val menuRotation by animateFloatAsState(
        targetValue = if (isDrawerOpen) 180f else 0f,
        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else MotionTokens.standardTween(MotionTokens.Base),
        label = "hamburger_morph"
    )

    LaunchedEffect(isSearchVisible) {
        if (isSearchVisible) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = if (isSearchVisible) onCloseSearch else onOpenDrawer,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .pressScale()
                .testTag("open_drawer_button")
        ) {
            AnimatedContent(
                targetState = isSearchVisible || isDrawerOpen,
                transitionSpec = {
                    fadeIn(MotionTokens.standardTween(MotionTokens.Fast)) togetherWith
                        fadeOut(MotionTokens.exitTween(MotionTokens.Fast))
                },
                label = "nav_icon_morph"
            ) { showBack ->
                Icon(
                    imageVector = if (showBack) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Menu,
                    contentDescription = if (showBack) "Back" else "Open menu",
                    tint = tokens.textPrimary,
                    modifier = Modifier.graphicsLayer {
                        rotationZ = if (!isSearchVisible) menuRotation else 0f
                    }
                )
            }
        }

        AnimatedContent(
            targetState = isSearchVisible,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(MotionTokens.ReducedFade)) togetherWith
                        fadeOut(tween(MotionTokens.ReducedFade))
                } else {
                    fadeIn(MotionTokens.standardTween(MotionTokens.Base)) togetherWith
                        fadeOut(MotionTokens.exitTween(MotionTokens.Fast))
                }
            },
            modifier = Modifier.weight(1f),
            label = "topbar_search_expand"
        ) { searching ->
            if (searching) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp)
                        .clip(RoundedCornerShape(PulseRadius.Field))
                        .background(tokens.surfaceRaised)
                        .border(1.dp, tokens.accent, RoundedCornerShape(PulseRadius.Field))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = tokens.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search songs, artists, folders",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.textSecondary
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = tokens.textPrimary),
                            cursorBrush = SolidColor(tokens.accent),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .testTag("search_input")
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = tokens.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "PulseWave",
                        style = MaterialTheme.typography.titleLarge,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    )

                    IconButton(
                        onClick = { onToggleTheme(themeBtnCenter) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .pressScale()
                            .onGloballyPositioned { coords ->
                                val pos = coords.positionInRoot()
                                themeBtnCenter = Offset(
                                    pos.x + coords.size.width / 2f,
                                    pos.y + coords.size.height / 2f
                                )
                            }
                            .testTag("topbar_theme_toggle")
                    ) {
                        AnimatedContent(
                            targetState = isCurrentlyDark,
                            transitionSpec = {
                                fadeIn(MotionTokens.standardTween(MotionTokens.Slow)) togetherWith
                                    fadeOut(MotionTokens.exitTween(MotionTokens.Slow))
                            },
                            label = "sun_moon_crossfade"
                        ) { dark ->
                            Icon(
                                imageVector = if (dark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = "Switch theme",
                                tint = tokens.textSecondary,
                                modifier = Modifier.graphicsLayer { rotationZ = themeIconRotation }
                            )
                        }
                    }

                    IconButton(
                        onClick = onOpenSearch,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .pressScale()
                            .testTag("search_toggle_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search library",
                            tint = tokens.textSecondary
                        )
                    }

                    // Visualizer icon: bars bounce ONLY while playing (Section 5F)
                    IconButton(
                        onClick = onOpenNowPlayingOrEq,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .pressScale()
                            .testTag("topbar_visualizer_btn")
                    ) {
                        AnimatedWaveformIndicator(
                            isPlaying = isPlaying,
                            color = if (isPlaying) tokens.accentAlt else tokens.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = onOpenEqualizer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .pressScale()
                            .testTag("topbar_eq_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Equalizer,
                            contentDescription = "Equalizer and FX",
                            tint = if (eqEnabled) tokens.accent else tokens.textSecondary
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tabs with shared sliding pill indicator (Section 5A):
 * One pill indicator (accent at 16% behind label, label turns accent) slides smoothly
 * between tabs following HorizontalPager swipe offset.
 */
@Composable
private fun SlidingPillTabRow(
    tabs: List<LibraryTab>,
    currentPage: Int,
    pageOffsetFraction: Float,
    onSelectTab: (LibraryTab) -> Unit
) {
    val tokens = PulseThemeTokens
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .height(44.dp)
    ) {
        val tabWidthDp = maxWidth / tabs.size
        val tabWidthPx = with(density) { tabWidthDp.toPx() }
        val continuousPage = (currentPage + pageOffsetFraction).coerceIn(0f, (tabs.size - 1).toFloat())

        // Shared sliding pill (accent at 16%)
        Box(
            modifier = Modifier
                .width(tabWidthDp)
                .fillMaxHeight()
                .padding(vertical = 3.dp, horizontal = 2.dp)
                .graphicsLayer {
                    translationX = continuousPage * tabWidthPx
                }
                .clip(RoundedCornerShape(PulseRadius.Field))
                .background(tokens.accent.copy(alpha = 0.16f))
        )

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { idx, tab ->
                val isSelected = idx == currentPage
                val labelColor by animateColorAsState(
                    targetValue = if (isSelected) tokens.accent else tokens.textSecondary,
                    animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                    label = "tab_label_$idx"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(PulseRadius.Field))
                        .clickable { onSelectTab(tab) }
                        .testTag("tab_${tab.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = labelColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}
