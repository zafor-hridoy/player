package com.example.data.media

import com.example.data.local.SongEntity
import com.example.data.model.AudioTrack
import java.text.Normalizer
import kotlin.math.abs

data class DuplicateGroup(
    val groupId: String,
    val primary: AudioTrack,
    val copies: List<AudioTrack>,
    val totalPlayCount: Int = 0,
    val maxLastPlayedAt: Long = 0L
)

object DuplicateSongGrouper {

    const val EXACT_COPY_DURATION_TOLERANCE_MS = 500L
    const val LIKELY_COPY_DURATION_TOLERANCE_MS = 1000L

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALPHANUM_REGEX = Regex("[^\\p{L}\\p{N}]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    fun normalizeMetadataText(raw: String): String {
        if (raw.isBlank()) return ""
        val decomposed = Normalizer.normalize(raw.trim().lowercase(), Normalizer.Form.NFD)
        val noDiacritics = DIACRITICS_REGEX.replace(decomposed, "")
        val alphanum = NON_ALPHANUM_REGEX.replace(noDiacritics, " ")
        return MULTI_SPACE_REGEX.replace(alphanum, " ").trim()
    }

    fun isExactCopy(
        sizeBytesA: Long,
        durationMsA: Long,
        sizeBytesB: Long,
        durationMsB: Long
    ): Boolean {
        if (sizeBytesA <= 0L || sizeBytesB <= 0L) return false
        if (sizeBytesA != sizeBytesB) return false
        return abs(durationMsA - durationMsB) <= EXACT_COPY_DURATION_TOLERANCE_MS
    }

    fun isLikelyCopy(
        normTitleA: String,
        normArtistA: String,
        durationMsA: Long,
        normTitleB: String,
        normArtistB: String,
        durationMsB: Long
    ): Boolean {
        if (normTitleA.isEmpty() || normTitleB.isEmpty()) return false
        if (normTitleA != normTitleB) return false
        if (normArtistA != normArtistB) return false
        return abs(durationMsA - durationMsB) <= LIKELY_COPY_DURATION_TOLERANCE_MS
    }

    fun areDuplicates(a: AudioTrack, b: AudioTrack): Boolean {
        if (a.contentUri == b.contentUri) return true
        if (isExactCopy(a.sizeBytes, a.durationMs, b.sizeBytes, b.durationMs)) {
            return true
        }
        val titleA = normalizeMetadataText(a.displayTitle.ifBlank { a.title })
        val artistA = normalizeMetadataText(a.displayArtist.ifBlank { a.artist })
        val titleB = normalizeMetadataText(b.displayTitle.ifBlank { b.title })
        val artistB = normalizeMetadataText(b.displayArtist.ifBlank { b.artist })
        return isLikelyCopy(titleA, artistA, a.durationMs, titleB, artistB, b.durationMs)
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

        // 3. Oldest file first (smallest positive dateAddedSec)
        val ageA = if (a.dateAddedSec > 0L) a.dateAddedSec else Long.MAX_VALUE
        val ageB = if (b.dateAddedSec > 0L) b.dateAddedSec else Long.MAX_VALUE
        val ageCmp = ageA.compareTo(ageB)
        if (ageCmp != 0) return@Comparator ageCmp

        // Deterministic fallback
        val idCmp = a.id.compareTo(b.id)
        if (idCmp != 0) return@Comparator idCmp
        a.contentUri.compareTo(b.contentUri)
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
     * Computes deterministic groupIds across [tracks] at scan time.
     * Also populates estimated bitrateKbps if not already set.
     */
    fun assignGroupIds(tracks: List<AudioTrack>): List<AudioTrack> {
        if (tracks.isEmpty()) return emptyList()
        val n = tracks.size
        val normTitles = Array(n) { i ->
            normalizeMetadataText(tracks[i].displayTitle.ifBlank { tracks[i].title })
        }
        val normArtists = Array(n) { i ->
            normalizeMetadataText(tracks[i].displayArtist.ifBlank { tracks[i].artist })
        }

        val parent = IntArray(n) { it }
        fun find(x: Int): Int {
            var root = x
            while (parent[root] != root) {
                root = parent[root]
            }
            var cur = x
            while (cur != root) {
                val nxt = parent[cur]
                parent[cur] = root
                cur = nxt
            }
            return root
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) {
                if (ra < rb) parent[rb] = ra else parent[ra] = rb
            }
        }

        // Index by exact sizeBytes > 0 for O(N) exact-copy pairing
        val bySize = HashMap<Long, MutableList<Int>>()
        // Index by normalized (title, artist) for O(N) likely-copy pairing
        val byMeta = HashMap<String, MutableList<Int>>()

        for (i in 0 until n) {
            val t = tracks[i]
            if (t.sizeBytes > 0L) {
                val bucket = bySize.getOrPut(t.sizeBytes) { mutableListOf() }
                for (j in bucket) {
                    if (isExactCopy(t.sizeBytes, t.durationMs, tracks[j].sizeBytes, tracks[j].durationMs)) {
                        union(i, j)
                    }
                }
                bucket.add(i)
            }
            val metaKey = if (normTitles[i].isNotEmpty()) "${normTitles[i]}\u001F${normArtists[i]}" else ""
            if (metaKey.isNotEmpty()) {
                val bucket = byMeta.getOrPut(metaKey) { mutableListOf() }
                for (j in bucket) {
                    if (isLikelyCopy(
                            normTitles[i],
                            normArtists[i],
                            t.durationMs,
                            normTitles[j],
                            normArtists[j],
                            tracks[j].durationMs
                        )
                    ) {
                        union(i, j)
                    }
                }
                bucket.add(i)
            }
        }

        val components = HashMap<Int, MutableList<Int>>()
        for (i in 0 until n) {
            components.getOrPut(find(i)) { mutableListOf() }.add(i)
        }

        val assignedGroupIds = Array(n) { "" }
        for ((_, indices) in components) {
            val memberTracks = indices.map { idx ->
                val tr = tracks[idx]
                tr.copy(bitrateKbps = effectiveBitrateKbps(tr))
            }
            val primary = selectPrimary(memberTracks)
            val primaryTitle = normalizeMetadataText(primary.displayTitle.ifBlank { primary.title })
            val primaryArtist = normalizeMetadataText(primary.displayArtist.ifBlank { primary.artist })
            val canonicalGroupId = if (indices.size > 1 && primaryTitle.isNotEmpty()) {
                val roundedSec = ((primary.durationMs + 500L) / 1000L).coerceAtLeast(0L)
                "grp_${primaryTitle}_${primaryArtist}_$roundedSec"
            } else if (indices.size > 1) {
                "grp_size_${primary.sizeBytes}_${(primary.durationMs + 250L) / 500L}"
            } else {
                primary.contentUri
            }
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

    fun assignSongEntityGroupIds(entities: List<SongEntity>): List<SongEntity> {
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
                displayArtist = entity.displayArtist.ifBlank { entity.rawArtist }
            )
        }
        val grouped = assignGroupIds(asTracks)
        return entities.mapIndexed { idx, entity ->
            entity.copy(groupId = grouped[idx].groupId)
        }
    }

