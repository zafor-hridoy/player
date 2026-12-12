package com.example.data.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.MediaStore
import android.util.LruCache
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

enum class BeatType(val code: Int) {
    BASS(0),
    MID(1),
    HIGH(2);

    companion object {
        fun fromCode(code: Int): BeatType = when (code) {
            0 -> BASS
            1 -> MID
            else -> HIGH
        }
    }
}

@Immutable
data class BeatEvent(
    val timeMs: Long,
    val strength: Float,
    val type: BeatType
)

/**
 * Packed 20 fps spectrum frames: 16 log-spaced bands (40 Hz..16 kHz) stored as 16 bytes (0..255) per frame.
 */
@Immutable
class SpectrumTimeline(
    val frameRateHz: Float = AudioFftSpectrumBeatAnalyzer.FRAMES_PER_SECOND.toFloat(),
    val frameCount: Int,
    val packedBands: ByteArray
) {
    fun byteAt(frameIndex: Int, bandIndex: Int): Int {
        if (frameCount <= 0 || packedBands.isEmpty()) return 0
        val f = frameIndex.coerceIn(0, frameCount - 1)
        val b = bandIndex.coerceIn(0, AudioFftSpectrumBeatAnalyzer.BAND_COUNT - 1)
        return packedBands[f * AudioFftSpectrumBeatAnalyzer.BAND_COUNT + b].toInt() and 0xFF
    }

    fun bandAt(frameIndex: Int, bandIndex: Int): Float =
        byteAt(frameIndex, bandIndex) / 255f

    /**
     * Reads the 16 band values at [positionMs], linearly interpolating between adjacent 20 fps frames.
     */
    fun sampleInterpolatedAt(positionMs: Long, outBands: FloatArray) {
        require(outBands.size >= AudioFftSpectrumBeatAnalyzer.BAND_COUNT)
        if (frameCount <= 0 || packedBands.isEmpty()) {
            for (b in 0 until AudioFftSpectrumBeatAnalyzer.BAND_COUNT) {
                outBands[b] = 0f
            }
            return
        }
        val exactFrame = (positionMs.coerceAtLeast(0L) * frameRateHz) / 1000f
        val f0 = exactFrame.toInt().coerceIn(0, frameCount - 1)
        val f1 = (f0 + 1).coerceAtMost(frameCount - 1)
        val frac = (exactFrame - f0).coerceIn(0f, 1f)
        val base0 = f0 * AudioFftSpectrumBeatAnalyzer.BAND_COUNT
        val base1 = f1 * AudioFftSpectrumBeatAnalyzer.BAND_COUNT
        for (b in 0 until AudioFftSpectrumBeatAnalyzer.BAND_COUNT) {
            val v0 = (packedBands[base0 + b].toInt() and 0xFF) / 255f
            val v1 = (packedBands[base1 + b].toInt() and 0xFF) / 255f
            outBands[b] = (v0 + (v1 - v0) * frac).coerceIn(0f, 1f)
        }
    }

    companion object {
        val Empty = SpectrumTimeline(frameCount = 0, packedBands = ByteArray(0))
    }
}

@Immutable
data class OfflineAudioAnalysis(
    val songId: String,
    val spectrum: SpectrumTimeline,
    val beats: List<BeatEvent>,
    val bassBeats: List<BeatEvent>,
    val midBeats: List<BeatEvent>,
    val highBeats: List<BeatEvent>
) {
    companion object {
        fun fromSpectrumAndBeats(
            songId: String,
            spectrum: SpectrumTimeline,
            beats: List<BeatEvent>
        ): OfflineAudioAnalysis {
            val sorted = beats.sortedBy { it.timeMs }
            return OfflineAudioAnalysis(
                songId = songId,
                spectrum = spectrum,
                beats = sorted,
                bassBeats = sorted.filter { it.type == BeatType.BASS },
                midBeats = sorted.filter { it.type == BeatType.MID },
                highBeats = sorted.filter { it.type == BeatType.HIGH }
            )
        }
    }
}

/**
 * Pure Kotlin iterative Cooley-Tukey Radix-2 FFT with cached Hann window,
 * bit-reversal table, and twiddle factors per power-of-two size [n].
 */
object Radix2Fft {

    const val DEFAULT_SIZE = 2048

    private class FftTables(val n: Int) {
        val hannWindow: FloatArray = buildHannWindow(n)
        val bitReversal: IntArray = buildBitReversal(n)
        val cosTable: FloatArray = FloatArray(n / 2)
        val sinTable: FloatArray = FloatArray(n / 2)

        init {
            val half = n / 2
            for (i in 0 until half) {
                val angle = -2.0 * PI * i.toDouble() / n.toDouble()
                cosTable[i] = cos(angle).toFloat()
                sinTable[i] = sin(angle).toFloat()
            }
        }
    }

    private val tablesCache = ConcurrentHashMap<Int, FftTables>().apply {
        put(DEFAULT_SIZE, FftTables(DEFAULT_SIZE))
    }

    private fun tablesForSize(n: Int): FftTables {
        require(n > 0 && (n and (n - 1)) == 0) { "FFT size must be a power of 2, got $n" }
        return tablesCache.getOrPut(n) { FftTables(n) }
    }

    fun buildHannWindow(size: Int): FloatArray {
        if (size <= 1) return FloatArray(size) { 1f }
        val denom = (size - 1).toDouble()
        return FloatArray(size) { n ->
            (0.5 * (1.0 - cos(2.0 * PI * n.toDouble() / denom))).toFloat()
        }
    }

    fun hannWindow(size: Int = DEFAULT_SIZE): FloatArray =
        if (size > 0 && (size and (size - 1)) == 0) tablesForSize(size).hannWindow else buildHannWindow(size)

    private fun buildBitReversal(n: Int): IntArray {
        val bits = Integer.numberOfTrailingZeros(n)
        val rev = IntArray(n)
        for (i in 0 until n) {
            var x = i
            var r = 0
            for (b in 0 until bits) {
                r = (r shl 1) or (x and 1)
                x = x shr 1
            }
            rev[i] = r
        }
        return rev
    }

