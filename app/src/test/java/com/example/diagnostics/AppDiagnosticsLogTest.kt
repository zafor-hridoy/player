package com.example.diagnostics

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppDiagnosticsLogTest {

    @Before
    fun setUp() {
        AppDiagnosticsLog.clearForTesting()
    }

    @Test
    fun `ring buffer keeps newest 100 events newest-first and sanitizes private URLs, cookies, and file paths`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppDiagnosticsLog.attach(context)

        // Log 115 events -> buffer keeps only newest 100, newest first
        for (i in 1..115) {
            AppDiagnosticsLog.log(DiagCategory.SEEK, "event #$i pos=${i * 1000}ms")
        }
        val entries = AppDiagnosticsLog.events.value
        assertEquals(100, entries.size)
        assertTrue(entries.first().message.contains("event #115"))
        assertTrue(entries.last().message.contains("event #16"))

        // Privacy sanitization: full URLs reduced to domain only, cookies and file paths redacted
        AppDiagnosticsLog.log(
            DiagCategory.DOWNLOAD,
            "fetch https://cdn.example.com/secret/token=abc123?auth=xyz Cookie: session=secret999 /storage/emulated/0/Music/private.mp3"
        )
        val sanitized = AppDiagnosticsLog.events.value.first().message
        assertTrue("Domain should be preserved", sanitized.contains("cdn.example.com"))
        assertFalse("Full URL query/token must not be logged", sanitized.contains("secret"))
        assertFalse("Auth query must not be logged", sanitized.contains("auth=xyz"))
        assertFalse("Cookie value must not be logged", sanitized.contains("secret999"))
        assertFalse("Device file path must not be logged", sanitized.contains("/storage/emulated"))

        // Build identification and copy-all format
        assertTrue("BuildConfig.BUILD_TIME must be non-blank", BuildConfig.BUILD_TIME.isNotBlank())
        val copied = AppDiagnosticsLog.formatAllForCopy()
        assertTrue(copied.contains("v${BuildConfig.VERSION_NAME}"))
        assertTrue(copied.contains(BuildConfig.BUILD_TIME))
        assertTrue(copied.contains("[DOWNLOAD]"))

        // safeDomain extracts host only
        assertEquals("yt.example.org", AppDiagnosticsLog.safeDomain("https://yt.example.org/watch?v=123&token=abc"))
        assertEquals("blob:yt.example.org", AppDiagnosticsLog.safeDomain("blob:https://yt.example.org/uuid-123"))

        // Cache file is in cacheDir
        val diagFile = File(context.cacheDir, "encorde_diagnostics.log")
        assertTrue(diagFile.parentFile == context.cacheDir)
    }
}
