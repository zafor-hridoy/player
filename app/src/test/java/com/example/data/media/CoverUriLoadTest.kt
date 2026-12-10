package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.example.downloader.DownloadSecurity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoverUriLoadTest {

    private fun writePngFile(file: File, color: Int = Color.rgb(30, 144, 255)) {
        file.parentFile?.mkdirs()
        val bmp = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
    }

    @Test
    fun `artwork URI policy allows local content file and resource URIs while DownloadSecurity validates only web URLs`() {
        val localUris = listOf(
            "content://media/external/audio/albumart/42",
            "content://media/external/audio/media/42",
            "content://com.example.fileprovider/covers_notif/cover_42.webp",
            "file:///data/user/0/com.example/cache/artwork_cache/covers_v4/cover_42.png",
            "android.resource://com.example/drawable/ic_launcher_foreground"
        )
        localUris.forEach { uri ->
            assertTrue("Expected artwork loader to allow local URI: $uri", AlbumArtCache.isAllowedArtworkUri(uri))
            // Confirm DownloadSecurity rejects local schemes because it is reserved for remote downloader HTTP/HTTPS URLs
            assertFalse("DownloadSecurity must remain strict for downloader HTTP(S) URLs: $uri", DownloadSecurity.isSafeHttpUrl(uri))
        }

        // Unsafe / invalid schemes remain rejected everywhere
        assertFalse(AlbumArtCache.isAllowedArtworkUri("javascript:alert(1)"))
        assertFalse(AlbumArtCache.isAllowedArtworkUri("data:image/png;base64,AAAA"))
        assertFalse(AlbumArtCache.isAllowedArtworkUri(""))
        assertFalse(AlbumArtCache.isAllowedArtworkUri(null))
        assertTrue(AlbumArtCache.isAllowedArtworkUri("https://cdn.example.com/cover.jpg"))
    }

    @Test
    fun `resolveCoverForTrack and resolveSmallThumbForTrack load local file URI and cache decodable artwork`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceArt = File(context.cacheDir, "test_cover_input.png")
        writePngFile(sourceArt)
        val trackUri = "content://media/external/audio/media/778899"
        val artUri = Uri.fromFile(sourceArt).toString()

        AlbumArtCache.deleteForTrack(context, trackUri)
        AlbumArtCache.clearNegativeCache()

        val resolvedFull = AlbumArtCache.resolveCoverForTrack(
            context = context,
            trackUri = trackUri,
            fallbackArtUri = artUri
        )
        assertNotNull("Expected cover URI for track with valid local art URI", resolvedFull)
        val fullFile = File(Uri.parse(resolvedFull).path!!)
        assertTrue("Cached full cover file must exist", fullFile.exists() && fullFile.length() > 0L)
        assertNotNull("Cached full cover must decode to Bitmap", BitmapFactory.decodeFile(fullFile.absolutePath))

        val resolvedThumb = AlbumArtCache.resolveSmallThumbForTrack(
            context = context,
            trackUri = trackUri,
            fallbackArtUri = artUri,
            targetPx = 144
        )
        assertNotNull("Expected small thumbnail URI for song row", resolvedThumb)
        val thumbFile = File(Uri.parse(resolvedThumb).path!!)
        assertTrue("Cached small thumb file must exist", thumbFile.exists() && thumbFile.length() > 0L)
        assertNotNull("Cached small thumb must decode to Bitmap", BitmapFactory.decodeFile(thumbFile.absolutePath))

        // Variant content URI (external_primary) resolves consistently to the same cover cache key
        val primaryVariant = "content://media/external_primary/audio/media/778899"
        assertEquals(
            resolvedFull,
            AlbumArtCache.resolveCoverForTrack(context, primaryVariant, artUri)
        )
    }

    @Test
    fun `file_paths xml exposes exact notification and generated artwork cache directories`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val declaredPaths = mutableListOf<Pair<String, String>>()
        context.resources.getXml(R.xml.file_paths).use { parser ->
            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG && parser.name == "cache-path") {
                    val name = parser.getAttributeValue(null, "name").orEmpty()
                    val path = parser.getAttributeValue(null, "path").orEmpty()
                    declaredPaths += name to path
                }
                eventType = parser.next()
            }
        }

        assertEquals(
            setOf(
                "covers_notif" to "artwork_cache/covers_notif_v4/",
                "covers_generated" to "artwork_cache/covers_gen_v4/"
            ),
            declaredPaths.toSet()
        )

        val generatedUri = NowPlayingArtworkProcessor.getOrCreateGeneratedFileProviderUri(
            context = context,
            title = "Aurora",
            isDark = true
        )
        assertTrue(generatedUri.startsWith("content://${context.packageName}.fileprovider/covers_generated/"))
        val genFileName = Uri.parse(generatedUri).lastPathSegment!!
        assertTrue(File(File(context.cacheDir, "artwork_cache/covers_gen_v4"), genFileName).exists())

        val sourceArt = File(context.cacheDir, "test_notif_source.png")
        writePngFile(sourceArt)
        val notifUri = NowPlayingArtworkProcessor.resolveNotificationCoverUri(
            context = context,
            trackUri = "content://media/external/audio/media/4455",
            fallbackArtUri = Uri.fromFile(sourceArt).toString(),
            title = "Aurora",
            isDark = true
        )
        assertTrue(notifUri.startsWith("content://${context.packageName}.fileprovider/covers_notif/"))
        val notifFileName = Uri.parse(notifUri).lastPathSegment!!
        assertTrue(File(File(context.cacheDir, "artwork_cache/covers_notif_v4"), notifFileName).exists())
    }
}
