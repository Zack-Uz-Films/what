package com.example.domain.model

enum class TrackingMode(
    val label: String,
    val maxLandmarks: Int,
    val enablePose: Boolean,
    val enableHands: Boolean,
    val enableFace: Boolean
) {
    HOLISTIC(
        label = "To'liq (553)",
        maxLandmarks = 553,
        enablePose = true,
        enableHands = true,
        enableFace = true
    ),
    BODY_AND_HANDS(
        label = "Tana + Kaft (75)",
        maxLandmarks = 75,
        enablePose = true,
        enableHands = true,
        enableFace = false
    ),
    HANDS_ONLY(
        label = "Kaft (42)",
        maxLandmarks = 42,
        enablePose = false,
        enableHands = true,
        enableFace = false
    ),
    BODY_ONLY(
        label = "Tana (33)",
        maxLandmarks = 33,
        enablePose = true,
        enableHands = false,
        enableFace = false
    )
}

data class Point3D(
    val x: Float,
    val y: Float,
    val z: Float,
    val visibility: Float = 1f
)

data class FingerDetail(
    val name: String,
    val isExtended: Boolean,
    val curlAngleDegrees: Float
)

data class HandShapeResult(
    val gestureName: String,
    val confidence: Float,
    val extendedCount: Int,
    val fingers: List<FingerDetail>,
    val palmOrientation: String,
    val fingerSpreadDegrees: Float
)

data class HandDetection(
    val handedness: String,
    val handednessLabelUz: String,
    val confidence: Float,
    val landmarks: List<Point3D>,
    val worldLandmarks: List<Point3D>,
    val shape: HandShapeResult
)

data class BodyPostureResult(
    val postureName: String,
    val confidence: Float,
    val symmetryScore: Int,
    val spineTiltDegrees: Float,
    val leftElbowAngle: Float?,
    val rightElbowAngle: Float?,
    val leftShoulderAngle: Float?,
    val rightShoulderAngle: Float?,
    val leftKneeAngle: Float?,
    val rightKneeAngle: Float?,
    val leftHipAngle: Float?,
    val rightHipAngle: Float?,
    val motionState: String,
    val motionIntensity: Float,
    val velocityNormPerSec: Float
)

data class FaceAnalysisResult(
    val landmarks: List<Point3D>,
    val headYawDegrees: Float,
    val headPitchDegrees: Float,
    val headRollDegrees: Float,
    val mouthOpenRatio: Float,
    val expressionLabel: String
)

data class MotionTrailPoint(
    val x: Float,
    val y: Float,
    val timestampMs: Long
)

data class HolisticFrameResult(
    val timestampMs: Long,
    val imageWidth: Int,
    val imageHeight: Int,
    val isMirrored: Boolean,
    val poseLandmarks: List<Point3D> = emptyList(),
    val poseWorldLandmarks: List<Point3D> = emptyList(),
    val hands: List<HandDetection> = emptyList(),
    val face: FaceAnalysisResult? = null,
    val bodyPosture: BodyPostureResult? = null,
    val inferenceTimeMs: Long = 0L,
    val totalLandmarksCount: Int = 0
)
