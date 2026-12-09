package com.example

import com.example.domain.analyzer.HolisticStabilizer
import com.example.domain.analyzer.OneEuroScalarFilter
import com.example.domain.model.FaceAnalysisResult
import com.example.domain.model.HandDetection
import com.example.domain.model.HandShapeResult
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.Point3D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class OneEuroLandmarkFilterTest {

    @Test
    fun `one euro attenuates stationary jitter while following rapid motion cleanly`() {
        val filter = OneEuroScalarFilter(minCutoff = 1.6f, beta = 1.8f)
        val dt = 0.033f

        // Stationary noisy sequence around 0.5f +- 0.015f
        val jitterOutputs = mutableListOf<Float>()
        for (i in 0 until 20) {
            val raw = if (i % 2 == 0) 0.515f else 0.485f
            jitterOutputs.add(filter.filter(raw, dt))
        }
        val avgDeviation = jitterOutputs.drop(6).map { abs(it - 0.5f) }.average()
        assertTrue("Stationary jitter should be damped well below 0.008 (was $avgDeviation)", avgDeviation < 0.008)

        // Rapid step jump to 0.9f should catch up within a few frames
        var fastVal = 0.5f
        for (i in 0 until 5) {
            fastVal = filter.filter(0.9f, dt)
        }
        assertTrue("Rapid step response should reach > 0.85 quickly (was $fastVal)", fastVal > 0.85f)
    }

    @Test
    fun `holistic stabilizer synchronizes pose face and hand timestamps smoothly`() {
        val stabilizer = HolisticStabilizer()
        val poseA = List(33) { Point3D(0.5f, 0.5f, 0f, 0.9f) }
        val faceA = List(478) { Point3D(0.5f, 0.35f, 0f, 1f) }
        val handA = List(21) { Point3D(0.7f, 0.45f, 0f, 1f) }

        val shape = HandShapeResult("Ochiq kaft (5 barmoq)", 0.95f, 5, emptyList(), "Oldga", 25f)
        val f1 = HolisticFrameResult(
            timestampMs = 100L,
            imageWidth = 256,
            imageHeight = 192,
            isMirrored = true,
            poseLandmarks = poseA,
            hands = listOf(HandDetection("Left", "Chap kaft", 0.9f, handA, emptyList(), shape)),
            face = FaceAnalysisResult(faceA, 10f, 5f, 0f, 0.04f, "Neytral")
        )
        val f2 = f1.copy(
            timestampMs = 133L,
            poseLandmarks = List(33) { Point3D(0.52f, 0.52f, 0f, 0.9f) },
            hands = listOf(HandDetection("Left", "Chap kaft", 0.9f, List(21) { Point3D(0.72f, 0.43f, 0f, 1f) }, emptyList(), shape)),
            face = FaceAnalysisResult(List(478) { Point3D(0.52f, 0.36f, 0f, 1f) }, 14f, 6f, 1f, 0.10f, "Og'iz ochiq")
        )

        val s1 = stabilizer.stabilize(f1)
        val s2 = stabilizer.stabilize(f2)

        assertEquals(33, s1.poseLandmarks.size)
        assertEquals(478, s2.face?.landmarks?.size)
        assertEquals(1, s2.hands.size)
        assertTrue(s2.poseLandmarks[0].x in 0.50f..0.52f)
        assertTrue(s2.hands[0].landmarks[9].x in 0.70f..0.72f)
        assertTrue(s2.face!!.headYawDegrees in 10f..14f)
    }
}
