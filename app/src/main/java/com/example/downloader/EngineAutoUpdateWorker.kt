package com.example.downloader

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.EncordeApplication
import com.example.data.local.PreferencesRepository
import com.example.data.model.DownloadStatus
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

sealed interface YtDlpUpdateOutcome {
    data class Updated(val version: String, val alreadyUpToDate: Boolean) : YtDlpUpdateOutcome
    data object SkippedDownloadActive : YtDlpUpdateOutcome
    data class Failed(val message: String) : YtDlpUpdateOutcome
}

/**
 * Coordinates scheduled (24h WorkManager) and manual ("Update now") STABLE yt-dlp updates
 * with active Built-in & Website downloads:
 * - Scheduled/manual STABLE updates do not start while any download is running.
 * - Any built-in download starting while a STABLE update is running waits for the update
 *   to finish (never blocking on update failure).
 * - Failed updates leave the previously recorded `ytdlp_version` untouched in DataStore.
 */
object YtDlpUpdateCoordinator {

    private const val UPDATE_WAIT_TIMEOUT_MS = 60_000L

    private val updateMutex = Mutex()

    private val _isUpdating = MutableStateFlow(false)
    val isUpdating: StateFlow<Boolean> = _isUpdating.asStateFlow()

    private val _lastUpdateMessage = MutableStateFlow<String?>(null)
    val lastUpdateMessage: StateFlow<String?> = _lastUpdateMessage.asStateFlow()

    fun hasActiveDownload(context: Context): Boolean {
        if (EngineDownloadService.controller.activeCount() > 0) {
            return true
        }
        val manager = (context.applicationContext as? EncordeApplication)?.downloadCaptureManager
        if (manager != null) {
            if (manager.activePhase.value != DownloadPipelinePhase.IDLE &&
                manager.activePhase.value != DownloadPipelinePhase.DONE
            ) {
                return true
            }
            if (manager.tasks.value.any { it.status == DownloadStatus.DOWNLOADING }) {
                return true
            }
        }
        return false
    }

    /**
     * Suspends if a STABLE yt-dlp update currently owns [updateMutex] until it finishes.
     * Never throws if the update fails so downloads are never blocked.
     */
    suspend fun awaitActiveUpdateIfAny(timeoutMs: Long = UPDATE_WAIT_TIMEOUT_MS) {
        if (!updateMutex.isLocked && !_isUpdating.value) return
        runCatching {
            withTimeoutOrNull(timeoutMs) {
                updateMutex.withLock {
                    // Acquired and released only after the in-progress STABLE update completes.
                }
            }
        }
    }

