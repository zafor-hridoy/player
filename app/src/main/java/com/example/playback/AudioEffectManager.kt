package com.example.playback

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

interface EqualizerEffectHandle {
    var enabled: Boolean
    val numberOfBands: Int
    val minLevelMb: Int
    val maxLevelMb: Int
    val centerFrequenciesHz: List<Int>
    val presetNames: List<String>
    fun readPresetLevelsMb(presetIndex: Int): List<Int>
    fun setBandLevel(bandIndex: Int, levelMb: Int)
    fun release()
}

interface StrengthEffectHandle {
    var enabled: Boolean
    val strengthSupported: Boolean
    fun setStrength(strength: Int)
    fun release()
}

interface LoudnessEffectHandle {
    var enabled: Boolean
    fun setTargetGainMb(gainMb: Int)
    fun release()
}

interface AudioEffectsFactory {
    fun createEqualizer(sessionId: Int): EqualizerEffectHandle?
    fun createBassBoost(sessionId: Int): StrengthEffectHandle?
    fun createVirtualizer(sessionId: Int): StrengthEffectHandle?
    fun createLoudnessEnhancer(sessionId: Int): LoudnessEffectHandle?
}

@Suppress("DEPRECATION")
object AndroidAudioEffectsFactory : AudioEffectsFactory {

    override fun createEqualizer(sessionId: Int): EqualizerEffectHandle? = runCatching {
        val eq = Equalizer(0, sessionId)
        val bands = eq.numberOfBands.toInt().coerceAtLeast(1)
        val range = eq.bandLevelRange
        val minMb = range.getOrElse(0) { -1500 }.toInt()
        val maxMb = range.getOrElse(1) { 1500 }.toInt().coerceAtLeast(minMb + 100)
        val freqs = (0 until bands).map { b ->
            (eq.getCenterFreq(b.toShort()) / 1000).coerceAtLeast(20)
        }
        val numPresets = eq.numberOfPresets.toInt().coerceAtLeast(0)
        val names = mutableListOf<String>()
        val levelsByPreset = mutableListOf<List<Int>>()
        for (p in 0 until numPresets) {
            val name = runCatching { eq.getPresetName(p.toShort()) }.getOrNull().orEmpty().trim()
            names += name.ifEmpty { "Preset ${p + 1}" }
            val presetLevels = runCatching {
                eq.usePreset(p.toShort())
                (0 until bands).map { b -> eq.getBandLevel(b.toShort()).toInt().coerceIn(minMb, maxMb) }
            }.getOrDefault(List(bands) { 0 })
            levelsByPreset += presetLevels
        }

        object : EqualizerEffectHandle {
            override var enabled: Boolean
                get() = runCatching { eq.enabled }.getOrDefault(false)
                set(value) {
                    runCatching { eq.enabled = value }
                }

            override val numberOfBands: Int = bands
            override val minLevelMb: Int = minMb
            override val maxLevelMb: Int = maxMb
            override val centerFrequenciesHz: List<Int> = freqs
            override val presetNames: List<String> = names

            override fun readPresetLevelsMb(presetIndex: Int): List<Int> =
                levelsByPreset.getOrNull(presetIndex) ?: List(bands) { 0 }

            override fun setBandLevel(bandIndex: Int, levelMb: Int) {
                runCatching {
                    eq.setBandLevel(bandIndex.toShort(), levelMb.coerceIn(minMb, maxMb).toShort())
                }
            }

            override fun release() {
                runCatching { eq.enabled = false }
                runCatching { eq.release() }
            }
        }
    }.getOrNull()

    override fun createBassBoost(sessionId: Int): StrengthEffectHandle? = runCatching {
        val bb = BassBoost(0, sessionId)
        val supported = runCatching { bb.strengthSupported }.getOrDefault(false)
        object : StrengthEffectHandle {
            override var enabled: Boolean
                get() = runCatching { bb.enabled }.getOrDefault(false)
                set(value) {
                    runCatching { bb.enabled = value }
                }
            override val strengthSupported: Boolean = supported

            override fun setStrength(strength: Int) {
                if (supported) {
                    runCatching { bb.setStrength(strength.coerceIn(0, 1000).toShort()) }
                }
            }

            override fun release() {
                runCatching { bb.enabled = false }
                runCatching { bb.release() }
            }
        }
    }.getOrNull()

