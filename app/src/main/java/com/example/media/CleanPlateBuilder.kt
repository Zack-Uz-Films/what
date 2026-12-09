package com.example.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.example.domain.model.HolisticFrameResult
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Reconstructs a clean background plate from a driving video by accumulating
 * non-person background pixels across keyframes using MediaPipe segmentation masks,
 * smoothly inpainting occluded regions, and erasing original head regions during face swaps.
 */
object CleanPlateBuilder {

    data class FrameMaskSample(
        val frame: Bitmap,
        val personCutoutMask: Bitmap?
    )

    fun buildCleanPlate(
        samples: List<FrameMaskSample>,
        targetWidth: Int = 272,
        targetHeight: Int = 480
    ): Bitmap? {
        if (samples.isEmpty()) return null
        val w = targetWidth.coerceIn(64, 720)
        val h = targetHeight.coerceIn(64, 960)
        val total = w * h

        val sumR = IntArray(total)
        val sumG = IntArray(total)
        val sumB = IntArray(total)
        val counts = IntArray(total)

        val fallbackAccumR = IntArray(total)
        val fallbackAccumG = IntArray(total)
        val fallbackAccumB = IntArray(total)
        val fallbackCounts = IntArray(total)

        val framePixels = IntArray(total)
        val maskPixels = IntArray(total)

        for (sample in samples) {
            val scaledFrame = Bitmap.createScaledBitmap(sample.frame, w, h, true)
            scaledFrame.getPixels(framePixels, 0, w, 0, 0, w, h)
            if (scaledFrame !== sample.frame) scaledFrame.recycle()

            val mask = sample.personCutoutMask?.takeUnless { it.isRecycled }
            val hasMask = mask != null
            if (mask != null) {
                val scaledMask = Bitmap.createScaledBitmap(mask, w, h, false)
                scaledMask.getPixels(maskPixels, 0, w, 0, 0, w, h)
                if (scaledMask !== mask) scaledMask.recycle()
            }

            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    val idx = row + x
                    val px = framePixels[idx]
                    val r = Color.red(px)
                    val g = Color.green(px)
                    val b = Color.blue(px)

                    fallbackAccumR[idx] += r
                    fallbackAccumG[idx] += g
                    fallbackAccumB[idx] += b
                    fallbackCounts[idx]++

                    val isBackground = if (hasMask) {
                        isDilatedBackground(maskPixels, w, h, x, y)
                    } else {
                        false
                    }
                    if (isBackground) {
                        sumR[idx] += r
                        sumG[idx] += g
                        sumB[idx] += b
                        counts[idx]++
                    }
                }
            }
        }

        val out = IntArray(total)
        val filled = BooleanArray(total)

        for (i in 0 until total) {
            val c = counts[i]
            if (c > 0) {
                out[i] = Color.rgb(
                    (sumR[i] / c).coerceIn(0, 255),
                    (sumG[i] / c).coerceIn(0, 255),
                    (sumB[i] / c).coerceIn(0, 255)
                )
                filled[i] = true
            } else {
                val fc = fallbackCounts[i].coerceAtLeast(1)
                out[i] = Color.rgb(
                    (fallbackAccumR[i] / fc).coerceIn(0, 255),
                    (fallbackAccumG[i] / fc).coerceIn(0, 255),
                    (fallbackAccumB[i] / fc).coerceIn(0, 255)
                )
                filled[i] = false
            }
        }

        inpaintHoles(out, filled, w, h)
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Draws the reconstructed clean scene background without stamping the original person back on top.
     */
    fun composeCleanSceneFrame(
        canvas: Canvas,
        canvasWidth: Float,
        canvasHeight: Float,
        currentVideoFrame: Bitmap?,
        cleanPlate: Bitmap?,
        paint: Paint
    ) {
        if (cleanPlate != null && !cleanPlate.isRecycled) {
            drawCenterCropped(canvas, cleanPlate, canvasWidth, canvasHeight, paint)
        } else if (currentVideoFrame != null && !currentVideoFrame.isRecycled) {
            drawCenterCropped(canvas, currentVideoFrame, canvasWidth, canvasHeight, paint)
        }
    }

    /**
     * Erases the original actor's head/hair/ears/chin region in [HEAD_FACE_SWAP] mode by sampling
     * clean surrounding background colors from [cleanPlate] or periphery pixels of [drivingBitmap].
     */
    fun eraseOriginalHeadRegion(
        canvas: Canvas,
        canvasWidth: Float,
        canvasHeight: Float,
        drivingFrame: HolisticFrameResult,
        drivingBitmap: Bitmap?,
        cleanPlate: Bitmap? = null,
        paint: Paint
    ) {
        val nose = drivingFrame.face?.landmarks?.getOrNull(1)
            ?: drivingFrame.poseLandmarks.getOrNull(0)
            ?: return

        val drvImgW = drivingFrame.imageWidth.coerceAtLeast(1).toFloat()
        val drvImgH = drivingFrame.imageHeight.coerceAtLeast(1).toFloat()
        val cropScale = max(canvasWidth / drvImgW, canvasHeight / drvImgH)
        val drawW = drvImgW * cropScale
        val drawH = drvImgH * cropScale
        val offsetX = (canvasWidth - drawW) * 0.5f
        val offsetY = (canvasHeight - drawH) * 0.5f

        val cxPx = offsetX + nose.x * drawW
        val chinYNorm = drivingFrame.face?.landmarks?.getOrNull(152)?.y ?: (nose.y + 0.14f)
        val faceNormH = ((chinYNorm - nose.y) * 2.1f).coerceIn(0.10f, 0.50f)
        val cyPx = offsetY + (nose.y - faceNormH * 0.16f) * drawH

        val lCheek = drivingFrame.face?.landmarks?.getOrNull(234)
        val rCheek = drivingFrame.face?.landmarks?.getOrNull(454)
        val faceNormW = if (lCheek != null && rCheek != null) {
            hypot(rCheek.x - lCheek.x, rCheek.y - lCheek.y).coerceIn(0.08f, 0.55f)
        } else {
            0.22f
        }
        val eraseRadius = (faceNormW * drawW * 0.84f).coerceIn(28f, min(canvasWidth, canvasHeight) * 0.44f)
        val collarClipBottomPx = (offsetY + (chinYNorm - faceNormH * 0.02f) * drawH).coerceAtLeast(cyPx + eraseRadius * 0.45f)

        if (cleanPlate != null && !cleanPlate.isRecycled) {
            // Paint crisp cleanPlate head patch with soft radial feather strictly above shirt collar
            val patchLeft = cxPx - eraseRadius * 1.15f
            val patchTop = cyPx - eraseRadius * 1.30f
            val patchRight = cxPx + eraseRadius * 1.15f
            val patchBottom = min(collarClipBottomPx, cyPx + eraseRadius * 1.05f)
            val saveCount = canvas.saveLayer(patchLeft, patchTop, patchRight, patchBottom, null)
            canvas.clipRect(patchLeft, patchTop, patchRight, collarClipBottomPx)
            drawCenterCropped(canvas, cleanPlate, canvasWidth, canvasHeight, paint)

            val prevXfer = paint.xfermode
            val prevShader = paint.shader
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            paint.shader = RadialGradient(
                cxPx,
                cyPx,
                eraseRadius * 1.18f,
                intArrayOf(
                    Color.argb(255, 255, 255, 255),
                    Color.argb(245, 255, 255, 255),
                    Color.argb(0, 255, 255, 255)
                ),
                floatArrayOf(0f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(patchLeft, patchTop, patchRight, patchBottom, paint)
            paint.xfermode = prevXfer
            paint.shader = prevShader
            canvas.restoreToCount(saveCount)
            return
        }

        val bgColor = sampleSurroundingSceneColor(
            drivingBitmap = drivingBitmap,
            centerXNorm = nose.x,
            centerYNorm = (nose.y - 0.06f).coerceIn(0.04f, 0.96f),
            offsetNormX = faceNormW * 1.18f
        )
        val prevColor = paint.color
        val prevStyle = paint.style
        val prevShader = paint.shader

        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = bgColor
        canvas.save()
        canvas.clipRect(0f, 0f, canvasWidth, collarClipBottomPx)
        canvas.translate(cxPx, cyPx)
        canvas.scale(1f, 1.08f)
        canvas.translate(-cxPx, -cyPx)
        canvas.drawCircle(cxPx, cyPx, eraseRadius * 0.60f, paint)

        paint.shader = RadialGradient(
            cxPx,
            cyPx,
            eraseRadius * 1.08f,
            intArrayOf(
                Color.argb(240, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor)),
                Color.argb(185, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor)),
                Color.argb(0, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor))
            ),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cxPx, cyPx, eraseRadius * 1.08f, paint)
        canvas.restore()

        paint.shader = prevShader
        paint.color = prevColor
        paint.style = prevStyle
    }

    internal fun sampleSurroundingSceneColor(
        drivingBitmap: Bitmap?,
        centerXNorm: Float,
        centerYNorm: Float,
        offsetNormX: Float
    ): Int {
        if (drivingBitmap == null || drivingBitmap.isRecycled) return Color.rgb(18, 22, 32)
        val w = drivingBitmap.width
        val h = drivingBitmap.height
        val sampleCoords = listOf(
            (centerXNorm - offsetNormX).coerceIn(0.02f, 0.98f) to (centerYNorm - 0.14f).coerceIn(0.02f, 0.98f),
            (centerXNorm + offsetNormX).coerceIn(0.02f, 0.98f) to (centerYNorm - 0.14f).coerceIn(0.02f, 0.98f),
            centerXNorm.coerceIn(0.02f, 0.98f) to (centerYNorm - offsetNormX * 1.5f).coerceIn(0.02f, 0.98f)
        )
        var r = 0
        var g = 0
        var b = 0
        for ((nx, ny) in sampleCoords) {
            val px = drivingBitmap.getPixel(
                (nx * (w - 1)).roundToInt().coerceIn(0, w - 1),
                (ny * (h - 1)).roundToInt().coerceIn(0, h - 1)
            )
            r += Color.red(px)
            g += Color.green(px)
            b += Color.blue(px)
        }
        val n = sampleCoords.size
        return Color.rgb(r / n, g / n, b / n)
    }

    private fun isDilatedBackground(
        maskPixels: IntArray,
        w: Int,
        h: Int,
        x: Int,
        y: Int
    ): Boolean {
        // Dilate person mask generously (~7px) so clothing/hair fringes never leak into cleanPlate
        val step = 2
        for (dy in -7..7 step step) {
            val ny = (y + dy).coerceIn(0, h - 1)
            val row = ny * w
            for (dx in -7..7 step step) {
                val nx = (x + dx).coerceIn(0, w - 1)
                if (Color.alpha(maskPixels[row + nx]) > 24) {
                    return false
                }
            }
        }
        return true
    }

    internal fun inpaintHoles(pixels: IntArray, filled: BooleanArray, w: Int, h: Int) {
        val hasAnyHole = filled.any { !it }
        val hasAnyBg = filled.any { it }
        if (!hasAnyHole || !hasAnyBg) return

        val total = w * h
        val horizColor = IntArray(total)
        val horizDist = IntArray(total) { Int.MAX_VALUE }
        val vertColor = IntArray(total)
        val vertDist = IntArray(total) { Int.MAX_VALUE }

        // 1. Horizontal bidirectional distance-weighted propagation
        for (y in 0 until h) {
            val row = y * w
            var lastX = -1
            for (x in 0 until w) {
                val idx = row + x
                if (filled[idx]) {
                    lastX = x
                    horizColor[idx] = pixels[idx]
                    horizDist[idx] = 0
                } else if (lastX >= 0) {
                    horizColor[idx] = pixels[row + lastX]
                    horizDist[idx] = x - lastX
                }
            }
            var nextX = -1
            for (x in w - 1 downTo 0) {
                val idx = row + x
                if (filled[idx]) {
                    nextX = x
                } else if (nextX >= 0) {
                    val dR = nextX - x
                    val rightPx = pixels[row + nextX]
                    if (horizDist[idx] == Int.MAX_VALUE) {
                        horizColor[idx] = rightPx
                        horizDist[idx] = dR
                    } else {
                        val dL = horizDist[idx]
                        val ratio = dL.toFloat() / max(1, dL + dR).toFloat()
                        horizColor[idx] = lerpColor(horizColor[idx], rightPx, ratio)
                        horizDist[idx] = min(dL, dR)
                    }
                }
            }
        }

        // 2. Vertical bidirectional distance-weighted propagation
        for (x in 0 until w) {
            var lastY = -1
            for (y in 0 until h) {
                val idx = y * w + x
                if (filled[idx]) {
                    lastY = y
                    vertColor[idx] = pixels[idx]
                    vertDist[idx] = 0
                } else if (lastY >= 0) {
                    vertColor[idx] = pixels[lastY * w + x]
                    vertDist[idx] = y - lastY
                }
            }
            var nextY = -1
            for (y in h - 1 downTo 0) {
                val idx = y * w + x
                if (filled[idx]) {
                    nextY = y
                } else if (nextY >= 0) {
                    val dB = nextY - y
                    val botPx = pixels[nextY * w + x]
                    if (vertDist[idx] == Int.MAX_VALUE) {
                        vertColor[idx] = botPx
                        vertDist[idx] = dB
                    } else {
                        val dT = vertDist[idx]
                        val ratio = dT.toFloat() / max(1, dT + dB).toFloat()
                        vertColor[idx] = lerpColor(vertColor[idx], botPx, ratio)
                        vertDist[idx] = min(dT, dB)
                    }
                }
            }
        }

        // 3. Fuse horizontal + vertical inverse-distance estimates to avoid banding streaks
        val working = pixels.copyOf()
        for (i in 0 until total) {
            if (!filled[i]) {
                val hasH = horizDist[i] < Int.MAX_VALUE
                val hasV = vertDist[i] < Int.MAX_VALUE
                working[i] = when {
                    hasH && hasV -> {
                        val wH = 1f / horizDist[i].coerceAtLeast(1).toFloat()
                        val wV = 1f / vertDist[i].coerceAtLeast(1).toFloat()
                        val tV = wV / (wH + wV)
                        lerpColor(horizColor[i], vertColor[i], tV)
                    }
                    hasH -> horizColor[i]
                    hasV -> vertColor[i]
                    else -> pixels[i]
                }
            }
        }

        // 4. Two-pass spatial smoothing inside holes for seamless gradients
        repeat(2) {
            val blurred = working.copyOf()
            for (y in 1 until h - 1) {
                val row = y * w
                for (x in 1 until w - 1) {
                    val idx = row + x
                    if (!filled[idx]) {
                        var r = 0
                        var g = 0
                        var b = 0
                        var n = 0
                        for (dy in -2..2) {
                            val ny = (y + dy).coerceIn(0, h - 1)
                            val nr = ny * w
                            for (dx in -2..2) {
                                val nx = (x + dx).coerceIn(0, w - 1)
                                val c = working[nr + nx]
                                r += Color.red(c)
                                g += Color.green(c)
                                b += Color.blue(c)
                                n++
                            }
                        }
                        blurred[idx] = Color.rgb(
                            (r / n).coerceIn(0, 255),
                            (g / n).coerceIn(0, 255),
                            (b / n).coerceIn(0, 255)
                        )
                    }
                }
            }
            System.arraycopy(blurred, 0, working, 0, total)
        }
        System.arraycopy(working, 0, pixels, 0, pixels.size)
    }

    private fun lerpColor(c1: Int, c2: Int, t: Float): Int {
        val clamped = t.coerceIn(0f, 1f)
        val inv = 1f - clamped
        val r = (Color.red(c1) * inv + Color.red(c2) * clamped).roundToInt().coerceIn(0, 255)
        val g = (Color.green(c1) * inv + Color.green(c2) * clamped).roundToInt().coerceIn(0, 255)
        val b = (Color.blue(c1) * inv + Color.blue(c2) * clamped).roundToInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    fun estimateAverageSkinTone(
        bmp: Bitmap,
        centerXNorm: Float,
        centerYNorm: Float,
        radiusNorm: Float = 0.08f
    ): IntArray {
        val w = bmp.width
        val h = bmp.height
        val cx = (centerXNorm * w).roundToInt().coerceIn(0, w - 1)
        val cy = (centerYNorm * h).roundToInt().coerceIn(0, h - 1)
        val rad = (radiusNorm * max(w, h)).roundToInt().coerceIn(4, 60)

        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var count = 0L

        val x0 = (cx - rad).coerceAtLeast(0)
        val x1 = (cx + rad).coerceAtMost(w - 1)
        val y0 = (cy - rad).coerceAtLeast(0)
        val y1 = (cy + rad).coerceAtMost(h - 1)

        val step = max(1, rad / 6)
        for (y in y0..y1 step step) {
            for (x in x0..x1 step step) {
                val px = bmp.getPixel(x, y)
                if (Color.alpha(px) > 128) {
                    val r = Color.red(px)
                    val g = Color.green(px)
                    val b = Color.blue(px)
                    if (abs(r - b) < 120) {
                        sumR += r
                        sumG += g
                        sumB += b
                        count++
                    }
                }
            }
        }
        return if (count > 0) {
            intArrayOf((sumR / count).toInt(), (sumG / count).toInt(), (sumB / count).toInt())
        } else {
            intArrayOf(180, 145, 130)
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
        val scale = max(dstW / bw, dstH / bh)
        val drawW = bw * scale
        val drawH = bh * scale
        val left = (dstW - drawW) * 0.5f
        val top = (dstH - drawH) * 0.5f
        canvas.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), paint)
    }
}
