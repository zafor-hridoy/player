package com.example.downloader

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.media.AlbumArtCache
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadEnhancementsTest {

    @Test
    fun `sanitizeFileName replaces pipe with spaced dash`() {
        val cleaned = DownloadSecurity.sanitizeFileName(
            rawName = "Murtaza Qizilbash | Tum.mp3",
            mimeType = "audio/mpeg"
        )
        assertEquals("Murtaza Qizilbash - Tum.mp3", cleaned)
    }

    @Test
    fun `resolveSaveMetadata parses title and artist and formats Artist - Title filename`() {
        val resolved = DownloadCaptureManager.resolveSaveMetadata(
            candidateTitle = "Murtaza Qizilbash | Tum | Official Audio",
            fallbackName = "track.mp3",
            ext = "mp3",
            mimeType = "audio/mpeg"
        )
        assertEquals("Tum", resolved.mediaTitle)
        assertEquals("Murtaza Qizilbash", resolved.mediaArtist)
        assertEquals("Murtaza Qizilbash - Tum.mp3", resolved.fileName)
    }

    @Test
    fun `buildNativeFetchRequest attaches WebView UA, cookies, Referer, and Origin`() {
        val req = DownloadCaptureManager.buildNativeFetchRequest(
            url = "https://cdn.converter.example/download/file.mp3".toHttpUrl(),
            userAgent = "Mozilla/5.0 (Linux; Android 14) Chrome/126.0",
            refererUrl = "https://converter.example/en/watch?v=123",
            cookies = "cf_clearance=abc; sid=456"
        )
        assertEquals("Mozilla/5.0 (Linux; Android 14) Chrome/126.0", req.header("User-Agent"))
        assertEquals("cf_clearance=abc; sid=456", req.header("Cookie"))
        assertEquals("https://converter.example/en/watch?v=123", req.header("Referer"))
        assertEquals("https://converter.example", req.header("Origin"))
    }

    @Test
    fun `centerCropSquare crops 16x9 YouTube thumbnail to centered square without black bars`() {
        val wide = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        // Paint outer left/right edges black and the center 720x720 square red
        wide.eraseColor(Color.BLACK)
        for (x in 280 until 1000) {
            for (y in 0 until 720) {
                wide.setPixel(x, y, Color.RED)
            }
        }
        val cropped = AlbumArtCache.centerCropSquare(wide)
        assertEquals(720, cropped.width)
        assertEquals(720, cropped.height)
        assertEquals(Color.RED, cropped.getPixel(0, 0))
        assertEquals(Color.RED, cropped.getPixel(360, 360))
        assertEquals(Color.RED, cropped.getPixel(719, 719))
        assertTrue(cropped !== wide)
        cropped.recycle()
        wide.recycle()
    }
}
