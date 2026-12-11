package com.example.downloader

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.diagnostics.AppDiagnosticsLog
import com.example.ui.screens.PortalDownloaderScreen
import com.example.ui.theme.PulseWaveTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PortalDownloaderScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var captureManager: DownloadCaptureManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        captureManager = DownloadCaptureManager(app)
        EngineDownloadService.controller.cancelAll()
        Shadows.shadowOf(app).clearStartedServices()
    }

    @After
    fun tearDown() {
        EngineDownloadService.controller.cancelAll()
        captureManager.close()
    }

    @Test
    fun singleCardLayout_hasOneLinkFieldOneDownloadButtonInternalPasteAndDynamicStatus() {
        var selectedChoice by mutableStateOf(DownloadEngineChoice.BUILT_IN)

        composeRule.setContent {
            PulseWaveTheme {
                PortalDownloaderScreen(
                    downloadManager = captureManager,
                    downloadTasks = emptyList(),
                    hasMiniPlayer = false,
                    downloadEngineChoice = selectedChoice,
                    onSelectDownloadEngineChoice = { selectedChoice = it },
                    onBack = {},
                    onPlayDownloadedUri = { _, _ -> }
                )
            }
        }

        // One consolidated "Download songs" card, no legacy cards or extra paste buttons
        composeRule.onNodeWithTag("download_songs_card").assertIsDisplayed()
        composeRule.onNodeWithText("Download songs").assertIsDisplayed()
        composeRule.onNodeWithText("In-App Only").assertIsDisplayed()
        composeRule.onNodeWithText("Offline downloads").assertIsDisplayed()

        // Removed leftover strings/cards
        composeRule.onAllNodesWithText("Original source audio • Direct bit-exact capture").assertCountEquals(0)
        composeRule.onAllNodesWithText("Paste a link or use Share → Encorde to save MP3 with square cover art.")
            .assertCountEquals(0)
        composeRule.onAllNodesWithText("Built-in MP3 downloader").assertCountEquals(0)
        composeRule.onAllNodesWithText("One-click MP3 studio").assertCountEquals(0)
        composeRule.onAllNodesWithText("Paste").assertCountEquals(0)

        // Exactly one text input field and one "Download MP3" button
        composeRule.onAllNodes(hasSetTextAction()).assertCountEquals(1)
        composeRule.onNodeWithTag("download_link_input").assertIsDisplayed()
        composeRule.onNodeWithText("Paste a YouTube or audio link").assertIsDisplayed()
        composeRule.onAllNodesWithText("Download MP3").assertCountEquals(1)
        composeRule.onNodeWithTag("download_mp3_btn").assertIsDisplayed()

        // Internal trailing paste icon button has >= 48dp touch target
        composeRule.onNodeWithTag("paste_link_icon_btn")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithContentDescription("Paste link").assertIsDisplayed()

        // Segmented control + status line for each choice
        composeRule.onNodeWithTag("download_engine_segmented").assertIsDisplayed()
        composeRule.onNodeWithTag("download_engine_status_line").assertIsDisplayed()

        composeRule.onNodeWithTag("engine_choice_website").performClick()
        composeRule.onNodeWithTag("download_engine_status_line")
            .assertTextContains("Uses the converter website")

        composeRule.onNodeWithTag("engine_choice_auto").performClick()
        composeRule.onNodeWithTag("download_engine_status_line")
            .assertTextContains("Built-in first, website only if it fails")

        composeRule.onNodeWithTag("engine_choice_built_in").performClick()
        val builtInStatusExpected = when (val st = BuiltInDownloadEngine.state.value) {
            is EngineInitState.Ready -> "Ready · yt-dlp"
            is EngineInitState.Initializing -> "Starting built-in engine…"
            is EngineInitState.Failed -> st.reason
        }
        composeRule.onNodeWithTag("download_engine_status_line")
            .assertTextContains(builtInStatusExpected, substring = true)

        // Button stays disabled when empty or holding non-http(s) text, enabled when holding http(s) URL
        composeRule.onNodeWithTag("download_mp3_btn").assertIsNotEnabled()
        composeRule.onNodeWithTag("download_link_input").performTextInput("not a link")
        composeRule.onNodeWithTag("download_mp3_btn").assertIsNotEnabled()

        composeRule.onNodeWithTag("download_link_input").performTextClearance()
        composeRule.onNodeWithTag("download_link_input").performTextInput("https://youtu.be/dQw4w9WgXcQ")
        composeRule.onNodeWithTag("download_mp3_btn").assertIsEnabled()

        // Paste icon inside the field populates clipboard link and enables the button
        composeRule.onNodeWithTag("clear_link_icon_btn").performClick()
        composeRule.onNodeWithTag("download_mp3_btn").assertIsNotEnabled()
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("url", "https://youtu.be/oHg5SJYRHA0"))
        composeRule.onNodeWithTag("paste_link_icon_btn").performClick()
        composeRule.onNodeWithTag("download_mp3_btn").assertIsEnabled()
    }

    @Test
    fun downloadButton_routesEachChoiceToCorrectEngine_andKeepsWebViewHidden() {
        var selectedChoice by mutableStateOf(DownloadEngineChoice.BUILT_IN)

        composeRule.setContent {
            PulseWaveTheme {
                PortalDownloaderScreen(
                    downloadManager = captureManager,
                    downloadTasks = emptyList(),
                    hasMiniPlayer = false,
                    downloadEngineChoice = selectedChoice,
                    onSelectDownloadEngineChoice = { selectedChoice = it },
                    onBack = {},
                    onPlayDownloadedUri = { _, _ -> }
                )
            }
        }

        val shadowApp = Shadows.shadowOf(app)

        // 1. Built-in -> dispatches EngineDownloadService with allowAutoFallback = false
        shadowApp.clearStartedServices()
        composeRule.onNodeWithTag("download_link_input").performTextInput("https://youtu.be/dQw4w9WgXcQ")
        composeRule.onNodeWithTag("download_mp3_btn").performClick()
        composeRule.waitForIdle()

        val builtInIntent = shadowApp.nextStartedService
        assertNotNull("Built-in choice must start EngineDownloadService", builtInIntent)
        assertEquals(EngineDownloadService::class.java.name, builtInIntent.component?.className)
        assertEquals("https://youtu.be/dQw4w9WgXcQ", builtInIntent.getStringExtra(EngineDownloadService.EXTRA_URL))
        assertEquals(false, builtInIntent.getBooleanExtra(EngineDownloadService.EXTRA_ALLOW_AUTO_FALLBACK, true))

        // 2. Auto -> dispatches EngineDownloadService with allowAutoFallback = true
        shadowApp.clearStartedServices()
        composeRule.onNodeWithTag("engine_choice_auto").performClick()
        composeRule.onNodeWithTag("download_link_input").performTextInput("https://youtu.be/abc12345678")
        composeRule.onNodeWithTag("download_mp3_btn").performClick()
        composeRule.waitForIdle()

        val autoIntent = shadowApp.nextStartedService
        assertNotNull("Auto choice must start EngineDownloadService first", autoIntent)
        assertEquals(EngineDownloadService::class.java.name, autoIntent.component?.className)
        assertEquals("https://youtu.be/abc12345678", autoIntent.getStringExtra(EngineDownloadService.EXTRA_URL))
        assertEquals(true, autoIntent.getBooleanExtra(EngineDownloadService.EXTRA_ALLOW_AUTO_FALLBACK, false))

        // 3. Website -> runs existing converter flow without EngineDownloadService and keeps WebView hidden
        shadowApp.clearStartedServices()
        val lastDiagIdBefore = AppDiagnosticsLog.events.value.firstOrNull()?.id ?: 0L
        composeRule.onNodeWithTag("engine_choice_website").performClick()
        composeRule.onNodeWithTag("download_link_input").performTextInput("https://youtu.be/xyz98765432")
        composeRule.onNodeWithTag("download_mp3_btn").performClick()
        composeRule.waitForIdle()

        assertNull("Website choice must not start EngineDownloadService", shadowApp.nextStartedService)
        composeRule.onAllNodesWithText("Switch mirror", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("Connecting", substring = true).assertIsDisplayed()
        assertTrue(
            "Expected website diagnostics log start entry",
            AppDiagnosticsLog.events.value
                .filter { it.id > lastDiagIdBefore }
                .any { it.message.contains("engine=website event=start") }
        )
    }
}
