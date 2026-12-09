package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "exported_clips")
data class ExportedClipEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val fileName: String,
    val uriString: String,
    val sourceType: String,
    val width: Int,
    val height: Int,
    val frameCount: Int,
    val hasAudio: Boolean,
    val isWatermarkFree: Boolean
)
