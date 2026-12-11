package com.example.downloader

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
import com.example.data.media.AlbumArtCache
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

sealed interface EngineInitState {
    data object Initializing : EngineInitState
    data class Ready(val ytDlpVersion: String) : EngineInitState
    data class Failed(val reason: String) : EngineInitState
}

data class ParsedTrackInfo(
    val title: String,
    val safeThumb: String?,
    val videoId: String?
)

/**
 * Built-in audio download engine powered by `youtubedl-android` (yt-dlp + Python + FFmpeg + QuickJS).
 *
 * Initialized once in [com.example.EncordeApplication.onCreate] on [Dispatchers.IO].
 * Failure is isolated to the built-in downloader and logged to Diagnostics; the rest of the app
 * continues working normally.
 */
object BuiltInDownloadEngine {

    const val CROP_CONFIG_LINE =
        """--ppa "ffmpeg: -c:v mjpeg -vf crop=\"'if(gt(ih,iw),iw,ih)':'if(gt(iw,ih),ih,iw)'\"""""

    const val ENGINE_CACHE_DIR_NAME = "yt-dlp-cache"
    const val ENGINE_CACHE_MAX_BYTES = 50L * 1024L * 1024L
    const val FAST_HTTP_CHUNK_SIZE = "10M"

    private val NON_FALLBACK_FAST_REASONS = setOf(
        DownloadErrorReason.CANCELLED,
        DownloadErrorReason.NO_INTERNET,
        DownloadErrorReason.STORAGE_FULL,
        DownloadErrorReason.PERMISSION_DENIED
    )

    private val SAFE_INFO_OPTION_PAIRS: List<Pair<String, String?>> = listOf(
        "--dump-json" to null,
        "--no-playlist" to null,
        "-R" to "1",
        "--socket-timeout" to "5"
    )

    private val SAFE_DOWNLOAD_STATIC_OPTION_PAIRS: List<Pair<String, String?>> = listOf(
        "-x" to null,
        "--audio-format" to "mp3",
        "--audio-quality" to "0",
        "--no-playlist" to null,
        "--no-mtime" to null,
        "--concurrent-fragments" to "8",
        "--embed-metadata" to null,
        "--embed-thumbnail" to null,
        "--convert-thumbnails" to "jpg",
        "--parse-metadata" to "%(track,title)s:%(meta_title)s",
        "--parse-metadata" to "%(artist,uploader)s:%(meta_artist)s",
        "--parse-metadata" to "%(release_year,upload_date)s:%(meta_date)s",
        "-o" to "%(title).200B.%(ext)s"
    )

