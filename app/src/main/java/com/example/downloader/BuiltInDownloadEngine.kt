package com.example.downloader

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

sealed interface EngineInitState {
    data object Initializing : EngineInitState
    data class Ready(val ytDlpVersion: String) : EngineInitState
    data class Failed(val reason: String) : EngineInitState
}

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
     * Step 4a (Seal pattern): fetch metadata JSON via `getInfo` before starting download.
     */
    fun buildInfoRequest(url: String): YoutubeDLRequest {
        return YoutubeDLRequest(url)
            .addOption("--dump-json")
            .addOption("--no-playlist")
            .addOption("-R", "1")
            .addOption("--socket-timeout", "5")
    }

    /**
     * Step 4b (Seal pattern): builds the exact argument list for audio extraction + square cover.
     * The URL is held as a separate argument inside [YoutubeDLRequest] (never concatenated into a shell string).
     * Intentionally omits `--js-runtimes`, `--ffmpeg-location`, and `--no-cache-dir` because `youtubedl-android` adds them.
     */
    fun buildDownloadRequest(
        url: String,
        downloadDir: File,
        tempDir: File,
        configFile: File
    ): YoutubeDLRequest {
        return YoutubeDLRequest(url)
            .addOption("-x")
            .addOption("--audio-format", "mp3")
            .addOption("--audio-quality", "0")
            .addOption("--no-playlist")
            .addOption("--no-mtime")
            .addOption("--concurrent-fragments", "8")
            .addOption("--embed-metadata")
            .addOption("--embed-thumbnail")
            .addOption("--convert-thumbnails", "jpg")
            .addOption("--parse-metadata", "%(track,title)s:%(meta_title)s")
            .addOption("--parse-metadata", "%(artist,uploader)s:%(meta_artist)s")
            .addOption("--parse-metadata", "%(release_year,upload_date)s:%(meta_date)s")
            .addOption("-o", "%(title).200B.%(ext)s")
            .addOption("-P", downloadDir.absolutePath)
            .addOption("-P", "temp:${tempDir.absolutePath}")
            .addOption("--config", configFile.absolutePath)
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
     * Deletes all partial, temp, thumbnail, config, and working directory files for a download job.
     */
    fun cleanupDownloadArtifacts(
        downloadDir: File?,
        tempDir: File?,
        configFile: File?
    ) {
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
