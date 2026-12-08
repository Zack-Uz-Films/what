package com.example.domain.analyzer

import com.example.domain.model.BodyPostureResult
import com.example.domain.model.FaceAnalysisResult
import com.example.domain.model.FingerDetail
import com.example.domain.model.HandShapeResult
import com.example.domain.model.Point3D
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

class BiomechanicsAnalyzer {

    private var prevTimestampMs: Long = 0L
    private var prevTrackedJoints: Map<Int, Point3D> = emptyMap()
    private var smoothedVelocity: Float = 0f
    private var smoothedIntensity: Float = 0f
    private var prevLeftWristY: Float? = null
    private var prevRightWristY: Float? = null
    private var wristWaveOscillations: Int = 0
    private var lastWaveSign: Int = 0

    fun resetMotionTracking() {
        prevTimestampMs = 0L
        prevTrackedJoints = emptyMap()
        smoothedVelocity = 0f
        smoothedIntensity = 0f
        prevLeftWristY = null
        prevRightWristY = null
        wristWaveOscillations = 0
        lastWaveSign = 0
    }

    /**
     * Analyzes 33 full-body MediaPipe Pose Landmarks for posture classification,
     * anatomical joint angles, symmetry score, and inter-frame movement velocity.
     */
    fun analyzeBody(
        landmarks: List<Point3D>,
        worldLandmarks: List<Point3D>,
        timestampMs: Long,
        isStaticImage: Boolean = false
    ): BodyPostureResult? {
        if (landmarks.size < 33) return null

        val pts = if (worldLandmarks.size >= 33) worldLandmarks else landmarks

        val leftElbowAngle = computeVisibleAngle(landmarks, pts, 11, 13, 15)
        val rightElbowAngle = computeVisibleAngle(landmarks, pts, 12, 14, 16)
        val leftShoulderAngle = computeVisibleAngle(landmarks, pts, 13, 11, 23)
        val rightShoulderAngle = computeVisibleAngle(landmarks, pts, 14, 12, 24)
        val leftHipAngle = computeVisibleAngle(landmarks, pts, 11, 23, 25)
        val rightHipAngle = computeVisibleAngle(landmarks, pts, 12, 24, 26)
        val leftKneeAngle = computeVisibleAngle(landmarks, pts, 23, 25, 27)
        val rightKneeAngle = computeVisibleAngle(landmarks, pts, 24, 26, 28)

        // Spine tilt in image plane (0 deg = upright vertical)
        val lShoulder = landmarks[11]
        val rShoulder = landmarks[12]
        val lHip = landmarks[23]
        val rHip = landmarks[24]
        val shoulderMidX = (lShoulder.x + rShoulder.x) * 0.5f
        val shoulderMidY = (lShoulder.y + rShoulder.y) * 0.5f
        val hipMidX = (lHip.x + rHip.x) * 0.5f
        val hipMidY = (lHip.y + rHip.y) * 0.5f
        val dx = shoulderMidX - hipMidX
        val dy = hipMidY - shoulderMidY // upward positive
        val spineTiltDeg = Math.toDegrees(atan2(dx.toDouble(), dy.coerceAtLeast(0.001f).toDouble())).toFloat()

        // Body alignment & symmetry score (0..100)
        val shoulderSlopeDeg = abs(
            Math.toDegrees(
                atan2((rShoulder.y - lShoulder.y).toDouble(), abs(rShoulder.x - lShoulder.x).coerceAtLeast(0.01f).toDouble())
            )
        ).toFloat()
        val hipSlopeDeg = abs(
            Math.toDegrees(
                atan2((rHip.y - lHip.y).toDouble(), abs(rHip.x - lHip.x).coerceAtLeast(0.01f).toDouble())
            )
        ).toFloat()
        val symmetryPenalty = (shoulderSlopeDeg * 2.1f + hipSlopeDeg * 2.1f + abs(spineTiltDeg) * 0.7f)
        val symmetryScore = (100f - symmetryPenalty).roundToInt().coerceIn(15, 100)

        // Motion velocity & state across frames
        var motionState = "Statik tahlil"
        var motionIntensity = 0f
        var velocityNormPerSec = 0f

        if (!isStaticImage) {
            val trackedIndices = listOf(0, 11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28)
            val currentMap = trackedIndices.associateWith { landmarks[it] }
            if (prevTimestampMs in 1 until timestampMs && prevTrackedJoints.isNotEmpty()) {
                val dtSec = ((timestampMs - prevTimestampMs) / 1000f).coerceIn(0.01f, 0.5f)
                var totalDisp = 0f
                var count = 0
                for (idx in trackedIndices) {
                    val prev = prevTrackedJoints[idx] ?: continue
                    val curr = currentMap[idx] ?: continue
                    if (curr.visibility > 0.45f && prev.visibility > 0.45f) {
                        totalDisp += hypot(curr.x - prev.x, curr.y - prev.y)
                        count++
                    }
                }
                val rawVel = if (count > 0) (totalDisp / count) / dtSec else 0f
                smoothedVelocity = smoothedVelocity * 0.65f + rawVel * 0.35f
                velocityNormPerSec = smoothedVelocity
                motionIntensity = (smoothedVelocity / 0.85f).coerceIn(0f, 1f)
                smoothedIntensity = smoothedIntensity * 0.6f + motionIntensity * 0.4f

                // Track oscillatory wrist waving
                val currRW = landmarks[16].y
                val prevRW = prevRightWristY
                if (prevRW != null && landmarks[16].y < landmarks[12].y) {
                    val diff = currRW - prevRW
                    val sign = when {
                        diff > 0.012f -> 1
                        diff < -0.012f -> -1
                        else -> 0
                    }
                    if (sign != 0 && sign != lastWaveSign) {
                        wristWaveOscillations = (wristWaveOscillations + 1).coerceAtMost(10)
                        lastWaveSign = sign
                    }
                } else {
                    wristWaveOscillations = (wristWaveOscillations - 1).coerceAtLeast(0)
                }
                prevRightWristY = currRW
                prevLeftWristY = landmarks[15].y
            }
            prevTimestampMs = timestampMs
            prevTrackedJoints = currentMap

            motionState = when {
                wristWaveOscillations >= 3 && smoothedIntensity > 0.14f -> "Qo'l silkitish"
                smoothedIntensity < 0.07f -> "Sokin (Barqaror)"
                smoothedIntensity < 0.24f -> "Yengil harakat"
                smoothedIntensity < 0.55f -> "Faol harakat"
                else -> "Tezkor siljish"
            }
        }

        // Accurate Posture / Shape classification
        val lWrist = landmarks[15]
        val rWrist = landmarks[16]
        val nose = landmarks[0]
        val lAnkle = landmarks[27]
        val rAnkle = landmarks[28]

        val leftArmUp = lWrist.visibility > 0.4f && lWrist.y < lShoulder.y - 0.08f
        val rightArmUp = rWrist.visibility > 0.4f && rWrist.y < rShoulder.y - 0.08f
        val leftArmHigh = lWrist.visibility > 0.4f && lWrist.y < nose.y
        val rightArmHigh = rWrist.visibility > 0.4f && rWrist.y < nose.y

        val avgKnee = listOfNotNull(leftKneeAngle, rightKneeAngle).average().takeIf { !it.isNaN() }?.toFloat()
        val avgHip = listOfNotNull(leftHipAngle, rightHipAngle).average().takeIf { !it.isNaN() }?.toFloat()
        val kneesVisible = lAnkle.visibility > 0.35f && rAnkle.visibility > 0.35f

        val (postureName, confidence) = when {
            abs(spineTiltDeg) > 62f -> "Gorizontal / Planka" to 0.91f
            (leftShoulderAngle ?: 0f) in 68f..118f &&
                (rightShoulderAngle ?: 0f) in 68f..118f &&
                (leftElbowAngle ?: 0f) > 140f &&
                (rightElbowAngle ?: 0f) > 140f -> "T-shakl (T-Pose)" to 0.95f
            leftArmHigh && rightArmHigh -> "Qo'llar yuqorida (Y-shakl)" to 0.94f
            kneesVisible && avgKnee != null && avgKnee < 118f && (avgHip ?: 180f) < 125f ->
                "Cho'nqayish (Squat)" to 0.92f
            kneesVisible && avgKnee != null && avgKnee in 75f..135f && (avgHip ?: 180f) in 70f..130f ->
                "O'tirgan holat" to 0.87f
            kneesVisible && abs(lAnkle.y - rAnkle.y) > 0.14f ->
                "Bir oyoqda muvozanat" to 0.88f
            spineTiltDeg > 16f -> "Chapga egilish" to 0.89f
            spineTiltDeg < -16f -> "O'ngga egilish" to 0.89f
            leftArmUp && !rightArmUp -> "Chap qo'l ko'tarilgan" to 0.90f
            rightArmUp && !leftArmUp -> "O'ng qo'l ko'tarilgan" to 0.90f
            leftArmUp && rightArmUp -> "Ikki qo'l ko'tarilgan" to 0.90f
            symmetryScore >= 85 -> "Tik va muvozanatli" to 0.94f
            else -> "Erkin tik holat" to 0.84f
        }

        return BodyPostureResult(
            postureName = postureName,
            confidence = confidence,
            symmetryScore = symmetryScore,
            spineTiltDegrees = spineTiltDeg,
            leftElbowAngle = leftElbowAngle,
            rightElbowAngle = rightElbowAngle,
            leftShoulderAngle = leftShoulderAngle,
            rightShoulderAngle = rightShoulderAngle,
            leftKneeAngle = leftKneeAngle,
            rightKneeAngle = rightKneeAngle,
            leftHipAngle = leftHipAngle,
            rightHipAngle = rightHipAngle,
            motionState = motionState,
            motionIntensity = if (isStaticImage) 0f else smoothedIntensity,
            velocityNormPerSec = velocityNormPerSec
        )
    }

