package com.example.data.local

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.media.MessagingAudioFilter
import com.example.downloader.DownloadEngineChoice
import com.example.ui.theme.AppThemeMode
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "pulsewave_prefs")

enum class PlayerAnimationStyle(val label: String) {
    LIQUID_WAVE("Liquid Wave"),
    NEON_HALO("Neon Halo"),
    SPECTRUM_PULSE("Spectrum Bars"),
    OFF("Off")
}

enum class BeatVisualsMode(val label: String) {
    OFF("Off"),
    SUBTLE("Subtle"),
    FULL("Full")
}

enum class SortField(val label: String) {
    TITLE("Title"),
    ARTIST("Artist"),
    ALBUM("Album"),
    DATE_ADDED("Date added"),
    DURATION("Duration")
}

enum class SortDirection(val label: String) {
    ASC("Ascending"),
    DESC("Descending")
}

enum class SortTabKey {
    SONGS,
    PLAYLISTS,
    ALBUMS,
    FOLDERS
}

@Immutable
data class TabSortOrder(
    val field: SortField = SortField.DATE_ADDED,
    val direction: SortDirection = SortDirection.DESC
)

@Immutable
data class SavedPlaybackSession(
    val queueUris: ImmutableList<String> = persistentListOf(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0L,
    val sourceLabel: String = "Songs",
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = 0
) {
    constructor(
        queueUris: List<String>,
        currentIndex: Int = 0,
        positionMs: Long = 0L,
        sourceLabel: String = "Songs",
        shuffleEnabled: Boolean = false,
        repeatMode: Int = 0
    ) : this(
        queueUris = queueUris.toImmutableList(),
        currentIndex = currentIndex,
        positionMs = positionMs,
        sourceLabel = sourceLabel,
        shuffleEnabled = shuffleEnabled,
        repeatMode = repeatMode
    )
}

@Immutable
data class PlayerPreferences(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val animationStyle: PlayerAnimationStyle = PlayerAnimationStyle.LIQUID_WAVE,
    val beatVisualsMode: BeatVisualsMode = BeatVisualsMode.FULL,
    val eqEnabled: Boolean = false,
    val activePresetName: String = "Flat",
    val bandLevelsCsv: String = "",
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val loudnessGainMb: Int = 0,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = 0,
    val hasPromptedPostNotifications: Boolean = false,
    val crossfadeSeconds: Int = 0, // Off(0), 2, 4, 6, 8
    val evenOutVolume: Boolean = false,
    val hideShortAudio: Boolean = true,
    val hideMessagingAudio: Boolean = true,
    val showDuplicatesOnce: Boolean = true,
    val excludedFolders: ImmutableSet<String> = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET.toImmutableSet(),
    val songsSort: TabSortOrder = TabSortOrder(SortField.DATE_ADDED, SortDirection.DESC),
    val playlistsSort: TabSortOrder = TabSortOrder(SortField.DATE_ADDED, SortDirection.DESC),
    val albumsSort: TabSortOrder = TabSortOrder(SortField.ALBUM, SortDirection.ASC),
    val foldersSort: TabSortOrder = TabSortOrder(SortField.TITLE, SortDirection.ASC),
    val recentSearches: ImmutableList<String> = persistentListOf(),
    val savedSession: SavedPlaybackSession = SavedPlaybackSession(),
    val downloadEngineChoice: DownloadEngineChoice = DownloadEngineChoice.BUILT_IN,
    val autoUpdateEngine: Boolean = true,
    val ytDlpVersion: String = "",
    val ytDlpUpdateTimeMs: Long = 0L,
    val speedOptimizations: Boolean = true
) {
    constructor(
        themeMode: AppThemeMode = AppThemeMode.DARK,
        animationStyle: PlayerAnimationStyle = PlayerAnimationStyle.LIQUID_WAVE,
        beatVisualsMode: BeatVisualsMode = BeatVisualsMode.FULL,
        eqEnabled: Boolean = false,
        activePresetName: String = "Flat",
        bandLevelsCsv: String = "",
        bassBoostStrength: Int = 0,
        virtualizerStrength: Int = 0,
        loudnessGainMb: Int = 0,
        shuffleEnabled: Boolean = false,
        repeatMode: Int = 0,
        hasPromptedPostNotifications: Boolean = false,
        crossfadeSeconds: Int = 0,
        evenOutVolume: Boolean = false,
        hideShortAudio: Boolean = true,
        hideMessagingAudio: Boolean = true,
        showDuplicatesOnce: Boolean = true,
        excludedFolders: Set<String>,
        songsSort: TabSortOrder = TabSortOrder(SortField.DATE_ADDED, SortDirection.DESC),
        playlistsSort: TabSortOrder = TabSortOrder(SortField.DATE_ADDED, SortDirection.DESC),
        albumsSort: TabSortOrder = TabSortOrder(SortField.ALBUM, SortDirection.ASC),
        foldersSort: TabSortOrder = TabSortOrder(SortField.TITLE, SortDirection.ASC),
        recentSearches: List<String> = emptyList(),
        savedSession: SavedPlaybackSession = SavedPlaybackSession(),
        downloadEngineChoice: DownloadEngineChoice = DownloadEngineChoice.BUILT_IN,
        autoUpdateEngine: Boolean = true,
        ytDlpVersion: String = "",
        ytDlpUpdateTimeMs: Long = 0L,
        speedOptimizations: Boolean = true
    ) : this(
        themeMode = themeMode,
        animationStyle = animationStyle,
        beatVisualsMode = beatVisualsMode,
        eqEnabled = eqEnabled,
        activePresetName = activePresetName,
        bandLevelsCsv = bandLevelsCsv,
        bassBoostStrength = bassBoostStrength,
        virtualizerStrength = virtualizerStrength,
        loudnessGainMb = loudnessGainMb,
        shuffleEnabled = shuffleEnabled,
        repeatMode = repeatMode,
        hasPromptedPostNotifications = hasPromptedPostNotifications,
        crossfadeSeconds = crossfadeSeconds,
        evenOutVolume = evenOutVolume,
        hideShortAudio = hideShortAudio,
        hideMessagingAudio = hideMessagingAudio,
        showDuplicatesOnce = showDuplicatesOnce,
        excludedFolders = excludedFolders.toImmutableSet(),
        songsSort = songsSort,
        playlistsSort = playlistsSort,
        albumsSort = albumsSort,
        foldersSort = foldersSort,
        recentSearches = recentSearches.toImmutableList(),
        savedSession = savedSession,
        downloadEngineChoice = downloadEngineChoice,
        autoUpdateEngine = autoUpdateEngine,
        ytDlpVersion = ytDlpVersion,
        ytDlpUpdateTimeMs = ytDlpUpdateTimeMs,
        speedOptimizations = speedOptimizations
    )

    fun sortForTab(tab: SortTabKey): TabSortOrder = when (tab) {
        SortTabKey.SONGS -> songsSort
        SortTabKey.PLAYLISTS -> playlistsSort
        SortTabKey.ALBUMS -> albumsSort
        SortTabKey.FOLDERS -> foldersSort
    }
}

@Stable
class PreferencesRepository(context: Context) {

    private val appContext: Context = context.applicationContext ?: context

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ANIMATION_STYLE = stringPreferencesKey("animation_style")
        val BEAT_VISUALS_MODE = stringPreferencesKey("beat_visuals_mode")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val ACTIVE_PRESET = stringPreferencesKey("active_preset")
        val BAND_LEVELS = stringPreferencesKey("band_levels")
        val BASS_BOOST = intPreferencesKey("bass_boost")
        val VIRTUALIZER = intPreferencesKey("virtualizer")
        val LOUDNESS_GAIN = intPreferencesKey("loudness_gain")
        val SHUFFLE = booleanPreferencesKey("shuffle")
        val REPEAT_MODE = intPreferencesKey("repeat_mode")
        val DSP_CLEAN_V4 = booleanPreferencesKey("dsp_clean_v4")
        val LAST_QUEUE_URIS = stringPreferencesKey("last_queue_uris")
        val LAST_INDEX = intPreferencesKey("last_index")
        val LAST_POSITION_MS = longPreferencesKey("last_position_ms")
        val LAST_SOURCE_LABEL = stringPreferencesKey("last_source_label")
        val LAST_SHUFFLE = booleanPreferencesKey("last_shuffle")
        val LAST_REPEAT_MODE = intPreferencesKey("last_repeat_mode")
        val NOTIF_PERMISSION_PROMPTED = booleanPreferencesKey("notif_permission_prompted")

        val CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        val EVEN_OUT_VOLUME = booleanPreferencesKey("even_out_volume")
        val HIDE_SHORT_AUDIO = booleanPreferencesKey("hide_short_audio")
        val HIDE_MESSAGING_AUDIO = booleanPreferencesKey("hide_messaging_audio")
        val SHOW_DUPLICATES_ONCE = booleanPreferencesKey("show_duplicates_once")
        val EXCLUDED_FOLDERS = stringSetPreferencesKey("excluded_folders")

        val SONGS_SORT_FIELD = stringPreferencesKey("songs_sort_field")
        val SONGS_SORT_DIR = stringPreferencesKey("songs_sort_dir")
        val PLAYLISTS_SORT_FIELD = stringPreferencesKey("playlists_sort_field")
        val PLAYLISTS_SORT_DIR = stringPreferencesKey("playlists_sort_dir")
        val ALBUMS_SORT_FIELD = stringPreferencesKey("albums_sort_field")
        val ALBUMS_SORT_DIR = stringPreferencesKey("albums_sort_dir")
        val FOLDERS_SORT_FIELD = stringPreferencesKey("folders_sort_field")
        val FOLDERS_SORT_DIR = stringPreferencesKey("folders_sort_dir")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches")

        val DOWNLOAD_ENGINE_CHOICE = stringPreferencesKey("download_engine_choice")
        val AUTO_UPDATE_ENGINE = booleanPreferencesKey("auto_update_engine")
        val YTDLP_VERSION = stringPreferencesKey("ytdlp_version")
        val YTDLP_UPDATE_TIME = longPreferencesKey("ytdlp_update_time")
        val SPEED_OPTIMIZATIONS = booleanPreferencesKey("speed_optimizations")
        val POST_MIGRATION_V10_SCAN_COMPLETED = booleanPreferencesKey("post_migration_v10_scan_completed")
        val LIBRARY_STORAGE_VOLUMES = stringSetPreferencesKey("library_storage_volumes")
    }

    val preferencesFlow: Flow<PlayerPreferences> = appContext.dataStore.data.map { prefs ->
        val themeName = prefs[Keys.THEME_MODE] ?: AppThemeMode.DARK.name
        val theme = runCatching { AppThemeMode.valueOf(themeName) }.getOrDefault(AppThemeMode.DARK)
        val animName = prefs[Keys.ANIMATION_STYLE] ?: PlayerAnimationStyle.LIQUID_WAVE.name
        val animStyle = runCatching { PlayerAnimationStyle.valueOf(animName) }
            .getOrDefault(PlayerAnimationStyle.LIQUID_WAVE)
        val beatVisualsName = prefs[Keys.BEAT_VISUALS_MODE] ?: BeatVisualsMode.FULL.name
        val beatVisualsMode = runCatching { BeatVisualsMode.valueOf(beatVisualsName) }
            .getOrDefault(BeatVisualsMode.FULL)
        val isCleanV4 = prefs[Keys.DSP_CLEAN_V4] == true
        val rawQueue = prefs[Keys.LAST_QUEUE_URIS].orEmpty()
        val queueUris = if (rawQueue.isBlank()) {
            emptyList()
        } else {
            rawQueue.split("\n")
                .filter { it.isNotBlank() }
                .map { com.example.data.model.canonicalTrackUri(it) }
        }

        val shuffle = prefs[Keys.SHUFFLE] ?: false
        val repeatMode = prefs[Keys.REPEAT_MODE] ?: 0
        val crossfade = (prefs[Keys.CROSSFADE_SECONDS] ?: 0).let {
            if (it in listOf(0, 2, 4, 6, 8)) it else 0
        }

        PlayerPreferences(
            themeMode = theme,
            animationStyle = animStyle,
            beatVisualsMode = beatVisualsMode,
            eqEnabled = if (isCleanV4) (prefs[Keys.EQ_ENABLED] ?: false) else false,
            activePresetName = if (isCleanV4) (prefs[Keys.ACTIVE_PRESET] ?: "Flat") else "Flat",
            bandLevelsCsv = if (isCleanV4) (prefs[Keys.BAND_LEVELS] ?: "") else "",
            bassBoostStrength = if (isCleanV4) (prefs[Keys.BASS_BOOST] ?: 0) else 0,
            virtualizerStrength = if (isCleanV4) (prefs[Keys.VIRTUALIZER] ?: 0) else 0,
            loudnessGainMb = if (isCleanV4) (prefs[Keys.LOUDNESS_GAIN] ?: 0).coerceIn(0, 600) else 0,
            shuffleEnabled = shuffle,
            repeatMode = repeatMode,
            hasPromptedPostNotifications = prefs[Keys.NOTIF_PERMISSION_PROMPTED] ?: false,
            crossfadeSeconds = crossfade,
            evenOutVolume = prefs[Keys.EVEN_OUT_VOLUME] ?: false,
            hideShortAudio = prefs[Keys.HIDE_SHORT_AUDIO] ?: true,
            hideMessagingAudio = prefs[Keys.HIDE_MESSAGING_AUDIO] ?: true,
            showDuplicatesOnce = prefs[Keys.SHOW_DUPLICATES_ONCE] ?: true,
            excludedFolders = prefs[Keys.EXCLUDED_FOLDERS] ?: MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET,
            songsSort = parseSort(prefs[Keys.SONGS_SORT_FIELD], prefs[Keys.SONGS_SORT_DIR], SortField.DATE_ADDED, SortDirection.DESC),
            playlistsSort = parseSort(prefs[Keys.PLAYLISTS_SORT_FIELD], prefs[Keys.PLAYLISTS_SORT_DIR], SortField.DATE_ADDED, SortDirection.DESC),
            albumsSort = parseSort(prefs[Keys.ALBUMS_SORT_FIELD], prefs[Keys.ALBUMS_SORT_DIR], SortField.ALBUM, SortDirection.ASC),
            foldersSort = parseSort(prefs[Keys.FOLDERS_SORT_FIELD], prefs[Keys.FOLDERS_SORT_DIR], SortField.TITLE, SortDirection.ASC),
            recentSearches = prefs[Keys.RECENT_SEARCHES]
                .orEmpty()
                .split("\u001F")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(8),
            savedSession = SavedPlaybackSession(
                queueUris = queueUris,
                currentIndex = prefs[Keys.LAST_INDEX] ?: 0,
                positionMs = prefs[Keys.LAST_POSITION_MS] ?: 0L,
                sourceLabel = prefs[Keys.LAST_SOURCE_LABEL] ?: "Songs",
                shuffleEnabled = prefs[Keys.LAST_SHUFFLE] ?: shuffle,
                repeatMode = prefs[Keys.LAST_REPEAT_MODE] ?: repeatMode
            ),
            downloadEngineChoice = prefs[Keys.DOWNLOAD_ENGINE_CHOICE]
                ?.let { runCatching { DownloadEngineChoice.valueOf(it) }.getOrNull() }
                ?: DownloadEngineChoice.BUILT_IN,
            autoUpdateEngine = prefs[Keys.AUTO_UPDATE_ENGINE] ?: true,
            ytDlpVersion = prefs[Keys.YTDLP_VERSION].orEmpty(),
            ytDlpUpdateTimeMs = prefs[Keys.YTDLP_UPDATE_TIME] ?: 0L,
            speedOptimizations = prefs[Keys.SPEED_OPTIMIZATIONS] ?: true
        )
    }

    private fun parseSort(
        rawField: String?,
        rawDir: String?,
        defaultField: SortField,
        defaultDir: SortDirection
    ): TabSortOrder {
        val field = rawField?.let { runCatching { SortField.valueOf(it) }.getOrNull() } ?: defaultField
        val dir = rawDir?.let { runCatching { SortDirection.valueOf(it) }.getOrNull() } ?: defaultDir
        return TabSortOrder(field, dir)
    }

    suspend fun ensureCleanDspMigration() {
        appContext.dataStore.edit { prefs ->
            if (prefs[Keys.DSP_CLEAN_V4] != true) {
                prefs[Keys.DSP_CLEAN_V4] = true
                prefs[Keys.EQ_ENABLED] = false
                prefs[Keys.ACTIVE_PRESET] = "Flat"
                prefs[Keys.BAND_LEVELS] = ""
                prefs[Keys.BASS_BOOST] = 0
                prefs[Keys.VIRTUALIZER] = 0
                prefs[Keys.LOUDNESS_GAIN] = 0
            }
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        appContext.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAnimationStyle(style: PlayerAnimationStyle) {
        appContext.dataStore.edit { it[Keys.ANIMATION_STYLE] = style.name }
    }

    suspend fun setBeatVisualsMode(mode: BeatVisualsMode) {
        appContext.dataStore.edit { it[Keys.BEAT_VISUALS_MODE] = mode.name }
    }

    suspend fun saveEqState(
        enabled: Boolean,
        presetName: String,
        bandLevels: List<Int>,
        bassBoost: Int,
        virtualizer: Int,
        loudnessGainMb: Int = 0
    ) {
        appContext.dataStore.edit {
            it[Keys.DSP_CLEAN_V4] = true
            it[Keys.EQ_ENABLED] = enabled
            it[Keys.ACTIVE_PRESET] = presetName
            it[Keys.BAND_LEVELS] = bandLevels.joinToString(",")
            it[Keys.BASS_BOOST] = bassBoost.coerceIn(0, 1000)
            it[Keys.VIRTUALIZER] = virtualizer.coerceIn(0, 1000)
            it[Keys.LOUDNESS_GAIN] = loudnessGainMb.coerceIn(0, 600)
        }
    }

    suspend fun setShuffleAndRepeat(shuffle: Boolean, repeatMode: Int) {
        appContext.dataStore.edit {
            it[Keys.SHUFFLE] = shuffle
            it[Keys.REPEAT_MODE] = repeatMode
            it[Keys.LAST_SHUFFLE] = shuffle
            it[Keys.LAST_REPEAT_MODE] = repeatMode
        }
    }

    suspend fun savePlaybackSession(
        queueUris: List<String>,
        currentIndex: Int,
        positionMs: Long,
        sourceLabel: String,
        shuffleEnabled: Boolean,
        repeatMode: Int
    ) {
        val trimmed = queueUris
            .map { com.example.data.model.canonicalTrackUri(it) }
            .take(250)
        val safeIdx = currentIndex.coerceIn(0, (trimmed.size - 1).coerceAtLeast(0))
        appContext.dataStore.edit {
            it[Keys.LAST_QUEUE_URIS] = trimmed.joinToString("\n")
            it[Keys.LAST_INDEX] = safeIdx
            it[Keys.LAST_POSITION_MS] = positionMs.coerceAtLeast(0L)
            it[Keys.LAST_SOURCE_LABEL] = sourceLabel.ifBlank { "Songs" }
            it[Keys.LAST_SHUFFLE] = shuffleEnabled
            it[Keys.LAST_REPEAT_MODE] = repeatMode
            it[Keys.SHUFFLE] = shuffleEnabled
            it[Keys.REPEAT_MODE] = repeatMode
        }
    }

    suspend fun clearPlaybackSession() {
        appContext.dataStore.edit {
            it.remove(Keys.LAST_QUEUE_URIS)
            it.remove(Keys.LAST_INDEX)
            it.remove(Keys.LAST_POSITION_MS)
            it.remove(Keys.LAST_SOURCE_LABEL)
            it.remove(Keys.LAST_SHUFFLE)
            it.remove(Keys.LAST_REPEAT_MODE)
        }
    }

    suspend fun removeUrisFromSavedSession(removedUris: Set<String>) {
        if (removedUris.isEmpty()) return
        val expanded = com.example.data.model.expandContentUriVariants(removedUris).toHashSet()
        appContext.dataStore.edit { prefs ->
            val raw = prefs[Keys.LAST_QUEUE_URIS].orEmpty()
            if (raw.isBlank()) return@edit
            val current = raw.split("\n").filter { it.isNotBlank() }
            val remaining = current
                .filterNot {
                    it in expanded || com.example.data.model.canonicalTrackUri(it) in expanded
                }
                .map { com.example.data.model.canonicalTrackUri(it) }
            if (remaining.isEmpty()) {
                prefs.remove(Keys.LAST_QUEUE_URIS)
                prefs.remove(Keys.LAST_INDEX)
                prefs.remove(Keys.LAST_POSITION_MS)
                prefs.remove(Keys.LAST_SOURCE_LABEL)
            } else {
                prefs[Keys.LAST_QUEUE_URIS] = remaining.joinToString("\n")
                val oldIdx = prefs[Keys.LAST_INDEX] ?: 0
                prefs[Keys.LAST_INDEX] = oldIdx.coerceIn(0, remaining.lastIndex)
            }
        }
    }

    suspend fun addRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        appContext.dataStore.edit { prefs ->
            val existing = prefs[Keys.RECENT_SEARCHES]
                .orEmpty()
                .split("\u001F")
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(clean, ignoreCase = true) }
            val updated = (listOf(clean) + existing).take(8)
            prefs[Keys.RECENT_SEARCHES] = updated.joinToString("\u001F")
        }
    }

    suspend fun removeRecentSearch(query: String) {
        appContext.dataStore.edit { prefs ->
            val existing = prefs[Keys.RECENT_SEARCHES]
                .orEmpty()
                .split("\u001F")
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(query.trim(), ignoreCase = true) }
            if (existing.isEmpty()) {
                prefs.remove(Keys.RECENT_SEARCHES)
            } else {
                prefs[Keys.RECENT_SEARCHES] = existing.joinToString("\u001F")
            }
        }
    }

    suspend fun clearRecentSearches() {
        appContext.dataStore.edit { it.remove(Keys.RECENT_SEARCHES) }
    }

    suspend fun markPostNotificationsPrompted() {
        appContext.dataStore.edit {
            it[Keys.NOTIF_PERMISSION_PROMPTED] = true
        }
    }

    suspend fun setCrossfadeSeconds(seconds: Int) {
        val safe = if (seconds in listOf(0, 2, 4, 6, 8)) seconds else 0
        appContext.dataStore.edit { it[Keys.CROSSFADE_SECONDS] = safe }
    }

    suspend fun setEvenOutVolume(enabled: Boolean) {
        appContext.dataStore.edit { it[Keys.EVEN_OUT_VOLUME] = enabled }
    }

    suspend fun setHideShortAudio(enabled: Boolean) {
        appContext.dataStore.edit { it[Keys.HIDE_SHORT_AUDIO] = enabled }
    }

    suspend fun setHideMessagingAudio(enabled: Boolean) {
        appContext.dataStore.edit { it[Keys.HIDE_MESSAGING_AUDIO] = enabled }
    }

    suspend fun setShowDuplicatesOnce(enabled: Boolean) {
        appContext.dataStore.edit { it[Keys.SHOW_DUPLICATES_ONCE] = enabled }
    }

    suspend fun setExcludedFolders(folders: Set<String>) {
        val cleaned = folders.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        appContext.dataStore.edit { it[Keys.EXCLUDED_FOLDERS] = cleaned }
    }

    suspend fun restoreDefaultExcludedFolders() {
        appContext.dataStore.edit { prefs ->
            val current = prefs[Keys.EXCLUDED_FOLDERS] ?: emptySet()
            val merged = (current + MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET)
            prefs[Keys.EXCLUDED_FOLDERS] = merged
        }
    }

    suspend fun setSortForTab(tab: SortTabKey, order: TabSortOrder) {
        appContext.dataStore.edit { prefs ->
            when (tab) {
                SortTabKey.SONGS -> {
                    prefs[Keys.SONGS_SORT_FIELD] = order.field.name
                    prefs[Keys.SONGS_SORT_DIR] = order.direction.name
                }
                SortTabKey.PLAYLISTS -> {
                    prefs[Keys.PLAYLISTS_SORT_FIELD] = order.field.name
                    prefs[Keys.PLAYLISTS_SORT_DIR] = order.direction.name
                }
                SortTabKey.ALBUMS -> {
                    prefs[Keys.ALBUMS_SORT_FIELD] = order.field.name
                    prefs[Keys.ALBUMS_SORT_DIR] = order.direction.name
                }
                SortTabKey.FOLDERS -> {
                    prefs[Keys.FOLDERS_SORT_FIELD] = order.field.name
                    prefs[Keys.FOLDERS_SORT_DIR] = order.direction.name
                }
            }
        }
    }

    suspend fun setDownloadEngineChoice(choice: DownloadEngineChoice) {
        appContext.dataStore.edit { it[Keys.DOWNLOAD_ENGINE_CHOICE] = choice.name }
    }

    suspend fun setAutoUpdateEngine(enabled: Boolean) {
        appContext.dataStore.edit { it[Keys.AUTO_UPDATE_ENGINE] = enabled }
    }

    suspend fun saveYtDlpUpdateInfo(version: String, updateTimeMs: Long) {
        val cleanVersion = version.trim()
        appContext.dataStore.edit {
            if (cleanVersion.isNotBlank() && !cleanVersion.equals("unknown", ignoreCase = true)) {
                it[Keys.YTDLP_VERSION] = cleanVersion
            }
            it[Keys.YTDLP_UPDATE_TIME] = updateTimeMs
        }
    }

    suspend fun getYtDlpUpdateTimeMs(): Long {
        return appContext.dataStore.data.map { it[Keys.YTDLP_UPDATE_TIME] ?: 0L }.first()
    }

    suspend fun getYtDlpVersion(): String {
        return appContext.dataStore.data.map { it[Keys.YTDLP_VERSION].orEmpty() }.first()
    }

    suspend fun getAutoUpdateEngineEnabled(): Boolean {
        return appContext.dataStore.data.map { it[Keys.AUTO_UPDATE_ENGINE] ?: true }.first()
    }

    suspend fun setSpeedOptimizations(enabled: Boolean) {
        appContext.dataStore.edit { it[Keys.SPEED_OPTIMIZATIONS] = enabled }
    }

    suspend fun getSpeedOptimizationsEnabled(): Boolean {
        return appContext.dataStore.data.map { it[Keys.SPEED_OPTIMIZATIONS] ?: true }.first()
    }

    suspend fun isPostMigrationV10ScanCompleted(): Boolean {
        return appContext.dataStore.data.map { it[Keys.POST_MIGRATION_V10_SCAN_COMPLETED] ?: false }.first()
    }

    suspend fun markPostMigrationV10ScanCompleted(completed: Boolean = true) {
        appContext.dataStore.edit { it[Keys.POST_MIGRATION_V10_SCAN_COMPLETED] = completed }
    }

    suspend fun getLibraryStorageVolumes(): Set<String> {
        return appContext.dataStore.data.map { it[Keys.LIBRARY_STORAGE_VOLUMES] ?: emptySet() }.first()
    }

    suspend fun recordLibraryStorageVolumes(volumeNames: Set<String>) {
        val cleaned = volumeNames.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        if (cleaned.isEmpty()) return
        appContext.dataStore.edit { prefs ->
            val current = prefs[Keys.LIBRARY_STORAGE_VOLUMES] ?: emptySet()
            prefs[Keys.LIBRARY_STORAGE_VOLUMES] = current + cleaned
        }
    }
}
