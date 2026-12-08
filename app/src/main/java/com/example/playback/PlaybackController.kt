package com.example.playback

import android.content.ComponentName
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.example.data.media.NowPlayingArtworkProcessor
import com.example.data.media.TrackAnalysisCoordinator
import com.example.data.model.AudioTrack
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class OutputDeviceType {
    PHONE,
    HEADPHONES,
    BLUETOOTH
}

data class AudioOutputInfo(
    val type: OutputDeviceType = OutputDeviceType.PHONE,
    val label: String = "Phone speaker"
)

data class PlayerUiState(
    val currentTrack: AudioTrack? = null,
    val queue: List<AudioTrack> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val sourceLabel: String = "Songs",
    val outputDevice: AudioOutputInfo = AudioOutputInfo(),
    val sleepTimerRemainingMs: Long? = null,
    val sleepAfterCurrentTrack: Boolean = false,
    val lastSkipDirection: Int = 1, // +1 = next, -1 = previous
    val playbackError: String? = null,
    val nextIndex: Int = -1
)

data class StoppedSessionSnapshot(
    val queue: List<AudioTrack>,
    val currentIndex: Int,
    val positionMs: Long,
    val sourceLabel: String
)

class PlaybackController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaController: MediaController? = null
    private var boundPlayer: Player? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var attachedListener: Player.Listener? = null
    private var tickerJob: Job? = null
    private var sleepTimerJob: Job? = null

    private val modeStateHolder = PlaybackModeStateHolder()
    private var activeQueue: List<AudioTrack> = emptyList()
    private var activeSourceLabel: String = "Songs"
    private var isDarkTheme: Boolean = true
    private var seekHoldUntilElapsedMs: Long = 0L
    private var lastFavoriteUris: Set<String> = emptySet()
    private var stoppedSnapshot: StoppedSessionSnapshot? = null

    fun setDarkTheme(isDark: Boolean) {
        isDarkTheme = isDark
    }

    var onSessionPersist: ((queueUris: List<String>, index: Int, positionMs: Long, sourceLabel: String, shuffleEnabled: Boolean, repeatMode: Int) -> Unit)? = null
    var onSessionCleared: (() -> Unit)? = null

    val shuffleEnabled: StateFlow<Boolean> = modeStateHolder.shuffleEnabled
    val repeatMode: StateFlow<Int> = modeStateHolder.repeatMode

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _upNextState = MutableStateFlow(UpNextState())
    val upNextState: StateFlow<UpNextState> = _upNextState.asStateFlow()

    private val _playbackPositionMs = MutableStateFlow(0L)
    val playbackPositionMs: StateFlow<Long> = _playbackPositionMs.asStateFlow()

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshOutputDevice()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshOutputDevice()
        }
    }

    init {
        refreshOutputDevice()
        runCatching {
            audioManager?.registerAudioDeviceCallback(audioDeviceCallback, null)
        }
    }

    fun connect() {
        if (mediaController != null || controllerFuture != null) return
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                val controller = runCatching { future.get() }.getOrNull() ?: return@addListener
                attachedListener?.let { prev -> (mediaController ?: boundPlayer)?.removeListener(prev) }
                mediaController = controller
                boundPlayer = controller
                if (controller.mediaItemCount > 0 && activeQueue.isEmpty()) {
                    activeQueue = rebuildQueueFromPlayer(controller)
                }
                modeStateHolder.attach(controller)
                attachListener(controller)
                syncFromPlayer(controller)
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    internal fun attachPlayerForTest(
        player: Player,
        queue: List<AudioTrack>,
        sourceLabel: String = "Songs"
    ) {
        attachedListener?.let { prev -> (mediaController ?: boundPlayer)?.removeListener(prev) }
        boundPlayer = player
        activeQueue = queue
        activeSourceLabel = sourceLabel
        modeStateHolder.attach(player)
        attachListener(player)
        syncFromPlayer(player)
    }

    private fun refreshOutputDevice() {
        val devices = runCatching {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
        }.getOrDefault(emptyArray())

        val btDevice = devices.firstOrNull { dev ->
            dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    (dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET || dev.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
        }
        val wiredDevice = devices.firstOrNull { dev ->
            dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_USB_DEVICE
        }

        val info = when {
            btDevice != null -> {
                val rawName = btDevice.productName?.toString()?.trim().orEmpty()
                val label = if (rawName.isNotBlank() && !rawName.equals(Build.MODEL, true)) {
                    rawName
                } else {
                    "Bluetooth audio"
                }
                AudioOutputInfo(OutputDeviceType.BLUETOOTH, label)
            }
            wiredDevice != null -> AudioOutputInfo(OutputDeviceType.HEADPHONES, "Headphones")
            else -> AudioOutputInfo(OutputDeviceType.PHONE, "Phone speaker")
        }
        _uiState.update { it.copy(outputDevice = info) }
    }

    private fun ensureServiceStarted() {
        // Media3 MediaSessionService + MediaNotificationManager automatically promotes the service
        // to the foreground when MediaController starts or resumes playback.
    }

    fun persistSnapshotNow() {
        if (activeQueue.isEmpty()) return
        val idx = _uiState.value.currentIndex.coerceIn(0, activeQueue.lastIndex)
        val livePos = mediaController?.currentPosition?.takeIf { it >= 0L } ?: _playbackPositionMs.value
        val shuffle = mediaController?.shuffleModeEnabled ?: shuffleEnabled.value
        val repeat = mediaController?.repeatMode ?: repeatMode.value
        onSessionPersist?.invoke(
            activeQueue.map { it.contentUri },
            idx,
            livePos.coerceAtLeast(0L),
            activeSourceLabel,
            shuffle,
            repeat
        )
    }

    private fun attachListener(exo: Player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) {
                    startTicker()
                } else {
                    stopTicker()
                    persistSnapshotNow()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                TrackAnalysisCoordinator.onTrackStarted(mediaItem?.mediaId)
                if (_uiState.value.sleepAfterCurrentTrack &&
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                ) {
                    exo.pause()
                    _uiState.update { it.copy(sleepAfterCurrentTrack = false) }
                }
                syncFromPlayer(exo)
                persistSnapshotNow()
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                syncFromPlayer(exo)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                syncFromPlayer(exo)
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                val computed = recomputeUpNext(exo)
                _uiState.update {
                    it.copy(
                        shuffleEnabled = shuffleModeEnabled,
                        nextIndex = computed.nextQueueIndex
                    )
                }
                persistSnapshotNow()
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                val computed = recomputeUpNext(exo)
                _uiState.update {
                    it.copy(
                        repeatMode = repeatMode,
                        nextIndex = computed.nextQueueIndex
                    )
                }
                persistSnapshotNow()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                    seekHoldUntilElapsedMs = 0L
                    _playbackPositionMs.value = newPosition.positionMs.coerceAtLeast(0L)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        playbackError = error.localizedMessage ?: "Playback failed for this file."
                    )
                }
            }
        }
        attachedListener = listener
        exo.addListener(listener)
    }

    private fun rebuildQueueFromPlayer(exo: Player): List<AudioTrack> {
        val count = exo.mediaItemCount
        if (count <= 0) return emptyList()
        return (0 until count).map { idx ->
            val item = exo.getMediaItemAt(idx)
            val meta = item.mediaMetadata
            val cleanTitle = meta.title?.toString()?.ifBlank { "Unknown track" } ?: "Unknown track"
            val cleanArtist = meta.artist?.toString()?.ifBlank { "Unknown artist" } ?: "Unknown artist"
            AudioTrack(
                id = -10_000L - idx,
                contentUri = item.mediaId.ifBlank { item.localConfiguration?.uri?.toString().orEmpty() },
                title = cleanTitle,
                artist = cleanArtist,
                album = meta.albumTitle?.toString()?.ifBlank { "Single" } ?: "Single",
                folderName = "Device storage",
                mimeType = "audio/mpeg",
                durationMs = meta.durationMs?.takeIf { it > 0L }
                    ?: if (idx == exo.currentMediaItemIndex) exo.duration.coerceAtLeast(0L) else 0L,
                sizeBytes = 0L,
                albumArtUri = meta.extras?.getString(PlaybackService.EXTRA_FALLBACK_ART_URI)
                    ?: meta.artworkUri?.toString(),
                dateAddedSec = 0L,
                isFavorite = item.mediaId in lastFavoriteUris,
                displayTitle = cleanTitle,
                displayArtist = cleanArtist
            )
        }
    }

    private fun recomputeUpNext(player: Player): UpNextState {
        val nextState = UpNextCalculator.compute(player, activeQueue)
        _upNextState.value = nextState
        return nextState
    }

    private fun syncFromPlayer(exo: Player) {
        if (activeQueue.isEmpty() && exo.mediaItemCount > 0) {
            activeQueue = rebuildQueueFromPlayer(exo)
        }
        val index = exo.currentMediaItemIndex
        val currentItemUri = exo.currentMediaItem?.mediaId
        val track = activeQueue.firstOrNull { it.contentUri == currentItemUri }
            ?: activeQueue.getOrNull(index)
        val pos = exo.currentPosition.coerceAtLeast(0L)
        val duration = exo.duration.takeIf { it > 0L } ?: track?.durationMs ?: 0L
        val nextState = recomputeUpNext(exo)
        _playbackPositionMs.value = pos
        _uiState.update {
            it.copy(
                currentTrack = track,
                queue = activeQueue,
                currentIndex = index,
                isPlaying = exo.isPlaying,
                positionMs = pos,
                durationMs = duration,
                shuffleEnabled = exo.shuffleModeEnabled,
                repeatMode = exo.repeatMode,
                sourceLabel = activeSourceLabel,
                nextIndex = nextState.nextQueueIndex
            )
        }
        if (exo.isPlaying) startTicker()
    }

    fun playQueue(
        tracks: List<AudioTrack>,
        startIndex: Int = 0,
        sourceLabel: String = "Songs",
        disableShuffle: Boolean = false
    ) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        activeQueue = tracks
        activeSourceLabel = sourceLabel.ifBlank { "Songs" }
        val mediaItems = tracks.map { it.toMediaItem() }
        TrackAnalysisCoordinator.onTrackStarted(tracks[safeIndex].contentUri)

        val exo = mediaController
        if (exo != null) {
            if (disableShuffle) {
                exo.shuffleModeEnabled = false
            }
            exo.setMediaItems(mediaItems, safeIndex, 0L)
            exo.prepare()
            exo.play()
            ensureServiceStarted()
            _playbackPositionMs.value = 0L
            val nextState = recomputeUpNext(exo)
            _uiState.update {
                it.copy(
                    currentTrack = tracks[safeIndex],
                    queue = tracks,
                    currentIndex = safeIndex,
                    sourceLabel = activeSourceLabel,
                    playbackError = null,
                    durationMs = tracks[safeIndex].durationMs,
                    lastSkipDirection = 1,
                    nextIndex = nextState.nextQueueIndex
                )
            }
            persistSnapshotNow()
        } else {
            connect()
            scope.launch {
                var attempts = 0
                while (mediaController == null && attempts < 25) {
                    delay(80)
                    attempts++
                }
                mediaController?.let { readyPlayer ->
                    if (disableShuffle) {
                        readyPlayer.shuffleModeEnabled = false
                    }
                    readyPlayer.setMediaItems(mediaItems, safeIndex, 0L)
                    readyPlayer.prepare()
                    readyPlayer.play()
                    ensureServiceStarted()
                    syncFromPlayer(readyPlayer)
                    persistSnapshotNow()
                }
            }
        }
    }

    fun playShuffled(
        tracks: List<AudioTrack>,
        sourceLabel: String = "Songs"
    ) {
        if (tracks.isEmpty()) return
        activeQueue = tracks
        activeSourceLabel = sourceLabel.ifBlank { "Songs" }
        val mediaItems = tracks.map { it.toMediaItem() }

        val exo = mediaController
        if (exo != null) {
            exo.shuffleModeEnabled = true
            exo.setMediaItems(mediaItems, 0, 0L)
            val args = Bundle().apply {
                putBoolean(PlaybackService.ARG_SEEK_TO_FIRST_SHUFFLED, true)
            }
            exo.sendCustomCommand(
                SessionCommand(PlaybackService.CMD_RESEED_SHUFFLE, Bundle.EMPTY),
                args
            )
            exo.prepare()
            exo.play()
            syncFromPlayer(exo)
            persistSnapshotNow()
        } else {
            connect()
            scope.launch {
                var attempts = 0
                while (mediaController == null && attempts < 25) {
                    delay(80)
                    attempts++
                }
                mediaController?.let { ready ->
                    ready.shuffleModeEnabled = true
                    ready.setMediaItems(mediaItems, 0, 0L)
                    val args = Bundle().apply {
                        putBoolean(PlaybackService.ARG_SEEK_TO_FIRST_SHUFFLED, true)
                    }
                    ready.sendCustomCommand(
                        SessionCommand(PlaybackService.CMD_RESEED_SHUFFLE, Bundle.EMPTY),
                        args
                    )
                    ready.prepare()
                    ready.play()
                    syncFromPlayer(ready)
                    persistSnapshotNow()
                }
            }
        }
    }

    /** Restores last queue, track, and position paused so Mini Player is visible on relaunch. */
    fun restorePausedSession(
        tracks: List<AudioTrack>,
        startIndex: Int,
        positionMs: Long,
        sourceLabel: String
    ) {
        if (tracks.isEmpty() || _uiState.value.currentTrack != null) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val safePos = positionMs.coerceAtLeast(0L)
        activeQueue = tracks
        activeSourceLabel = sourceLabel.ifBlank { "Songs" }
        val mediaItems = tracks.map { it.toMediaItem() }

        _playbackPositionMs.value = safePos
        _uiState.update {
            it.copy(
                currentTrack = tracks[safeIndex],
                queue = tracks,
                currentIndex = safeIndex,
                isPlaying = false,
                positionMs = safePos,
                durationMs = tracks[safeIndex].durationMs,
                sourceLabel = activeSourceLabel
            )
        }

        scope.launch {
            var attempts = 0
            while (mediaController == null && attempts < 25) {
                delay(80)
                attempts++
            }
            mediaController?.let { exo ->
                if (exo.mediaItemCount == 0 && activeQueue.isNotEmpty()) {
                    exo.setMediaItems(mediaItems, safeIndex, safePos)
                    exo.prepare()
                    exo.pause()
                    syncFromPlayer(exo)
                }
            }
        }
    }

    fun playNext(track: AudioTrack) {
        val exo = mediaController
        if (activeQueue.isEmpty() || exo == null || exo.mediaItemCount == 0) {
            playQueue(listOf(track), 0, activeSourceLabel)
            return
        }
        val insertIndex = (_uiState.value.currentIndex + 1).coerceIn(0, activeQueue.size)
        val updated = activeQueue.toMutableList().apply { add(insertIndex, track) }
        activeQueue = updated
        exo.addMediaItem(insertIndex, track.toMediaItem())
        val nextState = recomputeUpNext(exo)
        _uiState.update { it.copy(queue = activeQueue, nextIndex = nextState.nextQueueIndex) }
        persistSnapshotNow()
    }

    fun addToQueue(track: AudioTrack) {
        val exo = mediaController
        if (activeQueue.isEmpty() || exo == null || exo.mediaItemCount == 0) {
            playQueue(listOf(track), 0, activeSourceLabel)
            return
        }
        val updated = activeQueue.toMutableList().apply { add(track) }
        activeQueue = updated
        exo.addMediaItem(track.toMediaItem())
        val nextState = recomputeUpNext(exo)
        _uiState.update { it.copy(queue = activeQueue, nextIndex = nextState.nextQueueIndex) }
        persistSnapshotNow()
    }

    fun moveUpNextItem(fromVisibleIndex: Int, toVisibleIndex: Int) {
        if (fromVisibleIndex == toVisibleIndex) return
        val visible = _upNextState.value.orderedUpNext
        if (fromVisibleIndex !in visible.indices || toVisibleIndex !in visible.indices) return
        val fromQueueIdx = visible[fromVisibleIndex].queueIndex
        val toQueueIdx = visible[toVisibleIndex].queueIndex

        val player = mediaController ?: boundPlayer
        if (player == null || !player.shuffleModeEnabled) {
            moveQueueItem(fromQueueIdx, toQueueIdx)
            return
        }

        val currentOrder = UpNextCalculator.extractPlayOrder(player.currentTimeline, shuffleEnabled = true)
        val newOrder = UpNextCalculator.computeReorderedPlayOrder(
            playOrder = currentOrder,
            fromQueueIndex = fromQueueIdx,
            toQueueIndex = toQueueIdx
        )
        val controller = mediaController
        if (controller != null) {
            val args = Bundle().apply {
                putIntArray(PlaybackService.ARG_SHUFFLE_ORDER_INDICES, newOrder)
            }
            controller.sendCustomCommand(
                SessionCommand(PlaybackService.CMD_SET_SHUFFLE_ORDER, Bundle.EMPTY),
                args
            )
        } else {
            (player as? androidx.media3.exoplayer.ExoPlayer)?.setShuffleOrder(ExplicitShuffleOrder(newOrder))
        }
        // Optimistically update orderedUpNext immediately in case binder delivery takes a frame
        val mutableVisible = visible.toMutableList()
        val movedEntry = mutableVisible.removeAt(fromVisibleIndex)
        mutableVisible.add(toVisibleIndex, movedEntry)
        val currentIdx = player.currentMediaItemIndex
        val repeating = player.repeatMode == Player.REPEAT_MODE_ONE
        val nextEntry = mutableVisible.firstOrNull()
        _upNextState.update { cur ->
            cur.copy(
                nextTrack = if (repeating) cur.nextTrack else nextEntry?.track ?: cur.nextTrack,
                nextQueueIndex = if (repeating) currentIdx else nextEntry?.queueIndex ?: cur.nextQueueIndex,
                orderedUpNext = mutableVisible
            )
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        if (fromIndex !in activeQueue.indices || toIndex !in activeQueue.indices) return
        val updated = activeQueue.toMutableList()
        val item = updated.removeAt(fromIndex)
        updated.add(toIndex, item)
        activeQueue = updated
        val player = mediaController ?: boundPlayer
        player?.moveMediaItem(fromIndex, toIndex)
        val newCurrentIdx = player?.currentMediaItemIndex ?: _uiState.value.currentIndex
        val nextState = player?.let { recomputeUpNext(it) } ?: _upNextState.value
        _uiState.update {
            it.copy(
                queue = activeQueue,
                currentIndex = newCurrentIdx,
                currentTrack = activeQueue.getOrNull(newCurrentIdx),
                nextIndex = nextState.nextQueueIndex
            )
        }
        persistSnapshotNow()
    }

    fun removeQueueItem(index: Int): Pair<AudioTrack, Int>? {
        if (index !in activeQueue.indices) return null
        val removed = activeQueue[index]
        val updated = activeQueue.toMutableList().apply { removeAt(index) }
        activeQueue = updated
        val player = mediaController ?: boundPlayer
        player?.removeMediaItem(index)
        if (activeQueue.isEmpty()) {
            stopAndHide()
        } else {
            val newIdx = player?.currentMediaItemIndex?.coerceIn(0, activeQueue.lastIndex) ?: 0
            val nextState = player?.let { recomputeUpNext(it) } ?: _upNextState.value
            _uiState.update {
                it.copy(
                    queue = activeQueue,
                    currentIndex = newIdx,
                    currentTrack = activeQueue.getOrNull(newIdx),
                    nextIndex = nextState.nextQueueIndex
                )
            }
            persistSnapshotNow()
        }
        return removed to index
    }

    fun removeTracksByUris(urisToRemove: Set<String>) {
        if (urisToRemove.isEmpty() || activeQueue.isEmpty()) return
        val indicesDesc = computeDescendingRemovalIndices(
            queueUris = activeQueue.map { it.contentUri },
            urisToRemove = urisToRemove
        )
        if (indicesDesc.isEmpty()) return

        val updated = activeQueue.toMutableList()
        val exo = mediaController
        for (idx in indicesDesc) {
            if (idx in updated.indices) {
                updated.removeAt(idx)
            }
            if (exo != null && idx in 0 until exo.mediaItemCount) {
                exo.removeMediaItem(idx)
            }
        }
        activeQueue = updated

        if (activeQueue.isEmpty()) {
            stopAndHide()
        } else if (exo != null) {
            syncFromPlayer(exo)
            persistSnapshotNow()
        } else {
            val newIdx = _uiState.value.currentIndex.coerceIn(0, activeQueue.lastIndex)
            _uiState.update {
                it.copy(
                    queue = activeQueue,
                    currentIndex = newIdx,
                    currentTrack = activeQueue.getOrNull(newIdx)
                )
            }
            persistSnapshotNow()
        }
    }

    fun reinsertQueueItem(track: AudioTrack, index: Int) {
        val safeIndex = index.coerceIn(0, activeQueue.size)
        val updated = activeQueue.toMutableList().apply { add(safeIndex, track) }
        activeQueue = updated
        val exo = mediaController ?: boundPlayer
        if (exo != null) {
            exo.addMediaItem(safeIndex, track.toMediaItem())
            val newIdx = exo.currentMediaItemIndex
            val nextState = recomputeUpNext(exo)
            _uiState.update {
                it.copy(
                    queue = activeQueue,
                    currentIndex = newIdx,
                    currentTrack = activeQueue.getOrNull(newIdx),
                    nextIndex = nextState.nextQueueIndex
                )
            }
        }
        persistSnapshotNow()
    }

    fun stopAndHide(): Boolean {
        if (activeQueue.isEmpty()) return false
        stoppedSnapshot = StoppedSessionSnapshot(
            queue = activeQueue,
            currentIndex = _uiState.value.currentIndex.coerceIn(0, activeQueue.lastIndex),
            positionMs = _playbackPositionMs.value,
            sourceLabel = activeSourceLabel
        )
        stopTicker()
        cancelSleepTimer()
        mediaController?.let { controller ->
            controller.pause()
            controller.clearMediaItems()
            controller.sendCustomCommand(
                SessionCommand(PlaybackService.CMD_STOP_SERVICE, Bundle.EMPTY),
                Bundle.EMPTY
            )
        }
        activeQueue = emptyList()
        _playbackPositionMs.value = 0L
        _upNextState.value = UpNextState()
        _uiState.update {
            it.copy(
                currentTrack = null,
                queue = emptyList(),
                currentIndex = -1,
                isPlaying = false,
                positionMs = 0L,
                durationMs = 0L,
                nextIndex = androidx.media3.common.C.INDEX_UNSET
            )
        }
        onSessionCleared?.invoke()
        return true
    }

    fun restoreStoppedSession() {
        val snap = stoppedSnapshot ?: return
        stoppedSnapshot = null
        restorePausedSession(snap.queue, snap.currentIndex, snap.positionMs, snap.sourceLabel)
        persistSnapshotNow()
    }

    fun playIndex(index: Int) {
        val exo = mediaController ?: return
        if (index in 0 until exo.mediaItemCount) {
            val dir = if (index >= _uiState.value.currentIndex) 1 else -1
            _uiState.update { it.copy(lastSkipDirection = dir) }
            exo.seekToDefaultPosition(index)
            exo.play()
            ensureServiceStarted()
        }
    }

    fun togglePlayPause() {
        val exo = mediaController ?: return
        if (exo.isPlaying) {
            exo.pause()
        } else {
            if (exo.playbackState == Player.STATE_IDLE && activeQueue.isNotEmpty()) {
                exo.prepare()
            }
            exo.play()
            ensureServiceStarted()
        }
    }

    fun skipNext() {
        val exo = mediaController ?: return
        _uiState.update { it.copy(lastSkipDirection = 1) }
        if (exo.hasNextMediaItem()) {
            exo.seekToNextMediaItem()
            exo.play()
        } else if (activeQueue.isNotEmpty()) {
            exo.seekToDefaultPosition(0)
            exo.play()
        }
        ensureServiceStarted()
    }

    fun skipPrevious() {
        val exo = mediaController ?: return
        _uiState.update { it.copy(lastSkipDirection = -1) }
        if (exo.currentPosition > 3500L) {
            exo.seekTo(0L)
        } else if (exo.hasPreviousMediaItem()) {
            exo.seekToPreviousMediaItem()
            exo.play()
        } else {
            exo.seekTo(0L)
        }
        if (exo.isPlaying || exo.playWhenReady) {
            ensureServiceStarted()
        }
    }

    fun readLivePositionMs(): Long {
        if (SystemClock.elapsedRealtime() < seekHoldUntilElapsedMs) {
            return _playbackPositionMs.value
        }
        return mediaController?.currentPosition?.coerceAtLeast(0L) ?: _playbackPositionMs.value
    }

    fun seekTo(positionMs: Long) {
        val exo = mediaController ?: return
        val clamped = positionMs.coerceIn(0L, _uiState.value.durationMs.coerceAtLeast(0L))
        seekHoldUntilElapsedMs = SystemClock.elapsedRealtime() + 380L
        _playbackPositionMs.value = clamped
        exo.seekTo(clamped)
        persistSnapshotNow()
    }

    fun toggleShuffle() {
        val exo = mediaController ?: return
        val next = !exo.shuffleModeEnabled
        modeStateHolder.sendToggleShuffle()
        if (next && exo.mediaItemCount > 1) {
            val args = Bundle().apply {
                putBoolean(PlaybackService.ARG_SEEK_TO_FIRST_SHUFFLED, false)
            }
            exo.sendCustomCommand(
                SessionCommand(PlaybackService.CMD_RESEED_SHUFFLE, Bundle.EMPTY),
                args
            )
        }
    }

    fun cycleRepeatMode() {
        if (mediaController == null) return
        modeStateHolder.sendCycleRepeatMode()
    }

    fun setSleepTimerMinutes(minutes: Int?) {
        cancelSleepTimer()
        if (minutes == null || minutes <= 0) return
        val totalMs = minutes * 60_000L
        _uiState.update { it.copy(sleepTimerRemainingMs = totalMs, sleepAfterCurrentTrack = false) }
        sleepTimerJob = scope.launch {
            var remaining = totalMs
            while (isActive && remaining > 0L) {
                delay(1000L)
                remaining = (remaining - 1000L).coerceAtLeast(0L)
                _uiState.update { it.copy(sleepTimerRemainingMs = remaining) }
            }
            if (isActive) {
                mediaController?.pause()
                _uiState.update { it.copy(sleepTimerRemainingMs = null) }
            }
        }
    }

    fun setSleepTimerEndOfTrack() {
        cancelSleepTimer()
        _uiState.update { it.copy(sleepAfterCurrentTrack = true, sleepTimerRemainingMs = null) }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _uiState.update { it.copy(sleepTimerRemainingMs = null, sleepAfterCurrentTrack = false) }
    }

    fun clearError() {
        _uiState.update { it.copy(playbackError = null) }
    }

    fun refreshFavoriteFlag(favoriteUris: Set<String>) {
        lastFavoriteUris = favoriteUris
        activeQueue = activeQueue.map { it.copy(isFavorite = it.contentUri in favoriteUris) }
        _uiState.update { state ->
            state.copy(
                queue = activeQueue,
                currentTrack = state.currentTrack?.let { cur ->
                    cur.copy(isFavorite = cur.contentUri in favoriteUris)
                }
            )
        }
    }

    fun syncTrackMetadata(tracksByUri: Map<String, AudioTrack>) {
        if (activeQueue.isEmpty() || tracksByUri.isEmpty()) return
        var changed = false
        val updatedQueue = activeQueue.map { existing ->
            val fresh = tracksByUri[existing.contentUri]
            if (fresh != null &&
                (fresh.displayTitle != existing.displayTitle || fresh.displayArtist != existing.displayArtist)
            ) {
                changed = true
                existing.copy(
                    title = fresh.displayTitle,
                    artist = fresh.displayArtist,
                    displayTitle = fresh.displayTitle,
                    displayArtist = fresh.displayArtist
                )
            } else {
                existing
            }
        }
        if (changed) {
            activeQueue = updatedQueue
            _uiState.update { state ->
                val curUri = state.currentTrack?.contentUri
                val freshCur = curUri?.let { uri -> updatedQueue.firstOrNull { it.contentUri == uri } }
                    ?: state.currentTrack
                state.copy(queue = updatedQueue, currentTrack = freshCur)
            }
        }
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                val exo = mediaController
                if (exo != null && exo.isPlaying) {
                    if (SystemClock.elapsedRealtime() >= seekHoldUntilElapsedMs) {
                        val pos = exo.currentPosition.coerceAtLeast(0L)
                        _playbackPositionMs.value = pos
                    }
                    val dur = exo.duration
                    if (dur > 0L && dur != _uiState.value.durationMs) {
                        _uiState.update { it.copy(durationMs = dur) }
                    }
                }
                // 50ms = 20Hz (strictly <= 30Hz performance budget)
                delay(50L)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    fun release() {
        persistSnapshotNow()
        stopTicker()
        cancelSleepTimer()
        runCatching { audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback) }
        modeStateHolder.detach()
        attachedListener?.let { listener -> (mediaController ?: boundPlayer)?.removeListener(listener) }
        attachedListener = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
        boundPlayer = null
    }

    private fun AudioTrack.toMediaItem(): MediaItem {
        val immediateCoverUri = NowPlayingArtworkProcessor.getImmediateNotificationCoverUri(
            context = context,
            trackKey = contentUri,
            title = displayTitle,
            isDark = isDarkTheme
        )
        val extrasBundle = Bundle().apply {
            putString(PlaybackService.EXTRA_PLAY_SOURCE, activeSourceLabel)
            if (!albumArtUri.isNullOrBlank()) {
                putString(PlaybackService.EXTRA_FALLBACK_ART_URI, albumArtUri)
            }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(displayTitle)
            .setArtist(displayArtist)
            .setAlbumTitle(album)
            .setArtworkUri(Uri.parse(immediateCoverUri))
            .setExtras(extrasBundle)
            .apply {
                if (durationMs > 0L) setDurationMs(durationMs)
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(contentUri)
            .setUri(Uri.parse(contentUri))
            .setMediaMetadata(metadata)
            .build()
    }
}
