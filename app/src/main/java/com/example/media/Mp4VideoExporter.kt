package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import androidx.core.content.FileProvider
import com.example.domain.model.ActorReplaceMode
import com.example.domain.model.ArEffectType
import com.example.domain.model.CinemaCameraEffect
import com.example.domain.model.FilmLutFilter
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.ReelsTemplate
import com.example.domain.model.SpeedPreset
import com.example.domain.model.TrackingMode
import com.example.domain.model.VoiceFilterEffect
import com.example.domain.puppet.ActorRetargeter
import com.example.domain.puppet.MotionDriveSignal
import com.example.domain.puppet.MotionPuppetWarper
import com.example.domain.puppet.PuppetTargetModel
import com.example.ml.HolisticVisionEngine
import com.example.ui.components.ArEffectsRenderer
import com.google.mediapipe.tasks.vision.core.RunningMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

data class ExportedVideoResult(
    val uri: Uri,
    val fileName: String,
    val durationMs: Long,
    val frameCount: Int,
    val width: Int,
    val height: Int,
    val hasAudio: Boolean = false
)

class Mp4VideoExporter(private val context: Context) {

    fun readVideoDurationMs(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceIn(1_000L, 120_000L) ?: 6_000L
        } catch (_: Throwable) {
            6_000L
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun exportVideoMotionTransfer(
        targetBitmap: Bitmap,
        targetModel: PuppetTargetModel,
        drivingVideoUri: Uri,
        trackingMode: TrackingMode = TrackingMode.HOLISTIC,
        speedPreset: SpeedPreset = SpeedPreset.FAST,
        arEffect: ArEffectType = ArEffectType.NONE,
        template: ReelsTemplate = ReelsTemplate.STANDARD,
        replaceMode: ActorReplaceMode = ActorReplaceMode.AUTO,
        cameraFx: CinemaCameraEffect = CinemaCameraEffect.NONE,
        filmLut: FilmLutFilter = FilmLutFilter.NONE,
        voiceFx: VoiceFilterEffect = VoiceFilterEffect.NONE,
        motionBlurTrail: Boolean = false,
        export1080p: Boolean = false,
        trimStartMs: Long = 0L,
        trimEndMs: Long = 15_000L,
        preserveVideoBackground: Boolean = true,
        enableToneMatch: Boolean = true,
        includePipSource: Boolean = false,
        preserveAudio: Boolean = true,
        includeWatermark: Boolean = true,
        onProgress: (progress: Float, stageLabel: String, previewBitmap: Bitmap?) -> Unit
    ): ExportedVideoResult {
        val retriever = MediaMetadataRetriever()
        val videoEngine = HolisticVisionEngine(context.applicationContext, RunningMode.VIDEO)
        val warper = MotionPuppetWarper()
        val retargeter = ActorRetargeter()

        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "MotionScan_MAX_$timeStamp.mp4"
        val tempFile = File(ensureTempVideoDir(), fileName)

        // Output dimensions aligned to 16px (standard 544x960 or MAX 720x1280 for 9:16)
        val (outW, outH) = if (template.aspect916) {
            if (export1080p) 720 to 1280 else 544 to 960
        } else {
            val longSide = if (export1080p) 1088f else 720f
            val aspect = targetBitmap.width.toFloat() / targetBitmap.height.coerceAtLeast(1).toFloat()
            val (rawW, rawH) = if (aspect >= 1f) {
                longSide.roundToInt() to (longSide / aspect).roundToInt().coerceIn(368, 1088)
            } else {
                (longSide * aspect).roundToInt().coerceIn(368, 1088) to longSide.roundToInt()
            }
            ((rawW + 8) / 16 * 16).coerceAtLeast(368) to ((rawH + 8) / 16 * 16).coerceAtLeast(368)
        }

        val effectiveArEffect = if (arEffect == ArEffectType.NONE && template.defaultAr != null) {
            template.defaultAr
        } else {
            arEffect
        }

        val fps = 20
        val maxWindowMs = 15_000L

        var audioExtractor: MediaExtractor? = null
        var audioTrackSourceIndex = -1
        var sourceAudioFormat: MediaFormat? = null
        var pendingAudioFormatForMuxer: MediaFormat? = null

        if (preserveAudio) {
            runCatching {
                val extractor = MediaExtractor()
                extractor.setDataSource(context, drivingVideoUri, null)
                for (t in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(t)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                    if (mime.startsWith("audio/mp4a") || (voiceFx != VoiceFilterEffect.NONE && mime.startsWith("audio/"))) {
                        audioExtractor = extractor
                        audioTrackSourceIndex = t
                        sourceAudioFormat = fmt
                        pendingAudioFormatForMuxer = if (voiceFx != VoiceFilterEffect.NONE) {
                            AudioDspProcessor.createAacOutputFormat(fmt)
                        } else {
                            fmt
                        }
                        break
                    }
                }
                if (audioTrackSourceIndex < 0) {
                    extractor.release()
                }
            }
        }

        try {
            retriever.setDataSource(context, drivingVideoUri)
            val totalVideoMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(500L) ?: 4_000L

            val startMs = trimStartMs.coerceIn(0L, (totalVideoMs - 500L).coerceAtLeast(0L))
            val endMs = trimEndMs.coerceIn(startMs + 500L, totalVideoMs)
            val effectiveDurationMs = min(endMs - startMs, maxWindowMs).coerceAtLeast(500L)

            val totalFrames = ((effectiveDurationMs / 1000f) * fps).roundToInt().coerceIn(10, 300)
            val frameStepUs = (effectiveDurationMs * 1000L) / totalFrames
            val trimStartUs = startMs * 1000L

            onProgress(0.03f, "MAX dvigatel ishga tushmoqda...", null)

            // Build clean plate with exact OPTION_CLOSEST frames across trimmed clip when background is preserved
            var cleanPlate: Bitmap? = null
            if (preserveVideoBackground) {
                onProgress(0.05f, "1/2 Orqa fon tozalanmoqda...", null)
                videoEngine.ensureInitialized(trackingMode, speedPreset, enableSegmentation = true)
                val sampleCount = 14
                val samples = mutableListOf<CleanPlateBuilder.FrameMaskSample>()
                for (s in 0 until sampleCount) {
                    currentCoroutineContext().ensureActive()
                    val tUs = trimStartUs + (effectiveDurationMs * 1000L * s) / maxOf(1, sampleCount - 1)
                    val sampleBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(
                            tUs,
                            MediaMetadataRetriever.OPTION_CLOSEST,
                            speedPreset.analysisWidth,
                            speedPreset.analysisHeight
                        )
                    } else {
                        retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    }
                    if (sampleBmp != null) {
                        val analysisBmp = downscaleIfNeeded(sampleBmp, speedPreset.analysisWidth)
                        val segRes = videoEngine.analyzeVideoFrame(
                            bitmap = analysisBmp,
                            frameTimestampMs = (tUs / 1000L).coerceAtLeast(1L),
                            mode = TrackingMode.BODY_ONLY,
                            preset = speedPreset,
                            enableSegmentation = true
                        )
                        if (analysisBmp !== sampleBmp) analysisBmp.recycle()
                        samples.add(CleanPlateBuilder.FrameMaskSample(sampleBmp, segRes.foregroundCutout))
                    }
                    val p = 0.05f + ((s + 1).toFloat() / sampleCount.toFloat()) * 0.14f
                    onProgress(p, "1/2 Sahna foni tozalanmoqda: ${s + 1}/$sampleCount", null)
                }
                cleanPlate = CleanPlateBuilder.buildCleanPlate(
                    samples = samples,
                    targetWidth = (outW / 2).coerceAtLeast(180),
                    targetHeight = (outH / 2).coerceAtLeast(280)
                )
                samples.forEach {
                    it.frame.recycle()
                    it.personCutoutMask?.recycle()
                }
                videoEngine.resetMotion()
            }

            videoEngine.ensureInitialized(trackingMode, speedPreset, enableSegmentation = false)

            val bitRate = if (export1080p) 5_600_000 else 3_800_000
            val session = Mp4EncodeSession(tempFile, outW, outH, fps, bitRate, pendingAudioFormatForMuxer)

            val sceneBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val sceneCanvas = Canvas(sceneBmp)
            var prevSceneBmp: Bitmap? = if (motionBlurTrail) {
                Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            } else null
            var hasPrevScene = false

            val finalPreviewBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val finalPreviewCanvas = Canvas(finalPreviewBmp)

            val bgPaint = Paint().apply { color = Color.parseColor("#090D16") }
            val scenePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val pipBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4f
                color = Color.parseColor("#00E5FF")
            }
            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = 6f
                color = Color.parseColor("#00E5FF")
            }

