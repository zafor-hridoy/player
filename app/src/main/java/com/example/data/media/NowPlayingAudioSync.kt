package com.example.data.media

import androidx.compose.runtime.Stable
import kotlin.math.abs
import kotlin.math.exp

/**
 * Runtime synchronization state for Now Playing:
 * - Reads the 20 fps 16-band spectrum at the current playback position (linearly interpolating
 *   between adjacent frames) and smooths each band with 40ms attack / 180ms release.
 * - Until offline analysis is ready, falls back to the loudness envelope E multiplied by fixed
 *   per-band multipliers (0.6..1.0), and triggers bass beats on envelope rises > 0.25 within 120ms.
 * - Maintains an index into each beat list (bass, mid, high); triggers each beat once when playback
 *   position crosses its timestamp; resets indexes via binary search on seek or track change so a
 *   burst of past beats never fires.
 * - Suppresses beat firing while paused, while scrubbing, or while the screen is not visible.
 */
@Stable
class NowPlayingAudioSync(
    initialTrackKey: String = ""
) {
    companion object {
        const val BAND_COUNT = AudioFftSpectrumBeatAnalyzer.BAND_COUNT
        const val ATTACK_MS = 40f
        const val RELEASE_MS = 180f
        const val SEEK_DISCONTINUITY_THRESHOLD_MS = 750L
        const val FALLBACK_RISE_THRESHOLD = 0.25f
        const val FALLBACK_RISE_WINDOW_MS = 120L
        const val FALLBACK_BASS_MIN_SPACING_MS = AudioFftSpectrumBeatAnalyzer.BASS_MIN_SPACING_MS
        private const val FALLBACK_HISTORY_CAPACITY = 16
    }

    var activeTrackKey: String = initialTrackKey
        private set

    private var currentAnalysis: OfflineAudioAnalysis? = null

    private val rawTargetBands = FloatArray(BAND_COUNT)
    private val _smoothedBands = FloatArray(BAND_COUNT)

    /**
     * Exposed 16 smoothed band values (0..1) for the current frame.
     */
    val smoothedBands: FloatArray
        get() = _smoothedBands

    var bassBeatIndex: Int = 0
        private set
    var midBeatIndex: Int = 0
        private set
    var highBeatIndex: Int = 0
        private set

    private var lastPositionMs: Long = -1L
    private var hasInitializedPosition: Boolean = false

    // Sliding 120ms envelope history ring buffer for fallback bass beat detection (zero per-frame allocations)
    private val envHistoryTimesMs = LongArray(FALLBACK_HISTORY_CAPACITY)
    private val envHistoryValues = FloatArray(FALLBACK_HISTORY_CAPACITY)
    private var envHistorySize: Int = 0
    private var envHistoryHead: Int = 0
    private var lastFallbackBassBeatMs: Long = -FALLBACK_BASS_MIN_SPACING_MS - 1L

    private val _firedBeatsInLastFrame = ArrayList<BeatEvent>(4)

    /**
     * Beat events (type + strength) fired during the most recent frame update.
     */
    val firedBeatsInLastFrame: List<BeatEvent>
        get() = _firedBeatsInLastFrame

    var latestBassBeat: BeatEvent? = null
        private set
    var latestMidBeat: BeatEvent? = null
        private set
    var latestHighBeat: BeatEvent? = null
        private set

    val isUsingOfflineAnalysis: Boolean
        get() = (currentAnalysis?.spectrum?.frameCount ?: 0) > 0

    /**
     * Called when the active song changes; resets smoothing, fallback buffers, and beat indexes via binary search.
     */
    fun onTrackChanged(
        trackKey: String,
        initialPositionMs: Long = 0L,
        analysis: OfflineAudioAnalysis? = null
    ) {
        activeTrackKey = trackKey
        currentAnalysis = analysis
        for (b in 0 until BAND_COUNT) {
            rawTargetBands[b] = 0f
            _smoothedBands[b] = 0f
        }
        _firedBeatsInLastFrame.clear()
        latestBassBeat = null
        latestMidBeat = null
        latestHighBeat = null
        clearFallbackHistory()
        resetBeatIndexesForPosition(initialPositionMs, includeExactMatch = initialPositionMs == 0L)
        lastPositionMs = initialPositionMs
        hasInitializedPosition = true
    }

    /**
     * Attaches or updates the offline analysis once background decoding completes,
     * aligning beat indexes to the current playback position via binary search so past beats never fire.
     */
    fun setOfflineAnalysis(
        analysis: OfflineAudioAnalysis?,
        currentPositionMs: Long = lastPositionMs.coerceAtLeast(0L)
    ) {
        if (this.currentAnalysis === analysis) return
        this.currentAnalysis = analysis
        clearFallbackHistory()
        resetBeatIndexesForPosition(
            positionMs = currentPositionMs,
            includeExactMatch = currentPositionMs == 0L && !hasInitializedPosition
        )
        lastPositionMs = currentPositionMs
        hasInitializedPosition = true
    }

    /**
     * Called on explicit seek; resets beat indexes using binary search without firing any past beats.
     */
    fun onSeek(newPositionMs: Long) {
        val clamped = newPositionMs.coerceAtLeast(0L)
        _firedBeatsInLastFrame.clear()
        clearFallbackHistory()
        resetBeatIndexesForPosition(clamped, includeExactMatch = false)
        lastPositionMs = clamped
        hasInitializedPosition = true
    }

    /**
     * Resets [bassBeatIndex], [midBeatIndex], and [highBeatIndex] using binary search.
     * When [includeExactMatch] is false (default on seek/resync), indexes point to the first beat
     * strictly after [positionMs] (`beat.timeMs > positionMs`) so past beats are never re-fired.
     */
    fun resetBeatIndexesForPosition(
        positionMs: Long,
        includeExactMatch: Boolean = false
    ) {
        val analysis = currentAnalysis
        if (analysis == null) {
            bassBeatIndex = 0
            midBeatIndex = 0
            highBeatIndex = 0
            return
        }
        bassBeatIndex = binarySearchFirstBeatIndex(analysis.bassBeats, positionMs, includeExactMatch)
        midBeatIndex = binarySearchFirstBeatIndex(analysis.midBeats, positionMs, includeExactMatch)
        highBeatIndex = binarySearchFirstBeatIndex(analysis.highBeats, positionMs, includeExactMatch)
    }

    /**
     * Binary search for the first beat with `timeMs > positionMs` (or `>= positionMs` when [includeExactMatch] is true).
     */
    fun binarySearchFirstBeatIndex(
        beats: List<BeatEvent>,
        positionMs: Long,
        includeExactMatch: Boolean = false
    ): Int {
        var low = 0
        var high = beats.size
        while (low < high) {
            val mid = (low + high) ushr 1
            val beatTime = beats[mid].timeMs
            val goesLeft = if (includeExactMatch) {
                beatTime >= positionMs
            } else {
                beatTime > positionMs
            }
            if (goesLeft) {
                high = mid
            } else {
                low = mid + 1
            }
        }
        return low
    }

    /**
     * Advances the runtime sync by one frame at [positionMs] with frame delta [dtMs].
     * - Interpolates the 16 spectrum bands (or fallback envelope bands) and smooths with 40ms attack / 180ms release.
     * - Fires beats whose timestamps were crossed during this step ONLY when
     *   `isPlaying && !isScrubbing && isScreenVisible`.
     * - Automatically detects backward or forward seek jumps and resets indexes via binary search.
     */
    fun updateFrame(
        positionMs: Long,
        dtMs: Float,
        isPlaying: Boolean,
        isScrubbing: Boolean,
        isScreenVisible: Boolean,
        envelopeEnergy: Float = 0f,
        onBeatFired: ((BeatEvent) -> Unit)? = null
    ): List<BeatEvent> {
        _firedBeatsInLastFrame.clear()
        val pos = positionMs.coerceAtLeast(0L)
        val safeEnergy = envelopeEnergy.coerceIn(0f, 1f)
        val analysis = currentAnalysis

        // 1. Read target 16-band spectrum (interpolated between adjacent 20 fps frames, or fallback from E)
        if (analysis != null && analysis.spectrum.frameCount > 0) {
            analysis.spectrum.sampleInterpolatedAt(pos, rawTargetBands)
        } else {
            val mults = AudioFftSpectrumBeatAnalyzer.FALLBACK_BAND_MULTIPLIERS
            for (b in 0 until BAND_COUNT) {
                rawTargetBands[b] = (safeEnergy * mults[b]).coerceIn(0f, 1f)
            }
        }

        // 2. Smooth each band (attack 40ms, release 180ms)
        val clampedDt = dtMs.coerceIn(0f, 250f)
        val attackAlpha = if (clampedDt <= 0f) 1f else (1f - exp(-clampedDt / ATTACK_MS)).coerceIn(0f, 1f)
        val releaseAlpha = if (clampedDt <= 0f) 1f else (1f - exp(-clampedDt / RELEASE_MS)).coerceIn(0f, 1f)
        for (b in 0 until BAND_COUNT) {
            val target = rawTargetBands[b]
            val current = _smoothedBands[b]
            val alpha = if (target >= current) attackAlpha else releaseAlpha
            _smoothedBands[b] = (current + alpha * (target - current)).coerceIn(0f, 1f)
        }

        // 3. Beat sync: never fire while paused, scrubbing, or screen not visible
        val canFireBeats = isPlaying && !isScrubbing && isScreenVisible

        if (!hasInitializedPosition) {
            resetBeatIndexesForPosition(pos, includeExactMatch = pos == 0L)
            lastPositionMs = pos
            hasInitializedPosition = true
            if (!canFireBeats) {
                return _firedBeatsInLastFrame
            }
        }

        val deltaPos = pos - lastPositionMs
        val isSeekJump = deltaPos < 0L || deltaPos > SEEK_DISCONTINUITY_THRESHOLD_MS

        if (isSeekJump) {
            clearFallbackHistory()
            resetBeatIndexesForPosition(pos, includeExactMatch = false)
            lastPositionMs = pos
            return _firedBeatsInLastFrame
        }

        if (!canFireBeats) {
            clearFallbackHistory()
            resetBeatIndexesForPosition(pos, includeExactMatch = false)
            lastPositionMs = pos
            return _firedBeatsInLastFrame
        }

        if (analysis != null && (analysis.bassBeats.isNotEmpty() || analysis.midBeats.isNotEmpty() || analysis.highBeats.isNotEmpty())) {
            bassBeatIndex = consumeCrossedBeats(
                beats = analysis.bassBeats,
                startIndex = bassBeatIndex,
                currentPosMs = pos,
                onBeatFired = onBeatFired
            )
            midBeatIndex = consumeCrossedBeats(
                beats = analysis.midBeats,
                startIndex = midBeatIndex,
                currentPosMs = pos,
                onBeatFired = onBeatFired
            )
            highBeatIndex = consumeCrossedBeats(
                beats = analysis.highBeats,
                startIndex = highBeatIndex,
                currentPosMs = pos,
                onBeatFired = onBeatFired
            )
        } else {
            // Fallback bass beats: triggered by envelope rises > 0.25 within 120ms (min 180ms apart)
            maybeTriggerFallbackBassBeat(
                positionMs = pos,
                envelopeE = safeEnergy,
                onBeatFired = onBeatFired
            )
        }

        lastPositionMs = pos
        return _firedBeatsInLastFrame
    }

    private fun consumeCrossedBeats(
        beats: List<BeatEvent>,
        startIndex: Int,
        currentPosMs: Long,
        onBeatFired: ((BeatEvent) -> Unit)?
    ): Int {
        var idx = startIndex.coerceIn(0, beats.size)
        while (idx < beats.size && beats[idx].timeMs <= currentPosMs) {
            val beat = beats[idx]
            idx++
            _firedBeatsInLastFrame.add(beat)
            when (beat.type) {
                BeatType.BASS -> latestBassBeat = beat
                BeatType.MID -> latestMidBeat = beat
                BeatType.HIGH -> latestHighBeat = beat
            }
            onBeatFired?.invoke(beat)
        }
        return idx
    }

    private fun maybeTriggerFallbackBassBeat(
        positionMs: Long,
        envelopeE: Float,
        onBeatFired: ((BeatEvent) -> Unit)?
    ) {
        // Record sample in ring buffer
        val writeSlot = (envHistoryHead + envHistorySize) % FALLBACK_HISTORY_CAPACITY
        if (envHistorySize < FALLBACK_HISTORY_CAPACITY) {
            envHistorySize++
        } else {
            envHistoryHead = (envHistoryHead + 1) % FALLBACK_HISTORY_CAPACITY
        }
        envHistoryTimesMs[writeSlot] = positionMs
        envHistoryValues[writeSlot] = envelopeE

        // Prune samples older than 120ms and find minimum envelope value within [positionMs - 120ms, positionMs]
        var minRecentE = envelopeE
        var keptCount = 0
        for (i in 0 until envHistorySize) {
            val slot = (envHistoryHead + i) % FALLBACK_HISTORY_CAPACITY
            val sampleTime = envHistoryTimesMs[slot]
            if (positionMs - sampleTime <= FALLBACK_RISE_WINDOW_MS && positionMs >= sampleTime) {
                val v = envHistoryValues[slot]
                if (v < minRecentE) minRecentE = v
                keptCount++
            }
        }
        if (keptCount < envHistorySize) {
            val prunedDiff = envHistorySize - keptCount
            envHistoryHead = (envHistoryHead + prunedDiff) % FALLBACK_HISTORY_CAPACITY
            envHistorySize = keptCount
        }

        val rise = envelopeE - minRecentE
        if (rise > FALLBACK_RISE_THRESHOLD &&
            positionMs - lastFallbackBassBeatMs >= FALLBACK_BASS_MIN_SPACING_MS
        ) {
            lastFallbackBassBeatMs = positionMs
            val strength = ((rise - FALLBACK_RISE_THRESHOLD) / (1f - FALLBACK_RISE_THRESHOLD))
                .coerceIn(0.25f, 1f)
            val beat = BeatEvent(
                timeMs = positionMs,
                strength = strength,
                type = BeatType.BASS
            )
            _firedBeatsInLastFrame.add(beat)
            latestBassBeat = beat
            onBeatFired?.invoke(beat)

            // Reset baseline to current peak so the same rise doesn't re-trigger inside the window
            envHistoryHead = 0
            envHistorySize = 1
            envHistoryTimesMs[0] = positionMs
            envHistoryValues[0] = envelopeE
        }
    }

    private fun clearFallbackHistory() {
        envHistorySize = 0
        envHistoryHead = 0
    }
}
