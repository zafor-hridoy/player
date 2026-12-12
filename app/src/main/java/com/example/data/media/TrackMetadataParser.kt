package com.example.data.media

import android.content.Context
import com.example.data.model.AudioTrack
import java.util.concurrent.ConcurrentHashMap

data class ParsedTrackMetadata(
    val title: String,
    val artist: String
)

/**
 * Single deterministic metadata parser used on scan, import, download, and Room backfill.
 * - Keeps valid ID3 title/artist intact (stripping only download/YouTube junk if present).
 * - When ID3 artist is missing or generic ("<unknown>", "Unknown Artist"), strips file extensions,
 *   downloader prefixes ("y2mate.com - "), leading track numbers ("01 - "), pipe suffixes, and
 *   noise tags ("(Official Music Video)", "(Lyrics)", "[HD]", etc.), then splits Title – Artist
 *   while preserving "&", "ft.", "feat." as part of the artist.
 * - Falls back to "Unknown artist" when no artist can be determined.
 */
object TrackMetadataParser {

    const val METADATA_VERSION = 5
    const val UNKNOWN_ARTIST = "Unknown artist"

    private val fileExtRegex = Regex("""\.(mp3|m4a|wav|flac|ogg|opus|aac|webm|wma|mp4)$""", RegexOption.IGNORE_CASE)
    private val noiseTagRegex = Regex(
        """\s*[\(\[]\s*(?:official(?:\s+(?:music|lyric(?:s)?|audio|hd|4k))?\s*(?:video|audio|visuali[sz]er|mv)?|""" +
            """music\s+video|lyric(?:s)?\s*(?:video|visuali[sz]er)?|audio\s*(?:only)?|full\s+(?:song|audio|video|hd)|""" +
            """visuali[sz]er|mv|m/v|hd|hq|4k|uhd|320\s*kbps|256\s*kbps|192\s*kbps|128\s*kbps|mp3|""" +
            """download|y2mate[^\)\]]*|explicit|clean\s+version)\s*[\)\]]""",
        RegexOption.IGNORE_CASE
    )
    private val trailingTitleFillerBeforeSepOrEndRegex = Regex(
        """(?<=\S)\s+\b(?:official\s+lyric(?:s)?\s+visuali[sz]er|official\s+lyric(?:s)?\s+video|""" +
            """official\s+music\s+video|official\s+visuali[sz]er|official\s+audio|official\s+video|""" +
            """official\s+song|lyric(?:s)?\s+visuali[sz]er|lyric(?:s)?\s+video|""" +
            """lyrical\s+video|visuali[sz]er|full\s+song|full\s+video|full\s+audio|audio\s+song|""" +
            """video\s+song|audio\s+only|lyrical|lyrics|lyric|audio|hd|4k|uhd)\b(?=\s+[-–—|]|\s*[–—|]|\s*$)""",
        RegexOption.IGNORE_CASE
    )
    private val fillerSegmentRegex = Regex(
        """^(?:official(?:\s+(?:music|lyric(?:s)?|audio|hd|4k))?\s*(?:video|audio|visuali[sz]er|song|mv|m/v)?|""" +
            """music\s+video|lyric(?:s)?\s*(?:video|visuali[sz]er)?|lyrical(?:\s+video)?|""" +
            """visuali[sz]er|audio(?:\s+(?:only|song))?|video\s+song|full\s+(?:song|audio|video|hd)|""" +
            """hd|hq|4k|uhd|mv|m/v|mp3|320\s*kbps|256\s*kbps|192\s*kbps|128\s*kbps|""" +
            """subscribe(?:\s+now)?|label|channel)$""",
        RegexOption.IGNORE_CASE
    )
    private val segmentDelimiterRegex = Regex("""\s*\|\s*|\s+[–—-]\s+|[–—]""")
    private val downloaderPrefixRegex = Regex(
        """^(?:y2mate\.[a-z]{2,4}|yt1s\.[a-z]{2,4}|ytmp3\.[a-z]{2,4}|ssyoutube\.com|mp3juices\.cc|savefrom\.net|snaptube|tubidy)\s*[-–—_:]+\s*""",
        RegexOption.IGNORE_CASE
    )
    private val leadingTrackNumberRegex = Regex("""^(?:\d{1,3}\s*[-–—.]\s*|0\d\s+(?=[A-Za-z]))""")
    private val multiSpaceRegex = Regex("""\s{2,}""")
    private val underscoreAsSpaceRegex = Regex("""(?<=\w)_(?=\w)""")
    private val collabHintRegex = Regex(
        """(?:&|,\s|\s+(?:feat\.?|ft\.?|featuring)\b|\s+[xX]\s+|\s+and\s+)""",
        RegexOption.IGNORE_CASE
    )
    private val channelSuffixRegex = Regex(
        """(?:VEVO|(?:^|[\s._-])(?:Official|Music|Records|TV))$""",
        RegexOption.IGNORE_CASE
    )
    private val loggedDecisions = ConcurrentHashMap<String, Boolean>()

