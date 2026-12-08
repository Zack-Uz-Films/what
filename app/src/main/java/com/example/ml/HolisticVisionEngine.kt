package com.example.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import com.example.domain.analyzer.BiomechanicsAnalyzer
import com.example.domain.model.HandDetection
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.Point3D
import com.example.domain.model.TrackingMode
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import kotlin.jvm.optionals.getOrDefault

class HolisticVisionEngine(
    private val context: Context,
    private val runningMode: RunningMode = RunningMode.VIDEO
) {
    private val analyzer = BiomechanicsAnalyzer()

    @Volatile
    private var poseLandmarker: PoseLandmarker? = null

    @Volatile
    private var handLandmarker: HandLandmarker? = null

    @Volatile
    private var faceLandmarker: FaceLandmarker? = null

    private var lastFrameTimestampMs: Long = 0L

    @Synchronized
    fun ensureInitialized(mode: TrackingMode) {
        if (mode.enablePose && poseLandmarker == null) {
            poseLandmarker = createPoseLandmarker()
        }
        if (mode.enableHands && handLandmarker == null) {
            handLandmarker = createHandLandmarker()
        }
        if (mode.enableFace && faceLandmarker == null) {
            faceLandmarker = createFaceLandmarker()
        }
    }

    fun analyzeCameraFrame(
        imageProxy: ImageProxy,
        mode: TrackingMode,
        isFrontCamera: Boolean
    ): HolisticFrameResult {
        val rawBitmap = imageProxy.toBitmap()
        val rotation = imageProxy.imageInfo.rotationDegrees
        val uprightBitmap = if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(
                rawBitmap,
                0,
                0,
                rawBitmap.width,
                rawBitmap.height,
                matrix,
                true
            ).also {
                if (it !== rawBitmap) rawBitmap.recycle()
            }
        } else {
            rawBitmap
        }

        val nowMs = SystemClock.uptimeMillis().let {
            if (it <= lastFrameTimestampMs) lastFrameTimestampMs + 1 else it
        }
        lastFrameTimestampMs = nowMs

        return try {
            runInference(
                bitmap = uprightBitmap,
                timestampMs = nowMs,
                mode = mode,
                isMirrored = isFrontCamera,
                isStaticImage = false
            )
        } finally {
            uprightBitmap.recycle()
        }
    }

    fun analyzeStaticBitmap(
        bitmap: Bitmap,
        mode: TrackingMode
    ): HolisticFrameResult {
        return runInference(
            bitmap = bitmap,
            timestampMs = SystemClock.uptimeMillis(),
            mode = mode,
            isMirrored = false,
            isStaticImage = true
        )
    }

    private fun runInference(
        bitmap: Bitmap,
        timestampMs: Long,
        mode: TrackingMode,
        isMirrored: Boolean,
        isStaticImage: Boolean
    ): HolisticFrameResult {
        ensureInitialized(mode)
        val startMs = SystemClock.elapsedRealtime()
        val mpImage = BitmapImageBuilder(bitmap).build()

        var posePoints: List<Point3D> = emptyList()
        var poseWorldPoints: List<Point3D> = emptyList()
        if (mode.enablePose) {
            val poseResult = poseLandmarker?.let { detector ->
                if (runningMode == RunningMode.VIDEO) {
                    detector.detectForVideo(mpImage, timestampMs)
                } else {
                    detector.detect(mpImage)
                }
            }
            if (poseResult != null && poseResult.landmarks().isNotEmpty()) {
                posePoints = poseResult.landmarks()[0].map { lm ->
                    Point3D(
                        x = lm.x(),
                        y = lm.y(),
                        z = lm.z(),
                        visibility = lm.visibility().getOrDefault(1f)
                    )
                }
                if (poseResult.worldLandmarks().isNotEmpty()) {
                    poseWorldPoints = poseResult.worldLandmarks()[0].map { lm ->
                        Point3D(
                            x = lm.x(),
                            y = lm.y(),
                            z = lm.z(),
                            visibility = lm.visibility().getOrDefault(1f)
                        )
                    }
                }
            }
        }

        val handDetections = mutableListOf<HandDetection>()
        if (mode.enableHands) {
            val handResult = handLandmarker?.let { detector ->
                if (runningMode == RunningMode.VIDEO) {
                    detector.detectForVideo(mpImage, timestampMs)
                } else {
                    detector.detect(mpImage)
                }
            }
            if (handResult != null) {
                val allHands = handResult.landmarks()
                val allWorld = handResult.worldLandmarks()
                val allHandedness = handResult.handedness()

                for (i in allHands.indices) {
                    val lmList = allHands[i].map { Point3D(it.x(), it.y(), it.z(), 1f) }
                    val worldList = if (i < allWorld.size) {
                        allWorld[i].map { Point3D(it.x(), it.y(), it.z(), 1f) }
                    } else {
                        emptyList()
                    }
                    val category = allHandedness.getOrNull(i)?.firstOrNull()
                    val rawHandedness = category?.categoryName() ?: "Right"
                    // Front camera preview mirrors the user's view, so Left/Right from raw sensor matches mirror or flips cleanly:
                    val displayHandedness = if (isMirrored) {
                        if (rawHandedness == "Left") "Right" else "Left"
                    } else {
                        rawHandedness
                    }
                    val labelUz = if (displayHandedness == "Left") "Chap kaft" else "O'ng kaft"
                    val shape = analyzer.analyzeHand(lmList, worldList, rawHandedness)
                    handDetections.add(
                        HandDetection(
                            handedness = displayHandedness,
                            handednessLabelUz = labelUz,
                            confidence = category?.score() ?: 0.9f,
                            landmarks = lmList,
                            worldLandmarks = worldList,
                            shape = shape
                        )
                    )
                }
            }
        }

        val faceResultAnalysis = if (mode.enableFace) {
            val faceResult = faceLandmarker?.let { detector ->
                if (runningMode == RunningMode.VIDEO) {
                    detector.detectForVideo(mpImage, timestampMs)
                } else {
                    detector.detect(mpImage)
                }
            }
            val faceLandmarks = faceResult?.faceLandmarks()?.firstOrNull()?.map {
                Point3D(it.x(), it.y(), it.z(), 1f)
            }
            if (faceLandmarks != null) analyzer.analyzeFace(faceLandmarks) else null
        } else {
            null
        }

        val bodyPosture = if (posePoints.isNotEmpty()) {
            analyzer.analyzeBody(posePoints, poseWorldPoints, timestampMs, isStaticImage)
        } else {
            null
        }

        val inferenceTimeMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
        val totalLandmarks =
            posePoints.size +
                handDetections.sumOf { it.landmarks.size } +
                (faceResultAnalysis?.landmarks?.size ?: 0)

        return HolisticFrameResult(
            timestampMs = timestampMs,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            isMirrored = isMirrored,
            poseLandmarks = posePoints,
            poseWorldLandmarks = poseWorldPoints,
            hands = handDetections,
            face = faceResultAnalysis,
            bodyPosture = bodyPosture,
            inferenceTimeMs = inferenceTimeMs,
            totalLandmarksCount = totalLandmarks
        )
    }

    fun resetMotion() {
        analyzer.resetMotionTracking()
    }

    @Synchronized
    fun close() {
        runCatching { poseLandmarker?.close() }
        runCatching { handLandmarker?.close() }
        runCatching { faceLandmarker?.close() }
        poseLandmarker = null
        handLandmarker = null
        faceLandmarker = null
    }

    private fun createPoseLandmarker(): PoseLandmarker? {
        return try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath("pose_landmarker_full.task")
                .setDelegate(Delegate.CPU)
                .build()
            val options = PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(runningMode)
                .setNumPoses(1)
                .setMinPoseDetectionConfidence(0.35f)
                .setMinPosePresenceConfidence(0.35f)
                .setMinTrackingConfidence(0.35f)
                .build()
            PoseLandmarker.createFromOptions(context, options)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to init PoseLandmarker", e)
            null
        }
    }

    private fun createHandLandmarker(): HandLandmarker? {
        return try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath("hand_landmarker.task")
                .setDelegate(Delegate.CPU)
                .build()
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(runningMode)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.35f)
                .setMinHandPresenceConfidence(0.35f)
                .setMinTrackingConfidence(0.35f)
                .build()
            HandLandmarker.createFromOptions(context, options)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to init HandLandmarker", e)
            null
        }
    }

    private fun createFaceLandmarker(): FaceLandmarker? {
        return try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath("face_landmarker.task")
                .setDelegate(Delegate.CPU)
                .build()
            val options = FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(runningMode)
                .setNumFaces(1)
                .setMinFaceDetectionConfidence(0.35f)
                .setMinFacePresenceConfidence(0.35f)
                .setMinTrackingConfidence(0.35f)
                .build()
            FaceLandmarker.createFromOptions(context, options)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to init FaceLandmarker", e)
            null
        }
    }

    companion object {
        private const val TAG = "HolisticVisionEngine"
    }
}
