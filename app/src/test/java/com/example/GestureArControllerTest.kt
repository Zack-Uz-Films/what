package com.example

import com.example.domain.analyzer.GestureArController
import com.example.domain.model.ArEffectType
import com.example.domain.model.HandDetection
import com.example.domain.model.HandShapeResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GestureArControllerTest {

    private fun fakeHand(gestureName: String): HandDetection {
        return HandDetection(
            handedness = "Right",
            handednessLabelUz = "O'ng kaft",
            confidence = 0.95f,
            landmarks = emptyList(),
            worldLandmarks = emptyList(),
            shape = HandShapeResult(
                gestureName = gestureName,
                confidence = 0.95f,
                extendedCount = 2,
                fingers = emptyList(),
                palmOrientation = "Kaft oldinga",
                fingerSpreadDegrees = 20f
            )
        )
    }

    @Test
    fun `holding V-sign for 600ms triggers CYBER_VISOR and enforces cooldown`() {
        val controller = GestureArController(holdDurationMs = 600L, cooldownMs = 1500L)
        val vHand = listOf(fakeHand("G'alaba / V-belgi"))

        // Initial detection starts hold timer
        assertNull(controller.evaluate(vHand, ArEffectType.NONE, nowMs = 1000L))
        // Too early (400ms < 600ms)
        assertNull(controller.evaluate(vHand, ArEffectType.NONE, nowMs = 1400L))

        // Held >= 600ms -> triggers CYBER_VISOR
        val triggered = controller.evaluate(vHand, ArEffectType.NONE, nowMs = 1650L)
        assertNotNull(triggered)
        assertEquals(ArEffectType.CYBER_VISOR, triggered?.newEffect)

        // Within cooldown window (1650 + 500 = 2150ms < 1650 + 1500) -> does not trigger open palm yet
        val palm = listOf(fakeHand("Ochiq kaft (5 barmoq)"))
        assertNull(controller.evaluate(palm, ArEffectType.CYBER_VISOR, nowMs = 2150L))
    }

    @Test
    fun `fist resets AR effect to NONE after hold window`() {
        val controller = GestureArController(holdDurationMs = 500L, cooldownMs = 1000L)
        val fist = listOf(fakeHand("Musht (Yopiq kaft)"))

        assertNull(controller.evaluate(fist, ArEffectType.HAND_AURA, nowMs = 5000L))
        val triggered = controller.evaluate(fist, ArEffectType.HAND_AURA, nowMs = 5600L)
        assertNotNull(triggered)
        assertEquals(ArEffectType.NONE, triggered?.newEffect)
    }
}
