package com.example.ui

import android.Manifest
import android.app.Application
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import androidx.paging.insertSeparators
import androidx.paging.map
import com.example.EncordeApplication
import com.example.data.local.BeatVisualsMode
import com.example.data.local.HiddenTrackEntity
import com.example.data.local.PlayEventHistoryRow
import com.example.data.local.PlayerAnimationStyle
import com.example.data.local.PlayerPreferences
import com.example.data.local.PreferencesRepository
import com.example.data.local.PulseWaveDatabase
import com.example.data.local.SortDirection
import com.example.data.local.SortField
import com.example.data.local.SortTabKey
import com.example.data.local.SongEntity
import com.example.data.local.TabSortOrder
import com.example.data.media.AndroidDeviceDeleteGateway
import com.example.data.media.DeleteFlowCoordinator
import com.example.data.media.AudioFftSpectrumBeatAnalyzer
import com.example.data.media.AudioFilterCandidate
import com.example.data.media.DeletePromptMode
import com.example.data.media.DeleteRequestResult
import com.example.data.media.DuplicateSongGrouper
import androidx.work.ExistingWorkPolicy
import com.example.data.media.HistoryFormatter
import com.example.data.media.HistoryPagingItem
import com.example.data.media.LibrarySyncWorker
import com.example.data.media.MediaStoreScanner
import com.example.data.media.MessagingAudioFilter
import com.example.data.media.MusicRepository
import com.example.data.media.NowPlayingArtworkProcessor
import com.example.data.media.TrackCacheCleaner
import com.example.data.media.TrackMetadataParser
import com.example.data.media.TrashedSong
import com.example.data.media.WaveformAnalyzer
import com.example.data.media.WeeklyHistorySummary
import com.example.data.model.AlbumGroup
import com.example.data.model.AudioTrack
import com.example.data.model.AutoPlaylist
import com.example.data.model.AutoPlaylistKind
import com.example.data.model.DownloadTask
import com.example.data.model.FolderGroup
import com.example.data.model.PlaylistWithTracks
import com.example.data.model.canonicalContentUri
import com.example.data.model.expandContentUriVariants
import com.example.data.model.normalizeTrackPathKey
import com.example.data.search.PreNormalizedSong
import com.example.data.search.SearchEngine
import com.example.data.search.SearchFilter
import com.example.data.search.SearchResults
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
import com.example.downloader.BuiltInDownloadEngine
import com.example.downloader.DownloadCaptureManager
import com.example.downloader.DownloadEngine
import com.example.downloader.DownloadEngineChoice
import com.example.downloader.EngineAutoUpdateWorker
import com.example.downloader.YtDlpUpdateCoordinator
import com.example.playback.AudioEffectManager
import com.example.playback.EqualizerUiState
import com.example.playback.PlaybackController
import com.example.playback.PlayerUiState
import com.example.playback.UpNextState
import com.example.ui.theme.AppThemeMode
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LibraryTab(val title: String) {
    SONGS("Songs"),
    PLAYLISTS("Playlists"),
    ALBUMS("Albums"),
    FOLDERS("Folders")
}

enum class AppDestination {
    LIBRARY,
    PORTAL_DOWNLOADER,
    FAVORITES,
    HISTORY
}

