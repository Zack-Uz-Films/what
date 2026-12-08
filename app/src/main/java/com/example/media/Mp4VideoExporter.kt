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
import com.example.domain.model.ArEffectType
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.SpeedPreset
import com.example.domain.model.TrackingMode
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ExportedVideoResult(
    val uri: Uri,
    val fileName: String,
    val durationMs: Long,
    val frameCount: Int,
    val width: Int,
    val height: Int
)

class Mp4VideoExporter(private val context: Context) {

    suspend fun exportVideoMotionTransfer(
        targetBitmap: Bitmap,
        targetModel: PuppetTargetModel,
        drivingVideoUri: Uri,
        trackingMode: TrackingMode = TrackingMode.HOLISTIC,
        speedPreset: SpeedPreset = SpeedPreset.FAST,
        arEffect: ArEffectType = ArEffectType.NONE,
        includePipSource: Boolean = false,
        onProgress: (progress: Float, stageLabel: String, previewBitmap: Bitmap?) -> Unit
    ): ExportedVideoResult {
        val retriever = MediaMetadataRetriever()
        val videoEngine = HolisticVisionEngine(context.applicationContext, RunningMode.VIDEO)
        val warper = MotionPuppetWarper()

        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "MotionScan_$timeStamp.mp4"
        val tempFile = File(ensureTempVideoDir(), fileName)

        // Compute output resolution aligned to 16px, max 720p portrait/landscape matching target photo
        val aspect = targetBitmap.width.toFloat() / targetBitmap.height.coerceAtLeast(1).toFloat()
        val (rawW, rawH) = if (aspect >= 1f) {
            720 to (720f / aspect).roundToInt().coerceIn(368, 720)
        } else {
            (720f * aspect).roundToInt().coerceIn(368, 720) to 720
        }
        val outW = ((rawW + 8) / 16 * 16).coerceAtLeast(368)
        val outH = ((rawH + 8) / 16 * 16).coerceAtLeast(368)

        val fps = 20
        val maxDurationMs = 15_000L

        try {
            retriever.setDataSource(context, drivingVideoUri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(500L) ?: 3_000L
            val effectiveDurationMs = min(durationMs, maxDurationMs)
            val totalFrames = ((effectiveDurationMs / 1000f) * fps).roundToInt().coerceIn(10, 300)
            val frameStepUs = (effectiveDurationMs * 1000L) / totalFrames

            onProgress(0.03f, "Model ishga tushirilmoqda...", null)
            videoEngine.ensureInitialized(trackingMode, speedPreset)

            val session = Mp4EncodeSession(tempFile, outW, outH, fps)
            val previewBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val previewCanvas = Canvas(previewBmp)
            val bgPaint = Paint().apply { color = Color.parseColor("#090D16") }
            val pipBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4f
                color = Color.parseColor("#00E5FF")
            }

            var refDrivingFrame: HolisticFrameResult? = null
            var renderedFrames = 0

            try {
                for (i in 0 until totalFrames) {
                    currentCoroutineContext().ensureActive()
                    val timeUs = i * frameStepUs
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
                            preset = speedPreset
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
                            smoothingAlpha = 0.55f
                        )
                    } else {
                        MotionDriveSignal()
                    }

                    val drawFrameContent: (Canvas) -> Unit = { canvas ->
                        canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), bgPaint)
                        warper.renderWarpedPuppet(
                            canvas = canvas,
                            canvasWidth = outW.toFloat(),
                            canvasHeight = outH.toFloat(),
                            target = targetModel,
                            signal = signal,
                            cropToFill = true
                        )
                        if (arEffect != ArEffectType.NONE && drivingFrame != null) {
                            // Map AR effect onto target anchor region if desired, or driving frame
                            val mappedFrame = adaptResultToTarget(drivingFrame, targetModel)
                            ArEffectsRenderer.drawEffect(
                                canvas = canvas,
                                canvasWidth = outW.toFloat(),
                                canvasHeight = outH.toFloat(),
                                result = mappedFrame,
                                effect = arEffect,
                                fillCenter = true
                            )
                        }
                        if (includePipSource && extracted != null) {
                            val pipW = outW * 0.24f
                            val pipH = pipW * (extracted.height.toFloat() / extracted.width.coerceAtLeast(1).toFloat())
                            val pipRect = RectF(
                                outW - pipW - 20f,
                                20f,
                                outW - 20f,
                                20f + pipH
                            )
                            canvas.drawBitmap(extracted, null, pipRect, null)
                            canvas.drawRoundRect(pipRect, 12f, 12f, pipBorderPaint)
                        }
                    }

