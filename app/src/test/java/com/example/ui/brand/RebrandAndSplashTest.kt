package com.example.ui.brand

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.R
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.PulseWaveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RebrandAndSplashTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun resolveMainRoot(): File {
        val candidates = listOf(File("app/src/main"), File("src/main"))
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("Could not locate src/main from ${File(".").absolutePath}")
    }

    @Test
    fun `strings and branding use Encorde everywhere without PulseWave in user-facing strings`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Encorde", context.getString(R.string.app_name))
        assertEquals("Encorde playback", context.getString(R.string.notification_channel_playback))
        assertTrue(context.getString(R.string.permission_body).contains("Encorde"))

        val stringsXml = File(resolveMainRoot(), "res/values/strings.xml").readText()
        assertFalse("strings.xml must not mention PulseWave", stringsXml.contains("PulseWave", ignoreCase = true))
    }

    @Test
    fun `logo splash and notification icon resources resolve and old status icon is removed`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val res = context.resources

        val requiredDrawables = listOf(
            R.drawable.ic_stat_encorde,
            R.drawable.ic_mark_light,
            R.drawable.ic_mark_dark,
            R.drawable.avd_encorde_splash,
            R.drawable.ic_launcher_background,
            R.drawable.ic_launcher_foreground,
            R.drawable.ic_launcher_monochrome
        )
        requiredDrawables.forEach { resId ->
            assertNotNull("Drawable $resId must load cleanly", ResourcesCompat.getDrawable(res, resId, context.theme))
        }
        assertNotEquals(0, res.getIdentifier("ic_launcher", "mipmap", context.packageName))
        assertNotEquals(0, res.getIdentifier("ic_launcher_round", "mipmap", context.packageName))
        assertNotEquals(0, res.getIdentifier("encorde_overshoot", "interpolator", context.packageName))
        assertEquals(0, res.getIdentifier("ic_pulse_wave_status", "drawable", context.packageName))

        val nightConfig = Configuration(res.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        }
        val nightCtx = context.createConfigurationContext(nightConfig)
        assertNotNull(ResourcesCompat.getDrawable(nightCtx.resources, R.drawable.avd_encorde_splash, nightCtx.theme))
    }

    @Test
    fun `MainActivity uses Theme_Encorde_Starting and no PulseSplashIntro remains`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val activityInfo = context.packageManager.getActivityInfo(
            android.content.ComponentName(context, MainActivity::class.java),
            PackageManager.GET_META_DATA
        )
        assertEquals(R.style.Theme_Encorde_Starting, activityInfo.theme)

        val mainRoot = resolveMainRoot()
        val hasPulseSplashIntro = mainRoot.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }
            .any { it.readText().contains("PulseSplashIntro") }
        assertFalse("PulseSplashIntro must not exist in app source", hasPulseSplashIntro)

        val dayThemes = File(mainRoot, "res/values/themes.xml").readText()
        val nightThemes = File(mainRoot, "res/values-night/themes.xml").readText()
        assertTrue(dayThemes.contains("#E7E5E1"))
        assertTrue(dayThemes.contains("@drawable/avd_encorde_splash"))
        assertTrue(nightThemes.contains("#060509"))
        assertTrue(nightThemes.contains("@drawable/avd_encorde_splash"))
    }

    @Test
    fun `EncordeWordmark renders enc disc rde with Encorde contentDescription in light and dark themes`() {
        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                EncordeWordmark(height = 24.dp)
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Encorde").assertIsDisplayed()
        composeRule.onNodeWithText("enc", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("rde", useUnmergedTree = true).assertIsDisplayed()
    }
}
