package com.example.downloader

import android.content.Context
import com.example.BuildConfig
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import kotlinx.coroutines.CancellationException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * User-selected engine routing mode saved in DataStore (`download_engine_choice`).
 */
enum class DownloadEngineChoice(val label: String) {
    BUILT_IN("Built-in"),
    WEBSITE("Website"),
    AUTO("Auto")
}

/**
 * Identifies which downloader engine handled (or failed) a download task.
 */
enum class DownloadEngine(
    val displayName: String,
    val viaLabel: String,
    val diagName: String
) {
    BUILT_IN(displayName = "Built-in", viaLabel = "via built-in", diagName = "built-in"),
    WEBSITE(displayName = "Website", viaLabel = "via website", diagName = "website");

    fun other(): DownloadEngine = when (this) {
        BUILT_IN -> WEBSITE
        WEBSITE -> BUILT_IN
    }
}

/**
 * Fixed set of plain-language download failure reasons shared by both Built-in (A) and Website (B).
 */
enum class DownloadErrorReason(
    val label: String,
    val isBuiltInEngineError: Boolean
) {
    NO_INTERNET("No internet", isBuiltInEngineError = false),
    LINK_NOT_SUPPORTED("Link not supported", isBuiltInEngineError = false),
    VIDEO_UNAVAILABLE_OR_PRIVATE("Video unavailable or private", isBuiltInEngineError = false),
    YOUTUBE_BLOCKED("YouTube blocked the request", isBuiltInEngineError = true),
    ENGINE_NEEDS_UPDATE("Engine needs update", isBuiltInEngineError = true),
    CONVERSION_FAILED("Conversion failed", isBuiltInEngineError = true),
    STORAGE_FULL("Storage full", isBuiltInEngineError = false),
    PERMISSION_DENIED("Permission denied", isBuiltInEngineError = false),
    WEBSITE_CHANGED_OR_UNREACHABLE("Website changed or unreachable", isBuiltInEngineError = false),
    CANCELLED("Cancelled", isBuiltInEngineError = false),
    UNKNOWN_ERROR("Unknown error", isBuiltInEngineError = false)
}

/**
 * Pure routing & retry/fallback coordinator for Built-in (A) and Website (B) downloaders.
 */
object DownloadEnginePolicy {

    const val UPDATE_COOLDOWN_MS = 60L * 60L * 1000L // 1 hour
    const val MAX_COPY_ERROR_LINES = 20

    /**
     * Resolves which engine should handle a link.
     * - If [directCard] is non-null (user tapped a card directly), ALWAYS uses that card's engine.
     * - Otherwise routes shared/pasted links according to [choice].
     */
    fun resolveInitialEngine(
        choice: DownloadEngineChoice,
        directCard: DownloadEngine? = null
    ): DownloadEngine {
        if (directCard != null) return directCard
        return when (choice) {
            DownloadEngineChoice.BUILT_IN -> DownloadEngine.BUILT_IN
            DownloadEngineChoice.WEBSITE -> DownloadEngine.WEBSITE
            DownloadEngineChoice.AUTO -> DownloadEngine.BUILT_IN
        }
    }

    /**
     * Returns whether an Auto fallback to Website (B) is allowed for this request.
     * Only enabled when routed via [DownloadEngineChoice.AUTO] (not when using Card A directly).
     */
    fun allowsAutoFallback(
        choice: DownloadEngineChoice,
        directCard: DownloadEngine? = null
    ): Boolean = directCard == null && choice == DownloadEngineChoice.AUTO

    /**
     * Returns true if the engine has not been updated within the last hour.
     */
    fun isUpdateEligible(lastUpdateTimeMs: Long, nowMs: Long): Boolean {
        if (lastUpdateTimeMs <= 0L) return true
        return (nowMs - lastUpdateTimeMs) >= UPDATE_COOLDOWN_MS
    }

    /**
     * Returns true if a failed built-in attempt qualifies for update-then-retry and (in Auto) fallback to B.
     * Explicitly NEVER triggers on cancel, no internet, storage full, permission denied,
     * unsupported link, or unavailable/private video.
     */
    fun isRetryableBuiltInEngineError(reason: DownloadErrorReason): Boolean {
        return reason.isBuiltInEngineError
    }

