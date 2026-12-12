package com.example.data.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.coroutines.coroutineContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Full-song precomputed RMS loudness envelope sampled at 20 Hz (50ms buckets),
 * normalized to 0..1 with 50ms attack / 250ms release exponential smoothing.
 */
@Immutable
class LoudnessEnvelope(
    val sampleRateHz: Float = 20f,
    val samples: FloatArray
) {
    fun sampleAt(positionMs: Long): Float {
        if (samples.isEmpty()) return 0f
        val exactIndex = (positionMs.coerceAtLeast(0L) * sampleRateHz) / 1000f
        val i0 = exactIndex.toInt().coerceIn(0, samples.lastIndex)
        val i1 = (i0 + 1).coerceAtMost(samples.lastIndex)
        val frac = (exactIndex - i0).coerceIn(0f, 1f)
        return (samples[i0] + (samples[i1] - samples[i0]) * frac).coerceIn(0f, 1f)
    }

    companion object {
        val Empty = LoudnessEnvelope(samples = FloatArray(0))
    }
}

/**
 * Real loudness RMS waveform analyzer + full-song 20Hz loudness envelope & binary disk caches.
 * - `getOrAnalyze`: computes normalized RMS peaks into 60 bars (0.08f..1.0f), cached to `filesDir/waveforms/`.
 * - `getOrComputeEnvelope`: decodes the entire song into 20 RMS samples/sec (50ms attack, 250ms release),
 *   normalized 0..1, cached to `filesDir/envelopes/`.
 */
object WaveformAnalyzer {

    const val BAR_COUNT = 60
    const val ENVELOPE_HZ = 20f
    private const val ENVELOPE_BUCKET_US = 50_000L
    private const val MAX_ENVELOPE_BUCKETS = 36_000 // up to 30 min at 20Hz

    private val memoryCache = object : LruCache<String, FloatArray>(64) {}
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<FloatArray>>()

    private val envelopeMemoryCache = object : LruCache<String, LoudnessEnvelope>(24) {}
    private val envelopeInFlight = ConcurrentHashMap<String, CompletableDeferred<LoudnessEnvelope>>()

    fun getCached(trackUri: String): FloatArray? = memoryCache.get(normalizeKey(trackUri))

    fun getCachedEnvelope(trackUri: String): LoudnessEnvelope? =
        envelopeMemoryCache.get(normalizeKey(trackUri))

    fun deleteForTrack(context: Context, trackUri: String, songId: String? = null) {
        if (trackUri.isBlank()) return
        com.example.data.model.contentUriVariants(trackUri).forEach { variant ->
            val norm = normalizeKey(variant)
            memoryCache.remove(norm)
            envelopeMemoryCache.remove(norm)
            inFlight.remove(norm)?.cancel()
            envelopeInFlight.remove(norm)?.cancel()
            runCatching {
                val wf = cacheFile(context, "waveforms", norm, ".bin")
                if (wf.exists()) wf.delete()
            }
            runCatching {
                val env = cacheFile(context, "envelopes", norm, "_20hz.bin")
                if (env.exists()) env.delete()
            }
        }
        AudioFftSpectrumBeatAnalyzer.deleteForTrack(context, trackUri, songId)
    }

    suspend fun getOrAnalyze(context: Context, trackUri: String): FloatArray {
        val normKey = normalizeKey(trackUri)
        memoryCache.get(normKey)?.let { return it }

        val existingDisk = withContext(Dispatchers.IO) {
            readDiskCache(cacheFile(context, "waveforms", normKey, ".bin"))
        }
        if (existingDisk != null) {
            memoryCache.put(normKey, existingDisk)
            return existingDisk
        }

        val newDeferred = CompletableDeferred<FloatArray>()
        val existing = inFlight.putIfAbsent(normKey, newDeferred)
        if (existing != null) {
            return existing.await()
        }

        return try {
            val result = TrackAnalysisCoordinator.runBackgroundSerialized(normKey) {
                memoryCache.get(normKey)?.let { return@runBackgroundSerialized it }
                val diskFile = cacheFile(context, "waveforms", normKey, ".bin")
                readDiskCache(diskFile)?.let { cached ->
                    memoryCache.put(normKey, cached)
                    return@runBackgroundSerialized cached
                }

                coroutineContext.ensureActive()
                val peaks = decodeRealRmsPeaks(context, Uri.parse(trackUri)) {
                    TrackAnalysisCoordinator.isTrackCurrent(normKey)
                } ?: decodeFallbackStreamPeaks(context, Uri.parse(trackUri))
                    ?: FloatArray(BAR_COUNT) { 0.35f }

                coroutineContext.ensureActive()
                val normalized = normalizePeaks(peaks)
                memoryCache.put(normKey, normalized)
                writeDiskCache(diskFile, normalized)
                normalized
            } ?: FloatArray(BAR_COUNT) { 0.35f }
            newDeferred.complete(result)
            result
        } catch (ce: CancellationException) {
            newDeferred.cancel(ce)
            throw ce
        } catch (_: Throwable) {
            val fallback = FloatArray(BAR_COUNT) { 0.35f }
            newDeferred.complete(fallback)
            fallback
        } finally {
            inFlight.remove(normKey, newDeferred)
        }
    }