    private val HTTP_URL_CANDIDATE_REGEX = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val TRAILING_PUNCTUATION = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'')

    private val initStarted = AtomicBoolean(false)
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<EngineInitState>(EngineInitState.Initializing)
    val state: StateFlow<EngineInitState> = _state.asStateFlow()

    @Volatile
    private var cachedYtDlpVersion: String = "unknown"

    fun initAsync(context: Context) {
        if (!initStarted.compareAndSet(false, true)) return
        if ("robolectric".equals(runCatching { Build.FINGERPRINT }.getOrNull(), ignoreCase = true)) {
            _state.value = EngineInitState.Failed("Native engine unavailable in Robolectric JVM")
            return
        }
        val appContext = context.applicationContext ?: context
        initScope.launch {
            runCatching {
                YoutubeDL.getInstance().init(appContext)
                FFmpeg.getInstance().init(appContext)
                val ver = runCatching { YoutubeDL.getInstance().version(appContext) }
                    .getOrNull()
                    ?.trim()
                    .orEmpty()
                    .ifBlank { "unknown" }
                cachedYtDlpVersion = ver
                _state.value = EngineInitState.Ready(ver)
                AppDiagnosticsLog.log(
                    DiagCategory.DOWNLOAD,
                    "engine init ready app=v${BuildConfig.VERSION_NAME} ytdlp=$ver abi=${primaryAbi()}"
                )
            }.onFailure { err ->
                val reason = "${err.javaClass.simpleName}: ${err.message.orEmpty().ifBlank { "Engine initialization failed" }}"
                _state.value = EngineInitState.Failed(reason)
                logDownloadError(url = null, detail = "engine_init_failed $reason")
            }
        }
    }

    fun currentYtDlpVersion(context: Context? = null): String {
        if (cachedYtDlpVersion != "unknown") return cachedYtDlpVersion
        if (context != null) {
            return refreshCachedYtDlpVersion(context)
        }
        return cachedYtDlpVersion
    }

    fun refreshCachedYtDlpVersion(context: Context): String {
        val resolved = runCatching { YoutubeDL.getInstance().version(context.applicationContext ?: context) }
            .getOrNull()
            ?.trim()
        if (!resolved.isNullOrBlank()) {
            cachedYtDlpVersion = resolved
            return resolved
        }
        return cachedYtDlpVersion
    }

    fun primaryAbi(): String {
        val supported = runCatching { Build.SUPPORTED_ABIS }.getOrNull()
        val first = supported?.firstOrNull()?.takeIf { it.isNotBlank() }
        return first ?: "unknown"
    }

    /**
     * Formats a DOWNLOAD diagnostic error line containing:
     * app version, yt-dlp version, device ABI, URL host (never full URL/cookies/tokens), and detail.
     */
    fun formatDiagnosticError(url: String?, detail: String, context: Context? = null): String {
        val appVer = BuildConfig.VERSION_NAME
        val ytdlpVer = currentYtDlpVersion(context)
        val abi = primaryAbi()
        val host = AppDiagnosticsLog.safeDomain(url)
        val safeDetail = redactSensitiveData(detail)
        return "app=v$appVer ytdlp=$ytdlpVer abi=$abi host=$host $safeDetail"
    }

    fun logDownloadError(url: String?, detail: String, context: Context? = null) {
        AppDiagnosticsLog.log(
            DiagCategory.DOWNLOAD,
            formatDiagnosticError(url = url, detail = detail, context = context)
        )
    }

    /**
     * Redacts cookies, tokens, authorization headers, and URL query strings so secrets
     * never appear in Diagnostics logs or "Copy error" reports.
     */
    fun redactSensitiveData(raw: String): String {
        return raw
            // Redact Cookie / Set-Cookie / Authorization HTTP header lines
            .replace(Regex("""(?im)\b(set-cookie|cookie|authorization)\s*:\s*[^\r\n]+"""), "$1: [redacted]")
            // Redact Bearer tokens
            .replace(Regex("""(?i)\bBearer\s+[A-Za-z0-9\-._~+/]+=*"""), "Bearer [redacted]")
            // Redact --cookies / --cookies-from-browser flags and paths
            .replace(Regex("""(?i)--cookies(?:-[a-z-]+)?(?:\s+|=)\S+"""), "--cookies [redacted]")
            // Redact query strings on embedded http(s) URLs (may carry sig/token/n/cookie params)
            .replace(Regex("""(https?://[^\s"'<>?#]+)\?[^\s"'<>#]+""", RegexOption.IGNORE_CASE), "$1?[redacted]")
            // Redact key=value / key: value tokens, cookies, and YouTube session identifiers
            .replace(
                Regex("""(?i)\b(access_token|refresh_token|id_token|po_token|pot|token|sig|signature|n_sig|nsig|key|apikey|api_key|set-cookie|cookie|cookies|auth(?:_?token)?|session(?:_?id)?|sapisid|apisid|hsid|ssid|sid|psid|__secure-[a-z0-9_-]+|login_info|visitor_info1_live|xsrf(?:_?token)?|csrf(?:_?token)?|secret)\s*[:=]\s*[^\s&;,"']+"""),
                "$1=[redacted]"
            )
    }

    /**
     * Extracts the first valid `http://` or `https://` URL from pasted or shared text
     * (e.g. "Check out this track https://youtu.be/abc123").
     * Rejects non-http(s) schemes (`file:`, `content:`, `javascript:`, `data:`, `intent:`) and plain text.
     */
    fun extractFirstHttpUrl(rawText: String?): DownloadSecurity.UrlValidationResult {
        val text = rawText?.trim().orEmpty()
        if (text.isEmpty()) {
            return DownloadSecurity.UrlValidationResult.Invalid("Paste or share an http:// or https:// link first.")
        }

        val match = HTTP_URL_CANDIDATE_REGEX.find(text)
        if (match == null) {
            return DownloadSecurity.UrlValidationResult.Invalid("Only http:// and https:// links are supported.")
        }

        val candidate = trimTrailingUnmatchedPunctuation(match.value)
        return DownloadSecurity.validateDownloadUrl(candidate)
    }

    private fun trimTrailingUnmatchedPunctuation(raw: String): String {
        var result = raw
        while (result.isNotEmpty() && result.last() in TRAILING_PUNCTUATION) {
            val last = result.last()
            if (last == ')' && result.count { it == '(' } >= result.count { it == ')' }) {
                break
            }
            if (last == ']' && result.count { it == '[' } >= result.count { it == ']' }) {
                break
            }
            result = result.dropLast(1)
        }
        return result
    }

    /**
     * Frozen safe-path info arguments, flag for flag.
     */
    fun safeInfoArgs(url: String): List<String> = buildList {
        SAFE_INFO_OPTION_PAIRS.forEach { (flag, value) ->
            add(flag)
            if (value != null) add(value)
        }
        add(url)
    }

    /**
     * Frozen safe-path download arguments, flag for flag.
     */
    fun safeDownloadArgs(
        url: String,
        downloadDir: File,
        tempDir: File,
        configFile: File
    ): List<String> = buildList {
        SAFE_DOWNLOAD_STATIC_OPTION_PAIRS.forEach { (flag, value) ->
            add(flag)
            if (value != null) add(value)
        }
        add("-P")
        add(downloadDir.absolutePath)
        add("-P")
        add("temp:${tempDir.absolutePath}")
        add("--config")
        add(configFile.absolutePath)
        add(url)
    }

    /**
     * Step 4a (Seal pattern, safe path): fetch metadata JSON via `getInfo` before starting download.
     */
    fun buildSafeInfoRequest(url: String): YoutubeDLRequest {
        val req = YoutubeDLRequest(url)
        SAFE_INFO_OPTION_PAIRS.forEach { (flag, value) ->
            if (value == null) req.addOption(flag) else req.addOption(flag, value)
        }
        return req
    }

    fun buildInfoRequest(url: String): YoutubeDLRequest = buildSafeInfoRequest(url)

    /**
     * Fast path info request: identical to safe info plus `--cache-dir <yt-dlp-cache>`.
     */
    fun buildFastInfoRequest(url: String, cacheDir: File): YoutubeDLRequest {
        return buildSafeInfoRequest(url)
            .addOption("--cache-dir", cacheDir.absolutePath)
    }

    /**
     * Step 4b (Seal pattern, safe path): builds the exact argument list for audio extraction + square cover.
     * The URL is held as a separate argument inside [YoutubeDLRequest] (never concatenated into a shell string).
     * Intentionally omits `--js-runtimes`, `--ffmpeg-location`, and `--no-cache-dir` because `youtubedl-android` adds them.
     */
    fun buildSafeDownloadRequest(
        url: String,
        downloadDir: File,
        tempDir: File,
        configFile: File
    ): YoutubeDLRequest {
        val req = YoutubeDLRequest(url)
        SAFE_DOWNLOAD_STATIC_OPTION_PAIRS.forEach { (flag, value) ->
            if (value == null) req.addOption(flag) else req.addOption(flag, value)
        }
        return req
            .addOption("-P", downloadDir.absolutePath)
            .addOption("-P", "temp:${tempDir.absolutePath}")
            .addOption("--config", configFile.absolutePath)
    }

    fun buildDownloadRequest(
        url: String,
        downloadDir: File,
        tempDir: File,
        configFile: File
    ): YoutubeDLRequest = buildSafeDownloadRequest(
        url = url,
        downloadDir = downloadDir,
        tempDir = tempDir,
        configFile = configFile
    )

    /**
     * Fast path download request: reuses extracted metadata via `--load-info-json <file>` with an empty
     * URL list, enables persistent `--cache-dir`, and chunks HTTP transfers with `--http-chunk-size 10M`.
     */
    fun buildFastDownloadRequest(
        infoJsonFile: File,
        downloadDir: File,
        tempDir: File,
        configFile: File,
        cacheDir: File
    ): YoutubeDLRequest {
        val req = YoutubeDLRequest(emptyList<String>())
        SAFE_DOWNLOAD_STATIC_OPTION_PAIRS.forEach { (flag, value) ->
            if (value == null) req.addOption(flag) else req.addOption(flag, value)
        }
        return req
            .addOption("-P", downloadDir.absolutePath)
            .addOption("-P", "temp:${tempDir.absolutePath}")
            .addOption("--config", configFile.absolutePath)
            .addOption("--load-info-json", infoJsonFile.absolutePath)
            .addOption("--cache-dir", cacheDir.absolutePath)
            .addOption("--http-chunk-size", FAST_HTTP_CHUNK_SIZE)
    }

    fun engineCacheDir(context: Context): File {
        val base = (context.applicationContext ?: context).cacheDir
        return File(base, ENGINE_CACHE_DIR_NAME)
    }

    fun directorySizeBytes(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length().coerceAtLeast(0L)
        return dir.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length().coerceAtLeast(0L) }
    }

    fun trimEngineCacheIfOverLimit(
        context: Context,
        maxBytes: Long = ENGINE_CACHE_MAX_BYTES
    ): Boolean {
        val cacheDir = engineCacheDir(context)
        val sizeBytes = directorySizeBytes(cacheDir)
        if (sizeBytes <= maxBytes) return false
        clearEngineCache(context, reason = "startup_over_50mb")
        return true
    }

    fun clearEngineCache(
        context: Context,
        reason: String = "manual"
    ): Long {
        val cacheDir = engineCacheDir(context)
        val sizeBytes = directorySizeBytes(cacheDir)
        runCatching {
            if (cacheDir.exists()) {
                cacheDir.listFiles()?.forEach { child ->
                    child.deleteRecursively()
                }
            }
        }
        AppDiagnosticsLog.log(
            DiagCategory.DOWNLOAD,
            "engine=built-in event=cache_cleared reason=$reason freed_bytes=$sizeBytes"
        )
        return sizeBytes
    }

    fun writeInfoJsonFile(infoJsonFile: File, rawJson: String): File {
        infoJsonFile.parentFile?.mkdirs()
        infoJsonFile.writeText(rawJson, Charsets.UTF_8)
        return infoJsonFile
    }

    fun parseInfoJson(rawJson: String, sourceUrl: String): ParsedTrackInfo {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            throw IllegalStateException("Empty info JSON output")
        }
        val json = runCatching { JSONObject(trimmed) }.getOrElse { err ->
            throw IllegalStateException("Invalid info JSON output: ${err.message}", err)
        }
        val resolvedTitle = json.optString("title").trim().takeIf { it.isNotBlank() }
            ?: json.optString("fulltitle").trim().takeIf { it.isNotBlank() }
            ?: "Encorde track"
        val rawThumb = json.optString("thumbnail").trim()
        val safeThumb = rawThumb.takeIf { it.isNotBlank() && DownloadSecurity.isSafeHttpUrl(it) }
        val videoId = json.optString("id").trim().takeIf { it.isNotBlank() }
            ?: AlbumArtCache.extractYoutubeVideoId(sourceUrl)
        return ParsedTrackInfo(
            title = resolvedTitle,
            safeThumb = safeThumb,
            videoId = videoId
        )
    }

    fun isFastPathFallbackEligible(
        reason: DownloadErrorReason,
        isCancelled: Boolean = false,
        throwable: Throwable? = null
    ): Boolean {
        if (isCancelled || throwable is CancellationException || throwable is YoutubeDL.CanceledException) {
            return false
        }
        return reason !in NON_FALLBACK_FAST_REASONS
    }

    fun isPostProcessingLine(line: String): Boolean {
        return line.contains("[ExtractAudio]", ignoreCase = true) ||
            line.contains("[ffmpeg]", ignoreCase = true) ||
            line.contains("[EmbedThumbnail]", ignoreCase = true) ||
            line.contains("[Metadata]", ignoreCase = true) ||
            line.contains("[ThumbnailsConvertor]", ignoreCase = true)
    }

    fun formatElapsedDuration(totalMs: Long): String {
        val clamped = totalMs.coerceAtLeast(0L)
        return when {
            clamped < 1_000L -> String.format(Locale.US, "%.1fs", clamped / 1000.0)
            clamped < 60_000L -> String.format(Locale.US, "%.1fs", clamped / 1000.0)
            else -> {
                val totalSeconds = clamped / 1000L
                val minutes = totalSeconds / 60L
                val seconds = totalSeconds % 60L
                "${minutes}m ${seconds}s"
            }
        }
    }

    /**
     * Writes the exact per-download FFmpeg square-crop postprocessor config line.
     */
    fun writeCropConfigFile(configFile: File): File {
        configFile.parentFile?.mkdirs()
        configFile.writeText(CROP_CONFIG_LINE, Charsets.UTF_8)
        return configFile
    }

    /**
     * Deletes all partial, temp, thumbnail, config, info JSON, and working directory files for a download job.
     */
    @JvmOverloads
    fun cleanupDownloadArtifacts(
        downloadDir: File?,
        tempDir: File?,
        configFile: File?,
        infoJsonFile: File? = null
    ) {
        runCatching {
            if (infoJsonFile != null && infoJsonFile.exists()) {
                infoJsonFile.delete()
            }
        }
        runCatching {
            if (configFile != null && configFile.exists()) {
                configFile.delete()
            }
        }
        runCatching {
            if (tempDir != null && tempDir.exists()) {
                tempDir.deleteRecursively()
            }
        }
        runCatching {
            if (downloadDir != null && downloadDir.exists()) {
                downloadDir.deleteRecursively()
            }
        }
    }

    /**
     * Formats an ETA in seconds (from yt-dlp callback) as `mm:ss` or `hh:mm:ss`.
     */
    fun formatEtaSeconds(etaInSeconds: Long): String? {
        if (etaInSeconds <= 0L || etaInSeconds > 24L * 3600L) return null
        val hours = etaInSeconds / 3600L
        val mins = (etaInSeconds % 3600L) / 60L
        val secs = etaInSeconds % 60L
        return if (hours > 0L) {
            String.format("%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format("%02d:%02d", mins, secs)
        }
    }
}
