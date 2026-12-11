package com.example

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import android.view.animation.PathInterpolator
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.SortDirection
import com.example.data.local.SortField
import com.example.data.local.SortTabKey
import com.example.data.local.TabSortOrder
import com.example.data.media.DeletePromptMode
import com.example.data.media.DeleteRequestResult
import com.example.data.media.TrackAnalysisCoordinator
import com.example.data.model.AudioTrack
import com.example.data.model.AutoPlaylistKind
import com.example.data.model.canonicalContentUri
import com.example.diagnostics.JankStatsTracker
import com.example.downloader.EngineDownloadService
import com.example.playback.PlaybackService
import com.example.ui.AppDestination
import com.example.ui.LibraryTab
import com.example.ui.MainViewModel
import com.example.ui.brand.EncordeWordmark
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.CopiesBottomSheet
import com.example.ui.components.CreatePlaylistDialog
import com.example.ui.components.DeleteConfirmDialog
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.PulseSidebarDrawer
import com.example.ui.components.PulseSnackbarOverlay
import com.example.ui.components.SongInfoDialog
import com.example.ui.components.TopBarScrollBorder
import com.example.ui.components.TrackActionsBottomSheet
import androidx.paging.compose.collectAsLazyPagingItems
import com.example.ui.screens.AlbumsTabContent
import com.example.ui.screens.ArtistDetailScreen
import com.example.ui.screens.EqualizerBottomSheet
import com.example.ui.screens.FavoritesScreen
import com.example.ui.screens.FoldersTabContent
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.NowPlayingSheet
import com.example.ui.screens.PermissionFlowHost
import com.example.ui.screens.PlaylistsTabContent
import com.example.ui.screens.PortalDownloaderScreen
import com.example.ui.screens.RecentlyDeletedScreen
import com.example.ui.screens.SearchInputField
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SongsTabContent
import com.example.ui.screens.SortMenuButton
import com.example.ui.screens.rememberPermissionFlowController
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.DarkTokens
import com.example.ui.theme.LightTokens
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseSpace
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.PulseType
import com.example.ui.theme.PulseWaveTheme
import com.example.ui.theme.pressScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.hypot

class MainActivity : ComponentActivity() {

    private val openNowPlayingFromNotif = MutableStateFlow(false)
    private val openDownloadsFromNotif = MutableStateFlow(false)
    private val pendingSharedLink = MutableStateFlow<String?>(null)
    private val jankStatsTracker = JankStatsTracker()
    @Volatile
    private var libraryReady: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        val launchTimeMs = SystemClock.uptimeMillis()
        super.onCreate(savedInstanceState)

        splashScreen.setKeepOnScreenCondition {
            !libraryReady && (SystemClock.uptimeMillis() - launchTimeMs) < 1200L
        }
        splashScreen.setOnExitAnimationListener { provider ->
            val animatorScale = runCatching {
                Settings.Global.getFloat(
                    contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f
                )
            }.getOrDefault(1f)
            if (animatorScale == 0f) {
                provider.remove()
                return@setOnExitAnimationListener
            }
            val animators = mutableListOf<Animator>()
            val splashView = provider.view
            animators += ObjectAnimator.ofFloat(splashView, View.ALPHA, 1f, 0f)
            runCatching { provider.iconView }.getOrNull()?.let { iconView ->
                animators += ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 1.3f)
                animators += ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 1.3f)
                animators += ObjectAnimator.ofFloat(iconView, View.ALPHA, 1f, 0f)
            }
            AnimatorSet().apply {
                playTogether(animators)
                duration = 320L
                interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        provider.remove()
                    }

                    override fun onAnimationCancel(animation: Animator) {
                        provider.remove()
                    }
                })
                start()
            }
        }

        enableEdgeToEdge()
        handleIncomingIntent(intent)
        setContent {
            val viewModel: MainViewModel = viewModel()
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            val openNowPlayingRequest by openNowPlayingFromNotif.collectAsStateWithLifecycle()
            val openDownloadsRequest by openDownloadsFromNotif.collectAsStateWithLifecycle()
            val sharedLinkText by pendingSharedLink.collectAsStateWithLifecycle()

            PulseWaveTheme(themeMode = prefs.themeMode) {
                PulseWaveRoot(
                    viewModel = viewModel,
                    openNowPlayingRequest = openNowPlayingRequest,
                    onConsumeOpenNowPlayingRequest = { openNowPlayingFromNotif.value = false },
                    openDownloadsRequest = openDownloadsRequest,
                    onConsumeOpenDownloadsRequest = { openDownloadsFromNotif.value = false },
                    sharedLinkText = sharedLinkText,
                    onConsumeSharedLink = { pendingSharedLink.value = null },
                    onLibraryReady = { libraryReady = true },
                    onScreenChanged = jankStatsTracker::setScreen
                )
            }
        }
        jankStatsTracker.attach(this)
    }

    override fun onResume() {
        super.onResume()
        jankStatsTracker.setTrackingEnabled(true)
    }

    override fun onPause() {
        jankStatsTracker.setTrackingEnabled(false)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming == null) return
        if (incoming.getBooleanExtra(PlaybackService.EXTRA_OPEN_NOW_PLAYING, false)) {
            openNowPlayingFromNotif.value = true
        }
        if (incoming.getBooleanExtra(EngineDownloadService.EXTRA_OPEN_DOWNLOADS, false)) {
            openDownloadsFromNotif.value = true
        }
        if (incoming.action == Intent.ACTION_SEND &&
            (incoming.type == null || incoming.type?.startsWith("text/", ignoreCase = true) == true)
        ) {
            val sharedText = incoming.getStringExtra(Intent.EXTRA_TEXT)
                ?: incoming.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
                ?: ""
            pendingSharedLink.value = sharedText
        }
    }
}

private data class TrackMenuContext(
    val track: AudioTrack,
    val extraLabel: String? = null,
    val extraAction: (() -> Unit)? = null
)

