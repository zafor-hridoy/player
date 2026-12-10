package com.example.downloader

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.Base64

class DownloadBlobChunkTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildValidMp3Payload(sizeBytes: Int): ByteArray {
        val data = ByteArray(sizeBytes) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        // ID3v2.3 header
        data[0] = 'I'.code.toByte()
        data[1] = 'D'.code.toByte()
        data[2] = '3'.code.toByte()
        data[3] = 0x03
        data[4] = 0x00
        return data
    }

    @Test
    fun `chunked base64 blob stream writes complete validated audio file and cleans up temp file`() = runTest {
        val targetDir = tempFolder.newFolder("music_encorde")
        val tmpDir = tempFolder.newFolder("dl_tmp")

        // 1.2 MB payload streamed across three 512 KB chunks
        val totalSize = 1_200_000
        val expectedBytes = buildValidMp3Payload(totalSize)
        val chunkSize = DownloadCaptureManager.BLOB_CHUNK_SIZE_BYTES
        assertEquals(512 * 1024, chunkSize)

        var chunkCalls = 0
        val progressEvents = mutableListOf<Int>()

        val savedFile = DownloadCaptureManager.streamBlobChunksAtomicallyToDir(
            targetDir = targetDir,
            tempDir = tmpDir,
            fileName = "Baar (Official Audio).mp3",
            expectedTotalBytes = totalSize.toLong(),
            chunkSizeBytes = chunkSize,
            stallTimeoutMs = DownloadCaptureManager.STALL_TIMEOUT_MS,
            minFreeMarginBytes = 0L,
            onProgress = { progressEvents.add(it) }
        ) { offset, size ->
            if (offset >= expectedBytes.size) {
                null
            } else {
                chunkCalls++
                val start = offset.toInt()
                val end = minOf(start + size, expectedBytes.size)
                Base64.getEncoder().encodeToString(expectedBytes.copyOfRange(start, end))
            }
        }

        assertEquals(3, chunkCalls)
        assertTrue(savedFile.exists())
        assertEquals(totalSize.toLong(), savedFile.length())
        assertArrayEquals(expectedBytes, savedFile.readBytes())
        assertTrue("Expected progress updates during chunk streaming", progressEvents.isNotEmpty())
        assertTrue("Temp directory must have no leftover .tmp files", tmpDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `45s stall fails cleanly with stall message and deletes temporary file`() = runTest {
        val targetDir = tempFolder.newFolder("music_stall_target")
        val tmpDir = tempFolder.newFolder("dl_stall_tmp")

        val totalSize = 1_024 * 1024
        val payload = buildValidMp3Payload(totalSize)
        val firstChunk = Base64.getEncoder().encodeToString(payload.copyOfRange(0, 64 * 1024))

        assertEquals(45_000L, DownloadCaptureManager.STALL_TIMEOUT_MS)
        assertEquals("Download stalled — tap to retry", DownloadCaptureManager.STALL_ERROR_MESSAGE)

        var callCount = 0
        var thrown: Throwable? = null
        try {
            DownloadCaptureManager.streamBlobChunksAtomicallyToDir(
                targetDir = targetDir,
                tempDir = tmpDir,
                fileName = "stalled_track.mp3",
                expectedTotalBytes = totalSize.toLong(),
                chunkSizeBytes = 64 * 1024,
                stallTimeoutMs = DownloadCaptureManager.STALL_TIMEOUT_MS,
                minFreeMarginBytes = 0L
            ) { _, _ ->
                callCount++
                if (callCount == 1) {
                    firstChunk
                } else {
                    // Simulate a stalled stream with no progress for > 45s (virtual time in runTest)
                    delay(DownloadCaptureManager.STALL_TIMEOUT_MS + 5_000L)
                    ""
                }
            }
        } catch (t: Throwable) {
            thrown = t
        }

        assertTrue("Expected IOException on 45s stall, got $thrown", thrown is IOException)
        assertEquals(DownloadCaptureManager.STALL_ERROR_MESSAGE, thrown?.message)
        assertTrue(
            "Temporary file must be deleted after stall; found=${tmpDir.listFiles()?.map { it.name }}",
            tmpDir.listFiles().orEmpty().isEmpty()
        )
        assertTrue(
            "Target directory must contain no partial file after stall",
            targetDir.listFiles().orEmpty().isEmpty()
        )
    }

    @Test
    fun `subresource validator allows blob and data only for subresources and blocks them for navigation or user input`() {
        assertTrue(
            DownloadSecurity.isAllowedWebViewSubresourceUrl(
                "blob:https://y2mate.gs/550e8400-e29b-41d4-a716-446655440000",
                isForMainFrame = false
            )
        )
        assertTrue(
            DownloadSecurity.isAllowedWebViewSubresourceUrl(
                "data:image/svg+xml;base64,PHN2Zz48L3N2Zz4=",
                isForMainFrame = false
            )
        )
        // Main-frame navigation must never allow blob:/data:/file:/javascript:
        assertFalse(
            DownloadSecurity.isAllowedWebViewSubresourceUrl(
                "blob:https://y2mate.gs/550e8400-e29b-41d4-a716-446655440000",
                isForMainFrame = true
            )
        )
        assertFalse(
            DownloadSecurity.isAllowedWebViewSubresourceUrl(
                "data:text/html,<script>alert(1)</script>",
                isForMainFrame = false
            )
        )
        assertFalse(
            DownloadSecurity.isAllowedWebViewSubresourceUrl(
                "file:///etc/passwd",
                isForMainFrame = false
            )
        )
        assertFalse(
            DownloadSecurity.isAllowedWebViewSubresourceUrl(
                "javascript:alert(1)",
                isForMainFrame = false
            )
        )
        // User input remains strictly http/https
        assertTrue(
            DownloadSecurity.normalizeUserDownloadInput("blob:https://y2mate.gs/1234") is DownloadSecurity.UrlValidationResult.Invalid
        )
    }
}