    /**
     * Computes or loads from cache the full-song 20Hz (50ms) loudness envelope:
     * RMS over each 50ms window -> normalized 0..1 -> smoothed with 50ms attack / 250ms release.
     */
    suspend fun getOrComputeEnvelope(
        context: Context,
        trackUri: String,
        durationHintMs: Long = 0L
    ): LoudnessEnvelope {
        val normKey = normalizeKey(trackUri)
        envelopeMemoryCache.get(normKey)?.let { return it }

        val existingDisk = withContext(Dispatchers.IO) {
            readEnvelopeDiskCache(cacheFile(context, "envelopes", normKey, "_20hz.bin"))
        }
        if (existingDisk != null) {
            envelopeMemoryCache.put(normKey, existingDisk)
            return existingDisk
        }

        val newDeferred = CompletableDeferred<LoudnessEnvelope>()
        val existing = envelopeInFlight.putIfAbsent(normKey, newDeferred)
        if (existing != null) {
            return existing.await()
        }

        return try {
            val result = TrackAnalysisCoordinator.runBackgroundSerialized(normKey) {
                envelopeMemoryCache.get(normKey)?.let { return@runBackgroundSerialized it }
                val diskFile = cacheFile(context, "envelopes", normKey, "_20hz.bin")
                readEnvelopeDiskCache(diskFile)?.let { cached ->
                    envelopeMemoryCache.put(normKey, cached)
                    return@runBackgroundSerialized cached
                }

                coroutineContext.ensureActive()
                val rawBuckets = decodeFullSong20HzRms(context, Uri.parse(trackUri), durationHintMs) {
                    TrackAnalysisCoordinator.isTrackCurrent(normKey)
                } ?: decodeFallbackStream20Hz(context, Uri.parse(trackUri), durationHintMs)
                    ?: FloatArray(0)

                coroutineContext.ensureActive()
                val smoothed = if (rawBuckets.isNotEmpty()) {
                    normalizeAndSmoothEnvelope(rawBuckets)
                } else {
                    FloatArray(0)
                }
                val envelope = LoudnessEnvelope(sampleRateHz = ENVELOPE_HZ, samples = smoothed)
                if (smoothed.isNotEmpty()) {
                    envelopeMemoryCache.put(normKey, envelope)
                    writeEnvelopeDiskCache(diskFile, smoothed)
                }
                envelope
            } ?: LoudnessEnvelope.Empty
            newDeferred.complete(result)
            result
        } catch (ce: CancellationException) {
            newDeferred.cancel(ce)
            throw ce
        } catch (_: Throwable) {
            newDeferred.complete(LoudnessEnvelope.Empty)
            LoudnessEnvelope.Empty
        } finally {
            envelopeInFlight.remove(normKey, newDeferred)
        }
    }

