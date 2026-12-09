package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [AnalysisSnapshotEntity::class, ExportedClipEntity::class],
    version = 2,
    exportSchema = false
)
abstract class MotionScanDatabase : RoomDatabase() {
    abstract fun snapshotDao(): AnalysisSnapshotDao
    abstract fun exportedClipDao(): ExportedClipDao

    companion object {
        @Volatile
        private var INSTANCE: MotionScanDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS exported_clips (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        timestampMs INTEGER NOT NULL,
                        fileName TEXT NOT NULL,
                        uriString TEXT NOT NULL,
                        sourceType TEXT NOT NULL,
                        width INTEGER NOT NULL,
                        height INTEGER NOT NULL,
                        frameCount INTEGER NOT NULL,
                        hasAudio INTEGER NOT NULL,
                        isWatermarkFree INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): MotionScanDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MotionScanDatabase::class.java,
                    "motionscan_telemetry.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
