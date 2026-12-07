package com.example.playback

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

data class EqualizerUiState(
    val isBound: Boolean = false,
    val isEnabled: Boolean = false,
    val bandCount: Int = 5,
    val minLevelMb: Int = -1200,
    val maxLevelMb: Int = 1200,
    val bandFrequenciesHz: List<Int> = listOf(60, 230, 910, 3600, 14000),
    val bandLevelsMb: List<Int> = listOf(0, 0, 0, 0, 0),
    val activePresetName: String = "Flat",
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val hardwareNote: String? = null
)

private data class SavedFxSnapshot(
    val enabled: Boolean,
    val presetName: String,
    val bandLevelsMb: List<Int>,
    val bassBoostStrength: Int,
    val virtualizerStrength: Int
)

@Suppress("DEPRECATION")
object AudioEffectManager {

    val builtInPresets: Map<String, List<Int>> = linkedMapOf(
        "Flat" to listOf(0, 0, 0, 0, 0),
        "Pop" to listOf(-100, 220, 340, 180, -100),
        "Rock" to listOf(340, 180, -120, 240, 380),
        "Bass Boost" to listOf(480, 320, 60, 0, 60),
        "Vocal" to listOf(-180, -80, 300, 360, 140),
        "Jazz" to listOf(260, 140, -100, 200, 280),
        "Classical" to listOf(280, 160, -80, 220, 320)
    )

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var attachedSessionId: Int = 0
    private var lastSavedSnapshot: SavedFxSnapshot = SavedFxSnapshot(
        enabled = false,
        presetName = "Flat",
        bandLevelsMb = listOf(0, 0, 0, 0, 0),
        bassBoostStrength = 0,
        virtualizerStrength = 0
    )

    private val _state = MutableStateFlow(EqualizerUiState())
    val state: StateFlow<EqualizerUiState> = _state.asStateFlow()

    @Synchronized
    fun attachToSession(sessionId: Int) {
        if (sessionId <= 0) return
        if (sessionId != attachedSessionId) {
            releaseEffectsOnly()
            attachedSessionId = sessionId
        }
        _state.update { it.copy(isBound = true, hardwareNote = null) }
        applyAllToHardware()
    }

    @Synchronized
    fun restoreSavedSettings(
        enabled: Boolean,
        presetName: String,
        bandLevels: List<Int>,
        bassBoostValue: Int,
        virtualizerValue: Int
    ) {
        val current = _state.value
        val validPreset = presetName.ifBlank { "Flat" }
        val sanitizedBands = if (bandLevels.isNotEmpty() && bandLevels.all { it in -3000..3000 }) {
            normalizeLevels(bandLevels, current.bandCount, current.minLevelMb, current.maxLevelMb)
        } else {
            List(current.bandCount) { 0 }
        }
        val safeBass = if (bassBoostValue in 0..1000) bassBoostValue else 0
        val safeVirt = if (virtualizerValue in 0..1000) virtualizerValue else 0

        // If saved settings are invalid or off, default cleanly to OFF / Flat (0 dB on all bands)
        val hasValidActiveFx = enabled && (
            sanitizedBands.any { it != 0 } || safeBass > 0 || safeVirt > 0 || validPreset != "Flat"
            )

        val finalBands = if (enabled) sanitizedBands else sanitizedBands
        lastSavedSnapshot = SavedFxSnapshot(
            enabled = hasValidActiveFx,
            presetName = if (hasValidActiveFx) validPreset else "Flat",
            bandLevelsMb = finalBands,
            bassBoostStrength = safeBass,
            virtualizerStrength = safeVirt
        )

        _state.update {
            it.copy(
                isEnabled = hasValidActiveFx,
                activePresetName = if (hasValidActiveFx) validPreset else "Flat",
                bandLevelsMb = finalBands,
                bassBoostStrength = safeBass,
                virtualizerStrength = safeVirt
            )
        }
        applyAllToHardware()
    }

    /**
     * Step 3 Safety Net helper: verifies runtime FX hardware state matches saved user setting.
     * Returns true if any discrepancy had to be corrected.
     */
    @Synchronized
    fun ensureConsistentWithUserSetting(): Boolean {
        val current = _state.value
        val expectedEnabled = current.isEnabled
        var corrected = false

        if (!expectedEnabled) {
            if (equalizer != null || bassBoost != null || virtualizer != null) {
                releaseEffectsOnly()
                corrected = true
            }
        } else {
            // Re-verify hardware attachment if enabled and hardware objects are missing or disabled
            val needEq = current.bandLevelsMb.any { it != 0 } && equalizer == null
            val needBass = current.bassBoostStrength > 0 && bassBoost == null
            val needVirt = current.virtualizerStrength > 0 && virtualizer == null
            if (needEq || needBass || needVirt) {
                applyAllToHardware()
                corrected = true
            }
        }
        return corrected
    }