    /**
     * Low-priority background preload of the 20Hz loudness envelope for the NEXT song while
     * [expectedCurrentTrackUri] is playing. Runs serialized through [TrackAnalysisCoordinator.runPreloadSerialized].
     */
    suspend fun preloadEnvelopeForNextTrack(
        context: Context,
        expectedCurrentTrackUri: String,
        nextTrackUri: String,
        durationHintMs: Long = 0L,
        isStillNeeded: () -> Boolean = { true }
    ) {
        if (nextTrackUri.isBlank()) return
        val normKey = normalizeKey(nextTrackUri)
        if (envelopeMemoryCache.get(normKey) != null) return

        val existingDisk = withContext(Dispatchers.IO) {
            readEnvelopeDiskCache(cacheFile(context, "envelopes", normKey, "_20hz.bin"))
        }
        if (existingDisk != null) {
            envelopeMemoryCache.put(normKey, existingDisk)
            return
        }

        TrackAnalysisCoordinator.runPreloadSerialized(
            expectedCurrentTrackUri = expectedCurrentTrackUri,
            isStillNeeded = isStillNeeded
        ) {
            if (envelopeMemoryCache.get(normKey) != null) return@runPreloadSerialized
            val diskFile = cacheFile(context, "envelopes", normKey, "_20hz.bin")
            readEnvelopeDiskCache(diskFile)?.let { cached ->
                envelopeMemoryCache.put(normKey, cached)
                return@runPreloadSerialized
            }
            coroutineContext.ensureActive()
            val rawBuckets = decodeFullSong20HzRms(context, Uri.parse(nextTrackUri), durationHintMs) {
                TrackAnalysisCoordinator.isPreloadStillValid(expectedCurrentTrackUri) && isStillNeeded()
            } ?: decodeFallbackStream20Hz(context, Uri.parse(nextTrackUri), durationHintMs)
                ?: FloatArray(0)
            coroutineContext.ensureActive()
            if (rawBuckets.isNotEmpty()) {
                val smoothed = normalizeAndSmoothEnvelope(rawBuckets)
                val envelope = LoudnessEnvelope(sampleRateHz = ENVELOPE_HZ, samples = smoothed)
                envelopeMemoryCache.put(normKey, envelope)
                writeEnvelopeDiskCache(diskFile, smoothed)
            }
        }
    }

    /**
     * Decodes actual PCM audio frames using MediaExtractor + MediaCodec across the entire track,
     * accumulating RMS into 50ms (20Hz) buckets.
     */
    private suspend fun decodeFullSong20HzRms(
        context: Context,
        uri: Uri,
        durationHintMs: Long,
        shouldContinue: () -> Boolean
    ): FloatArray? {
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
            val durationUs = when {
                audioFormat.containsKey(MediaFormat.KEY_DURATION) -> audioFormat.getLong(MediaFormat.KEY_DURATION)
                durationHintMs > 0L -> durationHintMs * 1000L
                else -> 240_000_000L
            }
            val bucketCount = ((durationUs / ENVELOPE_BUCKET_US).toInt() + 2).coerceIn(20, MAX_ENVELOPE_BUCKETS)

            var streamSampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else {
                44100
            }
            var streamChannels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            } else {
                2
            }
            var streamPcmEncoding = if (audioFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                audioFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            extractor.selectTrack(audioTrackIndex)
            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(audioFormat, null, null, 0)
                start()
            }

            val sumSquares = DoubleArray(bucketCount)
            val sampleCounts = IntArray(bucketCount)
            val bufferInfo = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false
            var emptyPolls = 0
            var maxSeenBucket = 0
            var lastYieldPtsUs = 0L

