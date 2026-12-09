package com.example.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.MotionTrailPoint
import com.example.domain.model.Point3D
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.IrisMesh
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TextPrimary
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class OverlayScaleMode {
    FILL_CENTER,
    FIT_CENTER
}

private data class BoneConnection(val start: Int, val end: Int, val side: Side)
private enum class Side { CENTER, LEFT, RIGHT }

private val POSE_CONNECTIONS = listOf(
    // Torso
    BoneConnection(11, 12, Side.CENTER),
    BoneConnection(11, 23, Side.LEFT),
    BoneConnection(12, 24, Side.RIGHT),
    BoneConnection(23, 24, Side.CENTER),
    // Left Arm
    BoneConnection(11, 13, Side.LEFT),
    BoneConnection(13, 15, Side.LEFT),
    BoneConnection(15, 17, Side.LEFT),
    BoneConnection(15, 19, Side.LEFT),
    BoneConnection(15, 21, Side.LEFT),
    // Right Arm
    BoneConnection(12, 14, Side.RIGHT),
    BoneConnection(14, 16, Side.RIGHT),
    BoneConnection(16, 18, Side.RIGHT),
    BoneConnection(16, 20, Side.RIGHT),
    BoneConnection(16, 22, Side.RIGHT),
    // Left Leg
    BoneConnection(23, 25, Side.LEFT),
    BoneConnection(25, 27, Side.LEFT),
    BoneConnection(27, 29, Side.LEFT),
    BoneConnection(27, 31, Side.LEFT),
    BoneConnection(29, 31, Side.LEFT),
    // Right Leg
    BoneConnection(24, 26, Side.RIGHT),
    BoneConnection(26, 28, Side.RIGHT),
    BoneConnection(28, 30, Side.RIGHT),
    BoneConnection(28, 32, Side.RIGHT),
    BoneConnection(30, 32, Side.RIGHT),
    // Head & Neck reference
    BoneConnection(7, 3, Side.LEFT),
    BoneConnection(3, 0, Side.LEFT),
    BoneConnection(0, 6, Side.RIGHT),
    BoneConnection(6, 8, Side.RIGHT),
    BoneConnection(9, 10, Side.CENTER)
)

private val HAND_PALM_CONNECTIONS = listOf(
    0 to 1, 0 to 5, 0 to 9, 0 to 13, 0 to 17,
    5 to 9, 9 to 13, 13 to 17
)

private val FINGER_CHAINS = listOf(
    listOf(1, 2, 3, 4) to AmberGold,      // Thumb
    listOf(5, 6, 7, 8) to ElectricCyan,   // Index
    listOf(9, 10, 11, 12) to EmeraldMint, // Middle
    listOf(13, 14, 15, 16) to IrisMesh,   // Ring
    listOf(17, 18, 19, 20) to CoralAlert  // Pinky
)

private val FACE_OVAL_INDICES = intArrayOf(
    10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288,
    397, 365, 379, 378, 400, 377, 152, 148, 176, 149, 150, 136,
    172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109, 10
)

private val LEFT_EYEBROW_INDICES = intArrayOf(70, 63, 105, 66, 107, 55, 65, 52, 53, 46)
private val RIGHT_EYEBROW_INDICES = intArrayOf(300, 293, 334, 296, 336, 285, 295, 282, 283, 276)
private val NOSE_BRIDGE_INDICES = intArrayOf(168, 6, 197, 195, 5, 4, 1, 19, 94, 2)
private val NOSE_WING_INDICES = intArrayOf(129, 209, 49, 48, 115, 220, 45, 4, 275, 440, 344, 278, 279, 429, 358)
private val FACE_STRUCTURAL_LATTICE = intArrayOf(
    // Vertical center & cheek structural ribs connecting forehead -> nose -> lips -> chin & zygomatic arches
    10, 151, 151, 9, 9, 8, 8, 168,
    2, 164, 164, 0, 17, 18, 18, 200, 200, 199, 199, 175, 175, 152,
    234, 116, 116, 117, 117, 118, 118, 100, 100, 36, 36, 205, 205, 61,
    454, 345, 345, 346, 346, 347, 347, 329, 329, 266, 266, 425, 425, 291,
    136, 192, 192, 214, 214, 61, 365, 416, 416, 434, 434, 291
)

private val LIPS_OUTER_INDICES = intArrayOf(
    61, 146, 91, 181, 84, 17, 314, 405, 321, 375, 291, 409,
    270, 269, 267, 0, 37, 39, 40, 185, 61
)

