package com.example.data.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 2 & 4) Real loudness RMS waveform analyzer & binary disk cache.
 * - Decodes audio once in the background via MediaExtractor + MediaCodec.
 * - Computes normalized RMS peaks into exactly 60 buckets (0.08f..1.0f).
 * - Caches results in memory and on disk (`filesDir/waveforms/<sha256>.bin`) per song.
 */
object WaveformAnalyzer {

    const val BAR_COUNT = 60

    private val memoryCache = ConcurrentHashMap<String, FloatArray>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<FloatArray>>()

    fun getCached(trackUri: String): FloatArray? = memoryCache[normalizeKey(trackUri)]

    suspend fun getOrAnalyze(context: Context, trackUri: String): FloatArray {
        val normKey = normalizeKey(trackUri)
        memoryCache[normKey]?.let { return it }

        // Deduplicate concurrent analysis requests for the same song
        val newDeferred = CompletableDeferred<FloatArray>()
        val existing = inFlight.putIfAbsent(normKey, newDeferred)
        if (existing != null) {
            return existing.await()
        }

        return try {
            val result = withContext(Dispatchers.IO) {
                val diskFile = cacheFile(context, normKey)
                readDiskCache(diskFile)?.let { cached ->
                    memoryCache[normKey] = cached
                    return@withContext cached
                }

                val peaks = decodeRealRmsPeaks(context, Uri.parse(trackUri))
                    ?: decodeFallbackStreamPeaks(context, Uri.parse(trackUri))
                    ?: FloatArray(BAR_COUNT) { 0.35f }

                val normalized = normalizePeaks(peaks)
                memoryCache[normKey] = normalized
                writeDiskCache(diskFile, normalized)
                normalized
            }
            newDeferred.complete(result)
            result
        } catch (t: Throwable) {
            val fallback = FloatArray(BAR_COUNT) { 0.35f }
            newDeferred.complete(fallback)
            fallback
        } finally {
            inFlight.remove(normKey, newDeferred)
        }
    }

    /**
     * Decodes actual PCM audio frames using MediaExtractor + MediaCodec and computes per-bucket
     * RMS loudness across 60 evenly spaced buckets across the song's duration.
     */
    private fun decodeRealRmsPeaks(context: Context, uri: Uri): FloatArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            val afd = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r") }.getOrNull()
            if (afd != null) {
                afd.use {
                    if (it.declaredLength < 0) {
                        extractor.setDataSource(it.fileDescriptor)
                    } else {
                        extractor.setDataSource(it.fileDescriptor, it.startOffset, it.declaredLength)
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
                // Fast windowed RMS sampling: seek to each of the 60 bucket centers and decode 2-3 PCM buffers
                val bucketDurationUs = durationUs.toDouble() / BAR_COUNT.toDouble()
                for (bucket in 0 until BAR_COUNT) {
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
                // Short clip or unknown duration: linear decode pass
                val effectiveDurationUs = if (durationUs > 0L) durationUs else 180_000_000L
                var sawInputEos = false
                var sawOutputEos = false
                var totalDecodedBuffers = 0
                while (!sawOutputEos && totalDecodedBuffers < 4000) {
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
                        if (outBuf != null && bufferInfo.size > 0) {
                            val frac = (bufferInfo.presentationTimeUs.toDouble() / effectiveDurationUs.toDouble())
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
            if (populated < 6) return null

            // Interpolate any sparse missing buckets smoothly from neighbors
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
        // Step by 4 bytes (every 2nd 16-bit sample) to halve CPU cost with negligible RMS error
        while (pos + 1 < end) {
            val sample = dup.getShort(pos).toDouble() / 32768.0
            localSq += sample * sample
            localCount++
            pos += 4
        }
        sumSquares[bucket] += localSq
        sampleCounts[bucket] += localCount
    }

    /**
     * Fallback stream-energy sampler if MediaCodec is unavailable for a specific audio container.
     */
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
            // Gentle perceptual loudness curve so quiet passages still read crisply (4dp..28dp)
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

    private fun normalizeKey(key: String): String =
        key.replace("content://media/external_primary/", "content://media/external/")

    private fun cacheFile(context: Context, key: String): File {
        val md = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val hex = md.take(16).joinToString("") { "%02x".format(it) }
        return File(File(context.filesDir, "waveforms"), "$hex.bin")
    }
}
