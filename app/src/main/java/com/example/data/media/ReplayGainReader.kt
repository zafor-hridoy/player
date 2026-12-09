package com.example.data.media

import android.content.Context
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import kotlin.math.ln
import kotlin.math.pow

/**
 * Lightweight, read-only ReplayGain tag parser.
 * Reads ID3v2 (TXXX), Ogg/FLAC Vorbis comments, and MP4/iTunes metadata without decoding or
 * analyzing audio samples, and strictly clamps any adjustment to <= 0 dB (max scale 1.0f) to
 * guarantee zero clipping.
 */
object ReplayGainReader {

    private val gainDbCache = object : LruCache<String, Float>(256) {}
    private val noTagCache = object : LruCache<String, Boolean>(512) {}

    /**
     * Returns linear volume scale in [0.08f, 1.0f].
     * - Returns 1.0f if track has no ReplayGain tags or if tag gain >= 0 dB.
     * - Never boosts above 0 dB.
     */
    suspend fun getVolumeScale(context: Context, trackUri: String): Float = withContext(Dispatchers.IO) {
        if (noTagCache.get(trackUri) == true) return@withContext 1.0f
        val cached = gainDbCache.get(trackUri)
        if (cached != null) return@withContext dbToSafeScale(cached)

        val parsedDb = runCatching { readGainDbFromUri(context, trackUri) }.getOrNull()
        if (parsedDb != null) {
            gainDbCache.put(trackUri, parsedDb)
            dbToSafeScale(parsedDb)
        } else {
            noTagCache.put(trackUri, true)
            1.0f
        }
    }

    fun cacheParsedGainDb(trackUri: String, gainDb: Float) {
        gainDbCache.put(trackUri, gainDb)
        noTagCache.remove(trackUri)
    }

    fun dbToSafeScale(gainDb: Float): Float {
        // Strictly never boost above 0 dB (no clipping)
        if (gainDb >= 0f) return 1.0f
        return 10f.pow(gainDb / 20f).coerceIn(0.08f, 1.0f)
    }

    private fun readGainDbFromUri(context: Context, uriString: String): Float? {
        val uri = Uri.parse(uriString)
        val headerBytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            val maxRead = 192 * 1024
            val buffer = ByteArray(maxRead)
            var total = 0
            while (total < maxRead) {
                val read = stream.read(buffer, total, maxRead - total)
                if (read <= 0) break
                total += read
            }
            buffer.copyOf(total)
        } ?: return null

        if (headerBytes.size < 16) return null

        // 1. Check ID3v2 header ("ID3")
        if (headerBytes[0] == 'I'.code.toByte() &&
            headerBytes[1] == 'D'.code.toByte() &&
            headerBytes[2] == '3'.code.toByte()
        ) {
            parseId3v2ReplayGain(headerBytes)?.let { return it }
        }

