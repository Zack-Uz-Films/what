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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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

private val LIPS_OUTER_INDICES = intArrayOf(
    61, 146, 91, 181, 84, 17, 314, 405, 321, 375, 291, 409,
    270, 269, 267, 0, 37, 39, 40, 185, 61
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

        fun mapPoint(pt: Point3D): Offset {
            val nx = if (result.isMirrored) 1f - pt.x else pt.x
            return Offset(
                x = nx * imgW * scale + offsetX,
                y = pt.y * imgH * scale + offsetY
            )
        }

        fun mapNormalized(nx: Float, ny: Float): Offset {
            return Offset(
                x = nx * imgW * scale + offsetX,
                y = ny * imgH * scale + offsetY
            )
        }

        // 1. Motion trails
        if (showTrail) {
            drawTrail(leftWristTrail, EmeraldMint, ::mapNormalized)
            drawTrail(rightWristTrail, ElectricCyan, ::mapNormalized)
        }

        // 2. Face 478-point contour & full mesh
        val face = result.face
        if (showFaceMesh && face != null && face.landmarks.size >= 468) {
            val fPts = face.landmarks
            drawIndexLoop(fPts, FACE_OVAL_INDICES, IrisMesh.copy(alpha = 0.7f), 2.2f, ::mapPoint)
            drawIndexLoop(fPts, LIPS_OUTER_INDICES, CoralAlert.copy(alpha = 0.7f), 2.0f, ::mapPoint)
            drawIndexLoop(fPts, LEFT_EYE_INDICES, ElectricCyan.copy(alpha = 0.8f), 2.0f, ::mapPoint)
            drawIndexLoop(fPts, RIGHT_EYE_INDICES, ElectricCyan.copy(alpha = 0.8f), 2.0f, ::mapPoint)

            // Draw all 478 face landmarks including irises (468..477)
            for (i in fPts.indices) {
                val p = mapPoint(fPts[i])
                val isIris = i >= 468
                drawCircle(
                    color = if (isIris) ElectricCyan else IrisMesh.copy(alpha = 0.65f),
                    radius = if (isIris) 2.8f else 1.8f,
                    center = p
                )
            }
        }

        // 3. Full Body 33-point skeleton
        val pose = result.poseLandmarks
        if (pose.size >= 33) {
            for (conn in POSE_CONNECTIONS) {
                val a = pose[conn.start]
                val b = pose[conn.end]
                if (a.visibility < 0.35f || b.visibility < 0.35f) continue
                val color = when (conn.side) {
                    Side.LEFT -> EmeraldMint
                    Side.RIGHT -> ElectricCyan
                    Side.CENTER -> Color.White.copy(alpha = 0.85f)
                }
                val pa = mapPoint(a)
                val pb = mapPoint(b)
                // Glow pass
                drawLine(
                    color = color.copy(alpha = 0.25f),
                    start = pa,
                    end = pb,
                    strokeWidth = 14f,
                    cap = StrokeCap.Round
                )
                // Core bone
                drawLine(
                    color = color,
                    start = pa,
                    end = pb,
                    strokeWidth = 5.5f,
                    cap = StrokeCap.Round
                )
            }

            // Draw all 33 body joint nodes
            for (i in pose.indices) {
                val pt = pose[i]
                if (pt.visibility < 0.35f) continue
                val pos = mapPoint(pt)
                val nodeColor = when {
                    i % 2 == 1 -> EmeraldMint
                    i % 2 == 0 && i > 0 -> ElectricCyan
                    else -> Color.White
                }
                drawCircle(color = ObsidianBg, radius = 8.5f, center = pos)
                drawCircle(color = nodeColor, radius = 5.5f, center = pos)
            }

            // Live Angle Badges on Elbows & Knees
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

            // Palm base polygon
            for ((s, e) in HAND_PALM_CONNECTIONS) {
                drawLine(
                    color = Color.White.copy(alpha = 0.72f),
                    start = mapPoint(hPts[s]),
                    end = mapPoint(hPts[e]),
                    strokeWidth = 4f,
                    cap = StrokeCap.Round
                )
            }

            // Individual color-coded finger chains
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

            // All 21 high-precision hand landmarks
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

private fun DrawScope.drawIndexLoop(
    pts: List<Point3D>,
    indices: IntArray,
    color: Color,
    strokeWidth: Float,
    mapper: (Point3D) -> Offset
) {
    if (indices.isEmpty()) return
    val path = Path()
    val first = mapper(pts[indices[0]])
    path.moveTo(first.x, first.y)
    for (i in 1 until indices.size) {
        val p = mapper(pts[indices[i]])
        path.lineTo(p.x, p.y)
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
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
