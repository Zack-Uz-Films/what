package com.example.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import com.example.domain.model.CinemaCameraEffect
import com.example.domain.model.FilmLutFilter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

object CinemaPostFx {

    fun computeCameraMatrix(
        effect: CinemaCameraEffect,
        timeSec: Float,
        width: Float,
        height: Float,
        outMatrix: Matrix = Matrix()
    ): Matrix {
        outMatrix.reset()
        if (width <= 0f || height <= 0f || effect == CinemaCameraEffect.NONE) {
            return outMatrix
        }

        val cx = width * 0.5f
        val cy = height * 0.42f

        when (effect) {
            CinemaCameraEffect.NONE -> Unit
            CinemaCameraEffect.HANDHELD -> {
                val baseZoom = 1.055f
                val dx = (sin(timeSec * 2.9f) * 0.011f + cos(timeSec * 5.7f) * 0.005f) * width
                val dy = (cos(timeSec * 2.3f) * 0.010f + sin(timeSec * 6.1f) * 0.004f) * height
                val rot = (sin(timeSec * 1.9f) * 0.9f + cos(timeSec * 4.1f) * 0.4f)
                outMatrix.postTranslate(-cx, -cy)
                outMatrix.postRotate(rot)
                outMatrix.postScale(baseZoom, baseZoom)
                outMatrix.postTranslate(cx + dx, cy + dy)
            }
            CinemaCameraEffect.CRASH_ZOOM -> {
                val cycle = (timeSec % 2.4f) / 2.4f
                val punch = if (cycle < 0.28f) {
                    val u = cycle / 0.28f
                    1f + 0.24f * sin(u * PI.toFloat() * 0.5f)
                } else {
                    val decay = ((cycle - 0.28f) / 0.72f).coerceIn(0f, 1f)
                    1.24f - 0.20f * decay
                }
                val microShakeX = if (cycle < 0.35f) sin(timeSec * 38f) * width * 0.006f else 0f
                outMatrix.postTranslate(-cx, -cy)
                outMatrix.postScale(punch, punch)
                outMatrix.postTranslate(cx + microShakeX, cy)
            }
            CinemaCameraEffect.ORBIT_SWAY -> {
                val zoom = 1.075f
                val dx = sin(timeSec * 1.35f) * width * 0.028f
                val dy = cos(timeSec * 1.35f) * height * 0.010f
                val roll = sin(timeSec * 1.35f) * 1.8f
                outMatrix.postTranslate(-cx, -cy)
                outMatrix.postRotate(roll)
                outMatrix.postScale(zoom, zoom)
                outMatrix.postTranslate(cx + dx, cy + dy)
            }
        }
        return outMatrix
    }

