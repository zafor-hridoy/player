package com.example.data.media

import com.example.data.model.AudioTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MostPlayedOrderTest {

    private fun track(
        id: Long,
        title: String,
        artist: String = "Artist $id",
        durationMs: Long = 180_000L + id * 7_000L,
        sizeBytes: Long = 4_000_000L + id * 250_000L,
        folderName: String = "Music",
        bitrateKbps: Int = 320
    ) = AudioTrack(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        title = title,
        artist = artist,
        album = "Album",
        folderName = folderName,
        mimeType = "audio/mpeg",
        durationMs = durationMs,
        sizeBytes = sizeBytes,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L + id,
        displayTitle = title,
        displayArtist = artist,
        bitrateKbps = bitrateKbps
    )

    @Test
    fun `most played orders by count desc lastPlayedAt desc title asc groups duplicates sums counts and excludes hidden or zero-play tracks`() {
        val zeroPlays = track(id = 1L, title = "Zero")
        val copyHigh = track(id = 2L, title = "Copy Song", artist = "Duo", durationMs = 210_000L, sizeBytes = 8_400_000L, folderName = "Music", bitrateKbps = 320)
        val copyLow = track(id = 3L, title = "Copy Song", artist = "Duo", durationMs = 210_300L, sizeBytes = 5_040_000L, folderName = "Download", bitrateKbps = 192)
        val alphaTieEarlier = track(id = 4L, title = "Alpha", bitrateKbps = 320)
        val betaTieEarlier = track(id = 5L, title = "beta", bitrateKbps = 320)
        val newerSecond = track(id = 6L, title = "Zebra", bitrateKbps = 320)
        val hiddenTop = track(id = 7L, title = "Hidden Hit", bitrateKbps = 320)

        val playCountByUri = mapOf(
            zeroPlays.contentUri to 0,
            copyHigh.contentUri to 3,
            copyLow.contentUri to 2, // duplicate group sum = 5
            alphaTieEarlier.contentUri to 4,
            betaTieEarlier.contentUri to 4,
            newerSecond.contentUri to 4,
            hiddenTop.contentUri to 99
        )
        val lastPlayedAtByUri = mapOf(
            copyHigh.contentUri to 500L,
            copyLow.contentUri to 1_000L,
            alphaTieEarlier.contentUri to 2_000L,
            betaTieEarlier.contentUri to 2_000L,
            newerSecond.contentUri to 5_000L,
            hiddenTop.contentUri to 9_000L
        )

        val visibleTracks = listOf(zeroPlays, copyHigh, copyLow, alphaTieEarlier, betaTieEarlier, newerSecond, hiddenTop)
        val groups = DuplicateSongGrouper.groupTracks(
            tracks = visibleTracks,
            playCountByUri = playCountByUri,
            lastPlayedAtByUri = lastPlayedAtByUri
        )

        val ordered = DuplicateSongGrouper.computeMostPlayedGroups(
            duplicateGroups = groups,
            excludedUris = setOf(hiddenTop.contentUri)
        )

        // 1. Zero plays and hidden track excluded; 2. Two duplicate copies collapsed to ONE entry with sum 5
        assertEquals(4, ordered.size)
        assertEquals(
            listOf(
                copyHigh.contentUri,        // count = 5 (3 + 2), primary = highest bitrate copy
                newerSecond.contentUri,     // count = 4, lastPlayedAt = 5000
                alphaTieEarlier.contentUri, // count = 4, lastPlayedAt = 2000, title = "Alpha"
                betaTieEarlier.contentUri   // count = 4, lastPlayedAt = 2000, title = "beta"
            ),
            ordered.map { it.primary.contentUri }
        )
        assertEquals(5, ordered.first().totalPlayCount)
        assertEquals(1_000L, ordered.first().maxLastPlayedAt)
        assertTrue(ordered.none { it.primary.contentUri == zeroPlays.contentUri })
        assertTrue(ordered.none { it.primary.contentUri == hiddenTop.contentUri })
    }
}
