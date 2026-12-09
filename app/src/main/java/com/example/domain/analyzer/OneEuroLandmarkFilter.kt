package com.example.domain.analyzer

import com.example.domain.model.FaceAnalysisResult
import com.example.domain.model.FaceBlendshapes
import com.example.domain.model.HandDetection
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.Point3D
import com.example.domain.puppet.PuppetAnchorPoint
import kotlin.math.PI
import kotlin.math.abs

/**
 * Low-latency adaptive 1-Euro signal filter (Casiez et al., CHI 2012).
 * Eliminates high-frequency landmark jitter when stationary while adapting cutoff frequency
 * proportionally to speed so rapid head turns, gestures, and blinks track with near-zero lag.
 */
class OneEuroScalarFilter(
    private val minCutoff: Float = 1.6f,
    private val beta: Float = 0.08f,
    private val dCutoff: Float = 1.0f
) {
    private var initialized = false
    private var prevRaw = 0f
    private var prevFiltered = 0f
    private var prevDeriv = 0f

    fun reset() {
        initialized = false
        prevRaw = 0f
        prevFiltered = 0f
        prevDeriv = 0f
    }

    fun filter(value: Float, dtSec: Float): Float {
        if (!initialized || dtSec <= 0f) {
            initialized = true
            prevRaw = value
            prevFiltered = value
            prevDeriv = 0f
            return value
        }
        val clampedDt = dtSec.coerceIn(0.004f, 0.25f)
        val rawDeriv = (value - prevRaw) / clampedDt
        prevRaw = value

        val alphaD = smoothingAlpha(dCutoff, clampedDt)
        val smoothedDeriv = alphaD * rawDeriv + (1f - alphaD) * prevDeriv
        prevDeriv = smoothedDeriv

        val cutoff = (minCutoff + beta * abs(smoothedDeriv)).coerceIn(0.25f, 35f)
        val alpha = smoothingAlpha(cutoff, clampedDt)
        val filtered = alpha * value + (1f - alpha) * prevFiltered
        prevFiltered = filtered
        return filtered
    }

    private fun smoothingAlpha(cutoffHz: Float, dtSec: Float): Float {
        val tau = 1f / (2f * PI.toFloat() * cutoffHz.coerceAtLeast(0.05f))
        return (dtSec / (dtSec + tau)).coerceIn(0.01f, 1f)
    }
}

private class Point3DStreamFilter(
    minCutoff: Float,
    beta: Float
) {
    private val fx = OneEuroScalarFilter(minCutoff, beta)
    private val fy = OneEuroScalarFilter(minCutoff, beta)
    private val fz = OneEuroScalarFilter(minCutoff * 0.8f, beta * 0.5f)
    private var lastVis = 0f

    fun reset() {
        fx.reset()
        fy.reset()
        fz.reset()
        lastVis = 0f
    }

    fun filter(pt: Point3D, dtSec: Float): Point3D {
        if (lastVis < 0.2f && pt.visibility >= 0.2f) {
            // Re-entering visibility: snap cleanly without trailing drag from stale point
            reset()
        }
        lastVis = pt.visibility
        return Point3D(
            x = fx.filter(pt.x, dtSec),
            y = fy.filter(pt.y, dtSec),
            z = fz.filter(pt.z, dtSec),
            visibility = pt.visibility
        )
    }
}

/**
 * Synchronizes and stabilizes Pose (33), Face (478 + blendshapes), and Hands (2x21)
 * on the same timestamped holistic frame so meshes never lag behind or jitter independently.
 */
class HolisticStabilizer {

    private var lastTimestampMs: Long = -1L

    private val poseFilters = Array(33) { Point3DStreamFilter(minCutoff = 1.5f, beta = 1.8f) }
    private val faceFilters = Array(478) { Point3DStreamFilter(minCutoff = 1.9f, beta = 2.2f) }
    private val leftHandFilters = Array(21) { Point3DStreamFilter(minCutoff = 2.0f, beta = 2.4f) }
    private val rightHandFilters = Array(21) { Point3DStreamFilter(minCutoff = 2.0f, beta = 2.4f) }

    private val yawFilter = OneEuroScalarFilter(minCutoff = 2.2f, beta = 0.14f)
    private val pitchFilter = OneEuroScalarFilter(minCutoff = 2.2f, beta = 0.14f)
    private val rollFilter = OneEuroScalarFilter(minCutoff = 2.2f, beta = 0.14f)
    private val mouthOpenFilter = OneEuroScalarFilter(minCutoff = 2.8f, beta = 2.4f)
    private val bsFilters = Array(8) { OneEuroScalarFilter(minCutoff = 2.8f, beta = 2.4f) }

    private var prevFacePresent = false
    private var prevLeftHandPresent = false
    private var prevRightHandPresent = false

    fun reset() {
        lastTimestampMs = -1L
        poseFilters.forEach { it.reset() }
        faceFilters.forEach { it.reset() }
        leftHandFilters.forEach { it.reset() }
        rightHandFilters.forEach { it.reset() }
        yawFilter.reset()
        pitchFilter.reset()
        rollFilter.reset()
        mouthOpenFilter.reset()
        bsFilters.forEach { it.reset() }
        prevFacePresent = false
        prevLeftHandPresent = false
        prevRightHandPresent = false
    }

