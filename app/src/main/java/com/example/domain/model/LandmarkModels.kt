package com.example.domain.model

import android.graphics.Bitmap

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

enum class SpeedPreset(
    val label: String,
    val analysisWidth: Int,
    val analysisHeight: Int,
    val poseModelAsset: String,
    val preferGpu: Boolean
) {
    FAST(
        label = "Tez (GPU)",
        analysisWidth = 320,
        analysisHeight = 240,
        poseModelAsset = "pose_landmarker_lite.task",
        preferGpu = true
    ),
    ACCURATE(
        label = "Aniq (Full)",
        analysisWidth = 480,
        analysisHeight = 360,
        poseModelAsset = "pose_landmarker_full.task",
        preferGpu = false
    )
}

enum class ArEffectType(val label: String) {
    NONE("Oddiy"),
    CYBER_VISOR("Kiber Ko'zoynak"),
    NEON_CROWN_WINGS("Toj + Qanot"),
    HAND_AURA("Kaft Energiyasi"),
    HOLO_FACE_MASK("3D Yuz To'ri"),
    LASER_BEAMS("Lazer Nigoh"),
    ANIME_SPARKLE("Anime Yulduzcha")
}

enum class PresetAvatar(val label: String) {
    CYBER_HERO("Kiber"),
    ANIME_PILOT("Anime"),
    GOLDEN_KNIGHT("Ritsar")
}

enum class ActorReplaceMode(val label: String) {
    AUTO("Avto"),
    FULL_PERSON("To'liq Shaxs"),
    HEAD_FACE_SWAP("Yuz + Bosh")
}

enum class VirtualBackgroundType(val label: String) {
    NONE("Tabiiy fon"),
    NEON_STUDIO("Neon Studiya"),
    COSMOS_NEBULA("Kosmos"),
    CYBER_MATRIX("Kiber Grid"),
    CUSTOM_PHOTO("Rasm Foni")
}

enum class CinemaCameraEffect(val label: String) {
    NONE("Oddiy"),
    HANDHELD("Handheld"),
    CRASH_ZOOM("Crash Zoom"),
    ORBIT_SWAY("Orbit Sway")
}

enum class FilmLutFilter(val label: String) {
    NONE("Tabiiy"),
    TEAL_ORANGE("Teal & Orange"),
    CYBERPUNK("Kiberpunk"),
    RETRO_VHS("Retro VHS"),
    NOIR("Noir Oq-Qora")
}

enum class VoiceFilterEffect(val label: String) {
    NONE("Asl Ovoz"),
    DEEP_BASS("Deep Bass"),
    ROBOT("Robot"),
    ECHO("Studio Exo")
}

enum class ReelsTemplate(
    val label: String,
    val aspect916: Boolean,
    val splitDuet: Boolean,
    val defaultAr: ArEffectType?,
    val beforeAfterWipe: Boolean = false
) {
    STANDARD(
        label = "Asl o'lcham",
        aspect916 = false,
        splitDuet = false,
        defaultAr = null
    ),
    REELS_9_16(
        label = "Reels 9:16",
        aspect916 = true,
        splitDuet = false,
        defaultAr = null
    ),
    CYBER_DUET(
        label = "Duet 9:16",
        aspect916 = true,
        splitDuet = true,
        defaultAr = null
    ),
    BEFORE_AFTER_WIPE(
        label = "Before / After",
        aspect916 = true,
        splitDuet = false,
        defaultAr = null,
        beforeAfterWipe = true
    ),
    VIRAL_CHALLENGE(
        label = "Trend Toj 9:16",
        aspect916 = true,
        splitDuet = false,
        defaultAr = ArEffectType.NEON_CROWN_WINGS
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

data class FaceBlendshapes(
    val jawOpen: Float = 0f,
    val mouthSmileLeft: Float = 0f,
    val mouthSmileRight: Float = 0f,
    val eyeBlinkLeft: Float = 0f,
    val eyeBlinkRight: Float = 0f,
    val browInnerUp: Float = 0f,
    val mouthPucker: Float = 0f,
    val cheekPuff: Float = 0f
) {
    val avgSmile: Float get() = (mouthSmileLeft + mouthSmileRight) * 0.5f
}

data class FaceAnalysisResult(
    val landmarks: List<Point3D>,
    val headYawDegrees: Float,
    val headPitchDegrees: Float,
    val headRollDegrees: Float,
    val mouthOpenRatio: Float,
    val expressionLabel: String,
    val blendshapes: FaceBlendshapes? = null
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
    val foregroundCutout: Bitmap? = null,
    val inferenceTimeMs: Long = 0L,
    val totalLandmarksCount: Int = 0,
    val activeDelegateLabel: String = "CPU"
)
