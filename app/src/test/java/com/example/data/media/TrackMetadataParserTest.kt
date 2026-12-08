package com.example.data.media

import com.example.data.model.AudioTrack
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackMetadataParserTest {

    private fun sampleTrack(
        id: Long = 1L,
        title: String,
        artist: String = "<unknown>",
        album: String = "Single / Unknown",
        folderName: String = "Music"
    ) = AudioTrack(
        id = id,
        contentUri = "content://media/external/audio/media/$id",
        title = title,
        artist = artist,
        album = album,
        folderName = folderName,
        mimeType = "audio/mpeg",
        durationMs = 210_000L,
        sizeBytes = 5_000_000L,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L
    )

    @Test
    fun `valid ID3 artist is preserved and redundant artist segment is stripped from title`() {
        val parsed = TrackMetadataParser.parse(
            rawTitle = "Daft Punk - Instant Crush (Official Video).mp3",
            rawArtist = "Daft Punk"
        )
        assertEquals("Instant Crush", parsed.title)
        assertEquals("Daft Punk", parsed.artist)
    }

    @Test
    fun `strips downloader prefixes track numbers extensions pipes and noise tags`() {
        val parsed = TrackMetadataParser.parse(
            rawTitle = "y2mate.com - 04 - Midnight City (Official Music Video) [HD] | Subscribe Now.mp3",
            rawArtist = "Unknown Artist"
        )
        assertEquals("Midnight City", parsed.title)
        assertEquals(TrackMetadataParser.UNKNOWN_ARTIST, parsed.artist)
    }

    @Test
    fun `splits Title - Artist and preserves featured and collab credits in artist`() {
        val parsed = TrackMetadataParser.parse(
            rawTitle = "10% – Kaytranada ft. Kali Uchis (Lyrics) [320kbps].flac",
            rawArtist = "<unknown>"
        )
        assertEquals("10%", parsed.title)
        assertEquals("Kaytranada ft. Kali Uchis", parsed.artist)
    }

    @Test
    fun `knownArtists hint distinguishes Artist - Title order from Title - Artist`() {
        val known = sampleTrack(id = 1L, title = "Veridis Quo", artist = "Daft Punk")
        val raw = sampleTrack(id = 2L, title = "Daft Punk - Voyager.mp3", artist = "")

        val parsed = TrackMetadataParser.parse(raw, listOf(known, raw))
        assertEquals("Voyager", parsed.title)
        assertEquals("Daft Punk", parsed.artist)
    }

    @Test
    fun `missing artist with no delimiter falls back to Unknown artist`() {
        val parsed = TrackMetadataParser.parse(
            rawTitle = "sunset_drive_demo.wav",
            rawArtist = "Various Artists"
        )
        assertEquals("sunset drive demo", parsed.title)
        assertEquals("Unknown artist", parsed.artist)
    }

    @Test
    fun `AudioTrack keeps displayTitle and displayArtist distinct when provided`() {
        val track = AudioTrack(
            id = 5L,
            contentUri = "content://media/5",
            title = "y2mate.com - Song.mp3",
            artist = "<unknown>",
            album = "Album",
            folderName = "Downloads",
            mimeType = "audio/mpeg",
            durationMs = 120_000L,
            sizeBytes = 3_000_000L,
            albumArtUri = null,
            dateAddedSec = 100L,
            displayTitle = "Song",
            displayArtist = "Unknown artist"
        )
        assertEquals("Song", track.displayTitle)
        assertEquals("Unknown artist", track.displayArtist)
    }
}