private val LIPS_INNER_INDICES = intArrayOf(
    78, 95, 88, 178, 87, 14, 317, 402, 318, 324, 308, 415,
    310, 311, 312, 13, 82, 81, 80, 191, 78
)

private val LEFT_EYE_INDICES = intArrayOf(
    33, 7, 163, 144, 145, 153, 154, 155, 133, 173, 157, 158, 159, 160, 161, 246, 33
)

private val RIGHT_EYE_INDICES = intArrayOf(
    263, 249, 390, 373, 374, 380, 381, 382, 362, 398, 384, 385, 386, 387, 388, 466, 263
)

@Composable
fun SkeletonOverlayCanvas(
    result: HolisticFrameResult?,
    scaleMode: OverlayScaleMode,
    showAngles: Boolean,
    showTrail: Boolean,
    showFaceMesh: Boolean,
    leftWristTrail: List<MotionTrailPoint> = emptyList(),
    rightWristTrail: List<MotionTrailPoint> = emptyList(),
    modifier: Modifier = Modifier
) {
    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TextPrimary.toArgb()
            textSize = 30f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
    }
    val labelBgPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ObsidianBg.copy(alpha = 0.78f).toArgb()
            style = Paint.Style.FILL
        }
    }
    val facePtsPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = IrisMesh.copy(alpha = 0.72f).toArgb()
            strokeWidth = 3.6f
            strokeCap = Paint.Cap.ROUND
        }
    }
    val irisPtsPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ElectricCyan.toArgb()
            strokeWidth = 5.8f
            strokeCap = Paint.Cap.ROUND
        }
    }
    val latticePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = IrisMesh.copy(alpha = 0.34f).toArgb()
            strokeWidth = 1.6f
            strokeCap = Paint.Cap.ROUND
        }
    }
    val contourPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    }
    val facePtsBuf = remember { FloatArray(478 * 2) }
    val irisPtsBuf = remember { FloatArray(10 * 2) }
    val latticeLinesBuf = remember { FloatArray(FACE_STRUCTURAL_LATTICE.size * 2) }
    val loopBuf = remember { FloatArray(48 * 4) }

    Canvas(modifier = modifier.fillMaxSize()) {
        if (result == null || result.imageWidth <= 0 || result.imageHeight <= 0) return@Canvas

        val imgW = result.imageWidth.toFloat()
        val imgH = result.imageHeight.toFloat()
        val scale = when (scaleMode) {
            OverlayScaleMode.FILL_CENTER -> max(size.width / imgW, size.height / imgH)
            OverlayScaleMode.FIT_CENTER -> min(size.width / imgW, size.height / imgH)
        }
        val offsetX = (size.width - imgW * scale) * 0.5f
        val offsetY = (size.height - imgH * scale) * 0.5f

        fun mapX(rawX: Float): Float {
            val nx = if (result.isMirrored) 1f - rawX else rawX
            return nx * imgW * scale + offsetX
        }

        fun mapY(rawY: Float): Float = rawY * imgH * scale + offsetY

        fun mapPoint(pt: Point3D): Offset = Offset(mapX(pt.x), mapY(pt.y))

        fun mapNormalized(nx: Float, ny: Float): Offset = Offset(
            x = nx * imgW * scale + offsetX,
            y = ny * imgH * scale + offsetY
        )

        // 1. Motion trails
        if (showTrail) {
            drawTrail(leftWristTrail, EmeraldMint, ::mapNormalized)
            drawTrail(rightWristTrail, ElectricCyan, ::mapNormalized)
        }

        // 2. Hardware-batched 478-point FaceMesh contours, lattice & iris landmarks
        val face = result.face
        if (showFaceMesh && face != null && face.landmarks.size >= 468) {
            val fPts = face.landmarks
            val nc = drawContext.canvas.nativeCanvas

            // Structural 3D cheek/forehead/nose/chin lattice lines in 1 batch call
            var li = 0
            for (idx in FACE_STRUCTURAL_LATTICE) {
                val p = fPts[idx]
                latticeLinesBuf[li++] = mapX(p.x)
                latticeLinesBuf[li++] = mapY(p.y)
            }
            nc.drawLines(latticeLinesBuf, 0, li, latticePaint)

            drawNativeLoop(nc, fPts, FACE_OVAL_INDICES, IrisMesh.copy(alpha = 0.78f).toArgb(), 2.4f, contourPaint, loopBuf, ::mapX, ::mapY)
            drawNativeLoop(nc, fPts, LEFT_EYEBROW_INDICES, AmberGold.copy(alpha = 0.78f).toArgb(), 2.1f, contourPaint, loopBuf, ::mapX, ::mapY)
            drawNativeLoop(nc, fPts, RIGHT_EYEBROW_INDICES, AmberGold.copy(alpha = 0.78f).toArgb(), 2.1f, contourPaint, loopBuf, ::mapX, ::mapY)
            drawNativeLoop(nc, fPts, NOSE_BRIDGE_INDICES, ElectricCyan.copy(alpha = 0.55f).toArgb(), 1.8f, contourPaint, loopBuf, ::mapX, ::mapY)
            drawNativeLoop(nc, fPts, NOSE_WING_INDICES, ElectricCyan.copy(alpha = 0.55f).toArgb(), 1.8f, contourPaint, loopBuf, ::mapX, ::mapY)
            drawNativeLoop(nc, fPts, LIPS_OUTER_INDICES, CoralAlert.copy(alpha = 0.82f).toArgb(), 2.2f, contourPaint, loopBuf, ::mapX, ::mapY)
            drawNativeLoop(nc, fPts, LIPS_INNER_INDICES, CoralAlert.copy(alpha = 0.65f).toArgb(), 1.6f, contourPaint, loopBuf, ::mapX, ::mapY)
            drawNativeLoop(nc, fPts, LEFT_EYE_INDICES, ElectricCyan.copy(alpha = 0.88f).toArgb(), 2.2f, contourPaint, loopBuf, ::mapX, ::mapY)
            drawNativeLoop(nc, fPts, RIGHT_EYE_INDICES, ElectricCyan.copy(alpha = 0.88f).toArgb(), 2.2f, contourPaint, loopBuf, ::mapX, ::mapY)

            val mainCount = min(fPts.size, 468)
            for (i in 0 until mainCount) {
                val p = fPts[i]
                facePtsBuf[i * 2] = mapX(p.x)
                facePtsBuf[i * 2 + 1] = mapY(p.y)
            }
            nc.drawPoints(facePtsBuf, 0, mainCount * 2, facePtsPaint)

            if (fPts.size > 468) {
                val irisCount = min(fPts.size - 468, 10)
                for (k in 0 until irisCount) {
                    val p = fPts[468 + k]
                    irisPtsBuf[k * 2] = mapX(p.x)
                    irisPtsBuf[k * 2 + 1] = mapY(p.y)
                }
                nc.drawPoints(irisPtsBuf, 0, irisCount * 2, irisPtsPaint)
            }
        }

        // 3. Full Body 33-point skeleton
        val pose = result.poseLandmarks
        if (pose.size >= 33) {
            for (conn in POSE_CONNECTIONS) {
                val a = pose[conn.start]
                val b = pose[conn.end]
                if (a.visibility < 0.25f || b.visibility < 0.25f) continue
                val color = when (conn.side) {
                    Side.LEFT -> EmeraldMint
                    Side.RIGHT -> ElectricCyan
                    Side.CENTER -> Color.White.copy(alpha = 0.85f)
                }
                val pa = mapPoint(a)
                val pb = mapPoint(b)
                drawLine(
                    color = color.copy(alpha = 0.25f),
                    start = pa,
                    end = pb,
                    strokeWidth = 14f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = color,
                    start = pa,
                    end = pb,
                    strokeWidth = 5.5f,
                    cap = StrokeCap.Round
                )
            }

            for (i in pose.indices) {
                val pt = pose[i]
                if (pt.visibility < 0.25f) continue
                val pos = mapPoint(pt)
                val nodeColor = when {
                    i % 2 == 1 -> EmeraldMint
                    i % 2 == 0 && i > 0 -> ElectricCyan
                    else -> Color.White
                }
                drawCircle(color = ObsidianBg, radius = 8.5f, center = pos)
                drawCircle(color = nodeColor, radius = 5.5f, center = pos)
            }

            val posture = result.bodyPosture
            if (showAngles && posture != null) {
                drawAngleBadge(pose[13], posture.leftElbowAngle, EmeraldMint, ::mapPoint, labelPaint, labelBgPaint)
                drawAngleBadge(pose[14], posture.rightElbowAngle, ElectricCyan, ::mapPoint, labelPaint, labelBgPaint)
                drawAngleBadge(pose[25], posture.leftKneeAngle, EmeraldMint, ::mapPoint, labelPaint, labelBgPaint)
                drawAngleBadge(pose[26], posture.rightKneeAngle, ElectricCyan, ::mapPoint, labelPaint, labelBgPaint)
            }
        }

        // 4. High-Density 21-point Hand / Palm Skeletons
        for (hand in result.hands) {
            val hPts = hand.landmarks
            if (hPts.size < 21) continue

            for ((s, e) in HAND_PALM_CONNECTIONS) {
                drawLine(
                    color = Color.White.copy(alpha = 0.72f),
                    start = mapPoint(hPts[s]),
                    end = mapPoint(hPts[e]),
                    strokeWidth = 4f,
                    cap = StrokeCap.Round
                )
            }

            for ((chain, fingerColor) in FINGER_CHAINS) {
                for (k in 0 until chain.size - 1) {
                    val pa = mapPoint(hPts[chain[k]])
                    val pb = mapPoint(hPts[chain[k + 1]])
                    drawLine(
                        color = fingerColor.copy(alpha = 0.28f),
                        start = pa,
                        end = pb,
                        strokeWidth = 10f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = fingerColor,
                        start = pa,
                        end = pb,
                        strokeWidth = 4.2f,
                        cap = StrokeCap.Round
                    )
                }
            }

            for (i in hPts.indices) {
                val pos = mapPoint(hPts[i])
                val isTip = i == 4 || i == 8 || i == 12 || i == 16 || i == 20
                val dotColor = when (i) {
                    0 -> Color.White
                    in 1..4 -> AmberGold
                    in 5..8 -> ElectricCyan
                    in 9..12 -> EmeraldMint
                    in 13..16 -> IrisMesh
                    else -> CoralAlert
                }
                drawCircle(
                    color = ObsidianBg,
                    radius = if (isTip) 8.5f else 6f,
                    center = pos
                )
                drawCircle(
                    color = dotColor,
                    radius = if (isTip) 5.5f else 3.8f,
                    center = pos
                )
            }
        }
    }
}