    /**
     * High-precision 21-point hand & palm shape classifier.
     * Uses all 21 landmarks (0=Wrist, 1..4=Thumb, 5..8=Index, 9..12=Middle, 13..16=Ring, 17..20=Pinky)
     * with scale-invariant curl angles and palm normal orientation.
     */
    fun analyzeHand(
        landmarks: List<Point3D>,
        worldLandmarks: List<Point3D>,
        handedness: String
    ): HandShapeResult {
        val pts = if (worldLandmarks.size >= 21) worldLandmarks else landmarks
        val wrist = pts[0]
        val indexMcp = pts[5]
        val middleMcp = pts[9]
        val pinkyMcp = pts[17]

        val palmScale = dist3D(wrist, middleMcp).coerceAtLeast(0.01f)

        // Thumb analysis (1-2-3-4)
        val thumbAngle = angle3D(pts[2], pts[3], pts[4])
        val thumbTipToPinkyMcp = dist3D(pts[4], pinkyMcp) / palmScale
        val thumbTipToIndexMcp = dist3D(pts[4], indexMcp) / palmScale
        val thumbExtended = thumbAngle > 142f && thumbTipToPinkyMcp > 0.92f && thumbTipToIndexMcp > 0.55f

        // Index (5-6-7-8), Middle (9-10-11-12), Ring (13-14-15-16), Pinky (17-18-19-20)
        val fingerSpecs = listOf(
            Triple("Ko'rsatkich", intArrayOf(5, 6, 7, 8), 145f),
            Triple("O'rta", intArrayOf(9, 10, 11, 12), 145f),
            Triple("Nomsiz", intArrayOf(13, 14, 15, 16), 145f),
            Triple("Jimjiloq", intArrayOf(17, 18, 19, 20), 142f)
        )

        val fingerDetails = mutableListOf(
            FingerDetail(
                name = "Bosh barmoq",
                isExtended = thumbExtended,
                curlAngleDegrees = thumbAngle
            )
        )

        for ((name, idx, threshold) in fingerSpecs) {
            val mcp = pts[idx[0]]
            val pip = pts[idx[1]]
            val dip = pts[idx[2]]
            val tip = pts[idx[3]]
            val pipAngle = angle3D(mcp, pip, dip)
            val dipAngle = angle3D(pip, dip, tip)
            val avgAngle = (pipAngle + dipAngle) * 0.5f
            val tipDist = dist3D(wrist, tip)
            val pipDist = dist3D(wrist, pip)
            val isExt = avgAngle > threshold && tipDist > pipDist * 1.12f
            fingerDetails.add(
                FingerDetail(
                    name = name,
                    isExtended = isExt,
                    curlAngleDegrees = avgAngle
                )
            )
        }

        val thumb = fingerDetails[0].isExtended
        val index = fingerDetails[1].isExtended
        val middle = fingerDetails[2].isExtended
        val ring = fingerDetails[3].isExtended
        val pinky = fingerDetails[4].isExtended
        val extendedCount = fingerDetails.count { it.isExtended }

        // Distance between thumb tip (4) and index tip (8) normalized to palm scale
        val pinchRatio = dist3D(pts[4], pts[8]) / palmScale
        // Spread angle between index (5->8) and middle (9->12)
        val spreadDeg = vectorAngle2D(
            landmarks[8].x - landmarks[5].x, landmarks[8].y - landmarks[5].y,
            landmarks[12].x - landmarks[9].x, landmarks[12].y - landmarks[9].y
        )

        // Palm facing estimation via 2D cross product of (indexMcp - wrist) x (pinkyMcp - wrist)
        val v1x = landmarks[5].x - landmarks[0].x
        val v1y = landmarks[5].y - landmarks[0].y
        val v2x = landmarks[17].x - landmarks[0].x
        val v2y = landmarks[17].y - landmarks[0].y
        val crossZ = v1x * v2y - v1y * v2x
        val palmArea = abs(crossZ) / (hypot(v1x, v1y) * hypot(v2x, v2y)).coerceAtLeast(0.001f)
        val palmOrientation = when {
            palmArea < 0.22f -> "Yon tomon"
            (handedness == "Right" && crossZ > 0f) || (handedness == "Left" && crossZ < 0f) ->
                "Kaft oldinga"
            else -> "Kaft orqaga"
        }

        val (gestureName, confidence) = when {
            pinchRatio < 0.34f && middle && ring && pinky -> "OK belgisi (Halqa)" to 0.95f
            pinchRatio < 0.28f && !middle && !ring && !pinky -> "Chimchilash (Pinch)" to 0.91f
            extendedCount == 5 -> "Ochiq kaft (5 barmoq)" to 0.97f
            extendedCount == 0 -> "Musht (Yopiq kaft)" to 0.96f
            thumb && !index && !middle && !ring && !pinky -> {
                if (landmarks[4].y < landmarks[2].y) "Bosh barmoq yuqoriga" to 0.94f
                else "Bosh barmoq pastga" to 0.92f
            }
            !thumb && index && !middle && !ring && !pinky -> "Ko'rsatish (1 barmoq)" to 0.95f
            index && middle && !ring && !pinky -> {
                if (spreadDeg > 14f) "G'alaba / V-belgi" to 0.95f
                else "Ikki barmoq (Birga)" to 0.91f
            }
            thumb && !index && !middle && !ring && pinky -> "Shaka / Qo'ng'iroq" to 0.94f
            !thumb && index && !middle && !ring && pinky -> "Rok / Shox belgisi" to 0.93f
            index && middle && ring && !pinky -> "Uch barmoq" to 0.93f
            !thumb && index && middle && ring && pinky -> "To'rt barmoq" to 0.94f
            else -> "Kaft shakli ($extendedCount/5 barmoq)" to 0.85f
        }

        return HandShapeResult(
            gestureName = gestureName,
            confidence = confidence,
            extendedCount = extendedCount,
            fingers = fingerDetails,
            palmOrientation = palmOrientation,
            fingerSpreadDegrees = spreadDeg
        )
    }