private data class PendingIntentSenderDelete(
    val tracks: List<AudioTrack>,
    val mode: DeletePromptMode,
    val remainingTracks: List<AudioTrack> = emptyList()
)

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun PulseWaveRoot(
    viewModel: MainViewModel,
    openNowPlayingRequest: Boolean,
    onConsumeOpenNowPlayingRequest: () -> Unit,
    openDownloadsRequest: Boolean = false,
    onConsumeOpenDownloadsRequest: () -> Unit = {},
    sharedLinkText: String? = null,
    onConsumeSharedLink: () -> Unit = {},
    onLibraryReady: () -> Unit = {},
    onScreenChanged: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val eqState by viewModel.equalizerState.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val destination by viewModel.currentDestination.collectAsStateWithLifecycle()
    val isEqSheetOpen by viewModel.isEqualizerSheetOpen.collectAsStateWithLifecycle()
    val requestedAlbumName by viewModel.requestedAlbumName.collectAsStateWithLifecycle()
    val requestedFolderName by viewModel.requestedFolderName.collectAsStateWithLifecycle()
    val requestedPlaylistId by viewModel.requestedPlaylistId.collectAsStateWithLifecycle()
    val requestedAutoPlaylistKind by viewModel.requestedAutoPlaylistKind.collectAsStateWithLifecycle()
    val requestedArtistName by viewModel.requestedArtistName.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val hasLoadedPrefs by viewModel.hasLoadedPreferences.collectAsStateWithLifecycle()
    val hasLoadedCachedLibrary by viewModel.hasLoadedCachedLibrary.collectAsStateWithLifecycle()
    val downloadTasks by viewModel.downloadTasks.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val hiddenTracks by viewModel.hiddenTracks.collectAsStateWithLifecycle()
    val selectedTrackUris by viewModel.selectedTrackUris.collectAsStateWithLifecycle()
    val pendingDeleteTracks by viewModel.pendingDeleteTracks.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val searchFilter by viewModel.searchFilter.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQueryState.collectAsStateWithLifecycle()
    val externalSearchCommand by viewModel.externalSearchCommand.collectAsStateWithLifecycle()
    val trashedSongs by viewModel.trashedSongs.collectAsStateWithLifecycle()
    val isLoadingTrashedSongs by viewModel.isLoadingTrashedSongs.collectAsStateWithLifecycle()
    val weeklyHistorySummary by viewModel.weeklyHistorySummary.collectAsStateWithLifecycle()
    val historyPagingItems = viewModel.historyPagingFlow.collectAsLazyPagingItems()

    // Dismiss splash as soon as the Room-cached library (or permission prompt) is ready — never wait for a full MediaStore scan
    LaunchedEffect(hasLoadedPrefs, hasLoadedCachedLibrary, libraryState.hasAudioPermission) {
        if (hasLoadedPrefs && (hasLoadedCachedLibrary || !libraryState.hasAudioPermission)) {
            onLibraryReady()
        }
    }

    // Signal ViewModel once the first Compose frame has been scheduled/rendered so background
    // scanning, session restore, backfill, and search indexing start strictly after frame 1
    LaunchedEffect(Unit) {
        withFrameNanos { }
        viewModel.onFirstFrameRendered()
    }

    val rootEntrance = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            rootEntrance.snapTo(1f)
        } else {
            rootEntrance.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing)
            )
        }
    }

    var isSearchVisible by rememberSaveable { mutableStateOf(false) }
    var isSearchScrolled by remember { mutableStateOf(false) }
    var isSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var isRecentlyDeletedOpen by rememberSaveable { mutableStateOf(false) }
    var pendingTrashActionUris by remember { mutableStateOf<List<String>>(emptyList()) }
    var isNowPlayingExpanded by rememberSaveable { mutableStateOf(false) }
    var savedTabName by rememberSaveable { mutableStateOf(selectedTab.name) }
    var savedDestinationName by rememberSaveable { mutableStateOf(destination.name) }
    LaunchedEffect(Unit) {
        runCatching { LibraryTab.valueOf(savedTabName) }.getOrNull()?.let { restoredTab ->
            if (restoredTab != viewModel.selectedTab.value) {
                viewModel.selectTab(restoredTab)
            }
        }
        runCatching { AppDestination.valueOf(savedDestinationName) }.getOrNull()?.let { restoredDest ->
            if (restoredDest != viewModel.currentDestination.value) {
                viewModel.navigateTo(restoredDest)
            }
        }
    }
    LaunchedEffect(selectedTab) {
        savedTabName = selectedTab.name
    }
    LaunchedEffect(destination) {
        savedDestinationName = destination.name
    }
    var hasTriggeredNotifPromptThisSession by rememberSaveable { mutableStateOf(false) }
    var trackMenuContext by remember { mutableStateOf<TrackMenuContext?>(null) }
    var copiesSheetGroupId by remember { mutableStateOf<String?>(null) }
    var songInfoTrack by remember { mutableStateOf<AudioTrack?>(null) }
    var tracksForPlaylistDialog by remember { mutableStateOf<List<AudioTrack>>(emptyList()) }
    var showCreatePlaylistForTrack by remember { mutableStateOf(false) }

    // Hoisted per-tab scroll states so positions persist across tab and destination switches
    val songsListState = rememberLazyListState()
    val playlistsListState = rememberLazyListState()
    val albumsGridState = rememberLazyGridState()
    val foldersListState = rememberLazyListState()
    LaunchedEffect(songsListState, playlistsListState, albumsGridState, foldersListState) {
        snapshotFlow {
            songsListState.isScrollInProgress ||
                playlistsListState.isScrollInProgress ||
                albumsGridState.isScrollInProgress ||
                foldersListState.isScrollInProgress
        }
            .distinctUntilChanged()
            .collect { scrolling ->
                TrackAnalysisCoordinator.setInteractionActive(scrolling, "library_scroll")
            }
    }
    DisposableEffect(Unit) {
        onDispose {
            TrackAnalysisCoordinator.setInteractionActive(false, "library_scroll")
        }
    }
    var playlistsScrollTopTrigger by remember { mutableIntStateOf(0) }
    var albumsScrollTopTrigger by remember { mutableIntStateOf(0) }
    var foldersScrollTopTrigger by remember { mutableIntStateOf(0) }
    val activeLibraryScrolled by remember {
        derivedStateOf {
            when (selectedTab) {
                LibraryTab.SONGS ->
                    songsListState.firstVisibleItemIndex > 0 || songsListState.firstVisibleItemScrollOffset > 0
                LibraryTab.PLAYLISTS ->
                    playlistsListState.firstVisibleItemIndex > 0 || playlistsListState.firstVisibleItemScrollOffset > 0
                LibraryTab.ALBUMS ->
                    albumsGridState.firstVisibleItemIndex > 0 || albumsGridState.firstVisibleItemScrollOffset > 0
                LibraryTab.FOLDERS ->
                    foldersListState.firstVisibleItemIndex > 0 || foldersListState.firstVisibleItemScrollOffset > 0
            }
        }
    }

    // Section 10: Active system delete/trash IntentSender & API <= 28 write permission state
    var activeDeleteRequest by remember { mutableStateOf<PendingIntentSenderDelete?>(null) }
    var pendingLegacyWriteTracks by remember { mutableStateOf<List<AudioTrack>>(emptyList()) }

    // Section 12: Predictive back progress values (0f..1f)
    var settingsBackProgress by remember { mutableFloatStateOf(0f) }
    var artistBackProgress by remember { mutableFloatStateOf(0f) }

    val selectionMode = selectedTrackUris.isNotEmpty()
    LaunchedEffect(isSearchVisible, selectionMode) {
        if (!isSearchVisible || selectionMode) {
            isSearchScrolled = false
        }
    }
    val sharedAxisSlidePx = remember(density) { with(density) { 30.dp.toPx().toInt() } }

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
    LaunchedEffect(isCurrentlyDark) {
        viewModel.playbackController.setDarkTheme(isCurrentlyDark)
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
        revealOldBg = if (isCurrentlyDark) DarkTokens.canvas else LightTokens.canvas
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
            onLibraryReady()
            onConsumeOpenNowPlayingRequest()
        }
    }

    // Open Downloads directly when user taps the ongoing download notification
    LaunchedEffect(openDownloadsRequest) {
        if (openDownloadsRequest) {
            isSettingsOpen = false
            isRecentlyDeletedOpen = false
            isNowPlayingExpanded = false
            viewModel.clearRequestedArtist()
            viewModel.navigateTo(AppDestination.PORTAL_DOWNLOADER)
            onLibraryReady()
            onConsumeOpenDownloadsRequest()
        }
    }

    // Route "Share -> Encorde" links straight to the Downloads screen
    LaunchedEffect(sharedLinkText) {
        if (sharedLinkText != null) {
            isSettingsOpen = false
            isRecentlyDeletedOpen = false
            isNowPlayingExpanded = false
            viewModel.clearRequestedArtist()
            viewModel.navigateTo(AppDestination.PORTAL_DOWNLOADER)
            onLibraryReady()
        }
    }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val initialAudioGranted = remember {
        ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
    }
    val permissionController = rememberPermissionFlowController(initialGranted = initialAudioGranted)

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val audioGranted = granted ||
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        val shouldShowRationale = (context as? Activity)?.let { activity ->
            ActivityCompat.shouldShowRequestPermissionRationale(activity, audioPermission)
        } ?: false
        permissionController.onPermissionResult(
            granted = audioGranted,
            shouldShowRationale = shouldShowRationale
        )
        viewModel.onPermissionUpdated(audioGranted)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.markPostNotificationsPrompted()
        if (!granted) {
            viewModel.showSnackbar("Allow notifications to control music from the lock screen")
        }
    }

    val safImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        viewModel.importAudioFiles(uris)
    }

    // Section 10b: Untrash Undo launcher (API 30+)
    val untrashLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        if (activityResult.resultCode == Activity.RESULT_OK) {
            viewModel.onUntrashSucceeded()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.untrashIntentEvents.collect { sender ->
            runCatching {
                untrashLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }
        }
    }

    val trashRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        val uris = pendingTrashActionUris
        pendingTrashActionUris = emptyList()
        viewModel.onRestoreTrashedCompleted(activityResult.resultCode, uris)
    }

    val trashPermanentDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        val uris = pendingTrashActionUris
        pendingTrashActionUris = emptyList()
        viewModel.onPermanentDeleteTrashedCompleted(activityResult.resultCode, uris)
    }

    LaunchedEffect(Unit) {
        viewModel.openRecentlyDeletedEvents.collect {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                isSettingsOpen = false
                isNowPlayingExpanded = false
                viewModel.clearRequestedArtist()
                scope.launch { drawerState.close() }
                isRecentlyDeletedOpen = true
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.trashRestoreIntentEvents.collect { (sender, uris) ->
            pendingTrashActionUris = uris
            runCatching {
                trashRestoreLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }.onFailure {
                pendingTrashActionUris = emptyList()
                viewModel.showSnackbar("Couldn't restore selected songs")
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.trashPermanentDeleteIntentEvents.collect { (sender, uris) ->
            pendingTrashActionUris = uris
            runCatching {
                trashPermanentDeleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }.onFailure {
                pendingTrashActionUris = emptyList()
                viewModel.showSnackbar("Couldn't delete selected songs")
            }
        }
    }

    // Helper declared via lateinit holder to dispatch DeleteRequestResult cleanly
    lateinit var handleDeleteResult: (DeleteRequestResult) -> Unit

    val deleteIntentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        val req = activeDeleteRequest
        activeDeleteRequest = null
        if (req != null) {
            val next = viewModel.onDeviceDeleteIntentResult(
                resultCode = activityResult.resultCode,
                tracks = req.tracks,
                mode = req.mode,
                remainingTracks = req.remainingTracks
            )
            handleDeleteResult(next)
        }
    }

    val legacyWritePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val tracks = pendingLegacyWriteTracks
        pendingLegacyWriteTracks = emptyList()
        if (granted && tracks.isNotEmpty()) {
            handleDeleteResult(viewModel.beginDeviceDelete(tracks))
        } else if (!granted && tracks.isNotEmpty()) {
            viewModel.onDeviceDeleteCancelled()
        }
    }

    handleDeleteResult = { result ->
        when (result) {
            is DeleteRequestResult.LaunchIntentSender -> {
                activeDeleteRequest = PendingIntentSenderDelete(
                    tracks = result.tracks,
                    mode = result.mode,
                    remainingTracks = result.remainingTracksAfterCurrent
                )
                runCatching {
                    deleteIntentSenderLauncher.launch(
                        IntentSenderRequest.Builder(result.intentSender).build()
                    )
                }.onFailure {
                    activeDeleteRequest = null
                    viewModel.onDeviceDeleteFailed(result.tracks.firstOrNull()?.title ?: "song")
                }
            }
            is DeleteRequestResult.RequestLegacyWritePermission -> {
                pendingLegacyWriteTracks = result.tracks
                legacyWritePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
            is DeleteRequestResult.Completed -> {
                viewModel.commitDeletedTracks(
                    deletedTracks = result.deletedTracks,
                    canUndoTrash = result.canUndoTrash,
                    failedTrack = result.failedTrack
                )
            }
            DeleteRequestResult.Cancelled -> {
                viewModel.onDeviceDeleteCancelled()
            }
            is DeleteRequestResult.Failed -> {
                viewModel.onDeviceDeleteFailed(result.failedTitle)
            }
        }
    }

    fun requestAudioPermission() {
        audioPermissionLauncher.launch(audioPermission)
    }

    fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
        runCatching { context.startActivity(intent) }
    }

    val currentHasAudioPermission by rememberUpdatedState(libraryState.hasAudioPermission)

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(context, audioPermission) ==
                    PackageManager.PERMISSION_GRANTED
                permissionController.onResumePermissionCheck(granted)
                if (granted != currentHasAudioPermission) {
                    viewModel.onPermissionUpdated(granted)
                }
            } else if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.persistPlaybackSnapshot()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        val audioGranted = ContextCompat.checkSelfPermission(context, audioPermission) ==
            PackageManager.PERMISSION_GRANTED
        viewModel.onPermissionUpdated(audioGranted)
    }

    // Request POST_NOTIFICATIONS on Android 13+ the first time the user plays a song (not at launch)
    LaunchedEffect(playerState.isPlaying, hasLoadedPrefs, prefs.hasPromptedPostNotifications) {
        if (playerState.isPlaying &&
            hasLoadedPrefs &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !prefs.hasPromptedPostNotifications &&
            !hasTriggeredNotifPromptThisSession
        ) {
            hasTriggeredNotifPromptThisSession = true
            val notifGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (notifGranted) {
                viewModel.markPostNotificationsPrompted()
            } else {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(playerState.playbackError) {
        playerState.playbackError?.let { err ->
            viewModel.showSnackbar(err)
            viewModel.playbackController.clearError()
        }
    }

    if (selectionMode) {
        BackHandler {
            viewModel.clearSelection()
        }
    }

    if (isSearchVisible && !drawerState.isOpen && !isNowPlayingExpanded && !isSettingsOpen && !isRecentlyDeletedOpen && requestedArtistName == null && destination == AppDestination.LIBRARY) {
        PredictiveBackHandler { progressFlow ->
            try {
                progressFlow.collect { }
                keyboardController?.hide()
                viewModel.applyExternalSearchQuery("")
                isSearchVisible = false
            } catch (_: CancellationException) {
            }
        }
    }

    if (drawerState.isOpen) {
        BackHandler {
            scope.launch { drawerState.close() }
        }
    }

    val hasMiniPlayer = playerState.currentTrack != null && !isNowPlayingExpanded
    val isDrawerShowing = drawerState.isOpen || drawerState.targetValue == DrawerValue.Open
    val showMiniPlayer = hasMiniPlayer && !isDrawerShowing

    val activeScreenName = when {
        !libraryState.hasAudioPermission -> "Permission"
        isNowPlayingExpanded && playerState.currentTrack != null -> "NowPlaying"
        isEqSheetOpen -> "Equalizer"
        isRecentlyDeletedOpen -> "RecentlyDeleted"
        isSettingsOpen -> "Settings"
        requestedArtistName != null -> "ArtistDetail"
        isSearchVisible && !selectionMode && destination == AppDestination.LIBRARY -> "Search"
        destination == AppDestination.PORTAL_DOWNLOADER -> "Downloads"
        destination == AppDestination.FAVORITES -> "Favorites"
        destination == AppDestination.HISTORY -> "History"
        else -> "Library:${selectedTab.title}"
    }
    LaunchedEffect(activeScreenName) {
        onScreenChanged(activeScreenName)
    }

    val isRootAnimating by remember {
        derivedStateOf { rootEntrance.value < 0.999f }
    }
    SharedTransitionLayout(
        modifier = Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .then(
                if (isRootAnimating) {
                    Modifier.graphicsLayer {
                        val p = rootEntrance.value
                        alpha = p
                        val s = 0.97f + 0.03f * p
                        scaleX = s
                        scaleY = s
                    }
                } else {
                    Modifier
                }
            )
    ) {
        val sharedScope = this

        Box(modifier = Modifier.fillMaxSize()) {
            PermissionFlowHost(
                controller = permissionController,
                hasAudioPermission = libraryState.hasAudioPermission,
                isScanning = libraryState.isScanning,
                discoveredSongCount = maxOf(libraryState.scanProgressCount, libraryState.allTracks.size),
                onRequestPermission = { requestAudioPermission() },
                onOpenSettings = { openAppSettings() }
            ) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                scrimColor = tokens.scrim,
                gesturesEnabled = destination == AppDestination.LIBRARY && !isNowPlayingExpanded && !isSettingsOpen && !isRecentlyDeletedOpen && requestedArtistName == null && !selectionMode,
                drawerContent = {
                    PulseSidebarDrawer(
                        isOpen = drawerState.isOpen,
                        currentDestination = destination,
                        isEqualizerOpen = isEqSheetOpen,
                        isSettingsOpen = isSettingsOpen,
                        isScanning = libraryState.isScanning,
                        themeMode = prefs.themeMode,
                        totalTracksCount = libraryState.allTracks.size,
                        favoritesCount = libraryState.favoriteTracks.size,
                        recentlyPlayedTracks = libraryState.recentlyPlayedTracks,
                        hasMiniPlayer = hasMiniPlayer,
                        onSelectDestination = { dest ->
                            // Section 12: Close drawer and navigate simultaneously
                            isSettingsOpen = false
                            isRecentlyDeletedOpen = false
                            viewModel.clearRequestedArtist()
                            viewModel.navigateTo(dest)
                            scope.launch { drawerState.close() }
                        },
                        onOpenEqualizer = {
                            viewModel.openEqualizerSheet()
                            scope.launch { drawerState.close() }
                        },
                        onOpenSettings = {
                            isRecentlyDeletedOpen = false
                            isSettingsOpen = true
                            scope.launch { drawerState.close() }
                        },
                        onRescanLibrary = {
                            viewModel.refreshLibrary(announceResult = true)
                            scope.launch { drawerState.close() }
                        },
                        onImportAudioFiles = {
                            scope.launch { drawerState.close() }
                            safImportLauncher.launch(arrayOf("audio/*"))
                        },
                        onPlayRecentTrack = { track ->
                            viewModel.playTrack(
                                track = track,
                                queue = libraryState.recentlyPlayedTracks.ifEmpty { listOf(track) },
                                sourceLabel = "Recently played"
                            )
                            scope.launch { drawerState.close() }
                        },
                        onSeeAllRecentlyPlayed = {
                            isSettingsOpen = false
                            isRecentlyDeletedOpen = false
                            viewModel.clearRequestedArtist()
                            viewModel.navigateTo(AppDestination.HISTORY)
                            scope.launch { drawerState.close() }
                        },
                        onSelectTheme = { mode, tapOrigin ->
                            switchThemeWithReveal(mode, tapOrigin)
                        }
                    )
                }
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                Scaffold(
                    containerColor = tokens.canvas
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                    ) {
                        if (tokens.isDark) {
                            PulseSignatureGlowBackdrop()
                        }
                        // Section 12: Shared-axis X (30dp slide + fade, 240ms FastOutSlowInEasing), reversed on back
                        AnimatedContent(
                            targetState = destination,
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(tween(MotionTokens.ReducedFade)) togetherWith
                                        fadeOut(tween(MotionTokens.ReducedFade))
                                } else {
                                    val isBackToLibrary = targetState == AppDestination.LIBRARY
                                    val enterOffset = if (isBackToLibrary) -sharedAxisSlidePx else sharedAxisSlidePx
                                    val exitOffset = if (isBackToLibrary) sharedAxisSlidePx else -sharedAxisSlidePx
                                    val spec = tween<Int>(durationMillis = 240, easing = FastOutSlowInEasing)
                                    val fadeSpec = tween<Float>(durationMillis = 240, easing = FastOutSlowInEasing)
                                    (slideInHorizontally(animationSpec = tween(240, easing = FastOutSlowInEasing)) { enterOffset } +
                                        fadeIn(animationSpec = fadeSpec)) togetherWith
                                        (slideOutHorizontally(animationSpec = tween(240, easing = FastOutSlowInEasing)) { exitOffset } +
                                            fadeOut(animationSpec = fadeSpec))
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

                                    LaunchedEffect(selectedTab, reducedMotion) {
                                        if (pagerState.targetPage != selectedTab.ordinal) {
                                            pagerState.animateScrollToPage(
                                                page = selectedTab.ordinal,
                                                animationSpec = if (reducedMotion) {
                                                    tween(MotionTokens.ReducedFade)
                                                } else {
                                                    tween(durationMillis = 180, easing = FastOutSlowInEasing)
                                                }
                                            )
                                        }
                                    }
                                    LaunchedEffect(pagerState.settledPage) {
                                        val settledTab = tabs[pagerState.settledPage]
                                        if (settledTab != selectedTab) {
                                            viewModel.selectTab(settledTab)
                                        }
                                    }

                                    val selectedTracks = remember(selectedTrackUris, libraryState.allTracks) {
                                        libraryState.allTracks.filter { it.contentUri in selectedTrackUris }
                                    }

                                    Column(modifier = Modifier.fillMaxSize()) {
                                        // Contextual multi-select bar OR standard LibraryTopBar
                                        AnimatedContent(
                                            targetState = selectionMode,
                                            transitionSpec = {
                                                val dur = if (reducedMotion) MotionTokens.ReducedFade else 180
                                                fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
                                            },
                                            label = "topbar_selection_switch"
                                        ) { inSelectionMode ->
                                            if (inSelectionMode) {
                                                SelectionTopBar(
                                                    selectedCount = selectedTrackUris.size,
                                                    onClose = { viewModel.clearSelection() },
                                                    onAddToPlaylist = {
                                                        tracksForPlaylistDialog = selectedTracks
                                                    },
                                                    onRemoveFromLibrary = {
                                                        viewModel.removeTracksFromLibrary(selectedTracks)
                                                    },
                                                    onDeleteFromDevice = {
                                                        viewModel.requestDeleteConfirmation(selectedTracks)
                                                    },
                                                    onSelectAll = {
                                                        viewModel.selectAllTracks(libraryState.filteredTracks)
                                                    }
                                                )
                                            } else {
                                                val activeSortTabKey = when (selectedTab) {
                                                    LibraryTab.SONGS -> SortTabKey.SONGS
                                                    LibraryTab.PLAYLISTS -> SortTabKey.PLAYLISTS
                                                    LibraryTab.ALBUMS -> SortTabKey.ALBUMS
                                                    LibraryTab.FOLDERS -> SortTabKey.FOLDERS
                                                }
                                                val hasCurrentTrack by remember {
                                                    derivedStateOf { playerState.currentTrack != null }
                                                }
                                                val onSelectSortRemembered = remember(activeSortTabKey, viewModel) {
                                                    { field: SortField, dir: SortDirection ->
                                                        viewModel.setSortForTab(activeSortTabKey, field, dir)
                                                    }
                                                }
                                                val onOpenDrawerRemembered = remember(scope, drawerState) {
                                                    {
                                                        scope.launch { drawerState.open() }
                                                        Unit
                                                    }
                                                }
                                                val onOpenSearchRemembered = remember {
                                                    { isSearchVisible = true }
                                                }
                                                val onCloseSearchRemembered = remember(keyboardController, viewModel) {
                                                    {
                                                        keyboardController?.hide()
                                                        viewModel.applyExternalSearchQuery("")
                                                        isSearchVisible = false
                                                    }
                                                }
                                                val onOpenNowPlayingRemembered = remember {
                                                    {
                                                        if (hasCurrentTrack) {
                                                            isNowPlayingExpanded = true
                                                        }
                                                    }
                                                }
                                                val onOpenEqualizerRemembered = remember(viewModel) {
                                                    { viewModel.openEqualizerSheet() }
                                                }
                                                val onOpenSettingsRemembered = remember {
                                                    { isSettingsOpen = true }
                                                }
                                                LibraryTopBar(
                                                    isDrawerOpen = drawerState.isOpen,
                                                    isSearchVisible = isSearchVisible,
                                                    searchQuery = searchQuery,
                                                    isCurrentlyDark = isCurrentlyDark,
                                                    hasCurrentTrack = hasCurrentTrack,
                                                    eqEnabled = eqState.isEnabled,
                                                    currentSort = prefs.sortForTab(activeSortTabKey),
                                                    onSelectSort = onSelectSortRemembered,
                                                    onOpenDrawer = onOpenDrawerRemembered,
                                                    onSearchQueryChange = viewModel::setSearchQuery,
                                                    onSubmitSearch = {
                                                        keyboardController?.hide()
                                                        viewModel.addRecentSearch(viewModel.searchQueryState.value)
                                                    },
                                                    onOpenSearch = onOpenSearchRemembered,
                                                    onCloseSearch = onCloseSearchRemembered,
                                                    onToggleTheme = { origin ->
                                                        switchThemeWithReveal(
                                                            if (isCurrentlyDark) AppThemeMode.LIGHT else AppThemeMode.DARK,
                                                            origin
                                                        )
                                                    },
                                                    onOpenNowPlaying = onOpenNowPlayingRemembered,
                                                    onOpenEqualizer = onOpenEqualizerRemembered,
                                                    onOpenSettings = onOpenSettingsRemembered,
                                                    externalSearchCommand = externalSearchCommand,
                                                    onSubmitSearchText = { submitted ->
                                                        keyboardController?.hide()
                                                        viewModel.addRecentSearch(submitted)
                                                    }
                                                )
                                            }
                                        }

                                        if (isSearchVisible && !selectionMode) {
                                            TopBarScrollBorder(isScrolled = isSearchScrolled)
                                        }

                                        // Section 11: Library fades out, SearchScreen fades in (220ms); back/close reverses
                                        AnimatedContent(
                                            targetState = isSearchVisible && !selectionMode,
                                            transitionSpec = {
                                                val dur = if (reducedMotion) MotionTokens.ReducedFade else 220
                                                fadeIn(tween(dur, easing = FastOutSlowInEasing)) togetherWith
                                                    fadeOut(tween(dur, easing = FastOutSlowInEasing))
                                            },
                                            modifier = Modifier.weight(1f),
                                            label = "library_search_fade"
                                        ) { showingSearch ->
                                            if (showingSearch) {
                                                SearchScreen(
                                                    query = searchQuery,
                                                    results = searchResults,
                                                    activeFilter = searchFilter,
                                                    recentSearches = prefs.recentSearches,
                                                    recentlyPlayedTracks = libraryState.recentlyPlayedTracks,
                                                    playCountByUri = libraryState.playCountByUri,
                                                    currentTrackUri = playerState.currentTrack?.contentUri,
                                                    isPlaying = playerState.isPlaying,
                                                    hasMiniPlayer = hasMiniPlayer,
                                                    onSelectFilter = viewModel::setSearchFilter,
                                                    onSelectRecentSearch = { recent ->
                                                        viewModel.applyExternalSearchQuery(recent)
                                                    },
                                                    onRemoveRecentSearch = viewModel::removeRecentSearch,
                                                    onClearRecentSearches = viewModel::clearRecentSearches,
                                                    onPlaySongFromSearch = { track, queue ->
                                                        viewModel.addRecentSearch(searchQuery)
                                                        viewModel.playTrack(track, queue, "Search")
                                                    },
                                                    onPlayRecentTrack = { track ->
                                                        viewModel.playTrack(
                                                            track,
                                                            libraryState.recentlyPlayedTracks.ifEmpty { listOf(track) },
                                                            "Recently played"
                                                        )
                                                    },
                                                    onOpenTrackMenu = { track ->
                                                        trackMenuContext = TrackMenuContext(track)
                                                    },
                                                    onOpenArtist = { artist ->
                                                        viewModel.addRecentSearch(searchQuery)
                                                        viewModel.openArtistDetail(artist.name)
                                                    },
                                                    onOpenAlbum = { album ->
                                                        viewModel.addRecentSearch(searchQuery)
                                                        isSearchVisible = false
                                                        viewModel.applyExternalSearchQuery("")
                                                        viewModel.openAlbumFromTrack(album.name)
                                                    },
                                                    onOpenFolder = { folder ->
                                                        viewModel.addRecentSearch(searchQuery)
                                                        isSearchVisible = false
                                                        viewModel.applyExternalSearchQuery("")
                                                        viewModel.openFolderFromSearch(folder.folderName)
                                                    },
                                                    onOpenPlaylist = { playlist ->
                                                        viewModel.addRecentSearch(searchQuery)
                                                        isSearchVisible = false
                                                        viewModel.applyExternalSearchQuery("")
                                                        viewModel.openPlaylistFromSearch(playlist.id)
                                                    },
                                                    onRescanAudio = {
                                                        viewModel.refreshLibrary(announceResult = true)
                                                    },
                                                    onScrolledChanged = { isSearchScrolled = it }
                                                )
                                            } else {
                                                Column(modifier = Modifier.fillMaxSize()) {
                                                    // Sliding Pill Tab Bar
                                                    SlidingPillTabRow(
                                                        tabs = tabs,
                                                        currentPage = pagerState.currentPage,
                                                        pageOffsetFraction = pagerState.currentPageOffsetFraction,
                                                        onSelectTab = { tab ->
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            if (tab != selectedTab) {
                                                                viewModel.selectTab(tab)
                                                            } else {
                                                                when (tab) {
                                                                    LibraryTab.SONGS -> scope.launch {
                                                                        songsListState.animateScrollToItem(0)
                                                                    }
                                                                    LibraryTab.PLAYLISTS -> playlistsScrollTopTrigger++
                                                                    LibraryTab.ALBUMS -> albumsScrollTopTrigger++
                                                                    LibraryTab.FOLDERS -> foldersScrollTopTrigger++
                                                                }
                                                            }
                                                        }
                                                    )
                                                    TopBarScrollBorder(isScrolled = activeLibraryScrolled)

                                                    // Section 12: HorizontalPager with beyondViewportPageCount = 1
                                                    HorizontalPager(
                                                        state = pagerState,
                                                        beyondViewportPageCount = 1,
                                                        modifier = Modifier.weight(1f)
                                                    ) { page ->
                                                        when (tabs[page]) {
                                                            LibraryTab.SONGS -> SongsTabContent(
                                                                libraryState = libraryState,
                                                                sortOrder = prefs.songsSort,
                                                                onChangeSort = { field, dir ->
                                                                    viewModel.setSortForTab(SortTabKey.SONGS, field, dir)
                                                                },
                                                                currentTrackUri = playerState.currentTrack?.contentUri,
                                                                isPlaying = playerState.isPlaying,
                                                                hasMiniPlayer = hasMiniPlayer,
                                                                isSearchActive = false,
                                                                selectionMode = selectionMode,
                                                                selectedTrackUris = selectedTrackUris,
                                                                onLongPressTrack = { track ->
                                                                    viewModel.startSelection(track.contentUri)
                                                                },
                                                                onToggleSelectTrack = { track ->
                                                                    viewModel.toggleTrackSelection(track.contentUri)
                                                                },
                                                                onPlayTrack = viewModel::playTrack,
                                                                onPlayAll = { tracks ->
                                                                    viewModel.playAllTracks(tracks, "Songs")
                                                                },
                                                                onShuffleAll = { tracks ->
                                                                    viewModel.shuffleTracks(tracks, "Songs")
                                                                },
                                                                onToggleFavorite = viewModel::toggleFavorite,
                                                                onOpenTrackMenu = { track ->
                                                                    trackMenuContext = TrackMenuContext(track)
                                                                },
                                                                onGrantPermission = { requestAudioPermission() },
                                                                onOpenSettings = {
                                                                    val intent = Intent(
                                                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                                        Uri.fromParts("package", context.packageName, null)
                                                                    )
                                                                    context.startActivity(intent)
                                                                },
                                                                onImportFiles = { safImportLauncher.launch(arrayOf("audio/*")) },
                                                                onOpenDownloader = { viewModel.navigateTo(AppDestination.PORTAL_DOWNLOADER) },
                                                                listState = songsListState
                                                            )

                                                            LibraryTab.PLAYLISTS -> PlaylistsTabContent(
                                                                playlists = libraryState.playlists,
                                                                autoPlaylists = libraryState.autoPlaylists,
                                                                playCountByUri = libraryState.playCountByUri,
                                                                mostPlayedCountByUri = libraryState.mostPlayedCountByUri,
                                                                sortOrder = prefs.playlistsSort,
                                                                onChangeSort = { field, dir ->
                                                                    viewModel.setSortForTab(SortTabKey.PLAYLISTS, field, dir)
                                                                },
                                                                requestedPlaylistId = requestedPlaylistId,
                                                                onClearRequestedPlaylist = viewModel::clearRequestedPlaylist,
                                                                requestedAutoPlaylistKind = requestedAutoPlaylistKind,
                                                                onClearRequestedAutoPlaylist = viewModel::clearRequestedAutoPlaylist,
                                                                currentTrackUri = playerState.currentTrack?.contentUri,
                                                                isPlaying = playerState.isPlaying,
                                                                hasMiniPlayer = hasMiniPlayer,
                                                                onCreatePlaylist = viewModel::createPlaylist,
                                                                onRenamePlaylist = viewModel::renamePlaylist,
                                                                onDeletePlaylist = viewModel::deletePlaylistWithUndo,
                                                                onRemoveTrackFromPlaylist = viewModel::removeTrackFromPlaylist,
                                                                onReorderPlaylistTracks = viewModel::reorderPlaylistTracks,
                                                                onPlayTrack = viewModel::playTrack,
                                                                onPlayAllTracks = viewModel::playAllTracks,
                                                                onShuffleTracks = viewModel::shuffleTracks,
                                                                onToggleFavorite = viewModel::toggleFavorite,
                                                                onOpenTrackMenu = { track, extraLabel, extraAction ->
                                                                    trackMenuContext = TrackMenuContext(track, extraLabel, extraAction)
                                                                },
                                                                listState = playlistsListState,
                                                                scrollToTopTrigger = playlistsScrollTopTrigger
                                                            )

                                                            LibraryTab.ALBUMS -> AlbumsTabContent(
                                                                albums = libraryState.albums,
                                                                playCountByUri = libraryState.playCountByUri,
                                                                sortOrder = prefs.albumsSort,
                                                                onChangeSort = { field, dir ->
                                                                    viewModel.setSortForTab(SortTabKey.ALBUMS, field, dir)
                                                                },
                                                                requestedAlbumName = requestedAlbumName,
                                                                onClearRequestedAlbum = viewModel::clearRequestedAlbum,
                                                                currentTrackUri = playerState.currentTrack?.contentUri,
                                                                isPlaying = playerState.isPlaying,
                                                                hasMiniPlayer = hasMiniPlayer,
                                                                onPlayTrack = viewModel::playTrack,
                                                                onPlayAllTracks = viewModel::playAllTracks,
                                                                onShuffleTracks = viewModel::shuffleTracks,
                                                                onToggleFavorite = viewModel::toggleFavorite,
                                                                onOpenTrackMenu = { track ->
                                                                    trackMenuContext = TrackMenuContext(track)
                                                                },
                                                                gridState = albumsGridState,
                                                                scrollToTopTrigger = albumsScrollTopTrigger
                                                            )

                                                            LibraryTab.FOLDERS -> FoldersTabContent(
                                                                folders = libraryState.folders,
                                                                playCountByUri = libraryState.playCountByUri,
                                                                sortOrder = prefs.foldersSort,
                                                                onChangeSort = { field, dir ->
                                                                    viewModel.setSortForTab(SortTabKey.FOLDERS, field, dir)
                                                                },
                                                                requestedFolderName = requestedFolderName,
                                                                onClearRequestedFolder = viewModel::clearRequestedFolder,
                                                                currentTrackUri = playerState.currentTrack?.contentUri,
                                                                isPlaying = playerState.isPlaying,
                                                                hasMiniPlayer = hasMiniPlayer,
                                                                onPlayTrack = viewModel::playTrack,
                                                                onPlayAllTracks = viewModel::playAllTracks,
                                                                onShuffleTracks = viewModel::shuffleTracks,
                                                                onToggleFavorite = viewModel::toggleFavorite,
                                                                onOpenTrackMenu = { track ->
                                                                    trackMenuContext = TrackMenuContext(track)
                                                                },
                                                                listState = foldersListState,
                                                                scrollToTopTrigger = foldersScrollTopTrigger
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                AppDestination.PORTAL_DOWNLOADER -> PortalDownloaderScreen(
                                    downloadManager = viewModel.downloadManager,
                                    downloadTasks = downloadTasks,
                                    hasMiniPlayer = hasMiniPlayer,
                                    downloadEngineChoice = prefs.downloadEngineChoice,
                                    onSelectDownloadEngineChoice = viewModel::setDownloadEngineChoice,
                                    sharedLinkText = sharedLinkText,
                                    onConsumeSharedLink = onConsumeSharedLink,
                                    onBack = { viewModel.navigateTo(AppDestination.LIBRARY) },
                                    onPlayDownloadedUri = { savedUri, fileName ->
                                        viewModel.playSavedDownloadUri(savedUri, fileName)
                                    }
                                )

                                AppDestination.FAVORITES -> FavoritesScreen(
                                    favoriteTracks = libraryState.favoriteTracks,
                                    playCountByUri = libraryState.playCountByUri,
                                    currentTrackUri = playerState.currentTrack?.contentUri,
                                    isPlaying = playerState.isPlaying,
                                    hasMiniPlayer = hasMiniPlayer,
                                    onBack = { viewModel.navigateTo(AppDestination.LIBRARY) },
                                    onPlayTrack = viewModel::playTrack,
                                    onPlayAllTracks = viewModel::playAllTracks,
                                    onShuffleTracks = viewModel::shuffleTracks,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onOpenTrackMenu = { track ->
                                        trackMenuContext = TrackMenuContext(track)
                                    }
                                )

                                AppDestination.HISTORY -> HistoryScreen(
                                    historyItems = historyPagingItems,
                                    weeklySummary = weeklyHistorySummary,
                                    playCountByUri = libraryState.playCountByUri,
                                    currentTrackUri = playerState.currentTrack?.contentUri,
                                    hasMiniPlayer = hasMiniPlayer,
                                    onBack = { viewModel.navigateTo(AppDestination.LIBRARY) },
                                    onPlayTrack = { track ->
                                        val queue = libraryState.allTracks.ifEmpty { listOf(track) }
                                        viewModel.playTrack(track, queue, sourceLabel = "History")
                                    },
                                    onOpenTrackMenu = { track ->
                                        val freshTrack = libraryState.allTracks.firstOrNull {
                                            it.contentUri == track.contentUri
                                        } ?: track
                                        trackMenuContext = TrackMenuContext(freshTrack)
                                    },
                                    onShuffleAll = {
                                        viewModel.shuffleTracks(
                                            libraryState.filteredTracks.ifEmpty { libraryState.allTracks },
                                            "Songs"
                                        )
                                    },
                                    onClearHistory = {
                                        viewModel.clearListeningHistory()
                                    }
                                )
                            }
                        }
                    }
                }

            // Artist Detail Screen (shared-axis X 240ms + PredictiveBackHandler)
            AnimatedVisibility(
                visible = requestedArtistName != null,
                enter = if (reducedMotion) {
                    fadeIn(tween(MotionTokens.ReducedFade))
                } else {
                    slideInHorizontally(
                        animationSpec = tween(240, easing = FastOutSlowInEasing),
                        initialOffsetX = { sharedAxisSlidePx }
                    ) + fadeIn(tween(240, easing = FastOutSlowInEasing))
                },
                exit = if (reducedMotion) {
                    fadeOut(tween(MotionTokens.ReducedFade))
                } else {
                    slideOutHorizontally(
                        animationSpec = tween(240, easing = FastOutSlowInEasing),
                        targetOffsetX = { sharedAxisSlidePx }
                    ) + fadeOut(tween(240, easing = FastOutSlowInEasing))
                }
            ) {
                requestedArtistName?.let { artist ->
                    PredictiveBackHandler { progressFlow ->
                        try {
                            progressFlow.collect { event ->
                                artistBackProgress = event.progress
                            }
                            artistBackProgress = 0f
                            viewModel.clearRequestedArtist()
                        } catch (_: CancellationException) {
                            artistBackProgress = 0f
                        }
                    }
                    val artistTracks = remember(artist, libraryState.allTracks) {
                        libraryState.allTracks.filter { it.artist.equals(artist, ignoreCase = true) }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                translationX = artistBackProgress * sharedAxisSlidePx * 2f
                                alpha = 1f - (artistBackProgress * 0.25f)
                            }
                    ) {
                        ArtistDetailScreen(
                            artistName = artist,
                            tracks = artistTracks,
                            playCountByUri = libraryState.playCountByUri,
                            currentTrackUri = playerState.currentTrack?.contentUri,
                            isPlaying = playerState.isPlaying,
                            hasMiniPlayer = hasMiniPlayer,
                            onBack = { viewModel.clearRequestedArtist() },
                            onPlayTrack = viewModel::playTrack,
                            onPlayAll = viewModel::playAllTracks,
                            onShuffle = viewModel::shuffleTracks,
                            onToggleFavorite = viewModel::toggleFavorite,
                            onOpenTrackMenu = { track -> trackMenuContext = TrackMenuContext(track) }
                        )
                    }
                }
            }

            // Settings Screen (shared-axis X 240ms + PredictiveBackHandler)
            AnimatedVisibility(
                visible = isSettingsOpen,
                enter = if (reducedMotion) {
                    fadeIn(tween(MotionTokens.ReducedFade))
                } else {
                    slideInHorizontally(
                        animationSpec = tween(240, easing = FastOutSlowInEasing),
                        initialOffsetX = { sharedAxisSlidePx }
                    ) + fadeIn(tween(240, easing = FastOutSlowInEasing))
                },
                exit = if (reducedMotion) {
                    fadeOut(tween(MotionTokens.ReducedFade))
                } else {
                    slideOutHorizontally(
                        animationSpec = tween(240, easing = FastOutSlowInEasing),
                        targetOffsetX = { sharedAxisSlidePx }
                    ) + fadeOut(tween(240, easing = FastOutSlowInEasing))
                }
            ) {
                PredictiveBackHandler { progressFlow ->
                    try {
                        progressFlow.collect { event ->
                            settingsBackProgress = event.progress
                        }
                        settingsBackProgress = 0f
                        isSettingsOpen = false
                    } catch (_: CancellationException) {
                        settingsBackProgress = 0f
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = settingsBackProgress * sharedAxisSlidePx * 2f
                            alpha = 1f - (settingsBackProgress * 0.25f)
                        }
                ) {
                    val isEngineUpdating by viewModel.isEngineUpdating.collectAsStateWithLifecycle()
                    val engineUpdateMessage by viewModel.engineUpdateMessage.collectAsStateWithLifecycle()
                    val engineCacheMessage by viewModel.engineCacheMessage.collectAsStateWithLifecycle()
                    SettingsScreen(
                        preferences = prefs,
                        discoveredFolders = libraryState.discoveredFolders,
                        hiddenTracks = hiddenTracks,
                        hasMiniPlayer = hasMiniPlayer,
                        isEngineUpdating = isEngineUpdating,
                        engineUpdateMessage = engineUpdateMessage,
                        onBack = { isSettingsOpen = false },
                        onCrossfadeChange = viewModel::setCrossfadeSeconds,
                        onEvenOutVolumeChange = viewModel::setEvenOutVolume,
                        onBeatVisualsModeChange = viewModel::setBeatVisualsMode,
                        onHideShortAudioChange = viewModel::setHideShortAudio,
                        onHideMessagingAudioChange = viewModel::setHideMessagingAudio,
                        onShowDuplicatesOnceChange = viewModel::setShowDuplicatesOnce,
                        onAddExcludedFolder = viewModel::addExcludedFolder,
                        onRemoveExcludedFolder = viewModel::removeExcludedFolder,
                        onRestoreDefaultExcludedFolders = viewModel::restoreDefaultExcludedFolders,
                        onRestoreHiddenTrack = viewModel::restoreHiddenTrack,
                        onRestoreAllHiddenTracks = viewModel::restoreAllHiddenTracks,
                        onOpenRecentlyDeleted = { viewModel.openRecentlyDeleted() },
                        onRescanLibrary = {
                            viewModel.refreshLibrary(forceLibraryUpdatedMessage = true)
                        },
                        onUpdateEngineNow = viewModel::triggerManualEngineUpdate,
                        onAutoUpdateEngineChange = viewModel::setAutoUpdateEngine,
                        onDownloadEngineChoiceChange = viewModel::setDownloadEngineChoice,
                        engineCacheMessage = engineCacheMessage,
                        onClearEngineCache = viewModel::clearEngineCache,
                        onSpeedOptimizationsChange = viewModel::setSpeedOptimizations
                    )
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                AnimatedVisibility(
                    visible = isRecentlyDeletedOpen,
                    enter = if (reducedMotion) {
                        fadeIn(tween(MotionTokens.ReducedFade))
                    } else {
                        slideInHorizontally(
                            animationSpec = tween(240, easing = FastOutSlowInEasing),
                            initialOffsetX = { sharedAxisSlidePx }
                        ) + fadeIn(tween(240, easing = FastOutSlowInEasing))
                    },
                    exit = if (reducedMotion) {
                        fadeOut(tween(MotionTokens.ReducedFade))
                    } else {
                        slideOutHorizontally(
                            animationSpec = tween(240, easing = FastOutSlowInEasing),
                            targetOffsetX = { sharedAxisSlidePx }
                        ) + fadeOut(tween(240, easing = FastOutSlowInEasing))
                    }
                ) {
                    RecentlyDeletedScreen(
                        trashedSongs = trashedSongs,
                        isLoading = isLoadingTrashedSongs,
                        hasMiniPlayer = hasMiniPlayer,
                        onBack = { isRecentlyDeletedOpen = false },
                        onRefresh = { viewModel.refreshTrashedSongs() },
                        onRestoreSongs = { uris -> viewModel.requestRestoreTrashedSongs(uris) },
                        onPermanentDeleteSongs = { uris -> viewModel.requestPermanentDeleteTrashedSongs(uris) }
                    )
                }
            }

            // Shared-Element Mini Player <-> Now Playing (inside ModalNavigationDrawer content so Drawer+scrim draw above it; slides down 220ms when drawer opens)
            AnimatedVisibility(
                visible = showMiniPlayer,
                enter = if (reducedMotion) {
                    fadeIn(tween(MotionTokens.ReducedFade))
                } else {
                    slideInVertically(
                        animationSpec = tween(220, easing = FastOutSlowInEasing),
                        initialOffsetY = { it }
                    ) + fadeIn(tween(220, easing = FastOutSlowInEasing))
                },
                exit = if (reducedMotion) {
                    fadeOut(tween(MotionTokens.ReducedFade))
                } else {
                    slideOutVertically(
                        animationSpec = tween(220, easing = FastOutSlowInEasing),
                        targetOffsetY = { it }
                    ) + fadeOut(tween(220, easing = FastOutSlowInEasing))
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
                }
            }
            }

            AnimatedVisibility(
                visible = isNowPlayingExpanded && playerState.currentTrack != null,
                enter = if (reducedMotion) {
                    fadeIn(tween(MotionTokens.ReducedFade))
                } else {
                    fadeIn(tween(220, easing = FastOutSlowInEasing))
                },
                exit = if (reducedMotion) {
                    fadeOut(tween(MotionTokens.ReducedFade))
                } else {
                    fadeOut(tween(180, easing = FastOutSlowInEasing))
                }
            ) {
                val curTrack = playerState.currentTrack
                val curUri = curTrack?.contentUri
                val resolvedLocation = curTrack?.let { t ->
                    val rel = libraryState.relativePathByUri[t.contentUri]?.takeIf { it.isNotBlank() }
                        ?: t.relativePath.takeIf { it.isNotBlank() }
                    rel ?: t.folderName
                }
                val canonicalCurUri = curUri?.let { canonicalContentUri(it) }
                NowPlayingSheet(
                    playerState = playerState,
                    playbackPositionFlow = viewModel.playbackPositionMs,
                    eqEnabled = eqState.isEnabled,
                    playCount = canonicalCurUri?.let {
                        libraryState.playCountByUri[it] ?: libraryState.playCountByUri[curUri]
                    } ?: 0,
                    lastPlayedAtMs = canonicalCurUri?.let {
                        libraryState.lastPlayedAtByUri[it] ?: libraryState.lastPlayedAtByUri[curUri]
                    } ?: 0L,
                    fileLocation = resolvedLocation,
                    upNextStateFlow = viewModel.upNextState,
                    shuffleEnabledFlow = viewModel.shuffleEnabled,
                    repeatModeFlow = viewModel.repeatMode,
                    beatVisualsMode = prefs.beatVisualsMode,
                    onBeatVisualsModeChange = viewModel::setBeatVisualsMode,
                    onCollapse = { isNowPlayingExpanded = false },
                    onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                    onNext = { viewModel.playbackController.skipNext() },
                    onPrevious = { viewModel.playbackController.skipPrevious() },
                    onSeekTo = { viewModel.playbackController.seekTo(it) },
                    onToggleShuffle = { viewModel.toggleShuffle() },
                    onCycleRepeat = { viewModel.cycleRepeatMode() },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onAddToPlaylist = { tracksForPlaylistDialog = listOf(it) },
                    onGoToAlbum = { album ->
                        isSettingsOpen = false
                        isRecentlyDeletedOpen = false
                        viewModel.clearRequestedArtist()
                        viewModel.openAlbumFromTrack(album)
                    },
                    onOpenEqualizerSheet = { viewModel.openEqualizerSheet() },
                    onSelectQueueIndex = { idx -> viewModel.playbackController.playIndex(idx) },
                    onMoveQueueItem = { fromVisible, toVisible -> viewModel.moveUpNextItem(fromVisible, toVisible) },
                    onRemoveQueueIndex = { idx -> viewModel.removeQueueItemWithUndo(idx) },
                    onSetSleepTimerMinutes = { mins ->
                        viewModel.playbackController.setSleepTimerMinutes(mins)
                        viewModel.showSnackbar(if (mins == null) "Sleep timer off" else "Sleep timer set for $mins min")
                    },
                    onSetSleepTimerEndOfTrack = {
                        viewModel.playbackController.setSleepTimerEndOfTrack()
                        viewModel.showSnackbar("Stopping after current song")
                    },
                    onToggleUseOriginalTitle = viewModel::toggleUseOriginalTitle,
                    onSwapTitleArtist = viewModel::toggleSwapTitleArtist,
                    onShuffleAll = {
                        viewModel.shuffleTracks(
                            libraryState.filteredTracks.ifEmpty { libraryState.allTracks },
                            "Songs"
                        )
                    },
                    readPlayerPositionMs = { viewModel.playbackController.readLivePositionMs() }
                )
            }

            // Custom Calm Snackbar Overlay (sits above Mini Player, swipe to dismiss, 3s auto-dismiss)
            if (!isEqSheetOpen) {
                PulseSnackbarOverlay(
                    message = snackbarMessage,
                    hasMiniPlayer = hasMiniPlayer,
                    onDismiss = viewModel::clearSnackbar,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }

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

        }
    }

    // Equalizer & FX Bottom Sheet
    if (isEqSheetOpen) {
        EqualizerBottomSheet(
            eqState = eqState,
            onDismiss = { viewModel.closeEqualizerSheet() },
            onToggleEnabled = viewModel::setEqEnabled,
            onResetClean = viewModel::resetEqToClean,
            onBandLevelChange = viewModel::setEqBandLevel,
            onSelectBuiltInPreset = viewModel::applyBuiltInPreset,
            onBassBoostChange = viewModel::setBassBoost,
            onVirtualizerChange = viewModel::setVirtualizer,
            onLoudnessChange = viewModel::setLoudnessGain,
            snackbarMessage = snackbarMessage,
            onDismissSnackbar = viewModel::clearSnackbar
        )
    }

    // Long-press / Overflow Track Action Bottom Sheet (Section 10: Remove from library vs Delete from device + Copies)
    trackMenuContext?.let { ctx ->
        val liveMenuTrack = libraryState.allCopiesByUri[ctx.track.contentUri] ?: ctx.track
        val groupCopies = libraryState.copiesForTrack(liveMenuTrack)
        TrackActionsBottomSheet(
            track = liveMenuTrack,
            onDismiss = { trackMenuContext = null },
            onPlayNext = { viewModel.playNext(liveMenuTrack) },
            onAddToQueue = { viewModel.addToQueue(liveMenuTrack) },
            onAddToPlaylist = { tracksForPlaylistDialog = listOf(liveMenuTrack) },
            onToggleFavorite = { viewModel.toggleFavorite(liveMenuTrack) },
            onSongInfo = { songInfoTrack = liveMenuTrack },
            onRemoveFromLibrary = { viewModel.removeTracksFromLibrary(listOf(liveMenuTrack)) },
            onDeleteFromDevice = { viewModel.requestDeleteConfirmation(listOf(liveMenuTrack)) },
            onToggleUseOriginalTitle = { viewModel.toggleUseOriginalTitle(liveMenuTrack) },
            onSwapTitleArtist = { viewModel.toggleSwapTitleArtist(liveMenuTrack) },
            copyCount = groupCopies.size,
            onOpenCopies = if (groupCopies.size > 1) {
                { copiesSheetGroupId = liveMenuTrack.groupId }
            } else {
                null
            },
            extraActionLabel = ctx.extraLabel,
            onExtraAction = ctx.extraAction
        )
    }

    copiesSheetGroupId?.let { activeGroupId ->
        val activeCopies = libraryState.copiesByGroupId[activeGroupId].orEmpty()
        if (activeCopies.isEmpty()) {
            LaunchedEffect(activeGroupId) {
                copiesSheetGroupId = null
            }
        } else {
            CopiesBottomSheet(
                copies = activeCopies,
                onDismiss = { copiesSheetGroupId = null },
                onPlayCopy = { copy ->
                    viewModel.playTrack(copy, listOf(copy), sourceLabel = "Copies")
                },
                onDeleteCopy = { copy ->
                    viewModel.requestDeleteConfirmation(listOf(copy))
                }
            )
        }
    }

    // Section 10b: Delete confirmation dialog
    if (pendingDeleteTracks.isNotEmpty()) {
        val targets = pendingDeleteTracks
        DeleteConfirmDialog(
            count = targets.size,
            onDismiss = { viewModel.dismissDeleteConfirmation() },
            onConfirm = {
                val res = viewModel.beginDeviceDelete(targets)
                handleDeleteResult(res)
            }
        )
    }

    songInfoTrack?.let { infoTarget ->
        val liveInfoTrack = libraryState.allCopiesByUri[infoTarget.contentUri] ?: infoTarget
        val relLoc = libraryState.relativePathByUri[liveInfoTrack.contentUri]?.takeIf { it.isNotBlank() }
            ?: liveInfoTrack.relativePath.takeIf { it.isNotBlank() }
            ?: liveInfoTrack.folderName
        val infoKey = canonicalContentUri(liveInfoTrack.contentUri)
        SongInfoDialog(
            track = liveInfoTrack,
            playCount = libraryState.playCountByUri[infoKey]
                ?: libraryState.playCountByUri[liveInfoTrack.contentUri] ?: 0,
            lastPlayedAtMs = libraryState.lastPlayedAtByUri[infoKey]
                ?: libraryState.lastPlayedAtByUri[liveInfoTrack.contentUri] ?: 0L,
            fileLocation = relLoc,
            onToggleUseOriginalTitle = { viewModel.toggleUseOriginalTitle(liveInfoTrack) },
            onSwapTitleArtist = { viewModel.toggleSwapTitleArtist(liveInfoTrack) },
            onDismiss = { songInfoTrack = null }
        )
    }

    // Add to Playlist Dialog (supports single track or multi-select batch)
    if (tracksForPlaylistDialog.isNotEmpty()) {
        val targets = tracksForPlaylistDialog
        val subtitle = if (targets.size == 1) {
            targets.first().title
        } else {
            "${targets.size} songs selected"
        }
        AddToPlaylistDialog(
            subtitle = subtitle,
            playlists = libraryState.playlists,
            onDismiss = { tracksForPlaylistDialog = emptyList() },
            onSelectPlaylist = { pl ->
                if (targets.size == 1) {
                    viewModel.addTrackToPlaylist(pl.id, pl.name, targets.first())
                } else {
                    viewModel.addTracksToPlaylist(pl.id, pl.name, targets)
                }
                tracksForPlaylistDialog = emptyList()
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

/**
 * Section 10 Multi-Select Contextual Top Bar:
 * "{n} selected", Add to playlist, Remove from library, Delete from device, Select all in overflow.
 */
@Composable
private fun SelectionTopBar(
    selectedCount: Int,
    onClose: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRemoveFromLibrary: () -> Unit,
    onDeleteFromDevice: () -> Unit,
    onSelectAll: () -> Unit
) {
    val tokens = EncordeThemeTokens
    var overflowExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PulseSpace.Screen - 4.dp, vertical = 6.dp)
            .testTag("selection_top_bar"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("selection_close_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Exit selection",
                tint = tokens.textPrimary
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "$selectedCount selected",
            style = PulseType.heading,
            color = tokens.textPrimary,
            maxLines = 1,
            modifier = Modifier
                .weight(1f)
                .testTag("selection_count_label")
        )
        IconButton(
            onClick = onAddToPlaylist,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("selection_add_playlist")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                contentDescription = "Add to playlist",
                tint = tokens.textPrimary
            )
        }
        IconButton(
            onClick = onRemoveFromLibrary,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("selection_remove_library")
        ) {
            Icon(
                imageVector = Icons.Rounded.VisibilityOff,
                contentDescription = "Remove from library",
                tint = tokens.textPrimary
            )
        }
        IconButton(
            onClick = onDeleteFromDevice,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("selection_delete_device")
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = "Delete from device",
                tint = tokens.danger
            )
        }
        Box {
            IconButton(
                onClick = { overflowExpanded = true },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("selection_overflow_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Selection options",
                    tint = tokens.textPrimary
                )
            }
            DropdownMenu(
                expanded = overflowExpanded,
                onDismissRequest = { overflowExpanded = false },
                containerColor = tokens.menuSurface
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "Select all",
                            style = PulseType.body,
                            color = tokens.textPrimary
                        )
                    },
                    onClick = {
                        overflowExpanded = false
                        onSelectAll()
                    },
                    modifier = Modifier.testTag("selection_select_all")
                )
            }
        }
    }
}

@Composable
internal fun LibraryTopBar(
    isDrawerOpen: Boolean,
    isSearchVisible: Boolean,
    searchQuery: String,
    isCurrentlyDark: Boolean,
    hasCurrentTrack: Boolean,
    eqEnabled: Boolean,
    currentSort: TabSortOrder,
    onSelectSort: (SortField, SortDirection) -> Unit,
    onOpenDrawer: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onToggleTheme: (Offset) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSettings: () -> Unit,
    externalSearchCommand: Pair<Int, String>? = null,
    onSubmitSearchText: ((String) -> Unit)? = null
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    var overflowExpanded by remember { mutableStateOf(false) }
    var overflowBtnCenter by remember { mutableStateOf(Offset.Zero) }

    val menuRotation by animateFloatAsState(
        targetValue = if (isDrawerOpen) 180f else 0f,
        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else MotionTokens.standardTween(MotionTokens.Base),
        label = "hamburger_morph"
    )

    val topCircleBg = if (tokens.isDark) tokens.glass else tokens.surfaceRaised
    val topCircleBorder = if (tokens.isDark) tokens.glassBorder else tokens.outline

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PulseSpace.Screen - 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = if (isSearchVisible) onCloseSearch else onOpenDrawer,
            modifier = Modifier
                .size(48.dp)
                .pressScale()
                .testTag("open_drawer_button")
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(topCircleBg)
                    .border(1.dp, topCircleBorder, CircleShape),
                contentAlignment = Alignment.Center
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
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer {
                                rotationZ = if (!isSearchVisible) menuRotation else 0f
                            }
                    )
                }
            }
        }

        // Section 11: Field expands from search icon into top bar (220ms); single stable TextField when open
        AnimatedContent(
            targetState = isSearchVisible,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(MotionTokens.ReducedFade)) togetherWith
                        fadeOut(tween(MotionTokens.ReducedFade))
                } else {
                    fadeIn(tween(220, easing = FastOutSlowInEasing)) togetherWith
                        fadeOut(tween(180, easing = FastOutSlowInEasing))
                }
            },
            modifier = Modifier.weight(1f),
            label = "topbar_search_expand"
        ) { searching ->
            if (searching) {
                SearchInputField(
                    initialQuery = searchQuery,
                    externalQueryCommand = externalSearchCommand,
                    onDebouncedQueryChange = onSearchQueryChange,
                    onSubmitSearch = { submittedText ->
                        onSearchQueryChange(submittedText)
                        if (onSubmitSearchText != null) {
                            onSubmitSearchText(submittedText)
                        } else {
                            onSubmitSearch()
                        }
                    },
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp)
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        EncordeWordmark(height = 20.dp)
                    }

                    IconButton(
                        onClick = onOpenSearch,
                        modifier = Modifier
                            .size(48.dp)
                            .pressScale()
                            .testTag("search_toggle_button")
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
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search library",
                                tint = tokens.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    SortMenuButton(
                        currentSort = currentSort,
                        onSelectSort = onSelectSort,
                        testTag = "topbar_sort_button"
                    )

                    Box {
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                overflowExpanded = true
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .pressScale()
                                .onGloballyPositioned { coords ->
                                    val pos = coords.positionInRoot()
                                    overflowBtnCenter = Offset(
                                        pos.x + coords.size.width / 2f,
                                        pos.y + coords.size.height / 2f
                                    )
                                }
                                .testTag("topbar_overflow_button")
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
                                    contentDescription = "More options",
                                    tint = tokens.textPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false },
                            containerColor = tokens.menuSurface
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (eqEnabled) "Equalizer & FX (On)" else "Equalizer & FX",
                                        style = PulseType.body,
                                        color = tokens.textPrimary
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Equalizer,
                                        contentDescription = null,
                                        tint = if (eqEnabled) tokens.accent else tokens.textSecondary
                                    )
                                },
                                onClick = {
                                    overflowExpanded = false
                                    onOpenEqualizer()
                                },
                                modifier = Modifier.testTag("topbar_overflow_eq")
                            )
                            if (hasCurrentTrack) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "Now Playing",
                                            style = PulseType.body,
                                            color = tokens.textPrimary
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.MusicNote,
                                            contentDescription = null,
                                            tint = tokens.textSecondary
                                        )
                                    },
                                    onClick = {
                                        overflowExpanded = false
                                        onOpenNowPlaying()
                                    },
                                    modifier = Modifier.testTag("topbar_overflow_now_playing")
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (isCurrentlyDark) "Switch to Light" else "Switch to Dark",
                                        style = PulseType.body,
                                        color = tokens.textPrimary
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (isCurrentlyDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                        contentDescription = null,
                                        tint = tokens.textSecondary
                                    )
                                },
                                onClick = {
                                    overflowExpanded = false
                                    onToggleTheme(overflowBtnCenter)
                                },
                                modifier = Modifier.testTag("topbar_overflow_theme")
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Settings",
                                        style = PulseType.body,
                                        color = tokens.textPrimary
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = null,
                                        tint = tokens.textSecondary
                                    )
                                },
                                onClick = {
                                    overflowExpanded = false
                                    onOpenSettings()
                                },
                                modifier = Modifier.testTag("topbar_overflow_settings")
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tabs with shared sliding pill indicator:
 * One pill (radius 19dp) slides behind active label following HorizontalPager swipe offset.
 */