@Immutable
data class PulseSnackbarMessage(
    val id: Long = System.nanoTime(),
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

@Immutable
data class LibraryUiState(
    val allTracks: ImmutableList<AudioTrack> = persistentListOf(),
    val filteredTracks: ImmutableList<AudioTrack> = persistentListOf(),
    val favoriteTracks: ImmutableList<AudioTrack> = persistentListOf(),
    val recentlyPlayedTracks: ImmutableList<AudioTrack> = persistentListOf(),
    val playlists: ImmutableList<PlaylistWithTracks> = persistentListOf(),
    val autoPlaylists: ImmutableList<AutoPlaylist> = persistentListOf(),
    val albums: ImmutableList<AlbumGroup> = persistentListOf(),
    val folders: ImmutableList<FolderGroup> = persistentListOf(),
    val discoveredFolders: ImmutableList<String> = persistentListOf(),
    val playCountByUri: ImmutableMap<String, Int> = persistentMapOf(),
    val mostPlayedCountByUri: ImmutableMap<String, Int> = persistentMapOf(),
    val lastPlayedAtByUri: ImmutableMap<String, Long> = persistentMapOf(),
    val relativePathByUri: ImmutableMap<String, String> = persistentMapOf(),
    val copiesByGroupId: ImmutableMap<String, ImmutableList<AudioTrack>> = persistentMapOf(),
    val allCopiesByUri: ImmutableMap<String, AudioTrack> = persistentMapOf(),
    val searchQuery: String = "",
    val isScanning: Boolean = false,
    val scanProgressCount: Int = 0,
    val hasLoadedOnce: Boolean = false,
    val hasAudioPermission: Boolean = false
) {
    constructor(
        allTracks: List<AudioTrack>,
        filteredTracks: List<AudioTrack> = emptyList(),
        favoriteTracks: List<AudioTrack> = emptyList(),
        recentlyPlayedTracks: List<AudioTrack> = emptyList(),
        playlists: List<PlaylistWithTracks> = emptyList(),
        autoPlaylists: List<AutoPlaylist> = emptyList(),
        albums: List<AlbumGroup> = emptyList(),
        folders: List<FolderGroup> = emptyList(),
        discoveredFolders: List<String> = emptyList(),
        playCountByUri: Map<String, Int> = emptyMap(),
        mostPlayedCountByUri: Map<String, Int> = emptyMap(),
        lastPlayedAtByUri: Map<String, Long> = emptyMap(),
        relativePathByUri: Map<String, String> = emptyMap(),
        copiesByGroupId: Map<String, List<AudioTrack>> = emptyMap(),
        allCopiesByUri: Map<String, AudioTrack> = emptyMap(),
        searchQuery: String = "",
        isScanning: Boolean = false,
        scanProgressCount: Int = 0,
        hasLoadedOnce: Boolean = false,
        hasAudioPermission: Boolean = false
    ) : this(
        allTracks = allTracks.toImmutableList(),
        filteredTracks = filteredTracks.toImmutableList(),
        favoriteTracks = favoriteTracks.toImmutableList(),
        recentlyPlayedTracks = recentlyPlayedTracks.toImmutableList(),
        playlists = playlists.toImmutableList(),
        autoPlaylists = autoPlaylists.toImmutableList(),
        albums = albums.toImmutableList(),
        folders = folders.toImmutableList(),
        discoveredFolders = discoveredFolders.toImmutableList(),
        playCountByUri = playCountByUri.toImmutableMap(),
        mostPlayedCountByUri = mostPlayedCountByUri.toImmutableMap(),
        lastPlayedAtByUri = lastPlayedAtByUri.toImmutableMap(),
        relativePathByUri = relativePathByUri.toImmutableMap(),
        copiesByGroupId = copiesByGroupId.mapValues { it.value.toImmutableList() }.toImmutableMap(),
        allCopiesByUri = allCopiesByUri.toImmutableMap(),
        searchQuery = searchQuery,
        isScanning = isScanning,
        scanProgressCount = scanProgressCount,
        hasLoadedOnce = hasLoadedOnce,
        hasAudioPermission = hasAudioPermission
    )

    fun copiesForTrack(track: AudioTrack): List<AudioTrack> {
        val groupCopies = copiesByGroupId[track.groupId]
        return if (!groupCopies.isNullOrEmpty()) groupCopies else listOf(track)
    }
}

@Stable
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appInstance: EncordeApplication? = application as? EncordeApplication
    private val database: PulseWaveDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        appInstance?.database ?: PulseWaveDatabase.getInstance(application)
    }
    private val scanner: MediaStoreScanner by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MediaStoreScanner(application)
    }
    private val repository: MusicRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MusicRepository(database.musicDao(), scanner)
    }
    private val prefsRepo: PreferencesRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        appInstance?.preferencesRepository ?: PreferencesRepository(application)
    }
    val playbackController: PlaybackController by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        PlaybackController(application).apply {
            onSessionPersist = { uris, index, posMs, source, shuffle, repeat ->
                viewModelScope.launch(Dispatchers.IO) {
                    prefsRepo.savePlaybackSession(uris, index, posMs, source, shuffle, repeat)
                }
            }
            onSessionCleared = {
                viewModelScope.launch(Dispatchers.IO) {
                    prefsRepo.clearPlaybackSession()
                }
            }
        }
    }
    @Volatile
    private var downloadManagerCreated = false
    val downloadManager: DownloadCaptureManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        downloadManagerCreated = true
        appInstance?.downloadCaptureManager ?: DownloadCaptureManager(application)
    }
    val deleteCoordinator: DeleteFlowCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DeleteFlowCoordinator(AndroidDeviceDeleteGateway(application))
    }

    private val scannedTracks = MutableStateFlow<List<AudioTrack>>(emptyList())
    private val discoveredFolders = MutableStateFlow<List<String>>(emptyList())
    private val searchQuery = MutableStateFlow("")
    val searchQueryState: StateFlow<String> = searchQuery.asStateFlow()
    private val _externalSearchCommand = MutableStateFlow<Pair<Int, String>?>(null)
    val externalSearchCommand: StateFlow<Pair<Int, String>?> = _externalSearchCommand.asStateFlow()
    private var externalSearchSeq = 0

    private fun isAudioPermissionCurrentlyGranted(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(getApplication(), perm) == PackageManager.PERMISSION_GRANTED
    }

    private val isScanning = MutableStateFlow(false)
    private val _scanProgressCount = MutableStateFlow(0)
    val scanProgressCount: StateFlow<Int> = _scanProgressCount.asStateFlow()
    private val hasLoadedOnce = MutableStateFlow(false)
    private val hasAudioPermission = MutableStateFlow(isAudioPermissionCurrentlyGranted())
    private val _hasLoadedInitialTrashedSongs = MutableStateFlow(
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !hasAudioPermission.value
    )
    private val _hasLoadedCachedLibrary = MutableStateFlow(false)
    val hasLoadedCachedLibrary: StateFlow<Boolean> = _hasLoadedCachedLibrary.asStateFlow()
    private val firstFrameRendered = MutableStateFlow(false)
    private val initialScanRequested = MutableStateFlow(false)
    private var hasRestoredLastSession = false
    private var hasPendingExcludedFolderChanges = false
    private var refreshLibraryJob: Job? = null
    private var initialTrashedLoadJob: Job? = null
    private var pendingRestoreJob: Job? = null
    private val latestScanPresentUris = MutableStateFlow<Set<String>?>(null)
    private val inFlightDeleteUris = HashSet<String>()
    private var lastTrashedUndoUris: List<String> = emptyList()

    private val _selectedTab = MutableStateFlow(LibraryTab.SONGS)
    val selectedTab: StateFlow<LibraryTab> = _selectedTab.asStateFlow()

    private val _currentDestination = MutableStateFlow(AppDestination.LIBRARY)
    val currentDestination: StateFlow<AppDestination> = _currentDestination.asStateFlow()

    private val _isEqualizerSheetOpen = MutableStateFlow(false)
    val isEqualizerSheetOpen: StateFlow<Boolean> = _isEqualizerSheetOpen.asStateFlow()

    private val _requestedAlbumName = MutableStateFlow<String?>(null)
    val requestedAlbumName: StateFlow<String?> = _requestedAlbumName.asStateFlow()

    private val _requestedFolderName = MutableStateFlow<String?>(null)
    val requestedFolderName: StateFlow<String?> = _requestedFolderName.asStateFlow()

    private val _requestedPlaylistId = MutableStateFlow<Long?>(null)
    val requestedPlaylistId: StateFlow<Long?> = _requestedPlaylistId.asStateFlow()

    private val _requestedAutoPlaylistKind = MutableStateFlow<AutoPlaylistKind?>(null)
    val requestedAutoPlaylistKind: StateFlow<AutoPlaylistKind?> = _requestedAutoPlaylistKind.asStateFlow()

    private val _requestedArtistName = MutableStateFlow<String?>(null)
    val requestedArtistName: StateFlow<String?> = _requestedArtistName.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<PulseSnackbarMessage?>(null)
    val snackbarMessage: StateFlow<PulseSnackbarMessage?> = _snackbarMessage.asStateFlow()

    private val _hasLoadedPreferences = MutableStateFlow(false)
    val hasLoadedPreferences: StateFlow<Boolean> = _hasLoadedPreferences.asStateFlow()

    // Section 10: Multi-select & delete confirmation state
    private val _selectedTrackUris = MutableStateFlow<Set<String>>(emptySet())
    val selectedTrackUris: StateFlow<Set<String>> = _selectedTrackUris.asStateFlow()

    private val _pendingDeleteTracks = MutableStateFlow<List<AudioTrack>>(emptyList())
    val pendingDeleteTracks: StateFlow<List<AudioTrack>> = _pendingDeleteTracks.asStateFlow()

    private val _untrashIntentEvents = MutableSharedFlow<IntentSender>(extraBufferCapacity = 2)
    val untrashIntentEvents: SharedFlow<IntentSender> = _untrashIntentEvents.asSharedFlow()

    // API 30+ Recently deleted (MediaStore trash) state & events
    private val _trashedSongs = MutableStateFlow<List<com.example.data.media.TrashedSong>>(emptyList())
    val trashedSongs: StateFlow<List<com.example.data.media.TrashedSong>> = _trashedSongs.asStateFlow()

    private val _isLoadingTrashedSongs = MutableStateFlow(false)
    val isLoadingTrashedSongs: StateFlow<Boolean> = _isLoadingTrashedSongs.asStateFlow()

    private val _openRecentlyDeletedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val openRecentlyDeletedEvents: SharedFlow<Unit> = _openRecentlyDeletedEvents.asSharedFlow()

    private val _trashRestoreIntentEvents = MutableSharedFlow<Pair<IntentSender, List<String>>>(extraBufferCapacity = 2)
    val trashRestoreIntentEvents: SharedFlow<Pair<IntentSender, List<String>>> = _trashRestoreIntentEvents.asSharedFlow()

    private val _trashPermanentDeleteIntentEvents = MutableSharedFlow<Pair<IntentSender, List<String>>>(extraBufferCapacity = 2)
    val trashPermanentDeleteIntentEvents: SharedFlow<Pair<IntentSender, List<String>>> = _trashPermanentDeleteIntentEvents.asSharedFlow()

    // Section 11: Search filter state
    private val _searchFilter = MutableStateFlow(SearchFilter.ALL)
    val searchFilter: StateFlow<SearchFilter> = _searchFilter.asStateFlow()

    // Lazy off-main-thread Room & DataStore streams so singleton initialization never runs on Main
    private val lazyPreferencesFlow: Flow<PlayerPreferences> = flow {
        emitAll(prefsRepo.preferencesFlow)
    }.onEach {
        _hasLoadedPreferences.value = true
    }.flowOn(Dispatchers.IO)

    @Volatile
    private var roomSongsEmitted: Boolean = false

    private val lazySongsFlow: Flow<List<SongEntity>> = flow {
        emitAll(repository.songsFlow)
    }.onEach {
        roomSongsEmitted = true
    }.flowOn(Dispatchers.IO)

    private val lazyImportedTracksFlow = flow {
        emitAll(repository.importedTracksFlow)
    }.flowOn(Dispatchers.IO)

    private val lazyFavoriteUrisFlow: Flow<List<String>> = flow {
        emitAll(repository.favoriteUrisFlow)
    }.flowOn(Dispatchers.IO)

    private val lazyPlaylistsFlow = flow {
        emitAll(repository.playlistsFlow)
    }.flowOn(Dispatchers.IO)

    private val lazyPlaylistTracksFlow = flow {
        emitAll(repository.playlistTracksFlow)
    }.flowOn(Dispatchers.IO)

    private val lazyHiddenTracksFlow: Flow<List<HiddenTrackEntity>> = flow {
        emitAll(repository.hiddenTracksFlow)
    }.flowOn(Dispatchers.IO)

    private val lazyVisiblePlayEventsFlow = flow {
        emitAll(repository.visiblePlayEventsFlow)
    }.flowOn(Dispatchers.IO)

    val preferences: StateFlow<PlayerPreferences> = lazyPreferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = PlayerPreferences()
    )

    val playerState: StateFlow<PlayerUiState> = playbackController.uiState
    val playbackPositionMs: StateFlow<Long> = playbackController.playbackPositionMs

    // Section 8 & Up Next: Single source of truth flows driven strictly by Player.Listener callbacks
    val shuffleEnabled: StateFlow<Boolean> = playbackController.shuffleEnabled
    val repeatMode: StateFlow<Int> = playbackController.repeatMode
    val upNextState: StateFlow<UpNextState> = playbackController.upNextState

    val equalizerState: StateFlow<EqualizerUiState> = AudioEffectManager.state
    val downloadTasks: StateFlow<List<DownloadTask>> = downloadManager.tasks
    val isEngineUpdating: StateFlow<Boolean> = YtDlpUpdateCoordinator.isUpdating
    val engineUpdateMessage: StateFlow<String?> = YtDlpUpdateCoordinator.lastUpdateMessage
    private val _engineCacheMessage = MutableStateFlow<String?>(null)
    val engineCacheMessage: StateFlow<String?> = _engineCacheMessage.asStateFlow()

    // Optimistic UI overlays so taps reflect on frame 0 without awaiting Room writes
    private val optimisticFavoriteOverrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    private val optimisticHiddenUris = MutableStateFlow<Set<String>>(emptySet())
    private var nextTrackPreloadJob: Job? = null

    private val effectiveFavoriteUrisFlow: Flow<List<String>> = combine(
        lazyFavoriteUrisFlow,
        optimisticFavoriteOverrides
    ) { dbFavs, overrides ->
        val canonicalDbFavs = dbFavs.map { com.example.data.model.canonicalTrackUri(it) }
        if (overrides.isEmpty()) {
            canonicalDbFavs.distinct()
        } else {
            val result = canonicalDbFavs.toMutableSet()
            overrides.forEach { (uri, isFav) ->
                val canonical = com.example.data.model.canonicalTrackUri(uri)
                if (isFav) result.add(canonical) else result.remove(canonical)
            }
            result.toList()
        }
    }

    // Section 10: Persistent hidden songs (Settings -> Library -> Hidden songs)
    val hiddenTracks: StateFlow<List<HiddenTrackEntity>> = lazyHiddenTracksFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val hiddenTrackUrisFlow = combine(
        lazyHiddenTracksFlow.map { list ->
            list.mapTo(HashSet(list.size)) { com.example.data.model.canonicalTrackUri(it.trackUri) }
        },
        optimisticHiddenUris
    ) { dbHidden, optimistic ->
        if (optimistic.isEmpty()) dbHidden else dbHidden + optimistic.map { com.example.data.model.canonicalTrackUri(it) }
    }.distinctUntilChanged()

    private data class LibrarySourcesGroup(
        val mediaTracks: List<AudioTrack>,
        val persistedSongs: List<SongEntity>,
        val importedEntities: List<com.example.data.local.ImportedTrackEntity>,
        val favUris: Set<String>,
        val allDiscoveredFolders: List<String>
    )

    private data class PlaylistAndFilterGroup(
        val playlistEntities: List<com.example.data.local.PlaylistEntity>,
        val playlistTrackEntities: List<com.example.data.local.PlaylistTrackEntity>,
        val hidden: Set<String>,
        val prefs: PlayerPreferences,
        val trashedUris: Set<String>
    )

    private data class ScanStatusGroup(
        val scanning: Boolean,
        val progressCount: Int,
        val permitted: Boolean,
        val loadedOnce: Boolean,
        val latestScanPresentUris: Set<String>?,
        val initialTrashedLoaded: Boolean,
        val lastMediaScanCompletedAtMs: Long = 0L
    )

    private val lastMediaScanCompletedAtMs = MutableStateFlow(0L)

    private val librarySourcesFlow = combine(
        scannedTracks,
        lazySongsFlow,
        lazyImportedTracksFlow,
        effectiveFavoriteUrisFlow,
        discoveredFolders
    ) { mediaTracks, persistedSongs, importedEntities, favList, allDiscoveredFolders ->
        LibrarySourcesGroup(
            mediaTracks = mediaTracks,
            persistedSongs = persistedSongs,
            importedEntities = importedEntities,
            favUris = favList.mapTo(HashSet()) { com.example.data.model.canonicalContentUri(it) },
            allDiscoveredFolders = allDiscoveredFolders
        )
    }

    private val trashedUrisFlow: Flow<Set<String>> = _trashedSongs
        .map { list -> list.mapTo(HashSet(list.size)) { canonicalContentUri(it.contentUri) } }
        .distinctUntilChanged()

    private val playlistAndFilterFlow = combine(
        lazyPlaylistsFlow,
        lazyPlaylistTracksFlow,
        hiddenTrackUrisFlow,
        preferences,
        trashedUrisFlow
    ) { playlistEntities, playlistTrackEntities, hidden, prefs, trashed ->
        PlaylistAndFilterGroup(
            playlistEntities = playlistEntities,
            playlistTrackEntities = playlistTrackEntities,
            hidden = hidden.mapTo(HashSet()) { com.example.data.model.canonicalContentUri(it) },
            prefs = prefs,
            trashedUris = trashed
        )
    }

    private val scanStatusFlow = combine(
        combine(isScanning, _scanProgressCount, hasAudioPermission, hasLoadedOnce, _hasLoadedInitialTrashedSongs) {
            scanning, progressCount, permitted, loadedOnce, initialTrashedLoaded ->
            ScanStatusGroup(
                scanning = scanning,
                progressCount = progressCount,
                permitted = permitted,
                loadedOnce = loadedOnce,
                latestScanPresentUris = null,
                initialTrashedLoaded = initialTrashedLoaded,
                lastMediaScanCompletedAtMs = lastMediaScanCompletedAtMs.value
            )
        },
        latestScanPresentUris
    ) { base, latestScanUris ->
        base.copy(
            latestScanPresentUris = latestScanUris,
            lastMediaScanCompletedAtMs = lastMediaScanCompletedAtMs.value
        )
    }

    val libraryState: StateFlow<LibraryUiState> = combine(
        librarySourcesFlow,
        playlistAndFilterFlow,
        scanStatusFlow
    ) { sources, pf, status ->
        val scanning = status.scanning
        val progressCount = status.progressCount
        val permitted = status.permitted
        val loadedOnce = status.loadedOnce

        // Wait for the lightweight startup MediaStore trash query before exposing the first
        // library list on API 30+, regardless of library size, so trashed songs never flash.
        if (permitted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !status.initialTrashedLoaded) {
            return@combine LibraryUiState(
                isScanning = scanning,
                scanProgressCount = progressCount,
                hasLoadedOnce = false,
                hasAudioPermission = permitted
            )
        }

        val mediaTracks = sources.mediaTracks
        val persistedSongs = sources.persistedSongs
        val importedEntities = sources.importedEntities
        val favUris = sources.favUris
        val allDiscoveredFolders = sources.allDiscoveredFolders
        val playlistEntities = pf.playlistEntities
        val playlistTrackEntities = pf.playlistTrackEntities
        val hidden = pf.hidden
        val prefs = pf.prefs
        val trashedUriSet = HashSet<String>(pf.trashedUris.size + persistedSongs.size).apply {
            addAll(pf.trashedUris)
            persistedSongs.forEach { entity ->
                if (entity.isTrashed) {
                    add(canonicalContentUri(entity.contentUri))
                }
            }
        }

        val activePersistedSongs = persistedSongs.filterNot { entity ->
            entity.isTrashed || canonicalContentUri(entity.contentUri) in trashedUriSet
        }
        val persistedByUri = activePersistedSongs.associateBy { canonicalContentUri(it.contentUri) }

        val importedTracks = importedEntities.mapIndexedNotNull { idx, entity ->
            val canonical = canonicalContentUri(entity.trackUri)
            if (canonical in trashedUriSet) return@mapIndexedNotNull null
            val stored = persistedByUri[canonical]
            val cleanTitle: String
            val cleanArtist: String
            if (stored != null && stored.displayTitle.isNotBlank() && stored.displayArtist.isNotBlank()) {
                cleanTitle = stored.displayTitle
                cleanArtist = stored.displayArtist
            } else {
                val parsed = TrackMetadataParser.parse(
                    rawTitle = entity.title,
                    rawArtist = entity.artist,
                    album = entity.album,
                    folderName = entity.folderName
                )
                cleanTitle = parsed.title
                cleanArtist = parsed.artist
            }
            AudioTrack(
                id = -1000L - idx,
                contentUri = canonical,
                title = cleanTitle,
                artist = cleanArtist,
                album = entity.album,
                folderName = entity.folderName,
                mimeType = entity.mimeType,
                durationMs = entity.durationMs,
                sizeBytes = entity.sizeBytes,
                albumArtUri = null,
                dateAddedSec = entity.addedAt / 1000L,
                isFavorite = canonical in favUris,
                displayName = stored?.displayName.orEmpty(),
                displayTitle = cleanTitle,
                displayArtist = cleanArtist,
                groupId = stored?.groupId?.ifBlank { canonical } ?: canonical,
                bitrateKbps = DuplicateSongGrouper.estimateBitrateKbps(
                    entity.sizeBytes,
                    entity.durationMs
                ),
                useOriginalTitle = stored?.useOriginalTitle ?: false,
                swapTitleArtist = stored?.swapTitleArtist ?: false
            ).takeIf { DuplicateSongGrouper.isTrackFilePresent(it) }
        }

        fun SongEntity.toCandidateAudioTrack(canonical: String): AudioTrack? {
            if (canonical in hidden || canonical in trashedUriSet) return null
            if (prefs.hideShortAudio && durationMs > 0L && durationMs < 30_000L) return null
            if (MessagingAudioFilter.isExcluded(
                    candidate = AudioFilterCandidate(
                        displayName = displayName.ifBlank { displayTitle.ifBlank { rawTitle } },
                        rawTitle = rawTitle,
                        relativePath = relativePath,
                        folderName = folderName
                    ),
                    hideMessagingAudio = prefs.hideMessagingAudio,
                    excludedFolders = prefs.excludedFolders
                )
            ) {
                return null
            }
            val cleanTitle = displayTitle.takeIf { it.isNotBlank() } ?: rawTitle
            val cleanArtist = displayArtist.takeIf { it.isNotBlank() }
                ?: rawArtist.ifBlank { "Unknown Artist" }
            val candidateTrack = AudioTrack(
                id = mediaStoreId,
                contentUri = canonical,
                title = cleanTitle,
                artist = cleanArtist,
                album = album,
                folderName = folderName,
                mimeType = mimeType,
                durationMs = durationMs,
                sizeBytes = sizeBytes,
                albumArtUri = albumArtUri,
                dateAddedSec = dateAddedSec,
                isFavorite = canonical in favUris,
                relativePath = relativePath,
                displayName = displayName,
                displayTitle = cleanTitle,
                displayArtist = cleanArtist,
                groupId = groupId.ifBlank { canonical },
                bitrateKbps = DuplicateSongGrouper.estimateBitrateKbps(sizeBytes, durationMs),
                useOriginalTitle = useOriginalTitle,
                swapTitleArtist = swapTitleArtist
            )
            return candidateTrack.takeIf { DuplicateSongGrouper.isTrackFilePresent(it) }
        }

        val rawCombinedMap = linkedMapOf<String, AudioTrack>()
        if (mediaTracks.isNotEmpty()) {
            mediaTracks.forEach { track ->
                val canonical = canonicalContentUri(track.contentUri)
                if (canonical !in hidden &&
                    canonical !in trashedUriSet &&
                    DuplicateSongGrouper.isTrackFilePresent(track) &&
                    (!prefs.hideShortAudio || track.durationMs == 0L || track.durationMs >= 30_000L)
                ) {
                    val stored = persistedByUri[canonical]
                    val cleanTitle = stored?.displayTitle?.takeIf { it.isNotBlank() } ?: track.displayTitle
                    val cleanArtist = stored?.displayArtist?.takeIf { it.isNotBlank() } ?: track.displayArtist
                    val storedGroupId = stored?.groupId?.takeIf { it.isNotBlank() } ?: track.groupId
                    rawCombinedMap[canonical] = track.copy(
                        contentUri = canonical,
                        title = cleanTitle,
                        artist = cleanArtist,
                        dateAddedSec = stored?.dateAddedSec?.takeIf { it > 0L } ?: track.dateAddedSec,
                        displayName = track.displayName.ifBlank { stored?.displayName.orEmpty() },
                        displayTitle = cleanTitle,
                        displayArtist = cleanArtist,
                        isFavorite = canonical in favUris,
                        groupId = storedGroupId,
                        useOriginalTitle = stored?.useOriginalTitle ?: track.useOriginalTitle,
                        swapTitleArtist = stored?.swapTitleArtist ?: track.swapTitleArtist
                    )
                }
            }
            // Include freshly persisted downloads (background completion or MediaStore SIZE==0 lag)
            // even before the next MediaStore rescan returns them.
            val freshCutoffMs = (status.lastMediaScanCompletedAtMs - 120_000L).coerceAtLeast(0L)
            activePersistedSongs.forEach { entity ->
                val canonical = canonicalContentUri(entity.contentUri)
                if (!rawCombinedMap.containsKey(canonical) &&
                    entity.dateAddedSec * 1000L >= freshCutoffMs
                ) {
                    entity.toCandidateAudioTrack(canonical)?.let { rawCombinedMap[canonical] = it }
                }
            }
        } else if (activePersistedSongs.isNotEmpty()) {
            // Immediate cold-start display from Room cache before background MediaStore rescan completes
            activePersistedSongs.forEach { entity ->
                val canonical = canonicalContentUri(entity.contentUri)
                entity.toCandidateAudioTrack(canonical)?.let { rawCombinedMap[canonical] = it }
            }
        }
        importedTracks.forEach { track ->
            if (track.contentUri !in hidden &&
                track.contentUri !in trashedUriSet &&
                !rawCombinedMap.containsKey(track.contentUri) &&
                (!prefs.hideShortAudio || track.durationMs == 0L || track.durationMs >= 30_000L)
            ) {
                rawCombinedMap[track.contentUri] = track
            }
        }

        val visibleSongsWithStats = activePersistedSongs.filter {
            val canonical = canonicalContentUri(it.contentUri)
            canonical !in hidden && canonical !in trashedUriSet
        }
        val rawPlayCountByUri = HashMap<String, Int>(visibleSongsWithStats.size * 2)
        val rawLastPlayedAtByUri = HashMap<String, Long>(visibleSongsWithStats.size * 2)
        for (song in visibleSongsWithStats) {
            val canonical = canonicalContentUri(song.contentUri)
            rawPlayCountByUri[canonical] = (rawPlayCountByUri[canonical] ?: 0) + song.playCount
            rawLastPlayedAtByUri[canonical] = maxOf(rawLastPlayedAtByUri[canonical] ?: 0L, song.lastPlayedAt)
        }

        val rawAllCopies = rawCombinedMap.values.toList()
        val duplicateGroups = DuplicateSongGrouper.groupTracks(
            tracks = rawAllCopies,
            playCountByUri = rawPlayCountByUri,
            lastPlayedAtByUri = rawLastPlayedAtByUri,
            favoriteUris = favUris,
            trashedUris = trashedUriSet,
            latestScanPresentUris = status.latestScanPresentUris,
            canOpenContentUri = { track -> DuplicateSongGrouper.isTrackFilePresent(getApplication(), track) },
            audioFingerprintProvider = { track -> DuplicateSongGrouper.computeAudioFingerprint(getApplication(), track) }
        )

        val copiesByGroupId = duplicateGroups.associate { it.groupId to it.copies }
        val groupByUri = HashMap<String, com.example.data.media.DuplicateGroup>(rawAllCopies.size * 2)
        val individualTrackByUri = HashMap<String, AudioTrack>(rawAllCopies.size * 2)
        for (group in duplicateGroups) {
            for (copy in group.copies) {
                val canonicalCopyUri = com.example.data.model.canonicalTrackUri(copy.contentUri)
                groupByUri[canonicalCopyUri] = group
                individualTrackByUri[canonicalCopyUri] = copy.copy(
                    isFavorite = if (prefs.showDuplicatesOnce) group.primary.isFavorite else (canonicalCopyUri in favUris)
                )
            }
        }

        val allTracks: List<AudioTrack>
        val effectivePlayCountByUri: Map<String, Int>
        val effectiveLastPlayedAtByUri: Map<String, Long>
        val resolvedTrackByUri: Map<String, AudioTrack>

        if (prefs.showDuplicatesOnce) {
            allTracks = duplicateGroups.map { it.primary }
            val countMap = HashMap<String, Int>(rawAllCopies.size * 2)
            val lastMap = HashMap<String, Long>(rawAllCopies.size * 2)
            val resolvedMap = HashMap<String, AudioTrack>(rawAllCopies.size * 2)
            for (group in duplicateGroups) {
                val canonicalPrimaryUri = com.example.data.model.canonicalTrackUri(group.primary.contentUri)
                countMap[canonicalPrimaryUri] = group.totalPlayCount
                lastMap[canonicalPrimaryUri] = group.maxLastPlayedAt
                resolvedMap[canonicalPrimaryUri] = group.primary
                for (copy in group.copies) {
                    val canonicalCopyUri = com.example.data.model.canonicalTrackUri(copy.contentUri)
                    countMap[canonicalCopyUri] = group.totalPlayCount
                    lastMap[canonicalCopyUri] = group.maxLastPlayedAt
                    resolvedMap[canonicalCopyUri] = group.primary
                }
            }
            effectivePlayCountByUri = countMap
            effectiveLastPlayedAtByUri = lastMap
            resolvedTrackByUri = resolvedMap
        } else {
            allTracks = duplicateGroups.flatMap { group ->
                group.copies.map { copy ->
                    val canonicalCopyUri = com.example.data.model.canonicalTrackUri(copy.contentUri)
                    copy.copy(isFavorite = canonicalCopyUri in favUris)
                }
            }
            effectivePlayCountByUri = rawPlayCountByUri
            effectiveLastPlayedAtByUri = rawLastPlayedAtByUri
            resolvedTrackByUri = individualTrackByUri
        }

        val filtered = sortTracks(allTracks, prefs.songsSort)

        val unsortedPlaylists = playlistEntities.map { pl ->
            val refs = playlistTrackEntities.filter { it.playlistId == pl.id }
            val rawPlaylistTracks = refs.mapNotNull { ref ->
                resolvedTrackByUri[canonicalContentUri(ref.trackUri)] ?: resolvedTrackByUri[ref.trackUri]
            }
            val tracks = if (prefs.showDuplicatesOnce) {
                rawPlaylistTracks.distinctBy { it.groupId }
            } else {
                rawPlaylistTracks
            }
            PlaylistWithTracks(
                id = pl.id,
                name = pl.name,
                createdAt = pl.createdAt,
                tracks = tracks
            )
        }
        val playlists = sortPlaylists(unsortedPlaylists, prefs.playlistsSort)

        // Section 9 & 10: Recently played, Most played, and play counts respect duplicate grouping
        val nowSec = System.currentTimeMillis() / 1000L
        val thirtyDaysAgoSec = nowSec - (30L * 24L * 3600L)

        val favTracks = allTracks.filter { it.isFavorite }
        val recentlyAddedTracks = allTracks
            .filter { it.dateAddedSec >= thirtyDaysAgoSec }
            .sortedWith(
                compareByDescending<AudioTrack> { it.dateAddedSec }
                    .thenBy { it.title.lowercase() }
            )

        val recentlyPlayedTracks: List<AudioTrack> = if (prefs.showDuplicatesOnce) {
            duplicateGroups
                .filter { it.maxLastPlayedAt > 0L }
                .sortedWith(
                    compareByDescending<com.example.data.media.DuplicateGroup> { it.maxLastPlayedAt }
                        .thenBy { it.primary.title.lowercase() }
                )
                .map { it.primary }
        } else {
            visibleSongsWithStats
                .filter { it.lastPlayedAt > 0L }
                .sortedWith(
                    compareByDescending<SongEntity> { it.lastPlayedAt }
                        .thenBy { it.displayTitle.ifBlank { it.rawTitle }.lowercase() }
                )
                .mapNotNull {
                    individualTrackByUri[com.example.data.model.canonicalContentUri(it.contentUri)]
                        ?: individualTrackByUri[it.contentUri]
                }
        }

        val mostPlayedEntries = DuplicateSongGrouper.computeMostPlayed(
            duplicateGroups = duplicateGroups,
            showDuplicatesOnce = prefs.showDuplicatesOnce,
            playCountByUri = rawPlayCountByUri,
            lastPlayedAtByUri = rawLastPlayedAtByUri,
            excludedUris = hidden
        )
        val mostPlayedTracks = mostPlayedEntries.map { it.track }
        val mostPlayedCountByUri = mostPlayedEntries.associate {
            com.example.data.model.canonicalContentUri(it.track.contentUri) to it.playCount
        }

        val autoPlaylists = listOf(
            AutoPlaylist(AutoPlaylistKind.FAVORITES, favTracks),
            AutoPlaylist(AutoPlaylistKind.RECENTLY_ADDED, recentlyAddedTracks),
            AutoPlaylist(AutoPlaylistKind.RECENTLY_PLAYED, recentlyPlayedTracks),
            AutoPlaylist(AutoPlaylistKind.MOST_PLAYED, mostPlayedTracks)
        )

        val rawAlbums = allTracks.groupBy { it.album }.map { (albumName, tracks) ->
            AlbumGroup(
                name = albumName,
                artist = tracks.firstOrNull()?.artist ?: "Unknown artist",
                albumArtUri = tracks.firstNotNullOfOrNull { it.albumArtUri },
                tracks = tracks
            )
        }
        val albums = sortAlbums(rawAlbums, prefs.albumsSort)

        val rawFolders = allTracks.groupBy { it.folderName }.map { (folder, tracks) ->
            FolderGroup(folderName = folder, tracks = tracks)
        }
        val folders = sortFolders(rawFolders, prefs.foldersSort)

        val relativePathMap = HashMap<String, String>(rawAllCopies.size * 2)
        for (group in duplicateGroups) {
            relativePathMap[group.primary.contentUri] = group.primary.relativePath
            for (copy in group.copies) {
                relativePathMap[copy.contentUri] = copy.relativePath
            }
        }

        val effectiveDiscoveredFolders = if (allDiscoveredFolders.isNotEmpty()) {
            allDiscoveredFolders
        } else {
            activePersistedSongs.asSequence()
                .map { it.folderName }
                .filter { it.isNotBlank() }
                .distinct()
                .sortedBy { it.lowercase() }
                .toList()
        }

        LibraryUiState(
            allTracks = allTracks,
            filteredTracks = filtered,
            favoriteTracks = favTracks,
            recentlyPlayedTracks = recentlyPlayedTracks,
            playlists = playlists,
            autoPlaylists = autoPlaylists,
            albums = albums,
            folders = folders,
            discoveredFolders = effectiveDiscoveredFolders,
            playCountByUri = effectivePlayCountByUri,
            mostPlayedCountByUri = mostPlayedCountByUri,
            lastPlayedAtByUri = effectiveLastPlayedAtByUri,
            relativePathByUri = relativePathMap,
            copiesByGroupId = copiesByGroupId,
            allCopiesByUri = resolvedTrackByUri,
            searchQuery = "",
            isScanning = scanning,
            scanProgressCount = progressCount,
            hasLoadedOnce = loadedOnce || activePersistedSongs.isNotEmpty(),
            hasAudioPermission = permitted
        ).also {
            if (roomSongsEmitted && !_hasLoadedCachedLibrary.value) {
                _hasLoadedCachedLibrary.value = true
            }
        }
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = LibraryUiState()
    )

    // Section 4: Listening history weekly summary & Paging 3 stream with sticky day headers
    val weeklyHistorySummary: StateFlow<WeeklyHistorySummary> = combine(
        lazyVisiblePlayEventsFlow,
        libraryState.map { state -> state.allCopiesByUri }.distinctUntilChanged()
    ) { events, tracksByUri ->
        val normalizedEvents = events.mapNotNull { event ->
            val canonicalSongId = com.example.data.model.canonicalTrackUri(event.songId)
            val resolved = tracksByUri[canonicalSongId] ?: return@mapNotNull null
            if (resolved.contentUri != event.songId) {
                event.copy(songId = resolved.contentUri)
            } else {
                event
            }
        }
        HistoryFormatter.computeWeeklySummary(normalizedEvents, tracksByUri)
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = WeeklyHistorySummary()
    )

    private val rawHistoryPagingFlow: Flow<PagingData<PlayEventHistoryRow>> = Pager(
        config = PagingConfig(pageSize = 30, enablePlaceholders = false),
        pagingSourceFactory = { repository.historyPagingSource() }
    ).flow.cachedIn(viewModelScope)

    val historyPagingFlow: Flow<PagingData<HistoryPagingItem>> = combineHistoryPagingFlow(
        cachedRawPagingFlow = rawHistoryPagingFlow,
        filterStateFlow = combine(
            libraryState.map { it.hasLoadedOnce to it.allCopiesByUri }.distinctUntilChanged(),
            preferences.map { it.hideMessagingAudio to it.excludedFolders }.distinctUntilChanged()
        ) { (loadedOnce, copiesByUri), (hideMessaging, excludedFolders) ->
            HistoryFilterSnapshot(
                hasLoadedOnce = loadedOnce,
                allCopiesByUri = copiesByUri,
                hideMessagingAudio = hideMessaging,
                excludedFolders = excludedFolders
            )
        }
    )

    // Section 11: Pre-normalized search snapshot kept in sync off main thread
    private val preNormalizedSongs = MutableStateFlow<List<PreNormalizedSong>>(emptyList())

    // Section 11: Debounced 120ms off-main-thread FTS4 + ranked fuzzy search results
    val searchResults: StateFlow<SearchResults> = combine(
        searchQuery.debounce(120L).distinctUntilChanged(),
        preNormalizedSongs,
        libraryState.map { Triple(it.albums, it.folders, it.playlists) }.distinctUntilChanged()
    ) { query, songs, collections ->
        SearchInput(query, songs, collections.first, collections.second, collections.third)
    }.mapLatest { input ->
        if (input.query.isBlank()) {
            SearchResults(query = "")
        } else {
            val ftsQuery = SearchEngine.buildFtsPrefixQuery(input.query)
            val ftsMatchedUris = if (ftsQuery.isNotEmpty()) {
                runCatching {
                    repository.searchIndexFts(ftsQuery)
                        .mapTo(HashSet()) { com.example.data.model.canonicalTrackUri(it.trackUri) }
                }.getOrNull()
            } else {
                null
            }
            SearchEngine.search(
                rawQuery = input.query,
                preNormalizedSongs = input.songs,
                albums = input.albums,
                folders = input.folders,
                playlists = input.playlists,
                ftsMatchedUris = ftsMatchedUris
            )
        }
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SearchResults()
    )

    private data class SearchInput(
        val query: String,
        val songs: List<PreNormalizedSong>,
        val albums: List<AlbumGroup>,
        val folders: List<FolderGroup>,
        val playlists: List<PlaylistWithTracks>
    )

    private fun loadInitialTrashedSongsIfNeeded(forceReload: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !hasAudioPermission.value) {
            _hasLoadedInitialTrashedSongs.value = true
            return
        }
        if (!forceReload && (_hasLoadedInitialTrashedSongs.value || initialTrashedLoadJob?.isActive == true)) {
            return
        }
        if (forceReload) {
            _hasLoadedInitialTrashedSongs.value = false
        }
        initialTrashedLoadJob?.cancel()
        initialTrashedLoadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val queried = runCatching {
                    AndroidDeviceDeleteGateway.queryTrashedSongsOrNull(getApplication())
                }.getOrNull()
                if (queried != null) {
                    _trashedSongs.value = queried
                }
            } finally {
                _hasLoadedInitialTrashedSongs.value = true
            }
        }
    }

    init {
        // Load MediaStore trashed IDs immediately on cold start (for ANY library size, including 250+
        // libraries whose full scan is deferred) so trashed songs never briefly appear in library lists.
        if (hasAudioPermission.value && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            loadInitialTrashedSongsIfNeeded(forceReload = false)
        }

        // Defer all non-critical startup work until AFTER the first frame has rendered so
        // cold startup renders the cached Room library immediately without main-thread stalls.
        viewModelScope.launch(Dispatchers.Default) {
            firstFrameRendered.first { it }

            // 1. Trigger background MediaStore rescan if permission was already granted at launch.
            // Large cached libraries run their background rescan/backfill via battery-aware WorkManager;
            // empty caches or small libraries scan immediately so results appear live.
            val cachedSongCount = withContext(Dispatchers.IO) {
                runCatching { database.musicDao().getAllSongUrisSync().size }.getOrDefault(0)
            }
            if (initialScanRequested.value && hasAudioPermission.value) {
                initialScanRequested.value = false
                if (cachedSongCount >= LibrarySyncWorker.LARGE_LIBRARY_THRESHOLD) {
                    hasLoadedOnce.value = true
                    launch(Dispatchers.IO) {
                        runCatching {
                            repository.repairOrphanedLibraryData(
                                context = getApplication(),
                                hasAudioPermission = hasAudioPermission.value
                            )
                        }
                    }
                    LibrarySyncWorker.enqueueBatteryAwareSync(
                        context = getApplication(),
                        mode = LibrarySyncWorker.MODE_SCAN_AND_BACKFILL,
                        policy = ExistingWorkPolicy.KEEP
                    )
                } else {
                    withContext(Dispatchers.Main.immediate) {
                        refreshLibrary(announceResult = false)
                    }
                }
            } else {
                launch(Dispatchers.IO) {
                    runCatching {
                        repository.repairOrphanedLibraryData(
                            context = getApplication(),
                            hasAudioPermission = hasAudioPermission.value
                        )
                    }
                }
            }

            // 2. DSP migration, MediaController connection, and EQ restoration off the first frame
            launch(Dispatchers.IO) {
                runCatching { prefsRepo.ensureCleanDspMigration() }
                val savedPrefs = prefsRepo.preferencesFlow.first()
                val savedBands = savedPrefs.bandLevelsCsv
                    .split(",")
                    .mapNotNull { it.trim().toIntOrNull() }
                withContext(Dispatchers.Main.immediate) {
                    playbackController.connect()
                }
                AudioEffectManager.restoreSavedSettings(
                    enabled = savedPrefs.eqEnabled,
                    presetName = savedPrefs.activePresetName,
                    bandLevels = savedBands,
                    bassBoostValue = savedPrefs.bassBoostStrength,
                    virtualizerValue = savedPrefs.virtualizerStrength,
                    loudnessGainValue = savedPrefs.loudnessGainMb
                )
            }

            // 2b. Surface playback errors ("Couldn't play {title}") as snackbars
            launch(Dispatchers.Main.immediate) {
                playbackController.playerErrorEvents.collect { message ->
                    showSnackbar(message)
                }
            }

            // 3. Keep favorites synced with PlaybackController
            launch(Dispatchers.Default) {
                combine(
                    effectiveFavoriteUrisFlow,
                    libraryState.map { it.copiesByGroupId }.distinctUntilChanged(),
                    preferences.map { it.showDuplicatesOnce }.distinctUntilChanged()
                ) { uris, copiesByGroupId, dedup ->
                    val rawSet = uris.mapTo(HashSet(uris.size)) { com.example.data.model.canonicalTrackUri(it) }
                    if (!dedup || copiesByGroupId.isEmpty()) {
                        rawSet
                    } else {
                        buildSet {
                            addAll(rawSet)
                            copiesByGroupId.values.forEach { copies ->
                                if (copies.any { com.example.data.model.canonicalTrackUri(it.contentUri) in rawSet }) {
                                    copies.forEach { add(com.example.data.model.canonicalTrackUri(it.contentUri)) }
                                }
                            }
                        }
                    }
                }.collect { effectiveFavUris ->
                    withContext(Dispatchers.Main.immediate) {
                        playbackController.refreshFavoriteFlag(effectiveFavUris)
                    }
                }
            }

            // 4. Background metadata backfill for existing Room rows (updates library live via songsFlow).
            // Large libraries defer to battery-aware WorkManager; small libraries run immediately.
            launch(Dispatchers.IO) {
                if (cachedSongCount >= LibrarySyncWorker.LARGE_LIBRARY_THRESHOLD) {
                    LibrarySyncWorker.enqueueBatteryAwareSync(
                        context = getApplication(),
                        mode = LibrarySyncWorker.MODE_BACKFILL_ONLY,
                        policy = ExistingWorkPolicy.KEEP
                    )
                } else {
                    runCatching { repository.backfillSongMetadata() }
                }
            }

            // 5. Keep Room FTS4 search_index, pre-normalized memory cache, and active queue metadata synced off main thread
            launch(Dispatchers.Default) {
                libraryState
                    .map { Triple(it.allTracks, it.playlists, it.allCopiesByUri) }
                    .distinctUntilChanged()
                    .collect { (tracks, playlists, allCopiesByUri) ->
                        preNormalizedSongs.value = SearchEngine.preNormalizeSongs(tracks, playlists)
                        val entries = SearchEngine.buildIndexEntities(tracks, playlists)
                        runCatching { repository.replaceSearchIndex(entries) }
                        if (tracks.isNotEmpty() || allCopiesByUri.isNotEmpty()) {
                            val byUri = if (allCopiesByUri.isNotEmpty()) {
                                allCopiesByUri + tracks.associateBy { it.contentUri }
                            } else {
                                tracks.associateBy { it.contentUri }
                            }
                            withContext(Dispatchers.Main.immediate) {
                                playbackController.syncTrackMetadata(byUri)
                            }
                        }
                    }
            }

            // 6. Restore last queue, song, and position paused after first frame (never blocks frame 1)
            launch(Dispatchers.Default) {
                val lib = libraryState.first { it.allTracks.isNotEmpty() }
                if (!hasRestoredLastSession) {
                    hasRestoredLastSession = true
                    if (playbackController.uiState.value.currentTrack == null) {
                        val saved = prefsRepo.preferencesFlow.first().savedSession
                        if (saved.queueUris.isNotEmpty()) {
                            val byUri = lib.allTracks.associateBy { com.example.data.model.canonicalTrackUri(it.contentUri) }
                            val restoredQueue = saved.queueUris.mapNotNull {
                                byUri[com.example.data.model.canonicalTrackUri(it)]
                            }
                            if (restoredQueue.isNotEmpty()) {
                                val idx = saved.currentIndex.coerceIn(0, restoredQueue.lastIndex)
                                withContext(Dispatchers.Main.immediate) {
                                    playbackController.restorePausedSession(
                                        tracks = restoredQueue,
                                        startIndex = idx,
                                        positionMs = saved.positionMs,
                                        sourceLabel = saved.sourceLabel
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 7. Observe completed downloads (DB persistence already happened in DownloadCaptureManager;
            // this collector is strictly idempotent UI refresh + snackbar feedback).
            launch(Dispatchers.IO) {
                downloadManager.completedEvents.collect { event ->
                    val viaLabel = downloadManager.tasks.value
                        .firstOrNull { it.id == event.id }
                        ?.downloadEngine
                        ?.viaLabel
                        ?: DownloadEngine.WEBSITE.viaLabel
                    withContext(Dispatchers.Main.immediate) {
                        refreshLibrary(announceResult = false)
                        showSnackbar("Saved ${event.fileName} · $viaLabel")
                    }
                }
            }

            // 8. Low-priority serialized next-track preloader (cropped artwork + colors + audio analysis)
            launch(Dispatchers.Default) {
                combine(
                    playerState.map { Triple(it.currentTrack?.contentUri, it.isPlaying, it.durationMs) }.distinctUntilChanged(),
                    upNextState.map { it.nextTrack }.distinctUntilChanged()
                ) { (currentUri, playing, _), nextTrack ->
                    Triple(currentUri, playing, nextTrack)
                }.collect { (currentUri, playing, nextTrack) ->
                    nextTrackPreloadJob?.cancel()
                    val canonicalCurrent = currentUri?.let { com.example.data.model.canonicalTrackUri(it) }
                    val canonicalNext = nextTrack?.contentUri?.let { com.example.data.model.canonicalTrackUri(it) }
                    if (!playing || canonicalCurrent.isNullOrBlank() || nextTrack == null || canonicalNext == canonicalCurrent) {
                        return@collect
                    }
                    val appContext = getApplication<Application>()
                    val expectedCurrent = canonicalCurrent
                    nextTrackPreloadJob = launch(Dispatchers.Default) {
                        val stillNeeded = {
                            playerState.value.isPlaying &&
                                playerState.value.currentTrack?.contentUri?.let { com.example.data.model.canonicalTrackUri(it) } == expectedCurrent &&
                                upNextState.value.nextTrack?.contentUri?.let { com.example.data.model.canonicalTrackUri(it) } == canonicalNext
                        }
                        NowPlayingArtworkProcessor.preloadTrack(
                            context = appContext,
                            expectedCurrentTrackUri = expectedCurrent,
                            nextTrackUri = nextTrack.contentUri,
                            nextFallbackArtUri = nextTrack.albumArtUri,
                            isStillNeeded = stillNeeded
                        )
                        if (!stillNeeded()) return@launch
                        val cacheId = if (nextTrack.id > 0L) {
                            nextTrack.id.toString()
                        } else {
                            AudioFftSpectrumBeatAnalyzer.resolveSongCacheFileKey(nextTrack.contentUri)
                        }
                        AudioFftSpectrumBeatAnalyzer.preloadForNextTrack(
                            context = appContext,
                            expectedCurrentTrackUri = expectedCurrent,
                            nextTrackUri = nextTrack.contentUri,
                            songId = cacheId,
                            durationHintMs = nextTrack.durationMs,
                            isStillNeeded = stillNeeded
                        )
                        if (!stillNeeded()) return@launch
                        WaveformAnalyzer.preloadEnvelopeForNextTrack(
                            context = appContext,
                            expectedCurrentTrackUri = expectedCurrent,
                            nextTrackUri = nextTrack.contentUri,
                            durationHintMs = nextTrack.durationMs,
                            isStillNeeded = stillNeeded
                        )
                    }
                }
            }
        }
    }

    fun onFirstFrameRendered() {
        firstFrameRendered.value = true
    }

    fun showSnackbar(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        _snackbarMessage.value = PulseSnackbarMessage(
            text = text,
            actionLabel = actionLabel,
            onAction = onAction
        )
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun persistPlaybackSnapshot() {
        playbackController.persistSnapshotNow()
    }

    fun onPermissionUpdated(granted: Boolean) {
        val wasGranted = hasAudioPermission.value
        if (granted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !wasGranted) {
                _hasLoadedInitialTrashedSongs.value = false
            }
            hasAudioPermission.value = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !_hasLoadedInitialTrashedSongs.value) {
                loadInitialTrashedSongsIfNeeded(forceReload = false)
            }
            if (firstFrameRendered.value) {
                refreshLibrary(announceResult = false)
            } else {
                initialScanRequested.value = true
            }
        } else {
            hasAudioPermission.value = false
            _hasLoadedInitialTrashedSongs.value = true
            hasLoadedOnce.value = true
        }
    }

    fun markPostNotificationsPrompted() {
        viewModelScope.launch {
            prefsRepo.markPostNotificationsPrompted()
        }
    }

    fun refreshLibrary(announceResult: Boolean = false, forceLibraryUpdatedMessage: Boolean = false) {
        refreshLibraryJob?.cancel()
        refreshLibraryJob = viewModelScope.launch {
            pendingRestoreJob?.join()
            _scanProgressCount.value = 0
            isScanning.value = true
            val currentPrefs = prefsRepo.preferencesFlow.first()
            val scanResult = repository.scanDeviceTracks(
                excludedFolders = currentPrefs.excludedFolders,
                hideMessagingAudio = currentPrefs.hideMessagingAudio,
                onProgressCount = { count -> _scanProgressCount.value = count }
            )
            if (!scanResult.queryFailed) {
                _scanProgressCount.value = scanResult.tracks.size
                lastMediaScanCompletedAtMs.value = System.currentTimeMillis()
                scannedTracks.value = scanResult.tracks
                latestScanPresentUris.value = scanResult.tracks.mapTo(HashSet(scanResult.tracks.size)) {
                    canonicalContentUri(it.contentUri)
                }
                discoveredFolders.value = scanResult.allFolders.sortedBy { it.lowercase() }
            }
            val (importedUris, trashedUriSet) = withContext(Dispatchers.IO) {
                val queriedTrashed = if (
                    hasAudioPermission.value &&
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R
                ) {
                    runCatching {
                        AndroidDeviceDeleteGateway.queryTrashedSongsOrNull(getApplication())
                    }.getOrNull()
                } else {
                    emptyList()
                }
                val trashQueryFailed = hasAudioPermission.value &&
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R &&
                    queriedTrashed == null
                val trashedList = queriedTrashed.orEmpty()
                if (hasAudioPermission.value &&
                    !trashQueryFailed &&
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R
                ) {
                    _trashedSongs.value = trashedList
                    _hasLoadedInitialTrashedSongs.value = true
                }
                val trashedUris = trashedList.mapTo(HashSet(trashedList.size)) {
                    canonicalContentUri(it.contentUri)
                }
                val knownPresent = (scanResult.songEntities.mapTo(HashSet(scanResult.songEntities.size)) {
                    canonicalContentUri(it.contentUri)
                } + scanResult.excludedUris.map { canonicalContentUri(it) }).takeIf { hasAudioPermission.value }

                runCatching {
                    repository.syncScannedSongs(
                        songs = scanResult.songEntities,
                        excludedUris = scanResult.excludedUris,
                        hasAudioPermission = hasAudioPermission.value,
                        trashedUris = trashedUris,
                        mediaStoreQueryFailed = scanResult.queryFailed || trashQueryFailed
                    )
                }
                if (hasAudioPermission.value && !scanResult.queryFailed && !trashQueryFailed) {
                    val existingSongCount = runCatching {
                        database.musicDao().getAllSongsSync().size
                    }.getOrDefault(0)
                    if (knownPresent != null && (knownPresent.isNotEmpty() || existingSongCount == 0)) {
                        runCatching { prefsRepo.markPostMigrationV10ScanCompleted(true) }
                        if (scanResult.scannedVolumeNames.isNotEmpty()) {
                            runCatching { prefsRepo.recordLibraryStorageVolumes(scanResult.scannedVolumeNames) }
                        }
                    }
                }
                val postMigrationScanDone = runCatching {
                    prefsRepo.isPostMigrationV10ScanCompleted()
                }.getOrDefault(false)
                val recordedVolumes = runCatching {
                    prefsRepo.getLibraryStorageVolumes()
                }.getOrDefault(emptySet())
                runCatching {
                    repository.repairOrphanedLibraryData(
                        context = getApplication(),
                        knownPresentMediaUris = knownPresent,
                        knownTrashedUris = if (hasAudioPermission.value && !trashQueryFailed) trashedUris else null,
                        hasAudioPermission = hasAudioPermission.value,
                        mediaStoreQueryFailed = scanResult.queryFailed || trashQueryFailed,
                        hasCompletedPostMigrationScan = postMigrationScanDone,
                        recordedLibraryVolumes = recordedVolumes
                    )
                }
                runCatching { repository.backfillSongMetadata() }
                val imported = runCatching {
                    repository.importedTracksFlow.first().mapTo(HashSet()) { canonicalContentUri(it.trackUri) }
                }.getOrDefault(emptySet())
                imported to trashedUris
            }
            if (!scanResult.queryFailed) {
                val includedUriSet = scanResult.tracks.mapTo(HashSet(scanResult.tracks.size)) {
                    canonicalContentUri(it.contentUri)
                }
                val queueTracks = playbackController.uiState.value.queue
                val queueFilteredUris = queueTracks
                    .filter { track ->
                        val canonical = canonicalContentUri(track.contentUri)
                        canonical in trashedUriSet ||
                            !DuplicateSongGrouper.isTrackFilePresent(track) ||
                            (canonical !in importedUris && (
                                MessagingAudioFilter.isExcluded(
                                    candidate = AudioFilterCandidate(
                                        displayName = track.displayTitle,
                                        rawTitle = track.title,
                                        relativePath = track.relativePath,
                                        folderName = track.folderName
                                    ),
                                    hideMessagingAudio = currentPrefs.hideMessagingAudio,
                                    excludedFolders = currentPrefs.excludedFolders
                                ) || (hasAudioPermission.value && includedUriSet.isNotEmpty() && canonical !in includedUriSet)
                            ))
                    }
                    .map { it.contentUri }
                val savedFilteredUris = if (hasAudioPermission.value && includedUriSet.isNotEmpty()) {
                    currentPrefs.savedSession.queueUris.filter { uri ->
                        val canonical = canonicalContentUri(uri)
                        canonical in trashedUriSet || (canonical !in importedUris && canonical !in includedUriSet)
                    }
                } else {
                    emptyList()
                }
                val urisToStrip = (scanResult.excludedUris + queueFilteredUris + savedFilteredUris + trashedUriSet).toSet()
                if (urisToStrip.isNotEmpty()) {
                    playbackController.removeTracksByUris(urisToStrip)
                    prefsRepo.removeUrisFromSavedSession(urisToStrip)
                    if (downloadManagerCreated) {
                        val missingToClear = (queueFilteredUris + savedFilteredUris + trashedUriSet).toList()
                        if (missingToClear.isNotEmpty()) {
                            downloadManager.clearSavedTrackReferences(missingToClear)
                        }
                    }
                }
            }
            hasLoadedOnce.value = true
            isScanning.value = false
            val filterChanged = hasPendingExcludedFolderChanges
            hasPendingExcludedFolderChanges = false
            if (filterChanged || forceLibraryUpdatedMessage) {
                showSnackbar("Library updated")
            } else if (announceResult) {
                val total = libraryState.value.allTracks.size.coerceAtLeast(scanResult.tracks.size)
                showSnackbar("Found $total songs")
            }
        }
    }

    fun importAudioFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var count = 0
            uris.forEach { uri ->
                if (repository.importAudioFile(uri)) count++
            }
            if (count > 0) {
                showSnackbar("Imported $count ${if (count == 1) "song" else "songs"}")
            }
        }
    }

    fun selectTab(tab: LibraryTab) {
        _selectedTab.value = tab
    }

    fun navigateTo(destination: AppDestination) {
        _currentDestination.value = destination
    }

    fun openEqualizerSheet() {
        _isEqualizerSheetOpen.value = true
    }

    fun closeEqualizerSheet() {
        _isEqualizerSheetOpen.value = false
    }

    fun openAlbumFromTrack(albumName: String) {
        _currentDestination.value = AppDestination.LIBRARY
        _selectedTab.value = LibraryTab.ALBUMS
        _requestedAlbumName.value = albumName
    }

    fun clearRequestedAlbum() {
        _requestedAlbumName.value = null
    }

    fun openFolderFromSearch(folderName: String) {
        _currentDestination.value = AppDestination.LIBRARY
        _selectedTab.value = LibraryTab.FOLDERS
        _requestedFolderName.value = folderName
    }

    fun clearRequestedFolder() {
        _requestedFolderName.value = null
    }

    fun openPlaylistFromSearch(playlistId: Long) {
        _currentDestination.value = AppDestination.LIBRARY
        _selectedTab.value = LibraryTab.PLAYLISTS
        _requestedPlaylistId.value = playlistId
    }

    fun clearRequestedPlaylist() {
        _requestedPlaylistId.value = null
    }

    fun openAutoPlaylist(kind: AutoPlaylistKind) {
        _currentDestination.value = AppDestination.LIBRARY
        _selectedTab.value = LibraryTab.PLAYLISTS
        _requestedAutoPlaylistKind.value = kind
    }

    fun clearRequestedAutoPlaylist() {
        _requestedAutoPlaylistKind.value = null
    }

    fun openArtistDetail(artistName: String) {
        _requestedArtistName.value = artistName
    }

    fun clearRequestedArtist() {
        _requestedArtistName.value = null
    }

    // Section 11: Search & recent searches
    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun applyExternalSearchQuery(query: String) {
        searchQuery.value = query
        _externalSearchCommand.value = (++externalSearchSeq) to query
    }

    fun setSearchFilter(filter: SearchFilter) {
        _searchFilter.value = filter
    }

    fun addRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.addRecentSearch(clean)
        }
    }

    fun removeRecentSearch(query: String) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.removeRecentSearch(query)
        }
    }

    fun clearRecentSearches() {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.clearRecentSearches()
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.setThemeMode(mode)
        }
    }

    fun setDownloadEngineChoice(choice: DownloadEngineChoice) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.setDownloadEngineChoice(choice)
        }
    }

    fun setAutoUpdateEngine(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.setAutoUpdateEngine(enabled)
            EngineAutoUpdateWorker.syncSchedule(getApplication(), enabled)
        }
    }

    fun triggerManualEngineUpdate() {
        viewModelScope.launch(Dispatchers.IO) {
            YtDlpUpdateCoordinator.runStableUpdate(
                context = getApplication(),
                trigger = "manual",
                prefsRepo = prefsRepo
            )
        }
    }

    fun setSpeedOptimizations(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.setSpeedOptimizations(enabled)
        }
    }

    fun clearEngineCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val freedBytes = BuiltInDownloadEngine.clearEngineCache(
                context = getApplication(),
                reason = "settings"
            )
            _engineCacheMessage.value = if (freedBytes >= 1024L * 1024L) {
                String.format(java.util.Locale.US, "Cleared %.1f MB", freedBytes / (1024.0 * 1024.0))
            } else if (freedBytes > 0L) {
                "Cleared ${(freedBytes / 1024L).coerceAtLeast(1L)} KB"
            } else {
                "Cache cleared"
            }
        }
    }

    fun setAnimationStyle(style: PlayerAnimationStyle) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.setAnimationStyle(style)
        }
    }

    fun setBeatVisualsMode(mode: BeatVisualsMode) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.setBeatVisualsMode(mode)
        }
    }

    fun setSortForTab(tab: SortTabKey, field: SortField, direction: SortDirection) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.setSortForTab(tab, TabSortOrder(field, direction))
        }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.setCrossfadeSeconds(seconds)
        }
    }

    fun setEvenOutVolume(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.setEvenOutVolume(enabled)
        }
    }

    fun setHideShortAudio(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.setHideShortAudio(enabled)
        }
    }

    fun setHideMessagingAudio(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.setHideMessagingAudio(enabled)
            hasPendingExcludedFolderChanges = true
            withContext(Dispatchers.Main.immediate) {
                refreshLibrary(forceLibraryUpdatedMessage = true)
            }
        }
    }

    fun setShowDuplicatesOnce(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.setShowDuplicatesOnce(enabled)
        }
    }

    fun addExcludedFolder(folder: String) {
        val clean = folder.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val current = prefsRepo.preferencesFlow.first().excludedFolders
            if (current.none { it.equals(clean, ignoreCase = true) }) {
                prefsRepo.setExcludedFolders(current + clean)
                hasPendingExcludedFolderChanges = true
                withContext(Dispatchers.Main.immediate) {
                    refreshLibrary(forceLibraryUpdatedMessage = true)
                }
            }
        }
    }

    fun removeExcludedFolder(folder: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = prefsRepo.preferencesFlow.first().excludedFolders
            val updated = current.filterNot { it.equals(folder, ignoreCase = true) }.toSet()
            if (updated.size != current.size) {
                prefsRepo.setExcludedFolders(updated)
                hasPendingExcludedFolderChanges = true
                withContext(Dispatchers.Main.immediate) {
                    refreshLibrary(forceLibraryUpdatedMessage = true)
                }
            }
        }
    }

    fun restoreDefaultExcludedFolders() {
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.restoreDefaultExcludedFolders()
            hasPendingExcludedFolderChanges = true
            withContext(Dispatchers.Main.immediate) {
                refreshLibrary(forceLibraryUpdatedMessage = true)
            }
        }
    }

    fun playTrack(
        track: AudioTrack,
        queue: List<AudioTrack>,
        sourceLabel: String = "Songs"
    ) {
        val targetUri = com.example.data.model.canonicalTrackUri(track.contentUri)
        val index = queue.indexOfFirst {
            com.example.data.model.canonicalTrackUri(it.contentUri) == targetUri
        }.coerceAtLeast(0)
        playbackController.playQueue(queue, index, sourceLabel)
    }

    fun playAllTracks(
        tracks: List<AudioTrack>,
        sourceLabel: String = "Songs"
    ) {
        if (tracks.isEmpty()) return
        playbackController.playQueue(tracks, 0, sourceLabel, disableShuffle = true)
    }

    fun shuffleTracks(
        tracks: List<AudioTrack>,
        sourceLabel: String = "Songs"
    ) {
        if (tracks.isEmpty()) return
        playbackController.playShuffled(tracks, sourceLabel)
    }

    fun playNext(track: AudioTrack) {
        playbackController.playNext(track)
        showSnackbar("Playing next: ${track.title}")
    }

    fun addToQueue(track: AudioTrack) {
        playbackController.addToQueue(track)
        showSnackbar("Added to queue")
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        playbackController.moveQueueItem(fromIndex, toIndex)
    }

    fun moveUpNextItem(fromVisibleIndex: Int, toVisibleIndex: Int) {
        playbackController.moveUpNextItem(fromVisibleIndex, toVisibleIndex)
    }

    fun toggleUseOriginalTitle(track: AudioTrack) {
        setUseOriginalTitle(track, !track.useOriginalTitle)
    }

    fun setUseOriginalTitle(track: AudioTrack, useOriginalTitle: Boolean) {
        viewModelScope.launch {
            val targetUri = com.example.data.model.canonicalTrackUri(track.contentUri)
            val updatedEntity = withContext(Dispatchers.IO) {
                repository.setUseOriginalTitle(
                    contentUri = targetUri,
                    useOriginalTitle = useOriginalTitle,
                    fallbackTrack = track
                )
            }
            if (updatedEntity != null) {
                scannedTracks.value = scannedTracks.value.map { item ->
                    if (com.example.data.model.canonicalTrackUri(item.contentUri) == targetUri) {
                        item.copy(
                            title = updatedEntity.displayTitle,
                            artist = updatedEntity.displayArtist,
                            displayTitle = updatedEntity.displayTitle,
                            displayArtist = updatedEntity.displayArtist,
                            useOriginalTitle = updatedEntity.useOriginalTitle,
                            swapTitleArtist = updatedEntity.swapTitleArtist
                        )
                    } else {
                        item
                    }
                }
                val updatedTrack = track.copy(
                    contentUri = targetUri,
                    title = updatedEntity.displayTitle,
                    artist = updatedEntity.displayArtist,
                    displayTitle = updatedEntity.displayTitle,
                    displayArtist = updatedEntity.displayArtist,
                    useOriginalTitle = updatedEntity.useOriginalTitle,
                    swapTitleArtist = updatedEntity.swapTitleArtist
                )
                playbackController.syncTrackMetadata(mapOf(targetUri to updatedTrack))
            }
        }
    }

    fun toggleSwapTitleArtist(track: AudioTrack) {
        setSwapTitleArtist(track, !track.swapTitleArtist)
    }

    fun setSwapTitleArtist(track: AudioTrack, swapTitleArtist: Boolean) {
        viewModelScope.launch {
            val targetUri = com.example.data.model.canonicalTrackUri(track.contentUri)
            val updatedEntity = withContext(Dispatchers.IO) {
                repository.setSwapTitleArtist(
                    contentUri = targetUri,
                    swapTitleArtist = swapTitleArtist,
                    fallbackTrack = track
                )
            }
            if (updatedEntity != null) {
                scannedTracks.value = scannedTracks.value.map { item ->
                    if (com.example.data.model.canonicalTrackUri(item.contentUri) == targetUri) {
                        item.copy(
                            title = updatedEntity.displayTitle,
                            artist = updatedEntity.displayArtist,
                            displayTitle = updatedEntity.displayTitle,
                            displayArtist = updatedEntity.displayArtist,
                            useOriginalTitle = updatedEntity.useOriginalTitle,
                            swapTitleArtist = updatedEntity.swapTitleArtist
                        )
                    } else {
                        item
                    }
                }
                val updatedTrack = track.copy(
                    contentUri = targetUri,
                    title = updatedEntity.displayTitle,
                    artist = updatedEntity.displayArtist,
                    displayTitle = updatedEntity.displayTitle,
                    displayArtist = updatedEntity.displayArtist,
                    useOriginalTitle = updatedEntity.useOriginalTitle,
                    swapTitleArtist = updatedEntity.swapTitleArtist
                )
                playbackController.syncTrackMetadata(mapOf(targetUri to updatedTrack))
            }
        }
    }

    fun clearListeningHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearListeningHistory()
        }
        showSnackbar("Listening history cleared")
    }

    fun removeQueueItemWithUndo(index: Int) {
        val removed = playbackController.removeQueueItem(index) ?: return
        val (track, oldIndex) = removed
        showSnackbar(
            text = "Removed ${track.title} from queue",
            actionLabel = "Undo",
            onAction = { playbackController.reinsertQueueItem(track, oldIndex) }
        )
    }

    fun stopAndHideMiniPlayerWithUndo() {
        if (playbackController.stopAndHide()) {
            showSnackbar(
                text = "Playback stopped",
                actionLabel = "Undo",
                onAction = { playbackController.restoreStoppedSession() }
            )
        }
    }

    // Section 10a: "Remove from library" (optimistic instant UI + background Room/DataStore write)
    fun removeTracksFromLibrary(tracks: List<AudioTrack>) {
        if (tracks.isEmpty()) return
        val uris = tracks.map { com.example.data.model.canonicalTrackUri(it.contentUri) }
        val uriSet = uris.toSet()
        clearSelection()
        optimisticHiddenUris.update { it + uriSet }
        playbackController.removeTracksByUris(uriSet)
        showSnackbar(
            text = "Removed from library",
            actionLabel = "Undo",
            onAction = {
                optimisticHiddenUris.update { it - uriSet }
                viewModelScope.launch(Dispatchers.IO) {
                    repository.unhideTracks(uris)
                }
            }
        )
        viewModelScope.launch(Dispatchers.IO) {
            val hiddenEntities = tracks.map { track ->
                HiddenTrackEntity(
                    trackUri = com.example.data.model.canonicalTrackUri(track.contentUri),
                    title = track.title,
                    artist = track.artist,
                    album = track.album
                )
            }
            repository.hideTracks(hiddenEntities)
            prefsRepo.removeUrisFromSavedSession(uriSet)
            optimisticHiddenUris.update { it - uriSet }
        }
    }

    fun restoreHiddenTrack(trackUri: String) {
        val canonical = com.example.data.model.canonicalTrackUri(trackUri)
        optimisticHiddenUris.update { it - canonical - trackUri }
        showSnackbar("Restored to library")
        viewModelScope.launch(Dispatchers.IO) {
            repository.unhideTracks(listOf(canonical))
        }
    }

    fun restoreAllHiddenTracks() {
        optimisticHiddenUris.value = emptySet()
        showSnackbar("Restored all hidden songs")
        viewModelScope.launch(Dispatchers.IO) {
            repository.restoreAllHiddenTracks()
        }
    }

    // Section 10b: "Delete from device" confirmation & post-success atomic cleanup
    fun requestDeleteConfirmation(tracks: List<AudioTrack>) {
        if (tracks.isEmpty()) return
        _pendingDeleteTracks.value = tracks
    }

    fun dismissDeleteConfirmation() {
        _pendingDeleteTracks.value = emptyList()
    }

    fun beginDeviceDelete(tracks: List<AudioTrack>): DeleteRequestResult {
        _pendingDeleteTracks.value = emptyList()
        val freshTracks = tracks.filter {
            com.example.data.model.canonicalTrackUri(it.contentUri) !in inFlightDeleteUris
        }
        if (freshTracks.isEmpty()) return DeleteRequestResult.Cancelled
        freshTracks.forEach { inFlightDeleteUris.add(com.example.data.model.canonicalTrackUri(it.contentUri)) }
        val result = deleteCoordinator.beginDeviceDelete(freshTracks)
        if (result is DeleteRequestResult.Cancelled || result is DeleteRequestResult.Failed) {
            freshTracks.forEach { inFlightDeleteUris.remove(com.example.data.model.canonicalTrackUri(it.contentUri)) }
        }
        return result
    }

    fun onDeviceDeleteIntentResult(
        resultCode: Int,
        tracks: List<AudioTrack>,
        mode: DeletePromptMode,
        remainingTracks: List<AudioTrack> = emptyList()
    ): DeleteRequestResult {
        val result = deleteCoordinator.onIntentSenderResult(resultCode, tracks, mode, remainingTracks)
        if (result is DeleteRequestResult.Cancelled || result is DeleteRequestResult.Failed) {
            tracks.forEach { inFlightDeleteUris.remove(com.example.data.model.canonicalTrackUri(it.contentUri)) }
            remainingTracks.forEach { inFlightDeleteUris.remove(com.example.data.model.canonicalTrackUri(it.contentUri)) }
        }
        return result
    }

    fun commitDeletedTracks(
        deletedTracks: List<AudioTrack>,
        canUndoTrash: Boolean,
        failedTrack: AudioTrack? = null
    ) {
        deletedTracks.forEach { inFlightDeleteUris.remove(com.example.data.model.canonicalTrackUri(it.contentUri)) }
        failedTrack?.let { inFlightDeleteUris.remove(com.example.data.model.canonicalTrackUri(it.contentUri)) }
        if (deletedTracks.isEmpty()) {
            if (failedTrack != null) {
                onDeviceDeleteFailed(failedTrack.title)
            }
            return
        }
        val uris = deletedTracks.map { it.contentUri }
        val expandedSet = expandContentUriVariants(uris).toSet()
        clearSelection()

        // Immediately drop from in-memory scanned list and active queue
        scannedTracks.update { list ->
            list.filterNot {
                it.contentUri in expandedSet || canonicalContentUri(it.contentUri) in expandedSet
            }
        }
        playbackController.removeTracksByUris(expandedSet)

        viewModelScope.launch {
            prefsRepo.removeUrisFromSavedSession(expandedSet)
            if (canUndoTrash) {
                // Moved to MediaStore Trash (undoable / restorable): hide from active library & history
                // while preserving play stats, favorites, and playlist memberships until permanent delete.
                lastTrashedUndoUris = uris
                repository.markTracksTrashed(uris, trashed = true)
                refreshTrashedSongs()
            } else {
                // Permanent immediate delete (API <= 29 or no trash support): atomic DB + cache purge.
                lastTrashedUndoUris = emptyList()
                val extraArtUris = deletedTracks.mapNotNull { it.albumArtUri }
                val songIdsByUri = deletedTracks.associate { it.contentUri to it.id }
                    .filterValues { it > 0L }
                repository.deleteTracksCompletely(uris)
                if (downloadManagerCreated) {
                    downloadManager.clearSavedTrackReferences(uris)
                }
                TrackCacheCleaner.purgeTracks(
                    context = getApplication(),
                    trackUris = uris,
                    extraAlbumArtUris = extraArtUris,
                    songIdsByUri = songIdsByUri
                )
            }

            if (failedTrack != null) {
                showSnackbar("Couldn't delete ${failedTrack.title}")
            } else if (canUndoTrash) {
                showSnackbar(
                    text = "Moved to trash",
                    actionLabel = "View",
                    onAction = {
                        openRecentlyDeleted()
                    }
                )
            } else {
                val count = deletedTracks.size
                showSnackbar("Deleted $count ${if (count == 1) "song" else "songs"}")
            }
        }
    }

    fun onDeviceDeleteCancelled() {
        inFlightDeleteUris.clear()
        // Spec Section 10: Cancelled request -> nothing changes, no error.
    }

    fun onDeviceDeleteFailed(title: String) {
        inFlightDeleteUris.clear()
        showSnackbar("Couldn't delete $title")
    }

    fun onUntrashSucceeded() {
        val restoredUris = lastTrashedUndoUris
        lastTrashedUndoUris = emptyList()
        refreshLibraryJob?.cancel()
        val restoreDbJob = viewModelScope.launch(Dispatchers.IO) {
            if (restoredUris.isNotEmpty()) {
                repository.markTracksTrashed(restoredUris, trashed = false)
            }
        }
        pendingRestoreJob = restoreDbJob
        viewModelScope.launch {
            restoreDbJob.join()
            refreshTrashedSongs()
            refreshLibrary(announceResult = false)
        }
        showSnackbar("Restored from trash")
    }

    // API 30+ Recently Deleted (Trash View)
    fun openRecentlyDeleted() {
        _openRecentlyDeletedEvents.tryEmit(Unit)
        refreshTrashedSongs()
    }

    fun refreshTrashedSongs() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) {
            _trashedSongs.value = emptyList()
            return
        }
        viewModelScope.launch {
            _isLoadingTrashedSongs.value = true
            val list = withContext(Dispatchers.IO) {
                AndroidDeviceDeleteGateway.queryTrashedSongs(getApplication())
            }
            _trashedSongs.value = list
            _isLoadingTrashedSongs.value = false
        }
    }

    fun requestRestoreTrashedSongs(uris: List<String>) {
        if (uris.isEmpty()) return
        val sender = deleteCoordinator.beginUntrashUndo(uris)
        if (sender != null) {
            _trashRestoreIntentEvents.tryEmit(sender to uris)
        } else {
            showSnackbar("Couldn't restore selected songs")
        }
    }

    fun onRestoreTrashedCompleted(resultCode: Int, uris: List<String>) {
        if (resultCode == android.app.Activity.RESULT_OK) {
            val uriSet = expandContentUriVariants(uris).toSet()
            _trashedSongs.update { list ->
                list.filterNot {
                    it.contentUri in uriSet || canonicalContentUri(it.contentUri) in uriSet
                }
            }
            refreshLibraryJob?.cancel()
            val restoreDbJob = viewModelScope.launch(Dispatchers.IO) {
                repository.markTracksTrashed(uris, trashed = false)
            }
            pendingRestoreJob = restoreDbJob
            viewModelScope.launch {
                restoreDbJob.join()
                refreshTrashedSongs()
                refreshLibrary(announceResult = false)
            }
            val count = uris.size
            showSnackbar("Restored $count ${if (count == 1) "song" else "songs"}")
        }
    }

    fun requestPermanentDeleteTrashedSongs(uris: List<String>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val activeSongs = withContext(Dispatchers.IO) {
                runCatching { database.musicDao().getActiveSongsSync() }.getOrDefault(emptyList())
            }
            val decision = PermanentDeleteGuard.filterTargets(
                requestedUris = uris,
                trashedSongs = _trashedSongs.value,
                activeDbSongs = activeSongs,
                activeTracks = libraryState.value.allCopiesByUri.values + scannedTracks.value
            )
            if (decision.blockedUris.isNotEmpty()) {
                AppDiagnosticsLog.log(
                    DiagCategory.METADATA,
                    "permanent_delete_refused blocked=${decision.blockedUris.size} safe=${decision.safeUris.size}"
                )
            }
            if (decision.safeUris.isEmpty()) {
                showSnackbar("Cannot permanently delete an active song")
                return@launch
            }
            if (decision.blockedUris.isNotEmpty()) {
                showSnackbar("Skipped ${decision.blockedUris.size} active song(s)")
            }
            val sender = deleteCoordinator.beginPermanentDelete(decision.safeUris)
            if (sender != null) {
                _trashPermanentDeleteIntentEvents.tryEmit(sender to decision.safeUris)
            } else {
                showSnackbar("Couldn't delete selected songs")
            }
        }
    }

    fun onPermanentDeleteTrashedCompleted(resultCode: Int, uris: List<String>) {
        if (resultCode == android.app.Activity.RESULT_OK) {
            val expandedSet = expandContentUriVariants(uris).toSet()
            _trashedSongs.update { list ->
                list.filterNot {
                    it.contentUri in expandedSet || canonicalContentUri(it.contentUri) in expandedSet
                }
            }
            scannedTracks.update { list ->
                list.filterNot {
                    it.contentUri in expandedSet || canonicalContentUri(it.contentUri) in expandedSet
                }
            }
            playbackController.removeTracksByUris(expandedSet)
            if (downloadManagerCreated) {
                downloadManager.clearSavedTrackReferences(uris)
            }
            viewModelScope.launch {
                val (extraArtUris, songIdsByUri) = withContext(Dispatchers.IO) {
                    val allSongs = runCatching { database.musicDao().getAllSongsSync() }.getOrDefault(emptyList())
                    val matchingSongs = allSongs.filter {
                        canonicalContentUri(it.contentUri) in expandedSet || it.contentUri in expandedSet
                    }
                    val artUris = matchingSongs.mapNotNull { it.albumArtUri }
                    val ids = matchingSongs.associate { it.contentUri to it.mediaStoreId }
                        .filterValues { it > 0L }
                    artUris to ids
                }
                repository.deleteTracksCompletely(uris)
                prefsRepo.removeUrisFromSavedSession(expandedSet)
                TrackCacheCleaner.purgeTracks(
                    context = getApplication(),
                    trackUris = uris,
                    extraAlbumArtUris = extraArtUris,
                    songIdsByUri = songIdsByUri
                )
                refreshTrashedSongs()
                refreshLibrary(announceResult = false)
                val count = uris.size
                showSnackbar("Deleted $count ${if (count == 1) "song" else "songs"} permanently")
            }
        }
    }

    // Section 10: Multi-select management
    fun startSelection(trackUri: String) {
        val canonical = com.example.data.model.canonicalTrackUri(trackUri)
        _selectedTrackUris.update { it + canonical }
    }

    fun toggleTrackSelection(trackUri: String) {
        val canonical = com.example.data.model.canonicalTrackUri(trackUri)
        _selectedTrackUris.update { current ->
            if (canonical in current) current - canonical else current + canonical
        }
    }

    fun selectAllTracks(tracks: List<AudioTrack>) {
        _selectedTrackUris.value = tracks.mapTo(HashSet(tracks.size)) {
            com.example.data.model.canonicalTrackUri(it.contentUri)
        }
    }

    fun clearSelection() {
        _selectedTrackUris.value = emptySet()
    }

    fun playSavedDownloadUri(savedUri: String, fileName: String) {
        viewModelScope.launch {
            val normalizedTarget = com.example.data.model.canonicalTrackUri(savedUri)
            val currentPrefs = prefsRepo.preferencesFlow.first()
            val scanResult = repository.scanDeviceTracks(
                excludedFolders = currentPrefs.excludedFolders,
                hideMessagingAudio = currentPrefs.hideMessagingAudio
            )
            val found = scanResult.tracks
            if (!scanResult.queryFailed) {
                scannedTracks.value = found
                latestScanPresentUris.value = found.mapTo(HashSet(found.size)) {
                    com.example.data.model.canonicalTrackUri(it.contentUri)
                }
                discoveredFolders.value = scanResult.allFolders.sortedBy { it.lowercase() }
            }
            withContext(Dispatchers.IO) {
                val trashedUris = if (
                    hasAudioPermission.value &&
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R
                ) {
                    runCatching {
                        AndroidDeviceDeleteGateway.queryTrashedSongs(getApplication())
                            .mapTo(HashSet()) { com.example.data.model.canonicalTrackUri(it.contentUri) }
                    }.getOrDefault(emptySet())
                } else {
                    emptySet()
                }
                runCatching {
                    repository.syncScannedSongs(
                        songs = scanResult.songEntities,
                        excludedUris = scanResult.excludedUris,
                        hasAudioPermission = hasAudioPermission.value,
                        trashedUris = trashedUris
                    )
                }
            }
            val parsedFallback = TrackMetadataParser.parse(rawTitle = fileName, folderName = "Encorde")
            val match = found.firstOrNull {
                val canonical = com.example.data.model.canonicalTrackUri(it.contentUri)
                canonical == normalizedTarget ||
                    it.contentUri == savedUri ||
                    it.displayTitle.equals(parsedFallback.title, true) ||
                    it.title.equals(fileName.substringBeforeLast('.'), true)
            }
            if (match != null &&
                withContext(Dispatchers.IO) { DuplicateSongGrouper.isTrackFilePresent(getApplication(), match) }
            ) {
                val matchCanonical = com.example.data.model.canonicalTrackUri(match.contentUri)
                val playTarget = libraryState.value.allCopiesByUri[matchCanonical] ?: match
                val playCanonical = com.example.data.model.canonicalTrackUri(playTarget.contentUri)
                val currentQueue = libraryState.value.allTracks
                val queue = if (currentQueue.any {
                        com.example.data.model.canonicalTrackUri(it.contentUri) == playCanonical
                    }
                ) {
                    currentQueue
                } else {
                    found
                }
                playTrack(playTarget, queue, sourceLabel = "Downloads")
            } else {
                showSnackbar("Audio file not found")
            }
        }
    }

    // Section 8: Taps only send commands to the player; service persists on real state change.
    fun toggleShuffle() {
        playbackController.toggleShuffle()
    }

    fun cycleRepeatMode() {
        playbackController.cycleRepeatMode()
    }

    fun toggleFavorite(track: AudioTrack) {
        val targetFav = !track.isFavorite
        val dedup = preferences.value.showDuplicatesOnce
        val groupCopies = if (dedup) libraryState.value.copiesForTrack(track) else listOf(track)
        val affectedUris = if (dedup && track.isFavorite) {
            groupCopies.map { com.example.data.model.canonicalTrackUri(it.contentUri) }
        } else {
            listOf(com.example.data.model.canonicalTrackUri(track.contentUri))
        }
        // Optimistic immediate heart update on frame 0 without waiting for SQLite commit
        optimisticFavoriteOverrides.update { current ->
            val next = current.toMutableMap()
            affectedUris.forEach { uri -> next[uri] = targetFav }
            next
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (dedup && track.isFavorite && groupCopies.size > 1) {
                    repository.setFavoritesBatch(
                        trackUris = affectedUris,
                        makeFavorite = false
                    )
                } else {
                    repository.toggleFavorite(
                        com.example.data.model.canonicalTrackUri(track.contentUri),
                        track.isFavorite
                    )
                }
            } finally {
                optimisticFavoriteOverrides.update { current ->
                    val next = current.toMutableMap()
                    affectedUris.forEach { uri ->
                        if (next[uri] == targetFav) next.remove(uri)
                    }
                    next
                }
            }
        }
    }

    fun createPlaylist(name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val id = repository.createPlaylist(name)
            if (id > 0) {
                withContext(Dispatchers.Main.immediate) {
                    showSnackbar("Created playlist \"$name\"")
                }
            }
        }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.renamePlaylist(playlistId, newName)
        }
    }

    fun deletePlaylistWithUndo(playlistId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val snapshot = repository.deletePlaylistWithSnapshot(playlistId) ?: return@launch
            withContext(Dispatchers.Main.immediate) {
                showSnackbar(
                    text = "Deleted playlist \"${snapshot.playlist.name}\"",
                    actionLabel = "Undo",
                    onAction = {
                        viewModelScope.launch(Dispatchers.IO) {
                            repository.restorePlaylist(snapshot)
                        }
                    }
                )
            }
        }
    }

    fun addTrackToPlaylist(playlistId: Long, playlistName: String, track: AudioTrack) {
        viewModelScope.launch(Dispatchers.IO) {
            val added = repository.addTrackToPlaylist(playlistId, track.contentUri)
            withContext(Dispatchers.Main.immediate) {
                showSnackbar(if (added) "Added to \"$playlistName\"" else "Already in \"$playlistName\"")
            }
        }
    }

    fun addTracksToPlaylist(playlistId: Long, playlistName: String, tracks: List<AudioTrack>) {
        if (tracks.isEmpty()) return
        clearSelection()
        viewModelScope.launch(Dispatchers.IO) {
            val addedCount = repository.addTracksToPlaylist(
                playlistId = playlistId,
                trackUris = tracks.map { it.contentUri }
            )
            withContext(Dispatchers.Main.immediate) {
                if (addedCount > 0) {
                    showSnackbar("Added $addedCount ${if (addedCount == 1) "song" else "songs"} to \"$playlistName\"")
                } else {
                    showSnackbar("Already in \"$playlistName\"")
                }
            }
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackUri: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.removeTrackFromPlaylist(playlistId, trackUri)
        }
    }

    fun reorderPlaylistTracks(playlistId: Long, orderedTrackUris: List<String>) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.reorderPlaylistTracks(playlistId, orderedTrackUris)
        }
    }

    // Equalizer actions
    fun setEqEnabled(enabled: Boolean) {
        AudioEffectManager.setEnabled(enabled)
        persistEqState()
    }

    fun resetEqToClean() {
        val previousSnapshot = AudioEffectManager.snapshot()
        AudioEffectManager.resetToFlatAndZeroEffects()
        persistEqState()
        _snackbarMessage.value = PulseSnackbarMessage(
            text = "Equalizer reset",
            actionLabel = "Undo",
            onAction = {
                AudioEffectManager.restoreSnapshot(previousSnapshot)
                persistEqState()
            }
        )
    }

    fun setEqBandLevel(bandIndex: Int, levelMb: Int) {
        AudioEffectManager.setBandLevel(bandIndex, levelMb)
        persistEqState()
    }

    fun applyBuiltInPreset(name: String) {
        AudioEffectManager.applyBuiltInPreset(name)
        persistEqState()
    }

    fun setBassBoost(strength: Int) {
        AudioEffectManager.setBassBoost(strength)
        persistEqState()
    }

    fun setVirtualizer(strength: Int) {
        AudioEffectManager.setVirtualizer(strength)
        persistEqState()
    }

    fun setLoudnessGain(gainMb: Int) {
        AudioEffectManager.setLoudnessGain(gainMb)
        persistEqState()
    }

    private fun persistEqState() {
        val s = AudioEffectManager.state.value
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.saveEqState(
                enabled = s.isEnabled,
                presetName = s.activePresetName,
                bandLevels = s.bandLevelsMb,
                bassBoost = s.bassBoostStrength,
                virtualizer = s.virtualizerStrength,
                loudnessGainMb = s.loudnessGainMb
            )
        }
    }

    override fun onCleared() {
        nextTrackPreloadJob?.cancel()
        initialTrashedLoadJob?.cancel()
        refreshLibraryJob?.cancel()
        if (downloadManagerCreated && appInstance == null) {
            downloadManager.close()
        }
        playbackController.release()
        super.onCleared()
    }
}

