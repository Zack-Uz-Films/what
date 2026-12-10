package com.example.domain.puppet

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.example.domain.analyzer.AnchorListStabilizer
import com.example.domain.analyzer.OneEuroScalarFilter
import com.example.domain.model.ActorReplaceMode
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.Point3D
import com.example.media.CleanPlateBuilder
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

data class JointCorrespondences(
    val sourceAnchors: List<PuppetAnchorPoint>,
    val destAnchors: List<PuppetAnchorPoint>,
    val targetRoot: PuppetAnchorPoint,
    val drivingRoot: PuppetAnchorPoint,
    val uniformScale: Float,
    val torsoRollDeltaRad: Float,
    val headRollDeltaRad: Float,
    val shadowCenter: PuppetAnchorPoint,
    val shadowWidthNorm: Float
)

/**
 * Replaces the actor inside a driving video with the person from a target photo.
 * - Sorted left/right eye roll calculation prevents +-180 deg flips when landmarks reverse on X.
 * - Independent Neck-Head 3D pivot (yaw, pitch, roll) makes head turns/nods follow the driving video cleanly.
 */
class ActorRetargeter {

    private val anchorStabilizer = AnchorListStabilizer(minCutoff = 2.0f, beta = 1.9f)
    private val rootXFilter = OneEuroScalarFilter(minCutoff = 1.8f, beta = 1.6f)
    private val rootYFilter = OneEuroScalarFilter(minCutoff = 1.8f, beta = 1.6f)
    private val scaleFilter = OneEuroScalarFilter(minCutoff = 1.5f, beta = 0.35f)
    private val torsoRollFilter = OneEuroScalarFilter(minCutoff = 1.8f, beta = 0.25f)
    private val headRollFilter = OneEuroScalarFilter(minCutoff = 2.2f, beta = 0.25f)
    private var lastFilterTimestampMs: Long = -1L
    private val heldPoseJoints = HashMap<Int, Pair<Point3D, Int>>()
    private var cachedFeatheredHead: Bitmap? = null
    private var cachedHeadSourceRef: Bitmap? = null
    private var cachedTargetModelRef: PuppetTargetModel? = null

    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun reset() {
        anchorStabilizer.reset()
        rootXFilter.reset()
        rootYFilter.reset()
        scaleFilter.reset()
        torsoRollFilter.reset()
        headRollFilter.reset()
        lastFilterTimestampMs = -1L
        heldPoseJoints.clear()
    }