    /**
     * Outcome of executing a built-in download under the update-then-retry and Auto fallback policy.
     */
    sealed interface BuiltInRunOutcome<out T> {
        data class Succeeded<T>(val value: T, val attempts: Int) : BuiltInRunOutcome<T>
        data class Failed(
            val reason: DownloadErrorReason,
            val rawError: String,
            val attempts: Int,
            val shouldSwitchToWebsite: Boolean
        ) : BuiltInRunOutcome<Nothing>
    }

    /**
     * Executes built-in engine work with Task 2's exact policy:
     * 1. Runs attempt 1.
     * 2. If it fails with a retryable engine error and the engine was not updated in the last hour,
     *    runs [runNightlyUpdate] (`YoutubeDL.UpdateChannel.NIGHTLY`) once, persists version+time,
     *    and retries attempt 2 once.
     * 3. If it still fails with a retryable engine error and [allowAutoSwitchToWebsite] is true,
     *    returns [BuiltInRunOutcome.Failed] with `shouldSwitchToWebsite = true`.
     * 4. Never retries or switches to website on cancel, no internet, storage full, permission denied,
     *    link not supported, or unavailable/private video.
     */
    suspend fun <T> executeBuiltInWithRetryPolicy(
        allowAutoSwitchToWebsite: Boolean,
        nowMs: () -> Long = { System.currentTimeMillis() },
        getLastUpdateTimeMs: suspend () -> Long,
        onPersistUpdateInfo: suspend (version: String, updateTimeMs: Long) -> Unit,
        isCancelled: () -> Boolean,
        onBeforeUpdate: suspend () -> Unit = {},
        onBeforeRetry: suspend () -> Unit = {},
        runNightlyUpdate: suspend (YoutubeDL.UpdateChannel) -> Pair<String, String>,
        runAttempt: suspend (attemptNumber: Int) -> T
    ): BuiltInRunOutcome<T> {
        // Attempt 1
        val firstErr: Throwable = try {
            val value = runAttempt(1)
            return BuiltInRunOutcome.Succeeded(value, attempts = 1)
        } catch (t: Throwable) {
            t
        }

        if (isCancelled() || firstErr is CancellationException || firstErr is YoutubeDL.CanceledException) {
            return BuiltInRunOutcome.Failed(
                reason = DownloadErrorReason.CANCELLED,
                rawError = extractRawErrorText(firstErr),
                attempts = 1,
                shouldSwitchToWebsite = false
            )
        }

        val firstRaw = extractRawErrorText(firstErr)
        val firstReason = DownloadErrorClassifier.classifyBuiltInError(
            rawMessage = firstRaw,
            throwable = firstErr,
            isCancelled = false
        )

        // Never update, retry, or switch to B on non-engine errors
        if (!isRetryableBuiltInEngineError(firstReason)) {
            return BuiltInRunOutcome.Failed(
                reason = firstReason,
                rawError = firstRaw,
                attempts = 1,
                shouldSwitchToWebsite = false
            )
        }

        val lastUpdateMs = runCatching { getLastUpdateTimeMs() }.getOrDefault(0L)
        val currentMs = nowMs()
        if (!isUpdateEligible(lastUpdateMs, currentMs)) {
            // Updated within the last hour: skip update+retry; in Auto, switch to website
            return BuiltInRunOutcome.Failed(
                reason = firstReason,
                rawError = firstRaw,
                attempts = 1,
                shouldSwitchToWebsite = allowAutoSwitchToWebsite
            )
        }

        // Update once on NIGHTLY channel and persist version + timestamp
        onBeforeUpdate()
        val updateTime = nowMs()
        val (_, updatedVersion) = runCatching {
            runNightlyUpdate(YoutubeDL.UpdateChannel.NIGHTLY)
        }.getOrElse { err ->
            "error:${err.javaClass.simpleName}" to BuiltInDownloadEngine.currentYtDlpVersion()
        }
        runCatching { onPersistUpdateInfo(updatedVersion, updateTime) }

        if (isCancelled()) {
            return BuiltInRunOutcome.Failed(
                reason = DownloadErrorReason.CANCELLED,
                rawError = firstRaw,
                attempts = 1,
                shouldSwitchToWebsite = false
            )
        }

        // Attempt 2 (retry once after NIGHTLY update)
        onBeforeRetry()
        val secondErr: Throwable = try {
            val value = runAttempt(2)
            return BuiltInRunOutcome.Succeeded(value, attempts = 2)
        } catch (t: Throwable) {
            t
        }

        if (isCancelled() || secondErr is CancellationException || secondErr is YoutubeDL.CanceledException) {
            return BuiltInRunOutcome.Failed(
                reason = DownloadErrorReason.CANCELLED,
                rawError = extractRawErrorText(secondErr),
                attempts = 2,
                shouldSwitchToWebsite = false
            )
        }

        val secondRaw = extractRawErrorText(secondErr)
        val secondReason = DownloadErrorClassifier.classifyBuiltInError(
            rawMessage = secondRaw,
            throwable = secondErr,
            isCancelled = false
        )

        return BuiltInRunOutcome.Failed(
            reason = secondReason,
            rawError = secondRaw,
            attempts = 2,
            shouldSwitchToWebsite = allowAutoSwitchToWebsite && isRetryableBuiltInEngineError(secondReason)
        )
    }

