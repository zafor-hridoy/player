package com.example.downloader

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadAtomicityTest {

    private lateinit var rootDir: File
    private lateinit var tempDir: File
    private lateinit var libraryDir: File

    @Before
    fun setUp() {
        rootDir = Files.createTempDirectory("encorde_dl_atomicity").toFile()
        tempDir = File(rootDir, "tmp").apply { mkdirs() }
        libraryDir = File(rootDir, "library").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        rootDir.deleteRecursively()
    }

    private fun fakeMp3Bytes(size: Int = 64 * 1024): ByteArray {
        val bytes = ByteArray(size) { idx -> ((idx * 31) and 0xFF).toByte() }
        // Valid ID3v2 header
        bytes[0] = 'I'.code.toByte()
        bytes[1] = 'D'.code.toByte()
        bytes[2] = '3'.code.toByte()
        bytes[3] = 0x03
        return bytes
    }

    @Test
    fun `interrupted stream leaves nothing in library and cleans up temp file`() {
        val validChunk = fakeMp3Bytes(32 * 1024)
        val failingStream = object : InputStream() {
            private var offset = 0
            override fun read(): Int = throw IOException("Connection reset mid-download")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (offset < validChunk.size) {
                    val toCopy = minOf(len, validChunk.size - offset)
                    System.arraycopy(validChunk, offset, b, off, toCopy)
                    offset += toCopy
                    return toCopy
                }
                throw IOException("Connection reset mid-download")
            }
        }

        try {
            DownloadCaptureManager.downloadStreamAtomicallyToDir(
                inputStream = failingStream,
                targetDir = libraryDir,
                tempDir = tempDir,
                fileName = "broken_song.mp3",
                totalBytes = 128 * 1024L,
                minFreeMarginBytes = 0L
            )
            fail("Expected IOException on interrupted stream")
        } catch (_: IOException) {
            // expected
        }

        assertEquals("Library dir must remain empty after failed download", 0, libraryDir.listFiles()?.size ?: 0)
        assertEquals("Temp dir must have no leftover .tmp files after failure", 0, tempDir.listFiles()?.size ?: 0)
    }

    @Test
    fun `truncated stream shorter than Content-Length fails atomically and leaves nothing in library`() {
        val partial = fakeMp3Bytes(2048)

        try {
            DownloadCaptureManager.downloadStreamAtomicallyToDir(
                inputStream = ByteArrayInputStream(partial),
                targetDir = libraryDir,
                tempDir = tempDir,
                fileName = "truncated.mp3",
                totalBytes = 16 * 1024L,
                minFreeMarginBytes = 0L
            )
            fail("Expected IOException on truncated stream")
        } catch (_: IOException) {
            // expected
        }

        assertEquals(0, libraryDir.listFiles()?.size ?: 0)
        assertEquals(0, tempDir.listFiles()?.size ?: 0)
    }

    @Test
    fun `zero-byte stream and fake HTML-as-mp3 leave nothing in library`() {
        try {
            DownloadCaptureManager.downloadStreamAtomicallyToDir(
                inputStream = ByteArrayInputStream(ByteArray(0)),
                targetDir = libraryDir,
                tempDir = tempDir,
                fileName = "empty.mp3",
                totalBytes = 0L,
                minFreeMarginBytes = 0L
            )
            fail("Expected IOException on 0-byte stream")
        } catch (_: IOException) {
            // expected
        }

        val fakeHtml = "<!DOCTYPE html><html><body>502 Bad Gateway</body></html>".toByteArray()
        try {
            DownloadCaptureManager.downloadStreamAtomicallyToDir(
                inputStream = ByteArrayInputStream(fakeHtml),
                targetDir = libraryDir,
                tempDir = tempDir,
                fileName = "fake.mp3",
                totalBytes = fakeHtml.size.toLong(),
                minFreeMarginBytes = 0L
            )
            fail("Expected IOException on fake HTML-as-mp3")
        } catch (_: IOException) {
            // expected
        }

        assertEquals(0, libraryDir.listFiles()?.size ?: 0)
        assertEquals(0, tempDir.listFiles()?.size ?: 0)
    }

    @Test
    fun `successful download writes to temp file first and moves into library only on completion`() {
        val payload = fakeMp3Bytes(64 * 1024)
        var observedProgress = false

        val savedFile = DownloadCaptureManager.downloadStreamAtomicallyToDir(
            inputStream = ByteArrayInputStream(payload),
            targetDir = libraryDir,
            tempDir = tempDir,
            fileName = "valid_song.mp3",
            totalBytes = payload.size.toLong(),
            minFreeMarginBytes = 0L,
            onProgress = { pct ->
                if (pct in 1..99) {
                    observedProgress = true
                    // While still downloading, NOTHING may exist in the final library directory
                    assertEquals(
                        "Library dir must stay empty until download completes",
                        0,
                        libraryDir.listFiles()?.size ?: 0
                    )
                    assertTrue(
                        "Temp file must exist in tempDir while streaming",
                        (tempDir.listFiles()?.size ?: 0) == 1
                    )
                }
            }
        )

        assertTrue("Expected progress callback during multi-chunk write", observedProgress)
        assertTrue(savedFile.exists())
        assertEquals(libraryDir, savedFile.parentFile)
        assertEquals("valid_song.mp3", savedFile.name)
        assertArrayEquals(payload, savedFile.readBytes())
        assertEquals("Temp dir must be clean after atomic move", 0, tempDir.listFiles()?.size ?: 0)
    }
}
