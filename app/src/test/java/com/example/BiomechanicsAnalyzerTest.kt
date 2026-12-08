package com.example

import com.example.domain.analyzer.BiomechanicsAnalyzer
import com.example.domain.model.Point3D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BiomechanicsAnalyzerTest {

    private val analyzer = BiomechanicsAnalyzer()

    @Test
    fun `21-point open palm classifies as Ochiq kaft with 5 extended fingers`() {
        val openPalm = listOf(
            Point3D(0.50f, 0.90f, 0f), // 0 wrist
            Point3D(0.42f, 0.80f, 0f), // 1 thumb cmc
            Point3D(0.36f, 0.70f, 0f), // 2 thumb mcp
            Point3D(0.30f, 0.60f, 0f), // 3 thumb ip
            Point3D(0.24f, 0.50f, 0f), // 4 thumb tip
            Point3D(0.42f, 0.62f, 0f), // 5 index mcp
            Point3D(0.40f, 0.48f, 0f), // 6 index pip
            Point3D(0.39f, 0.36f, 0f), // 7 index dip
            Point3D(0.38f, 0.24f, 0f), // 8 index tip
            Point3D(0.50f, 0.60f, 0f), // 9 middle mcp
            Point3D(0.50f, 0.44f, 0f), // 10 middle pip
            Point3D(0.50f, 0.30f, 0f), // 11 middle dip
            Point3D(0.50f, 0.18f, 0f), // 12 middle tip
            Point3D(0.58f, 0.62f, 0f), // 13 ring mcp
            Point3D(0.59f, 0.48f, 0f), // 14 ring pip
            Point3D(0.60f, 0.35f, 0f), // 15 ring dip
            Point3D(0.61f, 0.24f, 0f), // 16 ring tip
            Point3D(0.66f, 0.66f, 0f), // 17 pinky mcp
            Point3D(0.68f, 0.54f, 0f), // 18 pinky pip
            Point3D(0.70f, 0.44f, 0f), // 19 pinky dip
            Point3D(0.72f, 0.34f, 0f)  // 20 pinky tip
        )

        val result = analyzer.analyzeHand(openPalm, openPalm, "Right")
        assertEquals(5, result.extendedCount)
        assertEquals("Ochiq kaft (5 barmoq)", result.gestureName)
    }

    @Test
    fun `21-point closed fist classifies as Musht with 0 extended fingers`() {
        val fist = listOf(
            Point3D(0.50f, 0.90f, 0f), // 0 wrist
            Point3D(0.43f, 0.82f, 0f), // 1
            Point3D(0.42f, 0.72f, 0f), // 2
            Point3D(0.48f, 0.70f, 0f), // 3
            Point3D(0.52f, 0.74f, 0f), // 4 thumb curled inward
            Point3D(0.44f, 0.65f, 0f), // 5
            Point3D(0.44f, 0.58f, 0f), // 6
            Point3D(0.44f, 0.69f, 0f), // 7
            Point3D(0.44f, 0.75f, 0f), // 8 index curled
            Point3D(0.50f, 0.64f, 0f), // 9
            Point3D(0.50f, 0.57f, 0f), // 10
            Point3D(0.50f, 0.69f, 0f), // 11
            Point3D(0.50f, 0.76f, 0f), // 12 middle curled
            Point3D(0.56f, 0.65f, 0f), // 13
            Point3D(0.56f, 0.58f, 0f), // 14
            Point3D(0.56f, 0.69f, 0f), // 15
            Point3D(0.56f, 0.76f, 0f), // 16 ring curled
            Point3D(0.62f, 0.68f, 0f), // 17
            Point3D(0.62f, 0.61f, 0f), // 18
            Point3D(0.62f, 0.71f, 0f), // 19
            Point3D(0.62f, 0.77f, 0f)  // 20 pinky curled
        )

        val result = analyzer.analyzeHand(fist, fist, "Right")
        assertEquals(0, result.extendedCount)
        assertEquals("Musht (Yopiq kaft)", result.gestureName)
    }

    @Test
    fun `33-point upright T-pose classifies accurately`() {
        val pts = MutableList(33) { Point3D(0.5f, 0.5f, 0f, 1f) }
        pts[0] = Point3D(0.50f, 0.15f, 0f, 1f)  // nose
        pts[11] = Point3D(0.58f, 0.28f, 0f, 1f) // left shoulder
        pts[12] = Point3D(0.42f, 0.28f, 0f, 1f) // right shoulder
        pts[13] = Point3D(0.73f, 0.28f, 0f, 1f) // left elbow
        pts[14] = Point3D(0.27f, 0.28f, 0f, 1f) // right elbow
        pts[15] = Point3D(0.88f, 0.28f, 0f, 1f) // left wrist
        pts[16] = Point3D(0.12f, 0.28f, 0f, 1f) // right wrist
        pts[23] = Point3D(0.55f, 0.55f, 0f, 1f) // left hip
        pts[24] = Point3D(0.45f, 0.55f, 0f, 1f) // right hip
        pts[25] = Point3D(0.55f, 0.74f, 0f, 1f) // left knee
        pts[26] = Point3D(0.45f, 0.74f, 0f, 1f) // right knee
        pts[27] = Point3D(0.55f, 0.92f, 0f, 1f) // left ankle
        pts[28] = Point3D(0.45f, 0.92f, 0f, 1f) // right ankle

        val result = analyzer.analyzeBody(pts, pts, 1000L, isStaticImage = true)
        assertNotNull(result)
        assertEquals("T-shakl (T-Pose)", result?.postureName)
        assertTrue((result?.symmetryScore ?: 0) >= 90)
    }
}
