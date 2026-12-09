package com.example.domain.analyzer

import com.example.domain.model.ArEffectType
import com.example.domain.model.HandDetection

data class GestureTriggerEvent(
    val newEffect: ArEffectType,
    val bannerLabel: String
)

/**
 * Debounces 21-point hand gestures into reliable AR Effect switches so users can
 * control filters hands-free in the air without flickering.
 */
class GestureArController(
    private val holdDurationMs: Long = 600L,
    private val cooldownMs: Long = 1_500L
) {
    private var candidateEffect: ArEffectType? = null
    private var candidateSinceMs: Long = 0L
    private var lastTriggerMs: Long = 0L

    fun reset() {
        candidateEffect = null
        candidateSinceMs = 0L
        lastTriggerMs = 0L
    }

    fun evaluate(
        hands: List<HandDetection>,
        currentEffect: ArEffectType,
        nowMs: Long
    ): GestureTriggerEvent? {
        if (hands.isEmpty()) {
            candidateEffect = null
            candidateSinceMs = 0L
            return null
        }

        if (lastTriggerMs > 0L && nowMs - lastTriggerMs < cooldownMs) {
            return null
        }

        val mapped = hands.firstNotNullOfOrNull { mapGestureToEffect(it.shape.gestureName) }
        if (mapped == null || mapped.first == currentEffect) {
            candidateEffect = null
            candidateSinceMs = 0L
            return null
        }

        val (targetEffect, label) = mapped
        if (candidateEffect != targetEffect) {
            candidateEffect = targetEffect
            candidateSinceMs = nowMs
            return null
        }

        if (nowMs - candidateSinceMs >= holdDurationMs) {
            lastTriggerMs = nowMs
            candidateEffect = null
            candidateSinceMs = 0L
            return GestureTriggerEvent(
                newEffect = targetEffect,
                bannerLabel = label
            )
        }
        return null
    }

    companion object {
        fun mapGestureToEffect(gestureName: String): Pair<ArEffectType, String>? {
            return when {
                gestureName.startsWith("G'alaba") ->
                    ArEffectType.CYBER_VISOR to "V-belgi → Kiber Ko'zoynak"
                gestureName.startsWith("Ochiq kaft") ->
                    ArEffectType.HAND_AURA to "5 barmoq → Kaft Energiyasi"
                gestureName.startsWith("Rok") ->
                    ArEffectType.NEON_CROWN_WINGS to "Rok belgisi → Toj + Qanot"
                gestureName.startsWith("Ko'rsatish") ->
                    ArEffectType.HOLO_FACE_MASK to "1 barmoq → 3D Yuz To'ri"
                gestureName.startsWith("Musht") ->
                    ArEffectType.NONE to "Musht → Effekt o'chirildi"
                else -> null
            }
        }
    }
}