    fun setEnabled(enabled: Boolean) {
        _state.update { it.copy(isEnabled = enabled) }
        saveSnapshotFromCurrentState()
        applyAllToHardware()
    }

    fun resetToCleanBypass() {
        _state.update {
            it.copy(
                isEnabled = false,
                activePresetName = "Flat",
                bandLevelsMb = List(it.bandCount) { 0 },
                bassBoostStrength = 0,
                virtualizerStrength = 0
            )
        }
        saveSnapshotFromCurrentState()
        applyAllToHardware()
    }

    fun setBandLevel(bandIndex: Int, levelMb: Int) {
        val current = _state.value
        if (bandIndex !in current.bandLevelsMb.indices) return
        val clamped = levelMb.coerceIn(current.minLevelMb, current.maxLevelMb)
        val updated = current.bandLevelsMb.toMutableList().apply { this[bandIndex] = clamped }
        _state.update {
            it.copy(
                isEnabled = true,
                bandLevelsMb = updated,
                activePresetName = "Custom"
            )
        }
        saveSnapshotFromCurrentState()
        applyAllToHardware()
    }

    fun applyBuiltInPreset(name: String) {
        val template = builtInPresets[name] ?: return
        val current = _state.value
        val mapped = resampleBands(template, current.bandCount, current.minLevelMb, current.maxLevelMb)
        val isFlat = name == "Flat"
        val shouldEnable = !isFlat || current.bassBoostStrength > 0 || current.virtualizerStrength > 0
        _state.update {
            it.copy(
                isEnabled = shouldEnable,
                bandLevelsMb = mapped,
                activePresetName = name
            )
        }
        saveSnapshotFromCurrentState()
        applyAllToHardware()
    }

    fun applyCustomPreset(
        name: String,
        levels: List<Int>,
        bassStrength: Int,
        virtStrength: Int
    ) {
        val current = _state.value
        val mapped = normalizeLevels(levels, current.bandCount, current.minLevelMb, current.maxLevelMb)
        _state.update {
            it.copy(
                isEnabled = true,
                bandLevelsMb = mapped,
                activePresetName = name,
                bassBoostStrength = bassStrength.coerceIn(0, 1000),
                virtualizerStrength = virtStrength.coerceIn(0, 1000)
            )
        }
        saveSnapshotFromCurrentState()
        applyAllToHardware()
    }

    fun setBassBoost(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        _state.update {
            it.copy(
                isEnabled = it.isEnabled || clamped > 0,
                bassBoostStrength = clamped
            )
        }
        saveSnapshotFromCurrentState()
        applyAllToHardware()
    }

    fun setVirtualizer(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        _state.update {
            it.copy(
                isEnabled = it.isEnabled || clamped > 0,
                virtualizerStrength = clamped
            )
        }
        saveSnapshotFromCurrentState()
        applyAllToHardware()
    }

    private fun saveSnapshotFromCurrentState() {
        val s = _state.value
        lastSavedSnapshot = SavedFxSnapshot(
            enabled = s.isEnabled,
            presetName = s.activePresetName,
            bandLevelsMb = s.bandLevelsMb,
            bassBoostStrength = s.bassBoostStrength,
            virtualizerStrength = s.virtualizerStrength
        )
    }

