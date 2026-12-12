package com.example.data.media

import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import com.example.data.model.AudioTrack
import java.io.File

@Immutable
data class TrashedSong(
    val id: Long,
    val contentUri: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val dateExpiresSec: Long,
    val expiresLabel: String,
    val relativePath: String = "",
    val displayName: String = ""
)

/**
 * Pure platform-agnostic gateway for system delete/trash operations so Section 10's API 30+,
 * API 29 RecoverableSecurityException retry, and API <= 28 delete flows can be thoroughly
 * verified in JVM unit tests without an Android emulator.
 */
interface DeviceDeleteGateway {
    val sdkInt: Int
    fun hasLegacyWritePermission(): Boolean
    fun createTrashIntentSender(uris: List<String>, isTrashed: Boolean): IntentSender?
    fun createDeleteIntentSender(uris: List<String>): IntentSender? = null
    fun deleteUriDirect(uri: String): DirectDeleteOutcome
}

sealed interface DirectDeleteOutcome {
    data object Deleted : DirectDeleteOutcome
    data class RecoverableSecurity(val intentSender: IntentSender) : DirectDeleteOutcome
    data class Failed(val reason: String) : DirectDeleteOutcome
}

sealed interface DeleteRequestResult {
    /** System confirmation sheet must be launched via ActivityResultLauncher. */
    data class LaunchIntentSender(
        val intentSender: IntentSender,
        val tracks: List<AudioTrack>,
        val mode: DeletePromptMode,
        val remainingTracksAfterCurrent: List<AudioTrack> = emptyList()
    ) : DeleteRequestResult

    /** API <= 28 needs WRITE_EXTERNAL_STORAGE runtime permission before deleting. */
    data class RequestLegacyWritePermission(
        val tracks: List<AudioTrack>
    ) : DeleteRequestResult

    /** Tracks were deleted directly (e.g. file://, app-owned, or API <= 29 direct success). */
    data class Completed(
        val deletedTracks: List<AudioTrack>,
        val canUndoTrash: Boolean,
        val failedTrack: AudioTrack? = null
    ) : DeleteRequestResult

    /** Request cancelled by user — nothing changes, no error. */
    data object Cancelled : DeleteRequestResult

    /** Failed without deleting. */
    data class Failed(
        val failedTitle: String
    ) : DeleteRequestResult
}

enum class DeletePromptMode {
    API30_TRASH,
    API30_UNTRASH,
    API29_RECOVERABLE_RETRY
}

/**
 * Coordinates Section 10 "Delete from device" across API 30+, API 29, and API <= 28.
 * - API 30+: single `MediaStore.createTrashRequest(contentResolver, uris, true)` for all URIs.
 *   Updates app ONLY on RESULT_OK. Undo = `createTrashRequest(..., false)`.
 * - API 29: `contentResolver.delete(uri)`; on `RecoverableSecurityException`, returns its
 *   `IntentSender` and retries once after RESULT_OK.
 * - API <= 28: requests `WRITE_EXTERNAL_STORAGE` only when needed, then deletes directly.
 */
