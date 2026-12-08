package com.example.ui

import android.app.Application
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import androidx.paging.insertSeparators
import androidx.paging.map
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
import com.example.data.media.AudioFilterCandidate
import com.example.data.media.DeletePromptMode
import com.example.data.media.DeleteRequestResult
import com.example.data.media.HistoryFormatter
import com.example.data.media.HistoryPagingItem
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
import com.example.downloader.DownloadCaptureManager
import com.example.playback.AudioEffectManager
import com.example.playback.EqualizerUiState
import com.example.playback.PlaybackController
import com.example.playback.PlayerUiState
import com.example.playback.UpNextState
import com.example.ui.theme.AppThemeMode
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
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

data class PulseSnackbarMessage(
    val id: Long = System.nanoTime(),
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

data class LibraryUiState(
    val allTracks: List<AudioTrack> = emptyList(),
    val filteredTracks: List<AudioTrack> = emptyList(),
    val favoriteTracks: List<AudioTrack> = emptyList(),
    val recentlyPlayedTracks: List<AudioTrack> = emptyList(),
    val playlists: List<PlaylistWithTracks> = emptyList(),
    val autoPlaylists: List<AutoPlaylist> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
    val folders: List<FolderGroup> = emptyList(),
    val discoveredFolders: List<String> = emptyList(),
    val playCountByUri: Map<String, Int> = emptyMap(),
    val lastPlayedAtByUri: Map<String, Long> = emptyMap(),
    val relativePathByUri: Map<String, String> = emptyMap(),
    val copiesByGroupId: Map<String, List<AudioTrack>> = emptyMap(),
    val allCopiesByUri: Map<String, AudioTrack> = emptyMap(),
    val searchQuery: String = "",
    val isScanning: Boolean = false,
    val scanProgressCount: Int = 0,
    val hasLoadedOnce: Boolean = false,
    val hasAudioPermission: Boolean = false
) {
    fun copiesForTrack(track: AudioTrack): List<AudioTrack> {
        val groupCopies = copiesByGroupId[track.groupId]
        return if (!groupCopies.isNullOrEmpty()) groupCopies else listOf(track)
    }
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val database = PulseWaveDatabase.getInstance(application)
    private val scanner = MediaStoreScanner(application)
    private val repository = MusicRepository(database.musicDao(), scanner)
    private val prefsRepo = PreferencesRepository(application)
    val playbackController = PlaybackController(application)
    val downloadManager = DownloadCaptureManager(application)
    val deleteCoordinator = DeleteFlowCoordinator(AndroidDeviceDeleteGateway(application))

    private val scannedTracks = MutableStateFlow<List<AudioTrack>>(emptyList())
    private val discoveredFolders = MutableStateFlow<List<String>>(emptyList())
    private val searchQuery = MutableStateFlow("")
    private val isScanning = MutableStateFlow(false)
    private val _scanProgressCount = MutableStateFlow(0)
    val scanProgressCount: StateFlow<Int> = _scanProgressCount.asStateFlow()
    private val hasLoadedOnce = MutableStateFlow(false)
    private val hasAudioPermission = MutableStateFlow(false)
    private var hasRestoredLastSession = false
    private var hasPendingExcludedFolderChanges = false
    private var refreshLibraryJob: Job? = null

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

    // Section 11: Search filter state
    private val _searchFilter = MutableStateFlow(SearchFilter.ALL)
    val searchFilter: StateFlow<SearchFilter> = _searchFilter.asStateFlow()

    val preferences: StateFlow<PlayerPreferences> = prefsRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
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

    // Section 10: Persistent hidden songs (Settings -> Library -> Hidden songs)
    val hiddenTracks: StateFlow<List<HiddenTrackEntity>> = repository.hiddenTracksFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val hiddenTrackUrisFlow = repository.hiddenTracksFlow
        .map { list -> list.map { it.trackUri }.toSet() }
        .distinctUntilChanged()

    val libraryState: StateFlow<LibraryUiState> = combine(
        scannedTracks,
        repository.songsFlow,
        repository.importedTracksFlow,
        repository.favoriteUrisFlow,
        repository.playlistsFlow,
        repository.playlistTracksFlow,
        searchQuery,
        isScanning,
        _scanProgressCount,
        hasAudioPermission,
        hiddenTrackUrisFlow,
        hasLoadedOnce,
        preferences,
        discoveredFolders
    ) { args: Array<Any?> ->
        @Suppress("UNCHECKED_CAST")
        val mediaTracks = args[0] as List<AudioTrack>
        @Suppress("UNCHECKED_CAST")
        val persistedSongs = args[1] as List<SongEntity>
        @Suppress("UNCHECKED_CAST")
        val importedEntities = args[2] as List<com.example.data.local.ImportedTrackEntity>
        @Suppress("UNCHECKED_CAST")
        val favUris = (args[3] as List<String>).toSet()
        @Suppress("UNCHECKED_CAST")
        val playlistEntities = args[4] as List<com.example.data.local.PlaylistEntity>
        @Suppress("UNCHECKED_CAST")
        val playlistTrackEntities = args[5] as List<com.example.data.local.PlaylistTrackEntity>
        val query = args[6] as String
        val scanning = args[7] as Boolean
        val progressCount = args[8] as Int
        val permitted = args[9] as Boolean
        @Suppress("UNCHECKED_CAST")
        val hidden = args[10] as Set<String>
        val loadedOnce = args[11] as Boolean
        val prefs = args[12] as PlayerPreferences
        @Suppress("UNCHECKED_CAST")
        val allDiscoveredFolders = args[13] as List<String>

        val persistedByUri = persistedSongs.associateBy { it.contentUri }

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
                )
            )
        }

        val rawCombinedMap = linkedMapOf<String, AudioTrack>()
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
                    groupId = storedGroupId
                )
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

        val visibleSongsWithStats = persistedSongs.filter { it.contentUri !in hidden }
        val rawPlayCountByUri = visibleSongsWithStats.associate { it.contentUri to it.playCount }
        val rawLastPlayedAtByUri = visibleSongsWithStats.associate { it.contentUri to it.lastPlayedAt }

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

        val unsortedPlaylists = playlistEntities.map { pl ->
            val refs = playlistTrackEntities.filter { it.playlistId == pl.id }
            val rawPlaylistTracks = refs.mapNotNull { ref ->
                resolvedTrackByUri[ref.trackUri] ?: persistedByUri[ref.trackUri]
                    ?.takeIf { it.contentUri !in hidden }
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
                            )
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

        val recentlyPlayedTracks: List<AudioTrack>
        val mostPlayedTracks: List<AudioTrack>
        if (prefs.showDuplicatesOnce) {
            recentlyPlayedTracks = duplicateGroups
                .filter { it.maxLastPlayedAt > 0L }
                .sortedByDescending { it.maxLastPlayedAt }
                .map { it.primary }
            mostPlayedTracks = duplicateGroups
                .filter { it.totalPlayCount > 0 }
                .sortedWith(
                    compareByDescending<com.example.data.media.DuplicateGroup> { it.totalPlayCount }
                        .thenByDescending { it.maxLastPlayedAt }
                )
                .map { it.primary }
        } else {
            recentlyPlayedTracks = visibleSongsWithStats
                .filter { it.lastPlayedAt > 0L }
                .sortedByDescending { it.lastPlayedAt }
                .mapNotNull { individualTrackByUri[it.contentUri] }
            mostPlayedTracks = visibleSongsWithStats
                .filter { it.playCount > 0 }
                .sortedWith(
                    compareByDescending<SongEntity> { it.playCount }
                        .thenByDescending { it.lastPlayedAt }
                )
                .mapNotNull { individualTrackByUri[it.contentUri] }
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

        LibraryUiState(
            allTracks = allTracks,
            filteredTracks = filtered,
            favoriteTracks = favTracks,
            recentlyPlayedTracks = recentlyPlayedTracks,
            playlists = playlists,
            autoPlaylists = autoPlaylists,
            albums = albums,
            folders = folders,
            discoveredFolders = allDiscoveredFolders,
            playCountByUri = effectivePlayCountByUri,
            lastPlayedAtByUri = effectiveLastPlayedAtByUri,
            relativePathByUri = relativePathMap,
            copiesByGroupId = copiesByGroupId,
            allCopiesByUri = resolvedTrackByUri,
            searchQuery = query,
            isScanning = scanning,
            scanProgressCount = progressCount,
            hasLoadedOnce = loadedOnce,
            hasAudioPermission = permitted
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = LibraryUiState()
    )

    // Section 4: Listening history weekly summary & Paging 3 stream with sticky day headers
    val weeklyHistorySummary: StateFlow<WeeklyHistorySummary> = combine(
        repository.visiblePlayEventsFlow,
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
        playbackController.onSessionPersist = { uris, index, posMs, source, shuffle, repeat ->
            viewModelScope.launch {
                prefsRepo.savePlaybackSession(uris, index, posMs, source, shuffle, repeat)
            }
        }
        playbackController.onSessionCleared = {
            viewModelScope.launch {
                prefsRepo.clearPlaybackSession()
            }
        }

        viewModelScope.launch {
            prefsRepo.ensureCleanDspMigration()
            val savedPrefs = prefsRepo.preferencesFlow.first()
            _hasLoadedPreferences.value = true
            // Section 8: PlaybackController initializes shuffle/repeat from connected MediaController
            playbackController.connect()
            val savedBands = savedPrefs.bandLevelsCsv
                .split(",")
                .mapNotNull { it.trim().toIntOrNull() }
            AudioEffectManager.restoreSavedSettings(
                enabled = savedPrefs.eqEnabled,
                presetName = savedPrefs.activePresetName,
                bandLevels = savedBands,
                bassBoostValue = savedPrefs.bassBoostStrength,
                virtualizerValue = savedPrefs.virtualizerStrength,
                loudnessGainValue = savedPrefs.loudnessGainMb
            )
        }

        viewModelScope.launch {
            combine(
                repository.favoriteUrisFlow,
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
                playbackController.refreshFavoriteFlag(effectiveFavUris)
            }
        }

        // Background metadata backfill for existing Room rows (updates library live via songsFlow)
        viewModelScope.launch(Dispatchers.Default) {
            runCatching { repository.backfillSongMetadata() }
        }

        // Keep Room FTS4 search_index, pre-normalized memory cache, and active queue metadata synced off main thread
        viewModelScope.launch(Dispatchers.Default) {
            libraryState
                .map { it.allTracks to it.playlists }
                .distinctUntilChanged()
                .collect { (tracks, playlists) ->
                    preNormalizedSongs.value = SearchEngine.preNormalizeSongs(tracks, playlists)
                    val entries = SearchEngine.buildIndexEntities(tracks, playlists)
                    runCatching { repository.replaceSearchIndex(entries) }
                    if (tracks.isNotEmpty()) {
                        val byUri = tracks.associateBy { it.contentUri }
                        withContext(Dispatchers.Main.immediate) {
                            playbackController.syncTrackMetadata(byUri)
                        }
                    }
                }
        }

        // Restore last queue, song, and position paused once at app start before playback begins
        viewModelScope.launch {
            libraryState.collect { lib ->
                if (!hasRestoredLastSession && lib.allTracks.isNotEmpty()) {
                    hasRestoredLastSession = true
                    if (playbackController.uiState.value.currentTrack == null) {
                        val saved = prefsRepo.preferencesFlow.first().savedSession
                        if (saved.queueUris.isNotEmpty()) {
                            val byUri = lib.allTracks.associateBy { it.contentUri }
                            val restoredQueue = saved.queueUris.mapNotNull { byUri[it] }
                            if (restoredQueue.isNotEmpty()) {
                                val idx = saved.currentIndex.coerceIn(0, restoredQueue.lastIndex)
                                playbackController.restorePausedSession(
                                    tracks = restoredQueue,
                                    startIndex = idx,
                                    positionMs = saved.positionMs,
                                    sourceLabel = saved.sourceLabel
                                )
                            }
                        }
                    }
                    this@launch.coroutineContext[kotlinx.coroutines.Job]?.cancel()
                }
            }
        }

        viewModelScope.launch {
            downloadManager.completedEvents.collect { event ->
                repository.recordDownload(
                    id = event.id,
                    fileName = event.fileName,
                    savedUri = event.savedUri,
                    sourceUrl = event.sourceUrl
                )
                refreshLibrary(announceResult = false)
                showSnackbar("Saved ${event.fileName}")
            }
        }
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
            refreshLibrary(announceResult = false)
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

    fun setSearchFilter(filter: SearchFilter) {
        _searchFilter.value = filter
    }

    fun addRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            prefsRepo.addRecentSearch(clean)
        }
    }

    fun removeRecentSearch(query: String) {
        viewModelScope.launch {
            prefsRepo.removeRecentSearch(query)
        }
    }

    fun clearRecentSearches() {
        viewModelScope.launch {
            prefsRepo.clearRecentSearches()
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            prefsRepo.setThemeMode(mode)
        }
    }

    fun setAnimationStyle(style: PlayerAnimationStyle) {
        viewModelScope.launch {
            prefsRepo.setAnimationStyle(style)
        }
    }

    fun setBeatVisualsMode(mode: BeatVisualsMode) {
        viewModelScope.launch {
            prefsRepo.setBeatVisualsMode(mode)
        }
    }

    fun setSortForTab(tab: SortTabKey, field: SortField, direction: SortDirection) {
        viewModelScope.launch {
            prefsRepo.setSortForTab(tab, TabSortOrder(field, direction))
        }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        viewModelScope.launch {
            prefsRepo.setCrossfadeSeconds(seconds)
        }
    }

    fun setEvenOutVolume(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setEvenOutVolume(enabled)
        }
    }

    fun setHideShortAudio(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setHideShortAudio(enabled)
        }
    }

    fun setHideMessagingAudio(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setHideMessagingAudio(enabled)
            hasPendingExcludedFolderChanges = true
            refreshLibrary(forceLibraryUpdatedMessage = true)
        }
    }

    fun setShowDuplicatesOnce(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setShowDuplicatesOnce(enabled)
        }
    }

    fun addExcludedFolder(folder: String) {
        val clean = folder.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val current = prefsRepo.preferencesFlow.first().excludedFolders
            if (current.none { it.equals(clean, ignoreCase = true) }) {
                prefsRepo.setExcludedFolders(current + clean)
                hasPendingExcludedFolderChanges = true
                refreshLibrary(forceLibraryUpdatedMessage = true)
            }
        }
    }

    fun removeExcludedFolder(folder: String) {
        viewModelScope.launch {
            val current = prefsRepo.preferencesFlow.first().excludedFolders
            val updated = current.filterNot { it.equals(folder, ignoreCase = true) }.toSet()
            if (updated.size != current.size) {
                prefsRepo.setExcludedFolders(updated)
                hasPendingExcludedFolderChanges = true
                refreshLibrary(forceLibraryUpdatedMessage = true)
            }
        }
    }

    fun restoreDefaultExcludedFolders() {
        viewModelScope.launch {
            prefsRepo.restoreDefaultExcludedFolders()
            hasPendingExcludedFolderChanges = true
            refreshLibrary(forceLibraryUpdatedMessage = true)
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

    // Section 10a: "Remove from library" (persistent Room hidden flag, instant, Undo snackbar)
    fun removeTracksFromLibrary(tracks: List<AudioTrack>) {
        if (tracks.isEmpty()) return
        val uris = tracks.map { it.contentUri }
        val uriSet = uris.toSet()
        clearSelection()
        viewModelScope.launch {
            val hiddenEntities = tracks.map { track ->
                HiddenTrackEntity(
                    trackUri = track.contentUri,
                    title = track.title,
                    artist = track.artist,
                    album = track.album
                )
            }
            repository.hideTracks(hiddenEntities)
            playbackController.removeTracksByUris(uriSet)
            prefsRepo.removeUrisFromSavedSession(uriSet)
            showSnackbar(
                text = "Removed from library",
                actionLabel = "Undo",
                onAction = {
                    viewModelScope.launch {
                        repository.unhideTracks(uris)
                    }
                }
            )
        }
    }

    fun restoreHiddenTrack(trackUri: String) {
        viewModelScope.launch {
            repository.unhideTracks(listOf(trackUri))
            showSnackbar("Restored to library")
        }
    }

    fun restoreAllHiddenTracks() {
        viewModelScope.launch {
            repository.restoreAllHiddenTracks()
            showSnackbar("Restored all hidden songs")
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
        return deleteCoordinator.beginDeviceDelete(tracks)
    }

    fun onDeviceDeleteIntentResult(
        resultCode: Int,
        tracks: List<AudioTrack>,
        mode: DeletePromptMode,
        remainingTracks: List<AudioTrack> = emptyList()
    ): DeleteRequestResult {
        return deleteCoordinator.onIntentSenderResult(resultCode, tracks, mode, remainingTracks)
    }

    fun commitDeletedTracks(
        deletedTracks: List<AudioTrack>,
        canUndoTrash: Boolean,
        failedTrack: AudioTrack? = null
    ) {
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
                showSnackbar(
                    text = "Moved to trash",
                    actionLabel = "Undo",
                    onAction = {
                        val sender = deleteCoordinator.beginUntrashUndo(uris)
                        if (sender != null) {
                            _untrashIntentEvents.tryEmit(sender)
                        }
                    }
                )
            } else {
                val count = deletedTracks.size
                showSnackbar("Deleted $count ${if (count == 1) "song" else "songs"}")
            }
        }
    }

    fun onDeviceDeleteCancelled() {
        // Spec Section 10: Cancelled request -> nothing changes, no error.
    }

    fun onDeviceDeleteFailed(title: String) {
        showSnackbar("Couldn't delete $title")
    }

    fun onUntrashSucceeded() {
        refreshLibrary(announceResult = false)
        showSnackbar("Restored from trash")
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
        viewModelScope.launch {
            if (preferences.value.showDuplicatesOnce) {
                val groupCopies = libraryState.value.copiesForTrack(track)
                if (track.isFavorite) {
                    groupCopies.forEach { copy ->
                        repository.toggleFavorite(copy.contentUri, currentlyFavorite = true)
                    }
                } else {
                    repository.toggleFavorite(track.contentUri, currentlyFavorite = false)
                }
            } else {
                repository.toggleFavorite(track.contentUri, track.isFavorite)
            }
        }
    }

    fun createPlaylist(name: String) {
        viewModelScope.launch {
            val id = repository.createPlaylist(name)
            if (id > 0) {
                showSnackbar("Created playlist \"$name\"")
            }
        }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        viewModelScope.launch {
            repository.renamePlaylist(playlistId, newName)
        }
    }

    fun deletePlaylistWithUndo(playlistId: Long) {
        viewModelScope.launch {
            val snapshot = repository.deletePlaylistWithSnapshot(playlistId) ?: return@launch
            showSnackbar(
                text = "Deleted playlist \"${snapshot.playlist.name}\"",
                actionLabel = "Undo",
                onAction = {
                    viewModelScope.launch {
                        repository.restorePlaylist(snapshot)
                    }
                }
            )
        }
    }

    fun addTrackToPlaylist(playlistId: Long, playlistName: String, track: AudioTrack) {
        viewModelScope.launch {
            val added = repository.addTrackToPlaylist(playlistId, track.contentUri)
            showSnackbar(if (added) "Added to \"$playlistName\"" else "Already in \"$playlistName\"")
        }
    }

    fun addTracksToPlaylist(playlistId: Long, playlistName: String, tracks: List<AudioTrack>) {
        if (tracks.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            var addedCount = 0
            tracks.forEach { track ->
                if (repository.addTrackToPlaylist(playlistId, track.contentUri)) {
                    addedCount++
                }
            }
            if (addedCount > 0) {
                showSnackbar("Added $addedCount ${if (addedCount == 1) "song" else "songs"} to \"$playlistName\"")
            } else {
                showSnackbar("Already in \"$playlistName\"")
            }
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackUri: String) {
        viewModelScope.launch {
            repository.removeTrackFromPlaylist(playlistId, trackUri)
        }
    }

    fun reorderPlaylistTracks(playlistId: Long, orderedTrackUris: List<String>) {
        viewModelScope.launch {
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
        viewModelScope.launch {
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