    override fun createVirtualizer(sessionId: Int): StrengthEffectHandle? = runCatching {
        val virt = Virtualizer(0, sessionId)
        val supported = runCatching { virt.strengthSupported }.getOrDefault(false)
        object : StrengthEffectHandle {
            override var enabled: Boolean
                get() = runCatching { virt.enabled }.getOrDefault(false)
                set(value) {
                    runCatching { virt.enabled = value }
                }
            override val strengthSupported: Boolean = supported

            override fun setStrength(strength: Int) {
                if (supported) {
                    runCatching { virt.setStrength(strength.coerceIn(0, 1000).toShort()) }
                }
            }

            override fun release() {
                runCatching { virt.enabled = false }
                runCatching { virt.release() }
            }
        }
    }.getOrNull()

    override fun createLoudnessEnhancer(sessionId: Int): LoudnessEffectHandle? = runCatching {
        val le = LoudnessEnhancer(sessionId)
        object : LoudnessEffectHandle {
            override var enabled: Boolean
                get() = runCatching { le.enabled }.getOrDefault(false)
                set(value) {
                    runCatching { le.enabled = value }
                }

            override fun setTargetGainMb(gainMb: Int) {
                runCatching { le.setTargetGain(gainMb.coerceIn(0, 600)) }
            }

            override fun release() {
                runCatching { le.enabled = false }
                runCatching { le.release() }
            }
        }
    }.getOrNull()
}

@Immutable
data class EqSnapshot(
    val isEnabled: Boolean,
    val activePresetName: String,
    val bandLevelsMb: ImmutableList<Int>,
    val bassBoostStrength: Int,
    val virtualizerStrength: Int,
    val loudnessGainMb: Int
) {
    constructor(
        isEnabled: Boolean,
        activePresetName: String,
        bandLevelsMb: List<Int>,
        bassBoostStrength: Int,
        virtualizerStrength: Int,
        loudnessGainMb: Int
    ) : this(
        isEnabled = isEnabled,
        activePresetName = activePresetName,
        bandLevelsMb = bandLevelsMb.toImmutableList(),
        bassBoostStrength = bassBoostStrength,
        virtualizerStrength = virtualizerStrength,
        loudnessGainMb = loudnessGainMb
    )
}

@Immutable
data class EqualizerUiState(
    val isBound: Boolean = false,
    val isEnabled: Boolean = false,
    val bandCount: Int = 5,
    val minLevelMb: Int = -1200,
    val maxLevelMb: Int = 1200,
    val bandFrequenciesHz: ImmutableList<Int> = persistentListOf(60, 230, 910, 3600, 14000),
    val bandLevelsMb: ImmutableList<Int> = persistentListOf(0, 0, 0, 0, 0),
    val activePresetName: String = "Flat",
    val builtInPresetNames: ImmutableList<String> = AudioEffectManager.DEFAULT_FALLBACK_PRESET_NAMES.toImmutableList(),
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val loudnessGainMb: Int = 0,
    val eqSupported: Boolean = true,
    val bassBoostSupported: Boolean = true,
    val virtualizerSupported: Boolean = true,
    val loudnessSupported: Boolean = true,
    val hardwareNote: String? = null
)

object AudioEffectManager {

    private val fallbackPresets: LinkedHashMap<String, List<Int>> = linkedMapOf(
        "Flat" to listOf(0, 0, 0, 0, 0),
        "Pop" to listOf(-100, 220, 340, 180, -100),
        "Rock" to listOf(340, 180, -120, 240, 380),
        "Jazz" to listOf(260, 140, -100, 200, 280),
        "Classical" to listOf(280, 160, -80, 220, 320),
        "Dance" to listOf(420, 260, 60, 180, 340)
    )

    val DEFAULT_FALLBACK_PRESET_NAMES: List<String> =
        fallbackPresets.keys.filterNot { it.equals("Flat", ignoreCase = true) }