    private fun logMetadataDecision(raw: String, result: ParsedTrackMetadata, rule: String) {
        val key = "${raw.take(60)}|${result.title}|${result.artist}|$rule"
        if (loggedDecisions.size > 256) {
            loggedDecisions.clear()
        }
        if (loggedDecisions.putIfAbsent(key, true) == null) {
            com.example.diagnostics.AppDiagnosticsLog.log(
                com.example.diagnostics.DiagCategory.METADATA,
                "\"${raw.take(48)}\" -> \"${result.title}\" / \"${result.artist}\" ($rule)"
            )
        }
    }

    private fun addArtistAndIndividuals(target: MutableSet<String>, artistRaw: String) {
        val trimmed = artistRaw.trim()
        if (isMissingArtist(trimmed) || isFillerSegment(trimmed) || trimmed.length < 2) return
        target.add(trimmed)
        val parts = splitCollabArtists(trimmed)
        if (parts.size > 1) {
            for (part in parts) {
                if (!isMissingArtist(part) && !isFillerSegment(part) && part.length >= 2) {
                    target.add(part)
                }
            }
        }
    }

    /**
     * Collects known library artists from real ID3/MediaStore tags and confirmed parses
     * (files whose artist side is unambiguously identified by collab credits or channel suffixes),
     * also learning individual names from multi-artist strings.
     */
    fun collectKnownArtists(items: Iterable<Pair<String, String>>): Set<String> {
        val result = LinkedHashSet<String>()
        for ((rawTitle, rawArtist) in items) {
            val trimmedArtist = rawArtist.trim()
            if (!isMissingArtist(trimmedArtist)) {
                addArtistAndIndividuals(result, trimmedArtist)
                continue
            }
            val cleaned = cleanJunk(raw = rawTitle, stripTrackNumber = true, useOriginalTitle = false)
            val segments = splitNonFillerSegments(cleaned)
            if (segments.size < 2) continue
            val collabSegs = segments.filter { hasCollabArtistHint(it) }
            if (collabSegs.size == 1) {
                addArtistAndIndividuals(result, collabSegs.first())
                continue
            }
            val channelSegs = segments.filter { hasChannelSuffixHint(it) }
            if (channelSegs.size == 1) {
                addArtistAndIndividuals(result, channelSegs.first())
            }
        }
        return result
    }

