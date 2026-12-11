package com.example.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.EncordeApplication
import com.example.MainActivity
import com.example.R
import com.example.data.media.AlbumArtCache
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal data class ActiveEngineJob(
    val taskId: String,
    val processId: String,
    val job: Job?,
    val jobRoot: File,
    val downloadDir: File,
    val tempDir: File,
    val configFile: File,
    val destroyProcess: (String) -> Boolean = { pid ->
        runCatching { YoutubeDL.getInstance().destroyProcessById(pid) }.getOrDefault(false)
    }
)

/**
 * Tracks active built-in engine download jobs and coordinates safe cancellation
 * (`destroyProcessById` + coroutine cancellation + complete partial/temp/config/thumbnail cleanup).
 */
internal class EngineDownloadController {
    private val activeJobs = ConcurrentHashMap<String, ActiveEngineJob>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()

    fun register(entry: ActiveEngineJob) {
        cancelledIds.remove(entry.taskId)
        activeJobs[entry.taskId] = entry
    }

    fun unregister(taskId: String) {
        activeJobs.remove(taskId)
    }

    fun isCancelled(taskId: String): Boolean = cancelledIds.contains(taskId)

    fun activeCount(): Int = activeJobs.size

    fun activeTaskIds(): List<String> = activeJobs.keys.toList()

    /**
     * Cancels an active download by taskId: kills the native yt-dlp process via [ActiveEngineJob.destroyProcess],
     * cancels the coroutine job, and deletes all partial/temp/thumbnail/config files.
     */
    fun cancel(taskId: String): Boolean {
        cancelledIds.add(taskId)
        val entry = activeJobs.remove(taskId) ?: return false
        runCatching { entry.destroyProcess(entry.processId) }
        runCatching { entry.job?.cancel() }
        BuiltInDownloadEngine.cleanupDownloadArtifacts(
            downloadDir = entry.downloadDir,
            tempDir = entry.tempDir,
            configFile = entry.configFile
        )
        runCatching {
            if (entry.jobRoot.exists()) {
                entry.jobRoot.deleteRecursively()
            }
        }
        return true
    }

    fun cancelAll() {
        activeJobs.keys.toList().forEach { cancel(it) }
    }
}

/**
 * Foreground service (`specialUse`) that runs built-in `youtubedl-android` MP3 downloads
 * reliably even when the screen is off or the user switches apps.
 */
class EngineDownloadService : Service() {

    companion object {
        const val ACTION_START_DOWNLOAD = "com.example.action.ENGINE_START_DOWNLOAD"
        const val ACTION_CANCEL_DOWNLOAD = "com.example.action.ENGINE_CANCEL_DOWNLOAD"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_OPEN_DOWNLOADS = "extra_open_downloads"
        const val EXTRA_ALLOW_AUTO_FALLBACK = "extra_allow_auto_fallback"
        const val EXTRA_MODE_LABEL = "extra_mode_label"

        private const val CHANNEL_ID = "encorde_downloads_v1"
        private const val NOTIFICATION_ID = 4102
        private const val WAKE_LOCK_TIMEOUT_MS = 15L * 60L * 1000L

        internal val controller = EngineDownloadController()

        /**
         * Validates and starts a background MP3 download through the built-in engine.
         * Returns the generated `taskId`.
         */
        fun startDownload(
            context: Context,
            url: String,
            allowAutoFallback: Boolean = false,
            modeLabel: String = if (allowAutoFallback) "auto" else "built-in"
        ): String {
            val appContext = context.applicationContext ?: context
            val taskId = UUID.randomUUID().toString()
            val manager = (appContext as? EncordeApplication)?.downloadCaptureManager
            manager?.upsertEngineTask(
                DownloadTask(
                    id = taskId,
                    fileName = "Fetching info…",
                    progressPercent = 0,
                    status = DownloadStatus.DOWNLOADING,
                    statusDetail = "Preparing…",
                    isBuiltInEngine = true,
                    downloadEngine = DownloadEngine.BUILT_IN,
                    sourceUrl = url
                )
            )
            val intent = Intent(appContext, EngineDownloadService::class.java).apply {
                action = ACTION_START_DOWNLOAD
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_ALLOW_AUTO_FALLBACK, allowAutoFallback)
                putExtra(EXTRA_MODE_LABEL, modeLabel)
            }
            ContextCompat.startForegroundService(appContext, intent)
            return taskId
        }

