package com.example.data.media

import androidx.compose.runtime.Immutable
import com.example.data.local.PlayEventEntity
import com.example.data.local.PlayEventHistoryRow
import com.example.data.model.AudioTrack
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Immutable
data class HistoryDayGroup<T>(
    val dayKey: String,
    val label: String,
    val events: List<T>
)

@Immutable
data class WeeklyHistorySummary(
    val playCount: Int = 0,
    val totalListenedMs: Long = 0L,
    val topTrack: AudioTrack? = null,
    val topSongTitle: String? = null,
    val topSongArtUri: String? = null,
    val topSongUri: String? = null,
    val topSongPlaysThisWeek: Int = 0
)

@Immutable
sealed interface HistoryPagingItem {
    @Immutable
    data class Header(
        val dayKey: String,
        val label: String
    ) : HistoryPagingItem

    @Immutable
    data class Event(
        val row: PlayEventHistoryRow,
        val dayKey: String,
        val timeLabel: String,
        val listenedLabel: String,
        val track: AudioTrack
    ) : HistoryPagingItem
}

object HistoryFormatter {

    fun dayKey(
        timestampMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = timestampMs }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun formatDayHeader(
        playedAtMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val today = startOfDayCalendar(nowMs, timeZone)
        val yesterday = Calendar.getInstance(timeZone).apply {
            timeInMillis = today.timeInMillis
            add(Calendar.DAY_OF_YEAR, -1)
        }
        val target = startOfDayCalendar(playedAtMs, timeZone)

        return when {
            isSameDay(target, today) -> "Today"
            isSameDay(target, yesterday) -> "Yesterday"
            target.get(Calendar.YEAR) == today.get(Calendar.YEAR) -> {
                SimpleDateFormat("EEE, MMM d", Locale.US).apply {
                    this.timeZone = timeZone
                }.format(Date(playedAtMs))
            }
            else -> {
                SimpleDateFormat("MMM d, yyyy", Locale.US).apply {
                    this.timeZone = timeZone
                }.format(Date(playedAtMs))
            }
        }
    }

    fun formatPlayTime(
        playedAtMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        return SimpleDateFormat("h:mm a", Locale.US).apply {
            this.timeZone = timeZone
        }.format(Date(playedAtMs))
    }

    fun formatListenedDuration(listenedMs: Long): String {
        val safeSec = (listenedMs.coerceAtLeast(0L) / 1000L)
        val hours = safeSec / 3600L
        val minutes = (safeSec % 3600L) / 60L
        val seconds = safeSec % 60L
        val formatted = if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
        return "Listened $formatted"
    }

    fun formatWeeklySummaryText(playCount: Int, totalListenedMs: Long): String {
        val totalMinutes = (totalListenedMs.coerceAtLeast(0L) / 60_000L)
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        val playsWord = if (playCount == 1) "play" else "plays"
        return "$playCount $playsWord · $hours h $minutes min listened"
    }

    fun formatRelativeLastPlayed(
        lastPlayedAtMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        if (lastPlayedAtMs <= 0L) return "Not played yet"
        val today = startOfDayCalendar(nowMs, timeZone)
        val yesterday = Calendar.getInstance(timeZone).apply {
            timeInMillis = today.timeInMillis
            add(Calendar.DAY_OF_YEAR, -1)
        }
        val target = startOfDayCalendar(lastPlayedAtMs, timeZone)
        val timeText = formatPlayTime(lastPlayedAtMs, timeZone)
        return when {
            isSameDay(target, today) -> "Last played today at $timeText"
            isSameDay(target, yesterday) -> "Last played yesterday at $timeText"
            target.get(Calendar.YEAR) == today.get(Calendar.YEAR) -> {
                val datePart = SimpleDateFormat("EEE, MMM d", Locale.US).apply {
                    this.timeZone = timeZone
                }.format(Date(lastPlayedAtMs))
                "Last played $datePart at $timeText"
            }
            else -> {
                val datePart = SimpleDateFormat("MMM d, yyyy", Locale.US).apply {
                    this.timeZone = timeZone
                }.format(Date(lastPlayedAtMs))
                "Last played $datePart at $timeText"
            }
        }
    }

    fun formatSongInfoPlaysSummary(
        playCount: Int,
        lastPlayedAtMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val safeCount = playCount.coerceAtLeast(0)
        return if (lastPlayedAtMs > 0L) {
            "Played ${safeCount}× · ${formatRelativeLastPlayed(lastPlayedAtMs, nowMs, timeZone)}"
        } else {
            "Played ${safeCount}× · Not played yet"
        }
    }

