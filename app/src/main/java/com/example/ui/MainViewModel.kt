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
    EQUALIZER,
    FAVORITES
}

data class LibraryUiState(
    val allTracks: List<AudioTrack> = emptyList(),
    val filteredTracks: List<AudioTrack> = emptyList(),
    val favoriteTracks: List<AudioTrack> = emptyList(),
    val playlists: List<PlaylistWithTracks> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
    val folders: List<FolderGroup> = emptyList(),
    val searchQuery: String = "",
    val isScanning: Boolean = false,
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
    private val searchQuery = MutableStateFlow("")
    private val isScanning = MutableStateFlow(false)
    private val hasAudioPermission = MutableStateFlow(false)

    private val _selectedTab = MutableStateFlow(LibraryTab.SONGS)
    val selectedTab: StateFlow<LibraryTab> = _selectedTab.asStateFlow()

    private val _currentDestination = MutableStateFlow(AppDestination.LIBRARY)
    val currentDestination: StateFlow<AppDestination> = _currentDestination.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    val preferences: StateFlow<PlayerPreferences> = prefsRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = PlayerPreferences()
    )

    val playerState: StateFlow<PlayerUiState> = playbackController.uiState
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
        hasAudioPermission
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
            combinedMap[track.contentUri] = track.copy(isFavorite = track.contentUri in favUris)
        }
        importedTracks.forEach { track ->
            if (!combinedMap.containsKey(track.contentUri)) {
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
                artist = tracks.firstOrNull()?.artist ?: "Unknown Artist",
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
            hasAudioPermission = permitted
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = LibraryUiState()
    )

    init {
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

        viewModelScope.launch {
            downloadManager.completedEvents.collect { event ->
                repository.recordDownload(
                    id = event.id,
                    fileName = event.fileName,
                    savedUri = event.savedUri,
                    sourceUrl = event.sourceUrl
                )
                refreshLibrary()
                _statusMessage.value = "Saved ${event.fileName} to offline library"
            }
        }
    }

    fun onPermissionUpdated(granted: Boolean) {
        hasAudioPermission.value = granted
        if (granted) {
            refreshLibrary()
        }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            isScanning.value = true
            val found = repository.scanDeviceTracks()
            scannedTracks.value = found
            isScanning.value = false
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
                _statusMessage.value = "Imported $count audio file(s)"
            }
        }
    }

    fun selectTab(tab: LibraryTab) {
        _selectedTab.value = tab
    }

    fun navigateTo(destination: AppDestination) {
        _currentDestination.value = destination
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

    fun cycleAnimationStyle() {
        val entries = PlayerAnimationStyle.entries
        val current = preferences.value.animationStyle
        val next = entries[(current.ordinal + 1) % entries.size]
        setAnimationStyle(next)
        _statusMessage.value = "Animation: ${next.label}"
    }

    fun playTrack(track: AudioTrack, queue: List<AudioTrack>) {
        val index = queue.indexOfFirst { it.contentUri == track.contentUri }.coerceAtLeast(0)
        playbackController.playQueue(queue, index)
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
                playTrack(match, found)
            } else {
                val fallbackTrack = AudioTrack(
                    id = System.currentTimeMillis(),
                    contentUri = savedUri,
                    title = fileName.substringBeforeLast('.'),
                    artist = "PulseWave Download",
                    album = "PulseWave",
                    folderName = "PulseWave",
                    mimeType = "audio/mpeg",
                    durationMs = 0L,
                    sizeBytes = 0L,
                    albumArtUri = null,
                    dateAddedSec = System.currentTimeMillis() / 1000L
                )
                playbackController.playQueue(listOf(fallbackTrack), 0)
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
                _statusMessage.value = "Created playlist \"$name\""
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
            _statusMessage.value = "Playlist deleted"
        }
    }

    fun addTrackToPlaylist(playlistId: Long, playlistName: String, track: AudioTrack) {
        viewModelScope.launch {
            val added = repository.addTrackToPlaylist(playlistId, track.contentUri)
            _statusMessage.value = if (added) {
                "Added to \"$playlistName\""
            } else {
                "Already in \"$playlistName\""
            }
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
        _statusMessage.value = "Audio reset to pure clean bypass"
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
            _statusMessage.value = "Saved EQ preset \"$name\""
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

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    override fun onCleared() {
        playbackController.release()
        super.onCleared()
    }
}