    fun parse(
        rawTitle: String,
        rawArtist: String = "",
        album: String = "",
        folderName: String = "",
        knownArtists: Set<String> = emptySet(),
        useOriginalTitle: Boolean = false,
        swapTitleArtist: Boolean = false
    ): ParsedTrackMetadata {
        val trimmedArtist = rawArtist.trim()
        val artistMissing = isMissingArtist(trimmedArtist)

        // Rule (a): real ID3/MediaStore artist tag is artist; title is the other side (or title tag).
        if (!artistMissing) {
            val cleanedTitle = cleanJunk(
                raw = rawTitle,
                stripTrackNumber = false,
                useOriginalTitle = useOriginalTitle
            )
            val segments = splitNonFillerSegments(cleanedTitle)
            val finalTitle = when {
                segments.size >= 2 -> {
                    val artistIdx = segments.indexOfFirst { artistMatchesCandidate(trimmedArtist, it) }
                    when {
                        artistIdx >= 0 -> {
                            val remaining = segments.filterIndexed { idx, _ -> idx != artistIdx }
                            remaining.firstOrNull() ?: cleanedTitle
                        }
                        else -> segments.joinToString(" - ")
                    }
                }
                segments.size == 1 -> segments.first()
                else -> cleanedTitle
            }
            val strippedTitle = stripTrailingTitleFiller(finalTitle, useOriginalTitle = useOriginalTitle)
                .ifBlank { rawTitle.trim().ifBlank { "Unknown track" } }
            val result = applySwapIfRequested(
                title = strippedTitle,
                artist = trimmedArtist,
                swapTitleArtist = swapTitleArtist,
                useOriginalTitle = useOriginalTitle
            )
            logMetadataDecision(rawTitle, result, "id3-artist")
            return result
        }

        val cleanedRawTitle = cleanJunk(
            raw = rawTitle,
            stripTrackNumber = true,
            useOriginalTitle = useOriginalTitle
        )

        val expandedKnown = LinkedHashSet<String>()
        for (candidate in knownArtists) {
            addArtistAndIndividuals(expandedKnown, candidate)
        }
        val validKnownArtists = expandedKnown.toList()

        // Split into non-filler segments across |, –, —, and " - "
        val segments = splitNonFillerSegments(cleanedRawTitle)

        if (segments.size <= 1) {
            val singleText = segments.firstOrNull() ?: cleanedRawTitle

            // NO SEPARATOR: check full/individual known artist prefix or suffix, or >= 2-word common prefix
            val knownSplit = splitByKnownArtistPrefixOrSuffix(singleText, validKnownArtists)
            if (knownSplit != null) {
                val (splitTitle, splitArtist, ruleName) = knownSplit
                val cleanedTitle = stripTrailingTitleFiller(splitTitle, useOriginalTitle = useOriginalTitle)
                    .ifBlank { singleText }
                val result = applySwapIfRequested(
                    title = cleanedTitle,
                    artist = splitArtist,
                    swapTitleArtist = swapTitleArtist,
                    useOriginalTitle = useOriginalTitle
                )
                logMetadataDecision(rawTitle, result, ruleName)
                return result
            }

            val featRegex = Regex("""^(.+?)\s+(?:ft\.?|feat\.?|featuring)\s+(.+)$""", RegexOption.IGNORE_CASE)
            val featMatch = featRegex.find(singleText)
            if (featMatch != null) {
                val featTitle = stripTrailingTitleFiller(
                    title = featMatch.groupValues[1].trim(),
                    useOriginalTitle = useOriginalTitle
                ).ifBlank { singleText }
                val featArtist = featMatch.groupValues[2].trim().ifBlank { UNKNOWN_ARTIST }
                val result = applySwapIfRequested(
                    title = featTitle,
                    artist = featArtist,
                    swapTitleArtist = swapTitleArtist,
                    useOriginalTitle = useOriginalTitle
                )
                logMetadataDecision(rawTitle, result, "feat-split")
                return result
            }
            val singleTitle = stripTrailingTitleFiller(singleText, useOriginalTitle = useOriginalTitle)
                .ifBlank { rawTitle.trim().ifBlank { "Unknown track" } }
            val result = ParsedTrackMetadata(
                title = singleTitle,
                artist = UNKNOWN_ARTIST
            )
            logMetadataDecision(rawTitle, result, "single-title")
            return result
        }

        if (segments.size >= 3) {
            // 3+ non-filler segments: first segment matching a known artist is artist, next segment is title.
            val knownIdx = segments.indexOfFirst { seg ->
                validKnownArtists.any { known -> artistMatchesCandidate(known, seg) }
            }
            if (knownIdx >= 0) {
                val artistSeg = segments[knownIdx]
                val titleSeg = segments.getOrNull(knownIdx + 1) ?: segments.getOrNull(knownIdx - 1) ?: cleanedRawTitle
                val cleanedTitle = stripTrailingTitleFiller(titleSeg.trim(), useOriginalTitle = useOriginalTitle)
                    .ifBlank { titleSeg.trim() }
                val result = applySwapIfRequested(
                    title = cleanedTitle,
                    artist = artistSeg.trim().ifBlank { UNKNOWN_ARTIST },
                    swapTitleArtist = swapTitleArtist,
                    useOriginalTitle = useOriginalTitle
                )
                logMetadataDecision(rawTitle, result, "multi-seg-known-artist")
                return result
            }
            val collabIdx = segments.indexOfFirst { hasCollabArtistHint(it) }
            if (collabIdx >= 0) {
                val artistSeg = segments[collabIdx]
                val titleSeg = segments.getOrNull(if (collabIdx == 0) 1 else 0) ?: cleanedRawTitle
                val cleanedTitle = stripTrailingTitleFiller(titleSeg.trim(), useOriginalTitle = useOriginalTitle)
                    .ifBlank { titleSeg.trim() }
                val result = applySwapIfRequested(
                    title = cleanedTitle,
                    artist = artistSeg.trim().ifBlank { UNKNOWN_ARTIST },
                    swapTitleArtist = swapTitleArtist,
                    useOriginalTitle = useOriginalTitle
                )
                logMetadataDecision(rawTitle, result, "multi-seg-collab")
                return result
            }
        }

        val leftSide = segments[0]
        val rightSide = segments[1]

        // Rule (b): side matching an artist already known in the library is artist.
        val leftMatchesKnown = validKnownArtists.any { known -> artistMatchesCandidate(known, leftSide) }
        val rightMatchesKnown = validKnownArtists.any { known -> artistMatchesCandidate(known, rightSide) }

        // Rule (c): side containing collab markers ("&", " feat.", " ft.", " x ", " X ", ", ", " and ") is artist.
        val leftHasCollab = hasCollabArtistHint(leftSide)
        val rightHasCollab = hasCollabArtistHint(rightSide)

        // Rule (d): side ending in channel suffixes ("VEVO", "Official", "Music", "Records", "TV") is artist.
        val leftIsChannel = hasChannelSuffixHint(leftSide)
        val rightIsChannel = hasChannelSuffixHint(rightSide)

        val (resolvedTitle, resolvedArtist, ruleName) = when {
            leftMatchesKnown && !rightMatchesKnown -> Triple(rightSide, leftSide, "known-left")
            rightMatchesKnown && !leftMatchesKnown -> Triple(leftSide, rightSide, "known-right")
            leftHasCollab && !rightHasCollab -> Triple(rightSide, leftSide, "collab-left")
            rightHasCollab && !leftHasCollab -> Triple(leftSide, rightSide, "collab-right")
            leftIsChannel && !rightIsChannel -> Triple(rightSide, leftSide, "channel-left")
            rightIsChannel && !leftIsChannel -> Triple(leftSide, rightSide, "channel-right")
            // Rule (e): otherwise default to "Artist – Title" (left = artist, right = title)
            else -> Triple(rightSide, leftSide, "default-artist-title")
        }

        val finalResolvedTitle = stripTrailingTitleFiller(
            title = resolvedTitle.trim(),
            useOriginalTitle = useOriginalTitle
        ).ifBlank { cleanedRawTitle }
        val finalResolvedArtist = resolvedArtist.trim().ifBlank { UNKNOWN_ARTIST }

        val result = applySwapIfRequested(
            title = finalResolvedTitle,
            artist = finalResolvedArtist,
            swapTitleArtist = swapTitleArtist,
            useOriginalTitle = useOriginalTitle
        )
        logMetadataDecision(rawTitle, result, ruleName)
        return result
    }

