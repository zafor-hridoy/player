package com.example.downloader

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.data.local.PlayerPreferences
import com.example.data.local.PreferencesRepository
import com.example.ui.screens.PortalDownloaderScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.PulseWaveTheme
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EngineAutoUpdateAndSyncTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var prefsRepo: PreferencesRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefsRepo = PreferencesRepository(context)
        EngineDownloadService.controller.cancelAll()
        if (!WorkManager.isInitialized()) {
            WorkManager.initialize(context, Configuration.Builder().build())
        }
    }

    @After
    fun tearDown() {
        EngineDownloadService.controller.cancelAll()
        runCatching {
            WorkManager.getInstance(context).cancelUniqueWork(EngineAutoUpdateWorker.UNIQUE_WORK_NAME)
        }
    }

    @Test
    fun updateJob_doesNotRunWhileDownloadIsActive() = runBlocking {
        prefsRepo.saveYtDlpUpdateInfo(version = "2026.03.17", updateTimeMs = 1_000L)
        var updateInvoked = false

        val outcome = YtDlpUpdateCoordinator.runStableUpdate(
            context = context,
            trigger = "periodic",
            prefsRepo = prefsRepo,
            isDownloadActive = { true },
            performUpdate = {
                updateInvoked = true
                YoutubeDL.UpdateStatus.DONE
            },
            readVersion = { "2026.04.10" },
            nowMs = { 9_000L }
        )

        assertEquals(YtDlpUpdateOutcome.SkippedDownloadActive, outcome)
        assertFalse("Update must not run when a download is active", updateInvoked)
        assertEquals("2026.03.17", prefsRepo.getYtDlpVersion())
        assertEquals(1_000L, prefsRepo.getYtDlpUpdateTimeMs())
    }

    @Test
    fun hasActiveDownload_detectsBuiltInController() {
        assertFalse(YtDlpUpdateCoordinator.hasActiveDownload(context))
        val tmpRoot = File(context.cacheDir, "test_active_job")
        EngineDownloadService.controller.register(
            ActiveEngineJob(
                taskId = "task_active_1",
                processId = "pid_1",
                job = null,
                jobRoot = tmpRoot,
                downloadDir = File(tmpRoot, "out"),
                tempDir = File(tmpRoot, "tmp"),
                configFile = File(tmpRoot, "crop.conf"),
                destroyProcess = { true }
            )
        )
        try {
            assertTrue(YtDlpUpdateCoordinator.hasActiveDownload(context))
        } finally {
            EngineDownloadService.controller.unregister("task_active_1")
        }
        assertFalse(YtDlpUpdateCoordinator.hasActiveDownload(context))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun downloadStartingDuringUpdate_waitsForUpdateToFinish() = runBlocking {
        val updateStarted = CompletableDeferred<Unit>()
        val allowUpdateToFinish = CompletableDeferred<Unit>()
        val downloadProceeded = AtomicBoolean(false)

        val updateJob = async {
            YtDlpUpdateCoordinator.runStableUpdate(
                context = context,
                trigger = "manual",
                prefsRepo = prefsRepo,
                isDownloadActive = { false },
                performUpdate = { channel ->
                    assertEquals(YoutubeDL.UpdateChannel.STABLE, channel)
                    updateStarted.complete(Unit)
                    allowUpdateToFinish.await()
                    YoutubeDL.UpdateStatus.DONE
                },
                readVersion = { "2026.04.12" },
                nowMs = { 55_000L }
            )
        }

        updateStarted.await()

        val waitJob = launch {
            YtDlpUpdateCoordinator.awaitActiveUpdateIfAny()
            downloadProceeded.set(true)
        }

        // Give the waiter coroutine a chance to suspend on updateMutex
        kotlinx.coroutines.delay(50)
        assertFalse("Download must wait while update is still running", downloadProceeded.get())

        allowUpdateToFinish.complete(Unit)
        val outcome = updateJob.await()
        waitJob.join()

        assertTrue(outcome is YtDlpUpdateOutcome.Updated)
        assertTrue("Download must proceed once update completes", downloadProceeded.get())
        assertEquals("2026.04.12", prefsRepo.getYtDlpVersion())
    }

    @Test
    fun failedUpdate_keepsOldRecordedVersion_andNeverBlocksDownloads() = runBlocking {
        prefsRepo.saveYtDlpUpdateInfo(version = "2026.03.17", updateTimeMs = 50_000L)

        val exceptionOutcome = YtDlpUpdateCoordinator.runStableUpdate(
            context = context,
            trigger = "periodic",
            prefsRepo = prefsRepo,
            isDownloadActive = { false },
            performUpdate = { throw RuntimeException("network timeout token=secret123") },
            readVersion = { "corrupted" },
            nowMs = { 99_000L }
        )

        assertTrue(exceptionOutcome is YtDlpUpdateOutcome.Failed)
        assertEquals("2026.03.17", prefsRepo.getYtDlpVersion())
        assertEquals(50_000L, prefsRepo.getYtDlpUpdateTimeMs())

        val nullOutcome = YtDlpUpdateCoordinator.runStableUpdate(
            context = context,
            trigger = "manual",
            prefsRepo = prefsRepo,
            isDownloadActive = { false },
            performUpdate = { null },
            readVersion = { "" },
            nowMs = { 100_000L }
        )

        assertTrue(nullOutcome is YtDlpUpdateOutcome.Failed)
        assertEquals("2026.03.17", prefsRepo.getYtDlpVersion())
        assertEquals(50_000L, prefsRepo.getYtDlpUpdateTimeMs())

        // Verify awaitActiveUpdateIfAny never blocks after a failed update
        YtDlpUpdateCoordinator.awaitActiveUpdateIfAny(timeoutMs = 500L)
    }

    @Test
    fun autoUpdateOff_hasNoScheduledJob_andOnSchedules24hNetworkJob() {
        val wm = WorkManager.getInstance(context)

        val constraints = EngineAutoUpdateWorker.buildConstraints()
        assertEquals(NetworkType.CONNECTED, constraints.requiredNetworkType)
        val workSpec = EngineAutoUpdateWorker.buildPeriodicWorkRequest().workSpec
        assertEquals(TimeUnit.HOURS.toMillis(24), workSpec.intervalDuration)

        EngineAutoUpdateWorker.syncSchedule(context, enabled = true, workManager = wm)
        val enqueuedInfos = wm.getWorkInfosForUniqueWork(EngineAutoUpdateWorker.UNIQUE_WORK_NAME).get()
        assertTrue(
            "Expected ENQUEUED auto-update work when enabled, got $enqueuedInfos",
            enqueuedInfos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
        )

        EngineAutoUpdateWorker.syncSchedule(context, enabled = false, workManager = wm)
        val cancelledInfos = wm.getWorkInfosForUniqueWork(EngineAutoUpdateWorker.UNIQUE_WORK_NAME).get()
        assertTrue(
            "Expected no active/enqueued job when auto-update is off, got $cancelledInfos",
            cancelledInfos.none { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
        )
    }

    @Test
    fun relativeCheckTimeFormatting_formatsNeverAndUnits() {
        assertEquals("never", YtDlpUpdateCoordinator.formatRelativeCheckTime(0L, nowMs = 10_000L))
        assertEquals("just now", YtDlpUpdateCoordinator.formatRelativeCheckTime(10_000L, nowMs = 45_000L))
        assertEquals("5m ago", YtDlpUpdateCoordinator.formatRelativeCheckTime(10_000L, nowMs = 10_000L + 5 * 60_000L))
        assertEquals("2h ago", YtDlpUpdateCoordinator.formatRelativeCheckTime(10_000L, nowMs = 10_000L + 2 * 3_600_000L))
        assertEquals("3d ago", YtDlpUpdateCoordinator.formatRelativeCheckTime(10_000L, nowMs = 10_000L + 3 * 86_400_000L))
    }

    @Test
    fun settingsAndDownloadsScreenChoice_stayInSync_andCreditsDisplayed() {
        runBlocking {
        prefsRepo.saveYtDlpUpdateInfo(version = "2026.03.17", updateTimeMs = 0L)
        prefsRepo.setDownloadEngineChoice(DownloadEngineChoice.BUILT_IN)
        prefsRepo.setAutoUpdateEngine(true)

        val captureManager = DownloadCaptureManager(context)
        try {
            composeRule.setContent {
                val prefs by prefsRepo.preferencesFlow.collectAsStateWithLifecycle(initialValue = PlayerPreferences())
                val scope = rememberCoroutineScope()
                PulseWaveTheme {
                    SettingsScreen(
                        preferences = prefs,
                        discoveredFolders = emptyList(),
                        hiddenTracks = emptyList(),
                        hasMiniPlayer = false,
                        onBack = {},
                        onCrossfadeChange = {},
                        onEvenOutVolumeChange = {},
                        onHideShortAudioChange = {},
                        onAddExcludedFolder = {},
                        onRemoveExcludedFolder = {},
                        onRescanLibrary = {},
                        onAutoUpdateEngineChange = { enabled ->
                            scope.launch { prefsRepo.setAutoUpdateEngine(enabled) }
                        },
                        onDownloadEngineChoiceChange = { choice ->
                            scope.launch { prefsRepo.setDownloadEngineChoice(choice) }
                        }
                    )
                }
            }

            composeRule.onNodeWithTag("settings_downloads_card").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("settings_engine_status_text").assertIsDisplayed()
            composeRule.onNodeWithTag("settings_update_engine_btn").assertIsDisplayed()
            composeRule.onNodeWithTag("switch_auto_update_engine").assertIsDisplayed()

            // Change choice from Settings -> Auto
            composeRule.onNodeWithTag("settings_engine_choice_auto").performScrollTo().performClick()
            composeRule.waitUntil(3_000L) {
                runBlocking { prefsRepo.preferencesFlow.first().downloadEngineChoice == DownloadEngineChoice.AUTO }
            }

            // Toggle auto-update off
            composeRule.onNodeWithTag("settings_auto_update_engine_row").performScrollTo().performClick()
            composeRule.waitUntil(3_000L) {
                runBlocking { !prefsRepo.preferencesFlow.first().autoUpdateEngine }
            }

            // Verify Credits in About list all 5 open-source projects
            composeRule.onNodeWithTag("settings_about_credits").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("credit_link_yt_dlp").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("yt-dlp (Unlicense)").assertIsDisplayed()
            composeRule.onNodeWithTag("credit_link_youtubedl_android").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("youtubedl-android (GPL-3.0)").assertIsDisplayed()
            composeRule.onNodeWithTag("credit_link_ffmpeg").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("FFmpeg (LGPL/GPL)").assertIsDisplayed()
            composeRule.onNodeWithTag("credit_link_python").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Python (PSF)").assertIsDisplayed()
            composeRule.onNodeWithTag("credit_link_quickjs").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("QuickJS (MIT)").assertIsDisplayed()
        } finally {
            captureManager.close()
        }
        }
    }

    @Test
    fun portalDownloaderAndSettingsSegmentedChoice_shareDownloadEngineChoiceKey() {
        runBlocking {
        prefsRepo.setDownloadEngineChoice(DownloadEngineChoice.BUILT_IN)
        val captureManager = DownloadCaptureManager(context)
        try {
            composeRule.setContent {
                val prefs by prefsRepo.preferencesFlow.collectAsStateWithLifecycle(initialValue = PlayerPreferences())
                val scope = rememberCoroutineScope()
                PulseWaveTheme {
                    PortalDownloaderScreen(
                        downloadManager = captureManager,
                        downloadTasks = emptyList(),
                        hasMiniPlayer = false,
                        downloadEngineChoice = prefs.downloadEngineChoice,
                        onSelectDownloadEngineChoice = { choice ->
                            scope.launch { prefsRepo.setDownloadEngineChoice(choice) }
                        },
                        onBack = {},
                        onPlayDownloadedUri = { _, _ -> }
                    )
                }
            }

            composeRule.onNodeWithTag("engine_choice_website").performScrollTo().performClick()
            composeRule.waitUntil(3_000L) {
                runBlocking { prefsRepo.preferencesFlow.first().downloadEngineChoice == DownloadEngineChoice.WEBSITE }
            }
            assertEquals(
                DownloadEngine.WEBSITE,
                DownloadEnginePolicy.resolveInitialEngine(prefsRepo.preferencesFlow.first().downloadEngineChoice)
            )
        } finally {
            captureManager.close()
        }
        }
    }
}
