package com.example.data.media

import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.example.data.model.AudioTrack
import java.io.File

/**
 * Pure platform-agnostic gateway for system delete/trash operations so Section 10's API 30+,
 * API 29 RecoverableSecurityException retry, and API <= 28 delete flows can be thoroughly
 * verified in JVM unit tests without an Android emulator.
 */
interface DeviceDeleteGateway {
    val sdkInt: Int
    fun hasLegacyWritePermission(): Boolean
    fun createTrashIntentSender(uris: List<String>, isTrashed: Boolean): IntentSender?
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
}