internal data class HistoryFilterSnapshot(
    val hasLoadedOnce: Boolean,
    val allCopiesByUri: Map<String, AudioTrack>,
    val hideMessagingAudio: Boolean,
    val excludedFolders: Set<String>
)

internal fun combineHistoryPagingFlow(
    cachedRawPagingFlow: Flow<PagingData<PlayEventHistoryRow>>,
    filterStateFlow: Flow<HistoryFilterSnapshot>,
    nowMsProvider: () -> Long = { System.currentTimeMillis() }
): Flow<PagingData<HistoryPagingItem>> = combine(
    cachedRawPagingFlow,
    filterStateFlow.distinctUntilChanged()
) { pagingData, filter ->
    if (!filter.hasLoadedOnce) {
        return@combine PagingData.empty(
            sourceLoadStates = LoadStates(
                refresh = LoadState.Loading,
                prepend = LoadState.NotLoading(endOfPaginationReached = true),
                append = LoadState.NotLoading(endOfPaginationReached = true)
            )
        )
    }
    val nowMs = nowMsProvider()
    val tracksByUri = filter.allCopiesByUri
    val favUris = tracksByUri.filterValues { it.isFavorite }.keys
    pagingData
        .filter { row ->
            val canonicalSongId = com.example.data.model.canonicalTrackUri(row.songId)
            !HistoryFormatter.isHistoryRowExcluded(
                row = row,
                hideMessagingAudio = filter.hideMessagingAudio,
                excludedFolders = filter.excludedFolders
            ) && tracksByUri.containsKey(canonicalSongId)
        }
        .map { row ->
            val dayKey = HistoryFormatter.dayKey(row.playedAt)
            HistoryPagingItem.Event(
                row = row,
                dayKey = dayKey,
                timeLabel = HistoryFormatter.formatPlayTime(row.playedAt),
                listenedLabel = HistoryFormatter.formatListenedDuration(row.listenedMs),
                track = with(HistoryFormatter) {
                    row.toAudioTrack(
                        fallbackTracksByUri = tracksByUri,
                        favoriteUris = favUris
                    )
                }
            )
        }
        .insertSeparators { before: HistoryPagingItem.Event?, after: HistoryPagingItem.Event? ->
            if (after == null) {
                null
            } else if (before == null || before.dayKey != after.dayKey) {
                HistoryPagingItem.Header(
                    dayKey = after.dayKey,
                    label = HistoryFormatter.formatDayHeader(after.row.playedAt, nowMs)
                )
            } else {
                null
            }
        }
}

