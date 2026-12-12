package com.example.data.search

import androidx.compose.runtime.Immutable
import com.example.data.local.SearchIndexEntity
import com.example.data.model.AlbumGroup
import com.example.data.model.ArtistGroup
import com.example.data.model.AudioTrack
import com.example.data.model.FolderGroup
import com.example.data.model.PlaylistWithTracks
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import java.text.Normalizer
import kotlin.math.abs

enum class SearchFilter(val label: String) {
    ALL("All"),
    SONGS("Songs"),
    ARTISTS("Artists"),
    ALBUMS("Albums"),
    FOLDERS("Folders"),
    PLAYLISTS("Playlists")
}

@Immutable
sealed interface SearchTopResult {
    @Immutable
    data class Song(val track: AudioTrack) : SearchTopResult
    @Immutable
    data class Artist(val group: ArtistGroup) : SearchTopResult
    @Immutable
    data class Album(val group: AlbumGroup) : SearchTopResult
    @Immutable
    data class Folder(val group: FolderGroup) : SearchTopResult
    @Immutable
    data class Playlist(val playlist: PlaylistWithTracks) : SearchTopResult
}

@Immutable
data class SearchResults(
    val query: String = "",
    val topResult: SearchTopResult? = null,
    val songs: ImmutableList<AudioTrack> = persistentListOf(),
    val artists: ImmutableList<ArtistGroup> = persistentListOf(),
    val albums: ImmutableList<AlbumGroup> = persistentListOf(),
    val folders: ImmutableList<FolderGroup> = persistentListOf(),
    val playlists: ImmutableList<PlaylistWithTracks> = persistentListOf()
) {
    constructor(
        query: String = "",
        topResult: SearchTopResult? = null,
        songs: List<AudioTrack>,
        artists: List<ArtistGroup> = emptyList(),
        albums: List<AlbumGroup> = emptyList(),
        folders: List<FolderGroup> = emptyList(),
        playlists: List<PlaylistWithTracks> = emptyList()
    ) : this(
        query = query,
        topResult = topResult,
        songs = songs.toImmutableList(),
        artists = artists.toImmutableList(),
        albums = albums.toImmutableList(),
        folders = folders.toImmutableList(),
        playlists = playlists.toImmutableList()
    )

    val isEmpty: Boolean
        get() = topResult == null &&
            songs.isEmpty() &&
            artists.isEmpty() &&
            albums.isEmpty() &&
            folders.isEmpty() &&
            playlists.isEmpty()
}

@Immutable
data class PreNormalizedSong(
    val track: AudioTrack,
    val normTitle: String,
    val normArtist: String,
    val normAlbum: String,
    val normFolder: String,
    val normPlaylists: String,
    val titleWords: ImmutableList<String>,
    val artistWords: ImmutableList<String>,
    val albumWords: ImmutableList<String>,
    val folderWords: ImmutableList<String>,
    val playlistWords: ImmutableList<String>
) {
    constructor(
        track: AudioTrack,
        normTitle: String,
        normArtist: String,
        normAlbum: String,
        normFolder: String,
        normPlaylists: String,
        titleWords: List<String>,
        artistWords: List<String>,
        albumWords: List<String>,
        folderWords: List<String>,
        playlistWords: List<String>
    ) : this(
        track = track,
        normTitle = normTitle,
        normArtist = normArtist,
        normAlbum = normAlbum,
        normFolder = normFolder,
        normPlaylists = normPlaylists,
        titleWords = titleWords.toImmutableList(),
        artistWords = artistWords.toImmutableList(),
        albumWords = albumWords.toImmutableList(),
        folderWords = folderWords.toImmutableList(),
        playlistWords = playlistWords.toImmutableList()
    )
}

/**
 * Section 11 Search Engine:
 * - Lowercase, diacritic-free, punctuation-free normalization.
 * - Multi-word queries match in any order.
 * - Ranking tiers: exact word prefix (4) > prefix anywhere (3) > contains (2) > fuzzy 1-typo (1, for queries >= 4 chars).
 * - FTS4 query builder + fast in-memory scorer/fuzzy matcher (< 50ms for 5,000 songs).
 */