    suspend fun runStableUpdate(
        context: Context,
        trigger: String,
        prefsRepo: PreferencesRepository? = null,
        isDownloadActive: () -> Boolean = { hasActiveDownload(context) },
        performUpdate: suspend (YoutubeDL.UpdateChannel) -> YoutubeDL.UpdateStatus? = { channel ->
            YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext ?: context, channel)
        },
        readVersion: suspend () -> String? = {
            val appCtx = context.applicationContext ?: context
            BuiltInDownloadEngine.refreshCachedYtDlpVersion(appCtx)
                .takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
        },
        nowMs: () -> Long = { System.currentTimeMillis() },
        onClearCache: () -> Unit = {
            BuiltInDownloadEngine.clearEngineCache(context = context.applicationContext ?: context, reason = "update_stable")
        }
    ): YtDlpUpdateOutcome {
        val appCtx = context.applicationContext ?: context
        if (isDownloadActive()) {
            val msg = "Skipped — download in progress"
            _lastUpdateMessage.value = msg
            AppDiagnosticsLog.log(
                DiagCategory.DOWNLOAD,
                "engine=built-in event=auto_update trigger=$trigger channel=STABLE status=skipped_active_download"
            )
            return YtDlpUpdateOutcome.SkippedDownloadActive
        }

        val repo = prefsRepo
            ?: (appCtx as? EncordeApplication)?.preferencesRepository
            ?: PreferencesRepository(appCtx)

        return updateMutex.withLock {
            if (isDownloadActive()) {
                val msg = "Skipped — download in progress"
                _lastUpdateMessage.value = msg
                AppDiagnosticsLog.log(
                    DiagCategory.DOWNLOAD,
                    "engine=built-in event=auto_update trigger=$trigger channel=STABLE status=skipped_active_download"
                )
                return@withLock YtDlpUpdateOutcome.SkippedDownloadActive
            }

            _isUpdating.value = true
            try {
                val result = runCatching { performUpdate(YoutubeDL.UpdateChannel.STABLE) }
                result.fold(
                    onSuccess = { status ->
                        when (status) {
                            YoutubeDL.UpdateStatus.DONE,
                            YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> {
                                val resolvedVersion = runCatching { readVersion() }
                                    .getOrNull()
                                    ?.trim()
                                    ?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
                                    ?: repo.getYtDlpVersion()
                                        .trim()
                                        .takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
                                    ?: ""

                                repo.saveYtDlpUpdateInfo(
                                    version = resolvedVersion,
                                    updateTimeMs = nowMs()
                                )
                                if (status == YoutubeDL.UpdateStatus.DONE) {
                                    runCatching { onClearCache() }
                                }
                                val alreadyUpToDate = status == YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE
                                val displayVer = resolvedVersion.ifBlank { "current" }
                                val uiMsg = if (alreadyUpToDate) {
                                    "Already up to date (yt-dlp $displayVer)"
                                } else {
                                    "Updated to yt-dlp $displayVer"
                                }
                                _lastUpdateMessage.value = uiMsg
                                AppDiagnosticsLog.log(
                                    DiagCategory.DOWNLOAD,
                                    "engine=built-in event=auto_update trigger=$trigger channel=STABLE status=${status.name} ytdlp=${resolvedVersion.ifBlank { "unknown" }}"
                                )
                                YtDlpUpdateOutcome.Updated(
                                    version = displayVer,
                                    alreadyUpToDate = alreadyUpToDate
                                )
                            }

                            null -> {
                                val msg = "Update failed — keeping current version"
                                _lastUpdateMessage.value = msg
                                BuiltInDownloadEngine.logDownloadError(
                                    url = null,
                                    detail = "engine=built-in event=auto_update trigger=$trigger channel=STABLE status=NULL",
                                    context = appCtx
                                )
                                YtDlpUpdateOutcome.Failed(msg)
                            }
                        }
                    },
                    onFailure = { err ->
                        val sanitized = BuiltInDownloadEngine.redactSensitiveData(
                            err.message?.lineSequence()?.firstOrNull().orEmpty().ifBlank { err.javaClass.simpleName }
                        ).take(120)
                        val msg = "Update failed — keeping current version"
                        _lastUpdateMessage.value = msg
                        BuiltInDownloadEngine.logDownloadError(
                            url = null,
                            detail = "engine=built-in event=auto_update trigger=$trigger channel=STABLE status=FAILED err=\"$sanitized\"",
                            context = appCtx
                        )
                        YtDlpUpdateOutcome.Failed(msg)
                    }
                )
            } finally {
                _isUpdating.value = false
            }
        }
    }

    fun formatRelativeCheckTime(updateTimeMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (updateTimeMs <= 0L) return "never"
        val diffMs = (nowMs - updateTimeMs).coerceAtLeast(0L)
        return when {
            diffMs < 60_000L -> "just now"
            diffMs < 3_600_000L -> "${diffMs / 60_000L}m ago"
            diffMs < 86_400_000L -> "${diffMs / 3_600_000L}h ago"
            else -> "${diffMs / 86_400_000L}d ago"
        }
    }
}

/**
 * Periodic WorkManager worker (at most once every 24h, requires network connectivity) that
 * updates yt-dlp on the STABLE channel when no download is active.
 */
class EngineAutoUpdateWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val prefsRepo = (applicationContext as? EncordeApplication)?.preferencesRepository
            ?: PreferencesRepository(applicationContext)
        val autoEnabled = runCatching {
            prefsRepo.getAutoUpdateEngineEnabled()
        }.getOrDefault(true)
        if (!autoEnabled) {
            return Result.success()
        }

        // Never fail or reschedule tight retry loops on update errors so downloads are never blocked.
        YtDlpUpdateCoordinator.runStableUpdate(
            context = applicationContext,
            trigger = "periodic",
            prefsRepo = prefsRepo
        )
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "encorde_ytdlp_auto_update"
        const val REPEAT_INTERVAL_HOURS = 24L

        fun buildConstraints(): Constraints =
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

        fun buildPeriodicWorkRequest() =
            PeriodicWorkRequestBuilder<EngineAutoUpdateWorker>(
                REPEAT_INTERVAL_HOURS,
                TimeUnit.HOURS
            )
                .setConstraints(buildConstraints())
                .build()

        fun syncSchedule(
            context: Context,
            enabled: Boolean,
            workManager: WorkManager? = runCatching {
                WorkManager.getInstance(context.applicationContext ?: context)
            }.getOrNull()
        ) {
            val wm = workManager ?: return
            runCatching {
                if (enabled) {
                    wm.enqueueUniquePeriodicWork(
                        UNIQUE_WORK_NAME,
                        ExistingPeriodicWorkPolicy.KEEP,
                        buildPeriodicWorkRequest()
                    )
                } else {
                    wm.cancelUniqueWork(UNIQUE_WORK_NAME)
                }
            }
        }
    }
}
