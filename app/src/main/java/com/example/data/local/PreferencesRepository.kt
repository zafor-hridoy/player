package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "pulsewave_prefs")

enum class PlayerAnimationStyle(val label: String) {
    LIQUID_WAVE("Liquid Wave"),
    NEON_HALO("Neon Halo"),
    SPECTRUM_PULSE("Spectrum Bars"),
    OFF("Off")
}

data class PlayerPreferences(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val animationStyle: PlayerAnimationStyle = PlayerAnimationStyle.LIQUID_WAVE,
    val eqEnabled: Boolean = false,
    val activePresetName: String = "Flat",
    val bandLevelsCsv: String = "",
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = 0
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ANIMATION_STYLE = stringPreferencesKey("animation_style")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val ACTIVE_PRESET = stringPreferencesKey("active_preset")
        val BAND_LEVELS = stringPreferencesKey("band_levels")
        val BASS_BOOST = intPreferencesKey("bass_boost")
        val VIRTUALIZER = intPreferencesKey("virtualizer")
        val SHUFFLE = booleanPreferencesKey("shuffle")
        val REPEAT_MODE = intPreferencesKey("repeat_mode")
        val DSP_CLEAN_V3 = booleanPreferencesKey("dsp_clean_v3")
    }

    val preferencesFlow: Flow<PlayerPreferences> = context.dataStore.data.map { prefs ->
        val themeName = prefs[Keys.THEME_MODE] ?: AppThemeMode.DARK.name
        val theme = runCatching { AppThemeMode.valueOf(themeName) }.getOrDefault(AppThemeMode.DARK)
        val animName = prefs[Keys.ANIMATION_STYLE] ?: PlayerAnimationStyle.LIQUID_WAVE.name
        val animStyle = runCatching { PlayerAnimationStyle.valueOf(animName) }
            .getOrDefault(PlayerAnimationStyle.LIQUID_WAVE)
        val isCleanV3 = prefs[Keys.DSP_CLEAN_V3] == true
        PlayerPreferences(
            themeMode = theme,
            animationStyle = animStyle,
            eqEnabled = if (isCleanV3) (prefs[Keys.EQ_ENABLED] ?: false) else false,
            activePresetName = if (isCleanV3) (prefs[Keys.ACTIVE_PRESET] ?: "Flat") else "Flat",
            bandLevelsCsv = if (isCleanV3) (prefs[Keys.BAND_LEVELS] ?: "") else "",
            bassBoostStrength = if (isCleanV3) (prefs[Keys.BASS_BOOST] ?: 0) else 0,
            virtualizerStrength = if (isCleanV3) (prefs[Keys.VIRTUALIZER] ?: 0) else 0,
            shuffleEnabled = prefs[Keys.SHUFFLE] ?: false,
            repeatMode = prefs[Keys.REPEAT_MODE] ?: 0
        )
    }

    suspend fun ensureCleanDspMigration() {
        context.dataStore.edit { prefs ->
            if (prefs[Keys.DSP_CLEAN_V3] != true) {
                prefs[Keys.DSP_CLEAN_V3] = true
                prefs[Keys.EQ_ENABLED] = false
                prefs[Keys.ACTIVE_PRESET] = "Flat"
                prefs[Keys.BAND_LEVELS] = ""
                prefs[Keys.BASS_BOOST] = 0
                prefs[Keys.VIRTUALIZER] = 0
            }
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAnimationStyle(style: PlayerAnimationStyle) {
        context.dataStore.edit { it[Keys.ANIMATION_STYLE] = style.name }
    }

    suspend fun saveEqState(
        enabled: Boolean,
        presetName: String,
        bandLevels: List<Int>,
        bassBoost: Int,
        virtualizer: Int
    ) {
        context.dataStore.edit {
            it[Keys.DSP_CLEAN_V3] = true
            it[Keys.EQ_ENABLED] = enabled
            it[Keys.ACTIVE_PRESET] = presetName
            it[Keys.BAND_LEVELS] = bandLevels.joinToString(",")
            it[Keys.BASS_BOOST] = bassBoost
            it[Keys.VIRTUALIZER] = virtualizer
        }
    }

    suspend fun setShuffleAndRepeat(shuffle: Boolean, repeatMode: Int) {
        context.dataStore.edit {
            it[Keys.SHUFFLE] = shuffle
            it[Keys.REPEAT_MODE] = repeatMode
        }
    }
}
