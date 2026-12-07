package com.example.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.app.ServiceCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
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
import com.example.data.media.ArtworkPaletteCache
import com.example.data.media.NowPlayingArtworkProcessor
import com.example.data.media.ReplayGainReader
import com.example.data.media.TrackAnalysisCoordinator
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArraySet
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
        const val CMD_TOGGLE_FAVORITE = "com.example.playback.CMD_TOGGLE_FAVORITE"
        const val CMD_STOP_SERVICE = "com.example.playback.CMD_STOP_SERVICE"
        const val CMD_RESEED_SHUFFLE = "com.example.playback.CMD_RESEED_SHUFFLE"
        const val ARG_SEEK_TO_FIRST_SHUFFLED = "seek_to_first_shuffled"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val musicDao by lazy { PulseWaveDatabase.getInstance(this).musicDao() }
    private val prefsRepo by lazy { PreferencesRepository(this) }

    private lateinit var exoPlayer: ExoPlayer
    private lateinit var extractors: DefaultExtractorsFactory
    private lateinit var audioAttributes: AudioAttributes
    private lateinit var sessionPlayer: PulseSessionPlayer
    private var mediaSession: MediaSession? = null

    private var artworkLoadJob: Job? = null
    private var monitorJob: Job? = null
    private var replayGainJob: Job? = null
    private var crossfadeJob: Job? = null

    private var lastArtKey: String? = null
    private var lastSafetyLoggedMediaKey: String? = null
    private var cachedArtworkBytes: ByteArray? = null
    private var favoriteUris: Set<String> = emptySet()

    // Listening preferences state
    private var crossfadeSeconds: Int = 0
    private var evenOutVolume: Boolean = false
    private var currentReplayGainScale: Float = 1.0f

    // Play history accumulator
    private var historyTrackUri: String? = null
    private var accumulatedPlayMs: Long = 0L
    private var countedCurrentPlay: Boolean = false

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

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        // Accurate MP3 VBR timing & index seeking; never mix CBR seeking with FLAG_ENABLE_INDEX_SEEKING.
        extractors = DefaultExtractorsFactory()
            .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)

        audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val renderersFactory = object : DefaultRenderersFactory(this) {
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

        exoPlayer = ExoPlayer.Builder(this)
            .setRenderersFactory(renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors))
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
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
                }
                return baseResult
                    .setAvailableSessionCommands(commandsBuilder.build())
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
                setSmallIcon(R.drawable.ic_pulse_wave_status)
            }
        setMediaNotificationProvider(notificationProvider)

        serviceScope.launch {
            musicDao.observeFavoriteUris().collect { uris ->
                favoriteUris = uris.toSet()
                refreshFavoriteButton()
            }
        }

        serviceScope.launch {
            prefsRepo.preferencesFlow.collect { prefs ->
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

        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                AudioEffectManager.attachToSession(audioSessionId)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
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
                TrackAnalysisCoordinator.onTrackStarted(mediaItem?.mediaId)
                lastMonitoredUri = mediaItem?.mediaId
                lastMonitoredPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                lastMonitoredTickElapsedMs = SystemClock.elapsedRealtime()
                resetPlayHistoryForMedia(mediaItem?.mediaId)
                lastSafetyLoggedMediaKey = null
                refreshCurrentTrackReplayGain()
                runAudioSafetyNet(forceLogForNewTrack = true)
                refreshFavoriteButton()
                loadArtworkAndRefresh()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                val oldUri = oldPosition.mediaItem?.mediaId
                val newUri = newPosition.mediaItem?.mediaId
                if (BuildConfig.DEBUG &&
                    oldUri != null &&
                    oldUri == newUri &&
                    reason != Player.DISCONTINUITY_REASON_SEEK
                ) {
                    val jumpMs = abs(newPosition.positionMs - oldPosition.positionMs)
                    val sinceUserSeekMs = SystemClock.elapsedRealtime() - lastUserSeekElapsedMs
                    if (jumpMs > 1500L && sinceUserSeekMs > 1200L) {
                        Log.w(
                            SKIP_LOG_TAG,
                            "discontinuity reason=$reason timeMs=${System.currentTimeMillis()} " +
                                "oldPos=${oldPosition.positionMs} newPos=${newPosition.positionMs} track=$newUri",
                            Throwable("PulseWaveSkip stack")
                        )
                    }
                }
                lastMonitoredUri = newUri
                lastMonitoredPosMs = newPosition.positionMs.coerceAtLeast(0L)
                lastMonitoredTickElapsedMs = SystemClock.elapsedRealtime()
            }

            override fun onMetadata(metadata: Metadata) {
                val trackUri = exoPlayer.currentMediaItem?.mediaId ?: return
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
                    if (exoPlayer.playWhenReady) {
                        runAudioSafetyNet(forceLogForNewTrack = false)
                    }
                    sessionPlayer.dispatchArtworkMetadataChanged()
                }
                triggerNotificationUpdate()
            }
        })
    }

    private fun resetPlayHistoryForMedia(uri: String?) {
        historyTrackUri = uri
        accumulatedPlayMs = 0L
        countedCurrentPlay = false
    }

    private fun startPlaybackMonitor() {
        if (monitorJob?.isActive == true) return
        monitorJob = serviceScope.launch {
            var lastTickElapsed = SystemClock.elapsedRealtime()
            lastMonitoredUri = exoPlayer.currentMediaItem?.mediaId
            lastMonitoredPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            lastMonitoredTickElapsedMs = lastTickElapsed

            while (isActive && exoPlayer.isPlaying) {
                val nowElapsed = SystemClock.elapsedRealtime()
                val deltaMs = (nowElapsed - lastTickElapsed).coerceIn(0L, 1200L)
                lastTickElapsed = nowElapsed

                val currentUri = exoPlayer.currentMediaItem?.mediaId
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
                    if (currentUri != historyTrackUri) {
                        resetPlayHistoryForMedia(currentUri)
                    }
                    accumulatedPlayMs += deltaMs
                    val durMs = exoPlayer.duration
                    val thresholdMs = if (durMs > 0L) minOf(30_000L, durMs / 2L).coerceAtLeast(500L) else 30_000L
                    if (!countedCurrentPlay && accumulatedPlayMs >= thresholdMs) {
                        countedCurrentPlay = true
                        val uriToRecord = currentUri
                        serviceScope.launch(Dispatchers.IO) {
                            musicDao.recordPlay(uriToRecord, System.currentTimeMillis())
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
        val uri = exoPlayer.currentMediaItem?.mediaId
        if (!evenOutVolume || uri.isNullOrBlank()) {
            currentReplayGainScale = 1.0f
            if (!isCrossfadingNow) applySteadyTargetVolume()
            return
        }
        replayGainJob = serviceScope.launch {
            val scale = ReplayGainReader.getVolumeScale(this@PlaybackService, uri)
            if (exoPlayer.currentMediaItem?.mediaId == uri) {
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
        val startPosTarget = (durationMs - fadeMs).coerceAtLeast(0L)
        if (remainingMs <= fadeMs + 1400L && remainingMs > fadeMs + 150L) {
            if (outgoingTailPlayer == null || preppedTailTrackUri != currentItem.mediaId) {
                releaseOutgoingTailPlayer()
                preppedTailTrackUri = currentItem.mediaId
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
        if (remainingMs <= fadeMs && tail != null && preppedTailTrackUri == currentItem.mediaId && preppedTailNextIndex == nextIndex) {
            startCrossfadeOverlap(
                tailPlayer = tail,
                targetNextIndex = nextIndex,
                nextUri = nextItem.mediaId,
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
        val currentlyFavorite = trackUri in favoriteUris
        favoriteUris = if (currentlyFavorite) favoriteUris - trackUri else favoriteUris + trackUri
        refreshFavoriteButton()
        serviceScope.launch(Dispatchers.IO) {
            if (currentlyFavorite) {
                musicDao.removeFavorite(trackUri)
            } else {
                musicDao.addFavorite(FavoriteTrackEntity(trackUri = trackUri))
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
                        "bass=${fxState.bassBoostStrength} virt=${fxState.virtualizerStrength}"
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

    private fun loadArtworkAndRefresh() {
        val item = exoPlayer.currentMediaItem
        val mediaId = item?.mediaId
        val artUriStr = item?.mediaMetadata?.artworkUri?.toString()
        val title = item?.mediaMetadata?.title?.toString()?.ifBlank { "PulseWave" } ?: "PulseWave"

        if (mediaId == null) {
            cachedArtworkBytes = null
            lastArtKey = null
            sessionPlayer.dispatchArtworkMetadataChanged()
            triggerNotificationUpdate()
            return
        }

        if (mediaId != lastArtKey) {
            lastArtKey = mediaId
            val placeholder = ArtworkPaletteCache.renderGeneratedCoverBitmap(this, title, 512)
            cachedArtworkBytes = bitmapToJpegBytes(placeholder)
            sessionPlayer.dispatchArtworkMetadataChanged()
            triggerNotificationUpdate()

            artworkLoadJob?.cancel()
            artworkLoadJob = serviceScope.launch {
                // Avoid extra file I/O while ExoPlayer buffers the start of an uncached track
                if (NowPlayingArtworkProcessor.getCroppedCachedFileUri(this@PlaybackService, mediaId) == null) {
                    delay(3_000L)
                }
                val bmp = NowPlayingArtworkProcessor.loadNotificationArtworkBitmap(
                    context = this@PlaybackService,
                    trackUri = mediaId,
                    fallbackArtUri = artUriStr,
                    title = title
                )
                if (lastArtKey == mediaId) {
                    cachedArtworkBytes = bitmapToJpegBytes(bmp)
                    sessionPlayer.dispatchArtworkMetadataChanged()
                    triggerNotificationUpdate()
                }
            }
        } else {
            sessionPlayer.dispatchArtworkMetadataChanged()
            triggerNotificationUpdate()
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
     * Supplies cropped 512x512 artwork bytes and live duration to MediaSession / Lock Screen /
     * DefaultMediaNotificationProvider without modifying the audio pipeline or re-preparing ExoPlayer.
     */
    private inner class PulseSessionPlayer(
        private val delegate: ExoPlayer
    ) : ForwardingPlayer(delegate) {
        private val sessionListeners = CopyOnWriteArraySet<Player.Listener>()

        override fun addListener(listener: Player.Listener) {
            sessionListeners.add(listener)
            super.addListener(listener)
        }

        override fun removeListener(listener: Player.Listener) {
            sessionListeners.remove(listener)
            super.removeListener(listener)
        }

        override fun seekTo(positionMs: Long) {
            lastUserSeekElapsedMs = SystemClock.elapsedRealtime()
            super.seekTo(positionMs)
        }

        override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
            lastUserSeekElapsedMs = SystemClock.elapsedRealtime()
            super.seekTo(mediaItemIndex, positionMs)
        }

        override fun seekToDefaultPosition() {
            lastUserSeekElapsedMs = SystemClock.elapsedRealtime()
            super.seekToDefaultPosition()
        }

        override fun seekToDefaultPosition(mediaItemIndex: Int) {
            lastUserSeekElapsedMs = SystemClock.elapsedRealtime()
            super.seekToDefaultPosition(mediaItemIndex)
        }

        override fun seekToNext() {
            lastUserSeekElapsedMs = SystemClock.elapsedRealtime()
            super.seekToNext()
        }

        override fun seekToNextMediaItem() {
            lastUserSeekElapsedMs = SystemClock.elapsedRealtime()
            super.seekToNextMediaItem()
        }

        override fun seekToPrevious() {
            lastUserSeekElapsedMs = SystemClock.elapsedRealtime()
            super.seekToPrevious()
        }

        override fun seekToPreviousMediaItem() {
            lastUserSeekElapsedMs = SystemClock.elapsedRealtime()
            super.seekToPreviousMediaItem()
        }

        override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) {
            lastUserSeekElapsedMs = SystemClock.elapsedRealtime()
            super.setMediaItems(mediaItems, startIndex, startPositionMs)
        }

        override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) {
            lastUserSeekElapsedMs = SystemClock.elapsedRealtime()
            super.setMediaItems(mediaItems, resetPosition)
        }

        override fun getMediaMetadata(): MediaMetadata {
            val base = super.getMediaMetadata()
            val artBytes = cachedArtworkBytes
            val liveDuration = delegate.duration.takeIf { it > 0L } ?: base.durationMs
            val builder = base.buildUpon()
            if (artBytes != null) {
                builder.setArtworkData(artBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            }
            if (liveDuration != null && liveDuration > 0L) {
                builder.setDurationMs(liveDuration)
            }
            return builder.build()
        }

        fun dispatchArtworkMetadataChanged() {
            val updated = mediaMetadata
            sessionListeners.forEach { listener ->
                listener.onMediaMetadataChanged(updated)
            }
        }
    }
}
