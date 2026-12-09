package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AudioTrack
import com.example.playback.QueueMediaItemBuilder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArtworkFileProviderTest {

    private fun createSquareCoverFile(context: Context, name: String): File {
        val dir = File(context.filesDir, "test_art_sources").apply { mkdirs() }
        val file = File(dir, name)
        val bmp = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.rgb(42, 128, 210))
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
        return file
    }

    @Test
    fun `deterministic artworkUri resolves through FileProvider to a real file inside allowed cache-path`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceArt = createSquareCoverFile(context, "track_cover.png")
        val trackUri = "content://media/external/audio/media/90123"
        val track = AudioTrack(
            id = 90123L,
            contentUri = trackUri,
            title = "Midnight Echo",
            artist = "Encorde Artist",
            album = "Night",
            folderName = "Music",
            mimeType = "audio/mpeg",
            durationMs = 200_000L,
            sizeBytes = 4_000_000L,
            albumArtUri = Uri.fromFile(sourceArt).toString(),
            dateAddedSec = 1_700_000_000L,
            displayTitle = "Midnight Echo",
            displayArtist = "Encorde Artist"
        )

        // 1. Deterministic artworkUri built by QueueMediaItemBuilder (zero disk I/O)
        val mediaItem = QueueMediaItemBuilder(context.packageName).buildMediaItem(track, "library")
        val deterministicUri = mediaItem.mediaMetadata.artworkUri?.toString()
            ?: error("MediaItem must carry deterministic artworkUri")

        assertTrue(
            "Deterministic URI must target FileProvider covers_notif alias: $deterministicUri",
            deterministicUri.startsWith("content://${context.packageName}.fileprovider/covers_notif/")
        )

        // 2. Resolving notification cover materializes the file under cacheDir/artwork_cache/covers_notif_v4/
        val resolvedUri = NowPlayingArtworkProcessor.resolveNotificationCoverUri(
            context = context,
            trackUri = trackUri,
            fallbackArtUri = track.albumArtUri,
            title = track.displayTitle,
            isDark = true
        )
        assertEquals(
            "Deterministic artworkUri must exactly match resolved FileProvider URI",
            deterministicUri,
            resolvedUri
        )

        // 3. Verify backing file exists inside the exact cache-path declared in res/xml/file_paths.xml
        val fileName = Uri.parse(deterministicUri).lastPathSegment
            ?: error("Missing filename segment in $deterministicUri")
        val allowedNotifDir = File(File(context.cacheDir, "artwork_cache"), "covers_notif_v4")
        val backingFile = File(allowedNotifDir, fileName)
        assertTrue(
            "Expected FileProvider backing file at ${backingFile.absolutePath}",
            backingFile.exists() && backingFile.length() > 0L
        )
        assertTrue(
            "Backing file must remain confined inside cacheDir/artwork_cache/",
            backingFile.canonicalPath.startsWith(File(context.cacheDir, "artwork_cache").canonicalPath + File.separator)
        )

        // 4. Simulate Android clearing the app cacheDir -> cover must regenerate automatically
        assertTrue("Failed to simulate OS cache eviction", backingFile.delete())
        assertTrue(!backingFile.exists())

        val regeneratedUri = NowPlayingArtworkProcessor.resolveNotificationCoverUri(
            context = context,
            trackUri = trackUri,
            fallbackArtUri = track.albumArtUri,
            title = track.displayTitle,
            isDark = true
        )
        assertEquals(deterministicUri, regeneratedUri)
        assertTrue(
            "Cover file must be automatically regenerated after cacheDir eviction",
            backingFile.exists() && backingFile.length() > 0L
        )
    }

    @Test
    fun `toFileProviderUri rejects files outside cacheDir artwork_cache`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val outsideFile = File(context.filesDir, "private_data.txt").apply {
            writeText("secret")
        }
        try {
            NowPlayingArtworkProcessor.toFileProviderUri(context, outsideFile)
            fail("Expected IllegalArgumentException for file outside cacheDir/artwork_cache")
        } catch (_: IllegalArgumentException) {
            // expected
        } finally {
            outsideFile.delete()
        }
    }
}