            var refDrivingFrame: HolisticFrameResult? = null
            var renderedFrames = 0

            try {
                for (i in 0 until totalFrames) {
                    currentCoroutineContext().ensureActive()
                    val timeUs = trimStartUs + i * frameStepUs
                    val timeSec = i.toFloat() / fps.toFloat()

                    val extracted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST,
                            speedPreset.analysisWidth * 2,
                            speedPreset.analysisHeight * 2
                        )
                    } else {
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    }

                    val drivingFrame = if (extracted != null) {
                        val analysisBmp = downscaleIfNeeded(extracted, speedPreset.analysisWidth)
                        val res = videoEngine.analyzeVideoFrame(
                            bitmap = analysisBmp,
                            frameTimestampMs = (timeUs / 1000L).coerceAtLeast(1L),
                            mode = trackingMode,
                            preset = speedPreset,
                            enableSegmentation = false
                        )
                        if (analysisBmp !== extracted) analysisBmp.recycle()
                        res
                    } else null

                    if (refDrivingFrame == null && drivingFrame != null &&
                        (drivingFrame.face != null || drivingFrame.poseLandmarks.isNotEmpty())
                    ) {
                        refDrivingFrame = drivingFrame
                    }

                    val signal = if (drivingFrame != null) {
                        warper.extractDriveSignal(
                            drivingFrame = drivingFrame,
                            target = targetModel,
                            referenceFrame = refDrivingFrame,
                            smoothingAlpha = 0.72f
                        )
                    } else {
                        MotionDriveSignal()
                    }

