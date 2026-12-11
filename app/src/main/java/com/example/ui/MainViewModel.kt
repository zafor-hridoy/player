package com.example.ui

import android.app.Application
import android.content.IntentSender
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import com.example.data.local.PlayerAnimationStyle
import com.example.data.local.PlayerPreferences
import com.example.data.local.PreferencesRepository
import com.example.data.local.PulseWaveDatabase
import com.example.data.local.SortDirection
import com.example.data.local.SortField
import com.example.data.local.SortTabKey
import com.example.data.local.SongEntity
import com.example.data.local.TabSortOrder
import com.example.data.media.AlbumArtCache
import com.example.data.media.AndroidDeviceDeleteGateway
import com.example.data.media.DeleteFlowCoordinator
import com.example.data.media.AudioFftSpectrumBeatAnalyzer
import com.example.data.media.AudioFilterCandidate
import com.example.data.media.DeletePromptMode
import com.example.data.media.DeleteRequestResult
import androidx.work.ExistingWorkPolicy
import com.example.data.media.HistoryFormatter
import com.example.data.media.HistoryPagingItem
import com.example.data.media.LibrarySyncWorker
import com.example.data.media.MediaStoreScanner
import com.example.data.media.MessagingAudioFilter
import com.example.data.media.MusicRepository
import com.example.data.media.NowPlayingArtworkProcessor
import com.example.data.media.TrackMetadataParser
import com.example.data.media.WaveformAnalyzer
import com.example.data.media.WeeklyHistorySummary
import com.example.data.model.AlbumGroup
import com.example.data.model.AudioTrack
import com.example.data.model.AutoPlaylist
import com.example.data.model.AutoPlaylistKind
import com.example.data.model.DownloadTask
import com.example.data.model.FolderGroup
import com.example.data.model.PlaylistWithTracks
import com.example.data.search.PreNormalizedSong
import com.example.data.search.SearchEngine
import com.example.data.search.SearchFilter
import com.example.data.search.SearchResults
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

    private val isScanning = MutableStateFlow(false)
    private val _scanProgressCount = MutableStateFlow(0)
    val scanProgressCount: StateFlow<Int> = _scanProgressCount.asStateFlow()
    private val hasLoadedOnce = MutableStateFlow(false)
    private val hasAudioPermission = MutableStateFlow(false)
    private val _hasLoadedCachedLibrary = MutableStateFlow(false)
    val hasLoadedCachedLibrary: StateFlow<Boolean> = _hasLoadedCachedLibrary.asStateFlow()
    private val firstFrameRendered = MutableStateFlow(false)
    private val initialScanRequested = MutableStateFlow(false)
    private var hasRestoredLastSession = false
    private var hasPendingExcludedFolderChanges = false
    private var refreshLibraryJob: Job? = null
    private val inFlightDeleteUris = HashSet<String>()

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
        if (overrides.isEmpty()) {
            dbFavs
        } else {
            val result = dbFavs.toMutableSet()
            overrides.forEach { (uri, isFav) ->
                if (isFav) result.add(uri) else result.remove(uri)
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
        lazyHiddenTracksFlow.map { list -> list.map { it.trackUri }.toSet() },
        optimisticHiddenUris
    ) { dbHidden, optimistic ->
        if (optimistic.isEmpty()) dbHidden else dbHidden + optimistic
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
        val prefs: PlayerPreferences
    )

    private data class ScanStatusGroup(
        val scanning: Boolean,
        val progressCount: Int,
        val permitted: Boolean,
        val loadedOnce: Boolean
    )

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

    private val playlistAndFilterFlow = combine(
        lazyPlaylistsFlow,
        lazyPlaylistTracksFlow,
        hiddenTrackUrisFlow,
        preferences
    ) { playlistEntities, playlistTrackEntities, hidden, prefs ->
        PlaylistAndFilterGroup(
            playlistEntities = playlistEntities,
            playlistTrackEntities = playlistTrackEntities,
            hidden = hidden.mapTo(HashSet()) { com.example.data.model.canonicalContentUri(it) },
            prefs = prefs
        )
    }

    private val scanStatusFlow = combine(
        isScanning,
        _scanProgressCount,
        hasAudioPermission,
        hasLoadedOnce
    ) { scanning, progressCount, permitted, loadedOnce ->
        ScanStatusGroup(
            scanning = scanning,
            progressCount = progressCount,
            permitted = permitted,
            loadedOnce = loadedOnce
        )
    }

    val libraryState: StateFlow<LibraryUiState> = combine(
        librarySourcesFlow,
        playlistAndFilterFlow,
        scanStatusFlow
    ) { sources, pf, status ->
        val mediaTracks = sources.mediaTracks
        val persistedSongs = sources.persistedSongs
        val importedEntities = sources.importedEntities
        val favUris = sources.favUris
        val allDiscoveredFolders = sources.allDiscoveredFolders
        val playlistEntities = pf.playlistEntities
        val playlistTrackEntities = pf.playlistTrackEntities
        val hidden = pf.hidden
        val prefs = pf.prefs
        val scanning = status.scanning
        val progressCount = status.progressCount
        val permitted = status.permitted
        val loadedOnce = status.loadedOnce

        val persistedByUri = persistedSongs.associateBy { com.example.data.model.canonicalContentUri(it.contentUri) }

        val importedTracks = importedEntities.mapIndexed { idx, entity ->
            val stored = persistedByUri[entity.trackUri]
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
                contentUri = entity.trackUri,
                title = cleanTitle,
                artist = cleanArtist,
                album = entity.album,
                folderName = entity.folderName,
                mimeType = entity.mimeType,
                durationMs = entity.durationMs,
                sizeBytes = entity.sizeBytes,
                albumArtUri = null,
                dateAddedSec = entity.addedAt / 1000L,
                isFavorite = entity.trackUri in favUris,
                displayTitle = cleanTitle,
                displayArtist = cleanArtist,
                groupId = stored?.groupId?.ifBlank { entity.trackUri } ?: entity.trackUri,
                bitrateKbps = com.example.data.media.DuplicateSongGrouper.estimateBitrateKbps(
                    entity.sizeBytes,
                    entity.durationMs
                ),
                useOriginalTitle = stored?.useOriginalTitle ?: false,
                swapTitleArtist = stored?.swapTitleArtist ?: false
            )
        }

        val rawCombinedMap = linkedMapOf<String, AudioTrack>()
        if (mediaTracks.isNotEmpty()) {
            mediaTracks.forEach { track ->
                if (track.contentUri !in hidden &&
                    (!prefs.hideShortAudio || track.durationMs == 0L || track.durationMs >= 30_000L)
                ) {
                    val stored = persistedByUri[track.contentUri]
                    val cleanTitle = stored?.displayTitle?.takeIf { it.isNotBlank() } ?: track.displayTitle
                    val cleanArtist = stored?.displayArtist?.takeIf { it.isNotBlank() } ?: track.displayArtist
                    val storedGroupId = stored?.groupId?.takeIf { it.isNotBlank() } ?: track.groupId
                    rawCombinedMap[track.contentUri] = track.copy(
                        title = cleanTitle,
                        artist = cleanArtist,
                        displayTitle = cleanTitle,
                        displayArtist = cleanArtist,
                        isFavorite = track.contentUri in favUris,
                        groupId = storedGroupId,
                        useOriginalTitle = stored?.useOriginalTitle ?: track.useOriginalTitle,
                        swapTitleArtist = stored?.swapTitleArtist ?: track.swapTitleArtist
                    )
                }
            }
        } else if (persistedSongs.isNotEmpty()) {
            // Immediate cold-start display from Room cache before background MediaStore rescan completes
            persistedSongs.forEach { entity ->
                if (entity.contentUri !in hidden &&
                    (!prefs.hideShortAudio || entity.durationMs == 0L || entity.durationMs >= 30_000L) &&
                    !MessagingAudioFilter.isExcluded(
                        candidate = AudioFilterCandidate(
                            displayName = entity.displayTitle.ifBlank { entity.rawTitle },
                            rawTitle = entity.rawTitle,
                            relativePath = entity.relativePath,
                            folderName = entity.folderName
                        ),
                        hideMessagingAudio = prefs.hideMessagingAudio,
                        excludedFolders = prefs.excludedFolders
                    )
                ) {
                    val cleanTitle = entity.displayTitle.takeIf { it.isNotBlank() } ?: entity.rawTitle
                    val cleanArtist = entity.displayArtist.takeIf { it.isNotBlank() }
                        ?: entity.rawArtist.ifBlank { "Unknown Artist" }
                    rawCombinedMap[entity.contentUri] = AudioTrack(
                        id = entity.mediaStoreId,
                        contentUri = entity.contentUri,
                        title = cleanTitle,
                        artist = cleanArtist,
                        album = entity.album,
                        folderName = entity.folderName,
                        mimeType = entity.mimeType,
                        durationMs = entity.durationMs,
                        sizeBytes = entity.sizeBytes,
                        albumArtUri = entity.albumArtUri,
                        dateAddedSec = entity.dateAddedSec,
                        isFavorite = entity.contentUri in favUris,
                        relativePath = entity.relativePath,
                        displayTitle = cleanTitle,
                        displayArtist = cleanArtist,
                        groupId = entity.groupId.ifBlank { entity.contentUri },
                        bitrateKbps = com.example.data.media.DuplicateSongGrouper.estimateBitrateKbps(
                            entity.sizeBytes,
                            entity.durationMs
                        ),
                        useOriginalTitle = entity.useOriginalTitle,
                        swapTitleArtist = entity.swapTitleArtist
                    )
                }
            }
        }
        importedTracks.forEach { track ->
            if (track.contentUri !in hidden &&
                !rawCombinedMap.containsKey(track.contentUri) &&
                (!prefs.hideShortAudio || track.durationMs == 0L || track.durationMs >= 30_000L)
            ) {
                rawCombinedMap[track.contentUri] = track
            }
        }

        val visibleSongsWithStats = persistedSongs.filter {
            com.example.data.model.canonicalContentUri(it.contentUri) !in hidden
        }
        val rawPlayCountByUri = HashMap<String, Int>(visibleSongsWithStats.size * 2)
        val rawLastPlayedAtByUri = HashMap<String, Long>(visibleSongsWithStats.size * 2)
        for (song in visibleSongsWithStats) {
            val canonical = com.example.data.model.canonicalContentUri(song.contentUri)
            rawPlayCountByUri[canonical] = (rawPlayCountByUri[canonical] ?: 0) + song.playCount
            rawLastPlayedAtByUri[canonical] = maxOf(rawLastPlayedAtByUri[canonical] ?: 0L, song.lastPlayedAt)
        }

        val rawAllCopies = rawCombinedMap.values.toList()
        val duplicateGroups = com.example.data.media.DuplicateSongGrouper.groupTracks(
            tracks = rawAllCopies,
            playCountByUri = rawPlayCountByUri,
            lastPlayedAtByUri = rawLastPlayedAtByUri,
            favoriteUris = favUris
        )

        val copiesByGroupId = duplicateGroups.associate { it.groupId to it.copies }
        val groupByUri = HashMap<String, com.example.data.media.DuplicateGroup>(rawAllCopies.size * 2)
        val individualTrackByUri = HashMap<String, AudioTrack>(rawAllCopies.size * 2)
        for (group in duplicateGroups) {
            for (copy in group.copies) {
                groupByUri[copy.contentUri] = group
                individualTrackByUri[copy.contentUri] = copy.copy(
                    isFavorite = if (prefs.showDuplicatesOnce) group.primary.isFavorite else (copy.contentUri in favUris)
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
                countMap[group.primary.contentUri] = group.totalPlayCount
                lastMap[group.primary.contentUri] = group.maxLastPlayedAt
                resolvedMap[group.primary.contentUri] = group.primary
                for (copy in group.copies) {
                    countMap[copy.contentUri] = group.totalPlayCount
                    lastMap[copy.contentUri] = group.maxLastPlayedAt
                    resolvedMap[copy.contentUri] = group.primary
                }
            }
            effectivePlayCountByUri = countMap
            effectiveLastPlayedAtByUri = lastMap
            resolvedTrackByUri = resolvedMap
        } else {
            allTracks = duplicateGroups.flatMap { group ->
                group.copies.map { copy ->
                    copy.copy(isFavorite = copy.contentUri in favUris)
                }
            }
            effectivePlayCountByUri = rawPlayCountByUri
            effectiveLastPlayedAtByUri = rawLastPlayedAtByUri
            resolvedTrackByUri = individualTrackByUri
        }

        val filtered = sortTracks(allTracks, prefs.songsSort)

        val importedUriSet = importedEntities.mapTo(HashSet(importedEntities.size)) { it.trackUri }
        val unsortedPlaylists = playlistEntities.map { pl ->
            val refs = playlistTrackEntities.filter { it.playlistId == pl.id }
            val rawPlaylistTracks = refs.mapNotNull { ref ->
                resolvedTrackByUri[ref.trackUri] ?: persistedByUri[ref.trackUri]
                    ?.takeIf { entity ->
                        entity.contentUri !in hidden &&
                            (mediaTracks.isEmpty() || entity.contentUri in importedUriSet)
                    }
                    ?.let { entity ->
                        val title = entity.displayTitle.takeIf { it.isNotBlank() } ?: entity.rawTitle
                        val artist = entity.displayArtist.takeIf { it.isNotBlank() }
                            ?: entity.rawArtist.ifBlank { "Unknown Artist" }
                        AudioTrack(
                            id = entity.mediaStoreId,
                            contentUri = entity.contentUri,
                            title = title,
                            artist = artist,
                            album = entity.album,
                            folderName = entity.folderName,
                            mimeType = entity.mimeType,
                            durationMs = entity.durationMs,
                            sizeBytes = entity.sizeBytes,
                            albumArtUri = entity.albumArtUri,
                            dateAddedSec = entity.dateAddedSec,
                            isFavorite = ref.trackUri in favUris,
                            relativePath = entity.relativePath,
                            displayTitle = title,
                            displayArtist = artist,
                            groupId = entity.groupId.ifBlank { entity.contentUri },
                            bitrateKbps = com.example.data.media.DuplicateSongGrouper.estimateBitrateKbps(
                                entity.sizeBytes,
                                entity.durationMs
                            ),
                            useOriginalTitle = entity.useOriginalTitle,
                            swapTitleArtist = entity.swapTitleArtist
                        )
                    }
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
            .sortedByDescending { it.dateAddedSec }

        val recentlyPlayedTracks: List<AudioTrack> = if (prefs.showDuplicatesOnce) {
            duplicateGroups
                .filter { it.maxLastPlayedAt > 0L }
                .sortedByDescending { it.maxLastPlayedAt }
                .map { it.primary }
        } else {
            visibleSongsWithStats
                .filter { it.lastPlayedAt > 0L }
                .sortedByDescending { it.lastPlayedAt }
                .mapNotNull {
                    individualTrackByUri[com.example.data.model.canonicalContentUri(it.contentUri)]
                        ?: individualTrackByUri[it.contentUri]
                }
        }

        val mostPlayedGroups = com.example.data.media.DuplicateSongGrouper.computeMostPlayedGroups(
            duplicateGroups = duplicateGroups,
            excludedUris = hidden
        )
        val mostPlayedTracks = mostPlayedGroups.map { it.primary }
        val mostPlayedCountByUri = mostPlayedGroups.associate {
            com.example.data.model.canonicalContentUri(it.primary.contentUri) to it.totalPlayCount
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
            persistedSongs.asSequence()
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
            hasLoadedOnce = loadedOnce || persistedSongs.isNotEmpty(),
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
        val normalizedEvents = events
            .filter { event -> tracksByUri.containsKey(event.songId) }
            .map { event ->
                val resolved = tracksByUri[event.songId]
                if (resolved != null && resolved.contentUri != event.songId) {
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

    val historyPagingFlow: Flow<PagingData<HistoryPagingItem>> = Pager(
        config = PagingConfig(pageSize = 30, enablePlaceholders = false),
        pagingSourceFactory = { repository.historyPagingSource() }
    ).flow
        .map { pagingData ->
            val nowMs = System.currentTimeMillis()
            val lib = libraryState.value
            val prefs = preferences.value
            val favUris = lib.allCopiesByUri.filterValues { it.isFavorite }.keys
            val tracksByUri = lib.allCopiesByUri
            pagingData
                .filter { row ->
                    !HistoryFormatter.isHistoryRowExcluded(
                        row = row,
                        hideMessagingAudio = prefs.hideMessagingAudio,
                        excludedFolders = prefs.excludedFolders
                    ) && (!lib.hasLoadedOnce || tracksByUri.containsKey(row.songId))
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
        .cachedIn(viewModelScope)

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
                runCatching { repository.searchIndexFts(ftsQuery).map { it.trackUri }.toSet() }.getOrNull()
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

    init {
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
                    val rawSet = uris.toSet()
                    if (!dedup || copiesByGroupId.isEmpty()) {
                        rawSet
                    } else {
                        buildSet {
                            addAll(rawSet)
                            copiesByGroupId.values.forEach { copies ->
                                if (copies.any { it.contentUri in rawSet }) {
                                    copies.forEach { add(it.contentUri) }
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
                            val byUri = lib.allTracks.associateBy { it.contentUri }
                            val restoredQueue = saved.queueUris.mapNotNull { byUri[it] }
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

            // 7. Observe completed downloads (only initializes DownloadCaptureManager after first frame)
            launch(Dispatchers.IO) {
                downloadManager.completedEvents.collect { event ->
                    repository.recordDownload(
                        id = event.id,
                        fileName = event.fileName,
                        savedUri = event.savedUri,
                        sourceUrl = event.sourceUrl
                    )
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
                    if (!playing || currentUri.isNullOrBlank() || nextTrack == null || nextTrack.contentUri == currentUri) {
                        return@collect
                    }
                    val appContext = getApplication<Application>()
                    val expectedCurrent = currentUri
                    nextTrackPreloadJob = launch(Dispatchers.Default) {
                        val stillNeeded = {
                            playerState.value.isPlaying &&
                                playerState.value.currentTrack?.contentUri == expectedCurrent &&
                                upNextState.value.nextTrack?.contentUri == nextTrack.contentUri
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
        hasAudioPermission.value = granted
        if (granted) {
            if (firstFrameRendered.value) {
                refreshLibrary(announceResult = false)
            } else {
                initialScanRequested.value = true
            }
        } else {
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
            _scanProgressCount.value = 0
            isScanning.value = true
            val currentPrefs = prefsRepo.preferencesFlow.first()
            val scanResult = repository.scanDeviceTracks(
                excludedFolders = currentPrefs.excludedFolders,
                hideMessagingAudio = currentPrefs.hideMessagingAudio,
                onProgressCount = { count -> _scanProgressCount.value = count }
            )
            _scanProgressCount.value = scanResult.tracks.size
            scannedTracks.value = scanResult.tracks
            discoveredFolders.value = scanResult.allFolders.sortedBy { it.lowercase() }
            val importedUris = withContext(Dispatchers.IO) {
                runCatching {
                    repository.syncScannedSongs(
                        songs = scanResult.songEntities,
                        excludedUris = scanResult.excludedUris,
                        hasAudioPermission = hasAudioPermission.value
                    )
                }
                runCatching { repository.backfillSongMetadata() }
                runCatching { repository.importedTracksFlow.first().map { it.trackUri }.toSet() }
                    .getOrDefault(emptySet())
            }
            val includedUriSet = scanResult.tracks.mapTo(HashSet(scanResult.tracks.size)) { it.contentUri }
            val queueTracks = playbackController.uiState.value.queue
            val queueFilteredUris = queueTracks
                .filter { track ->
                    track.contentUri !in importedUris && (
                        MessagingAudioFilter.isExcluded(
                            candidate = AudioFilterCandidate(
                                displayName = track.displayTitle,
                                rawTitle = track.title,
                                relativePath = track.relativePath,
                                folderName = track.folderName
                            ),
                            hideMessagingAudio = currentPrefs.hideMessagingAudio,
                            excludedFolders = currentPrefs.excludedFolders
                        ) || (hasAudioPermission.value && track.contentUri !in includedUriSet)
                    )
                }
                .map { it.contentUri }
            val savedFilteredUris = if (hasAudioPermission.value) {
                currentPrefs.savedSession.queueUris.filter { uri ->
                    uri !in importedUris && uri !in includedUriSet
                }
            } else {
                emptyList()
            }
            val urisToStrip = (scanResult.excludedUris + queueFilteredUris + savedFilteredUris).toSet()
            if (urisToStrip.isNotEmpty()) {
                playbackController.removeTracksByUris(urisToStrip)
                prefsRepo.removeUrisFromSavedSession(urisToStrip)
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
        val index = queue.indexOfFirst { it.contentUri == track.contentUri }.coerceAtLeast(0)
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
            val updatedEntity = withContext(Dispatchers.IO) {
                repository.setUseOriginalTitle(
                    contentUri = track.contentUri,
                    useOriginalTitle = useOriginalTitle,
                    fallbackTrack = track
                )
            }
            if (updatedEntity != null) {
                scannedTracks.value = scannedTracks.value.map { item ->
                    if (item.contentUri == track.contentUri) {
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
                    title = updatedEntity.displayTitle,
                    artist = updatedEntity.displayArtist,
                    displayTitle = updatedEntity.displayTitle,
                    displayArtist = updatedEntity.displayArtist,
                    useOriginalTitle = updatedEntity.useOriginalTitle,
                    swapTitleArtist = updatedEntity.swapTitleArtist
                )
                playbackController.syncTrackMetadata(mapOf(track.contentUri to updatedTrack))
            }
        }
    }

    fun toggleSwapTitleArtist(track: AudioTrack) {
        setSwapTitleArtist(track, !track.swapTitleArtist)
    }

    fun setSwapTitleArtist(track: AudioTrack, swapTitleArtist: Boolean) {
        viewModelScope.launch {
            val updatedEntity = withContext(Dispatchers.IO) {
                repository.setSwapTitleArtist(
                    contentUri = track.contentUri,
                    swapTitleArtist = swapTitleArtist,
                    fallbackTrack = track
                )
            }
            if (updatedEntity != null) {
                scannedTracks.value = scannedTracks.value.map { item ->
                    if (item.contentUri == track.contentUri) {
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
                    title = updatedEntity.displayTitle,
                    artist = updatedEntity.displayArtist,
                    displayTitle = updatedEntity.displayTitle,
                    displayArtist = updatedEntity.displayArtist,
                    useOriginalTitle = updatedEntity.useOriginalTitle,
                    swapTitleArtist = updatedEntity.swapTitleArtist
                )
                playbackController.syncTrackMetadata(mapOf(track.contentUri to updatedTrack))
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
        val uris = tracks.map { it.contentUri }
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
                    trackUri = track.contentUri,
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
        optimisticHiddenUris.update { it - trackUri }
        showSnackbar("Restored to library")
        viewModelScope.launch(Dispatchers.IO) {
            repository.unhideTracks(listOf(trackUri))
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
        val freshTracks = tracks.filter { it.contentUri !in inFlightDeleteUris }
        if (freshTracks.isEmpty()) return DeleteRequestResult.Cancelled
        freshTracks.forEach { inFlightDeleteUris.add(it.contentUri) }
        val result = deleteCoordinator.beginDeviceDelete(freshTracks)
        if (result is DeleteRequestResult.Cancelled || result is DeleteRequestResult.Failed) {
            freshTracks.forEach { inFlightDeleteUris.remove(it.contentUri) }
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
            tracks.forEach { inFlightDeleteUris.remove(it.contentUri) }
            remainingTracks.forEach { inFlightDeleteUris.remove(it.contentUri) }
        }
        return result
    }

    fun commitDeletedTracks(
        deletedTracks: List<AudioTrack>,
        canUndoTrash: Boolean,
        failedTrack: AudioTrack? = null
    ) {
        deletedTracks.forEach { inFlightDeleteUris.remove(it.contentUri) }
        failedTrack?.let { inFlightDeleteUris.remove(it.contentUri) }
        if (deletedTracks.isEmpty()) {
            if (failedTrack != null) {
                onDeviceDeleteFailed(failedTrack.title)
            }
            return
        }
        val uris = deletedTracks.map { it.contentUri }
        val uriSet = uris.toSet()
        clearSelection()

        // Immediately drop from in-memory scanned list and active queue (highest index first)
        scannedTracks.update { list -> list.filterNot { it.contentUri in uriSet } }
        playbackController.removeTracksByUris(uriSet)

        viewModelScope.launch {
            // Single Room transaction: library, playlists, favorites, history, search index
            repository.deleteTracksCompletely(uris)
            prefsRepo.removeUrisFromSavedSession(uriSet)

            // Delete cached artwork, blurred backdrop, waveform, and loudness envelope files
            val appContext = getApplication<Application>()
            withContext(Dispatchers.IO) {
                uris.forEach { uri ->
                    AlbumArtCache.deleteForTrack(appContext, uri)
                    NowPlayingArtworkProcessor.deleteForTrack(appContext, uri)
                    WaveformAnalyzer.deleteForTrack(appContext, uri)
                }
            }

            if (failedTrack != null) {
                showSnackbar("Couldn't delete ${failedTrack.title}")
            } else if (canUndoTrash) {
                refreshTrashedSongs()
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
        refreshLibrary(announceResult = false)
        refreshTrashedSongs()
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
            val uriSet = uris.mapTo(HashSet()) { com.example.data.model.canonicalContentUri(it) }
            _trashedSongs.update { list -> list.filterNot { it.contentUri in uriSet } }
            refreshTrashedSongs()
            refreshLibrary(announceResult = false)
            val count = uris.size
            showSnackbar("Restored $count ${if (count == 1) "song" else "songs"}")
        }
    }

    fun requestPermanentDeleteTrashedSongs(uris: List<String>) {
        if (uris.isEmpty()) return
        val sender = deleteCoordinator.beginPermanentDelete(uris)
        if (sender != null) {
            _trashPermanentDeleteIntentEvents.tryEmit(sender to uris)
        } else {
            showSnackbar("Couldn't delete selected songs")
        }
    }

    fun onPermanentDeleteTrashedCompleted(resultCode: Int, uris: List<String>) {
        if (resultCode == android.app.Activity.RESULT_OK) {
            val uriSet = uris.mapTo(HashSet()) { com.example.data.model.canonicalContentUri(it) }
            _trashedSongs.update { list -> list.filterNot { it.contentUri in uriSet } }
            viewModelScope.launch {
                repository.deleteTracksCompletely(uris)
                val appContext = getApplication<Application>()
                withContext(Dispatchers.IO) {
                    uris.forEach { uri ->
                        AlbumArtCache.deleteForTrack(appContext, uri)
                        NowPlayingArtworkProcessor.deleteForTrack(appContext, uri)
                        WaveformAnalyzer.deleteForTrack(appContext, uri)
                    }
                }
                refreshTrashedSongs()
                val count = uris.size
                showSnackbar("Deleted $count ${if (count == 1) "song" else "songs"} permanently")
            }
        }
    }

    // Section 10: Multi-select management
    fun startSelection(trackUri: String) {
        _selectedTrackUris.update { it + trackUri }
    }

    fun toggleTrackSelection(trackUri: String) {
        _selectedTrackUris.update { current ->
            if (trackUri in current) current - trackUri else current + trackUri
        }
    }

    fun selectAllTracks(tracks: List<AudioTrack>) {
        _selectedTrackUris.value = tracks.map { it.contentUri }.toSet()
    }

    fun clearSelection() {
        _selectedTrackUris.value = emptySet()
    }

    fun playSavedDownloadUri(savedUri: String, fileName: String) {
        viewModelScope.launch {
            val normalizedTarget = savedUri.replace(
                "content://media/external_primary/",
                "content://media/external/"
            )
            val currentPrefs = prefsRepo.preferencesFlow.first()
            val scanResult = repository.scanDeviceTracks(
                excludedFolders = currentPrefs.excludedFolders,
                hideMessagingAudio = currentPrefs.hideMessagingAudio
            )
            val found = scanResult.tracks
            scannedTracks.value = found
            discoveredFolders.value = scanResult.allFolders.sortedBy { it.lowercase() }
            withContext(Dispatchers.IO) {
                runCatching { repository.upsertSongs(scanResult.songEntities) }
            }
            val parsedFallback = TrackMetadataParser.parse(rawTitle = fileName, folderName = "Encorde")
            val match = found.firstOrNull {
                it.contentUri == normalizedTarget ||
                    it.contentUri == savedUri ||
                    it.displayTitle.equals(parsedFallback.title, true) ||
                    it.title.equals(fileName.substringBeforeLast('.'), true)
            }
            if (match != null) {
                playTrack(match, found, sourceLabel = "Downloads")
            } else {
                val fallbackTrack = AudioTrack(
                    id = System.currentTimeMillis(),
                    contentUri = savedUri,
                    title = parsedFallback.title,
                    artist = parsedFallback.artist,
                    album = "Encorde",
                    folderName = "Encorde",
                    mimeType = "audio/mpeg",
                    durationMs = 0L,
                    sizeBytes = 0L,
                    albumArtUri = null,
                    dateAddedSec = System.currentTimeMillis() / 1000L,
                    displayTitle = parsedFallback.title,
                    displayArtist = parsedFallback.artist
                )
                playbackController.playQueue(listOf(fallbackTrack), 0, sourceLabel = "Downloads")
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
            groupCopies.map { it.contentUri }
        } else {
            listOf(track.contentUri)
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
                        trackUris = groupCopies.map { it.contentUri },
                        makeFavorite = false
                    )
                } else {
                    repository.toggleFavorite(track.contentUri, track.isFavorite)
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
        refreshLibraryJob?.cancel()
        if (downloadManagerCreated && appInstance == null) {
            downloadManager.close()
        }
        playbackController.release()
        super.onCleared()
    }
}

fun sortTracks(tracks: List<AudioTrack>, sort: TabSortOrder): List<AudioTrack> {
    val comparator = when (sort.field) {
        SortField.TITLE -> compareBy<AudioTrack> { it.title.lowercase() }.thenBy { it.artist.lowercase() }
        SortField.ARTIST -> compareBy<AudioTrack> { it.artist.lowercase() }.thenBy { it.title.lowercase() }
        SortField.ALBUM -> compareBy<AudioTrack> { it.album.lowercase() }.thenBy { it.title.lowercase() }
        SortField.DATE_ADDED -> compareBy<AudioTrack> { it.dateAddedSec }.thenBy { it.title.lowercase() }
        SortField.DURATION -> compareBy<AudioTrack> { it.durationMs }.thenBy { it.title.lowercase() }
    }
    return if (sort.direction == SortDirection.ASC) {
        tracks.sortedWith(comparator)
    } else {
        tracks.sortedWith(comparator.reversed())
    }
}

private fun sortPlaylists(playlists: List<PlaylistWithTracks>, sort: TabSortOrder): List<PlaylistWithTracks> {
    val comparator = when (sort.field) {
        SortField.TITLE -> compareBy<PlaylistWithTracks> { it.name.lowercase() }
        SortField.ARTIST -> compareBy<PlaylistWithTracks> { it.tracks.firstOrNull()?.artist?.lowercase().orEmpty() }.thenBy { it.name.lowercase() }
        SortField.ALBUM -> compareBy<PlaylistWithTracks> { it.tracks.firstOrNull()?.album?.lowercase().orEmpty() }.thenBy { it.name.lowercase() }
        SortField.DATE_ADDED -> compareBy<PlaylistWithTracks> { it.createdAt }
        SortField.DURATION -> compareBy<PlaylistWithTracks> { it.tracks.sumOf { t -> t.durationMs } }.thenBy { it.name.lowercase() }
    }
    return if (sort.direction == SortDirection.ASC) {
        playlists.sortedWith(comparator)
    } else {
        playlists.sortedWith(comparator.reversed())
    }
}

private fun sortAlbums(albums: List<AlbumGroup>, sort: TabSortOrder): List<AlbumGroup> {
    val comparator = when (sort.field) {
        SortField.TITLE, SortField.ALBUM -> compareBy<AlbumGroup> { it.name.lowercase() }
        SortField.ARTIST -> compareBy<AlbumGroup> { it.artist.lowercase() }.thenBy { it.name.lowercase() }
        SortField.DATE_ADDED -> compareBy<AlbumGroup> { it.tracks.maxOfOrNull { t -> t.dateAddedSec } ?: 0L }.thenBy { it.name.lowercase() }
        SortField.DURATION -> compareBy<AlbumGroup> { it.tracks.sumOf { t -> t.durationMs } }.thenBy { it.name.lowercase() }
    }
    return if (sort.direction == SortDirection.ASC) {
        albums.sortedWith(comparator)
    } else {
        albums.sortedWith(comparator.reversed())
    }
}

private fun sortFolders(folders: List<FolderGroup>, sort: TabSortOrder): List<FolderGroup> {
    val comparator = when (sort.field) {
        SortField.TITLE -> compareBy<FolderGroup> { it.folderName.lowercase() }
        SortField.ARTIST -> compareBy<FolderGroup> { it.tracks.firstOrNull()?.artist?.lowercase().orEmpty() }.thenBy { it.folderName.lowercase() }
        SortField.ALBUM -> compareBy<FolderGroup> { it.tracks.firstOrNull()?.album?.lowercase().orEmpty() }.thenBy { it.folderName.lowercase() }
        SortField.DATE_ADDED -> compareBy<FolderGroup> { it.tracks.maxOfOrNull { t -> t.dateAddedSec } ?: 0L }.thenBy { it.folderName.lowercase() }
        SortField.DURATION -> compareBy<FolderGroup> { it.tracks.sumOf { t -> t.durationMs } }.thenBy { it.folderName.lowercase() }
    }
    return if (sort.direction == SortDirection.ASC) {
        folders.sortedWith(comparator)
    } else {
        folders.sortedWith(comparator.reversed())
    }
}
