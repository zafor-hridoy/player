package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object AlbumArtCache {

    private const val CACHE_VERSION = "v4"
    internal const val COVERS_FOLDER = "covers_$CACHE_VERSION"
    internal const val COVERS_THUMB_FOLDER = "covers_thumb_$CACHE_VERSION"
    private const val DEFAULT_SMALL_THUMB_PX = 160
    private const val MAX_ID3_TAG_BYTES = 24 * 1024 * 1024

    private val memoryCache = object : LruCache<String, String>(256) {}
    private val thumbMemoryCache = object : LruCache<String, String>(256) {}
    private val negativeCache = object : LruCache<String, Boolean>(512) {}

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(com.example.downloader.DownloadSecurity.CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(com.example.downloader.DownloadSecurity.READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    fun losslessCompressFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSLESS
        } else {
            Bitmap.CompressFormat.PNG
        }

    fun losslessFileExtension(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) "webp" else "png"

    fun extractYoutubeVideoId(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val host = runCatching { Uri.parse(trimmed).host?.lowercase().orEmpty() }.getOrDefault("")
        val isYoutubeHost = host == "youtu.be" ||
            host.endsWith(".youtu.be") ||
            host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtube-nocookie.com" ||
            host.endsWith(".youtube-nocookie.com")
        if (!isYoutubeHost) return null
        val patterns = listOf(
            Regex("""[?&]v=([0-9A-Za-z_-]{11})(?:[&#]|$)"""),
            Regex("""youtu\.be/([0-9A-Za-z_-]{11})(?:[?&/#]|$)"""),
            Regex("""/(?:shorts|embed|live)/([0-9A-Za-z_-]{11})(?:[?&/#]|$)""")
        )
        for (regex in patterns) {
            val match = regex.find(trimmed)
            if (match != null) return match.groupValues[1]
        }
        return null
    }

    fun deleteForTrack(context: Context, trackUri: String) {
        if (trackUri.isBlank()) return
        com.example.data.model.contentUriVariants(trackUri).forEach { variant ->
            val norm = normalizeKey(variant)
            memoryCache.remove(norm)
            thumbMemoryCache.remove(norm)
            negativeCache.remove(norm)
            runCatching {
                existingCoverFiles(context, norm).forEach { file ->
                    if (file.exists()) file.delete()
                }
                val thumbFile = thumbCoverFileForKey(context, norm)
                if (thumbFile.exists()) thumbFile.delete()
            }
        }
    }

    fun getCandidateCoverFileUris(context: Context, trackUri: String): List<String> {
        if (trackUri.isBlank()) return emptyList()
        val norm = normalizeKey(trackUri)
        val out = LinkedHashSet<String>()
        existingCoverFiles(context, norm).forEach { out.add(Uri.fromFile(it).toString()) }
        out.add(Uri.fromFile(thumbCoverFileForKey(context, norm)).toString())
        return out.toList()
    }

    /**
     * Artwork URI policy: local `content://` (MediaStore, FileProvider, SAF) and `file://`
     * (app-cache / app-files / local audio) URIs are always allowed without web URL validation.
     * Only remote `http://` / `https://` URLs are validated with [DownloadSecurity.isSafeHttpUrl].
     */
    fun isAllowedArtworkUri(uriString: String?): Boolean {
        val trimmed = uriString?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
        return when (parsed.scheme?.lowercase()) {
            "content", "file", "android.resource" -> true
            "http", "https" -> com.example.downloader.DownloadSecurity.isSafeHttpUrl(trimmed)
            else -> false
        }
    }

    fun clearNegativeCache() {
        negativeCache.evictAll()
    }

    private fun normalizeKey(key: String): String {
        return com.example.data.model.canonicalTrackUri(key)
    }

    fun getCachedFileUriMemoryOnly(key: String): String? {
        if (key.isBlank()) return null
        return memoryCache.get(normalizeKey(key))
    }

    fun getCachedSmallThumbUriMemoryOnly(key: String): String? {
        if (key.isBlank()) return null
        val norm = normalizeKey(key)
        return thumbMemoryCache.get(norm) ?: memoryCache.get(norm)
    }

    suspend fun resolveSmallThumbForTrack(
        context: Context,
        trackUri: String?,
        fallbackArtUri: String?,
        targetPx: Int = DEFAULT_SMALL_THUMB_PX
    ): String? {
        if (trackUri.isNullOrBlank()) return fallbackArtUri?.takeIf { isAllowedArtworkUri(it) }
        val norm = normalizeKey(trackUri)
        thumbMemoryCache.get(norm)?.let { cached ->
            val parsed = Uri.parse(cached)
            if (parsed.scheme != "file" || parsed.path?.let { File(it).exists() } == true) {
                return cached
            }
            thumbMemoryCache.remove(norm)
        }
        if (negativeCache.get(norm) == true && fallbackArtUri.isNullOrBlank()) return null

        return withContext(Dispatchers.IO) {
            val thumbFile = thumbCoverFileForKey(context, norm)
            if (thumbFile.exists() && thumbFile.length() > 0L) {
                val uriStr = Uri.fromFile(thumbFile).toString()
                thumbMemoryCache.put(norm, uriStr)
                return@withContext uriStr
            }

            val fullCoverUri = NowPlayingArtworkProcessor.getCroppedCachedFileUriMemoryOnly(norm)
                ?: resolveCoverForTrack(context, trackUri, fallbackArtUri)
                ?: return@withContext null

            val parsedFull = Uri.parse(fullCoverUri)
            val sourcePath = parsedFull.path
            if (parsedFull.scheme == "file" && !sourcePath.isNullOrBlank()) {
                val sourceFile = File(sourcePath)
                if (sourceFile.exists() && sourceFile.length() > 0L) {
                    val safeTargetPx = targetPx.coerceIn(96, 256)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
                    val srcW = bounds.outWidth
                    val srcH = bounds.outHeight
                    if (srcW > 0 && srcH > 0) {
                        if (maxOf(srcW, srcH) <= safeTargetPx) {
                            thumbMemoryCache.put(norm, fullCoverUri)
                            return@withContext fullCoverUri
                        }
                        var sampleSize = 1
                        val minSide = minOf(srcW, srcH)
                        while (minSide / (sampleSize * 2) >= safeTargetPx) {
                            sampleSize *= 2
                        }
                        val decodeOpts = BitmapFactory.Options().apply {
                            inSampleSize = sampleSize
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                        val decoded = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOpts)
                        if (decoded != null) {
                            val cropSide = minOf(decoded.width, decoded.height).coerceAtLeast(1)
                            val cropX = ((decoded.width - cropSide) / 2).coerceAtLeast(0)
                            val cropY = ((decoded.height - cropSide) / 2).coerceAtLeast(0)
                            val square = if (cropX == 0 && cropY == 0 && decoded.width == decoded.height) {
                                decoded
                            } else {
                                Bitmap.createBitmap(decoded, cropX, cropY, cropSide, cropSide)
                            }
                            val thumbBmp = if (square.width > safeTargetPx) {
                                Bitmap.createScaledBitmap(square, safeTargetPx, safeTargetPx, true)
                            } else {
                                square
                            }
                            runCatching { saveLosslessAtomic(thumbBmp, thumbFile) }
                            if (thumbBmp !== square && square !== decoded) square.recycle()
                            if (thumbBmp !== decoded) decoded.recycle()
                            if (!thumbBmp.isRecycled) thumbBmp.recycle()
                            if (thumbFile.exists() && thumbFile.length() > 0L) {
                                val thumbUri = Uri.fromFile(thumbFile).toString()
                                thumbMemoryCache.put(norm, thumbUri)
                                return@withContext thumbUri
                            }
                        }
                    }
                }
            }
            thumbMemoryCache.put(norm, fullCoverUri)
            fullCoverUri
        }
    }

    fun getCachedFileUri(context: Context, key: String): String? {
        if (key.isBlank()) return null
        val norm = normalizeKey(key)
        memoryCache.get(norm)?.let { cached ->
            val parsed = Uri.parse(cached)
            if (parsed.scheme != "file" || parsed.path?.let { File(it).exists() } == true) {
                return cached
            }
            memoryCache.remove(norm)
        }
        val existing = existingCoverFiles(context, norm).firstOrNull { it.exists() && it.length() > 0L }
        if (existing != null) {
            val uri = Uri.fromFile(existing).toString()
            memoryCache.put(norm, uri)
            return uri
        }
        return null
    }

    suspend fun resolveCoverForTrack(
        context: Context,
        trackUri: String?,
        fallbackArtUri: String?
    ): String? {
        if (trackUri.isNullOrBlank()) return fallbackArtUri?.takeIf { isAllowedArtworkUri(it) }
        val norm = normalizeKey(trackUri)
        getCachedFileUri(context, norm)?.let { return it }
        if (negativeCache.get(norm) == true && fallbackArtUri.isNullOrBlank()) return null

        return withContext(Dispatchers.IO) {
            existingCoverFiles(context, norm).firstOrNull { it.exists() && it.length() > 0L }?.let { file ->
                val uriStr = Uri.fromFile(file).toString()
                memoryCache.put(norm, uriStr)
                return@withContext uriStr
            }

            val parsedTrackUri = Uri.parse(trackUri)
            val candidateTrackUris = if (norm != trackUri) {
                listOf(parsedTrackUri, Uri.parse(norm))
            } else {
                listOf(parsedTrackUri)
            }

            // 1. Original full-resolution embedded picture (ID3v2 APIC/PIC first, then MediaMetadataRetriever)
            val embeddedBytes = candidateTrackUris.firstNotNullOfOrNull { candidate ->
                extractOriginalEmbeddedArtwork(context, candidate)
            }
            if (embeddedBytes != null && embeddedBytes.isNotEmpty()) {
                runCatching {
                    val ext = detectImageExtension(embeddedBytes)
                    val outFile = coverFileWithExtension(context, norm, ext)
                    saveBytesAtomic(embeddedBytes, outFile)
                    val uriStr = Uri.fromFile(outFile).toString()
                    negativeCache.remove(norm)
                    memoryCache.put(norm, uriStr)
                    return@withContext uriStr
                }
            }

            // 2. Local fallbackArtUri (e.g. MediaStore content://media/external/audio/albumart/ID or app-cache file://)
            if (!fallbackArtUri.isNullOrBlank() && isAllowedArtworkUri(fallbackArtUri)) {
                val parsedFallback = Uri.parse(fallbackArtUri)
                val validFallbackStream = runCatching {
                    openUriStream(context, parsedFallback)?.use { isValidImageStream(it) } ?: false
                }.getOrDefault(false)
                if (validFallbackStream) {
                    negativeCache.remove(norm)
                    memoryCache.put(norm, fallbackArtUri)
                    return@withContext fallbackArtUri
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && parsedFallback.scheme == "content") {
                    loadMediaStoreThumbnail(context, parsedFallback)?.let { bitmap ->
                        try {
                            val outFile = losslessCoverFileForKey(context, norm)
                            saveLosslessAtomic(bitmap, outFile)
                            val uriStr = Uri.fromFile(outFile).toString()
                            negativeCache.remove(norm)
                            memoryCache.put(norm, uriStr)
                            return@withContext uriStr
                        } catch (_: Throwable) {
                            // Fall through
                        } finally {
                            if (!bitmap.isRecycled) bitmap.recycle()
                        }
                    }
                }
            }

            // 3. Android 10+ MediaStore ContentResolver.loadThumbnail on the audio item itself
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                for (candidate in candidateTrackUris) {
                    if (candidate.scheme != "content") continue
                    val bitmap = loadMediaStoreThumbnail(context, candidate)
                    if (bitmap != null) {
                        try {
                            val outFile = losslessCoverFileForKey(context, norm)
                            saveLosslessAtomic(bitmap, outFile)
                            val uriStr = Uri.fromFile(outFile).toString()
                            negativeCache.remove(norm)
                            memoryCache.put(norm, uriStr)
                            return@withContext uriStr
                        } catch (_: Throwable) {
                            // Fall through
                        } finally {
                            if (!bitmap.isRecycled) bitmap.recycle()
                        }
                    }
                }
            }

            negativeCache.put(norm, true)
            null
        }
    }

    private fun loadMediaStoreThumbnail(context: Context, uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val sizes = arrayOf(Size(1024, 1024), Size(512, 512))
        for (size in sizes) {
            val bmp = runCatching {
                context.contentResolver.loadThumbnail(uri, size, null)
            }.getOrNull()
            if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                return bmp
            }
        }
        return null
    }

    /**
     * Reads the original embedded picture at full resolution via pure-Kotlin ID3v2 APIC/PIC
     * or [MediaMetadataRetriever.getEmbeddedPicture]. Never downscales embedded art.
     */
    fun extractOriginalEmbeddedArtwork(context: Context, uri: Uri): ByteArray? {
        extractId3EmbeddedArtwork(context, uri)?.let { if (it.isNotEmpty()) return it }
        return extractMediaMetadataRetrieverArtwork(context, uri)
    }

    private fun extractMediaMetadataRetrieverArtwork(context: Context, uri: Uri): ByteArray? {
        val mmr = MediaMetadataRetriever()
        return try {
            val setOk = when (uri.scheme) {
                null, "file" -> {
                    val path = uri.path ?: return null
                    if (!File(path).exists()) return null
                    mmr.setDataSource(path)
                    true
                }
                "content" -> {
                    mmr.setDataSource(context, uri)
                    true
                }
                else -> false
            }
            if (!setOk) null else mmr.embeddedPicture?.takeIf { isValidImageBytes(it) }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    /**
     * Crops a bitmap to a centered square (`minOf(width, height)`), removing 16:9 letterbox/side margins.
     */
    internal fun centerCropSquare(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0 || w == h) return bitmap
        val side = minOf(w, h)
        val x = ((w - side) / 2).coerceAtLeast(0)
        val y = ((h - side) / 2).coerceAtLeast(0)
        return Bitmap.createBitmap(bitmap, x, y, side, side)
    }

    suspend fun cacheCoverFromYoutubeId(
        context: Context,
        trackUri: String,
        videoId: String
    ): String? = withContext(Dispatchers.IO) {
        val candidates = listOf(
            "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg",
            "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            "https://i.ytimg.com/vi/$videoId/mqdefault.jpg"
        )
        for (url in candidates) {
            val saved = cacheCoverFromUrl(context, trackUri, url)
            if (saved != null) {
                com.example.diagnostics.AppDiagnosticsLog.log(
                    com.example.diagnostics.DiagCategory.DOWNLOAD,
                    "cover cached domain=${com.example.diagnostics.AppDiagnosticsLog.safeDomain(url)}"
                )
                return@withContext saved
            }
        }
        com.example.diagnostics.AppDiagnosticsLog.log(
            com.example.diagnostics.DiagCategory.DOWNLOAD,
            "cover fetch failed domain=i.ytimg.com"
        )
        null
    }

    /**
     * Caches already-extracted embedded cover bytes into `covers_v4` under the canonical track URI,
     * removing any stale cached cover or small thumb for that track.
     */
    fun cacheEmbeddedArtworkBytes(
        context: Context,
        trackUri: String,
        embeddedBytes: ByteArray?
    ): String? {
        if (trackUri.isBlank() || embeddedBytes == null || embeddedBytes.isEmpty()) return null
        if (!isValidImageBytes(embeddedBytes)) return null
        val norm = normalizeKey(trackUri)
        return runCatching {
            val ext = detectImageExtension(embeddedBytes)
            val outFile = coverFileWithExtension(context, norm, ext)
            existingCoverFiles(context, norm).forEach { existing ->
                if (existing.name != outFile.name && existing.exists()) {
                    existing.delete()
                }
            }
            val thumbFile = thumbCoverFileForKey(context, norm)
            if (thumbFile.exists()) thumbFile.delete()
            thumbMemoryCache.remove(norm)
            saveBytesAtomic(embeddedBytes, outFile)
            negativeCache.remove(norm)
            val uriStr = Uri.fromFile(outFile).toString()
            memoryCache.put(norm, uriStr)
            uriStr
        }.getOrNull()
    }

    /**
     * Caches cover artwork for a newly downloaded audio track.
     * If the downloaded file already contains embedded artwork, caches THAT embedded artwork
     * in `covers_v4` and does NOT overwrite it with a remote thumbnail. Fetches the remote
     * thumbnail only when no embedded artwork is present.
     */
    suspend fun cacheDownloadCoverPreferringEmbedded(
        context: Context,
        trackUri: String,
        embeddedBytes: ByteArray? = null,
        thumbnailUrl: String? = null,
        youtubeVideoId: String? = null,
        remoteFetcher: (suspend (String, String) -> String?)? = null,
        youtubeFetcher: (suspend (String, String) -> String?)? = null
    ): String? = withContext(Dispatchers.IO) {
        val norm = normalizeKey(trackUri)
        val effectiveEmbedded = embeddedBytes?.takeIf { it.isNotEmpty() && isValidImageBytes(it) }
            ?: runCatching { extractOriginalEmbeddedArtwork(context, Uri.parse(norm)) }.getOrNull()
        if (effectiveEmbedded != null && effectiveEmbedded.isNotEmpty()) {
            val saved = cacheEmbeddedArtworkBytes(context, norm, effectiveEmbedded)
            if (saved != null) {
                com.example.diagnostics.AppDiagnosticsLog.log(
                    com.example.diagnostics.DiagCategory.DOWNLOAD,
                    "cover cached source=embedded"
                )
                return@withContext saved
            }
        }

        if (!thumbnailUrl.isNullOrBlank() && com.example.downloader.DownloadSecurity.isSafeHttpUrl(thumbnailUrl)) {
            val saved = if (remoteFetcher != null) {
                remoteFetcher(norm, thumbnailUrl)
            } else {
                cacheCoverFromUrl(context, norm, thumbnailUrl)
            }
            if (saved != null) return@withContext saved
        }
        if (!youtubeVideoId.isNullOrBlank()) {
            return@withContext if (youtubeFetcher != null) {
                youtubeFetcher(norm, youtubeVideoId)
            } else {
                cacheCoverFromYoutubeId(context, norm, youtubeVideoId)
            }
        }
        null
    }

    suspend fun cacheCoverFromUrl(
        context: Context,
        trackUri: String,
        imageUrl: String
    ): String? = withContext(Dispatchers.IO) {
        if (!com.example.downloader.DownloadSecurity.isSafeHttpUrl(imageUrl)) {
            return@withContext null
        }
        val norm = normalizeKey(trackUri)
        runCatching {
            val req = Request.Builder().url(imageUrl).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val bytes = resp.body?.bytes() ?: return@runCatching null
                if (bytes.isEmpty() || !isValidImageBytes(bytes)) return@runCatching null
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
                val square = centerCropSquare(bmp)
                try {
                    val file = losslessCoverFileForKey(context, norm)
                    existingCoverFiles(context, norm).forEach { existing ->
                        if (existing.name != file.name && existing.exists()) {
                            existing.delete()
                        }
                    }
                    val thumbFile = thumbCoverFileForKey(context, norm)
                    if (thumbFile.exists()) thumbFile.delete()
                    thumbMemoryCache.remove(norm)
                    saveLosslessAtomic(square, file)
                    negativeCache.remove(norm)
                    val uriStr = Uri.fromFile(file).toString()
                    memoryCache.put(norm, uriStr)
                    uriStr
                } finally {
                    if (square !== bmp && !square.isRecycled) square.recycle()
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
        }.getOrNull()
    }

    internal fun extractId3EmbeddedArtwork(context: Context, uri: Uri): ByteArray? {
        return runCatching {
            openUriStream(context, uri)?.use { stream ->
                val header = readExactBytes(stream, 10) ?: return@use null
                if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
                    return@use null
                }
                val majorVersion = header[3].toInt() and 0xFF
                val flags = header[5].toInt() and 0xFF
                val tagSize = synchsafeToInt(header, 6)
                if (tagSize <= 0 || tagSize > MAX_ID3_TAG_BYTES) {
                    return@use null
                }

                val tagData = readExactBytes(stream, tagSize) ?: return@use null
                var offset = 0

                if ((flags and 0x40) != 0 && majorVersion >= 3 && offset + 4 <= tagData.size) {
                    val extSize = if (majorVersion == 4) {
                        synchsafeToInt(tagData, offset)
                    } else {
                        bigEndianInt(tagData, offset) + 4
                    }
                    if (extSize > 0) offset += extSize
                }

                if (majorVersion == 2) {
                    while (offset + 6 <= tagData.size) {
                        val f0 = tagData[offset].toInt() and 0xFF
                        if (f0 == 0) break
                        val frameId = String(tagData, offset, 3, Charsets.US_ASCII)
                        val frameSize = ((tagData[offset + 3].toInt() and 0xFF) shl 16) or
                            ((tagData[offset + 4].toInt() and 0xFF) shl 8) or
                            (tagData[offset + 5].toInt() and 0xFF)
                        offset += 6
                        if (frameSize <= 0 || offset + frameSize > tagData.size) break
                        if (frameId == "PIC") {
                            val extracted = parsePicFrame(tagData, offset, frameSize, isV22 = true)
                            if (extracted != null) return@use extracted
                        }
                        offset += frameSize
                    }
                } else if (majorVersion == 3 || majorVersion == 4) {
                    while (offset + 10 <= tagData.size) {
                        val f0 = tagData[offset].toInt() and 0xFF
                        if (f0 == 0) break
                        val frameId = String(tagData, offset, 4, Charsets.US_ASCII)
                        val frameSize = if (majorVersion == 4) {
                            synchsafeToInt(tagData, offset + 4)
                        } else {
                            bigEndianInt(tagData, offset + 4)
                        }
                        offset += 10
                        if (frameSize <= 0 || offset + frameSize > tagData.size) break
                        if (frameId == "APIC") {
                            val extracted = parsePicFrame(tagData, offset, frameSize, isV22 = false)
                            if (extracted != null) return@use extracted
                        }
                        offset += frameSize
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun openUriStream(context: Context, uri: Uri): InputStream? {
        return when (uri.scheme) {
            null, "file" -> {
                val path = uri.path ?: return null
                val file = File(path)
                if (file.exists() && file.isFile) FileInputStream(file) else null
            }
            else -> context.contentResolver.openInputStream(uri)
        }
    }

    private fun parsePicFrame(
        data: ByteArray,
        start: Int,
        length: Int,
        isV22: Boolean
    ): ByteArray? {
        if (length < 8) return null
        val end = start + length
        var pos = start
        val encoding = data[pos].toInt() and 0xFF
        pos++

        if (isV22) {
            if (pos + 3 >= end) return null
            pos += 3
        } else {
            while (pos < end && data[pos] != 0.toByte()) pos++
            pos++
        }

        if (pos >= end) return null
        pos++

        if (encoding == 1 || encoding == 2) {
            while (pos + 1 < end && !(data[pos] == 0.toByte() && data[pos + 1] == 0.toByte())) {
                pos += 2
            }
            pos += 2
        } else {
            while (pos < end && data[pos] != 0.toByte()) pos++
            pos++
        }

        if (pos >= end) return null
        val candidate = data.copyOfRange(pos, end)
        return if (isValidImageBytes(candidate)) candidate else null
    }

    private fun isValidImageBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 16) return false
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        return opts.outWidth > 0 && opts.outHeight > 0
    }

    private fun isValidImageStream(stream: InputStream): Boolean {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(stream, null, opts)
        return opts.outWidth > 0 && opts.outHeight > 0
    }

    private fun detectImageExtension(bytes: ByteArray): String {
        if (bytes.size >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8 &&
            (bytes[2].toInt() and 0xFF) == 0xFF
        ) {
            return "jpg"
        }
        if (bytes.size >= 8 &&
            (bytes[0].toInt() and 0xFF) == 0x89 &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'N'.code.toByte() &&
            bytes[3] == 'G'.code.toByte()
        ) {
            return "png"
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return "webp"
        }
        return "img"
    }

    private fun readExactBytes(stream: InputStream, count: Int): ByteArray? {
        val out = ByteArray(count)
        var readTotal = 0
        while (readTotal < count) {
            val r = stream.read(out, readTotal, count - readTotal)
            if (r <= 0) break
            readTotal += r
        }
        return if (readTotal == count) out else if (readTotal > 10) out.copyOf(readTotal) else null
    }

    private fun synchsafeToInt(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0x7F) shl 21) or
            ((buf[offset + 1].toInt() and 0x7F) shl 14) or
            ((buf[offset + 2].toInt() and 0x7F) shl 7) or
            (buf[offset + 3].toInt() and 0x7F)
    }

    private fun bigEndianInt(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 24) or
            ((buf[offset + 1].toInt() and 0xFF) shl 16) or
            ((buf[offset + 2].toInt() and 0xFF) shl 8) or
            (buf[offset + 3].toInt() and 0xFF)
    }

    private fun saveLosslessAtomic(bitmap: Bitmap, target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(tmp).use { out ->
            bitmap.compress(losslessCompressFormat(), 100, out)
        }
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    private fun saveBytesAtomic(bytes: ByteArray, target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
        }
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    private fun hashKey(key: String): String {
        val norm = normalizeKey(key)
        val md = MessageDigest.getInstance("SHA-256").digest(norm.toByteArray())
        return md.take(16).joinToString("") { "%02x".format(it) }
    }

    private fun losslessCoverFileForKey(context: Context, key: String): File {
        val hex = hashKey(key)
        return File(File(context.filesDir, COVERS_FOLDER), "$hex.${losslessFileExtension()}")
    }

    private fun thumbCoverFileForKey(context: Context, key: String): File {
        val hex = hashKey(key)
        return File(File(context.filesDir, COVERS_THUMB_FOLDER), "$hex.${losslessFileExtension()}")
    }

    private fun coverFileWithExtension(context: Context, key: String, ext: String): File {
        val hex = hashKey(key)
        return File(File(context.filesDir, COVERS_FOLDER), "$hex.$ext")
    }

    private fun existingCoverFiles(context: Context, key: String): List<File> {
        val hex = hashKey(key)
        val dir = File(context.filesDir, COVERS_FOLDER)
        return listOf(
            File(dir, "$hex.jpg"),
            File(dir, "$hex.png"),
            File(dir, "$hex.webp"),
            File(dir, "$hex.img"),
            File(dir, "$hex.${losslessFileExtension()}")
        ).distinctBy { it.name }
    }
}
