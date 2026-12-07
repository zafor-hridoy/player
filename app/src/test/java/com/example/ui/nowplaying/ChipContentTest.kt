package com.example.ui.nowplaying

import com.example.data.media.buildNowPlayingInfoChips
import com.example.data.media.detectAudioFormatLabel
import com.example.data.media.roundToStandardBitrateKbps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChipContentTest {

    @Test
    fun `bitrate rounds to nearest standard tier in 96 128 160 192 256 320`() {
        assertEquals(96, roundToStandardBitrateKbps(64))
        assertEquals(96, roundToStandardBitrateKbps(104))
        assertEquals(128, roundToStandardBitrateKbps(126))
        assertEquals(160, roundToStandardBitrateKbps(165))
        assertEquals(192, roundToStandardBitrateKbps(190))
        assertEquals(256, roundToStandardBitrateKbps(249))
        assertEquals(320, roundToStandardBitrateKbps(317))
        assertEquals(320, roundToStandardBitrateKbps(920))
    }

    @Test
    fun `detectAudioFormatLabel resolves codecs and falls back to MP3`() {
        assertEquals("FLAC", detectAudioFormatLabel("audio/flac", "content://media/1"))
        assertEquals("AAC", detectAudioFormatLabel("audio/mp4", "content://media/2.m4a"))
        assertEquals("OPUS", detectAudioFormatLabel("audio/opus", "content://media/3.opus"))
        assertEquals("OGG", detectAudioFormatLabel("audio/ogg", "content://media/4.ogg"))
        assertEquals("WAV", detectAudioFormatLabel("audio/x-wav", "content://media/5.wav"))
        assertEquals("MP3", detectAudioFormatLabel("", "content://media/6"))
    }

    @Test
    fun `info chips show codec bitrate, play count when positive, and favorite, max 3, no noise`() {
        val full = buildNowPlayingInfoChips(
            mimeType = "audio/mpeg",
            contentUri = "/storage/emulated/0/Music/test.mp3",
            bitrateKbps = 318,
            playCount = 7,
            isFavorite = true
        )
        assertEquals(listOf("MP3 · 320 kbps", "Played 7×", "Favorite"), full)
        assertTrue(full.size <= 3)

        val noPlaysNotFav = buildNowPlayingInfoChips(
            mimeType = "audio/flac",
            contentUri = "content://media/2",
            bitrateKbps = null,
            playCount = 0,
            isFavorite = false
        )
        assertEquals(listOf("FLAC"), noPlaysNotFav)

        val joined = (full + noPlaysNotFav).joinToString("|")
        assertFalse(joined.contains("MB"))
        assertFalse(joined.contains("KB"))
        assertFalse(joined.contains("PulseWave", ignoreCase = true))
        assertFalse(joined.contains("/"))
        assertFalse(joined.contains("Unknown", ignoreCase = true))
    }
}