    fun parse(
        track: AudioTrack,
        otherTracks: List<AudioTrack> = emptyList(),
        useOriginalTitle: Boolean = track.useOriginalTitle,
        swapTitleArtist: Boolean = track.swapTitleArtist
    ): ParsedTrackMetadata {
        val knownArtists = collectKnownArtists(
            otherTracks.map { it.title to it.artist }
        )
        return parse(
            rawTitle = track.title,
            rawArtist = track.artist,
            album = track.album,
            folderName = track.folderName,
            knownArtists = knownArtists,
            useOriginalTitle = useOriginalTitle,
            swapTitleArtist = swapTitleArtist
        )
    }

    fun computeParsed(
        track: AudioTrack,
        otherTracks: List<AudioTrack> = emptyList()
    ): ParsedTrackMetadata = parse(track, otherTracks)

    fun isMissingArtist(artist: String): Boolean {
        val norm = artist.trim().lowercase()
        return norm.isEmpty() ||
            norm == "unknown artist" ||
            norm == "<unknown>" ||
            norm == "unknown" ||
            norm == "various artists"
    }

    private fun isFillerSegment(segment: String): Boolean {
        val trimmed = segment.trim()
        if (trimmed.isEmpty()) return true
        return fillerSegmentRegex.matches(trimmed)
    }

