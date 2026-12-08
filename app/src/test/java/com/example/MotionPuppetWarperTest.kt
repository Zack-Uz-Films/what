package com.example

import android.graphics.Bitmap
import android.graphics.RectF
import com.example.domain.model.FaceAnalysisResult
import com.example.domain.model.FaceBlendshapes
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

        // Vertex near chin (col=12 -> u=0.5, row=12 -> v=0.5) must shift downward (+Y) when jaw opens
        val chinRow = 12
        val chinCol = 12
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
}