    /**
     * In-place radix-2 forward complex FFT. [real] and [imag] must have power-of-two length [n].
     */
    fun fftInPlace(real: FloatArray, imag: FloatArray, n: Int = real.size) {
        require(n > 0 && (n and (n - 1)) == 0) { "FFT size must be a power of 2, got $n" }
        require(real.size >= n && imag.size >= n)

        val tables = tablesForSize(n)
        val bitRev = tables.bitReversal
        val cosTable = tables.cosTable
        val sinTable = tables.sinTable

        for (i in 0 until n) {
            val j = bitRev[i]
            if (i < j) {
                val tr = real[i]
                real[i] = real[j]
                real[j] = tr
                val ti = imag[i]
                imag[i] = imag[j]
                imag[j] = ti
            }
        }

        var len = 2
        while (len <= n) {
            val halfLen = len shr 1
            val step = n / len
            var i = 0
            while (i < n) {
                var k = 0
                var j = 0
                while (j < halfLen) {
                    val uIdx = i + j
                    val vIdx = uIdx + halfLen
                    val wr = cosTable[k]
                    val wi = sinTable[k]
                    val vr = real[vIdx] * wr - imag[vIdx] * wi
                    val vi = real[vIdx] * wi + imag[vIdx] * wr
                    real[vIdx] = real[uIdx] - vr
                    imag[vIdx] = imag[uIdx] - vi
                    real[uIdx] += vr
                    imag[uIdx] += vi
                    j++
                    k += step
                }
                i += len
            }
            len = len shl 1
        }
    }

    /**
     * Applies Hann window to [inputFrame] (length [n]), runs the radix-2 FFT, and writes normalized
     * magnitudes for bins `0..n/2` into [outMagnitudes].
     */
    fun computeMagnitudes(
        inputFrame: FloatArray,
        outMagnitudes: FloatArray,
        realScratch: FloatArray = FloatArray(inputFrame.size),
        imagScratch: FloatArray = FloatArray(inputFrame.size),
        n: Int = inputFrame.size
    ) {
        val window = hannWindow(n)
        for (i in 0 until n) {
            realScratch[i] = inputFrame[i] * window[i]
            imagScratch[i] = 0f
        }
        fftInPlace(realScratch, imagScratch, n)
        val norm = 2f / n.toFloat()
        val half = n / 2
        for (k in 0..half) {
            val re = realScratch[k]
            val im = imagScratch[k]
            outMagnitudes[k] = sqrt(re * re + im * im) * norm
        }
    }
}

/**
 * Offline Audio Analyzer for Now Playing:
 * - Decodes audio to mono PCM via MediaExtractor + MediaCodec inside [TrackAnalysisCoordinator]
 *   (serialized, low priority, never in first 3s after track start, cancelled on song change, yields every ~0.5s).
 * - FFT size 2048, Hann window, hop chosen for 20 frames/sec.
 * - 16 log-spaced bands from 40 Hz to 16 kHz; mean log-magnitude per band normalized to 0..1 by each band's
 *   95th percentile over the whole song (clamped at 1) and stored as 16 bytes/frame (0..255).
 * - Onset beat detection using rectified spectral flux and adaptive threshold (moving mean + 1.5 * moving std dev
 *   over a 1s window) for bass (40..160 Hz, min 180ms), mid (400..2500 Hz, min 120ms), and high (5..16 kHz, min 120ms).
 * - Disk cache under `spectrum_v1/{songId}.bin` and `beats_v1/{songId}.bin` with source fingerprint validation
 *   and LRU cache trimming.
 */
object AudioFftSpectrumBeatAnalyzer {

    const val FFT_SIZE = 2048
    const val FRAMES_PER_SECOND = 20
    const val BAND_COUNT = 16
    const val MIN_FREQ_HZ = 40.0
    const val MAX_FREQ_HZ = 16_000.0

    const val BASS_MIN_HZ = 40.0
    const val BASS_MAX_HZ = 160.0
    const val BASS_MIN_SPACING_MS = 180L

    const val MID_MIN_HZ = 400.0
    const val MID_MAX_HZ = 2_500.0
    const val MID_MIN_SPACING_MS = 120L

    const val HIGH_MIN_HZ = 5_000.0
    const val HIGH_MAX_HZ = 16_000.0
    const val HIGH_MIN_SPACING_MS = 120L

    private const val ADAPTIVE_WINDOW_FRAMES = 20 // 1.0s at 20 fps
    private const val ADAPTIVE_STD_MULTIPLIER = 1.5f

    private const val SPECTRUM_CACHE_DIR = "spectrum_v1"
    private const val BEATS_CACHE_DIR = "beats_v1"
    private const val SPECTRUM_MAGIC = 0x53505631 // "SPV1"
    private const val BEATS_MAGIC = 0x42545631    // "BTV1"
    private const val MAX_ANALYSIS_CACHE_BYTES = 32L * 1024L * 1024L // 32 MB LRU budget

    /**
     * Fixed per-band variation multipliers in [0.6, 1.0] used by the fallback mode
     * before offline analysis finishes.
     */
    val FALLBACK_BAND_MULTIPLIERS: FloatArray = floatArrayOf(
        0.92f, 1.00f, 0.96f, 0.88f,
        0.84f, 0.90f, 0.95f, 0.86f,
        0.80f, 0.85f, 0.78f, 0.74f,
        0.70f, 0.66f, 0.63f, 0.60f
    )

    /**
     * Precomputed 17 log-spaced frequency edges from 40 Hz to 16 kHz.
     */
    val BAND_FREQ_EDGES_HZ: DoubleArray = DoubleArray(BAND_COUNT + 1) { b ->
        MIN_FREQ_HZ * (MAX_FREQ_HZ / MIN_FREQ_HZ).pow(b.toDouble() / BAND_COUNT.toDouble())
    }

    private val memoryCache = object : LruCache<String, OfflineAudioAnalysis>(16) {}
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<OfflineAudioAnalysis?>>()

    fun getCached(trackUriOrId: String): OfflineAudioAnalysis? =
        memoryCache.get(normalizeKey(trackUriOrId))

    fun deleteForTrack(context: Context, trackUriOrId: String, songId: String? = null) {
        if (trackUriOrId.isBlank()) return
        com.example.data.model.contentUriVariants(trackUriOrId).forEach { variant ->
            val norm = normalizeKey(variant)
            memoryCache.remove(norm)
            inFlight.remove(norm)?.cancel()
        }
        if (!songId.isNullOrBlank()) {
            val normId = normalizeKey(songId)
            memoryCache.remove(normId)
            inFlight.remove(normId)?.cancel()
        }
        val ids = buildSet {
            com.example.data.model.contentUriVariants(trackUriOrId).forEach { variant ->
                add(resolveSongCacheFileKey(variant))
            }
            val trailingId = trackUriOrId.trim().substringAfterLast('/')
            if (trailingId.isNotBlank() && trailingId.all { it.isDigit() }) {
                add(trailingId)
            }
            if (!songId.isNullOrBlank()) add(resolveSongCacheFileKey(songId))
        }
        for (id in ids) {
            runCatching {
                val sf = spectrumCacheFile(context, id)
                if (sf.exists()) sf.delete()
            }
            runCatching {
                val bf = beatsCacheFile(context, id)
                if (bf.exists()) bf.delete()
            }
        }
    }

