package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.media.CleanPlateBuilder
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CleanPlateBuilderTest {

    @Test
    fun `buildCleanPlate removes moving foreground actor and reconstructs green background`() {
        val w = 64
        val h = 64

        fun makeSample(actorLeftX: Int): CleanPlateBuilder.FrameMaskSample {
            val frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val inActor = x in actorLeftX until (actorLeftX + 18) && y in 12..54
                    if (inActor) {
                        frame.setPixel(x, y, Color.RED)
                        mask.setPixel(x, y, Color.argb(255, 255, 0, 0))
                    } else {
                        frame.setPixel(x, y, Color.rgb(30, 190, 90))
                        mask.setPixel(x, y, Color.TRANSPARENT)
                    }
                }
            }
            return CleanPlateBuilder.FrameMaskSample(frame, mask)
        }

        // Actor moves across the scene between frame 1 and frame 2
        val samples = listOf(makeSample(6), makeSample(36))
        val plate = CleanPlateBuilder.buildCleanPlate(samples, targetWidth = 64, targetHeight = 64)
        assertNotNull(plate)

        // Check spot where actor stood in frame 1 (x=15, y=30): should now be green background!
        val px = plate!!.getPixel(15, 30)
        assertTrue("Expected red channel erased (was ${Color.red(px)})", Color.red(px) < 60)
        assertTrue("Expected green background restored (was ${Color.green(px)})", Color.green(px) > 150)

        samples.forEach {
            it.frame.recycle()
            it.personCutoutMask?.recycle()
        }
        plate.recycle()
    }

    @Test
    fun `eraseOriginalHeadRegion paints clean surrounding color over original head position`() {
        val bmp = Bitmap.createBitmap(100, 160, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
        }
        val out = Bitmap.createBitmap(100, 160, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.RED)
        }
        val canvas = android.graphics.Canvas(out)
        val pose = MutableList(33) { com.example.domain.model.Point3D(0.5f, 0.5f, 0f, 0.9f) }
        pose[0] = com.example.domain.model.Point3D(0.5f, 0.30f, 0f, 0.99f)
        val frame = com.example.domain.model.HolisticFrameResult(
            timestampMs = 1L,
            imageWidth = 100,
            imageHeight = 160,
            isMirrored = false,
            poseLandmarks = pose
        )

        CleanPlateBuilder.eraseOriginalHeadRegion(
            canvas = canvas,
            canvasWidth = 100f,
            canvasHeight = 160f,
            drivingFrame = frame,
            drivingBitmap = bmp,
            cleanPlate = null,
            paint = android.graphics.Paint()
        )
        val erasedCenterPx = out.getPixel(50, 48)
        assertTrue("Expected blue surrounding scene painted over red head", Color.blue(erasedCenterPx) > 150)
        bmp.recycle()
        out.recycle()
    }

    @Test
    fun `four-way inpaintHoles smoothly blends surrounding gradient across static center hole`() {
        val w = 32
        val h = 32
        val pixels = IntArray(w * h)
        val filled = BooleanArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val inHole = x in 10..21 && y in 8..23
                if (!inHole) {
                    filled[idx] = true
                    // Subtle vertical gradient (top darker teal, bottom brighter cyan)
                    pixels[idx] = Color.rgb(20, 120 + y * 3, 180)
                } else {
                    filled[idx] = false
                    pixels[idx] = Color.RED // uninitialized hole marker
                }
            }
        }

        CleanPlateBuilder.inpaintHoles(pixels, filled, w, h)

        val centerIdx = 16 * w + 16
        val centerPx = pixels[centerIdx]
        assertTrue("Hole red marker must be replaced (red=${Color.red(centerPx)})", Color.red(centerPx) < 40)
        assertTrue("Vertical green gradient must interpolate cleanly (green=${Color.green(centerPx)})", Color.green(centerPx) in 145..195)
        assertTrue("Blue channel must remain intact (blue=${Color.blue(centerPx)})", Color.blue(centerPx) > 160)
    }
}