object SearchEngine {

    private val DIACRITICS_REGEX = Regex("\\p{Mn}+")
    private const val MAX_QUERY_TOKENS = 16
    private const val MAX_TOKEN_LENGTH = 48

    private fun isSearchTokenChar(ch: Char): Boolean {
        if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9') return true
        if (ch < '\u0080') return false
        return ch.isLetterOrDigit() || Character.getType(ch) == Character.COMBINING_SPACING_MARK.toInt()
    }

    fun normalizeSearchText(raw: String): String {
        if (raw.isBlank()) return ""
        var isAscii = true
        for (i in raw.indices) {
            if (raw[i] >= '\u0080') {
                isAscii = false
                break
            }
        }
        val stripped = if (isAscii) {
            raw
        } else {
            val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
            DIACRITICS_REGEX.replace(decomposed, "")
        }
        val sb = StringBuilder(stripped.length)
        var lastWasSpace = true
        for (i in stripped.indices) {
            val ch = stripped[i]
            if (isSearchTokenChar(ch)) {
                sb.append(if (ch in 'A'..'Z') (ch.code + 32).toChar() else ch.lowercaseChar())
                lastWasSpace = false
            } else if (!lastWasSpace) {
                sb.append(' ')
                lastWasSpace = true
            }
        }
        if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') {
            sb.setLength(sb.length - 1)
        }
        return sb.toString()
    }

    fun tokenize(normalizedText: String): List<String> {
        if (normalizedText.isEmpty()) return emptyList()
        val out = ArrayList<String>(4)
        var start = 0
        val len = normalizedText.length
        while (start < len) {
            while (start < len && normalizedText[start] == ' ') start++
            if (start >= len) break
            var end = start
            while (end < len && normalizedText[end] != ' ') end++
            out.add(normalizedText.substring(start, end))
            start = end
        }
        return out
    }

    /**
     * Builds a safe Room FTS4 MATCH expression using prefix wildcards (`token*`).
     * Only lowercase alphanumeric / combining-spacing-mark characters survive normalization,
     * preventing FTS syntax injection (`" * - ^ ( ) AND OR NOT`, trailing spaces, emoji) and
     * capping token count/length for long queries (300+ chars).
     */
    fun buildFtsPrefixQuery(rawQuery: String): String {
        val rawTokens = tokenize(normalizeSearchText(rawQuery))
        if (rawTokens.isEmpty()) return ""
        val safeTokens = ArrayList<String>(minOf(rawTokens.size, MAX_QUERY_TOKENS))
        for (token in rawTokens) {
            val clipped = if (token.length > MAX_TOKEN_LENGTH) {
                token.substring(0, MAX_TOKEN_LENGTH)
            } else {
                token
            }
            // SQLite FTS4 simple tokenizer treats UTF-8 multibyte chars (including Bangla vowel signs) safely,
            // and lowercase "and"/"or"/"not"/"near" are literal terms (operators are uppercase-only).
            val sanitized = clipped.filter { isSearchTokenChar(it) }
            if (sanitized.isNotEmpty()) {
                safeTokens.add("$sanitized*")
                if (safeTokens.size >= MAX_QUERY_TOKENS) break
            }
        }
        return safeTokens.joinToString(" ")
    }

    fun buildIndexEntities(
        tracks: List<AudioTrack>,
        playlists: List<PlaylistWithTracks>
    ): List<SearchIndexEntity> {
        val playlistsByTrackUri = HashMap<String, MutableList<String>>()
        for (playlist in playlists) {
            for (track in playlist.tracks) {
                val canonical = com.example.data.model.canonicalTrackUri(track.contentUri)
                playlistsByTrackUri.getOrPut(canonical) { mutableListOf() }.add(playlist.name)
            }
        }
        return tracks.map { track ->
            val canonical = com.example.data.model.canonicalTrackUri(track.contentUri)
            val playlistNames = playlistsByTrackUri[canonical]?.joinToString(" ").orEmpty()
            SearchIndexEntity(
                trackUri = canonical,
                displayTitle = track.displayTitle,
                displayArtist = track.displayArtist,
                album = track.album,
                folderName = track.folderName,
                playlistNames = playlistNames,
                normalizedTitle = normalizeSearchText(track.displayTitle),
                normalizedArtist = normalizeSearchText(track.displayArtist),
                normalizedAlbum = normalizeSearchText(track.album),
                normalizedFolder = normalizeSearchText(track.folderName),
                normalizedPlaylists = normalizeSearchText(playlistNames)
            )
        }
    }

    fun preNormalizeSongs(
        tracks: List<AudioTrack>,
        playlists: List<PlaylistWithTracks> = emptyList()
    ): List<PreNormalizedSong> {
        val playlistsByTrackUri = HashMap<String, MutableList<String>>()
        for (playlist in playlists) {
            for (track in playlist.tracks) {
                val canonical = com.example.data.model.canonicalTrackUri(track.contentUri)
                playlistsByTrackUri.getOrPut(canonical) { mutableListOf() }.add(playlist.name)
            }
        }
        return tracks.map { track ->
            val canonical = com.example.data.model.canonicalTrackUri(track.contentUri)
            val nTitle = normalizeSearchText(track.displayTitle)
            val nArtist = normalizeSearchText(track.displayArtist)
            val nAlbum = normalizeSearchText(track.album)
            val nFolder = normalizeSearchText(track.folderName)
            val nPlaylists = normalizeSearchText(
                playlistsByTrackUri[canonical]?.joinToString(" ").orEmpty()
            )
            PreNormalizedSong(
                track = track,
                normTitle = nTitle,
                normArtist = nArtist,
                normAlbum = nAlbum,
                normFolder = nFolder,
                normPlaylists = nPlaylists,
                titleWords = tokenize(nTitle),
                artistWords = tokenize(nArtist),
                albumWords = tokenize(nAlbum),
                folderWords = tokenize(nFolder),
                playlistWords = tokenize(nPlaylists)
            )
        }
    }

    /**
     * Fast O(n) check for Damerau-Levenshtein distance <= 1 (1 substitution, insertion, deletion,
     * or adjacent character transposition). Zero heap allocations.
     */
    fun damerauLevenshteinAtMost1(a: String, b: String): Boolean {
        val lenA = a.length
        val lenB = b.length
        if (abs(lenA - lenB) > 1) return false
        if (a == b) return true

        if (lenA == lenB) {
            var diffs = 0
            var i = 0
            while (i < lenA) {
                if (a[i] != b[i]) {
                    if (diffs > 0) return false
                    // Check adjacent transposition
                    if (i + 1 < lenA && a[i] == b[i + 1] && a[i + 1] == b[i]) {
                        diffs++
                        i += 2
                        continue
                    }
                    diffs++
                }
                i++
            }
            return diffs <= 1
        }

        // Insertion / deletion (diff length == 1)
        val shorter = if (lenA < lenB) a else b
        val longer = if (lenA < lenB) b else a
        var i = 0
        var j = 0
        var skipped = false
        while (i < shorter.length && j < longer.length) {
            if (shorter[i] == longer[j]) {
                i++
                j++
            } else {
                if (skipped) return false
                skipped = true
                j++
            }
        }
        return true
    }

    /**
     * Scores a single text field against multi-word query tokens.
     * Tiers:
     * - 4000+: exact word prefix (every token matches start of a word)
     * - 3000+: prefix anywhere (field starts with full normalized query or token prefix)
     * - 2000+: contains (every token is a substring)
     * - 1000+: fuzzy (1 typo per token for queries >= 4 chars)
     * Returns 0 if not a match.
     */
    fun scoreField(
        normalizedField: String,
        fieldWords: List<String>,
        normalizedQuery: String,
        queryTokens: List<String>,
        allowFuzzy: Boolean
    ): Int {
        if (normalizedField.isEmpty() || queryTokens.isEmpty()) return 0

        // Fast exact match bonus
        if (normalizedField == normalizedQuery) {
            return 4500
        }

        var minTier = 4
        var exactWordCount = 0
        for (tIdx in queryTokens.indices) {
            val token = queryTokens[tIdx]
            var tokenTier = 0

            // 1. Exact word prefix (or exact word match)
            for (wIdx in fieldWords.indices) {
                val word = fieldWords[wIdx]
                if (word.startsWith(token)) {
                    tokenTier = 4
                    if (word == token) exactWordCount++
                    break
                }
            }

            // 2. Field prefix anywhere (e.g. multi-word contiguous prefix)
            if (tokenTier == 0 && normalizedField.startsWith(token)) {
                tokenTier = 3
            }

            // 3. Substring contains
            if (tokenTier == 0 && normalizedField.contains(token)) {
                tokenTier = 2
            }

            // 4. Fuzzy (1 typo for queries >= 4 chars)
            if (tokenTier == 0 && allowFuzzy && token.length >= 3) {
                for (wIdx in fieldWords.indices) {
                    val word = fieldWords[wIdx]
                    if (damerauLevenshteinAtMost1(token, word)) {
                        tokenTier = 1
                        break
                    }
                    // Also allow 1-typo fuzzy match against word prefix of same length
                    if (word.length > token.length + 1) {
                        val prefix = word.substring(0, token.length)
                        if (damerauLevenshteinAtMost1(token, prefix)) {
                            tokenTier = 1
                            break
                        }
                    }
                }
            }

            if (tokenTier == 0) return 0
            if (tokenTier < minTier) minTier = tokenTier
        }

        val fullPrefixBonus = if (normalizedField.startsWith(normalizedQuery)) 250 else 0
        val exactWordsBonus = exactWordCount * 35
        val brevityBonus = (120 - normalizedField.length).coerceAtLeast(0)
        return minTier * 1000 + fullPrefixBonus + exactWordsBonus + brevityBonus
    }

    /**
     * Scores a song across all indexed fields (title > artist > album > folder > playlists)
     * and also supports multi-word queries spanning across title + artist (e.g. "faded walker").
     */
    fun scoreSong(
        song: PreNormalizedSong,
        normalizedQuery: String,
        queryTokens: List<String>,
        allowFuzzy: Boolean,
        ftsMatchedUris: Set<String>? = null
    ): Int {
        val titleScore = scoreField(song.normTitle, song.titleWords, normalizedQuery, queryTokens, allowFuzzy)
        val artistScore = scoreField(song.normArtist, song.artistWords, normalizedQuery, queryTokens, allowFuzzy)
        val albumScore = scoreField(song.normAlbum, song.albumWords, normalizedQuery, queryTokens, allowFuzzy)
        val folderScore = scoreField(song.normFolder, song.folderWords, normalizedQuery, queryTokens, allowFuzzy)
        val playlistScore = scoreField(song.normPlaylists, song.playlistWords, normalizedQuery, queryTokens, allowFuzzy)

        var best = maxOf(
            if (titleScore > 0) titleScore + 400 else 0,
            if (artistScore > 0) artistScore + 260 else 0,
            if (albumScore > 0) albumScore + 180 else 0,
            if (folderScore > 0) folderScore + 100 else 0,
            if (playlistScore > 0) playlistScore + 60 else 0
        )

        // Cross-field multi-word matching (e.g. "alan faded" matching title + artist in any order)
        if (best == 0 && queryTokens.size > 1) {
            val combined = buildString(
                song.normTitle.length + song.normArtist.length + song.normAlbum.length + 2
            ) {
                append(song.normTitle)
                if (song.normArtist.isNotEmpty()) {
                    append(' ')
                    append(song.normArtist)
                }
                if (song.normAlbum.isNotEmpty()) {
                    append(' ')
                    append(song.normAlbum)
                }
            }
            val combinedWords = ArrayList<String>(
                song.titleWords.size + song.artistWords.size + song.albumWords.size
            ).apply {
                addAll(song.titleWords)
                addAll(song.artistWords)
                addAll(song.albumWords)
            }
            val crossScore = scoreField(combined, combinedWords, normalizedQuery, queryTokens, allowFuzzy)
            if (crossScore > 0) {
                best = crossScore + 140
            }
        }

        if (best > 0 && ftsMatchedUris != null) {
            val canonical = com.example.data.model.canonicalTrackUri(song.track.contentUri)
            if (canonical in ftsMatchedUris || song.track.contentUri in ftsMatchedUris) {
                best += 25
            }
        }
        return best
    }

    fun search(
        rawQuery: String,
        preNormalizedSongs: List<PreNormalizedSong>,
        albums: List<AlbumGroup>,
        folders: List<FolderGroup>,
        playlists: List<PlaylistWithTracks>,
        ftsMatchedUris: Set<String>? = null
    ): SearchResults {
        val trimmed = rawQuery.trim()
        val normQuery = normalizeSearchText(trimmed)
        val queryTokens = tokenize(normQuery)
            .take(MAX_QUERY_TOKENS)
            .map { if (it.length > MAX_TOKEN_LENGTH) it.substring(0, MAX_TOKEN_LENGTH) else it }
        if (queryTokens.isEmpty()) {
            return SearchResults(query = trimmed)
        }

        val allowFuzzy = normQuery.length >= 4 && queryTokens.size <= 8

        // 1. Songs
        val scoredSongs = ArrayList<Pair<AudioTrack, Int>>(32)
        for (i in preNormalizedSongs.indices) {
            val song = preNormalizedSongs[i]
            val score = scoreSong(song, normQuery, queryTokens, allowFuzzy, ftsMatchedUris)
            if (score > 0) {
                scoredSongs.add(song.track to score)
            }
        }
        scoredSongs.sortWith(compareByDescending<Pair<AudioTrack, Int>> { it.second }.thenBy { it.first.title.lowercase() })

        // 2. Artists (grouped from preNormalizedSongs)
        val artistBuckets = LinkedHashMap<String, MutableList<AudioTrack>>()
        for (i in preNormalizedSongs.indices) {
            val track = preNormalizedSongs[i].track
            val key = track.artist.ifBlank { "Unknown artist" }
            artistBuckets.getOrPut(key) { ArrayList() }.add(track)
        }
        val scoredArtists = ArrayList<Pair<ArtistGroup, Int>>()
        for ((artistName, artistTracks) in artistBuckets) {
            val norm = normalizeSearchText(artistName)
            val score = scoreField(norm, tokenize(norm), normQuery, queryTokens, allowFuzzy)
            if (score > 0) {
                scoredArtists.add(ArtistGroup(artistName, artistTracks) to (score + 320))
            }
        }
        scoredArtists.sortWith(compareByDescending<Pair<ArtistGroup, Int>> { it.second }.thenBy { it.first.name.lowercase() })

        // 3. Albums
        val scoredAlbums = ArrayList<Pair<AlbumGroup, Int>>()
        for (album in albums) {
            val normName = normalizeSearchText(album.name)
            val normArtist = normalizeSearchText(album.artist)
            val s1 = scoreField(normName, tokenize(normName), normQuery, queryTokens, allowFuzzy)
            val s2 = scoreField(normArtist, tokenize(normArtist), normQuery, queryTokens, allowFuzzy)
            val best = maxOf(
                if (s1 > 0) s1 + 260 else 0,
                if (s2 > 0) s2 + 120 else 0
            )
            if (best > 0) {
                scoredAlbums.add(album to best)
            }
        }
        scoredAlbums.sortWith(compareByDescending<Pair<AlbumGroup, Int>> { it.second }.thenBy { it.first.name.lowercase() })

        // 4. Folders
        val scoredFolders = ArrayList<Pair<FolderGroup, Int>>()
        for (folder in folders) {
            val norm = normalizeSearchText(folder.folderName)
            val score = scoreField(norm, tokenize(norm), normQuery, queryTokens, allowFuzzy)
            if (score > 0) {
                scoredFolders.add(folder to (score + 160))
            }
        }
        scoredFolders.sortWith(compareByDescending<Pair<FolderGroup, Int>> { it.second }.thenBy { it.first.folderName.lowercase() })

        // 5. Playlists
        val scoredPlaylists = ArrayList<Pair<PlaylistWithTracks, Int>>()
        for (playlist in playlists) {
            val norm = normalizeSearchText(playlist.name)
            val score = scoreField(norm, tokenize(norm), normQuery, queryTokens, allowFuzzy)
            if (score > 0) {
                scoredPlaylists.add(playlist to (score + 200))
            }
        }
        scoredPlaylists.sortWith(compareByDescending<Pair<PlaylistWithTracks, Int>> { it.second }.thenBy { it.first.name.lowercase() })

        // Determine single best Top Result across all categories
        val candidates = ArrayList<Pair<SearchTopResult, Int>>(5)
        scoredSongs.firstOrNull()?.let { candidates.add(SearchTopResult.Song(it.first) to it.second) }
        scoredArtists.firstOrNull()?.let { candidates.add(SearchTopResult.Artist(it.first) to it.second) }
        scoredAlbums.firstOrNull()?.let { candidates.add(SearchTopResult.Album(it.first) to it.second) }
        scoredFolders.firstOrNull()?.let { candidates.add(SearchTopResult.Folder(it.first) to it.second) }
        scoredPlaylists.firstOrNull()?.let { candidates.add(SearchTopResult.Playlist(it.first) to it.second) }
        val topResult = candidates.maxByOrNull { it.second }?.first

        return SearchResults(
            query = trimmed,
            topResult = topResult,
            songs = scoredSongs.map { it.first },
            artists = scoredArtists.map { it.first },
            albums = scoredAlbums.map { it.first },
            folders = scoredFolders.map { it.first },
            playlists = scoredPlaylists.map { it.first }
        )
    }

    /**
     * Returns sorted, merged character ranges in [originalText] corresponding to matched tokens
     * of [rawQuery] (diacritic- and case-insensitive) for highlighting in search result rows.
     */
    fun findHighlightRanges(originalText: String, rawQuery: String): List<IntRange> {
        val tokens = tokenize(normalizeSearchText(rawQuery))
        if (originalText.isEmpty() || tokens.isEmpty()) return emptyList()

        // Map each normalized character back to its original string index
        val normChars = StringBuilder(originalText.length)
        val indexMap = IntArray(originalText.length * 2)
        var mapLen = 0
        for (origIdx in originalText.indices) {
            val ch = originalText[origIdx]
            val decomposed = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)
            val stripped = DIACRITICS_REGEX.replace(decomposed, "")
            for (k in stripped.indices) {
                val c = stripped[k]
                if (isSearchTokenChar(c)) {
                    if (mapLen < indexMap.size) {
                        normChars.append(c.lowercaseChar())
                        indexMap[mapLen++] = origIdx
                    }
                } else if (normChars.isNotEmpty() && normChars[normChars.length - 1] != ' ') {
                    if (mapLen < indexMap.size) {
                        normChars.append(' ')
                        indexMap[mapLen++] = origIdx
                    }
                }
            }
        }

        val normString = normChars.toString()
        val rawRanges = ArrayList<IntRange>()
        for (token in tokens) {
            var searchFrom = 0
            while (searchFrom < normString.length) {
                val idx = normString.indexOf(token, searchFrom)
                if (idx < 0) break
                val endIdx = (idx + token.length - 1).coerceAtMost(mapLen - 1)
                if (idx < mapLen && endIdx >= idx) {
                    rawRanges.add(indexMap[idx]..indexMap[endIdx])
                }
                searchFrom = idx + token.length
            }
        }
        if (rawRanges.isEmpty()) return emptyList()

        rawRanges.sortBy { it.first }
        val merged = ArrayList<IntRange>(rawRanges.size)
        var current = rawRanges[0]
        for (i in 1 until rawRanges.size) {
            val next = rawRanges[i]
            if (next.first <= current.last + 1) {
                current = current.first..maxOf(current.last, next.last)
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)
        return merged
    }
}
