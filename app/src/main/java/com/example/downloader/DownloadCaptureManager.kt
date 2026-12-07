package com.example.downloader

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import com.example.data.media.AlbumArtCache
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

data class DownloadCompletedEvent(
    val id: String,
    val fileName: String,
    val savedUri: String,
    val sourceUrl: String
)

class DownloadCaptureManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val okHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private val _completedEvents = MutableSharedFlow<DownloadCompletedEvent>(extraBufferCapacity = 8)
    val completedEvents: SharedFlow<DownloadCompletedEvent> = _completedEvents.asSharedFlow()

    fun enqueueHttpDownload(
        url: String,
        userAgent: String,
        contentDisposition: String?,
        mimeType: String?,
        refererUrl: String?,
        preferredTitle: String? = null,
        youtubeVideoId: String? = null,
        isExplicitDownload: Boolean = true
    ) {
        if (url.startsWith("blob:", ignoreCase = true)) {
            return
        }
        val taskId = UUID.randomUUID().toString()
        val initialGuess = preferredTitle?.takeIf { it.isNotBlank() }?.let { "$it.mp3" }
            ?: URLUtil.guessFileName(url, contentDisposition, mimeType ?: "audio/mpeg")
        val guessedName = sanitizeAudioFileName(initialGuess, mimeType)

        if (isExplicitDownload) {
            upsertTask(
                DownloadTask(
                    id = taskId,
                    fileName = guessedName,
                    progressPercent = 0,
                    status = DownloadStatus.DOWNLOADING
                )
            )
        }

        scope.launch {
            runCatching {
                val cookies = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent.ifBlank { "Mozilla/5.0 (Linux; Android 14)" })
                    .header("Accept", "audio/*, application/octet-stream;q=0.9, */*;q=0.5")
                    .header("Accept-Encoding", "identity")
                if (!cookies.isNullOrBlank()) {
                    reqBuilder.header("Cookie", cookies)
                }
                if (!refererUrl.isNullOrBlank()) {
                    reqBuilder.header("Referer", refererUrl)
                }

                okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("HTTP ${response.code}")
                    }
                    val body = response.body ?: error("Empty download response")
                    val serverDisposition = response.header("Content-Disposition") ?: contentDisposition
                    val serverMime = response.header("Content-Type") ?: mimeType

                    // Guard against obvious HTML/JSON/image webpages before peeking actual bytes
                    val lowerMime = serverMime?.lowercase().orEmpty()
                    if (lowerMime.contains("text/html") ||
                        lowerMime.contains("application/json") ||
                        lowerMime.startsWith("image/")
                    ) {
                        if (!isExplicitDownload) return@launch
                        error("Converter returned non-audio content ($lowerMime)")
                    }

                    // Peek first 32 bytes to verify true audio container format & reject hidden HTML/JSON error pages
                    val bufferedStream = BufferedInputStream(body.byteStream(), 32 * 1024)
                    bufferedStream.mark(64)
                    val headerPeek = ByteArray(32)
                    val peekRead = bufferedStream.read(headerPeek)
                    bufferedStream.reset()

                    if (peekRead <= 0) {
                        error("Downloaded audio stream was empty")
                    }
                    if (looksLikeTextOrHtml(headerPeek, peekRead)) {
                        if (!isExplicitDownload) return@launch
                        error("Converter returned a webpage instead of an audio stream")
                    }

                    val detectedFormat = detectAudioFormatFromMagic(headerPeek, peekRead)

                    if (!isExplicitDownload) {
                        upsertTask(
                            DownloadTask(
                                id = taskId,
                                fileName = guessedName,
                                progressPercent = 0,
                                status = DownloadStatus.DOWNLOADING
                            )
                        )
                    }

                    val rawGuessed = URLUtil.guessFileName(url, serverDisposition, detectedFormat?.mime ?: serverMime)
                    val preferredBase = preferredTitle?.takeIf { it.isNotBlank() }
                    val chosenName = if (preferredBase != null &&
                        (rawGuessed.startsWith("download", true) || rawGuessed.length > 80 || !rawGuessed.contains("."))
                    ) {
                        val ext = detectedFormat?.ext ?: extensionFromMime(serverMime)
                        "$preferredBase.$ext"
                    } else {
                        rawGuessed
                    }

                    val finalName = sanitizeAudioFileName(
                        rawName = chosenName,
                        mimeType = detectedFormat?.mime ?: serverMime,
                        forcedExt = detectedFormat?.ext
                    )
                    updateTask(taskId) { it.copy(fileName = finalName) }

                    val totalBytes = body.contentLength()
                    val resolvedMime = detectedFormat?.mime ?: normalizeAudioMime(finalName, serverMime)
                    val savedUri = writeStreamToMusicMediaStore(
                        fileName = finalName,
                        mimeType = resolvedMime,
                        totalBytes = totalBytes,
                        inputStream = bufferedStream,
                        onProgress = { pct ->
                            updateTask(taskId) { it.copy(progressPercent = pct) }
                        }
                    )

                    if (!youtubeVideoId.isNullOrBlank()) {
                        AlbumArtCache.cacheCoverFromYoutubeId(context, savedUri, youtubeVideoId)
                    }

                    updateTask(taskId) {
                        it.copy(
                            fileName = finalName,
                            progressPercent = 100,
                            status = DownloadStatus.SAVED,
                            savedUri = savedUri
                        )
                    }
                    _completedEvents.tryEmit(
                        DownloadCompletedEvent(
                            id = taskId,
                            fileName = finalName,
                            savedUri = savedUri,
                            sourceUrl = url
                        )
                    )
                }
            }.onFailure { err ->
                if (isExplicitDownload) {
                    updateTask(taskId) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            errorMessage = err.localizedMessage ?: "Download failed"
                        )
                    }
                }
            }
        }
    }

    fun saveBase64Blob(
        base64Payload: String,
        suggestedName: String?,
        mimeType: String?,
        youtubeVideoId: String? = null
    ) {
        val taskId = UUID.randomUUID().toString()
        val finalName = sanitizeAudioFileName(suggestedName ?: "track_${System.currentTimeMillis()}.mp3", mimeType)
        upsertTask(
            DownloadTask(
                id = taskId,
                fileName = finalName,
                progressPercent = 25,
                status = DownloadStatus.DOWNLOADING
            )
        )

        scope.launch {
            runCatching {
                val pureBase64 = base64Payload.substringAfter("base64,", base64Payload)
                val bytes = Base64.decode(pureBase64, Base64.DEFAULT)
                if (bytes.isEmpty() || looksLikeTextOrHtml(bytes, bytes.size)) {
                    error("Captured audio payload was empty or invalid")
                }
                val detected = detectAudioFormatFromMagic(bytes, bytes.size)
                val resolvedName = sanitizeAudioFileName(
                    rawName = suggestedName ?: "track_${System.currentTimeMillis()}.${detected?.ext ?: "mp3"}",
                    mimeType = detected?.mime ?: mimeType,
                    forcedExt = detected?.ext
                )
                val resolvedMime = detected?.mime ?: normalizeAudioMime(resolvedName, mimeType)
                updateTask(taskId) { it.copy(fileName = resolvedName) }
                val savedUri = bytes.inputStream().use { stream ->
                    writeStreamToMusicMediaStore(
                        fileName = resolvedName,
                        mimeType = resolvedMime,
                        totalBytes = bytes.size.toLong(),
                        inputStream = stream,
                        onProgress = { pct ->
                            updateTask(taskId) { it.copy(progressPercent = pct) }
                        }
                    )
                }
                if (!youtubeVideoId.isNullOrBlank()) {
                    AlbumArtCache.cacheCoverFromYoutubeId(context, savedUri, youtubeVideoId)
                }
                updateTask(taskId) {
                    it.copy(
                        progressPercent = 100,
                        status = DownloadStatus.SAVED,
                        savedUri = savedUri
                    )
                }
                _completedEvents.tryEmit(
                    DownloadCompletedEvent(
                        id = taskId,
                        fileName = resolvedName,
                        savedUri = savedUri,
                        sourceUrl = "portal-blob"
                    )
                )
            }.onFailure { err ->
                updateTask(taskId) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        errorMessage = err.localizedMessage ?: "Failed to save audio blob"
                    )
                }
            }
        }
    }

    private fun writeStreamToMusicMediaStore(
        fileName: String,
        mimeType: String,
        totalBytes: Long,
        inputStream: java.io.InputStream,
        onProgress: (Int) -> Unit
    ): String {
        val resolver = context.contentResolver
        val buffer = ByteArray(16 * 1024)
        var downloaded = 0L
        var lastPct = -1

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.TITLE, fileName.substringBeforeLast('.'))
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/PulseWave")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val itemUri = resolver.insert(collection, values)
                ?: error("Could not create MediaStore audio entry")

            try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    while (true) {
                        val read = inputStream.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0L) {
                            val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                    out.flush()
                } ?: error("Failed to open output stream")

                if (downloaded <= 0L) {
                    error("Downloaded audio stream was empty")
                }

                val doneValues = ContentValues().apply {
                    put(MediaStore.Audio.Media.IS_PENDING, 0)
                }
                resolver.update(itemUri, doneValues, null, null)
                return itemUri.toString()
            } catch (t: Throwable) {
                resolver.delete(itemUri, null, null)
                throw t
            }
        } else {
            val musicDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "PulseWave"
            )
            if (!musicDir.exists() && !musicDir.mkdirs()) {
                val fallbackDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "PulseWave")
                fallbackDir.mkdirs()
            }
            val targetDir = if (musicDir.exists() && musicDir.canWrite()) {
                musicDir
            } else {
                File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "PulseWave").apply { mkdirs() }
            }
            val targetFile = File(targetDir, fileName)
            FileOutputStream(targetFile).use { out ->
                while (true) {
                    val read = inputStream.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    downloaded += read
                    if (totalBytes > 0L) {
                        val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }
                out.flush()
            }
            if (downloaded <= 0L) {
                targetFile.delete()
                error("Downloaded audio stream was empty")
            }
            MediaScannerConnection.scanFile(
                context,
                arrayOf(targetFile.absolutePath),
                arrayOf(mimeType),
                null
            )
            return Uri.fromFile(targetFile).toString()
        }
    }

    private data class DetectedAudioFormat(val ext: String, val mime: String)

    private fun looksLikeTextOrHtml(bytes: ByteArray, length: Int): Boolean {
        val snippet = String(bytes, 0, length.coerceAtMost(32), Charsets.US_ASCII).trimStart().lowercase()
        return snippet.startsWith("<!doctype") ||
            snippet.startsWith("<html") ||
            snippet.startsWith("<head") ||
            snippet.startsWith("<script") ||
            snippet.startsWith("{\"") ||
            snippet.startsWith("[{\"")
    }

    private fun detectAudioFormatFromMagic(bytes: ByteArray, length: Int): DetectedAudioFormat? {
        if (length < 4) return null
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF

        // ID3v2 tag header ("ID3") or raw MPEG audio frame sync (0xFF 0xE0..0xFF)
        if ((b0 == 0x49 && b1 == 0x44 && b2 == 0x33) || (b0 == 0xFF && (b1 and 0xE0) == 0xE0)) {
            return DetectedAudioFormat("mp3", "audio/mpeg")
        }
        // ISO BMFF / MP4 / M4A ("....ftyp")
        if (length >= 8 && bytes[4] == 'f'.code.toByte() && bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() && bytes[7] == 'p'.code.toByte()
        ) {
            return DetectedAudioFormat("m4a", "audio/mp4")
        }
        // Ogg ("OggS")
        if (b0 == 0x4F && b1 == 0x67 && b2 == 0x67 && b3 == 0x53) {
            return DetectedAudioFormat("ogg", "audio/ogg")
        }
        // FLAC ("fLaC")
        if (b0 == 0x66 && b1 == 0x4C && b2 == 0x61 && b3 == 0x43) {
            return DetectedAudioFormat("flac", "audio/flac")
        }
        // WAV ("RIFF....WAVE")
        if (length >= 12 && b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() && bytes[11] == 'E'.code.toByte()
        ) {
            return DetectedAudioFormat("wav", "audio/wav")
        }
        // Matroska / WebM EBML header (0x1A 0x45 0xDF 0xA3)
        if (b0 == 0x1A && b1 == 0x45 && b2 == 0xDF && b3 == 0xA3) {
            return DetectedAudioFormat("webm", "audio/webm")
        }
        return null
    }

    private fun extensionFromMime(mimeType: String?): String {
        return when {
            mimeType?.contains("mp4", true) == true || mimeType?.contains("m4a", true) == true || mimeType?.contains("aac", true) == true -> "m4a"
            mimeType?.contains("webm", true) == true -> "webm"
            mimeType?.contains("ogg", true) == true || mimeType?.contains("opus", true) == true -> "ogg"
            mimeType?.contains("wav", true) == true -> "wav"
            mimeType?.contains("flac", true) == true -> "flac"
            else -> "mp3"
        }
    }

    private fun sanitizeAudioFileName(
        rawName: String,
        mimeType: String?,
        forcedExt: String? = null
    ): String {
        val cleaned = rawName
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { "PulseWave_${System.currentTimeMillis()}.${forcedExt ?: "mp3"}" }
        val base = cleaned.substringBeforeLast('.').ifBlank { "PulseWave_${System.currentTimeMillis()}" }
        if (forcedExt != null) {
            return "$base.$forcedExt"
        }
        val lower = cleaned.lowercase()
        val hasAudioExt = lower.endsWith(".mp3") || lower.endsWith(".m4a") ||
            lower.endsWith(".aac") || lower.endsWith(".ogg") ||
            lower.endsWith(".wav") || lower.endsWith(".flac") || lower.endsWith(".webm")
        if (hasAudioExt) return cleaned
        return "$base.${extensionFromMime(mimeType)}"
    }

    private fun normalizeAudioMime(fileName: String, mimeType: String?): String {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".mp3") -> "audio/mpeg"
            lower.endsWith(".m4a") -> "audio/mp4"
            lower.endsWith(".ogg") -> "audio/ogg"
            lower.endsWith(".wav") -> "audio/wav"
            lower.endsWith(".flac") -> "audio/flac"
            lower.endsWith(".webm") -> "audio/webm"
            mimeType?.startsWith("audio/") == true -> mimeType
            else -> "audio/mpeg"
        }
    }

    private fun upsertTask(task: DownloadTask) {
        _tasks.update { list -> listOf(task) + list }
    }

    private fun updateTask(id: String, transform: (DownloadTask) -> DownloadTask) {
        _tasks.update { list ->
            list.map { if (it.id == id) transform(it) else it }
        }
    }
}
