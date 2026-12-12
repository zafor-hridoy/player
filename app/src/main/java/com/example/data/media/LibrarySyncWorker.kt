package com.example.data.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.PreferencesRepository
import com.example.data.local.PulseWaveDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * WorkManager worker for large background library scans and metadata backfills.
 * Runs with [Constraints.Builder.setRequiresBatteryNotLow] so large scans and full-library
 * metadata backfills respect device battery health, while small incremental updates run
 * immediately in the app process.
 */
class LibrarySyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val prevPriority = Process.getThreadPriority(Process.myTid())
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val appCtx = applicationContext
            val db = PulseWaveDatabase.getInstance(appCtx)
            val scanner = MediaStoreScanner(appCtx)
            val repository = MusicRepository(db.musicDao(), scanner)
            val prefsRepo = PreferencesRepository(appCtx)
            val prefs = prefsRepo.preferencesFlow.first()

            val mode = inputData.getString(KEY_MODE) ?: MODE_SCAN_AND_BACKFILL
            if (mode == MODE_BACKFILL_ONLY || mode == MODE_SCAN_AND_BACKFILL) {
                repository.backfillSongMetadata()
            }
            if (mode == MODE_SCAN_ONLY || mode == MODE_SCAN_AND_BACKFILL) {
                val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Manifest.permission.READ_MEDIA_AUDIO
                } else {
                    Manifest.permission.READ_EXTERNAL_STORAGE
                }
                val hasPerm = ContextCompat.checkSelfPermission(
                    appCtx,
                    audioPermission
                ) == PackageManager.PERMISSION_GRANTED
                if (hasPerm) {
                    val scanResult = repository.scanDeviceTracks(
                        excludedFolders = prefs.excludedFolders,
                        hideMessagingAudio = prefs.hideMessagingAudio
                    )
                    val queriedTrashed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        AndroidDeviceDeleteGateway.queryTrashedSongsOrNull(appCtx)
                    } else {
                        emptyList()
                    }
                    val trashQueryFailed = queriedTrashed == null
                    val trashedUris = queriedTrashed.orEmpty()
                        .mapTo(HashSet()) { com.example.data.model.canonicalContentUri(it.contentUri) }
                    val scanSucceeded = !scanResult.queryFailed && !trashQueryFailed
                    val existingSongCount = db.musicDao().getAllSongUrisSync().size
                    repository.syncScannedSongs(
                        songs = scanResult.songEntities,
                        excludedUris = scanResult.excludedUris,
                        hasAudioPermission = true,
                        trashedUris = trashedUris,
                        mediaStoreQueryFailed = !scanSucceeded
                    )
                    val presentUris = buildSet {
                        scanResult.songEntities.forEach { add(it.contentUri) }
                        addAll(scanResult.excludedUris)
                    }
                    if (scanSucceeded && (presentUris.isNotEmpty() || existingSongCount == 0)) {
                        prefsRepo.markPostMigrationV10ScanCompleted(true)
                        if (scanResult.scannedVolumeNames.isNotEmpty()) {
                            prefsRepo.recordLibraryStorageVolumes(scanResult.scannedVolumeNames)
                        }
                    }
                    repository.repairOrphanedLibraryData(
                        context = appCtx,
                        knownPresentMediaUris = presentUris,
                        knownTrashedUris = if (trashQueryFailed) null else trashedUris,
                        hasAudioPermission = true,
                        mediaStoreQueryFailed = !scanSucceeded,
                        hasCompletedPostMigrationScan = prefsRepo.isPostMigrationV10ScanCompleted(),
                        recordedLibraryVolumes = prefsRepo.getLibraryStorageVolumes()
                    )
                }
            }
            Result.success()
        } catch (_: Throwable) {
            Result.retry()
        } finally {
            runCatching { Process.setThreadPriority(prevPriority) }
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "encorde_library_sync_backfill"
        const val KEY_MODE = "sync_mode"
        const val MODE_SCAN_AND_BACKFILL = "scan_and_backfill"
        const val MODE_BACKFILL_ONLY = "backfill_only"
        const val MODE_SCAN_ONLY = "scan_only"
        const val LARGE_LIBRARY_THRESHOLD = 250

        fun buildBatteryAwareConstraints(): Constraints =
            Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()

        fun enqueueBatteryAwareSync(
            context: Context,
            mode: String = MODE_SCAN_AND_BACKFILL,
            policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP
        ) {
            runCatching {
                val request = OneTimeWorkRequestBuilder<LibrarySyncWorker>()
                    .setConstraints(buildBatteryAwareConstraints())
                    .setInputData(
                        androidx.work.workDataOf(KEY_MODE to mode)
                    )
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(UNIQUE_WORK_NAME, policy, request)
            }
        }
    }
}
