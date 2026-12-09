package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import com.example.domain.model.HolisticFrameResult
import com.example.domain.model.VirtualBackgroundType
import kotlin.math.max
import kotlin.math.sin

@Composable
fun VirtualBackgroundCanvas(
    result: HolisticFrameResult?,
    backgroundType: VirtualBackgroundType,
    customBackgroundBitmap: Bitmap?,
    modifier: Modifier = Modifier
) {
    if (backgroundType == VirtualBackgroundType.NONE) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val cw = size.width
        val ch = size.height
        val native = drawContext.canvas.nativeCanvas
        val timeSec = ((result?.timestampMs ?: System.currentTimeMillis()) % 100_000L) / 1000f

        VirtualBackgroundRenderer.drawBackgroundAndPerson(
            canvas = native,
            canvasWidth = cw,
            canvasHeight = ch,
            backgroundType = backgroundType,
            customBackgroundBitmap = customBackgroundBitmap,
            foregroundCutout = result?.foregroundCutout,
            timeSec = timeSec
        )
    }
}

object VirtualBackgroundRenderer {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val personPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    fun drawBackgroundAndPerson(
        canvas: AndroidCanvas,
        canvasWidth: Float,
        canvasHeight: Float,
        backgroundType: VirtualBackgroundType,
        customBackgroundBitmap: Bitmap?,
        foregroundCutout: Bitmap?,
        timeSec: Float
    ) {
        if (canvasWidth <= 0f || canvasHeight <= 0f) return

        // 1. Render chosen virtual backdrop
        drawBackdrop(
            canvas = canvas,
            w = canvasWidth,
            h = canvasHeight,
            type = backgroundType,
            customBmp = customBackgroundBitmap,
            timeSec = timeSec
        )

        // 2. Render segmented person foreground (FILL_CENTER matching PreviewView)
        if (foregroundCutout != null && !foregroundCutout.isRecycled) {
            val bw = foregroundCutout.width.toFloat()
            val bh = foregroundCutout.height.toFloat()
            val scale = max(canvasWidth / bw, canvasHeight / bh)
            val drawW = bw * scale
            val drawH = bh * scale
            val left = (canvasWidth - drawW) * 0.5f
            val top = (canvasHeight - drawH) * 0.5f
            canvas.drawBitmap(
                foregroundCutout,
                null,
                RectF(left, top, left + drawW, top + drawH),
                personPaint
            )
        }
    }

    fun drawBackdrop(
        canvas: AndroidCanvas,
        w: Float,
        h: Float,
        type: VirtualBackgroundType,
        customBmp: Bitmap?,
        timeSec: Float
    ) {
        when (type) {
            VirtualBackgroundType.NONE -> Unit
            VirtualBackgroundType.NEON_STUDIO -> {
                bgPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(
                        AndroidColor.parseColor("#0A0F24"),
                        AndroidColor.parseColor("#1B1038"),
                        AndroidColor.parseColor("#062938")
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null

                val pulse = 0.5f + 0.5f * sin(timeSec * 2.5f)
                bgPaint.shader = RadialGradient(
                    w * 0.22f, h * 0.28f, w * 0.6f,
                    intArrayOf(
                        AndroidColor.argb((125 + 60 * pulse).toInt(), 0, 229, 255),
                        AndroidColor.TRANSPARENT
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = RadialGradient(
                    w * 0.82f, h * 0.72f, w * 0.65f,
                    intArrayOf(
                        AndroidColor.argb((120 + 50 * (1f - pulse)).toInt(), 251, 113, 133),
                        AndroidColor.TRANSPARENT
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null
            }

            VirtualBackgroundType.COSMOS_NEBULA -> {
                bgPaint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    intArrayOf(
                        AndroidColor.parseColor("#040711"),
                        AndroidColor.parseColor("#13103A"),
                        AndroidColor.parseColor("#091E2C")
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null

                // Nebula glow + animated starfield
                bgPaint.shader = RadialGradient(
                    w * 0.5f, h * 0.35f, w * 0.75f,
                    intArrayOf(
                        AndroidColor.argb(130, 129, 140, 248),
                        AndroidColor.argb(60, 0, 229, 255),
                        AndroidColor.TRANSPARENT
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null

                bgPaint.color = AndroidColor.WHITE
                for (i in 0 until 45) {
                    val fx = ((i * 73 + 17) % 100) / 100f
                    val fy = ((i * 41 + 29) % 100) / 100f
                    val twinkle = 120 + (135 * ((sin(timeSec * 3f + i) + 1f) * 0.5f)).toInt()
                    bgPaint.alpha = twinkle
                    canvas.drawCircle(fx * w, fy * h, (i % 3 + 1).toFloat() * 1.6f, bgPaint)
                }
                bgPaint.alpha = 255
            }

            VirtualBackgroundType.CYBER_MATRIX -> {
                bgPaint.color = AndroidColor.parseColor("#050B14")
                canvas.drawRect(0f, 0f, w, h, bgPaint)

                val horizonY = h * 0.52f
                gridPaint.color = AndroidColor.argb(110, 0, 229, 255)
                val cols = 10
                for (i in 0..cols) {
                    val xTop = w * 0.5f + (i - cols * 0.5f) * (w * 0.04f)
                    val xBot = w * 0.5f + (i - cols * 0.5f) * (w * 0.22f)
                    canvas.drawLine(xTop, horizonY, xBot, h, gridPaint)
                }
                val shift = (timeSec * 0.5f) % 1f
                for (r in 0..8) {
                    val t = ((r + shift) / 9f).coerceIn(0f, 1f)
                    val y = horizonY + (h - horizonY) * (t * t)
                    canvas.drawLine(0f, y, w, y, gridPaint)
                }
                gridPaint.color = AndroidColor.argb(165, 16, 185, 129)
                canvas.drawLine(0f, horizonY, w, horizonY, gridPaint)
            }

            VirtualBackgroundType.CUSTOM_PHOTO -> {
                if (customBmp != null && !customBmp.isRecycled) {
                    val bw = customBmp.width.toFloat()
                    val bh = customBmp.height.toFloat()
                    val scale = max(w / bw, h / bh)
                    val drawW = bw * scale
                    val drawH = bh * scale
                    val left = (w - drawW) * 0.5f
                    val top = (h - drawH) * 0.5f
                    canvas.drawBitmap(
                        customBmp,
                        null,
                        RectF(left, top, left + drawW, top + drawH),
                        personPaint
                    )
                } else {
                    drawBackdrop(canvas, w, h, VirtualBackgroundType.NEON_STUDIO, null, timeSec)
                }
            }
        }
    }
}
