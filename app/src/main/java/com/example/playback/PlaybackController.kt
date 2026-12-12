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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.example.data.media.TrackAnalysisCoordinator
import com.example.data.model.AudioTrack
import com.example.data.model.canonicalTrackUri
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class OutputDeviceType {
    PHONE,
    HEADPHONES,
    BLUETOOTH
}

@Immutable
data class AudioOutputInfo(
    val type: OutputDeviceType = OutputDeviceType.PHONE,
    val label: String = "Phone speaker"
)

@Immutable
data class PlayerUiState(
    val currentTrack: AudioTrack? = null,
    val queue: ImmutableList<AudioTrack> = persistentListOf(),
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
) {
    constructor(
        currentTrack: AudioTrack? = null,
        queue: List<AudioTrack>,
        currentIndex: Int = -1,
        isPlaying: Boolean = false,
        positionMs: Long = 0L,
        durationMs: Long = 0L,
        shuffleEnabled: Boolean = false,
        repeatMode: Int = Player.REPEAT_MODE_OFF,
        sourceLabel: String = "Songs",
        outputDevice: AudioOutputInfo = AudioOutputInfo(),
        sleepTimerRemainingMs: Long? = null,
        sleepAfterCurrentTrack: Boolean = false,
        lastSkipDirection: Int = 1,
        playbackError: String? = null,
        nextIndex: Int = -1
    ) : this(
        currentTrack = currentTrack,
        queue = queue.toImmutableList(),
        currentIndex = currentIndex,
        isPlaying = isPlaying,
        positionMs = positionMs,
        durationMs = durationMs,
        shuffleEnabled = shuffleEnabled,
        repeatMode = repeatMode,
        sourceLabel = sourceLabel,
        outputDevice = outputDevice,
        sleepTimerRemainingMs = sleepTimerRemainingMs,
        sleepAfterCurrentTrack = sleepAfterCurrentTrack,
        lastSkipDirection = lastSkipDirection,
        playbackError = playbackError,
        nextIndex = nextIndex
    )

    fun copy(
        currentTrack: AudioTrack? = this.currentTrack,
        queue: List<AudioTrack>,
        currentIndex: Int = this.currentIndex,
        isPlaying: Boolean = this.isPlaying,
        positionMs: Long = this.positionMs,
        durationMs: Long = this.durationMs,
        shuffleEnabled: Boolean = this.shuffleEnabled,
        repeatMode: Int = this.repeatMode,
        sourceLabel: String = this.sourceLabel,
        outputDevice: AudioOutputInfo = this.outputDevice,
        sleepTimerRemainingMs: Long? = this.sleepTimerRemainingMs,
        sleepAfterCurrentTrack: Boolean = this.sleepAfterCurrentTrack,
        lastSkipDirection: Int = this.lastSkipDirection,
        playbackError: String? = this.playbackError,
        nextIndex: Int = this.nextIndex
    ): PlayerUiState = PlayerUiState(
        currentTrack = currentTrack,
        queue = queue.toImmutableList(),
        currentIndex = currentIndex,
        isPlaying = isPlaying,
        positionMs = positionMs,
        durationMs = durationMs,
        shuffleEnabled = shuffleEnabled,
        repeatMode = repeatMode,
        sourceLabel = sourceLabel,
        outputDevice = outputDevice,
        sleepTimerRemainingMs = sleepTimerRemainingMs,
        sleepAfterCurrentTrack = sleepAfterCurrentTrack,
        lastSkipDirection = lastSkipDirection,
        playbackError = playbackError,
        nextIndex = nextIndex
    )
}

@Immutable
data class StoppedSessionSnapshot(
    val queue: ImmutableList<AudioTrack>,
    val currentIndex: Int,
    val positionMs: Long,
    val sourceLabel: String
) {
    constructor(
        queue: List<AudioTrack>,
        currentIndex: Int,
        positionMs: Long,
        sourceLabel: String
    ) : this(
        queue = queue.toImmutableList(),
        currentIndex = currentIndex,
        positionMs = positionMs,
        sourceLabel = sourceLabel
    )
}

