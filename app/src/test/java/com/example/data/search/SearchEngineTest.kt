package com.example.data.search

import com.example.data.media.TrackMetadataParser
import com.example.data.model.AlbumGroup
import com.example.data.model.AudioTrack
import com.example.data.model.FolderGroup
import com.example.data.model.PlaylistWithTracks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchEngineTest {

    private fun track(
        id: Long,
        title: String,
        artist: String,
        album: String = "Default Album",
        folder: String = "Music"
    ) = AudioTrack(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        title = title,
        artist = artist,
        album = album,
        folderName = folder,
        mimeType = "audio/mpeg",
        durationMs = 200_000L,
        sizeBytes = 5_000_000L,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L + id
    )

    @Test
    fun `normalizeSearchText strips diacritics punctuation and lowercases`() {
        assertEquals("cafe deja vu", SearchEngine.normalizeSearchText("Café — Déjà Vu!"))
        assertEquals("ac dc back in black", SearchEngine.normalizeSearchText("AC/DC - Back in Black"))
        assertEquals("bohemian* rhapsody*", SearchEngine.buildFtsPrefixQuery("Bohemian, Rhapsody!"))
    }

    @Test
    fun `multi-word query matches in any order across title and artist`() {
        val tracks = listOf(
            track(1, "Instant Crush", "Daft Punk", "Random Access Memories"),
            track(2, "Midnight City", "M83", "Hurry Up, We're Dreaming")
        )
        val preNorm = SearchEngine.preNormalizeSongs(tracks)

        val result = SearchEngine.search(
            rawQuery = "crush daft",
            preNormalizedSongs = preNorm,
            albums = emptyList(),
            folders = emptyList(),
            playlists = emptyList()
        )
        assertEquals(listOf(1L), result.songs.map { it.id })
    }

    @Test
    fun `ranking prioritizes exact word prefix over prefix anywhere over contains over 1-typo fuzzy`() {
        val tracks = listOf(
            track(1, "Submarine Echo", "Oceanic"), // contains "mari"
            track(2, "Marine Drift", "Coast"), // exact word prefix "mari"
            track(3, "Blue Marionette", "Stage"), // word prefix "mari" (not start of title)
            track(4, "Maroon Horizon", "Sky") // 1-typo away from "marin" if queried with 5 chars
        )
        val preNorm = SearchEngine.preNormalizeSongs(tracks)

        val prefixRes = SearchEngine.search("mari", preNorm, emptyList(), emptyList(), emptyList())
        assertEquals(2L, prefixRes.songs.first().id)
        assertTrue(prefixRes.songs.map { it.id }.containsAll(listOf(2L, 3L, 1L)))
        assertTrue(prefixRes.songs.indexOfFirst { it.id == 2L } < prefixRes.songs.indexOfFirst { it.id == 1L })
    }

    @Test
    fun `1-typo fuzzy search works for queries of 4 or more chars and ignores short typos`() {
        val tracks = listOf(
            track(1, "Bohemian Rhapsody", "Queen"),
            track(2, "Cat", "Indie Band")
        )
        val preNorm = SearchEngine.preNormalizeSongs(tracks)

        val fuzzyHit = SearchEngine.search("bohemain", preNorm, emptyList(), emptyList(), emptyList())
        assertEquals(listOf(1L), fuzzyHit.songs.map { it.id })

        val shortMiss = SearchEngine.search("cxt", preNorm, emptyList(), emptyList(), emptyList())
        assertTrue(shortMiss.songs.isEmpty())
    }

    @Test
    fun `findHighlightRanges maps diacritic and case insensitive matches back to original text`() {
        val original = "Café Déjà Vu"
        val ranges = SearchEngine.findHighlightRanges(original, "deja")
        assertEquals(1, ranges.size)
        assertEquals("Déjà", original.substring(ranges.first()))
    }

    @Test
    fun `groups results across songs artists albums folders and playlists with top result`() {
        val t1 = track(1, "Nightcall", "Kavinsky", "OutRun", "Synthwave")
        val t2 = track(2, "Roadgame", "Kavinsky", "OutRun", "Synthwave")
        val albums = listOf(AlbumGroup("OutRun", "Kavinsky", null, listOf(t1, t2)))
        val folders = listOf(FolderGroup("Synthwave", listOf(t1, t2)))
        val playlists = listOf(PlaylistWithTracks(id = 10L, name = "Nightcall Drive", createdAt = 1_700_000_000L, tracks = listOf(t1)))
        val preNorm = SearchEngine.preNormalizeSongs(listOf(t1, t2), playlists)

        val res = SearchEngine.search("Nightcall", preNorm, albums, folders, playlists)
        assertNotNull(res.topResult)
        assertFalse(res.songs.isEmpty())
        assertFalse(res.playlists.isEmpty())

        val artistRes = SearchEngine.search("Kavinsky", preNorm, albums, folders, playlists)
        assertEquals(1, artistRes.artists.size)
        assertEquals("Kavinsky", artistRes.artists.first().name)
        assertEquals(2, artistRes.artists.first().tracks.size)
        assertEquals(1, artistRes.albums.size)
    }

    @Test
    fun `searching 5000 pre-normalized songs completes in under 50ms`() {
        val tracks = List(5000) { idx ->
            track(
                id = idx.toLong() + 1L,
                title = if (idx == 4321) "Starlight Serenade" else "Ambient Signal Track $idx",
                artist = "Artist Group ${idx % 120}",
                album = "Album Volume ${idx % 80}",
                folder = "Folder ${idx % 15}"
            )
        }
        val preNorm = SearchEngine.preNormalizeSongs(tracks)
        val albums = tracks.groupBy { it.album }.map { (name, list) ->
            AlbumGroup(name, list.first().artist, null, list)
        }
        val folders = tracks.groupBy { it.folderName }.map { (name, list) ->
            FolderGroup(name, list)
        }

        // Warm up JIT once
        SearchEngine.search("starlight", preNorm, albums, folders, emptyList())

        val startNs = System.nanoTime()
        val result = SearchEngine.search("starlight", preNorm, albums, folders, emptyList())
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        assertEquals(1, result.songs.size)
        assertEquals("Starlight Serenade", result.songs.first().title)
        assertTrue("Expected 5000-song search < 50ms, took ${elapsedMs}ms", elapsedMs < 50L)
    }

    @Test
    fun `TrackMetadataParser strips downloader prefixes track numbers and falls back to Unknown artist`() {
        val raw = track(
            id = 99L,
            title = "y2mate.com - 03 - Midnight City (Official Video) [HD].mp3",
            artist = "<unknown>"
        )
        val parsed = TrackMetadataParser.computeParsed(raw, emptyList())
        assertEquals("Midnight City", parsed.title)
        assertEquals("Unknown artist", parsed.artist)
    }
}
