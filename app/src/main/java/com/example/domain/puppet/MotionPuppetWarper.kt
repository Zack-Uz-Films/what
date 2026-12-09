package com.example.domain.puppet

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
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
    val hasFullBody: Boolean = false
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
            hasFullBody = hasFullBody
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

        val verts = buildDeformedMesh(
            rect = RectF(left, top, left + drawW, top + drawH),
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
    }

    companion object {
        const val MESH_COLS = 24
        const val MESH_ROWS = 24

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

            val jawOpen = (bs?.jawOpen ?: (((face?.mouthOpenRatio ?: 0.02f) - 0.02f) * 3.8f))
                .coerceIn(0f, 1f)
            val smile = (bs?.avgSmile ?: 0f).coerceIn(0f, 1f)
            val blinkL = if (driving.isMirrored) (bs?.eyeBlinkRight ?: 0f) else (bs?.eyeBlinkLeft ?: 0f)
            val blinkR = if (driving.isMirrored) (bs?.eyeBlinkLeft ?: 0f) else (bs?.eyeBlinkRight ?: 0f)
            val browLift = (bs?.browInnerUp ?: 0f).coerceIn(0f, 1f)

            // Body pose deltas
            val pose = driving.poseLandmarks
            var torsoLeanX = 0f
            var torsoLiftY = 0f
            var lArmDx = 0f
            var lArmDy = 0f
            var rArmDx = 0f
            var rArmDy = 0f

            if (pose.size >= 25) {
                val ls = pose[11]
                val rs = pose[12]
                val lw = pose[15]
                val rw = pose[16]
                val refPose = reference?.poseLandmarks

                val midX = (ls.x + rs.x) * 0.5f
                val midY = (ls.y + rs.y) * 0.5f
                val refMidX = if (refPose != null && refPose.size >= 13) (refPose[11].x + refPose[12].x) * 0.5f else 0.5f
                val refMidY = if (refPose != null && refPose.size >= 13) (refPose[11].y + refPose[12].y) * 0.5f else 0.48f

                torsoLeanX = ((midX - refMidX) * mirrorSign).coerceIn(-0.18f, 0.18f)
                torsoLiftY = (midY - refMidY).coerceIn(-0.14f, 0.14f)

                if (lw.visibility > 0.35f && ls.visibility > 0.35f) {
                    val relX = (lw.x - ls.x) * mirrorSign
                    val relY = lw.y - ls.y
                    val targetRelX = (target.leftWrist?.x ?: (target.leftShoulder?.x ?: 0.35f)) -
                        (target.leftShoulder?.x ?: 0.35f)
                    val targetRelY = (target.leftWrist?.y ?: 0.72f) - (target.leftShoulder?.y ?: 0.52f)
                    lArmDx = (relX - targetRelX).coerceIn(-0.22f, 0.22f)
                    lArmDy = (relY - targetRelY).coerceIn(-0.25f, 0.25f)
                }
                if (rw.visibility > 0.35f && rs.visibility > 0.35f) {
                    val relX = (rw.x - rs.x) * mirrorSign
                    val relY = rw.y - rs.y
                    val targetRelX = (target.rightWrist?.x ?: (target.rightShoulder?.x ?: 0.65f)) -
                        (target.rightShoulder?.x ?: 0.65f)
                    val targetRelY = (target.rightWrist?.y ?: 0.72f) - (target.rightShoulder?.y ?: 0.52f)
                    rArmDx = (relX - targetRelX).coerceIn(-0.22f, 0.22f)
                    rArmDy = (relY - targetRelY).coerceIn(-0.25f, 0.25f)
                }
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

            val mouthSigmaSq = (target.faceWidth * 0.26f).let { it * it }.coerceAtLeast(0.0012f)
            val eyeSigmaSq = (target.faceWidth * 0.14f).let { it * it }.coerceAtLeast(0.0005f)
            val browSigmaSq = (target.faceWidth * 0.18f).let { it * it }.coerceAtLeast(0.0007f)
            val bodySigmaSq = 0.045f

            val yawShiftX = -sin(yawRad) * target.faceWidth * 0.42f
            val pitchShiftY = sin(pitchRad) * target.faceHeight * 0.36f
            val jawShiftY = signal.jawOpen * target.faceHeight * 0.22f
            val smileShiftX = signal.smile * target.faceWidth * 0.12f
            val smileLiftY = -signal.smile * target.faceHeight * 0.055f
            val browLiftY = -signal.browLift * target.faceHeight * 0.065f

            var idx = 0
            for (row in 0..MESH_ROWS) {
                val v = row.toFloat() / MESH_ROWS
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

                    // Soft edge taper so deformation smoothly fades before borders
                    val borderTapering = min(min(u, 1f - u), min(v, 1f - v))
                        .let { (it / 0.14f).coerceIn(0f, 1f) }

                    var dx = 0f
                    var dy = 0f

                    // 1. Head Yaw / Pitch / Roll
                    val hdx = u - target.faceCenter.x
                    val hdy = v - target.faceCenter.y
                    val headDistSq = hdx * hdx + hdy * hdy
                    val headWeight = exp((-headDistSq / headSigmaSq).toDouble()).toFloat()
                    if (headWeight > 0.01f) {
                        val rotX = hdx * cosR - hdy * sinR - hdx
                        val rotY = hdx * sinR + hdy * cosR - hdy
                        dx += (rotX + yawShiftX) * headWeight
                        dy += (rotY + pitchShiftY) * headWeight
                    }

                    // 2. Jaw Open & Chin Drop
                    val cdx = u - target.chin.x
                    val cdy = v - (target.mouthCenter.y + target.faceHeight * 0.16f)
                    val jawWeight = exp((-(cdx * cdx + cdy * cdy) / mouthSigmaSq).toDouble()).toFloat()
                    dy += jawShiftY * jawWeight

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
                        dy += signal.blinkLeft * target.faceHeight * 0.06f * ew
                    }
                    if (signal.blinkRight > 0.12f) {
                        val ex = u - target.rightEye.x
                        val ey = v - (target.rightEye.y - target.faceHeight * 0.04f)
                        val ew = exp((-(ex * ex + ey * ey) / eyeSigmaSq).toDouble()).toFloat()
                        dy += signal.blinkRight * target.faceHeight * 0.06f * ew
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

                    // 6. Upper Body & Arm Sway (if target pose landmarks exist)
                    val ls = target.leftShoulder
                    val rs = target.rightShoulder
                    if (ls != null && rs != null) {
                        val sxMid = (ls.x + rs.x) * 0.5f
                        val syMid = (ls.y + rs.y) * 0.5f
                        val tdx = u - sxMid
                        val tdy = v - syMid
                        val tw = exp((-(tdx * tdx + tdy * tdy) / (bodySigmaSq * 1.6f)).toDouble()).toFloat()
                        dx += signal.torsoLeanX * tw * 0.55f
                        dy += signal.torsoLiftY * tw * 0.45f

                        val lTarget = target.leftWrist ?: ls
                        val lAx = u - lTarget.x
                        val lAy = v - lTarget.y
                        val lAw = exp((-(lAx * lAx + lAy * lAy) / bodySigmaSq).toDouble()).toFloat()
                        dx += signal.leftArmDeltaX * lAw * 0.45f
                        dy += signal.leftArmDeltaY * lAw * 0.45f

                        val rTarget = target.rightWrist ?: rs
                        val rAx = u - rTarget.x
                        val rAy = v - rTarget.y
                        val rAw = exp((-(rAx * rAx + rAy * rAy) / bodySigmaSq).toDouble()).toFloat()
                        dx += signal.rightArmDeltaX * rAw * 0.45f
                        dy += signal.rightArmDeltaY * rAw * 0.45f
                    }

                    verts[idx++] = baseX + dx * w * borderTapering
                    verts[idx++] = baseY + dy * h * borderTapering
                }
            }
            return verts
        }
    }
}