private fun DrawScope.drawTrail(
    trail: List<MotionTrailPoint>,
    color: Color,
    mapper: (Float, Float) -> Offset
) {
    if (trail.size < 2) return
    for (i in 1 until trail.size) {
        val alpha = (i.toFloat() / trail.size) * 0.75f
        val p1 = mapper(trail[i - 1].x, trail[i - 1].y)
        val p2 = mapper(trail[i].x, trail[i].y)
        drawLine(
            color = color.copy(alpha = alpha),
            start = p1,
            end = p2,
            strokeWidth = 3f + alpha * 5f,
            cap = StrokeCap.Round
        )
    }
}

private inline fun drawNativeLoop(
    canvas: android.graphics.Canvas,
    pts: List<Point3D>,
    indices: IntArray,
    colorArgb: Int,
    strokeWidth: Float,
    paint: Paint,
    buf: FloatArray,
    mapX: (Float) -> Float,
    mapY: (Float) -> Float
) {
    if (indices.size < 2) return
    paint.color = colorArgb
    paint.strokeWidth = strokeWidth
    var pos = 0
    val limit = min(indices.size - 1, buf.size / 4)
    for (i in 0 until limit) {
        val a = pts[indices[i]]
        val b = pts[indices[i + 1]]
        buf[pos++] = mapX(a.x)
        buf[pos++] = mapY(a.y)
        buf[pos++] = mapX(b.x)
        buf[pos++] = mapY(b.y)
    }
    canvas.drawLines(buf, 0, pos, paint)
}

private fun DrawScope.drawAngleBadge(
    joint: Point3D,
    angle: Float?,
    accent: Color,
    mapper: (Point3D) -> Offset,
    textPaint: Paint,
    bgPaint: Paint
) {
    if (angle == null || joint.visibility < 0.45f) return
    val pos = mapper(joint)
    val label = "${angle.roundToInt()}°"
    val x = pos.x + 14f
    val y = pos.y - 10f
    val textWidth = textPaint.measureText(label)
    drawContext.canvas.nativeCanvas.apply {
        drawRoundRect(
            x - 8f,
            y - 28f,
            x + textWidth + 8f,
            y + 8f,
            10f,
            10f,
            bgPaint
        )
        textPaint.color = accent.toArgb()
        drawText(label, x, y, textPaint)
    }
}