    /**
     * Analyzes 478 facial mesh landmarks for head orientation (Yaw, Pitch, Roll) and expression.
     */
    fun analyzeFace(landmarks: List<Point3D>): FaceAnalysisResult? {
        if (landmarks.size < 468) return null
        val noseTip = landmarks[1]
        val leftEyeOuter = landmarks[33]
        val rightEyeOuter = landmarks[263]
        val upperLip = landmarks[13]
        val lowerLip = landmarks[14]
        val leftMouth = landmarks[61]
        val rightMouth = landmarks[291]
        val forehead = landmarks[10]
        val chin = landmarks[152]

        val eyeMidX = (leftEyeOuter.x + rightEyeOuter.x) * 0.5f
        val eyeMidY = (leftEyeOuter.y + rightEyeOuter.y) * 0.5f
        val eyeDist = hypot(rightEyeOuter.x - leftEyeOuter.x, rightEyeOuter.y - leftEyeOuter.y).coerceAtLeast(0.01f)
        val faceHeight = hypot(chin.x - forehead.x, chin.y - forehead.y).coerceAtLeast(0.01f)

        val rollDeg = Math.toDegrees(
            atan2((rightEyeOuter.y - leftEyeOuter.y).toDouble(), (rightEyeOuter.x - leftEyeOuter.x).toDouble())
        ).toFloat()
        val yawDeg = ((noseTip.x - eyeMidX) / eyeDist) * 75f
        val pitchDeg = (((noseTip.y - eyeMidY) / faceHeight) - 0.22f) * 90f

        val mouthOpenRatio = (hypot(lowerLip.x - upperLip.x, lowerLip.y - upperLip.y) / faceHeight)
        val mouthWidthRatio = (hypot(rightMouth.x - leftMouth.x, rightMouth.y - leftMouth.y) / eyeDist)

        val expression = when {
            mouthOpenRatio > 0.085f -> "Og'iz ochiq"
            mouthWidthRatio > 0.72f -> "Tabassum"
            else -> "Neytral"
        }

        return FaceAnalysisResult(
            landmarks = landmarks,
            headYawDegrees = yawDeg.coerceIn(-60f, 60f),
            headPitchDegrees = pitchDeg.coerceIn(-45f, 45f),
            headRollDegrees = rollDeg.coerceIn(-45f, 45f),
            mouthOpenRatio = mouthOpenRatio,
            expressionLabel = expression
        )
    }

