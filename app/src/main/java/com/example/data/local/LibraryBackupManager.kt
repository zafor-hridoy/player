package com.example.data.local

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Process
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
import org.json.JSONObject
import java.io.File

/**
 * One-time pre-upgrade backup and manual restore for the v10 library database before
 * Room migration 10 -> 11 runs.
 *
 * - Copies `pulsewave_db`, `-wal`, and `-shm` (if present) into app-private
 *   `filesDir/library-backup-v10/` plus `counts.json` containing row counts per table.
 * - Keeps ONLY this single v10 backup; never overwrites an existing backup automatically.
 * - Any backup failure is logged to Diagnostics and never blocks opening the app.
 */
object LibraryBackupManager {

    const val BACKUP_DIR_NAME = "library-backup-v10"
    const val COUNTS_FILE_NAME = "counts.json"
    const val DEFAULT_DB_NAME = "pulsewave_db"

    private val TRACKED_TABLES = listOf(
        "songs",
        "playlists",
        "playlist_tracks",
        "favorite_tracks",
        "play_events",
        "download_records",
        "hidden_tracks",
        "imported_tracks",
        "search_index",
        "eq_presets"
    )

    fun backupDirectory(context: Context): File {
        val appContext = context.applicationContext ?: context
        return File(appContext.filesDir, BACKUP_DIR_NAME)
    }

    fun backupDbFile(context: Context, dbName: String = DEFAULT_DB_NAME): File =
        File(backupDirectory(context), dbName)

    fun backupCountsFile(context: Context): File =
        File(backupDirectory(context), COUNTS_FILE_NAME)

    fun hasBackup(context: Context, dbName: String = DEFAULT_DB_NAME): Boolean {
        val dbFile = backupDbFile(context, dbName)
        return dbFile.exists() && dbFile.isFile && dbFile.length() > 0L
    }