@Stable
class PlaybackController(
    context: Context,
    queueFileLayer: QueueFileLayer? = null,
    private val queueBuildDispatcher: CoroutineDispatcher = Dispatchers.Default
) {

    private val appContext: Context = context.applicationContext ?: context
    private val controllerExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (com.example.BuildConfig.DEBUG) {
            android.util.Log.w("PlaybackController", "Unhandled coroutine exception", throwable)
        } else {
            android.util.Log.w("PlaybackController", "Unhandled coroutine exception: ${throwable.javaClass.simpleName}")
        }
    }
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + controllerExceptionHandler
    )
    private val queueBuilder = QueueMediaItemBuilder(
        packageName = appContext.packageName,
        fileLayer = queueFileLayer
    )
    private var mediaController: MediaController? = null
    private var boundPlayer: Player? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var attachedListener: Player.Listener? = null
    private var tickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var queueBuildJob: Job? = null
    private var persistSnapshotJob: Job? = null
    private var queueBuildGeneration: Long = 0L
    private var isSplicingQueue: Boolean = false
    private var pendingReseedShuffleAfterSplice: Boolean = false

    private val modeStateHolder = PlaybackModeStateHolder()
    private var activeQueue: List<AudioTrack> = emptyList()
    private var activeSourceLabel: String = "Songs"
    private var isDarkTheme: Boolean = true
    private var pendingSeekTargetMs: Long? = null
    private var pendingSeekSetElapsedMs: Long = 0L
    private var hasUserInteractedWithPlayback: Boolean = false
    private var hasCompletedStartupRestore: Boolean = false
    private var lastFavoriteUris: Set<String> = emptySet()
    private var stoppedSnapshot: StoppedSessionSnapshot? = null

    // Loop-proof error recovery tracking
    private val failedUrisInErrorBurst = LinkedHashSet<String>()
    private var consecutiveErrorCount: Int = 0

    // Double-tap guards for rapid play/skip taps
    private var lastPlayTapKey: String = ""
    private var lastPlayTapElapsedMs: Long = 0L

    private fun activePlayer(): Player? = mediaController ?: boundPlayer

    internal suspend fun awaitQueueBuildForTest() {
        queueBuildJob?.join()
    }

    internal fun isQueueBuildActiveForTest(): Boolean = queueBuildJob?.isActive == true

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

    private val _playerErrorEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val playerErrorEvents: SharedFlow<String> = _playerErrorEvents.asSharedFlow()

    private val audioManager: AudioManager? by lazy {
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    @Volatile
    private var audioDeviceMonitoringInitialized: Boolean = false

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshOutputDeviceAsync()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshOutputDeviceAsync()
        }
    }

    fun initializeAudioDeviceMonitoring() {
        if (audioDeviceMonitoringInitialized) return
        audioDeviceMonitoringInitialized = true
        scope.launch(Dispatchers.Default) {
            refreshOutputDevice()
            runCatching {
                audioManager?.registerAudioDeviceCallback(audioDeviceCallback, null)
            }
        }
    }

    private fun refreshOutputDeviceAsync() {
        scope.launch(Dispatchers.Default) {
            refreshOutputDevice()
        }
    }

    fun connect() {
        initializeAudioDeviceMonitoring()
        if (mediaController != null || controllerFuture != null) return
        val sessionToken = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, sessionToken).buildAsync()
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
            ContextCompat.getMainExecutor(appContext)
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
        persistSnapshotJob?.cancel()
        persistSnapshotJob = null
        if (activeQueue.isEmpty()) return
        val player = activePlayer()
        val idx = _uiState.value.currentIndex.coerceIn(0, activeQueue.lastIndex)
        val livePos = player?.currentPosition?.takeIf { it >= 0L } ?: _playbackPositionMs.value
        val shuffle = player?.shuffleModeEnabled ?: shuffleEnabled.value
        val repeat = player?.repeatMode ?: repeatMode.value
        onSessionPersist?.invoke(
            activeQueue.map { com.example.data.model.canonicalTrackUri(it.contentUri) },
            idx,
            livePos.coerceAtLeast(0L),
            activeSourceLabel,
            shuffle,
            repeat
        )
    }

    private fun schedulePersistSnapshot() {
        persistSnapshotJob?.cancel()
        persistSnapshotJob = scope.launch {
            delay(300L)
            persistSnapshotNow()
        }
    }

    private fun attachListener(exo: Player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    resetErrorBurstState()
                }
                _uiState.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) {
                    startTicker()
                } else {
                    stopTicker()
                    schedulePersistSnapshot()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                pendingSeekTargetMs = null
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    hasUserInteractedWithPlayback = true
                }
                TrackAnalysisCoordinator.onTrackStarted(mediaItem?.mediaId)
                if (_uiState.value.sleepAfterCurrentTrack &&
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                ) {
                    exo.pause()
                    _uiState.update { it.copy(sleepAfterCurrentTrack = false) }
                }
                syncFromPlayer(exo)
                schedulePersistSnapshot()
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                syncFromPlayer(exo)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && exo.playWhenReady && exo.playerError == null) {
                    resetErrorBurstState()
                }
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
                schedulePersistSnapshot()
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                val computed = recomputeUpNext(exo)
                _uiState.update {
                    it.copy(
                        repeatMode = repeatMode,
                        nextIndex = computed.nextQueueIndex
                    )
                }
                schedulePersistSnapshot()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                val newPos = newPosition.positionMs.coerceAtLeast(0L)
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION ||
                    reason == Player.DISCONTINUITY_REASON_REMOVE ||
                    reason == Player.DISCONTINUITY_REASON_SKIP
                ) {
                    pendingSeekTargetMs = null
                    _playbackPositionMs.value = newPos
                    return
                }
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                    val target = pendingSeekTargetMs
                    if (target != null && kotlin.math.abs(newPos - target) > PENDING_SEEK_TOLERANCE_MS) {
                        AppDiagnosticsLog.log(
                            DiagCategory.SEEK,
                            "discontinuity mismatch reason=$reason new=${newPos}ms pending=${target}ms"
                        )
                        // Accept only if this is a SEEK_ADJUSTMENT or elapsed > 1500ms; otherwise let real seek arrive
                        val elapsed = SystemClock.elapsedRealtime() - pendingSeekSetElapsedMs
                        if (reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT || elapsed > 1_500L) {
                            pendingSeekTargetMs = null
                            _playbackPositionMs.value = newPos
                        }
                    } else {
                        pendingSeekTargetMs = null
                        _playbackPositionMs.value = newPos
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                handlePlayerError(exo, error)
            }
        }
        attachedListener = listener
        exo.addListener(listener)
    }

    private fun resetErrorBurstState() {
        failedUrisInErrorBurst.clear()
        consecutiveErrorCount = 0
    }

    private fun handlePlayerError(exo: Player, error: PlaybackException) {
        stopTicker()
        val currentIdx = exo.currentMediaItemIndex
        val currentMediaId = exo.currentMediaItem?.mediaId?.let(::canonicalTrackUri)
        val failedTrack = activeQueue.firstOrNull {
            com.example.data.model.canonicalTrackUri(it.contentUri) == currentMediaId
        }
            ?: activeQueue.getOrNull(currentIdx)
            ?: _uiState.value.currentTrack
        val failedUri = failedTrack?.contentUri?.let(::canonicalTrackUri)
            ?: currentMediaId?.takeIf { it.isNotBlank() }
            ?: "idx:$currentIdx"
        val failedTitle = failedTrack?.displayTitle?.takeIf { it.isNotBlank() }
            ?: failedTrack?.title?.takeIf { it.isNotBlank() }
            ?: exo.currentMediaItem?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
            ?: "this song"
        val userMessage = "Couldn't play $failedTitle"

        failedUrisInErrorBurst.add(failedUri)
        consecutiveErrorCount++

        _uiState.update {
            it.copy(
                isPlaying = false,
                playbackError = userMessage
            )
        }
        _playerErrorEvents.tryEmit(userMessage)

        val itemCount = exo.mediaItemCount
        val totalCount = maxOf(itemCount, activeQueue.size)
        // Never retry the same broken track on REPEAT_MODE_ONE and never loop past the queue size
        if (itemCount <= 1 || consecutiveErrorCount >= totalCount || failedUrisInErrorBurst.size >= totalCount) {
            runCatching { exo.pause() }
            return
        }

        val effectiveRepeat = if (exo.repeatMode == Player.REPEAT_MODE_ONE) {
            Player.REPEAT_MODE_OFF
        } else {
            exo.repeatMode
        }
        val nextIndex = findNextUnfailedIndex(exo, currentIdx, effectiveRepeat)
        if (nextIndex != C.INDEX_UNSET && nextIndex in 0 until itemCount) {
            _uiState.update { it.copy(lastSkipDirection = 1) }
            runCatching {
                exo.seekToDefaultPosition(nextIndex)
                exo.prepare()
                exo.play()
            }.onFailure {
                runCatching { exo.pause() }
            }
        } else {
            runCatching { exo.pause() }
        }
    }

    private fun findNextUnfailedIndex(
        exo: Player,
        currentIndex: Int,
        effectiveRepeatMode: Int
    ): Int {
        val count = exo.mediaItemCount
        if (count <= 1) return C.INDEX_UNSET
        val timeline = exo.currentTimeline
        var cursor = currentIndex
        var steps = 0
        val visited = HashSet<Int>(count)
        if (currentIndex in 0 until count) visited.add(currentIndex)

        while (steps < count) {
            val candidate = if (!timeline.isEmpty && cursor in 0 until timeline.windowCount) {
                timeline.getNextWindowIndex(cursor, effectiveRepeatMode, exo.shuffleModeEnabled)
            } else {
                val nextSeq = cursor + 1
                when {
                    nextSeq < count -> nextSeq
                    effectiveRepeatMode == Player.REPEAT_MODE_ALL -> 0
                    else -> C.INDEX_UNSET
                }
            }
            if (candidate == C.INDEX_UNSET || candidate !in 0 until count || !visited.add(candidate)) {
                return C.INDEX_UNSET
            }
            val candidateUri = (runCatching { exo.getMediaItemAt(candidate).mediaId }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: activeQueue.getOrNull(candidate)?.contentUri
                ?: "idx:$candidate")
                .let(::canonicalTrackUri)
            if (candidateUri !in failedUrisInErrorBurst) {
                return candidate
            }
            cursor = candidate
            steps++
        }
        return C.INDEX_UNSET
    }

    private fun rebuildQueueFromPlayer(exo: Player): List<AudioTrack> {
        val count = exo.mediaItemCount
        if (count <= 0) return emptyList()
        return (0 until count).map { idx ->
            val item = exo.getMediaItemAt(idx)
            val meta = item.mediaMetadata
            val cleanTitle = meta.title?.toString()?.ifBlank { "Unknown track" } ?: "Unknown track"
            val cleanArtist = meta.artist?.toString()?.ifBlank { "Unknown artist" } ?: "Unknown artist"
            val canonicalUri = com.example.data.model.canonicalTrackUri(
                item.mediaId.ifBlank { item.localConfiguration?.uri?.toString().orEmpty() }
            )
            AudioTrack(
                id = -10_000L - idx,
                contentUri = canonicalUri,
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
                isFavorite = canonicalUri in lastFavoriteUris,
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
        val currentItemUri = exo.currentMediaItem?.mediaId?.let(::canonicalTrackUri)
        val resolvedIndex = if (isSplicingQueue && !currentItemUri.isNullOrBlank()) {
            activeQueue.indexOfFirst { com.example.data.model.canonicalTrackUri(it.contentUri) == currentItemUri }
                .takeIf { it >= 0 }
                ?: exo.currentMediaItemIndex
        } else {
            exo.currentMediaItemIndex
        }
        val track = activeQueue.firstOrNull {
            com.example.data.model.canonicalTrackUri(it.contentUri) == currentItemUri
        }
            ?: activeQueue.getOrNull(resolvedIndex)
        val rawPos = exo.currentPosition.coerceAtLeast(0L)
        val pos = resolveEffectivePositionMs(rawPos)
        val duration = exo.duration.takeIf { it > 0L } ?: track?.durationMs ?: 0L
        val nextState = if (isSplicingQueue && exo.mediaItemCount < activeQueue.size) {
            buildOptimisticUpNext(activeQueue, resolvedIndex, exo.repeatMode)
        } else {
            recomputeUpNext(exo)
        }
        if (isSplicingQueue) {
            _upNextState.value = nextState
        }
        _playbackPositionMs.value = pos
        _uiState.update {
            it.copy(
                currentTrack = track,
                queue = activeQueue.toImmutableList(),
                currentIndex = resolvedIndex,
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

    private fun resolveEffectivePositionMs(playerPosMs: Long): Long {
        val target = pendingSeekTargetMs ?: return playerPosMs
        if (kotlin.math.abs(playerPosMs - target) <= PENDING_SEEK_TOLERANCE_MS) {
            pendingSeekTargetMs = null
            return playerPosMs
        }
        val elapsed = SystemClock.elapsedRealtime() - pendingSeekSetElapsedMs
        if (elapsed >= PENDING_SEEK_TIMEOUT_MS) {
            pendingSeekTargetMs = null
            AppDiagnosticsLog.log(
                DiagCategory.SEEK,
                "pending seek timeout target=${target}ms playerPos=${playerPosMs}ms"
            )
            return playerPosMs
        }
        return target
    }

    private fun buildOptimisticUpNext(
        tracks: List<AudioTrack>,
        currentIndex: Int,
        repeatMode: Int
    ): UpNextState {
        if (tracks.isEmpty() || currentIndex !in tracks.indices) return UpNextState()
        val after = ((currentIndex + 1) until tracks.size).map { i ->
            UpNextEntry(queueIndex = i, track = tracks[i])
        }
        val wrapped = if (repeatMode == Player.REPEAT_MODE_ALL) {
            (0 until currentIndex).map { i -> UpNextEntry(queueIndex = i, track = tracks[i]) }
        } else {
            emptyList()
        }
        val ordered = after + wrapped
        val isRepeatingOne = repeatMode == Player.REPEAT_MODE_ONE
        val nextIdx = when {
            isRepeatingOne -> currentIndex
            ordered.isNotEmpty() -> ordered.first().queueIndex
            else -> androidx.media3.common.C.INDEX_UNSET
        }
        val nextTrack = when {
            isRepeatingOne -> tracks[currentIndex]
            ordered.isNotEmpty() -> ordered.first().track
            else -> null
        }
        return UpNextState(
            nextTrack = nextTrack,
            nextQueueIndex = nextIdx,
            orderedUpNext = ordered,
            isRepeatingCurrent = isRepeatingOne
        )
    }

    fun playQueue(
        tracks: List<AudioTrack>,
        startIndex: Int = 0,
        sourceLabel: String = "Songs",
        disableShuffle: Boolean = false
    ) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val tappedTrack = tracks[safeIndex]
        val resolvedLabel = sourceLabel.ifBlank { "Songs" }

        // Guard against accidental rapid double-tap on the exact same song
        val nowElapsed = SystemClock.elapsedRealtime()
        val tappedCanonical = com.example.data.model.canonicalTrackUri(tappedTrack.contentUri)
        val tapKey = "$tappedCanonical|$safeIndex|${tracks.size}|$resolvedLabel"
        if (tapKey == lastPlayTapKey &&
            (nowElapsed - lastPlayTapElapsedMs) in 0L..220L &&
            _uiState.value.isPlaying &&
            _uiState.value.currentTrack?.contentUri?.let(::canonicalTrackUri) == tappedCanonical
        ) {
            return
        }
        lastPlayTapKey = tapKey
        lastPlayTapElapsedMs = nowElapsed

        resetErrorBurstState()
        pendingSeekTargetMs = null
        hasUserInteractedWithPlayback = true
        queueBuildJob?.cancel()
        val gen = ++queueBuildGeneration
        pendingReseedShuffleAfterSplice = false

        activeQueue = tracks
        activeSourceLabel = resolvedLabel
        TrackAnalysisCoordinator.onTrackStarted(tappedTrack.contentUri)

        // Optimistic UI update on frame 0 so mini player and active row respond immediately
        val currentRepeat = activePlayer()?.repeatMode ?: repeatMode.value
        val optimisticUpNext = buildOptimisticUpNext(tracks, safeIndex, currentRepeat)
        _upNextState.value = optimisticUpNext
        _playbackPositionMs.value = 0L
        _uiState.update {
            it.copy(
                currentTrack = tappedTrack,
                queue = tracks.toImmutableList(),
                currentIndex = safeIndex,
                isPlaying = true,
                positionMs = 0L,
                durationMs = tappedTrack.durationMs,
                shuffleEnabled = if (disableShuffle) false else it.shuffleEnabled,
                sourceLabel = resolvedLabel,
                playbackError = null,
                lastSkipDirection = 1,
                nextIndex = optimisticUpNext.nextQueueIndex
            )
        }

        // Start playback of the tapped song FIRST (single pure-memory MediaItem, zero disk I/O)
        val tappedItem = queueBuilder.buildMediaItem(tappedTrack, resolvedLabel)
        val immediatePlayer = activePlayer()
        if (immediatePlayer != null) {
            if (disableShuffle) {
                immediatePlayer.shuffleModeEnabled = false
            }
            isSplicingQueue = tracks.size > 1
            immediatePlayer.setMediaItems(listOf(tappedItem), 0, 0L)
            immediatePlayer.prepare()
            immediatePlayer.play()
            ensureServiceStarted()
            if (tracks.size <= 1) {
                isSplicingQueue = false
                syncFromPlayer(immediatePlayer)
                schedulePersistSnapshot()
            } else {
                queueBuildJob = scope.launch {
                    val surrounding = queueBuilder.buildSurroundingMediaItems(
                        tracks = tracks,
                        pivotIndex = safeIndex,
                        sourceLabel = resolvedLabel,
                        dispatcher = queueBuildDispatcher
                    )
                    if (gen != queueBuildGeneration) return@launch
                    val player = activePlayer() ?: return@launch
                    if (surrounding.before.isNotEmpty()) {
                        player.addMediaItems(0, surrounding.before)
                    }
                    if (surrounding.after.isNotEmpty()) {
                        player.addMediaItems(surrounding.after)
                    }
                    if (pendingReseedShuffleAfterSplice && player.shuffleModeEnabled && player.mediaItemCount > 1) {
                        val args = Bundle().apply {
                            putBoolean(PlaybackService.ARG_SEEK_TO_FIRST_SHUFFLED, false)
                        }
                        (player as? MediaController)?.sendCustomCommand(
                            SessionCommand(PlaybackService.CMD_RESEED_SHUFFLE, Bundle.EMPTY),
                            args
                        )
                    }
                    pendingReseedShuffleAfterSplice = false
                    isSplicingQueue = false
                    syncFromPlayer(player)
                    schedulePersistSnapshot()
                }
            }
        } else {
            connect()
            queueBuildJob = scope.launch {
                val surrounding = if (tracks.size > 1) {
                    queueBuilder.buildSurroundingMediaItems(
                        tracks = tracks,
                        pivotIndex = safeIndex,
                        sourceLabel = resolvedLabel,
                        dispatcher = queueBuildDispatcher
                    )
                } else {
                    null
                }
                var attempts = 0
                while (activePlayer() == null && attempts < 25) {
                    delay(80)
                    attempts++
                }
                if (gen != queueBuildGeneration) return@launch
                activePlayer()?.let { readyPlayer ->
                    if (disableShuffle) {
                        readyPlayer.shuffleModeEnabled = false
                    }
                    if (surrounding == null) {
                        readyPlayer.setMediaItems(listOf(tappedItem), 0, 0L)
                    } else {
                        val fullList = ArrayList<MediaItem>(tracks.size).apply {
                            addAll(surrounding.before)
                            add(tappedItem)
                            addAll(surrounding.after)
                        }
                        readyPlayer.setMediaItems(fullList, safeIndex, 0L)
                    }
                    readyPlayer.prepare()
                    readyPlayer.play()
                    ensureServiceStarted()
                    syncFromPlayer(readyPlayer)
                    schedulePersistSnapshot()
                }
            }
        }
    }

    fun playShuffled(
        tracks: List<AudioTrack>,
        sourceLabel: String = "Songs"
    ) {
        if (tracks.isEmpty()) return
        val resolvedLabel = sourceLabel.ifBlank { "Songs" }
        val startIndex = if (tracks.size > 1) kotlin.random.Random.nextInt(tracks.size) else 0
        val startTrack = tracks[startIndex]

        resetErrorBurstState()
        queueBuildJob?.cancel()
        val gen = ++queueBuildGeneration
        pendingReseedShuffleAfterSplice = false

        activeQueue = tracks
        activeSourceLabel = resolvedLabel
        TrackAnalysisCoordinator.onTrackStarted(startTrack.contentUri)

        // Optimistic UI update immediately on tap
        _playbackPositionMs.value = 0L
        _uiState.update {
            it.copy(
                currentTrack = startTrack,
                queue = tracks.toImmutableList(),
                currentIndex = startIndex,
                isPlaying = true,
                positionMs = 0L,
                durationMs = startTrack.durationMs,
                shuffleEnabled = true,
                sourceLabel = resolvedLabel,
                playbackError = null,
                lastSkipDirection = 1
            )
        }

        val startItem = queueBuilder.buildMediaItem(startTrack, resolvedLabel)
        val immediatePlayer = activePlayer()
        if (immediatePlayer != null) {
            immediatePlayer.shuffleModeEnabled = true
            isSplicingQueue = tracks.size > 1
            immediatePlayer.setMediaItems(listOf(startItem), 0, 0L)
            immediatePlayer.prepare()
            immediatePlayer.play()
            ensureServiceStarted()
            if (tracks.size <= 1) {
                isSplicingQueue = false
                syncFromPlayer(immediatePlayer)
                schedulePersistSnapshot()
            } else {
                queueBuildJob = scope.launch {
                    val surrounding = queueBuilder.buildSurroundingMediaItems(
                        tracks = tracks,
                        pivotIndex = startIndex,
                        sourceLabel = resolvedLabel,
                        dispatcher = queueBuildDispatcher
                    )
                    if (gen != queueBuildGeneration) return@launch
                    val player = activePlayer() ?: return@launch
                    if (surrounding.before.isNotEmpty()) {
                        player.addMediaItems(0, surrounding.before)
                    }
                    if (surrounding.after.isNotEmpty()) {
                        player.addMediaItems(surrounding.after)
                    }
                    val args = Bundle().apply {
                        putBoolean(PlaybackService.ARG_SEEK_TO_FIRST_SHUFFLED, false)
                    }
                    (player as? MediaController)?.sendCustomCommand(
                        SessionCommand(PlaybackService.CMD_RESEED_SHUFFLE, Bundle.EMPTY),
                        args
                    )
                    isSplicingQueue = false
                    syncFromPlayer(player)
                    schedulePersistSnapshot()
                }
            }
        } else {
            connect()
            queueBuildJob = scope.launch {
                val mediaItems = queueBuilder.buildQueueMediaItems(
                    tracks = tracks,
                    sourceLabel = resolvedLabel,
                    dispatcher = queueBuildDispatcher
                )
                var attempts = 0
                while (activePlayer() == null && attempts < 25) {
                    delay(80)
                    attempts++
                }
                if (gen != queueBuildGeneration) return@launch
                activePlayer()?.let { ready ->
                    ready.shuffleModeEnabled = true
                    ready.setMediaItems(mediaItems, startIndex, 0L)
                    val args = Bundle().apply {
                        putBoolean(PlaybackService.ARG_SEEK_TO_FIRST_SHUFFLED, false)
                    }
                    (ready as? MediaController)?.sendCustomCommand(
                        SessionCommand(PlaybackService.CMD_RESEED_SHUFFLE, Bundle.EMPTY),
                        args
                    )
                    ready.prepare()
                    ready.play()
                    syncFromPlayer(ready)
                    schedulePersistSnapshot()
                }
            }
        }
    }

    /** Restores last queue, track, and position paused so Mini Player is visible on relaunch. */
    fun restorePausedSession(
        tracks: List<AudioTrack>,
        startIndex: Int,
        positionMs: Long,
        sourceLabel: String,
        isExplicitUndo: Boolean = false
    ) {
        if (tracks.isEmpty() || _uiState.value.currentTrack != null) return
        if (!isExplicitUndo && (hasUserInteractedWithPlayback || hasCompletedStartupRestore)) {
            AppDiagnosticsLog.log(
                DiagCategory.SEEK,
                "restorePausedSession skipped (interacted=$hasUserInteractedWithPlayback restored=$hasCompletedStartupRestore)"
            )
            return
        }
        if (!isExplicitUndo) {
            hasCompletedStartupRestore = true
        }
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val safePos = positionMs.coerceAtLeast(0L)
        val resolvedLabel = sourceLabel.ifBlank { "Songs" }
        queueBuildJob?.cancel()
        val gen = ++queueBuildGeneration

        activeQueue = tracks
        activeSourceLabel = resolvedLabel

        AppDiagnosticsLog.log(
            DiagCategory.SEEK,
            "restorePausedSession pos=${safePos}ms idx=$safeIndex undo=$isExplicitUndo"
        )
        _playbackPositionMs.value = safePos
        _uiState.update {
            it.copy(
                currentTrack = tracks[safeIndex],
                queue = tracks.toImmutableList(),
                currentIndex = safeIndex,
                isPlaying = false,
                positionMs = safePos,
                durationMs = tracks[safeIndex].durationMs,
                sourceLabel = resolvedLabel
            )
        }

        queueBuildJob = scope.launch {
            val mediaItems = queueBuilder.buildQueueMediaItems(
                tracks = tracks,
                sourceLabel = resolvedLabel,
                dispatcher = queueBuildDispatcher
            )
            var attempts = 0
            while (activePlayer() == null && attempts < 25) {
                delay(80)
                attempts++
            }
            if (gen != queueBuildGeneration) return@launch
            if (!isExplicitUndo && hasUserInteractedWithPlayback) {
                AppDiagnosticsLog.log(
                    DiagCategory.SEEK,
                    "restorePausedSession async aborted (user interacted)"
                )
                return@launch
            }
            activePlayer()?.let { exo ->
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
        val exo = activePlayer()
        if (activeQueue.isEmpty() || exo == null || exo.mediaItemCount == 0) {
            playQueue(listOf(track), 0, activeSourceLabel)
            return
        }
        val insertIndex = (_uiState.value.currentIndex + 1).coerceIn(0, activeQueue.size)
        val updated = activeQueue.toMutableList().apply { add(insertIndex, track) }
        activeQueue = updated
        exo.addMediaItem(insertIndex, queueBuilder.buildMediaItem(track, activeSourceLabel))
        val nextState = recomputeUpNext(exo)
        _uiState.update { it.copy(queue = activeQueue.toImmutableList(), nextIndex = nextState.nextQueueIndex) }
        schedulePersistSnapshot()
    }

    fun addToQueue(track: AudioTrack) {
        val exo = activePlayer()
        if (activeQueue.isEmpty() || exo == null || exo.mediaItemCount == 0) {
            playQueue(listOf(track), 0, activeSourceLabel)
            return
        }
        val updated = activeQueue.toMutableList().apply { add(track) }
        activeQueue = updated
        exo.addMediaItem(queueBuilder.buildMediaItem(track, activeSourceLabel))
        val nextState = recomputeUpNext(exo)
        _uiState.update { it.copy(queue = activeQueue.toImmutableList(), nextIndex = nextState.nextQueueIndex) }
        schedulePersistSnapshot()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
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
                orderedUpNext = mutableVisible.toImmutableList()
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
        val player = activePlayer()
        if (player != null && fromIndex in 0 until player.mediaItemCount && toIndex in 0 until player.mediaItemCount) {
            player.moveMediaItem(fromIndex, toIndex)
        }
        val newCurrentIdx = player?.currentMediaItemIndex ?: _uiState.value.currentIndex
        val nextState = player?.let { recomputeUpNext(it) } ?: _upNextState.value
        _uiState.update {
            it.copy(
                queue = activeQueue.toImmutableList(),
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
        val player = activePlayer()
        if (player != null && index in 0 until player.mediaItemCount) {
            player.removeMediaItem(index)
        }
        if (activeQueue.isEmpty()) {
            stopAndHide()
        } else {
            val newIdx = player?.currentMediaItemIndex?.coerceIn(0, activeQueue.lastIndex) ?: 0
            val nextState = player?.let { recomputeUpNext(it) } ?: _upNextState.value
            _uiState.update {
                it.copy(
                    queue = activeQueue.toImmutableList(),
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
        if (urisToRemove.isEmpty()) return
        val expandedSet = com.example.data.model.expandContentUriVariants(urisToRemove).toHashSet()
        stoppedSnapshot?.let { snap ->
            val filteredSnap = snap.queue.filterNot {
                it.contentUri in expandedSet || com.example.data.model.canonicalContentUri(it.contentUri) in expandedSet
            }
            stoppedSnapshot = if (filteredSnap.isEmpty()) {
                null
            } else if (filteredSnap.size != snap.queue.size) {
                snap.copy(
                    queue = filteredSnap.toImmutableList(),
                    currentIndex = snap.currentIndex.coerceIn(0, filteredSnap.lastIndex)
                )
            } else {
                snap
            }
        }
        if (activeQueue.isEmpty()) return
        val indicesDesc = computeDescendingRemovalIndices(
            queueUris = activeQueue.map { com.example.data.model.canonicalContentUri(it.contentUri) },
            urisToRemove = expandedSet
        )
        if (indicesDesc.isEmpty()) return

        val updated = activeQueue.toMutableList()
        val exo = activePlayer()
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
                    queue = activeQueue.toImmutableList(),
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
        val exo = activePlayer()
        if (exo != null) {
            exo.addMediaItem(safeIndex, queueBuilder.buildMediaItem(track, activeSourceLabel))
            val newIdx = exo.currentMediaItemIndex
            val nextState = recomputeUpNext(exo)
            _uiState.update {
                it.copy(
                    queue = activeQueue.toImmutableList(),
                    currentIndex = newIdx,
                    currentTrack = activeQueue.getOrNull(newIdx),
                    nextIndex = nextState.nextQueueIndex
                )
            }
        }
        schedulePersistSnapshot()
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
        resetErrorBurstState()
        queueBuildJob?.cancel()
        isSplicingQueue = false
        pendingReseedShuffleAfterSplice = false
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
                queue = persistentListOf(),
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
        restorePausedSession(
            tracks = snap.queue,
            startIndex = snap.currentIndex,
            positionMs = snap.positionMs,
            sourceLabel = snap.sourceLabel,
            isExplicitUndo = true
        )
        persistSnapshotNow()
    }

    fun playIndex(index: Int) {
        val exo = activePlayer() ?: return
        if (index in 0 until exo.mediaItemCount) {
            resetErrorBurstState()
            pendingSeekTargetMs = null
            hasUserInteractedWithPlayback = true
            val dir = if (index >= _uiState.value.currentIndex) 1 else -1
            _uiState.update { it.copy(lastSkipDirection = dir, playbackError = null) }
            exo.seekToDefaultPosition(index)
            if (exo.playbackState == Player.STATE_IDLE || exo.playerError != null) {
                exo.prepare()
            }
            exo.play()
            ensureServiceStarted()
        }
    }

    fun togglePlayPause() {
        val exo = activePlayer() ?: return
        hasUserInteractedWithPlayback = true
        if (exo.isPlaying) {
            exo.pause()
        } else {
            resetErrorBurstState()
            if (exo.playbackState == Player.STATE_IDLE && activeQueue.isNotEmpty()) {
                exo.prepare()
            }
            exo.play()
            ensureServiceStarted()
        }
    }

    fun skipNext() {
        val exo = activePlayer() ?: return
        if (exo.mediaItemCount <= 0) return
        resetErrorBurstState()
        pendingSeekTargetMs = null
        hasUserInteractedWithPlayback = true
        _uiState.update { it.copy(lastSkipDirection = 1, playbackError = null) }
        if (exo.hasNextMediaItem()) {
            exo.seekToNextMediaItem()
            if (exo.playbackState == Player.STATE_IDLE || exo.playerError != null) {
                exo.prepare()
            }
            exo.play()
        } else if (activeQueue.isNotEmpty() && exo.mediaItemCount > 0) {
            exo.seekToDefaultPosition(0)
            if (exo.playbackState == Player.STATE_IDLE || exo.playerError != null) {
                exo.prepare()
            }
            exo.play()
        }
        ensureServiceStarted()
    }

    fun skipPrevious() {
        val exo = activePlayer() ?: return
        if (exo.mediaItemCount <= 0) return
        resetErrorBurstState()
        pendingSeekTargetMs = null
        hasUserInteractedWithPlayback = true
        _uiState.update { it.copy(lastSkipDirection = -1, playbackError = null) }
        if (exo.currentPosition > 3500L) {
            exo.seekTo(0L)
        } else if (exo.hasPreviousMediaItem()) {
            exo.seekToPreviousMediaItem()
            if (exo.playbackState == Player.STATE_IDLE || exo.playerError != null) {
                exo.prepare()
            }
            exo.play()
        } else {
            exo.seekTo(0L)
        }
        if (exo.isPlaying || exo.playWhenReady) {
            ensureServiceStarted()
        }
    }

    fun readLivePositionMs(): Long {
        val playerPos = activePlayer()?.currentPosition?.coerceAtLeast(0L) ?: _playbackPositionMs.value
        return resolveEffectivePositionMs(playerPos)
    }

    fun seekTo(positionMs: Long) {
        val exo = activePlayer() ?: return
        hasUserInteractedWithPlayback = true
        val resolvedDuration = when {
            exo.duration > 0L && exo.duration != C.TIME_UNSET -> exo.duration
            _uiState.value.durationMs > 0L -> _uiState.value.durationMs
            else -> _uiState.value.currentTrack?.durationMs ?: 0L
        }
        val clamped = clampSeekPosition(
            positionMs = positionMs,
            playerDurationMs = exo.duration,
            uiDurationMs = _uiState.value.durationMs,
            trackDurationMs = _uiState.value.currentTrack?.durationMs ?: 0L
        )
        val seekable = exo.isCurrentMediaItemSeekable
        val canSeek = exo.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
        AppDiagnosticsLog.log(
            DiagCategory.SEEK,
            "controller.seekTo req=${positionMs}ms clamped=${clamped}ms dur=${resolvedDuration}ms seekable=$seekable cmdSeek=$canSeek"
        )
        pendingSeekTargetMs = clamped
        pendingSeekSetElapsedMs = SystemClock.elapsedRealtime()
        _playbackPositionMs.value = clamped
        _uiState.update { it.copy(positionMs = clamped) }
        exo.seekTo(clamped)
        AppDiagnosticsLog.log(
            DiagCategory.SEEK,
            "mediaController.seekTo sent target=${clamped}ms"
        )
        schedulePersistSnapshot()
    }

    fun toggleShuffle() {
        val exo = activePlayer() ?: return
        val next = !exo.shuffleModeEnabled
        modeStateHolder.sendToggleShuffle()
        if (isSplicingQueue) {
            pendingReseedShuffleAfterSplice = next
            return
        }
        if (next && exo.mediaItemCount > 1) {
            val args = Bundle().apply {
                putBoolean(PlaybackService.ARG_SEEK_TO_FIRST_SHUFFLED, false)
            }
            (exo as? MediaController)?.sendCustomCommand(
                SessionCommand(PlaybackService.CMD_RESEED_SHUFFLE, Bundle.EMPTY),
                args
            )
        }
    }

    fun cycleRepeatMode() {
        if (activePlayer() == null) return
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
        val canonicalFavs = favoriteUris.mapTo(HashSet(favoriteUris.size)) {
            com.example.data.model.canonicalTrackUri(it)
        }
        lastFavoriteUris = canonicalFavs
        activeQueue = activeQueue.map {
            it.copy(isFavorite = com.example.data.model.canonicalTrackUri(it.contentUri) in canonicalFavs)
        }
        _uiState.update { state ->
            state.copy(
                queue = activeQueue.toImmutableList(),
                currentTrack = state.currentTrack?.let { cur ->
                    cur.copy(isFavorite = com.example.data.model.canonicalTrackUri(cur.contentUri) in canonicalFavs)
                }
            )
        }
    }

    fun syncTrackMetadata(tracksByUri: Map<String, AudioTrack>) {
        if (activeQueue.isEmpty() || tracksByUri.isEmpty()) return
        val canonicalByUri = HashMap<String, AudioTrack>(tracksByUri.size)
        tracksByUri.forEach { (k, v) ->
            canonicalByUri[com.example.data.model.canonicalTrackUri(k)] = v
        }
        var changed = false
        val updatedUris = HashSet<String>()
        val updatedQueue = activeQueue.map { existing ->
            val existingCanonical = com.example.data.model.canonicalTrackUri(existing.contentUri)
            val fresh = canonicalByUri[existingCanonical]
            if (fresh != null &&
                (fresh.displayTitle != existing.displayTitle ||
                    fresh.displayArtist != existing.displayArtist ||
                    fresh.useOriginalTitle != existing.useOriginalTitle ||
                    fresh.swapTitleArtist != existing.swapTitleArtist)
            ) {
                changed = true
                updatedUris.add(existingCanonical)
                existing.copy(
                    title = fresh.displayTitle,
                    artist = fresh.displayArtist,
                    displayTitle = fresh.displayTitle,
                    displayArtist = fresh.displayArtist,
                    useOriginalTitle = fresh.useOriginalTitle,
                    swapTitleArtist = fresh.swapTitleArtist
                )
            } else {
                existing
            }
        }
        if (changed) {
            activeQueue = updatedQueue
            _uiState.update { state ->
                val curUri = state.currentTrack?.contentUri?.let(::canonicalTrackUri)
                val freshCur = curUri?.let { uri ->
                    updatedQueue.firstOrNull { com.example.data.model.canonicalTrackUri(it.contentUri) == uri }
                } ?: state.currentTrack
                state.copy(queue = updatedQueue.toImmutableList(), currentTrack = freshCur)
            }
            val exo = activePlayer()
            if (exo != null) {
                val updatedByUri = updatedQueue.associateBy {
                    com.example.data.model.canonicalTrackUri(it.contentUri)
                }
                for (idx in 0 until exo.mediaItemCount) {
                    val item = exo.getMediaItemAt(idx)
                    val canonicalId = com.example.data.model.canonicalTrackUri(item.mediaId)
                    if (canonicalId in updatedUris) {
                        val updatedTrack = updatedByUri[canonicalId] ?: continue
                        runCatching {
                            exo.replaceMediaItem(idx, queueBuilder.buildMediaItem(updatedTrack, activeSourceLabel))
                        }
                    }
                }
            }
        }
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                val exo = activePlayer()
                if (exo != null && exo.isPlaying) {
                    val rawPos = exo.currentPosition.coerceAtLeast(0L)
                    _playbackPositionMs.value = resolveEffectivePositionMs(rawPos)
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
        queueBuildJob?.cancel()
        queueBuildJob = null
        persistSnapshotNow()
        persistSnapshotJob?.cancel()
        persistSnapshotJob = null
        stopTicker()
        cancelSleepTimer()
        if (audioDeviceMonitoringInitialized) {
            runCatching { audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback) }
            audioDeviceMonitoringInitialized = false
        }
        modeStateHolder.detach()
        attachedListener?.let { listener -> (mediaController ?: boundPlayer)?.removeListener(listener) }
        attachedListener = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
        boundPlayer = null
        scope.cancel()
    }

    companion object {
        internal const val PENDING_SEEK_TOLERANCE_MS = 1_000L
        internal const val PENDING_SEEK_TIMEOUT_MS = 3_000L

        /**
         * Clamps a requested seek position using the best known positive duration across
         * player, UI state, and track metadata. When duration is unknown (0 or C.TIME_UNSET),
         * avoids clamping forward seeks back to 0L.
         */
        internal fun clampSeekPosition(
            positionMs: Long,
            playerDurationMs: Long,
            uiDurationMs: Long,
            trackDurationMs: Long
        ): Long {
            val safeTarget = positionMs.coerceAtLeast(0L)
            val resolvedDuration = when {
                playerDurationMs > 0L && playerDurationMs != C.TIME_UNSET -> playerDurationMs
                uiDurationMs > 0L && uiDurationMs != C.TIME_UNSET -> uiDurationMs
                trackDurationMs > 0L && trackDurationMs != C.TIME_UNSET -> trackDurationMs
                else -> 0L
            }
            return if (resolvedDuration > 0L) {
                safeTarget.coerceIn(0L, resolvedDuration)
            } else {
                safeTarget
            }
        }
    }
}
