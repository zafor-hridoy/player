package com.example.data.media

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TrackAnalysisCoordinatorTest {

    @Before
    fun setUp() {
        TrackAnalysisCoordinator.resetForTest(
            startupGuardOverrideMs = 0L,
            resumeDelayOverrideMs = TrackAnalysisCoordinator.INTERACTION_RESUME_DELAY_MS
        )
    }

    @After
    fun tearDown() {
        TrackAnalysisCoordinator.resetForTest()
    }

    @Test
    fun `runs at most one job at a time across concurrent background and preload requests`() = runBlocking {
        val trackUri = "content://media/external/audio/media/101"
        TrackAnalysisCoordinator.onTrackStarted(trackUri)

        val activeCount = AtomicInteger(0)
        val localMaxConcurrent = AtomicInteger(0)
        val completedCount = AtomicInteger(0)

        val jobs = (1..6).map { idx ->
            async(Dispatchers.Default) {
                if (idx % 2 == 0) {
                    TrackAnalysisCoordinator.runPreloadSerialized(
                        expectedCurrentTrackUri = trackUri,
                        isStillNeeded = { true }
                    ) {
                        val current = activeCount.incrementAndGet()
                        localMaxConcurrent.updateAndGet { prev -> maxOf(prev, current) }
                        delay(25L)
                        completedCount.incrementAndGet()
                        activeCount.decrementAndGet()
                    }
                } else {
                    TrackAnalysisCoordinator.runBackgroundSerialized(trackUri) {
                        val current = activeCount.incrementAndGet()
                        localMaxConcurrent.updateAndGet { prev -> maxOf(prev, current) }
                        delay(25L)
                        completedCount.incrementAndGet()
                        activeCount.decrementAndGet()
                    }
                }
            }
        }

        jobs.awaitAll()

        assertEquals(6, completedCount.get())
        assertEquals(1, localMaxConcurrent.get())
        assertEquals(1, TrackAnalysisCoordinator.maxConcurrentJobsObserved())
        assertEquals(0, TrackAnalysisCoordinator.currentRunningJobCount())
    }

    @Test
    fun `pauses while interaction active flag is set and resumes after 500ms cooldown`() = runBlocking {
        val trackUri = "content://media/external/audio/media/202"
        TrackAnalysisCoordinator.onTrackStarted(trackUri)
        TrackAnalysisCoordinator.setInteractionActive(true, "library_scroll")

        val jobStarted = AtomicBoolean(false)
        val startedAtMs = CompletableDeferred<Long>()

        val job = launch(Dispatchers.Default) {
            TrackAnalysisCoordinator.runBackgroundSerialized(trackUri) {
                jobStarted.set(true)
                startedAtMs.complete(System.currentTimeMillis())
            }
        }

        // While scrolling/interaction is active, the job must stay paused
        delay(180L)
        assertTrue(TrackAnalysisCoordinator.isInteractionActive())
        assertFalse("Job must not start while interaction is active", jobStarted.get())

        // Release interaction and verify the 500ms resume cooldown is respected
        val releasedAtMs = System.currentTimeMillis()
        TrackAnalysisCoordinator.setInteractionActive(false, "library_scroll")

        delay(200L)
        assertFalse("Job must stay paused during the 500ms cooldown window", jobStarted.get())

        job.join()
        assertTrue("Job must resume and complete after interaction cooldown", jobStarted.get())
        val elapsedSinceRelease = startedAtMs.await() - releasedAtMs
        assertTrue(
            "Expected job to wait ~500ms after interaction stopped, actual=${elapsedSinceRelease}ms",
            elapsedSinceRelease >= 420L
        )
    }

    @Test
    fun `checkpoint pauses in-flight analysis during timeline scrub and resumes after release`() = runBlocking {
        TrackAnalysisCoordinator.resetForTest(
            startupGuardOverrideMs = 0L,
            resumeDelayOverrideMs = 200L
        )
        val trackUri = "content://media/external/audio/media/303"
        TrackAnalysisCoordinator.onTrackStarted(trackUri)

        val stage1Reached = CompletableDeferred<Unit>()
        val proceedToCheckpoint = CompletableDeferred<Unit>()
        val stage2Completed = AtomicBoolean(false)

        val job = launch(Dispatchers.Default) {
            TrackAnalysisCoordinator.runBackgroundSerialized(trackUri) {
                stage1Reached.complete(Unit)
                proceedToCheckpoint.await()
                TrackAnalysisCoordinator.checkpoint()
                stage2Completed.set(true)
            }
        }

        stage1Reached.await()
        // Activate timeline drag before hitting checkpoint
        TrackAnalysisCoordinator.setInteractionActive(true, "timeline_scrub")
        proceedToCheckpoint.complete(Unit)

        delay(150L)
        assertFalse("In-flight job must pause at checkpoint while scrubbing timeline", stage2Completed.get())

        TrackAnalysisCoordinator.setInteractionActive(false, "timeline_scrub")
        job.join()
        assertTrue("In-flight job must resume and finish after scrubbing ends", stage2Completed.get())
    }

    @Test
    fun `aborts stale queued track job when active track changes during interaction pause`() = runBlocking {
        TrackAnalysisCoordinator.resetForTest(
            startupGuardOverrideMs = 0L,
            resumeDelayOverrideMs = 50L
        )
        val oldTrack = "content://media/external/audio/media/401"
        val newTrack = "content://media/external/audio/media/402"
        TrackAnalysisCoordinator.onTrackStarted(oldTrack)
        TrackAnalysisCoordinator.setInteractionActive(true, "library_scroll")

        val executedStaleBody = AtomicBoolean(false)
        val deferred = async(Dispatchers.Default) {
            TrackAnalysisCoordinator.runBackgroundSerialized(oldTrack) {
                executedStaleBody.set(true)
                "done"
            }
        }

        delay(80L)
        TrackAnalysisCoordinator.onTrackStarted(newTrack)
        TrackAnalysisCoordinator.setInteractionActive(false, "library_scroll")

        val result = deferred.await()
        assertNull(result)
        assertFalse(executedStaleBody.get())
    }
}