fun sortTracks(tracks: List<AudioTrack>, sort: TabSortOrder): List<AudioTrack> {
    val desc = sort.direction == SortDirection.DESC
    val comparator = when (sort.field) {
        SortField.TITLE -> if (desc) {
            compareByDescending<AudioTrack> { it.title.lowercase() }.thenBy { it.artist.lowercase() }
        } else {
            compareBy<AudioTrack> { it.title.lowercase() }.thenBy { it.artist.lowercase() }
        }
        SortField.ARTIST -> if (desc) {
            compareByDescending<AudioTrack> { it.artist.lowercase() }.thenBy { it.title.lowercase() }
        } else {
            compareBy<AudioTrack> { it.artist.lowercase() }.thenBy { it.title.lowercase() }
        }
        SortField.ALBUM -> if (desc) {
            compareByDescending<AudioTrack> { it.album.lowercase() }.thenBy { it.title.lowercase() }
        } else {
            compareBy<AudioTrack> { it.album.lowercase() }.thenBy { it.title.lowercase() }
        }
        SortField.DATE_ADDED -> if (desc) {
            compareByDescending<AudioTrack> { it.dateAddedSec }.thenBy { it.title.lowercase() }
        } else {
            compareBy<AudioTrack> { it.dateAddedSec }.thenBy { it.title.lowercase() }
        }
        SortField.DURATION -> if (desc) {
            compareByDescending<AudioTrack> { it.durationMs }.thenBy { it.title.lowercase() }
        } else {
            compareBy<AudioTrack> { it.durationMs }.thenBy { it.title.lowercase() }
        }
    }
    return tracks.sortedWith(comparator)
}

