package com.example.data.media

import android.os.Build
import android.provider.MediaStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessagingAudioFilterTest {

    @Test
    fun whatsappOpusFilename_isExcludedWhenOn_includedWhenOff() {
        val candidate = AudioFilterCandidate(
            displayName = "AUD-20261204-WA0005.opus",
            rawTitle = "AUD-20261204-WA0005",
            relativePath = "Music/",
            folderName = "Music",
            isMusic = true
        )

        assertTrue(
            MessagingAudioFilter.isExcluded(
                candidate = candidate,
                hideMessagingAudio = true,
                excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
            )
        )
        assertFalse(
            MessagingAudioFilter.isExcluded(
                candidate = candidate,
                hideMessagingAudio = false,
                excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
            )
        )
    }

    @Test
    fun whatsappMp3Filename_isExcludedWhenOn_includedWhenOff() {
        val candidate = AudioFilterCandidate(
            displayName = "AUD-20261204-WA0005.mp3",
            rawTitle = "AUD-20261204-WA0005",
            relativePath = "Download/",
            folderName = "Download",
            isMusic = true
        )

        assertTrue(
            MessagingAudioFilter.isExcluded(
                candidate = candidate,
                hideMessagingAudio = true,
                excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
            )
        )
        assertFalse(
            MessagingAudioFilter.isExcluded(
                candidate = candidate,
                hideMessagingAudio = false,
                excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
            )
        )
    }

    @Test
    fun pttVoiceNoteAndCallRecordingFilenames_areExcludedWhenOn_includedWhenOff() {
        val candidates = listOf(
            AudioFilterCandidate(
                displayName = "PTT-20261204-WA0001.opus",
                rawTitle = "PTT-20261204-WA0001",
                relativePath = "Music/",
                folderName = "Music",
                isMusic = true
            ),
            AudioFilterCandidate(
                displayName = "voice_note_20261204.m4a",
                rawTitle = "voice_note_20261204",
                relativePath = "Music/",
                folderName = "Music",
                isMusic = true
            ),
            AudioFilterCandidate(
                displayName = "Call_recording_20261204.amr",
                rawTitle = "Call_recording_20261204",
                relativePath = "Music/",
                folderName = "Music",
                isMusic = true
            )
        )

        for (candidate in candidates) {
            assertTrue(
                "Expected ${candidate.displayName} excluded when toggle ON",
                MessagingAudioFilter.isExcluded(
                    candidate = candidate,
                    hideMessagingAudio = true,
                    excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
                )
            )
            assertFalse(
                "Expected ${candidate.displayName} included when toggle OFF",
                MessagingAudioFilter.isExcluded(
                    candidate = candidate,
                    hideMessagingAudio = false,
                    excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
                )
            )
        }
    }

    @Test
    fun whatsappMediaAndTelegramFolders_areExcludedWhenOn_includedWhenOff() {
        val whatsappCandidate = AudioFilterCandidate(
            displayName = "Song Clip.mp3",
            rawTitle = "Song Clip",
            relativePath = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio/",
            folderName = "WhatsApp Audio",
            isMusic = true
        )
        val telegramCandidate = AudioFilterCandidate(
            displayName = "Podcast Ep 12.mp3",
            rawTitle = "Podcast Ep 12",
            relativePath = "Telegram/Telegram Audio/",
            folderName = "Telegram Audio",
            isMusic = true
        )
        val recorderCandidate = AudioFilterCandidate(
            displayName = "Meeting Notes.m4a",
            rawTitle = "Meeting Notes",
            relativePath = "Sounds/Recorder/",
            folderName = "Recorder",
            isMusic = true
        )

        for (candidate in listOf(whatsappCandidate, telegramCandidate, recorderCandidate)) {
            assertTrue(
                "Expected ${candidate.relativePath} excluded when toggle ON",
                MessagingAudioFilter.isExcluded(
                    candidate = candidate,
                    hideMessagingAudio = true,
                    excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
                )
            )
            assertFalse(
                "Expected ${candidate.relativePath} included when toggle OFF",
                MessagingAudioFilter.isExcluded(
                    candidate = candidate,
                    hideMessagingAudio = false,
                    excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
                )
            )
        }
    }

    @Test
    fun isMusicZero_andSystemAudioFlags_areExcludedRegardlessOfToggle() {
        val nonMusicCandidate = AudioFilterCandidate(
            displayName = "voice_sample.mp3",
            rawTitle = "voice_sample",
            relativePath = "Download/",
            folderName = "Download",
            isMusic = false
        )
        val notificationCandidate = AudioFilterCandidate(
            displayName = "ding.ogg",
            rawTitle = "ding",
            relativePath = "Notifications/",
            folderName = "Notifications",
            isMusic = true,
            isNotification = true
        )

        assertTrue(
            MessagingAudioFilter.isExcluded(
                candidate = nonMusicCandidate,
                hideMessagingAudio = true,
                excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
            )
        )
        assertTrue(
            MessagingAudioFilter.isExcluded(
                candidate = nonMusicCandidate,
                hideMessagingAudio = false,
                excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
            )
        )

        assertTrue(
            MessagingAudioFilter.isExcluded(
                candidate = notificationCandidate,
                hideMessagingAudio = true,
                excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
            )
        )
        assertTrue(
            MessagingAudioFilter.isExcluded(
                candidate = notificationCandidate,
                hideMessagingAudio = false,
                excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
            )
        )
    }

    @Test
    fun toggleOff_ringtonesNotificationsAlarmsAndRecordings_areStillExcluded() {
        val ringtone = AudioFilterCandidate(
            displayName = "Classic_Bell.ogg",
            rawTitle = "Classic Bell",
            relativePath = "Ringtones/",
            folderName = "Ringtones",
            isMusic = true,
            isRingtone = true
        )
        val notification = AudioFilterCandidate(
            displayName = "Chime.ogg",
            rawTitle = "Chime",
            relativePath = "Notifications/",
            folderName = "Notifications",
            isMusic = true,
            isNotification = true
        )
        val alarm = AudioFilterCandidate(
            displayName = "Morning_Sun.ogg",
            rawTitle = "Morning Sun",
            relativePath = "Alarms/",
            folderName = "Alarms",
            isMusic = true,
            isAlarm = true
        )
        val recording = AudioFilterCandidate(
            displayName = "Memo_01.m4a",
            rawTitle = "Memo 01",
            relativePath = "Music/",
            folderName = "Music",
            isMusic = true,
            isRecording = true
        )

        for (candidate in listOf(ringtone, notification, alarm, recording)) {
            assertTrue(
                "Expected ${candidate.displayName} excluded even when toggle is OFF",
                MessagingAudioFilter.isExcluded(
                    candidate = candidate,
                    hideMessagingAudio = false,
                    excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
                )
            )
        }

        val offApi31 = MessagingAudioFilter.buildMediaStoreSelection(
            hideMessagingAudio = false,
            sdkInt = Build.VERSION_CODES.S
        )
        assertTrue(offApi31.contains("${MediaStore.Audio.Media.IS_MUSIC} = 1"))
        assertTrue(offApi31.contains(MediaStore.Audio.Media.IS_NOTIFICATION))
        assertTrue(offApi31.contains(MediaStore.Audio.Media.IS_ALARM))
        assertTrue(offApi31.contains(MediaStore.Audio.Media.IS_RINGTONE))
        assertTrue(offApi31.contains(MediaStore.Audio.Media.IS_RECORDING))

        val offApi30 = MessagingAudioFilter.buildMediaStoreSelection(
            hideMessagingAudio = false,
            sdkInt = Build.VERSION_CODES.R
        )
        assertTrue(offApi30.contains("${MediaStore.Audio.Media.IS_MUSIC} = 1"))
        assertTrue(offApi30.contains(MediaStore.Audio.Media.IS_NOTIFICATION))
        assertTrue(offApi30.contains(MediaStore.Audio.Media.IS_ALARM))
        assertTrue(offApi30.contains(MediaStore.Audio.Media.IS_RINGTONE))
        assertFalse(offApi30.contains(MediaStore.Audio.Media.IS_RECORDING))
    }

    @Test
    fun normalSongInMusicFolder_isNeverExcluded() {
        val normalSong = AudioFilterCandidate(
            displayName = "01 - Midnight City.flac",
            rawTitle = "Midnight City",
            relativePath = "Music/Electronic/",
            folderName = "Electronic",
            isMusic = true
        )

        assertFalse(
            MessagingAudioFilter.isExcluded(
                candidate = normalSong,
                hideMessagingAudio = true,
                excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
            )
        )
        assertFalse(
            MessagingAudioFilter.isExcluded(
                candidate = normalSong,
                hideMessagingAudio = false,
                excludedFolders = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET
            )
        )
    }

    @Test
    fun removedDefaultFolder_allowsMusicTrackInThatFolderEvenWhenToggleOn() {
        val telegramMusic = AudioFilterCandidate(
            displayName = "Demo Track.mp3",
            rawTitle = "Demo Track",
            relativePath = "Telegram/Telegram Audio/",
            folderName = "Telegram Audio",
            isMusic = true
        )
        val withoutTelegram = MessagingAudioFilter.DEFAULT_EXCLUDED_FOLDERS_SET - "Telegram"

        assertFalse(
            MessagingAudioFilter.isExcluded(
                candidate = telegramMusic,
                hideMessagingAudio = true,
                excludedFolders = withoutTelegram
            )
        )
    }

    @Test
    fun buildMediaStoreSelection_alwaysFiltersSystemAndNonMusicRegardlessOfToggle() {
        val onApi33 = MessagingAudioFilter.buildMediaStoreSelection(
            hideMessagingAudio = true,
            sdkInt = Build.VERSION_CODES.TIRAMISU
        )
        assertTrue(onApi33.contains("${MediaStore.Audio.Media.IS_MUSIC} = 1"))
        assertTrue(onApi33.contains(MediaStore.Audio.Media.IS_NOTIFICATION))
        assertTrue(onApi33.contains(MediaStore.Audio.Media.IS_ALARM))
        assertTrue(onApi33.contains(MediaStore.Audio.Media.IS_RINGTONE))
        assertTrue(onApi33.contains(MediaStore.Audio.Media.IS_RECORDING))
        assertTrue(onApi33.contains(MediaStore.Audio.Media.IS_PENDING))

        val offApi33 = MessagingAudioFilter.buildMediaStoreSelection(
            hideMessagingAudio = false,
            sdkInt = Build.VERSION_CODES.TIRAMISU
        )
        assertTrue(offApi33.contains("${MediaStore.Audio.Media.IS_MUSIC} = 1"))
        assertTrue(offApi33.contains(MediaStore.Audio.Media.IS_NOTIFICATION))
        assertTrue(offApi33.contains(MediaStore.Audio.Media.IS_ALARM))
        assertTrue(offApi33.contains(MediaStore.Audio.Media.IS_RINGTONE))
        assertTrue(offApi33.contains(MediaStore.Audio.Media.IS_RECORDING))
        assertTrue(offApi33.contains(MediaStore.Audio.Media.IS_PENDING))
    }
}
