package com.example.ui.components

import android.graphics.BlurMaskFilter
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import com.example.domain.model.ArEffectType
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.Point3D
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

@Composable
fun ArEffectsOverlay(
    result: HolisticFrameResult?,
    effect: ArEffectType,
    scaleMode: OverlayScaleMode,
    modifier: Modifier = Modifier
) {
    if (effect == ArEffectType.NONE) return
    Canvas(modifier = modifier.fillMaxSize()) {
        if (result == null || result.imageWidth <= 0 || result.imageHeight <= 0) return@Canvas
        ArEffectsRenderer.drawEffect(
            canvas = drawContext.canvas.nativeCanvas,
            canvasWidth = size.width,
            canvasHeight = size.height,
            result = result,
            effect = effect,
            fillCenter = scaleMode == OverlayScaleMode.FILL_CENTER
        )
    }
}

object ArEffectsRenderer {

    private val CYAN = AndroidColor.parseColor("#00E5FF")
    private val MINT = AndroidColor.parseColor("#10B981")
    private val GOLD = AndroidColor.parseColor("#F59E0B")
    private val IRIS = AndroidColor.parseColor("#818CF8")
    private val CORAL = AndroidColor.parseColor("#FB7185")

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        maskFilter = BlurMaskFilter(14f, BlurMaskFilter.Blur.NORMAL)
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = CYAN
        textSize = 26f
        isFakeBoldText = true
    }

    fun drawEffect(
        canvas: AndroidCanvas,
        canvasWidth: Float,
        canvasHeight: Float,
        result: HolisticFrameResult,
        effect: ArEffectType,
        fillCenter: Boolean = true
    ) {
        if (effect == ArEffectType.NONE || result.imageWidth <= 0 || result.imageHeight <= 0) return

        val imgW = result.imageWidth.toFloat()
        val imgH = result.imageHeight.toFloat()
        val scale = if (fillCenter) max(canvasWidth / imgW, canvasHeight / imgH) else min(canvasWidth / imgW, canvasHeight / imgH)
        val offsetX = (canvasWidth - imgW * scale) * 0.5f
        val offsetY = (canvasHeight - imgH * scale) * 0.5f

        fun mapPt(pt: Point3D): PointF {
            val nx = if (result.isMirrored) 1f - pt.x else pt.x
            return PointF(nx * imgW * scale + offsetX, pt.y * imgH * scale + offsetY)
        }

        val timeSec = (result.timestampMs % 100_000L) / 1000f

        when (effect) {
            ArEffectType.NONE -> Unit
            ArEffectType.CYBER_VISOR -> drawCyberVisor(canvas, result, ::mapPt, timeSec)
            ArEffectType.NEON_CROWN_WINGS -> drawCrownAndWings(canvas, result, ::mapPt, timeSec)
            ArEffectType.HAND_AURA -> drawHandEnergyAura(canvas, result, ::mapPt, timeSec)
            ArEffectType.HOLO_FACE_MASK -> drawHoloFaceMask(canvas, result, ::mapPt, timeSec)
            ArEffectType.LASER_BEAMS -> drawLaserEyes(canvas, canvasWidth, canvasHeight, result, ::mapPt, timeSec)
            ArEffectType.ANIME_SPARKLE -> drawAnimeSparkle(canvas, result, ::mapPt, timeSec)
        }
    }

    private fun drawCyberVisor(
        canvas: AndroidCanvas,
        result: HolisticFrameResult,
        mapPt: (Point3D) -> PointF,
        timeSec: Float
    ) {
        val face = result.face ?: return
        val pts = face.landmarks
        if (pts.size < 468) return

        val leftEye = mapPt(pts[33])
        val rightEye = mapPt(pts[263])
        val bridge = mapPt(pts[168])
        val leftTemple = mapPt(pts[127])
        val rightTemple = mapPt(pts[356])

        val eyeSpan = hypot(rightEye.x - leftEye.x, rightEye.y - leftEye.y).coerceAtLeast(24f)
        val dx = rightEye.x - leftEye.x
        val dy = rightEye.y - leftEye.y
        val angleRad = atan2(dy.toDouble(), dx.toDouble()).toFloat()
        val perpX = -sin(angleRad)
        val perpY = cos(angleRad)

        val visorHeight = eyeSpan * 0.42f
        val topLeft = PointF(leftTemple.x + perpX * -visorHeight * 0.58f, leftTemple.y + perpY * -visorHeight * 0.58f)
        val topRight = PointF(rightTemple.x + perpX * -visorHeight * 0.58f, rightTemple.y + perpY * -visorHeight * 0.58f)
        val botRight = PointF(rightTemple.x + perpX * visorHeight * 0.48f, rightTemple.y + perpY * visorHeight * 0.48f)
        val botBridge = PointF(bridge.x + perpX * visorHeight * 0.25f, bridge.y + perpY * visorHeight * 0.25f)
        val botLeft = PointF(leftTemple.x + perpX * visorHeight * 0.48f, leftTemple.y + perpY * visorHeight * 0.48f)

        val path = Path().apply {
            moveTo(topLeft.x, topLeft.y)
            lineTo(topRight.x, topRight.y)
            lineTo(botRight.x, botRight.y)
            lineTo(botBridge.x, botBridge.y)
            lineTo(botLeft.x, botLeft.y)
            close()
        }

        fillPaint.shader = LinearGradient(
            topLeft.x, topLeft.y, botRight.x, botRight.y,
            intArrayOf(
                AndroidColor.argb(145, 0, 229, 255),
                AndroidColor.argb(150, 129, 140, 248),
                AndroidColor.argb(130, 251, 113, 133)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null

        glowPaint.color = CYAN
        glowPaint.strokeWidth = 9f
        canvas.drawPath(path, glowPaint)

        strokePaint.color = AndroidColor.WHITE
        strokePaint.strokeWidth = 3.2f
        canvas.drawPath(path, strokePaint)

        // Animated horizontal scan beam across visor
        val scanProgress = (sin(timeSec * 3.8f) + 1f) * 0.5f
        val scanStartX = leftTemple.x + (rightTemple.x - leftTemple.x) * scanProgress
        val scanStartY = leftTemple.y + (rightTemple.y - leftTemple.y) * scanProgress
        strokePaint.color = AndroidColor.argb(220, 255, 255, 255)
        strokePaint.strokeWidth = 4f
        canvas.drawLine(
            scanStartX - perpX * visorHeight * 0.45f,
            scanStartY - perpY * visorHeight * 0.45f,
            scanStartX + perpX * visorHeight * 0.40f,
            scanStartY + perpY * visorHeight * 0.40f,
            strokePaint
        )

        // Tactical reticle on right eye
        if (pts.size >= 478) {
            val iris = mapPt(pts[473])
            strokePaint.color = GOLD
            strokePaint.strokeWidth = 2.6f
            canvas.drawCircle(iris.x, iris.y, visorHeight * 0.34f, strokePaint)
            textPaint.color = CYAN
            textPaint.textSize = (visorHeight * 0.30f).coerceIn(18f, 34f)
            canvas.drawText("LOCK ${face.headYawDegrees.toInt()}°", topRight.x - visorHeight, topRight.y - 12f, textPaint)
        }
    }

    private fun drawCrownAndWings(
        canvas: AndroidCanvas,
        result: HolisticFrameResult,
        mapPt: (Point3D) -> PointF,
        timeSec: Float
    ) {
        // 1. Cyber Wings anchored to shoulders (pose landmarks 11 & 12)
        val pose = result.poseLandmarks
        if (pose.size >= 17 && pose[11].visibility > 0.35f && pose[12].visibility > 0.35f) {
            val ls = mapPt(pose[11])
            val rs = mapPt(pose[12])
            val shoulderSpan = hypot(rs.x - ls.x, rs.y - ls.y).coerceAtLeast(40f)
            val flap = sin(timeSec * 4.5f) * 0.14f + (result.bodyPosture?.motionIntensity ?: 0.2f) * 0.35f

            drawSingleWing(canvas, ls, shoulderSpan, direction = -1f, flap = flap)
            drawSingleWing(canvas, rs, shoulderSpan, direction = 1f, flap = flap)
        }

        // 2. Floating Neon Crown above head (478 face or nose pose fallback)
        val face = result.face
        val crownCenter: PointF
        val crownWidth: Float
        val tiltAngleDeg: Float
        if (face != null && face.landmarks.size >= 468) {
            val forehead = mapPt(face.landmarks[10])
            val lTemple = mapPt(face.landmarks[127])
            val rTemple = mapPt(face.landmarks[356])
            crownWidth = hypot(rTemple.x - lTemple.x, rTemple.y - lTemple.y) * 0.92f
            crownCenter = PointF(forehead.x, forehead.y - crownWidth * 0.22f)
            tiltAngleDeg = Math.toDegrees(atan2((rTemple.y - lTemple.y).toDouble(), (rTemple.x - lTemple.x).toDouble())).toFloat()
        } else if (pose.isNotEmpty() && pose[0].visibility > 0.35f) {
            val nose = mapPt(pose[0])
            crownWidth = 140f
            crownCenter = PointF(nose.x, nose.y - 110f)
            tiltAngleDeg = 0f
        } else {
            return
        }

        canvas.save()
        canvas.rotate(tiltAngleDeg, crownCenter.x, crownCenter.y)
        val halfW = crownWidth * 0.5f
        val peakH = crownWidth * 0.44f
        val floatY = sin(timeSec * 3.2f) * 6f

        val crownPath = Path().apply {
            moveTo(crownCenter.x - halfW, crownCenter.y + floatY)
            lineTo(crownCenter.x - halfW * 1.08f, crownCenter.y - peakH * 0.68f + floatY)
            lineTo(crownCenter.x - halfW * 0.45f, crownCenter.y - peakH * 0.30f + floatY)
            lineTo(crownCenter.x, crownCenter.y - peakH + floatY)
            lineTo(crownCenter.x + halfW * 0.45f, crownCenter.y - peakH * 0.30f + floatY)
            lineTo(crownCenter.x + halfW * 1.08f, crownCenter.y - peakH * 0.68f + floatY)
            lineTo(crownCenter.x + halfW, crownCenter.y + floatY)
            close()
        }

        fillPaint.shader = LinearGradient(
            crownCenter.x - halfW, crownCenter.y - peakH,
            crownCenter.x + halfW, crownCenter.y,
            intArrayOf(GOLD, CYAN, GOLD),
            null,
            Shader.TileMode.CLAMP
        )
        fillPaint.alpha = 185
        canvas.drawPath(crownPath, fillPaint)
        fillPaint.shader = null
        fillPaint.alpha = 255

        glowPaint.color = GOLD
        glowPaint.strokeWidth = 10f
        canvas.drawPath(crownPath, glowPaint)

        strokePaint.color = AndroidColor.WHITE
        strokePaint.strokeWidth = 3f
        canvas.drawPath(crownPath, strokePaint)

        // Glowing halo arc above crown
        strokePaint.color = CYAN
        strokePaint.strokeWidth = 3.5f
        canvas.drawOval(
            crownCenter.x - halfW * 0.72f,
            crownCenter.y - peakH * 1.32f + floatY,
            crownCenter.x + halfW * 0.72f,
            crownCenter.y - peakH * 1.05f + floatY,
            strokePaint
        )
        canvas.restore()
    }

    private fun drawSingleWing(
        canvas: AndroidCanvas,
        anchor: PointF,
        shoulderSpan: Float,
        direction: Float,
        flap: Float
    ) {
        val wingLen = shoulderSpan * (1.25f + flap * 0.45f)
        val wingRise = shoulderSpan * (0.85f + flap * 0.6f)
        val featherTips = listOf(
            PointF(anchor.x + direction * wingLen * 1.05f, anchor.y - wingRise * 0.95f),
            PointF(anchor.x + direction * wingLen * 0.96f, anchor.y - wingRise * 0.42f),
            PointF(anchor.x + direction * wingLen * 0.76f, anchor.y + wingRise * 0.05f),
            PointF(anchor.x + direction * wingLen * 0.48f, anchor.y + wingRise * 0.38f)
        )
        val wingPath = Path().apply {
            moveTo(anchor.x, anchor.y)
            featherTips.forEach { lineTo(it.x, it.y) }
            lineTo(anchor.x, anchor.y + shoulderSpan * 0.22f)
            close()
        }

        fillPaint.color = AndroidColor.argb(85, 0, 229, 255)
        canvas.drawPath(wingPath, fillPaint)

        glowPaint.color = if (direction < 0f) MINT else CYAN
        glowPaint.strokeWidth = 10f
        canvas.drawPath(wingPath, glowPaint)

        strokePaint.color = if (direction < 0f) MINT else CYAN
        strokePaint.strokeWidth = 3.5f
        canvas.drawPath(wingPath, strokePaint)

        // Inner wing ribs
        strokePaint.color = AndroidColor.argb(200, 255, 255, 255)
        strokePaint.strokeWidth = 2f
        featherTips.forEach { tip ->
            canvas.drawLine(anchor.x, anchor.y, tip.x, tip.y, strokePaint)
        }
    }

    private fun drawHandEnergyAura(
        canvas: AndroidCanvas,
        result: HolisticFrameResult,
        mapPt: (Point3D) -> PointF,
        timeSec: Float
    ) {
        if (result.hands.isEmpty()) return
        val palmCenters = mutableListOf<PointF>()

        for (hand in result.hands) {
            val lm = hand.landmarks
            if (lm.size < 21) continue
            val palmIndices = intArrayOf(0, 5, 9, 13, 17)
            var cx = 0f
            var cy = 0f
            for (idx in palmIndices) {
                val p = mapPt(lm[idx])
                cx += p.x
                cy += p.y
            }
            cx /= palmIndices.size
            cy /= palmIndices.size
            val center = PointF(cx, cy)
            palmCenters.add(center)

            val wristPt = mapPt(lm[0])
            val midMcp = mapPt(lm[9])
            val palmRadius = hypot(midMcp.x - wristPt.x, midMcp.y - wristPt.y).coerceAtLeast(24f)
            val accent = if (hand.handedness == "Left") MINT else CYAN

            // Radial plasma glow in palm
            fillPaint.shader = RadialGradient(
                cx, cy, palmRadius * 1.15f,
                intArrayOf(AndroidColor.WHITE, accent, AndroidColor.TRANSPARENT),
                floatArrayOf(0.1f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, palmRadius * 1.15f, fillPaint)
            fillPaint.shader = null

            // Rotating arcane ring
            val rotOffset = timeSec * 2.2f
            strokePaint.color = accent
            strokePaint.strokeWidth = 3.2f
            canvas.drawCircle(cx, cy, palmRadius * 0.72f, strokePaint)
            for (k in 0 until 6) {
                val theta = rotOffset + (k * PI / 3.0).toFloat()
                val rx = cx + cos(theta) * palmRadius * 0.92f
                val ry = cy + sin(theta) * palmRadius * 0.92f
                fillPaint.color = GOLD
                canvas.drawCircle(rx, ry, 5.5f, fillPaint)
            }

            // Fingertip energy beams (tips: 4, 8, 12, 16, 20)
            val tips = intArrayOf(4, 8, 12, 16, 20)
            glowPaint.color = accent
            glowPaint.strokeWidth = 9f
            strokePaint.color = AndroidColor.WHITE
            strokePaint.strokeWidth = 2.8f
            for (tipIdx in tips) {
                val tip = mapPt(lm[tipIdx])
                canvas.drawLine(cx, cy, tip.x, tip.y, glowPaint)
                canvas.drawLine(cx, cy, tip.x, tip.y, strokePaint)
                fillPaint.color = GOLD
                canvas.drawCircle(tip.x, tip.y, 7.5f, fillPaint)
            }
        }

        // Dual-hand energy bridge when two hands are visible
        if (palmCenters.size >= 2) {
            val a = palmCenters[0]
            val b = palmCenters[1]
            val arcPath = Path().apply {
                moveTo(a.x, a.y)
                val segments = 8
                for (i in 1 until segments) {
                    val t = i.toFloat() / segments
                    val px = a.x + (b.x - a.x) * t
                    val py = a.y + (b.y - a.y) * t + sin(timeSec * 12f + i * 1.7f) * 18f
                    lineTo(px, py)
                }
                lineTo(b.x, b.y)
            }
            glowPaint.color = CYAN
            glowPaint.strokeWidth = 12f
            canvas.drawPath(arcPath, glowPaint)
            strokePaint.color = AndroidColor.WHITE
            strokePaint.strokeWidth = 3.2f
            canvas.drawPath(arcPath, strokePaint)
        }
    }

    private fun drawHoloFaceMask(
        canvas: AndroidCanvas,
        result: HolisticFrameResult,
        mapPt: (Point3D) -> PointF,
        timeSec: Float
    ) {
        val face = result.face ?: return
        val pts = face.landmarks
        if (pts.size < 468) return

        val loops = listOf(
            intArrayOf(10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288, 397, 365, 379, 378, 400, 377, 152, 148, 176, 149, 150, 136, 172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109, 10) to IRIS,
            intArrayOf(10, 151, 9, 8, 168, 6, 197, 195, 5, 4, 1, 19, 94, 2) to CYAN,
            intArrayOf(70, 63, 105, 66, 107, 55, 65, 52, 53, 46) to GOLD,
            intArrayOf(300, 293, 334, 296, 336, 285, 295, 282, 283, 276) to GOLD,
            intArrayOf(234, 123, 50, 36, 101, 168, 330, 266, 280, 352, 454) to MINT,
            intArrayOf(61, 146, 91, 181, 84, 17, 314, 405, 321, 375, 291, 409, 270, 269, 267, 0, 37, 39, 40, 185, 61) to CORAL
        )

        val pulse = 0.72f + 0.28f * sin(timeSec * 4f)
        for ((indices, color) in loops) {
            val path = Path()
            val first = mapPt(pts[indices[0]])
            path.moveTo(first.x, first.y)
            for (i in 1 until indices.size) {
                val p = mapPt(pts[indices[i]])
                path.lineTo(p.x, p.y)
            }
            glowPaint.color = color
            glowPaint.alpha = (110 * pulse).toInt()
            glowPaint.strokeWidth = 7f
            canvas.drawPath(path, glowPaint)

            strokePaint.color = color
            strokePaint.alpha = 235
            strokePaint.strokeWidth = 2.6f
            canvas.drawPath(path, strokePaint)
        }
        glowPaint.alpha = 255
        strokePaint.alpha = 255

        // Glowing iris rings
        if (pts.size >= 478) {
            for (idx in intArrayOf(468, 473)) {
                val iris = mapPt(pts[idx])
                strokePaint.color = CYAN
                strokePaint.strokeWidth = 2.5f
                canvas.drawCircle(iris.x, iris.y, 11f, strokePaint)
                fillPaint.color = AndroidColor.WHITE
                canvas.drawCircle(iris.x, iris.y, 3f, fillPaint)
            }
        }
    }

    private fun drawLaserEyes(
        canvas: AndroidCanvas,
        canvasWidth: Float,
        canvasHeight: Float,
        result: HolisticFrameResult,
        mapPt: (Point3D) -> PointF,
        timeSec: Float
    ) {
        val face = result.face ?: return
        val pts = face.landmarks
        if (pts.size < 468) return

        val leftIris = if (pts.size >= 478) mapPt(pts[468]) else mapPt(pts[159])
        val rightIris = if (pts.size >= 478) mapPt(pts[473]) else mapPt(pts[386])
        val nose = mapPt(pts[1])

        val bs = face.blendshapes
        val triggerPower = max(
            bs?.jawOpen ?: ((face.mouthOpenRatio - 0.03f) * 3f),
            bs?.browInnerUp ?: 0f
        ).coerceIn(0f, 1f)

        val eyeList = listOf(leftIris, rightIris)
        for (eye in eyeList) {
            fillPaint.shader = RadialGradient(
                eye.x, eye.y, 26f + triggerPower * 22f,
                intArrayOf(AndroidColor.WHITE, CORAL, AndroidColor.TRANSPARENT),
                floatArrayOf(0.15f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(eye.x, eye.y, 26f + triggerPower * 22f, fillPaint)
            fillPaint.shader = null

            strokePaint.color = CYAN
            strokePaint.strokeWidth = 2.6f
            canvas.drawCircle(eye.x, eye.y, 14f + sin(timeSec * 8f) * 2.5f, strokePaint)

            if (triggerPower > 0.22f) {
                val dirX = (eye.x - nose.x) * 2.4f + (if (result.isMirrored) -face.headYawDegrees else face.headYawDegrees) * 6f
                val dirY = canvasHeight * 0.42f + (eye.y - nose.y) * 2.2f
                val beamLen = max(canvasWidth, canvasHeight) * (0.45f + triggerPower * 0.55f)
                val mag = hypot(dirX, dirY).coerceAtLeast(1f)
                val endX = eye.x + (dirX / mag) * beamLen
                val endY = eye.y + (dirY / mag) * beamLen

                glowPaint.color = CORAL
                glowPaint.strokeWidth = 24f * triggerPower + 8f
                canvas.drawLine(eye.x, eye.y, endX, endY, glowPaint)

                strokePaint.color = CYAN
                strokePaint.strokeWidth = 10f * triggerPower + 4f
                canvas.drawLine(eye.x, eye.y, endX, endY, strokePaint)

                strokePaint.color = AndroidColor.WHITE
                strokePaint.strokeWidth = 4f
                canvas.drawLine(eye.x, eye.y, endX, endY, strokePaint)
            }
        }
    }

    private fun drawAnimeSparkle(
        canvas: AndroidCanvas,
        result: HolisticFrameResult,
        mapPt: (Point3D) -> PointF,
        timeSec: Float
    ) {
        val face = result.face ?: return
        val pts = face.landmarks
        if (pts.size < 468) return

        // Luminous anime iris glow
        if (pts.size >= 478) {
            for (idx in intArrayOf(468, 473)) {
                val iris = mapPt(pts[idx])
                fillPaint.shader = RadialGradient(
                    iris.x, iris.y, 16f,
                    intArrayOf(AndroidColor.WHITE, CYAN, AndroidColor.TRANSPARENT),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(iris.x, iris.y, 16f, fillPaint)
                fillPaint.shader = null
            }
        }

        // Cyber cheek blush stripes
        val leftCheek = mapPt(pts[50])
        val rightCheek = mapPt(pts[280])
        strokePaint.color = CORAL
        strokePaint.alpha = 185
        strokePaint.strokeWidth = 4f
        for (cheek in listOf(leftCheek, rightCheek)) {
            for (k in -1..1) {
                val ox = k * 11f
                canvas.drawLine(cheek.x + ox - 5f, cheek.y + 8f, cheek.x + ox + 5f, cheek.y - 8f, strokePaint)
            }
        }
        strokePaint.alpha = 255

        // Smile-triggered golden sparkles & floating star bursts
        val smilePower = (face.blendshapes?.avgSmile ?: 0f).coerceIn(0f, 1f)
        val starCount = if (smilePower > 0.25f) 10 else 4
        val lTemple = mapPt(pts[127])
        val rTemple = mapPt(pts[356])
        val faceSpan = hypot(rTemple.x - lTemple.x, rTemple.y - lTemple.y).coerceAtLeast(80f)
        val forehead = mapPt(pts[10])

        for (i in 0 until starCount) {
            val angle = timeSec * 1.4f + i * (2f * PI.toFloat() / starCount)
            val rad = faceSpan * (0.68f + 0.14f * sin(timeSec * 3f + i))
            val sx = (lTemple.x + rTemple.x) * 0.5f + cos(angle) * rad
            val sy = forehead.y + faceSpan * 0.25f + sin(angle) * rad * 0.72f - smilePower * 25f
            val starSize = (7f + smilePower * 8f) * (0.75f + 0.25f * sin(timeSec * 5f + i))
            val color = if (i % 2 == 0) GOLD else CYAN
            strokePaint.color = color
            strokePaint.strokeWidth = 3f
            canvas.drawLine(sx - starSize, sy, sx + starSize, sy, strokePaint)
            canvas.drawLine(sx, sy - starSize, sx, sy + starSize, strokePaint)
            fillPaint.color = AndroidColor.WHITE
            canvas.drawCircle(sx, sy, 2.8f, fillPaint)
        }
    }
}
