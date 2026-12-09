package com.example.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSniffTest {

    @Test
    fun `valid ID3v2 MP3 passes`() {
        val id3Mp3 = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 0x03,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x10, 0x00, 0x00
        )
        val detected = DownloadSecurity.sniffAudioFormat(id3Mp3)
        assertNotNull(detected)
        assertEquals("mp3", detected?.ext)
        assertEquals("audio/mpeg", detected?.mime)
        assertTrue(DownloadSecurity.isValidAudioBytes(id3Mp3))
    }

    @Test
    fun `valid raw MPEG frame sync MP3 passes`() {
        // MPEG-1 Layer III 128kbps 44.1kHz frame header: FF FB 90 64
        val mpeg1Frame = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64, 0x00, 0x00)
        val detected1 = DownloadSecurity.sniffAudioFormat(mpeg1Frame)
        assertNotNull(detected1)
        assertEquals("mp3", detected1?.ext)
        assertEquals("audio/mpeg", detected1?.mime)

        // MPEG-2 Layer III frame header: FF F3 80 00
        val mpeg2Frame = byteArrayOf(0xFF.toByte(), 0xF3.toByte(), 0x80.toByte(), 0x00)
        val detected2 = DownloadSecurity.sniffAudioFormat(mpeg2Frame)
        assertNotNull(detected2)
        assertEquals("mp3", detected2?.ext)
    }

    @Test
    fun `rejects HTML, JSON, XML, empty, and non-audio payloads`() {
        val rejectedPayloads = listOf(
            ByteArray(0),
            byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte()), // < 4 bytes
            "<!DOCTYPE html><html><body>Error 404</body></html>".toByteArray(),
            "  <html><head><title>Blocked</title></head></html>".toByteArray(),
            "{\"error\":\"invalid token\",\"status\":403}".toByteArray(),
            "[{\"id\":1,\"url\":\"https://example.com\"}]".toByteArray(),
            "<?xml version=\"1.0\"?><error/>".toByteArray(),
            "Plain text response pretending to be an MP3".toByteArray(),
            // PNG magic bytes
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
            // Invalid MPEG sync with reserved bitrate/sample-rate bits (FF FF FF FF)
            byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        )

        for (payload in rejectedPayloads) {
            assertNull(
                "Expected non-audio payload to be rejected",
                DownloadSecurity.sniffAudioFormat(payload)
            )
            assertFalse(DownloadSecurity.isValidAudioBytes(payload))
        }
    }
}
