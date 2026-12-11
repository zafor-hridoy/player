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
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PlayerPreferences
import com.example.data.local.PreferencesRepository
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.PortalDownloaderScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.PulseWaveTheme
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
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
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpeedOptimizationsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var prefsRepo: PreferencesRepository
    private lateinit var workDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefsRepo = PreferencesRepository(context)
        AppDiagnosticsLog.clearForTesting()
        BuiltInDownloadEngine.clearEngineCache(context, reason = "test_setup")
        AppDiagnosticsLog.clearForTesting()
        workDir = File(context.cacheDir, "speed_opt_test_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        BuiltInDownloadEngine.clearEngineCache(context, reason = "test_teardown")
        AppDiagnosticsLog.clearForTesting()
        workDir.deleteRecursively()
    }

    // --- Task 1: Frozen safe path args (flag for flag) ---

    @Test
    fun safeInfoArgsAndSafeDownloadArgs_areFrozenExactFlagForFlag() {
        val url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        val downloadDir = File(workDir, "out")
        val tempDir = File(workDir, "tmp")
        val configFile = File(workDir, "crop.conf")

        val expectedInfoArgs = listOf(
            "--dump-json",
            "--no-playlist",
            "-R", "1",
            "--socket-timeout", "5",
            url
        )
        assertEquals(expectedInfoArgs, BuiltInDownloadEngine.safeInfoArgs(url))
        assertEquals(expectedInfoArgs, BuiltInDownloadEngine.buildSafeInfoRequest(url).buildCommand())

        val expectedDownloadArgs = listOf(
            "-x",
            "--audio-format", "mp3",
            "--audio-quality", "0",
            "--no-playlist",
            "--no-mtime",
            "--concurrent-fragments", "8",
            "--embed-metadata",
            "--embed-thumbnail",
            "--convert-thumbnails", "jpg",
            "--parse-metadata", "%(track,title)s:%(meta_title)s",
            "--parse-metadata", "%(artist,uploader)s:%(meta_artist)s",
            "--parse-metadata", "%(release_year,upload_date)s:%(meta_date)s",
            "-o", "%(title).200B.%(ext)s",
            "-P", downloadDir.absolutePath,
            "-P", "temp:${tempDir.absolutePath}",
            "--config", configFile.absolutePath,
            url
        )
        assertEquals(
            expectedDownloadArgs,
            BuiltInDownloadEngine.safeDownloadArgs(url, downloadDir, tempDir, configFile)
        )
        assertEquals(
            expectedDownloadArgs,
            BuiltInDownloadEngine.buildSafeDownloadRequest(url, downloadDir, tempDir, configFile).buildCommand()
        )
    }

    // --- Task 3: Toggle OFF matches safe path; Toggle ON adds fast flags ---

    @Test
    fun toggleOff_usesExactSafeRequestsWithoutFastFlags() = runBlocking {
        val url = "https://www.youtube.com/watch?v=abc12345678"
        val downloadDir = File(workDir, "off_out")
        val tempDir = File(workDir, "off_tmp")
        val configFile = File(workDir, "off_crop.conf")
        val infoJsonFile = File(workDir, "off_info.json")
        val cacheDir = BuiltInDownloadEngine.engineCacheDir(context)

        var capturedInfoCmd: List<String>? = null
        var capturedDownloadCmd: List<String>? = null
        var fastInfoCalled = false

        val result = executeAttemptWithFastFallback(
            url = url,
            speedOptimizationsEnabled = false,
            isRetryAttempt = false,
            downloadDir = downloadDir,
            tempDir = tempDir,
            configFile = configFile,
            infoJsonFile = infoJsonFile,
            cacheDir = cacheDir,
            isCancelled = { false },
            clockMs = { 1000L },
            onStatusFetchingInfo = {},
            onInfoResolved = {},
            runSafeInfo = { req ->
                capturedInfoCmd = req.buildCommand()
                ParsedTrackInfo(title = "Safe Track", safeThumb = null, videoId = "abc12345678")
            },
            runFastInfoRaw = {
                fastInfoCalled = true
                "{}"
            },
            runDownload = { req, _ ->
                capturedDownloadCmd = req.buildCommand()
                downloadDir.mkdirs()
                File(downloadDir, "Safe Track.mp3").writeBytes(byteArrayOf(1, 2, 3))
            },
            onProgressLine = { _, _, _, _ -> },
            findOutputAudio = { dir -> dir.listFiles()?.firstOrNull { it.extension == "mp3" } }
        )

        assertFalse("Fast info must not run when speed optimizations are OFF", fastInfoCalled)
        assertFalse("usedFastPath must be false when toggle is OFF", result.usedFastPath)
        assertFalse("info.json must not be created when toggle is OFF", infoJsonFile.exists())
        assertEquals(BuiltInDownloadEngine.safeInfoArgs(url), capturedInfoCmd)
        assertEquals(
            BuiltInDownloadEngine.safeDownloadArgs(url, downloadDir, tempDir, configFile),
            capturedDownloadCmd
        )
    }

    @Test
    fun toggleOn_usesCacheDirInfoJsonEmptyUrlsAndChunkSize10M_andDeletesInfoJson() = runBlocking {
        val url = "https://www.youtube.com/watch?v=fast9988776"
        val downloadDir = File(workDir, "fast_out")
        val tempDir = File(workDir, "fast_tmp")
        val configFile = File(workDir, "fast_crop.conf")
        val infoJsonFile = File(workDir, "fast_info.json")
        val cacheDir = BuiltInDownloadEngine.engineCacheDir(context)

        var capturedFastInfoCmd: List<String>? = null
        var capturedFastDownloadCmd: List<String>? = null
        var infoJsonExistedDuringDownload = false
        var safeInfoCalled = false

        val result = executeAttemptWithFastFallback(
            url = url,
            speedOptimizationsEnabled = true,
            isRetryAttempt = false,
            downloadDir = downloadDir,
            tempDir = tempDir,
            configFile = configFile,
            infoJsonFile = infoJsonFile,
            cacheDir = cacheDir,
            isCancelled = { false },
            clockMs = { 1000L },
            onStatusFetchingInfo = {},
            onInfoResolved = {},
            runSafeInfo = {
                safeInfoCalled = true
                ParsedTrackInfo(title = "Should Not Run", safeThumb = null, videoId = null)
            },
            runFastInfoRaw = { req ->
                capturedFastInfoCmd = req.buildCommand()
                """{"id":"fast9988776","title":"Fast Song","thumbnail":"https://i.ytimg.com/vi/fast9988776/hqdefault.jpg"}"""
            },
            runDownload = { req, _ ->
                capturedFastDownloadCmd = req.buildCommand()
                infoJsonExistedDuringDownload = infoJsonFile.exists()
                downloadDir.mkdirs()
                File(downloadDir, "Fast Song.mp3").writeBytes(byteArrayOf(4, 5, 6))
            },
            onProgressLine = { _, _, _, _ -> },
            findOutputAudio = { dir -> dir.listFiles()?.firstOrNull { it.extension == "mp3" } }
        )

        assertFalse("Safe info must not run when fast path succeeds", safeInfoCalled)
        assertTrue("usedFastPath must be true", result.usedFastPath)
        assertTrue("info.json should exist during download", infoJsonExistedDuringDownload)
        assertFalse("info.json must be deleted after fast download completes", infoJsonFile.exists())

        val infoCmd = capturedFastInfoCmd!!
        assertOptionPair(infoCmd, "--cache-dir", cacheDir.absolutePath)
        assertTrue(infoCmd.contains(url))

        val dlCmd = capturedFastDownloadCmd!!
        assertOptionPair(dlCmd, "--cache-dir", cacheDir.absolutePath)
        assertOptionPair(dlCmd, "--load-info-json", infoJsonFile.absolutePath)
        assertOptionPair(dlCmd, "--http-chunk-size", "10M")
        assertFalse("Fast download must use empty URL list instead of extracting URL again", dlCmd.contains(url))
    }

    // --- Task 4: Automatic safety net ---

    @Test
    fun fastPathFailure_deletesPartials_logsFallback_runsSafePathOnce_andShowsNoErrorOrWebsiteFallback() = runBlocking {
        val url = "https://www.youtube.com/watch?v=fallback123"
        val downloadDir = File(workDir, "fb_out")
        val tempDir = File(workDir, "fb_tmp")
        val configFile = File(workDir, "fb_crop.conf")
        val infoJsonFile = File(workDir, "fb_info.json")
        val cacheDir = BuiltInDownloadEngine.engineCacheDir(context)

        val safeInfoCalls = AtomicInteger(0)
        val safeDownloadCalls = AtomicInteger(0)
        var nightlyCalled = false
        var partialExistedWhenSafeStarted = true

        val outcome = DownloadEnginePolicy.executeBuiltInWithRetryPolicy(
            allowAutoSwitchToWebsite = true,
            getLastUpdateTimeMs = { 0L },
            onPersistUpdateInfo = { _, _ -> },
            isCancelled = { false },
            runNightlyUpdate = {
                nightlyCalled = true
                "DONE" to "2026.05.01"
            },
            runAttempt = { attemptNumber ->
                executeAttemptWithFastFallback(
                    url = url,
                    speedOptimizationsEnabled = true,
                    isRetryAttempt = attemptNumber > 1,
                    downloadDir = downloadDir,
                    tempDir = tempDir,
                    configFile = configFile,
                    infoJsonFile = infoJsonFile,
                    cacheDir = cacheDir,
                    isCancelled = { false },
                    clockMs = { 500L },
                    onStatusFetchingInfo = {},
                    onInfoResolved = {},
                    runSafeInfo = {
                        safeInfoCalls.incrementAndGet()
                        partialExistedWhenSafeStarted = downloadDir.listFiles()?.any { it.name.endsWith(".part") } == true || infoJsonFile.exists()
                        ParsedTrackInfo(title = "Recovered Track", safeThumb = null, videoId = "fallback123")
                    },
                    runFastInfoRaw = {
                        """{"id":"fallback123","title":"Fast Attempt"}"""
                    },
                    runDownload = { req, _ ->
                        val cmd = req.buildCommand()
                        if (cmd.contains("--load-info-json")) {
                            File(downloadDir, "partial.webm.part").writeBytes(byteArrayOf(9, 9))
                            throw YoutubeDLException("WARNING: fragment skip\nERROR: [youtube] load-info-json failed token=SECRET99")
                        } else {
                            safeDownloadCalls.incrementAndGet()
                            downloadDir.mkdirs()
                            File(downloadDir, "Recovered Track.mp3").writeBytes(byteArrayOf(1, 2, 3))
                        }
                    },
                    onProgressLine = { _, _, _, _ -> },
                    findOutputAudio = { dir -> dir.listFiles()?.firstOrNull { it.extension == "mp3" } }
                )
            }
        )

        assertTrue("Outcome must succeed after safe-path recovery", outcome is DownloadEnginePolicy.BuiltInRunOutcome.Succeeded)
        val succeeded = outcome as DownloadEnginePolicy.BuiltInRunOutcome.Succeeded
        assertEquals(1, succeeded.attempts)
        assertFalse("Recovered result must report safe path", succeeded.value.usedFastPath)
        assertEquals(1, safeInfoCalls.get())
        assertEquals(1, safeDownloadCalls.get())
        assertFalse("NIGHTLY update must not run when safe path succeeds", nightlyCalled)
        assertFalse("Partial .part and info.json must be deleted before safe path starts", partialExistedWhenSafeStarted)

        val diagMessages = AppDiagnosticsLog.events.value
            .filter { it.category == DiagCategory.DOWNLOAD }
            .map { it.message }
        assertTrue(
            "Expected 'fast path failed → safe path' log with first ERROR line in $diagMessages",
            diagMessages.any {
                it.contains("fast path failed → safe path") &&
                    it.contains("ERROR: [youtube] load-info-json failed") &&
                    !it.contains("SECRET99")
            }
        )
    }

    @Test
    fun nonFallbackFastErrors_doNotTriggerSafePathRerun() = runBlocking {
        val url = "https://www.youtube.com/watch?v=nofallback1"
        val cacheDir = BuiltInDownloadEngine.engineCacheDir(context)

        val scenarios: List<Pair<String, Throwable>> = listOf(
            "user_cancel" to CancellationException("Cancelled"),
            "no_internet" to UnknownHostException("Unable to resolve host \"www.youtube.com\""),
            "storage_full" to YoutubeDLException("ERROR: No space left on device (ENOSPC)"),
            "permission_denied" to SecurityException("Permission denied opening output file")
        )

        scenarios.forEachIndexed { idx, (label, failure) ->
            AppDiagnosticsLog.clearForTesting()
            val subDir = File(workDir, "nofb_$idx")
            val safeRuns = AtomicInteger(0)
            var thrown: Throwable? = null

            try {
                executeAttemptWithFastFallback(
                    url = url,
                    speedOptimizationsEnabled = true,
                    isRetryAttempt = false,
                    downloadDir = File(subDir, "out"),
                    tempDir = File(subDir, "tmp"),
                    configFile = File(subDir, "crop.conf"),
                    infoJsonFile = File(subDir, "info.json"),
                    cacheDir = cacheDir,
                    isCancelled = { label == "user_cancel" },
                    clockMs = { 100L },
                    onStatusFetchingInfo = {},
                    onInfoResolved = {},
                    runSafeInfo = {
                        safeRuns.incrementAndGet()
                        ParsedTrackInfo("Safe", null, null)
                    },
                    runFastInfoRaw = {
                        throw failure
                    },
                    runDownload = { _, _ -> },
                    onProgressLine = { _, _, _, _ -> },
                    findOutputAudio = { null }
                )
            } catch (t: Throwable) {
                thrown = t
            }

            assertTrue("Expected exception to be rethrown for $label", thrown != null)
            assertEquals("Safe path must NOT run for $label", 0, safeRuns.get())
            assertFalse(
                "Must not log 'fast path failed → safe path' for $label",
                AppDiagnosticsLog.events.value.any { it.message.contains("fast path failed → safe path") }
            )
        }
    }

    // --- Task 2: Timing split & Diagnostics log & finished row UI ---

    @Test
    fun timingBreakdown_splitsDownloadAndConvertFromExtractAudioAndLogsLine() = runBlocking {
        val url = "https://www.youtube.com/watch?v=timing12345"
        val downloadDir = File(workDir, "time_out")
        val tempDir = File(workDir, "time_tmp")
        val configFile = File(workDir, "time_crop.conf")
        val infoJsonFile = File(workDir, "time_info.json")
        val cacheDir = BuiltInDownloadEngine.engineCacheDir(context)

        var fakeClockMs = 1_000L

        val result = executeAttemptWithFastFallback(
            url = url,
            speedOptimizationsEnabled = true,
            isRetryAttempt = false,
            downloadDir = downloadDir,
            tempDir = tempDir,
            configFile = configFile,
            infoJsonFile = infoJsonFile,
            cacheDir = cacheDir,
            isCancelled = { false },
            clockMs = { fakeClockMs },
            onStatusFetchingInfo = {},
            onInfoResolved = {},
            runSafeInfo = { ParsedTrackInfo("Unused", null, null) },
            runFastInfoRaw = {
                fakeClockMs += 120L // info = 120ms
                """{"id":"timing12345","title":"Timed Song"}"""
            },
            runDownload = { _, onLine ->
                onLine(40f, 3L, "[download]  40.0% of 4.20MiB")
                fakeClockMs += 450L // network download = 450ms
                onLine(100f, 0L, "[ExtractAudio] Destination: Timed Song.mp3")
                fakeClockMs += 100L
                onLine(100f, 0L, "[EmbedThumbnail] ffmpeg: Adding thumbnail to Timed Song.mp3")
                fakeClockMs += 80L // conversion+embedding = 180ms
                downloadDir.mkdirs()
                File(downloadDir, "Timed Song.mp3").writeBytes(byteArrayOf(7, 8, 9))
            },
            onProgressLine = { _, _, _, _ -> },
            findOutputAudio = { dir -> dir.listFiles()?.firstOrNull { it.extension == "mp3" } }
        )

        assertEquals(120L, result.infoMs)
        assertEquals(450L, result.downloadMs)
        assertEquals(180L, result.convertMs)
        assertTrue(result.usedFastPath)

        DownloadDiagnosticsLogger.logTiming(
            url = url,
            path = if (result.usedFastPath) "fast" else "safe",
            infoMs = result.infoMs,
            downloadMs = result.downloadMs,
            convertMs = result.convertMs,
            importMs = 60L,
            totalMs = 810L
        )

        val timingLog = AppDiagnosticsLog.events.value.firstOrNull {
            it.category == DiagCategory.DOWNLOAD && it.message.contains("event=timing")
        }?.message ?: ""

        assertTrue("Expected path=fast in $timingLog", timingLog.contains("path=fast"))
        assertTrue("Expected info=120ms in $timingLog", timingLog.contains("info=120ms"))
        assertTrue("Expected download=450ms in $timingLog", timingLog.contains("download=450ms"))
        assertTrue("Expected conversion+embedding=180ms in $timingLog", timingLog.contains("conversion+embedding=180ms"))
        assertTrue("Expected import=60ms in $timingLog", timingLog.contains("import=60ms"))
        assertTrue("Expected total=810ms in $timingLog", timingLog.contains("total=810ms"))
    }

    @Test
    fun finishedDownloadRow_displaysTotalTimeDetail() {
        val captureManager = DownloadCaptureManager(context)
        try {
            val savedTask = DownloadTask(
                id = "saved_timed_1",
                fileName = "Midnight Drive.mp3",
                progressPercent = 100,
                status = DownloadStatus.SAVED,
                savedUri = "content://media/external/audio/media/991",
                statusDetail = BuiltInDownloadEngine.formatElapsedDuration(4_200L),
                isBuiltInEngine = true,
                downloadEngine = DownloadEngine.BUILT_IN
            )
            composeRule.setContent {
                PulseWaveTheme {
                    PortalDownloaderScreen(
                        downloadManager = captureManager,
                        downloadTasks = listOf(savedTask),
                        hasMiniPlayer = false,
                        onBack = {},
                        onPlayDownloadedUri = { _, _ -> }
                    )
                }
            }

            composeRule.onNode(androidx.compose.ui.test.hasScrollAction())
                .performScrollToNode(androidx.compose.ui.test.hasTestTag("download_duration_label"))
            composeRule.onNodeWithTag("download_source_label").assertIsDisplayed()
            composeRule.onNodeWithTag("download_duration_label").assertIsDisplayed()
            composeRule.onNodeWithText("· 4.2s").assertIsDisplayed()
        } finally {
            captureManager.close()
        }
    }

    // --- Task 3a & UI: Cache clearing & DataStore toggle ---

    @Test
    fun cacheTrimOver50MbAtStartup_andClearAfterUpdate_removeCachedFiles() = runBlocking {
        val cacheDir = BuiltInDownloadEngine.engineCacheDir(context).apply { mkdirs() }
        val smallFile = File(cacheDir, "small.bin").apply { writeBytes(ByteArray(1024) { 1 }) }

        assertFalse(
            "Should not clear cache under 50MB",
            BuiltInDownloadEngine.trimEngineCacheIfOverLimit(context, maxBytes = 50L * 1024L * 1024L)
        )
        assertTrue(smallFile.exists())

        // Test over-limit check with deterministic threshold matching the 50MB rule
        assertTrue(
            "Should clear cache when over limit",
            BuiltInDownloadEngine.trimEngineCacheIfOverLimit(context, maxBytes = 512L)
        )
        assertFalse("Cached file must be deleted when over limit", smallFile.exists())

        // Repopulate and run STABLE update -> must clear engine cache
        val staleEntry = File(cacheDir, "player_js_cache.json").apply { writeText("stale") }
        val outcome = YtDlpUpdateCoordinator.runStableUpdate(
            context = context,
            trigger = "manual",
            prefsRepo = prefsRepo,
            isDownloadActive = { false },
            performUpdate = { YoutubeDL.UpdateStatus.DONE },
            readVersion = { "2026.05.01" },
            nowMs = { 42_000L }
        )
        assertTrue(outcome is YtDlpUpdateOutcome.Updated)
        assertFalse("yt-dlp update must clear engine cache", staleEntry.exists())
    }

    @Test
    fun speedOptimizationsPreference_defaultsTrue_andTogglesInDiagnostics() {
        runBlocking {
            assertTrue(
                "speed_optimizations should default to true",
                prefsRepo.preferencesFlow.first().speedOptimizations
            )
            prefsRepo.setSpeedOptimizations(true)
        }

        composeRule.setContent {
            val prefs by prefsRepo.preferencesFlow.collectAsStateWithLifecycle(initialValue = PlayerPreferences())
            val scope = rememberCoroutineScope()
            PulseWaveTheme {
                DiagnosticsScreen(
                    onBack = {},
                    speedOptimizationsEnabled = prefs.speedOptimizations,
                    onSpeedOptimizationsChange = { enabled ->
                        scope.launch { prefsRepo.setSpeedOptimizations(enabled) }
                    }
                )
            }
        }

        composeRule.onNodeWithTag("diagnostics_speed_optimizations_row").assertIsDisplayed()
        composeRule.onNodeWithTag("switch_speed_optimizations").assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostics_speed_optimizations_row").performClick()

        composeRule.waitUntil(3_000L) {
            runBlocking { !prefsRepo.preferencesFlow.first().speedOptimizations }
        }
    }

    @Test
    fun settingsClearEngineCacheButton_clearsCacheDir() {
        val cacheDir = BuiltInDownloadEngine.engineCacheDir(context).apply { mkdirs() }
        val cachedBlob = File(cacheDir, "cached_sig.dat").apply { writeBytes(ByteArray(2048)) }
        var clearClicked = false

        composeRule.setContent {
            val prefs by prefsRepo.preferencesFlow.collectAsStateWithLifecycle(initialValue = PlayerPreferences())
            PulseWaveTheme {
                SettingsScreen(
                    preferences = prefs,
                    discoveredFolders = emptyList(),
                    hasMiniPlayer = false,
                    onBack = {},
                    onCrossfadeChange = {},
                    onEvenOutVolumeChange = {},
                    onHideShortAudioChange = {},
                    onAddExcludedFolder = {},
                    onRemoveExcludedFolder = {},
                    onRescanLibrary = {},
                    onClearEngineCache = {
                        clearClicked = true
                        BuiltInDownloadEngine.clearEngineCache(context, reason = "settings_test")
                    }
                )
            }
        }

        composeRule.onNodeWithTag("settings_clear_engine_cache_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_clear_engine_cache_btn").performClick()
        composeRule.waitForIdle()

        assertTrue("Clear engine cache button must invoke callback", clearClicked)
        assertFalse("Cached file must be deleted by Clear engine cache button", cachedBlob.exists())
    }

    private fun assertOptionPair(cmd: List<String>, flag: String, expectedValue: String) {
        val matched = cmd.indices.any { i ->
            cmd[i] == flag && i + 1 < cmd.size && cmd[i + 1] == expectedValue
        }
        assertTrue("Expected [$flag, $expectedValue] in $cmd", matched)
    }
}
