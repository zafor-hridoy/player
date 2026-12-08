package com.example.playback

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PreferencesRepository
import com.example.ui.screens.EqualizerSheetContent
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.PulseWaveTheme
import kotlinx.coroutines.flow.first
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class EqualizerStateTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeEffectsBackend(
        private val virtSupported: Boolean = true,
        private val loudnessThrows: Boolean = false
    ) : AudioEffectsFactory {
        var equalizerCreatedCount = 0
        var equalizerReleasedCount = 0
        var bassBoostCreatedCount = 0
        var virtualizerCreatedCount = 0
        var loudnessCreatedCount = 0
        var lastAppliedBandLevels = IntArray(5)
        var lastBassStrength = 0
        var lastLoudnessGain = 0

        val devicePresets = linkedMapOf(
            "Classical" to listOf(300, 150, -50, 200, 350),
            "Heavy Metal" to listOf(450, 120, -180, 240, 420)
        )

        override fun createEqualizer(sessionId: Int): EqualizerEffectHandle {
            equalizerCreatedCount++
            return object : EqualizerEffectHandle {
                override var enabled: Boolean = false
                override val numberOfBands: Int = 5
                override val minLevelMb: Int = -1500
                override val maxLevelMb: Int = 1500
                override val centerFrequenciesHz: List<Int> = listOf(60, 230, 910, 3600, 14000)
                override val presetNames: List<String> = devicePresets.keys.toList()

                override fun readPresetLevelsMb(presetIndex: Int): List<Int> =
                    devicePresets.values.toList()[presetIndex]

                override fun setBandLevel(bandIndex: Int, levelMb: Int) {
                    lastAppliedBandLevels[bandIndex] = levelMb
                }

                override fun release() {
                    equalizerReleasedCount++
                }
            }
        }

        override fun createBassBoost(sessionId: Int): StrengthEffectHandle {
            bassBoostCreatedCount++
            return object : StrengthEffectHandle {
                override var enabled: Boolean = false
                override val strengthSupported: Boolean = true
                override fun setStrength(strength: Int) {
                    lastBassStrength = strength
                }
                override fun release() {}
            }
        }

        override fun createVirtualizer(sessionId: Int): StrengthEffectHandle {
            virtualizerCreatedCount++
            return object : StrengthEffectHandle {
                override var enabled: Boolean = false
                override val strengthSupported: Boolean = virtSupported
                override fun setStrength(strength: Int) {}
                override fun release() {}
            }
        }

        override fun createLoudnessEnhancer(sessionId: Int): LoudnessEffectHandle? {
            if (loudnessThrows) {
                throw UnsupportedOperationException("LoudnessEnhancer unavailable")
            }
            loudnessCreatedCount++
            return object : LoudnessEffectHandle {
                override var enabled: Boolean = false
                override fun setTargetGainMb(gainMb: Int) {
                    lastLoudnessGain = gainMb
                }
                override fun release() {}
            }
        }
    }

    @Before
    fun setUp() {
        AudioEffectManager.resetForTesting()
    }

    @After
    fun tearDown() {
        AudioEffectManager.resetForTesting()
    }

    @Test
    fun defaultState_isOffFlatAndAllZeroEffects() {
        val state = AudioEffectManager.state.value
        assertFalse(state.isEnabled)
        assertEquals("Flat", state.activePresetName)
        assertTrue(state.bandLevelsMb.all { it == 0 })
        assertEquals(0, state.bassBoostStrength)
        assertEquals(0, state.virtualizerStrength)
        assertEquals(0, state.loudnessGainMb)
    }

    @Test
    fun presetChange_setsEveryBandToPresetLevels_andSessionEffectsAttachOnlyWhenOn() {
        val backend = FakeEffectsBackend()
        AudioEffectManager.resetForTesting(backend)
        AudioEffectManager.attachToSession(42)

        // While Off, effects are probed & released (none stay attached)
        assertEquals(1, backend.equalizerReleasedCount)
        assertFalse(AudioEffectManager.state.value.isEnabled)

        AudioEffectManager.setEnabled(true)
        AudioEffectManager.applyBuiltInPreset("Heavy Metal")

        val updated = AudioEffectManager.state.value
        assertTrue(updated.isEnabled)
        assertEquals("Heavy Metal", updated.activePresetName)
        assertEquals(listOf(450, 120, -180, 240, 420), updated.bandLevelsMb)
        assertEquals(listOf(450, 120, -180, 240, 420), backend.lastAppliedBandLevels.toList())
    }

    @Test
    fun draggingBand_switchesPresetToCustom() {
        val backend = FakeEffectsBackend()
        AudioEffectManager.resetForTesting(backend)
        AudioEffectManager.attachToSession(77)
        AudioEffectManager.setEnabled(true)
        AudioEffectManager.applyBuiltInPreset("Classical")
        assertEquals("Classical", AudioEffectManager.state.value.activePresetName)

        AudioEffectManager.setBandLevel(2, 275)

        val state = AudioEffectManager.state.value
        assertEquals("Custom", state.activePresetName)
        assertEquals(275, state.bandLevelsMb[2])
    }

    @Test
    fun settingsPersistAndRestore_acrossManagerReset() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsRepo = PreferencesRepository(context)
        prefsRepo.ensureCleanDspMigration()

        val customBands = listOf(120, -80, 240, 90, -150)
        prefsRepo.saveEqState(
            enabled = true,
            presetName = "Custom",
            bandLevels = customBands,
            bassBoost = 640,
            virtualizer = 320,
            loudnessGainMb = 450
        )

        val loaded = prefsRepo.preferencesFlow.first()
        AudioEffectManager.resetForTesting(FakeEffectsBackend())
        val parsedBands = loaded.bandLevelsCsv.split(",").mapNotNull { it.trim().toIntOrNull() }
        AudioEffectManager.restoreSavedSettings(
            enabled = loaded.eqEnabled,
            presetName = loaded.activePresetName,
            bandLevels = parsedBands,
            bassBoostValue = loaded.bassBoostStrength,
            virtualizerValue = loaded.virtualizerStrength,
            loudnessGainValue = loaded.loudnessGainMb
        )

        val restored = AudioEffectManager.state.value
        assertTrue(restored.isEnabled)
        assertEquals("Custom", restored.activePresetName)
        assertEquals(customBands, restored.bandLevelsMb)
        assertEquals(640, restored.bassBoostStrength)
        assertEquals(320, restored.virtualizerStrength)
        assertEquals(450, restored.loudnessGainMb)
    }

    @Test
    fun unsupportedEffect_doesNotCrash_andControlIsHidden() {
        val backend = FakeEffectsBackend(virtSupported = false, loudnessThrows = true)
        AudioEffectManager.resetForTesting(backend)
        AudioEffectManager.attachToSession(101)
        AudioEffectManager.setEnabled(true)

        val state = AudioEffectManager.state.value
        assertTrue(state.eqSupported)
        assertTrue(state.bassBoostSupported)
        assertFalse(state.virtualizerSupported)
        assertFalse(state.loudnessSupported)

        composeRule.setContent {
            PulseWaveTheme(themeMode = AppThemeMode.DARK) {
                EqualizerSheetContent(
                    eqState = state,
                    onToggleEnabled = {},
                    onResetClean = {},
                    onBandLevelChange = { _, _ -> },
                    onSelectBuiltInPreset = {},
                    onBassBoostChange = {},
                    onVirtualizerChange = {},
                    onLoudnessChange = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Equalizer").assertIsDisplayed()
        composeRule.onNodeWithTag("bass_boost_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("virtualizer_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("loudness_slider").assertDoesNotExist()
    }
}
