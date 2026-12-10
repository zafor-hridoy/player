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

    @Test
    fun `removes standalone trailing title filler words before separator or at end while preserving words in middle of title`() {
        val case1 = TrackMetadataParser.parse(
            rawTitle = "Song Title Lyrics - Artist Name.mp3",
            knownArtists = setOf("Artist Name")
        )
        assertEquals("Song Title", case1.title)
        assertEquals("Artist Name", case1.artist)

        val case1DefaultOrder = TrackMetadataParser.parse(rawTitle = "Artist Name - Song Title Lyrics.mp3")
        assertEquals("Song Title", case1DefaultOrder.title)
        assertEquals("Artist Name", case1DefaultOrder.artist)

        val case2 = TrackMetadataParser.parse(rawTitle = "Another Song Full Song - Singer One & Singer Two.mp3")
        assertEquals("Another Song", case2.title)
        assertEquals("Singer One & Singer Two", case2.artist)

        val case3 = TrackMetadataParser.parse(rawTitle = "Track Name Lyrical Video | Label.mp3")
        assertEquals("Track Name", case3.title)
        assertEquals("Unknown artist", case3.artist)

        val case4 = TrackMetadataParser.parse(
            rawTitle = "Band Name - Lyrics of the Sea.mp3"
        )
        assertEquals("Lyrics of the Sea", case4.title)
        assertEquals("Band Name", case4.artist)
    }

    @Test
    fun `Love Lyrics - Artist_mp3 cleans to Love by default and keeps Love Lyrics when useOriginalTitle is true`() {
        val defaultCleaned = TrackMetadataParser.parse(
            rawTitle = "Love Lyrics - Artist.mp3",
            knownArtists = setOf("Artist"),
            useOriginalTitle = false
        )
        assertEquals("Love", defaultCleaned.title)
        assertEquals("Artist", defaultCleaned.artist)

        val withOriginalTitle = TrackMetadataParser.parse(
            rawTitle = "Love Lyrics - Artist.mp3",
            knownArtists = setOf("Artist"),
            useOriginalTitle = true
        )
        assertEquals("Love Lyrics", withOriginalTitle.title)
        assertEquals("Artist", withOriginalTitle.artist)

        // Verify all other cleaning rules still apply when useOriginalTitle is true
        val withOtherNoiseAndOriginalTitle = TrackMetadataParser.parse(
            rawTitle = "y2mate.com - 02 - Love Lyrics - Artist (Official Video) [HD] | Channel.mp3",
            knownArtists = setOf("Artist"),
            useOriginalTitle = true
        )
        assertEquals("Love Lyrics", withOtherNoiseAndOriginalTitle.title)
        assertEquals("Artist", withOtherNoiseAndOriginalTitle.artist)
    }
}
