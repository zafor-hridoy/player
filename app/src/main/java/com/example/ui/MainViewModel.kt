package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.EqPresetEntity
import com.example.data.local.PlayHistoryEntity
import com.example.data.local.PlayerAnimationStyle
import com.example.data.local.PlayerPreferences
import com.example.data.local.PreferencesRepository
import com.example.data.local.PulseWaveDatabase
import com.example.data.local.SortDirection
import com.example.data.local.SortField
import com.example.data.local.SortTabKey
import com.example.data.local.TabSortOrder
import com.example.data.media.MediaStoreScanner
import com.example.data.media.MusicRepository
import com.example.data.model.AlbumGroup
import com.example.data.model.AudioTrack
import com.example.data.model.AutoPlaylist
import com.example.data.model.AutoPlaylistKind
import com.example.data.model.DownloadTask
import com.example.data.model.FolderGroup
import com.example.data.model.PlaylistWithTracks
import com.example.downloader.DownloadCaptureManager
import com.example.playback.AudioEffectManager
import com.example.playback.EqualizerUiState
import com.example.playback.PlaybackController
import com.example.playback.PlayerUiState
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryTab(val title: String) {
    SONGS("Songs"),
    PLAYLISTS("Playlists"),
    ALBUMS("Albums"),
    FOLDERS("Folders")
}

enum class AppDestination {
    LIBRARY,
    PORTAL_DOWNLOADER,
    FAVORITES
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
    val playlists: List<PlaylistWithTracks> = emptyList(),
    val autoPlaylists: List<AutoPlaylist> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
    val folders: List<FolderGroup> = emptyList(),
    val discoveredFolders: List<String> = emptyList(),
    val playCountByUri: Map<String, Int> = emptyMap(),
    val searchQuery: String = "",
    val isScanning: Boolean = false,
    val hasLoadedOnce: Boolean = false,
    val hasAudioPermission: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val database = PulseWaveDatabase.getInstance(application)
    private val scanner = MediaStoreScanner(application)
    private val repository = MusicRepository(database.musicDao(), scanner)
    private val prefsRepo = PreferencesRepository(application)
    val playbackController = PlaybackController(application)
    val downloadManager = DownloadCaptureManager(application)

    private val scannedTracks = MutableStateFlow<List<AudioTrack>>(emptyList())
    private val discoveredFolders = MutableStateFlow<List<String>>(emptyList())
    private val hiddenTrackUris = MutableStateFlow<Set<String>>(emptySet())
    private val searchQuery = MutableStateFlow("")
    private val isScanning = MutableStateFlow(false)
    private val hasLoadedOnce = MutableStateFlow(false)
    private val hasAudioPermission = MutableStateFlow(false)
    private var hasRestoredLastSession = false
    private var hasPendingExcludedFolderChanges = false

    private val _selectedTab = MutableStateFlow(LibraryTab.SONGS)
    val selectedTab: StateFlow<LibraryTab> = _selectedTab.asStateFlow()

    private val _currentDestination = MutableStateFlow(AppDestination.LIBRARY)
    val currentDestination: StateFlow<AppDestination> = _currentDestination.asStateFlow()

    private val _isEqualizerSheetOpen = MutableStateFlow(false)
    val isEqualizerSheetOpen: StateFlow<Boolean> = _isEqualizerSheetOpen.asStateFlow()

    private val _requestedAlbumName = MutableStateFlow<String?>(null)
    val requestedAlbumName: StateFlow<String?> = _requestedAlbumName.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<PulseSnackbarMessage?>(null)
    val snackbarMessage: StateFlow<PulseSnackbarMessage?> = _snackbarMessage.asStateFlow()

    private val _hasLoadedPreferences = MutableStateFlow(false)
    val hasLoadedPreferences: StateFlow<Boolean> = _hasLoadedPreferences.asStateFlow()