    fun <T> groupEventsByDay(
        events: List<T>,
        timestampProvider: (T) -> Long,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<HistoryDayGroup<T>> {
        if (events.isEmpty()) return emptyList()
        val sorted = events.sortedByDescending(timestampProvider)
        val groups = ArrayList<HistoryDayGroup<T>>()
        var currentKey: String? = null
        var currentLabel = ""
        var bucket = ArrayList<T>()

        sorted.forEach { item ->
            val ts = timestampProvider(item)
            val key = dayKey(ts, timeZone)
            if (key != currentKey) {
                val prevKey = currentKey
                if (prevKey != null && bucket.isNotEmpty()) {
                    groups.add(HistoryDayGroup(prevKey, currentLabel, bucket))
                }
                currentKey = key
                currentLabel = formatDayHeader(ts, nowMs, timeZone)
                bucket = ArrayList()
            }
            bucket.add(item)
        }
        val finalKey = currentKey
        if (finalKey != null && bucket.isNotEmpty()) {
            groups.add(HistoryDayGroup(finalKey, currentLabel, bucket))
        }
        return groups
    }

    fun computeWeeklySummary(
        events: List<PlayEventEntity>,
        visibleTracksByUri: Map<String, AudioTrack>,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): WeeklyHistorySummary {
        if (events.isEmpty()) return WeeklyHistorySummary()
        val canonicalTracksByUri = HashMap<String, AudioTrack>(visibleTracksByUri.size * 2)
        visibleTracksByUri.forEach { (uri, track) ->
            canonicalTracksByUri[com.example.data.model.canonicalTrackUri(uri)] = track
        }
        val weekStartMs = startOfDayCalendar(nowMs, timeZone).apply {
            add(Calendar.DAY_OF_YEAR, -6)
        }.timeInMillis
        val weekEvents = events.filter {
            it.playedAt >= weekStartMs &&
                canonicalTracksByUri.containsKey(com.example.data.model.canonicalTrackUri(it.songId))
        }
        if (weekEvents.isEmpty()) return WeeklyHistorySummary()

        val totalListenedMs = weekEvents.sumOf { it.listenedMs.coerceAtLeast(0L) }
        val groupedBySong = weekEvents.groupBy { com.example.data.model.canonicalTrackUri(it.songId) }
        val topEntry = groupedBySong.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, List<PlayEventEntity>>> { it.value.size }
                    .thenByDescending { it.value.maxOfOrNull { ev -> ev.playedAt } ?: 0L }
            )
            .firstOrNull { canonicalTracksByUri.containsKey(it.key) }

        val topTrack = topEntry?.key?.let { canonicalTracksByUri[it] }
        return WeeklyHistorySummary(
            playCount = weekEvents.size,
            totalListenedMs = totalListenedMs,
            topTrack = topTrack,
            topSongTitle = topTrack?.displayTitle,
            topSongArtUri = topTrack?.albumArtUri,
            topSongUri = topEntry?.key,
            topSongPlaysThisWeek = topEntry?.value?.size ?: 0
        )
    }

    fun isHistoryRowExcluded(
        row: PlayEventHistoryRow,
        hideMessagingAudio: Boolean = true,
        excludedFolders: Set<String> = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
    ): Boolean {
        if (row.mediaStoreId == null && row.displayTitle == null && row.rawTitle == null) {
            return true
        }
        val rawTitle = row.rawTitle?.takeIf { it.isNotBlank() }
            ?: row.displayTitle?.takeIf { it.isNotBlank() }
            ?: ""
        val displayName = rawTitle.ifBlank { row.songId.substringAfterLast('/') }
        return MessagingAudioFilter.isExcluded(
            candidate = AudioFilterCandidate(
                displayName = displayName,
                rawTitle = rawTitle,
                relativePath = row.relativePath.orEmpty(),
                folderName = row.folderName.orEmpty(),
                isMusic = true
            ),
            hideMessagingAudio = hideMessagingAudio,
            excludedFolders = excludedFolders
        )
    }

    fun PlayEventHistoryRow.toAudioTrack(
        fallbackTracksByUri: Map<String, AudioTrack> = emptyMap(),
        favoriteUris: Set<String> = emptySet()
    ): AudioTrack {
        val canonicalUri = com.example.data.model.canonicalTrackUri(songId)
        val canonicalFavs = if (favoriteUris.isEmpty()) {
            emptySet()
        } else {
            favoriteUris.mapTo(HashSet(favoriteUris.size)) { com.example.data.model.canonicalTrackUri(it) }
        }
        val matched = fallbackTracksByUri[canonicalUri]
            ?: fallbackTracksByUri[songId]
            ?: fallbackTracksByUri.entries.firstOrNull {
                com.example.data.model.canonicalTrackUri(it.key) == canonicalUri
            }?.value
        if (matched != null) {
            val resolvedFav = matched.isFavorite || canonicalUri in canonicalFavs
            return if (matched.contentUri != canonicalUri || matched.isFavorite != resolvedFav) {
                matched.copy(contentUri = canonicalUri, isFavorite = resolvedFav)
            } else {
                matched
            }
        }
        val resolvedTitle = displayTitle?.takeIf { it.isNotBlank() }
            ?: rawTitle?.takeIf { it.isNotBlank() }
            ?: canonicalUri.substringAfterLast('/')
        val resolvedArtist = displayArtist?.takeIf { it.isNotBlank() }
            ?: rawArtist?.takeIf { it.isNotBlank() }
            ?: "Unknown artist"
        return AudioTrack(
            id = mediaStoreId ?: -eventId,
            contentUri = canonicalUri,
            title = resolvedTitle,
            artist = resolvedArtist,
            album = album?.ifBlank { "Single" } ?: "Single",
            folderName = folderName?.ifBlank { "Device storage" } ?: "Device storage",
            mimeType = mimeType?.ifBlank { "audio/mpeg" } ?: "audio/mpeg",
            durationMs = durationMs ?: 0L,
            sizeBytes = sizeBytes ?: 0L,
            albumArtUri = albumArtUri,
            dateAddedSec = dateAddedSec ?: (playedAt / 1000L),
            isFavorite = canonicalUri in canonicalFavs,
            relativePath = relativePath.orEmpty(),
            displayTitle = resolvedTitle,
            displayArtist = resolvedArtist,
            useOriginalTitle = useOriginalTitle == true,
            swapTitleArtist = swapTitleArtist == true
        )
    }

    private fun startOfDayCalendar(
        timestampMs: Long,
        timeZone: TimeZone
    ): Calendar = Calendar.getInstance(timeZone).apply {
        timeInMillis = timestampMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
}