    fun extractRawErrorText(throwable: Throwable?): String {
        if (throwable == null) return ""
        val msg = throwable.message?.trim().orEmpty()
        val causeMsg = throwable.cause?.message?.trim().orEmpty()
        return when {
            msg.isNotBlank() && causeMsg.isNotBlank() && !msg.contains(causeMsg) -> "$msg\n$causeMsg"
            msg.isNotBlank() -> msg
            causeMsg.isNotBlank() -> "${throwable.javaClass.simpleName}: $causeMsg"
            else -> throwable.javaClass.simpleName
        }
    }

    /**
     * Returns the first non-blank line of [rawError] with sensitive tokens/cookies redacted.
     */
    fun firstSanitizedErrorLine(rawError: String?): String {
        if (rawError.isNullOrBlank()) return ""
        val firstLine = rawError.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
        return BuiltInDownloadEngine.redactSensitiveData(firstLine).take(180)
    }

    /**
     * Builds the clipboard payload for the "Copy error" button (Task 3):
     * engine, reason, first 20 redacted raw error lines, app version, yt-dlp version, ABI, and URL host.
     * Never contains cookies, tokens, or full URL query parameters.
     */
    fun buildCopyErrorReport(
        engine: DownloadEngine,
        reason: DownloadErrorReason,
        rawError: String?,
        url: String?,
        context: Context? = null,
        ytDlpVersionOverride: String? = null
    ): String {
        val appVer = BuildConfig.VERSION_NAME
        val ytdlpVer = ytDlpVersionOverride?.takeIf { it.isNotBlank() }
            ?: BuiltInDownloadEngine.currentYtDlpVersion(context)
        val abi = BuiltInDownloadEngine.primaryAbi()
        val host = AppDiagnosticsLog.safeDomain(url)
        val safeLines = rawError
            .orEmpty()
            .lineSequence()
            .map { it.trimEnd() }
            .filter { it.isNotBlank() }
            .take(MAX_COPY_ERROR_LINES)
            .map { BuiltInDownloadEngine.redactSensitiveData(it) }
            .toList()

        return buildString {
            appendLine("Engine: ${engine.displayName}")
            appendLine("Reason: ${reason.label}")
            appendLine("App version: v$appVer")
            appendLine("yt-dlp version: $ytdlpVer")
            appendLine("ABI: $abi")
            appendLine("Host: $host")
            if (safeLines.isNotEmpty()) {
                appendLine("Error details:")
                safeLines.forEach { appendLine(it) }
            }
        }.trimEnd()
    }
}

/**
 * Maps raw yt-dlp, FFmpeg, MediaStore, OkHttp, and WebView converter errors into
 * the fixed set of plain-language [DownloadErrorReason] values.
 */
object DownloadErrorClassifier {

