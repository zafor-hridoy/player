package com.example.downloader

import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class DownloadRoutingAndErrorsTest {

    // --- 1. Routing per choice and direct card override ---

    @Test
    fun routing_respectsChoiceForSharedAndPastedLinks() {
        assertEquals(
            DownloadEngine.BUILT_IN,
            DownloadEnginePolicy.resolveInitialEngine(DownloadEngineChoice.BUILT_IN)
        )
        assertFalse(DownloadEnginePolicy.allowsAutoFallback(DownloadEngineChoice.BUILT_IN))

        assertEquals(
            DownloadEngine.WEBSITE,
            DownloadEnginePolicy.resolveInitialEngine(DownloadEngineChoice.WEBSITE)
        )
        assertFalse(DownloadEnginePolicy.allowsAutoFallback(DownloadEngineChoice.WEBSITE))

        assertEquals(
            DownloadEngine.BUILT_IN,
            DownloadEnginePolicy.resolveInitialEngine(DownloadEngineChoice.AUTO)
        )
        assertTrue(DownloadEnginePolicy.allowsAutoFallback(DownloadEngineChoice.AUTO))
    }

    @Test
    fun routing_directCardAlwaysOverridesChoiceAndDisablesAutoFallback() {
        for (choice in DownloadEngineChoice.entries) {
            assertEquals(
                DownloadEngine.BUILT_IN,
                DownloadEnginePolicy.resolveInitialEngine(choice, directCard = DownloadEngine.BUILT_IN)
            )
            assertFalse(
                DownloadEnginePolicy.allowsAutoFallback(choice, directCard = DownloadEngine.BUILT_IN)
            )

            assertEquals(
                DownloadEngine.WEBSITE,
                DownloadEnginePolicy.resolveInitialEngine(choice, directCard = DownloadEngine.WEBSITE)
            )
            assertFalse(
                DownloadEnginePolicy.allowsAutoFallback(choice, directCard = DownloadEngine.WEBSITE)
            )
        }
    }

    // --- 2. Auto retry & fallback rules + NIGHTLY update once per hour ---

    @Test
    fun autoMode_switchesToWebsiteOnlyAfterTwoEngineFailuresAndUsesNightly() = runBlocking {
        var attempts = 0
        val updateChannels = mutableListOf<YoutubeDL.UpdateChannel>()
        val persistedUpdates = mutableListOf<Pair<String, Long>>()
        var lastUpdateMs = 0L

        val outcome = DownloadEnginePolicy.executeBuiltInWithRetryPolicy(
            allowAutoSwitchToWebsite = true,
            nowMs = { 10_000_000L },
            getLastUpdateTimeMs = { lastUpdateMs },
            onPersistUpdateInfo = { ver, ts ->
                lastUpdateMs = ts
                persistedUpdates += ver to ts
            },
            isCancelled = { false },
            runNightlyUpdate = { channel ->
                updateChannels += channel
                "DONE" to "2026.04.01.nightly"
            },
            runAttempt = {
                attempts++
                throw YoutubeDLException("ERROR: [youtube] dQw4w9WgXcQ: Signature solving failed")
            }
        )

        assertTrue("Expected Failed outcome, got $outcome", outcome is DownloadEnginePolicy.BuiltInRunOutcome.Failed)
        val failed = outcome as DownloadEnginePolicy.BuiltInRunOutcome.Failed
        assertEquals("Built-in must be tried twice before Auto switches to website", 2, attempts)
        assertEquals(2, failed.attempts)
        assertEquals(DownloadErrorReason.ENGINE_NEEDS_UPDATE, failed.reason)
        assertTrue("Auto mode must switch to website after 2nd engine failure", failed.shouldSwitchToWebsite)
        assertEquals(listOf(YoutubeDL.UpdateChannel.NIGHTLY), updateChannels)
        assertEquals(listOf("2026.04.01.nightly" to 10_000_000L), persistedUpdates)
    }

    @Test
    fun autoMode_doesNotSwitchWhenRetryAfterNightlyUpdateSucceeds() = runBlocking {
        var attempts = 0
        var updateCalls = 0

        val outcome = DownloadEnginePolicy.executeBuiltInWithRetryPolicy(
            allowAutoSwitchToWebsite = true,
            nowMs = { 5_000_000L },
            getLastUpdateTimeMs = { 0L },
            onPersistUpdateInfo = { _, _ -> },
            isCancelled = { false },
            runNightlyUpdate = { channel ->
                assertEquals(YoutubeDL.UpdateChannel.NIGHTLY, channel)
                updateCalls++
                "DONE" to "2026.04.01.nightly"
            },
            runAttempt = { attemptNum ->
                attempts++
                if (attemptNum == 1) {
                    throw YoutubeDLException("ERROR: Unable to extract video data (n challenge)")
                }
                "downloaded.mp3"
            }
        )

        assertTrue("Expected Succeeded after retry, got $outcome", outcome is DownloadEnginePolicy.BuiltInRunOutcome.Succeeded)
        val ok = outcome as DownloadEnginePolicy.BuiltInRunOutcome.Succeeded
        assertEquals("downloaded.mp3", ok.value)
        assertEquals(2, ok.attempts)
        assertEquals(2, attempts)
        assertEquals(1, updateCalls)
    }

    @Test
    fun builtInOnlyMode_updatesNightlyAndRetriesOnceButNeverSwitchesToWebsite() = runBlocking {
        var attempts = 0
        var updateCalls = 0

        val outcome = DownloadEnginePolicy.executeBuiltInWithRetryPolicy(
            allowAutoSwitchToWebsite = false,
            nowMs = { 5_000_000L },
            getLastUpdateTimeMs = { 0L },
            onPersistUpdateInfo = { _, _ -> },
            isCancelled = { false },
            runNightlyUpdate = { channel ->
                assertEquals(YoutubeDL.UpdateChannel.NIGHTLY, channel)
                updateCalls++
                "DONE" to "2026.04.02.nightly"
            },
            runAttempt = {
                attempts++
                throw YoutubeDLException("ERROR: HTTP Error 403: Forbidden")
            }
        )

        val failed = outcome as DownloadEnginePolicy.BuiltInRunOutcome.Failed
        assertEquals(2, attempts)
        assertEquals(1, updateCalls)
        assertEquals(DownloadErrorReason.YOUTUBE_BLOCKED, failed.reason)
        assertFalse("Built-in mode must never switch to website", failed.shouldSwitchToWebsite)
    }

    @Test
    fun updateThenRetry_runsAtMostOncePerHour() = runBlocking {
        var now = 1_000_000_000L
        var lastUpdateMs = 0L
        var updateCount = 0
        var totalAttempts = 0

        suspend fun runFailingAuto(): DownloadEnginePolicy.BuiltInRunOutcome.Failed {
            val out = DownloadEnginePolicy.executeBuiltInWithRetryPolicy(
                allowAutoSwitchToWebsite = true,
                nowMs = { now },
                getLastUpdateTimeMs = { lastUpdateMs },
                onPersistUpdateInfo = { _, ts -> lastUpdateMs = ts },
                isCancelled = { false },
                runNightlyUpdate = { channel ->
                    assertEquals(YoutubeDL.UpdateChannel.NIGHTLY, channel)
                    updateCount++
                    "DONE" to "2026.04.02.nightly"
                },
                runAttempt = {
                    totalAttempts++
                    throw YoutubeDLException("ERROR: Sign in to confirm you're not a bot")
                }
            )
            return out as DownloadEnginePolicy.BuiltInRunOutcome.Failed
        }

        // First run at t0: updates NIGHTLY once + retries (2 attempts)
        val first = runFailingAuto()
        assertEquals(1, updateCount)
        assertEquals(2, first.attempts)
        assertTrue(first.shouldSwitchToWebsite)

        // Second run 30 minutes later: within 1-hour cooldown -> NO update, NO retry (1 attempt)
        now += 30L * 60L * 1000L
        val second = runFailingAuto()
        assertEquals("Must not run update again within 1 hour", 1, updateCount)
        assertEquals(1, second.attempts)
        assertTrue(second.shouldSwitchToWebsite)

        // Third run 61 minutes after t0: cooldown expired -> updates NIGHTLY again + retries (2 attempts)
        now += 31L * 60L * 1000L
        val third = runFailingAuto()
        assertEquals("Update should be allowed again after 1 hour", 2, updateCount)
        assertEquals(2, third.attempts)
        assertTrue(third.shouldSwitchToWebsite)
        assertEquals(5, totalAttempts)
    }

    @Test
    fun autoMode_neverSwitchesOrUpdatesOnCancelNoInternetStorageFullOrPermissionDenied() = runBlocking {
        val nonSwitchErrors: List<Pair<Throwable, DownloadErrorReason>> = listOf(
            CancellationException("Cancelled by user") to DownloadErrorReason.CANCELLED,
            UnknownHostException("Unable to resolve host \"www.youtube.com\"") to DownloadErrorReason.NO_INTERNET,
            IOException("ENOSPC: No space left on device") to DownloadErrorReason.STORAGE_FULL,
            SecurityException("Permission denied opening MediaStore") to DownloadErrorReason.PERMISSION_DENIED,
            YoutubeDLException("ERROR: [youtube] xyz: Private video. Sign in if you've been granted access") to DownloadErrorReason.VIDEO_UNAVAILABLE_OR_PRIVATE,
            YoutubeDLException("ERROR: Unsupported URL: https://example.com/not-media") to DownloadErrorReason.LINK_NOT_SUPPORTED
        )

        for ((err, expectedReason) in nonSwitchErrors) {
            var attempts = 0
            var updates = 0
            val out = DownloadEnginePolicy.executeBuiltInWithRetryPolicy(
                allowAutoSwitchToWebsite = true,
                nowMs = { 10_000_000L },
                getLastUpdateTimeMs = { 0L },
                onPersistUpdateInfo = { _, _ -> },
                isCancelled = { err is CancellationException },
                runNightlyUpdate = {
                    updates++
                    "DONE" to "nightly"
                },
                runAttempt = {
                    attempts++
                    throw err
                }
            )
            val failed = out as DownloadEnginePolicy.BuiltInRunOutcome.Failed
            assertEquals("Wrong reason for ${err.message}", expectedReason, failed.reason)
            assertEquals("Must not retry for $expectedReason", 1, attempts)
            assertEquals("Must not update for $expectedReason", 0, updates)
            assertFalse("Must never switch to website on $expectedReason", failed.shouldSwitchToWebsite)
        }
    }

    // --- 3. Error classification for sample yt-dlp and WebView/converter errors ---

    @Test
    fun classifier_mapsSampleYtDlpErrorsToExactPlainLanguageReasons() {
        val cases = listOf(
            "ERROR: Unable to extract uploader id" to DownloadErrorReason.ENGINE_NEEDS_UPDATE,
            "ERROR: [youtube] abc: Signature solving failed: n challenge error" to DownloadErrorReason.ENGINE_NEEDS_UPDATE,
            "ERROR: [youtube] abc: Sign in to confirm you're not a bot" to DownloadErrorReason.YOUTUBE_BLOCKED,
            "ERROR: unable to download video data: HTTP Error 403: Forbidden" to DownloadErrorReason.YOUTUBE_BLOCKED,
            "ERROR: HTTP Error 410: Gone" to DownloadErrorReason.YOUTUBE_BLOCKED,
            "ERROR: [youtube] abc: Private video" to DownloadErrorReason.VIDEO_UNAVAILABLE_OR_PRIVATE,
            "ERROR: [youtube] abc: Video unavailable" to DownloadErrorReason.VIDEO_UNAVAILABLE_OR_PRIVATE,
            "ERROR: Unsupported URL: https://example.com/foo" to DownloadErrorReason.LINK_NOT_SUPPORTED,
            "ERROR: Unable to resolve host youtube.com" to DownloadErrorReason.NO_INTERNET,
            "OSError: [Errno 28] No space left on device" to DownloadErrorReason.STORAGE_FULL,
            "OSError: [Errno 13] Permission denied: '/storage/emulated/0'" to DownloadErrorReason.PERMISSION_DENIED,
            "ERROR: Postprocessing: ffmpeg exited with code 1" to DownloadErrorReason.CONVERSION_FAILED,
            "Download cancelled by user" to DownloadErrorReason.CANCELLED
        )
        for ((sample, expected) in cases) {
            val actual = DownloadErrorClassifier.classifyBuiltInError(sample)
            assertEquals("Failed mapping for yt-dlp error: $sample", expected, actual)
        }
    }

    @Test
    fun classifier_mapsSampleWebViewConverterErrorsToExactPlainLanguageReasons() {
        val cases = listOf(
            "Could not reach converter (ERR_TIMED_OUT)." to DownloadErrorReason.WEBSITE_CHANGED_OR_UNREACHABLE,
            "Download stalled — tap to retry" to DownloadErrorReason.WEBSITE_CHANGED_OR_UNREACHABLE,
            "Converter finished, but no download was captured — tap to retry or open Portal view." to DownloadErrorReason.WEBSITE_CHANGED_OR_UNREACHABLE,
            "HTTP 502" to DownloadErrorReason.WEBSITE_CHANGED_OR_UNREACHABLE,
            "Blocked insecure TLS connection." to DownloadErrorReason.WEBSITE_CHANGED_OR_UNREACHABLE,
            "Downloaded content is not valid audio" to DownloadErrorReason.CONVERSION_FAILED,
            "Converter error: Unable to convert this link" to DownloadErrorReason.CONVERSION_FAILED,
            "Could not reach converter (ERR_INTERNET_DISCONNECTED)." to DownloadErrorReason.NO_INTERNET,
            "Not enough storage space" to DownloadErrorReason.STORAGE_FULL,
            "Permission denied writing MediaStore" to DownloadErrorReason.PERMISSION_DENIED,
            "Blocked unsafe download URL." to DownloadErrorReason.LINK_NOT_SUPPORTED,
            "Download cancelled" to DownloadErrorReason.CANCELLED
        )
        for ((sample, expected) in cases) {
            val actual = DownloadErrorClassifier.classifyWebsiteError(sample)
            assertEquals("Failed mapping for WebView error: $sample", expected, actual)
        }
        assertEquals(
            DownloadErrorReason.WEBSITE_CHANGED_OR_UNREACHABLE,
            DownloadErrorClassifier.classifyWebsiteError("socket", SocketTimeoutException("read timed out"))
        )
    }

    // --- 4. Copy error privacy & formatting ---

    @Test
    fun copyErrorReport_containsRequiredMetadataMax20LinesAndZeroCookiesOrTokens() {
        val sensitiveLines = buildString {
            appendLine("ERROR: [youtube] dQw4w9WgXcQ: Sign in to confirm you're not a bot")
            appendLine("Cookie: SAPISID=SUPER_SECRET_COOKIE_1; __Secure-3PSID=SECRET_COOKIE_2")
            appendLine("Set-Cookie: YSC=SECRET_SET_COOKIE; Path=/")
            appendLine("Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.SECRET_JWT")
            appendLine("Using --cookies /data/user/0/app/cookies.txt")
            appendLine("GET https://www.youtube.com/watch?v=dQw4w9WgXcQ&po_token=SECRET_PO_TOKEN&sig=SECRET_SIG_999&access_token=SECRET_AT")
            for (i in 7..28) {
                appendLine("Raw stderr line $i with token=RAW_TOKEN_$i and session_id=SESS_$i")
            }
        }

        val report = DownloadEnginePolicy.buildCopyErrorReport(
            engine = DownloadEngine.BUILT_IN,
            reason = DownloadErrorReason.YOUTUBE_BLOCKED,
            rawError = sensitiveLines,
            url = "https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=SECRET_SHARE_PARAM&token=URL_SECRET",
            ytDlpVersionOverride = "2026.04.01.nightly"
        )

        // Required metadata fields present
        assertTrue(report.contains("Engine: Built-in"))
        assertTrue(report.contains("Reason: YouTube blocked the request"))
        assertTrue(report.contains("App version: v"))
        assertTrue(report.contains("yt-dlp version: 2026.04.01.nightly"))
        assertTrue(report.contains("ABI: "))
        assertTrue(report.contains("Host: music.youtube.com"))

        // Capped at 20 raw error lines (lines 21..28 must NOT appear)
        assertTrue(report.contains("Raw stderr line 20"))
        assertFalse("Must cap raw error lines at 20", report.contains("Raw stderr line 21"))

        // Zero cookies, tokens, JWTs, or URL query secrets anywhere in report
        val forbiddenSecrets = listOf(
            "SUPER_SECRET_COOKIE_1",
            "SECRET_COOKIE_2",
            "SECRET_SET_COOKIE",
            "SECRET_JWT",
            "/data/user/0/app/cookies.txt",
            "SECRET_PO_TOKEN",
            "SECRET_SIG_999",
            "SECRET_AT",
            "RAW_TOKEN_7",
            "SESS_7",
            "SECRET_SHARE_PARAM",
            "URL_SECRET"
        )
        for (secret in forbiddenSecrets) {
            assertFalse("Copy error report leaked secret '$secret':\n$report", report.contains(secret))
        }
    }

    // --- 5. Diagnostics logging privacy & coverage ---

    @Test
    fun diagnosticsLogger_recordsEventsWithoutCookiesOrTokens() {
        val url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&token=DIAG_SECRET_TOKEN"
        DownloadDiagnosticsLogger.logStart(DownloadEngine.BUILT_IN, url, "auto-share")
        DownloadDiagnosticsLogger.logUpdateAttempt("DONE", "2026.04.02.nightly")
        DownloadDiagnosticsLogger.logRetry(url, 2)
        DownloadDiagnosticsLogger.logError(
            engine = DownloadEngine.BUILT_IN,
            url = url,
            reason = DownloadErrorReason.YOUTUBE_BLOCKED,
            rawError = "ERROR: HTTP 403 Cookie: SID=DIAG_SECRET_COOKIE Authorization: Bearer DIAG_SECRET_BEARER"
        )
        DownloadDiagnosticsLogger.logAutoSwitch(url, DownloadErrorReason.YOUTUBE_BLOCKED)
        DownloadDiagnosticsLogger.logFinish(DownloadEngine.WEBSITE, url)

        val recent = AppDiagnosticsLog.events.value
            .filter { it.category == DiagCategory.DOWNLOAD }
            .take(10)
            .joinToString("\n") { it.message }

        assertTrue(recent.contains("engine=built-in event=start"))
        assertTrue(recent.contains("event=update channel=NIGHTLY"))
        assertTrue(recent.contains("new_ytdlp=2026.04.02.nightly"))
        assertTrue(recent.contains("event=retry attempt=2"))
        assertTrue(recent.contains("event=auto_switch to=website"))
        assertTrue(recent.contains("engine=website event=finish"))

        assertFalse(recent.contains("DIAG_SECRET_TOKEN"))
        assertFalse(recent.contains("DIAG_SECRET_COOKIE"))
        assertFalse(recent.contains("DIAG_SECRET_BEARER"))
    }

    // --- 6. In-memory source labels ---

    @Test
    fun downloadTask_defaultsEngineLabelFromIsBuiltInEngineFlag() {
        val builtInTask = DownloadTask(
            id = "1",
            fileName = "Baar.mp3",
            progressPercent = 100,
            status = DownloadStatus.SAVED,
            isBuiltInEngine = true
        )
        val websiteTask = DownloadTask(
            id = "2",
            fileName = "Baar.mp3",
            progressPercent = 100,
            status = DownloadStatus.SAVED,
            isBuiltInEngine = false
        )
        assertEquals("via built-in", builtInTask.downloadEngine.viaLabel)
        assertEquals("via website", websiteTask.downloadEngine.viaLabel)
    }
}
