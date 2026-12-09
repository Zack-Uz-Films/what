package com.example.domain.puppet

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.example.domain.model.ActorReplaceMode
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.Point3D
import com.example.media.CleanPlateBuilder
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class JointCorrespondences(
    val sourceAnchors: List<PuppetAnchorPoint>,
    val destAnchors: List<PuppetAnchorPoint>,
    val targetRoot: PuppetAnchorPoint,
    val drivingRoot: PuppetAnchorPoint,
    val uniformScale: Float,
    val torsoRollDeltaRad: Float,
    val shadowCenter: PuppetAnchorPoint,
    val shadowWidthNorm: Float
)

/**
 * Replaces the actor inside a driving video with the person from a target photo.
 * Supports:
 * - FULL_PERSON: uses segmented person cutout + 14-joint RBF articulated 32x32 mesh retargeting
 * - HEAD_FACE_SWAP: feathered portrait head cutout + blendshape expressions + tone matching onto the video actor's body
 */
class ActorRetargeter {

    private var smoothedDestAnchors: MutableList<PuppetAnchorPoint>? = null
    private var cachedFeatheredHead: Bitmap? = null
    private var cachedHeadSourceRef: Bitmap? = null

    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun reset() {
        smoothedDestAnchors = null
    }

    fun release() {
        cachedFeatheredHead?.recycle()
        cachedFeatheredHead = null
        cachedHeadSourceRef = null
    }

    fun renderReplacedActor(
        canvas: Canvas,
        canvasWidth: Float,
        canvasHeight: Float,
        target: PuppetTargetModel,
        drivingFrame: HolisticFrameResult,
        drivingBitmap: Bitmap?,
        signal: MotionDriveSignal,
        requestedMode: ActorReplaceMode,
        enableToneMatch: Boolean
    ): ActorReplaceMode {
        val effectiveMode = resolveEffectiveMode(requestedMode, target, drivingFrame)

        if (enableToneMatch && drivingBitmap != null) {
            drawPaint.colorFilter = buildToneMatchFilter(target, drivingFrame, drivingBitmap)
        } else {
            drawPaint.colorFilter = null
        }

        when (effectiveMode) {
            ActorReplaceMode.FULL_PERSON, ActorReplaceMode.AUTO -> {
                renderFullPersonReplace(
                    canvas = canvas,
                    canvasWidth = canvasWidth,
                    canvasHeight = canvasHeight,
                    target = target,
                    drivingFrame = drivingFrame,
                    signal = signal
                )
            }
            ActorReplaceMode.HEAD_FACE_SWAP -> {
                renderHeadFaceSwap(
                    canvas = canvas,
                    canvasWidth = canvasWidth,
                    canvasHeight = canvasHeight,
                    target = target,
                    drivingFrame = drivingFrame,
                    signal = signal
                )
            }
        }
        drawPaint.colorFilter = null
        return effectiveMode
    }

    private fun renderFullPersonReplace(
        canvas: Canvas,
        canvasWidth: Float,
        canvasHeight: Float,
        target: PuppetTargetModel,
        drivingFrame: HolisticFrameResult,
        signal: MotionDriveSignal
    ) {
        val cutout = target.segmentedCutout?.takeIf { !it.isRecycled } ?: target.bitmap
        val rawCorr = buildCorrespondences(target, drivingFrame, canvasWidth, canvasHeight)
        val smoothedCorr = smoothCorrespondences(rawCorr)

        drawGroundingShadow(canvas, canvasWidth, canvasHeight, smoothedCorr)

        val verts = buildArticulatedRetargetMesh(
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            target = target,
            signal = signal,
            corr = smoothedCorr
        )

        canvas.drawBitmapMesh(
            cutout,
            RET_COLS,
            RET_ROWS,
            verts,
            0,
            null,
            0,
            drawPaint
        )
    }