class DeleteFlowCoordinator(
    private val gateway: DeviceDeleteGateway
) {
    fun beginDeviceDelete(tracks: List<AudioTrack>): DeleteRequestResult {
        if (tracks.isEmpty()) return DeleteRequestResult.Cancelled

        val mediaStoreTracks = tracks.filter { isMediaStoreUri(it.contentUri) }
        val nonMediaStoreTracks = tracks.filterNot { isMediaStoreUri(it.contentUri) }

        if (gateway.sdkInt >= Build.VERSION_CODES.R && mediaStoreTracks.isNotEmpty()) {
            // Delete any non-MediaStore local files directly, and batch all MediaStore URIs in ONE system trash request.
            val sender = gateway.createTrashIntentSender(
                uris = mediaStoreTracks.map { it.contentUri },
                isTrashed = true
            ) ?: return DeleteRequestResult.Failed(tracks.first().title)

            return DeleteRequestResult.LaunchIntentSender(
                intentSender = sender,
                tracks = tracks,
                mode = DeletePromptMode.API30_TRASH
            )
        }

        if (gateway.sdkInt <= Build.VERSION_CODES.P && !gateway.hasLegacyWritePermission()) {
            return DeleteRequestResult.RequestLegacyWritePermission(tracks)
        }

        return deleteSequentially(tracks)
    }

    fun beginUntrashUndo(uris: List<String>): IntentSender? {
        if (uris.isEmpty() || gateway.sdkInt < Build.VERSION_CODES.R) return null
        val mediaStoreUris = uris.filter(::isMediaStoreUri)
        if (mediaStoreUris.isEmpty()) return null
        return gateway.createTrashIntentSender(mediaStoreUris, isTrashed = false)
    }

    fun beginPermanentDelete(uris: List<String>): IntentSender? {
        if (uris.isEmpty() || gateway.sdkInt < Build.VERSION_CODES.R) return null
        val mediaStoreUris = uris.filter(::isMediaStoreUri)
        if (mediaStoreUris.isEmpty()) return null
        return gateway.createDeleteIntentSender(mediaStoreUris)
    }

    fun onIntentSenderResult(
        resultCode: Int,
        tracks: List<AudioTrack>,
        mode: DeletePromptMode,
        remainingTracks: List<AudioTrack> = emptyList()
    ): DeleteRequestResult {
        if (resultCode != Activity.RESULT_OK) {
            return DeleteRequestResult.Cancelled
        }

        return when (mode) {
            DeletePromptMode.API30_TRASH -> {
                // Also delete any non-MediaStore file:// tracks that were bundled with this multi-select
                val nonMediaStore = tracks.filterNot { isMediaStoreUri(it.contentUri) }
                nonMediaStore.forEach { gateway.deleteUriDirect(it.contentUri) }
                DeleteRequestResult.Completed(
                    deletedTracks = tracks,
                    canUndoTrash = tracks.any { isMediaStoreUri(it.contentUri) }
                )
            }
            DeletePromptMode.API30_UNTRASH -> {
                DeleteRequestResult.Completed(
                    deletedTracks = emptyList(),
                    canUndoTrash = false
                )
            }
            DeletePromptMode.API29_RECOVERABLE_RETRY -> {
                val target = tracks.firstOrNull() ?: return DeleteRequestResult.Cancelled
                when (gateway.deleteUriDirect(target.contentUri)) {
                    DirectDeleteOutcome.Deleted -> {
                        if (remainingTracks.isEmpty()) {
                            DeleteRequestResult.Completed(
                                deletedTracks = listOf(target),
                                canUndoTrash = false
                            )
                        } else {
                            when (val next = deleteSequentially(remainingTracks)) {
                                is DeleteRequestResult.Completed -> DeleteRequestResult.Completed(
                                    deletedTracks = listOf(target) + next.deletedTracks,
                                    canUndoTrash = false,
                                    failedTrack = next.failedTrack
                                )
                                is DeleteRequestResult.LaunchIntentSender -> next
                                is DeleteRequestResult.Failed -> DeleteRequestResult.Completed(
                                    deletedTracks = listOf(target),
                                    canUndoTrash = false,
                                    failedTrack = remainingTracks.firstOrNull()
                                )
                                else -> DeleteRequestResult.Completed(
                                    deletedTracks = listOf(target),
                                    canUndoTrash = false
                                )
                            }
                        }
                    }
                    is DirectDeleteOutcome.RecoverableSecurity,
                    is DirectDeleteOutcome.Failed -> {
                        DeleteRequestResult.Failed(target.title)
                    }
                }
            }
        }
    }

    private fun deleteSequentially(tracks: List<AudioTrack>): DeleteRequestResult {
        val deleted = mutableListOf<AudioTrack>()
        for (index in tracks.indices) {
            val track = tracks[index]
            when (val outcome = gateway.deleteUriDirect(track.contentUri)) {
                DirectDeleteOutcome.Deleted -> deleted.add(track)
                is DirectDeleteOutcome.RecoverableSecurity -> {
                    val remaining = if (index + 1 < tracks.size) tracks.subList(index + 1, tracks.size) else emptyList()
                    return DeleteRequestResult.LaunchIntentSender(
                        intentSender = outcome.intentSender,
                        tracks = listOf(track),
                        mode = DeletePromptMode.API29_RECOVERABLE_RETRY,
                        remainingTracksAfterCurrent = remaining
                    )
                }
                is DirectDeleteOutcome.Failed -> {
                    return if (deleted.isNotEmpty()) {
                        DeleteRequestResult.Completed(
                            deletedTracks = deleted,
                            canUndoTrash = false,
                            failedTrack = track
                        )
                    } else {
                        DeleteRequestResult.Failed(track.title)
                    }
                }
            }
        }
        return DeleteRequestResult.Completed(
            deletedTracks = deleted,
            canUndoTrash = false
        )
    }

    companion object {
        fun isMediaStoreUri(uriString: String): Boolean {
            return uriString.startsWith("content://media/", ignoreCase = true)
        }
    }
}