            while (!sawOutputEos && emptyPolls < 400 && shouldContinue() && !Thread.currentThread().isInterrupted) {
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
                            val lastBucket = accumulatePcmInto50msBuckets(
                                buffer = outBuf,
                                offset = bufferInfo.offset,
                                size = bufferInfo.size,
                                ptsUs = ptsUs,
                                sampleRateHz = streamSampleRate,
                                channelCount = streamChannels,
                                pcmEncoding = streamPcmEncoding,
                                sumSquares = sumSquares,
                                sampleCounts = sampleCounts
                            )
                            if (lastBucket > maxSeenBucket) maxSeenBucket = lastBucket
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
                            streamSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            streamChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            streamPcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        emptyPolls++
                        yield()
                    }
                }
            }

            val finalLength = (maxSeenBucket + 1).coerceIn(1, bucketCount)
            var populated = 0
            val rms = FloatArray(finalLength)
            for (i in 0 until finalLength) {
                val c = sampleCounts[i]
                if (c > 0) {
                    rms[i] = sqrt(sumSquares[i] / c.toDouble()).toFloat()
                    populated++
                }
            }
            if (!shouldContinue() || populated < 4) return null

            // Linearly fill any tiny gaps cleanly
            var lastVal = rms.firstOrNull { it > 0f } ?: 0f
            for (i in 0 until finalLength) {
                if (sampleCounts[i] > 0) {
                    lastVal = rms[i]
                } else {
                    rms[i] = lastVal
                }
            }
            rms
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun accumulatePcmInto50msBuckets(
        buffer: java.nio.ByteBuffer,
        offset: Int,
        size: Int,
        ptsUs: Long,
        sampleRateHz: Int,
        channelCount: Int,
        pcmEncoding: Int,
        sumSquares: DoubleArray,
        sampleCounts: IntArray
    ): Int {
        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val end = (offset + size).coerceAtMost(dup.capacity())
        val isFloat = pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val bytesPerFrame = (channelCount * bytesPerSample).coerceAtLeast(bytesPerSample)
        val usPerFrame = 1_000_000.0 / sampleRateHz.toDouble()
        val maxIdx = sumSquares.lastIndex

        var pos = offset
        var frameIdx = 0
        var lastBucket = 0
        val frameStride = 2
        val byteStep = bytesPerFrame * frameStride
        while (pos + (bytesPerSample - 1) < end) {
            val sampleUs = ptsUs + (frameIdx * usPerFrame).toLong()
            val bucket = (sampleUs / ENVELOPE_BUCKET_US).toInt().coerceIn(0, maxIdx)
            val s = if (isFloat) {
                dup.getFloat(pos).toDouble().coerceIn(-1.0, 1.0)
            } else {
                dup.getShort(pos).toDouble() / 32768.0
            }
            sumSquares[bucket] += s * s
            sampleCounts[bucket] += 1
            if (bucket > lastBucket) lastBucket = bucket
            pos += byteStep
            frameIdx += frameStride
        }
        return lastBucket
    }

    private fun decodeFallbackStream20Hz(
        context: Context,
        uri: Uri,
        durationHintMs: Long
    ): FloatArray? {
        val targetBuckets = ((durationHintMs.coerceAtLeast(10_000L) * ENVELOPE_HZ) / 1000f)
            .toInt()
            .coerceIn(40, MAX_ENVELOPE_BUCKETS)
        return runCatching {
            val rawPeaks = decodeFallbackStreamPeaks(context, uri) ?: return@runCatching null
            FloatArray(targetBuckets) { idx ->
                val srcPos = (idx.toFloat() / targetBuckets) * (rawPeaks.size - 1)
                val i0 = srcPos.toInt().coerceIn(0, rawPeaks.lastIndex)
                val i1 = (i0 + 1).coerceAtMost(rawPeaks.lastIndex)
                val f = srcPos - i0
                rawPeaks[i0] + (rawPeaks[i1] - rawPeaks[i0]) * f
            }
        }.getOrNull()
    }

    /**
     * Normalizes raw 20Hz RMS buckets to 0..1 (using p98 ceiling + gentle noise floor)
     * and applies exponential envelope smoothing: 50ms attack, 250ms release.
     */
    private fun normalizeAndSmoothEnvelope(raw: FloatArray): FloatArray {
        if (raw.isEmpty()) return raw
        val sorted = raw.copyOf().also { it.sort() }
        val p98Idx = ((sorted.size - 1) * 0.98f).toInt().coerceIn(0, sorted.lastIndex)
        val p10Idx = ((sorted.size - 1) * 0.10f).toInt().coerceIn(0, sorted.lastIndex)
        val high = sorted[p98Idx].coerceAtLeast(1e-5f)
        val floor = sorted[p10Idx] * 0.5f
        val span = (high - floor).coerceAtLeast(high * 0.35f).coerceAtLeast(1e-5f)

        // Exact RC coefficients for dt = 50ms
        val attackAlpha = (1f - exp(-50f / 50f))   // ~0.6321f (50ms attack)
        val releaseAlpha = (1f - exp(-50f / 250f)) // ~0.1813f (250ms release)

        val out = FloatArray(raw.size)
        var env = 0f
        for (i in raw.indices) {
            val linear = ((raw[i] - floor) / span).coerceIn(0f, 1f)
            val curved = linear.toDouble().pow(0.85).toFloat().coerceIn(0f, 1f)
            val alpha = if (curved >= env) attackAlpha else releaseAlpha
            env += alpha * (curved - env)
            out[i] = env.coerceIn(0f, 1f)
        }
        return out
    }

    /**
     * Decodes actual PCM audio frames using MediaExtractor + MediaCodec and computes per-bucket
     * RMS loudness across 60 evenly spaced buckets across the song's duration.
     */
    private suspend fun decodeRealRmsPeaks(
        context: Context,
        uri: Uri,
        shouldContinue: () -> Boolean
    ): FloatArray? {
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
            val durationUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                audioFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }

            extractor.selectTrack(audioTrackIndex)
            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(audioFormat, null, null, 0)
                start()
            }

            val sumSquares = DoubleArray(BAR_COUNT)
            val sampleCounts = LongArray(BAR_COUNT)
            val bufferInfo = MediaCodec.BufferInfo()

            if (durationUs > 8_000_000L) {
                val bucketDurationUs = durationUs.toDouble() / BAR_COUNT.toDouble()
                for (bucket in 0 until BAR_COUNT) {
                    if (!shouldContinue() || Thread.currentThread().isInterrupted) return null
                    if (bucket > 0 && bucket % 2 == 0) TrackAnalysisCoordinator.checkpoint()
                    val targetUs = ((bucket + 0.35) * bucketDurationUs).toLong()
                        .coerceIn(0L, max(0L, durationUs - 50_000L))
                    extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    codec.flush()

                    var inputFramesFed = 0
                    var pcmBuffersDecoded = 0
                    var attempts = 0
                    while (pcmBuffersDecoded < 3 && attempts < 14) {
                        attempts++
                        if (inputFramesFed < 5) {
                            val inIdx = codec.dequeueInputBuffer(8_000L)
                            if (inIdx >= 0) {
                                val inBuf = codec.getInputBuffer(inIdx)
                                if (inBuf != null) {
                                    val size = extractor.readSampleData(inBuf, 0)
                                    if (size < 0) {
                                        codec.queueInputBuffer(
                                            inIdx, 0, 0, 0L,
                                            MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                        )
                                        inputFramesFed = 5
                                    } else {
                                        val pts = extractor.sampleTime
                                        codec.queueInputBuffer(inIdx, 0, size, pts, 0)
                                        extractor.advance()
                                        inputFramesFed++
                                    }
                                }
                            }
                        }

                        val outIdx = codec.dequeueOutputBuffer(bufferInfo, 8_000L)
                        if (outIdx >= 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                accumulatePcm16Rms(
                                    outBuf,
                                    bufferInfo.offset,
                                    bufferInfo.size,
                                    sumSquares,
                                    sampleCounts,
                                    bucket
                                )
                                pcmBuffersDecoded++
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            } else {
                val effectiveDurationUs = if (durationUs > 0L) durationUs else 180_000_000L
                var sawInputEos = false
                var sawOutputEos = false
                var totalDecodedBuffers = 0
                var lastYieldPtsUs = 0L
                while (!sawOutputEos && totalDecodedBuffers < 4000 && shouldContinue() && !Thread.currentThread().isInterrupted) {
                    if (!sawInputEos) {
                        val inIdx = codec.dequeueInputBuffer(8_000L)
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
                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 8_000L)
                    if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        val ptsUs = bufferInfo.presentationTimeUs.coerceAtLeast(0L)
                        if (outBuf != null && bufferInfo.size > 0) {
                            val frac = (ptsUs.toDouble() / effectiveDurationUs.toDouble())
                                .coerceIn(0.0, 0.9999)
                            val bucket = (frac * BAR_COUNT).toInt().coerceIn(0, BAR_COUNT - 1)
                            accumulatePcm16Rms(
                                outBuf,
                                bufferInfo.offset,
                                bufferInfo.size,
                                sumSquares,
                                sampleCounts,
                                bucket
                            )
                            totalDecodedBuffers++
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawOutputEos = true
                        }
                        if (ptsUs - lastYieldPtsUs >= 500_000L) {
                            lastYieldPtsUs = ptsUs
                            yield()
                        }
                    } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && sawInputEos) {
                        break
                    }
                }
            }

            var populated = 0
            val rms = FloatArray(BAR_COUNT)
            for (i in 0 until BAR_COUNT) {
                if (sampleCounts[i] > 0L) {
                    rms[i] = sqrt(sumSquares[i] / sampleCounts[i].toDouble()).toFloat()
                    populated++
                }
            }
            if (!shouldContinue() || populated < 6) return null

            for (i in 0 until BAR_COUNT) {
                if (sampleCounts[i] == 0L) {
                    val left = (i - 1 downTo 0).firstOrNull { sampleCounts[it] > 0L }?.let { rms[it] }
                    val right = (i + 1 until BAR_COUNT).firstOrNull { sampleCounts[it] > 0L }?.let { rms[it] }
                    rms[i] = when {
                        left != null && right != null -> (left + right) * 0.5f
                        left != null -> left
                        right != null -> right
                        else -> 0.1f
                    }
                }
            }
            rms
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun accumulatePcm16Rms(
        buffer: java.nio.ByteBuffer,
        offset: Int,
        size: Int,
        sumSquares: DoubleArray,
        sampleCounts: LongArray,
        bucket: Int
    ) {
        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val end = (offset + size).coerceAtMost(dup.capacity())
        var pos = offset
        var localSq = 0.0
        var localCount = 0L
        while (pos + 1 < end) {
            val sample = dup.getShort(pos).toDouble() / 32768.0
            localSq += sample * sample
            localCount++
            pos += 4
        }
        sumSquares[bucket] += localSq
        sampleCounts[bucket] += localCount
    }

    private fun decodeFallbackStreamPeaks(context: Context, uri: Uri): FloatArray? {
        return runCatching {
            val totalSize = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = if (totalSize in 1L..24_000_000L) {
                    stream.readBytes()
                } else {
                    val buf = ByteArray(1_048_576)
                    val read = stream.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                }
                if (bytes.size < BAR_COUNT * 4) return@use null
                val startOffset = minOf(4096, bytes.size / 10)
                val usable = bytes.size - startOffset
                val step = usable / BAR_COUNT
                FloatArray(BAR_COUNT) { bucket ->
                    val segStart = startOffset + bucket * step
                    val segEnd = (segStart + minOf(step, 2048)).coerceAtMost(bytes.size)
                    var energy = 0.0
                    var count = 0
                    for (i in segStart + 1 until segEnd) {
                        val diff = abs((bytes[i].toInt() and 0xFF) - (bytes[i - 1].toInt() and 0xFF))
                        energy += diff * diff
                        count++
                    }
                    if (count > 0) sqrt(energy / count).toFloat() else 0.2f
                }
            }
        }.getOrNull()
    }

    private fun normalizePeaks(raw: FloatArray): FloatArray {
        val maxVal = raw.maxOrNull()?.coerceAtLeast(1e-5f) ?: 1f
        val minVal = raw.minOrNull() ?: 0f
        val span = (maxVal - minVal).coerceAtLeast(maxVal * 0.25f).coerceAtLeast(1e-5f)

        return FloatArray(BAR_COUNT) { i ->
            val linear = ((raw[i] - minVal * 0.65f) / span).coerceIn(0f, 1f)
            val curved = linear.toDouble().pow(0.78).toFloat()
            (0.08f + curved * 0.92f).coerceIn(0.08f, 1f)
        }
    }

    private fun readDiskCache(file: File): FloatArray? {
        if (!file.exists() || file.length() != (BAR_COUNT * 4).toLong()) return null
        return runCatching {
            DataInputStream(FileInputStream(file)).use { dis ->
                FloatArray(BAR_COUNT) { dis.readFloat().coerceIn(0.05f, 1f) }
            }
        }.getOrNull()
    }

    private fun writeDiskCache(file: File, peaks: FloatArray) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            DataOutputStream(FileOutputStream(tmp)).use { dos ->
                for (p in peaks) dos.writeFloat(p)
            }
            if (file.exists()) file.delete()
            tmp.renameTo(file)
        }
    }

    private fun readEnvelopeDiskCache(file: File): LoudnessEnvelope? {
        if (!file.exists() || file.length() < 8L) return null
        return runCatching {
            DataInputStream(FileInputStream(file)).use { dis ->
                val count = dis.readInt()
                if (count <= 0 || count > MAX_ENVELOPE_BUCKETS) return@use null
                if (file.length() != (4 + count * 4).toLong()) return@use null
                val arr = FloatArray(count) { dis.readFloat().coerceIn(0f, 1f) }
                LoudnessEnvelope(sampleRateHz = ENVELOPE_HZ, samples = arr)
            }
        }.getOrNull()
    }

    private fun writeEnvelopeDiskCache(file: File, samples: FloatArray) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            DataOutputStream(FileOutputStream(tmp)).use { dos ->
                dos.writeInt(samples.size)
                for (s in samples) dos.writeFloat(s)
            }
            if (file.exists()) file.delete()
            tmp.renameTo(file)
        }
    }

    private fun normalizeKey(key: String): String =
        com.example.data.model.canonicalTrackUri(key)

    private fun cacheFile(context: Context, folder: String, key: String, ext: String): File {
        val md = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val hex = md.take(16).joinToString("") { "%02x".format(it) }
        return File(File(context.filesDir, folder), "$hex$ext")
    }
}