    private fun splitNonFillerSegments(text: String): List<String> {
        val rawParts = segmentDelimiterRegex.split(text)
            .map { it.trim('-', '–', '—', '|', ' ') }
            .filter { it.isNotEmpty() }
        if (rawParts.size <= 1) return rawParts
        val nonFiller = rawParts.filterNot { isFillerSegment(it) }
        return if (nonFiller.isNotEmpty()) nonFiller else rawParts
    }

    private fun applySwapIfRequested(
        title: String,
        artist: String,
        swapTitleArtist: Boolean,
        useOriginalTitle: Boolean
    ): ParsedTrackMetadata {
        if (!swapTitleArtist || artist.isBlank() || artist.equals(UNKNOWN_ARTIST, ignoreCase = true)) {
            return ParsedTrackMetadata(title = title, artist = artist)
        }
        val swappedTitle = stripTrailingTitleFiller(artist, useOriginalTitle = useOriginalTitle)
            .ifBlank { artist }
        val swappedArtist = title.ifBlank { UNKNOWN_ARTIST }
        return ParsedTrackMetadata(title = swappedTitle, artist = swappedArtist)
    }

    private fun hasCollabArtistHint(side: String): Boolean {
        if (side.contains('&') || side.contains(", ")) return true
        return collabHintRegex.containsMatchIn(side)
    }

    private fun hasChannelSuffixHint(side: String): Boolean {
        return channelSuffixRegex.containsMatchIn(side.trim())
    }

    private fun splitByKnownArtistPrefixOrSuffix(
        cleanedText: String,
        knownArtists: List<String>
    ): Triple<String, String, String>? {
        if (knownArtists.isEmpty()) return null
        val sortedKnown = knownArtists.distinctBy { normalizeArtistKey(it) }
            .sortedByDescending { it.length }
        for (artist in sortedKnown) {
            val patternBody = buildFlexibleArtistRegexPattern(artist)
            if (patternBody.isBlank()) continue
            val prefixRegex = Regex("""^$patternBody\s+(.+)$""", RegexOption.IGNORE_CASE)
            prefixRegex.find(cleanedText)?.let { match ->
                val remainder = match.groupValues[1].trim('-', '–', '—', '|', ' ')
                if (remainder.isNotEmpty()) {
                    return Triple(remainder, artist, "known-prefix")
                }
            }
            val suffixRegex = Regex("""^(.+?)\s+$patternBody$""", RegexOption.IGNORE_CASE)
            suffixRegex.find(cleanedText)?.let { match ->
                val remainder = match.groupValues[1].trim('-', '–', '—', '|', ' ')
                if (remainder.isNotEmpty()) {
                    return Triple(remainder, artist, "known-suffix")
                }
            }
        }

        // Common >= 2-word prefix with any known artist string (e.g. known "Murtaza Qizilbash Samar Jafri"
        // matching "Murtaza Qizilbash Hum" -> artist "Murtaza Qizilbash", title "Hum")
        val textWords = cleanedText.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (textWords.size >= 3) {
            var bestMatchLen = 0
            var bestArtistWords: List<String>? = null
            for (artist in sortedKnown) {
                val artistWords = artist.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
                if (artistWords.size < 2) continue
                val maxCommon = minOf(textWords.size - 1, artistWords.size)
                var common = 0
                while (common < maxCommon &&
                    normalizeWord(textWords[common]) == normalizeWord(artistWords[common]) &&
                    normalizeWord(textWords[common]).isNotEmpty()
                ) {
                    common++
                }
                if (common >= 2 && common > bestMatchLen) {
                    bestMatchLen = common
                    bestArtistWords = artistWords.subList(0, common)
                }
            }
            if (bestMatchLen >= 2 && bestArtistWords != null) {
                val remainder = textWords.subList(bestMatchLen, textWords.size)
                    .joinToString(" ")
                    .trim('-', '–', '—', '|', ' ')
                if (remainder.isNotEmpty()) {
                    return Triple(remainder, bestArtistWords.joinToString(" "), "known-word-prefix")
                }
            }
        }
        return null
    }

