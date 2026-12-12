package com.example.data.media

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.provider.MediaStore
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PlayEventHistoryRow
import com.example.data.local.PulseWaveDatabase
import com.example.data.local.SongEntity
import com.example.data.local.SortDirection
import com.example.data.local.SortField
import com.example.data.local.TabSortOrder
import com.example.data.model.AlbumGroup
import com.example.data.model.AudioTrack
import com.example.data.model.FolderGroup
import com.example.data.model.PlaylistWithTracks
import com.example.ui.HistoryFilterSnapshot
import com.example.ui.MainViewModel
import com.example.ui.combineHistoryPagingFlow
import com.example.ui.sortAlbums
import com.example.ui.sortFolders
import com.example.ui.sortPlaylists
import com.example.ui.sortTracks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuditFixesTest {

    private lateinit var app: Application
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DuplicateSongGrouper.clearFingerprintCacheForTests()
    }

    @After
    fun tearDown() {
        tempFiles.forEach { runCatching { it.delete() } }
        tempFiles.clear()
        DuplicateSongGrouper.clearFingerprintCacheForTests()
    }

    private fun track(
        id: Long,
        uri: String = "content://media/external/audio/media/$id",
        title: String = "Song $id",
        artist: String = "Artist $id",
        album: String = "Album $id",
        durationMs: Long = 210_000L,
        sizeBytes: Long = 8_000_000L,
        folderName: String = "Music",
        relativePath: String = "Music",
        dateAddedSec: Long = 1_700_000_000L,
        bitrateKbps: Int = 0
    ): AudioTrack = AudioTrack(
        id = id,
        contentUri = uri,
        title = title,
        artist = artist,
        album = album,
        folderName = folderName,
        mimeType = "audio/mpeg",
        durationMs = durationMs,
        sizeBytes = sizeBytes,
        albumArtUri = null,
        dateAddedSec = dateAddedSec,
        relativePath = relativePath,
        displayTitle = title,
        displayArtist = artist,
        bitrateKbps = bitrateKbps
    )

    private fun buildId3v2Tag(payloadText: String): ByteArray {
        val body = payloadText.toByteArray(Charsets.UTF_8)
        val size = body.size
        val header = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(),
            3, 0, 0,
            ((size ushr 21) and 0x7F).toByte(),
            ((size ushr 14) and 0x7F).toByte(),
            ((size ushr 7) and 0x7F).toByte(),
            (size and 0x7F).toByte()
        )
        return header + body
    }

    private fun buildFlacFileBytes(commentBlockText: String, audioPayload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(Charsets.US_ASCII))
        val comment = commentBlockText.toByteArray(Charsets.UTF_8)
        val len = comment.size
        // isLast = 1 (0x80) | type = 4 (VORBIS_COMMENT) -> 0x84
        out.write(0x84)
        out.write((len ushr 16) and 0xFF)
        out.write((len ushr 8) and 0xFF)
        out.write(len and 0xFF)
        out.write(comment)
        out.write(audioPayload)
        return out.toByteArray()
    }

    private fun buildMp4FileBytes(metaText: String, audioPayload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeBox(type: String, payload: ByteArray) {
            val size = 8 + payload.size
            val hdr = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(size).array()
            out.write(hdr)
            out.write(type.toByteArray(Charsets.US_ASCII))
            out.write(payload)
        }
        writeBox("ftyp", "M4A \u0000\u0000\u0000\u0000M4A isom".toByteArray(Charsets.US_ASCII))
        writeBox("moov", metaText.toByteArray(Charsets.UTF_8))
        writeBox("mdat", audioPayload)
        return out.toByteArray()
    }

    private fun writeTempAudioFile(name: String, bytes: ByteArray): File {
        val file = File(app.cacheDir, "${System.nanoTime()}_$name")
        file.writeBytes(bytes)
        tempFiles.add(file)
        return file
    }

    private fun waitUntil(timeoutMs: Long = 8_000L, predicate: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return true
            Thread.sleep(20L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        return predicate()
    }

    // =========================================================================
    // 1. DuplicateSongGrouper (#6)
    // =========================================================================

    @Test
    fun exactCopy_differentSongsWithEqualSizeAndLength_areNotGrouped() {
        val songA = track(
            id = 1001L,
            title = "Midnight Rain",
            artist = "Artist Alpha",
            sizeBytes = 7_654_321L,
            durationMs = 195_000L
        )
        val songB = track(
            id = 1002L,
            title = "Solar Flare",
            artist = "Artist Beta",
            sizeBytes = 7_654_321L,
            durationMs = 195_200L
        )

        // Without matching title or audio fingerprint, equal size + duration does NOT merge
        val assigned = DuplicateSongGrouper.assignGroupIds(listOf(songA, songB))
        assertNotEquals(assigned[0].groupId, assigned[1].groupId)

        val groups = DuplicateSongGrouper.groupTracks(listOf(songA, songB))
        assertEquals(2, groups.size)

        // With distinct audio fingerprints, still NOT merged
        val groupsDistinctFp = DuplicateSongGrouper.groupTracks(
            tracks = listOf(songA, songB),
            audioFingerprintProvider = { tr -> "fp_${tr.id}" }
        )
        assertEquals(2, groupsDistinctFp.size)
    }

    @Test
    fun likelyCopy_unknownOrBlankArtistSameTitleDifferentSizes_areNotGrouped_butExactSizeGroups() {
        val unknownA = track(
            id = 1101L,
            title = "Voice Memo",
            artist = "Unknown artist",
            sizeBytes = 2_000_000L,
            durationMs = 120_000L
        )
        val unknownB = track(
            id = 1102L,
            title = "Voice Memo",
            artist = "Unknown Artist",
            sizeBytes = 3_500_000L,
            durationMs = 120_100L
        )
        val blankA = track(
            id = 1103L,
            title = "Untitled Track",
            artist = "",
            sizeBytes = 4_100_000L,
            durationMs = 150_000L
        )
        val blankB = track(
            id = 1104L,
            title = "Untitled Track",
            artist = "   ",
            sizeBytes = 5_200_000L,
            durationMs = 150_200L
        )

        assertEquals(2, DuplicateSongGrouper.groupTracks(listOf(unknownA, unknownB)).size)
        assertEquals(2, DuplicateSongGrouper.groupTracks(listOf(blankA, blankB)).size)

        // Exact same sizeBytes + same title with Unknown artist DOES group
        val unknownExactCopy = unknownA.copy(
            id = 1105L,
            contentUri = "content://media/external/audio/media/1105",
            folderName = "Download",
            relativePath = "Download"
        )
        val groupedExact = DuplicateSongGrouper.groupTracks(listOf(unknownA, unknownExactCopy))
        assertEquals(1, groupedExact.size)
        assertEquals(2, groupedExact.single().copies.size)
    }

    @Test
    fun realCopies_sameAudioDifferentId3FlacMp4TagsOrFolders_groupAndShowExactlyOne() {
        val sharedAudio = ByteArray(70_000) { idx -> ((idx * 31 + 17) and 0xFF).toByte() }

        // MP3 with different ID3v2 tags (different tag lengths, titles, artists, folders)
        val mp3A = writeTempAudioFile("copy_a.mp3", buildId3v2Tag("TIT2=Track 01 Final") + sharedAudio)
        val mp3B = writeTempAudioFile(
            "copy_b.mp3",
            buildId3v2Tag("TIT2=Midnight City;TPE1=M83;APIC=very_long_cover_art_padding_1234567890") + sharedAudio
        )
        assertNotEquals(mp3A.length(), mp3B.length())

        val trackA = track(
            id = 1201L,
            uri = mp3A.toURI().toString(),
            title = "Track 01 Final",
            artist = "Unknown artist",
            sizeBytes = mp3A.length(),
            durationMs = 240_000L,
            folderName = "Download",
            relativePath = "Download",
            bitrateKbps = 320
        )
        val trackB = track(
            id = 1202L,
            uri = mp3B.toURI().toString(),
            title = "Midnight City",
            artist = "M83",
            sizeBytes = mp3B.length(),
            durationMs = 240_250L,
            folderName = "Music",
            relativePath = "Music/Encorde",
            bitrateKbps = 320
        )

        val mp3Groups = DuplicateSongGrouper.groupTracks(listOf(trackA, trackB))
        assertEquals(1, mp3Groups.size)
        assertEquals(trackB.contentUri, mp3Groups.single().primary.contentUri)
        assertEquals(2, mp3Groups.single().copies.size)

        // FLAC and MP4 tag-skipping produce identical fingerprints for same audio payload
        val flac1 = buildFlacFileBytes("TITLE=Song A", sharedAudio)
        val flac2 = buildFlacFileBytes("TITLE=Completely Different Tag With More Text", sharedAudio)
        val flacFp1 = DuplicateSongGrouper.computeAudioFingerprintFromStream(flac1.inputStream())
        val flacFp2 = DuplicateSongGrouper.computeAudioFingerprintFromStream(flac2.inputStream())
        assertNotNull(flacFp1)
        assertEquals(flacFp1, flacFp2)

        val mp41 = buildMp4FileBytes("short meta", sharedAudio)
        val mp42 = buildMp4FileBytes("much longer mp4 metadata block with artwork", sharedAudio)
        val mp4Fp1 = DuplicateSongGrouper.computeAudioFingerprintFromStream(mp41.inputStream())
        val mp4Fp2 = DuplicateSongGrouper.computeAudioFingerprintFromStream(mp42.inputStream())
        assertNotNull(mp4Fp1)
        assertEquals(mp4Fp1, mp4Fp2)
        assertEquals(flacFp1, mp4Fp1)
    }

    @Test
    fun noTransitiveChaining_onlyDirectMatchesWithPrimaryJoinGroup() {
        // Duration chain: A=200.0s matches B=200.8s (<=1.0s), B matches C=201.6s (<=1.0s),
        // but A does NOT match C (1.6s > 1.0s). Primary-anchored grouping keeps C separate.
        val trackA = track(
            id = 1301L,
            title = "Drift",
            artist = "The Band",
            durationMs = 200_000L,
            sizeBytes = 8_000_000L,
            folderName = "Music",
            relativePath = "Music",
            bitrateKbps = 320
        )
        val trackB = track(
            id = 1302L,
            title = "Drift",
            artist = "The Band",
            durationMs = 200_800L,
            sizeBytes = 5_000_000L,
            folderName = "Download",
            relativePath = "Download",
            bitrateKbps = 192
        )
        val trackC = track(
            id = 1303L,
            title = "Drift",
            artist = "The Band",
            durationMs = 201_600L,
            sizeBytes = 3_200_000L,
            folderName = "Other",
            relativePath = "Other",
            bitrateKbps = 128
        )

        val groups = DuplicateSongGrouper.groupTracks(listOf(trackA, trackB, trackC))
        assertEquals(2, groups.size)
        val groupWithA = groups.first { it.primary.contentUri == trackA.contentUri }
        val groupWithC = groups.first { it.primary.contentUri == trackC.contentUri }
        assertEquals(listOf(trackA.contentUri, trackB.contentUri), groupWithA.copies.map { it.contentUri })
        assertEquals(listOf(trackC.contentUri), groupWithC.copies.map { it.contentUri })

        // Cross-rule chain: A matches B by fingerprint, B matches C by title+artist, A does NOT match C
        val fpA = track(id = 1311L, title = "Alpha", artist = "Band", durationMs = 180_000L, bitrateKbps = 320)
        val fpB = track(id = 1312L, title = "Beta", artist = "Band", durationMs = 180_200L, bitrateKbps = 192)
        val fpC = track(id = 1313L, title = "Beta", artist = "Band", durationMs = 180_200L, bitrateKbps = 128)
        val fpGroups = DuplicateSongGrouper.groupTracks(
            tracks = listOf(fpA, fpB, fpC),
            audioFingerprintProvider = { tr ->
                when (tr.id) {
                    1311L, 1312L -> "shared_audio_fp"
                    else -> "different_audio_fp"
                }
            }
        )
        assertEquals(2, fpGroups.size)
        assertTrue(fpGroups.any { it.primary.id == 1311L && it.copies.map { c -> c.id } == listOf(1311L, 1312L) })
        assertTrue(fpGroups.any { it.primary.id == 1313L && it.copies.map { c -> c.id } == listOf(1313L) })
    }

    @Test
    fun singleExistingFile_isNeverHidden() {
        val realFile = writeTempAudioFile("solo.mp3", ByteArray(4096) { 0x55 })
        val soloTrack = track(
            id = 1401L,
            uri = realFile.toURI().toString(),
            title = "Only Copy",
            artist = "Solo Artist",
            sizeBytes = realFile.length(),
            durationMs = 185_000L
        )
        val missingSibling = track(
            id = 1402L,
            uri = "file:///nonexistent/deleted_sibling.mp3",
            title = "Only Copy",
            artist = "Solo Artist",
            sizeBytes = realFile.length(),
            durationMs = 185_000L,
            bitrateKbps = 320
        )
        val trashedSibling = track(
            id = 1403L,
            uri = "content://media/external/audio/media/1403",
            title = "Only Copy",
            artist = "Solo Artist",
            sizeBytes = realFile.length(),
            durationMs = 185_000L,
            bitrateKbps = 320
        )

        val groups = DuplicateSongGrouper.groupTracks(
            tracks = listOf(soloTrack, missingSibling, trashedSibling),
            trashedUris = setOf("content://media/external_primary/audio/media/1403")
        )
        assertEquals(1, groups.size)
        assertEquals(soloTrack.contentUri, groups.single().primary.contentUri)
        assertEquals(1, groups.single().copies.size)
    }

    // =========================================================================
    // 2. History Paging (#10)
    // =========================================================================

    @Test
    fun historyPagingFlow_showsLoadingBeforeLibraryLoaded_andUpdatesImmediatelyWhenSongHiddenOrFolderExcluded() = runBlocking(Dispatchers.Default) {
        withTimeout(5_000L) {
            val trackKeep = track(id = 2001L, title = "Keep Me", artist = "Artist", folderName = "Music")
            val trackHide = track(id = 2002L, title = "Hide Me", artist = "Artist", folderName = "Music")
            val trackFolder = track(id = 2003L, title = "Folder Song", artist = "Artist", folderName = "Podcasts")

            val now = 1_750_000_000_000L
            fun historyRow(eventId: Long, tr: AudioTrack, playedAt: Long, source: String) = PlayEventHistoryRow(
                eventId = eventId,
                songId = tr.contentUri,
                playedAt = playedAt,
                listenedMs = 60_000L,
                source = source,
                mediaStoreId = tr.id,
                displayTitle = tr.title,
                rawTitle = tr.title,
                displayArtist = tr.artist,
                rawArtist = tr.artist,
                album = tr.album,
                folderName = tr.folderName,
                mimeType = tr.mimeType,
                durationMs = tr.durationMs,
                sizeBytes = tr.sizeBytes,
                albumArtUri = null,
                dateAddedSec = tr.dateAddedSec,
                relativePath = tr.relativePath,
                playCount = 1,
                lastPlayedAt = playedAt
            )
            val rows = listOf(
                historyRow(1L, trackKeep, now, "Songs"),
                historyRow(2L, trackHide, now - 1_000L, "Songs"),
                historyRow(3L, trackFolder, now - 2_000L, "Folders")
            )

            // Single unchanging PagingData emission (simulating ZERO database writes!)
            val rawPagingFlow = MutableStateFlow(PagingData.from(rows))
            val filterFlow = MutableStateFlow(
                HistoryFilterSnapshot(
                    hasLoadedOnce = false,
                    allCopiesByUri = emptyMap(),
                    hideMessagingAudio = true,
                    excludedFolders = emptySet()
                )
            )

            val combined = combineHistoryPagingFlow(
                cachedRawPagingFlow = rawPagingFlow,
                filterStateFlow = filterFlow,
                nowMsProvider = { now }
            )

            val presenter = object : PagingDataPresenter<HistoryPagingItem>(
                mainContext = Dispatchers.Default
            ) {
                override suspend fun presentPagingDataEvent(event: PagingDataEvent<HistoryPagingItem>) = Unit
            }

            // 1. Before library hasLoadedOnce: shows Loading state and ZERO unverified rows
            presenter.collectFrom(combined.first())
            assertTrue(presenter.snapshot().items.isEmpty())
            assertTrue(presenter.loadStateFlow.value?.refresh is LoadState.Loading)

            // 2. Once library loads: all 3 tracks appear
            filterFlow.value = HistoryFilterSnapshot(
                hasLoadedOnce = true,
                allCopiesByUri = mapOf(
                    trackKeep.contentUri to trackKeep,
                    trackHide.contentUri to trackHide,
                    trackFolder.contentUri to trackFolder
                ),
                hideMessagingAudio = true,
                excludedFolders = emptySet()
            )
            presenter.collectFrom(combined.first())
            val loadedEvents = presenter.snapshot().items.filterIsInstance<HistoryPagingItem.Event>()
            assertEquals(
                listOf(trackKeep.contentUri, trackHide.contentUri, trackFolder.contentUri),
                loadedEvents.map { it.row.songId }
            )

            // 3. Hide trackHide & exclude "Podcasts" folder with NO DB write: both vanish immediately
            filterFlow.value = HistoryFilterSnapshot(
                hasLoadedOnce = true,
                allCopiesByUri = mapOf(trackKeep.contentUri to trackKeep),
                hideMessagingAudio = true,
                excludedFolders = setOf("Podcasts")
            )
            presenter.collectFrom(combined.first())
            val afterFilterEvents = presenter.snapshot().items.filterIsInstance<HistoryPagingItem.Event>()
            assertEquals(listOf(trackKeep.contentUri), afterFilterEvents.map { it.row.songId })
        }
    }

    // =========================================================================
    // 3. Most Played follows Hide duplicates (#11)
    // =========================================================================

    @Test
    fun mostPlayed_followsHideDuplicatesSetting() {
        val copyHigh = track(
            id = 3001L,
            title = "Time",
            artist = "Hans Zimmer",
            durationMs = 275_000L,
            sizeBytes = 11_000_000L,
            folderName = "Music",
            relativePath = "Music",
            bitrateKbps = 320
        )
        val copyLow = track(
            id = 3002L,
            title = "Time",
            artist = "Hans Zimmer",
            durationMs = 275_200L,
            sizeBytes = 5_500_000L,
            folderName = "Download",
            relativePath = "Download",
            bitrateKbps = 128
        )
        val otherTrack = track(
            id = 3003L,
            title = "Cornfield Chase",
            artist = "Hans Zimmer",
            durationMs = 126_000L,
            sizeBytes = 5_000_000L
        )

        val playCounts = mapOf(
            copyHigh.contentUri to 4,
            copyLow.contentUri to 3,
            otherTrack.contentUri to 5
        )
        val lastPlayed = mapOf(
            copyHigh.contentUri to 10_000L,
            copyLow.contentUri to 20_000L,
            otherTrack.contentUri to 15_000L
        )

        val groups = DuplicateSongGrouper.groupTracks(
            tracks = listOf(copyHigh, copyLow, otherTrack),
            playCountByUri = playCounts,
            lastPlayedAtByUri = lastPlayed
        )
        assertEquals(2, groups.size)

        // Hide duplicates ON: deduplicated, "Time" group total = 4 + 3 = 7 > "Cornfield Chase" (5)
        val deduped = DuplicateSongGrouper.computeMostPlayed(
            duplicateGroups = groups,
            showDuplicatesOnce = true,
            playCountByUri = playCounts,
            lastPlayedAtByUri = lastPlayed
        )
        assertEquals(listOf(copyHigh.contentUri, otherTrack.contentUri), deduped.map { it.track.contentUri })
        assertEquals(listOf(7, 5), deduped.map { it.playCount })

        // Hide duplicates OFF: NOT deduplicated — each played copy appears individually with its own count
        val expanded = DuplicateSongGrouper.computeMostPlayed(
            duplicateGroups = groups,
            showDuplicatesOnce = false,
            playCountByUri = playCounts,
            lastPlayedAtByUri = lastPlayed
        )
        assertEquals(
            listOf(otherTrack.contentUri, copyHigh.contentUri, copyLow.contentUri),
            expanded.map { it.track.contentUri }
        )
        assertEquals(listOf(5, 4, 3), expanded.map { it.playCount })
    }

    // =========================================================================
    // 4. Cold-start trashed IDs loaded before first list for 250+ libraries (#12)
    // =========================================================================

    @Test
    fun coldStart_loadsTrashedIdsBeforeFirstLibraryList_evenForLargeLibrary() {
        // Grant READ_MEDIA_AUDIO so cold start runs with permission granted
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)

        // Seed 260 cached songs in Room (>= LARGE_LIBRARY_THRESHOLD = 250) with isTrashed = false,
        // where song #42 was trashed externally in MediaStore while the app was closed.
        val db = PulseWaveDatabase.getInstance(app)
        val dao = db.musicDao()
        val trashedId = 42L
        val trashedUri = "content://media/external/audio/media/$trashedId"
        val seededSongs = (1..260).map { idx ->
            SongEntity(
                contentUri = "content://media/external/audio/media/$idx",
                mediaStoreId = idx.toLong(),
                rawTitle = "Cached Song $idx",
                rawArtist = "Artist",
                displayTitle = "Cached Song $idx",
                displayArtist = "Artist",
                album = "Album",
                folderName = "Music",
                mimeType = "audio/mpeg",
                durationMs = 180_000L + (idx * 1_000L),
                sizeBytes = 5_000_000L + idx,
                albumArtUri = null,
                dateAddedSec = 1_700_000_000L + idx,
                relativePath = "Music",
                isTrashed = false
            )
        }
        runBlocking { dao.upsertSongs(seededSongs) }

        val trashQueryGate = CountDownLatch(1)
        val trashQueryStarted = CountDownLatch(1)

        val provider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?
            ): Cursor? = query(uri, projection, null, null)

            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                queryArgs: Bundle?,
                cancellationSignal: CancellationSignal?
            ): Cursor? {
                val matchTrashed = queryArgs?.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED, -1) ?: -1
                if (matchTrashed == MediaStore.MATCH_ONLY) {
                    trashQueryStarted.countDown()
                    trashQueryGate.await(5, TimeUnit.SECONDS)
                    val cursor = MatrixCursor(
                        arrayOf(
                            MediaStore.Audio.Media._ID,
                            MediaStore.Audio.Media.TITLE,
                            MediaStore.Audio.Media.ARTIST,
                            MediaStore.Audio.Media.DISPLAY_NAME,
                            MediaStore.Audio.Media.DURATION,
                            MediaStore.Audio.Media.DATE_EXPIRES,
                            MediaStore.Audio.Media.RELATIVE_PATH,
                            MediaStore.Audio.Media.VOLUME_NAME
                        )
                    )
                    cursor.addRow(
                        arrayOf<Any?>(
                            trashedId,
                            "Cached Song 42",
                            "Artist",
                            "Cached Song 42.mp3",
                            222_000L,
                            1_900_000_000L,
                            "Music/",
                            MediaStore.VOLUME_EXTERNAL_PRIMARY
                        )
                    )
                    return cursor
                }
                return MatrixCursor(projection ?: emptyArray())
            }

            override fun getType(uri: Uri): String = "audio/mpeg"
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
        }
        provider.attachInfo(app, ProviderInfo().apply { authority = "media" })
        ShadowContentResolver.registerProviderInternal("media", provider)

        val store = ViewModelStore()
        val collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val observedEmissions = CopyOnWriteArrayList<List<String>>()
        val vm = ViewModelProvider(
            store,
            ViewModelProvider.AndroidViewModelFactory.getInstance(app)
        )[MainViewModel::class.java]

        collectorScope.launch {
            vm.libraryState.collect { state ->
                if (state.allTracks.isNotEmpty()) {
                    observedEmissions.add(state.allTracks.map { it.contentUri })
                }
            }
        }

        try {
            // Confirm startup trash query runs immediately BEFORE firstFrameRendered or any full scan
            assertTrue(
                "Startup trash query did not start on cold start",
                waitUntil(5_000L) { trashQueryStarted.count == 0L }
            )
            // Pump main looper while trash query is still gated — libraryState MUST stay empty
            repeat(5) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(25L)
            }
            assertTrue(
                "Library emitted cached songs before startup trash query completed",
                observedEmissions.isEmpty()
            )

            // Release the trash query and wait for the first populated library emission
            trashQueryGate.countDown()
            assertTrue(
                "Library did not emit after startup trash query completed",
                waitUntil(8_000L) { vm.libraryState.value.allTracks.isNotEmpty() }
            )

            val readyState = vm.libraryState.value
            // Song #42 was NEVER present in any emission, and 259 active songs are shown immediately
            assertEquals(259, readyState.allTracks.size)
            assertFalse(readyState.allTracks.any { it.contentUri == trashedUri })
            assertTrue(observedEmissions.all { uris -> trashedUri !in uris })
            assertTrue(vm.trashedSongs.value.any { it.contentUri == trashedUri })
        } finally {
            trashQueryGate.countDown()
            collectorScope.cancel()
            store.clear()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            runBlocking { dao.deleteTracksCompletely(seededSongs.map { it.contentUri }) }
        }
    }

    // =========================================================================
    // 5. SD-card trashed items (#15)
    // =========================================================================

    @Test
    fun queryTrashedSongs_queriesVolumeExternalAndIncludesSdCardWithCanonicalUri() {
        val queriedUris = mutableListOf<Uri>()
        val sdVolume = "1234-abcd"

        val provider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?
            ): Cursor? = query(uri, projection, null, null)

            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                queryArgs: Bundle?,
                cancellationSignal: CancellationSignal?
            ): Cursor? {
                queriedUris.add(uri)
                val matchTrashed = queryArgs?.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED, -1) ?: -1
                if (matchTrashed != MediaStore.MATCH_ONLY) return MatrixCursor(projection ?: emptyArray())

                val cursor = MatrixCursor(
                    arrayOf(
                        MediaStore.Audio.Media._ID,
                        MediaStore.Audio.Media.TITLE,
                        MediaStore.Audio.Media.ARTIST,
                        MediaStore.Audio.Media.DISPLAY_NAME,
                        MediaStore.Audio.Media.DURATION,
                        MediaStore.Audio.Media.DATE_EXPIRES,
                        MediaStore.Audio.Media.RELATIVE_PATH,
                        MediaStore.Audio.Media.VOLUME_NAME
                    )
                )
                if (uri == MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)) {
                    cursor.addRow(
                        arrayOf<Any?>(
                            501L,
                            "Internal Trashed",
                            "Artist A",
                            "internal.mp3",
                            200_000L,
                            1_900_000_100L,
                            "Music/",
                            MediaStore.VOLUME_EXTERNAL_PRIMARY
                        )
                    )
                    cursor.addRow(
                        arrayOf<Any?>(
                            502L,
                            "SD Card Trashed",
                            "Artist B",
                            "sdcard.mp3",
                            215_000L,
                            1_900_000_200L,
                            "Music/SD/",
                            sdVolume
                        )
                    )
                }
                return cursor
            }

            override fun getType(uri: Uri): String = "audio/mpeg"
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
        }
        provider.attachInfo(app, ProviderInfo().apply { authority = "media" })
        ShadowContentResolver.registerProviderInternal("media", provider)

        val trashed = AndroidDeviceDeleteGateway.queryTrashedSongsOrNull(app)
        assertNotNull(trashed)
        assertTrue(queriedUris.contains(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)))
        assertEquals(2, trashed!!.size)

        val internalRow = trashed.first { it.id == 501L }
        val sdRow = trashed.first { it.id == 502L }
        assertEquals("content://media/external/audio/media/501", internalRow.contentUri)
        assertEquals("content://media/$sdVolume/audio/media/502", sdRow.contentUri)
        assertEquals("SD Card Trashed", sdRow.title)
    }

    // =========================================================================
    // 6. Sorting DESC tie-breakers (#16)
    // =========================================================================

    @Test
    fun sortingDesc_reversesPrimaryFieldOnly_andKeepsTitleTieBreakerAtoZ() {
        val tZ = track(id = 1L, title = "Zebra", artist = "Same Artist", album = "Same Album", dateAddedSec = 5000L, durationMs = 200_000L)
        val tA = track(id = 2L, title = "Alpha", artist = "Same Artist", album = "Same Album", dateAddedSec = 5000L, durationMs = 200_000L)
        val tM = track(id = 3L, title = "Mango", artist = "Same Artist", album = "Same Album", dateAddedSec = 5000L, durationMs = 200_000L)
        val tOld = track(id = 4L, title = "Aardvark", artist = "Earlier Artist", album = "Earlier Album", dateAddedSec = 1000L, durationMs = 100_000L)

        // Tracks DATE_ADDED DESC: newest first (5000 before 1000), ties sorted A -> Z!
        val byDateDesc = sortTracks(listOf(tZ, tOld, tM, tA), TabSortOrder(SortField.DATE_ADDED, SortDirection.DESC))
        assertEquals(listOf("Alpha", "Mango", "Zebra", "Aardvark"), byDateDesc.map { it.title })

        // Tracks DURATION DESC: longest first, ties sorted A -> Z!
        val byDurDesc = sortTracks(listOf(tZ, tOld, tM, tA), TabSortOrder(SortField.DURATION, SortDirection.DESC))
        assertEquals(listOf("Alpha", "Mango", "Zebra", "Aardvark"), byDurDesc.map { it.title })

        // Tracks ARTIST DESC: artist Z -> A, ties sorted title A -> Z!
        val byArtistDesc = sortTracks(listOf(tZ, tOld, tM, tA), TabSortOrder(SortField.ARTIST, SortDirection.DESC))
        assertEquals(listOf("Alpha", "Mango", "Zebra", "Aardvark"), byArtistDesc.map { it.title })

        // Playlists DATE_ADDED DESC: newest createdAt first, ties sorted name A -> Z!
        val playlists = listOf(
            PlaylistWithTracks(1L, "Zulu List", 5000L, listOf(tA)),
            PlaylistWithTracks(2L, "Older List", 1000L, listOf(tA)),
            PlaylistWithTracks(3L, "Alpha List", 5000L, listOf(tA))
        )
        val sortedPl = sortPlaylists(playlists, TabSortOrder(SortField.DATE_ADDED, SortDirection.DESC))
        assertEquals(listOf("Alpha List", "Zulu List", "Older List"), sortedPl.map { it.name })

        // Albums DATE_ADDED DESC: newest first, ties sorted album name A -> Z!
        val albums = listOf(
            AlbumGroup("Zulu Album", "Artist", null, listOf(tA)),
            AlbumGroup("Old Album", "Artist", null, listOf(tOld)),
            AlbumGroup("Alpha Album", "Artist", null, listOf(tA))
        )
        val sortedAlb = sortAlbums(albums, TabSortOrder(SortField.DATE_ADDED, SortDirection.DESC))
        assertEquals(listOf("Alpha Album", "Zulu Album", "Old Album"), sortedAlb.map { it.name })

        // Folders DATE_ADDED DESC: newest first, ties sorted folder name A -> Z!
        val folders = listOf(
            FolderGroup("Zulu Folder", listOf(tA)),
            FolderGroup("Old Folder", listOf(tOld)),
            FolderGroup("Alpha Folder", listOf(tA))
        )
        val sortedFol = sortFolders(folders, TabSortOrder(SortField.DATE_ADDED, SortDirection.DESC))
        assertEquals(listOf("Alpha Folder", "Zulu Folder", "Old Folder"), sortedFol.map { it.folderName })
    }
}
