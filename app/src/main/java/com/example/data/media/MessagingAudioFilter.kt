package com.example.data.media

import android.os.Build
import android.provider.MediaStore

data class AudioFilterCandidate(
    val displayName: String,
    val rawTitle: String = displayName,
    val relativePath: String = "",
    val folderName: String = "",
    val isMusic: Boolean = true,
    val isNotification: Boolean = false,
    val isAlarm: Boolean = false,
    val isRingtone: Boolean = false,
    val isRecording: Boolean = false
)

object MessagingAudioFilter {

    val DEFAULT_EXCLUDED_FOLDERS: List<String> = listOf(
        "WhatsApp/Media",
        "WhatsApp Audio",
        "WhatsApp Voice Notes",
        "WhatsApp Business/Media",
        "Android/media/com.whatsapp",
        "Android/media/com.whatsapp.w4b",
        "Telegram",
        "Android/media/org.telegram.messenger",
        "Recordings",
        "Call recordings",
        "Voice Recorder",
        "Sounds/Recorder"
    )

    val DEFAULT_EXCLUDED_FOLDERS_SET: Set<String> = DEFAULT_EXCLUDED_FOLDERS.toSet()

    val DEFAULT_EXCLUDED_FILENAME_PATTERNS: List<Regex> = listOf(
        Regex("^AUD-\\d{8}-WA\\d+", RegexOption.IGNORE_CASE),
        Regex("^PTT-\\d{8}-WA\\d+", RegexOption.IGNORE_CASE),
        Regex("^voice_note", RegexOption.IGNORE_CASE),
        Regex("^Call_recording", RegexOption.IGNORE_CASE)
    )

    fun isDefaultExcludedFolder(folder: String): Boolean {
        val norm = normalizePath(folder)
        if (norm.isEmpty()) return false
        return DEFAULT_EXCLUDED_FOLDERS.any { normalizePath(it).equals(norm, ignoreCase = true) }
    }

    fun buildMediaStoreSelection(
        @Suppress("UNUSED_PARAMETER") hideMessagingAudio: Boolean = true,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): String {
        return buildString {
            append("${MediaStore.Audio.Media.IS_MUSIC} = 1")
            append(" AND (${MediaStore.Audio.Media.IS_NOTIFICATION} = 0 OR ${MediaStore.Audio.Media.IS_NOTIFICATION} IS NULL)")
            append(" AND (${MediaStore.Audio.Media.IS_ALARM} = 0 OR ${MediaStore.Audio.Media.IS_ALARM} IS NULL)")
            append(" AND (${MediaStore.Audio.Media.IS_RINGTONE} = 0 OR ${MediaStore.Audio.Media.IS_RINGTONE} IS NULL)")
            if (sdkInt >= Build.VERSION_CODES.S) {
                append(" AND (${MediaStore.Audio.Media.IS_RECORDING} = 0 OR ${MediaStore.Audio.Media.IS_RECORDING} IS NULL)")
            }
            if (sdkInt >= Build.VERSION_CODES.Q) {
                append(" AND ${MediaStore.Audio.Media.IS_PENDING} = 0")
            }
        }
    }

    fun matchesMessagingFileName(fileName: String): Boolean {
        val clean = fileName.trim()
        if (clean.isEmpty()) return false
        return DEFAULT_EXCLUDED_FILENAME_PATTERNS.any { it.containsMatchIn(clean) }
    }

    fun matchesExcludedFolder(
        relativePath: String,
        folderName: String,
        excludedFolder: String
    ): Boolean {
        val excl = normalizePath(excludedFolder)
        if (excl.isEmpty()) return false
        val normRel = normalizePath(relativePath)
        val normFolder = normalizePath(folderName)
        return normRel.contains(excl, ignoreCase = true) ||
            normFolder.equals(excl, ignoreCase = true) ||
            normFolder.contains(excl, ignoreCase = true)
    }

    fun isExcluded(
        candidate: AudioFilterCandidate,
        hideMessagingAudio: Boolean,
        excludedFolders: Set<String> = DEFAULT_EXCLUDED_FOLDERS_SET
    ): Boolean {
        // System sounds and non-music rows are ALWAYS excluded regardless of the toggle
        if (!candidate.isMusic) return true
        if (candidate.isNotification || candidate.isAlarm || candidate.isRingtone || candidate.isRecording) {
            return true
        }

        // Custom user-added excluded folders (outside messaging defaults) are always honored
        val matchesCustomFolder = excludedFolders.any { folder ->
            !isDefaultExcludedFolder(folder) &&
                matchesExcludedFolder(candidate.relativePath, candidate.folderName, folder)
        }
        if (matchesCustomFolder) return true

        // Toggle only controls messaging folders and messaging file-name patterns
        if (!hideMessagingAudio) {
            return false
        }

        if (matchesMessagingFileName(candidate.displayName) || matchesMessagingFileName(candidate.rawTitle)) {
            return true
        }
        return excludedFolders.any { folder ->
            isDefaultExcludedFolder(folder) &&
                matchesExcludedFolder(candidate.relativePath, candidate.folderName, folder)
        }
    }

    fun normalizePath(path: String): String =
        path.trim().replace('\\', '/').trim('/')
}