    private fun renderHeadFaceSwap(
        canvas: Canvas,
        canvasWidth: Float,
        canvasHeight: Float,
        target: PuppetTargetModel,
        drivingFrame: HolisticFrameResult,
        signal: MotionDriveSignal
    ) {
        val headCutout = getOrBuildFeatheredHead(target)
        val drivingNose = drivingFrame.face?.landmarks?.getOrNull(1)
            ?: drivingFrame.poseLandmarks.getOrNull(0)
            ?: Point3D(0.5f, 0.35f, 0f)

        val dLeftEye = drivingFrame.face?.landmarks?.getOrNull(159)
            ?: drivingFrame.poseLandmarks.getOrNull(2)
        val dRightEye = drivingFrame.face?.landmarks?.getOrNull(386)
            ?: drivingFrame.poseLandmarks.getOrNull(5)
        val dCheekL = drivingFrame.face?.landmarks?.getOrNull(234)
        val dCheekR = drivingFrame.face?.landmarks?.getOrNull(454)

        val drivingFaceW = when {
            dCheekL != null && dCheekR != null -> hypot(dCheekR.x - dCheekL.x, dCheekR.y - dCheekL.y)
            dLeftEye != null && dRightEye != null -> hypot(dRightEye.x - dLeftEye.x, dRightEye.y - dLeftEye.y) * 2.15f
            else -> target.faceWidth
        }.coerceIn(0.06f, 0.78f)

        val drvImgW = drivingFrame.imageWidth.coerceAtLeast(1).toFloat()
        val drvImgH = drivingFrame.imageHeight.coerceAtLeast(1).toFloat()
        val cropScale = max(canvasWidth / drvImgW, canvasHeight / drvImgH)
        val drivingFacePxW = drivingFaceW * drvImgW * cropScale * 1.08f
        val targetFacePxInHead = (target.faceWidth * headCutout.width.toFloat()).coerceAtLeast(12f)
        val headPxScale = (drivingFacePxW / targetFacePxInHead).coerceIn(0.25f, 4.0f)

        val drivingRollDeg = if (dLeftEye != null && dRightEye != null) {
            Math.toDegrees(atan2((dRightEye.y - dLeftEye.y).toDouble(), (dRightEye.x - dLeftEye.x).toDouble())).toFloat()
        } else {
            drivingFrame.face?.headRollDegrees ?: 0f
        }
        val targetEyeRollDeg = Math.toDegrees(
            atan2(
                (target.rightEye.y - target.leftEye.y).toDouble(),
                (target.rightEye.x - target.leftEye.x).toDouble()
            )
        ).toFloat()
        val rollDelta = (drivingRollDeg - targetEyeRollDeg).coerceIn(-45f, 45f)

        val dstW = headCutout.width.toFloat() * headPxScale
        val dstH = headCutout.height.toFloat() * headPxScale

        // Position so target.faceCenter lands right over drivingNose in canvas space
        val srcFacePxX = target.faceCenter.x * dstW
        val srcFacePxY = target.faceCenter.y * dstH
        val dstFacePxX = mapNormToCanvasX(drivingNose.x, drivingFrame.imageWidth, drivingFrame.imageHeight, canvasWidth, canvasHeight)
        val dstFacePxY = mapNormToCanvasY(drivingNose.y, drivingFrame.imageWidth, drivingFrame.imageHeight, canvasWidth, canvasHeight)

        // Deform face expressions (jaw, smile, blink, brows) in local head space first
        val rect = RectF(0f, 0f, dstW, dstH)
        val localVerts = buildExpressionOnlyMesh(rect, target, signal)

        canvas.save()
        canvas.translate(dstFacePxX, dstFacePxY)
        canvas.rotate(rollDelta)
        canvas.translate(-srcFacePxX, -srcFacePxY)

        // Subtle shadow behind jawline for realism
        val jawShadowRadius = (drivingFacePxW * 0.65f).coerceAtLeast(12f)
        shadowPaint.shader = RadialGradient(
            srcFacePxX,
            srcFacePxY + jawShadowRadius * 0.25f,
            jawShadowRadius,
            Color.argb(90, 0, 0, 0),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(srcFacePxX, srcFacePxY + jawShadowRadius * 0.2f, jawShadowRadius, shadowPaint)
        shadowPaint.shader = null

        canvas.drawBitmapMesh(
            headCutout,
            MotionPuppetWarper.MESH_COLS,
            MotionPuppetWarper.MESH_ROWS,
            localVerts,
            0,
            null,
            0,
            drawPaint
        )
        canvas.restore()
    }

    private fun getOrBuildFeatheredHead(target: PuppetTargetModel): Bitmap {
        val baseSrc = target.segmentedCutout?.takeIf { !it.isRecycled } ?: target.bitmap
        val cached = cachedFeatheredHead
        if (cached != null && !cached.isRecycled && cachedHeadSourceRef === baseSrc) {
            return cached
        }
        cached?.recycle()

        val w = baseSrc.width
        val h = baseSrc.height
        val srcPixels = IntArray(w * h)
        baseSrc.getPixels(srcPixels, 0, w, 0, 0, w, h)

        val cx = target.faceCenter.x
        val cy = target.faceCenter.y - target.faceHeight * 0.04f
        val rx = (target.faceWidth * 0.85f).coerceIn(0.14f, 0.48f)
        val ry = (target.faceHeight * 0.92f).coerceIn(0.18f, 0.54f)

        val out = IntArray(w * h)
        for (y in 0 until h) {
            val v = y.toFloat() / h.toFloat()
            val ny = (v - cy) / ry
            val nySq = ny * ny
            val row = y * w
            for (x in 0 until w) {
                val u = x.toFloat() / w.toFloat()
                val nx = (u - cx) / rx
                val dist = kotlin.math.sqrt(nx * nx + nySq)
                val ovalAlpha = ((1.05f - dist) / 0.34f).coerceIn(0f, 1f)
                val px = srcPixels[row + x]
                val srcA = Color.alpha(px) / 255f
                val combinedA = ((ovalAlpha * srcA) * 255f).toInt().coerceIn(0, 255)
                out[row + x] = (combinedA shl 24) or (px and 0x00FFFFFF)
            }
        }
        val built = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        cachedFeatheredHead = built
        cachedHeadSourceRef = baseSrc
        return built
    }

    private fun buildToneMatchFilter(
        target: PuppetTargetModel,
        driving: HolisticFrameResult,
        drivingBmp: Bitmap
    ): ColorMatrixColorFilter? {
        val dNose = driving.face?.landmarks?.getOrNull(1) ?: driving.poseLandmarks.getOrNull(0) ?: return null
        val srcBmp = target.segmentedCutout ?: target.bitmap
        val srcRgb = CleanPlateBuilder.estimateAverageSkinTone(srcBmp, target.faceCenter.x, target.faceCenter.y)
        val dstRgb = CleanPlateBuilder.estimateAverageSkinTone(drivingBmp, dNose.x, dNose.y)

        val rGain = (dstRgb[0].toFloat() / srcRgb[0].coerceAtLeast(32).toFloat()).coerceIn(0.72f, 1.32f)
        val gGain = (dstRgb[1].toFloat() / srcRgb[1].coerceAtLeast(32).toFloat()).coerceIn(0.72f, 1.32f)
        val bGain = (dstRgb[2].toFloat() / srcRgb[2].coerceAtLeast(32).toFloat()).coerceIn(0.72f, 1.32f)

        // Blend 55% toward driving scene lighting so identity colors stay authentic
        val rScale = 1f + (rGain - 1f) * 0.55f
        val gScale = 1f + (gGain - 1f) * 0.55f
        val bScale = 1f + (bGain - 1f) * 0.55f

        val cm = ColorMatrix().apply {
            setScale(rScale, gScale, bScale, 1f)
        }
        return ColorMatrixColorFilter(cm)
    }

    private fun smoothCorrespondences(corr: JointCorrespondences): JointCorrespondences {
        val prev = smoothedDestAnchors
        if (prev == null || prev.size != corr.destAnchors.size) {
            smoothedDestAnchors = corr.destAnchors.toMutableList()
            return corr
        }
        val alpha = 0.62f
        val inv = 1f - alpha
        val smoothed = corr.destAnchors.mapIndexed { i, pt ->
            val p = prev[i]
            PuppetAnchorPoint(p.x * inv + pt.x * alpha, p.y * inv + pt.y * alpha)
        }
        smoothedDestAnchors = smoothed.toMutableList()
        return corr.copy(destAnchors = smoothed)
    }

    private fun drawGroundingShadow(
        canvas: Canvas,
        canvasWidth: Float,
        canvasHeight: Float,
        corr: JointCorrespondences
    ) {
        val sx = corr.shadowCenter.x * canvasWidth
        val sy = corr.shadowCenter.y * canvasHeight
        val radiusX = (corr.shadowWidthNorm * canvasWidth * 0.6f).coerceIn(28f, canvasWidth * 0.42f)
        val radiusY = (radiusX * 0.28f).coerceAtLeast(12f)

        shadowPaint.shader = RadialGradient(
            sx,
            sy,
            radiusX,
            Color.argb(120, 0, 0, 0),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.save()
        canvas.translate(sx, sy)
        canvas.scale(1f, radiusY / radiusX)
        canvas.translate(-sx, -sy)
        canvas.drawCircle(sx, sy, radiusX, shadowPaint)
        canvas.restore()
        shadowPaint.shader = null
    }

    companion object {
        const val RET_COLS = 28
        const val RET_ROWS = 28

        fun resolveEffectiveMode(
            requested: ActorReplaceMode,
            target: PuppetTargetModel,
            driving: HolisticFrameResult
        ): ActorReplaceMode {
            return when (requested) {
                ActorReplaceMode.FULL_PERSON -> ActorReplaceMode.FULL_PERSON
                ActorReplaceMode.HEAD_FACE_SWAP -> ActorReplaceMode.HEAD_FACE_SWAP
                ActorReplaceMode.AUTO -> {
                    if (target.hasFullBody) {
                        ActorReplaceMode.FULL_PERSON
                    } else if (driving.poseLandmarks.size >= 25 && (driving.face != null || driving.poseLandmarks[0].visibility > 0.4f)) {
                        ActorReplaceMode.HEAD_FACE_SWAP
                    } else {
                        ActorReplaceMode.FULL_PERSON
                    }
                }
            }
        }

        fun buildCorrespondences(
            target: PuppetTargetModel,
            driving: HolisticFrameResult,
            canvasWidth: Float,
            canvasHeight: Float
        ): JointCorrespondences {
            val pose = driving.poseLandmarks
            fun drvPose(idx: Int): PuppetAnchorPoint? =
                pose.getOrNull(idx)?.takeIf { it.visibility > 0.3f }?.let { pt ->
                    PuppetAnchorPoint(
                        mapNormToCanvasNormX(pt.x, driving.imageWidth, driving.imageHeight, canvasWidth, canvasHeight),
                        mapNormToCanvasNormY(pt.y, driving.imageWidth, driving.imageHeight, canvasWidth, canvasHeight)
                    )
                }

            val srcAnchors = mutableListOf<PuppetAnchorPoint>()
            val dstAnchors = mutableListOf<PuppetAnchorPoint>()

            // Compute global root & scale between target skeleton and driving skeleton
            val tShoulderMid = if (target.leftShoulder != null && target.rightShoulder != null) {
                PuppetAnchorPoint(
                    (target.leftShoulder.x + target.rightShoulder.x) * 0.5f,
                    (target.leftShoulder.y + target.rightShoulder.y) * 0.5f
                )
            } else {
                PuppetAnchorPoint(target.faceCenter.x, (target.faceCenter.y + target.faceHeight * 0.7f).coerceAtMost(0.9f))
            }

            val dLs = drvPose(11)
            val dRs = drvPose(12)
            val dShoulderMid = if (dLs != null && dRs != null) {
                PuppetAnchorPoint((dLs.x + dRs.x) * 0.5f, (dLs.y + dRs.y) * 0.5f)
            } else {
                drvPose(0)?.let { PuppetAnchorPoint(it.x, (it.y + 0.16f).coerceAtMost(0.88f)) }
                    ?: PuppetAnchorPoint(0.5f, 0.42f)
            }

            val targetShoulderSpan = if (target.leftShoulder != null && target.rightShoulder != null) {
                hypot(target.rightShoulder.x - target.leftShoulder.x, target.rightShoulder.y - target.leftShoulder.y)
            } else {
                target.faceWidth * 2.1f
            }.coerceAtLeast(0.08f)

            val drivingShoulderSpan = if (dLs != null && dRs != null) {
                hypot(dRs.x - dLs.x, dRs.y - dLs.y)
            } else {
                targetShoulderSpan
            }.coerceAtLeast(0.08f)

            val scale = (drivingShoulderSpan / targetShoulderSpan).coerceIn(0.45f, 2.2f)

            fun addPair(src: PuppetAnchorPoint?, dst: PuppetAnchorPoint?) {
                if (src != null && dst != null) {
                    srcAnchors.add(src)
                    dstAnchors.add(dst)
                }
            }

            // Head nose anchor
            val dNose = driving.face?.landmarks?.getOrNull(1)?.let { pt ->
                PuppetAnchorPoint(
                    mapNormToCanvasNormX(pt.x, driving.imageWidth, driving.imageHeight, canvasWidth, canvasHeight),
                    mapNormToCanvasNormY(pt.y, driving.imageWidth, driving.imageHeight, canvasWidth, canvasHeight)
                )
            } ?: drvPose(0)
            addPair(target.faceCenter, dNose)

            // Torso & limbs
            addPair(target.leftShoulder, dLs)
            addPair(target.rightShoulder, dRs)
            addPair(target.leftElbow, drvPose(13))
            addPair(target.rightElbow, drvPose(14))
            addPair(target.leftWrist, drvPose(15))
            addPair(target.rightWrist, drvPose(16))
            addPair(target.leftHip, drvPose(23))
            addPair(target.rightHip, drvPose(24))
            addPair(target.leftKnee, drvPose(25))
            addPair(target.rightKnee, drvPose(26))
            addPair(target.leftAnkle, drvPose(27))
            addPair(target.rightAnkle, drvPose(28))

            // Ensure at least root anchor so mesh stays anchored even if joints partially occluded
            if (srcAnchors.isEmpty()) {
                srcAnchors.add(tShoulderMid)
                dstAnchors.add(dShoulderMid)
            }

            val rollDeltaRad = if (dLs != null && dRs != null && target.leftShoulder != null && target.rightShoulder != null) {
                val dAng = atan2((dRs.y - dLs.y).toDouble(), (dRs.x - dLs.x).toDouble())
                val tAng = atan2((target.rightShoulder.y - target.leftShoulder.y).toDouble(), (target.rightShoulder.x - target.leftShoulder.x).toDouble())
                (dAng - tAng).toFloat().coerceIn(-0.9f, 0.9f)
            } else {
                0f
            }

            val dLa = drvPose(27) ?: drvPose(25) ?: drvPose(23)
            val dRa = drvPose(28) ?: drvPose(26) ?: drvPose(24)
            val shadowCenter = if (dLa != null && dRa != null) {
                PuppetAnchorPoint((dLa.x + dRa.x) * 0.5f, (max(dLa.y, dRa.y) + 0.03f).coerceAtMost(0.97f))
            } else {
                PuppetAnchorPoint(dShoulderMid.x, (dShoulderMid.y + 0.42f).coerceAtMost(0.96f))
            }

            return JointCorrespondences(
                sourceAnchors = srcAnchors,
                destAnchors = dstAnchors,
                targetRoot = tShoulderMid,
                drivingRoot = dShoulderMid,
                uniformScale = scale,
                torsoRollDeltaRad = rollDeltaRad,
                shadowCenter = shadowCenter,
                shadowWidthNorm = drivingShoulderSpan
            )
        }

        fun buildArticulatedRetargetMesh(
            canvasWidth: Float,
            canvasHeight: Float,
            target: PuppetTargetModel,
            signal: MotionDriveSignal,
            corr: JointCorrespondences
        ): FloatArray {
            val verts = FloatArray((RET_COLS + 1) * (RET_ROWS + 1) * 2)
            val aspectRatio = (target.bitmap.width.toFloat() / target.bitmap.height.coerceAtLeast(1).toFloat())
            val outAspect = (canvasWidth / canvasHeight.coerceAtLeast(1f))
            val cosR = cos(corr.torsoRollDeltaRad)
            val sinR = sin(corr.torsoRollDeltaRad)

            val rbfSigmaSq = 0.032f
            val mouthSigmaSq = (target.faceWidth * 0.25f).let { it * it }.coerceAtLeast(0.0012f)
            val eyeSigmaSq = (target.faceWidth * 0.14f).let { it * it }.coerceAtLeast(0.0005f)

            val jawShiftY = signal.jawOpen * target.faceHeight * 0.20f * corr.uniformScale
            val smileShiftX = signal.smile * target.faceWidth * 0.11f * corr.uniformScale
            val smileLiftY = -signal.smile * target.faceHeight * 0.05f * corr.uniformScale

            var idx = 0
            for (row in 0..RET_ROWS) {
                val v = row.toFloat() / RET_ROWS
                for (col in 0..RET_COLS) {
                    val u = col.toFloat() / RET_COLS

                    // 1. Global similarity transform of vertex around targetRoot -> drivingRoot
                    val relU = (u - corr.targetRoot.x) * (aspectRatio / outAspect)
                    val relV = v - corr.targetRoot.y
                    val rotU = (relU * cosR - relV * sinR) * corr.uniformScale
                    val rotV = (relU * sinR + relV * cosR) * corr.uniformScale
                    val rigidX = corr.drivingRoot.x + rotU
                    val rigidY = corr.drivingRoot.y + rotV

                    // 2. Multi-joint articulated displacement field from RBF joint correspondences
                    var weightSum = 0f
                    var weightedX = 0f
                    var weightedY = 0f

                    for (k in corr.sourceAnchors.indices) {
                        val s = corr.sourceAnchors[k]
                        val d = corr.destAnchors[k]
                        val du = u - s.x
                        val dv = v - s.y
                        val distSq = du * du + dv * dv
                        val w = exp((-distSq / rbfSigmaSq).toDouble()).toFloat()
                        if (w > 0.002f) {
                            // Local offset preserving part geometry around joint k scaled to driving body
                            val localX = d.x + ((du * (aspectRatio / outAspect)) * cosR - dv * sinR) * corr.uniformScale
                            val localY = d.y + ((du * (aspectRatio / outAspect)) * sinR + dv * cosR) * corr.uniformScale
                            weightedX += w * localX
                            weightedY += w * localY
                            weightSum += w
                        }
                    }

                    // Smoothly blend rigid fallback + articulated bone deformation so mesh never folds
                    val blendFactor = (weightSum / (weightSum + 0.25f)).coerceIn(0f, 0.92f)
                    var outNormX = if (weightSum > 0.001f) {
                        val artX = weightedX / weightSum
                        rigidX * (1f - blendFactor) + artX * blendFactor
                    } else {
                        rigidX
                    }
                    var outNormY = if (weightSum > 0.001f) {
                        val artY = weightedY / weightSum
                        rigidY * (1f - blendFactor) + artY * blendFactor
                    } else {
                        rigidY
                    }

                    // 3. Facial expression overlay (jaw, smile, eye blink)
                    val cdx = u - target.chin.x
                    val cdy = v - (target.mouthCenter.y + target.faceHeight * 0.16f)
                    val jawW = exp((-(cdx * cdx + cdy * cdy) / mouthSigmaSq).toDouble()).toFloat()
                    outNormY += jawShiftY * jawW

                    if (signal.smile > 0.02f) {
                        val mlDx = u - target.mouthLeft.x
                        val mlDy = v - target.mouthLeft.y
                        val wL = exp((-(mlDx * mlDx + mlDy * mlDy) / (mouthSigmaSq * 0.55f)).toDouble()).toFloat()
                        outNormX -= smileShiftX * wL
                        outNormY += smileLiftY * wL

                        val mrDx = u - target.mouthRight.x
                        val mrDy = v - target.mouthRight.y
                        val wR = exp((-(mrDx * mrDx + mrDy * mrDy) / (mouthSigmaSq * 0.55f)).toDouble()).toFloat()
                        outNormX += smileShiftX * wR
                        outNormY += smileLiftY * wR
                    }

                    if (signal.blinkLeft > 0.14f) {
                        val ex = u - target.leftEye.x
                        val ey = v - (target.leftEye.y - target.faceHeight * 0.04f)
                        val ew = exp((-(ex * ex + ey * ey) / eyeSigmaSq).toDouble()).toFloat()
                        outNormY += signal.blinkLeft * target.faceHeight * 0.055f * corr.uniformScale * ew
                    }
                    if (signal.blinkRight > 0.14f) {
                        val ex = u - target.rightEye.x
                        val ey = v - (target.rightEye.y - target.faceHeight * 0.04f)
                        val ew = exp((-(ex * ex + ey * ey) / eyeSigmaSq).toDouble()).toFloat()
                        outNormY += signal.blinkRight * target.faceHeight * 0.055f * corr.uniformScale * ew
                    }

                    verts[idx++] = outNormX * canvasWidth
                    verts[idx++] = outNormY * canvasHeight
                }
            }
            return verts
        }

        private fun buildExpressionOnlyMesh(
            rect: RectF,
            target: PuppetTargetModel,
            signal: MotionDriveSignal
        ): FloatArray {
            // Expression warp with yaw/pitch/roll zeroed because Canvas handles 2D alignment cleanly
            return MotionPuppetWarper.buildDeformedMesh(
                rect = rect,
                target = target,
                signal = signal.copy(
                    rollDeltaDeg = 0f,
                    torsoLeanX = 0f,
                    torsoLiftY = 0f,
                    leftArmDeltaX = 0f,
                    leftArmDeltaY = 0f,
                    rightArmDeltaX = 0f,
                    rightArmDeltaY = 0f
                )
            )
        }

        private fun mapNormToCanvasNormX(
            normX: Float,
            srcW: Int,
            srcH: Int,
            canvasW: Float,
            canvasH: Float
        ): Float {
            if (srcW <= 0 || srcH <= 0 || canvasW <= 0f || canvasH <= 0f) return normX
            val scale = max(canvasW / srcW.toFloat(), canvasH / srcH.toFloat())
            val drawW = srcW * scale
            val left = (canvasW - drawW) * 0.5f
            return (left + normX * drawW) / canvasW
        }

        private fun mapNormToCanvasNormY(
            normY: Float,
            srcW: Int,
            srcH: Int,
            canvasW: Float,
            canvasH: Float
        ): Float {
            if (srcW <= 0 || srcH <= 0 || canvasW <= 0f || canvasH <= 0f) return normY
            val scale = max(canvasW / srcW.toFloat(), canvasH / srcH.toFloat())
            val drawH = srcH * scale
            val top = (canvasH - drawH) * 0.5f
            return (top + normY * drawH) / canvasH
        }

        private fun mapNormToCanvasX(
            normX: Float,
            srcW: Int,
            srcH: Int,
            canvasW: Float,
            canvasH: Float
        ): Float = mapNormToCanvasNormX(normX, srcW, srcH, canvasW, canvasH) * canvasW

        private fun mapNormToCanvasY(
            normY: Float,
            srcW: Int,
            srcH: Int,
            canvasW: Float,
            canvasH: Float
        ): Float = mapNormToCanvasNormY(normY, srcW, srcH, canvasW, canvasH) * canvasH
    }
}