                    val renderReplacedScene: (Canvas, Float, Float) -> Unit = { c, cw, ch ->
                        if (drivingFrame != null) {
                            val resolved = ActorRetargeter.resolveEffectiveMode(replaceMode, targetModel, drivingFrame)
                            when {
                                resolved == ActorReplaceMode.HEAD_FACE_SWAP -> {
                                    if (extracted != null) {
                                        drawCenterCroppedBitmap(c, extracted, cw, ch)
                                        // Erase original actor head/hair/ears cleanly behind swapped head
                                        CleanPlateBuilder.eraseOriginalHeadRegion(
                                            canvas = c,
                                            canvasWidth = cw,
                                            canvasHeight = ch,
                                            drivingFrame = drivingFrame,
                                            drivingBitmap = extracted,
                                            cleanPlate = cleanPlate,
                                            paint = scenePaint
                                        )
                                    } else {
                                        c.drawRect(0f, 0f, cw, ch, bgPaint)
                                    }
                                    retargeter.renderReplacedActor(
                                        canvas = c,
                                        canvasWidth = cw,
                                        canvasHeight = ch,
                                        target = targetModel,
                                        drivingFrame = drivingFrame,
                                        drivingBitmap = extracted,
                                        signal = signal,
                                        requestedMode = ActorReplaceMode.HEAD_FACE_SWAP,
                                        enableToneMatch = enableToneMatch
                                    )
                                }
                                preserveVideoBackground -> {
                                    CleanPlateBuilder.composeCleanSceneFrame(
                                        canvas = c,
                                        canvasWidth = cw,
                                        canvasHeight = ch,
                                        currentVideoFrame = extracted,
                                        cleanPlate = cleanPlate,
                                        paint = scenePaint
                                    )
                                    retargeter.renderReplacedActor(
                                        canvas = c,
                                        canvasWidth = cw,
                                        canvasHeight = ch,
                                        target = targetModel,
                                        drivingFrame = drivingFrame,
                                        drivingBitmap = extracted,
                                        signal = signal,
                                        requestedMode = ActorReplaceMode.FULL_PERSON,
                                        enableToneMatch = enableToneMatch
                                    )
                                }
                                else -> {
                                    c.drawRect(0f, 0f, cw, ch, bgPaint)
                                    retargeter.renderReplacedActor(
                                        canvas = c,
                                        canvasWidth = cw,
                                        canvasHeight = ch,
                                        target = targetModel,
                                        drivingFrame = drivingFrame,
                                        drivingBitmap = extracted,
                                        signal = signal,
                                        requestedMode = ActorReplaceMode.FULL_PERSON,
                                        enableToneMatch = enableToneMatch
                                    )
                                }
                            }
                            if (effectiveArEffect != ArEffectType.NONE) {
                                ArEffectsRenderer.drawEffect(
                                    canvas = c,
                                    canvasWidth = cw,
                                    canvasHeight = ch,
                                    result = drivingFrame,
                                    effect = effectiveArEffect,
                                    fillCenter = true
                                )
                            }
                        } else {
                            warper.renderWarpedPuppet(
                                canvas = c,
                                canvasWidth = cw,
                                canvasHeight = ch,
                                target = targetModel,
                                signal = signal,
                                cropToFill = true
                            )
                        }
                    }

