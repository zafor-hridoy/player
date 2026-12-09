package com.example.downloader

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import com.example.BuildConfig
import com.example.data.media.AlbumArtCache
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.TimeUnit

@Immutable
data class DownloadCompletedEvent(
    val id: String,
    val fileName: String,
    val savedUri: String,
    val sourceUrl: String
)

@Stable
class DownloadCaptureManager(context: Context) {

    companion object {
        internal const val MAX_DOWNLOAD_BYTES = DownloadSecurity.MAX_DOWNLOAD_BYTES
        internal const val MIN_FREE_STORAGE_MARGIN_BYTES = 4L * 1024L * 1024L

        private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)

        internal fun looksLikeTextOrHtmlHeader(bytes: ByteArray, length: Int): Boolean =
            DownloadSecurity.looksLikeTextOrHtmlHeader(bytes, length)

        internal fun downloadStreamAtomicallyToTempFile(
            inputStream: InputStream,
            tempDir: File,
            totalBytes: Long = -1L,
            minFreeMarginBytes: Long = MIN_FREE_STORAGE_MARGIN_BYTES,
            maxBytes: Long = MAX_DOWNLOAD_BYTES,
            onProgress: (Int) -> Unit = {}
        ): File {
            if (!tempDir.exists()) {
                tempDir.mkdirs()
            }
            if (totalBytes > maxBytes) {
                throw IOException("Audio file exceeds maximum supported size (300 MB)")
            }
            val usableBefore = tempDir.usableSpace
            val requiredBytes = (if (totalBytes > 0L) totalBytes else 0L) + minFreeMarginBytes
            if (usableBefore > 0L && usableBefore < requiredBytes) {
                throw IOException("Not enough storage space")
            }

            val tempFile = File(tempDir, "dl_${UUID.randomUUID()}.tmp")
            val buffer = ByteArray(16 * 1024)
            var downloaded = 0L
            var lastPct = -1
            var checkedHeader = false
            var bytesSinceSpaceCheck = 0L

            try {
                FileOutputStream(tempFile).use { out ->
                    while (true) {
                        val read = inputStream.read(buffer)
                        if (read == -1) break
                        if (read == 0) continue
                        if (!checkedHeader) {
                            checkedHeader = true
                            if (!DownloadSecurity.isValidAudioBytes(buffer, read)) {
                                throw IOException("Downloaded content is not valid audio")
                            }
                        }
                        downloaded += read
                        if (downloaded > maxBytes) {
                            throw IOException("Audio file exceeds maximum supported size (300 MB)")
                        }
                        bytesSinceSpaceCheck += read
                        if (bytesSinceSpaceCheck >= 2L * 1024L * 1024L) {
                            bytesSinceSpaceCheck = 0L
                            val remaining = tempDir.usableSpace
                            if (remaining > 0L && remaining < minFreeMarginBytes) {
                                throw IOException("Not enough storage space")
                            }
                        }
                        out.write(buffer, 0, read)
                        if (totalBytes > 0L) {
                            val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                    out.flush()
                    runCatching { out.fd.sync() }
                }

                if (downloaded <= 0L) {
                    throw IOException("Downloaded audio stream was empty")
                }
                if (totalBytes > 0L && downloaded < totalBytes) {
                    throw IOException("Download interrupted before completion")
                }
                return tempFile
            } catch (t: Throwable) {
                runCatching { tempFile.delete() }
                throw t
            }
        }

        internal fun commitTempFileToDirectory(
            tempFile: File,
            targetDir: File,
            fileName: String,
            minFreeMarginBytes: Long = MIN_FREE_STORAGE_MARGIN_BYTES
        ): File {
            if (!tempFile.exists() || tempFile.length() <= 0L) {
                throw IOException("Temporary download file missing or empty")
            }
            if (!targetDir.exists()) {
                targetDir.mkdirs()
            }
            val usableTarget = targetDir.usableSpace
            if (usableTarget > 0L && usableTarget < tempFile.length() + minFreeMarginBytes) {
                throw IOException("Not enough storage space")
            }

            val safeName = DownloadSecurity.sanitizeFileName(fileName)
            val targetFile = File(targetDir, safeName)
            val canonicalDir = targetDir.canonicalPath
            val canonicalTarget = targetFile.canonicalPath
            if (!canonicalTarget.startsWith(canonicalDir + File.separator)) {
                throw IOException("Invalid download destination path")
            }

            if (targetFile.exists()) {
                runCatching { targetFile.delete() }
            }
            if (tempFile.renameTo(targetFile)) {
                return targetFile
            }

            // Cross-filesystem fallback: copy into hidden sibling .part, then atomically rename
            val partFile = File(targetDir, ".${UUID.randomUUID()}.part")
            try {
                FileInputStream(tempFile).use { input ->
                    FileOutputStream(partFile).use { out ->
                        input.copyTo(out, 16 * 1024)
                        out.flush()
                        runCatching { out.fd.sync() }
                    }
                }
                if (!partFile.renameTo(targetFile)) {
                    throw IOException("Could not finalize downloaded file")
                }
                return targetFile
            } catch (t: Throwable) {
                runCatching { partFile.delete() }
                runCatching { if (targetFile.exists() && targetFile.length() != tempFile.length()) targetFile.delete() }
                throw t
            } finally {
                if (tempFile.exists() && tempFile != targetFile) {
                    runCatching { tempFile.delete() }
                }
            }
        }

        internal fun downloadStreamAtomicallyToDir(
            inputStream: InputStream,
            targetDir: File,
            tempDir: File,
            fileName: String,
            totalBytes: Long = -1L,
            minFreeMarginBytes: Long = MIN_FREE_STORAGE_MARGIN_BYTES,
            onProgress: (Int) -> Unit = {}
        ): File {
            val tempFile = downloadStreamAtomicallyToTempFile(
                inputStream = inputStream,
                tempDir = tempDir,
                totalBytes = totalBytes,
                minFreeMarginBytes = minFreeMarginBytes,
                onProgress = onProgress
            )
            return try {
                commitTempFileToDirectory(
                    tempFile = tempFile,
                    targetDir = targetDir,
                    fileName = fileName,
                    minFreeMarginBytes = minFreeMarginBytes
                )
            } finally {
                if (tempFile.exists()) {
                    runCatching { tempFile.delete() }
                }
            }
        }
    }

    private val appContext: Context = context.applicationContext ?: context
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (BuildConfig.DEBUG) {
            android.util.Log.w("DownloadCapture", "Unhandled download coroutine exception", throwable)
        } else {
            android.util.Log.w("DownloadCapture", "Unhandled download exception: ${throwable.javaClass.simpleName}")
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

    fun close() {
        scope.cancel()
    }

    // Redirects are handled manually so scheme & length are re-validated on every hop (<= 5 redirects).
    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(DownloadSecurity.CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(DownloadSecurity.READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(DownloadSecurity.WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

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
        val taskId = UUID.randomUUID().toString()
        val initialUrl = when (val validated = DownloadSecurity.validateDownloadUrl(url)) {
            is DownloadSecurity.UrlValidationResult.Valid -> validated.url
            is DownloadSecurity.UrlValidationResult.Invalid -> {
                if (isExplicitDownload) {
                    upsertTask(
                        DownloadTask(
                            id = taskId,
                            fileName = DownloadSecurity.sanitizeFileName(preferredTitle ?: "Encorde_track.mp3", mimeType),
                            progressPercent = 0,
                            status = DownloadStatus.FAILED,
                            errorMessage = validated.reason
                        )
                    )
                }
                return
            }
        }
        val safeUrlString = initialUrl.toString()
        val initialGuess = preferredTitle?.takeIf { it.isNotBlank() }?.let { "$it.mp3" }
            ?: URLUtil.guessFileName(safeUrlString, contentDisposition, mimeType ?: "audio/mpeg")
        val guessedName = DownloadSecurity.sanitizeFileName(initialGuess, mimeType)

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

        val safeReferer = refererUrl?.takeIf { DownloadSecurity.isSafeHttpUrl(it) }

        scope.launch {
            runCatching {
                val (finalUrl, response) = executeWithSafeRedirects(
                    initialUrl = initialUrl,
                    userAgent = userAgent,
                    refererUrl = safeReferer
                )
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        error("HTTP ${resp.code}")
                    }
                    val body = resp.body ?: error("Empty download response")
                    val contentLength = body.contentLength()
                    if (contentLength > MAX_DOWNLOAD_BYTES) {
                        error("Audio file exceeds maximum supported size (300 MB)")
                    }
                    val serverDisposition = resp.header("Content-Disposition") ?: contentDisposition
                    val serverMime = resp.header("Content-Type") ?: mimeType

                    // Reject obvious HTML/JSON/image webpages before peeking actual bytes
                    val lowerMime = serverMime?.lowercase().orEmpty()
                    if (lowerMime.contains("text/html") ||
                        lowerMime.contains("application/json") ||
                        lowerMime.startsWith("image/")
                    ) {
                        if (!isExplicitDownload) return@launch
                        error("Converter returned non-audio content ($lowerMime)")
                    }

                    // Peek first 64 bytes and strictly verify audio magic bytes (ID3, MPEG frame sync, etc.)
                    val bufferedStream = BufferedInputStream(body.byteStream(), 32 * 1024)
                    bufferedStream.mark(64)
                    val headerPeek = ByteArray(64)
                    val peekRead = bufferedStream.read(headerPeek)
                    bufferedStream.reset()

                    if (peekRead <= 0) {
                        error("Downloaded audio stream was empty")
                    }
                    val detectedFormat = DownloadSecurity.sniffAudioFormat(headerPeek, peekRead)
                    if (detectedFormat == null) {
                        if (!isExplicitDownload) return@launch
                        error("Downloaded content is not valid audio")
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

                    val finalUrlStr = finalUrl.toString()
                    val rawGuessed = URLUtil.guessFileName(finalUrlStr, serverDisposition, detectedFormat.mime)
                    val preferredBase = preferredTitle?.takeIf { it.isNotBlank() }
                    val chosenName = if (preferredBase != null &&
                        (rawGuessed.startsWith("download", true) || rawGuessed.length > 80 || !rawGuessed.contains("."))
                    ) {
                        "$preferredBase.${detectedFormat.ext}"
                    } else {
                        rawGuessed
                    }

                    val finalName = DownloadSecurity.sanitizeFileName(
                        rawName = chosenName,
                        mimeType = detectedFormat.mime,
                        forcedExt = detectedFormat.ext
                    )
                    updateTask(taskId) { it.copy(fileName = finalName) }

                    val savedUri = writeStreamToMusicMediaStore(
                        fileName = finalName,
                        mimeType = detectedFormat.mime,
                        totalBytes = contentLength,
                        inputStream = bufferedStream,
                        onProgress = { pct ->
                            updateTask(taskId) { it.copy(progressPercent = pct) }
                        }
                    )

                    if (!youtubeVideoId.isNullOrBlank()) {
                        AlbumArtCache.cacheCoverFromYoutubeId(appContext, savedUri, youtubeVideoId)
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
                            sourceUrl = finalUrlStr
                        )
                    )
                }
            }.onFailure { err ->
                if (isExplicitDownload) {
                    val friendlyError = when (err) {
                        is UnknownHostException, is ConnectException -> "No internet connection"
                        is SocketTimeoutException -> "Download timed out"
                        else -> err.localizedMessage ?: "Download failed"
                    }
                    updateTask(taskId) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            errorMessage = friendlyError
                        )
                    }
                }
            }
        }
    }