    private var effectsFactory: AudioEffectsFactory = AndroidAudioEffectsFactory
    private var devicePresetLevels: LinkedHashMap<String, List<Int>> = linkedMapOf()

    private var equalizer: EqualizerEffectHandle? = null
    private var bassBoost: StrengthEffectHandle? = null
    private var virtualizer: StrengthEffectHandle? = null
    private var loudnessEnhancer: LoudnessEffectHandle? = null
    private var attachedSessionId: Int = 0
    private var probedSessionId: Int = 0

    private val _state = MutableStateFlow(EqualizerUiState())
    val state: StateFlow<EqualizerUiState> = _state.asStateFlow()

    @Synchronized
    fun resetForTesting(factory: AudioEffectsFactory = AndroidAudioEffectsFactory) {
        releaseEffectsOnly()
        attachedSessionId = 0
        probedSessionId = 0
        devicePresetLevels.clear()
        effectsFactory = factory
        _state.value = EqualizerUiState()
    }

    @Synchronized
    fun attachToSession(sessionId: Int) {
        if (sessionId <= 0) return
        if (sessionId != attachedSessionId) {
            releaseEffectsOnly()
            attachedSessionId = sessionId
            probedSessionId = 0
        }
        if (probedSessionId != sessionId) {
            probeHardwareCapabilities(sessionId)
            probedSessionId = sessionId
        }
        _state.update { it.copy(isBound = true) }
        applyAllToHardware()
    }

    private fun probeHardwareCapabilities(sessionId: Int) {
        val current = _state.value

        // 1. Equalizer metadata & device presets (Equalizer.getPresetName)
        var eqHandle: EqualizerEffectHandle? = null
        var eqSupported = false
        var bands = current.bandCount
        var minMb = current.minLevelMb
        var maxMb = current.maxLevelMb
        var freqs = current.bandFrequenciesHz
        var updatedPresetNames = current.builtInPresetNames
        var normalizedBands = current.bandLevelsMb

        try {
            eqHandle = effectsFactory.createEqualizer(sessionId)
            if (eqHandle != null) {
                eqSupported = true
                bands = eqHandle.numberOfBands.coerceAtLeast(1)
                minMb = eqHandle.minLevelMb
                maxMb = eqHandle.maxLevelMb.coerceAtLeast(minMb + 100)
                freqs = (eqHandle.centerFrequenciesHz.takeIf { it.size == bands }
                    ?: current.bandFrequenciesHz.take(bands).ifEmpty { List(bands) { 1000 } }).toImmutableList()

                val rawNames = eqHandle.presetNames
                if (rawNames.isNotEmpty()) {
                    val map = linkedMapOf<String, List<Int>>()
                    val orderedNames = mutableListOf<String>()
                    rawNames.forEachIndexed { idx, rawName ->
                        val clean = rawName.trim().ifEmpty { "Preset ${idx + 1}" }
                        if (!clean.equals("Flat", ignoreCase = true) &&
                            !clean.equals("Custom", ignoreCase = true) &&
                            map.keys.none { it.equals(clean, ignoreCase = true) }
                        ) {
                            val levels = normalizeLevels(eqHandle.readPresetLevelsMb(idx), bands, minMb, maxMb)
                            map[clean] = levels
                            orderedNames += clean
                        }
                    }
                    if (orderedNames.isNotEmpty()) {
                        devicePresetLevels = map
                        updatedPresetNames = orderedNames.toImmutableList()
                    }
                }
                normalizedBands = (if (current.activePresetName.equals("Flat", ignoreCase = true)) {
                    List(bands) { 0 }
                } else {
                    val deviceMatch = devicePresetLevels.entries.firstOrNull {
                        it.key.equals(current.activePresetName, ignoreCase = true)
                    }?.value
                    deviceMatch ?: normalizeLevels(current.bandLevelsMb, bands, minMb, maxMb)
                }).toImmutableList()
            }
        } catch (_: Throwable) {
            eqSupported = false
        } finally {
            if (!current.isEnabled || !eqSupported) {
                runCatching { eqHandle?.release() }
            } else {
                equalizer = eqHandle
            }
        }

        // 2. BassBoost probe
        var bbHandle: StrengthEffectHandle? = null
        var bbSupported = false
        try {
            bbHandle = effectsFactory.createBassBoost(sessionId)
            bbSupported = bbHandle != null && bbHandle.strengthSupported
        } catch (_: Throwable) {
            bbSupported = false
        } finally {
            if (!current.isEnabled || !bbSupported) {
                runCatching { bbHandle?.release() }
            } else {
                bassBoost = bbHandle
            }
        }

        // 3. Virtualizer probe (hidden if getStrengthSupported is false or creation fails)
        var virtHandle: StrengthEffectHandle? = null
        var virtSupported = false
        try {
            virtHandle = effectsFactory.createVirtualizer(sessionId)
            virtSupported = virtHandle != null && virtHandle.strengthSupported
        } catch (_: Throwable) {
            virtSupported = false
        } finally {
            if (!current.isEnabled || !virtSupported) {
                runCatching { virtHandle?.release() }
            } else {
                virtualizer = virtHandle
            }
        }

        // 4. LoudnessEnhancer probe
        var loudHandle: LoudnessEffectHandle? = null
        var loudSupported = false
        try {
            loudHandle = effectsFactory.createLoudnessEnhancer(sessionId)
            loudSupported = loudHandle != null
        } catch (_: Throwable) {
            loudSupported = false
        } finally {
            if (!current.isEnabled || !loudSupported) {
                runCatching { loudHandle?.release() }
            } else {
                loudnessEnhancer = loudHandle
            }
        }

        _state.update {
            it.copy(
                bandCount = bands,
                minLevelMb = minMb,
                maxLevelMb = maxMb,
                bandFrequenciesHz = freqs,
                bandLevelsMb = normalizedBands,
                builtInPresetNames = updatedPresetNames,
                eqSupported = eqSupported,
                bassBoostSupported = bbSupported,
                virtualizerSupported = virtSupported,
                loudnessSupported = loudSupported,
                hardwareNote = null
            )
        }
    }