                    // 1. Render base replaced scene into sceneBmp
                    sceneCanvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), bgPaint)
                    if (template.splitDuet) {
                        val halfH = outH * 0.5f
                        sceneCanvas.save()
                        sceneCanvas.clipRect(0f, 0f, outW.toFloat(), halfH)
                        renderReplacedScene(sceneCanvas, outW.toFloat(), halfH)
                        sceneCanvas.restore()

                        if (extracted != null) {
                            sceneCanvas.save()
                            sceneCanvas.translate(0f, halfH)
                            sceneCanvas.clipRect(0f, 0f, outW.toFloat(), halfH)
                            drawCenterCroppedBitmap(sceneCanvas, extracted, outW.toFloat(), halfH)
                            sceneCanvas.restore()
                        }
                        sceneCanvas.drawLine(0f, halfH, outW.toFloat(), halfH, dividerPaint)
                    } else {
                        renderReplacedScene(sceneCanvas, outW.toFloat(), outH.toFloat())
                    }

                    // 2. Apply MAX Cinema Post-FX + LUT + Motion Blur + Before/After Wipe + Chrome/Watermark
                    val drawFinalFrame: (Canvas) -> Unit = { dstCanvas ->
                        dstCanvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), bgPaint)
                        CinemaPostFx.composeFinalPostFrame(
                            dstCanvas = dstCanvas,
                            width = outW.toFloat(),
                            height = outH.toFloat(),
                            replacedSceneBitmap = sceneBmp,
                            previousSceneBitmap = if (hasPrevScene) prevSceneBmp else null,
                            originalVideoBitmap = extracted,
                            cameraFx = cameraFx,
                            filmLut = filmLut,
                            motionBlurTrail = motionBlurTrail,
                            beforeAfterWipe = template.beforeAfterWipe,
                            timeSec = timeSec
                        )

                        if (!template.splitDuet && !template.beforeAfterWipe && includePipSource && extracted != null) {
                            val pipW = outW * 0.24f
                            val pipH = pipW * (extracted.height.toFloat() / extracted.width.coerceAtLeast(1).toFloat())
                            val pipRect = RectF(outW - pipW - 18f, 18f, outW - 18f, 18f + pipH)
                            dstCanvas.drawBitmap(extracted, null, pipRect, null)
                            dstCanvas.drawRoundRect(pipRect, 12f, 12f, pipBorderPaint)
                        }

                        if (template == ReelsTemplate.VIRAL_CHALLENGE) {
                            drawReelsTemplateChrome(dstCanvas, outW.toFloat(), outH.toFloat())
                        }
                        if (includeWatermark) {
                            drawWatermark(dstCanvas, outW.toFloat(), outH.toFloat())
                        }
                    }

                    session.encodeFrame(drawFinalFrame)
                    renderedFrames++

                    if (motionBlurTrail && prevSceneBmp != null) {
                        Canvas(prevSceneBmp).drawBitmap(sceneBmp, 0f, 0f, null)
                        hasPrevScene = true
                    }

                    if (i % 3 == 0 || i == totalFrames - 1) {
                        drawFinalFrame(finalPreviewCanvas)
                        val basePct = if (preserveVideoBackground) 0.19f else 0.04f
                        val spanPct = 0.94f - basePct
                        val progress = basePct + ((i + 1).toFloat() / totalFrames.toFloat()) * spanPct
                        val stageTitle = "2/2 MAX Studiya eksport: ${i + 1}/$totalFrames"
                        onProgress(
                            progress,
                            stageTitle,
                            finalPreviewBmp.copy(Bitmap.Config.ARGB_8888, false)
                        )
                    }

                    extracted?.recycle()
                }

                // Flush video stream and attach original or DSP-processed trimmed audio track
                session.flushVideoEnd()
                var muxedAudio = false
                val ext = audioExtractor
                val srcAudioFmt = sourceAudioFormat
                if (ext != null && audioTrackSourceIndex >= 0 && srcAudioFmt != null) {
                    onProgress(0.97f, "Ovoz trekini qayta ishlash...", null)
                    val trimDurUs = (renderedFrames * 1_000_000L) / fps
                    muxedAudio = if (voiceFx != VoiceFilterEffect.NONE) {
                        val processed = session.writeDspAudioTrack(
                            extractor = ext,
                            sourceTrackIndex = audioTrackSourceIndex,
                            sourceFormat = srcAudioFmt,
                            trimStartUs = trimStartUs,
                            trimDurationUs = trimDurUs,
                            voiceFx = voiceFx
                        )
                        if (processed) true else {
                            session.copyAudioTrack(ext, audioTrackSourceIndex, trimStartUs, trimDurUs)
                        }
                    } else {
                        session.copyAudioTrack(ext, audioTrackSourceIndex, trimStartUs, trimDurUs)
                    }
                }
                session.closeSession()

                val savedUri = publishToGalleryOrShare(tempFile, fileName)
                onProgress(1f, "Tayyor!", null)
                return ExportedVideoResult(
                    uri = savedUri,
                    fileName = fileName,
                    durationMs = (renderedFrames * 1000L) / fps,
                    frameCount = renderedFrames,
                    width = outW,
                    height = outH,
                    hasAudio = muxedAudio
                )
            } catch (ce: CancellationException) {
                runCatching { session.abort() }
                throw ce
            } finally {
                sceneBmp.recycle()
                prevSceneBmp?.recycle()
                finalPreviewBmp.recycle()
                cleanPlate?.recycle()
            }
        } finally {
            retargeter.release()
            runCatching { audioExtractor?.release() }
            runCatching { retriever.release() }
            videoEngine.close()
        }
    }

    fun startLiveRecording(
        width: Int = 544,
        height: Int = 960,
        fps: Int = 20,
        includeWatermark: Boolean = true
    ): LiveRecordingHandle {
        val alignedW = ((width + 8) / 16 * 16).coerceIn(368, 720)
        val alignedH = ((height + 8) / 16 * 16).coerceIn(368, 960)
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "MotionScan_Live_$timeStamp.mp4"
        val tempFile = File(ensureTempVideoDir(), fileName)
        val session = Mp4EncodeSession(tempFile, alignedW, alignedH, fps, bitRate = 3_600_000, pendingAudioFormat = null)
        return LiveRecordingHandle(
            exporter = this,
            session = session,
            tempFile = tempFile,
            fileName = fileName,
            width = alignedW,
            height = alignedH,
            fps = fps,
            includeWatermark = includeWatermark
        )
    }

    internal fun publishToGalleryOrShare(tempFile: File, fileName: String): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/MotionScan")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    tempFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                runCatching { tempFile.delete() }
                return uri
            }
        }
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            tempFile
        )
    }

    private fun ensureTempVideoDir(): File {
        val dir = File(context.cacheDir, "videos")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun downscaleIfNeeded(src: Bitmap, targetWidth: Int): Bitmap {
        if (src.width <= targetWidth) return src
        val ratio = targetWidth.toFloat() / src.width.toFloat()
        val h = (src.height * ratio).roundToInt().coerceAtLeast(64)
        return Bitmap.createScaledBitmap(src, targetWidth, h, true)
    }

    private fun drawCenterCroppedBitmap(canvas: Canvas, bmp: Bitmap, dstW: Float, dstH: Float) {
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        val scale = kotlin.math.max(dstW / bw, dstH / bh)
        val drawW = bw * scale
        val drawH = bh * scale
        val left = (dstW - drawW) * 0.5f
        val top = (dstH - drawH) * 0.5f
        canvas.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), null)
    }

    companion object {
        private val wmBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(165, 9, 13, 22)
            style = Paint.Style.FILL
        }
        private val wmBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 0, 229, 255)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        private val wmTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 22f
            isFakeBoldText = true
        }
        private val reelsFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 245, 158, 11)
            style = Paint.Style.STROKE
            strokeWidth = 8f
        }

        fun drawWatermark(canvas: Canvas, w: Float, h: Float) {
            val label = "MotionScan • MAX"
            val textW = wmTextPaint.measureText(label)
            val padX = 16f
            val boxW = textW + padX * 2f
            val boxH = 38f
            val left = w - boxW - 18f
            val top = h - boxH - 18f
            val rect = RectF(left, top, left + boxW, top + boxH)
            canvas.drawRoundRect(rect, 19f, 19f, wmBgPaint)
            canvas.drawRoundRect(rect, 19f, 19f, wmBorderPaint)
            canvas.drawText(label, left + padX, top + 26f, wmTextPaint)
        }

        fun drawReelsTemplateChrome(canvas: Canvas, w: Float, h: Float) {
            canvas.drawRoundRect(RectF(8f, 8f, w - 8f, h - 8f), 28f, 28f, reelsFramePaint)
        }
    }
}