    private fun normalizeWord(word: String): String =
        word.lowercase().replace(Regex("""[^a-z0-9]"""), "")

    private fun buildFlexibleArtistRegexPattern(artist: String): String {
        val tokens = artist.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return ""
        val sb = StringBuilder()
        for (i in tokens.indices) {
            val tok = tokens[i]
            val piece = tok.split("&").joinToString("""\s*&\s*""") { part ->
                part.split(",").joinToString("""\s*,\s*""") { Regex.escape(it) }
            }
            if (i > 0) {
                val prev = tokens[i - 1]
                if (prev == "&" || tok == "&" || prev.endsWith(",") || tok.startsWith(",")) {
                    sb.append("""\s*""")
                } else {
                    sb.append("""\s+""")
                }
            }
            sb.append(piece)
        }
        return sb.toString()
    }

    private fun stripTrailingTitleFiller(
        title: String,
        useOriginalTitle: Boolean = false
    ): String {
        if (useOriginalTitle) return title.trim()
        var s = title.trim()
        var prev: String
        do {
            prev = s
            s = trailingTitleFillerBeforeSepOrEndRegex.replace(s, "").trim()
        } while (s != prev)
        return s.ifBlank { title.trim() }
    }

    private fun cleanJunk(
        raw: String,
        stripTrackNumber: Boolean,
        useOriginalTitle: Boolean = false
    ): String {
        var s = raw.trim()
        s = fileExtRegex.replace(s, "")
        if (!s.contains(' ') && s.contains('_')) {
            s = underscoreAsSpaceRegex.replace(s, " ")
        }
        s = downloaderPrefixRegex.replace(s, "")
        if (stripTrackNumber) {
            s = leadingTrackNumberRegex.replace(s, "")
        }
        var prev: String
        do {
            prev = s
            s = noiseTagRegex.replace(s, "")
            s = s.replace(Regex("""\s*[\(\[]\s*[\)\]]"""), "")
            if (!useOriginalTitle) {
                s = trailingTitleFillerBeforeSepOrEndRegex.replace(s, "")
            }
        } while (s != prev)
        s = multiSpaceRegex.replace(s, " ").trim()
        return s.trim('-', '–', '—', '|', ' ')
    }

    /**
     * Matches a known artist/channel against a candidate side (case-insensitive, ignoring
     * "&"/"," spacing and handling collab credits like "Artist A & Artist B", "Artist A ft. B").
     */
    private fun artistMatchesCandidate(knownArtist: String, candidateSide: String): Boolean {
        val keyKnown = normalizeArtistKey(knownArtist)
        val keyCandidate = normalizeArtistKey(candidateSide)
        if (keyKnown.length < 2 || keyCandidate.length < 2) return false
        if (keyKnown == keyCandidate) return true

        val candidateParts = splitCollabArtists(candidateSide).map(::normalizeArtistKey)
        val knownParts = splitCollabArtists(knownArtist).map(::normalizeArtistKey)
        return candidateParts.any { part -> part.length >= 2 && part in knownParts }
    }

