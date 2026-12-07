package com.example.data.media

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.data.local.ImportedTrackEntity
import com.example.data.model.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ScanResult(
    val tracks: List<AudioTrack>,
    val allFolders: Set<String>
)

class MediaStoreScanner(private val context: Context) {

    suspend fun scanDeviceAudio(excludedFolders: Set<String> = emptySet()): ScanResult = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<AudioTrack>()
        val allFolders = linkedSetOf<String>()
        val normalizedExclusions = excludedFolders
            .map { it.trim().trim('/').replace('\\', '/') }
            .filter { it.isNotEmpty() }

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
            MediaStore.Audio.Media.DISPLAY_NAME
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
                add(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.Audio.Media.DATA)
            }
        }.toTypedArray()

        // Capture all MP3s and music files across the entire device (including Download, WhatsApp, Music, etc.)
        val baseSelection = "(${MediaStore.Audio.Media.MIME_TYPE} LIKE 'audio/%' OR ${MediaStore.Audio.Media.IS_MUSIC} != 0)"
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "$baseSelection AND ${MediaStore.Audio.Media.IS_PENDING} = 0"
        } else {
            baseSelection
        }
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        runCatching {
            context.contentResolver.query(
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
                    val id = cursor.getLong(idCol)
                    val sizeBytes = cursor.getLong(sizeCol)
                    val durationMs = cursor.getLong(durationCol)
                    val mime = cursor.getString(mimeCol) ?: "audio/mpeg"
                    val displayName = cursor.getString(displayCol) ?: ""

                    // Filter out tiny empty stubs and ultra-short UI notification sounds (<3s) unless newly added
                    if (sizeBytes <= 0L) continue
                    if (durationMs in 1L..2999L && !displayName.endsWith(".mp3", ignoreCase = true)) continue

                    val rawTitle = cursor.getString(titleCol).orEmpty().trim()
                    val title = rawTitle.ifEmpty {
                        displayName.substringBeforeLast('.').ifEmpty { "Unknown Track" }
                    }
                    val artistRaw = cursor.getString(artistCol).orEmpty().trim()
                    val artist = if (artistRaw.isEmpty() || artistRaw == "<unknown>") "Unknown Artist" else artistRaw
                    val albumRaw = cursor.getString(albumCol).orEmpty().trim()
                    val album = if (albumRaw.isEmpty() || albumRaw == "<unknown>") "Single / Unknown" else albumRaw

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

                    val isExcluded = normalizedExclusions.any { excl ->
                        folderName.equals(excl, ignoreCase = true) ||
                            relPath.equals(excl, ignoreCase = true) ||
                            relPath.startsWith("$excl/", ignoreCase = true) ||
                            relPath.endsWith("/$excl", ignoreCase = true)
                    }
                    if (isExcluded) continue

                    val albumId = cursor.getLong(albumIdCol)
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    ).toString()
                    val albumArtUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(albumArtBase, albumId).toString()
                    } else null

                    tracks.add(
                        AudioTrack(
                            id = id,
                            contentUri = contentUri,
                            title = title,
                            artist = artist,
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
                }
            }
        }
        ScanResult(tracks = tracks, allFolders = allFolders)
    }

    suspend fun extractSafTrack(uri: Uri): ImportedTrackEntity? = withContext(Dispatchers.IO) {
        runCatching {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Non-persistable URI still readable for session
            }

            var displayName = "Imported Track"
            var sizeBytes = 0L
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) sizeBytes = cursor.getLong(sizeIdx)
                }
            }

            val retriever = MediaMetadataRetriever()
            var title = displayName.substringBeforeLast('.')
            var artist = "Unknown Artist"
            var album = "Imported Audio"
            var durationMs = 0L
            try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() }?.let { title = it }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.takeIf { it.isNotBlank() }?.let { artist = it }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    ?.takeIf { it.isNotBlank() }?.let { album = it }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.let { durationMs = it }
            } finally {
                runCatching { retriever.release() }
            }

            val mime = context.contentResolver.getType(uri) ?: "audio/mpeg"
            ImportedTrackEntity(
                trackUri = uri.toString(),
                title = title,
                artist = artist,
                album = album,
                folderName = "Imported",
                durationMs = durationMs,
                sizeBytes = sizeBytes,
                mimeType = mime
            )
        }.getOrNull()
    }
}