        // 2. Fallback scan of header metadata text (covers VorbisComment / MP4 freeform atoms / FLAC)
        return scanTextReplayGain(headerBytes)
    }

    private fun parseId3v2ReplayGain(bytes: ByteArray): Float? {
        if (bytes.size < 10) return null
        val major = bytes[3].toInt() and 0xFF
        val flags = bytes[5].toInt() and 0xFF
        val tagSize = syncSafeInt(bytes, 6)
        var offset = 10
        val limit = minOf(bytes.size, 10 + tagSize)
        if ((flags and 0x40) != 0 && major >= 3 && offset + 4 <= limit) {
            val extSize = if (major == 4) syncSafeInt(bytes, offset) else bigEndianInt(bytes, offset)
            offset += extSize.coerceAtLeast(4)
        }

        var trackGain: Float? = null
        var albumGain: Float? = null

        while (offset + 10 <= limit) {
            if (bytes[offset] == 0.toByte()) break
            if (major == 2) break // ID3v2.2 6-byte frame headers rarely carry TXXX RG
            val frameId = String(bytes, offset, 4, StandardCharsets.ISO_8859_1)
            val frameSize = if (major >= 4) syncSafeInt(bytes, offset + 4) else bigEndianInt(bytes, offset + 4)
            offset += 10
            if (frameSize <= 0 || offset + frameSize > limit) break

            if (frameId == "TXXX") {
                val encoding = bytes[offset].toInt() and 0xFF
                val payload = bytes.copyOfRange(offset + 1, offset + frameSize)
                val (desc, value) = splitEncodedTextPair(encoding, payload)
                when {
                    desc.equals("replaygain_track_gain", ignoreCase = true) -> {
                        parseDbValue(value)?.let { trackGain = it }
                    }
                    desc.equals("replaygain_album_gain", ignoreCase = true) -> {
                        parseDbValue(value)?.let { albumGain = it }
                    }
                }
            }
            offset += frameSize
        }
        return trackGain ?: albumGain
    }

    private fun scanTextReplayGain(bytes: ByteArray): Float? {
        val text = String(bytes, StandardCharsets.ISO_8859_1)
        // Vorbis / MP4 ReplayGain track gain
        val rgTrack = Regex(
            """replaygain_track_gain[\u0000=:\s]+([+-]?\d+(?:\.\d+)?)\s*dB""",
            RegexOption.IGNORE_CASE
        ).find(text)?.groupValues?.getOrNull(1)?.toFloatOrNull()
        if (rgTrack != null) return rgTrack

        // R128 track gain (Q7.8 fixed point in 1/256 dB; Opus reference -23 LUFS -> +5 LU offset for RG -18 LUFS)
        val r128Track = Regex(
            """R128_TRACK_GAIN[\u0000=:\s]+([+-]?\d+)""",
            RegexOption.IGNORE_CASE
        ).find(text)?.groupValues?.getOrNull(1)?.toFloatOrNull()
        if (r128Track != null) return (r128Track / 256f) + 5f

        // Apple iTunNORM (10 space-separated 8-hex-digit fields; field 0 & 1 linear peak/RMS out of 1000..32767)
        val itunNorm = Regex(
            """iTunNORM.*?([0-9A-Fa-f]{8}\s+[0-9A-Fa-f]{8})"""
        ).find(text)?.groupValues?.getOrNull(1)
        if (itunNorm != null) {
            val parts = itunNorm.trim().split(Regex("\\s+")).mapNotNull { it.toLongOrNull(16) }
            val avg = parts.take(2).maxOrNull()?.toFloat()
            if (avg != null && avg > 0f) {
                val gainDb = (20.0 * ln((1000.0 / avg)) / ln(10.0)).toFloat()
                if (gainDb.isFinite()) return gainDb
            }
        }
        return null
    }

    private fun splitEncodedTextPair(encoding: Int, payload: ByteArray): Pair<String, String> {
        return when (encoding) {
            0, 3 -> {
                val charset = if (encoding == 3) StandardCharsets.UTF_8 else StandardCharsets.ISO_8859_1
                val nullIdx = payload.indexOf(0.toByte())
                if (nullIdx >= 0) {
                    String(payload, 0, nullIdx, charset).trim() to
                        String(payload, nullIdx + 1, payload.size - nullIdx - 1, charset)
                            .trim('\u0000', ' ')
                } else {
                    String(payload, charset) to ""
                }
            }
            1, 2 -> {
                val charset = if (encoding == 1) StandardCharsets.UTF_16 else StandardCharsets.UTF_16BE
                var splitIdx = -1
                var i = 0
                while (i + 1 < payload.size) {
                    if (payload[i] == 0.toByte() && payload[i + 1] == 0.toByte()) {
                        splitIdx = i
                        break
                    }
                    i += 2
                }
                if (splitIdx >= 0) {
                    String(payload, 0, splitIdx, charset).trim() to
                        String(payload, splitIdx + 2, payload.size - splitIdx - 2, charset)
                            .trim('\u0000', ' ')
                } else {
                    String(payload, charset) to ""
                }
            }
            else -> "" to ""
        }
    }

    fun parseDbValue(raw: String): Float? {
        return Regex("""([+-]?\d+(?:\.\d+)?)""")
            .find(raw)
            ?.groupValues
            ?.getOrNull(1)
            ?.toFloatOrNull()
            ?.takeIf { it.isFinite() }
    }

    private fun syncSafeInt(b: ByteArray, off: Int): Int {
        return ((b[off].toInt() and 0x7F) shl 21) or
            ((b[off + 1].toInt() and 0x7F) shl 14) or
            ((b[off + 2].toInt() and 0x7F) shl 7) or
            (b[off + 3].toInt() and 0x7F)
    }

    private fun bigEndianInt(b: ByteArray, off: Int): Int {
        return ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)
    }
}