    private fun splitCollabArtists(text: String): List<String> {
        return text.split(Regex("""\s*(?:&|,|\bft\.?\b|\bfeat\.?\b|\bfeaturing\b|\bx\b|\band\b)\s*""", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    private fun normalizeArtistKey(s: String): String {
        return s.lowercase()
            .replace(Regex("""\s*&\s*"""), "&")
            .replace(Regex("""\s*,\s*"""), ",")
            .replace(Regex("""[^a-z0-9&,\s]"""), "")
            .replace(multiSpaceRegex, " ")
            .trim()
    }
}

private val STANDARD_KBPS_RATES = intArrayOf(96, 128, 160, 192, 256, 320)

fun roundToStandardBitrateKbps(rawKbps: Int): Int {
    if (rawKbps <= 0) return 0
    var best = STANDARD_KBPS_RATES[0]
    var bestDiff = kotlin.math.abs(rawKbps - best)
    for (i in 1 until STANDARD_KBPS_RATES.size) {
        val candidate = STANDARD_KBPS_RATES[i]
        val diff = kotlin.math.abs(rawKbps - candidate)
        if (diff < bestDiff) {
            bestDiff = diff
            best = candidate
        }
    }
    return best
}

fun detectAudioFormatLabel(mimeType: String, contentUri: String): String {
    val mime = mimeType.lowercase()
    val uri = contentUri.lowercase()
    return when {
        mime.contains("flac") || uri.endsWith(".flac") -> "FLAC"
        mime.contains("opus") || uri.endsWith(".opus") -> "OPUS"
        mime.contains("ogg") || uri.endsWith(".ogg") -> "OGG"
        mime.contains("wav") || mime.contains("x-wav") || uri.endsWith(".wav") -> "WAV"
        mime.contains("mp4") || mime.contains("aac") || uri.endsWith(".m4a") || uri.endsWith(".aac") -> "AAC"
        else -> "MP3"
    }
}

fun buildNowPlayingInfoChips(
    mimeType: String,
    contentUri: String,
    bitrateKbps: Int?,
    playCount: Int,
    isFavorite: Boolean
): List<String> {
    val chips = ArrayList<String>(3)
    val format = detectAudioFormatLabel(mimeType, contentUri)
    val roundedBitrate = bitrateKbps?.takeIf { it > 0 }?.let(::roundToStandardBitrateKbps)
    chips.add(if (roundedBitrate != null && roundedBitrate > 0) "$format · $roundedBitrate kbps" else format)
    if (playCount > 0) {
        chips.add("Played ${playCount}×")
    }
    if (isFavorite) {
        chips.add("Favorite")
    }
    return chips.take(3)
}

object TrackBitrateCache {
    private val cache = object : android.util.LruCache<String, Int>(256) {}
    private const val NO_BITRATE = -1

    fun getCached(trackUri: String): Int? {
        if (trackUri.isBlank()) return null
        val key = com.example.data.model.canonicalContentUri(trackUri)
        val v = cache.get(key) ?: cache.get(trackUri) ?: return null
        return if (v == NO_BITRATE) null else v
    }

    fun deleteForTrack(trackUri: String) {
        if (trackUri.isBlank()) return
        com.example.data.model.contentUriVariants(trackUri).forEach { variant ->
            cache.remove(variant)
        }
    }

    suspend fun getOrLoad(context: Context, trackUri: String): Int? {
        val key = com.example.data.model.canonicalContentUri(trackUri)
        cache.get(key)?.let { cached ->
            return if (cached == NO_BITRATE) null else cached
        }
        val appContext = context.applicationContext ?: context
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            cache.get(key)?.let { cached ->
                return@withContext if (cached == NO_BITRATE) null else cached
            }
            val retriever = android.media.MediaMetadataRetriever()
            val resolved = try {
                val uri = android.net.Uri.parse(trackUri)
                if (uri.scheme.equals("file", ignoreCase = true) && uri.path != null) {
                    retriever.setDataSource(uri.path)
                } else {
                    retriever.setDataSource(appContext, uri)
                }
                val rawBps = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)
                    ?.trim()
                    ?.toLongOrNull()
                    ?: 0L
                val rawKbps = (rawBps / 1000L).toInt()
                if (rawKbps > 0) roundToStandardBitrateKbps(rawKbps) else null
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
            cache.put(key, resolved ?: NO_BITRATE)
            resolved
        }
    }
}