                    session.encodeFrame(drawFrameContent)
                    renderedFrames++

                    if (i % 3 == 0 || i == totalFrames - 1) {
                        drawFrameContent(previewCanvas)
                        val progress = (i + 1).toFloat() / totalFrames.toFloat()
                        onProgress(
                            progress,
                            "Kadrlar generatsiya qilinmoqda: ${i + 1}/$totalFrames",
                            previewBmp.copy(Bitmap.Config.ARGB_8888, false)
                        )
                    }

                    extracted?.recycle()
                }
                session.finish()
            } catch (ce: CancellationException) {
                runCatching { session.abort() }
                throw ce
            } finally {
                previewBmp.recycle()
            }

            val savedUri = publishToGalleryOrShare(tempFile, fileName)
            return ExportedVideoResult(
                uri = savedUri,
                fileName = fileName,
                durationMs = (renderedFrames * 1000L) / fps,
                frameCount = renderedFrames,
                width = outW,
                height = outH
            )
        } finally {
            runCatching { retriever.release() }
            videoEngine.close()
        }
    }

    fun startLiveRecording(width: Int = 544, height: Int = 720, fps: Int = 20): LiveRecordingHandle {
        val alignedW = ((width + 8) / 16 * 16).coerceIn(368, 720)
        val alignedH = ((height + 8) / 16 * 16).coerceIn(368, 960)
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "MotionScan_Live_$timeStamp.mp4"
        val tempFile = File(ensureTempVideoDir(), fileName)
        val session = Mp4EncodeSession(tempFile, alignedW, alignedH, fps)
        return LiveRecordingHandle(
            exporter = this,
            session = session,
            tempFile = tempFile,
            fileName = fileName,
            width = alignedW,
            height = alignedH,
            fps = fps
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

    private fun adaptResultToTarget(
        driving: HolisticFrameResult,
        target: PuppetTargetModel
    ): HolisticFrameResult {
        val face = driving.face ?: return driving
        if (face.landmarks.size < 468) return driving
        val dNose = face.landmarks[1]
        val dx = target.faceCenter.x - dNose.x
        val dy = target.faceCenter.y - dNose.y
        val shifted = face.landmarks.map { pt ->
            pt.copy(x = (pt.x + dx).coerceIn(0f, 1f), y = (pt.y + dy).coerceIn(0f, 1f))
        }
        return driving.copy(
            imageWidth = target.bitmap.width,
            imageHeight = target.bitmap.height,
            isMirrored = false,
            face = face.copy(landmarks = shifted)
        )
    }
}

class LiveRecordingHandle internal constructor(
    private val exporter: Mp4VideoExporter,
    private val session: Mp4EncodeSession,
    private val tempFile: File,
    val fileName: String,
    val width: Int,
    val height: Int,
    val fps: Int
) {
    private var framesWritten = 0

    @Synchronized
    fun writeFrame(drawBlock: (Canvas) -> Unit) {
        session.encodeFrame(drawBlock)
        framesWritten++
    }

    @Synchronized
    fun stopAndPublish(): ExportedVideoResult? {
        return try {
            if (framesWritten <= 1) {
                session.abort()
                null
            } else {
                session.finish()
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
    private val fps: Int
) {
    private val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, 3_600_000)
        setInteger(MediaFormat.KEY_FRAME_RATE, fps)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
    }

    private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
        configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    }
    private val inputSurface: Surface = codec.createInputSurface()
    private val muxer: MediaMuxer
    private var trackIndex: Int = -1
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

    fun finish() {
        drainEncoder(endOfStream = true)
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
                        trackIndex = muxer.addTrack(codec.outputFormat)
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
                            muxer.writeSampleData(trackIndex, encodedData, normalizedInfo)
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
