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
    val minLevelMb: Int = -1000,
    val maxLevelMb: Int = 1000,
    val bandFrequenciesHz: List<Int> = listOf(60, 230, 910, 3600, 14000),
    val bandLevelsMb: List<Int> = listOf(0, 0, 0, 0, 0),
    val activePresetName: String = "Flat",
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val hardwareNote: String? = null
)

@Suppress("DEPRECATION")
object AudioEffectManager {

    // Gentle headroom-safe studio presets (in millibels) to prevent digital clipping/distortion
    val builtInPresets: Map<String, List<Int>> = linkedMapOf(
        "Flat" to listOf(0, 0, 0, 0, 0),
        "Pop" to listOf(-100, 220, 340, 180, -100),
        "Rock" to listOf(340, 180, -120, 240, 380),
        "Bass Boost" to listOf(480, 320, 60, 0, 60),
        "Vocal" to listOf(-180, -80, 300, 360, 140),
        "Jazz" to listOf(260, 140, -100, 200, 280),
        "Classical" to listOf(280, 160, -80, 220, 320)
    )

    private const val SAFE_MIN_MB = -1000
    private const val SAFE_MAX_MB = 600

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var attachedSessionId: Int = 0

    private val _state = MutableStateFlow(EqualizerUiState())
    val state: StateFlow<EqualizerUiState> = _state.asStateFlow()

    @Synchronized
    fun attachToSession(sessionId: Int) {
        if (sessionId <= 0 || sessionId == attachedSessionId) return
        releaseEffectsOnly()
        attachedSessionId = sessionId

        _state.update {
            it.copy(
                isBound = true,
                hardwareNote = null
            )
        }
        applyAllToHardware()
    }

    fun restoreSavedSettings(
        enabled: Boolean,
        presetName: String,
        bandLevels: List<Int>,
        bassBoostValue: Int,
        virtualizerValue: Int
    ) {
        val current = _state.value
        val levels = if (bandLevels.isNotEmpty()) {
            normalizeLevels(bandLevels, current.bandCount, current.minLevelMb, current.maxLevelMb)
        } else {
            current.bandLevelsMb
        }
        _state.update {
            it.copy(
                isEnabled = enabled,
                activePresetName = presetName,
                bandLevelsMb = levels,
                bassBoostStrength = bassBoostValue.coerceIn(0, 1000),
                virtualizerStrength = virtualizerValue.coerceIn(0, 1000)
            )
        }
        applyAllToHardware()
    }

    fun setEnabled(enabled: Boolean) {
        _state.update { it.copy(isEnabled = enabled) }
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
        applyAllToHardware()
    }

    @Synchronized
    private fun applyAllToHardware() {
        val sessionId = attachedSessionId
        if (sessionId <= 0) return

        val s = _state.value
        val hasNonZeroBands = s.bandLevelsMb.any { it != 0 }
        val engageEq = s.isEnabled && hasNonZeroBands
        val safeBass = ((s.bassBoostStrength * 0.22f).roundToInt()).coerceIn(0, 220)
        val engageBass = s.isEnabled && s.bassBoostStrength >= 40 && safeBass > 0
        // Keep virtualizer very gentle (max 120) so center vocals remain crisp without phase hollowing
        val safeVirt = ((s.virtualizerStrength * 0.12f).roundToInt()).coerceIn(0, 120)
        val engageVirt = s.isEnabled && s.virtualizerStrength >= 80 && safeVirt > 0

        // When everything is disabled or Flat, detach ALL native AudioEffect hooks completely
        // so ExoPlayer uses the untouched bit-clean AudioTrack PCM output path.
        if (!engageEq && !engageBass && !engageVirt) {
            releaseEffectsOnly()
            return
        }

        if (engageEq) {
            if (equalizer == null) {
                runCatching {
                    val eq = Equalizer(0, sessionId)
                    equalizer = eq
                    val bands = eq.numberOfBands.toInt().coerceAtLeast(1)
                    val range = eq.bandLevelRange
                    val minMb = maxOf(range[0].toInt(), SAFE_MIN_MB)
                    val maxMb = minOf(range[1].toInt(), SAFE_MAX_MB)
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
                }
            }
            runCatching {
                equalizer?.let { eq ->
                    eq.enabled = true
                    val latest = _state.value
                    val bands = eq.numberOfBands.toInt()
                    val hwMin = eq.bandLevelRange[0].toInt()
                    // Subtractive EQ normalization: shift all bands down so peak gain is <= 0 dB
                    // preventing 16-bit PCM clipping and vocal distortion on all presets.
                    val peakMb = latest.bandLevelsMb.maxOrNull()?.coerceAtLeast(0) ?: 0
                    for (i in 0 until bands) {
                        val rawLevel = latest.bandLevelsMb.getOrElse(i) { 0 }
                            .coerceIn(latest.minLevelMb, latest.maxLevelMb)
                        val zeroClipLevel = (rawLevel - peakMb).coerceIn(hwMin, 0)
                        eq.setBandLevel(i.toShort(), zeroClipLevel.toShort())
                    }
                }
            }
        } else {
            runCatching { equalizer?.enabled = false }
            runCatching { equalizer?.release() }
            equalizer = null
        }

        if (engageBass) {
            if (bassBoost == null) {
                runCatching { bassBoost = BassBoost(0, sessionId) }
            }
            runCatching {
                bassBoost?.let { bb ->
                    bb.enabled = true
                    if (bb.strengthSupported) {
                        bb.setStrength(safeBass.toShort())
                    }
                }
            }
        } else {
            runCatching { bassBoost?.enabled = false }
            runCatching { bassBoost?.release() }
            bassBoost = null
        }

        if (engageVirt) {
            if (virtualizer == null) {
                runCatching { virtualizer = Virtualizer(0, sessionId) }
            }
            runCatching {
                virtualizer?.let { virt ->
                    virt.enabled = true
                    if (virt.strengthSupported) {
                        virt.setStrength(safeVirt.toShort())
                    }
                }
            }
        } else {
            runCatching { virtualizer?.enabled = false }
            runCatching { virtualizer?.release() }
            virtualizer = null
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
