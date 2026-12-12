package com.example.data.media

import android.content.Context
import android.net.Uri
import com.example.data.local.SongEntity
import com.example.data.model.AudioTrack
import com.example.data.model.canonicalContentUri
import com.example.data.model.contentUriVariants
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class DuplicateGroup(
    val groupId: String,
    val primary: AudioTrack,
    val copies: List<AudioTrack>,
    val totalPlayCount: Int = 0,
    val maxLastPlayedAt: Long = 0L
)

data class MostPlayedEntry(
    val track: AudioTrack,
    val playCount: Int,
    val lastPlayedAt: Long
)

object DuplicateSongGrouper {

    const val EXACT_COPY_DURATION_TOLERANCE_MS = 500L
    const val LIKELY_COPY_DURATION_TOLERANCE_MS = 1000L
    const val AUDIO_FINGERPRINT_BYTES = 65_536
    private const val MAX_TAG_SIZE_DIFF_FOR_FINGERPRINT_BYTES = 10L * 1024L * 1024L

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALPHANUM_REGEX = Regex("[^\\p{L}\\p{N}]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    // Cache of "${canonicalUri}|${sizeBytes}|${dateModified}" -> SHA-256 hex of first 64 KB audio payload (or "" if unreadable)
    private val audioFingerprintCache = ConcurrentHashMap<String, String>()
    // Latest known MediaStore DATE_MODIFIED (seconds) per canonical content URI
    private val dateModifiedByUri = ConcurrentHashMap<String, Long>()

    fun recordDateModified(uri: String, dateModifiedSec: Long) {
        if (uri.isBlank() || dateModifiedSec <= 0L) return
        dateModifiedByUri[canonicalContentUri(uri)] = dateModifiedSec
    }

    internal fun clearFingerprintCacheForTests() {
        audioFingerprintCache.clear()
        dateModifiedByUri.clear()
    }

    fun normalizeMetadataText(raw: String): String {
        if (raw.isBlank()) return ""
        val decomposed = Normalizer.normalize(raw.trim().lowercase(), Normalizer.Form.NFD)
        val noDiacritics = DIACRITICS_REGEX.replace(decomposed, "")
        val alphanum = NON_ALPHANUM_REGEX.replace(noDiacritics, " ")
        return MULTI_SPACE_REGEX.replace(alphanum, " ").trim()
    }

    fun isUnknownOrBlankArtist(normArtist: String): Boolean {
        return normArtist.isEmpty() ||
            normArtist == "unknown artist" ||
            normArtist == "unknown"
    }

    /**
     * Exact-copy check:
     * - Duration must be within [EXACT_COPY_DURATION_TOLERANCE_MS] (±500 ms).
     * - Requires EITHER:
     *   1) Matching non-empty audio fingerprint (SHA-256 of first 64 KB of audio payload excluding tags), OR
     *   2) Identical positive [sizeBytes] AND identical non-empty normalized title.
     */
    fun isExactCopy(
        sizeBytesA: Long,
        durationMsA: Long,
        sizeBytesB: Long,
        durationMsB: Long,
        normTitleA: String = "",
        normTitleB: String = "",
        audioFingerprintA: String? = null,
        audioFingerprintB: String? = null
    ): Boolean {
        if (abs(durationMsA - durationMsB) > EXACT_COPY_DURATION_TOLERANCE_MS) {
            return false
        }
        if (!audioFingerprintA.isNullOrEmpty() && audioFingerprintA == audioFingerprintB) {
            return true
        }
        if (sizeBytesA <= 0L || sizeBytesB <= 0L) return false
        if (sizeBytesA != sizeBytesB) return false
        return normTitleA.isNotEmpty() && normTitleA == normTitleB
    }

    /**
     * Likely-copy check:
     * - Non-empty identical normalized title and identical normalized artist within ±1000 ms.
     * - Never groups by title when the artist is blank or "Unknown artist" unless [sizeBytes] also matches exactly.
     */
    fun isLikelyCopy(
        normTitleA: String,
        normArtistA: String,
        durationMsA: Long,
        normTitleB: String,
        normArtistB: String,
        durationMsB: Long,
        sizeBytesA: Long = 0L,
        sizeBytesB: Long = 0L
    ): Boolean {
        if (normTitleA.isEmpty() || normTitleB.isEmpty()) return false
        if (normTitleA != normTitleB) return false
        if (normArtistA != normArtistB) return false
        if (isUnknownOrBlankArtist(normArtistA) || isUnknownOrBlankArtist(normArtistB)) {
            if (sizeBytesA <= 0L || sizeBytesB <= 0L || sizeBytesA != sizeBytesB) {
                return false
            }
        }
        return abs(durationMsA - durationMsB) <= LIKELY_COPY_DURATION_TOLERANCE_MS
    }

    fun areDuplicates(
        a: AudioTrack,
        b: AudioTrack,
        audioFingerprintProvider: ((AudioTrack) -> String?)? = null
    ): Boolean {
        if (canonicalContentUri(a.contentUri) == canonicalContentUri(b.contentUri)) return true
        val titleA = normalizeMetadataText(a.displayTitle.ifBlank { a.title })
        val artistA = normalizeMetadataText(a.displayArtist.ifBlank { a.artist })
        val titleB = normalizeMetadataText(b.displayTitle.ifBlank { b.title })
        val artistB = normalizeMetadataText(b.displayArtist.ifBlank { b.artist })

        if (isExactCopy(a.sizeBytes, a.durationMs, b.sizeBytes, b.durationMs, titleA, titleB)) {
            return true
        }
        if (isLikelyCopy(titleA, artistA, a.durationMs, titleB, artistB, b.durationMs, a.sizeBytes, b.sizeBytes)) {
            return true
        }
        if (abs(a.durationMs - b.durationMs) <= EXACT_COPY_DURATION_TOLERANCE_MS) {
            val fpA = resolveFingerprint(a, audioFingerprintProvider)
            val fpB = if (!fpA.isNullOrEmpty()) resolveFingerprint(b, audioFingerprintProvider) else null
            if (isExactCopy(a.sizeBytes, a.durationMs, b.sizeBytes, b.durationMs, titleA, titleB, fpA, fpB)) {
                return true
            }
        }
        return false
    }

    /**
     * Computes (and caches) a SHA-256 hash of the first 64 KB of audio payload data,
     * skipping leading tag headers (ID3v2, FLAC metadata blocks, Ogg header pages, MP4 boxes before mdat).
     */
    fun computeAudioFingerprint(context: Context?, track: AudioTrack): String? {
        val uriStr = track.contentUri.trim()
        if (uriStr.isEmpty()) return null
        val canonicalUri = canonicalContentUri(uriStr)
        val isLocalFileUri = isFileUri(uriStr)
        val localFile = if (isLocalFileUri) resolveLocalFile(uriStr) else null
        val dateModified = if (localFile != null && localFile.exists() && localFile.isFile) {
            localFile.lastModified()
        } else {
            dateModifiedByUri[canonicalUri] ?: track.dateAddedSec
        }
        val cacheKey = "$canonicalUri|${track.sizeBytes}|$dateModified"
        audioFingerprintCache[cacheKey]?.let { cached ->
            return cached.ifEmpty { null }
        }

        val computed = if (isLocalFileUri) {
            if (localFile != null && localFile.exists() && localFile.isFile) {
                runCatching {
                    FileInputStream(localFile).use { stream ->
                        computeAudioFingerprintFromStream(stream)
                    }
                }.getOrNull()
            } else {
                null
            }
        } else if (uriStr.startsWith("content://", ignoreCase = true) && context != null) {
            var hash: String? = null
            for (variant in contentUriVariants(uriStr)) {
                val parsed = runCatching { Uri.parse(variant) }.getOrNull() ?: continue
                hash = runCatching {
                    context.contentResolver.openInputStream(parsed)?.use { stream ->
                        computeAudioFingerprintFromStream(stream)
                    }
                }.getOrNull()
                if (!hash.isNullOrEmpty()) break
            }
            hash
        } else {
            null
        }

        if (computed != null || context != null || isLocalFileUri) {
            audioFingerprintCache[cacheKey] = computed.orEmpty()
        }
        return computed
    }

    fun computeAudioFingerprintFromStream(rawInput: InputStream): String? {
        val stream = if (rawInput is BufferedInputStream) rawInput else BufferedInputStream(rawInput, 8192)

        // 1. Skip any leading ID3v2 tags (including stacked ID3v2 headers)
        val id3Header = ByteArray(10)
        for (i in 0 until 4) {
            stream.mark(10)
            val n = readFully(stream, id3Header, 0, 10)
            if (n == 10 &&
                id3Header[0] == 'I'.code.toByte() &&
                id3Header[1] == 'D'.code.toByte() &&
                id3Header[2] == '3'.code.toByte() &&
                (id3Header[3].toInt() and 0xFF) != 0xFF &&
                (id3Header[4].toInt() and 0xFF) != 0xFF &&
                (id3Header[6].toInt() and 0x80) == 0 &&
                (id3Header[7].toInt() and 0x80) == 0 &&
                (id3Header[8].toInt() and 0x80) == 0 &&
                (id3Header[9].toInt() and 0x80) == 0
            ) {
                val tagSize = ((id3Header[6].toInt() and 0x7F) shl 21) or
                    ((id3Header[7].toInt() and 0x7F) shl 14) or
                    ((id3Header[8].toInt() and 0x7F) shl 7) or
                    (id3Header[9].toInt() and 0x7F)
                val footerSize = if ((id3Header[5].toInt() and 0x10) != 0) 10L else 0L
                skipExact(stream, tagSize.toLong() + footerSize)
            } else {
                stream.reset()
                break
            }
        }

        // 2. Skip format-specific container metadata blocks/headers before audio data
        val magic = ByteArray(12)
        stream.mark(12)
        val magicRead = readFully(stream, magic, 0, 12)
        stream.reset()

        if (magicRead >= 4 &&
            magic[0] == 'f'.code.toByte() &&
            magic[1] == 'L'.code.toByte() &&
            magic[2] == 'a'.code.toByte() &&
            magic[3] == 'C'.code.toByte()
        ) {
            skipFlacMetadataBlocks(stream)
        } else if (magicRead >= 4 &&
            magic[0] == 'O'.code.toByte() &&
            magic[1] == 'g'.code.toByte() &&
            magic[2] == 'g'.code.toByte() &&
            magic[3] == 'S'.code.toByte()
        ) {
            skipOggHeaderPages(stream)
        } else if (magicRead >= 8 &&
            magic[4] == 'f'.code.toByte() &&
            magic[5] == 't'.code.toByte() &&
            magic[6] == 'y'.code.toByte() &&
            magic[7] == 'p'.code.toByte()
        ) {
            skipMp4BoxesUntilMdat(stream)
        }

        // 3. Hash up to first 64 KB of audio payload
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        var remaining = AUDIO_FINGERPRINT_BYTES
        var totalHashed = 0
        while (remaining > 0) {
            val toRead = minOf(buffer.size, remaining)
            val read = stream.read(buffer, 0, toRead)
            if (read <= 0) break
            digest.update(buffer, 0, read)
            remaining -= read
            totalHashed += read
        }
        if (totalHashed <= 0) return null

        val bytes = digest.digest()
        val hexChars = CharArray(bytes.size * 2)
        val digits = "0123456789abcdef"
        for (idx in bytes.indices) {
            val v = bytes[idx].toInt() and 0xFF
            hexChars[idx * 2] = digits[v ushr 4]
            hexChars[idx * 2 + 1] = digits[v and 0x0F]
        }
        return String(hexChars)
    }

    private fun skipFlacMetadataBlocks(stream: BufferedInputStream) {
        if (!skipExact(stream, 4L)) return
        val blockHeader = ByteArray(4)
        for (i in 0 until 64) {
            if (readFully(stream, blockHeader, 0, 4) < 4) return
            val isLast = (blockHeader[0].toInt() and 0x80) != 0
            val length = ((blockHeader[1].toInt() and 0xFF) shl 16) or
                ((blockHeader[2].toInt() and 0xFF) shl 8) or
                (blockHeader[3].toInt() and 0xFF)
            if (!skipExact(stream, length.toLong())) return
            if (isLast) return
        }
    }

    private fun skipOggHeaderPages(stream: BufferedInputStream) {
        val pageHeader = ByteArray(27)
        for (i in 0 until 16) {
            stream.mark(27)
            val n = readFully(stream, pageHeader, 0, 27)
            if (n < 27 ||
                pageHeader[0] != 'O'.code.toByte() ||
                pageHeader[1] != 'g'.code.toByte() ||
                pageHeader[2] != 'g'.code.toByte() ||
                pageHeader[3] != 'S'.code.toByte()
            ) {
                stream.reset()
                return
            }
            var granulePos = 0L
            for (b in 0 until 8) {
                granulePos = granulePos or ((pageHeader[6 + b].toLong() and 0xFFL) shl (b * 8))
            }
            if (granulePos != 0L) {
                // Reached first audio page
                stream.reset()
                return
            }
            val numSegments = pageHeader[26].toInt() and 0xFF
            val lacing = ByteArray(numSegments)
            if (readFully(stream, lacing, 0, numSegments) < numSegments) return
            var bodySize = 0L
            for (seg in lacing) {
                bodySize += (seg.toInt() and 0xFF).toLong()
            }
            if (!skipExact(stream, bodySize)) return
        }
    }

    private fun skipMp4BoxesUntilMdat(stream: BufferedInputStream) {
        val boxHeader = ByteArray(8)
        val extSizeBuf = ByteArray(8)
        for (i in 0 until 64) {
            if (readFully(stream, boxHeader, 0, 8) < 8) return
            val size32 = ((boxHeader[0].toLong() and 0xFFL) shl 24) or
                ((boxHeader[1].toLong() and 0xFFL) shl 16) or
                ((boxHeader[2].toLong() and 0xFFL) shl 8) or
                (boxHeader[3].toLong() and 0xFFL)
            val isMdat = boxHeader[4] == 'm'.code.toByte() &&
                boxHeader[5] == 'd'.code.toByte() &&
                boxHeader[6] == 'a'.code.toByte() &&
                boxHeader[7] == 't'.code.toByte()
            val headerSize: Long
            val boxSize: Long
            if (size32 == 1L) {
                if (readFully(stream, extSizeBuf, 0, 8) < 8) return
                var size64 = 0L
                for (b in 0 until 8) {
                    size64 = (size64 shl 8) or (extSizeBuf[b].toLong() and 0xFFL)
                }
                headerSize = 16L
                boxSize = size64
            } else if (size32 == 0L) {
                headerSize = 8L
                boxSize = -1L
            } else {
                headerSize = 8L
                boxSize = size32
            }
            if (isMdat) {
                // Positioned right at mdat audio payload
                return
            }
            if (boxSize < headerSize) return
            if (!skipExact(stream, boxSize - headerSize)) return
        }
    }

    private fun readFully(stream: InputStream, buffer: ByteArray, offset: Int, length: Int): Int {
        var total = 0
        while (total < length) {
            val r = stream.read(buffer, offset + total, length - total)
            if (r < 0) break
            total += r
        }
        return total
    }

    private fun skipExact(stream: InputStream, count: Long): Boolean {
        var remaining = count
        val discard = ByteArray(4096)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val r = stream.read(discard, 0, minOf(discard.size.toLong(), remaining).toInt())
                if (r < 0) return false
                remaining -= r.toLong()
            }
        }
        return true
    }

    private fun isFileUri(uriStr: String): Boolean =
        uriStr.startsWith("file:", ignoreCase = true)

    private fun resolveLocalFile(uriStr: String): File? {
        val path = runCatching { java.net.URI(uriStr).path }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: uriStr.substringAfter("://", uriStr.substringAfter(":"))
                .substringBefore('?')
                .substringBefore('#')
        if (path.isBlank()) return null
        return File(path)
    }

    private fun resolveFingerprint(
        track: AudioTrack,
        audioFingerprintProvider: ((AudioTrack) -> String?)?
    ): String? {
        if (audioFingerprintProvider != null) {
            return audioFingerprintProvider.invoke(track)?.takeIf { it.isNotEmpty() }
        }
        return computeAudioFingerprint(context = null, track = track)
    }

    fun effectiveBitrateKbps(track: AudioTrack): Int {
        if (track.bitrateKbps > 0) return track.bitrateKbps
        val cached = TrackBitrateCache.getCached(track.contentUri)
        if (cached != null && cached > 0) return cached
        return estimateBitrateKbps(track.sizeBytes, track.durationMs)
    }

    fun estimateBitrateKbps(sizeBytes: Long, durationMs: Long): Int {
        if (sizeBytes <= 0L || durationMs <= 0L) return 0
        // (bytes * 8 bits/byte) / (durationMs / 1000 sec) / 1000 bits/kilobit == (sizeBytes * 8) / durationMs
        return ((sizeBytes * 8L) / durationMs).toInt().coerceAtLeast(1)
    }

    /**
     * Tie-breaker 2: file in Music/ (rank 0) over Download/ (rank 1) over others (rank 2).
     */
    fun folderPriorityRank(relativePath: String, folderName: String): Int {
        val cleanRel = relativePath.replace('\\', '/').trim('/')
        val segments = cleanRel.split('/').filter { it.isNotBlank() }
        val topSegment = segments.firstOrNull().orEmpty()
        val leafSegment = segments.lastOrNull().orEmpty()
        val cleanFolder = folderName.replace('\\', '/').trim('/')

        val isMusic = topSegment.equals("Music", ignoreCase = true) ||
            leafSegment.equals("Music", ignoreCase = true) ||
            cleanFolder.equals("Music", ignoreCase = true) ||
            cleanRel.startsWith("Music/", ignoreCase = true) ||
            cleanRel.contains("/Music/", ignoreCase = true)
        if (isMusic) return 0

        val isDownload = topSegment.equals("Download", ignoreCase = true) ||
            topSegment.equals("Downloads", ignoreCase = true) ||
            leafSegment.equals("Download", ignoreCase = true) ||
            leafSegment.equals("Downloads", ignoreCase = true) ||
            cleanFolder.equals("Download", ignoreCase = true) ||
            cleanFolder.equals("Downloads", ignoreCase = true) ||
            cleanRel.startsWith("Download/", ignoreCase = true) ||
            cleanRel.startsWith("Downloads/", ignoreCase = true) ||
            cleanRel.contains("/Download/", ignoreCase = true) ||
            cleanRel.contains("/Downloads/", ignoreCase = true)
        if (isDownload) return 1

        return 2
    }

    private val primaryTrackComparator = Comparator<AudioTrack> { a, b ->
        // 1. Highest bitrate first
        val bitrateCmp = effectiveBitrateKbps(b).compareTo(effectiveBitrateKbps(a))
        if (bitrateCmp != 0) return@Comparator bitrateCmp

        // 2. Folder rank: Music/ (0) < Download/ (1) < other (2)
        val folderRankA = folderPriorityRank(a.relativePath, a.folderName)
        val folderRankB = folderPriorityRank(b.relativePath, b.folderName)
        val folderCmp = folderRankA.compareTo(folderRankB)
        if (folderCmp != 0) return@Comparator folderCmp

        // 3. Newest existing file first (largest positive dateAddedSec)
        val ageA = if (a.dateAddedSec > 0L) a.dateAddedSec else Long.MIN_VALUE
        val ageB = if (b.dateAddedSec > 0L) b.dateAddedSec else Long.MIN_VALUE
        val ageCmp = ageB.compareTo(ageA)
        if (ageCmp != 0) return@Comparator ageCmp

        // Deterministic fallback
        val idCmp = a.id.compareTo(b.id)
        if (idCmp != 0) return@Comparator idCmp
        a.contentUri.compareTo(b.contentUri)
    }

    fun isTrackFilePresent(track: AudioTrack): Boolean {
        val uriStr = track.contentUri.trim()
        if (uriStr.isEmpty()) return false
        if (isFileUri(uriStr)) {
            val f = resolveLocalFile(uriStr) ?: return false
            return f.exists() && f.isFile
        }
        return true
    }

    fun isTrackFilePresent(context: Context, track: AudioTrack): Boolean {
        if (!isTrackFilePresent(track)) return false
        val uriStr = track.contentUri.trim()
        if (isFileUri(uriStr)) return true
        if (uriStr.startsWith("content://", ignoreCase = true)) {
            for (variant in contentUriVariants(uriStr)) {
                val parsed = runCatching { Uri.parse(variant) }.getOrNull() ?: continue
                val opened = runCatching {
                    context.contentResolver.openAssetFileDescriptor(parsed, "r")?.use { true } ?: false
                }.getOrDefault(false)
                if (opened) return true
            }
            return false
        }
        return true
    }

    fun sortCopiesPrimacyFirst(copies: List<AudioTrack>): List<AudioTrack> {
        if (copies.size <= 1) return copies
        return copies.sortedWith(primaryTrackComparator)
    }

    fun selectPrimary(copies: List<AudioTrack>): AudioTrack {
        require(copies.isNotEmpty()) { "copies must not be empty" }
        return sortCopiesPrimacyFirst(copies).first()
    }

    /**
     * Primary-anchored (non-transitive) grouping over [tracks]:
     * Tracks are processed in primacy order ([primaryTrackComparator]). Each unassigned track
     * becomes a group's primary, and ONLY unassigned tracks that directly match that primary
     * join its group. No union-find / transitive chaining is ever performed.
     */
    private fun partitionPrimaryAnchoredIndices(
        tracks: List<AudioTrack>,
        audioFingerprintProvider: ((AudioTrack) -> String?)?
    ): List<List<Int>> {
        val n = tracks.size
        if (n == 0) return emptyList()
        if (n == 1) return listOf(listOf(0))

        val normTitles = Array(n) { i ->
            normalizeMetadataText(tracks[i].displayTitle.ifBlank { tracks[i].title })
        }
        val normArtists = Array(n) { i ->
            normalizeMetadataText(tracks[i].displayArtist.ifBlank { tracks[i].artist })
        }

        val sortedOrder = (0 until n).sortedWith { a, b ->
            primaryTrackComparator.compare(tracks[a], tracks[b])
        }
        val rankOf = IntArray(n)
        sortedOrder.forEachIndexed { rank, idx -> rankOf[idx] = rank }

        val byMeta = HashMap<String, MutableList<Int>>()
        val bySize = HashMap<Long, MutableList<Int>>()
        val byDurationBucket = HashMap<Long, MutableList<Int>>()

        for (idx in sortedOrder) {
            val t = tracks[idx]
            if (normTitles[idx].isNotEmpty()) {
                val metaKey = "${normTitles[idx]}\u001F${normArtists[idx]}"
                byMeta.getOrPut(metaKey) { mutableListOf() }.add(idx)
            }
            if (t.sizeBytes > 0L) {
                bySize.getOrPut(t.sizeBytes) { mutableListOf() }.add(idx)
            }
            val canFingerprint = audioFingerprintProvider != null ||
                isFileUri(t.contentUri.trim())
            if (canFingerprint) {
                val bucket = t.durationMs / EXACT_COPY_DURATION_TOLERANCE_MS
                byDurationBucket.getOrPut(bucket) { mutableListOf() }.add(idx)
            }
        }

        val localFingerprints = arrayOfNulls<String>(n)
        val fingerprintComputed = BooleanArray(n)
        fun fingerprintOf(idx: Int): String? {
            if (!fingerprintComputed[idx]) {
                fingerprintComputed[idx] = true
                localFingerprints[idx] = resolveFingerprint(tracks[idx], audioFingerprintProvider)
            }
            return localFingerprints[idx]
        }

        fun directlyMatches(primaryIdx: Int, candidateIdx: Int): Boolean {
            val a = tracks[primaryIdx]
            val b = tracks[candidateIdx]
            if (canonicalContentUri(a.contentUri) == canonicalContentUri(b.contentUri)) return true

            if (isExactCopy(
                    sizeBytesA = a.sizeBytes,
                    durationMsA = a.durationMs,
                    sizeBytesB = b.sizeBytes,
                    durationMsB = b.durationMs,
                    normTitleA = normTitles[primaryIdx],
                    normTitleB = normTitles[candidateIdx]
                )
            ) {
                return true
            }

            if (isLikelyCopy(
                    normTitleA = normTitles[primaryIdx],
                    normArtistA = normArtists[primaryIdx],
                    durationMsA = a.durationMs,
                    normTitleB = normTitles[candidateIdx],
                    normArtistB = normArtists[candidateIdx],
                    durationMsB = b.durationMs,
                    sizeBytesA = a.sizeBytes,
                    sizeBytesB = b.sizeBytes
                )
            ) {
                return true
            }

            if (abs(a.durationMs - b.durationMs) <= EXACT_COPY_DURATION_TOLERANCE_MS) {
                val sizeDiffOk = a.sizeBytes <= 0L ||
                    b.sizeBytes <= 0L ||
                    abs(a.sizeBytes - b.sizeBytes) <= MAX_TAG_SIZE_DIFF_FOR_FINGERPRINT_BYTES
                if (sizeDiffOk) {
                    val fpA = fingerprintOf(primaryIdx)
                    if (!fpA.isNullOrEmpty()) {
                        val fpB = fingerprintOf(candidateIdx)
                        if (isExactCopy(
                                sizeBytesA = a.sizeBytes,
                                durationMsA = a.durationMs,
                                sizeBytesB = b.sizeBytes,
                                durationMsB = b.durationMs,
                                normTitleA = normTitles[primaryIdx],
                                normTitleB = normTitles[candidateIdx],
                                audioFingerprintA = fpA,
                                audioFingerprintB = fpB
                            )
                        ) {
                            return true
                        }
                    }
                }
            }
            return false
        }

        val assigned = BooleanArray(n)
        val groups = ArrayList<List<Int>>()
        val candidateSet = HashSet<Int>()

        for (p in sortedOrder) {
            if (assigned[p]) continue
            assigned[p] = true
            val members = mutableListOf(p)
            candidateSet.clear()

            val primaryTrack = tracks[p]
            if (normTitles[p].isNotEmpty()) {
                val metaKey = "${normTitles[p]}\u001F${normArtists[p]}"
                byMeta[metaKey]?.forEach { idx ->
                    if (!assigned[idx]) candidateSet.add(idx)
                }
            }
            if (primaryTrack.sizeBytes > 0L) {
                bySize[primaryTrack.sizeBytes]?.forEach { idx ->
                    if (!assigned[idx]) candidateSet.add(idx)
                }
            }
            val canFingerprintPrimary = audioFingerprintProvider != null ||
                isFileUri(primaryTrack.contentUri.trim())
            if (canFingerprintPrimary && byDurationBucket.isNotEmpty()) {
                val bucket = primaryTrack.durationMs / EXACT_COPY_DURATION_TOLERANCE_MS
                for (delta in -1L..1L) {
                    byDurationBucket[bucket + delta]?.forEach { idx ->
                        if (!assigned[idx]) {
                            val cand = tracks[idx]
                            if (abs(primaryTrack.durationMs - cand.durationMs) <= EXACT_COPY_DURATION_TOLERANCE_MS) {
                                val sizeDiffOk = primaryTrack.sizeBytes <= 0L ||
                                    cand.sizeBytes <= 0L ||
                                    abs(primaryTrack.sizeBytes - cand.sizeBytes) <= MAX_TAG_SIZE_DIFF_FOR_FINGERPRINT_BYTES
                                if (sizeDiffOk) {
                                    candidateSet.add(idx)
                                }
                            }
                        }
                    }
                }
            }

            if (candidateSet.isNotEmpty()) {
                val orderedCandidates = candidateSet.sortedBy { rankOf[it] }
                for (candIdx in orderedCandidates) {
                    if (!assigned[candIdx] && directlyMatches(p, candIdx)) {
                        assigned[candIdx] = true
                        members.add(candIdx)
                    }
                }
            }
            groups.add(members)
        }

        return groups
    }

    private fun computeCanonicalGroupId(
        primary: AudioTrack,
        memberCount: Int,
        usedGroupIds: MutableSet<String>
    ): String {
        if (memberCount <= 1) {
            return primary.contentUri
        }
        val primaryTitle = normalizeMetadataText(primary.displayTitle.ifBlank { primary.title })
        val primaryArtist = normalizeMetadataText(primary.displayArtist.ifBlank { primary.artist })
        val baseId = if (primaryTitle.isNotEmpty()) {
            val roundedSec = ((primary.durationMs + 500L) / 1000L).coerceAtLeast(0L)
            if (isUnknownOrBlankArtist(primaryArtist) && primary.sizeBytes > 0L) {
                "grp_${primaryTitle}_${primaryArtist}_${roundedSec}_${primary.sizeBytes}"
            } else {
                "grp_${primaryTitle}_${primaryArtist}_$roundedSec"
            }
        } else {
            "grp_size_${primary.sizeBytes}_${(primary.durationMs + 250L) / 500L}"
        }
        if (usedGroupIds.add(baseId)) {
            return baseId
        }
        val disambiguated = "${baseId}_${primary.id}_${primary.contentUri.hashCode()}"
        usedGroupIds.add(disambiguated)
        return disambiguated
    }

    /**
     * Computes deterministic groupIds across [tracks] at scan time using primary-anchored
     * (non-transitive) duplicate matching. Also populates estimated bitrateKbps if not already set.
     */
    fun assignGroupIds(
        tracks: List<AudioTrack>,
        audioFingerprintProvider: ((AudioTrack) -> String?)? = null
    ): List<AudioTrack> {
        if (tracks.isEmpty()) return emptyList()
        val n = tracks.size
        val indexGroups = partitionPrimaryAnchoredIndices(tracks, audioFingerprintProvider)
        val assignedGroupIds = Array(n) { "" }
        val usedGroupIds = HashSet<String>(indexGroups.size * 2)

        for (indices in indexGroups) {
            val primary = tracks[indices.first()].let { tr ->
                tr.copy(bitrateKbps = effectiveBitrateKbps(tr))
            }
            val canonicalGroupId = computeCanonicalGroupId(primary, indices.size, usedGroupIds)
            for (idx in indices) {
                assignedGroupIds[idx] = canonicalGroupId
            }
        }

        return tracks.mapIndexed { idx, track ->
            track.copy(
                groupId = assignedGroupIds[idx],
                bitrateKbps = effectiveBitrateKbps(track)
            )
        }
    }

    fun assignSongEntityGroupIds(
        entities: List<SongEntity>,
        audioFingerprintProvider: ((AudioTrack) -> String?)? = null
    ): List<SongEntity> {
        if (entities.isEmpty()) return emptyList()
        val asTracks = entities.map { entity ->
            AudioTrack(
                id = entity.mediaStoreId,
                contentUri = entity.contentUri,
                title = entity.displayTitle.ifBlank { entity.rawTitle },
                artist = entity.displayArtist.ifBlank { entity.rawArtist },
                album = entity.album,
                folderName = entity.folderName,
                mimeType = entity.mimeType,
                durationMs = entity.durationMs,
                sizeBytes = entity.sizeBytes,
                albumArtUri = entity.albumArtUri,
                dateAddedSec = entity.dateAddedSec,
                relativePath = entity.relativePath,
                displayTitle = entity.displayTitle.ifBlank { entity.rawTitle },
                displayArtist = entity.displayArtist.ifBlank { entity.rawArtist },
                displayName = entity.displayName
            )
        }
        val grouped = assignGroupIds(asTracks, audioFingerprintProvider)
        return entities.mapIndexed { idx, entity ->
            entity.copy(groupId = grouped[idx].groupId)
        }
    }

    /**
     * Groups tracks into [DuplicateGroup]s using primary-anchored (non-transitive) matching.
     *
     * Safety invariants:
     * - Trashed rows and missing files are excluded before grouping.
     * - A `content://` row can only become the primary of a duplicate group (or hide another song)
     *   if it was seen in [latestScanPresentUris] or confirmed present via [canOpenContentUri].
     * - Every member of a group directly matches that group's primary.
     * - A song with a single existing file is never hidden.
     */
    fun groupTracks(
        tracks: List<AudioTrack>,
        playCountByUri: Map<String, Int> = emptyMap(),
        lastPlayedAtByUri: Map<String, Long> = emptyMap(),
        favoriteUris: Set<String> = emptySet(),
        trashedUris: Set<String> = emptySet(),
        fileExists: (AudioTrack) -> Boolean = ::isTrackFilePresent,
        latestScanPresentUris: Set<String>? = null,
        canOpenContentUri: ((AudioTrack) -> Boolean)? = null,
        audioFingerprintProvider: ((AudioTrack) -> String?)? = null
    ): List<DuplicateGroup> {
        if (tracks.isEmpty()) return emptyList()
        val normalizedTrashed = if (trashedUris.isEmpty()) {
            emptySet()
        } else {
            trashedUris.mapTo(HashSet(trashedUris.size)) { canonicalContentUri(it) }
        }
        val normalizedLatestScan = latestScanPresentUris?.mapTo(HashSet(latestScanPresentUris.size)) {
            canonicalContentUri(it)
        }
        val eligibleTracks = tracks.filter { track ->
            val canonical = canonicalContentUri(track.contentUri)
            canonical !in normalizedTrashed &&
                track.contentUri !in trashedUris &&
                fileExists(track)
        }
        if (eligibleTracks.isEmpty()) return emptyList()

        fun isConfirmedForDuplicatePrimary(track: AudioTrack): Boolean {
            val uriStr = track.contentUri.trim()
            if (!uriStr.startsWith("content://", ignoreCase = true)) {
                return true
            }
            if (normalizedLatestScan != null) {
                val canonical = canonicalContentUri(uriStr)
                if (canonical in normalizedLatestScan) return true
                return canOpenContentUri?.invoke(track) ?: false
            }
            return canOpenContentUri?.invoke(track) ?: true
        }

        fun buildGroup(groupId: String, copies: List<AudioTrack>): DuplicateGroup {
            val sortedCopies = sortCopiesPrimacyFirst(copies)
            val isGroupFav = sortedCopies.any {
                it.isFavorite ||
                    it.contentUri in favoriteUris ||
                    canonicalContentUri(it.contentUri) in favoriteUris
            }
            val totalPlays = sortedCopies.sumOf {
                playCountByUri[it.contentUri] ?: playCountByUri[canonicalContentUri(it.contentUri)] ?: 0
            }
            val latestPlay = sortedCopies.maxOfOrNull {
                lastPlayedAtByUri[it.contentUri] ?: lastPlayedAtByUri[canonicalContentUri(it.contentUri)] ?: 0L
            } ?: 0L
            val normalizedCopies = sortedCopies.map { copy ->
                copy.copy(
                    groupId = groupId,
                    isFavorite = isGroupFav,
                    bitrateKbps = effectiveBitrateKbps(copy)
                )
            }
            return DuplicateGroup(
                groupId = groupId,
                primary = normalizedCopies.first(),
                copies = normalizedCopies,
                totalPlayCount = totalPlays,
                maxLastPlayedAt = latestPlay
            )
        }

        val usedGroupIds = HashSet<String>(eligibleTracks.size * 2)

        if (normalizedLatestScan == null && canOpenContentUri == null) {
            val indexGroups = partitionPrimaryAnchoredIndices(eligibleTracks, audioFingerprintProvider)
            return indexGroups.map { indices ->
                val memberTracks = indices.map { eligibleTracks[it] }
                val primary = memberTracks.first()
                val groupId = computeCanonicalGroupId(primary, memberTracks.size, usedGroupIds)
                buildGroup(groupId, memberTracks)
            }
        }

        val verified = ArrayList<AudioTrack>(eligibleTracks.size)
        val unverified = ArrayList<AudioTrack>()
        for (track in eligibleTracks) {
            if (isConfirmedForDuplicatePrimary(track)) {
                verified.add(track)
            } else {
                unverified.add(track)
            }
        }

        val verifiedIndexGroups = partitionPrimaryAnchoredIndices(verified, audioFingerprintProvider)
        val result = ArrayList<DuplicateGroup>(verifiedIndexGroups.size + unverified.size)
        val verifiedPrimaries = ArrayList<AudioTrack>(verifiedIndexGroups.size)

        for (indices in verifiedIndexGroups) {
            val memberTracks = indices.map { verified[it] }
            val primary = memberTracks.first()
            verifiedPrimaries.add(primary)
            val groupId = computeCanonicalGroupId(primary, memberTracks.size, usedGroupIds)
            result.add(buildGroup(groupId, memberTracks))
        }

        // Unverified rows can NEVER become primary of a multi-track group or hide any verified song.
        // If an unverified row was not seen in latestScanPresentUris AND failed canOpenContentUri, drop it.
        // Otherwise (e.g. before first scan completes, or when canOpenContentUri was not provided),
        // keep it ungrouped as a singleton ONLY if it does not duplicate an already-verified song.
        for (ghost in unverified) {
            val confirmedMissingAfterScan = normalizedLatestScan != null &&
                ghost.contentUri.startsWith("content://", ignoreCase = true) &&
                canonicalContentUri(ghost.contentUri) !in normalizedLatestScan &&
                canOpenContentUri != null
            if (confirmedMissingAfterScan) continue

            val matchesAnyVerifiedPrimary = verifiedPrimaries.any { primary ->
                areDuplicates(primary, ghost, audioFingerprintProvider)
            }
            if (matchesAnyVerifiedPrimary) continue

            result.add(buildGroup(ghost.contentUri, listOf(ghost)))
        }

        return result
    }

    /**
     * Most Played ordering contract (deduplicated groups):
     * - Only groups with `totalPlayCount >= 1`
     * - One entry per duplicate group (group count = sum of copies)
     * - `ORDER BY totalPlayCount DESC, maxLastPlayedAt DESC, title ASC` (case-insensitive)
     * - Excludes hidden/deleted tracks (caller filters hidden/deleted before grouping or passes `excludedUris`)
     */
    fun computeMostPlayedGroups(
        duplicateGroups: List<DuplicateGroup>,
        excludedUris: Set<String> = emptySet()
    ): List<DuplicateGroup> {
        val normalizedExcluded = if (excludedUris.isEmpty()) {
            emptySet()
        } else {
            excludedUris.mapTo(HashSet(excludedUris.size)) { canonicalContentUri(it) }
        }
        return duplicateGroups.asSequence()
            .filter { group ->
                group.totalPlayCount >= 1 &&
                    group.copies.any { copy ->
                        copy.contentUri !in excludedUris &&
                            canonicalContentUri(copy.contentUri) !in normalizedExcluded
                    }
            }
            .sortedWith(
                compareByDescending<DuplicateGroup> { it.totalPlayCount }
                    .thenByDescending { it.maxLastPlayedAt }
                    .thenBy { it.primary.displayTitle.ifBlank { it.primary.title }.lowercase() }
            )
            .toList()
    }

    /**
     * Most Played entries respecting the "Hide duplicates" ([showDuplicatesOnce]) preference:
     * - When [showDuplicatesOnce] is true: deduplicates by duplicate group (sums counts across copies).
     * - When [showDuplicatesOnce] is false: returns each individual copy with its own play count >= 1,
     *   matching Recently played behavior.
     */
    fun computeMostPlayed(
        duplicateGroups: List<DuplicateGroup>,
        showDuplicatesOnce: Boolean,
        playCountByUri: Map<String, Int> = emptyMap(),
        lastPlayedAtByUri: Map<String, Long> = emptyMap(),
        excludedUris: Set<String> = emptySet()
    ): List<MostPlayedEntry> {
        if (showDuplicatesOnce) {
            return computeMostPlayedGroups(
                duplicateGroups = duplicateGroups,
                excludedUris = excludedUris
            ).map { group ->
                MostPlayedEntry(
                    track = group.primary,
                    playCount = group.totalPlayCount,
                    lastPlayedAt = group.maxLastPlayedAt
                )
            }
        }

        val normalizedExcluded = if (excludedUris.isEmpty()) {
            emptySet()
        } else {
            excludedUris.mapTo(HashSet(excludedUris.size)) { canonicalContentUri(it) }
        }
        val normalizedCounts = HashMap<String, Int>(playCountByUri.size * 2)
        for ((uri, count) in playCountByUri) {
            val canonical = canonicalContentUri(uri)
            normalizedCounts[canonical] = maxOf(normalizedCounts[canonical] ?: 0, count)
        }
        val normalizedLastPlayed = HashMap<String, Long>(lastPlayedAtByUri.size * 2)
        for ((uri, ts) in lastPlayedAtByUri) {
            val canonical = canonicalContentUri(uri)
            normalizedLastPlayed[canonical] = maxOf(normalizedLastPlayed[canonical] ?: 0L, ts)
        }

        return duplicateGroups.asSequence()
            .flatMap { it.copies.asSequence() }
            .filter { copy ->
                copy.contentUri !in excludedUris &&
                    canonicalContentUri(copy.contentUri) !in normalizedExcluded
            }
            .mapNotNull { copy ->
                val canonical = canonicalContentUri(copy.contentUri)
                val count = normalizedCounts[canonical] ?: playCountByUri[copy.contentUri] ?: 0
                if (count < 1) return@mapNotNull null
                val lastPlayed = normalizedLastPlayed[canonical] ?: lastPlayedAtByUri[copy.contentUri] ?: 0L
                MostPlayedEntry(
                    track = copy,
                    playCount = count,
                    lastPlayedAt = lastPlayed
                )
            }
            .sortedWith(
                compareByDescending<MostPlayedEntry> { it.playCount }
                    .thenByDescending { it.lastPlayedAt }
                    .thenBy { it.track.displayTitle.ifBlank { it.track.title }.lowercase() }
                    .thenBy { it.track.contentUri }
            )
            .toList()
    }
}
