package com.example.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.app.ServiceCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import com.example.MainActivity
import com.example.R
import com.example.data.media.AlbumArtCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PlaybackService : Service() {

    companion object {
        private const val OLD_CHANNEL_ID = "pulsewave_playback"
        private const val CHANNEL_ID = "pulsewave_playback_v2"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_PLAY_PAUSE = "com.example.playback.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.example.playback.ACTION_NEXT"
        const val ACTION_PREV = "com.example.playback.ACTION_PREV"
        const val ACTION_STOP = "com.example.playback.ACTION_STOP"
    }

    inner class PlaybackBinder : Binder() {
        fun getPlayer(): ExoPlayer = exoPlayer
        fun promoteToForeground() {
            updateNotificationAndSession(forceForeground = true)
        }
    }

    private val binder = PlaybackBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var exoPlayer: ExoPlayer
    private lateinit var platformSession: MediaSession
    private var artworkLoadJob: Job? = null
    private var sessionTickerJob: Job? = null
    private var lastArtKey: String? = null
    private var cachedNotificationArt: Bitmap? = null
    private var isForegroundStarted = false

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_NEVER)
            .build()

        // Use stock DefaultRenderersFactory with 32-bit float PCM output enabled and
        // AudioTrack playback-params disabled so vocals stay untouched by resampling/stretching.
        val renderersFactory = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableAudioFloatOutput(true)
            .setEnableAudioOutputPlaybackParameters(false)

        exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .apply {
                // Keep ~2 dB headroom below 0 dBFS so hot tracks never clip or pump emulator audio
                volume = 0.80f
                skipSilenceEnabled = false
                setPlaybackParameters(PlaybackParameters(1.0f, 1.0f))
            }

        AudioEffectManager.attachToSession(exoPlayer.audioSessionId)

        platformSession = MediaSession(this, "PulseWaveSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    if (exoPlayer.playbackState == Player.STATE_IDLE && exoPlayer.mediaItemCount > 0) {
                        exoPlayer.prepare()
                    }
                    exoPlayer.play()
                    updateNotificationAndSession(forceForeground = true)
                }

                override fun onPause() {
                    exoPlayer.pause()
                    updateNotificationAndSession(forceForeground = false)
                }

                override fun onSkipToNext() {
                    skipToNextInternal()
                }

                override fun onSkipToPrevious() {
                    skipToPrevInternal()
                }

                override fun onSeekTo(pos: Long) {
                    exoPlayer.seekTo(pos.coerceAtLeast(0L))
                    syncPlaybackStateOnly()
                }

                override fun onStop() {
                    exoPlayer.pause()
                    stopForegroundAndCancelNotification()
                }

                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    val keyEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    } ?: return super.onMediaButtonEvent(mediaButtonIntent)

                    if (keyEvent.action == KeyEvent.ACTION_DOWN && keyEvent.repeatCount == 0) {
                        when (keyEvent.keyCode) {
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                            KeyEvent.KEYCODE_HEADSETHOOK -> {
                                if (exoPlayer.isPlaying) onPause() else onPlay()
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                                onPlay()
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                                onPause()
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                                onSkipToNext()
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                                onSkipToPrevious()
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_STOP -> {
                                onStop()
                                return true
                            }
                        }
                    }
                    return super.onMediaButtonEvent(mediaButtonIntent)
                }
            })
            isActive = true
        }

        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                AudioEffectManager.attachToSession(audioSessionId)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) startSessionTicker() else stopSessionTicker()
                updateNotificationAndSession(forceForeground = isPlaying)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                exoPlayer.setPlaybackParameters(PlaybackParameters(1.0f, 1.0f))
                loadArtworkAndRefresh()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                updateNotificationAndSession(
                    forceForeground = exoPlayer.playWhenReady && playbackState != Player.STATE_IDLE
                )
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                syncPlaybackStateOnly()
            }
        })
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> {
                if (exoPlayer.isPlaying) {
                    exoPlayer.pause()
                    updateNotificationAndSession(forceForeground = false)
                } else {
                    if (exoPlayer.playbackState == Player.STATE_IDLE && exoPlayer.mediaItemCount > 0) {
                        exoPlayer.prepare()
                    }
                    exoPlayer.play()
                    updateNotificationAndSession(forceForeground = true)
                }
            }
            ACTION_NEXT -> skipToNextInternal()
            ACTION_PREV -> skipToPrevInternal()
            ACTION_STOP -> {
                exoPlayer.pause()
                stopForegroundAndCancelNotification()
                stopSelf()
            }
            else -> {
                if (exoPlayer.mediaItemCount > 0) {
                    updateNotificationAndSession(forceForeground = true)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!exoPlayer.playWhenReady || exoPlayer.mediaItemCount == 0) {
            stopForegroundAndCancelNotification()
            stopSelf()
        }
    }

    override fun onDestroy() {
        stopSessionTicker()
        artworkLoadJob?.cancel()
        serviceScope.cancel()
        AudioEffectManager.release()
        platformSession.isActive = false
        platformSession.release()
        exoPlayer.release()
        super.onDestroy()
    }

    private fun skipToNextInternal() {
        if (exoPlayer.hasNextMediaItem()) {
            exoPlayer.seekToNextMediaItem()
            exoPlayer.play()
        } else if (exoPlayer.mediaItemCount > 0) {
            exoPlayer.seekToDefaultPosition(0)
            exoPlayer.play()
        }
        updateNotificationAndSession(forceForeground = true)
    }

    private fun skipToPrevInternal() {
        if (exoPlayer.currentPosition > 3500L) {
            exoPlayer.seekTo(0L)
        } else if (exoPlayer.hasPreviousMediaItem()) {
            exoPlayer.seekToPreviousMediaItem()
            exoPlayer.play()
        } else {
            exoPlayer.seekTo(0L)
        }
        updateNotificationAndSession(forceForeground = exoPlayer.isPlaying || exoPlayer.playWhenReady)
    }

    private fun startSessionTicker() {
        if (sessionTickerJob?.isActive == true) return
        sessionTickerJob = serviceScope.launch {
            while (isActive) {
                if (exoPlayer.isPlaying) {
                    syncPlaybackStateOnly()
                }
                delay(1000L)
            }
        }
    }

    private fun stopSessionTicker() {
        sessionTickerJob?.cancel()
        sessionTickerJob = null
    }

    private fun loadArtworkAndRefresh() {
        val currentItem = exoPlayer.currentMediaItem
        val mediaId = currentItem?.mediaId
        val artUriStr = currentItem?.mediaMetadata?.artworkUri?.toString()
        if (mediaId == null) {
            cachedNotificationArt = null
            lastArtKey = null
            updateNotificationAndSession(forceForeground = exoPlayer.isPlaying)
            return
        }
        if (mediaId != lastArtKey) {
            lastArtKey = mediaId
            cachedNotificationArt = null
            artworkLoadJob?.cancel()
            artworkLoadJob = serviceScope.launch(Dispatchers.IO) {
                val resolved = AlbumArtCache.resolveCoverForTrack(this@PlaybackService, mediaId, artUriStr)
                val bitmap = resolved?.let { uriStr -> decodeScaledArtwork(Uri.parse(uriStr)) }
                if (lastArtKey == mediaId) {
                    cachedNotificationArt = bitmap
                    launch(Dispatchers.Main) {
                        updateNotificationAndSession(forceForeground = exoPlayer.isPlaying || isForegroundStarted)
                    }
                }
            }
        }
        updateNotificationAndSession(forceForeground = exoPlayer.isPlaying || isForegroundStarted)
    }

    private fun decodeScaledArtwork(uri: Uri): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (maxDim / sampleSize > 384) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
        }.getOrNull()
    }

    private fun syncPlaybackStateOnly() {
        val pbState = when {
            exoPlayer.isPlaying -> PlaybackState.STATE_PLAYING
            exoPlayer.playbackState == Player.STATE_BUFFERING -> PlaybackState.STATE_BUFFERING
            exoPlayer.playbackState == Player.STATE_IDLE -> PlaybackState.STATE_STOPPED
            else -> PlaybackState.STATE_PAUSED
        }
        val speed = if (exoPlayer.isPlaying) 1.0f else 0f
        val stateBuilder = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or
                    PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or
                    PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackState.ACTION_SEEK_TO or
                    PlaybackState.ACTION_STOP
            )
            .setState(pbState, exoPlayer.currentPosition.coerceAtLeast(0L), speed)
        platformSession.setPlaybackState(stateBuilder.build())
    }

    private fun updateNotificationAndSession(forceForeground: Boolean) {
        val item = exoPlayer.currentMediaItem
        if (item == null) {
            if (isForegroundStarted) {
                stopForegroundAndCancelNotification()
            }
            return
        }

        val title = item.mediaMetadata.title?.toString()?.ifBlank { "PulseWave" } ?: "PulseWave"
        val artist = item.mediaMetadata.artist?.toString()?.ifBlank { "Unknown Artist" } ?: "Unknown Artist"
        val album = item.mediaMetadata.albumTitle?.toString() ?: ""
        val duration = exoPlayer.duration.takeIf { it > 0L } ?: 0L

        val metaBuilder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, album)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, duration)
        cachedNotificationArt?.let { bmp ->
            metaBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, bmp)
            metaBuilder.putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, bmp)
        }
        platformSession.setMetadata(metaBuilder.build())
        syncPlaybackStateOnly()

        val notification = buildMediaNotification(title, artist)
        if (forceForeground || exoPlayer.isPlaying) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                isForegroundStarted = true
            }
        } else if (isForegroundStarted) {
            runCatching {
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, notification)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun buildMediaNotification(title: String, artist: String): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val prevPending = serviceActionPendingIntent(1, ACTION_PREV)
        val playPausePending = serviceActionPendingIntent(2, ACTION_PLAY_PAUSE)
        val nextPending = serviceActionPendingIntent(3, ACTION_NEXT)
        val stopPending = serviceActionPendingIntent(4, ACTION_STOP)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }

        val largeIcon = cachedNotificationArt
            ?: BitmapFactory.decodeResource(resources, R.drawable.img_default_album_art)

        val playPauseIcon = if (exoPlayer.isPlaying) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val playPauseTitle = if (exoPlayer.isPlaying) "Pause" else "Play"

        return builder
            .setSmallIcon(R.drawable.ic_music_note)
            .setLargeIcon(largeIcon)
            .setContentTitle(title)
            .setContentText(artist)
            .setContentIntent(contentPending)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(exoPlayer.isPlaying)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_previous,
                    "Previous",
                    prevPending
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    playPauseIcon,
                    playPauseTitle,
                    playPausePending
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_next,
                    "Next",
                    nextPending
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    "Close",
                    stopPending
                ).build()
            )
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(platformSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun serviceActionPendingIntent(requestCode: Int, action: String): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).setAction(action)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else {
            PendingIntent.getService(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
    }

    private fun stopForegroundAndCancelNotification() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        isForegroundStarted = false
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            runCatching { nm.deleteNotificationChannel(OLD_CHANNEL_ID) }
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Music Playback",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Lock screen and notification bar playback controls"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }
    }
}