    fun stabilize(raw: HolisticFrameResult): HolisticFrameResult {
        val ts = raw.timestampMs
        val dtSec = if (lastTimestampMs in 0 until ts) {
            ((ts - lastTimestampMs) / 1000f).coerceIn(0.004f, 0.25f)
        } else {
            resetIfGap(ts)
            0.033f
        }
        lastTimestampMs = ts

        val stabilizedPose = if (raw.poseLandmarks.size >= 33) {
            List(raw.poseLandmarks.size) { i ->
                if (i < poseFilters.size) poseFilters[i].filter(raw.poseLandmarks[i], dtSec) else raw.poseLandmarks[i]
            }
        } else {
            raw.poseLandmarks
        }

        var sawLeft = false
        var sawRight = false
        val stabilizedHands = raw.hands.map { hand ->
            val isLeft = hand.handedness.equals("Left", ignoreCase = true)
            if (isLeft) sawLeft = true else sawRight = true
            val bank = if (isLeft) leftHandFilters else rightHandFilters
            val wasPresent = if (isLeft) prevLeftHandPresent else prevRightHandPresent
            if (!wasPresent) {
                bank.forEach { it.reset() }
            }
            val pts = if (hand.landmarks.size >= 21) {
                List(hand.landmarks.size) { i ->
                    if (i < bank.size) bank[i].filter(hand.landmarks[i], dtSec) else hand.landmarks[i]
                }
            } else {
                hand.landmarks
            }
            hand.copy(landmarks = pts)
        }
        if (!sawLeft) leftHandFilters.forEach { it.reset() }
        if (!sawRight) rightHandFilters.forEach { it.reset() }
        prevLeftHandPresent = sawLeft
        prevRightHandPresent = sawRight

        val stabilizedFace: FaceAnalysisResult? = raw.face?.let { f ->
            if (!prevFacePresent) {
                faceFilters.forEach { it.reset() }
                yawFilter.reset()
                pitchFilter.reset()
                rollFilter.reset()
                mouthOpenFilter.reset()
                bsFilters.forEach { it.reset() }
            }
            prevFacePresent = true
            val fPts = f.landmarks.mapIndexed { idx, pt ->
                if (idx < faceFilters.size) faceFilters[idx].filter(pt, dtSec) else pt
            }
            val bs = f.blendshapes?.let { b ->
                FaceBlendshapes(
                    jawOpen = bsFilters[0].filter(b.jawOpen, dtSec).coerceIn(0f, 1f),
                    mouthSmileLeft = bsFilters[1].filter(b.mouthSmileLeft, dtSec).coerceIn(0f, 1f),
                    mouthSmileRight = bsFilters[2].filter(b.mouthSmileRight, dtSec).coerceIn(0f, 1f),
                    eyeBlinkLeft = bsFilters[3].filter(b.eyeBlinkLeft, dtSec).coerceIn(0f, 1f),
                    eyeBlinkRight = bsFilters[4].filter(b.eyeBlinkRight, dtSec).coerceIn(0f, 1f),
                    browInnerUp = bsFilters[5].filter(b.browInnerUp, dtSec).coerceIn(0f, 1f),
                    mouthPucker = bsFilters[6].filter(b.mouthPucker, dtSec).coerceIn(0f, 1f),
                    cheekPuff = bsFilters[7].filter(b.cheekPuff, dtSec).coerceIn(0f, 1f)
                )
            }
            f.copy(
                landmarks = fPts,
                headYawDegrees = yawFilter.filter(f.headYawDegrees, dtSec),
                headPitchDegrees = pitchFilter.filter(f.headPitchDegrees, dtSec),
                headRollDegrees = rollFilter.filter(f.headRollDegrees, dtSec),
                mouthOpenRatio = mouthOpenFilter.filter(f.mouthOpenRatio, dtSec).coerceAtLeast(0f),
                blendshapes = bs
            )
        } ?: run {
            prevFacePresent = false
            null
        }

        return raw.copy(
            poseLandmarks = stabilizedPose,
            hands = stabilizedHands,
            face = stabilizedFace
        )
    }

    private fun resetIfGap(ts: Long) {
        if (lastTimestampMs > 0 && ts < lastTimestampMs) {
            reset()
        }
    }
}

/**
 * Adaptive 1-Euro stabilizer for anchor correspondences in video retargeting.
 */
class AnchorListStabilizer(
    private val minCutoff: Float = 2.0f,
    private val beta: Float = 0.14f
) {
    private var filters: List<Pair<OneEuroScalarFilter, OneEuroScalarFilter>> = emptyList()
    private var lastTsMs: Long = -1L

    fun reset() {
        filters = emptyList()
        lastTsMs = -1L
    }

    fun filter(anchors: List<PuppetAnchorPoint>, timestampMs: Long = -1L): List<PuppetAnchorPoint> {
        if (filters.size != anchors.size) {
            filters = List(anchors.size) {
                OneEuroScalarFilter(minCutoff, beta) to OneEuroScalarFilter(minCutoff, beta)
            }
            lastTsMs = timestampMs
        }
        val dtSec = if (timestampMs > lastTsMs && lastTsMs > 0L) {
            ((timestampMs - lastTsMs) / 1000f).coerceIn(0.008f, 0.2f)
        } else {
            0.05f
        }
        if (timestampMs > 0L) lastTsMs = timestampMs

        return anchors.mapIndexed { idx, pt ->
            val (fx, fy) = filters[idx]
            PuppetAnchorPoint(
                x = fx.filter(pt.x, dtSec),
                y = fy.filter(pt.y, dtSec)
            )
        }
    }
}
