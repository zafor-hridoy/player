package com.example.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.ui.screens.PermissionFlowController
import com.example.ui.screens.PermissionFlowHost
import com.example.ui.screens.PermissionScreenPhase
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.PulseWaveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PermissionFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun alreadyGranted_skipsPermissionScreenEntirely() {
        val controller = PermissionFlowController(initialGranted = true)

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                PermissionFlowHost(
                    controller = controller,
                    hasAudioPermission = true,
                    isScanning = false,
                    discoveredSongCount = 42,
                    onRequestPermission = {},
                    onOpenSettings = {}
                ) {
                    Text(
                        text = "Library Home Content",
                        modifier = Modifier.testTag("library_content_ready")
                    )
                }
            }
        }

        assertFalse(controller.isScreenActive)
        composeRule.onNodeWithTag("first_launch_permission_screen").assertDoesNotExist()
        composeRule.onNodeWithTag("library_content_ready").assertIsDisplayed()
    }

    @Test
    fun deniedOnce_showsDeniedBodyAndTryAgainButton() {
        val controller = PermissionFlowController(initialGranted = false)
        var requestCalls = 0

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                PermissionFlowHost(
                    controller = controller,
                    hasAudioPermission = controller.hasPermission,
                    isScanning = false,
                    discoveredSongCount = 0,
                    onRequestPermission = {
                        requestCalls++
                        // Simulate first denial where rationale is true (denied once)
                        controller.onPermissionResult(granted = false, shouldShowRationale = true)
                    },
                    onOpenSettings = {}
                ) {
                    Text("Library Home Content", modifier = Modifier.testTag("library_content_ready"))
                }
            }
        }

        // Initial prompt state
        composeRule.onNodeWithTag("permission_title")
            .assertTextEquals("Your music, offline and beautiful")
        composeRule.onNodeWithTag("permission_body")
            .assertTextEquals("Encorde needs access to the music on this phone to build your library. Nothing leaves your device.")
        composeRule.onNodeWithTag("permission_primary_button")
            .assertTextEquals("Allow access to music")
            .performClick()

        assertEquals(1, requestCalls)
        assertEquals(PermissionScreenPhase.DENIED_ONCE, controller.phase)

        // Denied-once state
        composeRule.onNodeWithTag("permission_body")
            .assertTextEquals("Encorde can't show your songs without this permission.")
        composeRule.onNodeWithTag("permission_primary_button")
            .assertTextEquals("Try again")
            .assertIsDisplayed()
    }

    @Test
    fun permanentlyDenied_showsOpenSettingsButton() {
        val controller = PermissionFlowController(initialGranted = false)
        var openSettingsCalls = 0

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.LIGHT) {
                PermissionFlowHost(
                    controller = controller,
                    hasAudioPermission = controller.hasPermission,
                    isScanning = false,
                    discoveredSongCount = 0,
                    onRequestPermission = {
                        // Simulate denial with shouldShowRequestPermissionRationale == false
                        controller.onPermissionResult(granted = false, shouldShowRationale = false)
                    },
                    onOpenSettings = {
                        openSettingsCalls++
                    }
                ) {
                    Text("Library Home Content", modifier = Modifier.testTag("library_content_ready"))
                }
            }
        }

        composeRule.onNodeWithTag("permission_primary_button").performClick()

        assertEquals(PermissionScreenPhase.PERMANENTLY_DENIED, controller.phase)
        composeRule.onNodeWithTag("permission_body")
            .assertTextEquals("Encorde can't show your songs without this permission.")
        composeRule.onNodeWithTag("permission_primary_button")
            .assertTextEquals("Open settings")
            .performClick()

        assertEquals(1, openSettingsCalls)
    }

    @Test
    fun grantingFromSettings_continuesToScanningAndTransitionsToLibrary() {
        val controller = PermissionFlowController(initialGranted = false)
        var hasPermission by mutableStateOf(false)
        var isScanning by mutableStateOf(false)
        var discoveredSongs by mutableIntStateOf(0)

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                PermissionFlowHost(
                    controller = controller,
                    hasAudioPermission = hasPermission,
                    isScanning = isScanning,
                    discoveredSongCount = discoveredSongs,
                    onRequestPermission = {
                        controller.onPermissionResult(granted = false, shouldShowRationale = false)
                    },
                    onOpenSettings = {}
                ) {
                    Text("Library Home Content", modifier = Modifier.testTag("library_content_ready"))
                }
            }
        }

        // First trigger permanent denial so user goes to Settings
        composeRule.onNodeWithTag("permission_primary_button").performClick()
        composeRule.onNodeWithText("Open settings").assertIsDisplayed()

        // User grants permission in system Settings and returns to app (ON_RESUME)
        composeRule.runOnIdle {
            isScanning = true
            discoveredSongs = 18
            hasPermission = true
            controller.onResumePermissionCheck(granted = true)
        }
        composeRule.waitForIdle()

        assertEquals(PermissionScreenPhase.SCANNING, controller.phase)
        assertTrue(controller.isScreenActive)
        composeRule.onNodeWithTag("permission_scanning_ribbon").assertIsDisplayed()
        composeRule.onNodeWithTag("permission_scanning_text")
            .assertTextContains("Finding your music… 18 songs", substring = true)

        // Live counter updates as more songs are discovered
        composeRule.runOnIdle {
            discoveredSongs = 64
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permission_scanning_text")
            .assertTextContains("Finding your music… 64 songs", substring = true)

        // When scanning finishes, 400ms transition completes into Library
        composeRule.runOnIdle {
            isScanning = false
        }
        composeRule.mainClock.advanceTimeBy(500L)
        composeRule.waitForIdle()

        assertFalse(controller.isScreenActive)
        composeRule.onNodeWithTag("first_launch_permission_screen").assertDoesNotExist()
        composeRule.onNodeWithTag("library_content_ready").assertIsDisplayed()
    }

    @Test
    fun revokingPermissionLater_showsPermissionScreenInsteadOfEmptyLibrary() {
        val controller = PermissionFlowController(initialGranted = true)
        var hasPermission by mutableStateOf(true)

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                PermissionFlowHost(
                    controller = controller,
                    hasAudioPermission = hasPermission,
                    isScanning = false,
                    discoveredSongCount = 0,
                    onRequestPermission = {},
                    onOpenSettings = {}
                ) {
                    Text("Library Home Content", modifier = Modifier.testTag("library_content_ready"))
                }
            }
        }

        composeRule.onNodeWithTag("library_content_ready").assertIsDisplayed()

        // Permission revoked in system Settings
        composeRule.runOnIdle {
            hasPermission = false
            controller.onResumePermissionCheck(granted = false)
        }
        composeRule.waitForIdle()

        assertTrue(controller.isScreenActive)
        assertEquals(PermissionScreenPhase.PROMPT, controller.phase)
        composeRule.onNodeWithTag("first_launch_permission_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("permission_primary_button")
            .assertTextEquals("Allow access to music")
    }
}
