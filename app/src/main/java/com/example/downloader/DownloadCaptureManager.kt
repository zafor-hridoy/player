package com.example.downloader

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import com.example.BuildConfig
import com.example.data.local.PulseWaveDatabase
import com.example.data.media.AlbumArtCache
import com.example.data.media.FallbackAudioMetadata
import com.example.data.media.MediaStoreScanner
import com.example.data.media.MusicRepository
import com.example.data.media.TrackMetadataParser
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import com.example.data.model.canonicalTrackUri
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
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

@Immutable
data class NativeFetchFallbackRequest(
    val id: String,
    val url: String,
    val suggestedName: String?,
    val mimeType: String?,
    val youtubeVideoId: String?,
    val reason: String
)

@Immutable
data class AutoFallbackToWebsiteEvent(
    val failedTaskId: String,
    val url: String,
    val reason: DownloadErrorReason
)

enum class DownloadPipelinePhase {
    IDLE,
    CAPTURING,
    DOWNLOADING,
    VERIFYING,
    SAVING,
    DONE
}

@Stable
class DownloadCaptureManager(
    context: Context,
    private val repositoryProvider: (() -> MusicRepository)? = null
) {

    internal var testMediaStoreCommitter: ((tempFile: File, fileName: String, mediaTitle: String, mediaArtist: String?, mimeType: String) -> String)? = null
    internal var testMediaStoreQuery: (suspend (String) -> com.example.data.local.SongEntity?)? = null
    internal var testRetryDelayMs: Long = 500L
    internal var testRemoteCoverFetcher: (suspend (String, String) -> String?)? = null
    internal var testYoutubeCoverFetcher: (suspend (String, String) -> String?)? = null

    companion object {
        internal const val MAX_DOWNLOAD_BYTES = DownloadSecurity.MAX_DOWNLOAD_BYTES
        internal const val MIN_FREE_STORAGE_MARGIN_BYTES = 4L * 1024L * 1024L
        const val STALL_TIMEOUT_MS = 45_000L
        const val STALL_ERROR_MESSAGE = "Download stalled — tap to retry"
        const val BLOB_CHUNK_SIZE_BYTES = 512 * 1024

        private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)

        internal fun looksLikeTextOrHtmlHeader(bytes: ByteArray, length: Int): Boolean =
            DownloadSecurity.looksLikeTextOrHtmlHeader(bytes, length)

        /**
         * Builds the native OkHttp request matching the WebView's User-Agent, cookies, Referer, and Origin.
         */
        internal fun buildNativeFetchRequest(
            url: HttpUrl,
            userAgent: String,
            refererUrl: String?,
            cookies: String?
        ): Request {
            val cleanUa = userAgent.ifBlank { "Mozilla/5.0 (Linux; Android 14)" }
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", cleanUa)
                .header("Accept", "audio/*, application/octet-stream;q=0.9, */*;q=0.5")
                .header("Accept-Encoding", "identity")
            if (!cookies.isNullOrBlank()) {
                reqBuilder.header("Cookie", cookies)
            }
            val safeReferer = refererUrl?.takeIf { DownloadSecurity.isSafeHttpUrl(it) }
            if (!safeReferer.isNullOrBlank()) {
                reqBuilder.header("Referer", safeReferer)
                DownloadSecurity.extractOriginHeader(safeReferer)?.let { origin ->
                    reqBuilder.header("Origin", origin)
                }
            }
            return reqBuilder.build()
        }

        internal data class ResolvedDownloadMetadata(
            val fileName: String,
            val mediaTitle: String,
            val mediaArtist: String?
        )

        /**
         * Parses a captured/converter title with [TrackMetadataParser] and builds the sanitized
         * `"{Artist} - {Title}.{ext}"` (or `"{Title}.{ext}"`) filename and MediaStore fields.
         */
        internal fun resolveSaveMetadata(
            candidateTitle: String?,
            fallbackName: String,
            ext: String,
            mimeType: String?
        ): ResolvedDownloadMetadata {
            val rawSource = candidateTitle?.takeIf { it.isNotBlank() } ?: fallbackName
            val parsed = TrackMetadataParser.parse(
                rawTitle = rawSource,
                rawArtist = ""
            )
            val cleanTitle = parsed.title.trim().ifBlank { "Encorde track" }
            val cleanArtist = parsed.artist.trim().takeIf {
                it.isNotBlank() &&
                    !it.equals(TrackMetadataParser.UNKNOWN_ARTIST, ignoreCase = true) &&
                    !it.equals("<unknown>", ignoreCase = true)
            }
            val fileName = DownloadSecurity.formatDownloadFileName(
                parsedTitle = cleanTitle,
                parsedArtist = cleanArtist,
                ext = ext,
                mimeType = mimeType
            )
            return ResolvedDownloadMetadata(
                fileName = fileName,
                mediaTitle = cleanTitle,
                mediaArtist = cleanArtist
            )
        }

        /**
         * Streams base64-encoded chunks from a WebView blob into an atomic temp file without holding
         * the entire audio payload in memory. Enforces the 300 MB cap, free-space margin, and audio
         * magic-byte check, and deletes the temp file on any error or stall.
         */
        internal class ChunkedBlobWriter(
            private val tempDir: File,
            private val expectedTotalBytes: Long = -1L,
            private val minFreeMarginBytes: Long = MIN_FREE_STORAGE_MARGIN_BYTES,
            private val maxBytes: Long = MAX_DOWNLOAD_BYTES
        ) {
            val tempFile: File
            private val outputStream: FileOutputStream
            private val headerBuffer = ByteArray(64)
            private var headerFilled = 0
            private var headerValidated = false
            var detectedFormat: DownloadSecurity.DetectedAudioFormat? = null
                private set
            var bytesWritten: Long = 0L
                private set
            private var bytesSinceSpaceCheck: Long = 0L
            private var closed = false

            init {
                if (!tempDir.exists()) {
                    tempDir.mkdirs()
                }
                if (expectedTotalBytes > maxBytes) {
                    throw IOException("Audio file exceeds maximum supported size (300 MB)")
                }
                val usableBefore = tempDir.usableSpace
                val requiredBytes = (if (expectedTotalBytes > 0L) expectedTotalBytes else 0L) + minFreeMarginBytes
                if (usableBefore > 0L && usableBefore < requiredBytes) {
                    throw IOException("Not enough storage space")
                }
                tempFile = File(tempDir, "dl_blob_${UUID.randomUUID()}.tmp")
                outputStream = FileOutputStream(tempFile)
            }

            @Synchronized
            fun appendBase64Chunk(base64Chunk: String): Long {
                if (closed) throw IOException("Blob writer already closed")
                val pure = base64Chunk.substringAfter("base64,", base64Chunk).trim()
                if (pure.isEmpty()) return bytesWritten
                val decoded = try {
                    java.util.Base64.getMimeDecoder().decode(pure)
                } catch (_: Throwable) {
                    Base64.decode(pure, Base64.DEFAULT)
                }
                return appendBytes(decoded)
            }

            @Synchronized
            fun appendBytes(chunk: ByteArray, length: Int = chunk.size): Long {
                if (closed) throw IOException("Blob writer already closed")
                if (length <= 0) return bytesWritten
                try {
                    if (!headerValidated) {
                        val copyLen = minOf(length, headerBuffer.size - headerFilled)
                        System.arraycopy(chunk, 0, headerBuffer, headerFilled, copyLen)
                        headerFilled += copyLen
                        if (headerFilled >= 12) {
                            val fmt = DownloadSecurity.sniffAudioFormat(headerBuffer, headerFilled)
                                ?: throw IOException("Downloaded content is not valid audio")
                            detectedFormat = fmt
                            headerValidated = true
                        }
                    }
                    bytesWritten += length
                    if (bytesWritten > maxBytes) {
                        throw IOException("Audio file exceeds maximum supported size (300 MB)")
                    }
                    bytesSinceSpaceCheck += length
                    if (bytesSinceSpaceCheck >= 2L * 1024L * 1024L) {
                        bytesSinceSpaceCheck = 0L
                        val remaining = tempDir.usableSpace
                        if (remaining > 0L && remaining < minFreeMarginBytes) {
                            throw IOException("Not enough storage space")
                        }
                    }
                    outputStream.write(chunk, 0, length)
                    return bytesWritten
                } catch (t: Throwable) {
                    abortAndDelete()
                    throw t
                }
            }

            @Synchronized
            fun finish(): Pair<File, DownloadSecurity.DetectedAudioFormat> {
                if (closed) throw IOException("Blob writer already closed")
                try {
                    outputStream.flush()
                    runCatching { outputStream.fd.sync() }
                    outputStream.close()
                    closed = true
                    if (bytesWritten <= 0L) {
                        throw IOException("Downloaded audio stream was empty")
                    }
                    val fmt = detectedFormat ?: DownloadSecurity.sniffAudioFormat(headerBuffer, headerFilled)
                        ?: throw IOException("Downloaded content is not valid audio")
                    detectedFormat = fmt
                    return tempFile to fmt
                } catch (t: Throwable) {
                    abortAndDelete()
                    throw t
                }
            }

            @Synchronized
            fun abortAndDelete() {
                if (!closed) {
                    closed = true
                    runCatching { outputStream.close() }
                }
                if (tempFile.exists()) {
                    runCatching { tempFile.delete() }
                }
            }
        }

        /**
         * Pulls base64 chunks sequentially via [nextChunkBase64] with a per-progress stall watchdog
         * (default 45s), streams them into an atomic temp file, verifies audio magic bytes, and
         * commits to [targetDir]. On stall or error, deletes the temp file cleanly.
         */
        internal suspend fun streamBlobChunksAtomicallyToDir(
            targetDir: File,
            tempDir: File,
            fileName: String,
            expectedTotalBytes: Long = -1L,
            chunkSizeBytes: Int = BLOB_CHUNK_SIZE_BYTES,
            stallTimeoutMs: Long = STALL_TIMEOUT_MS,
            minFreeMarginBytes: Long = MIN_FREE_STORAGE_MARGIN_BYTES,
            onProgress: (Int) -> Unit = {},
            nextChunkBase64: suspend (offset: Long, chunkSize: Int) -> String?
        ): File {
            val writer = ChunkedBlobWriter(
                tempDir = tempDir,
                expectedTotalBytes = expectedTotalBytes,
                minFreeMarginBytes = minFreeMarginBytes
            )
            var offset = 0L
            var lastPct = -1
            try {
                while (true) {
                    val wrapped = kotlinx.coroutines.withTimeoutOrNull(stallTimeoutMs) {
                        Pair(true, nextChunkBase64(offset, chunkSizeBytes))
                    } ?: throw IOException(STALL_ERROR_MESSAGE)

                    val chunkResult = wrapped.second
                    if (chunkResult.isNullOrEmpty()) {
                        break
                    }
                    val beforeBytes = writer.bytesWritten
                    val afterBytes = writer.appendBase64Chunk(chunkResult)
                    val delta = afterBytes - beforeBytes
                    if (delta <= 0L) {
                        break
                    }
                    offset += delta
                    if (expectedTotalBytes > 0L) {
                        val pct = ((afterBytes * 100L) / expectedTotalBytes).toInt().coerceIn(0, 99)
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct)
                        }
                        if (afterBytes >= expectedTotalBytes) {
                            break
                        }
                    }
                }
                val (tempFile, fmt) = writer.finish()
                val resolvedName = DownloadSecurity.sanitizeFileName(
                    rawName = fileName,
                    mimeType = fmt.mime,
                    forcedExt = fmt.ext
                )
                return try {
                    commitTempFileToDirectory(
                        tempFile = tempFile,
                        targetDir = targetDir,
                        fileName = resolvedName,
                        minFreeMarginBytes = minFreeMarginBytes
                    )
                } finally {
                    if (tempFile.exists()) {
                        runCatching { tempFile.delete() }
                    }
                }
            } catch (t: Throwable) {
                writer.abortAndDelete()
                throw t
            }
        }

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

    private data class ActiveBlobSession(
        val taskId: String,
        val suggestedName: String?,
        val mimeType: String?,
        val expectedTotalBytes: Long,
        val youtubeVideoId: String?,
        val sourceUrl: String?,
        val writer: ChunkedBlobWriter
    )

    private data class CommittedMediaStoreAudio(
        val savedUri: String,
        val fallbackMetadata: FallbackAudioMetadata,
        val embeddedArtBytes: ByteArray?
    )

    private val appContext: Context = context.applicationContext ?: context
    private val defaultRepository by lazy {
        MusicRepository(
            PulseWaveDatabase.getInstance(appContext).musicDao(),
            MediaStoreScanner(appContext)
        )
    }

    private fun resolveRepository(): MusicRepository = repositoryProvider?.invoke() ?: defaultRepository

    private fun probeLocalAudioFile(
        file: File,
        fileName: String,
        fallbackTitle: String,
        fallbackArtist: String?,
        mimeType: String
    ): Pair<FallbackAudioMetadata, ByteArray?> {
        val embeddedBytes = runCatching {
            AlbumArtCache.extractOriginalEmbeddedArtwork(appContext, Uri.fromFile(file))
        }.getOrNull()
        var probedTitle = fallbackTitle
        var probedArtist = fallbackArtist.orEmpty()
        var probedAlbum = "Single / Unknown"
        var durationMs = 0L
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()?.takeIf { it.isNotEmpty() }?.let { probedTitle = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.trim()?.takeIf { it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true) }
                ?.let { probedArtist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.trim()?.takeIf { it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true) }
                ?.let { probedAlbum = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L)?.let { durationMs = it }
        } catch (_: Throwable) {
            // Fall back to parsed download metadata
        } finally {
            runCatching { retriever.release() }
        }
        val fallbackMeta = FallbackAudioMetadata(
            displayName = fileName,
            rawTitle = probedTitle,
            rawArtist = probedArtist,
            album = probedAlbum,
            durationMs = durationMs,
            sizeBytes = file.length().coerceAtLeast(0L),
            mimeType = mimeType,
            relativePath = "Music/Encorde",
            folderName = "Encorde"
        )
        return fallbackMeta to embeddedBytes
    }

    private suspend fun finalizeDownloadedAudio(
        taskId: String,
        fileName: String,
        rawSavedUri: String,
        sourceUrl: String,
        fallbackMetadata: FallbackAudioMetadata,
        embeddedArtBytes: ByteArray?,
        thumbnailUrl: String? = null,
        youtubeVideoId: String? = null
    ): String {
        val canonicalUri = canonicalTrackUri(rawSavedUri)
        val importTimeMs = System.currentTimeMillis()
        runCatching {
            resolveRepository().persistCompletedDownload(
                taskId = taskId,
                fileName = fileName,
                savedUri = canonicalUri,
                sourceUrl = sourceUrl,
                importTimeMs = importTimeMs,
                fallbackMetadata = fallbackMetadata,
                mediaStoreQuery = testMediaStoreQuery,
                retryDelayMs = testRetryDelayMs
            )
        }.onFailure { err ->
            AppDiagnosticsLog.log(
                DiagCategory.DOWNLOAD,
                "download_db_persist_failed err=${err.javaClass.simpleName}:${err.message.orEmpty().take(80)}"
            )
        }
        AlbumArtCache.cacheDownloadCoverPreferringEmbedded(
            context = appContext,
            trackUri = canonicalUri,
            embeddedBytes = embeddedArtBytes,
            thumbnailUrl = thumbnailUrl,
            youtubeVideoId = youtubeVideoId,
            remoteFetcher = testRemoteCoverFetcher,
            youtubeFetcher = testYoutubeCoverFetcher
        )
        return canonicalUri
    }

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (BuildConfig.DEBUG) {
            android.util.Log.w("DownloadCapture", "Unhandled download coroutine exception", throwable)
        } else {
            android.util.Log.w("DownloadCapture", "Unhandled download exception: ${throwable.javaClass.simpleName}")
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val activeBlobSessions = java.util.concurrent.ConcurrentHashMap<String, ActiveBlobSession>()
    private val activeHttpJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    fun close() {
        cancelActiveDownloadsAndCleanupTemp("Download cancelled")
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

    private val _nativeFallbackRequests = MutableSharedFlow<NativeFetchFallbackRequest>(extraBufferCapacity = 8)
    val nativeFallbackRequests: SharedFlow<NativeFetchFallbackRequest> = _nativeFallbackRequests.asSharedFlow()

    private val _activePhase = MutableStateFlow(DownloadPipelinePhase.IDLE)
    val activePhase: StateFlow<DownloadPipelinePhase> = _activePhase.asStateFlow()

    private val _pendingAutoWebsiteFallback = MutableStateFlow<AutoFallbackToWebsiteEvent?>(null)
    val pendingAutoWebsiteFallback: StateFlow<AutoFallbackToWebsiteEvent?> = _pendingAutoWebsiteFallback.asStateFlow()

    fun requestAutoWebsiteFallback(event: AutoFallbackToWebsiteEvent) {
        _pendingAutoWebsiteFallback.value = event
    }

    fun consumeAutoWebsiteFallback() {
        _pendingAutoWebsiteFallback.value = null
    }

    /**
     * Records a failed Website (B) download attempt with its mapped plain-language reason and logs it to Diagnostics.
     */
    fun recordWebsiteFailureTask(
        url: String?,
        title: String?,
        rawError: String,
        reason: DownloadErrorReason
    ): String {
        val taskId = UUID.randomUUID().toString()
        val displayTitle = title?.takeIf { it.isNotBlank() }
            ?: AppDiagnosticsLog.safeDomain(url).takeIf { it != "unknown" }
            ?: "Website download"
        DownloadDiagnosticsLogger.logError(
            engine = DownloadEngine.WEBSITE,
            url = url,
            reason = reason,
            rawError = rawError,
            context = appContext
        )
        upsertTask(
            DownloadTask(
                id = taskId,
                fileName = displayTitle,
                progressPercent = 0,
                status = DownloadStatus.FAILED,
                errorMessage = reason.label,
                isBuiltInEngine = false,
                downloadEngine = DownloadEngine.WEBSITE,
                sourceUrl = url?.takeIf { it.isNotBlank() },
                errorReason = reason.label,
                rawErrorDetails = rawError
            )
        )
        return taskId
    }

    fun enqueueHttpDownload(
        url: String,
        userAgent: String,
        contentDisposition: String?,
        mimeType: String?,
        refererUrl: String?,
        preferredTitle: String? = null,
        youtubeVideoId: String? = null,
        isExplicitDownload: Boolean = true,
        allowInPageFallback: Boolean = false,
        originalSourceUrl: String? = null
    ) {
        val taskId = UUID.randomUUID().toString()
        val trackSourceUrl = originalSourceUrl?.takeIf { it.isNotBlank() } ?: url
        val initialUrl = when (val validated = DownloadSecurity.validateDownloadUrl(url)) {
            is DownloadSecurity.UrlValidationResult.Valid -> validated.url
            is DownloadSecurity.UrlValidationResult.Invalid -> {
                val mappedReason = DownloadErrorClassifier.classifyWebsiteError(validated.reason)
                DownloadDiagnosticsLogger.logError(
                    engine = DownloadEngine.WEBSITE,
                    url = trackSourceUrl,
                    reason = mappedReason,
                    rawError = validated.reason,
                    context = appContext
                )
                if (isExplicitDownload) {
                    upsertTask(
                        DownloadTask(
                            id = taskId,
                            fileName = DownloadSecurity.sanitizeFileName(preferredTitle ?: "Encorde_track.mp3", mimeType),
                            progressPercent = 0,
                            status = DownloadStatus.FAILED,
                            errorMessage = mappedReason.label,
                            isBuiltInEngine = false,
                            downloadEngine = DownloadEngine.WEBSITE,
                            sourceUrl = trackSourceUrl,
                            errorReason = mappedReason.label,
                            rawErrorDetails = validated.reason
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
            _activePhase.value = DownloadPipelinePhase.DOWNLOADING
            upsertTask(
                DownloadTask(
                    id = taskId,
                    fileName = guessedName,
                    progressPercent = 0,
                    status = DownloadStatus.DOWNLOADING,
                    isBuiltInEngine = false,
                    downloadEngine = DownloadEngine.WEBSITE,
                    sourceUrl = trackSourceUrl
                )
            )
        }

        val safeReferer = refererUrl?.takeIf { DownloadSecurity.isSafeHttpUrl(it) }
        val domain = AppDiagnosticsLog.safeDomain(safeUrlString)

        val job = scope.launch {
            DownloadDiagnosticsLogger.logStart(
                engine = DownloadEngine.WEBSITE,
                url = trackSourceUrl,
                mode = if (allowInPageFallback) "website-native" else "website-direct"
            )
            AppDiagnosticsLog.log(
                DiagCategory.DOWNLOAD,
                "native fetch start domain=$domain scheme=${initialUrl.scheme} fallback=$allowInPageFallback"
            )
            runCatching {
                val (finalUrl, response) = executeWithHttpsUpgradeAndRedirects(
                    initialUrl = initialUrl,
                    userAgent = userAgent,
                    refererUrl = safeReferer
                )
                response.use { resp ->
                    val finalDomain = AppDiagnosticsLog.safeDomain(finalUrl.toString())
                    AppDiagnosticsLog.log(
                        DiagCategory.DOWNLOAD,
                        "native fetch HTTP ${resp.code} domain=$finalDomain len=${resp.body?.contentLength() ?: -1}"
                    )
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
                        AppDiagnosticsLog.log(
                            DiagCategory.DOWNLOAD,
                            "audio check failed domain=$finalDomain mime=$lowerMime"
                        )
                        error("Downloaded content is not valid audio")
                    }
                    AppDiagnosticsLog.log(
                        DiagCategory.DOWNLOAD,
                        "audio check ok domain=$finalDomain format=${detectedFormat.ext}"
                    )

                    if (!isExplicitDownload) {
                        _activePhase.value = DownloadPipelinePhase.DOWNLOADING
                        upsertTask(
                            DownloadTask(
                                id = taskId,
                                fileName = guessedName,
                                progressPercent = 0,
                                status = DownloadStatus.DOWNLOADING,
                                isBuiltInEngine = false,
                                downloadEngine = DownloadEngine.WEBSITE,
                                sourceUrl = trackSourceUrl
                            )
                        )
                    }

                    val finalUrlStr = finalUrl.toString()
                    val rawGuessed = URLUtil.guessFileName(finalUrlStr, serverDisposition, detectedFormat.mime)
                    val preferredBase = preferredTitle?.takeIf { it.isNotBlank() }
                    val metadataSource = if (preferredBase != null) {
                        preferredBase
                    } else if (!rawGuessed.startsWith("download", true) && rawGuessed.length <= 100) {
                        rawGuessed
                    } else {
                        "Encorde track"
                    }
                    val resolvedMeta = resolveSaveMetadata(
                        candidateTitle = metadataSource,
                        fallbackName = rawGuessed,
                        ext = detectedFormat.ext,
                        mimeType = detectedFormat.mime
                    )
                    val finalName = resolvedMeta.fileName
                    updateTask(taskId) { it.copy(fileName = finalName) }

                    var bytesWritten = 0L
                    val committed = writeStreamToMusicMediaStore(
                        fileName = finalName,
                        mediaTitle = resolvedMeta.mediaTitle,
                        mediaArtist = resolvedMeta.mediaArtist,
                        mimeType = detectedFormat.mime,
                        totalBytes = contentLength,
                        inputStream = bufferedStream,
                        onBytesWritten = { bytesWritten = it },
                        onProgress = { pct ->
                            updateTask(taskId) { it.copy(progressPercent = pct) }
                        }
                    )
                    AppDiagnosticsLog.log(
                        DiagCategory.DOWNLOAD,
                        "MediaStore save ok domain=$finalDomain bytes=$bytesWritten"
                    )

                    val savedUri = finalizeDownloadedAudio(
                        taskId = taskId,
                        fileName = finalName,
                        rawSavedUri = committed.savedUri,
                        sourceUrl = finalUrlStr,
                        fallbackMetadata = committed.fallbackMetadata,
                        embeddedArtBytes = committed.embeddedArtBytes,
                        youtubeVideoId = youtubeVideoId
                    )

                    _activePhase.value = DownloadPipelinePhase.DONE
                    DownloadDiagnosticsLogger.logFinish(DownloadEngine.WEBSITE, trackSourceUrl)
                    updateTask(taskId) {
                        it.copy(
                            fileName = finalName,
                            progressPercent = 100,
                            status = DownloadStatus.SAVED,
                            savedUri = savedUri,
                            downloadEngine = DownloadEngine.WEBSITE,
                            sourceUrl = trackSourceUrl,
                            errorMessage = null,
                            errorReason = null,
                            rawErrorDetails = null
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
                val rawErr = DownloadEnginePolicy.extractRawErrorText(err)
                val mappedReason = DownloadErrorClassifier.classifyWebsiteError(rawErr, err)
                val reason = "${err.javaClass.simpleName}: ${err.message.orEmpty().take(90)}"
                AppDiagnosticsLog.log(
                    DiagCategory.DOWNLOAD,
                    "native fetch error domain=$domain err=$reason"
                )
                if (allowInPageFallback && err !is kotlinx.coroutines.CancellationException) {
                    AppDiagnosticsLog.log(
                        DiagCategory.DOWNLOAD,
                        "fallback path=in-page-fetch domain=$domain"
                    )
                    removeTask(taskId)
                    _activePhase.value = DownloadPipelinePhase.CAPTURING
                    _nativeFallbackRequests.tryEmit(
                        NativeFetchFallbackRequest(
                            id = taskId,
                            url = safeUrlString,
                            suggestedName = preferredTitle,
                            mimeType = mimeType,
                            youtubeVideoId = youtubeVideoId,
                            reason = err.localizedMessage ?: err.javaClass.simpleName
                        )
                    )
                } else if (isExplicitDownload) {
                    _activePhase.value = DownloadPipelinePhase.IDLE
                    DownloadDiagnosticsLogger.logError(
                        engine = DownloadEngine.WEBSITE,
                        url = trackSourceUrl,
                        reason = mappedReason,
                        rawError = rawErr,
                        context = appContext
                    )
                    updateTask(taskId) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            errorMessage = mappedReason.label,
                            errorReason = mappedReason.label,
                            rawErrorDetails = rawErr,
                            downloadEngine = DownloadEngine.WEBSITE,
                            sourceUrl = trackSourceUrl
                        )
                    }
                }
            }
            activeHttpJobs.remove(taskId)
        }
        activeHttpJobs[taskId] = job
    }

    private fun executeWithHttpsUpgradeAndRedirects(
        initialUrl: HttpUrl,
        userAgent: String,
        refererUrl: String?
    ): Pair<HttpUrl, Response> {
        if (initialUrl.scheme == "http") {
            val httpsCandidate = initialUrl.newBuilder().scheme("https").build()
            val upgraded = runCatching {
                executeWithSafeRedirects(httpsCandidate, userAgent, refererUrl)
            }
            val pair = upgraded.getOrNull()
            if (pair != null) {
                if (pair.second.isSuccessful) {
                    AppDiagnosticsLog.log(
                        DiagCategory.DOWNLOAD,
                        "https upgrade ok domain=${AppDiagnosticsLog.safeDomain(httpsCandidate.toString())}"
                    )
                    return pair
                } else {
                    val code = pair.second.code
                    pair.second.close()
                    AppDiagnosticsLog.log(
                        DiagCategory.DOWNLOAD,
                        "https upgrade HTTP $code domain=${AppDiagnosticsLog.safeDomain(httpsCandidate.toString())}"
                    )
                }
            } else {
                val err = upgraded.exceptionOrNull()
                AppDiagnosticsLog.log(
                    DiagCategory.DOWNLOAD,
                    "https upgrade err=${err?.javaClass?.simpleName} domain=${AppDiagnosticsLog.safeDomain(httpsCandidate.toString())}"
                )
            }
        }
        return executeWithSafeRedirects(initialUrl, userAgent, refererUrl)
    }

    private fun executeWithSafeRedirects(
        initialUrl: HttpUrl,
        userAgent: String,
        refererUrl: String?
    ): Pair<HttpUrl, Response> {
        var currentUrl = initialUrl
        var redirects = 0

        while (true) {
            val cookies = runCatching { CookieManager.getInstance().getCookie(currentUrl.toString()) }.getOrNull()
            val request = buildNativeFetchRequest(
                url = currentUrl,
                userAgent = userAgent,
                refererUrl = refererUrl,
                cookies = cookies
            )

            val response = okHttpClient.newCall(request).execute()
            if (response.code in REDIRECT_STATUS_CODES) {
                val location = response.header("Location")
                response.close()
                if (redirects >= DownloadSecurity.MAX_REDIRECTS) {
                    throw IOException("Too many redirects (max ${DownloadSecurity.MAX_REDIRECTS})")
                }
                when (val next = DownloadSecurity.resolveAndValidateRedirect(currentUrl, location)) {
                    is DownloadSecurity.UrlValidationResult.Valid -> {
                        val nextUrl = if (next.url.scheme == "http") {
                            // Keep hop scheme; cleartext will trigger automatic in-page fallback if blocked
                            next.url
                        } else {
                            next.url
                        }
                        AppDiagnosticsLog.log(
                            DiagCategory.DOWNLOAD,
                            "redirect hop=${redirects + 1} domain=${AppDiagnosticsLog.safeDomain(nextUrl.toString())}"
                        )
                        currentUrl = nextUrl
                        redirects++
                    }
                    is DownloadSecurity.UrlValidationResult.Invalid -> {
                        AppDiagnosticsLog.log(
                            DiagCategory.DOWNLOAD,
                            "redirect blocked reason=${next.reason}"
                        )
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
        youtubeVideoId: String? = null,
        sourceUrl: String? = null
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
                status = DownloadStatus.DOWNLOADING,
                isBuiltInEngine = false,
                downloadEngine = DownloadEngine.WEBSITE,
                sourceUrl = sourceUrl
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
                val resolvedMeta = resolveSaveMetadata(
                    candidateTitle = suggestedName,
                    fallbackName = "track_${System.currentTimeMillis()}.${detected.ext}",
                    ext = detected.ext,
                    mimeType = detected.mime
                )
                val resolvedName = resolvedMeta.fileName
                updateTask(taskId) { it.copy(fileName = resolvedName) }
                val committed = bytes.inputStream().use { stream ->
                    writeStreamToMusicMediaStore(
                        fileName = resolvedName,
                        mediaTitle = resolvedMeta.mediaTitle,
                        mediaArtist = resolvedMeta.mediaArtist,
                        mimeType = detected.mime,
                        totalBytes = bytes.size.toLong(),
                        inputStream = stream,
                        onProgress = { pct ->
                            updateTask(taskId) { it.copy(progressPercent = pct) }
                        }
                    )
                }
                val savedUri = finalizeDownloadedAudio(
                    taskId = taskId,
                    fileName = resolvedName,
                    rawSavedUri = committed.savedUri,
                    sourceUrl = "portal-blob",
                    fallbackMetadata = committed.fallbackMetadata,
                    embeddedArtBytes = committed.embeddedArtBytes,
                    youtubeVideoId = youtubeVideoId
                )
                _activePhase.value = DownloadPipelinePhase.DONE
                DownloadDiagnosticsLogger.logFinish(DownloadEngine.WEBSITE, sourceUrl)
                updateTask(taskId) {
                    it.copy(
                        progressPercent = 100,
                        status = DownloadStatus.SAVED,
                        savedUri = savedUri,
                        downloadEngine = DownloadEngine.WEBSITE,
                        errorMessage = null,
                        errorReason = null,
                        rawErrorDetails = null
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
                _activePhase.value = DownloadPipelinePhase.IDLE
                val rawErr = DownloadEnginePolicy.extractRawErrorText(err)
                val mappedReason = DownloadErrorClassifier.classifyWebsiteError(rawErr, err)
                DownloadDiagnosticsLogger.logError(
                    engine = DownloadEngine.WEBSITE,
                    url = sourceUrl,
                    reason = mappedReason,
                    rawError = rawErr,
                    context = appContext
                )
                updateTask(taskId) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        errorMessage = mappedReason.label,
                        errorReason = mappedReason.label,
                        rawErrorDetails = rawErr,
                        downloadEngine = DownloadEngine.WEBSITE,
                        sourceUrl = sourceUrl
                    )
                }
            }
        }
    }

    /**
     * Begins a chunked WebView blob download into an atomic cache temp file.
     * Each ~512 KB base64 chunk is appended via [appendBlobChunk] and committed via [finishBlobSession].
     */
    fun startBlobSession(
        suggestedName: String?,
        mimeType: String?,
        expectedTotalBytes: Long,
        youtubeVideoId: String? = null,
        sourceUrl: String? = null
    ): String {
        val taskId = UUID.randomUUID().toString()
        val finalName = DownloadSecurity.sanitizeFileName(
            suggestedName ?: "track_${System.currentTimeMillis()}.mp3",
            mimeType
        )
        val tempDir = File(appContext.cacheDir, "dl_tmp")
        val writer = try {
            ChunkedBlobWriter(
                tempDir = tempDir,
                expectedTotalBytes = expectedTotalBytes
            )
        } catch (t: Throwable) {
            val rawErr = DownloadEnginePolicy.extractRawErrorText(t)
            val mappedReason = DownloadErrorClassifier.classifyWebsiteError(rawErr, t)
            DownloadDiagnosticsLogger.logError(
                engine = DownloadEngine.WEBSITE,
                url = sourceUrl,
                reason = mappedReason,
                rawError = rawErr,
                context = appContext
            )
            upsertTask(
                DownloadTask(
                    id = taskId,
                    fileName = finalName,
                    progressPercent = 0,
                    status = DownloadStatus.FAILED,
                    errorMessage = mappedReason.label,
                    isBuiltInEngine = false,
                    downloadEngine = DownloadEngine.WEBSITE,
                    sourceUrl = sourceUrl,
                    errorReason = mappedReason.label,
                    rawErrorDetails = rawErr
                )
            )
            throw t
        }
        activeBlobSessions[taskId] = ActiveBlobSession(
            taskId = taskId,
            suggestedName = suggestedName,
            mimeType = mimeType,
            expectedTotalBytes = expectedTotalBytes,
            youtubeVideoId = youtubeVideoId,
            sourceUrl = sourceUrl,
            writer = writer
        )
        _activePhase.value = DownloadPipelinePhase.DOWNLOADING
        upsertTask(
            DownloadTask(
                id = taskId,
                fileName = finalName,
                progressPercent = 0,
                status = DownloadStatus.DOWNLOADING,
                isBuiltInEngine = false,
                downloadEngine = DownloadEngine.WEBSITE,
                sourceUrl = sourceUrl
            )
        )
        return taskId
    }

    suspend fun appendBlobChunk(sessionId: String, base64Chunk: String): Long {
        val session = activeBlobSessions[sessionId]
            ?: throw IOException("Blob download session not found")
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            try {
                val written = session.writer.appendBase64Chunk(base64Chunk)
                if (session.expectedTotalBytes > 0L) {
                    val pct = ((written * 95L) / session.expectedTotalBytes).toInt().coerceIn(0, 95)
                    updateTask(sessionId) { it.copy(progressPercent = pct) }
                }
                written
            } catch (t: Throwable) {
                activeBlobSessions.remove(sessionId)
                session.writer.abortAndDelete()
                _activePhase.value = DownloadPipelinePhase.IDLE
                val rawErr = DownloadEnginePolicy.extractRawErrorText(t)
                val mappedReason = DownloadErrorClassifier.classifyWebsiteError(rawErr, t)
                DownloadDiagnosticsLogger.logError(
                    engine = DownloadEngine.WEBSITE,
                    url = session.sourceUrl,
                    reason = mappedReason,
                    rawError = rawErr,
                    context = appContext
                )
                updateTask(sessionId) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        errorMessage = mappedReason.label,
                        errorReason = mappedReason.label,
                        rawErrorDetails = rawErr,
                        downloadEngine = DownloadEngine.WEBSITE,
                        sourceUrl = session.sourceUrl
                    )
                }
                throw t
            }
        }
    }

    suspend fun finishBlobSession(sessionId: String) {
        val session = activeBlobSessions.remove(sessionId) ?: return
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                _activePhase.value = DownloadPipelinePhase.VERIFYING
                val (tempFile, detected) = session.writer.finish()
                val writtenBytes = tempFile.length()
                AppDiagnosticsLog.log(
                    DiagCategory.DOWNLOAD,
                    "blob audio check ok format=${detected.ext} bytes=$writtenBytes"
                )
                val resolvedMeta = resolveSaveMetadata(
                    candidateTitle = session.suggestedName,
                    fallbackName = "track_${System.currentTimeMillis()}.${detected.ext}",
                    ext = detected.ext,
                    mimeType = detected.mime
                )
                val resolvedName = resolvedMeta.fileName
                updateTask(sessionId) { it.copy(fileName = resolvedName) }
                val (fallbackMeta, embeddedArtBytes) = probeLocalAudioFile(
                    file = tempFile,
                    fileName = resolvedName,
                    fallbackTitle = resolvedMeta.mediaTitle,
                    fallbackArtist = resolvedMeta.mediaArtist,
                    mimeType = detected.mime
                )
                _activePhase.value = DownloadPipelinePhase.SAVING
                val rawSavedUri = commitTempFileToMusicMediaStore(
                    tempFile = tempFile,
                    fileName = resolvedName,
                    mediaTitle = resolvedMeta.mediaTitle,
                    mediaArtist = resolvedMeta.mediaArtist,
                    mimeType = detected.mime,
                    onProgress = { pct ->
                        updateTask(sessionId) { it.copy(progressPercent = pct) }
                    }
                )
                AppDiagnosticsLog.log(
                    DiagCategory.DOWNLOAD,
                    "MediaStore save ok source=blob bytes=$writtenBytes"
                )
                val savedUri = finalizeDownloadedAudio(
                    taskId = sessionId,
                    fileName = resolvedName,
                    rawSavedUri = rawSavedUri,
                    sourceUrl = "portal-blob",
                    fallbackMetadata = fallbackMeta,
                    embeddedArtBytes = embeddedArtBytes,
                    youtubeVideoId = session.youtubeVideoId
                )
                _activePhase.value = DownloadPipelinePhase.DONE
                DownloadDiagnosticsLogger.logFinish(DownloadEngine.WEBSITE, session.sourceUrl)
                updateTask(sessionId) {
                    it.copy(
                        fileName = resolvedName,
                        progressPercent = 100,
                        status = DownloadStatus.SAVED,
                        savedUri = savedUri,
                        downloadEngine = DownloadEngine.WEBSITE,
                        errorMessage = null,
                        errorReason = null,
                        rawErrorDetails = null
                    )
                }
                _completedEvents.tryEmit(
                    DownloadCompletedEvent(
                        id = sessionId,
                        fileName = resolvedName,
                        savedUri = savedUri,
                        sourceUrl = "portal-blob"
                    )
                )
            }.onFailure { err ->
                session.writer.abortAndDelete()
                _activePhase.value = DownloadPipelinePhase.IDLE
                val rawErr = DownloadEnginePolicy.extractRawErrorText(err)
                val mappedReason = DownloadErrorClassifier.classifyWebsiteError(rawErr, err)
                DownloadDiagnosticsLogger.logError(
                    engine = DownloadEngine.WEBSITE,
                    url = session.sourceUrl,
                    reason = mappedReason,
                    rawError = rawErr,
                    context = appContext
                )
                updateTask(sessionId) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        errorMessage = mappedReason.label,
                        errorReason = mappedReason.label,
                        rawErrorDetails = rawErr,
                        downloadEngine = DownloadEngine.WEBSITE,
                        sourceUrl = session.sourceUrl
                    )
                }
            }
        }
    }

    fun failBlobSession(sessionId: String, errorMessage: String) {
        val session = activeBlobSessions.remove(sessionId)
        session?.writer?.abortAndDelete()
        _activePhase.value = DownloadPipelinePhase.IDLE
        val mappedReason = DownloadErrorClassifier.classifyWebsiteError(errorMessage)
        DownloadDiagnosticsLogger.logError(
            engine = DownloadEngine.WEBSITE,
            url = session?.sourceUrl,
            reason = mappedReason,
            rawError = errorMessage,
            context = appContext
        )
        updateTask(sessionId) {
            it.copy(
                status = DownloadStatus.FAILED,
                errorMessage = mappedReason.label,
                errorReason = mappedReason.label,
                rawErrorDetails = errorMessage,
                downloadEngine = DownloadEngine.WEBSITE,
                sourceUrl = session?.sourceUrl ?: it.sourceUrl
            )
        }
    }

    fun cancelActiveDownloadsAndCleanupTemp(errorMessage: String = STALL_ERROR_MESSAGE) {
        AppDiagnosticsLog.log(DiagCategory.DOWNLOAD, "stall/cancel cleanup reason=${errorMessage.take(80)}")
        _activePhase.value = DownloadPipelinePhase.IDLE
        val mappedReason = DownloadErrorClassifier.classifyWebsiteError(errorMessage)
        val blobIds = activeBlobSessions.keys.toList()
        blobIds.forEach { id ->
            activeBlobSessions.remove(id)?.writer?.abortAndDelete()
        }
        val httpIds = activeHttpJobs.keys.toList()
        httpIds.forEach { id ->
            activeHttpJobs.remove(id)?.cancel()
        }
        _tasks.update { list ->
            list.map { task ->
                if (task.status == DownloadStatus.DOWNLOADING && !task.isBuiltInEngine) {
                    task.copy(
                        status = DownloadStatus.FAILED,
                        errorMessage = mappedReason.label,
                        errorReason = mappedReason.label,
                        rawErrorDetails = errorMessage,
                        downloadEngine = DownloadEngine.WEBSITE
                    )
                } else {
                    task
                }
            }
        }
        val tempDir = File(appContext.cacheDir, "dl_tmp")
        if (tempDir.exists() && tempDir.isDirectory) {
            tempDir.listFiles()?.forEach { file ->
                if (file.isFile && (file.name.endsWith(".tmp") || file.name.endsWith(".part"))) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    /**
     * Saves validated audio bytes ONLY via MediaStore into `Music/Encorde`.
     * Writes atomically to a private cache temp file first, then commits through ContentResolver.
     */
    private fun writeStreamToMusicMediaStore(
        fileName: String,
        mediaTitle: String,
        mediaArtist: String?,
        mimeType: String,
        totalBytes: Long,
        inputStream: InputStream,
        onBytesWritten: (Long) -> Unit = {},
        onProgress: (Int) -> Unit
    ): CommittedMediaStoreAudio {
        val safeName = DownloadSecurity.sanitizeFileName(fileName, mimeType)
        val tempDir = File(appContext.cacheDir, "dl_tmp")
        val tempFile = downloadStreamAtomicallyToTempFile(
            inputStream = inputStream,
            tempDir = tempDir,
            totalBytes = totalBytes,
            onProgress = { pct -> onProgress(((pct * 95) / 100).coerceIn(0, 95)) }
        )
        onBytesWritten(tempFile.length())
        _activePhase.value = DownloadPipelinePhase.VERIFYING
        val (fallbackMeta, embeddedArtBytes) = probeLocalAudioFile(
            file = tempFile,
            fileName = safeName,
            fallbackTitle = mediaTitle,
            fallbackArtist = mediaArtist,
            mimeType = mimeType
        )
        _activePhase.value = DownloadPipelinePhase.SAVING
        val savedUri = commitTempFileToMusicMediaStore(
            tempFile = tempFile,
            fileName = safeName,
            mediaTitle = mediaTitle,
            mediaArtist = mediaArtist,
            mimeType = mimeType,
            onProgress = onProgress
        )
        return CommittedMediaStoreAudio(
            savedUri = savedUri,
            fallbackMetadata = fallbackMeta,
            embeddedArtBytes = embeddedArtBytes
        )
    }

    @Suppress("DEPRECATION")
    private fun commitTempFileToMusicMediaStore(
        tempFile: File,
        fileName: String,
        mediaTitle: String,
        mediaArtist: String?,
        mimeType: String,
        onProgress: (Int) -> Unit
    ): String {
        testMediaStoreCommitter?.let { customCommit ->
            try {
                val committed = customCommit(tempFile, fileName, mediaTitle, mediaArtist, mimeType)
                onProgress(99)
                return canonicalTrackUri(committed)
            } finally {
                if (tempFile.exists()) {
                    runCatching { tempFile.delete() }
                }
            }
        }
        val safeName = DownloadSecurity.sanitizeFileName(fileName, mimeType)
        val cleanTitle = mediaTitle.trim().ifBlank { safeName.substringBeforeLast('.') }
        val cleanArtist = mediaArtist?.trim()?.takeIf {
            it.isNotBlank() &&
                !it.equals(TrackMetadataParser.UNKNOWN_ARTIST, ignoreCase = true) &&
                !it.equals("<unknown>", ignoreCase = true)
        }
        try {
            val resolver = appContext.contentResolver
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, safeName)
                    put(MediaStore.Audio.Media.TITLE, cleanTitle)
                    if (cleanArtist != null) {
                        put(MediaStore.Audio.Media.ARTIST, cleanArtist)
                    }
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
                    return canonicalTrackUri(itemUri.toString())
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
                    put(MediaStore.Audio.Media.TITLE, cleanTitle)
                    if (cleanArtist != null) {
                        put(MediaStore.Audio.Media.ARTIST, cleanArtist)
                    }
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
                    return canonicalTrackUri(itemUri.toString())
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

    /**
     * Inserts or replaces a task owned by the built-in download engine.
     */
    fun upsertEngineTask(task: DownloadTask) {
        _tasks.update { list ->
            val exists = list.any { it.id == task.id }
            if (exists) list.map { if (it.id == task.id) task else it } else listOf(task) + list
        }
    }

    /**
     * Updates an existing built-in engine task in place.
     */
    fun updateEngineTask(id: String, transform: (DownloadTask) -> DownloadTask) {
        updateTask(id, transform)
    }

    /**
     * Validates a local audio file produced by the built-in engine through [DownloadSecurity],
     * parses title/artist with [TrackMetadataParser] via [resolveSaveMetadata], commits it to
     * `Music/Encorde` via MediaStore, caches cover art, and emits the shared completion event
     * (library refresh, play counts, history, snackbar).
     */
    suspend fun importVerifiedLocalAudioFile(
        taskId: String,
        sourceFile: File,
        candidateTitle: String?,
        sourceUrl: String,
        thumbnailUrl: String? = null,
        youtubeVideoId: String? = null
    ): String = kotlinx.coroutines.withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || !sourceFile.isFile) {
            throw IOException("Downloaded audio file is missing")
        }
        val fileLen = sourceFile.length()
        if (fileLen <= 0L) {
            throw IOException("Downloaded audio file was empty")
        }
        if (fileLen > MAX_DOWNLOAD_BYTES) {
            throw IOException("Audio file exceeds maximum supported size (300 MB)")
        }

        val header = ByteArray(64)
        val headerRead = FileInputStream(sourceFile).use { input ->
            input.read(header)
        }
        if (headerRead <= 0) {
            throw IOException("Downloaded audio file was empty")
        }
        val detected = DownloadSecurity.sniffAudioFormat(header, headerRead)
            ?: throw IOException("Downloaded content is not valid audio")

        AppDiagnosticsLog.log(
            DiagCategory.DOWNLOAD,
            "engine audio check ok domain=${AppDiagnosticsLog.safeDomain(sourceUrl)} format=${detected.ext} bytes=$fileLen"
        )

        val resolvedMeta = resolveSaveMetadata(
            candidateTitle = candidateTitle,
            fallbackName = sourceFile.name,
            ext = detected.ext,
            mimeType = detected.mime
        )
        val finalName = resolvedMeta.fileName
        updateTask(taskId) {
            it.copy(
                fileName = finalName,
                progressPercent = 98,
                statusDetail = "Saving to Music/Encorde…"
            )
        }

        val (fallbackMeta, embeddedArtBytes) = probeLocalAudioFile(
            file = sourceFile,
            fileName = finalName,
            fallbackTitle = resolvedMeta.mediaTitle,
            fallbackArtist = resolvedMeta.mediaArtist,
            mimeType = detected.mime
        )

        val rawSavedUri = commitTempFileToMusicMediaStore(
            tempFile = sourceFile,
            fileName = finalName,
            mediaTitle = resolvedMeta.mediaTitle,
            mediaArtist = resolvedMeta.mediaArtist,
            mimeType = detected.mime,
            onProgress = { pct ->
                updateTask(taskId) { it.copy(progressPercent = pct.coerceAtLeast(98)) }
            }
        )

        AppDiagnosticsLog.log(
            DiagCategory.DOWNLOAD,
            "engine MediaStore save ok domain=${AppDiagnosticsLog.safeDomain(sourceUrl)} bytes=$fileLen"
        )

        val savedUri = finalizeDownloadedAudio(
            taskId = taskId,
            fileName = finalName,
            rawSavedUri = rawSavedUri,
            sourceUrl = sourceUrl,
            fallbackMetadata = fallbackMeta,
            embeddedArtBytes = embeddedArtBytes,
            thumbnailUrl = thumbnailUrl,
            youtubeVideoId = youtubeVideoId
        )

        updateTask(taskId) {
            it.copy(
                fileName = finalName,
                progressPercent = 100,
                status = DownloadStatus.SAVED,
                savedUri = savedUri,
                statusDetail = null,
                errorMessage = null
            )
        }
        _completedEvents.tryEmit(
            DownloadCompletedEvent(
                id = taskId,
                fileName = finalName,
                savedUri = savedUri,
                sourceUrl = sourceUrl
            )
        )
        savedUri
    }

    private fun upsertTask(task: DownloadTask) {
        _tasks.update { list -> listOf(task) + list }
    }

    private fun removeTask(id: String) {
        _tasks.update { list -> list.filterNot { it.id == id } }
    }

    fun clearSavedTrackReferences(uris: Collection<String>) {
        if (uris.isEmpty()) return
        val targets = uris.mapTo(HashSet(uris.size)) { canonicalTrackUri(it) }
        _tasks.update { list ->
            var changed = false
            val mapped = list.map { task ->
                val saved = task.savedUri
                if (saved != null && canonicalTrackUri(saved) in targets) {
                    changed = true
                    task.copy(savedUri = null)
                } else {
                    task
                }
            }
            if (changed) mapped else list
        }
    }

    private fun updateTask(id: String, transform: (DownloadTask) -> DownloadTask) {
        _tasks.update { list ->
            list.map { if (it.id == id) transform(it) else it }
        }
    }
}
