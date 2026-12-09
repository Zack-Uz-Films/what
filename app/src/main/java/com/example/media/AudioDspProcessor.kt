package com.example.media

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.example.domain.model.VoiceFilterEffect
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Applies PCM audio DSP effects (Deep Bass, Robot ring-mod, Studio Echo) and transcodes trimmed audio streams.
 */
object AudioDspProcessor {

    class EchoDelayState(sampleRate: Int, channels: Int) {
        private val delaySamples = ((sampleRate.coerceAtLeast(8000) * 0.165f).toInt() * channels.coerceAtLeast(1)).coerceIn(256, 65536)
        private val buffer = FloatArray(delaySamples)
        private var cursor = 0

        fun process(input: Float): Float {
            val delayed = buffer[cursor]
            val out = (input * 0.80f + delayed * 0.44f).coerceIn(-1f, 1f)
            buffer[cursor] = (input + delayed * 0.32f).coerceIn(-1f, 1f)
            cursor = (cursor + 1) % buffer.size
            return out
        }
    }

    fun processPcmSamples(
        samples: ShortArray,
        sampleCount: Int,
        sampleRate: Int,
        channels: Int,
        effect: VoiceFilterEffect,
        sampleOffsetFrames: Long = 0L,
        echoState: EchoDelayState? = null
    ) {
        if (effect == VoiceFilterEffect.NONE || sampleCount <= 0) return
        val sr = sampleRate.coerceAtLeast(8000)
        val ch = channels.coerceAtLeast(1)

        var lowPassPrev = 0f
        var prevSample = 0f

        for (i in 0 until sampleCount) {
            val raw = samples[i] / 32768f
            val frameIdx = sampleOffsetFrames + (i / ch)
            val tSec = frameIdx.toDouble() / sr.toDouble()

            val processed = when (effect) {
                VoiceFilterEffect.NONE -> raw
                VoiceFilterEffect.DEEP_BASS -> {
                    // Warm sub-bass shelf + smooth low-pass weight
                    lowPassPrev = lowPassPrev * 0.68f + raw * 0.32f
                    val subHarmonic = sin(2.0 * PI * 68.0 * tSec).toFloat() * kotlin.math.abs(lowPassPrev) * 0.25f
                    tanh((raw * 0.72f + lowPassPrev * 0.92f + subHarmonic).toDouble()).toFloat()
                }
                VoiceFilterEffect.ROBOT -> {
                    // 58 Hz ring-modulation + quantized step hold
                    val carrier = sin(2.0 * PI * 58.0 * tSec).toFloat()
                    val quantized = if (i % 2 == 0) raw.also { prevSample = raw } else prevSample
                    (quantized * (0.45f + 0.55f * carrier) * 1.15f).coerceIn(-1f, 1f)
                }
                VoiceFilterEffect.ECHO -> {
                    echoState?.process(raw) ?: raw
                }
            }

            samples[i] = (processed * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        }
    }

    fun createAacOutputFormat(sourceFormat: MediaFormat): MediaFormat {
        val sampleRate = if (sourceFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            sourceFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        } else 44_100
        val channels = if (sourceFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            sourceFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        } else 1
        return MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }
    }

    fun transcodeAudioWithFx(
        extractor: MediaExtractor,
        sourceTrackIndex: Int,
        sourceFormat: MediaFormat,
        muxer: MediaMuxer,
        muxerAudioTrackIndex: Int,
        trimStartUs: Long,
        trimDurationUs: Long,
        voiceFx: VoiceFilterEffect
    ): Boolean {
        if (muxerAudioTrackIndex < 0) return false
        val mime = sourceFormat.getString(MediaFormat.KEY_MIME) ?: return false
        val sampleRate = if (sourceFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            sourceFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        } else 44_100
        val channels = if (sourceFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            sourceFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        } else 1

        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        return try {
            extractor.selectTrack(sourceTrackIndex)
            extractor.seekTo(trimStartUs.coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            decoder = MediaCodec.createDecoderByType(mime).apply {
                configure(sourceFormat, null, null, 0)
                start()
            }
            val encFormat = createAacOutputFormat(sourceFormat)
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            val echoState = if (voiceFx == VoiceFilterEffect.ECHO) EchoDelayState(sampleRate, channels) else null

            var extractorEos = false
            var decoderEos = false
            var encoderEos = false
            var encodedSamplesWritten = 0L
            var totalSamplesOffset = 0L
            var lastMuxedPts = -1L

            val pcmShortScratch = ShortArray(16384)
            var loopGuard = 0

            while (!encoderEos && loopGuard++ < 20_000) {
                // Feed decoder
                if (!extractorEos) {
                    val inIdx = decoder.dequeueInputBuffer(5_000)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)
                        if (buf != null) {
                            val size = extractor.readSampleData(buf, 0)
                            val sampleTime = extractor.sampleTime
                            if (size < 0 || sampleTime > trimStartUs + trimDurationUs + 200_000L) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                extractorEos = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, size, sampleTime, extractor.sampleFlags)
                                extractor.advance()
                            }
                        }
                    }
                }

