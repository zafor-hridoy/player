package com.example.downloader

import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BuiltInEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // --- 1. URL extraction (http/https only) ---

    @Test
    fun extractFirstHttpUrl_acceptsYoutubeShareTextAndTakesFirstUrl() {
        val shared = "Listen to Baar on YouTube Music https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=abc and also https://example.com/other"
        val res = BuiltInDownloadEngine.extractFirstHttpUrl(shared)
        assertTrue("Expected valid URL, got $res", res is DownloadSecurity.UrlValidationResult.Valid)
        val valid = res as DownloadSecurity.UrlValidationResult.Valid
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=abc", valid.url.toString())
    }

    @Test
    fun extractFirstHttpUrl_trimsTrailingSentencePunctuation() {
        val shared = "Check this track out: (https://youtu.be/abc123XYZ00)."
        val res = BuiltInDownloadEngine.extractFirstHttpUrl(shared)
        assertTrue(res is DownloadSecurity.UrlValidationResult.Valid)
        val valid = res as DownloadSecurity.UrlValidationResult.Valid
        assertEquals("https://youtu.be/abc123XYZ00", valid.url.toString())
    }

    @Test
    fun extractFirstHttpUrl_acceptsHttpScheme() {
        val res = BuiltInDownloadEngine.extractFirstHttpUrl("http://example.org/song.mp3")
        assertTrue(res is DownloadSecurity.UrlValidationResult.Valid)
    }

    @Test
    fun extractFirstHttpUrl_rejectsNonHttpSchemesAndPlainText() {
        val rejectedInputs = listOf(
            "",
            "   ",
            "just some plain song title without a link",
            "file:///sdcard/Music/song.mp3",
            "content://media/external/audio/media/42",
            "javascript:alert(1)",
            "data:audio/mpeg;base64,SUQz",
            "intent://youtube.com/#Intent;scheme=https;end"
        )
        for (input in rejectedInputs) {
            val res = BuiltInDownloadEngine.extractFirstHttpUrl(input)
            assertTrue("Expected rejection for '$input', got $res", res is DownloadSecurity.UrlValidationResult.Invalid)
            val reason = (res as DownloadSecurity.UrlValidationResult.Invalid).reason
            assertTrue("Expected clear rejection reason for '$input'", reason.isNotBlank())
        }
    }

    // --- 2. Info request & Download argument list tests ---

    @Test
    fun buildInfoRequest_containsRequiredSealInfoFlagsAndSeparateUrl() {
        val url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        val cmd = BuiltInDownloadEngine.buildInfoRequest(url).buildCommand()

        assertTrue("URL must be a separate element in argv", cmd.contains(url))
        assertTrue(cmd.contains("--dump-json"))
        assertTrue(cmd.contains("--no-playlist"))
        assertOptionPair(cmd, "-R", "1")
        assertOptionPair(cmd, "--socket-timeout", "5")
    }

    @Test
    fun buildDownloadRequest_holdsUrlAsSeparateArgAndIncludesEveryRequiredFlag() {
        val url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RD123"
        val downloadDir = File(tempFolder.root, "out")
        val tempDir = File(tempFolder.root, "tmp")
        val configFile = File(tempFolder.root, "crop.conf")

        val cmd = BuiltInDownloadEngine.buildDownloadRequest(
            url = url,
            downloadDir = downloadDir,
            tempDir = tempDir,
            configFile = configFile
        ).buildCommand()

        // URL must be its own standalone argument (never interpolated into a shell string)
        assertEquals("URL must appear exactly once as a standalone argument", 1, cmd.count { it == url })
        assertFalse("No single argument should concatenate flags with the URL", cmd.any { it.contains(url) && it != url })

        // Every required single flag
        assertTrue(cmd.contains("-x"))
        assertTrue(cmd.contains("--no-playlist"))
        assertTrue(cmd.contains("--no-mtime"))
        assertTrue(cmd.contains("--embed-metadata"))
        assertTrue(cmd.contains("--embed-thumbnail"))

        // Every required flag + value pair
        assertOptionPair(cmd, "--audio-format", "mp3")
        assertOptionPair(cmd, "--audio-quality", "0")
        assertOptionPair(cmd, "--concurrent-fragments", "8")
        assertOptionPair(cmd, "--convert-thumbnails", "jpg")
        assertOptionPair(cmd, "--parse-metadata", "%(track,title)s:%(meta_title)s")
        assertOptionPair(cmd, "--parse-metadata", "%(artist,uploader)s:%(meta_artist)s")
        assertOptionPair(cmd, "--parse-metadata", "%(release_year,upload_date)s:%(meta_date)s")
        assertOptionPair(cmd, "-o", "%(title).200B.%(ext)s")
        assertOptionPair(cmd, "-P", downloadDir.absolutePath)
        assertOptionPair(cmd, "-P", "temp:${tempDir.absolutePath}")
        assertOptionPair(cmd, "--config", configFile.absolutePath)

        // Library-managed flags MUST NOT be added by us
        assertFalse("Must not add --js-runtimes", cmd.any { it.startsWith("--js-runtimes") })
        assertFalse("Must not add --ffmpeg-location", cmd.any { it.startsWith("--ffmpeg-location") })
        assertFalse("Must not add --no-cache-dir", cmd.any { it.startsWith("--no-cache-dir") })
    }

    // --- 3. Exact square-crop config file content ---

    @Test
    fun writeCropConfigFile_writesExactExpectedLine() {
        val configFile = File(tempFolder.root, "nested/crop.conf")
        BuiltInDownloadEngine.writeCropConfigFile(configFile)

        assertTrue("Config file should exist", configFile.exists())
        val expected = """--ppa "ffmpeg: -c:v mjpeg -vf crop=\"'if(gt(ih,iw),iw,ih)':'if(gt(iw,ih),ih,iw)'\"""""
        assertEquals(expected, configFile.readText(Charsets.UTF_8))
    }

    // --- 4. Cancel destroys process and deletes all partial/temp/thumbnail/config files ---

    @Test
    fun cancelDownload_callsDestroyProcessByIdAndDeletesAllPartialFiles() {
        val jobRoot = File(tempFolder.root, "ytdlp_task_42")
        val downloadDir = File(jobRoot, "out").apply { mkdirs() }
        val tempDir = File(jobRoot, "tmp").apply { mkdirs() }
        val configFile = BuiltInDownloadEngine.writeCropConfigFile(File(jobRoot, "crop.conf"))

        // Populate realistic partial download, thumbnail, and temp artifacts
        val partAudio = File(downloadDir, "Baar.webm.part").apply { writeBytes(ByteArray(256) { 0x42 }) }
        val ytdlMeta = File(downloadDir, "Baar.webm.part.ytdl").apply { writeText("{}") }
        val thumbWebp = File(downloadDir, "Baar.webp").apply { writeBytes(ByteArray(64) { 0x11 }) }
        val thumbJpg = File(downloadDir, "Baar.jpg").apply { writeBytes(ByteArray(64) { 0x22 }) }
        val tempFrag = File(tempDir, "Baar.f251.webm.part-Frag3").apply { writeBytes(ByteArray(128) { 0x33 }) }

        assertTrue(partAudio.exists())
        assertTrue(ytdlMeta.exists())
        assertTrue(thumbWebp.exists())
        assertTrue(thumbJpg.exists())
        assertTrue(tempFrag.exists())
        assertTrue(configFile.exists())

        val controller = EngineDownloadController()
        val job = Job()
        val destroyedIds = mutableListOf<String>()

        controller.register(
            ActiveEngineJob(
                taskId = "task_42",
                processId = "encorde_dl_task_42",
                job = job,
                jobRoot = jobRoot,
                downloadDir = downloadDir,
                tempDir = tempDir,
                configFile = configFile,
                destroyProcess = { pid ->
                    destroyedIds += pid
                    true
                }
            )
        )

        val cancelled = controller.cancel("task_42")

        assertTrue("cancel() should return true for active job", cancelled)
        assertTrue("Task should be marked cancelled", controller.isCancelled("task_42"))
        assertEquals(listOf("encorde_dl_task_42"), destroyedIds)
        assertTrue("Coroutine job should be cancelled", job.isCancelled)
        assertEquals(0, controller.activeCount())

        // Every artifact and working folder must be gone
        assertFalse("Partial audio file must be deleted", partAudio.exists())
        assertFalse(".ytdl metadata must be deleted", ytdlMeta.exists())
        assertFalse("Leftover .webp thumbnail must be deleted", thumbWebp.exists())
        assertFalse("Leftover .jpg thumbnail must be deleted", thumbJpg.exists())
        assertFalse("Temp fragment must be deleted", tempFrag.exists())
        assertFalse("Crop config file must be deleted", configFile.exists())
        assertFalse("Download dir must be removed", downloadDir.exists())
        assertFalse("Temp dir must be removed", tempDir.exists())
        assertFalse("Job root must be removed", jobRoot.exists())
    }

    // --- 5. Diagnostics format & privacy ---

    @Test
    fun formatDiagnosticError_includesVersionsAbiHostAndRedactsTokens() {
        val line = BuiltInDownloadEngine.formatDiagnosticError(
            url = "https://www.youtube.com/watch?v=abc123&token=SUPER_SECRET_TOKEN",
            detail = "step_b_failed cookie=SID=secret123 --cookies /tmp/cookies.txt"
        )
        assertTrue("Must include app version", line.contains("app=v"))
        assertTrue("Must include ytdlp version", line.contains("ytdlp="))
        assertTrue("Must include abi", line.contains("abi="))
        assertTrue("Must include host", line.contains("host=www.youtube.com"))
        assertFalse("Must never log full URL path/query", line.contains("watch?v=abc123"))
        assertFalse("Must never log token", line.contains("SUPER_SECRET_TOKEN"))
        assertFalse("Must never log cookie value", line.contains("secret123"))
        assertFalse("Must never log cookies path", line.contains("/tmp/cookies.txt"))
    }

    // --- 6. Shared import metadata path uses TrackMetadataParser cleanly ---

    @Test
    fun resolveSaveMetadata_usesTrackMetadataParserForCleanedTitleAndArtist() {
        val singleTitle = DownloadCaptureManager.resolveSaveMetadata(
            candidateTitle = "Baar (Official Lyric Visualiser)",
            fallbackName = "Baar.mp3",
            ext = "mp3",
            mimeType = "audio/mpeg"
        )
        assertNotNull(singleTitle)
        assertEquals("Baar", singleTitle.mediaTitle)
        assertEquals("Baar.mp3", singleTitle.fileName)

        val artistTitle = DownloadCaptureManager.resolveSaveMetadata(
            candidateTitle = "T-Series - Baar (Official Lyric Visualiser)",
            fallbackName = "Baar.mp3",
            ext = "mp3",
            mimeType = "audio/mpeg"
        )
        assertEquals("Baar", artistTitle.mediaTitle)
        assertEquals("T-Series", artistTitle.mediaArtist)
        assertTrue("Output file must end with .mp3", artistTitle.fileName.endsWith(".mp3"))
    }

    private fun assertOptionPair(cmd: List<String>, flag: String, expectedValue: String) {
        val matched = cmd.indices.any { i ->
            cmd[i] == flag && i + 1 < cmd.size && cmd[i + 1] == expectedValue
        }
        assertTrue(
            "Expected option pair [$flag, $expectedValue] in command: $cmd",
            matched
        )
    }
}
