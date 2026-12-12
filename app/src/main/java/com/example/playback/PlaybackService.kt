package com.example.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.core.app.ServiceCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import com.example.data.local.FavoriteTrackEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.PulseWaveDatabase
import com.example.data.media.NowPlayingArtworkProcessor
import com.example.data.media.ReplayGainReader
import com.example.data.media.TrackAnalysisCoordinator
import com.example.data.model.canonicalTrackUri
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
import com.example.ui.theme.AppThemeMode
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.IdentityHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    companion object {
        private const val OLD_CHANNEL_ID = "pulsewave_playback"
        private const val CHANNEL_ID = "pulsewave_playback_v3"
        private const val NOTIFICATION_ID = 1001
        private const val AUDIO_LOG_TAG = "PulseWaveAudio"
        private const val SKIP_LOG_TAG = "PulseWaveSkip"

        const val EXTRA_OPEN_NOW_PLAYING = "com.example.playback.EXTRA_OPEN_NOW_PLAYING"
        const val EXTRA_PLAY_SOURCE = "com.example.playback.EXTRA_PLAY_SOURCE"
        const val EXTRA_FALLBACK_ART_URI = "com.example.playback.EXTRA_FALLBACK_ART_URI"
        const val CMD_TOGGLE_FAVORITE = "com.example.playback.CMD_TOGGLE_FAVORITE"
        const val CMD_STOP_SERVICE = "com.example.playback.CMD_STOP_SERVICE"
        const val CMD_RESEED_SHUFFLE = "com.example.playback.CMD_RESEED_SHUFFLE"
        const val ARG_SEEK_TO_FIRST_SHUFFLED = "seek_to_first_shuffled"
        const val CMD_SET_SHUFFLE_ORDER = "com.example.playback.CMD_SET_SHUFFLE_ORDER"
        const val ARG_SHUFFLE_ORDER_INDICES = "shuffle_order_indices"

        /**
         * Creates the exact extractor factory used by [PlaybackService].
         * Keeps Xing/VBRI seek tables when present and uses [AccurateMp3Extractor]
         * so CBR-without-Xing and headerless VBR MP3s report exact duration and seek accurately.
         */
        internal fun createExtractorsFactory(): ExtractorsFactory =
            AccurateMp3Extractor.wrapFactory(
                DefaultExtractorsFactory()
                    .setConstantBitrateSeekingEnabled(true)
                    .setConstantBitrateSeekingAlwaysEnabled(true)
            )

        /**
         * Creates the exact renderers factory used by [PlaybackService].
         */
        internal fun createRenderersFactory(context: Context): DefaultRenderersFactory =
            object : DefaultRenderersFactory(context) {
                override fun buildAudioSink(
                    context: Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean
                ): AudioSink {
                    return DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioTrackBufferSizeProvider(
                            DefaultAudioTrackBufferSizeProvider.Builder()
                                .setMinPcmBufferDurationUs(500_000)
                                .setMaxPcmBufferDurationUs(1_000_000)
                                .build()
                        )
                        .build()
                }
            }
    }

    private val serviceExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (BuildConfig.DEBUG) {
            Log.w(AUDIO_LOG_TAG, "Unhandled coroutine exception in PlaybackService", throwable)
        } else {
            Log.w(AUDIO_LOG_TAG, "Unhandled coroutine exception: ${throwable.javaClass.simpleName}")
        }
    }
    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + serviceExceptionHandler
    )
    private val backgroundFailedUris = LinkedHashSet<String>()
    private var backgroundErrorBurstCount: Int = 0
    private val musicDao by lazy { PulseWaveDatabase.getInstance(this).musicDao() }
    private val prefsRepo by lazy { PreferencesRepository(this) }

    private lateinit var exoPlayer: ExoPlayer
    private lateinit var extractors: ExtractorsFactory
    private lateinit var audioAttributes: AudioAttributes
    private lateinit var sessionPlayer: PulseSessionPlayer
    private var mediaSession: MediaSession? = null

    private val artworkCoordinator = MediaSessionArtworkCoordinator(serviceScope)
    private val resolvedArtworkUris = object : LruCache<String, Uri>(64) {}
    private var servicePlayerListener: Player.Listener? = null
    private var monitorJob: Job? = null
    private var replayGainJob: Job? = null
    private var crossfadeJob: Job? = null

    private var lastSafetyLoggedMediaKey: String? = null
    private var favoriteUris: Set<String> = emptySet()
    private var isDarkTheme: Boolean = true

    // Listening preferences state
    private var crossfadeSeconds: Int = 0
    private var evenOutVolume: Boolean = false
    private var currentReplayGainScale: Float = 1.0f

    // Play history accumulator (recorded inside PlaybackService even when app is closed / locked)
    private val playHistoryTracker = PlayHistoryTracker()
    private var activePlaySource: String = "library"
    private var lastExternalCommandElapsedMs: Long = 0L
    private var isRestoringPlaybackModes: Boolean = true

    // Crossfade temporary outgoing tail player (only non-null during brief transition window)
    private var outgoingTailPlayer: ExoPlayer? = null
    private var preppedTailTrackUri: String? = null
    private var preppedTailNextIndex: Int = C.INDEX_UNSET
    private var preppedTailStartPosMs: Long = 0L
    private var isCrossfadingNow: Boolean = false
    private var suppressNextCrossfadeAbort: Boolean = false

    // Unexpected position-jump tracking for debug diagnostics
    private var lastUserSeekElapsedMs: Long = 0L
    private var lastMonitoredUri: String? = null
    private var lastMonitoredPosMs: Long = 0L
    private var lastMonitoredTickElapsedMs: Long = 0L

    private val toggleFavoriteCommand = SessionCommand(CMD_TOGGLE_FAVORITE, Bundle.EMPTY)
    private val stopServiceCommand = SessionCommand(CMD_STOP_SERVICE, Bundle.EMPTY)
    private val reseedShuffleCommand = SessionCommand(CMD_RESEED_SHUFFLE, Bundle.EMPTY)
    private val setShuffleOrderCommand = SessionCommand(CMD_SET_SHUFFLE_ORDER, Bundle.EMPTY)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        extractors = createExtractorsFactory()

        audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val renderersFactory = createRenderersFactory(this)

        exoPlayer = ExoPlayer.Builder(this)
            .setRenderersFactory(renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors))
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NONE)
            .build()
            .apply {
                pauseAtEndOfMediaItems = false
                setPlaybackParameters(PlaybackParameters.DEFAULT)
                volume = 1f
            }

        AudioEffectManager.attachToSession(exoPlayer.audioSessionId)

        sessionPlayer = PulseSessionPlayer(exoPlayer)

        val sessionCallback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val baseResult = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                val commandsBuilder = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                    .buildUpon()
                    .add(toggleFavoriteCommand)
                if (controller.packageName == packageName || controller.isTrusted) {
                    commandsBuilder.add(stopServiceCommand)
                    commandsBuilder.add(reseedShuffleCommand)
                    commandsBuilder.add(setShuffleOrderCommand)
                }
                return baseResult
                    .setAvailableSessionCommands(commandsBuilder.build())
                    .build()
            }

            override fun onPlayerCommandRequest(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                playerCommand: Int
            ): Int {
                if (controller.packageName != packageName) {
                    lastExternalCommandElapsedMs = SystemClock.elapsedRealtime()
                    activePlaySource = "notification"
                }
                return super.onPlayerCommandRequest(session, controller, playerCommand)
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                when (customCommand.customAction) {
                    CMD_TOGGLE_FAVORITE -> {
                        val currentUri = exoPlayer.currentMediaItem?.mediaId?.let(::canonicalTrackUri)
                        if (!currentUri.isNullOrBlank()) {
                            toggleFavoriteInDb(currentUri)
                        }
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    CMD_STOP_SERVICE -> {
                        stopAndDismissSelf()
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    CMD_RESEED_SHUFFLE -> {
                        val count = exoPlayer.mediaItemCount
                        if (count > 0) {
                            exoPlayer.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(count, System.nanoTime()))
                            val seekToFirst = args.getBoolean(ARG_SEEK_TO_FIRST_SHUFFLED, false)
                            if (seekToFirst) {
                                lastUserSeekElapsedMs = SystemClock.elapsedRealtime()
                                val firstIdx = exoPlayer.currentTimeline.getFirstWindowIndex(true)
                                if (firstIdx != C.INDEX_UNSET && firstIdx in 0 until count) {
                                    exoPlayer.seekToDefaultPosition(firstIdx)
                                }
                                exoPlayer.prepare()
                                exoPlayer.play()
                            }
                        }
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    CMD_SET_SHUFFLE_ORDER -> {
                        val indices = args.getIntArray(ARG_SHUFFLE_ORDER_INDICES)
                        val count = exoPlayer.mediaItemCount
                        if (indices != null && indices.size == count && count > 0) {
                            exoPlayer.setShuffleOrder(ExplicitShuffleOrder(indices))
                        }
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }
        }

        mediaSession = MediaSession.Builder(wrapForSafeCarConnectionLookup(), sessionPlayer)
            .setId("PulseWaveSession")
            .setBitmapLoader(DataSourceBitmapLoader.Builder(this).build())
            .setSessionActivity(createOpenNowPlayingIntent())
            .setCallback(sessionCallback)
            .setMediaButtonPreferences(buildFavoriteButtonPreferences())
            .build()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setChannelName(R.string.notification_channel_playback)
            .setNotificationId(NOTIFICATION_ID)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_stat_encorde)
            }
        setMediaNotificationProvider(notificationProvider)

        serviceScope.launch {
            musicDao.observeFavoriteUris().collect { uris ->
                favoriteUris = uris.mapTo(HashSet(uris.size)) { canonicalTrackUri(it) }
                refreshFavoriteButton()
            }
        }

        serviceScope.launch {
            prefsRepo.ensureCleanDspMigration()
            val initialPrefs = prefsRepo.preferencesFlow.first()
            isRestoringPlaybackModes = true
            exoPlayer.shuffleModeEnabled = initialPrefs.shuffleEnabled
            exoPlayer.repeatMode = initialPrefs.repeatMode
            isRestoringPlaybackModes = false

            val savedBands = initialPrefs.bandLevelsCsv
                .split(",")
                .mapNotNull { it.trim().toIntOrNull() }
            AudioEffectManager.restoreSavedSettings(
                enabled = initialPrefs.eqEnabled,
                presetName = initialPrefs.activePresetName,
                bandLevels = savedBands,
                bassBoostValue = initialPrefs.bassBoostStrength,
                virtualizerValue = initialPrefs.virtualizerStrength,
                loudnessGainValue = initialPrefs.loudnessGainMb
            )
        }

        serviceScope.launch {
            prefsRepo.preferencesFlow.collect { prefs ->
                isDarkTheme = when (prefs.themeMode) {
                    AppThemeMode.DARK -> true
                    AppThemeMode.LIGHT -> false
                    AppThemeMode.SYSTEM ->
                        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                            Configuration.UI_MODE_NIGHT_YES
                }
                crossfadeSeconds = prefs.crossfadeSeconds
                val oldEven = evenOutVolume
                evenOutVolume = prefs.evenOutVolume
                if (oldEven != evenOutVolume) {
                    refreshCurrentTrackReplayGain()
                }
                if (crossfadeSeconds == 0) {
                    abortCrossfadeAndRestoreVolume()
                }
            }
        }

        val listener = object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                AudioEffectManager.attachToSession(audioSessionId)
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (!isRestoringPlaybackModes) {
                    val repeat = exoPlayer.repeatMode
                    serviceScope.launch(Dispatchers.IO) {
                        prefsRepo.setShuffleAndRepeat(shuffleModeEnabled, repeat)
                    }
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                if (!isRestoringPlaybackModes) {
                    val shuffle = exoPlayer.shuffleModeEnabled
                    serviceScope.launch(Dispatchers.IO) {
                        prefsRepo.setShuffleAndRepeat(shuffle, repeatMode)
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                exoPlayer.setWakeMode(if (isPlaying) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NONE)
                if (isPlaying) {
                    backgroundFailedUris.clear()
                    backgroundErrorBurstCount = 0
                    runAudioSafetyNet(forceLogForNewTrack = false)
                    startPlaybackMonitor()
                } else {
                    stopPlaybackMonitor()
                    abortCrossfadeAndRestoreVolume()
                }
                triggerNotificationUpdate()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (suppressNextCrossfadeAbort) {
                    suppressNextCrossfadeAbort = false
                } else {
                    abortCrossfadeAndRestoreVolume()
                }
                artworkCoordinator.onTransition()
                val mediaId = mediaItem?.mediaId?.let(::canonicalTrackUri)
                TrackAnalysisCoordinator.onTrackStarted(mediaId)
                lastMonitoredUri = mediaId
                lastMonitoredPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                lastMonitoredTickElapsedMs = SystemClock.elapsedRealtime()
                val usedExternalRecently =
                    (SystemClock.elapsedRealtime() - lastExternalCommandElapsedMs) <= 2_500L
                val itemSource = mediaItem?.mediaMetadata?.extras?.getString(EXTRA_PLAY_SOURCE)
                activePlaySource = if (usedExternalRecently) {
                    "notification"
                } else {
                    itemSource?.ifBlank { null } ?: activePlaySource.ifBlank { "library" }
                }
                resetPlayHistoryForMedia(mediaId)
                lastSafetyLoggedMediaKey = null
                refreshCurrentTrackReplayGain()
                runAudioSafetyNet(forceLogForNewTrack = true)
                refreshFavoriteButton()
                scheduleArtworkForItem(mediaItem)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                val oldUri = oldPosition.mediaItem?.mediaId?.let(::canonicalTrackUri)
                val newUri = newPosition.mediaItem?.mediaId?.let(::canonicalTrackUri)
                if (oldUri != null &&
                    oldUri == newUri &&
                    reason != Player.DISCONTINUITY_REASON_SEEK
                ) {
                    val jumpMs = abs(newPosition.positionMs - oldPosition.positionMs)
                    val sinceUserSeekMs = SystemClock.elapsedRealtime() - lastUserSeekElapsedMs
                    if (jumpMs > 1500L && sinceUserSeekMs > 1200L) {
                        AppDiagnosticsLog.log(
                            DiagCategory.SEEK,
                            "service unexpected jump reason=$reason old=${oldPosition.positionMs}ms new=${newPosition.positionMs}ms"
                        )
                        if (BuildConfig.DEBUG) {
                            Log.w(
                                SKIP_LOG_TAG,
                                "discontinuity reason=$reason timeMs=${System.currentTimeMillis()} " +
                                    "oldPos=${oldPosition.positionMs} newPos=${newPosition.positionMs} track=$newUri",
                                Throwable("PulseWaveSkip stack")
                            )
                        }
                    }
                }
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION ||
                    reason == Player.DISCONTINUITY_REASON_SEEK ||
                    reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
                ) {
                    playHistoryTracker.onPositionDiscontinuity(
                        oldTrackUri = oldUri,
                        newTrackUri = newUri,
                        isAutoTransition = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION,
                        isSeek = reason == Player.DISCONTINUITY_REASON_SEEK ||
                            reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT,
                        newPositionMs = newPosition.positionMs.coerceAtLeast(0L)
                    )
                }
                lastMonitoredUri = newUri
                lastMonitoredPosMs = newPosition.positionMs.coerceAtLeast(0L)
                lastMonitoredTickElapsedMs = SystemClock.elapsedRealtime()
            }

            override fun onMetadata(metadata: Metadata) {
                val trackUri = exoPlayer.currentMediaItem?.mediaId?.let(::canonicalTrackUri) ?: return
                for (i in 0 until metadata.length()) {
                    when (val entry = metadata.get(i)) {
                        is TextInformationFrame -> {
                            if (entry.id.equals("TXXX", ignoreCase = true) &&
                                entry.description.equals("replaygain_track_gain", ignoreCase = true)
                            ) {
                                ReplayGainReader.parseDbValue(entry.values.firstOrNull().orEmpty())?.let { db ->
                                    ReplayGainReader.cacheParsedGainDb(trackUri, db)
                                    currentReplayGainScale = ReplayGainReader.dbToSafeScale(db)
                                    if (!isCrossfadingNow) {
                                        applySteadyTargetVolume()
                                    }
                                }
                            }
                        }
                        is VorbisComment -> {
                            if (entry.key.equals("REPLAYGAIN_TRACK_GAIN", ignoreCase = true)) {
                                ReplayGainReader.parseDbValue(entry.value)?.let { db ->
                                    ReplayGainReader.cacheParsedGainDb(trackUri, db)
                                    currentReplayGainScale = ReplayGainReader.dbToSafeScale(db)
                                    if (!isCrossfadingNow) {
                                        applySteadyTargetVolume()
                                    }
                                }
                            }
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    if (exoPlayer.playWhenReady && exoPlayer.playerError == null) {
                        backgroundFailedUris.clear()
                        backgroundErrorBurstCount = 0
                        runAudioSafetyNet(forceLogForNewTrack = false)
                    }
                    sessionPlayer.notifySessionMetadata()
                }
                triggerNotificationUpdate()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (BuildConfig.DEBUG) {
                    Log.w(AUDIO_LOG_TAG, "Playback error in service: ${error.errorCodeName}", error)
                } else {
                    Log.w(AUDIO_LOG_TAG, "Playback error in service: ${error.errorCodeName}")
                }
                stopPlaybackMonitor()
                abortCrossfadeAndRestoreVolume()
                exoPlayer.setWakeMode(C.WAKE_MODE_NONE)

                // If our own app UI controller is connected, let PlaybackController drive the skip + snackbar.
                // If playing headless (app closed / lock screen), skip safely here without looping.
                val hasUiController = mediaSession?.connectedControllers?.any {
                    it.packageName == packageName
                } == true
                if (!hasUiController) {
                    val count = exoPlayer.mediaItemCount
                    val curIdx = exoPlayer.currentMediaItemIndex
                    val failedId = exoPlayer.currentMediaItem?.mediaId?.let(::canonicalTrackUri) ?: "idx:$curIdx"
                    backgroundFailedUris.add(failedId)
                    backgroundErrorBurstCount++
                    val effectiveRepeat = if (exoPlayer.repeatMode == Player.REPEAT_MODE_ONE) {
                        Player.REPEAT_MODE_OFF
                    } else {
                        exoPlayer.repeatMode
                    }
                    if (count > 1 && backgroundErrorBurstCount < count && backgroundFailedUris.size < count) {
                        val timeline = exoPlayer.currentTimeline
                        var cursor = curIdx
                        var nextPlayable = C.INDEX_UNSET
                        var steps = 0
                        while (steps < count && !timeline.isEmpty && cursor in 0 until count) {
                            val candidate = timeline.getNextWindowIndex(
                                cursor,
                                effectiveRepeat,
                                exoPlayer.shuffleModeEnabled
                            )
                            if (candidate == C.INDEX_UNSET || candidate == curIdx || candidate !in 0 until count) {
                                break
                            }
                            val candidateId = canonicalTrackUri(exoPlayer.getMediaItemAt(candidate).mediaId)
                            if (candidateId !in backgroundFailedUris) {
                                nextPlayable = candidate
                                break
                            }
                            cursor = candidate
                            steps++
                        }
                        if (nextPlayable != C.INDEX_UNSET) {
                            runCatching {
                                exoPlayer.seekToDefaultPosition(nextPlayable)
                                exoPlayer.prepare()
                                exoPlayer.play()
                            }
                        } else {
                            runCatching { exoPlayer.pause() }
                        }
                    } else {
                        runCatching { exoPlayer.pause() }
                    }
                }
                triggerNotificationUpdate()
            }
        }
        servicePlayerListener = listener
        exoPlayer.addListener(listener)
    }

    private fun resetPlayHistoryForMedia(uri: String?) {
        playHistoryTracker.onTrackChanged(uri)
    }

    private fun startPlaybackMonitor() {
        if (monitorJob?.isActive == true) return
        monitorJob = serviceScope.launch {
            var lastTickElapsed = SystemClock.elapsedRealtime()
            lastMonitoredUri = exoPlayer.currentMediaItem?.mediaId?.let(::canonicalTrackUri)
            lastMonitoredPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            lastMonitoredTickElapsedMs = lastTickElapsed

            while (isActive && exoPlayer.isPlaying) {
                val nowElapsed = SystemClock.elapsedRealtime()
                val deltaMs = (nowElapsed - lastTickElapsed).coerceIn(0L, 1200L)
                lastTickElapsed = nowElapsed

                val currentUri = exoPlayer.currentMediaItem?.mediaId?.let(::canonicalTrackUri)
                val currentPos = exoPlayer.currentPosition.coerceAtLeast(0L)

                if (BuildConfig.DEBUG && currentUri != null && currentUri == lastMonitoredUri && lastMonitoredTickElapsedMs > 0L) {
                    val elapsedSinceMonitor = (nowElapsed - lastMonitoredTickElapsedMs).coerceAtLeast(0L)
                    val expectedPos = lastMonitoredPosMs + elapsedSinceMonitor
                    val drift = abs(currentPos - expectedPos)
                    val sinceUserSeek = nowElapsed - lastUserSeekElapsedMs
                    if (drift > 1500L && sinceUserSeek > 1200L) {
                        Log.w(
                            SKIP_LOG_TAG,
                            "monitor_jump timeMs=${System.currentTimeMillis()} oldPos=$lastMonitoredPosMs " +
                                "newPos=$currentPos expectedPos=$expectedPos track=$currentUri",
                            Throwable("PulseWaveSkip stack")
                        )
                    }
                }
                lastMonitoredUri = currentUri
                lastMonitoredPosMs = currentPos
                lastMonitoredTickElapsedMs = nowElapsed

                if (currentUri != null) {
                    val durMs = exoPlayer.duration
                    if (playHistoryTracker.onPlaybackTick(currentUri, deltaMs, durMs)) {
                        val uriToRecord = currentUri
                        val recordedListenedMs = playHistoryTracker.currentAccumulatedMs()
                        val recordedSource = activePlaySource
                        serviceScope.launch(Dispatchers.IO) {
                            musicDao.recordPlay(
                                trackUri = uriToRecord,
                                playedAtMs = System.currentTimeMillis(),
                                listenedMs = recordedListenedMs,
                                source = recordedSource
                            )
                        }
                    }

                    // Crossfade lookahead check
                    maybePrepareOrStartCrossfade(durMs, currentPos)
                }

                delay(250L)
            }
        }
    }

    private fun stopPlaybackMonitor() {
        monitorJob?.cancel()
        monitorJob = null
    }

    private fun refreshCurrentTrackReplayGain() {
        replayGainJob?.cancel()
        val uri = exoPlayer.currentMediaItem?.mediaId?.let(::canonicalTrackUri)
        if (!evenOutVolume || uri.isNullOrBlank()) {
            currentReplayGainScale = 1.0f
            if (!isCrossfadingNow) applySteadyTargetVolume()
            return
        }
        replayGainJob = serviceScope.launch {
            val scale = ReplayGainReader.getVolumeScale(this@PlaybackService, uri)
            if (exoPlayer.currentMediaItem?.mediaId?.let(::canonicalTrackUri) == uri) {
                currentReplayGainScale = scale
                if (!isCrossfadingNow) applySteadyTargetVolume()
            }
        }
    }

    private fun desiredSteadyVolume(): Float =
        if (evenOutVolume) currentReplayGainScale else 1.0f

    private fun applySteadyTargetVolume() {
        val target = desiredSteadyVolume()
        if (exoPlayer.volume != target) {
            exoPlayer.volume = target
        }
    }

    private fun isSameAlbum(albumA: String?, albumB: String?): Boolean {
        val a = albumA?.trim().orEmpty()
        val b = albumB?.trim().orEmpty()
        if (a.isEmpty() || b.isEmpty()) return false
        val placeholders = setOf("Single / Unknown", "Unknown Album", "Imported Audio", "Single")
        if (placeholders.any { it.equals(a, ignoreCase = true) || it.equals(b, ignoreCase = true) }) {
            return false
        }
        return a.equals(b, ignoreCase = true)
    }

    private fun maybePrepareOrStartCrossfade(durationMs: Long, positionMs: Long) {
        val fadeSec = crossfadeSeconds
        if (fadeSec <= 0) {
            releaseOutgoingTailPlayer()
            return
        }
        if (isCrossfadingNow || !exoPlayer.isPlaying || exoPlayer.playbackState != Player.STATE_READY) return
        if (exoPlayer.repeatMode == Player.REPEAT_MODE_ONE) return
        val fadeMs = fadeSec * 1000L
        if (durationMs <= 0L || durationMs == C.TIME_UNSET || durationMs <= fadeMs * 2L || positionMs < 0L) return

        val remainingMs = durationMs - positionMs
        val timeline = exoPlayer.currentTimeline
        if (timeline.isEmpty) return
        val nextIndex = timeline.getNextWindowIndex(
            exoPlayer.currentMediaItemIndex,
            exoPlayer.repeatMode,
            exoPlayer.shuffleModeEnabled
        )
        if (nextIndex == C.INDEX_UNSET || nextIndex !in 0 until exoPlayer.mediaItemCount) return

        val currentItem = exoPlayer.currentMediaItem ?: return
        val nextItem = exoPlayer.getMediaItemAt(nextIndex)
        if (isSameAlbum(
                currentItem.mediaMetadata.albumTitle?.toString(),
                nextItem.mediaMetadata.albumTitle?.toString()
            )
        ) {
            // Skip crossfade on consecutive tracks of the same album -> native gapless transition
            releaseOutgoingTailPlayer()
            return
        }

        // Pre-prepare outgoing tail player ~1200ms before crossfade boundary
        val currentCanonicalId = canonicalTrackUri(currentItem.mediaId)
        val startPosTarget = (durationMs - fadeMs).coerceAtLeast(0L)
        if (remainingMs <= fadeMs + 1400L && remainingMs > fadeMs + 150L) {
            if (outgoingTailPlayer == null || preppedTailTrackUri != currentCanonicalId) {
                releaseOutgoingTailPlayer()
                preppedTailTrackUri = currentCanonicalId
                preppedTailNextIndex = nextIndex
                preppedTailStartPosMs = startPosTarget
                val tail = ExoPlayer.Builder(this)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors))
                    .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
                    .setWakeMode(C.WAKE_MODE_NONE)
                    .build()
                    .apply {
                        setPlaybackParameters(PlaybackParameters.DEFAULT)
                        volume = 0f
                        setMediaItem(currentItem, startPosTarget)
                        prepare()
                        pause()
                    }
                outgoingTailPlayer = tail
            }
        }

        // Trigger equal-power crossfade once inside the crossfade window
        val tail = outgoingTailPlayer
        if (remainingMs <= fadeMs && tail != null && preppedTailTrackUri == currentCanonicalId && preppedTailNextIndex == nextIndex) {
            startCrossfadeOverlap(
                tailPlayer = tail,
                targetNextIndex = nextIndex,
                nextUri = canonicalTrackUri(nextItem.mediaId),
                fadeDurationMs = remainingMs.coerceIn(600L, fadeMs),
                outgoingStartVol = desiredSteadyVolume()
            )
        }
    }

    private fun startCrossfadeOverlap(
        tailPlayer: ExoPlayer,
        targetNextIndex: Int,
        nextUri: String,
        fadeDurationMs: Long,
        outgoingStartVol: Float
    ) {
        isCrossfadingNow = true
        outgoingTailPlayer = null
        preppedTailTrackUri = null
        crossfadeJob?.cancel()

        crossfadeJob = serviceScope.launch {
            val nextGainScale = if (evenOutVolume && nextUri.isNotBlank()) {
                ReplayGainReader.getVolumeScale(this@PlaybackService, nextUri)
            } else {
                1.0f
            }

            // Start outgoing tail seamlessly while immediately transitioning primary session player to next track at 0 volume
            tailPlayer.setPlaybackParameters(PlaybackParameters.DEFAULT)
            tailPlayer.volume = outgoingStartVol
            tailPlayer.play()

            exoPlayer.volume = 0f
            suppressNextCrossfadeAbort = true
            lastUserSeekElapsedMs = SystemClock.elapsedRealtime()
            exoPlayer.seekToDefaultPosition(targetNextIndex)
            exoPlayer.prepare()
            exoPlayer.play()

            val startElapsed = SystemClock.elapsedRealtime()
            try {
                while (isActive && isCrossfadingNow) {
                    val elapsed = SystemClock.elapsedRealtime() - startElapsed
                    val t = (elapsed.toFloat() / fadeDurationMs.toFloat()).coerceIn(0f, 1f)
                    val outCurve = cos(t * (PI / 2.0)).toFloat().coerceIn(0f, 1f)
                    val inCurve = sin(t * (PI / 2.0)).toFloat().coerceIn(0f, 1f)
                    tailPlayer.volume = (outgoingStartVol * outCurve).coerceIn(0f, 1f)
                    exoPlayer.volume = (nextGainScale * inCurve).coerceIn(0f, 1f)
                    if (t >= 1f) break
                    delay(32L)
                }
            } finally {
                runCatching {
                    tailPlayer.stop()
                    tailPlayer.release()
                }
                isCrossfadingNow = false
                if (exoPlayer.volume != desiredSteadyVolume()) {
                    applySteadyTargetVolume()
                }
            }
        }
    }

    private fun releaseOutgoingTailPlayer() {
        preppedTailTrackUri = null
        preppedTailNextIndex = C.INDEX_UNSET
        outgoingTailPlayer?.let { tail ->
            runCatching {
                tail.stop()
                tail.release()
            }
        }
        outgoingTailPlayer = null
    }

    private fun abortCrossfadeAndRestoreVolume() {
        crossfadeJob?.cancel()
        crossfadeJob = null
        isCrossfadingNow = false
        releaseOutgoingTailPlayer()
        applySteadyTargetVolume()
    }

    private fun toggleFavoriteInDb(trackUri: String) {
        val canonical = canonicalTrackUri(trackUri)
        val currentlyFavorite = canonical in favoriteUris
        favoriteUris = if (currentlyFavorite) favoriteUris - canonical else favoriteUris + canonical
        refreshFavoriteButton()
        serviceScope.launch(Dispatchers.IO) {
            if (currentlyFavorite) {
                musicDao.removeFavorite(canonical)
            } else {
                musicDao.addFavorite(FavoriteTrackEntity(trackUri = canonical))
            }
        }
    }

    /**
     * Step 3 Automatic Safety Net:
     * Runs silently whenever playback starts or resumes to guarantee speed == 1.0, pitch == 1.0,
     * steady volume matches ReplayGain target (<= 1.0f, never >0 dB), skipSilence == false,
     * and FX hardware matches the user's saved FX state.
     */
    private fun runAudioSafetyNet(forceLogForNewTrack: Boolean) {
        val params = exoPlayer.playbackParameters
        if (params.speed != 1.0f || params.pitch != 1.0f) {
            exoPlayer.setPlaybackParameters(PlaybackParameters.DEFAULT)
        }
        if (!isCrossfadingNow) {
            applySteadyTargetVolume()
        }
        if (exoPlayer.skipSilenceEnabled) {
            exoPlayer.skipSilenceEnabled = false
        }
        AudioEffectManager.ensureConsistentWithUserSetting()

        if (BuildConfig.DEBUG) {
            val mediaKey = exoPlayer.currentMediaItem?.mediaId ?: return
            if (forceLogForNewTrack || mediaKey != lastSafetyLoggedMediaKey) {
                lastSafetyLoggedMediaKey = mediaKey
                val verifiedParams = exoPlayer.playbackParameters
                val fxState = AudioEffectManager.state.value
                Log.d(
                    AUDIO_LOG_TAG,
                    "song=$mediaKey speed=${verifiedParams.speed} pitch=${verifiedParams.pitch} " +
                        "volume=${exoPlayer.volume} fxEnabled=${fxState.isEnabled} " +
                        "fxPreset=${fxState.activePresetName} bands=${fxState.bandLevelsMb} " +
                        "bass=${fxState.bassBoostStrength} virt=${fxState.virtualizerStrength} " +
                        "loudness=${fxState.loudnessGainMb}"
                )
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopAndDismissSelf()
        } else {
            super.onTaskRemoved(rootIntent)
        }
    }

    override fun onDestroy() {
        stopPlaybackMonitor()
        abortCrossfadeAndRestoreVolume()
        replayGainJob?.cancel()
        artworkCoordinator.onTransition()
        serviceScope.cancel()
        AudioEffectManager.release()
        servicePlayerListener?.let { exoPlayer.removeListener(it) }
        servicePlayerListener = null
        exoPlayer.setWakeMode(C.WAKE_MODE_NONE)
        resolvedArtworkUris.evictAll()
        mediaSession?.run {
            release()
            mediaSession = null
        }
        exoPlayer.release()
        super.onDestroy()
    }

    private fun isCurrentTrackFavorite(): Boolean {
        val uri = exoPlayer.currentMediaItem?.mediaId?.let(::canonicalTrackUri) ?: return false
        return uri in favoriteUris
    }

    private fun buildFavoriteButtonPreferences(): ImmutableList<CommandButton> {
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

        return ImmutableList.of(favButton)
    }

    private fun refreshFavoriteButton() {
        val session = mediaSession ?: return
        session.setMediaButtonPreferences(buildFavoriteButtonPreferences())
        triggerNotificationUpdate()
    }

    private fun stopAndDismissSelf() {
        abortCrossfadeAndRestoreVolume()
        stopPlaybackMonitor()
        exoPlayer.setWakeMode(C.WAKE_MODE_NONE)
        exoPlayer.pause()
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancel(NOTIFICATION_ID)
        }
        stopSelf()
    }

    private fun scheduleArtworkForItem(item: MediaItem?) {
        if (item == null) {
            sessionPlayer.notifySessionMetadata()
            triggerNotificationUpdate()
            return
        }
        val mediaId = canonicalTrackUri(item.mediaId)
        val fallbackArtUri = item.mediaMetadata.extras?.getString(EXTRA_FALLBACK_ART_URI)
        val title = item.mediaMetadata.title?.toString()?.ifBlank { "Encorde" } ?: "Encorde"

        sessionPlayer.notifySessionMetadata()
        triggerNotificationUpdate()

        if (mediaId.isBlank()) return
        val cachedNotifUri = NowPlayingArtworkProcessor.getNotificationFileProviderUriMemoryOnly(mediaId)
        if (cachedNotifUri != null) {
            resolvedArtworkUris.put(mediaId, Uri.parse(cachedNotifUri))
            sessionPlayer.notifySessionMetadata()
            triggerNotificationUpdate()
        }

        // Always verify off the main thread so if Android evicted cacheDir, the cover is regenerated automatically
        var wasRegenerated = false
        artworkCoordinator.prepareArtwork(
            mediaId = mediaId,
            currentMediaIdProvider = { exoPlayer.currentMediaItem?.mediaId?.let(::canonicalTrackUri) },
            loader = {
                val (uri, regen) = NowPlayingArtworkProcessor.resolveNotificationCoverUriCheckingRegen(
                    context = this@PlaybackService,
                    trackUri = mediaId,
                    fallbackArtUri = fallbackArtUri,
                    title = title,
                    isDark = isDarkTheme
                )
                wasRegenerated = regen
                uri
            },
            onApply = { resolvedMediaId, resolvedUri ->
                val parsed = Uri.parse(resolvedUri)
                val previous = resolvedArtworkUris.get(resolvedMediaId)
                resolvedArtworkUris.put(resolvedMediaId, parsed)
                if (wasRegenerated || previous != parsed || cachedNotifUri == null) {
                    sessionPlayer.notifySessionMetadata()
                    triggerNotificationUpdate()
                }
            }
        )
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

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            runCatching { nm.deleteNotificationChannel(OLD_CHANNEL_ID) }
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_playback),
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

    /**
     * Supplies item-scoped MediaMetadata (`displayTitle`, `displayArtist`, `album`, `durationMs`,
     * and per-song FileProvider `artworkUri`) to MediaSession / Lock Screen / notification
     * without inheriting ExoPlayer's raw ID3/Vorbis stream tags or modifying the audio pipeline.
     *
     * Uses Kotlin interface delegation (`object : Player.Listener by listener`) so EVERY Media3
     * callback—especially `onAvailableCommandsChanged`—is forwarded intact to `MediaSession`
     * and connected `MediaController`s.
     */
    private var seekDiagJob: Job? = null

    private fun logServiceSeekVerification(targetMs: Long) {
        val seekable = exoPlayer.isCurrentMediaItemSeekable
        val canSeek = exoPlayer.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
        AppDiagnosticsLog.log(
            DiagCategory.SEEK,
            "service seekTo target=${targetMs}ms dur=${exoPlayer.duration}ms seekable=$seekable cmdSeek=$canSeek"
        )
        seekDiagJob?.cancel()
        seekDiagJob = serviceScope.launch {
            delay(300L)
            AppDiagnosticsLog.log(
                DiagCategory.SEEK,
                "service pos +300ms=${exoPlayer.currentPosition}ms state=${exoPlayer.playbackState} playing=${exoPlayer.isPlaying}"
            )
            delay(1_200L)
            AppDiagnosticsLog.log(
                DiagCategory.SEEK,
                "service pos +1500ms=${exoPlayer.currentPosition}ms state=${exoPlayer.playbackState} playing=${exoPlayer.isPlaying}"
            )
        }
    }

    private inner class PulseSessionPlayer(
        private val delegate: ExoPlayer
    ) : PulseSessionForwardingPlayer(
        delegate = delegate,
        onSeekRequested = { posMs ->
            lastUserSeekElapsedMs = SystemClock.elapsedRealtime()
            if (posMs >= 0L) {
                logServiceSeekVerification(posMs)
            }
        }
    ) {
        override fun getMediaMetadata(): MediaMetadata {
            val item = delegate.currentMediaItem ?: return MediaMetadata.EMPTY
            val itemMeta = item.mediaMetadata
            val mediaId = canonicalTrackUri(item.mediaId)
            val resolvedArt = resolvedArtworkUris.get(mediaId)
                ?: NowPlayingArtworkProcessor.getNotificationFileProviderUriMemoryOnly(mediaId)?.let(Uri::parse)
            val liveDuration = delegate.duration.takeIf { it > 0L } ?: itemMeta.durationMs
            val builder = itemMeta.buildUpon()
                .setArtworkUri(resolvedArt)
            if (liveDuration != null && liveDuration > 0L) {
                builder.setDurationMs(liveDuration)
            }
            return builder.build()
        }

        fun notifySessionMetadata() {
            notifyMetadataChanged(mediaMetadata)
        }
    }
}

