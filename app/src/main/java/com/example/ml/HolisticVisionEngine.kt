package com.example.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import com.example.domain.analyzer.BiomechanicsAnalyzer
import com.example.domain.analyzer.HolisticStabilizer
import com.example.domain.model.FaceAnalysisResult
import com.example.domain.model.FaceBlendshapes
import com.example.domain.model.HandDetection
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.Point3D
import com.example.domain.model.SpeedPreset
import com.example.domain.model.TrackingMode
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.framework.image.MPImage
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
import kotlin.math.roundToInt

class HolisticVisionEngine(
    private val context: Context,
    private val runningMode: RunningMode = RunningMode.VIDEO
) {
    private val analyzer = BiomechanicsAnalyzer()
    private val stabilizer = HolisticStabilizer()

    private val poseExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val handExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val faceExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private var rgbaScratchBitmap: Bitmap? = null
    private var scaledScratchBitmap: Bitmap? = null
    private val scratchCanvas = Canvas()
    private val scratchMatrix = Matrix()
    private val scratchPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var rowCopyScratch: ByteArray? = null

    @Volatile
    private var poseLandmarker: PoseLandmarker? = null

    @Volatile
    private var handLandmarker: HandLandmarker? = null

    @Volatile
    private var faceLandmarker: FaceLandmarker? = null

    @Volatile
    private var activePreset: SpeedPreset? = null

    @Volatile
    private var activeSegmentation: Boolean = false

    @Volatile
    private var poseUsingGpu: Boolean = false

    @Volatile
    private var handUsingGpu: Boolean = false

    @Volatile
    private var faceUsingGpu: Boolean = false

    private var lastFrameTimestampMs: Long = 0L

    @Synchronized
    fun ensureInitialized(
        mode: TrackingMode,
        preset: SpeedPreset = SpeedPreset.FAST,
        enableSegmentation: Boolean = false
    ) {
        val presetChanged = activePreset != null && activePreset != preset
        if (presetChanged) {
            closeLandmarkersOnly()
        } else if (activeSegmentation != enableSegmentation && poseLandmarker != null) {
            runCatching { poseExecutor.submit { runCatching { poseLandmarker?.close() } }.get() }
            poseLandmarker = null
            poseUsingGpu = false
        }
        activePreset = preset
        activeSegmentation = enableSegmentation

        val needPose = mode.enablePose || enableSegmentation
        if (needPose && poseLandmarker == null) {
            // In FAST mode without segmentation, run lightweight Pose on CPU XNNPACK in parallel with GPU Face+Hand to eliminate 3-way GPU queue contention
            val posePreferGpu = preset.preferGpu && (preset != SpeedPreset.FAST || enableSegmentation)
            val future = poseExecutor.submit(Callable {
                createPoseLandmarker(preset, enableSegmentation, posePreferGpu)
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
        preset: SpeedPreset = SpeedPreset.FAST,
        enableSegmentation: Boolean = false
    ): HolisticFrameResult {
        val inputBitmap = extractUprightScaledBitmap(imageProxy, preset)

        val nowMs = SystemClock.uptimeMillis().let {
            if (it <= lastFrameTimestampMs) lastFrameTimestampMs + 1 else it
        }
        lastFrameTimestampMs = nowMs

        return runInference(
            bitmap = inputBitmap,
            timestampMs = nowMs,
            mode = mode,
            preset = preset,
            isMirrored = isFrontCamera,
            isStaticImage = false,
            enableSegmentation = enableSegmentation
        )
    }

    private fun extractUprightScaledBitmap(
        imageProxy: ImageProxy,
        preset: SpeedPreset
    ): Bitmap {
        val srcW = imageProxy.width
        val srcH = imageProxy.height
        val rotation = imageProxy.imageInfo.rotationDegrees

        var recycledTempSource: Bitmap? = null
        val srcBmp: Bitmap = if (imageProxy.format == PixelFormat.RGBA_8888 && imageProxy.planes.isNotEmpty()) {
            val scratch = rgbaScratchBitmap?.takeIf { !it.isRecycled && it.width == srcW && it.height == srcH }
                ?: Bitmap.createBitmap(srcW, srcH, Bitmap.Config.ARGB_8888).also {
                    rgbaScratchBitmap?.recycle()
                    rgbaScratchBitmap = it
                }
            val plane = imageProxy.planes[0]
            val buf = plane.buffer
            buf.rewind()
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val tightBytesPerRow = srcW * pixelStride
            if (rowStride == tightBytesPerRow) {
                scratch.copyPixelsFromBuffer(buf)
            } else {
                val needed = tightBytesPerRow * srcH
                val packed = rowCopyScratch?.takeIf { it.size >= needed }
                    ?: ByteArray(needed).also { rowCopyScratch = it }
                for (row in 0 until srcH) {
                    buf.position(row * rowStride)
                    buf.get(packed, row * tightBytesPerRow, tightBytesPerRow)
                }
                scratch.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(packed, 0, needed))
            }
            scratch
        } else {
            imageProxy.toBitmap().also { recycledTempSource = it }
        }

        val uprightW = if (rotation == 90 || rotation == 270) srcH else srcW
        val uprightH = if (rotation == 90 || rotation == 270) srcW else srcH
        val targetMax = maxOf(preset.analysisWidth, preset.analysisHeight)
        val scale = (targetMax.toFloat() / maxOf(uprightW, uprightH).coerceAtLeast(1).toFloat()).coerceAtMost(1f)
        val dstW = (uprightW * scale).roundToInt().coerceAtLeast(64)
        val dstH = (uprightH * scale).roundToInt().coerceAtLeast(64)

        val dstBmp = scaledScratchBitmap?.takeIf { !it.isRecycled && it.width == dstW && it.height == dstH }
            ?: Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888).also {
                scaledScratchBitmap?.recycle()
                scaledScratchBitmap = it
            }

        scratchMatrix.reset()
        scratchMatrix.postTranslate(-srcW * 0.5f, -srcH * 0.5f)
        if (rotation != 0) {
            scratchMatrix.postRotate(rotation.toFloat())
        }
        if (scale < 0.999f) {
            scratchMatrix.postScale(scale, scale)
        }
        scratchMatrix.postTranslate(dstW * 0.5f, dstH * 0.5f)

        scratchCanvas.setBitmap(dstBmp)
        scratchCanvas.drawBitmap(srcBmp, scratchMatrix, scratchPaint)
        scratchCanvas.setBitmap(null)
        recycledTempSource?.recycle()
        return dstBmp
    }

    fun analyzeVideoFrame(
        bitmap: Bitmap,
        frameTimestampMs: Long,
        mode: TrackingMode = TrackingMode.HOLISTIC,
        preset: SpeedPreset = SpeedPreset.ACCURATE,
        enableSegmentation: Boolean = false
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
            isStaticImage = false,
            enableSegmentation = enableSegmentation
        )
    }

    fun analyzeStaticBitmap(
        bitmap: Bitmap,
        mode: TrackingMode,
        preset: SpeedPreset = SpeedPreset.ACCURATE,
        enableSegmentation: Boolean = false,
        erodeForegroundEdges: Boolean = false
    ): HolisticFrameResult {
        return runInference(
            bitmap = bitmap,
            timestampMs = SystemClock.uptimeMillis(),
            mode = mode,
            preset = preset,
            isMirrored = false,
            isStaticImage = true,
            enableSegmentation = enableSegmentation,
            erodeForegroundEdges = erodeForegroundEdges
        )
    }

    private fun runInference(
        bitmap: Bitmap,
        timestampMs: Long,
        mode: TrackingMode,
        preset: SpeedPreset,
        isMirrored: Boolean,
        isStaticImage: Boolean,
        enableSegmentation: Boolean,
        erodeForegroundEdges: Boolean = false
    ): HolisticFrameResult {
        ensureInitialized(mode, preset, enableSegmentation)
        val startMs = SystemClock.elapsedRealtime()
        val mpImage = BitmapImageBuilder(bitmap).build()

        val needPose = mode.enablePose || enableSegmentation
        val poseFuture: Future<PoseLandmarkerResult?>? = if (needPose) {
            poseExecutor.submit(Callable {
                val detector = poseLandmarker ?: return@Callable null
                try {
                    if (runningMode == RunningMode.VIDEO) detector.detectForVideo(mpImage, timestampMs)
                    else detector.detect(mpImage)
                } catch (t: Throwable) {
                    Log.w(TAG, "Pose inference error, falling back to CPU if needed", t)
                    if (poseUsingGpu) {
                        runCatching { detector.close() }
                        val fallback = try {
                            buildPoseLandmarker(preset.poseModelAsset, Delegate.CPU, enableSegmentation) to false
                        } catch (_: Throwable) {
                            null to false
                        }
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
        var foregroundCutout: Bitmap? = null

        if (poseResult != null) {
            if (mode.enablePose && poseResult.landmarks().isNotEmpty()) {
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
            if (enableSegmentation) {
                val maskImg = poseResult.segmentationMasks().orElse(null)?.firstOrNull()
                if (maskImg != null) {
                    foregroundCutout = buildForegroundCutout(bitmap, maskImg, isMirrored, erodeForegroundEdges)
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

        val rawResult = HolisticFrameResult(
            timestampMs = timestampMs,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            isMirrored = isMirrored,
            poseLandmarks = posePoints,
            poseWorldLandmarks = poseWorldPoints,
            hands = handDetections,
            face = faceResultAnalysis,
            bodyPosture = bodyPosture,
            foregroundCutout = foregroundCutout,
            inferenceTimeMs = inferenceTimeMs,
            totalLandmarksCount = totalLandmarks,
            activeDelegateLabel = delegateLabel
        )
        return if (isStaticImage) rawResult else stabilizer.stabilize(rawResult)
    }

    private fun buildForegroundCutout(
        source: Bitmap,
        maskImg: MPImage,
        isMirrored: Boolean,
        erodeEdges: Boolean
    ): Bitmap? {
        return runCatching {
            val mw = maskImg.width
            val mh = maskImg.height
            if (mw <= 0 || mh <= 0) return null
            val scaledSrc = if (source.width == mw && source.height == mh) {
                source
            } else {
                Bitmap.createScaledBitmap(source, mw, mh, false)
            }
            val srcPixels = IntArray(mw * mh)
            scaledSrc.getPixels(srcPixels, 0, mw, 0, 0, mw, mh)
            if (scaledSrc !== source) scaledSrc.recycle()

            val floatBuf = ByteBufferExtractor.extract(maskImg).asFloatBuffer()
            floatBuf.rewind()
            val alphaGrid = FloatArray(mw * mh)
            val lowThreshold = if (erodeEdges) 0.48f else 0.30f
            val span = if (erodeEdges) 0.24f else 0.32f
            for (i in 0 until mw * mh) {
                val conf = floatBuf.get(i)
                alphaGrid[i] = ((conf - lowThreshold) / span).coerceIn(0f, 1f)
            }

            // Erode boundary and defringe outer pixels against corner background colors when cutting static actor photo
            val finalAlpha = if (erodeEdges && mw > 4 && mh > 4) {
                val eroded = FloatArray(mw * mh)
                for (y in 0 until mh) {
                    val row = y * mw
                    val yUp = (y - 1).coerceAtLeast(0) * mw
                    val yDn = (y + 1).coerceAtMost(mh - 1) * mw
                    for (x in 0 until mw) {
                        val xL = (x - 1).coerceAtLeast(0)
                        val xR = (x + 1).coerceAtMost(mw - 1)
                        val minNeighbor = minOf(
                            alphaGrid[row + x],
                            alphaGrid[yUp + x],
                            alphaGrid[yDn + x],
                            alphaGrid[row + xL],
                            alphaGrid[row + xR]
                        )
                        eroded[row + x] = minNeighbor * 0.78f + alphaGrid[row + x] * 0.22f
                    }
                }
                eroded
            } else {
                alphaGrid
            }

            // Collect likely background samples from outer border pixels with low mask confidence
            val bgSamples = if (erodeEdges && mw > 8 && mh > 8) {
                val collected = ArrayList<Int>(48)
                val stepX = (mw / 10).coerceAtLeast(1)
                val stepY = (mh / 10).coerceAtLeast(1)
                for (x in 0 until mw step stepX) {
                    if (finalAlpha[x] < 0.2f) collected.add(srcPixels[x])
                    val botIdx = (mh - 1) * mw + x
                    if (finalAlpha[botIdx] < 0.2f) collected.add(srcPixels[botIdx])
                }
                for (y in 0 until mh step stepY) {
                    val leftIdx = y * mw
                    if (finalAlpha[leftIdx] < 0.2f) collected.add(srcPixels[leftIdx])
                    val rightIdx = y * mw + (mw - 1)
                    if (finalAlpha[rightIdx] < 0.2f) collected.add(srcPixels[rightIdx])
                }
                collected.toIntArray()
            } else {
                IntArray(0)
            }

            val outPixels = IntArray(mw * mh)
            for (y in 0 until mh) {
                val rowOffset = y * mw
                for (x in 0 until mw) {
                    var alphaNorm = finalAlpha[rowOffset + x]
                    val px = srcPixels[rowOffset + x]
                    if (erodeEdges && alphaNorm in 0.03f..0.92f && bgSamples.isNotEmpty()) {
                        val r = (px ushr 16) and 0xFF
                        val g = (px ushr 8) and 0xFF
                        val b = px and 0xFF
                        var minDistSq = Int.MAX_VALUE
                        for (bg in bgSamples) {
                            val dr = r - ((bg ushr 16) and 0xFF)
                            val dg = g - ((bg ushr 8) and 0xFF)
                            val db = b - (bg and 0xFF)
                            val dSq = dr * dr + dg * dg + db * db
                            if (dSq < minDistSq) minDistSq = dSq
                        }
                        if (minDistSq < 2600) {
                            alphaNorm *= (minDistSq / 2600f).coerceIn(0f, 1f)
                        }
                    }
                    val dstX = if (isMirrored) (mw - 1 - x) else x
                    val dstIdx = rowOffset + dstX
                    if (alphaNorm <= 0.04f) {
                        outPixels[dstIdx] = 0
                    } else {
                        val rgb = px and 0x00FFFFFF
                        val a = (alphaNorm * 255f).roundToInt().coerceIn(0, 255)
                        outPixels[dstIdx] = (a shl 24) or rgb
                    }
                }
            }
            Bitmap.createBitmap(outPixels, mw, mh, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }

    fun resetMotion() {
        analyzer.resetMotionTracking()
        stabilizer.reset()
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
        activeSegmentation = false
    }

    @Synchronized
    fun close() {
        closeLandmarkersOnly()
        rgbaScratchBitmap?.recycle()
        rgbaScratchBitmap = null
        scaledScratchBitmap?.recycle()
        scaledScratchBitmap = null
        rowCopyScratch = null
        poseExecutor.shutdownNow()
        handExecutor.shutdownNow()
        faceExecutor.shutdownNow()
    }

    private fun createPoseLandmarker(
        preset: SpeedPreset,
        enableSegmentation: Boolean,
        preferGpu: Boolean = preset.preferGpu
    ): Pair<PoseLandmarker?, Boolean> {
        if (preferGpu) {
            try {
                return buildPoseLandmarker(preset.poseModelAsset, Delegate.GPU, enableSegmentation) to true
            } catch (t: Throwable) {
                Log.w(TAG, "GPU PoseLandmarker unavailable, using CPU fallback", t)
            }
        }
        return try {
            buildPoseLandmarker(preset.poseModelAsset, Delegate.CPU, enableSegmentation) to false
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to init PoseLandmarker", t)
            null to false
        }
    }

    private fun buildPoseLandmarker(
        modelAsset: String,
        delegate: Delegate,
        enableSegmentation: Boolean
    ): PoseLandmarker {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath(modelAsset)
            .setDelegate(delegate)
            .build()
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(runningMode)
            .setNumPoses(1)
            .setOutputSegmentationMasks(enableSegmentation)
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
