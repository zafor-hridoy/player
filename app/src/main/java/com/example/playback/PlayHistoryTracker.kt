package com.example.playback

import com.example.data.model.canonicalTrackUri

/**
 * Tracks accumulated real playback time for the currently playing track inside [PlaybackService].
 *
 * A play counts once per playback instance when accumulated active playback time reaches
 * >= 30 seconds OR >= 50% of song duration, whichever comes first.
 * Seeking forward adds nothing.
 * A new playback instance starts on track transitions, repeat-one loops, and seeking back to < 2s
 * after the song was already counted.
 */
class PlayHistoryTracker {

    private var activeTrackUri: String? = null
    private var accumulatedPlayMs: Long = 0L
    private var countedCurrentPlayback: Boolean = false

    fun currentAccumulatedMs(): Long = accumulatedPlayMs

    fun isTrackCounted(trackUri: String?): Boolean {
        val canonical = trackUri?.takeIf { it.isNotBlank() }?.let(::canonicalTrackUri) ?: return false
        return canonical == activeTrackUri && countedCurrentPlayback
    }

    fun onTrackChanged(trackUri: String?) {
        activeTrackUri = trackUri?.takeIf { it.isNotBlank() }?.let(::canonicalTrackUri)
        accumulatedPlayMs = 0L
        countedCurrentPlayback = false
    }

    fun onPlaybackRestarted(trackUri: String?) {
        activeTrackUri = trackUri?.takeIf { it.isNotBlank() }?.let(::canonicalTrackUri)
        accumulatedPlayMs = 0L
        countedCurrentPlayback = false
    }

    fun onPositionDiscontinuity(
        oldTrackUri: String?,
        newTrackUri: String?,
        isAutoTransition: Boolean,
        isSeek: Boolean,
        newPositionMs: Long
    ) {
        val canonicalNew = newTrackUri?.takeIf { it.isNotBlank() }?.let(::canonicalTrackUri) ?: return
        val canonicalOld = oldTrackUri?.takeIf { it.isNotBlank() }?.let(::canonicalTrackUri)
        if (canonicalOld != canonicalNew || canonicalNew != activeTrackUri) {
            onTrackChanged(canonicalNew)
            return
        }
        when {
            isAutoTransition -> onPlaybackRestarted(canonicalNew)
            isSeek && newPositionMs < RESTART_SEEK_THRESHOLD_MS && countedCurrentPlayback -> {
                onPlaybackRestarted(canonicalNew)
            }
        }
    }

    /**
     * Advances real playback time by [playedDeltaMs] while the player is actively playing.
     * Returns true on the exact tick the play threshold is crossed (at most once per playback instance).
     */
    fun onPlaybackTick(
        trackUri: String?,
        playedDeltaMs: Long,
        durationMs: Long
    ): Boolean {
        val canonical = trackUri?.takeIf { it.isNotBlank() }?.let(::canonicalTrackUri) ?: return false
        if (canonical != activeTrackUri) {
            onTrackChanged(canonical)
        }
        if (playedDeltaMs > 0L) {
            accumulatedPlayMs += playedDeltaMs
        }
        if (countedCurrentPlayback) return false

        val thresholdMs = playThresholdMs(durationMs)
        if (accumulatedPlayMs >= thresholdMs) {
            countedCurrentPlayback = true
            return true
        }
        return false
    }

    companion object {
        const val MAX_THRESHOLD_MS = 30_000L
        const val RESTART_SEEK_THRESHOLD_MS = 2_000L

        fun playThresholdMs(durationMs: Long): Long {
            return if (durationMs > 0L) {
                minOf(MAX_THRESHOLD_MS, durationMs / 2L).coerceAtLeast(1L)
            } else {
                MAX_THRESHOLD_MS
            }
        }
    }
}