    private fun computeVisibleAngle(
        visLandmarks: List<Point3D>,
        geomLandmarks: List<Point3D>,
        a: Int,
        b: Int,
        c: Int
    ): Float? {
        if (visLandmarks[a].visibility < 0.35f ||
            visLandmarks[b].visibility < 0.35f ||
            visLandmarks[c].visibility < 0.35f
        ) {
            return null
        }
        return angle3D(geomLandmarks[a], geomLandmarks[b], geomLandmarks[c])
    }

    private fun angle3D(a: Point3D, b: Point3D, c: Point3D): Float {
        val bax = a.x - b.x
        val bay = a.y - b.y
        val baz = a.z - b.z
        val bcx = c.x - b.x
        val bcy = c.y - b.y
        val bcz = c.z - b.z
        val dot = bax * bcx + bay * bcy + baz * bcz
        val magA = sqrt(bax * bax + bay * bay + baz * baz).coerceAtLeast(1e-6f)
        val magC = sqrt(bcx * bcx + bcy * bcy + bcz * bcz).coerceAtLeast(1e-6f)
        val cos = (dot / (magA * magC)).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cos.toDouble())).toFloat()
    }

    private fun dist3D(a: Point3D, b: Point3D): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private fun vectorAngle2D(ax: Float, ay: Float, bx: Float, by: Float): Float {
        val magA = hypot(ax, ay).coerceAtLeast(1e-6f)
        val magB = hypot(bx, by).coerceAtLeast(1e-6f)
        val cos = ((ax * bx + ay * by) / (magA * magB)).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cos.toDouble())).toFloat()
    }
}