    fun classifyBuiltInError(
        rawMessage: String?,
        throwable: Throwable? = null,
        isCancelled: Boolean = false
    ): DownloadErrorReason {
        if (isCancelled || throwable is CancellationException || throwable is YoutubeDL.CanceledException) {
            return DownloadErrorReason.CANCELLED
        }
        val combined = buildString {
            if (!rawMessage.isNullOrBlank()) append(rawMessage).append('\n')
            if (throwable != null) {
                append(throwable.javaClass.simpleName).append(' ')
                if (!throwable.message.isNullOrBlank()) append(throwable.message)
            }
        }
        val lower = combined.lowercase()

        // 1. User cancel
        if (lower.contains("cancelled") || lower.contains("canceled")) {
            return DownloadErrorReason.CANCELLED
        }

        // 2. Storage full
        if (lower.contains("not enough storage") ||
            lower.contains("no space left") ||
            lower.contains("enospc") ||
            lower.contains("disk full") ||
            lower.contains("storage full")
        ) {
            return DownloadErrorReason.STORAGE_FULL
        }

        // 3. Permission denied (OS/filesystem — NOT HTTP 403)
        if (throwable is SecurityException ||
            lower.contains("permission denied") ||
            lower.contains("eacces") ||
            lower.contains("eperm") ||
            lower.contains("operation not permitted")
        ) {
            return DownloadErrorReason.PERMISSION_DENIED
        }

        // 4. No internet / DNS / unreachable network
        if (throwable is UnknownHostException ||
            throwable is ConnectException ||
            lower.contains("unable to resolve host") ||
            lower.contains("no address associated") ||
            lower.contains("name or service not known") ||
            lower.contains("temporary failure in name resolution") ||
            lower.contains("failed to resolve") ||
            lower.contains("network is unreachable") ||
            lower.contains("no internet") ||
            lower.contains("err_internet_disconnected") ||
            lower.contains("getaddrinfo failed")
        ) {
            return DownloadErrorReason.NO_INTERNET
        }

        // 5. Video unavailable or private
        if (lower.contains("private video") ||
            lower.contains("this video is private") ||
            lower.contains("video unavailable") ||
            lower.contains("this video is unavailable") ||
            lower.contains("this video is not available") ||
            lower.contains("has been removed") ||
            lower.contains("members-only") ||
            lower.contains("join this channel to get access") ||
            lower.contains("copyright claim") ||
            lower.contains("account associated with this video has been terminated") ||
            lower.contains("not available in your country") ||
            lower.contains("age-restricted")
        ) {
            return DownloadErrorReason.VIDEO_UNAVAILABLE_OR_PRIVATE
        }

        // 6. Link not supported
        if (lower.contains("unsupported url") ||
            lower.contains("is not a valid url") ||
            lower.contains("only http:// and https:// links") ||
            lower.contains("paste or share an http") ||
            lower.contains("invalid url") ||
            lower.contains("unsupported scheme") ||
            lower.contains("link not supported")
        ) {
            return DownloadErrorReason.LINK_NOT_SUPPORTED
        }

        // 7. YouTube blocked the request (engine error -> retryable & Auto-switchable)
        if (lower.contains("sign in to confirm") ||
            lower.contains("not a bot") ||
            lower.contains("http error 403") ||
            lower.contains("403: forbidden") ||
            lower.contains("403 forbidden") ||
            lower.contains("http 403") ||
            lower.contains("http error 410") ||
            lower.contains("410: gone") ||
            lower.contains("410 gone") ||
            lower.contains("http 410") ||
            lower.contains("http error 429") ||
            lower.contains("too many requests") ||
            lower.contains("po token") ||
            lower.contains("po_token")
        ) {
            return DownloadErrorReason.YOUTUBE_BLOCKED
        }

        // 8. Engine needs update (yt-dlp extraction / signature / JS challenge failures)
        if (lower.contains("unable to extract") ||
            lower.contains("signature solving failed") ||
            lower.contains("n challenge") ||
            lower.contains("nsig") ||
            lower.contains("js challenge") ||
            lower.contains("js interpreter") ||
            lower.contains("sabr") ||
            lower.contains("decipher") ||
            lower.contains("player response") ||
            lower.contains("unable to download api page") ||
            lower.contains("please report this issue") ||
            lower.contains("engine needs update") ||
            lower.contains("engine initialization") ||
            lower.contains("engine_not_ready")
        ) {
            return DownloadErrorReason.ENGINE_NEEDS_UPDATE
        }

        // 9. Conversion / postprocessing / invalid audio failures
        if (lower.contains("ffmpeg") ||
            lower.contains("ffprobe") ||
            lower.contains("postprocessing") ||
            lower.contains("extractaudio") ||
            lower.contains("embedthumbnail") ||
            lower.contains("no mp3 output") ||
            lower.contains("not valid audio") ||
            lower.contains("audio file was empty") ||
            lower.contains("conversion failed")
        ) {
            return DownloadErrorReason.CONVERSION_FAILED
        }

        // 10. Any other non-zero yt-dlp exit (YoutubeDLException / exit code) -> Engine needs update
        if (throwable is YoutubeDLException ||
            lower.contains("youtubedlexception") ||
            lower.contains("exit code") ||
            lower.contains("non-zero") ||
            lower.contains("error: [")
        ) {
            return DownloadErrorReason.ENGINE_NEEDS_UPDATE
        }

        // Socket timeout without DNS failure
        if (throwable is SocketTimeoutException || lower.contains("timed out")) {
            return DownloadErrorReason.NO_INTERNET
        }

        return DownloadErrorReason.UNKNOWN_ERROR
    }

