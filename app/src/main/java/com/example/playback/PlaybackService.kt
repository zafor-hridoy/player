package com.example.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.MediaStyleNotificationHelper
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.R
import com.example.data.media.ArtworkPaletteCache
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    companion object {
        private const val OLD_CHANNEL_ID = "pulsewave_playback"
        private const val CHANNEL_ID = "pulsewave_playback_v3"
        private const val NOTIFICATION_ID = 1001
        private const val PAUSED_DISMISSIBLE_DELAY_MS = 10L * 60L * 1000L // 10 minutes

        const val EXTRA_OPEN_NOW_PLAYING = "com.example.playback.EXTRA_OPEN_NOW_PLAYING"
        const val ACTION_NOTIFICATION_DISMISSED = "com.example.playback.ACTION_NOTIFICATION_DISMISSED"
        const val CMD_TOGGLE_FAVORITE = "com.example.playback.CMD_TOGGLE_FAVORITE"
        const val CMD_CLOSE_PLAYER = "com.example.playback.CMD_CLOSE_PLAYER"
    }

    inner class PlaybackBinder : Binder() {
        fun getPlayer(): ExoPlayer = exoPlayer

        fun setFavoriteCallback(callback: ((trackUri: String) -> Unit)?) {
            onFavoriteToggleRequested = callback
        }

        fun updateFavoriteState(favoriteUris: Set<String>) {
            this@PlaybackService.favoriteUris = favoriteUris
            refreshCustomLayoutAndNotification()
        }

        fun notifySessionChanged() {
            loadArtworkAndRefresh()
        }

        fun stopPlaybackAndNotification() {
            stopAndDismissSelf()
        }
    }

    private val binder = PlaybackBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var exoPlayer: ExoPlayer
    private lateinit var sessionPlayer: ForwardingPlayer
    private var mediaSession: MediaSession? = null

    private var artworkLoadJob: Job? = null
    private var pauseDismissTimerJob: Job? = null
    private var lastArtKey: String? = null
    private var cachedArtworkBitmap: Bitmap? = null
    private var cachedArtworkBytes: ByteArray? = null
    private var favoriteUris: Set<String> = emptySet()
    private var onFavoriteToggleRequested: ((trackUri: String) -> Unit)? = null
    private var isPausedDismissible: Boolean = false
    private var latestNotificationCallback: MediaNotification.Provider.Callback? = null

    private val toggleFavoriteCommand = SessionCommand(CMD_TOGGLE_FAVORITE, Bundle.EMPTY)
    private val closePlayerCommand = SessionCommand(CMD_CLOSE_PLAYER, Bundle.EMPTY)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_NEVER)
            .build()

        // Bit-clean 16-bit PCM pipeline with gapless transitions and automatic audio focus + noisy handling
        val pcmBufferProvider = DefaultAudioTrackBufferSizeProvider.Builder()
            .setMinPcmBufferDurationUs(500_000)
            .setMaxPcmBufferDurationUs(1_000_000)
            .setPcmBufferMultiplicationFactor(4)
            .build()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 500, 1_000)
            .build()

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(false)
                    .setAudioTrackBufferSizeProvider(pcmBufferProvider)
                    .setAudioProcessors(emptyArray())
                    .build()
            }
        }
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableAudioOutputPlaybackParameters(false)

        exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .apply {
                volume = 1.0f
                skipSilenceEnabled = false
                setPlaybackParameters(PlaybackParameters.DEFAULT)
            }

        AudioEffectManager.attachToSession(exoPlayer.audioSessionId)

        // Wrap ExoPlayer to supply crisp 512x512 artwork bytes to MediaSession / Lock Screen without touching audio
        sessionPlayer = object : ForwardingPlayer(exoPlayer) {
            override fun getMediaMetadata(): MediaMetadata {
                val base = super.getMediaMetadata()
                val artBytes = cachedArtworkBytes ?: return base
                return base.buildUpon()
                    .setArtworkData(artBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                    .build()
            }
        }

        val sessionCallback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                    .buildUpon()
                    .add(toggleFavoriteCommand)
                    .add(closePlayerCommand)
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(sessionCommands)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                when (customCommand.customAction) {
                    CMD_TOGGLE_FAVORITE -> {
                        val currentUri = exoPlayer.currentMediaItem?.mediaId
                        if (!currentUri.isNullOrBlank()) {
                            onFavoriteToggleRequested?.invoke(currentUri)
                        }
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    CMD_CLOSE_PLAYER -> {
                        stopAndDismissSelf()
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }
        }

        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setId("PulseWaveSession")
            .setSessionActivity(createOpenNowPlayingIntent())
            .setCallback(sessionCallback)
            .setCustomLayout(buildCustomLayoutButtons())
            .build()

        setMediaNotificationProvider(PulseMediaNotificationProvider())

        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                AudioEffectManager.attachToSession(audioSessionId)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    isPausedDismissible = false
                    pauseDismissTimerJob?.cancel()
                    pauseDismissTimerJob = null
                } else if (exoPlayer.mediaItemCount > 0) {
                    schedulePausedDismissibleTimer()
                }
                refreshCustomLayoutAndNotification()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                exoPlayer.volume = 1.0f
                exoPlayer.skipSilenceEnabled = false
                exoPlayer.setPlaybackParameters(PlaybackParameters.DEFAULT)
                loadArtworkAndRefresh()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                refreshCustomLayoutAndNotification()
            }
        })
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onBind(intent: Intent?): IBinder? {
        if (intent?.action == SERVICE_INTERFACE) {
            return super.onBind(intent)
        }
        return binder
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_NOTIFICATION_DISMISSED) {
            stopAndDismissSelf()
            return START_NOT_STICKY
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        pauseDismissTimerJob?.cancel()
        artworkLoadJob?.cancel()
        serviceScope.cancel()
        AudioEffectManager.release()
        mediaSession?.run {
            release()
            mediaSession = null
        }
        exoPlayer.release()
        super.onDestroy()
    }

    private fun isCurrentTrackFavorite(): Boolean {
        val uri = exoPlayer.currentMediaItem?.mediaId ?: return false
        return uri in favoriteUris
    }

    private fun buildCustomLayoutButtons(): ImmutableList<CommandButton> {
        val fav = isCurrentTrackFavorite()
        val favButton = CommandButton.Builder(
            if (fav) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED
        )
            .setDisplayName(if (fav) "Remove favorite" else "Favorite")
            .setCustomIconResId(
                if (fav) R.drawable.ic_notif_heart_filled else R.drawable.ic_notif_heart_outline
            )
            .setSessionCommand(toggleFavoriteCommand)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val closeButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setDisplayName("Close")
            .setCustomIconResId(R.drawable.ic_notif_close)
            .setSessionCommand(closePlayerCommand)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        return ImmutableList.of(favButton, closeButton)
    }

    private fun schedulePausedDismissibleTimer() {
        pauseDismissTimerJob?.cancel()
        pauseDismissTimerJob = serviceScope.launch {
            delay(PAUSED_DISMISSIBLE_DELAY_MS)
            if (!exoPlayer.isPlaying) {
                isPausedDismissible = true
                runCatching {
                    ServiceCompat.stopForeground(this@PlaybackService, ServiceCompat.STOP_FOREGROUND_DETACH)
                }
                refreshCustomLayoutAndNotification()
            }
        }
    }

    private fun stopAndDismissSelf() {
        pauseDismissTimerJob?.cancel()
        exoPlayer.pause()
        exoPlayer.stop()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancel(NOTIFICATION_ID)
        }
        stopSelf()
    }

    private fun loadArtworkAndRefresh() {
        val item = exoPlayer.currentMediaItem
        val mediaId = item?.mediaId
        val artUriStr = item?.mediaMetadata?.artworkUri?.toString()
        val title = item?.mediaMetadata?.title?.toString()?.ifBlank { "PulseWave" } ?: "PulseWave"

        if (mediaId == null) {
            cachedArtworkBitmap = null
            cachedArtworkBytes = null
            lastArtKey = null
            refreshCustomLayoutAndNotification()
            return
        }

        if (mediaId != lastArtKey) {
            lastArtKey = mediaId
            // Show generated gradient cover immediately while high-res cover decodes off main thread
            val placeholder = ArtworkPaletteCache.renderGeneratedCoverBitmap(this, title, 512)
            cachedArtworkBitmap = placeholder
            cachedArtworkBytes = bitmapToJpegBytes(placeholder)
            refreshCustomLayoutAndNotification()

            artworkLoadJob?.cancel()
            artworkLoadJob = serviceScope.launch {
                val bmp = ArtworkPaletteCache.loadNotificationArtworkBitmap(
                    context = this@PlaybackService,
                    trackUri = mediaId,
                    fallbackArtUri = artUriStr,
                    title = title
                )
                if (lastArtKey == mediaId) {
                    cachedArtworkBitmap = bmp
                    cachedArtworkBytes = bitmapToJpegBytes(bmp)
                    refreshCustomLayoutAndNotification()
                }
            }
        } else {
            refreshCustomLayoutAndNotification()
        }
    }

    private fun refreshCustomLayoutAndNotification() {
        val session = mediaSession ?: return
        session.setCustomLayout(buildCustomLayoutButtons())
        if (exoPlayer.currentMediaItem != null) {
            val notification = buildNotificationObject(session)
            latestNotificationCallback?.onNotificationChanged(MediaNotification(NOTIFICATION_ID, notification))
            runCatching {
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun bitmapToJpegBytes(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
        return out.toByteArray()
    }

    private fun createOpenNowPlayingIntent(): PendingIntent {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_NOW_PLAYING, true)
        }
        return PendingIntent.getActivity(
            this,
            100,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun createDismissPendingIntent(): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).apply {
            action = ACTION_NOTIFICATION_DISMISSED
        }
        return PendingIntent.getService(
            this,
            101,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun buildNotificationObject(
        session: MediaSession,
        actionFactory: MediaNotification.ActionFactory? = null
    ): Notification {
        val item = exoPlayer.currentMediaItem
        val title = item?.mediaMetadata?.title?.toString()?.ifBlank { "PulseWave" } ?: "PulseWave"
        val artist = item?.mediaMetadata?.artist?.toString()?.ifBlank { "Unknown artist" } ?: "Unknown artist"
        val isPlaying = exoPlayer.isPlaying
        val isFav = isCurrentTrackFavorite()
        val largeIcon = cachedArtworkBitmap ?: ArtworkPaletteCache.renderGeneratedCoverBitmap(this, title, 512)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pulse_wave_status)
            .setLargeIcon(largeIcon)
            .setContentTitle(title)
            .setContentText(artist)
            .setContentIntent(createOpenNowPlayingIntent())
            .setDeleteIntent(createDismissPendingIntent())
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(isPlaying || !isPausedDismissible)
            .setStyle(
                MediaStyleNotificationHelper.MediaStyle(session)
                    .setShowActionsInCompactView(0, 1, 2)
            )

        // Android 13+ auto-colors notification card from artwork; older versions use accent
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            builder.setColor(0xFF8B7CFF.toInt())
        }

        if (actionFactory != null) {
            // Actions in order: Previous, Play/Pause, Next, Favorite, Close
            builder.addAction(
                actionFactory.createMediaAction(
                    session,
                    IconCompat.createWithResource(this, android.R.drawable.ic_media_previous),
                    "Previous",
                    Player.COMMAND_SEEK_TO_PREVIOUS
                )
            )
            builder.addAction(
                actionFactory.createMediaAction(
                    session,
                    IconCompat.createWithResource(
                        this,
                        if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                    ),
                    if (isPlaying) "Pause" else "Play",
                    Player.COMMAND_PLAY_PAUSE
                )
            )
            builder.addAction(
                actionFactory.createMediaAction(
                    session,
                    IconCompat.createWithResource(this, android.R.drawable.ic_media_next),
                    "Next",
                    Player.COMMAND_SEEK_TO_NEXT
                )
            )
            builder.addAction(
                actionFactory.createCustomAction(
                    session,
                    IconCompat.createWithResource(
                        this,
                        if (isFav) R.drawable.ic_notif_heart_filled else R.drawable.ic_notif_heart_outline
                    ),
                    if (isFav) "Remove favorite" else "Favorite",
                    CMD_TOGGLE_FAVORITE,
                    Bundle.EMPTY
                )
            )
            builder.addAction(
                actionFactory.createCustomAction(
                    session,
                    IconCompat.createWithResource(this, R.drawable.ic_notif_close),
                    "Close",
                    CMD_CLOSE_PLAYER,
                    Bundle.EMPTY
                )
            )
        }

        return builder.build()
    }

    private inner class PulseMediaNotificationProvider : MediaNotification.Provider {
        override fun getNotificationChannelInfo(): MediaNotification.Provider.NotificationChannelInfo {
            return MediaNotification.Provider.NotificationChannelInfo(CHANNEL_ID, "Music Playback")
        }

        override fun createNotification(
            mediaSession: MediaSession,
            customLayout: ImmutableList<CommandButton>,
            actionFactory: MediaNotification.ActionFactory,
            onNotificationChangedCallback: MediaNotification.Provider.Callback
        ): MediaNotification {
            latestNotificationCallback = onNotificationChangedCallback
            val notification = buildNotificationObject(mediaSession, actionFactory)
            return MediaNotification(NOTIFICATION_ID, notification)
        }

        override fun handleCustomCommand(
            session: MediaSession,
            action: String,
            extras: Bundle
        ): Boolean {
            return when (action) {
                CMD_TOGGLE_FAVORITE -> {
                    val uri = exoPlayer.currentMediaItem?.mediaId
                    if (!uri.isNullOrBlank()) {
                        onFavoriteToggleRequested?.invoke(uri)
                    }
                    true
                }
                CMD_CLOSE_PLAYER -> {
                    stopAndDismissSelf()
                    true
                }
                else -> false
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            runCatching { nm.deleteNotificationChannel(OLD_CHANNEL_ID) }
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Music Playback",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Lock screen and notification playback controls"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }
    }
}
