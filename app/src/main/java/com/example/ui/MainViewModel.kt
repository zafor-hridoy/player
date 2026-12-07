package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.EqPresetEntity
import com.example.data.local.PlayerAnimationStyle
import com.example.data.local.PlayerPreferences
import com.example.data.local.PreferencesRepository
import com.example.data.local.PulseWaveDatabase
import com.example.data.media.MediaStoreScanner
import com.example.data.media.MusicRepository
import com.example.data.model.AlbumGroup
import com.example.data.model.AudioTrack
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
    val albums: List<AlbumGroup> = emptyList(),
    val folders: List<FolderGroup> = emptyList(),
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
    private val hiddenTrackUris = MutableStateFlow<Set<String>>(emptySet())
    private val searchQuery = MutableStateFlow("")
    private val isScanning = MutableStateFlow(false)
    private val hasLoadedOnce = MutableStateFlow(false)
    private val hasAudioPermission = MutableStateFlow(false)
    private var hasRestoredLastSession = false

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
        searchQuery,
        isScanning,
        hasAudioPermission,
        hiddenTrackUris,
        hasLoadedOnce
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
        val query = args[5] as String
        val scanning = args[6] as Boolean
        val permitted = args[7] as Boolean
        @Suppress("UNCHECKED_CAST")
        val hidden = args[8] as Set<String>
        val loadedOnce = args[9] as Boolean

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
            if (track.contentUri !in hidden) {
                combinedMap[track.contentUri] = track.copy(isFavorite = track.contentUri in favUris)
            }
        }
        importedTracks.forEach { track ->
            if (track.contentUri !in hidden && !combinedMap.containsKey(track.contentUri)) {
                combinedMap[track.contentUri] = track
            }
        }

        val allTracks = combinedMap.values.toList()
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) {
            allTracks
        } else {
            allTracks.filter {
                it.title.contains(trimmed, ignoreCase = true) ||
                    it.artist.contains(trimmed, ignoreCase = true) ||
                    it.album.contains(trimmed, ignoreCase = true) ||
                    it.folderName.contains(trimmed, ignoreCase = true)
            }
        }

        val playlists = playlistEntities.map { pl ->
            val refs = playlistTrackEntities.filter { it.playlistId == pl.id }
            val tracks = refs.mapNotNull { combinedMap[it.trackUri] }
            PlaylistWithTracks(
                id = pl.id,
                name = pl.name,
                createdAt = pl.createdAt,
                tracks = tracks
            )
        }

        val albums = allTracks.groupBy { it.album }.map { (albumName, tracks) ->
            AlbumGroup(
                name = albumName,
                artist = tracks.firstOrNull()?.artist ?: "Unknown artist",
                albumArtUri = tracks.firstNotNullOfOrNull { it.albumArtUri },
                tracks = tracks
            )
        }.sortedBy { it.name.lowercase() }

        val folders = allTracks.groupBy { it.folderName }.map { (folder, tracks) ->
            FolderGroup(folderName = folder, tracks = tracks)
        }.sortedBy { it.folderName.lowercase() }

        LibraryUiState(
            allTracks = allTracks,
            filteredTracks = filtered,
            favoriteTracks = allTracks.filter { it.isFavorite },
            playlists = playlists,
            albums = albums,
            folders = folders,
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
        playbackController.onSessionPersist = { uris, index, posMs, source ->
            viewModelScope.launch {
                prefsRepo.savePlaybackSession(uris, index, posMs, source)
            }
        }
        playbackController.onSessionCleared = {
            viewModelScope.launch {
                prefsRepo.clearPlaybackSession()
            }
        }
        playbackController.onFavoriteToggleFromNotification = { trackUri ->
            viewModelScope.launch {
                val favs = repository.favoriteUrisFlow.first().toSet()
                repository.toggleFavorite(trackUri, trackUri in favs)
            }
        }

        viewModelScope.launch {
            prefsRepo.ensureCleanDspMigration()
            val savedPrefs = prefsRepo.preferencesFlow.first()
            playbackController.connect(
                initialShuffle = savedPrefs.shuffleEnabled,
                initialRepeatMode = savedPrefs.repeatMode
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

        // Restore last queue, song, and position (paused) once library tracks become available
        viewModelScope.launch {
            libraryState.collect { lib ->
                if (!hasRestoredLastSession && lib.allTracks.isNotEmpty()) {
                    hasRestoredLastSession = true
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

    fun onPermissionUpdated(granted: Boolean) {
        hasAudioPermission.value = granted
        if (granted) {
            refreshLibrary(announceResult = false)
        } else {
            hasLoadedOnce.value = true
        }
    }

    fun refreshLibrary(announceResult: Boolean = false) {
        viewModelScope.launch {
            isScanning.value = true
            val found = repository.scanDeviceTracks()
            scannedTracks.value = found
            hasLoadedOnce.value = true
            isScanning.value = false
            if (announceResult) {
                val total = libraryState.value.allTracks.size.coerceAtLeast(found.size)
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

    fun playTrack(
        track: AudioTrack,
        queue: List<AudioTrack>,
        sourceLabel: String = "Songs"
    ) {
        val index = queue.indexOfFirst { it.contentUri == track.contentUri }.coerceAtLeast(0)
        playbackController.playQueue(queue, index, sourceLabel)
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
            val found = repository.scanDeviceTracks()
            scannedTracks.value = found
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

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            repository.deletePlaylist(playlistId)
            showSnackbar("Playlist deleted")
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