    fun classifyWebsiteError(
        rawMessage: String?,
        throwable: Throwable? = null
    ): DownloadErrorReason {
        if (throwable is CancellationException) {
            return DownloadErrorReason.CANCELLED
        }
        val combined = buildString {
            if (!rawMessage.isNullOrBlank()) append(rawMessage).append('\n')
            if (throwable != null) {
                append(throwable.javaClass.simpleName).append(' ')
                if (!throwable.message.isNullOrBlank()) append(throwable.message)
            }
        }
        val lower = combined.lowercase()

        if (lower.contains("cancelled") || lower.contains("canceled")) {
            return DownloadErrorReason.CANCELLED
        }
        if (lower.contains("not enough storage") ||
            lower.contains("no space left") ||
            lower.contains("enospc") ||
            lower.contains("storage full")
        ) {
            return DownloadErrorReason.STORAGE_FULL
        }
        if (throwable is SecurityException ||
            lower.contains("permission denied") ||
            lower.contains("eacces")
        ) {
            return DownloadErrorReason.PERMISSION_DENIED
        }
        if (throwable is UnknownHostException ||
            throwable is ConnectException ||
            lower.contains("no internet") ||
            lower.contains("err_internet_disconnected") ||
            lower.contains("err_name_not_resolved") ||
            lower.contains("unable to resolve host") ||
            lower.contains("network is unreachable")
        ) {
            return DownloadErrorReason.NO_INTERNET
        }
        if (lower.contains("only http") ||
            lower.contains("invalid url") ||
            lower.contains("unsafe download url") ||
            lower.contains("blocked unsafe") ||
            lower.contains("paste a valid") ||
            lower.contains("link not supported") ||
            lower.contains("unsupported url")
        ) {
            return DownloadErrorReason.LINK_NOT_SUPPORTED
        }
        if (lower.contains("private video") ||
            lower.contains("video unavailable") ||
            lower.contains("not available")
        ) {
            return DownloadErrorReason.VIDEO_UNAVAILABLE_OR_PRIVATE
        }
        if (lower.contains("not valid audio") ||
            lower.contains("non-audio") ||
            lower.contains("exceeds maximum") ||
            lower.contains("audio stream was empty") ||
            lower.contains("payload was empty") ||
            lower.contains("failed to save audio") ||
            lower.contains("chunk read error") ||
            lower.contains("conversion failed") ||
            lower.contains("converter error")
        ) {
            return DownloadErrorReason.CONVERSION_FAILED
        }
        if (throwable is SocketTimeoutException ||
            lower.contains("timed out") ||
            lower.contains("timeout") ||
            lower.contains("stalled") ||
            lower.contains("no download was captured") ||
            lower.contains("converter finished") ||
            lower.contains("could not reach converter") ||
            lower.contains("could not prepare audio") ||
            lower.contains("blocked insecure tls") ||
            lower.contains("converter reset") ||
            lower.contains("too many redirects") ||
            lower.contains("http 4") ||
            lower.contains("http 5") ||
            lower.contains("err_timed_out") ||
            lower.contains("err_ssl") ||
            lower.contains("err_connection") ||
            lower.contains("page load") ||
            lower.contains("website changed") ||
            lower.contains("unreachable") ||
            lower.contains("network error")
        ) {
            return DownloadErrorReason.WEBSITE_CHANGED_OR_UNREACHABLE
        }

        return DownloadErrorReason.UNKNOWN_ERROR
    }
}