internal fun sortPlaylists(playlists: List<PlaylistWithTracks>, sort: TabSortOrder): List<PlaylistWithTracks> {
    val desc = sort.direction == SortDirection.DESC
    val comparator = when (sort.field) {
        SortField.TITLE -> if (desc) {
            compareByDescending<PlaylistWithTracks> { it.name.lowercase() }
        } else {
            compareBy<PlaylistWithTracks> { it.name.lowercase() }
        }
        SortField.ARTIST -> if (desc) {
            compareByDescending<PlaylistWithTracks> { it.tracks.firstOrNull()?.artist?.lowercase().orEmpty() }
                .thenBy { it.name.lowercase() }
        } else {
            compareBy<PlaylistWithTracks> { it.tracks.firstOrNull()?.artist?.lowercase().orEmpty() }
                .thenBy { it.name.lowercase() }
        }
        SortField.ALBUM -> if (desc) {
            compareByDescending<PlaylistWithTracks> { it.tracks.firstOrNull()?.album?.lowercase().orEmpty() }
                .thenBy { it.name.lowercase() }
        } else {
            compareBy<PlaylistWithTracks> { it.tracks.firstOrNull()?.album?.lowercase().orEmpty() }
                .thenBy { it.name.lowercase() }
        }
        SortField.DATE_ADDED -> if (desc) {
            compareByDescending<PlaylistWithTracks> { it.createdAt }.thenBy { it.name.lowercase() }
        } else {
            compareBy<PlaylistWithTracks> { it.createdAt }.thenBy { it.name.lowercase() }
        }
        SortField.DURATION -> if (desc) {
            compareByDescending<PlaylistWithTracks> { it.tracks.sumOf { t -> t.durationMs } }
                .thenBy { it.name.lowercase() }
        } else {
            compareBy<PlaylistWithTracks> { it.tracks.sumOf { t -> t.durationMs } }
                .thenBy { it.name.lowercase() }
        }
    }
    return playlists.sortedWith(comparator)
}

