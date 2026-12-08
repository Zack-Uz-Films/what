package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [AnalysisSnapshotEntity::class],
    version = 1,
    exportSchema = false
)
abstract class MotionScanDatabase : RoomDatabase() {
    abstract fun snapshotDao(): AnalysisSnapshotDao

    companion object {
        @Volatile
        private var INSTANCE: MotionScanDatabase? = null

        fun getInstance(context: Context): MotionScanDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MotionScanDatabase::class.java,
                    "motionscan_telemetry.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
