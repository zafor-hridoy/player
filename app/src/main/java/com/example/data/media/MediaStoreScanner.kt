package com.example.data.media

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import com.example.data.local.ImportedTrackEntity
import com.example.data.local.SongEntity
import com.example.data.model.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class ScanResult(
    val tracks: List<AudioTrack>,
    val songEntities: List<SongEntity> = emptyList(),
    val allFolders: Set<String>,
    val excludedUris: Set<String> = emptySet()
)

@Stable
class MediaStoreScanner(context: Context) {

    private val appContext: Context = context.applicationContext ?: context

    private data class RawMediaRow(
        val id: Long,
        val contentUri: String,
        val rawTitle: String,
        val rawArtist: String,
        val album: String,
        val folderName: String,
        val mimeType: String,
        val durationMs: Long,
        val sizeBytes: Long,
        val albumArtUri: String?,
        val dateAddedSec: Long,
        val relativePath: String
    )

    suspend fun scanDeviceAudio(
        excludedFolders: Set<String> = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET,
        hideMessagingAudio: Boolean = true,
        onProgressCount: ((Int) -> Unit)? = null
    ): ScanResult = withContext(Dispatchers.IO) {
        val rawRows = mutableListOf<RawMediaRow>()
        val allFolders = linkedSetOf<String>()
        val excludedUris = linkedSetOf<String>()

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.IS_MUSIC,
            MediaStore.Audio.Media.IS_NOTIFICATION,
            MediaStore.Audio.Media.IS_ALARM,
            MediaStore.Audio.Media.IS_RINGTONE
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(MediaStore.Audio.Media.IS_RECORDING)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
                add(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.Audio.Media.DATA)
            }
        }.toTypedArray()

        val selection = MessagingAudioFilter.buildMediaStoreSelection(
            hideMessagingAudio = hideMessagingAudio,
            sdkInt = Build.VERSION.SDK_INT
        )
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        runCatching {
            appContext.contentResolver.query(
                collection,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val displayCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val isMusicCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_MUSIC)
                val isNotificationCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_NOTIFICATION)
                val isAlarmCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_ALARM)
                val isRingtoneCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_RINGTONE)
                val isRecordingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.IS_RECORDING)
                } else -1

                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else -1
                val bucketCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
                } else -1
                @Suppress("DEPRECATION")
                val dataCol = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                } else -1

                val albumArtBase = Uri.parse("content://media/external/audio/albumart")

                while (cursor.moveToNext()) {
                    runCatching {
                        val id = cursor.getLong(idCol)
                        val sizeBytes = cursor.getLong(sizeCol)
                        val durationMs = cursor.getLong(durationCol).coerceAtLeast(0L)
                        val mime = cursor.getString(mimeCol) ?: "audio/mpeg"
                        val displayName = cursor.getString(displayCol) ?: ""

                        if (sizeBytes <= 0L) return@runCatching
                        if (hideMessagingAudio && durationMs in 1L..2999L && !displayName.endsWith(".mp3", ignoreCase = true)) {
                            return@runCatching
                        }

                    val rawTitle = cursor.getString(titleCol).orEmpty().trim().ifEmpty {
                        displayName.ifEmpty { "Unknown track" }
                    }
                    val artistRaw = cursor.getString(artistCol).orEmpty().trim().let {
                        if (it.equals("<unknown>", ignoreCase = true)) "" else it
                    }
                    val albumRaw = cursor.getString(albumCol).orEmpty().trim()
                    val album = if (albumRaw.isEmpty() || albumRaw.equals("<unknown>", ignoreCase = true)) {
                        "Single / Unknown"
                    } else {
                        albumRaw
                    }

                    val relPath = when {
                        relPathCol >= 0 -> cursor.getString(relPathCol).orEmpty().trim().trim('/').replace('\\', '/')
                        dataCol >= 0 -> cursor.getString(dataCol).orEmpty().substringBeforeLast('/', "").trim('/').replace('\\', '/')
                        else -> ""
                    }

                    val folderName = when {
                        bucketCol >= 0 -> cursor.getString(bucketCol).orEmpty().ifBlank {
                            relPath.substringAfterLast('/', "Device Storage")
                        }
                        relPath.isNotBlank() -> relPath.substringAfterLast('/', "Device Storage")
                        else -> "Device Storage"
                    }.ifBlank { "Device Storage" }

                    allFolders.add(folderName)

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    ).toString()

                    val isMusic = if (isMusicCol >= 0) cursor.getInt(isMusicCol) != 0 else true
                    val isNotification = if (isNotificationCol >= 0) cursor.getInt(isNotificationCol) != 0 else false
                    val isAlarm = if (isAlarmCol >= 0) cursor.getInt(isAlarmCol) != 0 else false
                    val isRingtone = if (isRingtoneCol >= 0) cursor.getInt(isRingtoneCol) != 0 else false
                    val isRecording = if (isRecordingCol >= 0) cursor.getInt(isRecordingCol) != 0 else false

                    val isExcluded = MessagingAudioFilter.isExcluded(
                        candidate = AudioFilterCandidate(
                            displayName = displayName,
                            rawTitle = rawTitle,
                            relativePath = relPath,
                            folderName = folderName,
                            isMusic = isMusic,
                            isNotification = isNotification,
                            isAlarm = isAlarm,
                            isRingtone = isRingtone,
                            isRecording = isRecording
                        ),
                        hideMessagingAudio = hideMessagingAudio,
                        excludedFolders = excludedFolders
                    )
                    if (isExcluded) {
                        excludedUris.add(contentUri)
                        return@runCatching
                    }

                    val albumId = cursor.getLong(albumIdCol)
                    val albumArtUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(albumArtBase, albumId).toString()
                    } else null

                    rawRows.add(
                        RawMediaRow(
                            id = id,
                            contentUri = contentUri,
                            rawTitle = rawTitle,
                            rawArtist = artistRaw,
                            album = album,
                            folderName = folderName,
                            mimeType = mime,
                            durationMs = durationMs,
                            sizeBytes = sizeBytes,
                            albumArtUri = albumArtUri,
                            dateAddedSec = cursor.getLong(dateCol),
                            relativePath = relPath
                        )
                    )
                    onProgressCount?.invoke(rawRows.size)
                    }
                }
            }
        }

        val knownArtists = buildSet {
            rawRows.forEach { row ->
                if (!TrackMetadataParser.isMissingArtist(row.rawArtist)) {
                    add(row.rawArtist)
                }
            }
        }

        val rawTracks = ArrayList<AudioTrack>(rawRows.size)
        val rawEntities = ArrayList<SongEntity>(rawRows.size)
        rawRows.forEach { row ->
            val parsed = TrackMetadataParser.parse(
                rawTitle = row.rawTitle,
                rawArtist = row.rawArtist,
                album = row.album,
                folderName = row.folderName,
                knownArtists = knownArtists
            )
            rawTracks.add(
                AudioTrack(
                    id = row.id,
                    contentUri = row.contentUri,
                    title = parsed.title,
                    artist = parsed.artist,
                    album = row.album,
                    folderName = row.folderName,
                    mimeType = row.mimeType,
                    durationMs = row.durationMs,
                    sizeBytes = row.sizeBytes,
                    albumArtUri = row.albumArtUri,
                    dateAddedSec = row.dateAddedSec,
                    relativePath = row.relativePath,
                    displayTitle = parsed.title,
                    displayArtist = parsed.artist,
                    bitrateKbps = DuplicateSongGrouper.estimateBitrateKbps(row.sizeBytes, row.durationMs)
                )
            )
            rawEntities.add(
                SongEntity(
                    contentUri = row.contentUri,
                    mediaStoreId = row.id,
                    rawTitle = row.rawTitle,
                    rawArtist = row.rawArtist,
                    displayTitle = parsed.title,
                    displayArtist = parsed.artist,
                    album = row.album,
                    folderName = row.folderName,
                    mimeType = row.mimeType,
                    durationMs = row.durationMs,
                    sizeBytes = row.sizeBytes,
                    albumArtUri = row.albumArtUri,
                    dateAddedSec = row.dateAddedSec,
                    relativePath = row.relativePath,
                    metadataVersion = TrackMetadataParser.METADATA_VERSION
                )
            )
        }

        val groupedTracks = DuplicateSongGrouper.assignGroupIds(rawTracks)
        val songEntities = rawEntities.mapIndexed { idx, entity ->
            entity.copy(groupId = groupedTracks[idx].groupId)
        }

        ScanResult(
            tracks = groupedTracks,
            songEntities = songEntities,
            allFolders = allFolders,
            excludedUris = excludedUris
        )
    }

    suspend fun extractSafTrack(uri: Uri): Pair<ImportedTrackEntity, SongEntity>? = withContext(Dispatchers.IO) {
        runCatching {
            try {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Non-persistable URI still readable for session
            }

            var displayName = "Imported Track"
            var sizeBytes = 0L
            appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) sizeBytes = cursor.getLong(sizeIdx)
                }
            }

            if (sizeBytes < 0L || sizeBytes > 500L * 1024L * 1024L) {
                return@runCatching null
            }

            val retriever = MediaMetadataRetriever()
            var rawTitle = displayName
            var rawArtist = ""
            var album = "Imported Audio"
            var durationMs = 0L
            try {
                retriever.setDataSource(appContext, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() }?.let { rawTitle = it }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                    ?.let { rawArtist = it }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                    ?.let { album = it }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.coerceAtLeast(0L)?.let { durationMs = it }
            } catch (_: Throwable) {
                if (sizeBytes <= 0L) return@runCatching null
            } finally {
                runCatching { retriever.release() }
            }
            if (sizeBytes <= 0L && durationMs <= 0L) {
                return@runCatching null
            }

            val parsed = TrackMetadataParser.parse(
                rawTitle = rawTitle,
                rawArtist = rawArtist,
                album = album,
                folderName = "Imported"
            )
            val mime = appContext.contentResolver.getType(uri) ?: "audio/mpeg"
            val nowMs = System.currentTimeMillis()
            val canonicalUri = com.example.data.model.canonicalContentUri(uri.toString())
            val imported = ImportedTrackEntity(
                trackUri = canonicalUri,
                title = parsed.title,
                artist = parsed.artist,
                album = album,
                folderName = "Imported",
                durationMs = durationMs,
                sizeBytes = sizeBytes,
                mimeType = mime,
                addedAt = nowMs
            )
            val song = SongEntity(
                contentUri = canonicalUri,
                mediaStoreId = 0L,
                rawTitle = rawTitle,
                rawArtist = rawArtist,
                displayTitle = parsed.title,
                displayArtist = parsed.artist,
                album = album,
                folderName = "Imported",
                mimeType = mime,
                durationMs = durationMs,
                sizeBytes = sizeBytes,
                albumArtUri = null,
                dateAddedSec = nowMs / 1000L,
                relativePath = "",
                metadataVersion = TrackMetadataParser.METADATA_VERSION,
                groupId = canonicalUri
            )
            imported to song
        }.getOrNull()
    }
}
