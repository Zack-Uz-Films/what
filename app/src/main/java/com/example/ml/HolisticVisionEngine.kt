package com.example.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import com.example.domain.analyzer.BiomechanicsAnalyzer
import com.example.domain.model.FaceAnalysisResult
import com.example.domain.model.FaceBlendshapes
import com.example.domain.model.HandDetection
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.Point3D
import com.example.domain.model.SpeedPreset
import com.example.domain.model.TrackingMode
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.Category
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.jvm.optionals.getOrDefault

class HolisticVisionEngine(
    private val context: Context,
    private val runningMode: RunningMode = RunningMode.VIDEO
) {
    private val analyzer = BiomechanicsAnalyzer()

    // Dedicated single-thread executors so GPU contexts stay thread-affine AND
    // Pose / Hand / Face detectors execute concurrently in parallel.
    private val poseExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val handExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val faceExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    @Volatile
    private var poseLandmarker: PoseLandmarker? = null

    @Volatile
    private var handLandmarker: HandLandmarker? = null

    @Volatile
    private var faceLandmarker: FaceLandmarker? = null

    @Volatile
    private var activePreset: SpeedPreset? = null

    @Volatile
    private var poseUsingGpu: Boolean = false

    @Volatile
    private var handUsingGpu: Boolean = false

    @Volatile
    private var faceUsingGpu: Boolean = false

    private var lastFrameTimestampMs: Long = 0L

    @Synchronized
    fun ensureInitialized(mode: TrackingMode, preset: SpeedPreset = SpeedPreset.FAST) {
        val presetChanged = activePreset != null && activePreset != preset
        if (presetChanged) {
            closeLandmarkersOnly()
        }
        activePreset = preset

        if (mode.enablePose && poseLandmarker == null) {
            val future = poseExecutor.submit(Callable {
                createPoseLandmarker(preset)
            })
            val created = runCatching { future.get() }.getOrNull()
            poseLandmarker = created?.first
            poseUsingGpu = created?.second == true
        }
        if (mode.enableHands && handLandmarker == null) {
            val future = handExecutor.submit(Callable {
                createHandLandmarker(preset.preferGpu)
            })
            val created = runCatching { future.get() }.getOrNull()
            handLandmarker = created?.first
            handUsingGpu = created?.second == true
        }
        if (mode.enableFace && faceLandmarker == null) {
            val future = faceExecutor.submit(Callable {
                createFaceLandmarker(preset.preferGpu)
            })
            val created = runCatching { future.get() }.getOrNull()
            faceLandmarker = created?.first
            faceUsingGpu = created?.second == true
        }
    }

    fun analyzeCameraFrame(
        imageProxy: ImageProxy,
        mode: TrackingMode,
        isFrontCamera: Boolean,
        preset: SpeedPreset = SpeedPreset.FAST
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
                preset = preset,
                isMirrored = isFrontCamera,
                isStaticImage = false
            )
        } finally {
            uprightBitmap.recycle()
        }
    }

    fun analyzeVideoFrame(
        bitmap: Bitmap,
        frameTimestampMs: Long,
        mode: TrackingMode = TrackingMode.HOLISTIC,
        preset: SpeedPreset = SpeedPreset.ACCURATE
    ): HolisticFrameResult {
        val monotonicTs = if (frameTimestampMs <= lastFrameTimestampMs) {
            lastFrameTimestampMs + 1L
        } else {
            frameTimestampMs
        }
        lastFrameTimestampMs = monotonicTs
        return runInference(
            bitmap = bitmap,
            timestampMs = monotonicTs,
            mode = mode,
            preset = preset,
            isMirrored = false,
            isStaticImage = false
        )
    }

    fun analyzeStaticBitmap(
        bitmap: Bitmap,
        mode: TrackingMode,
        preset: SpeedPreset = SpeedPreset.ACCURATE
    ): HolisticFrameResult {
        return runInference(
            bitmap = bitmap,
            timestampMs = SystemClock.uptimeMillis(),
            mode = mode,
            preset = preset,
            isMirrored = false,
            isStaticImage = true
        )
    }

    private fun runInference(
        bitmap: Bitmap,
        timestampMs: Long,
        mode: TrackingMode,
        preset: SpeedPreset,
        isMirrored: Boolean,
        isStaticImage: Boolean
    ): HolisticFrameResult {
        ensureInitialized(mode, preset)
        val startMs = SystemClock.elapsedRealtime()
        val mpImage = BitmapImageBuilder(bitmap).build()

        // Launch active landmarkers concurrently on their dedicated executors
        val poseFuture: Future<PoseLandmarkerResult?>? = if (mode.enablePose) {
            poseExecutor.submit(Callable {
                val detector = poseLandmarker ?: return@Callable null
                try {
                    if (runningMode == RunningMode.VIDEO) detector.detectForVideo(mpImage, timestampMs)
                    else detector.detect(mpImage)
                } catch (t: Throwable) {
                    Log.w(TAG, "Pose inference error, falling back to CPU if needed", t)
                    if (poseUsingGpu) {
                        runCatching { detector.close() }
                        val fallback = createPoseLandmarker(preset.copy(preferGpu = false))
                        poseLandmarker = fallback.first
                        poseUsingGpu = false
                    }
                    null
                }
            })
        } else null

        val handFuture: Future<HandLandmarkerResult?>? = if (mode.enableHands) {
            handExecutor.submit(Callable {
                val detector = handLandmarker ?: return@Callable null
                try {
                    if (runningMode == RunningMode.VIDEO) detector.detectForVideo(mpImage, timestampMs)
                    else detector.detect(mpImage)
                } catch (t: Throwable) {
                    Log.w(TAG, "Hand inference error, falling back to CPU if needed", t)
                    if (handUsingGpu) {
                        runCatching { detector.close() }
                        val fallback = createHandLandmarker(preferGpu = false)
                        handLandmarker = fallback.first
                        handUsingGpu = false
                    }
                    null
                }
            })
        } else null

        val faceFuture: Future<FaceLandmarkerResult?>? = if (mode.enableFace) {
            faceExecutor.submit(Callable {
                val detector = faceLandmarker ?: return@Callable null
                try {
                    if (runningMode == RunningMode.VIDEO) detector.detectForVideo(mpImage, timestampMs)
                    else detector.detect(mpImage)
                } catch (t: Throwable) {
                    Log.w(TAG, "Face inference error, falling back to CPU if needed", t)
                    if (faceUsingGpu) {
                        runCatching { detector.close() }
                        val fallback = createFaceLandmarker(preferGpu = false)
                        faceLandmarker = fallback.first
                        faceUsingGpu = false
                    }
                    null
                }
            })
        } else null

        val poseResult = poseFuture?.let { runCatching { it.get() }.getOrNull() }
        val handResult = handFuture?.let { runCatching { it.get() }.getOrNull() }
        val faceResult = faceFuture?.let { runCatching { it.get() }.getOrNull() }

        var posePoints: List<Point3D> = emptyList()
        var poseWorldPoints: List<Point3D> = emptyList()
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

        val handDetections = mutableListOf<HandDetection>()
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

        val faceResultAnalysis: FaceAnalysisResult? = if (faceResult != null) {
            val faceLandmarks = faceResult.faceLandmarks().firstOrNull()?.map {
                Point3D(it.x(), it.y(), it.z(), 1f)
            }
            val rawBlendshapes = faceResult.faceBlendshapes().orElse(null)?.firstOrNull()
            val blendshapes = rawBlendshapes?.let { parseBlendshapes(it) }
            faceLandmarks?.let { lm ->
                analyzer.analyzeFace(lm)?.let { baseFace ->
                    val refinedLabel = refineExpressionLabel(baseFace.expressionLabel, blendshapes)
                    baseFace.copy(
                        expressionLabel = refinedLabel,
                        blendshapes = blendshapes
                    )
                }
            }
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
        val delegateLabel = if (poseUsingGpu || handUsingGpu || faceUsingGpu) "GPU" else "CPU"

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
            totalLandmarksCount = totalLandmarks,
            activeDelegateLabel = delegateLabel
        )
    }

    fun resetMotion() {
        analyzer.resetMotionTracking()
    }

    @Synchronized
    private fun closeLandmarkersOnly() {
        runCatching { poseExecutor.submit { runCatching { poseLandmarker?.close() } }.get() }
        runCatching { handExecutor.submit { runCatching { handLandmarker?.close() } }.get() }
        runCatching { faceExecutor.submit { runCatching { faceLandmarker?.close() } }.get() }
        poseLandmarker = null
        handLandmarker = null
        faceLandmarker = null
        poseUsingGpu = false
        handUsingGpu = false
        faceUsingGpu = false
    }

    @Synchronized
    fun close() {
        closeLandmarkersOnly()
        poseExecutor.shutdownNow()
        handExecutor.shutdownNow()
        faceExecutor.shutdownNow()
    }

    private fun createPoseLandmarker(preset: SpeedPreset): Pair<PoseLandmarker?, Boolean> {
        if (preset.preferGpu) {
            try {
                return buildPoseLandmarker(preset.poseModelAsset, Delegate.GPU) to true
            } catch (t: Throwable) {
                Log.w(TAG, "GPU PoseLandmarker unavailable, using CPU fallback", t)
            }
        }
        return try {
            buildPoseLandmarker(preset.poseModelAsset, Delegate.CPU) to false
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to init PoseLandmarker", t)
            null to false
        }
    }

    private fun SpeedPreset.copy(preferGpu: Boolean): SpeedPreset {
        return if (preferGpu) SpeedPreset.FAST else SpeedPreset.ACCURATE
    }

    private fun buildPoseLandmarker(modelAsset: String, delegate: Delegate): PoseLandmarker {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath(modelAsset)
            .setDelegate(delegate)
            .build()
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(runningMode)
            .setNumPoses(1)
            .setMinPoseDetectionConfidence(0.35f)
            .setMinPosePresenceConfidence(0.35f)
            .setMinTrackingConfidence(0.35f)
            .build()
        return PoseLandmarker.createFromOptions(context, options)
    }

    private fun createHandLandmarker(preferGpu: Boolean): Pair<HandLandmarker?, Boolean> {
        if (preferGpu) {
            try {
                return buildHandLandmarker(Delegate.GPU) to true
            } catch (t: Throwable) {
                Log.w(TAG, "GPU HandLandmarker unavailable, using CPU fallback", t)
            }
        }
        return try {
            buildHandLandmarker(Delegate.CPU) to false
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to init HandLandmarker", t)
            null to false
        }
    }

    private fun buildHandLandmarker(delegate: Delegate): HandLandmarker {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("hand_landmarker.task")
            .setDelegate(delegate)
            .build()
        val options = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(runningMode)
            .setNumHands(2)
            .setMinHandDetectionConfidence(0.35f)
            .setMinHandPresenceConfidence(0.35f)
            .setMinTrackingConfidence(0.35f)
            .build()
        return HandLandmarker.createFromOptions(context, options)
    }

    private fun createFaceLandmarker(preferGpu: Boolean): Pair<FaceLandmarker?, Boolean> {
        if (preferGpu) {
            try {
                return buildFaceLandmarker(Delegate.GPU) to true
            } catch (t: Throwable) {
                Log.w(TAG, "GPU FaceLandmarker unavailable, using CPU fallback", t)
            }
        }
        return try {
            buildFaceLandmarker(Delegate.CPU) to false
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to init FaceLandmarker", t)
            null to false
        }
    }

    private fun buildFaceLandmarker(delegate: Delegate): FaceLandmarker {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("face_landmarker.task")
            .setDelegate(delegate)
            .build()
        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(runningMode)
            .setNumFaces(1)
            .setOutputFaceBlendshapes(true)
            .setMinFaceDetectionConfidence(0.35f)
            .setMinFacePresenceConfidence(0.35f)
            .setMinTrackingConfidence(0.35f)
            .build()
        return FaceLandmarker.createFromOptions(context, options)
    }

    companion object {
        private const val TAG = "HolisticVisionEngine"

        fun parseBlendshapes(categories: List<Category>): FaceBlendshapes {
            val map = HashMap<String, Float>(categories.size)
            for (cat in categories) {
                map[cat.categoryName()] = cat.score()
            }
            return FaceBlendshapes(
                jawOpen = map["jawOpen"] ?: 0f,
                mouthSmileLeft = map["mouthSmileLeft"] ?: 0f,
                mouthSmileRight = map["mouthSmileRight"] ?: 0f,
                eyeBlinkLeft = map["eyeBlinkLeft"] ?: 0f,
                eyeBlinkRight = map["eyeBlinkRight"] ?: 0f,
                browInnerUp = map["browInnerUp"] ?: 0f,
                mouthPucker = map["mouthPucker"] ?: 0f,
                cheekPuff = map["cheekPuff"] ?: 0f
            )
        }

        fun refineExpressionLabel(baseLabel: String, bs: FaceBlendshapes?): String {
            if (bs == null) return baseLabel
            return when {
                bs.jawOpen > 0.35f -> "Hayrat / Og'iz ochiq"
                bs.avgSmile > 0.38f -> "Keng tabassum"
                bs.eyeBlinkLeft > 0.55f && bs.eyeBlinkRight < 0.30f -> "Ko'z qisish (Chap)"
                bs.eyeBlinkRight > 0.55f && bs.eyeBlinkLeft < 0.30f -> "Ko'z qisish (O'ng)"
                bs.eyeBlinkLeft > 0.55f && bs.eyeBlinkRight > 0.55f -> "Ko'z yumilgan"
                bs.browInnerUp > 0.45f -> "Qosh ko'tarilgan"
                else -> baseLabel
            }
        }
    }
}
