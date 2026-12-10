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

    const val METADATA_VERSION = 3
    const val UNKNOWN_ARTIST = "Unknown artist"

    private val fileExtRegex = Regex("""\.(mp3|m4a|wav|flac|ogg|opus|aac|webm|wma|mp4)$""", RegexOption.IGNORE_CASE)
    private val pipeSuffixRegex = Regex("""\s*\|.*$""")
    private val noiseTagRegex = Regex(
        """\s*[\(\[]\s*(?:official(?:\s+(?:music|lyric(?:s)?|audio|hd|4k))?\s*(?:video|audio|visuali[sz]er|mv)?|""" +
            """music\s+video|lyric(?:s)?\s*(?:video|visuali[sz]er)?|audio\s*(?:only)?|full\s+(?:song|audio|video|hd)|""" +
            """visuali[sz]er|mv|m/v|hd|hq|4k|uhd|320\s*kbps|256\s*kbps|192\s*kbps|128\s*kbps|mp3|""" +
            """download|y2mate[^\)\]]*|explicit|clean\s+version)\s*[\)\]]""",
        RegexOption.IGNORE_CASE
    )
    private val trailingTitleFillerBeforeSepOrEndRegex = Regex(
        """(?<=\S)\s+\b(?:official\s+lyric(?:s)?\s+visuali[sz]er|official\s+lyric(?:s)?\s+video|""" +
            """official\s+visuali[sz]er|lyric(?:s)?\s+visuali[sz]er|lyric(?:s)?\s+video|""" +
            """lyrical\s+video|visuali[sz]er|full\s+song|full\s+video|audio\s+song|""" +
            """video\s+song|official\s+song|lyrical|lyrics|lyric)\b(?=\s+[-–—|]|\s*[–—|]|\s*$)""",
        RegexOption.IGNORE_CASE
    )
    private val downloaderPrefixRegex = Regex(
        """^(?:y2mate\.[a-z]{2,4}|yt1s\.[a-z]{2,4}|ytmp3\.[a-z]{2,4}|ssyoutube\.com|mp3juices\.cc|savefrom\.net|snaptube|tubidy)\s*[-–—_:]+\s*""",
        RegexOption.IGNORE_CASE
    )
    private val leadingTrackNumberRegex = Regex("""^(?:\d{1,3}\s*[-–—.]\s*|0\d\s+(?=[A-Za-z]))""")
    private val multiSpaceRegex = Regex("""\s{2,}""")
    private val underscoreAsSpaceRegex = Regex("""(?<=\w)_(?=\w)""")
    private val genericNames = setOf(
        "",
        "unknown",
        "unknown artist",
        "<unknown>",
        "unknown album",
        "single / unknown",
        "various artists",
        "music",
        "download",
        "downloads",
        "encorde",
        "audio",
        "songs",
        "imported",
        "imported audio",
        "device storage",
        "0",
        "internal storage"
    )

    fun parse(
        rawTitle: String,
        rawArtist: String = "",
        album: String = "",
        folderName: String = "",
        knownArtists: Set<String> = emptySet(),
        useOriginalTitle: Boolean = false
    ): ParsedTrackMetadata {
        val trimmedArtist = rawArtist.trim()
        val artistMissing = isMissingArtist(trimmedArtist)

        if (!artistMissing) {
            val cleanedTitle = cleanJunk(
                raw = rawTitle,
                stripTrackNumber = false,
                useOriginalTitle = useOriginalTitle
            )
            val split = splitTitleArtistSides(cleanedTitle)
            val finalTitle = if (split != null) {
                val (left, right) = split
                when {
                    artistMatchesCandidate(trimmedArtist, left) -> right
                    artistMatchesCandidate(trimmedArtist, right) -> left
                    else -> cleanedTitle
                }
            } else {
                cleanedTitle
            }
            val strippedTitle = stripTrailingTitleFiller(finalTitle, useOriginalTitle = useOriginalTitle)
            return ParsedTrackMetadata(
                title = strippedTitle.ifBlank { rawTitle.trim().ifBlank { "Unknown track" } },
                artist = trimmedArtist
            )
        }

        val cleanedRawTitle = cleanJunk(
            raw = rawTitle,
            stripTrackNumber = true,
            useOriginalTitle = useOriginalTitle
        )

        // Artist is missing / "Unknown artist" — parse sides from cleaned title/filename
        val split = splitTitleArtistSides(cleanedRawTitle)
        if (split == null) {
            val featRegex = Regex("""^(.+?)\s+(?:ft\.?|feat\.?|featuring)\s+(.+)$""", RegexOption.IGNORE_CASE)
            val featMatch = featRegex.find(cleanedRawTitle)
            if (featMatch != null) {
                val featTitle = stripTrailingTitleFiller(
                    title = featMatch.groupValues[1].trim(),
                    useOriginalTitle = useOriginalTitle
                )
                return ParsedTrackMetadata(
                    title = featTitle.ifBlank { cleanedRawTitle },
                    artist = featMatch.groupValues[2].trim().ifBlank { UNKNOWN_ARTIST }
                )
            }
            val singleTitle = stripTrailingTitleFiller(cleanedRawTitle, useOriginalTitle = useOriginalTitle)
            return ParsedTrackMetadata(
                title = singleTitle.ifBlank { rawTitle.trim().ifBlank { "Unknown track" } },
                artist = UNKNOWN_ARTIST
            )
        }

        val (leftSide, rightSide) = split

        val hints = buildSet {
            knownArtists.forEach { a ->
                val clean = a.trim()
                if (!isMissingArtist(clean)) add(clean)
            }
            val albumHint = album.trim()
            if (albumHint.lowercase() !in genericNames) add(albumHint)
            val folderHint = folderName.trim()
            if (folderHint.lowercase() !in genericNames) add(folderHint)
        }

        val leftMatchesKnown = hints.any { known -> artistMatchesCandidate(known, leftSide) }
        val rightMatchesKnown = hints.any { known -> artistMatchesCandidate(known, rightSide) }

        val (resolvedTitle, resolvedArtist) = when {
            leftMatchesKnown && !rightMatchesKnown -> rightSide to leftSide
            rightMatchesKnown && !leftMatchesKnown -> leftSide to rightSide
            // Default rule: "Title – Artist"
            else -> leftSide to rightSide
        }

        val finalResolvedTitle = stripTrailingTitleFiller(
            title = resolvedTitle.trim(),
            useOriginalTitle = useOriginalTitle
        )
        return ParsedTrackMetadata(
            title = finalResolvedTitle.ifBlank { cleanedRawTitle },
            artist = resolvedArtist.trim().ifBlank { UNKNOWN_ARTIST }
        )
    }

    fun parse(
        track: AudioTrack,
        otherTracks: List<AudioTrack> = emptyList(),
        useOriginalTitle: Boolean = track.useOriginalTitle
    ): ParsedTrackMetadata {
        val knownArtists = buildSet {
            otherTracks.forEach { other ->
                val a = other.artist.trim()
                if (!isMissingArtist(a)) add(a)
            }
        }
        return parse(
            rawTitle = track.title,
            rawArtist = track.artist,
            album = track.album,
            folderName = track.folderName,
            knownArtists = knownArtists,
            useOriginalTitle = useOriginalTitle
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
        var prevBeforePipe: String
        do {
            prevBeforePipe = s
            s = noiseTagRegex.replace(s, "")
            s = s.replace(Regex("""\s*[\(\[]\s*[\)\]]"""), "")
            if (!useOriginalTitle) {
                s = trailingTitleFillerBeforeSepOrEndRegex.replace(s, "")
            }
        } while (s != prevBeforePipe)
        s = pipeSuffixRegex.replace(s, "")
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
        return s.trim('-', '–', '—', ' ')
    }

    /**
     * Splits on " – ", " — ", or " - " (preserving "&", "ft.", "feat." intact on whichever side
     * they belong to).
     */
    private fun splitTitleArtistSides(text: String): Pair<String, String>? {
        val delimiters = listOf(" – ", " — ", " - ", "–", "—")
        for (delim in delimiters) {
            val idx = text.indexOf(delim)
            if (idx > 0 && idx + delim.length < text.length) {
                val left = text.substring(0, idx).trim()
                val right = text.substring(idx + delim.length).trim()
                if (left.isNotEmpty() && right.isNotEmpty()) {
                    return left to right
                }
            }
        }
        return null
    }

    /**
     * Matches a known artist/channel against a candidate side, handling collab credits like
     * "Artist A & Artist B", "Artist A ft. Artist B", "Artist A feat. Artist B".
     */
    private fun artistMatchesCandidate(knownArtist: String, candidateSide: String): Boolean {
        val normKnown = normalizeArtistToken(knownArtist)
        val normCandidate = normalizeArtistToken(candidateSide)
        if (normKnown.length < 2 || normCandidate.length < 2) return false
        if (normKnown == normCandidate) return true

        val candidateParts = splitCollabArtists(candidateSide).map(::normalizeArtistToken)
        val knownParts = splitCollabArtists(knownArtist).map(::normalizeArtistToken)
        return candidateParts.any { part -> part.length >= 2 && part in knownParts }
    }

    private fun splitCollabArtists(text: String): List<String> {
        return text.split(Regex("""\s*(?:&|,|\bft\.?\b|\bfeat\.?\b|\bfeaturing\b|\bx\b)\s*""", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    private fun normalizeArtistToken(s: String): String {
        return s.lowercase()
            .replace(Regex("""[^a-z0-9\s]"""), "")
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
        val v = cache.get(trackUri) ?: return null
        return if (v == NO_BITRATE) null else v
    }

    suspend fun getOrLoad(context: Context, trackUri: String): Int? {
        cache.get(trackUri)?.let { cached ->
            return if (cached == NO_BITRATE) null else cached
        }
        val appContext = context.applicationContext ?: context
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            cache.get(trackUri)?.let { cached ->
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
            cache.put(trackUri, resolved ?: NO_BITRATE)
            resolved
        }
    }
}
