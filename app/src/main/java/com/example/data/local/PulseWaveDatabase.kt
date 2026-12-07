package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        FavoriteTrackEntity::class,
        EqPresetEntity::class,
        ImportedTrackEntity::class,
        DownloadRecordEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PulseWaveDatabase : RoomDatabase() {
    abstract fun musicDao(): MusicDao

    companion object {
        @Volatile
        private var INSTANCE: PulseWaveDatabase? = null

        fun getInstance(context: Context): PulseWaveDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PulseWaveDatabase::class.java,
                    "pulsewave_db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
