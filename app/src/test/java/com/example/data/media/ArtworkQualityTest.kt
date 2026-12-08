package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ArtworkQualityTest {

    private fun createDetailedBitmap(width: Int, height: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint()
        for (y in 0 until height step 8) {
            for (x in 0 until width step 8) {
                paint.color = Color.rgb((x * 3) % 256, (y * 5) % 256, ((x + y) * 7) % 256)
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + 8).toFloat(), (y + 8).toFloat(), paint)
            }
        }
        return bmp
    }

    @Test
    fun `stripLetterboxAndCenterSquare preserves resolution up to 1440px and crops uniform borders`() {
        val src = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(src)
        canvas.drawColor(Color.BLACK)
        val innerPaint = Paint().apply { color = Color.rgb(180, 90, 40) }
        // Draw detailed non-uniform inner square so top/bottom/sides are clearly content
        for (y in 100 until 1100 step 20) {
            for (x in 300 until 1300 step 20) {
                innerPaint.color = Color.rgb((x + y) % 255, (x * 2) % 255, (y * 3) % 255)
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + 20).toFloat(), (y + 20).toFloat(), innerPaint)
            }
        }

        val cropped = NowPlayingArtworkProcessor.stripLetterboxAndCenterSquare(src)
        assertEquals(cropped.width, cropped.height)
        assertTrue(cropped.width <= NowPlayingArtworkProcessor.MAX_CROPPED_DIM)
        assertTrue(cropped.width > 900)
        src.recycle()
        cropped.recycle()
    }

    @Test
    fun `upscaleSmallSourceOnce upscales only sources smaller than 500px and never sharpens sources 500px or larger`() {
        val small = createDetailedBitmap(256, 256)
        val upscaled = NowPlayingArtworkProcessor.upscaleSmallSourceOnce(
            source = small,
            origShorterSide = 256,
            targetSizePx = 720
        )
        assertNotSame(small, upscaled)
        assertEquals(720, upscaled.width)
        assertEquals(720, upscaled.height)

        val large = createDetailedBitmap(600, 600)
        val untouched = NowPlayingArtworkProcessor.upscaleSmallSourceOnce(
            source = large,
            origShorterSide = 600,
            targetSizePx = 1024
        )
        assertSame(large, untouched)

        small.recycle()
        upscaled.recycle()
        large.recycle()
    }

    @Test
    fun `notification bitmap outputs 1024px for large and small sources and keeps 500 to 1023px at source size`() {
        val big = createDetailedBitmap(1440, 1440)
        val notifBig = NowPlayingArtworkProcessor.buildNotificationBitmap(big, origShorterSide = 1440)
        assertEquals(1024, notifBig.width)
        assertEquals(1024, notifBig.height)

        val medium = createDetailedBitmap(640, 640)
        val notifMed = NowPlayingArtworkProcessor.buildNotificationBitmap(medium, origShorterSide = 640)
        assertEquals(640, notifMed.width)
        assertEquals(640, notifMed.height)

        val small = createDetailedBitmap(300, 300)
        val notifSmall = NowPlayingArtworkProcessor.buildNotificationBitmap(small, origShorterSide = 300)
        assertEquals(1024, notifSmall.width)
        assertEquals(1024, notifSmall.height)

        big.recycle()
        notifBig.recycle()
        medium.recycle()
        notifMed.recycle()
        small.recycle()
        notifSmall.recycle()
    }

    @Test
    fun `cached artwork and notification FileProvider cover use lossless v4 storage never JPEG`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceFile = File(context.cacheDir, "hd_test_source.png")
        val srcBmp = createDetailedBitmap(700, 700)
        FileOutputStream(sourceFile).use { out ->
            srcBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        srcBmp.recycle()

        val sourceUri = Uri.fromFile(sourceFile).toString()
        val trackUri = "content://media/external/audio/media/88421"

        val bundle = NowPlayingArtworkProcessor.loadOrProcess(
            context = context,
            trackUri = trackUri,
            fallbackArtUri = sourceUri
        )
        assertTrue(bundle.hasCoverArt)
        assertEquals(700, NowPlayingArtworkProcessor.getOrigMinDim(context, trackUri))

        val cachedCropped = NowPlayingArtworkProcessor.getCachedCroppedFile(context, trackUri)
        assertTrue(cachedCropped != null && cachedCropped.exists())
        assertFalse(cachedCropped!!.name.endsWith(".jpg", ignoreCase = true))
        val decodedCached = BitmapFactory.decodeFile(cachedCropped.absolutePath)
        assertEquals(700, decodedCached.width)
        decodedCached.recycle()

        val notifUri = NowPlayingArtworkProcessor.resolveNotificationCoverUri(
            context = context,
            trackUri = trackUri,
            fallbackArtUri = sourceUri,
            title = "HD Track",
            isDark = true
        )
        assertTrue(notifUri.startsWith("content://${context.packageName}.fileprovider/"))
        assertFalse(notifUri.endsWith(".jpg", ignoreCase = true))

        sourceFile.delete()
        NowPlayingArtworkProcessor.deleteForTrack(context, trackUri)
    }
}