class AndroidDeviceDeleteGateway(
    context: Context
) : DeviceDeleteGateway {
    private val appContext: Context = context.applicationContext ?: context
    override val sdkInt: Int get() = Build.VERSION.SDK_INT

    override fun hasLegacyWritePermission(): Boolean {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) return true
        return ContextCompat.checkSelfPermission(
            appContext,
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun createTrashIntentSender(uris: List<String>, isTrashed: Boolean): IntentSender? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val parsed = uris.mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
        if (parsed.isEmpty()) return null
        return runCatching {
            MediaStore.createTrashRequest(appContext.contentResolver, parsed, isTrashed).intentSender
        }.getOrNull()
    }

    override fun createDeleteIntentSender(uris: List<String>): IntentSender? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val parsed = uris.mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
        if (parsed.isEmpty()) return null
        return runCatching {
            MediaStore.createDeleteRequest(appContext.contentResolver, parsed).intentSender
        }.getOrNull()
    }

    override fun deleteUriDirect(uri: String): DirectDeleteOutcome {
        return try {
            val parsed = Uri.parse(uri)
            if (parsed.scheme.equals("file", ignoreCase = true)) {
                val path = parsed.path ?: return DirectDeleteOutcome.Failed("Missing file path")
                val file = File(path)
                return if (!file.exists() || file.delete()) {
                    DirectDeleteOutcome.Deleted
                } else {
                    DirectDeleteOutcome.Failed("File delete failed")
                }
            }
            val resolver: ContentResolver = appContext.contentResolver
            val rows = resolver.delete(parsed, null, null)
            if (rows > 0) {
                DirectDeleteOutcome.Deleted
            } else {
                DirectDeleteOutcome.Failed("No rows deleted")
            }
        } catch (se: SecurityException) {
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && se is RecoverableSecurityException) {
                DirectDeleteOutcome.RecoverableSecurity(se.userAction.actionIntent.intentSender)
            } else {
                DirectDeleteOutcome.Failed(se.message ?: "Security exception")
            }
        } catch (t: Throwable) {
            DirectDeleteOutcome.Failed(t.message ?: "Delete failed")
        }
    }

    companion object {
        fun formatDeletesInDays(
            dateExpiresSec: Long,
            nowSec: Long = System.currentTimeMillis() / 1000L
        ): String {
            val days = if (dateExpiresSec <= 0L) {
                30
            } else if (dateExpiresSec <= nowSec) {
                0
            } else {
                ((dateExpiresSec - nowSec + 86_399L) / 86_400L).toInt().coerceAtLeast(1)
            }
            return "Deletes in $days days"
        }

        fun queryTrashedSongs(context: Context): List<TrashedSong> =
            queryTrashedSongsOrNull(context).orEmpty()

        fun queryTrashedSongsOrNull(context: Context): List<TrashedSong>? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
            val resolver = context.applicationContext?.contentResolver ?: context.contentResolver
            val projection = mutableListOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATE_EXPIRES
            ).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.Audio.Media.RELATIVE_PATH)
                    add(MediaStore.Audio.Media.VOLUME_NAME)
                }
            }.toTypedArray()
            val queryArgs = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
                putString(
                    ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                    "${MediaStore.Audio.Media.DATE_EXPIRES} ASC"
                )
            }
            val nowSec = System.currentTimeMillis() / 1000L
            val externalCollectionUri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            val targets = LinkedHashMap<Uri, String?>().apply {
                put(externalCollectionUri, null)
                val volumeNames = runCatching {
                    MediaStore.getExternalVolumeNames(context)
                }.getOrDefault(emptySet())
                for (rawVol in volumeNames) {
                    val vol = rawVol.trim()
                    if (vol.isEmpty() ||
                        vol.equals(MediaStore.VOLUME_EXTERNAL, ignoreCase = true) ||
                        vol.equals(MediaStore.VOLUME_EXTERNAL_PRIMARY, ignoreCase = true)
                    ) {
                        continue
                    }
                    runCatching { MediaStore.Audio.Media.getContentUri(vol) }.getOrNull()?.let { uri ->
                        putIfAbsent(uri, vol)
                    }
                }
            }

            val results = mutableListOf<TrashedSong>()
            val seenCanonicalUris = HashSet<String>()
            var primaryQuerySucceeded = false
            var anyQuerySucceeded = false

            for ((collectionUri, fallbackVolumeName) in targets) {
                val queryOk = runCatching {
                    val cursor = resolver.query(
                        collectionUri,
                        projection,
                        queryArgs,
                        null
                    ) ?: return@runCatching false
                    cursor.use {
                        val idCol = it.getColumnIndex(MediaStore.Audio.Media._ID)
                        val titleCol = it.getColumnIndex(MediaStore.Audio.Media.TITLE)
                        val artistCol = it.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                        val nameCol = it.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                        val durCol = it.getColumnIndex(MediaStore.Audio.Media.DURATION)
                        val expCol = it.getColumnIndex(MediaStore.Audio.Media.DATE_EXPIRES)
                        val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            it.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                        } else -1
                        val volCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            it.getColumnIndex(MediaStore.Audio.Media.VOLUME_NAME)
                        } else -1
                        if (idCol < 0) return@use

                        while (it.moveToNext()) {
                            val id = it.getLong(idCol)
                            val rowVolume = if (volCol >= 0) it.getString(volCol).orEmpty().trim() else ""
                            val effectiveVolume = rowVolume.ifEmpty { fallbackVolumeName.orEmpty() }
                            val baseUri = if (
                                effectiveVolume.isNotEmpty() &&
                                !effectiveVolume.equals(MediaStore.VOLUME_EXTERNAL, ignoreCase = true) &&
                                !effectiveVolume.equals(MediaStore.VOLUME_EXTERNAL_PRIMARY, ignoreCase = true)
                            ) {
                                MediaStore.Audio.Media.getContentUri(effectiveVolume)
                            } else {
                                externalCollectionUri
                            }
                            val canonicalUri = com.example.data.model.canonicalTrackUri(
                                ContentUris.withAppendedId(baseUri, id).toString()
                            )
                            if (!seenCanonicalUris.add(canonicalUri)) continue

                            val displayName = if (nameCol >= 0) it.getString(nameCol).orEmpty() else ""
                            val rawTitle = if (titleCol >= 0) it.getString(titleCol).orEmpty() else ""
                            val rawArtist = if (artistCol >= 0) it.getString(artistCol).orEmpty().trim() else ""
                            val relPath = if (relCol >= 0) {
                                it.getString(relCol).orEmpty().trim().trim('/').replace('\\', '/')
                            } else ""
                            val parsed = TrackMetadataParser.parse(
                                rawTitle = rawTitle.ifBlank { displayName.ifBlank { "Unknown track" } },
                                rawArtist = rawArtist
                            )
                            val cleanedTitle = parsed.title.ifBlank { displayName.ifBlank { "Unknown track" } }
                            val artist = parsed.artist.ifBlank { TrackMetadataParser.UNKNOWN_ARTIST }
                            val durationMs = if (durCol >= 0) it.getLong(durCol).coerceAtLeast(0L) else 0L
                            val expiresSec = if (expCol >= 0) it.getLong(expCol).coerceAtLeast(0L) else 0L
                            results.add(
                                TrashedSong(
                                    id = id,
                                    contentUri = canonicalUri,
                                    title = cleanedTitle,
                                    artist = artist,
                                    durationMs = durationMs,
                                    dateExpiresSec = expiresSec,
                                    expiresLabel = formatDeletesInDays(expiresSec, nowSec),
                                    relativePath = relPath,
                                    displayName = displayName
                                )
                            )
                        }
                    }
                    true
                }.getOrDefault(false)
                if (queryOk) {
                    anyQuerySucceeded = true
                    if (collectionUri == externalCollectionUri) {
                        primaryQuerySucceeded = true
                    }
                }
            }

            if (!primaryQuerySucceeded && !anyQuerySucceeded) return null
            if (targets.size > 1 && results.size > 1) {
                results.sortWith(compareBy<TrashedSong> { it.dateExpiresSec }.thenBy { it.title.lowercase() })
            }
            return results
        }
    }
}