internal fun sortAlbums(albums: List<AlbumGroup>, sort: TabSortOrder): List<AlbumGroup> {
    val desc = sort.direction == SortDirection.DESC
    val comparator = when (sort.field) {
        SortField.TITLE, SortField.ALBUM -> if (desc) {
            compareByDescending<AlbumGroup> { it.name.lowercase() }
        } else {
            compareBy<AlbumGroup> { it.name.lowercase() }
        }
        SortField.ARTIST -> if (desc) {
            compareByDescending<AlbumGroup> { it.artist.lowercase() }.thenBy { it.name.lowercase() }
        } else {
            compareBy<AlbumGroup> { it.artist.lowercase() }.thenBy { it.name.lowercase() }
        }
        SortField.DATE_ADDED -> if (desc) {
            compareByDescending<AlbumGroup> { it.tracks.maxOfOrNull { t -> t.dateAddedSec } ?: 0L }
                .thenBy { it.name.lowercase() }
        } else {
            compareBy<AlbumGroup> { it.tracks.maxOfOrNull { t -> t.dateAddedSec } ?: 0L }
                .thenBy { it.name.lowercase() }
        }
        SortField.DURATION -> if (desc) {
            compareByDescending<AlbumGroup> { it.tracks.sumOf { t -> t.durationMs } }
                .thenBy { it.name.lowercase() }
        } else {
            compareBy<AlbumGroup> { it.tracks.sumOf { t -> t.durationMs } }
                .thenBy { it.name.lowercase() }
        }
    }
    return albums.sortedWith(comparator)
}