    /**
     * Returns the band index (0..15) whose log-spaced frequency interval contains [freqHz].
     */
    fun bandIndexForFrequency(freqHz: Double): Int {
        val clamped = freqHz.coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ)
        for (b in 0 until BAND_COUNT) {
            if (clamped >= BAND_FREQ_EDGES_HZ[b] && clamped <= BAND_FREQ_EDGES_HZ[b + 1]) {
                return b
            }
        }
        return (BAND_COUNT - 1)
    }

    /**
     * Maps each of the 16 log-spaced bands (40 Hz..16 kHz) to inclusive FFT bin ranges `[startBin..endBin]`.
     */
    fun computeBandBinRanges(
        sampleRateHz: Int,
        fftSize: Int = FFT_SIZE
    ): Array<IntRange> {
        val df = sampleRateHz.toDouble() / fftSize.toDouble()
        val maxBin = fftSize / 2
        return Array(BAND_COUNT) { b ->
            val fLow = BAND_FREQ_EDGES_HZ[b]
            val fHigh = BAND_FREQ_EDGES_HZ[b + 1]
            val kLow = ceil(fLow / df).toInt().coerceIn(1, maxBin)
            val kHigh = floor(fHigh / df).toInt().coerceIn(1, maxBin)
            if (kLow <= kHigh) {
                kLow..kHigh
            } else {
                val fCenter = sqrt(fLow * fHigh)
                val nearest = (fCenter / df).roundToInt().coerceIn(1, maxBin)
                nearest..nearest
            }
        }
    }

    /**
     * Converts a linear FFT bin magnitude to non-negative log-magnitude, with a silence noise gate
     * so pure silence produces exactly 0f.
     */
    fun binLogMagnitude(linearMag: Float): Float {
        if (linearMag <= 1e-5f) return 0f
        return ln(1f + linearMag * 1000f)
    }

    /**
     * Computes the 16 raw mean log-magnitudes for a single FFT magnitude spectrum (`bins 0..fftSize/2`).
     */
    fun computeFrameBandLogMagnitudes(
        binMagnitudes: FloatArray,
        bandBinRanges: Array<IntRange>,
        outBandLogMags: FloatArray = FloatArray(BAND_COUNT)
    ): FloatArray {
        for (b in 0 until BAND_COUNT) {
            val range = bandBinRanges[b]
            var sum = 0f
            var count = 0
            for (k in range) {
                if (k < binMagnitudes.size) {
                    sum += binLogMagnitude(binMagnitudes[k])
                    count++
                }
            }
            outBandLogMags[b] = if (count > 0) sum / count.toFloat() else 0f
        }
        return outBandLogMags
    }

    /**
     * Analyzes an in-memory mono PCM array directly (used both by unit tests and decoded audio).
     */
    fun analyzeMonoPcm(
        monoSamples: FloatArray,
        sampleRateHz: Int,
        songId: String = "in_memory"
    ): OfflineAudioAnalysis {
        if (monoSamples.isEmpty() || sampleRateHz <= 0) {
            return OfflineAudioAnalysis.fromSpectrumAndBeats(
                songId = songId,
                spectrum = SpectrumTimeline.Empty,
                beats = emptyList()
            )
        }

        val frameCount = max(
            1,
            ((monoSamples.size.toLong() * FRAMES_PER_SECOND) / sampleRateHz.toLong()).toInt()
        )
        val bandBinRanges = computeBandBinRanges(sampleRateHz, FFT_SIZE)
        val df = sampleRateHz.toDouble() / FFT_SIZE.toDouble()
        val maxBin = FFT_SIZE / 2

        val bassStartBin = (BASS_MIN_HZ / df).toInt().coerceIn(1, maxBin)
        val bassEndBin = ceil(BASS_MAX_HZ / df).toInt().coerceIn(bassStartBin, maxBin)

        val midStartBin = (MID_MIN_HZ / df).toInt().coerceIn(1, maxBin)
        val midEndBin = ceil(MID_MAX_HZ / df).toInt().coerceIn(midStartBin, maxBin)

        val highStartBin = (HIGH_MIN_HZ / df).toInt().coerceIn(1, maxBin)
        val highEndBin = ceil(HIGH_MAX_HZ / df).toInt().coerceIn(highStartBin, maxBin)

        val rawBandFrames = Array(frameCount) { FloatArray(BAND_COUNT) }
        val bassFlux = FloatArray(frameCount)
        val midFlux = FloatArray(frameCount)
        val highFlux = FloatArray(frameCount)
        val framePeakTimeMs = LongArray(frameCount)

        val frameBuf = FloatArray(FFT_SIZE)
        val realScratch = FloatArray(FFT_SIZE)
        val imagScratch = FloatArray(FFT_SIZE)
        val magnitudes = FloatArray(maxBin + 1)
        val prevLogMags = FloatArray(maxBin + 1)

        for (f in 0 until frameCount) {
            val hopStart = ((f.toLong() * sampleRateHz.toLong()) / FRAMES_PER_SECOND.toLong())
                .toInt()
                .coerceIn(0, monoSamples.size)
            val hopEnd = (((f + 1).toLong() * sampleRateHz.toLong()) / FRAMES_PER_SECOND.toLong())
                .toInt()
                .coerceIn(hopStart, monoSamples.size)

            // Locate peak instantaneous energy inside this 50ms hop (using a short 16-sample sub-block)
            var peakSampleIdx = (hopStart + hopEnd) / 2
            var maxBlockEnergy = 0f
            var totalHopEnergy = 0f
            var blockCount = 0
            var sIdx = hopStart
            val blockSize = 16
            while (sIdx < hopEnd) {
                val bEnd = min(hopEnd, sIdx + blockSize)
                var e = 0f
                for (i in sIdx until bEnd) {
                    val v = monoSamples[i]
                    e += v * v
                }
                e /= (bEnd - sIdx).toFloat()
                totalHopEnergy += e
                blockCount++
                if (e > maxBlockEnergy) {
                    maxBlockEnergy = e
                    peakSampleIdx = (sIdx + bEnd) / 2
                }
                sIdx += blockSize
            }
            val meanBlockEnergy = if (blockCount > 0) totalHopEnergy / blockCount.toFloat() else 0f
            framePeakTimeMs[f] = ((peakSampleIdx.toDouble() * 1000.0) / sampleRateHz.toDouble()).roundToLong()

            val isTransientHop = maxBlockEnergy > 1e-6f && maxBlockEnergy >= meanBlockEnergy * 2.5f
            if (isTransientHop) {
                // Center the 2048 Hann window directly on peakSampleIdx and zero-pad outside [hopStart, hopEnd)
                // so transients near 50ms boundaries get full Hann weight without leaking into neighboring frames.
                val winStart = peakSampleIdx - (FFT_SIZE / 2)
                for (i in 0 until FFT_SIZE) {
                    val src = winStart + i
                    frameBuf[i] = if (src in hopStart until hopEnd) monoSamples[src] else 0f
                }
            } else {
                // Steady / continuous signal: read a full contiguous 2048-sample window
                val defaultStart = (hopStart + hopEnd - FFT_SIZE) / 2
                val clampedStart = defaultStart.coerceIn(0, max(0, monoSamples.size - FFT_SIZE))
                for (i in 0 until FFT_SIZE) {
                    val src = clampedStart + i
                    frameBuf[i] = if (src in monoSamples.indices) monoSamples[src] else 0f
                }
            }

            Radix2Fft.computeMagnitudes(
                inputFrame = frameBuf,
                outMagnitudes = magnitudes,
                realScratch = realScratch,
                imagScratch = imagScratch,
                n = FFT_SIZE
            )

            computeFrameBandLogMagnitudes(
                binMagnitudes = magnitudes,
                bandBinRanges = bandBinRanges,
                outBandLogMags = rawBandFrames[f]
            )

            // Rectified spectral flux in bass, mid, and high frequency ranges
            var bSum = 0f
            var mSum = 0f
            var hSum = 0f
            for (k in 1..maxBin) {
                val curLog = binLogMagnitude(magnitudes[k])
                val diff = (curLog - prevLogMags[k]).coerceAtLeast(0f)
                prevLogMags[k] = curLog
                if (k in bassStartBin..bassEndBin) bSum += diff
                if (k in midStartBin..midEndBin) mSum += diff
                if (k in highStartBin..highEndBin) hSum += diff
            }
            bassFlux[f] = bSum / (bassEndBin - bassStartBin + 1).coerceAtLeast(1).toFloat()
            midFlux[f] = mSum / (midEndBin - midStartBin + 1).coerceAtLeast(1).toFloat()
            highFlux[f] = hSum / (highEndBin - highStartBin + 1).coerceAtLeast(1).toFloat()
        }

        val packedSpectrum = normalizeSpectrumToBytes(rawBandFrames, frameCount)
        val spectrumTimeline = SpectrumTimeline(
            frameRateHz = FRAMES_PER_SECOND.toFloat(),
            frameCount = frameCount,
            packedBands = packedSpectrum
        )

        val bassBeats = detectBeatsFromFlux(
            flux = bassFlux,
            framePeakTimeMs = framePeakTimeMs,
            minSpacingMs = BASS_MIN_SPACING_MS,
            type = BeatType.BASS
        )
        val midBeats = detectBeatsFromFlux(
            flux = midFlux,
            framePeakTimeMs = framePeakTimeMs,
            minSpacingMs = MID_MIN_SPACING_MS,
            type = BeatType.MID
        )
        val highBeats = detectBeatsFromFlux(
            flux = highFlux,
            framePeakTimeMs = framePeakTimeMs,
            minSpacingMs = HIGH_MIN_SPACING_MS,
            type = BeatType.HIGH
        )

        val allBeats = (bassBeats + midBeats + highBeats).sortedBy { it.timeMs }
        return OfflineAudioAnalysis(
            songId = songId,
            spectrum = spectrumTimeline,
            beats = allBeats,
            bassBeats = bassBeats,
            midBeats = midBeats,
            highBeats = highBeats
        )
    }

    /**
     * Normalizes each of the 16 bands to 0..1 using that band's 95th percentile over the whole song
     * (clamped at 1), and packs as 16 bytes per frame (0..255).
     */
    fun normalizeSpectrumToBytes(
        rawBandFrames: Array<FloatArray>,
        frameCount: Int = rawBandFrames.size
    ): ByteArray {
        if (frameCount <= 0) return ByteArray(0)
        val p95ByBand = FloatArray(BAND_COUNT)
        val col = FloatArray(frameCount)
        for (b in 0 until BAND_COUNT) {
            for (f in 0 until frameCount) {
                col[f] = rawBandFrames[f][b]
            }
            col.sort()
            val idx95 = ((frameCount - 1) * 0.95f).toInt().coerceIn(0, frameCount - 1)
            p95ByBand[b] = col[idx95]
        }

        val maxBandP95 = p95ByBand.maxOrNull() ?: 0f
        val packed = ByteArray(frameCount * BAND_COUNT)
        if (maxBandP95 <= 1e-5f) {
            // Pure silence -> all-zero bands
            return packed
        }

        // Floor at 35% of the loudest band's 95th percentile so near-silent bands are not boosted into noise.
        val minBandCeiling = max(1e-4f, maxBandP95 * 0.35f)
        for (b in 0 until BAND_COUNT) {
            val denom = max(p95ByBand[b], minBandCeiling)
            for (f in 0 until frameCount) {
                val norm = (rawBandFrames[f][b] / denom).coerceIn(0f, 1f)
                packed[f * BAND_COUNT + b] = (norm * 255f).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return packed
    }

    /**
     * Onset detection with spectral flux and an adaptive threshold:
     * `threshold[f] = movingMean(1s) + 1.5 * movingStdDev(1s)` over a 1s (20-frame) window,
     * enforcing [minSpacingMs] between consecutive beats of the same [type].
     */
    fun detectBeatsFromFlux(
        flux: FloatArray,
        framePeakTimeMs: LongArray,
        minSpacingMs: Long,
        type: BeatType
    ): List<BeatEvent> {
        val n = flux.size
        if (n == 0) return emptyList()

        val thresholds = FloatArray(n)
        val halfWin = ADAPTIVE_WINDOW_FRAMES / 2 // 10 frames before + 10 frames after = 1s window
        for (f in 0 until n) {
            val start = max(0, f - halfWin)
            val end = min(n - 1, f + halfWin - 1)
            val count = (end - start + 1).coerceAtLeast(1)
            var sum = 0.0
            for (i in start..end) {
                sum += flux[i].toDouble()
            }
            val mean = sum / count.toDouble()
            var sqSum = 0.0
            for (i in start..end) {
                val d = flux[i].toDouble() - mean
                sqSum += d * d
            }
            val stdDev = sqrt(sqSum / count.toDouble())
            thresholds[f] = (mean + ADAPTIVE_STD_MULTIPLIER.toDouble() * stdDev).toFloat()
        }

        data class RawCandidate(val timeMs: Long, val excess: Float)

        val candidates = ArrayList<RawCandidate>()
        var lastBeatTimeMs = -minSpacingMs - 1L
        val minFluxFloor = 1e-3f

        for (f in 0 until n) {
            val cur = flux[f]
            val prev = if (f > 0) flux[f - 1] else 0f
            val next = if (f + 1 < n) flux[f + 1] else 0f
            val thresh = max(thresholds[f], minFluxFloor)

            if (cur > thresh && cur >= prev && cur >= next) {
                val tMs = framePeakTimeMs[f].coerceAtLeast(0L)
                val excess = (cur - thresholds[f]).coerceAtLeast(0f)
                if (tMs - lastBeatTimeMs >= minSpacingMs) {
                    candidates.add(RawCandidate(tMs, excess))
                    lastBeatTimeMs = tMs
                } else if (candidates.isNotEmpty() && excess > candidates.last().excess) {
                    // Replace the previous candidate within the minimum spacing window if this peak is stronger
                    val prevAcceptedTime = if (candidates.size >= 2) {
                        candidates[candidates.size - 2].timeMs
                    } else {
                        -minSpacingMs - 1L
                    }
                    if (tMs - prevAcceptedTime >= minSpacingMs) {
                        candidates[candidates.lastIndex] = RawCandidate(tMs, excess)
                        lastBeatTimeMs = tMs
                    }
                }
            }
        }

        if (candidates.isEmpty()) return emptyList()

        val sortedExcess = candidates.map { it.excess }.sorted()
        val p95Idx = ((sortedExcess.size - 1) * 0.95f).toInt().coerceIn(0, sortedExcess.lastIndex)
        val normDenom = sortedExcess[p95Idx].coerceAtLeast(1e-5f)

        return candidates.map { c ->
            BeatEvent(
                timeMs = c.timeMs,
                strength = (c.excess / normDenom).coerceIn(0.05f, 1f),
                type = type
            )
        }
    }

    /**
     * Computes or loads from disk cache (`spectrum_v1/{songId}.bin` and `beats_v1/{songId}.bin`)
     * the offline spectrum and beat lists for [trackUri].
     * Executes inside [TrackAnalysisCoordinator.runBackgroundSerialized] so it never runs in the first 3s
     * after a track starts, runs at low background thread priority, cancels on song change, and yields
     * every ~0.5s of decoded audio.
     */
    suspend fun getOrAnalyze(
        context: Context,
        trackUri: String,
        songId: String = resolveSongCacheFileKey(trackUri),
        durationHintMs: Long = 0L
    ): OfflineAudioAnalysis? {
        if (trackUri.isBlank()) return null
        val normKey = normalizeKey(trackUri)
        val cacheKey = resolveSongCacheFileKey(songId.ifBlank { trackUri })

        val fingerprint = withContext(Dispatchers.IO) {
            querySourceFingerprint(context, Uri.parse(trackUri))
        }

        memoryCache.get(normKey)?.let { cached ->
            return cached
        }

        val diskCached = withContext(Dispatchers.IO) {
            readFromDiskCache(context, cacheKey, fingerprint)
        }
        if (diskCached != null) {
            memoryCache.put(normKey, diskCached)
            return diskCached
        }

        val newDeferred = CompletableDeferred<OfflineAudioAnalysis?>()
        val existing = inFlight.putIfAbsent(normKey, newDeferred)
        if (existing != null) {
            return existing.await()
        }

        return try {
            val result = TrackAnalysisCoordinator.runBackgroundSerialized(normKey) {
                memoryCache.get(normKey)?.let { return@runBackgroundSerialized it }
                readFromDiskCache(context, cacheKey, fingerprint)?.let { fromDisk ->
                    memoryCache.put(normKey, fromDisk)
                    return@runBackgroundSerialized fromDisk
                }

                coroutineContext.ensureActive()
                val decoded = decodeStreamingSpectrumAndBeats(
                    context = context,
                    uri = Uri.parse(trackUri),
                    songId = cacheKey,
                    durationHintMs = durationHintMs
                ) {
                    TrackAnalysisCoordinator.isTrackCurrent(normKey)
                }

                coroutineContext.ensureActive()
                if (decoded != null && decoded.spectrum.frameCount > 0) {
                    memoryCache.put(normKey, decoded)
                    writeToDiskCache(context, cacheKey, fingerprint, decoded)
                    enforceLruCacheLimit(context)
                }
                decoded
            }
            newDeferred.complete(result)
            result
        } catch (ce: CancellationException) {
            newDeferred.cancel(ce)
            throw ce
        } catch (_: Throwable) {
            newDeferred.complete(null)
            null
        } finally {
            inFlight.remove(normKey, newDeferred)
        }
    }

    /**
     * Low-priority background preload for the NEXT song while [expectedCurrentTrackUri] is playing.
     * Runs serialized through [TrackAnalysisCoordinator.runPreloadSerialized] and stops promptly if
     * the playing track changes or [isStillNeeded] becomes false.
     */
    suspend fun preloadForNextTrack(
        context: Context,
        expectedCurrentTrackUri: String,
        nextTrackUri: String,
        songId: String = resolveSongCacheFileKey(nextTrackUri),
        durationHintMs: Long = 0L,
        isStillNeeded: () -> Boolean = { true }
    ) {
        if (nextTrackUri.isBlank()) return
        val normKey = normalizeKey(nextTrackUri)
        if (memoryCache.get(normKey) != null) return
        val cacheKey = resolveSongCacheFileKey(songId.ifBlank { nextTrackUri })

        val fingerprint = withContext(Dispatchers.IO) {
            querySourceFingerprint(context, Uri.parse(nextTrackUri))
        }
        val diskCached = withContext(Dispatchers.IO) {
            readFromDiskCache(context, cacheKey, fingerprint)
        }
        if (diskCached != null) {
            memoryCache.put(normKey, diskCached)
            return
        }

        TrackAnalysisCoordinator.runPreloadSerialized(
            expectedCurrentTrackUri = expectedCurrentTrackUri,
            isStillNeeded = isStillNeeded
        ) {
            if (memoryCache.get(normKey) != null) return@runPreloadSerialized
            readFromDiskCache(context, cacheKey, fingerprint)?.let { fromDisk ->
                memoryCache.put(normKey, fromDisk)
                return@runPreloadSerialized
            }
            coroutineContext.ensureActive()
            val decoded = decodeStreamingSpectrumAndBeats(
                context = context,
                uri = Uri.parse(nextTrackUri),
                songId = cacheKey,
                durationHintMs = durationHintMs
            ) {
                TrackAnalysisCoordinator.isPreloadStillValid(expectedCurrentTrackUri) && isStillNeeded()
            }
            coroutineContext.ensureActive()
            if (decoded != null && decoded.spectrum.frameCount > 0) {
                memoryCache.put(normKey, decoded)
                writeToDiskCache(context, cacheKey, fingerprint, decoded)
                enforceLruCacheLimit(context)
            }
        }
    }

    /**
     * Streaming decoder that converts decoded PCM to mono, runs the 2048-point Hann-windowed FFT
     * at 20 frames/sec without buffering the entire raw PCM song in memory, and yields every ~0.5s
     * of decoded audio.
     */
    private suspend fun decodeStreamingSpectrumAndBeats(
        context: Context,
        uri: Uri,
        songId: String,
        durationHintMs: Long,
        shouldContinue: () -> Boolean
    ): OfflineAudioAnalysis? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            val afd = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r") }.getOrNull()
            if (afd != null) {
                afd.use {
                    val len = it.declaredLength
                    if (len == 0L || len > 500L * 1024L * 1024L) {
                        return null
                    }
                    if (len < 0) {
                        extractor.setDataSource(it.fileDescriptor)
                    } else {
                        extractor.setDataSource(it.fileDescriptor, it.startOffset, len)
                    }
                }
            } else {
                extractor.setDataSource(context, uri, null)
            }

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) return null

            val mime = audioFormat.getString(MediaFormat.KEY_MIME) ?: return null
            var sampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else {
                44100
            }
            var channelCount = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            } else {
                2
            }
            var pcmEncoding = if (audioFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                audioFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            extractor.selectTrack(audioTrackIndex)
            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(audioFormat, null, null, 0)
                start()
            }

            var hopSamples = (sampleRate.toDouble() / FRAMES_PER_SECOND.toDouble()).roundToInt().coerceAtLeast(256)
            var bandBinRanges = computeBandBinRanges(sampleRate, FFT_SIZE)
            val maxBin = FFT_SIZE / 2
            var df = sampleRate.toDouble() / FFT_SIZE.toDouble()
            var bassStartBin = (BASS_MIN_HZ / df).toInt().coerceIn(1, maxBin)
            var bassEndBin = ceil(BASS_MAX_HZ / df).toInt().coerceIn(bassStartBin, maxBin)
            var midStartBin = (MID_MIN_HZ / df).toInt().coerceIn(1, maxBin)
            var midEndBin = ceil(MID_MAX_HZ / df).toInt().coerceIn(midStartBin, maxBin)
            var highStartBin = (HIGH_MIN_HZ / df).toInt().coerceIn(1, maxBin)
            var highEndBin = ceil(HIGH_MAX_HZ / df).toInt().coerceIn(highStartBin, maxBin)

            val rawBandFrames = ArrayList<FloatArray>(max(128, ((durationHintMs / 50L).toInt())))
            val bassFluxList = ArrayList<Float>(max(128, ((durationHintMs / 50L).toInt())))
            val midFluxList = ArrayList<Float>(max(128, ((durationHintMs / 50L).toInt())))
            val highFluxList = ArrayList<Float>(max(128, ((durationHintMs / 50L).toInt())))
            val peakTimesList = ArrayList<Long>(max(128, ((durationHintMs / 50L).toInt())))

            var ringCapacity = max(FFT_SIZE * 4, hopSamples * 4)
            var monoRing = FloatArray(ringCapacity)
            var ringValidCount = 0
            var totalMonoSamplesDecoded = 0L

            val frameBuf = FloatArray(FFT_SIZE)
            val realScratch = FloatArray(FFT_SIZE)
            val imagScratch = FloatArray(FFT_SIZE)
            val magnitudes = FloatArray(maxBin + 1)
            val prevLogMags = FloatArray(maxBin + 1)

            val bufferInfo = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false
            var emptyPolls = 0
            var lastYieldPtsUs = 0L
            val maxTotalFrames = 36_000 // up to 30 min at 20 fps

            while (!sawOutputEos && emptyPolls < 400 && rawBandFrames.size < maxTotalFrames &&
                shouldContinue() && !Thread.currentThread().isInterrupted
            ) {
                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(4_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                sawInputEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 4_000L)
                when {
                    outIdx >= 0 -> {
                        emptyPolls = 0
                        val outBuf = codec.getOutputBuffer(outIdx)
                        val ptsUs = bufferInfo.presentationTimeUs.coerceAtLeast(0L)
                        if (outBuf != null && bufferInfo.size > 0) {
                            val appended = appendDecodedMonoPcm(
                                buffer = outBuf,
                                offset = bufferInfo.offset,
                                size = bufferInfo.size,
                                channelCount = channelCount,
                                pcmEncoding = pcmEncoding,
                                destRing = monoRing,
                                currentValid = ringValidCount
                            )
                            monoRing = appended.first
                            ringCapacity = monoRing.size
                            val addedSamples = appended.second - ringValidCount
                            ringValidCount = appended.second

                            while (ringValidCount >= max(FFT_SIZE, hopSamples) && rawBandFrames.size < maxTotalFrames) {
                                val frameStartGlobalSample = totalMonoSamplesDecoded
                                var peakLocalIdx = hopSamples / 2
                                var maxBlockE = 0f
                                var sumBlockE = 0f
                                var blocks = 0
                                var s = 0
                                val blockSz = 16
                                while (s < hopSamples) {
                                    val bEnd = min(hopSamples, s + blockSz)
                                    var e = 0f
                                    for (i in s until bEnd) {
                                        val v = monoRing[i]
                                        e += v * v
                                    }
                                    e /= (bEnd - s).toFloat()
                                    sumBlockE += e
                                    blocks++
                                    if (e > maxBlockE) {
                                        maxBlockE = e
                                        peakLocalIdx = (s + bEnd) / 2
                                    }
                                    s += blockSz
                                }
                                val meanBlockE = if (blocks > 0) sumBlockE / blocks.toFloat() else 0f
                                val peakGlobalSample = frameStartGlobalSample + peakLocalIdx
                                val peakTimeMs = ((peakGlobalSample.toDouble() * 1000.0) / sampleRate.toDouble()).roundToLong()
                                peakTimesList.add(peakTimeMs)

                                val isTransient = maxBlockE > 1e-6f && maxBlockE >= meanBlockE * 2.5f
                                if (isTransient) {
                                    val winStart = peakLocalIdx - (FFT_SIZE / 2)
                                    for (i in 0 until FFT_SIZE) {
                                        val src = winStart + i
                                        frameBuf[i] = if (src in 0 until hopSamples) monoRing[src] else 0f
                                    }
                                } else {
                                    for (i in 0 until FFT_SIZE) {
                                        frameBuf[i] = monoRing[i]
                                    }
                                }

                                Radix2Fft.computeMagnitudes(
                                    inputFrame = frameBuf,
                                    outMagnitudes = magnitudes,
                                    realScratch = realScratch,
                                    imagScratch = imagScratch,
                                    n = FFT_SIZE
                                )

                                val bandLogMags = FloatArray(BAND_COUNT)
                                computeFrameBandLogMagnitudes(
                                    binMagnitudes = magnitudes,
                                    bandBinRanges = bandBinRanges,
                                    outBandLogMags = bandLogMags
                                )
                                rawBandFrames.add(bandLogMags)

                                var bSum = 0f
                                var mSum = 0f
                                var hSum = 0f
                                for (k in 1..maxBin) {
                                    val curLog = binLogMagnitude(magnitudes[k])
                                    val diff = (curLog - prevLogMags[k]).coerceAtLeast(0f)
                                    prevLogMags[k] = curLog
                                    if (k in bassStartBin..bassEndBin) bSum += diff
                                    if (k in midStartBin..midEndBin) mSum += diff
                                    if (k in highStartBin..highEndBin) hSum += diff
                                }
                                bassFluxList.add(bSum / (bassEndBin - bassStartBin + 1).coerceAtLeast(1).toFloat())
                                midFluxList.add(mSum / (midEndBin - midStartBin + 1).coerceAtLeast(1).toFloat())
                                highFluxList.add(hSum / (highEndBin - highStartBin + 1).coerceAtLeast(1).toFloat())

                                // Shift ring by hopSamples
                                val rem = ringValidCount - hopSamples
                                if (rem > 0) {
                                    System.arraycopy(monoRing, hopSamples, monoRing, 0, rem)
                                }
                                ringValidCount = rem
                                totalMonoSamplesDecoded += hopSamples.toLong()
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawOutputEos = true
                        }
                        // Yield and pause on user scroll/drag every ~0.5s of decoded audio
                        if (ptsUs - lastYieldPtsUs >= 500_000L) {
                            lastYieldPtsUs = ptsUs
                            TrackAnalysisCoordinator.checkpoint()
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                            hopSamples = (sampleRate.toDouble() / FRAMES_PER_SECOND.toDouble()).roundToInt().coerceAtLeast(256)
                            bandBinRanges = computeBandBinRanges(sampleRate, FFT_SIZE)
                            df = sampleRate.toDouble() / FFT_SIZE.toDouble()
                            bassStartBin = (BASS_MIN_HZ / df).toInt().coerceIn(1, maxBin)
                            bassEndBin = ceil(BASS_MAX_HZ / df).toInt().coerceIn(bassStartBin, maxBin)
                            midStartBin = (MID_MIN_HZ / df).toInt().coerceIn(1, maxBin)
                            midEndBin = ceil(MID_MAX_HZ / df).toInt().coerceIn(midStartBin, maxBin)
                            highStartBin = (HIGH_MIN_HZ / df).toInt().coerceIn(1, maxBin)
                            highEndBin = ceil(HIGH_MAX_HZ / df).toInt().coerceIn(highStartBin, maxBin)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        emptyPolls++
                        yield()
                    }
                }
            }

            if (!shouldContinue() || rawBandFrames.isEmpty()) return null

            val frameCount = rawBandFrames.size
            val framesArray = rawBandFrames.toTypedArray()
            val packedSpectrum = normalizeSpectrumToBytes(framesArray, frameCount)
            val spectrum = SpectrumTimeline(
                frameRateHz = FRAMES_PER_SECOND.toFloat(),
                frameCount = frameCount,
                packedBands = packedSpectrum
            )

            val peakTimes = LongArray(frameCount) { peakTimesList[it] }
            val bassBeats = detectBeatsFromFlux(
                flux = FloatArray(frameCount) { bassFluxList[it] },
                framePeakTimeMs = peakTimes,
                minSpacingMs = BASS_MIN_SPACING_MS,
                type = BeatType.BASS
            )
            val midBeats = detectBeatsFromFlux(
                flux = FloatArray(frameCount) { midFluxList[it] },
                framePeakTimeMs = peakTimes,
                minSpacingMs = MID_MIN_SPACING_MS,
                type = BeatType.MID
            )
            val highBeats = detectBeatsFromFlux(
                flux = FloatArray(frameCount) { highFluxList[it] },
                framePeakTimeMs = peakTimes,
                minSpacingMs = HIGH_MIN_SPACING_MS,
                type = BeatType.HIGH
            )
            val allBeats = (bassBeats + midBeats + highBeats).sortedBy { it.timeMs }
            OfflineAudioAnalysis(
                songId = songId,
                spectrum = spectrum,
                beats = allBeats,
                bassBeats = bassBeats,
                midBeats = midBeats,
                highBeats = highBeats
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun appendDecodedMonoPcm(
        buffer: ByteBuffer,
        offset: Int,
        size: Int,
        channelCount: Int,
        pcmEncoding: Int,
        destRing: FloatArray,
        currentValid: Int
    ): Pair<FloatArray, Int> {
        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val end = (offset + size).coerceAtMost(dup.capacity())
        val isFloat = pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val channels = channelCount.coerceAtLeast(1)
        val bytesPerFrame = channels * bytesPerSample
        val frameCount = (end - offset) / bytesPerFrame
        if (frameCount <= 0) return destRing to currentValid

        var ring = destRing
        val needed = currentValid + frameCount
        if (needed > ring.size) {
            val newSize = max(needed, ring.size * 2)
            ring = ring.copyOf(newSize)
        }

        var writeIdx = currentValid
        var pos = offset
        val invChannels = 1f / channels.toFloat()
        while (pos + bytesPerFrame <= end) {
            var monoSum = 0f
            if (isFloat) {
                for (c in 0 until channels) {
                    monoSum += dup.getFloat(pos + c * 4).coerceIn(-1f, 1f)
                }
            } else {
                for (c in 0 until channels) {
                    monoSum += dup.getShort(pos + c * 2).toFloat() / 32768f
                }
            }
            ring[writeIdx++] = monoSum * invChannels
            pos += bytesPerFrame
        }
        return ring to writeIdx
    }

    data class SourceFingerprint(
        val sizeBytes: Long,
        val lastModifiedSec: Long
    )

    fun querySourceFingerprint(context: Context, uri: Uri): SourceFingerprint {
        if (uri.scheme == "file") {
            val file = uri.path?.let(::File)
            if (file != null && file.exists()) {
                return SourceFingerprint(file.length(), file.lastModified() / 1000L)
            }
        }
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else -1L
                    val mod = if (modIdx >= 0) cursor.getLong(modIdx) else -1L
                    if (size > 0L || mod > 0L) {
                        return SourceFingerprint(size, mod)
                    }
                }
            }
        }
        val length = runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        }.getOrDefault(-1L)
        return SourceFingerprint(length, 0L)
    }

    fun spectrumCacheFile(context: Context, songId: String): File {
        val safeKey = resolveSongCacheFileKey(songId)
        return File(File(context.filesDir, SPECTRUM_CACHE_DIR), "$safeKey.bin")
    }

    fun beatsCacheFile(context: Context, songId: String): File {
        val safeKey = resolveSongCacheFileKey(songId)
        return File(File(context.filesDir, BEATS_CACHE_DIR), "$safeKey.bin")
    }

    fun writeToDiskCache(
        context: Context,
        songId: String,
        fingerprint: SourceFingerprint,
        analysis: OfflineAudioAnalysis
    ) {
        val specFile = spectrumCacheFile(context, songId)
        val beatFile = beatsCacheFile(context, songId)
        runCatching {
            specFile.parentFile?.mkdirs()
            val tmpSpec = File(specFile.parentFile, "${specFile.name}.tmp")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmpSpec))).use { dos ->
                dos.writeInt(SPECTRUM_MAGIC)
                dos.writeLong(fingerprint.sizeBytes)
                dos.writeLong(fingerprint.lastModifiedSec)
                dos.writeInt(analysis.spectrum.frameCount)
                dos.write(analysis.spectrum.packedBands)
            }
            if (specFile.exists()) specFile.delete()
            tmpSpec.renameTo(specFile)
        }
        runCatching {
            beatFile.parentFile?.mkdirs()
            val tmpBeat = File(beatFile.parentFile, "${beatFile.name}.tmp")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmpBeat))).use { dos ->
                dos.writeInt(BEATS_MAGIC)
                dos.writeLong(fingerprint.sizeBytes)
                dos.writeLong(fingerprint.lastModifiedSec)
                dos.writeInt(analysis.beats.size)
                for (beat in analysis.beats) {
                    dos.writeLong(beat.timeMs)
                    dos.writeFloat(beat.strength)
                    dos.writeByte(beat.type.code)
                }
            }
            if (beatFile.exists()) beatFile.delete()
            tmpBeat.renameTo(beatFile)
        }
    }

    fun readFromDiskCache(
        context: Context,
        songId: String,
        fingerprint: SourceFingerprint
    ): OfflineAudioAnalysis? {
        val specFile = spectrumCacheFile(context, songId)
        val beatFile = beatsCacheFile(context, songId)
        if (!specFile.exists() || !beatFile.exists()) return null

        return runCatching {
            val spectrum = DataInputStream(BufferedInputStream(FileInputStream(specFile))).use { dis ->
                val magic = dis.readInt()
                if (magic != SPECTRUM_MAGIC) return@use null
                val cachedSize = dis.readLong()
                val cachedMod = dis.readLong()
                if (!fingerprintMatches(cachedSize, cachedMod, fingerprint)) return@use null
                val frameCount = dis.readInt()
                if (frameCount <= 0 || frameCount > 100_000) return@use null
                val byteCount = frameCount * BAND_COUNT
                val bytes = ByteArray(byteCount)
                dis.readFully(bytes)
                SpectrumTimeline(
                    frameRateHz = FRAMES_PER_SECOND.toFloat(),
                    frameCount = frameCount,
                    packedBands = bytes
                )
            } ?: return null

            val beats = DataInputStream(BufferedInputStream(FileInputStream(beatFile))).use { dis ->
                val magic = dis.readInt()
                if (magic != BEATS_MAGIC) return@use null
                val cachedSize = dis.readLong()
                val cachedMod = dis.readLong()
                if (!fingerprintMatches(cachedSize, cachedMod, fingerprint)) return@use null
                val count = dis.readInt()
                if (count < 0 || count > 200_000) return@use null
                List(count) {
                    val timeMs = dis.readLong()
                    val strength = dis.readFloat().coerceIn(0f, 1f)
                    val type = BeatType.fromCode(dis.readByte().toInt())
                    BeatEvent(timeMs = timeMs, strength = strength, type = type)
                }
            } ?: return null

            val now = System.currentTimeMillis()
            runCatching { specFile.setLastModified(now) }
            runCatching { beatFile.setLastModified(now) }

            OfflineAudioAnalysis.fromSpectrumAndBeats(
                songId = resolveSongCacheFileKey(songId),
                spectrum = spectrum,
                beats = beats
            )
        }.getOrNull()
    }

    private fun fingerprintMatches(
        cachedSize: Long,
        cachedMod: Long,
        current: SourceFingerprint
    ): Boolean {
        if (current.sizeBytes > 0L && cachedSize > 0L && current.sizeBytes != cachedSize) {
            return false
        }
        if (current.lastModifiedSec > 0L && cachedMod > 0L && current.lastModifiedSec != cachedMod) {
            return false
        }
        return true
    }

    fun enforceLruCacheLimit(
        context: Context,
        maxTotalBytes: Long = MAX_ANALYSIS_CACHE_BYTES
    ) {
        runCatching {
            val dirs = listOf(
                File(context.filesDir, SPECTRUM_CACHE_DIR),
                File(context.filesDir, BEATS_CACHE_DIR),
                File(context.filesDir, "waveforms"),
                File(context.filesDir, "envelopes")
            )
            val allFiles = dirs
                .filter { it.exists() && it.isDirectory }
                .flatMap { it.listFiles()?.toList().orEmpty() }
                .filter { it.isFile }
                .sortedBy { it.lastModified() }

            var totalBytes = allFiles.sumOf { it.length() }
            for (file in allFiles) {
                if (totalBytes <= maxTotalBytes) break
                val len = file.length()
                if (file.delete()) {
                    totalBytes -= len
                }
            }
        }
    }

    /**
     * Resolves a clean `{songId}` filename stem for `spectrum_v1/{songId}.bin` and `beats_v1/{songId}.bin`.
     * - For MediaStore URIs (`content://media/external/audio/media/1234`), uses the trailing ID or sanitized stem.
     * - For explicit songId strings (`"1234"`, `"song_abc"`), preserves the ID directly.
     */
    fun resolveSongCacheFileKey(songIdOrUri: String): String {
        val trimmed = songIdOrUri.trim()
        if (trimmed.isEmpty()) return "unknown"
        val mediaSuffix = trimmed.substringAfterLast('/')
        if (trimmed.startsWith("content://media/") && mediaSuffix.all { it.isDigit() } && mediaSuffix.isNotEmpty()) {
            return mediaSuffix
        }
        val sanitized = trimmed.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (sanitized.length <= 96) sanitized else sanitized.takeLast(96)
    }

    private fun normalizeKey(key: String): String =
        com.example.data.model.canonicalTrackUri(key)
}