/**
 * Diagnostics logging helper for Task 4: logs every attempt's engine, start, finish/error reason,
 * first raw error line, update attempted (with new yt-dlp version), retry, and Auto switch.
 * Never logs cookies or tokens.
 */
object DownloadDiagnosticsLogger {

    fun logStart(engine: DownloadEngine, url: String?, mode: String) {
        AppDiagnosticsLog.log(
            DiagCategory.DOWNLOAD,
            "engine=${engine.diagName} event=start mode=$mode host=${AppDiagnosticsLog.safeDomain(url)}"
        )
    }

    fun logFinish(engine: DownloadEngine, url: String?) {
        AppDiagnosticsLog.log(
            DiagCategory.DOWNLOAD,
            "engine=${engine.diagName} event=finish host=${AppDiagnosticsLog.safeDomain(url)}"
        )
    }

    fun logError(
        engine: DownloadEngine,
        url: String?,
        reason: DownloadErrorReason,
        rawError: String?,
        context: Context? = null
    ) {
        val firstLine = DownloadEnginePolicy.firstSanitizedErrorLine(rawError)
        val detail = buildString {
            append("engine=${engine.diagName} event=error reason=\"${reason.label}\"")
            if (firstLine.isNotBlank()) {
                append(" raw=\"$firstLine\"")
            }
        }
        BuiltInDownloadEngine.logDownloadError(url = url, detail = detail, context = context)
    }

    fun logUpdateAttempt(status: String, newVersion: String) {
        AppDiagnosticsLog.log(
            DiagCategory.DOWNLOAD,
            "engine=built-in event=update channel=NIGHTLY status=${BuiltInDownloadEngine.redactSensitiveData(status)} new_ytdlp=${BuiltInDownloadEngine.redactSensitiveData(newVersion)}"
        )
    }

    fun logRetry(url: String?, attemptNumber: Int) {
        AppDiagnosticsLog.log(
            DiagCategory.DOWNLOAD,
            "engine=built-in event=retry attempt=$attemptNumber host=${AppDiagnosticsLog.safeDomain(url)}"
        )
    }

    fun logAutoSwitch(url: String?, reason: DownloadErrorReason) {
        AppDiagnosticsLog.log(
            DiagCategory.DOWNLOAD,
            "engine=built-in event=auto_switch to=website reason=\"${reason.label}\" host=${AppDiagnosticsLog.safeDomain(url)}"
        )
    }

    fun extractFirstErrorLine(rawError: String?): String {
        if (rawError.isNullOrBlank()) return ""
        val lines = rawError.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        val errorLine = lines.firstOrNull { it.contains("ERROR", ignoreCase = true) }
            ?: lines.firstOrNull()
            ?: ""
        return BuiltInDownloadEngine.redactSensitiveData(errorLine).take(180)
    }

    fun logFastPathFallback(url: String?, rawError: String?) {
        val firstErr = extractFirstErrorLine(rawError)
        val msg = buildString {
            append("fast path failed → safe path")
            append(" host=${AppDiagnosticsLog.safeDomain(url)}")
            if (firstErr.isNotBlank()) {
                append(" error=\"$firstErr\"")
            }
        }
        AppDiagnosticsLog.log(DiagCategory.DOWNLOAD, msg)
    }

    fun logTiming(
        url: String?,
        path: String,
        infoMs: Long,
        downloadMs: Long,
        convertMs: Long,
        importMs: Long,
        totalMs: Long
    ) {
        AppDiagnosticsLog.log(
            DiagCategory.DOWNLOAD,
            "engine=built-in event=timing path=$path info=${infoMs}ms download=${downloadMs}ms conversion+embedding=${convertMs}ms import=${importMs}ms total=${totalMs}ms host=${AppDiagnosticsLog.safeDomain(url)}"
        )
    }
}