@Composable
private fun SlidingPillTabRow(
    tabs: List<LibraryTab>,
    currentPage: Int,
    pageOffsetFraction: Float,
    onSelectTab: (LibraryTab) -> Unit
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PulseSpace.Screen, vertical = 4.dp)
            .height(44.dp)
    ) {
        val tabWidthDp = maxWidth / tabs.size
        val tabWidthPx = with(density) { tabWidthDp.toPx() }
        val targetContinuousPage = (currentPage + pageOffsetFraction).coerceIn(0f, (tabs.size - 1).toFloat())
        val animatedPage by animateFloatAsState(
            targetValue = targetContinuousPage,
            animationSpec = if (reducedMotion || pageOffsetFraction != 0f) {
                tween(durationMillis = 1)
            } else {
                MotionTokens.tabSpringSpec()
            },
            label = "tab_pill_pos"
        )
        val pillBg = if (tokens.isDark) tokens.glassStrong else tokens.ink
        val pillBorder = if (tokens.isDark) tokens.glassBorder else tokens.transparent

        Box(
            modifier = Modifier
                .width(tabWidthDp)
                .fillMaxHeight()
                .padding(vertical = 3.dp, horizontal = 2.dp)
                .graphicsLayer {
                    translationX = animatedPage * tabWidthPx
                }
                .clip(RoundedCornerShape(19.dp))
                .background(pillBg)
                .then(
                    if (tokens.isDark) {
                        Modifier.border(1.dp, pillBorder, RoundedCornerShape(19.dp))
                    } else Modifier
                )
        )

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { idx, tab ->
                val isSelected = idx == currentPage
                val activeLabelColor = if (tokens.isDark) tokens.textPrimary else tokens.onInk
                val labelColor by animateColorAsState(
                    targetValue = if (isSelected) activeLabelColor else tokens.textSecondary,
                    animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                    label = "tab_label_$idx"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(19.dp))
                        .clickable { onSelectTab(tab) }
                        .testTag("tab_${tab.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.title,
                        style = PulseType.label,
                        color = labelColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}
