package com.example.data.media

import android.content.Context
import com.example.data.model.AudioTrack
import java.util.concurrent.ConcurrentHashMap

data class ParsedTrackMetadata(
    val title: String,
    val artist: String
)

/**
 * 1B) Smart Title / Artist parser for Now Playing with memory + SharedPreferences persistence.
 * - Triggers when ID3 artist is missing/"Unknown Artist" or title has raw filename/YouTube noise.
 * - Strips "(Official Video)", "(Lyrics)", "[HD]", "| ...", file extensions, extra whitespace.
 * - Preserves "&", "ft.", "feat." as part of the artist.
 * - Side rule: if uploader/channel or a known artist from other songs matches one side, use that;
 *   otherwise default to "Title – Artist".
 * - Persists parsed result per song so it never re-runs on subsequent plays.
 */
object TrackMetadataParser {

    private const val PREFS_NAME = "pulsewave_parsed_track_meta_v1"
    private const val DELIM = "\u001F"

    private val memoryCache = ConcurrentHashMap<String, ParsedTrackMetadata>()

    private val fileExtRegex = Regex("""\.(mp3|m4a|wav|flac|ogg|opus|aac|webm|wma|mp4)$""", RegexOption.IGNORE_CASE)
    private val pipeSuffixRegex = Regex("""\s*\|.*$""")
    private val noiseTagRegex = Regex(
        """\s*[\(\[]\s*(?:official(?:\s+(?:music|lyric|lyrics|audio|hd|4k))?\s*(?:video|audio|visualizer|mv)?|""" +
            """music\s+video|lyric(?:s)?\s*(?:video)?|audio\s*(?:only)?|full\s+(?:song|audio|video|hd)|""" +
            """visualizer|mv|m/v|hd|hq|4k|uhd|320\s*kbps|256\s*kbps|192\s*kbps|128\s*kbps|mp3|""" +
            """download|y2mate[^\)\]]*|explicit|clean\s+version)\s*[\)\]]""",
        RegexOption.IGNORE_CASE
    )
    private val multiSpaceRegex = Regex("""\s{2,}""")
    private val underscoreAsSpaceRegex = Regex("""(?<=\w)_(?=\w)""")
    private val genericNames = setOf(
        "",
        "unknown",
        "unknown artist",
        "<unknown>",
        "unknown album",
        "various artists",
        "music",
        "download",
        "downloads",
        "pulsewave",
        "audio",
        "songs",
        "0",
        "internal storage"
    )

    fun parseOrGetCached(
        context: Context,
        track: AudioTrack,
        otherTracks: List<AudioTrack> = emptyList()
    ): ParsedTrackMetadata {
        val cacheKey = "${track.contentUri}|${track.title}|${track.artist}"
        memoryCache[cacheKey]?.let { return it }

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.getString(cacheKey, null)?.let { stored ->
            val parts = stored.split(DELIM)
            if (parts.size == 2 && parts[0].isNotBlank()) {
                val restored = ParsedTrackMetadata(title = parts[0], artist = parts[1])
                memoryCache[cacheKey] = restored
                return restored
            }
        }

        val parsed = computeParsed(track, otherTracks)
        memoryCache[cacheKey] = parsed
        prefs.edit()
            .putString(cacheKey, "${parsed.title}$DELIM${parsed.artist}")
            .apply()
        return parsed
    }

    internal fun computeParsed(
        track: AudioTrack,
        otherTracks: List<AudioTrack>
    ): ParsedTrackMetadata {
        val rawArtist = track.artist.trim()
        val artistMissing = isMissingArtist(rawArtist)

        val cleanedRawTitle = cleanJunk(track.title)

        // If ID3 artist is already real & present, keep it and only return cleaned title
        if (!artistMissing) {
            // Strip redundant "Artist - " prefix from title if it duplicates the ID3 artist
            val split = splitTitleArtistSides(cleanedRawTitle)
            val finalTitle = if (split != null) {
                val (left, right) = split
                when {
                    artistMatchesCandidate(rawArtist, left) -> right
                    artistMatchesCandidate(rawArtist, right) -> left
                    else -> cleanedRawTitle
                }
            } else {
                cleanedRawTitle
            }
            return ParsedTrackMetadata(
                title = finalTitle.ifBlank { track.title.trim() },
                artist = rawArtist
            )
        }

        // Artist is missing / "Unknown Artist" — parse sides from cleaned title/filename
        val split = splitTitleArtistSides(cleanedRawTitle)
        if (split == null) {
            // Check inline "Title ft. Artist" / "Title feat. Artist" if no dash separator exists
            val featRegex = Regex("""^(.+?)\s+(?:ft\.?|feat\.?|featuring)\s+(.+)$""", RegexOption.IGNORE_CASE)
            val featMatch = featRegex.find(cleanedRawTitle)
            if (featMatch != null) {
                return ParsedTrackMetadata(
                    title = featMatch.groupValues[1].trim().ifBlank { cleanedRawTitle },
                    artist = featMatch.groupValues[2].trim().ifBlank { "Unknown Artist" }
                )
            }
            return ParsedTrackMetadata(
                title = cleanedRawTitle.ifBlank { track.title.trim() },
                artist = "Unknown Artist"
            )
        }

        val (leftSide, rightSide) = split

        // Gather known artists from other tracks in library/queue + possible uploader/channel hints
        val knownArtists = buildSet {
            otherTracks.forEach { other ->
                val a = other.artist.trim()
                if (!isMissingArtist(a)) add(a)
            }
            val albumHint = track.album.trim()
            if (albumHint.lowercase() !in genericNames) add(albumHint)
            val folderHint = track.folderName.trim()
            if (folderHint.lowercase() !in genericNames) add(folderHint)
        }

        val leftMatchesKnown = knownArtists.any { known -> artistMatchesCandidate(known, leftSide) }
        val rightMatchesKnown = knownArtists.any { known -> artistMatchesCandidate(known, rightSide) }

        val (resolvedTitle, resolvedArtist) = when {
            leftMatchesKnown && !rightMatchesKnown -> rightSide to leftSide
            rightMatchesKnown && !leftMatchesKnown -> leftSide to rightSide
            // Default rule: "Title – Artist"
            else -> leftSide to rightSide
        }

        return ParsedTrackMetadata(
            title = resolvedTitle.trim().ifBlank { cleanedRawTitle },
            artist = resolvedArtist.trim().ifBlank { "Unknown Artist" }
        )
    }

    private fun isMissingArtist(artist: String): Boolean {
        val norm = artist.trim().lowercase()
        return norm.isEmpty() ||
            norm == "unknown artist" ||
            norm == "<unknown>" ||
            norm == "unknown" ||
            norm == "various artists"
    }

    private fun cleanJunk(raw: String): String {
        var s = raw.trim()
        s = fileExtRegex.replace(s, "")
        // Replace underscores with spaces only when there are no spaces (raw filenames)
        if (!s.contains(' ') && s.contains('_')) {
            s = underscoreAsSpaceRegex.replace(s, " ")
        }
        s = pipeSuffixRegex.replace(s, "")
        // Run noise tag stripping iteratively in case multiple tags exist e.g. "(Official Video) [HD]"
        var prev: String
        do {
            prev = s
            s = noiseTagRegex.replace(s, "")
        } while (s != prev)
        // Strip empty leftover parentheses/brackets
        s = s.replace(Regex("""\s*[\(\[]\s*[\)\]]"""), "")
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