    @Synchronized
    fun restoreSavedSettings(
        enabled: Boolean,
        presetName: String,
        bandLevels: List<Int>,
        bassBoostValue: Int,
        virtualizerValue: Int,
        loudnessGainValue: Int = 0
    ) {
        val current = _state.value
        val validPreset = presetName.ifBlank { "Flat" }
        val sanitizedBands = if (bandLevels.isNotEmpty() && bandLevels.all { it in -3000..3000 }) {
            normalizeLevels(bandLevels, current.bandCount, current.minLevelMb, current.maxLevelMb)
        } else {
            List(current.bandCount) { 0 }
        }
        val safeBass = bassBoostValue.coerceIn(0, 1000)
        val safeVirt = virtualizerValue.coerceIn(0, 1000)
        val safeLoudness = loudnessGainValue.coerceIn(0, 600)

        _state.update {
            it.copy(
                isEnabled = enabled,
                activePresetName = validPreset,
                bandLevelsMb = sanitizedBands.toImmutableList(),
                bassBoostStrength = safeBass,
                virtualizerStrength = safeVirt,
                loudnessGainMb = safeLoudness
            )
        }
        applyAllToHardware()
    }

    @Synchronized
    fun snapshot(): EqSnapshot {
        val s = _state.value
        return EqSnapshot(
            isEnabled = s.isEnabled,
            activePresetName = s.activePresetName,
            bandLevelsMb = s.bandLevelsMb,
            bassBoostStrength = s.bassBoostStrength,
            virtualizerStrength = s.virtualizerStrength,
            loudnessGainMb = s.loudnessGainMb
        )
    }

    @Synchronized
    fun restoreSnapshot(snapshot: EqSnapshot) {
        val current = _state.value
        val normalized = normalizeLevels(
            levels = snapshot.bandLevelsMb,
            targetCount = current.bandCount,
            minMb = current.minLevelMb,
            maxMb = current.maxLevelMb
        )
        _state.update {
            it.copy(
                isEnabled = snapshot.isEnabled,
                activePresetName = snapshot.activePresetName.ifBlank { "Flat" },
                bandLevelsMb = normalized.toImmutableList(),
                bassBoostStrength = snapshot.bassBoostStrength.coerceIn(0, 1000),
                virtualizerStrength = snapshot.virtualizerStrength.coerceIn(0, 1000),
                loudnessGainMb = snapshot.loudnessGainMb.coerceIn(0, 600)
            )
        }
        applyAllToHardware()
    }