/**
 * ForwardingPlayer wrapper used by [PlaybackService] (extracted as `internal` so unit tests
 * verify exact listener delegation, including [Player.Listener.onAvailableCommandsChanged]).
 */
@OptIn(UnstableApi::class)
internal open class PulseSessionForwardingPlayer(
    delegate: Player,
    private val onSeekRequested: (positionMs: Long) -> Unit = {}
) : ForwardingPlayer(delegate) {
    private val registeredListeners = ArrayList<Player.Listener>()

    override fun addListener(listener: Player.Listener) {
        synchronized(registeredListeners) {
            if (!registeredListeners.contains(listener)) {
                registeredListeners.add(listener)
            }
        }
        // Delegate directly to ForwardingPlayer.addListener so ALL 40+ Player.Listener
        // callbacks (including onAvailableCommandsChanged, onPositionDiscontinuity, etc.)
        // are forwarded faithfully by Media3's own ForwardingListener.
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        synchronized(registeredListeners) {
            registeredListeners.remove(listener)
        }
        super.removeListener(listener)
    }

    protected fun notifyMetadataChanged(metadata: MediaMetadata) {
        val listenersSnapshot = synchronized(registeredListeners) { registeredListeners.toList() }
        listenersSnapshot.forEach { listener ->
            runCatching { listener.onMediaMetadataChanged(metadata) }
        }
    }

    override fun seekTo(positionMs: Long) {
        onSeekRequested(positionMs)
        super.seekTo(positionMs)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        onSeekRequested(positionMs)
        super.seekTo(mediaItemIndex, positionMs)
    }

    override fun seekToDefaultPosition() {
        onSeekRequested(-1L)
        super.seekToDefaultPosition()
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        onSeekRequested(-1L)
        super.seekToDefaultPosition(mediaItemIndex)
    }

    override fun seekToNext() {
        onSeekRequested(-1L)
        super.seekToNext()
    }

    override fun seekToNextMediaItem() {
        onSeekRequested(-1L)
        super.seekToNextMediaItem()
    }

    override fun seekToPrevious() {
        onSeekRequested(-1L)
        super.seekToPrevious()
    }

    override fun seekToPreviousMediaItem() {
        onSeekRequested(-1L)
        super.seekToPreviousMediaItem()
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) {
        onSeekRequested(-1L)
        super.setMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) {
        onSeekRequested(-1L)
        super.setMediaItems(mediaItems, resetPosition)
    }
}
