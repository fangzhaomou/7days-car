package com.qqmusic.car.spatial

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

@OptIn(UnstableApi::class)
class PreSpatialFirResamplerTest {

    private fun activeMasterProcessor(): CarSpatialAudioProcessor {
        val spatialProc = CarSpatialAudioProcessor()
        val decision = ResolvedSpatialDecision(
            routingMode = SpatialRoutingMode.SMART_SPLIT,
            sourceCategory = SpatialSourceCategory.HIRES_MASTER,
            selectedRule = SpatialRouteRule(SpatialSchemeMode.SAF_NATIVE, SpatialLayout.SURROUND_7_1_2, SpatialProfile.STUDIO),
            effectiveMode = SpatialSchemeMode.SAF_NATIVE,
            resolvedLayout = SpatialLayout.SURROUND_7_1_2,
            effectiveProfile = SpatialProfile.STUDIO,
            isForcedDownmixReupmix = false,
        )
        spatialProc.updateRuntimeDecision(
            newConfig = SpatialConfig(),
            decision = decision,
            transportLayout = SpatialLayout.SURROUND_7_1_2,
            vorbisTargetChannels = 2,
            isVorbisActive = false,
        )
        return spatialProc
    }

    private fun measureToneGainDb(sampleRate: Int, freqHz: Double): Double {
        val resampler = PreSpatial48kResamplerProcessor(activeMasterProcessor())
        resampler.configure(AudioProcessor.AudioFormat(sampleRate, 2, C.ENCODING_PCM_FLOAT))
        val inFrames = sampleRate / 10 // 100ms 稳态正弦扫频测试
        val inBuf = ByteBuffer.allocateDirect(inFrames * 2 * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until inFrames) {
            val s = (0.7 * sin(2.0 * PI * freqHz * i / sampleRate.toDouble())).toFloat()
            inBuf.putFloat(s)
            inBuf.putFloat(s)
        }
        inBuf.flip()
        resampler.queueInput(inBuf)
        val outBuf = resampler.output
        val outFrames = outBuf.remaining() / (2 * 4)
        // 跳过前后瞬态（各 100 帧），仅统计稳态 RMS
        val skip = 100
        var sumSq = 0.0
        var count = 0
        for (f in 0 until outFrames) {
            val l = outBuf.float.toDouble()
            outBuf.float // R
            if (f in skip until (outFrames - skip)) {
                sumSq += l * l
                count++
            }
        }
        val outRms = sqrt(sumSq / count.coerceAtLeast(1))
        val inRms = 0.7 / sqrt(2.0)
        return 20.0 * log10((outRms / inRms).coerceAtLeast(1e-9))
    }

    @Test
    fun blackmanFirIsStrictlyEvenSymmetricAndUnitDcGain() {
        val stage1 = PreSpatial48kResamplerProcessor.FIR_COEFFS_STAGE1_192K
        assertEquals(PreSpatial48kResamplerProcessor.STAGE1_FIR_TAPS, stage1.size)
        var sum1 = 0f
        for (i in stage1.indices) {
            sum1 += stage1[i]
            assertEquals("Stage1 coeff $i must match mirror", stage1[i], stage1[stage1.lastIndex - i], 1e-6f)
        }
        assertEquals(1.0f, sum1, 1e-5f)

        val stage2 = PreSpatial48kResamplerProcessor.FIR_COEFFS_STAGE2_96K
        assertEquals(PreSpatial48kResamplerProcessor.FIR_TAPS, stage2.size)
        var sum2 = 0f
        for (i in stage2.indices) {
            sum2 += stage2[i]
            assertEquals("Stage2 coeff $i must match mirror", stage2[i], stage2[stage2.lastIndex - i], 1e-6f)
        }
        assertEquals(1.0f, sum2, 1e-5f)
    }

