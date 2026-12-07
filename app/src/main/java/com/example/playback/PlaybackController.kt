package com.example.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.media.AlbumArtCache
import com.example.data.model.AudioTrack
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

data class PlayerUiState(
    val currentTrack: AudioTrack? = null,
    val queue: List<AudioTrack> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val playbackError: String? = null
)

class PlaybackController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var serviceBinder: PlaybackService.PlaybackBinder? = null
    private var isBound = false
    private var tickerJob: Job? = null

    private var pendingShuffle: Boolean = false
    private var pendingRepeatMode: Int = Player.REPEAT_MODE_OFF
    private var activeQueue: List<AudioTrack> = emptyList()

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? PlaybackService.PlaybackBinder ?: return
            serviceBinder = binder
            val exo = binder.getPlayer()
            player = exo
            exo.shuffleModeEnabled = pendingShuffle
            exo.repeatMode = pendingRepeatMode
            attachListener(exo)
            syncFromPlayer(exo)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            player = null
            serviceBinder = null
        }
    }

    fun connect(initialShuffle: Boolean = false, initialRepeatMode: Int = Player.REPEAT_MODE_OFF) {
        pendingShuffle = initialShuffle
        pendingRepeatMode = initialRepeatMode
        if (isBound) return
        val intent = Intent(context, PlaybackService::class.java)
        isBound = runCatching {
            context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
    }

    private fun ensureForegroundServiceStarted() {
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, PlaybackService::class.java)
            )
        }
        serviceBinder?.promoteToForeground()
    }

    private fun attachListener(exo: Player) {
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) startTicker() else stopTicker()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                syncFromPlayer(exo)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                syncFromPlayer(exo)
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                _uiState.update { it.copy(shuffleEnabled = shuffleModeEnabled) }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                _uiState.update { it.copy(repeatMode = repeatMode) }
            }

            override fun onPlayerError(error: PlaybackException) {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        playbackError = error.localizedMessage ?: "Playback failed for this file."
                    )
                }
            }
        })
    }

    private fun syncFromPlayer(exo: Player) {
        val index = exo.currentMediaItemIndex
        val currentItemUri = exo.currentMediaItem?.mediaId
        val track = activeQueue.firstOrNull { it.contentUri == currentItemUri }
            ?: activeQueue.getOrNull(index)
        val duration = exo.duration.takeIf { it > 0L } ?: track?.durationMs ?: 0L
        _uiState.update {
            it.copy(
                currentTrack = track,
                queue = activeQueue,
                currentIndex = index,
                isPlaying = exo.isPlaying,
                positionMs = exo.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                shuffleEnabled = exo.shuffleModeEnabled,
                repeatMode = exo.repeatMode
            )
        }
        if (exo.isPlaying) startTicker()
    }

    fun playQueue(tracks: List<AudioTrack>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        activeQueue = tracks
        val mediaItems = tracks.map { it.toMediaItem() }

        val exo = player
        if (exo != null) {
            exo.setMediaItems(mediaItems, safeIndex, 0L)
            exo.prepare()
            exo.play()
            ensureForegroundServiceStarted()
            _uiState.update {
                it.copy(
                    currentTrack = tracks[safeIndex],
                    queue = tracks,
                    currentIndex = safeIndex,
                    playbackError = null,
                    durationMs = tracks[safeIndex].durationMs
                )
            }
        } else {
            connect(pendingShuffle, pendingRepeatMode)
            scope.launch {
                var attempts = 0
                while (player == null && attempts < 25) {
                    delay(80)
                    attempts++
                }
                player?.let { readyPlayer ->
                    readyPlayer.setMediaItems(mediaItems, safeIndex, 0L)
                    readyPlayer.prepare()
                    readyPlayer.play()
                    ensureForegroundServiceStarted()
                    syncFromPlayer(readyPlayer)
                }
            }
        }
    }

    fun playIndex(index: Int) {
        val exo = player ?: return
        if (index in 0 until exo.mediaItemCount) {
            exo.seekToDefaultPosition(index)
            exo.play()
            ensureForegroundServiceStarted()
        }
    }

    fun togglePlayPause() {
        val exo = player ?: return
        if (exo.isPlaying) {
            exo.pause()
        } else {
            if (exo.playbackState == Player.STATE_IDLE && activeQueue.isNotEmpty()) {
                exo.prepare()
            }
            exo.play()
            ensureForegroundServiceStarted()
        }
    }

    fun skipNext() {
        val exo = player ?: return
        if (exo.hasNextMediaItem()) {
            exo.seekToNextMediaItem()
            exo.play()
        } else if (activeQueue.isNotEmpty()) {
            exo.seekToDefaultPosition(0)
            exo.play()
        }
        ensureForegroundServiceStarted()
    }

    fun skipPrevious() {
        val exo = player ?: return
        if (exo.currentPosition > 3500L) {
            exo.seekTo(0L)
        } else if (exo.hasPreviousMediaItem()) {
            exo.seekToPreviousMediaItem()
            exo.play()
        } else {
            exo.seekTo(0L)
        }
        if (exo.isPlaying || exo.playWhenReady) {
            ensureForegroundServiceStarted()
        }
    }

    fun seekTo(positionMs: Long) {
        val exo = player ?: return
        val clamped = positionMs.coerceIn(0L, _uiState.value.durationMs.coerceAtLeast(0L))
        exo.seekTo(clamped)
        _uiState.update { it.copy(positionMs = clamped) }
    }

    fun toggleShuffle(): Boolean {
        val exo = player ?: return _uiState.value.shuffleEnabled
        val next = !exo.shuffleModeEnabled
        exo.shuffleModeEnabled = next
        pendingShuffle = next
        _uiState.update { it.copy(shuffleEnabled = next) }
        return next
    }

    fun cycleRepeatMode(): Int {
        val exo = player ?: return _uiState.value.repeatMode
        val next = when (exo.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        exo.repeatMode = next
        pendingRepeatMode = next
        _uiState.update { it.copy(repeatMode = next) }
        return next
    }

    fun clearError() {
        _uiState.update { it.copy(playbackError = null) }
    }

    fun refreshFavoriteFlag(favoriteUris: Set<String>) {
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

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                val exo = player
                if (exo != null && exo.isPlaying) {
                    val pos = exo.currentPosition.coerceAtLeast(0L)
                    val dur = exo.duration.takeIf { it > 0L } ?: _uiState.value.durationMs
                    _uiState.update { it.copy(positionMs = pos, durationMs = dur) }
                }
                delay(250L)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    fun release() {
        stopTicker()
        if (isBound) {
            runCatching { context.unbindService(serviceConnection) }
            isBound = false
        }
        player = null
        serviceBinder = null
    }

    private fun AudioTrack.toMediaItem(): MediaItem {
        val resolvedArt = AlbumArtCache.getCachedFileUri(context, contentUri) ?: albumArtUri
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .apply {
                resolvedArt?.let { setArtworkUri(Uri.parse(it)) }
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(contentUri)
            .setUri(Uri.parse(contentUri))
            .setMediaMetadata(metadata)
            .build()
    }
}
