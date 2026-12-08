package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "analysis_snapshots")
data class AnalysisSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val source: String,
    val trackingModeLabel: String,
    val totalLandmarks: Int,
    val bodyPosture: String,
    val symmetryScore: Int,
    val spineTiltDeg: Float,
    val motionState: String,
    val motionIntensity: Float,
    val leftHandShape: String,
    val rightHandShape: String,
    val leftElbowDeg: Float?,
    val rightElbowDeg: Float?,
    val leftKneeDeg: Float?,
    val rightKneeDeg: Float?,
    val faceExpression: String?
)