    @Test
    fun decimate192kTo48kPreservesDcAndExactFrameCount() {
        val resampler = PreSpatial48kResamplerProcessor(activeMasterProcessor())
        val outFmt = resampler.configure(AudioProcessor.AudioFormat(192_000, 2, C.ENCODING_PCM_FLOAT))
        assertTrue(resampler.isActive())
        assertEquals(48_000, outFmt.sampleRate)
        assertEquals(2, outFmt.channelCount)
        assertEquals(C.ENCODING_PCM_FLOAT, outFmt.encoding)

        // 注入 800 帧恒定 DC (0.5f, -0.25f) -> 两级 2:1 抽取产出精确 200 帧
        val inFrames = 800
        val inBuf = ByteBuffer.allocateDirect(inFrames * 2 * 4).order(ByteOrder.nativeOrder())
        repeat(inFrames) {
            inBuf.putFloat(0.5f)
            inBuf.putFloat(-0.25f)
        }
        inBuf.flip()
        resampler.queueInput(inBuf)
        val outBuf = resampler.output
        val outFrames = outBuf.remaining() / (2 * 4)
        assertEquals(200, outFrames)

        // 跳过前 50 帧两级 FIR 瞬态，验证稳态直流无损通过
        outBuf.position(50 * 2 * 4)
        while (outBuf.hasRemaining()) {
            val l = outBuf.float
            val r = outBuf.float
            assertTrue("Left DC drift too high: $l", abs(l - 0.5f) < 1e-4f)
            assertTrue("Right DC drift too high: $r", abs(r + 0.25f) < 1e-4f)
        }

        // EOS 排空尾帧
        resampler.queueEndOfStream()
        val tail = resampler.output
        assertTrue("EOS should drain FIR group delay tail frames", tail.remaining() > 0)
        assertTrue(resampler.isEnded())
    }

    @Test
    fun decimate192kAnd96kMeetPassbandAndAntiAliasingStopbandSpecs() {
        // 192kHz -> 48kHz 两级抽取频响实测
        val g192_1k = measureToneGainDb(192_000, 1_000.0)
        val g192_20k = measureToneGainDb(192_000, 20_000.0)
        val g192_28k = measureToneGainDb(192_000, 28_000.0)
        val g192_30k = measureToneGainDb(192_000, 30_000.0)
        val g192_76k = measureToneGainDb(192_000, 76_000.0)
        assertTrue("192k 1kHz passband expected ~0dB, got $g192_1k dB", abs(g192_1k) < 0.05)
        assertTrue("192k 20kHz attenuation must be < 0.6dB, got $g192_20k dB", g192_20k > -0.6)
        assertTrue("192k 28kHz anti-aliasing must exceed 50dB, got $g192_28k dB", g192_28k < -50.0)
        assertTrue("192k 30kHz anti-aliasing must exceed 60dB, got $g192_30k dB", g192_30k < -60.0)
        assertTrue("192k 76kHz stage1 image rejection must exceed 60dB, got $g192_76k dB", g192_76k < -60.0)

        // 96kHz -> 48kHz 抽取频响实测
        val g96_1k = measureToneGainDb(96_000, 1_000.0)
        val g96_20k = measureToneGainDb(96_000, 20_000.0)
        val g96_28k = measureToneGainDb(96_000, 28_000.0)
        val g96_30k = measureToneGainDb(96_000, 30_000.0)
        assertTrue("96k 1kHz passband expected ~0dB, got $g96_1k dB", abs(g96_1k) < 0.05)
        assertTrue("96k 20kHz attenuation must be < 0.6dB, got $g96_20k dB", g96_20k > -0.6)
        assertTrue("96k 28kHz anti-aliasing must exceed 50dB, got $g96_28k dB", g96_28k < -50.0)
        assertTrue("96k 30kHz anti-aliasing must exceed 60dB, got $g96_30k dB", g96_30k < -60.0)
    }

    @Test
    fun stereoBypassDoesNotActivateResampler() {
        val spatialProc = CarSpatialAudioProcessor()
        val bypassDecision = ResolvedSpatialDecision(
            routingMode = SpatialRoutingMode.SMART_SPLIT,
            sourceCategory = SpatialSourceCategory.HIRES_MASTER,
            selectedRule = SpatialRouteRule(SpatialSchemeMode.BYPASS, SpatialLayout.OFF, SpatialProfile.STUDIO),
            effectiveMode = SpatialSchemeMode.BYPASS,
            resolvedLayout = SpatialLayout.OFF,
            effectiveProfile = SpatialProfile.STUDIO,
            isForcedDownmixReupmix = false,
        )
        spatialProc.updateRuntimeDecision(
            newConfig = SpatialConfig(),
            decision = bypassDecision,
            transportLayout = SpatialLayout.OFF,
            vorbisTargetChannels = 2,
            isVorbisActive = false,
        )
        val resampler = PreSpatial48kResamplerProcessor(spatialProc)
        val fmt = resampler.configure(AudioProcessor.AudioFormat(192_000, 2, C.ENCODING_PCM_24BIT))
        assertFalse(resampler.isActive())
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, fmt)
    }
}