    fun readBackupCounts(context: Context): Map<String, Long>? {
        val file = backupCountsFile(context)
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val root = JSONObject(file.readText())
            val countsObj = root.optJSONObject("counts") ?: return null
            val out = LinkedHashMap<String, Long>()
            val keys = countsObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                out[key] = countsObj.optLong(key, 0L)
            }
            out
        }.getOrNull()
    }

    /**
     * Copies the existing pre-v11 database files into `filesDir/library-backup-v10/` before
     * Room opens and runs migration 10 -> 11.
     *
     * Never overwrites an existing backup. Never throws.
     * Returns `true` if a new backup was created, `false` if skipped or failed.
     */
    fun backupBeforeUpgradeIfNeeded(
        context: Context,
        dbName: String = DEFAULT_DB_NAME
    ): Boolean {
        return runCatching {
            val appContext = context.applicationContext ?: context
            val targetDir = backupDirectory(appContext)
            val targetDb = File(targetDir, dbName)

            // Keep ONLY this one backup; never overwrite automatically.
            if (targetDb.exists() && targetDb.length() > 0L) {
                return false
            }

            val sourceDb = appContext.getDatabasePath(dbName)
            if (!sourceDb.exists() || !sourceDb.isFile || sourceDb.length() <= 0L) {
                return false
            }

            val inspection = inspectDatabaseReadOnly(sourceDb)
            // Only create the v10 backup when the existing DB is still at v10 (or older) before upgrade.
            if (inspection.userVersion >= 11) {
                return false
            }

            if (!targetDir.exists() && !targetDir.mkdirs()) {
                AppDiagnosticsLog.log(
                    DiagCategory.METADATA,
                    "library_backup_v10_failed reason=mkdir_failed path=${targetDir.absolutePath}"
                )
                return false
            }

            // Copy database files (main + optional -wal and -shm) cleanly.
            val tmpDb = File(targetDir, "$dbName.tmp")
            sourceDb.copyTo(tmpDb, overwrite = true)

            val sourceWal = File("${sourceDb.path}-wal")
            val targetWal = File(targetDir, "$dbName-wal")
            if (sourceWal.exists() && sourceWal.isFile) {
                sourceWal.copyTo(targetWal, overwrite = true)
            } else if (targetWal.exists()) {
                targetWal.delete()
            }

            val sourceShm = File("${sourceDb.path}-shm")
            val targetShm = File(targetDir, "$dbName-shm")
            if (sourceShm.exists() && sourceShm.isFile) {
                sourceShm.copyTo(targetShm, overwrite = true)
            } else if (targetShm.exists()) {
                targetShm.delete()
            }

            if (!tmpDb.renameTo(targetDb)) {
                tmpDb.copyTo(targetDb, overwrite = true)
                tmpDb.delete()
            }

            val countsJson = JSONObject().apply {
                put("dbName", dbName)
                put("dbVersion", inspection.userVersion)
                put("backedUpAtMs", System.currentTimeMillis())
                put("hasWal", targetWal.exists())
                put("hasShm", targetShm.exists())
                val countsObj = JSONObject()
                inspection.tableCounts.forEach { (table, count) ->
                    countsObj.put(table, count)
                }
                put("counts", countsObj)
            }
            val tmpJson = File(targetDir, "$COUNTS_FILE_NAME.tmp")
            tmpJson.writeText(countsJson.toString(2))
            val targetJson = File(targetDir, COUNTS_FILE_NAME)
            if (!tmpJson.renameTo(targetJson)) {
                tmpJson.copyTo(targetJson, overwrite = true)
                tmpJson.delete()
            }

            val countsSummary = inspection.tableCounts.entries.joinToString(",") { "${it.key}=${it.value}" }
            AppDiagnosticsLog.log(
                DiagCategory.METADATA,
                "library_backup_v10_created db=$dbName version=${inspection.userVersion} wal=${targetWal.exists()} shm=${targetShm.exists()} counts={$countsSummary}"
            )
            true
        }.getOrElse { err ->
            AppDiagnosticsLog.log(
                DiagCategory.METADATA,
                "library_backup_v10_failed db=$dbName error=${err.javaClass.simpleName}:${err.message}"
            )
            false
        }
    }

    /**
     * Closes the active Room database, restores the v10 backup files (`pulsewave_db`, `-wal`, `-shm`)
     * back to the app's database directory, logs the restore to Diagnostics, and restarts the app.
     */
    fun restoreV10Backup(
        context: Context,
        dbName: String = DEFAULT_DB_NAME,
        onCloseDatabase: () -> Unit = { PulseWaveDatabase.closeAndResetInstance() },
        onRestartApp: (Context) -> Unit = ::restartApp
    ): Boolean {
        return runCatching {
            val appContext = context.applicationContext ?: context
            val backupDir = backupDirectory(appContext)
            val backupDb = File(backupDir, dbName)
            if (!backupDb.exists() || !backupDb.isFile || backupDb.length() <= 0L) {
                AppDiagnosticsLog.log(
                    DiagCategory.METADATA,
                    "library_backup_v10_restore_failed db=$dbName reason=no_backup"
                )
                return false
            }

            onCloseDatabase()

            val destDb = appContext.getDatabasePath(dbName)
            destDb.parentFile?.mkdirs()

            val destWal = File("${destDb.path}-wal")
            val destShm = File("${destDb.path}-shm")
            val backupWal = File(backupDir, "$dbName-wal")
            val backupShm = File(backupDir, "$dbName-shm")

            backupDb.copyTo(destDb, overwrite = true)

            if (backupWal.exists() && backupWal.isFile) {
                backupWal.copyTo(destWal, overwrite = true)
            } else if (destWal.exists()) {
                destWal.delete()
            }

            if (backupShm.exists() && backupShm.isFile) {
                backupShm.copyTo(destShm, overwrite = true)
            } else if (destShm.exists()) {
                destShm.delete()
            }

            val countsSummary = readBackupCounts(appContext)
                ?.entries
                ?.joinToString(",") { "${it.key}=${it.value}" }
                ?: "unknown"
            AppDiagnosticsLog.log(
                DiagCategory.METADATA,
                "library_backup_v10_restored db=$dbName wal=${backupWal.exists()} shm=${backupShm.exists()} counts={$countsSummary}"
            )

            onRestartApp(appContext)
            true
        }.getOrElse { err ->
            AppDiagnosticsLog.log(
                DiagCategory.METADATA,
                "library_backup_v10_restore_failed db=$dbName error=${err.javaClass.simpleName}:${err.message}"
            )
            false
        }
    }

    fun restartApp(context: Context) {
        val appContext = context.applicationContext ?: context
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
        if (launchIntent != null) {
            launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            )
            appContext.startActivity(launchIntent)
        }
        Process.killProcess(Process.myPid())
    }

    private data class DbInspection(
        val userVersion: Int,
        val tableCounts: Map<String, Long>
    )

    private fun inspectDatabaseReadOnly(dbFile: File): DbInspection {
        val counts = LinkedHashMap<String, Long>()
        var version = 0
        val sqlite = SQLiteDatabase.openDatabase(
            dbFile.path,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
        try {
            sqlite.rawQuery("PRAGMA user_version", null).use { cursor ->
                if (cursor.moveToFirst()) {
                    version = cursor.getInt(0)
                }
            }
            val existingTables = HashSet<String>()
            sqlite.rawQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table'",
                null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    existingTables.add(cursor.getString(0))
                }
            }
            for (table in TRACKED_TABLES) {
                if (table in existingTables) {
                    sqlite.rawQuery("SELECT COUNT(*) FROM `$table`", null).use { cursor ->
                        if (cursor.moveToFirst()) {
                            counts[table] = cursor.getLong(0)
                        }
                    }
                }
            }
        } finally {
            sqlite.close()
        }
        return DbInspection(userVersion = version, tableCounts = counts)
    }
}
