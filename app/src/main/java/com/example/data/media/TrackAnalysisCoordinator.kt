package com.example.data.media

import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/**
 * Coordinates heavy background per-track work (waveform analysis, 20Hz loudness envelope,
 * FFT spectrum + beat detection, artwork border cropping & palette extraction) so it:
 * - Never runs during the first 3 seconds after a track starts (prevents audio pipeline starvation).
 * - Runs strictly ONE song / ONE job at a time via [analysisMutex].
 * - Pauses while the user is actively scrolling a list or dragging the timeline, and resumes
 *   500ms after interaction stops.
 * - Cancels promptly when the active song changes.
 * - Executes on [Dispatchers.Default] at [Process.THREAD_PRIORITY_BACKGROUND].
 */
object TrackAnalysisCoordinator {

    const val DEFAULT_STARTUP_GUARD_MS = 3_000L
    const val INTERACTION_RESUME_DELAY_MS = 500L

    @Volatile
    internal var startupGuardMs: Long = DEFAULT_STARTUP_GUARD_MS

    @Volatile
    internal var interactionResumeDelayMs: Long = INTERACTION_RESUME_DELAY_MS

    @Volatile
    internal var clockElapsedMs: () -> Long = { SystemClock.elapsedRealtime() }

    private val analysisMutex = Mutex()
    private val trackEpoch = AtomicLong(0L)
    private val activeInteractionSources = ConcurrentHashMap.newKeySet<String>()
    private val interactionActiveState = MutableStateFlow(false)
    private val runningJobsCount = AtomicInteger(0)
    private val peakConcurrentJobs = AtomicInteger(0)

    @Volatile
    private var activeTrackUri: String? = null

    @Volatile
    private var trackStartedElapsedMs: Long = 0L

    @Volatile
    private var interactionStoppedElapsedMs: Long = -1L

    fun onTrackStarted(trackUri: String?) {
        val norm = trackUri?.let(::normalize)
        if (norm != activeTrackUri) {
            activeTrackUri = norm
            trackStartedElapsedMs = if (norm != null) clockElapsedMs() else 0L
            trackEpoch.incrementAndGet()
        }
    }

    /**
     * Marks user interaction (list scrolling, timeline scrubbing, etc.) as active or inactive.
     * While any source is active, background analysis pauses and only resumes
     * [INTERACTION_RESUME_DELAY_MS] (500ms) after all interaction sources stop.
     */
    fun setInteractionActive(active: Boolean, source: String = "default") {
        if (active) {
            activeInteractionSources.add(source)
            interactionActiveState.value = true
        } else {
            activeInteractionSources.remove(source)
            if (activeInteractionSources.isEmpty()) {
                interactionStoppedElapsedMs = clockElapsedMs()
                interactionActiveState.value = false
            }
        }
    }

    fun isInteractionActive(): Boolean = interactionActiveState.value

    fun currentRunningJobCount(): Int = runningJobsCount.get()

    fun maxConcurrentJobsObserved(): Int = peakConcurrentJobs.get()

    internal fun resetForTest(
        startupGuardOverrideMs: Long = DEFAULT_STARTUP_GUARD_MS,
        resumeDelayOverrideMs: Long = INTERACTION_RESUME_DELAY_MS
    ) {
        activeInteractionSources.clear()
        interactionActiveState.value = false
        interactionStoppedElapsedMs = -1L
        activeTrackUri = null
        trackStartedElapsedMs = 0L
        runningJobsCount.set(0)
        peakConcurrentJobs.set(0)
        startupGuardMs = startupGuardOverrideMs
        interactionResumeDelayMs = resumeDelayOverrideMs
        clockElapsedMs = { SystemClock.elapsedRealtime() }
    }

    /**
     * Suspends while user interaction (list scrolling or timeline dragging) is active,
     * and waits [INTERACTION_RESUME_DELAY_MS] (500ms) after interaction stops before returning.
     */
    suspend fun awaitInteractionIdle() {
        while (true) {
            coroutineContext.ensureActive()
            if (interactionActiveState.value) {
                interactionActiveState.first { !it }
                val delayMs = interactionResumeDelayMs
                if (delayMs > 0L) {
                    delay(delayMs)
                }
                if (!interactionActiveState.value) {
                    return
                }
            } else {
                val stoppedAt = interactionStoppedElapsedMs
                val delayMs = interactionResumeDelayMs
                if (stoppedAt >= 0L && delayMs > 0L) {
                    val elapsed = clockElapsedMs() - stoppedAt
                    val remaining = delayMs - elapsed
                    if (remaining in 1..delayMs) {
                        delay(remaining)
                        if (interactionActiveState.value) continue
                    }
                }
                return
            }
        }
    }

    /**
     * Cooperative checkpoint called inside long-running audio decode/analysis loops so an
     * in-flight job yields and pauses immediately when the user scrolls a list or drags the timeline.
     */
    suspend fun checkpoint() {
        yield()
        awaitInteractionIdle()
    }

