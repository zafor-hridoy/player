package com.example.data.media

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.HiddenTrackEntity
import com.example.data.local.MusicDao
import com.example.data.local.PlayEventEntity
import com.example.data.local.PulseWaveDatabase
import com.example.data.local.SongEntity
import com.example.data.model.AudioTrack
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HistoryGroupingTest {

    private lateinit var db: PulseWaveDatabase
    private lateinit var dao: MusicDao

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PulseWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.musicDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun utcMillis(year: Int, monthZeroBased: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(utc).apply {
            set(year, monthZeroBased, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun makeTrack(uri: String, title: String) = AudioTrack(
        id = uri.hashCode().toLong(),
        contentUri = uri,
        title = title,
        artist = "Artist",
        album = "Album",
        folderName = "Music",
        mimeType = "audio/mpeg",
        durationMs = 210_000L,
        sizeBytes = 3_000_000L,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L,
        relativePath = "Music/",
        displayTitle = title,
        displayArtist = "Artist"
    )

    private fun songEntity(uri: String, title: String) = SongEntity(
        contentUri = uri,
        mediaStoreId = uri.hashCode().toLong(),
        rawTitle = title,
        rawArtist = "Artist",
        displayTitle = title,
        displayArtist = "Artist",
        album = "Album",
        folderName = "Music",
        mimeType = "audio/mpeg",
        durationMs = 210_000L,
        sizeBytes = 3_000_000L,
        albumArtUri = null,
        dateAddedSec = 1_700_000_000L,
        relativePath = "Music/"
    )

    @Test
    fun `groupEventsByDay groups into Today Yesterday current year and previous year newest first`() {
        val nowMs = utcMillis(2026, Calendar.DECEMBER, 8, 20, 0)

        val todayLate = PlayEventEntity(id = 1, songId = "u1", playedAt = utcMillis(2026, Calendar.DECEMBER, 8, 18, 11), listenedMs = 161_000L, source = "Songs")
        val todayEarly = PlayEventEntity(id = 2, songId = "u2", playedAt = utcMillis(2026, Calendar.DECEMBER, 8, 9, 15), listenedMs = 120_000L, source = "Songs")
        val yesterday = PlayEventEntity(id = 3, songId = "u3", playedAt = utcMillis(2026, Calendar.DECEMBER, 7, 14, 0), listenedMs = 90_000L, source = "Songs")
        val sameYearOlder = PlayEventEntity(id = 4, songId = "u4", playedAt = utcMillis(2026, Calendar.DECEMBER, 5, 11, 30), listenedMs = 180_000L, source = "Songs")
        val lastYear = PlayEventEntity(id = 5, songId = "u5", playedAt = utcMillis(2025, Calendar.DECEMBER, 7, 16, 45), listenedMs = 200_000L, source = "Songs")

        val groups = HistoryFormatter.groupEventsByDay(
            events = listOf(lastYear, todayEarly, sameYearOlder, yesterday, todayLate),
            timestampProvider = { it.playedAt },
            nowMs = nowMs,
            timeZone = utc
        )

        assertEquals(4, groups.size)
        assertEquals("Today", groups[0].label)
        assertEquals(listOf(todayLate, todayEarly), groups[0].events)

        assertEquals("Yesterday", groups[1].label)
        assertEquals(listOf(yesterday), groups[1].events)

        assertEquals("Sat, Dec 5", groups[2].label)
        assertEquals(listOf(sameYearOlder), groups[2].events)

        assertEquals("Dec 7, 2025", groups[3].label)
        assertEquals(listOf(lastYear), groups[3].events)
    }

    @Test
    fun `formatting helpers match listening history and song info display strings`() {
        val nowMs = utcMillis(2026, Calendar.DECEMBER, 8, 20, 0)
        val sixElevenPm = utcMillis(2026, Calendar.DECEMBER, 8, 18, 11)

        assertEquals("6:11 PM", HistoryFormatter.formatPlayTime(sixElevenPm, utc))
        assertEquals("Listened 2:41", HistoryFormatter.formatListenedDuration(161_000L))
        assertEquals("3 plays · 1 h 5 min listened", HistoryFormatter.formatWeeklySummaryText(3, 65 * 60_000L))
        assertEquals("1 play · 0 h 0 min listened", HistoryFormatter.formatWeeklySummaryText(1, 0L))
        assertEquals(
            "Played 4× · Last played today at 6:11 PM",
            HistoryFormatter.formatSongInfoPlaysSummary(4, sixElevenPm, nowMs, utc)
        )
    }

    @Test
    fun `computeWeeklySummary counts last 7 days and picks most played song`() {
        val nowMs = utcMillis(2026, Calendar.DECEMBER, 8, 20, 0)
        val tracks = mapOf(
            "u1" to makeTrack("u1", "Top Song"),
            "u2" to makeTrack("u2", "Other Song")
        )
        val events = listOf(
            PlayEventEntity(id = 1, songId = "u1", playedAt = utcMillis(2026, Calendar.DECEMBER, 8, 18, 0), listenedMs = 3_600_000L, source = "Songs"),
            PlayEventEntity(id = 2, songId = "u1", playedAt = utcMillis(2026, Calendar.DECEMBER, 6, 12, 0), listenedMs = 300_000L, source = "Songs"),
            PlayEventEntity(id = 3, songId = "u2", playedAt = utcMillis(2026, Calendar.DECEMBER, 7, 10, 0), listenedMs = 120_000L, source = "Songs"),
            // Outside 7-day window -> ignored in weekly summary
            PlayEventEntity(id = 4, songId = "u2", playedAt = utcMillis(2026, Calendar.NOVEMBER, 20, 10, 0), listenedMs = 999_000L, source = "Songs")
        )

        val summary = HistoryFormatter.computeWeeklySummary(events, tracks, nowMs, utc)
        assertEquals(3, summary.playCount)
        assertEquals(4_020_000L, summary.totalListenedMs)
        assertEquals("Top Song", summary.topSongTitle)
        assertEquals(2, summary.topSongPlaysThisWeek)
    }

    @Test
    fun `clearListeningHistory deletes all play_events and resets song playCount and lastPlayedAt`() = runTest {
        val u1 = "content://media/external/audio/media/901"
        val u2 = "content://media/external/audio/media/902"
        dao.upsertSongsPreservingStats(listOf(songEntity(u1, "Song One"), songEntity(u2, "Hidden Song")))
        dao.recordPlay(u1, playedAtMs = 1_765_000_000_000L, listenedMs = 161_000L, source = "Songs")
        dao.recordPlay(u1, playedAtMs = 1_765_000_100_000L, listenedMs = 180_000L, source = "Songs")
        dao.recordPlay(u2, playedAtMs = 1_765_000_200_000L, listenedMs = 95_000L, source = "Songs")
        dao.insertHiddenTracks(
            listOf(
                HiddenTrackEntity(
                    trackUri = u2,
                    title = "Hidden Song",
                    artist = "Artist",
                    album = "Album",
                    hiddenAt = 1_765_000_300_000L
                )
            )
        )

        val loaded = dao.pagingSourceHistory().load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 20, placeholdersEnabled = false)
        ) as PagingSource.LoadResult.Page
        // Hidden song u2 excluded from Paging 3 history source
        assertEquals(2, loaded.data.size)
        assertEquals(listOf(u1, u1), loaded.data.map { it.songId })

        val songsBefore = dao.observeSongs().first()
        assertEquals(2, songsBefore.first { it.contentUri == u1 }.playCount)
        assertTrue(songsBefore.first { it.contentUri == u1 }.lastPlayedAt > 0L)

        dao.clearListeningHistory()

        assertTrue(dao.observeVisiblePlayEvents().first().isEmpty())
        assertTrue(dao.getPlayEventsForSongSync(u1).isEmpty())
        assertTrue(dao.getPlayEventsForSongSync(u2).isEmpty())

        val songsAfter = dao.observeSongs().first()
        songsAfter.forEach { song ->
            assertEquals(0, song.playCount)
            assertEquals(0L, song.lastPlayedAt)
        }
    }

    @Test
    fun `history query excludes play_events whose song was removed from songs or filtered out by messaging filter`() = runTest {
        val keptUri = "content://media/external/audio/media/910"
        val removedUri = "content://media/external/audio/media/911"
        val orphanUri = "content://media/external/audio/media/912"
        val whatsappUri = "content://media/external/audio/media/913"

        val whatsappSong = songEntity(whatsappUri, "AUD-20261204-WA0005.opus").copy(
            rawTitle = "AUD-20261204-WA0005.opus",
            displayTitle = "AUD-20261204-WA0005",
            folderName = "WhatsApp Audio",
            relativePath = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio/"
        )

        dao.upsertSongsPreservingStats(
            listOf(
                songEntity(keptUri, "Kept Song"),
                songEntity(removedUri, "Removed Song"),
                whatsappSong
            )
        )

        dao.recordPlay(keptUri, playedAtMs = 1_765_000_000_000L, listenedMs = 150_000L, source = "Songs")
        dao.recordPlay(removedUri, playedAtMs = 1_765_000_100_000L, listenedMs = 140_000L, source = "Songs")
        // Orphan event whose song was never in songs
        dao.recordPlay(orphanUri, playedAtMs = 1_765_000_150_000L, listenedMs = 130_000L, source = "Songs")
        dao.recordPlay(whatsappUri, playedAtMs = 1_765_000_200_000L, listenedMs = 45_000L, source = "Folders")

        // Remove `removedUri` from the songs table (simulating a song no longer in the library)
        dao.deleteSongsByUris(listOf(removedUri))

        val loadedBeforeFilterPurge = dao.pagingSourceHistory().load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 20, placeholdersEnabled = false)
        ) as PagingSource.LoadResult.Page

        // Neither removedUri nor orphanUri is returned by INNER JOIN songs
        val returnedSongIds = loadedBeforeFilterPurge.data.map { it.songId }
        assertEquals(listOf(whatsappUri, keptUri), returnedSongIds)

        // Filtering via HistoryFormatter.isHistoryRowExcluded excludes the WhatsApp audio row
        val visibleAfterMessagingFilter = loadedBeforeFilterPurge.data.filterNot { row ->
            HistoryFormatter.isHistoryRowExcluded(
                row = row,
                hideMessagingAudio = true,
                excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
            )
        }
        assertEquals(listOf(keptUri), visibleAfterMessagingFilter.map { it.songId })

        // And when excludedUris are purged from songs on scan, pagingSourceHistory and observeVisiblePlayEvents only return keptUri
        dao.deleteSongsByUris(listOf(whatsappUri))
        val loadedAfterPurge = dao.pagingSourceHistory().load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 20, placeholdersEnabled = false)
        ) as PagingSource.LoadResult.Page
        assertEquals(listOf(keptUri), loadedAfterPurge.data.map { it.songId })
        assertEquals(listOf(keptUri), dao.observeVisiblePlayEvents().first().map { it.songId })
    }
}
