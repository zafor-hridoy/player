package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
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

data class SavedPlaybackSession(
    val queueUris: List<String> = emptyList(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0L,
    val sourceLabel: String = "Songs"
)

data class PlayerPreferences(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val animationStyle: PlayerAnimationStyle = PlayerAnimationStyle.LIQUID_WAVE,
    val eqEnabled: Boolean = false,
    val activePresetName: String = "Flat",
    val bandLevelsCsv: String = "",
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = 0,
    val savedSession: SavedPlaybackSession = SavedPlaybackSession()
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
        val DSP_CLEAN_V4 = booleanPreferencesKey("dsp_clean_v4")
        val LAST_QUEUE_URIS = stringPreferencesKey("last_queue_uris")
        val LAST_INDEX = intPreferencesKey("last_index")
        val LAST_POSITION_MS = longPreferencesKey("last_position_ms")
        val LAST_SOURCE_LABEL = stringPreferencesKey("last_source_label")
    }

    val preferencesFlow: Flow<PlayerPreferences> = context.dataStore.data.map { prefs ->
        val themeName = prefs[Keys.THEME_MODE] ?: AppThemeMode.DARK.name
        val theme = runCatching { AppThemeMode.valueOf(themeName) }.getOrDefault(AppThemeMode.DARK)
        val animName = prefs[Keys.ANIMATION_STYLE] ?: PlayerAnimationStyle.LIQUID_WAVE.name
        val animStyle = runCatching { PlayerAnimationStyle.valueOf(animName) }
            .getOrDefault(PlayerAnimationStyle.LIQUID_WAVE)
        val isCleanV4 = prefs[Keys.DSP_CLEAN_V4] == true
        val rawQueue = prefs[Keys.LAST_QUEUE_URIS].orEmpty()
        val queueUris = if (rawQueue.isBlank()) emptyList() else rawQueue.split("\n").filter { it.isNotBlank() }

        PlayerPreferences(
            themeMode = theme,
            animationStyle = animStyle,
            eqEnabled = if (isCleanV4) (prefs[Keys.EQ_ENABLED] ?: false) else false,
            activePresetName = if (isCleanV4) (prefs[Keys.ACTIVE_PRESET] ?: "Flat") else "Flat",
            bandLevelsCsv = if (isCleanV4) (prefs[Keys.BAND_LEVELS] ?: "") else "",
            bassBoostStrength = if (isCleanV4) (prefs[Keys.BASS_BOOST] ?: 0) else 0,
            virtualizerStrength = if (isCleanV4) (prefs[Keys.VIRTUALIZER] ?: 0) else 0,
            shuffleEnabled = prefs[Keys.SHUFFLE] ?: false,
            repeatMode = prefs[Keys.REPEAT_MODE] ?: 0,
            savedSession = SavedPlaybackSession(
                queueUris = queueUris,
                currentIndex = prefs[Keys.LAST_INDEX] ?: 0,
                positionMs = prefs[Keys.LAST_POSITION_MS] ?: 0L,
                sourceLabel = prefs[Keys.LAST_SOURCE_LABEL] ?: "Songs"
            )
        )
    }

    suspend fun ensureCleanDspMigration() {
        context.dataStore.edit { prefs ->
            if (prefs[Keys.DSP_CLEAN_V4] != true) {
                prefs[Keys.DSP_CLEAN_V4] = true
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
            it[Keys.DSP_CLEAN_V4] = true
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

    suspend fun savePlaybackSession(
        queueUris: List<String>,
        currentIndex: Int,
        positionMs: Long,
        sourceLabel: String
    ) {
        val trimmed = queueUris.take(250)
        val safeIdx = currentIndex.coerceIn(0, (trimmed.size - 1).coerceAtLeast(0))
        context.dataStore.edit {
            it[Keys.LAST_QUEUE_URIS] = trimmed.joinToString("\n")
            it[Keys.LAST_INDEX] = safeIdx
            it[Keys.LAST_POSITION_MS] = positionMs.coerceAtLeast(0L)
            it[Keys.LAST_SOURCE_LABEL] = sourceLabel.ifBlank { "Songs" }
        }
    }

    suspend fun clearPlaybackSession() {
        context.dataStore.edit {
            it.remove(Keys.LAST_QUEUE_URIS)
            it.remove(Keys.LAST_INDEX)
            it.remove(Keys.LAST_POSITION_MS)
            it.remove(Keys.LAST_SOURCE_LABEL)
        }
    }
}