    fun release() {
        cachedFeatheredHead?.recycle()
        cachedFeatheredHead = null
        cachedHeadSourceRef = null
        cachedTargetModelRef = null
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
        val continuousFrame = holdTransientOccludedPoseJoints(drivingFrame)
        val rawCorr = buildCorrespondences(target, continuousFrame, canvasWidth, canvasHeight)
        val smoothedCorr = smoothCorrespondences(rawCorr, continuousFrame.timestampMs)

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
        MotionPuppetWarper.drawDynamicMouthCavityFromVerts(
            canvas = canvas,
            verts = verts,
            cols = RET_COLS,
            rows = RET_ROWS,
            target = target,
            signal = signal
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
        val dForehead = drivingFrame.face?.landmarks?.getOrNull(10)
        val dChin = drivingFrame.face?.landmarks?.getOrNull(152)

        val drivingFaceW = when {
            dCheekL != null && dCheekR != null -> hypot(dCheekR.x - dCheekL.x, dCheekR.y - dCheekL.y)
            dLeftEye != null && dRightEye != null -> hypot(dRightEye.x - dLeftEye.x, dRightEye.y - dLeftEye.y) * 2.15f
            else -> target.faceWidth
        }.coerceIn(0.06f, 0.78f)

        val drvImgW = drivingFrame.imageWidth.coerceAtLeast(1).toFloat()
        val drvImgH = drivingFrame.imageHeight.coerceAtLeast(1).toFloat()
        val cropScale = max(canvasWidth / drvImgW, canvasHeight / drvImgH)
        val drivingFacePxW = drivingFaceW * drvImgW * cropScale * 1.04f
        val targetFacePxInHead = (target.faceWidth * headCutout.width.toFloat()).coerceAtLeast(12f)
        val widthScale = drivingFacePxW / targetFacePxInHead
        val heightScale = if (dForehead != null && dChin != null) {
            val drvFacePxH = hypot(dChin.x - dForehead.x, dChin.y - dForehead.y) * drvImgH * cropScale * 1.03f
            val tgtFacePxH = (target.faceHeight * headCutout.height.toFloat()).coerceAtLeast(14f)
            drvFacePxH / tgtFacePxH
        } else {
            widthScale
        }
        val headPxScale = (widthScale * 0.65f + heightScale * 0.35f).coerceIn(0.25f, 4.2f)

        // Sorted eyes prevent +-180 deg atan2 wrap-around bugs
        val drivingRollDeg = if (dLeftEye != null && dRightEye != null) {
            computeSortedEyeRollDeg(dLeftEye.x, dLeftEye.y, dRightEye.x, dRightEye.y)
        } else {
            (drivingFrame.face?.headRollDegrees ?: 0f).coerceIn(-45f, 45f)
        }
        val targetEyeRollDeg = computeSortedEyeRollDeg(
            target.leftEye.x,
            target.leftEye.y,
            target.rightEye.x,
            target.rightEye.y
        )
        val rollDelta = (drivingRollDeg - targetEyeRollDeg).coerceIn(-42f, 42f)

        val dstW = headCutout.width.toFloat() * headPxScale
        val dstH = headCutout.height.toFloat() * headPxScale

        val srcFacePxX = target.faceCenter.x * dstW
        val srcFacePxY = target.faceCenter.y * dstH
        val dstFacePxX = mapNormToCanvasX(drivingNose.x, drivingFrame.imageWidth, drivingFrame.imageHeight, canvasWidth, canvasHeight)
        val dstFacePxY = mapNormToCanvasY(drivingNose.y, drivingFrame.imageWidth, drivingFrame.imageHeight, canvasWidth, canvasHeight)

        // Include natural 3D yaw + pitch offset while Canvas handles 2D roll pivot
        val rect = RectF(0f, 0f, dstW, dstH)
        val localVerts = buildExpressionOnlyMesh(rect, target, signal)

        val yawRad = Math.toRadians(signal.yawDeltaDeg.toDouble()).toFloat()
        val yawScaleX = (1f - abs(sin(yawRad)) * 0.14f).coerceIn(0.78f, 1.04f)
        val yawShiftPx = -sin(yawRad) * drivingFacePxW * 0.08f
        val pitchShiftPx = sin(Math.toRadians(signal.pitchDeltaDeg.toDouble())).toFloat() * drivingFacePxW * 0.08f

        canvas.save()
        canvas.translate(dstFacePxX + yawShiftPx, dstFacePxY + pitchShiftPx)
        canvas.rotate(rollDelta)
        canvas.scale(yawScaleX, 1f)
        canvas.translate(-srcFacePxX, -srcFacePxY)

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
        MotionPuppetWarper.drawDynamicMouthCavityFromVerts(
            canvas = canvas,
            verts = localVerts,
            cols = MotionPuppetWarper.MESH_COLS,
            rows = MotionPuppetWarper.MESH_ROWS,
            target = target,
            signal = signal
        )
        canvas.restore()
    }

    private fun getOrBuildFeatheredHead(target: PuppetTargetModel): Bitmap {
        val baseSrc = target.segmentedCutout?.takeIf { !it.isRecycled } ?: target.bitmap
        val cached = cachedFeatheredHead
        if (cached != null && !cached.isRecycled &&
            cachedHeadSourceRef === baseSrc && cachedTargetModelRef === target
        ) {
            return cached
        }
        cached?.recycle()

        val w = baseSrc.width
        val h = baseSrc.height
        val srcPixels = IntArray(w * h)
        baseSrc.getPixels(srcPixels, 0, w, 0, 0, w, h)

        val rawPixels = if (target.bitmap !== baseSrc && !target.bitmap.isRecycled) {
            val scaledRaw = if (target.bitmap.width == w && target.bitmap.height == h) {
                target.bitmap
            } else {
                Bitmap.createScaledBitmap(target.bitmap, w, h, true)
            }
            val arr = IntArray(w * h)
            scaledRaw.getPixels(arr, 0, w, 0, 0, w, h)
            if (scaledRaw !== target.bitmap) scaledRaw.recycle()
            arr
        } else {
            srcPixels
        }

        val out = buildJawlineClippedHeadPixels(
            srcPixels = srcPixels,
            rawPixels = rawPixels,
            w = w,
            h = h,
            target = target
        )
        val built = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        cachedFeatheredHead = built
        cachedHeadSourceRef = baseSrc
        cachedTargetModelRef = target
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

        val rScale = 1f + (rGain - 1f) * 0.68f
        val gScale = 1f + (gGain - 1f) * 0.68f
        val bScale = 1f + (bGain - 1f) * 0.68f

        val cm = ColorMatrix().apply {
            setScale(rScale, gScale, bScale, 1f)
        }
        return ColorMatrixColorFilter(cm)
    }

    private fun holdTransientOccludedPoseJoints(driving: HolisticFrameResult): HolisticFrameResult {
        val rawPose = driving.poseLandmarks
        if (rawPose.size < 33) return driving
        val updated = MutableList(rawPose.size) { idx ->
            val pt = rawPose[idx]
            if (pt.visibility >= 0.25f) {
                heldPoseJoints[idx] = pt to 0
                pt
            } else {
                val cached = heldPoseJoints[idx]
                if (cached != null && cached.second < 4) {
                    heldPoseJoints[idx] = cached.first to (cached.second + 1)
                    cached.first.copy(visibility = 0.28f)
                } else {
                    heldPoseJoints.remove(idx)
                    pt
                }
            }
        }
        return driving.copy(poseLandmarks = updated)
    }

    private fun smoothCorrespondences(corr: JointCorrespondences, timestampMs: Long): JointCorrespondences {
        val dtSec = if (timestampMs > lastFilterTimestampMs && lastFilterTimestampMs > 0L) {
            ((timestampMs - lastFilterTimestampMs) / 1000f).coerceIn(0.008f, 0.2f)
        } else {
            0.05f
        }
        if (timestampMs > 0L) lastFilterTimestampMs = timestampMs

        val smoothedAnchors = anchorStabilizer.filter(corr.destAnchors, timestampMs)
        val smoothedRoot = PuppetAnchorPoint(
            x = rootXFilter.filter(corr.drivingRoot.x, dtSec),
            y = rootYFilter.filter(corr.drivingRoot.y, dtSec)
        )
        return corr.copy(
            destAnchors = smoothedAnchors,
            drivingRoot = smoothedRoot,
            uniformScale = scaleFilter.filter(corr.uniformScale, dtSec).coerceIn(0.45f, 2.2f),
            torsoRollDeltaRad = torsoRollFilter.filter(corr.torsoRollDeltaRad, dtSec),
            headRollDeltaRad = headRollFilter.filter(corr.headRollDeltaRad, dtSec)
        )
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
        const val RET_COLS = 34
        const val RET_ROWS = 34

        /**
         * Computes roll angle in degrees using horizontally sorted eye landmarks (`minX -> maxX`),
         * preventing +-180 deg flips when anatomical indices reverse horizontally.
         */
        fun computeSortedEyeRollDeg(
            eyeAx: Float,
            eyeAy: Float,
            eyeBx: Float,
            eyeBy: Float
        ): Float {
            val (lx, ly, rx, ry) = if (eyeAx <= eyeBx) {
                floatArrayOf(eyeAx, eyeAy, eyeBx, eyeBy)
            } else {
                floatArrayOf(eyeBx, eyeBy, eyeAx, eyeAy)
            }
            val dx = (rx - lx).coerceAtLeast(1e-4f)
            val dy = ry - ly
            return Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat().coerceIn(-60f, 60f)
        }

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
            fun drvPose(idx: Int, minVis: Float = 0.25f): PuppetAnchorPoint? =
                pose.getOrNull(idx)?.takeIf { it.visibility > minVis }?.let { pt ->
                    PuppetAnchorPoint(
                        mapNormToCanvasNormX(pt.x, driving.imageWidth, driving.imageHeight, canvasWidth, canvasHeight),
                        mapNormToCanvasNormY(pt.y, driving.imageWidth, driving.imageHeight, canvasWidth, canvasHeight)
                    )
                }

            val srcAnchors = mutableListOf<PuppetAnchorPoint>()
            val dstAnchors = mutableListOf<PuppetAnchorPoint>()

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

            val dNose = driving.face?.landmarks?.getOrNull(1)?.let { pt ->
                PuppetAnchorPoint(
                    mapNormToCanvasNormX(pt.x, driving.imageWidth, driving.imageHeight, canvasWidth, canvasHeight),
                    mapNormToCanvasNormY(pt.y, driving.imageWidth, driving.imageHeight, canvasWidth, canvasHeight)
                )
            } ?: drvPose(0)
            addPair(target.faceCenter, dNose)

            val faceCanvasX = dNose?.x ?: dShoulderMid.x
            var handLeftWrist: PuppetAnchorPoint? = null
            var handRightWrist: PuppetAnchorPoint? = null
            for (hand in driving.hands) {
                val wristPt = hand.landmarks.firstOrNull() ?: hand.landmarks.getOrNull(9) ?: continue
                val mapped = PuppetAnchorPoint(
                    mapNormToCanvasNormX(wristPt.x, driving.imageWidth, driving.imageHeight, canvasWidth, canvasHeight),
                    mapNormToCanvasNormY(wristPt.y, driving.imageWidth, driving.imageHeight, canvasWidth, canvasHeight)
                )
                if (mapped.x >= faceCanvasX) {
                    if (handLeftWrist == null) handLeftWrist = mapped
                } else {
                    if (handRightWrist == null) handRightWrist = mapped
                }
            }

            val tgtLs = target.leftShoulder
            val tgtRs = target.rightShoulder
            val tgtLw = target.leftWrist ?: tgtLs?.let {
                PuppetAnchorPoint((it.x + 0.06f).coerceAtMost(0.92f), (it.y + 0.16f).coerceAtMost(0.90f))
            }
            val tgtRw = target.rightWrist ?: tgtRs?.let {
                PuppetAnchorPoint((it.x - 0.06f).coerceAtLeast(0.08f), (it.y + 0.16f).coerceAtMost(0.90f))
            }

            addPair(tgtLs, dLs)
            addPair(tgtRs, dRs)
            addPair(target.leftElbow, drvPose(13, minVis = 0.20f))
            addPair(target.rightElbow, drvPose(14, minVis = 0.20f))
            addPair(tgtLw, drvPose(15, minVis = 0.20f) ?: handLeftWrist)
            addPair(tgtRw, drvPose(16, minVis = 0.20f) ?: handRightWrist)
            addPair(target.leftHip, drvPose(23))
            addPair(target.rightHip, drvPose(24))
            addPair(target.leftKnee, drvPose(25))
            addPair(target.rightKnee, drvPose(26))
            addPair(target.leftAnkle, drvPose(27))
            addPair(target.rightAnkle, drvPose(28))

            if (srcAnchors.isEmpty()) {
                srcAnchors.add(tShoulderMid)
                dstAnchors.add(dShoulderMid)
            }

            val torsoRollDeltaRad = if (dLs != null && dRs != null && target.leftShoulder != null && target.rightShoulder != null) {
                val dDeg = computeSortedEyeRollDeg(dLs.x, dLs.y, dRs.x, dRs.y)
                val tDeg = computeSortedEyeRollDeg(target.leftShoulder.x, target.leftShoulder.y, target.rightShoulder.x, target.rightShoulder.y)
                Math.toRadians((dDeg - tDeg).coerceIn(-45f, 45f).toDouble()).toFloat()
            } else {
                0f
            }

            val dEyeA = driving.face?.landmarks?.getOrNull(159) ?: driving.poseLandmarks.getOrNull(2)
            val dEyeB = driving.face?.landmarks?.getOrNull(386) ?: driving.poseLandmarks.getOrNull(5)
            val headRollDeltaDeg = if (dEyeA != null && dEyeB != null) {
                val drvHeadDeg = computeSortedEyeRollDeg(dEyeA.x, dEyeA.y, dEyeB.x, dEyeB.y)
                val tgtHeadDeg = computeSortedEyeRollDeg(target.leftEye.x, target.leftEye.y, target.rightEye.x, target.rightEye.y)
                (drvHeadDeg - tgtHeadDeg).coerceIn(-45f, 45f)
            } else {
                Math.toDegrees(torsoRollDeltaRad.toDouble()).toFloat()
            }
            val headRollDeltaRad = Math.toRadians(headRollDeltaDeg.toDouble()).toFloat()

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
                torsoRollDeltaRad = torsoRollDeltaRad,
                headRollDeltaRad = headRollDeltaRad,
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

            // Independent Head-Neck 3D orientation parameters around target.faceCenter
            val headRelRollRad = (corr.headRollDeltaRad - corr.torsoRollDeltaRad).coerceIn(-0.75f, 0.75f)
            val cosH = cos(headRelRollRad)
            val sinH = sin(headRelRollRad)
            val yawRad = Math.toRadians(signal.yawDeltaDeg.toDouble()).toFloat()
            val pitchRad = Math.toRadians(signal.pitchDeltaDeg.toDouble()).toFloat()
            val headRadius = max(target.faceWidth, target.faceHeight) * 1.15f
            val headSigmaSq = (headRadius * headRadius).coerceAtLeast(0.015f)
            val yawShiftX = -sin(yawRad) * target.faceWidth * 0.44f * corr.uniformScale
            val pitchShiftY = sin(pitchRad) * target.faceHeight * 0.38f * corr.uniformScale

            val rbfSigmaSq = 0.032f
            val mouthSigmaSq = (target.faceWidth * 0.22f).let { it * it }.coerceAtLeast(0.0009f)
            val eyeSigmaSq = (target.faceWidth * 0.14f).let { it * it }.coerceAtLeast(0.0005f)

            val jawShiftY = signal.jawOpen * target.faceHeight * 0.145f * corr.uniformScale
            val smileShiftX = signal.smile * target.faceWidth * 0.10f * corr.uniformScale
            val smileLiftY = -signal.smile * target.faceHeight * 0.045f * corr.uniformScale
            val lipHalfBand = (target.faceHeight * 0.022f).coerceAtLeast(0.006f)

            var idx = 0
            for (row in 0..RET_ROWS) {
                val v = row.toFloat() / RET_ROWS
                val noseFade = ((v - (target.faceCenter.y + target.faceHeight * 0.04f)) / (target.faceHeight * 0.08f).coerceAtLeast(0.015f)).coerceIn(0f, 1f)
                for (col in 0..RET_COLS) {
                    val u = col.toFloat() / RET_COLS

                    val relU = (u - corr.targetRoot.x) * (aspectRatio / outAspect)
                    val relV = v - corr.targetRoot.y
                    val rotU = (relU * cosR - relV * sinR) * corr.uniformScale
                    val rotV = (relU * sinR + relV * cosR) * corr.uniformScale
                    val rigidX = corr.drivingRoot.x + rotU
                    val rigidY = corr.drivingRoot.y + rotV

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
                            val localX = d.x + ((du * (aspectRatio / outAspect)) * cosR - dv * sinR) * corr.uniformScale
                            val localY = d.y + ((du * (aspectRatio / outAspect)) * sinR + dv * cosR) * corr.uniformScale
                            weightedX += w * localX
                            weightedY += w * localY
                            weightSum += w
                        }
                    }

                    val blendFactor = (weightSum / (weightSum + 0.18f)).coerceIn(0f, 0.96f)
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

                    // Independent Neck-Head 3D yaw, pitch, and head-relative roll
                    val hdx = u - target.faceCenter.x
                    val hdy = v - target.faceCenter.y
                    val headDistSq = hdx * hdx + hdy * hdy
                    val headW = exp((-headDistSq / headSigmaSq).toDouble()).toFloat()
                    if (headW > 0.01f) {
                        val hRotDx = (hdx * cosH - hdy * sinH - hdx) * corr.uniformScale * (aspectRatio / outAspect)
                        val hRotDy = (hdx * sinH + hdy * cosH - hdy) * corr.uniformScale
                        outNormX += (hRotDx + yawShiftX) * headW
                        outNormY += (hRotDy + pitchShiftY) * headW
                    }

                    // Smooth facial expression overlay (anatomical lip parting without vertical smearing)
                    if (signal.jawOpen > 0.04f && noseFade > 0.01f) {
                        val tLower = ((v - (target.mouthCenter.y - lipHalfBand * 0.35f)) / (lipHalfBand * 2.1f)).coerceIn(0f, 1f)
                        val lowerSmooth = tLower * tLower * (3f - 2f * tLower)
                        val cdx = u - target.mouthCenter.x
                        val cdy = v - (target.mouthCenter.y + target.faceHeight * 0.10f)
                        val jawW = exp((-(cdx * cdx) / (mouthSigmaSq * 1.15f) - (cdy * cdy) / (mouthSigmaSq * 1.85f)).toDouble()).toFloat()
                        outNormY += jawShiftY * jawW * lowerSmooth

                        if (lowerSmooth < 0.85f) {
                            val udy = v - (target.mouthCenter.y - lipHalfBand * 0.8f)
                            val upperW = exp((-(cdx * cdx) / (mouthSigmaSq * 0.75f) - (udy * udy) / (mouthSigmaSq * 0.38f)).toDouble()).toFloat()
                            outNormY -= jawShiftY * 0.14f * upperW * (1f - lowerSmooth) * noseFade
                        }
                    }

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
        ): Float = mapNormToCanvasNormX(normX, srcW, srcH, canvasW, canvasHeightFallback(canvasW, canvasH)) * canvasW

        private fun mapNormToCanvasY(
            normY: Float,
            srcW: Int,
            srcH: Int,
            canvasW: Float,
            canvasH: Float
        ): Float = mapNormToCanvasNormY(normY, srcW, srcH, canvasW, canvasHeightFallback(canvasW, canvasH)) * canvasH

        private fun canvasHeightFallback(w: Float, h: Float): Float = h.coerceAtLeast(1f)

        /**
         * Clips a head cutout strictly to the target face jawline contour + hair crown,
         * preventing neck armor, shirt collars, and outer portrait backgrounds from leaking.
         */
        fun buildJawlineClippedHeadPixels(
            srcPixels: IntArray,
            rawPixels: IntArray,
            w: Int,
            h: Int,
            target: PuppetTargetModel
        ): IntArray {
            val out = IntArray(w * h)
            val contour = target.faceOvalContour

            // Collect periphery background color samples from upper corners/side edges for edge defringing
            val bgSamples = ArrayList<Int>(24)
            if (w > 8 && h > 8) {
                val sampleCols = intArrayOf(2, w / 8, w - 1 - w / 8, w - 3)
                val sampleRows = intArrayOf(2, h / 10, h / 4)
                for (sy in sampleRows) {
                    val ry = sy.coerceIn(0, h - 1)
                    for (sx in sampleCols) {
                        val rx = sx.coerceIn(0, w - 1)
                        val px = rawPixels[ry * w + rx]
                        val srcMaskA = Color.alpha(srcPixels[ry * w + rx])
                        if (srcMaskA < 180 || rx < w / 6 || rx > (w * 5) / 6) {
                            bgSamples.add(px)
                        }
                    }
                }
            }

            if (contour.size >= 12) {
                // Rasterize scanline minU/maxU bounds from the exact MediaPipe face oval polygon
                val rowMinU = FloatArray(h) { Float.POSITIVE_INFINITY }
                val rowMaxU = FloatArray(h) { Float.NEGATIVE_INFINITY }
                var minOvalY = 1f
                var maxOvalY = 0f
                for (pt in contour) {
                    if (pt.y < minOvalY) minOvalY = pt.y
                    if (pt.y > maxOvalY) maxOvalY = pt.y
                }
                val n = contour.size
                for (i in 0 until n) {
                    val a = contour[i]
                    val b = contour[(i + 1) % n]
                    val y0 = (minOf(a.y, b.y) * (h - 1)).toInt().coerceIn(0, h - 1)
                    val y1 = (maxOf(a.y, b.y) * (h - 1)).toInt().coerceIn(0, h - 1)
                    for (y in y0..y1) {
                        val v = y.toFloat() / (h - 1).coerceAtLeast(1).toFloat()
                        val t = if (abs(b.y - a.y) < 1e-5f) 0.5f else ((v - a.y) / (b.y - a.y)).coerceIn(0f, 1f)
                        val uCross = a.x + (b.x - a.x) * t
                        if (uCross < rowMinU[y]) rowMinU[y] = uCross
                        if (uCross > rowMaxU[y]) rowMaxU[y] = uCross
                    }
                }

                val chinCutoffV = maxOf(target.chin.y, maxOvalY) + target.faceHeight * 0.025f
                val crownTopV = (minOvalY - target.faceHeight * 0.34f).coerceAtLeast(0.01f)
                val crownCenterV = minOvalY
                val crownHalfW = (target.faceWidth * 0.62f).coerceIn(0.08f, 0.45f)
                val featherUV = (target.faceWidth * 0.08f).coerceIn(0.012f, 0.055f)
                val jawTransitionV = target.faceCenter.y

                for (y in 0 until h) {
                    val v = y.toFloat() / h.toFloat()
                    if (v > chinCutoffV || v < crownTopV) continue

                    val row = y * w
                    val chinFade = if (v > maxOvalY - target.faceHeight * 0.02f) {
                        ((chinCutoffV - v) / (target.faceHeight * 0.045f).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                    } else 1f

                    val hasPolyRow = rowMinU[y].isFinite() && rowMaxU[y].isFinite()
                    val crownT = if (v < crownCenterV) {
                        val dv = ((crownCenterV - v) / (crownCenterV - crownTopV).coerceAtLeast(0.02f)).coerceIn(0f, 1f)
                        kotlin.math.sqrt((1f - dv * dv).coerceAtLeast(0f))
                    } else 1f

                    val leftBound = if (hasPolyRow) {
                        val extraSide = if (v < jawTransitionV) target.faceWidth * 0.08f else target.faceWidth * 0.02f
                        rowMinU[y] - extraSide
                    } else {
                        target.faceCenter.x - crownHalfW * crownT
                    }
                    val rightBound = if (hasPolyRow) {
                        val extraSide = if (v < jawTransitionV) target.faceWidth * 0.08f else target.faceWidth * 0.02f
                        rowMaxU[y] + extraSide
                    } else {
                        target.faceCenter.x + crownHalfW * crownT
                    }
                    val isUpperHairBand = v < crownCenterV + target.faceHeight * 0.14f

                    for (x in 0 until w) {
                        val u = x.toFloat() / w.toFloat()
                        val distOutside = maxOf(leftBound - u, u - rightBound, 0f)
                        val sideAlpha = (1f - distOutside / featherUV).coerceIn(0f, 1f)
                        if (sideAlpha <= 0f) continue

                        val px = srcPixels[row + x]
                        val srcA = Color.alpha(px) / 255f
                        val insideCoreFace = hasPolyRow && u >= rowMinU[y] + 0.01f && u <= rowMaxU[y] - 0.01f && v <= maxOvalY - 0.01f

                        var effectiveMaskA = if (insideCoreFace) {
                            1f
                        } else {
                            // Suppress ambient portrait background halo in hair & outer cheek band
                            var defringe = 1f
                            if (bgSamples.isNotEmpty() && (isUpperHairBand || distOutside > 0f || srcA < 0.96f)) {
                                val r = Color.red(px)
                                val g = Color.green(px)
                                val b = Color.blue(px)
                                var minDistSq = Int.MAX_VALUE
                                for (bg in bgSamples) {
                                    val dr = r - Color.red(bg)
                                    val dg = g - Color.green(bg)
                                    val db = b - Color.blue(bg)
                                    val dSq = dr * dr + dg * dg + db * db
                                    if (dSq < minDistSq) minDistSq = dSq
                                }
                                if (minDistSq < 2800) {
                                    defringe = (minDistSq / 2800f).coerceIn(0f, 1f)
                                }
                            }
                            srcA * defringe
                        }

                        val combined = (sideAlpha * chinFade * effectiveMaskA * 255f).toInt().coerceIn(0, 255)
                        if (combined > 4) {
                            out[row + x] = (combined shl 24) or (px and 0x00FFFFFF)
                        }
                    }
                }
                return out
            }

            // Tight fallback oval clamped strictly at chin line (no chest/collar bleed)
            val cx = target.faceCenter.x
            val cy = target.faceCenter.y - target.faceHeight * 0.10f
            val rx = (target.faceWidth * 0.68f).coerceIn(0.14f, 0.42f)
            val ry = (target.faceHeight * 0.68f).coerceIn(0.16f, 0.44f)
            val chinHardCut = target.chin.y + target.faceHeight * 0.03f

            for (y in 0 until h) {
                val v = y.toFloat() / h.toFloat()
                if (v > chinHardCut) continue
                val ny = (v - cy) / ry
                val nySq = ny * ny
                val chinFade = if (v > target.chin.y - target.faceHeight * 0.03f) {
                    ((chinHardCut - v) / (target.faceHeight * 0.06f).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                } else 1f
                val row = y * w
                for (x in 0 until w) {
                    val u = x.toFloat() / w.toFloat()
                    val nx = (u - cx) / rx
                    val dist = kotlin.math.sqrt(nx * nx + nySq)
                    val ovalAlpha = ((1.02f - dist) / 0.28f).coerceIn(0f, 1f)
                    if (ovalAlpha <= 0f) continue
                    val px = srcPixels[row + x]
                    val srcA = Color.alpha(px) / 255f
                    val combinedA = ((ovalAlpha * chinFade * srcA) * 255f).toInt().coerceIn(0, 255)
                    if (combinedA > 4) {
                        out[row + x] = (combinedA shl 24) or (px and 0x00FFFFFF)
                    }
                }
            }
            return out
        }
    }
}