    @Synchronized
    private fun applyAllToHardware() {
        val sessionId = attachedSessionId
        if (sessionId <= 0) return

        val s = _state.value
        // Effects only attach when user explicitly enables FX AND there is non-flat/non-zero processing
        val hasNonZeroBands = s.bandLevelsMb.any { it != 0 }
        val engageEq = s.isEnabled && hasNonZeroBands
        val engageBass = s.isEnabled && s.bassBoostStrength > 0
        val engageVirt = s.isEnabled && s.virtualizerStrength > 0

        if (!s.isEnabled || (!engageEq && !engageBass && !engageVirt)) {
            releaseEffectsOnly()
            return
        }

        var unsupportedCount = 0

        if (engageEq) {
            if (equalizer == null) {
                // Release any stale instance before creating a new one
                runCatching { equalizer?.enabled = false }
                runCatching { equalizer?.release() }
                equalizer = null
                try {
                    val eq = Equalizer(0, sessionId)
                    equalizer = eq
                    val bands = eq.numberOfBands.toInt().coerceAtLeast(1)
                    val range = eq.bandLevelRange
                    val minMb = range[0].toInt()
                    val maxMb = range[1].toInt()
                    val freqs = (0 until bands).map { band ->
                        (eq.getCenterFreq(band.toShort()) / 1000).coerceAtLeast(20)
                    }
                    val normalized = normalizeLevels(s.bandLevelsMb, bands, minMb, maxMb)
                    _state.update {
                        it.copy(
                            bandCount = bands,
                            minLevelMb = minMb,
                            maxLevelMb = maxMb,
                            bandFrequenciesHz = freqs,
                            bandLevelsMb = normalized
                        )
                    }
                } catch (_: Throwable) {
                    runCatching { equalizer?.release() }
                    equalizer = null
                    unsupportedCount++
                }
            }
            try {
                equalizer?.let { eq ->
                    eq.enabled = true
                    val latest = _state.value
                    val bands = eq.numberOfBands.toInt()
                    val range = eq.bandLevelRange
                    val hwMin = range[0].toInt()
                    val hwMax = range[1].toInt()
                    for (i in 0 until bands) {
                        val level = latest.bandLevelsMb.getOrElse(i) { 0 }.coerceIn(hwMin, hwMax)
                        eq.setBandLevel(i.toShort(), level.toShort())
                    }
                }
            } catch (_: Throwable) {
                runCatching { equalizer?.release() }
                equalizer = null
            }
        } else {
            runCatching { equalizer?.enabled = false }
            runCatching { equalizer?.release() }
            equalizer = null
        }

        if (engageBass) {
            if (bassBoost == null) {
                runCatching { bassBoost?.enabled = false }
                runCatching { bassBoost?.release() }
                bassBoost = null
                try {
                    bassBoost = BassBoost(0, sessionId)
                } catch (_: Throwable) {
                    runCatching { bassBoost?.release() }
                    bassBoost = null
                    unsupportedCount++
                }
            }
            try {
                bassBoost?.let { bb ->
                    bb.enabled = true
                    if (bb.strengthSupported) {
                        bb.setStrength(s.bassBoostStrength.coerceIn(0, 1000).toShort())
                    }
                }
            } catch (_: Throwable) {
                runCatching { bassBoost?.release() }
                bassBoost = null
            }
        } else {
            runCatching { bassBoost?.enabled = false }
            runCatching { bassBoost?.release() }
            bassBoost = null
        }

        if (engageVirt) {
            if (virtualizer == null) {
                runCatching { virtualizer?.enabled = false }
                runCatching { virtualizer?.release() }
                virtualizer = null
                try {
                    virtualizer = Virtualizer(0, sessionId)
                } catch (_: Throwable) {
                    runCatching { virtualizer?.release() }
                    virtualizer = null
                    unsupportedCount++
                }
            }
            try {
                virtualizer?.let { virt ->
                    virt.enabled = true
                    if (virt.strengthSupported) {
                        virt.setStrength(s.virtualizerStrength.coerceIn(0, 1000).toShort())
                    }
                }
            } catch (_: Throwable) {
                runCatching { virtualizer?.release() }
                virtualizer = null
            }
        } else {
            runCatching { virtualizer?.enabled = false }
            runCatching { virtualizer?.release() }
            virtualizer = null
        }

        if (unsupportedCount > 0) {
            _state.update {
                it.copy(hardwareNote = "Some audio effects are not supported on this device; audio plays unmodified.")
            }
        }
    }

    @Synchronized
    fun release() {
        releaseEffectsOnly()
        attachedSessionId = 0
        _state.update { it.copy(isBound = false) }
    }

    private fun releaseEffectsOnly() {
        runCatching { equalizer?.enabled = false }
        runCatching { bassBoost?.enabled = false }
        runCatching { virtualizer?.enabled = false }
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
    }

    private fun normalizeLevels(
        levels: List<Int>,
        targetCount: Int,
        minMb: Int,
        maxMb: Int
    ): List<Int> {
        if (levels.size == targetCount) {
            return levels.map { it.coerceIn(minMb, maxMb) }
        }
        if (levels.isEmpty()) return List(targetCount) { 0 }
        return resampleBands(levels, targetCount, minMb, maxMb)
    }

    private fun resampleBands(
        source: List<Int>,
        targetCount: Int,
        minMb: Int,
        maxMb: Int
    ): List<Int> {
        if (targetCount <= 1) return listOf((source.firstOrNull() ?: 0).coerceIn(minMb, maxMb))
        if (source.size == targetCount) return source.map { it.coerceIn(minMb, maxMb) }
        return (0 until targetCount).map { idx ->
            val pos = idx.toFloat() / (targetCount - 1) * (source.size - 1)
            val low = pos.toInt().coerceIn(0, source.lastIndex)
            val high = (low + 1).coerceIn(0, source.lastIndex)
            val frac = pos - low
            val interpolated = source[low] + (source[high] - source[low]) * frac
            interpolated.roundToInt().coerceIn(minMb, maxMb)
        }
    }
}
