package com.example.domain.puppet

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.example.domain.model.FaceBlendshapes
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.Point3D
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class PuppetAnchorPoint(
    val x: Float,
    val y: Float
)

data class PuppetTargetModel(
    val bitmap: Bitmap,
    val faceCenter: PuppetAnchorPoint,
    val faceWidth: Float,
    val faceHeight: Float,
    val leftEye: PuppetAnchorPoint,
    val rightEye: PuppetAnchorPoint,
    val leftBrow: PuppetAnchorPoint,
    val rightBrow: PuppetAnchorPoint,
    val mouthCenter: PuppetAnchorPoint,
    val mouthLeft: PuppetAnchorPoint,
    val mouthRight: PuppetAnchorPoint,
    val chin: PuppetAnchorPoint,
    val leftShoulder: PuppetAnchorPoint?,
    val rightShoulder: PuppetAnchorPoint?,
    val leftWrist: PuppetAnchorPoint?,
    val rightWrist: PuppetAnchorPoint?,
    val baseYawDeg: Float,
    val basePitchDeg: Float,
    val baseRollDeg: Float,
    val hasDetectedFace: Boolean,
    val segmentedCutout: Bitmap? = null,
    val leftElbow: PuppetAnchorPoint? = null,
    val rightElbow: PuppetAnchorPoint? = null,
    val leftHip: PuppetAnchorPoint? = null,
    val rightHip: PuppetAnchorPoint? = null,
    val leftKnee: PuppetAnchorPoint? = null,
    val rightKnee: PuppetAnchorPoint? = null,
    val leftAnkle: PuppetAnchorPoint? = null,
    val rightAnkle: PuppetAnchorPoint? = null,
    val hasFullBody: Boolean = false,
    val faceOvalContour: List<PuppetAnchorPoint> = emptyList()
)

data class MotionDriveSignal(
    val yawDeltaDeg: Float = 0f,
    val pitchDeltaDeg: Float = 0f,
    val rollDeltaDeg: Float = 0f,
    val jawOpen: Float = 0f,
    val smile: Float = 0f,
    val blinkLeft: Float = 0f,
    val blinkRight: Float = 0f,
    val browLift: Float = 0f,
    val torsoLeanX: Float = 0f,
    val torsoLiftY: Float = 0f,
    val leftArmDeltaX: Float = 0f,
    val leftArmDeltaY: Float = 0f,
    val rightArmDeltaX: Float = 0f,
    val rightArmDeltaY: Float = 0f
)

class MotionPuppetWarper {

    private var smoothedSignal = MotionDriveSignal()
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun resetSmoothing() {
        smoothedSignal = MotionDriveSignal()
    }

