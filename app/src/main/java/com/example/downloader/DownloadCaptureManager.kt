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
import java.io.File
import java.io.FileOutputStream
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
                    val serverMime = response.header("Content-Type") ?: mimeType ?: "audio/mpeg"

                    // Guard against accidentally saving an HTML webpage/ad instead of audio
                    if (serverMime.contains("text/html", ignoreCase = true)) {
                        if (!isExplicitDownload) return@launch
                        error("Converter returned a webpage instead of an audio stream")
                    }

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

                    val rawGuessed = URLUtil.guessFileName(url, serverDisposition, serverMime)
                    val chosenName = if (!preferredTitle.isNullOrBlank() &&
                        (rawGuessed.startsWith("download", true) || rawGuessed.length > 80 || !rawGuessed.contains("."))
                    ) {
                        "$preferredTitle.mp3"
                    } else {
                        rawGuessed
                    }

                    val finalName = sanitizeAudioFileName(chosenName, serverMime)
                    updateTask(taskId) { it.copy(fileName = finalName) }

                    val totalBytes = body.contentLength()
                    val resolvedMime = normalizeAudioMime(finalName, serverMime)
                    val savedUri = writeStreamToMusicMediaStore(
                        fileName = finalName,
                        mimeType = resolvedMime,
                        totalBytes = totalBytes,
                        inputStream = body.byteStream(),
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
                val resolvedMime = normalizeAudioMime(finalName, mimeType)
                val savedUri = bytes.inputStream().use { stream ->
                    writeStreamToMusicMediaStore(
                        fileName = finalName,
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
                        fileName = finalName,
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

                val doneValues = ContentValues().apply {
                    put(MediaStore.Audio.Media.IS_PENDING, 0)
                }
                resolver.update(itemUri, doneValues, null, null)
                return itemUri.toString().replace(
                    "content://media/external_primary/",
                    "content://media/external/"
                )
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
            MediaScannerConnection.scanFile(
                context,
                arrayOf(targetFile.absolutePath),
                arrayOf(mimeType),
                null
            )
            return Uri.fromFile(targetFile).toString()
        }
    }

    private fun sanitizeAudioFileName(rawName: String, mimeType: String?): String {
        val cleaned = rawName
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { "PulseWave_${System.currentTimeMillis()}.mp3" }
        val lower = cleaned.lowercase()
        val hasAudioExt = lower.endsWith(".mp3") || lower.endsWith(".m4a") ||
            lower.endsWith(".aac") || lower.endsWith(".ogg") ||
            lower.endsWith(".wav") || lower.endsWith(".flac")
        if (hasAudioExt) return cleaned
        val base = cleaned.substringBeforeLast('.').ifBlank { "PulseWave_${System.currentTimeMillis()}" }
        val ext = when {
            mimeType?.contains("mp4", true) == true || mimeType?.contains("m4a", true) == true -> "m4a"
            mimeType?.contains("ogg", true) == true -> "ogg"
            mimeType?.contains("wav", true) == true -> "wav"
            else -> "mp3"
        }
        return "$base.$ext"
    }

    private fun normalizeAudioMime(fileName: String, mimeType: String?): String {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".mp3") -> "audio/mpeg"
            lower.endsWith(".m4a") -> "audio/mp4"
            lower.endsWith(".ogg") -> "audio/ogg"
            lower.endsWith(".wav") -> "audio/wav"
            lower.endsWith(".flac") -> "audio/flac"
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
