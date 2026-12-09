package com.example.downloader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNameSanitizerTest {

    private val forbiddenChars = listOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

    private fun assertSafeFilename(result: String, expectedExt: String) {
        assertTrue("Filename must not be blank", result.isNotBlank())
        assertTrue("Filename length ${result.length} must be <= 120", result.length <= 120)
        assertTrue("Filename '$result' must end with .$expectedExt", result.endsWith(".$expectedExt"))
        assertFalse("Filename '$result' must not contain '..'", result.contains(".."))
        for (ch in forbiddenChars) {
            assertFalse("Filename '$result' must not contain '$ch'", result.contains(ch))
        }
        assertFalse(
            "Filename '$result' must not contain control chars",
            result.any { it.code < 0x20 || it.code == 0x7F }
        )
        // Verify no dangling/unpaired UTF-16 surrogates
        var i = 0
        while (i < result.length) {
            val c = result[i]
            if (Character.isHighSurrogate(c)) {
                assertTrue("Unpaired high surrogate at $i", i + 1 < result.length && Character.isLowSurrogate(result[i + 1]))
                i += 2
            } else {
                assertFalse("Unpaired low surrogate at $i", Character.isLowSurrogate(c))
                i++
            }
        }
    }

    @Test
    fun `neutralizes path traversal payloads`() {
        val result = DownloadSecurity.sanitizeFileName("../../etc/passwd")
        assertSafeFilename(result, "mp3")
        assertFalse(result.startsWith("."))

        val winTraversal = DownloadSecurity.sanitizeFileName("..\\..\\Windows\\System32\\cmd.mp3")
        assertSafeFilename(winTraversal, "mp3")

        val onlyTraversal = DownloadSecurity.sanitizeFileName("../../..")
        assertSafeFilename(onlyTraversal, "mp3")
    }

    @Test
    fun `strips reserved filesystem characters and control bytes`() {
        val dirty = "My:Song*Name?\"With\"<Bad>|Chars/And\\Slashes\u0000\n.mp3"
        val result = DownloadSecurity.sanitizeFileName(dirty)
        assertSafeFilename(result, "mp3")
        assertTrue(result.contains("My"))
        assertTrue(result.contains("Song"))
    }

    @Test
    fun `truncates 300-char names to at most 120 chars while keeping extension`() {
        val longMp3 = "a".repeat(300) + ".mp3"
        val sanitizedMp3 = DownloadSecurity.sanitizeFileName(longMp3)
        assertSafeFilename(sanitizedMp3, "mp3")
        assertTrue(sanitizedMp3.length == 120)

        val longFlac = "track_".repeat(60) + ".flac"
        val sanitizedFlac = DownloadSecurity.sanitizeFileName(longFlac)
        assertSafeFilename(sanitizedFlac, "flac")
    }

    @Test
    fun `preserves Bangla script and emoji safely including truncation boundaries`() {
        val bangla = "আমার সোনার বাংলা - গান.mp3"
        val sanitizedBangla = DownloadSecurity.sanitizeFileName(bangla)
        assertSafeFilename(sanitizedBangla, "mp3")
        assertTrue("Bangla text must be preserved", sanitizedBangla.contains("আমার সোনার বাংলা"))

        val emoji = "🎵🔥 Midnight Vibes 🎧.mp3"
        val sanitizedEmoji = DownloadSecurity.sanitizeFileName(emoji)
        assertSafeFilename(sanitizedEmoji, "mp3")
        assertTrue("Emoji must be preserved", sanitizedEmoji.contains("🎵"))
        assertTrue("Emoji must be preserved", sanitizedEmoji.contains("🎧"))

        // 150 emoji (300 UTF-16 code units) must truncate cleanly on surrogate boundary
        val longEmoji = "🎵".repeat(150) + ".mp3"
        val sanitizedLongEmoji = DownloadSecurity.sanitizeFileName(longEmoji)
        assertSafeFilename(sanitizedLongEmoji, "mp3")
    }
}