    fun buildTargetModel(
        bitmap: Bitmap,
        result: HolisticFrameResult
    ): PuppetTargetModel {
        val faceLm = result.face?.landmarks.orEmpty()
        val hasFace = faceLm.size >= 468

        val faceCenter: PuppetAnchorPoint
        val faceWidth: Float
        val faceHeight: Float
        val leftEye: PuppetAnchorPoint
        val rightEye: PuppetAnchorPoint
        val leftBrow: PuppetAnchorPoint
        val rightBrow: PuppetAnchorPoint
        val mouthCenter: PuppetAnchorPoint
        val mouthLeft: PuppetAnchorPoint
        val mouthRight: PuppetAnchorPoint
        val chin: PuppetAnchorPoint

        if (hasFace) {
            val nose = faceLm[1]
            val lEye = faceLm[159]
            val rEye = faceLm[386]
            val lBrow = faceLm[105]
            val rBrow = faceLm[334]
            val lCheek = faceLm[234]
            val rCheek = faceLm[454]
            val forehead = faceLm[10]
            val chinPt = faceLm[152]
            val mLeft = faceLm[61]
            val mRight = faceLm[291]
            val upperLip = faceLm[13]
            val lowerLip = faceLm[14]

            faceCenter = PuppetAnchorPoint(nose.x, nose.y)
            faceWidth = hypot(rCheek.x - lCheek.x, rCheek.y - lCheek.y).coerceIn(0.10f, 0.75f)
            faceHeight = hypot(chinPt.x - forehead.x, chinPt.y - forehead.y).coerceIn(0.12f, 0.85f)
            leftEye = PuppetAnchorPoint(lEye.x, lEye.y)
            rightEye = PuppetAnchorPoint(rEye.x, rEye.y)
            leftBrow = PuppetAnchorPoint(lBrow.x, lBrow.y)
            rightBrow = PuppetAnchorPoint(rBrow.x, rBrow.y)
            mouthCenter = PuppetAnchorPoint((upperLip.x + lowerLip.x) * 0.5f, (upperLip.y + lowerLip.y) * 0.5f)
            mouthLeft = PuppetAnchorPoint(mLeft.x, mLeft.y)
            mouthRight = PuppetAnchorPoint(mRight.x, mRight.y)
            chin = PuppetAnchorPoint(chinPt.x, chinPt.y)
        } else {
            // Fallback centered portrait proportions if face mesh is absent
            val pose = result.poseLandmarks
            val cx = if (pose.isNotEmpty()) pose[0].x else 0.5f
            val cy = if (pose.isNotEmpty()) pose[0].y else 0.36f
            faceCenter = PuppetAnchorPoint(cx, cy)
            faceWidth = 0.28f
            faceHeight = 0.34f
            leftEye = PuppetAnchorPoint(cx - 0.06f, cy - 0.05f)
            rightEye = PuppetAnchorPoint(cx + 0.06f, cy - 0.05f)
            leftBrow = PuppetAnchorPoint(cx - 0.06f, cy - 0.09f)
            rightBrow = PuppetAnchorPoint(cx + 0.06f, cy - 0.09f)
            mouthCenter = PuppetAnchorPoint(cx, cy + 0.08f)
            mouthLeft = PuppetAnchorPoint(cx - 0.05f, cy + 0.08f)
            mouthRight = PuppetAnchorPoint(cx + 0.05f, cy + 0.08f)
            chin = PuppetAnchorPoint(cx, cy + 0.16f)
        }

        val pose = result.poseLandmarks
        fun posePt(idx: Int): PuppetAnchorPoint? =
            pose.getOrNull(idx)?.takeIf { it.visibility > 0.35f }?.let { PuppetAnchorPoint(it.x, it.y) }

        val lShoulder = posePt(11)
        val rShoulder = posePt(12)
        val lHip = posePt(23)
        val rHip = posePt(24)
        val lKnee = posePt(25)
        val rKnee = posePt(26)
        val hasFullBody = lShoulder != null && rShoulder != null &&
            lHip != null && rHip != null && (lKnee != null || rKnee != null)

        val faceOvalContour = if (hasFace) {
            FACE_OVAL_INDICES.mapNotNull { idx ->
                faceLm.getOrNull(idx)?.let { PuppetAnchorPoint(it.x, it.y) }
            }
        } else {
            emptyList()
        }

        return PuppetTargetModel(
            bitmap = bitmap,
            faceCenter = faceCenter,
            faceWidth = faceWidth,
            faceHeight = faceHeight,
            leftEye = leftEye,
            rightEye = rightEye,
            leftBrow = leftBrow,
            rightBrow = rightBrow,
            mouthCenter = mouthCenter,
            mouthLeft = mouthLeft,
            mouthRight = mouthRight,
            chin = chin,
            leftShoulder = lShoulder,
            rightShoulder = rShoulder,
            leftWrist = posePt(15),
            rightWrist = posePt(16),
            baseYawDeg = result.face?.headYawDegrees ?: 0f,
            basePitchDeg = result.face?.headPitchDegrees ?: 0f,
            baseRollDeg = result.face?.headRollDegrees ?: 0f,
            hasDetectedFace = hasFace,
            segmentedCutout = result.foregroundCutout,
            leftElbow = posePt(13),
            rightElbow = posePt(14),
            leftHip = lHip,
            rightHip = rHip,
            leftKnee = lKnee,
            rightKnee = rKnee,
            leftAnkle = posePt(27),
            rightAnkle = posePt(28),
            hasFullBody = hasFullBody,
            faceOvalContour = faceOvalContour
        )
    }

    fun extractDriveSignal(
        drivingFrame: HolisticFrameResult,
        target: PuppetTargetModel,
        referenceFrame: HolisticFrameResult? = null,
        smoothingAlpha: Float = 0.45f
    ): MotionDriveSignal {
        val raw = computeRawSignal(drivingFrame, target, referenceFrame)
        val a = smoothingAlpha.coerceIn(0.05f, 1f)
        val inv = 1f - a
        smoothedSignal = MotionDriveSignal(
            yawDeltaDeg = smoothedSignal.yawDeltaDeg * inv + raw.yawDeltaDeg * a,
            pitchDeltaDeg = smoothedSignal.pitchDeltaDeg * inv + raw.pitchDeltaDeg * a,
            rollDeltaDeg = smoothedSignal.rollDeltaDeg * inv + raw.rollDeltaDeg * a,
            jawOpen = smoothedSignal.jawOpen * inv + raw.jawOpen * a,
            smile = smoothedSignal.smile * inv + raw.smile * a,
            blinkLeft = smoothedSignal.blinkLeft * inv + raw.blinkLeft * a,
            blinkRight = smoothedSignal.blinkRight * inv + raw.blinkRight * a,
            browLift = smoothedSignal.browLift * inv + raw.browLift * a,
            torsoLeanX = smoothedSignal.torsoLeanX * inv + raw.torsoLeanX * a,
            torsoLiftY = smoothedSignal.torsoLiftY * inv + raw.torsoLiftY * a,
            leftArmDeltaX = smoothedSignal.leftArmDeltaX * inv + raw.leftArmDeltaX * a,
            leftArmDeltaY = smoothedSignal.leftArmDeltaY * inv + raw.leftArmDeltaY * a,
            rightArmDeltaX = smoothedSignal.rightArmDeltaX * inv + raw.rightArmDeltaX * a,
            rightArmDeltaY = smoothedSignal.rightArmDeltaY * inv + raw.rightArmDeltaY * a
        )
        return smoothedSignal
    }