        /**
         * Cancels an in-progress built-in engine download: destroys the yt-dlp process,
         * removes partial/temp/config/thumbnail files, and updates UI state immediately.
         */
        fun cancelDownload(context: Context, taskId: String) {
            val appContext = context.applicationContext ?: context
            controller.cancel(taskId)
            val manager = (appContext as? EncordeApplication)?.downloadCaptureManager
            val existingUrl = manager?.tasks?.value?.firstOrNull { it.id == taskId }?.sourceUrl
            manager?.updateEngineTask(taskId) {
                it.copy(
                    status = DownloadStatus.FAILED,
                    statusDetail = null,
                    errorMessage = DownloadErrorReason.CANCELLED.label,
                    errorReason = DownloadErrorReason.CANCELLED.label,
                    rawErrorDetails = "Cancelled by user",
                    downloadEngine = DownloadEngine.BUILT_IN
                )
            }
            DownloadDiagnosticsLogger.logError(
                engine = DownloadEngine.BUILT_IN,
                url = existingUrl,
                reason = DownloadErrorReason.CANCELLED,
                rawError = "Cancelled by user",
                context = appContext
            )
            val cancelIntent = Intent(appContext, EngineDownloadService::class.java).apply {
                action = ACTION_CANCEL_DOWNLOAD
                putExtra(EXTRA_TASK_ID, taskId)
            }
            runCatching { appContext.startService(cancelIntent) }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile
    private var lastNotificationUpdateMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        when (intent?.action) {
            ACTION_CANCEL_DOWNLOAD -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID)
                if (!taskId.isNullOrBlank()) {
                    val wasAlreadyCancelled = controller.isCancelled(taskId)
                    controller.cancel(taskId)
                    val existingUrl = downloadManager()?.tasks?.value?.firstOrNull { it.id == taskId }?.sourceUrl
                    downloadManager()?.updateEngineTask(taskId) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            statusDetail = null,
                            errorMessage = DownloadErrorReason.CANCELLED.label,
                            errorReason = DownloadErrorReason.CANCELLED.label,
                            rawErrorDetails = "Cancelled by user",
                            downloadEngine = DownloadEngine.BUILT_IN
                        )
                    }
                    if (!wasAlreadyCancelled) {
                        DownloadDiagnosticsLogger.logError(
                            engine = DownloadEngine.BUILT_IN,
                            url = existingUrl,
                            reason = DownloadErrorReason.CANCELLED,
                            rawError = "Cancelled by user",
                            context = this
                        )
                    }
                }
                if (controller.activeCount() == 0) {
                    finishForegroundAndStop()
                } else {
                    updateOngoingNotification(force = true)
                }
                return START_NOT_STICKY
            }

            ACTION_START_DOWNLOAD -> {
                val url = intent.getStringExtra(EXTRA_URL)?.trim().orEmpty()
                val taskId = intent.getStringExtra(EXTRA_TASK_ID)?.takeIf { it.isNotBlank() }
                    ?: UUID.randomUUID().toString()
                val allowAutoFallback = intent.getBooleanExtra(EXTRA_ALLOW_AUTO_FALLBACK, false)
                val modeLabel = intent.getStringExtra(EXTRA_MODE_LABEL)
                    ?.takeIf { it.isNotBlank() }
                    ?: if (allowAutoFallback) "auto" else "built-in"

                startForegroundCompat(
                    buildNotification(
                        title = "Preparing MP3 download…",
                        detail = "Starting built-in engine",
                        progressPercent = 0,
                        indeterminate = true,
                        cancelTaskId = taskId
                    )
                )

                val validated = DownloadSecurity.validateDownloadUrl(url)
                if (validated is DownloadSecurity.UrlValidationResult.Invalid) {
                    val mappedReason = DownloadErrorClassifier.classifyBuiltInError(validated.reason)
                    DownloadDiagnosticsLogger.logError(
                        engine = DownloadEngine.BUILT_IN,
                        url = url,
                        reason = mappedReason,
                        rawError = validated.reason,
                        context = this
                    )
                    downloadManager()?.upsertEngineTask(
                        DownloadTask(
                            id = taskId,
                            fileName = "Invalid link",
                            progressPercent = 0,
                            status = DownloadStatus.FAILED,
                            errorMessage = mappedReason.label,
                            isBuiltInEngine = true,
                            downloadEngine = DownloadEngine.BUILT_IN,
                            sourceUrl = url,
                            errorReason = mappedReason.label,
                            rawErrorDetails = validated.reason
                        )
                    )
                    if (controller.activeCount() == 0) {
                        finishForegroundAndStop()
                    }
                    return START_NOT_STICKY
                }

                val safeUrl = (validated as DownloadSecurity.UrlValidationResult.Valid).url.toString()
                launchEngineDownload(
                    taskId = taskId,
                    url = safeUrl,
                    allowAutoFallback = allowAutoFallback,
                    modeLabel = modeLabel
                )
                return START_NOT_STICKY
            }

            else -> {
                if (controller.activeCount() == 0) {
                    finishForegroundAndStop()
                }
                return START_NOT_STICKY
            }
        }
    }

    private fun downloadManager(): DownloadCaptureManager? {
        return (applicationContext as? EncordeApplication)?.downloadCaptureManager
    }

    private data class BuiltInAttemptOutput(
        val outputFile: File,
        val resolvedTitle: String,
        val safeThumb: String?,
        val videoId: String?
    )

    private fun launchEngineDownload(
        taskId: String,
        url: String,
        allowAutoFallback: Boolean,
        modeLabel: String
    ) {
        val manager = downloadManager()
        if (manager == null) {
            BuiltInDownloadEngine.logDownloadError(url, "download_manager_unavailable", this)
            finishForegroundAndStop()
            return
        }
        val prefsRepo = (applicationContext as? EncordeApplication)?.preferencesRepository

        val processId = "encorde_dl_$taskId"
        val jobRoot = File(File(cacheDir, "dl_tmp"), "ytdlp_$taskId")
        val downloadDir = File(jobRoot, "out")
        val tempDir = File(jobRoot, "tmp")
        val configFile = File(jobRoot, "crop.conf")

        acquireWakeLock()

        val coroutineJob = serviceScope.launch {
            var currentTitle = "Fetching info…"
            try {
                DownloadDiagnosticsLogger.logStart(
                    engine = DownloadEngine.BUILT_IN,
                    url = url,
                    mode = modeLabel
                )
                AppDiagnosticsLog.log(
                    DiagCategory.DOWNLOAD,
                    "engine start host=${AppDiagnosticsLog.safeDomain(url)} ytdlp=${BuiltInDownloadEngine.currentYtDlpVersion(this@EngineDownloadService)} abi=${BuiltInDownloadEngine.primaryAbi()}"
                )

                // If a STABLE update is currently running, wait for it to finish before starting yt-dlp.
                YtDlpUpdateCoordinator.awaitActiveUpdateIfAny()

                val outcome = DownloadEnginePolicy.executeBuiltInWithRetryPolicy(
                    allowAutoSwitchToWebsite = allowAutoFallback,
                    getLastUpdateTimeMs = { prefsRepo?.getYtDlpUpdateTimeMs() ?: 0L },
                    onPersistUpdateInfo = { ver, ts ->
                        prefsRepo?.saveYtDlpUpdateInfo(version = ver, updateTimeMs = ts)
                    },
                    isCancelled = { controller.isCancelled(taskId) },
                    onBeforeUpdate = {
                        manager.updateEngineTask(taskId) {
                            it.copy(statusDetail = "Updating built-in engine (nightly)…")
                        }
                        updateNotificationNow(
                            title = currentTitle,
                            detail = "Updating built-in engine…",
                            progressPercent = 2,
                            indeterminate = true,
                            cancelTaskId = taskId
                        )
                    },
                    runNightlyUpdate = { channel ->
                        val updateStatus = runCatching {
                            YoutubeDL.getInstance().updateYoutubeDL(this@EngineDownloadService, channel)
                        }.fold(
                            onSuccess = { status -> status?.name ?: "NULL" },
                            onFailure = { err -> "ERROR_${err.javaClass.simpleName}" }
                        )
                        val newVersion = BuiltInDownloadEngine.refreshCachedYtDlpVersion(this@EngineDownloadService)
                        DownloadDiagnosticsLogger.logUpdateAttempt(
                            status = updateStatus,
                            newVersion = newVersion
                        )
                        updateStatus to newVersion
                    },
                    onBeforeRetry = {
                        DownloadDiagnosticsLogger.logRetry(url = url, attemptNumber = 2)
                        BuiltInDownloadEngine.cleanupDownloadArtifacts(
                            downloadDir = downloadDir,
                            tempDir = tempDir,
                            configFile = configFile
                        )
                        manager.updateEngineTask(taskId) {
                            it.copy(
                                progressPercent = 3,
                                statusDetail = "Retrying download…"
                            )
                        }
                        updateNotificationNow(
                            title = currentTitle,
                            detail = "Retrying download…",
                            progressPercent = 3,
                            indeterminate = true,
                            cancelTaskId = taskId
                        )
                    },
                    runAttempt = { _ ->
                        // Wait for Application.onCreate async engine initialization if still running
                        val initState = when (val current = BuiltInDownloadEngine.state.value) {
                            is EngineInitState.Initializing -> {
                                manager.updateEngineTask(taskId) {
                                    it.copy(statusDetail = "Starting built-in engine…")
                                }
                                withTimeoutOrNull(20_000L) {
                                    BuiltInDownloadEngine.state.first { it !is EngineInitState.Initializing }
                                } ?: EngineInitState.Failed("Engine initialization timed out")
                            }
                            else -> current
                        }
                        if (initState is EngineInitState.Failed) {
                            throw IllegalStateException("engine_not_ready ${initState.reason}")
                        }
                        if (controller.isCancelled(taskId)) {
                            throw CancellationException("Download cancelled")
                        }

                        // Step 4a (Seal pattern): getInfo (--dump-json --no-playlist -R 1 --socket-timeout 5)
                        manager.updateEngineTask(taskId) {
                            it.copy(statusDetail = "Fetching track info…", progressPercent = 2)
                        }
                        updateNotificationNow(
                            title = "Fetching track info…",
                            detail = AppDiagnosticsLog.safeDomain(url),
                            progressPercent = 0,
                            indeterminate = true,
                            cancelTaskId = taskId
                        )

                        val info = YoutubeDL.getInstance().getInfo(BuiltInDownloadEngine.buildInfoRequest(url))

                        if (controller.isCancelled(taskId)) {
                            throw CancellationException("Download cancelled")
                        }

                        val resolvedTitle = info.title?.trim().takeIf { !it.isNullOrBlank() }
                            ?: info.fulltitle?.trim().takeIf { !it.isNullOrBlank() }
                            ?: "Encorde track"
                        currentTitle = resolvedTitle
                        val safeThumb = info.thumbnail?.trim()?.takeIf { DownloadSecurity.isSafeHttpUrl(it) }
                        val videoId = info.id?.trim()?.takeIf { it.isNotBlank() }
                            ?: AlbumArtCache.extractYoutubeVideoId(url)

                        // Immediately show title + thumbnail in download row
                        manager.updateEngineTask(taskId) {
                            it.copy(
                                fileName = resolvedTitle,
                                thumbnailUrl = safeThumb,
                                progressPercent = 5,
                                statusDetail = "Starting download…"
                            )
                        }
                        updateNotificationNow(
                            title = resolvedTitle,
                            detail = "Starting download…",
                            progressPercent = 5,
                            indeterminate = false,
                            cancelTaskId = taskId
                        )

                        // Step 4b (Seal pattern): execute with separate argument list & square-crop config file
                        downloadDir.mkdirs()
                        tempDir.mkdirs()
                        BuiltInDownloadEngine.writeCropConfigFile(configFile)

                        val request = BuiltInDownloadEngine.buildDownloadRequest(
                            url = url,
                            downloadDir = downloadDir,
                            tempDir = tempDir,
                            configFile = configFile
                        )

                        YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
                            if (controller.isCancelled(taskId)) return@execute
                            val isPostProcessing = line.contains("[ExtractAudio]", ignoreCase = true) ||
                                line.contains("[ffmpeg]", ignoreCase = true) ||
                                line.contains("[EmbedThumbnail]", ignoreCase = true) ||
                                line.contains("[Metadata]", ignoreCase = true) ||
                                line.contains("[ThumbnailsConvertor]", ignoreCase = true)

                            val pct = when {
                                isPostProcessing -> 95
                                progress >= 0f -> (5 + (progress * 0.89f).toInt()).coerceIn(5, 94)
                                else -> 10
                            }
                            val etaText = BuiltInDownloadEngine.formatEtaSeconds(etaInSeconds)
                            val detail = when {
                                isPostProcessing -> "Converting to MP3 & cropping cover…"
                                progress >= 0f && etaText != null -> "${progress.toInt().coerceIn(0, 100)}% · ETA $etaText"
                                progress >= 0f -> "${progress.toInt().coerceIn(0, 100)}%"
                                else -> "Downloading…"
                            }

                            manager.updateEngineTask(taskId) { task ->
                                if (task.status == DownloadStatus.DOWNLOADING) {
                                    task.copy(
                                        progressPercent = maxOf(task.progressPercent, pct),
                                        statusDetail = detail
                                    )
                                } else {
                                    task
                                }
                            }

                            val now = SystemClock.uptimeMillis()
                            if (now - lastNotificationUpdateMs >= 400L || isPostProcessing) {
                                lastNotificationUpdateMs = now
                                updateNotificationNow(
                                    title = currentTitle,
                                    detail = detail,
                                    progressPercent = pct,
                                    indeterminate = false,
                                    cancelTaskId = taskId
                                )
                            }
                        }

                        if (controller.isCancelled(taskId)) {
                            throw CancellationException("Download cancelled")
                        }

                        val outputFile = findDownloadedAudioFile(downloadDir)
                            ?: throw IllegalStateException("No MP3 output file was created")

                        BuiltInAttemptOutput(
                            outputFile = outputFile,
                            resolvedTitle = resolvedTitle,
                            safeThumb = safeThumb,
                            videoId = videoId
                        )
                    }
                )

                when (outcome) {
                    is DownloadEnginePolicy.BuiltInRunOutcome.Succeeded -> {
                        val result = outcome.value
                        manager.updateEngineTask(taskId) {
                            it.copy(progressPercent = 97, statusDetail = "Verifying audio…")
                        }
                        updateNotificationNow(
                            title = result.resolvedTitle,
                            detail = "Saving to library…",
                            progressPercent = 98,
                            indeterminate = false,
                            cancelTaskId = taskId
                        )

                        // Step 5: Shared import pipeline (untouched)
                        manager.importVerifiedLocalAudioFile(
                            taskId = taskId,
                            sourceFile = result.outputFile,
                            candidateTitle = result.resolvedTitle,
                            sourceUrl = url,
                            thumbnailUrl = result.safeThumb,
                            youtubeVideoId = result.videoId
                        )
                        DownloadDiagnosticsLogger.logFinish(
                            engine = DownloadEngine.BUILT_IN,
                            url = url
                        )
                    }

                    is DownloadEnginePolicy.BuiltInRunOutcome.Failed -> {
                        if (outcome.reason != DownloadErrorReason.CANCELLED || !controller.isCancelled(taskId)) {
                            DownloadDiagnosticsLogger.logError(
                                engine = DownloadEngine.BUILT_IN,
                                url = url,
                                reason = outcome.reason,
                                rawError = outcome.rawError,
                                context = this@EngineDownloadService
                            )
                        }
                        manager.updateEngineTask(taskId) {
                            it.copy(
                                fileName = if (it.fileName == "Fetching info…") {
                                    AppDiagnosticsLog.safeDomain(url)
                                } else {
                                    it.fileName
                                },
                                status = DownloadStatus.FAILED,
                                statusDetail = null,
                                errorMessage = outcome.reason.label,
                                errorReason = outcome.reason.label,
                                rawErrorDetails = outcome.rawError,
                                downloadEngine = DownloadEngine.BUILT_IN,
                                sourceUrl = url
                            )
                        }
                        if (outcome.shouldSwitchToWebsite) {
                            DownloadDiagnosticsLogger.logAutoSwitch(
                                url = url,
                                reason = outcome.reason
                            )
                            manager.requestAutoWebsiteFallback(
                                AutoFallbackToWebsiteEvent(
                                    failedTaskId = taskId,
                                    url = url,
                                    reason = outcome.reason
                                )
                            )
                        }
                    }
                }
            } catch (err: Throwable) {
                if (err is CancellationException || controller.isCancelled(taskId)) {
                    return@launch
                }
                val rawErr = DownloadEnginePolicy.extractRawErrorText(err)
                val mappedReason = DownloadErrorClassifier.classifyBuiltInError(rawErr, err)
                DownloadDiagnosticsLogger.logError(
                    engine = DownloadEngine.BUILT_IN,
                    url = url,
                    reason = mappedReason,
                    rawError = rawErr,
                    context = this@EngineDownloadService
                )
                manager.updateEngineTask(taskId) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        statusDetail = null,
                        errorMessage = mappedReason.label,
                        errorReason = mappedReason.label,
                        rawErrorDetails = rawErr,
                        downloadEngine = DownloadEngine.BUILT_IN,
                        sourceUrl = url
                    )
                }
            } finally {
                // Always clean up leftover thumbnail, config, temp, and working files
                BuiltInDownloadEngine.cleanupDownloadArtifacts(
                    downloadDir = downloadDir,
                    tempDir = tempDir,
                    configFile = configFile
                )
                runCatching {
                    if (jobRoot.exists()) {
                        jobRoot.deleteRecursively()
                    }
                }
                controller.unregister(taskId)
                if (controller.activeCount() == 0) {
                    finishForegroundAndStop()
                } else {
                    updateOngoingNotification(force = true)
                }
            }
        }

        controller.register(
            ActiveEngineJob(
                taskId = taskId,
                processId = processId,
                job = coroutineJob,
                jobRoot = jobRoot,
                downloadDir = downloadDir,
                tempDir = tempDir,
                configFile = configFile
            )
        )
    }

    private fun findDownloadedAudioFile(downloadDir: File): File? {
        val files = downloadDir.listFiles()?.filter { it.isFile && it.length() > 0L }.orEmpty()
        if (files.isEmpty()) return null
        val mp3 = files.firstOrNull { it.extension.equals("mp3", ignoreCase = true) }
        if (mp3 != null) return mp3
        val audioExts = setOf("m4a", "ogg", "opus", "flac", "wav", "aac")
        return files.firstOrNull { it.extension.lowercase() in audioExts }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Offline music downloads",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows progress while Encorde downloads MP3 tracks in the background."
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
    }

    private fun buildNotification(
        title: String,
        detail: String,
        progressPercent: Int,
        indeterminate: Boolean,
        cancelTaskId: String?
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DOWNLOADS, true)
        }
        val openPending = PendingIntent.getActivity(
            this,
            4102,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_encorde)
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)

        if (!cancelTaskId.isNullOrBlank()) {
            val cancelIntent = Intent(this, EngineDownloadService::class.java).apply {
                action = ACTION_CANCEL_DOWNLOAD
                putExtra(EXTRA_TASK_ID, cancelTaskId)
            }
            val cancelPending = PendingIntent.getService(
                this,
                cancelTaskId.hashCode(),
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Cancel", cancelPending)
        }

        return builder.build()
    }

    private fun updateNotificationNow(
        title: String,
        detail: String,
        progressPercent: Int,
        indeterminate: Boolean,
        cancelTaskId: String?
    ) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val activeCount = controller.activeCount()
        val displayTitle = if (activeCount > 1) "$title (+${activeCount - 1} more)" else title
        nm.notify(
            NOTIFICATION_ID,
            buildNotification(
                title = displayTitle,
                detail = detail,
                progressPercent = progressPercent,
                indeterminate = indeterminate,
                cancelTaskId = cancelTaskId
            )
        )
    }

    private fun updateOngoingNotification(force: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastNotificationUpdateMs < 400L) return
        lastNotificationUpdateMs = now
        val activeIds = controller.activeTaskIds()
        val activeTask = downloadManager()?.tasks?.value?.firstOrNull {
            it.isBuiltInEngine && it.status == DownloadStatus.DOWNLOADING && it.id in activeIds
        } ?: return
        updateNotificationNow(
            title = activeTask.fileName,
            detail = activeTask.statusDetail ?: "${activeTask.progressPercent}%",
            progressPercent = activeTask.progressPercent,
            indeterminate = activeTask.progressPercent <= 0,
            cancelTaskId = activeTask.id
        )
    }

    private fun acquireWakeLock() {
        runCatching {
            val existing = wakeLock
            if (existing != null && existing.isHeld) return
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Encorde:EngineDownload").apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { wl ->
                if (wl.isHeld) wl.release()
            }
            wakeLock = null
        }
    }

    private fun finishForegroundAndStop() {
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        controller.cancelAll()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }
}
