package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.model.ActorReplaceMode
import com.example.domain.model.FaceAnalysisResult
import com.example.domain.model.FaceBlendshapes
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.Point3D
import com.example.domain.puppet.ActorRetargeter
import com.example.domain.puppet.MotionDriveSignal
import com.example.domain.puppet.MotionPuppetWarper
import com.example.domain.puppet.PuppetAnchorPoint
import com.example.domain.puppet.PuppetTargetModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActorRetargeterTest {

    private fun makeTestTarget(hasFullBody: Boolean): PuppetTargetModel {
        val bmp = Bitmap.createBitmap(100, 160, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.CYAN)
        }
        return PuppetTargetModel(
            bitmap = bmp,
            faceCenter = PuppetAnchorPoint(0.5f, 0.22f),
            faceWidth = 0.2f,
            faceHeight = 0.22f,
            leftEye = PuppetAnchorPoint(0.45f, 0.20f),
            rightEye = PuppetAnchorPoint(0.55f, 0.20f),
            leftBrow = PuppetAnchorPoint(0.45f, 0.17f),
            rightBrow = PuppetAnchorPoint(0.55f, 0.17f),
            mouthCenter = PuppetAnchorPoint(0.5f, 0.28f),
            mouthLeft = PuppetAnchorPoint(0.46f, 0.28f),
            mouthRight = PuppetAnchorPoint(0.54f, 0.28f),
            chin = PuppetAnchorPoint(0.5f, 0.33f),
            leftShoulder = PuppetAnchorPoint(0.38f, 0.38f),
            rightShoulder = PuppetAnchorPoint(0.62f, 0.38f),
            leftWrist = if (hasFullBody) PuppetAnchorPoint(0.30f, 0.62f) else null,
            rightWrist = if (hasFullBody) PuppetAnchorPoint(0.70f, 0.62f) else null,
            baseYawDeg = 0f,
            basePitchDeg = 0f,
            baseRollDeg = 0f,
            hasDetectedFace = true,
            segmentedCutout = bmp,
            leftHip = if (hasFullBody) PuppetAnchorPoint(0.42f, 0.60f) else null,
            rightHip = if (hasFullBody) PuppetAnchorPoint(0.58f, 0.60f) else null,
            leftKnee = if (hasFullBody) PuppetAnchorPoint(0.42f, 0.78f) else null,
            rightKnee = if (hasFullBody) PuppetAnchorPoint(0.58f, 0.78f) else null,
            hasFullBody = hasFullBody
        )
    }

    private fun makeDrivingPose(rootX: Float, shoulderSpan: Float): HolisticFrameResult {
        val pose = MutableList(33) { Point3D(0.5f, 0.5f, 0f, 0f) }
        pose[0] = Point3D(rootX, 0.20f, 0f, 0.99f)
        pose[11] = Point3D(rootX - shoulderSpan * 0.5f, 0.36f, 0f, 0.99f)
        pose[12] = Point3D(rootX + shoulderSpan * 0.5f, 0.36f, 0f, 0.99f)
        pose[15] = Point3D(rootX - shoulderSpan * 0.9f, 0.22f, 0f, 0.99f) // raised left arm
        pose[16] = Point3D(rootX + shoulderSpan * 0.9f, 0.55f, 0f, 0.99f)
        pose[23] = Point3D(rootX - shoulderSpan * 0.35f, 0.58f, 0f, 0.99f)
        pose[24] = Point3D(rootX + shoulderSpan * 0.35f, 0.58f, 0f, 0.99f)
        pose[25] = Point3D(rootX - shoulderSpan * 0.35f, 0.76f, 0f, 0.99f)
        pose[26] = Point3D(rootX + shoulderSpan * 0.35f, 0.76f, 0f, 0.99f)
        val faceLm = List(468) { Point3D(rootX, 0.20f, 0f, 1f) }
        return HolisticFrameResult(
            timestampMs = 100L,
            imageWidth = 544,
            imageHeight = 960,
            isMirrored = false,
            poseLandmarks = pose,
            face = FaceAnalysisResult(
                landmarks = faceLm,
                headYawDegrees = 5f,
                headPitchDegrees = 0f,
                headRollDegrees = 0f,
                mouthOpenRatio = 0.2f,
                expressionLabel = "Oddiy",
                blendshapes = FaceBlendshapes(jawOpen = 0.45f)
            )
        )
    }

    @Test
    fun `auto mode resolves full person for full body photo and head swap for portrait`() {
        val driving = makeDrivingPose(0.65f, 0.24f)
        val fullTarget = makeTestTarget(hasFullBody = true)
        val portraitTarget = makeTestTarget(hasFullBody = false)

        assertEquals(
            ActorReplaceMode.FULL_PERSON,
            ActorRetargeter.resolveEffectiveMode(ActorReplaceMode.AUTO, fullTarget, driving)
        )
        assertEquals(
            ActorReplaceMode.HEAD_FACE_SWAP,
            ActorRetargeter.resolveEffectiveMode(ActorReplaceMode.AUTO, portraitTarget, driving)
        )
    }

    @Test
    fun `correspondences translate root and scale mesh to driving actor position`() {
        val target = makeTestTarget(hasFullBody = true)
        val driving = makeDrivingPose(rootX = 0.72f, shoulderSpan = 0.36f)
        val corr = ActorRetargeter.buildCorrespondences(target, driving, 544f, 960f)

        assertEquals(0.72f, corr.drivingRoot.x, 0.02f)
        assertTrue("Expected scale up from 0.24 -> 0.36 shoulders", corr.uniformScale > 1.35f)

        val mesh = ActorRetargeter.buildArticulatedRetargetMesh(
            canvasWidth = 544f,
            canvasHeight = 960f,
            target = target,
            signal = MotionDriveSignal(jawOpen = 0.5f),
            corr = corr
        )
        val expectedCount = (ActorRetargeter.RET_COLS + 1) * (ActorRetargeter.RET_ROWS + 1) * 2
        assertEquals(expectedCount, mesh.size)
        // Center vertex should move close to drivingRoot.x = 0.72 * 544 = ~391px
        val centerIdx = ((ActorRetargeter.RET_ROWS / 2) * (ActorRetargeter.RET_COLS + 1) + (ActorRetargeter.RET_COLS / 2)) * 2
        assertTrue("Mesh X should follow driving actor X=${corr.drivingRoot.x * 544f}, got ${mesh[centerIdx]}", mesh[centerIdx] > 320f)
    }

    @Test
    fun `sorted eye roll stays within acute head tilt bounds even when eye indices reverse horizontally`() {
        val normalRoll = ActorRetargeter.computeSortedEyeRollDeg(0.40f, 0.30f, 0.60f, 0.32f)
        val reversedRoll = ActorRetargeter.computeSortedEyeRollDeg(0.60f, 0.32f, 0.40f, 0.30f)

        assertEquals(normalRoll, reversedRoll, 0.01f)
        assertTrue("Roll must stay small (~5.7 deg), never +-180 flip; got $reversedRoll", reversedRoll in -15f..15f)
    }

    @Test
    fun `head yaw delta moves forehead vertices independently even when shoulders stay stationary`() {
        val target = makeTestTarget(hasFullBody = true)
        val driving = makeDrivingPose(rootX = 0.5f, shoulderSpan = 0.24f)
        val corr = ActorRetargeter.buildCorrespondences(target, driving, 544f, 960f)

        val neutralMesh = ActorRetargeter.buildArticulatedRetargetMesh(
            canvasWidth = 544f,
            canvasHeight = 960f,
            target = target,
            signal = MotionDriveSignal(yawDeltaDeg = 0f),
            corr = corr
        )
        val turnedMesh = ActorRetargeter.buildArticulatedRetargetMesh(
            canvasWidth = 544f,
            canvasHeight = 960f,
            target = target,
            signal = MotionDriveSignal(yawDeltaDeg = 32f),
            corr = corr
        )

        val headRow = (target.faceCenter.y * ActorRetargeter.RET_ROWS).toInt()
        val headCol = (target.faceCenter.x * ActorRetargeter.RET_COLS).toInt()
        val vertIdx = (headRow * (ActorRetargeter.RET_COLS + 1) + headCol) * 2
        assertTrue(
            "Head X must shift smoothly when yawDeltaDeg=32 (neutral=${neutralMesh[vertIdx]}, turned=${turnedMesh[vertIdx]})",
            kotlin.math.abs(turnedMesh[vertIdx] - neutralMesh[vertIdx]) > 5f
        )
    }

    @Test
    fun `jawline contour head mask strips neck collar below chin and dark corner halo while keeping face opaque`() {
        val w = 100
        val h = 160
        // Face oval centered at (0.5, 0.22), width=0.24, height=0.22 (forehead ~0.11, chin ~0.33)
        val contour = (0 until 24).map { idx ->
            val angle = (idx.toDouble() / 24.0) * Math.PI * 2.0
            PuppetAnchorPoint(
                x = (0.50 + kotlin.math.cos(angle) * 0.12).toFloat(),
                y = (0.22 + kotlin.math.sin(angle) * 0.11).toFloat()
            )
        }
        val target = makeTestTarget(hasFullBody = false).copy(faceOvalContour = contour)

        val raw = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                raw[y * w + x] = if (y > 60) {
                    // Bright green armor/collar below chin (v > 0.375)
                    Color.GREEN
                } else if (x < 25 || x > 75 || y < 10) {
                    // Dark blue cockpit background
                    Color.rgb(12, 24, 68)
                } else {
                    // Skin tone on face
                    Color.rgb(220, 180, 155)
                }
            }
        }
        val clipped = ActorRetargeter.buildJawlineClippedHeadPixels(
            srcPixels = raw,
            rawPixels = raw,
            w = w,
            h = h,
            target = target
        )

        // Face center (50, 35 -> u=0.5, v=0.218) should stay 100% opaque
        val faceCenterAlpha = Color.alpha(clipped[35 * w + 50])
        assertTrue("Expected opaque face center, got alpha=$faceCenterAlpha", faceCenterAlpha > 240)

        // Collar / green armor at (50, 72 -> v=0.45, well below chin=0.33) must be stripped
        val collarAlpha = Color.alpha(clipped[72 * w + 50])
        assertEquals("Expected zero alpha below chin so collars/armor never leak", 0, collarAlpha)

        // Top-left blue background (10, 10) must be transparent
        assertEquals(0, Color.alpha(clipped[10 * w + 10]))
    }
}
