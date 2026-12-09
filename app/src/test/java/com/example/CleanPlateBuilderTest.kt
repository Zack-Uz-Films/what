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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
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
}
