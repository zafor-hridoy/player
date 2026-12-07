package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object AlbumArtCache {

    private val memoryCache = ConcurrentHashMap<String, String>()
    private val negativeCache = ConcurrentHashMap.newKeySet<String>()

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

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

    private fun normalizeKey(key: String): String {
        return key.replace("content://media/external_primary/", "content://media/external/")
    }

    fun getCachedFileUri(context: Context, key: String): String? {
        if (key.isBlank()) return null
        val norm = normalizeKey(key)
        memoryCache[norm]?.let { return it }
        val file = coverFileForKey(context, norm)
        if (file.exists() && file.length() > 0L) {
            val uri = Uri.fromFile(file).toString()
            memoryCache[norm] = uri
            return uri
        }
        return null
    }

    suspend fun resolveCoverForTrack(
        context: Context,
        trackUri: String?,
        fallbackArtUri: String?
    ): String? {
        if (trackUri.isNullOrBlank()) return fallbackArtUri
        val norm = normalizeKey(trackUri)
        getCachedFileUri(context, norm)?.let { return it }
        if (negativeCache.contains(norm)) return fallbackArtUri

        return withContext(Dispatchers.IO) {
            val file = coverFileForKey(context, norm)
            if (file.exists() && file.length() > 0L) {
                val uriStr = Uri.fromFile(file).toString()
                memoryCache[norm] = uriStr
                return@withContext uriStr
            }

            // 1. Pure-Kotlin ID3v2 APIC/PIC parser (avoids native MediaMetadataRetrieverJNI error logs)
            val id3Bytes = extractId3EmbeddedArtwork(context, Uri.parse(trackUri))
            if (id3Bytes != null && id3Bytes.isNotEmpty()) {
                runCatching {
                    file.parentFile?.mkdirs()
                    FileOutputStream(file).use { it.write(id3Bytes) }
                    val uriStr = Uri.fromFile(file).toString()
                    memoryCache[norm] = uriStr
                    return@withContext uriStr
                }
            }

            // 2. Android 10+ MediaStore thumbnail loader
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val bitmap = runCatching {
                    context.contentResolver.loadThumbnail(
                        Uri.parse(trackUri),
                        Size(512, 512),
                        null
                    )
                }.getOrNull()
                if (bitmap != null) {
                    runCatching {
                        file.parentFile?.mkdirs()
                        FileOutputStream(file).use { out ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                        }
                        val uriStr = Uri.fromFile(file).toString()
                        memoryCache[norm] = uriStr
                        return@withContext uriStr
                    }
                }
            }

            // 3. Fallback to legacy URI only if readable
            if (!fallbackArtUri.isNullOrBlank()) {
                val canOpen = runCatching {
                    context.contentResolver.openInputStream(Uri.parse(fallbackArtUri))?.use { true } ?: false
                }.getOrDefault(false)
                if (canOpen) {
                    memoryCache[norm] = fallbackArtUri
                    return@withContext fallbackArtUri
                }
            }

            negativeCache.add(norm)
            null
        }
    }

    suspend fun cacheCoverFromYoutubeId(
        context: Context,
        trackUri: String,
        videoId: String
    ): String? = withContext(Dispatchers.IO) {
        val candidates = listOf(
            "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            "https://i.ytimg.com/vi/$videoId/mqdefault.jpg"
        )
        for (url in candidates) {
            val saved = cacheCoverFromUrl(context, trackUri, url)
            if (saved != null) return@withContext saved
        }
        null
    }

    suspend fun cacheCoverFromUrl(
        context: Context,
        trackUri: String,
        imageUrl: String
    ): String? = withContext(Dispatchers.IO) {
        val norm = normalizeKey(trackUri)
        runCatching {
            val req = Request.Builder().url(imageUrl).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val bytes = resp.body?.bytes() ?: return@runCatching null
                if (bytes.isEmpty()) return@runCatching null
                val file = coverFileForKey(context, norm)
                file.parentFile?.mkdirs()
                FileOutputStream(file).use { it.write(bytes) }
                negativeCache.remove(norm)
                val uriStr = Uri.fromFile(file).toString()
                memoryCache[norm] = uriStr
                uriStr
            }
        }.getOrNull()
    }

    private fun extractId3EmbeddedArtwork(context: Context, uri: Uri): ByteArray? {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val header = readExactBytes(stream, 10) ?: return@use null
                if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
                    return@use null
                }
                val majorVersion = header[3].toInt() and 0xFF
                val flags = header[5].toInt() and 0xFF
                val tagSize = synchsafeToInt(header, 6)
                if (tagSize <= 0 || tagSize > 4 * 1024 * 1024) {
                    return@use null
                }

                val tagData = readExactBytes(stream, tagSize) ?: return@use null
                var offset = 0

                // Skip extended header in ID3v2.3 / v2.4 if present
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
            // 3-byte image format ("JPG" / "PNG")
            if (pos + 3 >= end) return null
            pos += 3
        } else {
            // Null-terminated MIME type string
            while (pos < end && data[pos] != 0.toByte()) pos++
            pos++ // skip null
        }

        // Picture type byte
        if (pos >= end) return null
        pos++

        // Null-terminated description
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

    private fun coverFileForKey(context: Context, key: String): File {
        val norm = normalizeKey(key)
        val md = MessageDigest.getInstance("SHA-256").digest(norm.toByteArray())
        val hex = md.take(16).joinToString("") { "%02x".format(it) }
        return File(File(context.filesDir, "covers"), "$hex.jpg")
    }
}