class LiveRecordingHandle internal constructor(
    private val exporter: Mp4VideoExporter,
    private val session: Mp4EncodeSession,
    private val tempFile: File,
    val fileName: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    private val includeWatermark: Boolean
) {
    private var framesWritten = 0

    @Synchronized
    fun writeFrame(drawBlock: (Canvas) -> Unit) {
        session.encodeFrame { canvas ->
            drawBlock(canvas)
            if (includeWatermark) {
                Mp4VideoExporter.drawWatermark(canvas, width.toFloat(), height.toFloat())
            }
        }
        framesWritten++
    }

    @Synchronized
    fun stopAndPublish(): ExportedVideoResult? {
        return try {
            if (framesWritten <= 1) {
                session.abort()
                null
            } else {
                session.flushVideoEnd()
                session.closeSession()
                val uri = exporter.publishToGalleryOrShare(tempFile, fileName)
                ExportedVideoResult(
                    uri = uri,
                    fileName = fileName,
                    durationMs = (framesWritten * 1000L) / fps,
                    frameCount = framesWritten,
                    width = width,
                    height = height
                )
            }
        } catch (e: Exception) {
            Log.e("LiveRecordingHandle", "Failed to finalize live MP4", e)
            runCatching { session.abort() }
            null
        }
    }
}