                // Drain decoder -> DSP -> feed encoder
                if (!decoderEos) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 5_000)
                    if (outIdx >= 0) {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val inTrimWindow = decInfo.presentationTimeUs >= trimStartUs &&
                            decInfo.presentationTimeUs <= trimStartUs + trimDurationUs

                        if (outBuf != null && decInfo.size > 0 && inTrimWindow) {
                            outBuf.position(decInfo.offset)
                            outBuf.limit(decInfo.offset + decInfo.size)
                            val sampleCount = decInfo.size / 2
                            val workShorts = if (sampleCount <= pcmShortScratch.size) pcmShortScratch else ShortArray(sampleCount)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(workShorts, 0, sampleCount)

                            processPcmSamples(
                                samples = workShorts,
                                sampleCount = sampleCount,
                                sampleRate = sampleRate,
                                channels = channels,
                                effect = voiceFx,
                                sampleOffsetFrames = totalSamplesOffset / channels,
                                echoState = echoState
                            )
                            totalSamplesOffset += sampleCount

                            var remainingShorts = sampleCount
                            var shortOffset = 0
                            while (remainingShorts > 0) {
                                val encInIdx = encoder.dequeueInputBuffer(5_000)
                                if (encInIdx < 0) break
                                val encInBuf = encoder.getInputBuffer(encInIdx) ?: break
                                encInBuf.clear()
                                val maxShorts = (encInBuf.remaining() / 2).coerceAtMost(remainingShorts)
                                encInBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(workShorts, shortOffset, maxShorts)
                                val ptsUs = (encodedSamplesWritten / channels) * 1_000_000L / sampleRate
                                encoder.queueInputBuffer(encInIdx, 0, maxShorts * 2, ptsUs, 0)
                                encodedSamplesWritten += maxShorts
                                shortOffset += maxShorts
                                remainingShorts -= maxShorts
                            }
                        }

                        decoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) {
                            decoderEos = true
                            val encInIdx = encoder.dequeueInputBuffer(10_000)
                            if (encInIdx >= 0) {
                                val ptsUs = (encodedSamplesWritten / channels) * 1_000_000L / sampleRate
                                encoder.queueInputBuffer(encInIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            }
                        }
                    }
                }

                // Drain encoder -> muxer
                val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 5_000)
                if (encOutIdx >= 0) {
                    val encOutBuf = encoder.getOutputBuffer(encOutIdx)
                    if (encOutBuf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        encOutBuf.position(encInfo.offset)
                        encOutBuf.limit(encInfo.offset + encInfo.size)
                        val pts = if (encInfo.presentationTimeUs <= lastMuxedPts) lastMuxedPts + 1L else encInfo.presentationTimeUs
                        lastMuxedPts = pts
                        val infoCopy = MediaCodec.BufferInfo().apply {
                            set(encInfo.offset, encInfo.size, pts, encInfo.flags)
                        }
                        muxer.writeSampleData(muxerAudioTrackIndex, encOutBuf, infoCopy)
                    }
                    encoder.releaseOutputBuffer(encOutIdx, false)
                    if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        encoderEos = true
                    }
                }
            }
            encodedSamplesWritten > 0L
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
        }
    }
}