    val preferences: StateFlow<PlayerPreferences> = prefsRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = PlayerPreferences()
    )

    val playerState: StateFlow<PlayerUiState> = playbackController.uiState
    val playbackPositionMs: StateFlow<Long> = playbackController.playbackPositionMs
    val equalizerState: StateFlow<EqualizerUiState> = AudioEffectManager.state
    val downloadTasks: StateFlow<List<DownloadTask>> = downloadManager.tasks

    val customEqPresets: StateFlow<List<EqPresetEntity>> = repository.eqPresetsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val libraryState: StateFlow<LibraryUiState> = combine(
        scannedTracks,
        repository.importedTracksFlow,
        repository.favoriteUrisFlow,
        repository.playlistsFlow,
        repository.playlistTracksFlow,
        repository.playHistoryFlow,
        searchQuery,
        isScanning,
        hasAudioPermission,
        hiddenTrackUris,
        hasLoadedOnce,
        preferences,
        discoveredFolders
    ) { args: Array<Any?> ->
        @Suppress("UNCHECKED_CAST")
        val mediaTracks = args[0] as List<AudioTrack>
        @Suppress("UNCHECKED_CAST")
        val importedEntities = args[1] as List<com.example.data.local.ImportedTrackEntity>
        @Suppress("UNCHECKED_CAST")
        val favUris = (args[2] as List<String>).toSet()
        @Suppress("UNCHECKED_CAST")
        val playlistEntities = args[3] as List<com.example.data.local.PlaylistEntity>
        @Suppress("UNCHECKED_CAST")
        val playlistTrackEntities = args[4] as List<com.example.data.local.PlaylistTrackEntity>
        @Suppress("UNCHECKED_CAST")
        val playHistory = args[5] as List<PlayHistoryEntity>
        val query = args[6] as String
        val scanning = args[7] as Boolean
        val permitted = args[8] as Boolean
        @Suppress("UNCHECKED_CAST")
        val hidden = args[9] as Set<String>
        val loadedOnce = args[10] as Boolean
        val prefs = args[11] as PlayerPreferences
        @Suppress("UNCHECKED_CAST")
        val allDiscoveredFolders = args[12] as List<String>

        val importedTracks = importedEntities.mapIndexed { idx, entity ->
            AudioTrack(
                id = -1000L - idx,
                contentUri = entity.trackUri,
                title = entity.title,
                artist = entity.artist,
                album = entity.album,
                folderName = entity.folderName,
                mimeType = entity.mimeType,
                durationMs = entity.durationMs,
                sizeBytes = entity.sizeBytes,
                albumArtUri = null,
                dateAddedSec = entity.addedAt / 1000L,
                isFavorite = entity.trackUri in favUris
            )
        }

        val combinedMap = linkedMapOf<String, AudioTrack>()
        mediaTracks.forEach { track ->
            if (track.contentUri !in hidden &&
                (!prefs.hideShortAudio || track.durationMs == 0L || track.durationMs >= 30_000L)
            ) {
                combinedMap[track.contentUri] = track.copy(isFavorite = track.contentUri in favUris)
            }
        }
        importedTracks.forEach { track ->
            if (track.contentUri !in hidden &&
                !combinedMap.containsKey(track.contentUri) &&
                (!prefs.hideShortAudio || track.durationMs == 0L || track.durationMs >= 30_000L)
            ) {
                combinedMap[track.contentUri] = track
            }
        }

        val allTracks = combinedMap.values.toList()
        val trimmed = query.trim()
        val matchingTracks = if (trimmed.isEmpty()) {
            allTracks
        } else {
            allTracks.filter {
                it.title.contains(trimmed, ignoreCase = true) ||
                    it.artist.contains(trimmed, ignoreCase = true) ||
                    it.album.contains(trimmed, ignoreCase = true) ||
                    it.folderName.contains(trimmed, ignoreCase = true)
            }
        }
        val filtered = sortTracks(matchingTracks, prefs.songsSort)

        val unsortedPlaylists = playlistEntities.map { pl ->
            val refs = playlistTrackEntities.filter { it.playlistId == pl.id }
            val tracks = refs.mapNotNull { combinedMap[it.trackUri] }
            PlaylistWithTracks(
                id = pl.id,
                name = pl.name,
                createdAt = pl.createdAt,
                tracks = tracks
            )
        }
        val playlists = sortPlaylists(unsortedPlaylists, prefs.playlistsSort)

        // Built-in read-only local auto-playlists
        val nowSec = System.currentTimeMillis() / 1000L
        val thirtyDaysAgoSec = nowSec - (30L * 24L * 3600L)
        val historyByUri = playHistory.associateBy { it.trackUri }

        val favTracks = allTracks.filter { it.isFavorite }
        val recentlyAddedTracks = allTracks
            .filter { it.dateAddedSec >= thirtyDaysAgoSec }
            .sortedByDescending { it.dateAddedSec }
        val recentlyPlayedTracks = playHistory
            .filter { it.lastPlayedAt > 0L }
            .sortedByDescending { it.lastPlayedAt }
            .mapNotNull { combinedMap[it.trackUri] }
        val mostPlayedTracks = playHistory
            .filter { it.playCount > 0 }
            .sortedWith(
                compareByDescending<PlayHistoryEntity> { it.playCount }
                    .thenByDescending { it.lastPlayedAt }
            )
            .mapNotNull { combinedMap[it.trackUri] }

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

        LibraryUiState(
            allTracks = allTracks,
            filteredTracks = filtered,
            favoriteTracks = favTracks,
            playlists = playlists,
            autoPlaylists = autoPlaylists,
            albums = albums,
            folders = folders,
            discoveredFolders = allDiscoveredFolders,
            playCountByUri = historyByUri.mapValues { it.value.playCount },
            searchQuery = query,
            isScanning = scanning,
            hasLoadedOnce = loadedOnce,
            hasAudioPermission = permitted
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = LibraryUiState()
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
            playbackController.connect(
                initialShuffle = savedPrefs.savedSession.shuffleEnabled,
                initialRepeatMode = savedPrefs.savedSession.repeatMode
            )
            val savedBands = savedPrefs.bandLevelsCsv
                .split(",")
                .mapNotNull { it.trim().toIntOrNull() }
            AudioEffectManager.restoreSavedSettings(
                enabled = savedPrefs.eqEnabled,
                presetName = savedPrefs.activePresetName,
                bandLevels = savedBands,
                bassBoostValue = savedPrefs.bassBoostStrength,
                virtualizerValue = savedPrefs.virtualizerStrength
            )
        }

        viewModelScope.launch {
            repository.favoriteUrisFlow.collect { uris ->
                playbackController.refreshFavoriteFlag(uris.toSet())
            }
        }

        // Restore last queue, song, position, shuffle, and repeat paused once at app start before playback begins
        val restoreJob = viewModelScope.launch {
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
                                    sourceLabel = saved.sourceLabel,
                                    shuffleEnabled = saved.shuffleEnabled,
                                    repeatMode = saved.repeatMode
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
        viewModelScope.launch {
            isScanning.value = true
            val currentPrefs = prefsRepo.preferencesFlow.first()
            val scanResult = repository.scanDeviceTracks(currentPrefs.excludedFolders)
            scannedTracks.value = scanResult.tracks
            discoveredFolders.value = scanResult.allFolders.sortedBy { it.lowercase() }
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

    fun setSearchQuery(query: String) {
        searchQuery.value = query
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

    fun addExcludedFolder(folder: String) {
        val clean = folder.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val current = prefsRepo.preferencesFlow.first().excludedFolders
            if (current.none { it.equals(clean, ignoreCase = true) }) {
                prefsRepo.setExcludedFolders(current + clean)
                hasPendingExcludedFolderChanges = true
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
        viewModelScope.launch {
            prefsRepo.setShuffleAndRepeat(false, playerState.value.repeatMode)
        }
    }

    fun shuffleTracks(
        tracks: List<AudioTrack>,
        sourceLabel: String = "Songs"
    ) {
        if (tracks.isEmpty()) return
        playbackController.playShuffled(tracks, sourceLabel)
        viewModelScope.launch {
            prefsRepo.setShuffleAndRepeat(true, playerState.value.repeatMode)
        }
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

    fun removeTrackWithUndo(track: AudioTrack) {
        hiddenTrackUris.update { it + track.contentUri }
        showSnackbar(
            text = "Removed ${track.title}",
            actionLabel = "Undo",
            onAction = {
                hiddenTrackUris.update { it - track.contentUri }
            }
        )
    }

    fun playSavedDownloadUri(savedUri: String, fileName: String) {
        viewModelScope.launch {
            val normalizedTarget = savedUri.replace(
                "content://media/external_primary/",
                "content://media/external/"
            )
            val currentPrefs = prefsRepo.preferencesFlow.first()
            val scanResult = repository.scanDeviceTracks(currentPrefs.excludedFolders)
            val found = scanResult.tracks
            scannedTracks.value = found
            discoveredFolders.value = scanResult.allFolders.sortedBy { it.lowercase() }
            val match = found.firstOrNull {
                it.contentUri == normalizedTarget ||
                    it.contentUri == savedUri ||
                    it.title.equals(fileName.substringBeforeLast('.'), true)
            }
            if (match != null) {
                playTrack(match, found, sourceLabel = "Downloads")
            } else {
                val fallbackTrack = AudioTrack(
                    id = System.currentTimeMillis(),
                    contentUri = savedUri,
                    title = fileName.substringBeforeLast('.'),
                    artist = "PulseWave download",
                    album = "PulseWave",
                    folderName = "PulseWave",
                    mimeType = "audio/mpeg",
                    durationMs = 0L,
                    sizeBytes = 0L,
                    albumArtUri = null,
                    dateAddedSec = System.currentTimeMillis() / 1000L
                )
                playbackController.playQueue(listOf(fallbackTrack), 0, sourceLabel = "Downloads")
            }
        }
    }

    fun toggleShuffle() {
        val shuffle = playbackController.toggleShuffle()
        viewModelScope.launch {
            prefsRepo.setShuffleAndRepeat(shuffle, playerState.value.repeatMode)
        }
    }

    fun cycleRepeatMode() {
        val repeat = playbackController.cycleRepeatMode()
        viewModelScope.launch {
            prefsRepo.setShuffleAndRepeat(playerState.value.shuffleEnabled, repeat)
        }
    }

    fun toggleFavorite(track: AudioTrack) {
        viewModelScope.launch {
            repository.toggleFavorite(track.contentUri, track.isFavorite)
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
        AudioEffectManager.resetToCleanBypass()
        persistEqState()
        showSnackbar("Equalizer reset to flat")
    }

    fun setEqBandLevel(bandIndex: Int, levelMb: Int) {
        AudioEffectManager.setBandLevel(bandIndex, levelMb)
        persistEqState()
    }

    fun applyBuiltInPreset(name: String) {
        AudioEffectManager.applyBuiltInPreset(name)
        persistEqState()
    }

    fun applyCustomPreset(preset: EqPresetEntity) {
        val levels = preset.bandLevelsCsv.split(",").mapNotNull { it.trim().toIntOrNull() }
        AudioEffectManager.applyCustomPreset(
            name = preset.name,
            levels = levels,
            bassStrength = preset.bassBoost,
            virtStrength = preset.virtualizer
        )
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

    fun saveCurrentEqAsPreset(name: String) {
        val s = AudioEffectManager.state.value
        viewModelScope.launch {
            repository.saveCustomEqPreset(
                name = name,
                bandLevels = s.bandLevelsMb,
                bassBoost = s.bassBoostStrength,
                virtualizer = s.virtualizerStrength
            )
            showSnackbar("Saved preset \"$name\"")
        }
    }

    fun deleteCustomEqPreset(presetId: Long) {
        viewModelScope.launch {
            repository.deleteCustomEqPreset(presetId)
        }
    }

    private fun persistEqState() {
        val s = AudioEffectManager.state.value
        viewModelScope.launch {
            prefsRepo.saveEqState(
                enabled = s.isEnabled,
                presetName = s.activePresetName,
                bandLevels = s.bandLevelsMb,
                bassBoost = s.bassBoostStrength,
                virtualizer = s.virtualizerStrength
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