internal class Mp4EncodeSession(
    private val outputFile: File,
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    bitRate: Int = 3_600_000,
    private val pendingAudioFormat: MediaFormat? = null
) {
    private val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
        setInteger(MediaFormat.KEY_FRAME_RATE, fps)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
    }

    private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
        configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    }
    private val inputSurface: Surface = codec.createInputSurface()
    private val muxer: MediaMuxer
    private var videoTrackIndex: Int = -1
    private var audioTrackIndex: Int = -1
    private var muxerStarted: Boolean = false
    private var sampleIndex: Long = 0L
    private val frameDurationUs: Long = 1_000_000L / fps.coerceAtLeast(1)
    private val bufferInfo = MediaCodec.BufferInfo()

    init {
        codec.start()
        muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    fun encodeFrame(drawBlock: (Canvas) -> Unit) {
        val canvas = inputSurface.lockHardwareCanvas()
        try {
            drawBlock(canvas)
        } finally {
            inputSurface.unlockCanvasAndPost(canvas)
        }
        drainEncoder(endOfStream = false)
    }

    fun flushVideoEnd() {
        drainEncoder(endOfStream = true)
    }

    fun writeDspAudioTrack(
        extractor: MediaExtractor,
        sourceTrackIndex: Int,
        sourceFormat: MediaFormat,
        trimStartUs: Long,
        trimDurationUs: Long,
        voiceFx: VoiceFilterEffect
    ): Boolean {
        if (audioTrackIndex < 0 || !muxerStarted) return false
        return AudioDspProcessor.transcodeAudioWithFx(
            extractor = extractor,
            sourceTrackIndex = sourceTrackIndex,
            sourceFormat = sourceFormat,
            muxer = muxer,
            muxerAudioTrackIndex = audioTrackIndex,
            trimStartUs = trimStartUs,
            trimDurationUs = trimDurationUs,
            voiceFx = voiceFx
        )
    }

    fun copyAudioTrack(
        extractor: MediaExtractor,
        sourceTrackIndex: Int,
        trimStartUs: Long,
        maxDurationUs: Long
    ): Boolean {
        if (audioTrackIndex < 0 || !muxerStarted) return false
        return runCatching {
            extractor.selectTrack(sourceTrackIndex)
            extractor.seekTo(trimStartUs.coerceAtLeast(0L), MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val bufSize = pendingAudioFormat?.let {
                if (it.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    it.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(64 * 1024)
                } else 256 * 1024
            } ?: (256 * 1024)
            val byteBuf = ByteBuffer.allocateDirect(bufSize)
            val audioInfo = MediaCodec.BufferInfo()
            var lastPts = -1L

            while (true) {
                val sampleSize = extractor.readSampleData(byteBuf, 0)
                if (sampleSize < 0) break
                val rawPtsUs = extractor.sampleTime
                if (rawPtsUs < 0) break
                val shiftedPts = rawPtsUs - trimStartUs
                if (shiftedPts < 0) {
                    extractor.advance()
                    continue
                }
                if (shiftedPts > maxDurationUs) break
                val monotonicPts = if (shiftedPts <= lastPts) lastPts + 1L else shiftedPts
                lastPts = monotonicPts

                audioInfo.set(0, sampleSize, monotonicPts, extractor.sampleFlags)
                byteBuf.position(0)
                byteBuf.limit(sampleSize)
                muxer.writeSampleData(audioTrackIndex, byteBuf, audioInfo)
                extractor.advance()
            }
            true
        }.getOrDefault(false)
    }

    fun closeSession() {
        cleanup()
    }

    fun abort() {
        cleanup()
        runCatching { outputFile.delete() }
    }

    private fun cleanup() {
        runCatching { inputSurface.release() }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        if (muxerStarted) {
            runCatching { muxer.stop() }
        }
        runCatching { muxer.release() }
    }

    private fun drainEncoder(endOfStream: Boolean) {
        if (endOfStream) {
            codec.signalEndOfInputStream()
        }
        val timeoutUs = 10_000L
        var eosSpin = 0
        while (true) {
            val status = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                status == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++eosSpin > 250) break
                }
                status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        videoTrackIndex = muxer.addTrack(codec.outputFormat)
                        pendingAudioFormat?.let { audioFmt ->
                            audioTrackIndex = runCatching {
                                muxer.addTrack(audioFmt)
                            }.getOrDefault(-1)
                        }
                        muxer.start()
                        muxerStarted = true
                    }
                }
                status >= 0 -> {
                    val encodedData = codec.getOutputBuffer(status)
                    if (encodedData != null) {
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size > 0 && muxerStarted) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            val normalizedInfo = MediaCodec.BufferInfo().apply {
                                set(
                                    bufferInfo.offset,
                                    bufferInfo.size,
                                    sampleIndex * frameDurationUs,
                                    bufferInfo.flags
                                )
                            }
                            muxer.writeSampleData(videoTrackIndex, encodedData, normalizedInfo)
                            sampleIndex++
                        }
                    }
                    codec.releaseOutputBuffer(status, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }
}