internal fun sortFolders(folders: List<FolderGroup>, sort: TabSortOrder): List<FolderGroup> {
    val desc = sort.direction == SortDirection.DESC
    val comparator = when (sort.field) {
        SortField.TITLE -> if (desc) {
            compareByDescending<FolderGroup> { it.folderName.lowercase() }
        } else {
            compareBy<FolderGroup> { it.folderName.lowercase() }
        }
        SortField.ARTIST -> if (desc) {
            compareByDescending<FolderGroup> { it.tracks.firstOrNull()?.artist?.lowercase().orEmpty() }
                .thenBy { it.folderName.lowercase() }
        } else {
            compareBy<FolderGroup> { it.tracks.firstOrNull()?.artist?.lowercase().orEmpty() }
                .thenBy { it.folderName.lowercase() }
        }
        SortField.ALBUM -> if (desc) {
            compareByDescending<FolderGroup> { it.tracks.firstOrNull()?.album?.lowercase().orEmpty() }
                .thenBy { it.folderName.lowercase() }
        } else {
            compareBy<FolderGroup> { it.tracks.firstOrNull()?.album?.lowercase().orEmpty() }
                .thenBy { it.folderName.lowercase() }
        }
        SortField.DATE_ADDED -> if (desc) {
            compareByDescending<FolderGroup> { it.tracks.maxOfOrNull { t -> t.dateAddedSec } ?: 0L }
                .thenBy { it.folderName.lowercase() }
        } else {
            compareBy<FolderGroup> { it.tracks.maxOfOrNull { t -> t.dateAddedSec } ?: 0L }
                .thenBy { it.folderName.lowercase() }
        }
        SortField.DURATION -> if (desc) {
            compareByDescending<FolderGroup> { it.tracks.sumOf { t -> t.durationMs } }
                .thenBy { it.folderName.lowercase() }
        } else {
            compareBy<FolderGroup> { it.tracks.sumOf { t -> t.durationMs } }
                .thenBy { it.folderName.lowercase() }
        }
    }
    return folders.sortedWith(comparator)
}