    @Synchronized
    fun ensureConsistentWithUserSetting(): Boolean {
        val current = _state.value
        var corrected = false
        if (!current.isEnabled) {
            if (equalizer != null || bassBoost != null || virtualizer != null || loudnessEnhancer != null) {
                releaseEffectsOnly()
                corrected = true
            }
        } else if (attachedSessionId > 0) {
            val needEq = current.eqSupported && equalizer == null
            val needBass = current.bassBoostSupported && bassBoost == null
            val needVirt = current.virtualizerSupported && virtualizer == null
            val needLoud = current.loudnessSupported && loudnessEnhancer == null
            if (needEq || needBass || needVirt || needLoud) {
                applyAllToHardware()
                corrected = true
            }
        }
        return corrected
    }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        _state.update { it.copy(isEnabled = enabled) }
        applyAllToHardware()
    }

    @Synchronized
    fun resetToFlatAndZeroEffects() {
        _state.update {
            it.copy(
                activePresetName = "Flat",
                bandLevelsMb = List(it.bandCount) { 0 }.toImmutableList(),
                bassBoostStrength = 0,
                virtualizerStrength = 0,
                loudnessGainMb = 0
            )
        }
        applyAllToHardware()
    }

    @Synchronized
    fun setBandLevel(bandIndex: Int, levelMb: Int) {
        val current = _state.value
        if (bandIndex !in current.bandLevelsMb.indices) return
        val clamped = levelMb.coerceIn(current.minLevelMb, current.maxLevelMb)
        val updated = current.bandLevelsMb.toMutableList().apply { this[bandIndex] = clamped }
        _state.update {
            it.copy(
                bandLevelsMb = updated.toImmutableList(),
                activePresetName = "Custom"
            )
        }
        applyAllToHardware()
    }

    @Synchronized
    fun applyBuiltInPreset(name: String) {
        val current = _state.value
        when {
            name.equals("Flat", ignoreCase = true) -> {
                _state.update {
                    it.copy(
                        bandLevelsMb = List(it.bandCount) { 0 }.toImmutableList(),
                        activePresetName = "Flat"
                    )
                }
            }
            name.equals("Custom", ignoreCase = true) -> {
                _state.update {
                    it.copy(activePresetName = "Custom")
                }
            }
            else -> {
                val deviceMatch = devicePresetLevels.entries.firstOrNull {
                    it.key.equals(name, ignoreCase = true)
                }
                val fallbackMatch = fallbackPresets.entries.firstOrNull {
                    it.key.equals(name, ignoreCase = true)
                }
                val template = deviceMatch?.value ?: fallbackMatch?.value ?: return
                val resolvedName = deviceMatch?.key ?: fallbackMatch?.key ?: name
                val mapped = normalizeLevels(template, current.bandCount, current.minLevelMb, current.maxLevelMb)
                _state.update {
                    it.copy(
                        bandLevelsMb = mapped.toImmutableList(),
                        activePresetName = resolvedName
                    )
                }
            }
        }
        applyAllToHardware()
    }

    @Synchronized
    fun setBassBoost(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        _state.update { it.copy(bassBoostStrength = clamped) }
        applyAllToHardware()
    }

    @Synchronized
    fun setVirtualizer(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        _state.update { it.copy(virtualizerStrength = clamped) }
        applyAllToHardware()
    }

    @Synchronized
    fun setLoudnessGain(gainMb: Int) {
        val clamped = gainMb.coerceIn(0, 600)
        _state.update { it.copy(loudnessGainMb = clamped) }
        applyAllToHardware()
    }

    fun getPresetLevelsForTesting(name: String): List<Int>? {
        val current = _state.value
        if (name.equals("Flat", ignoreCase = true)) return List(current.bandCount) { 0 }
        val template = devicePresetLevels[name] ?: fallbackPresets[name] ?: return null
        return normalizeLevels(template, current.bandCount, current.minLevelMb, current.maxLevelMb)
    }

    @Synchronized
    private fun applyAllToHardware() {
        val sessionId = attachedSessionId
        val s = _state.value
        if (sessionId <= 0 || !s.isEnabled) {
            releaseEffectsOnly()
            return
        }

        // 1. Equalizer
        if (s.eqSupported) {
            if (equalizer == null) {
                equalizer = runCatching { effectsFactory.createEqualizer(sessionId) }.getOrNull()
                if (equalizer == null) {
                    _state.update { it.copy(eqSupported = false) }
                }
            }
            equalizer?.let { eq ->
                try {
                    eq.enabled = true
                    val latest = _state.value
                    val bands = eq.numberOfBands
                    val minMb = eq.minLevelMb
                    val maxMb = eq.maxLevelMb
                    for (i in 0 until bands) {
                        val level = latest.bandLevelsMb.getOrElse(i) { 0 }.coerceIn(minMb, maxMb)
                        eq.setBandLevel(i, level)
                    }
                } catch (_: Throwable) {
                    runCatching { eq.release() }
                    equalizer = null
                }
            }
        } else {
            runCatching { equalizer?.release() }
            equalizer = null
        }

        // 2. BassBoost
        if (s.bassBoostSupported) {
            if (bassBoost == null) {
                val bb = runCatching { effectsFactory.createBassBoost(sessionId) }.getOrNull()
                if (bb != null && bb.strengthSupported) {
                    bassBoost = bb
                } else {
                    runCatching { bb?.release() }
                    bassBoost = null
                    _state.update { it.copy(bassBoostSupported = false) }
                }
            }
            bassBoost?.let { bb ->
                try {
                    bb.enabled = true
                    bb.setStrength(s.bassBoostStrength.coerceIn(0, 1000))
                } catch (_: Throwable) {
                    runCatching { bb.release() }
                    bassBoost = null
                }
            }
        } else {
            runCatching { bassBoost?.release() }
            bassBoost = null
        }

        // 3. Virtualizer
        if (s.virtualizerSupported) {
            if (virtualizer == null) {
                val virt = runCatching { effectsFactory.createVirtualizer(sessionId) }.getOrNull()
                if (virt != null && virt.strengthSupported) {
                    virtualizer = virt
                } else {
                    runCatching { virt?.release() }
                    virtualizer = null
                    _state.update { it.copy(virtualizerSupported = false) }
                }
            }
            virtualizer?.let { virt ->
                try {
                    virt.enabled = true
                    virt.setStrength(s.virtualizerStrength.coerceIn(0, 1000))
                } catch (_: Throwable) {
                    runCatching { virt.release() }
                    virtualizer = null
                }
            }
        } else {
            runCatching { virtualizer?.release() }
            virtualizer = null
        }

        // 4. LoudnessEnhancer
        if (s.loudnessSupported) {
            if (loudnessEnhancer == null) {
                loudnessEnhancer = runCatching { effectsFactory.createLoudnessEnhancer(sessionId) }.getOrNull()
                if (loudnessEnhancer == null) {
                    _state.update { it.copy(loudnessSupported = false) }
                }
            }
            loudnessEnhancer?.let { le ->
                try {
                    le.enabled = true
                    le.setTargetGainMb(s.loudnessGainMb.coerceIn(0, 600))
                } catch (_: Throwable) {
                    runCatching { le.release() }
                    loudnessEnhancer = null
                }
            }
        } else {
            runCatching { loudnessEnhancer?.release() }
            loudnessEnhancer = null
        }
    }

    @Synchronized
    fun release() {
        releaseEffectsOnly()
        attachedSessionId = 0
        probedSessionId = 0
        _state.update { it.copy(isBound = false) }
    }

    private fun releaseEffectsOnly() {
        runCatching { equalizer?.enabled = false }
        runCatching { bassBoost?.enabled = false }
        runCatching { virtualizer?.enabled = false }
        runCatching { loudnessEnhancer?.enabled = false }
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        runCatching { loudnessEnhancer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudnessEnhancer = null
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