    fun isTrackCurrent(trackUri: String?): Boolean {
        val active = activeTrackUri ?: return true
        if (trackUri.isNullOrBlank()) return false
        return normalize(trackUri) == active
    }

    fun currentEpoch(): Long = trackEpoch.get()

    suspend fun <T> runBackgroundSerialized(
        trackUri: String,
        block: suspend () -> T
    ): T? {
        val norm = normalize(trackUri)
        val capturedEpoch = trackEpoch.get()

        // Enforce 3-second audio startup buffer guard for the currently playing track
        val active = activeTrackUri
        if (active != null && active == norm && trackStartedElapsedMs > 0L) {
            val elapsed = clockElapsedMs() - trackStartedElapsedMs
            val remaining = startupGuardMs - elapsed
            if (remaining > 0L) {
                delay(remaining)
            }
        }

        awaitInteractionIdle()
        coroutineContext.ensureActive()
        if (!isTrackCurrent(norm) || (active != null && trackEpoch.get() != capturedEpoch)) {
            return null
        }

        return analysisMutex.withLock {
            awaitInteractionIdle()
            coroutineContext.ensureActive()
            if (!isTrackCurrent(norm)) {
                return@withLock null
            }
            // Wait again if a track switch occurred while queued on the mutex
            val curActive = activeTrackUri
            if (curActive != null && curActive == norm && trackStartedElapsedMs > 0L) {
                val elapsedAfterLock = clockElapsedMs() - trackStartedElapsedMs
                val remAfterLock = startupGuardMs - elapsedAfterLock
                if (remAfterLock > 0L) {
                    delay(remAfterLock)
                }
            }
            awaitInteractionIdle()
            coroutineContext.ensureActive()
            if (!isTrackCurrent(norm)) {
                return@withLock null
            }

            withContext(Dispatchers.Default) {
                coroutineContext.ensureActive()
                val concurrent = runningJobsCount.incrementAndGet()
                peakConcurrentJobs.updateAndGet { prev -> maxOf(prev, concurrent) }
                val prevPriority = Process.getThreadPriority(Process.myTid())
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    block()
                } catch (e: CancellationException) {
                    throw e
                } finally {
                    runningJobsCount.decrementAndGet()
                    runCatching { Process.setThreadPriority(prevPriority) }
                }
            }
        }
    }

    fun isPreloadStillValid(expectedCurrentTrackUri: String): Boolean {
        val active = activeTrackUri ?: return false
        return active == normalize(expectedCurrentTrackUri)
    }

    /**
     * Runs low-priority background preloading for the NEXT track while [expectedCurrentTrackUri]
     * is playing. Shares [analysisMutex] so strictly one heavy job runs at a time, respects the
     * 3-second audio startup buffer guard and interaction pause, executes at
     * [Process.THREAD_PRIORITY_BACKGROUND], and aborts immediately if the current song changes or
     * [isStillNeeded] becomes false.
     */
    suspend fun <T> runPreloadSerialized(
        expectedCurrentTrackUri: String,
        isStillNeeded: () -> Boolean = { true },
        block: suspend () -> T
    ): T? {
        val normCurrent = normalize(expectedCurrentTrackUri)
        if (!isPreloadStillValid(normCurrent) || !isStillNeeded()) return null
        val capturedEpoch = trackEpoch.get()

        val startedMs = trackStartedElapsedMs
        if (startedMs > 0L) {
            val remaining = startupGuardMs - (clockElapsedMs() - startedMs)
            if (remaining > 0L) {
                delay(remaining)
            }
        }

        awaitInteractionIdle()
        coroutineContext.ensureActive()
        if (!isPreloadStillValid(normCurrent) || trackEpoch.get() != capturedEpoch || !isStillNeeded()) {
            return null
        }

        return analysisMutex.withLock {
            awaitInteractionIdle()
            coroutineContext.ensureActive()
            if (!isPreloadStillValid(normCurrent) || trackEpoch.get() != capturedEpoch || !isStillNeeded()) {
                return@withLock null
            }
            val startedAfterLock = trackStartedElapsedMs
            if (startedAfterLock > 0L) {
                val remAfterLock = startupGuardMs - (clockElapsedMs() - startedAfterLock)
                if (remAfterLock > 0L) {
                    delay(remAfterLock)
                }
            }
            awaitInteractionIdle()
            coroutineContext.ensureActive()
            if (!isPreloadStillValid(normCurrent) || trackEpoch.get() != capturedEpoch || !isStillNeeded()) {
                return@withLock null
            }

            withContext(Dispatchers.Default) {
                coroutineContext.ensureActive()
                val concurrent = runningJobsCount.incrementAndGet()
                peakConcurrentJobs.updateAndGet { prev -> maxOf(prev, concurrent) }
                val prevPriority = Process.getThreadPriority(Process.myTid())
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    block()
                } catch (e: CancellationException) {
                    throw e
                } finally {
                    runningJobsCount.decrementAndGet()
                    runCatching { Process.setThreadPriority(prevPriority) }
                }
            }
        }
    }

    private fun normalize(key: String): String =
        key.replace("content://media/external_primary/", "content://media/external/")
}