    fun renderWarpedPuppet(
        canvas: Canvas,
        canvasWidth: Float,
        canvasHeight: Float,
        target: PuppetTargetModel,
        signal: MotionDriveSignal,
        cropToFill: Boolean = true
    ) {
        if (canvasWidth <= 0f || canvasHeight <= 0f) return
        val bmp = target.bitmap
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f) return

        val scale = if (cropToFill) {
            max(canvasWidth / bw, canvasHeight / bh)
        } else {
            min(canvasWidth / bw, canvasHeight / bh)
        }
        val drawW = bw * scale
        val drawH = bh * scale
        val left = (canvasWidth - drawW) * 0.5f
        val top = (canvasHeight - drawH) * 0.5f

        val destRect = RectF(left, top, left + drawW, top + drawH)
        val verts = buildDeformedMesh(
            rect = destRect,
            target = target,
            signal = signal
        )

        canvas.drawBitmapMesh(
            bmp,
            MESH_COLS,
            MESH_ROWS,
            verts,
            0,
            null,
            0,
            bitmapPaint
        )
        drawDynamicMouthCavityFromVerts(canvas, verts, MESH_COLS, MESH_ROWS, target, signal)
    }

    companion object {
        const val MESH_COLS = 36
        const val MESH_ROWS = 36

        // Standard 36-point MediaPipe FaceMesh outer face oval boundary (clockwise from forehead top)
        val FACE_OVAL_INDICES = listOf(
            10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288,
            397, 365, 379, 378, 400, 377, 152, 148, 176, 149, 150, 136,
            172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109
        )

        fun computeRawSignal(
            driving: HolisticFrameResult,
            target: PuppetTargetModel,
            reference: HolisticFrameResult? = null
        ): MotionDriveSignal {
            val mirrorSign = if (driving.isMirrored) -1f else 1f
            val face = driving.face
            val refFace = reference?.face
            val bs: FaceBlendshapes? = face?.blendshapes

            val refYaw = refFace?.headYawDegrees ?: target.baseYawDeg
            val refPitch = refFace?.headPitchDegrees ?: target.basePitchDeg
            val refRoll = refFace?.headRollDegrees ?: target.baseRollDeg

            val rawYaw = ((face?.headYawDegrees ?: refYaw) - refYaw) * mirrorSign
            val rawPitch = (face?.headPitchDegrees ?: refPitch) - refPitch
            val rawRoll = ((face?.headRollDegrees ?: refRoll) - refRoll) * mirrorSign

            val geoJaw = (((face?.mouthOpenRatio ?: 0.02f) - 0.038f) * 4.4f).coerceIn(0f, 1f)
            val jawOpen = maxOf((bs?.jawOpen ?: 0f) * 1.10f, geoJaw).coerceIn(0f, 1f)
            val smile = (bs?.avgSmile ?: 0f).coerceIn(0f, 1f)
            val blinkL = if (driving.isMirrored) (bs?.eyeBlinkRight ?: 0f) else (bs?.eyeBlinkLeft ?: 0f)
            val blinkR = if (driving.isMirrored) (bs?.eyeBlinkLeft ?: 0f) else (bs?.eyeBlinkRight ?: 0f)
            val browLift = (bs?.browInnerUp ?: 0f).coerceIn(0f, 1f)

            // Body pose + hand landmark deltas (screen-side aligned so mirrored selfie mirrors portrait cleanly)
            val pose = driving.poseLandmarks
            var torsoLeanX = 0f
            var torsoLiftY = 0f
            var lArmDx = 0f
            var lArmDy = 0f
            var rArmDx = 0f
            var rArmDy = 0f

            val refPose = reference?.poseLandmarks
            val ls = pose.getOrNull(11)?.takeIf { it.visibility > 0.18f }
            val rs = pose.getOrNull(12)?.takeIf { it.visibility > 0.18f }
            val drvFaceX = face?.landmarks?.getOrNull(1)?.x ?: pose.getOrNull(0)?.x ?: 0.5f
            val screenFaceX = if (driving.isMirrored) (1f - drvFaceX) else drvFaceX

            if (ls != null && rs != null) {
                val midX = (ls.x + rs.x) * 0.5f
                val midY = (ls.y + rs.y) * 0.5f
                val refMidX = if (refPose != null && refPose.size >= 13) (refPose[11].x + refPose[12].x) * 0.5f else 0.5f
                val refMidY = if (refPose != null && refPose.size >= 13) (refPose[11].y + refPose[12].y) * 0.5f else 0.48f

                torsoLeanX = ((midX - refMidX) * mirrorSign).coerceIn(-0.22f, 0.22f)
                torsoLiftY = (midY - refMidY).coerceIn(-0.18f, 0.18f)
            }

            // Target portrait facing viewer: leftShoulder (idx 11) sits on viewer's right (~0.68), rightShoulder (idx 12) on viewer's left (~0.32).
            // When mirrored, driving idx 16 (raw left -> screen right) maps to avatar viewer-right (lArm); idx 15 (raw right -> screen left) maps to avatar viewer-left (rArm).
            val armForLSide = if (driving.isMirrored) pose.getOrNull(16)?.takeIf { it.visibility > 0.22f } else pose.getOrNull(15)?.takeIf { it.visibility > 0.22f }
            val shoulderForLSide = if (driving.isMirrored) rs else ls
            if (armForLSide != null) {
                val baseX = shoulderForLSide?.x ?: if (driving.isMirrored) 0.35f else 0.65f
                val baseY = shoulderForLSide?.y ?: 0.68f
                val relX = (armForLSide.x - baseX) * mirrorSign
                val relY = armForLSide.y - baseY
                val tgtShoulderX = target.leftShoulder?.x ?: (target.faceCenter.x + target.faceWidth * 0.95f).coerceIn(0.56f, 0.86f)
                val tgtShoulderY = target.leftShoulder?.y ?: (target.chin.y + target.faceHeight * 0.55f).coerceIn(0.45f, 0.84f)
                val targetRelX = (target.leftWrist?.x ?: (tgtShoulderX + 0.06f)) - tgtShoulderX
                val targetRelY = (target.leftWrist?.y ?: (tgtShoulderY + 0.16f)) - tgtShoulderY
                lArmDx = (relX - targetRelX).coerceIn(-0.36f, 0.36f)
                lArmDy = (relY - targetRelY).coerceIn(-0.44f, 0.30f)
            }

            val armForRSide = if (driving.isMirrored) pose.getOrNull(15)?.takeIf { it.visibility > 0.22f } else pose.getOrNull(16)?.takeIf { it.visibility > 0.22f }
            val shoulderForRSide = if (driving.isMirrored) ls else rs
            if (armForRSide != null) {
                val baseX = shoulderForRSide?.x ?: if (driving.isMirrored) 0.65f else 0.35f
                val baseY = shoulderForRSide?.y ?: 0.68f
                val relX = (armForRSide.x - baseX) * mirrorSign
                val relY = armForRSide.y - baseY
                val tgtShoulderX = target.rightShoulder?.x ?: (target.faceCenter.x - target.faceWidth * 0.95f).coerceIn(0.14f, 0.44f)
                val tgtShoulderY = target.rightShoulder?.y ?: (target.chin.y + target.faceHeight * 0.55f).coerceIn(0.45f, 0.84f)
                val targetRelX = (target.rightWrist?.x ?: (tgtShoulderX - 0.06f)) - tgtShoulderX
                val targetRelY = (target.rightWrist?.y ?: (tgtShoulderY + 0.16f)) - tgtShoulderY
                rArmDx = (relX - targetRelX).coerceIn(-0.36f, 0.36f)
                rArmDy = (relY - targetRelY).coerceIn(-0.44f, 0.30f)
            }

            // Direct HandLandmarker fusion (crucial in selfie close-ups where elbows/shoulders sit below frame)
            for (hand in driving.hands) {
                val palm = hand.landmarks.getOrNull(9) ?: hand.landmarks.firstOrNull() ?: continue
                val screenHandX = if (driving.isMirrored) (1f - palm.x) else palm.x
                val isViewerRightSide = screenHandX >= screenFaceX
                val handDy = (palm.y - 0.72f).coerceIn(-0.48f, 0.22f)
                if (isViewerRightSide) {
                    val handDx = (screenHandX - 0.68f).coerceIn(-0.36f, 0.36f)
                    if (kotlin.math.abs(handDy) > kotlin.math.abs(lArmDy)) lArmDy = handDy
                    if (kotlin.math.abs(handDx) > kotlin.math.abs(lArmDx)) lArmDx = handDx
                } else {
                    val handDx = (screenHandX - 0.32f).coerceIn(-0.36f, 0.36f)
                    if (kotlin.math.abs(handDy) > kotlin.math.abs(rArmDy)) rArmDy = handDy
                    if (kotlin.math.abs(handDx) > kotlin.math.abs(rArmDx)) rArmDx = handDx
                }
            }

            // Sympathetic chest/shoulder tilt when hands are raised even if pose shoulders aren't visible
            if (ls == null || rs == null) {
                torsoLeanX = ((lArmDx + rArmDx) * 0.28f).coerceIn(-0.20f, 0.20f)
                torsoLiftY = (min(lArmDy, rArmDy) * 0.30f).coerceIn(-0.18f, 0.14f)
            }

            return MotionDriveSignal(
                yawDeltaDeg = rawYaw.coerceIn(-40f, 40f),
                pitchDeltaDeg = rawPitch.coerceIn(-30f, 30f),
                rollDeltaDeg = rawRoll.coerceIn(-32f, 32f),
                jawOpen = jawOpen,
                smile = smile,
                blinkLeft = blinkL.coerceIn(0f, 1f),
                blinkRight = blinkR.coerceIn(0f, 1f),
                browLift = browLift,
                torsoLeanX = torsoLeanX,
                torsoLiftY = torsoLiftY,
                leftArmDeltaX = lArmDx,
                leftArmDeltaY = lArmDy,
                rightArmDeltaX = rArmDx,
                rightArmDeltaY = rArmDy
            )
        }

        fun buildDeformedMesh(
            rect: RectF,
            target: PuppetTargetModel,
            signal: MotionDriveSignal
        ): FloatArray {
            val w = rect.width()
            val h = rect.height()
            val count = (MESH_COLS + 1) * (MESH_ROWS + 1)
            val verts = FloatArray(count * 2)

            val yawRad = Math.toRadians(signal.yawDeltaDeg.toDouble()).toFloat()
            val pitchRad = Math.toRadians(signal.pitchDeltaDeg.toDouble()).toFloat()
            val rollRad = Math.toRadians(signal.rollDeltaDeg.toDouble()).toFloat()
            val cosR = cos(rollRad)
            val sinR = sin(rollRad)

            val headRadius = max(target.faceWidth, target.faceHeight) * 1.15f
            val headSigmaSq = (headRadius * headRadius).coerceAtLeast(0.02f)

            val mouthSigmaSq = (target.faceWidth * 0.22f).let { it * it }.coerceAtLeast(0.0009f)
            val eyeSigmaSq = (target.faceWidth * 0.14f).let { it * it }.coerceAtLeast(0.0005f)
            val browSigmaSq = (target.faceWidth * 0.18f).let { it * it }.coerceAtLeast(0.0007f)
            val bodySigmaSq = 0.055f

            val yawShiftX = -sin(yawRad) * target.faceWidth * 0.48f
            val pitchShiftY = sin(pitchRad) * target.faceHeight * 0.40f
            val jawShiftY = signal.jawOpen * target.faceHeight * 0.145f
            val smileShiftX = signal.smile * target.faceWidth * 0.13f
            val smileLiftY = -signal.smile * target.faceHeight * 0.055f
            val browLiftY = -signal.browLift * target.faceHeight * 0.075f

            // In portrait/bust photos without segmented full-body limbs, constrain shoulder motion to gentle shrug/sway
            val bustTorsoDx = if (target.hasFullBody) signal.torsoLeanX else signal.torsoLeanX.coerceIn(-0.06f, 0.06f)
            val bustTorsoDy = if (target.hasFullBody) signal.torsoLiftY else signal.torsoLiftY.coerceIn(-0.04f, 0.04f)
            val bustLArmDx = if (target.hasFullBody) signal.leftArmDeltaX else signal.leftArmDeltaX.coerceIn(-0.042f, 0.042f)
            val bustLArmDy = if (target.hasFullBody) signal.leftArmDeltaY else signal.leftArmDeltaY.coerceIn(-0.068f, 0.042f)
            val bustRArmDx = if (target.hasFullBody) signal.rightArmDeltaX else signal.rightArmDeltaX.coerceIn(-0.042f, 0.042f)
            val bustRArmDy = if (target.hasFullBody) signal.rightArmDeltaY else signal.rightArmDeltaY.coerceIn(-0.068f, 0.042f)

            val neckPivotCutoffV = target.chin.y + target.faceHeight * 0.24f
            val neckBandSpan = (target.faceHeight * 0.28f).coerceAtLeast(0.05f)
            val shoulderTopCutoffV = target.chin.y + target.faceHeight * 0.08f
            val shoulderRampSpan = (target.faceHeight * 0.20f).coerceAtLeast(0.04f)
            val lipHalfBand = (target.faceHeight * 0.022f).coerceAtLeast(0.006f)

            var idx = 0
            for (row in 0..MESH_ROWS) {
                val v = row.toFloat() / MESH_ROWS
                val headChestTaper = (1f - ((v - target.chin.y) / neckBandSpan).coerceIn(0f, 1f))
                val belowChinFactor = ((v - shoulderTopCutoffV) / shoulderRampSpan).coerceIn(0f, 1f)
                val noseFade = ((v - (target.faceCenter.y + target.faceHeight * 0.04f)) / (target.faceHeight * 0.08f).coerceAtLeast(0.015f)).coerceIn(0f, 1f)

                for (col in 0..MESH_COLS) {
                    val u = col.toFloat() / MESH_COLS

                    val baseX = rect.left + u * w
                    val baseY = rect.top + v * h

                    // Pin outer border vertices cleanly so background edges never tear
                    if (row == 0 || row == MESH_ROWS || col == 0 || col == MESH_COLS) {
                        verts[idx++] = baseX
                        verts[idx++] = baseY
                        continue
                    }

                    val borderTapering = min(min(u, 1f - u), min(v, 1f - v))
                        .let { (it / 0.075f).coerceIn(0f, 1f) }

                    var dx = 0f
                    var dy = 0f

                    // 1. Head Yaw / Pitch / Roll (tapers cleanly at collar so shoulders stay stable)
                    val hdx = u - target.faceCenter.x
                    val hdy = v - target.faceCenter.y
                    val headDistSq = hdx * hdx + hdy * hdy
                    val headWeight = exp((-headDistSq / headSigmaSq).toDouble()).toFloat() *
                        if (v > neckPivotCutoffV) 0.15f else (0.25f + 0.75f * headChestTaper)
                    if (headWeight > 0.01f) {
                        val rotX = hdx * cosR - hdy * sinR - hdx
                        val rotY = hdx * sinR + hdy * cosR - hdy
                        dx += (rotX + yawShiftX) * headWeight
                        dy += (rotY + pitchShiftY) * headWeight
                    }

                    // 2. Smooth Anatomical Lip Parting & Jaw Drop (no hard row discontinuity, no lip smearing)
                    if (signal.jawOpen > 0.04f && noseFade > 0.01f) {
                        val tLower = ((v - (target.mouthCenter.y - lipHalfBand * 0.35f)) / (lipHalfBand * 2.1f)).coerceIn(0f, 1f)
                        val lowerSmooth = tLower * tLower * (3f - 2f * tLower)
                        val cdx = u - target.mouthCenter.x
                        val cdy = v - (target.mouthCenter.y + target.faceHeight * 0.10f)
                        val jawWeight = exp((-(cdx * cdx) / (mouthSigmaSq * 1.15f) - (cdy * cdy) / (mouthSigmaSq * 1.85f)).toDouble()).toFloat()
                        dy += jawShiftY * jawWeight * lowerSmooth

                        if (lowerSmooth < 0.85f) {
                            val udy = v - (target.mouthCenter.y - lipHalfBand * 0.8f)
                            val upperW = exp((-(cdx * cdx) / (mouthSigmaSq * 0.75f) - (udy * udy) / (mouthSigmaSq * 0.38f)).toDouble()).toFloat()
                            dy -= jawShiftY * 0.14f * upperW * (1f - lowerSmooth) * noseFade
                        }
                    }

                    // 3. Smile Corners (pull outward and upward)
                    if (signal.smile > 0.02f) {
                        val mlDx = u - target.mouthLeft.x
                        val mlDy = v - target.mouthLeft.y
                        val wL = exp((-(mlDx * mlDx + mlDy * mlDy) / (mouthSigmaSq * 0.55f)).toDouble()).toFloat()
                        dx -= smileShiftX * wL
                        dy += smileLiftY * wL

                        val mrDx = u - target.mouthRight.x
                        val mrDy = v - target.mouthRight.y
                        val wR = exp((-(mrDx * mrDx + mrDy * mrDy) / (mouthSigmaSq * 0.55f)).toDouble()).toFloat()
                        dx += smileShiftX * wR
                        dy += smileLiftY * wR
                    }

                    // 4. Eye Blinks (pull upper lid region gently down onto pupil)
                    if (signal.blinkLeft > 0.12f) {
                        val ex = u - target.leftEye.x
                        val ey = v - (target.leftEye.y - target.faceHeight * 0.04f)
                        val ew = exp((-(ex * ex + ey * ey) / eyeSigmaSq).toDouble()).toFloat()
                        dy += signal.blinkLeft * target.faceHeight * 0.055f * ew
                    }
                    if (signal.blinkRight > 0.12f) {
                        val ex = u - target.rightEye.x
                        val ey = v - (target.rightEye.y - target.faceHeight * 0.04f)
                        val ew = exp((-(ex * ex + ey * ey) / eyeSigmaSq).toDouble()).toFloat()
                        dy += signal.blinkRight * target.faceHeight * 0.055f * ew
                    }

                    // 5. Eyebrow Lift
                    if (signal.browLift > 0.05f) {
                        val bxL = u - target.leftBrow.x
                        val byL = v - target.leftBrow.y
                        val bwL = exp((-(bxL * bxL + byL * byL) / browSigmaSq).toDouble()).toFloat()
                        val bxR = u - target.rightBrow.x
                        val byR = v - target.rightBrow.y
                        val bwR = exp((-(bxR * bxR + byR * byR) / browSigmaSq).toDouble()).toFloat()
                        dy += browLiftY * (bwL + bwR).coerceAtMost(1f)
                    }

                    // 6. Upper Body, Shoulder & Arm Sway (strictly clamped below jawline on portraits to prevent spikes)
                    if (belowChinFactor > 0.01f) {
                        val ls = target.leftShoulder ?: PuppetAnchorPoint(
                            (target.faceCenter.x + target.faceWidth * 0.95f).coerceIn(0.56f, 0.86f),
                            (target.chin.y + target.faceHeight * 0.55f).coerceIn(0.45f, 0.84f)
                        )
                        val rs = target.rightShoulder ?: PuppetAnchorPoint(
                            (target.faceCenter.x - target.faceWidth * 0.95f).coerceIn(0.14f, 0.44f),
                            (target.chin.y + target.faceHeight * 0.55f).coerceIn(0.45f, 0.84f)
                        )
                        val sxMid = (ls.x + rs.x) * 0.5f
                        val syMid = (ls.y + rs.y) * 0.5f
                        val tdx = u - sxMid
                        val tdy = v - syMid
                        val tw = exp((-(tdx * tdx + tdy * tdy) / (bodySigmaSq * 2.1f)).toDouble()).toFloat() * belowChinFactor
                        dx += bustTorsoDx * tw * 0.72f
                        dy += bustTorsoDy * tw * 0.65f

                        val lTarget = target.leftWrist ?: PuppetAnchorPoint(
                            (ls.x + 0.08f).coerceAtMost(0.90f),
                            (ls.y + 0.14f).coerceAtMost(0.88f)
                        )
                        val lAx = u - lTarget.x
                        val lAy = v - lTarget.y
                        val lAw = exp((-(lAx * lAx + lAy * lAy) / (bodySigmaSq * 1.9f)).toDouble()).toFloat() * belowChinFactor
                        dx += bustLArmDx * lAw
                        dy += bustLArmDy * lAw

                        val rTarget = target.rightWrist ?: PuppetAnchorPoint(
                            (rs.x - 0.08f).coerceAtLeast(0.10f),
                            (rs.y + 0.14f).coerceAtMost(0.88f)
                        )
                        val rAx = u - rTarget.x
                        val rAy = v - rTarget.y
                        val rAw = exp((-(rAx * rAx + rAy * rAy) / (bodySigmaSq * 1.9f)).toDouble()).toFloat() * belowChinFactor
                        dx += bustRArmDx * rAw
                        dy += bustRArmDy * rAw
                    }

                    verts[idx++] = (baseX + dx * w * borderTapering).coerceIn(rect.left, rect.right)
                    verts[idx++] = (baseY + dy * h * borderTapering).coerceIn(rect.top, rect.bottom)
                }
            }
            return verts
        }

        private val mouthCavityPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 22, 8, 14)
            style = Paint.Style.FILL
        }
        private val mouthInnerRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(150, 95, 28, 36)
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        private val teethPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 238, 234, 228)
            style = Paint.Style.FILL
        }

        /**
         * Bilinearly samples a normalized (u, v) coordinate from a deformed bitmap mesh vertex grid.
         */
        fun sampleMeshPoint(
            verts: FloatArray,
            cols: Int,
            rows: Int,
            u: Float,
            v: Float
        ): PuppetAnchorPoint {
            val cu = u.coerceIn(0f, 1f) * cols
            val cv = v.coerceIn(0f, 1f) * rows
            val c0 = cu.toInt().coerceIn(0, cols - 1)
            val r0 = cv.toInt().coerceIn(0, rows - 1)
            val c1 = (c0 + 1).coerceAtMost(cols)
            val r1 = (r0 + 1).coerceAtMost(rows)
            val fu = cu - c0
            val fv = cv - r0
            val stride = cols + 1

            fun vx(r: Int, c: Int): Float = verts[(r * stride + c) * 2]
            fun vy(r: Int, c: Int): Float = verts[(r * stride + c) * 2 + 1]

            val topX = vx(r0, c0) * (1f - fu) + vx(r0, c1) * fu
            val topY = vy(r0, c0) * (1f - fu) + vy(r0, c1) * fu
            val botX = vx(r1, c0) * (1f - fu) + vx(r1, c1) * fu
            val botY = vy(r1, c0) * (1f - fu) + vy(r1, c1) * fu

            return PuppetAnchorPoint(
                x = topX * (1f - fv) + botX * fv,
                y = topY * (1f - fv) + botY * fv
            )
        }

        /**
         * Renders a rotated dark oral interior & subtle upper teeth directly from the deformed mesh vertices
         * so mouth cavity remains locked between parted lips through yaw, pitch, roll, smile, and body warps.
         */
        fun drawDynamicMouthCavityFromVerts(
            canvas: Canvas,
            verts: FloatArray,
            cols: Int,
            rows: Int,
            target: PuppetTargetModel,
            signal: MotionDriveSignal
        ) {
            if (signal.jawOpen <= 0.16f) return
            val mLeft = sampleMeshPoint(verts, cols, rows, target.mouthLeft.x, target.mouthLeft.y)
            val mRight = sampleMeshPoint(verts, cols, rows, target.mouthRight.x, target.mouthRight.y)
            val mouthW = hypot(mRight.x - mLeft.x, mRight.y - mLeft.y).coerceAtLeast(8f)
            val mUpper = sampleMeshPoint(verts, cols, rows, target.mouthCenter.x, (target.mouthCenter.y - target.faceHeight * 0.008f).coerceIn(0f, 1f))
            val mLower = sampleMeshPoint(verts, cols, rows, target.mouthCenter.x, (target.mouthCenter.y + target.faceHeight * 0.020f).coerceIn(0f, 1f))

            val midX = (mUpper.x + mLower.x) * 0.5f
            val midY = (mUpper.y + mLower.y) * 0.5f
            val angleDeg = Math.toDegrees(
                kotlin.math.atan2((mRight.y - mLeft.y).toDouble(), (mRight.x - mLeft.x).toDouble())
            ).toFloat()

            val meshGap = hypot(mLower.x - mUpper.x, mLower.y - mUpper.y)
            val totalOpen = max(meshGap * 0.78f, mouthW * signal.jawOpen * 0.36f)
                .coerceIn(2.5f, mouthW * 0.44f)
            val upperLift = (totalOpen * 0.30f).coerceAtLeast(1.2f)
            val lowerDrop = (totalOpen * 0.70f).coerceAtLeast(2.4f)

            canvas.save()
            canvas.translate(midX, midY)
            canvas.rotate(angleDeg)
            drawMouthCavityGeometry(
                canvas = canvas,
                mxL = -mouthW * 0.45f,
                mxR = mouthW * 0.45f,
                cx = 0f,
                cornerY = 0f,
                upperY = -upperLift,
                lowerY = lowerDrop,
                jawOpen = signal.jawOpen
            )
            canvas.restore()
        }

        fun drawMouthCavityGeometry(
            canvas: Canvas,
            mxL: Float,
            mxR: Float,
            cx: Float,
            cornerY: Float,
            upperY: Float,
            lowerY: Float,
            jawOpen: Float
        ) {
            if (jawOpen <= 0.14f) return
            val alphaScale = ((jawOpen - 0.14f) / 0.25f).coerceIn(0f, 1f)
            val inset = (mxR - mxL) * 0.07f
            val lx = mxL + inset
            val rx = mxR - inset

            val path = Path().apply {
                moveTo(lx, cornerY)
                quadTo(cx, upperY, rx, cornerY)
                quadTo(cx, lowerY, lx, cornerY)
                close()
            }

            mouthCavityPaint.alpha = (232 * alphaScale).toInt()
            canvas.drawPath(path, mouthCavityPaint)

            if (jawOpen > 0.24f) {
                canvas.save()
                canvas.clipPath(path)
                val teethH = ((lowerY - upperY) * 0.28f).coerceAtLeast(2.5f)
                val teethRect = RectF(lx + (rx - lx) * 0.14f, upperY, rx - (rx - lx) * 0.14f, upperY + teethH)
                teethPaint.alpha = (165 * alphaScale).toInt()
                canvas.drawRoundRect(teethRect, teethH * 0.5f, teethH * 0.5f, teethPaint)
                canvas.restore()
            }

            mouthInnerRimPaint.alpha = (135 * alphaScale).toInt()
            canvas.drawPath(path, mouthInnerRimPaint)
        }
    }
}
