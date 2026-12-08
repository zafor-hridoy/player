package com.example.playback

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.media.NowPlayingArtworkProcessor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalCoroutinesApi::class)
class MediaSessionArtworkTest {

    @Test
    fun `async artwork applies only when current mediaId still matches`() = runTest {
        val coordinator = MediaSessionArtworkCoordinator(this)
        var currentMediaId: String? = "track_a"
        val applied = mutableListOf<Pair<String, String>>()

        val gate = CompletableDeferred<String>()
        coordinator.prepareArtwork(
            mediaId = "track_a",
            currentMediaIdProvider = { currentMediaId },
            loader = { gate.await() },
            onApply = { id, uri -> applied.add(id to uri) }
        )

        // Transition happens before track_a's loader completes -> stale result must be discarded
        currentMediaId = "track_b"
        coordinator.onTransition()
        gate.complete("content://example.fileprovider/covers_notif_v4/track_a")
        advanceUntilIdle()

        assertTrue(applied.isEmpty())

        // Now load for track_b while currentMediaId remains track_b -> applied cleanly
        coordinator.prepareArtwork(
            mediaId = "track_b",
            currentMediaIdProvider = { currentMediaId },
            loader = { "content://example.fileprovider/covers_notif_v4/track_b" },
            onApply = { id, uri -> applied.add(id to uri) }
        )
        advanceUntilIdle()

        assertEquals(listOf("track_b" to "content://example.fileprovider/covers_notif_v4/track_b"), applied)
    }

    @Test
    fun `stale completion without explicit cancel still discards if player moved on`() = runTest {
        val coordinator = MediaSessionArtworkCoordinator(this)
        var currentMediaId: String? = "song_1"
        val applied = mutableListOf<Pair<String, String>>()

        coordinator.prepareArtwork(
            mediaId = "song_1",
            currentMediaIdProvider = { currentMediaId },
            loader = {
                // Player transitions mid-flight before loader returns
                currentMediaId = "song_2"
                "content://example.fileprovider/covers_notif_v4/song_1"
            },
            onApply = { id, uri -> applied.add(id to uri) }
        )
        advanceUntilIdle()

        assertTrue("Expected stale result to be discarded when mediaId changed", applied.isEmpty())
    }

    @Test
    fun `immediate cover URI is always a song-specific FileProvider generated cover when uncached`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uriA = NowPlayingArtworkProcessor.getImmediateNotificationCoverUri(
            context = context,
            trackKey = "content://media/external/audio/media/9001",
            title = "Aurora",
            isDark = true
        )
        val uriB = NowPlayingArtworkProcessor.getImmediateNotificationCoverUri(
            context = context,
            trackKey = "content://media/external/audio/media/9002",
            title = "Midnight",
            isDark = true
        )

        assertTrue(uriA.startsWith("content://${context.packageName}.fileprovider/"))
        assertTrue(uriB.startsWith("content://${context.packageName}.fileprovider/"))
        assertNotEquals(uriA, uriB)

        // Switching light vs dark theme yields distinct generated covers
        val uriLight = NowPlayingArtworkProcessor.getOrCreateGeneratedFileProviderUri(
            context = context,
            title = "Aurora",
            isDark = false
        )
        assertTrue(uriLight.startsWith("content://${context.packageName}.fileprovider/"))
        assertNotEquals(uriA, uriLight)
        assertFalse(uriA.endsWith(".jpg"))
    }
}
