package com.example

import com.example.domain.model.CinemaCameraEffect
import com.example.domain.model.FilmLutFilter
import com.example.domain.model.VoiceFilterEffect
import com.example.media.AudioDspProcessor
import com.example.media.CinemaPostFx
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CinemaPostFxTest {

    @Test
    fun `camera fx matrices transform canvas smoothly for dynamic styles`() {
        val mNone = CinemaPostFx.computeCameraMatrix(CinemaCameraEffect.NONE, 1.0f, 544f, 960f)
        assertTrue(mNone.isIdentity)

        val mHandheld = CinemaPostFx.computeCameraMatrix(CinemaCameraEffect.HANDHELD, 1.2f, 544f, 960f)
        assertFalse(mHandheld.isIdentity)

        val mCrash = CinemaPostFx.computeCameraMatrix(CinemaCameraEffect.CRASH_ZOOM, 0.5f, 544f, 960f)
        assertFalse(mCrash.isIdentity)

        val mOrbit = CinemaPostFx.computeCameraMatrix(CinemaCameraEffect.ORBIT_SWAY, 0.8f, 544f, 960f)
        assertFalse(mOrbit.isIdentity)
    }

    @Test
    fun `film lut filters produce valid color filters except NONE`() {
        FilmLutFilter.entries.forEach { lut ->
            val arr = CinemaPostFx.buildLutMatrixArray(lut)
            assertTrue(arr.size == 20)
            val cf = CinemaPostFx.buildLutColorFilter(lut)
            if (lut != FilmLutFilter.NONE) {
                assertNotNull(cf)
            }
        }
    }

    @Test
    fun `audio dsp filters modify pcm buffer safely across deep bass robot and echo`() {
        val rate = 44100
        val count = 1024
        val echo = AudioDspProcessor.EchoDelayState(rate, 1)

        listOf(VoiceFilterEffect.DEEP_BASS, VoiceFilterEffect.ROBOT, VoiceFilterEffect.ECHO).forEach { fx ->
            val buf = ShortArray(count) { idx ->
                (kotlin.math.sin(idx * 0.12) * 12000).toInt().toShort()
            }
            val originalCopy = buf.copyOf()
            AudioDspProcessor.processPcmSamples(
                samples = buf,
                sampleCount = count,
                sampleRate = rate,
                channels = 1,
                effect = fx,
                echoState = echo
            )
            var changed = false
            for (i in buf.indices) {
                if (buf[i] != originalCopy[i]) {
                    changed = true
                    break
                }
            }
            assertTrue("Expected $fx to process PCM samples", changed)
        }
    }
}
