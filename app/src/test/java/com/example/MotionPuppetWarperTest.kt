package com.example

import android.graphics.Bitmap
import android.graphics.RectF
import com.example.domain.model.FaceAnalysisResult
import com.example.domain.model.FaceBlendshapes
import com.example.domain.model.HandDetection
import com.example.domain.model.HandShapeResult
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.Point3D
import com.example.domain.puppet.MotionDriveSignal
import com.example.domain.puppet.MotionPuppetWarper
import com.example.ml.HolisticVisionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MotionPuppetWarperTest {

    private val warper = MotionPuppetWarper()

    private fun sampleTargetBitmap(): Bitmap =
        Bitmap.createBitmap(400, 500, Bitmap.Config.ARGB_8888)

    private fun sampleFaceLandmarks(): List<Point3D> {
        val list = MutableList(478) { Point3D(0.5f, 0.35f, 0f, 1f) }
        list[1] = Point3D(0.5f, 0.36f, 0f, 1f)
        list[10] = Point3D(0.5f, 0.18f, 0f, 1f)
        list[152] = Point3D(0.5f, 0.52f, 0f, 1f)
        list[234] = Point3D(0.36f, 0.36f, 0f, 1f)
        list[454] = Point3D(0.64f, 0.36f, 0f, 1f)
        list[159] = Point3D(0.43f, 0.31f, 0f, 1f)
        list[386] = Point3D(0.57f, 0.31f, 0f, 1f)
        list[105] = Point3D(0.43f, 0.27f, 0f, 1f)
        list[334] = Point3D(0.57f, 0.27f, 0f, 1f)
        list[61] = Point3D(0.44f, 0.44f, 0f, 1f)
        list[291] = Point3D(0.56f, 0.44f, 0f, 1f)
        list[13] = Point3D(0.50f, 0.435f, 0f, 1f)
        list[14] = Point3D(0.50f, 0.445f, 0f, 1f)
        return list
    }

    @Test
    fun `deformed mesh preserves border vertices and displaces chin on jawOpen`() {
        val bmp = sampleTargetBitmap()
        val faceLm = sampleFaceLandmarks()
        val baseResult = HolisticFrameResult(
            timestampMs = 1L,
            imageWidth = 400,
            imageHeight = 500,
            isMirrored = false,
            face = FaceAnalysisResult(
                landmarks = faceLm,
                headYawDegrees = 0f,
                headPitchDegrees = 0f,
                headRollDegrees = 0f,
                mouthOpenRatio = 0.02f,
                expressionLabel = "Neytral"
            )
        )
        val model = warper.buildTargetModel(bmp, baseResult)
        val rect = RectF(0f, 0f, 400f, 500f)

        val neutralMesh = MotionPuppetWarper.buildDeformedMesh(rect, model, MotionDriveSignal())
        val openJawMesh = MotionPuppetWarper.buildDeformedMesh(
            rect,
            model,
            MotionDriveSignal(jawOpen = 0.9f)
        )

        val expectedSize = (MotionPuppetWarper.MESH_COLS + 1) * (MotionPuppetWarper.MESH_ROWS + 1) * 2
        assertEquals(expectedSize, openJawMesh.size)

        // Top-left and bottom-right outer corners must stay pinned at rect bounds
        assertEquals(0f, openJawMesh[0], 0.001f)
        assertEquals(0f, openJawMesh[1], 0.001f)
        assertEquals(400f, openJawMesh[expectedSize - 2], 0.001f)
        assertEquals(500f, openJawMesh[expectedSize - 1], 0.001f)

        // Vertex near chin center (u=0.5, v=0.5) must shift downward (+Y) when jaw opens
        val chinRow = MotionPuppetWarper.MESH_ROWS / 2
        val chinCol = MotionPuppetWarper.MESH_COLS / 2
        val yIndex = (chinRow * (MotionPuppetWarper.MESH_COLS + 1) + chinCol) * 2 + 1
        assertTrue(
            "Chin vertex should drop downward when jawOpen=0.9",
            openJawMesh[yIndex] > neutralMesh[yIndex] + 5f
        )
    }

    @Test
    fun `mirrored camera flips yaw and swaps eye blinks naturally`() {
        val bmp = sampleTargetBitmap()
        val faceLm = sampleFaceLandmarks()
        val model = warper.buildTargetModel(
            bmp,
            HolisticFrameResult(1L, 400, 500, false)
        )

        val mirroredDrive = HolisticFrameResult(
            timestampMs = 100L,
            imageWidth = 320,
            imageHeight = 240,
            isMirrored = true,
            face = FaceAnalysisResult(
                landmarks = faceLm,
                headYawDegrees = 20f,
                headPitchDegrees = 5f,
                headRollDegrees = 10f,
                mouthOpenRatio = 0.02f,
                expressionLabel = "Neytral",
                blendshapes = FaceBlendshapes(
                    jawOpen = 0.6f,
                    mouthSmileLeft = 0.8f,
                    mouthSmileRight = 0.8f,
                    eyeBlinkLeft = 0.9f,
                    eyeBlinkRight = 0.1f
                )
            )
        )

        val signal = MotionPuppetWarper.computeRawSignal(mirroredDrive, model)
        assertEquals(-20f, signal.yawDeltaDeg, 0.01f)
        assertEquals(-10f, signal.rollDeltaDeg, 0.01f)
        assertEquals(0.1f, signal.blinkLeft, 0.01f)
        assertEquals(0.9f, signal.blinkRight, 0.01f)
        assertEquals(0.8f, signal.smile, 0.01f)
    }

    @Test
    fun `refineExpressionLabel detects smile jaw open and winking from blendshapes`() {
        assertEquals(
            "Keng tabassum",
            HolisticVisionEngine.refineExpressionLabel(
                "Neytral",
                FaceBlendshapes(mouthSmileLeft = 0.6f, mouthSmileRight = 0.5f)
            )
        )
        assertEquals(
            "Hayrat / Og'iz ochiq",
            HolisticVisionEngine.refineExpressionLabel(
                "Neytral",
                FaceBlendshapes(jawOpen = 0.55f)
            )
        )
        assertEquals(
            "Ko'z qisish (Chap)",
            HolisticVisionEngine.refineExpressionLabel(
                "Neytral",
                FaceBlendshapes(eyeBlinkLeft = 0.8f, eyeBlinkRight = 0.05f)
            )
        )
    }

    @Test
    fun `selfie hand landmarks drive arm lift and geometric mouthOpenRatio drives jawOpen`() {
        val bmp = sampleTargetBitmap()
        val faceLm = sampleFaceLandmarks()
        val model = warper.buildTargetModel(
            bmp,
            HolisticFrameResult(
                timestampMs = 1L,
                imageWidth = 400,
                imageHeight = 500,
                isMirrored = false,
                face = FaceAnalysisResult(
                    landmarks = faceLm,
                    headYawDegrees = 0f,
                    headPitchDegrees = 0f,
                    headRollDegrees = 0f,
                    mouthOpenRatio = 0.02f,
                    expressionLabel = "Neytral"
                )
            )
        )

        // Mirrored selfie with raised hand on right side of screen (raw palm.x = 0.25 -> screenX = 0.75)
        // and wide open mouth via geometry even if blendshapes are null
        val palmPts = MutableList(21) { Point3D(0.25f, 0.40f, 0f, 1f) }
        val selfieDrive = HolisticFrameResult(
            timestampMs = 50L,
            imageWidth = 480,
            imageHeight = 640,
            isMirrored = true,
            face = FaceAnalysisResult(
                landmarks = faceLm,
                headYawDegrees = 0f,
                headPitchDegrees = 0f,
                headRollDegrees = 0f,
                mouthOpenRatio = 0.19f,
                expressionLabel = "Og'iz ochiq",
                blendshapes = null
            ),
            hands = listOf(
                HandDetection(
                    handedness = "Left",
                    handednessLabelUz = "Chap kaft",
                    confidence = 0.95f,
                    landmarks = palmPts,
                    worldLandmarks = emptyList(),
                    shape = HandShapeResult(
                        gestureName = "Ochiq kaft (5 barmoq)",
                        confidence = 0.96f,
                        extendedCount = 5,
                        fingers = emptyList(),
                        palmOrientation = "Oldga",
                        fingerSpreadDegrees = 32f
                    )
                )
            )
        )

        val signal = MotionPuppetWarper.computeRawSignal(selfieDrive, model)
        assertTrue("Geometric mouthOpenRatio=0.19 must open jaw strongly", signal.jawOpen > 0.65f)
        assertTrue("Raised selfie hand must lift viewer-right avatar arm", signal.leftArmDeltaY < -0.18f)
        assertTrue("Selfie hand lift adds subtle sympathetic torso lift", signal.torsoLiftY < -0.05f)

        val rect = RectF(0f, 0f, 400f, 500f)
        val openMesh = MotionPuppetWarper.buildDeformedMesh(rect, model, MotionDriveSignal(jawOpen = 0.85f))
        val upperLip = MotionPuppetWarper.sampleMeshPoint(openMesh, MotionPuppetWarper.MESH_COLS, MotionPuppetWarper.MESH_ROWS, 0.50f, 0.415f)
        val lowerLip = MotionPuppetWarper.sampleMeshPoint(openMesh, MotionPuppetWarper.MESH_COLS, MotionPuppetWarper.MESH_ROWS, 0.50f, 0.485f)
        assertTrue(
            "Upper lip must sit above lower lip and stretch gap cleanly when jawOpen=0.85",
            (lowerLip.y - upperLip.y) > (0.485f - 0.415f) * 500f + 12f
        )

        // Even with maximum upward hand signal (-0.48f), portrait bust shoulders must stay smoothly below jawline without spiking
        val extremeRaiseMesh = MotionPuppetWarper.buildDeformedMesh(
            rect,
            model,
            MotionDriveSignal(leftArmDeltaY = -0.48f, rightArmDeltaY = -0.48f, torsoLiftY = -0.18f)
        )
        val earLineY = model.faceCenter.y * 500f
        val chinLineY = model.chin.y * 500f
        val rShoulderVert = MotionPuppetWarper.sampleMeshPoint(
            extremeRaiseMesh,
            MotionPuppetWarper.MESH_COLS,
            MotionPuppetWarper.MESH_ROWS,
            0.25f,
            0.78f
        )
        assertTrue(
            "Portrait shoulder must never shoot upward past ear/chin line; got y=${rShoulderVert.y}, chinY=$chinLineY, earY=$earLineY",
            rShoulderVert.y > chinLineY + 60f
        )
    }
}
