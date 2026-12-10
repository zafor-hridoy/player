package com.example.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.MpegAudioUtil
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp3.Mp3Extractor
import java.io.EOFException
import java.io.IOException

/**
 * Wraps Media3's [Mp3Extractor] so MP3 files without Xing/Info/VBRI seek headers
 * (especially VBR MP3s produced by online converters where Frame 0's bitrate differs
 * wildly from the file's average bitrate) get an exact frame-indexed [SeekMap] and
 * exact duration instead of a miscalculated single-frame CBR estimate.
 *
 * Files that already have Xing/Info/VBRI headers pass straight through to [Mp3Extractor]
 * unchanged.
 */
@OptIn(UnstableApi::class)
internal class AccurateMp3Extractor(
    private val delegate: Mp3Extractor
) : Extractor {

    companion object {
        private const val MAX_INDEXABLE_BYTES = 64L * 1024L * 1024L
        private const val MAX_SYNC_SEARCH_BYTES = 128 * 1024
        private const val SEEK_POINT_INTERVAL_US = 100_000L // 100ms resolution
        private const val MPEG_AUDIO_HEADER_MASK = -0x1f400 // 0xFFFE0C00 (version, layer, sampleRate)

        private const val TAG_XING = 0x58696e67 // "Xing"
        private const val TAG_INFO = 0x496e666f // "Info"
        private const val TAG_VBRI = 0x56425249 // "VBRI"

        fun wrapFactory(base: ExtractorsFactory): ExtractorsFactory {
            return object : ExtractorsFactory {
                override fun createExtractors(): Array<Extractor> =
                    wrapExtractors(base.createExtractors())

                override fun createExtractors(
                    uri: Uri,
                    responseHeaders: MutableMap<String, MutableList<String>>
                ): Array<Extractor> =
                    wrapExtractors(base.createExtractors(uri, responseHeaders))

                private fun wrapExtractors(extractors: Array<Extractor>): Array<Extractor> {
                    return Array(extractors.size) { idx ->
                        val ext = extractors[idx]
                        if (ext is Mp3Extractor) AccurateMp3Extractor(ext) else ext
                    }
                }
            }
        }

        private fun readIntBigEndian(buf: ByteArray, offset: Int): Int {
            return ((buf[offset].toInt() and 0xFF) shl 24) or
                ((buf[offset + 1].toInt() and 0xFF) shl 16) or
                ((buf[offset + 2].toInt() and 0xFF) shl 8) or
                (buf[offset + 3].toInt() and 0xFF)
        }

        private fun readSyncSafeInt(buf: ByteArray, offset: Int): Int {
            return ((buf[offset].toInt() and 0x7F) shl 21) or
                ((buf[offset + 1].toInt() and 0x7F) shl 14) or
                ((buf[offset + 2].toInt() and 0x7F) shl 7) or
                (buf[offset + 3].toInt() and 0x7F)
        }

        private fun headersCompatible(headerA: Int, headerB: Int): Boolean {
            return (headerA and MPEG_AUDIO_HEADER_MASK) == (headerB and MPEG_AUDIO_HEADER_MASK)
        }

        private fun containsSeekHeaderTag(frameBytes: ByteArray, length: Int): Boolean {
            if (length < 40) return false
            val limit = minOf(length - 4, 256)
            for (i in 4..limit) {
                val tag = readIntBigEndian(frameBytes, i)
                if (tag == TAG_XING || tag == TAG_INFO || tag == TAG_VBRI) {
                    return true
                }
            }
            return false
        }
    }

    private class IndexedMp3SeekMap(
        private val timesUs: LongArray,
        private val positions: LongArray,
        private val totalDurationUs: Long
    ) : SeekMap {
        override fun isSeekable(): Boolean = timesUs.isNotEmpty()

        override fun getDurationUs(): Long = totalDurationUs

        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            if (timesUs.isEmpty()) {
                return SeekMap.SeekPoints(SeekPoint.START)
            }
            val clamped = timeUs.coerceIn(0L, totalDurationUs)
            val idx = binarySearchFloor(timesUs, clamped)
            val left = SeekPoint(timesUs[idx], positions[idx])
            if (left.timeUs == clamped || idx == timesUs.lastIndex) {
                return SeekMap.SeekPoints(left)
            }
            val right = SeekPoint(timesUs[idx + 1], positions[idx + 1])
            return SeekMap.SeekPoints(left, right)
        }

        fun getTimeUsForPosition(position: Long): Long {
            if (positions.isEmpty() || position <= positions[0]) return 0L
            val idx = binarySearchFloor(positions, position)
            return timesUs[idx]
        }

        private fun binarySearchFloor(array: LongArray, target: Long): Int {
            var low = 0
            var high = array.lastIndex
            while (low <= high) {
                val mid = (low + high) ushr 1
                val v = array[mid]
                when {
                    v < target -> low = mid + 1
                    v > target -> high = mid - 1
                    else -> return mid
                }
            }
            return (low - 1).coerceIn(0, array.lastIndex)
        }
    }

    private var inspected = false
    private var indexedSeekMap: IndexedMp3SeekMap? = null
    private var rebasePending = false
    private var targetBasisTimeUs = 0L
    private var timestampOffsetUs = 0L

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun init(output: ExtractorOutput) {
        val wrappedOutput = object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput {
                val raw = output.track(id, type)
                return object : TrackOutput {
                    override fun format(format: Format) = raw.format(format)

                    override fun durationUs(durationUs: Long) {
                        val custom = indexedSeekMap
                        raw.durationUs(custom?.durationUs ?: durationUs)
                    }

                    override fun sampleData(
                        input: DataReader,
                        length: Int,
                        allowEndOfInput: Boolean,
                        sampleDataPart: Int
                    ): Int = raw.sampleData(input, length, allowEndOfInput, sampleDataPart)

                    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) =
                        raw.sampleData(data, length, sampleDataPart)

                    override fun sampleMetadata(
                        timeUs: Long,
                        flags: Int,
                        size: Int,
                        offset: Int,
                        cryptoData: TrackOutput.CryptoData?
                    ) {
                        val custom = indexedSeekMap
                        val adjustedTimeUs = if (custom != null) {
                            if (rebasePending) {
                                timestampOffsetUs = targetBasisTimeUs - timeUs
                                rebasePending = false
                            }
                            (timeUs + timestampOffsetUs).coerceAtLeast(0L)
                        } else {
                            timeUs
                        }
                        raw.sampleMetadata(adjustedTimeUs, flags, size, offset, cryptoData)
                    }
                }
            }

            override fun endTracks() = output.endTracks()

            override fun seekMap(seekMap: SeekMap) {
                output.seekMap(indexedSeekMap ?: seekMap)
            }
        }
        delegate.init(wrappedOutput)
    }

    override fun seek(position: Long, timeUs: Long) {
        val custom = indexedSeekMap
        if (custom != null) {
            targetBasisTimeUs = if (position == 0L) 0L else custom.getTimeUsForPosition(position)
            rebasePending = true
        } else {
            rebasePending = false
            timestampOffsetUs = 0L
        }
        delegate.seek(position, timeUs)
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        if (!inspected) {
            inspected = true
            val fileLength = input.length
            val startPos = input.position
            if (fileLength in 1L..MAX_INDEXABLE_BYTES && startPos < fileLength) {
                val built = tryBuildSeekMapIfHeaderless(input, fileLength)
                if (built != null) {
                    indexedSeekMap = built
                }
                if (input.position != startPos) {
                    seekPosition.position = startPos
                    return Extractor.RESULT_SEEK
                }
            }
        }
        return delegate.read(input, seekPosition)
    }

    override fun release() {
        delegate.release()
    }

    /**
     * Inspects an MP3 stream from offset 0.
     * - If the first MPEG frame carries a Xing, Info, or VBRI header, returns `null` so
     *   [Mp3Extractor] handles it natively.
     * - Otherwise scans every MPEG audio frame header to compute the true duration and
     *   exact byte-offset seek table (accurate for both CBR-without-Xing and headerless VBR).
     */
    private fun tryBuildSeekMapIfHeaderless(
        input: ExtractorInput,
        fileLength: Long
    ): IndexedMp3SeekMap? {
        try {
            // 1. Skip any leading ID3v2 tags
            val id3Header = ByteArray(10)
            while (input.position + 10L <= fileLength) {
                if (!readExact(input, id3Header, 0, 10)) return null
                if (id3Header[0] == 'I'.code.toByte() &&
                    id3Header[1] == 'D'.code.toByte() &&
                    id3Header[2] == '3'.code.toByte()
                ) {
                    val tagSize = readSyncSafeInt(id3Header, 6).toLong()
                    val footerBytes = if ((id3Header[5].toInt() and 0x10) != 0) 10L else 0L
                    val skipBytes = (tagSize + footerBytes).coerceAtLeast(0L)
                    if (input.position + skipBytes > fileLength) return null
                    if (skipBytes > 0L) {
                        input.skipFully(skipBytes.toInt())
                    }
                } else {
                    // We read 10 non-ID3 bytes; scan from here using a small buffered stream reader
                    return scanFramesFromInitialBytes(input, fileLength, id3Header, 10)
                }
            }
            return null
        } catch (_: IOException) {
            return null
        } catch (_: EOFException) {
            return null
        }
    }

    private fun scanFramesFromInitialBytes(
        input: ExtractorInput,
        fileLength: Long,
        initialBytes: ByteArray,
        initialLength: Int
    ): IndexedMp3SeekMap? {
        val startOffset = input.position - initialLength
        val buffer = ByteArray(64 * 1024)
        System.arraycopy(initialBytes, 0, buffer, 0, initialLength)
        var bufStartFilePos = startOffset
        var bufLen = initialLength
        var cursor = 0

        fun fillBuffer(): Boolean {
            if (cursor > 0) {
                val remaining = bufLen - cursor
                if (remaining > 0) {
                    System.arraycopy(buffer, cursor, buffer, 0, remaining)
                }
                bufStartFilePos += cursor
                bufLen = remaining
                cursor = 0
            }
            while (bufLen < buffer.size) {
                val read = input.read(buffer, bufLen, buffer.size - bufLen)
                if (read == C.RESULT_END_OF_INPUT || read <= 0) break
                bufLen += read
            }
            return bufLen > 0
        }

        fun ensureBytes(needed: Int): Boolean {
            if (bufLen - cursor >= needed) return true
            fillBuffer()
            return bufLen - cursor >= needed
        }

        if (!fillBuffer()) return null

        // 2. Synchronize to first valid MPEG audio frame (verified by a matching 2nd header)
        val header = MpegAudioUtil.Header()
        val nextHeader = MpegAudioUtil.Header()
        var firstHeaderData = 0
        var synced = false
        var searched = 0

        while (searched < MAX_SYNC_SEARCH_BYTES && ensureBytes(4)) {
            val candidate = readIntBigEndian(buffer, cursor)
            if (header.setForHeaderData(candidate) && header.frameSize >= 4 && header.sampleRate > 0) {
                val frameSize = header.frameSize
                if (ensureBytes(frameSize + 4)) {
                    val second = readIntBigEndian(buffer, cursor + frameSize)
                    if (headersCompatible(candidate, second) &&
                        nextHeader.setForHeaderData(second) &&
                        nextHeader.frameSize >= 4
                    ) {
                        firstHeaderData = candidate
                        synced = true
                        break
                    }
                }
            }
            cursor++
            searched++
        }

        if (!synced) return null

        // 3. Check if the first frame carries Xing / Info / VBRI header
        val firstFrameSize = header.frameSize
        if (ensureBytes(firstFrameSize)) {
            val firstFrame = ByteArray(firstFrameSize)
            System.arraycopy(buffer, cursor, firstFrame, 0, firstFrameSize)
            if (containsSeekHeaderTag(firstFrame, firstFrameSize)) {
                return null // Native Mp3Extractor handles Xing/Info/VBRI natively
            }
        }

        // 4. Scan all MPEG frames across the file, building exact time -> bytePosition seek points
        val sampleRate = header.sampleRate.toLong()
        var totalSamples = 0L
        var frameCount = 0
        var lastRecordedTimeUs = -SEEK_POINT_INTERVAL_US

        var timesCap = 256
        var times = LongArray(timesCap)
        var positions = LongArray(timesCap)
        var count = 0

        fun recordPoint(timeUs: Long, filePos: Long) {
            if (count == timesCap) {
                timesCap *= 2
                times = times.copyOf(timesCap)
                positions = positions.copyOf(timesCap)
            }
            times[count] = timeUs
            positions[count] = filePos
            count++
        }

        while (ensureBytes(4)) {
            val framePos = bufStartFilePos + cursor
            if (framePos >= fileLength) break

            val candidate = readIntBigEndian(buffer, cursor)
            if (!headersCompatible(firstHeaderData, candidate) ||
                !header.setForHeaderData(candidate) ||
                header.frameSize < 4
            ) {
                // Stop on trailing ID3v1 ("TAG") or APE tag ("APETAGEX") or garbage
                if (buffer[cursor] == 'T'.code.toByte() &&
                    cursor + 2 < bufLen &&
                    buffer[cursor + 1] == 'A'.code.toByte() &&
                    buffer[cursor + 2] == 'G'.code.toByte()
                ) {
                    break
                }
                if (buffer[cursor] == 'A'.code.toByte() &&
                    cursor + 7 < bufLen &&
                    buffer[cursor + 1] == 'P'.code.toByte() &&
                    buffer[cursor + 2] == 'E'.code.toByte() &&
                    buffer[cursor + 3] == 'T'.code.toByte()
                ) {
                    break
                }
                // Try resyncing within a small window in case of padding byte
                var resynced = false
                val maxResync = minOf(64, bufLen - cursor - 4)
                for (delta in 1..maxResync) {
                    val alt = readIntBigEndian(buffer, cursor + delta)
                    if (headersCompatible(firstHeaderData, alt) &&
                        header.setForHeaderData(alt) &&
                        header.frameSize >= 4
                    ) {
                        cursor += delta
                        resynced = true
                        break
                    }
                }
                if (!resynced) break
                continue
            }

            val timeUs = (totalSamples * C.MICROS_PER_SECOND) / sampleRate
            if (count == 0 || timeUs - lastRecordedTimeUs >= SEEK_POINT_INTERVAL_US) {
                recordPoint(timeUs, framePos)
                lastRecordedTimeUs = timeUs
            }

            val frameSize = header.frameSize
            totalSamples += header.samplesPerFrame.toLong()
            frameCount++

            if (bufLen - cursor >= frameSize) {
                cursor += frameSize
            } else {
                val skipFromInput = frameSize - (bufLen - cursor)
                bufStartFilePos += bufLen
                bufLen = 0
                cursor = 0
                if (skipFromInput > 0) {
                    val remainingInFile = (fileLength - input.position).coerceAtLeast(0L)
                    if (skipFromInput.toLong() > remainingInFile) break
                    input.skipFully(skipFromInput)
                    bufStartFilePos = input.position
                }
            }
        }

        if (frameCount < 2 || count == 0) return null
        val totalDurationUs = (totalSamples * C.MICROS_PER_SECOND) / sampleRate
        if (totalDurationUs <= 0L) return null

        return IndexedMp3SeekMap(
            timesUs = times.copyOf(count),
            positions = positions.copyOf(count),
            totalDurationUs = totalDurationUs
        )
    }

    private fun readExact(input: ExtractorInput, target: ByteArray, offset: Int, length: Int): Boolean {
        var total = 0
        while (total < length) {
            val read = input.read(target, offset + total, length - total)
            if (read == C.RESULT_END_OF_INPUT || read <= 0) return false
            total += read
        }
        return true
    }
}
