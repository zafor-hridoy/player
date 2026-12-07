package com.example.data.media

import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/**
 * Coordinates heavy background per-track work (waveform analysis, 20Hz loudness envelope,
 * artwork border cropping & palette extraction) so it:
 * - Never runs during the first 3 seconds after a track starts (prevents audio pipeline starvation).
 * - Runs strictly ONE song / ONE job at a time via [analysisMutex].
 * - Cancels promptly when the active song changes.
 * - Executes on [Dispatchers.Default] at [Process.THREAD_PRIORITY_BACKGROUND].
 */
object TrackAnalysisCoordinator {

    private const val STARTUP_GUARD_MS = 3_000L

    private val analysisMutex = Mutex()
    private val trackEpoch = AtomicLong(0L)

    @Volatile
    private var activeTrackUri: String? = null

    @Volatile
    private var trackStartedElapsedMs: Long = 0L

    fun onTrackStarted(trackUri: String?) {
        val norm = trackUri?.let(::normalize)
        if (norm != activeTrackUri) {
            activeTrackUri = norm
            trackStartedElapsedMs = if (norm != null) SystemClock.elapsedRealtime() else 0L
            trackEpoch.incrementAndGet()
        }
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
            val elapsed = SystemClock.elapsedRealtime() - trackStartedElapsedMs
            val remaining = STARTUP_GUARD_MS - elapsed
            if (remaining > 0L) {
                delay(remaining)
            }
        }

        coroutineContext.ensureActive()
        if (!isTrackCurrent(norm) || (active != null && trackEpoch.get() != capturedEpoch)) {
            return null
        }

        return analysisMutex.withLock {
            coroutineContext.ensureActive()
            if (!isTrackCurrent(norm)) {
                return@withLock null
            }
            // Wait again if a track switch occurred while queued on the mutex
            val curActive = activeTrackUri
            if (curActive != null && curActive == norm && trackStartedElapsedMs > 0L) {
                val elapsedAfterLock = SystemClock.elapsedRealtime() - trackStartedElapsedMs
                val remAfterLock = STARTUP_GUARD_MS - elapsedAfterLock
                if (remAfterLock > 0L) {
                    delay(remAfterLock)
                }
            }
            coroutineContext.ensureActive()
            if (!isTrackCurrent(norm)) {
                return@withLock null
            }

            withContext(Dispatchers.Default) {
                coroutineContext.ensureActive()
                val prevPriority = Process.getThreadPriority(Process.myTid())
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    block()
                } catch (e: CancellationException) {
                    throw e
                } finally {
                    runCatching { Process.setThreadPriority(prevPriority) }
                }
            }
        }
    }

    private fun normalize(key: String): String =
        key.replace("content://media/external_primary/", "content://media/external/")
}