    fun buildLutMatrixArray(lut: FilmLutFilter): FloatArray {
        return when (lut) {
            FilmLutFilter.NONE -> floatArrayOf(
                1f, 0f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f, 0f,
                0f, 0f, 1f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
            FilmLutFilter.TEAL_ORANGE -> floatArrayOf(
                1.14f, 0.06f, -0.05f, 0f, 8f,
                0.02f, 1.02f, 0.03f, 0f, 2f,
                -0.10f, 0.05f, 1.15f, 0f, 10f,
                0f, 0f, 0f, 1f, 0f
            )
            FilmLutFilter.CYBERPUNK -> floatArrayOf(
                1.20f, -0.04f, 0.14f, 0f, -4f,
                -0.06f, 1.06f, 0.10f, 0f, 0f,
                0.10f, 0.08f, 1.28f, 0f, 12f,
                0f, 0f, 0f, 1f, 0f
            )
            FilmLutFilter.RETRO_VHS -> floatArrayOf(
                1.10f, 0.08f, 0.02f, 0f, 14f,
                0.04f, 1.00f, 0.05f, 0f, 10f,
                -0.04f, 0.06f, 0.90f, 0f, 18f,
                0f, 0f, 0f, 1f, 0f
            )
            FilmLutFilter.NOIR -> floatArrayOf(
                0.39f, 0.77f, 0.14f, 0f, -26f,
                0.39f, 0.77f, 0.14f, 0f, -26f,
                0.39f, 0.77f, 0.14f, 0f, -26f,
                0f, 0f, 0f, 1f, 0f
            )
        }
    }

    fun buildLutColorFilter(lut: FilmLutFilter): ColorMatrixColorFilter? {
        if (lut == FilmLutFilter.NONE) return null
        return ColorMatrixColorFilter(ColorMatrix(buildLutMatrixArray(lut)))
    }

    fun drawVhsChromeIfNeeded(canvas: Canvas, lut: FilmLutFilter, w: Float, h: Float) {
        if (lut != FilmLutFilter.RETRO_VHS) return
        val scanPaint = Paint().apply {
            color = Color.argb(26, 255, 255, 255)
            strokeWidth = 1.5f
        }
        var y = 0f
        while (y < h) {
            canvas.drawLine(0f, y, w, y, scanPaint)
            y += 6f
        }
    }

    /**
     * Composites a finished offscreen scene onto [dstCanvas] applying optional motion blur ghost,
     * dynamic camera matrix transform, Film LUT color grading, and animated Before/After split wipe.
     */
    fun composeFinalPostFrame(
        dstCanvas: Canvas,
        width: Float,
        height: Float,
        replacedSceneBitmap: Bitmap,
        previousSceneBitmap: Bitmap?,
        originalVideoBitmap: Bitmap?,
        cameraFx: CinemaCameraEffect,
        filmLut: FilmLutFilter,
        motionBlurTrail: Boolean,
        beforeAfterWipe: Boolean,
        timeSec: Float
    ) {
        val camMatrix = computeCameraMatrix(cameraFx, timeSec, width, height)
        val lutFilter = buildLutColorFilter(filmLut)

        val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = lutFilter
        }

        if (beforeAfterWipe && originalVideoBitmap != null && !originalVideoBitmap.isRecycled) {
            // Sweeping wipe bar: 18% -> 82% across the video
            val wipeNorm = 0.5f + 0.34f * sin(timeSec * 1.4f - PI.toFloat() * 0.25f)
            val splitX = (wipeNorm * width).coerceIn(width * 0.12f, width * 0.88f)

            // Left side: original video frame
            dstCanvas.save()
            dstCanvas.clipRect(0f, 0f, splitX, height)
            drawCenterCropped(dstCanvas, originalVideoBitmap, width, height, mainPaint)
            dstCanvas.restore()

            // Right side: MAX replaced scene frame
            dstCanvas.save()
            dstCanvas.clipRect(splitX, 0f, width, height)
            dstCanvas.concat(camMatrix)
            dstCanvas.drawBitmap(replacedSceneBitmap, 0f, 0f, mainPaint)
            dstCanvas.restore()

            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#00E5FF")
                strokeWidth = 5f
            }
            dstCanvas.drawLine(splitX, 0f, splitX, height, dividerPaint)

            drawWipeBadges(dstCanvas, width, splitX)
            drawVhsChromeIfNeeded(dstCanvas, filmLut, width, height)
            return
        }

        dstCanvas.save()
        dstCanvas.concat(camMatrix)
        if (motionBlurTrail && previousSceneBitmap != null && !previousSceneBitmap.isRecycled) {
            dstCanvas.drawBitmap(replacedSceneBitmap, 0f, 0f, mainPaint)
            val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                alpha = 72
                colorFilter = lutFilter
            }
            dstCanvas.drawBitmap(previousSceneBitmap, 0f, 0f, blurPaint)
        } else {
            dstCanvas.drawBitmap(replacedSceneBitmap, 0f, 0f, mainPaint)
        }
        dstCanvas.restore()

        drawVhsChromeIfNeeded(dstCanvas, filmLut, width, height)
    }

    private fun drawWipeBadges(canvas: Canvas, width: Float, splitX: Float) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 22f
            isFakeBoldText = true
        }
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 9, 13, 22)
        }
        val beforeRect = RectF(16f, 20f, 128f, 56f)
        canvas.drawRoundRect(beforeRect, 18f, 18f, pillPaint)
        canvas.drawText("BEFORE", 28f, 45f, textPaint)

        if (abs(width - splitX) > 120f) {
            val afterRect = RectF(width - 134f, 20f, width - 16f, 56f)
            canvas.drawRoundRect(afterRect, 18f, 18f, pillPaint)
            textPaint.color = Color.parseColor("#00E5FF")
            canvas.drawText("MAX AI", width - 118f, 45f, textPaint)
        }
    }

    private fun drawCenterCropped(
        canvas: Canvas,
        bmp: Bitmap,
        dstW: Float,
        dstH: Float,
        paint: Paint
    ) {
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f) return
        val scale = kotlin.math.max(dstW / bw, dstH / bh)
        val drawW = bw * scale
        val drawH = bh * scale
        val left = (dstW - drawW) * 0.5f
        val top = (dstH - drawH) * 0.5f
        canvas.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), paint)
    }
}