data class PermanentDeleteGuardDecision(
    val safeUris: List<String>,
    val blockedUris: List<String>
)

object PermanentDeleteGuard {
    fun filterTargets(
        requestedUris: List<String>,
        trashedSongs: List<TrashedSong>,
        activeDbSongs: List<SongEntity>,
        activeTracks: Collection<AudioTrack>
    ): PermanentDeleteGuardDecision {
        if (requestedUris.isEmpty()) {
            return PermanentDeleteGuardDecision(emptyList(), emptyList())
        }
        val activeUris = HashSet<String>(activeDbSongs.size * 2 + activeTracks.size * 2)
        val activePathKeys = HashSet<String>(activeDbSongs.size + activeTracks.size)

        activeDbSongs.forEach { song ->
            if (!song.isTrashed) {
                activeUris.add(canonicalContentUri(song.contentUri))
                if (song.displayName.isNotBlank()) {
                    val key = normalizeTrackPathKey(song.relativePath, song.displayName)
                    if (key.isNotEmpty()) activePathKeys.add(key)
                }
            }
        }
        activeTracks.forEach { track ->
            activeUris.add(canonicalContentUri(track.contentUri))
            if (track.displayName.isNotBlank()) {
                val key = normalizeTrackPathKey(track.relativePath, track.displayName)
                if (key.isNotEmpty()) activePathKeys.add(key)
            }
        }

        val trashedByUri = trashedSongs.associateBy { canonicalContentUri(it.contentUri) }
        val safeUris = ArrayList<String>(requestedUris.size)
        val blockedUris = ArrayList<String>()

        for (rawUri in requestedUris) {
            val canonical = canonicalContentUri(rawUri)
            // 1. Always check canonical content URI first.
            if (canonical in activeUris) {
                blockedUris.add(rawUri)
                continue
            }
            // 2. Then compare by relativePath + file displayName (never track.title).
            //    If displayName is blank, compare by canonical URI only.
            val trashedMatch = trashedByUri[canonical]
            val trashedPathKey = if (trashedMatch != null && trashedMatch.displayName.isNotBlank()) {
                normalizeTrackPathKey(trashedMatch.relativePath, trashedMatch.displayName)
            } else {
                ""
            }
            if (trashedPathKey.isNotEmpty() && trashedPathKey in activePathKeys) {
                blockedUris.add(rawUri)
            } else {
                safeUris.add(rawUri)
            }
        }
        return PermanentDeleteGuardDecision(safeUris = safeUris, blockedUris = blockedUris)
    }
}