    private fun executeWithSafeRedirects(
        initialUrl: HttpUrl,
        userAgent: String,
        refererUrl: String?
    ): Pair<HttpUrl, Response> {
        var currentUrl = initialUrl
        var redirects = 0
        val cleanUa = userAgent.ifBlank { "Mozilla/5.0 (Linux; Android 14)" }

        while (true) {
            val reqBuilder = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", cleanUa)
                .header("Accept", "audio/*, application/octet-stream;q=0.9, */*;q=0.5")
                .header("Accept-Encoding", "identity")

            val cookies = runCatching { CookieManager.getInstance().getCookie(currentUrl.toString()) }.getOrNull()
            if (!cookies.isNullOrBlank()) {
                reqBuilder.header("Cookie", cookies)
            }
            if (redirects == 0 && !refererUrl.isNullOrBlank()) {
                reqBuilder.header("Referer", refererUrl)
            }

            val response = okHttpClient.newCall(reqBuilder.build()).execute()
            if (response.code in REDIRECT_STATUS_CODES) {
                val location = response.header("Location")
                response.close()
                if (redirects >= DownloadSecurity.MAX_REDIRECTS) {
                    throw IOException("Too many redirects (max ${DownloadSecurity.MAX_REDIRECTS})")
                }
                when (val next = DownloadSecurity.resolveAndValidateRedirect(currentUrl, location)) {
                    is DownloadSecurity.UrlValidationResult.Valid -> {
                        currentUrl = next.url
                        redirects++
                    }
                    is DownloadSecurity.UrlValidationResult.Invalid -> {
                        throw IOException(next.reason)
                    }
                }
            } else {
                return currentUrl to response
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
        val finalName = DownloadSecurity.sanitizeFileName(
            suggestedName ?: "track_${System.currentTimeMillis()}.mp3",
            mimeType
        )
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
                if (bytes.isEmpty() || bytes.size.toLong() > MAX_DOWNLOAD_BYTES) {
                    error("Captured audio payload was empty or too large")
                }
                val detected = DownloadSecurity.sniffAudioFormat(bytes, bytes.size)
                    ?: error("Captured payload is not valid audio")
                val resolvedName = DownloadSecurity.sanitizeFileName(
                    rawName = suggestedName ?: "track_${System.currentTimeMillis()}.${detected.ext}",
                    mimeType = detected.mime,
                    forcedExt = detected.ext
                )
                updateTask(taskId) { it.copy(fileName = resolvedName) }
                val savedUri = bytes.inputStream().use { stream ->
                    writeStreamToMusicMediaStore(
                        fileName = resolvedName,
                        mimeType = detected.mime,
                        totalBytes = bytes.size.toLong(),
                        inputStream = stream,
                        onProgress = { pct ->
                            updateTask(taskId) { it.copy(progressPercent = pct) }
                        }
                    )
                }
                if (!youtubeVideoId.isNullOrBlank()) {
                    AlbumArtCache.cacheCoverFromYoutubeId(appContext, savedUri, youtubeVideoId)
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

    /**
     * Saves validated audio bytes ONLY via MediaStore into `Music/Encorde`.
     * Writes atomically to a private cache temp file first, then commits through ContentResolver.
     */
    @Suppress("DEPRECATION")
    private fun writeStreamToMusicMediaStore(
        fileName: String,
        mimeType: String,
        totalBytes: Long,
        inputStream: InputStream,
        onProgress: (Int) -> Unit
    ): String {
        val safeName = DownloadSecurity.sanitizeFileName(fileName, mimeType)
        val tempDir = File(appContext.cacheDir, "dl_tmp")
        val tempFile = downloadStreamAtomicallyToTempFile(
            inputStream = inputStream,
            tempDir = tempDir,
            totalBytes = totalBytes,
            onProgress = { pct -> onProgress(((pct * 95) / 100).coerceIn(0, 95)) }
        )

        try {
            val resolver = appContext.contentResolver
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, safeName)
                    put(MediaStore.Audio.Media.TITLE, safeName.substringBeforeLast('.'))
                    put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/Encorde")
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val itemUri = resolver.insert(collection, values)
                    ?: error("Could not create MediaStore audio entry")

                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        FileInputStream(tempFile).use { input ->
                            input.copyTo(out, 16 * 1024)
                        }
                        out.flush()
                    } ?: error("Failed to open MediaStore output stream")

                    val doneValues = ContentValues().apply {
                        put(MediaStore.Audio.Media.IS_PENDING, 0)
                    }
                    resolver.update(itemUri, doneValues, null, null)
                    onProgress(99)
                    return itemUri.toString()
                } catch (t: Throwable) {
                    runCatching { resolver.delete(itemUri, null, null) }
                    throw t
                }
            } else {
                val musicDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                    "Encorde"
                )
                if (!musicDir.exists() && !musicDir.mkdirs()) {
                    throw IOException("Cannot access Music/Encorde directory")
                }
                val targetFile = File(musicDir, safeName)
                val canonicalDir = musicDir.canonicalPath
                val canonicalTarget = targetFile.canonicalPath
                if (!canonicalTarget.startsWith(canonicalDir + File.separator)) {
                    throw IOException("Invalid MediaStore destination path")
                }

                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, safeName)
                    put(MediaStore.Audio.Media.TITLE, safeName.substringBeforeLast('.'))
                    put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    put(MediaStore.Audio.Media.DATA, canonicalTarget)
                }
                val itemUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Could not create MediaStore audio entry")

                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        FileInputStream(tempFile).use { input ->
                            input.copyTo(out, 16 * 1024)
                        }
                        out.flush()
                    } ?: error("Failed to open MediaStore output stream")
                    onProgress(99)
                    return itemUri.toString()
                } catch (t: Throwable) {
                    runCatching { resolver.delete(itemUri, null, null) }
                    runCatching { if (targetFile.exists()) targetFile.delete() }
                    throw t
                }
            }
        } finally {
            if (tempFile.exists()) {
                runCatching { tempFile.delete() }
            }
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
