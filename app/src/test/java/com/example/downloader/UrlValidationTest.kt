package com.example.downloader

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlValidationTest {

    @Test
    fun `accepts valid http and https URLs up to 2048 chars`() {
        assertTrue(DownloadSecurity.isSafeHttpUrl("https://example.com/song.mp3"))
        assertTrue(DownloadSecurity.isSafeHttpUrl("http://cdn.example.org:8080/audio/track.mp3?token=abc123"))
        assertTrue(DownloadSecurity.isSafeHttpUrl("HTTPS://EXAMPLE.COM/Track.mp3"))

        val prefix = "https://example.com/"
        val exactMaxUrl = prefix + "a".repeat(DownloadSecurity.MAX_URL_LENGTH - prefix.length)
        assertTrue("2048-char URL should pass", DownloadSecurity.isSafeHttpUrl(exactMaxUrl))
    }

    @Test
    fun `rejects URLs exceeding 2048 chars`() {
        val prefix = "https://example.com/"
        val tooLongUrl = prefix + "a".repeat(DownloadSecurity.MAX_URL_LENGTH - prefix.length + 1)
        assertFalse(
            "2049-char URL must be rejected",
            DownloadSecurity.isSafeHttpUrl(tooLongUrl)
        )
    }

    @Test
    fun `rejects dangerous non-http schemes and malformed inputs`() {
        val unsafeUrls = listOf(
            "",
            "   ",
            "file:///etc/passwd",
            "FILE:///sdcard/secret.txt",
            "content://media/external/audio/media/1",
            "content://com.example.provider/data",
            "javascript:alert(1)",
            "JavaScript:void(0)",
            "data:audio/mpeg;base64,SUQzAw==",
            "data:text/html,<script>alert(1)</script>",
            "intent://scan/#Intent;scheme=zxing;package=com.example;end",
            "blob:https://example.com/uuid",
            "ftp://example.com/song.mp3",
            "about:blank",
            "https://example.com/song.mp3\r\nX-Injected: true",
            "https://example.com/song with spaces.mp3"
        )

        for (url in unsafeUrls) {
            assertFalse("Expected unsafe URL to be rejected: $url", DownloadSecurity.isSafeHttpUrl(url))
        }
    }

    @Test
    fun `normalizeUserDownloadInput never wraps dangerous schemes in https`() {
        val unsafeInputs = listOf(
            "file:///etc/passwd",
            "content://media/external/audio/media/1",
            "javascript:alert(1)",
            "data:text/html,hi",
            "intent:#Intent;action=android.intent.action.VIEW;end",
            "//evil.example.com/file.mp3"
        )
        for (input in unsafeInputs) {
            val result = DownloadSecurity.normalizeUserDownloadInput(input)
            assertTrue(
                "Expected invalid result for $input, got $result",
                result is DownloadSecurity.UrlValidationResult.Invalid
            )
        }

        val bareValid = DownloadSecurity.normalizeUserDownloadInput("youtu.be/dQw4w9WgXcQ")
        assertTrue(bareValid is DownloadSecurity.UrlValidationResult.Valid)
    }

    @Test
    fun `redirect target validation re-checks scheme and length on every hop`() {
        val origin = "https://example.com/start".toHttpUrl()

        assertTrue(
            DownloadSecurity.resolveAndValidateRedirect(origin, "/next/audio.mp3")
                is DownloadSecurity.UrlValidationResult.Valid
        )
        assertTrue(
            DownloadSecurity.resolveAndValidateRedirect(origin, "https://cdn.example.com/audio.mp3")
                is DownloadSecurity.UrlValidationResult.Valid
        )

        val blockedTargets = listOf(
            null,
            "",
            "file:///etc/passwd",
            "content://com.example/secret",
            "javascript:alert(1)",
            "data:text/html,<script>alert(1)</script>",
            "intent://evil/#Intent;end",
            "https://example.com/" + "x".repeat(2100)
        )
        for (target in blockedTargets) {
            val res = DownloadSecurity.resolveAndValidateRedirect(origin, target)
            assertTrue(
                "Expected redirect to '$target' to be blocked",
                res is DownloadSecurity.UrlValidationResult.Invalid
            )
        }
    }
}