    /**
     * Groups tracks into [DuplicateGroup]s. If tracks do not yet share computed groupIds,
     * runs [assignGroupIds] first so dynamically combined tracks (e.g., MediaStore + SAF imports)
     * or unit-test tracks are always accurately grouped.
     */
    fun groupTracks(
        tracks: List<AudioTrack>,
        playCountByUri: Map<String, Int> = emptyMap(),
        lastPlayedAtByUri: Map<String, Long> = emptyMap(),
        favoriteUris: Set<String> = emptySet()
    ): List<DuplicateGroup> {
        if (tracks.isEmpty()) return emptyList()
        val withGroups = assignGroupIds(tracks)
        val byGroupId = LinkedHashMap<String, MutableList<AudioTrack>>()
        for (track in withGroups) {
            val key = track.groupId.ifBlank { track.contentUri }
            byGroupId.getOrPut(key) { mutableListOf() }.add(track)
        }

        return byGroupId.map { (groupId, rawCopies) ->
            val sortedCopies = sortCopiesPrimacyFirst(rawCopies)
            val isGroupFav = sortedCopies.any { it.isFavorite || it.contentUri in favoriteUris }
            val totalPlays = sortedCopies.sumOf { playCountByUri[it.contentUri] ?: 0 }
            val latestPlay = sortedCopies.maxOfOrNull { lastPlayedAtByUri[it.contentUri] ?: 0L } ?: 0L
            val normalizedCopies = sortedCopies.map { copy ->
                copy.copy(
                    groupId = groupId,
                    isFavorite = isGroupFav,
                    bitrateKbps = effectiveBitrateKbps(copy)
                )
            }
            val primary = normalizedCopies.first()
            DuplicateGroup(
                groupId = groupId,
                primary = primary,
                copies = normalizedCopies,
                totalPlayCount = totalPlays,
                maxLastPlayedAt = latestPlay
            )
        }
    }

    /**
     * Most Played ordering contract:
     * - Only groups with `totalPlayCount >= 1`
     * - One entry per duplicate group (group count = sum of copies)
     * - `ORDER BY totalPlayCount DESC, maxLastPlayedAt DESC, title ASC` (case-insensitive)
     * - Excludes hidden/deleted tracks (caller filters hidden/deleted before grouping or passes `excludedUris`)
     */
    fun computeMostPlayedGroups(
        duplicateGroups: List<DuplicateGroup>,
        excludedUris: Set<String> = emptySet()
    ): List<DuplicateGroup> {
        return duplicateGroups.asSequence()
            .filter { group ->
                group.totalPlayCount >= 1 &&
                    group.copies.any { it.contentUri !in excludedUris }
            }
            .sortedWith(
                compareByDescending<DuplicateGroup> { it.totalPlayCount }
                    .thenByDescending { it.maxLastPlayedAt }
                    .thenBy { it.primary.displayTitle.ifBlank { it.primary.title }.lowercase() }
            )
            .toList()
    }
}
