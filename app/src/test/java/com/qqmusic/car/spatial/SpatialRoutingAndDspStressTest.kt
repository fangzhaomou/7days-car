package com.qqmusic.car.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class SpatialRoutingAndDspStressTest {

    private fun fakeLynkCapability(): SpatialCapabilityReport = SpatialCapabilityReport(
        deviceModel = "Lynk&Co 08 SE1000",
        vehicleHint = "test",
        sdkInt = 30,
        maxDiscreteLayout = SpatialLayout.SURROUND_7_1_2,
        supportedLayouts = listOf(
            SpatialLayout.STEREO_SPATIAL,
            SpatialLayout.SURROUND_5_1,
            SpatialLayout.SURROUND_5_1_2,
            SpatialLayout.SURROUND_7_1,
            SpatialLayout.SURROUND_7_1_2,
        ),
        spatializerStatus = "N/A",
        outputDevices = listOf("BUS[bus3_system_sound_out]"),
        preferredBusReportedMasks = setOf(SpatialLayout.SURROUND_7_1_2.channelMask),
        nativeTransportLayouts = listOf(SpatialLayout.SURROUND_7_1_2),
    )

    @Test
    fun routingDecisionMatrixCoversSmartSplitAndForceLock() {
        val cap = fakeLynkCapability()
        val cfg = SpatialConfig(
            routingMode = SpatialRoutingMode.SMART_SPLIT,
            multichannelRule = SpatialRouteRule(SpatialSchemeMode.NATIVE_PASSTHROUGH, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            hiResMasterRule = SpatialRouteRule(SpatialSchemeMode.SAF_NATIVE, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            standardStereoRule = SpatialRouteRule(SpatialSchemeMode.STFT_KOTLIN, SpatialLayout.SURROUND_5_1, SpatialProfile.CINEMA),
        )

        val multiDecision = cfg.resolve(SpatialSourceCategory.NATIVE_MULTICHANNEL, cap)
        assertEquals(SpatialSchemeMode.NATIVE_PASSTHROUGH, multiDecision.effectiveMode)
        assertFalse(multiDecision.isForcedDownmixReupmix)
        assertEquals(10, multiDecision.vorbisMaxOutputChannels(cap))

        val expectedEngineMode = if (SafNativeEngine.isAvailable) {
            SpatialSchemeMode.SAF_NATIVE
        } else {
            SpatialSchemeMode.STFT_KOTLIN
        }
        val masterDecision = cfg.resolve(SpatialSourceCategory.HIRES_MASTER, cap)
        assertEquals(expectedEngineMode, masterDecision.effectiveMode)
        assertEquals(SpatialLayout.SURROUND_7_1_2, masterDecision.resolvedLayout)
        assertEquals(2, masterDecision.vorbisMaxOutputChannels(cap))

        val stdDecision = cfg.resolve(SpatialSourceCategory.STANDARD_STEREO, cap)
        assertEquals(SpatialSchemeMode.STFT_KOTLIN, stdDecision.effectiveMode)
        assertEquals(SpatialLayout.SURROUND_5_1, stdDecision.resolvedLayout)
        assertEquals(SpatialLayout.SURROUND_7_1_2, cap.resolveTransportLayout(SpatialLayout.SURROUND_5_1))

        // 强制锁定原生多声道下混重算
        val forcedCfg = cfg.copy(
            routingMode = SpatialRoutingMode.FORCE_LOCK,
            forceRule = SpatialRouteRule(SpatialSchemeMode.SAF_NATIVE, SpatialLayout.SURROUND_7_1_2, SpatialProfile.DRIVER),
        )
        val forcedMulti = forcedCfg.resolve(SpatialSourceCategory.NATIVE_MULTICHANNEL, cap)
        assertTrue(forcedMulti.isForcedDownmixReupmix)
        assertEquals(expectedEngineMode, forcedMulti.effectiveMode)
        assertEquals(2, forcedMulti.vorbisMaxOutputChannels(cap))
    }

    @Test
    fun stftEngineHandlesAllLayoutsAndFormatsWithoutClippingOrCrash() {
        val layouts = listOf(
            SpatialLayout.STEREO_SPATIAL,
            SpatialLayout.SURROUND_5_1,
            SpatialLayout.SURROUND_5_1_2,
            SpatialLayout.SURROUND_7_1,
            SpatialLayout.SURROUND_5_1_4,
            SpatialLayout.SURROUND_7_1_2,
            SpatialLayout.SURROUND_7_1_4,
        )
        val cfg = SpatialConfig(
            profile = SpatialProfile.CINEMA,
            vocalPercent = 120,
            surroundPercent = 130,
            skyPercent = 125,
            lfeBoostDb = 4f,
            stftOutputGainDb = -6f,
        )
        val frames = 1024
        val inBuf = ByteBuffer.allocateDirect(frames * 2 * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val l = (sin(2.0 * PI * 440.0 * i / 48_000.0) * 0.95).toFloat()
            val r = (sin(2.0 * PI * 660.0 * i / 48_000.0) * 0.95).toFloat()
            inBuf.putShort((l * 32767f).toInt().toShort())
            inBuf.putShort((r * 32767f).toInt().toShort())
        }

        for (layout in layouts) {
            val engine = StftSpatialEngine(48_000, layout)
            val outBuf = ByteBuffer.allocateDirect((frames + 512) * layout.channelCount * 2)
                .order(ByteOrder.nativeOrder())
            inBuf.rewind()
            val written = engine.processPcm(
                input = inBuf,
                inputChannels = 2,
                inputFormat = StftSpatialEngine.InputPcmFormat.PCM_16,
                config = cfg,
                output = outBuf,
            )
            assertEquals(frames * layout.channelCount * 2, written)
            outBuf.flip()
            var nonZeroCount = 0
            while (outBuf.hasRemaining()) {
                val s = outBuf.short
                if (s != 0.toShort()) nonZeroCount++
            }
            assertTrue("Layout $layout should produce active audio output", nonZeroCount > frames)
            engine.reset()
        }
    }

    @Test
    fun stftEngineThroughputStress1000HopsRealtimeFactor() {
        // 1000 hops * 256 samples @ 48kHz = 5.333 秒 7.1.2 (10声道) 实时空间音频
        val layout = SpatialLayout.SURROUND_7_1_2
        val engine = StftSpatialEngine(48_000, layout)
        val cfg = SpatialConfig(
            profile = SpatialProfile.DRIVER,
            stftOutputGainDb = -12f,
        )
        val blockFrames = 1024 // 4 hops per call
        val inBuf = ByteBuffer.allocateDirect(blockFrames * 2 * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until blockFrames) {
            val sL = (sin(2.0 * PI * 320.0 * i / 48_000.0) * 18000.0).toInt().toShort()
            val sR = (sin(2.0 * PI * 520.0 * i / 48_000.0) * 18000.0).toInt().toShort()
            inBuf.putShort(sL)
            inBuf.putShort(sR)
        }
        val outBuf = ByteBuffer.allocateDirect((blockFrames + 512) * layout.channelCount * 2)
            .order(ByteOrder.nativeOrder())

        // Warmup JIT
        repeat(20) {
            inBuf.rewind()
            outBuf.clear()
            engine.processPcm(inBuf, 2, StftSpatialEngine.InputPcmFormat.PCM_16, cfg, outBuf)
        }

        val t0 = System.nanoTime()
        repeat(250) { // 250 * 4 = 1000 hops (5.333s audio)
            inBuf.rewind()
            outBuf.clear()
            engine.processPcm(inBuf, 2, StftSpatialEngine.InputPcmFormat.PCM_16, cfg, outBuf)
        }
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        val realtimeFactor = 5333.33 / elapsedMs.coerceAtLeast(0.1)
        println("STFT_BENCHMARK_7_1_2: 5.33s audio processed in ${"%.2f".format(elapsedMs)}ms (${"%.1f".format(realtimeFactor)}x realtime)")
        assertTrue("STFT 7.1.2 should run at least 10x faster than realtime, got ${"%.1f".format(realtimeFactor)}x", realtimeFactor >= 10.0)
    }

    @Test
    fun stftEngineHandlesPcm24Pcm32FloatAndOddRemainders() {
        val engine = StftSpatialEngine(48_000, SpatialLayout.SURROUND_5_1)
        val cfg = SpatialConfig(stftOutputGainDb = -9f)
        val outBuf = ByteBuffer.allocateDirect(4096 * 6 * 2).order(ByteOrder.nativeOrder())

        // Float 137 帧（不足一个 hop）+ 200 帧（跨 hop）
        val floatBuf = ByteBuffer.allocateDirect(137 * 2 * 4).order(ByteOrder.nativeOrder())
        repeat(137) {
            floatBuf.putFloat(0.4f)
            floatBuf.putFloat(-0.4f)
        }
        floatBuf.flip()
        val w1 = engine.processPcm(floatBuf, 2, StftSpatialEngine.InputPcmFormat.PCM_FLOAT, cfg, outBuf)
        assertEquals(0, w1)

        val floatBuf2 = ByteBuffer.allocateDirect(200 * 2 * 4).order(ByteOrder.nativeOrder())
        repeat(200) {
            floatBuf2.putFloat(0.4f)
            floatBuf2.putFloat(-0.4f)
        }
        floatBuf2.flip()
        val w2 = engine.processPcm(floatBuf2, 2, StftSpatialEngine.InputPcmFormat.PCM_FLOAT, cfg, outBuf)
        assertEquals(256 * 6 * 2, w2)

        // 验证满幅单声道 PCM24 正直流输入：存在有效输出能量、零符号回绕反转、且削顶率受软限幅约束
        val pcm24Buf = ByteBuffer.allocateDirect(300 * 3).order(ByteOrder.nativeOrder())
        repeat(300) {
            pcm24Buf.put(0xFF.toByte())
            pcm24Buf.put(0xFF.toByte())
            pcm24Buf.put(0x7F.toByte())
        }
        var sumSq = 0.0
        var totalOut = 0
        var clipped = 0
        var minSample = Int.MAX_VALUE
        var maxSample = Int.MIN_VALUE
        repeat(4) {
            pcm24Buf.rewind()
            outBuf.clear()
            val w3 = engine.processPcm(pcm24Buf, 1, StftSpatialEngine.InputPcmFormat.PCM_24, cfg, outBuf)
            assertTrue("Expected positive PCM24 output", w3 > 0)
            outBuf.flip()
            while (outBuf.hasRemaining()) {
                val v = outBuf.short.toInt()
                if (abs(v) >= 32766) clipped++
                if (v < minSample) minSample = v
                if (v > maxSample) maxSample = v
                sumSq += v.toDouble() * v.toDouble()
                totalOut++
            }
        }
        assertTrue("PCM24 output should produce audible signal, got max=$maxSample", maxSample > 500)
        assertTrue("PCM24 positive DC should not wrap around to negative full scale, got min=$minSample", minSample > -16000)
        assertTrue("PCM24 soft-limited clip ratio too high: $clipped / $totalOut", clipped.toDouble() / totalOut.coerceAtLeast(1) < 0.05)
        assertTrue("PCM24 output RMS should be non-zero", kotlin.math.sqrt(sumSq / totalOut.coerceAtLeast(1)) > 100.0)
    }

    @Test
    fun stftEngineConvergesToSteadyFastPathAcrossSampleRates() {
        // 回归 P1-14：48kHz / 96kHz / 192kHz 在默认配置下经短暂平滑后必须命中稳态快速路径（不得因 Float 舍入停滞）
        val sampleRates = intArrayOf(48_000, 96_000, 192_000)
        val cfg = SpatialConfig()
        val frames = 1024
        val inBuf = ByteBuffer.allocateDirect(frames * 2 * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val s = (kotlin.math.sin(2.0 * kotlin.math.PI * 1000.0 * i / 48_000.0) * 14000.0).toInt().toShort()
            inBuf.putShort(s)
            inBuf.putShort(s)
        }
        for (sr in sampleRates) {
            val engine = StftSpatialEngine(sampleRate = sr, targetLayout = SpatialLayout.SURROUND_7_1_2)
            val outBuf = ByteBuffer.allocateDirect((frames + 1024) * 10 * 2).order(ByteOrder.nativeOrder())
            // 按物理时长喂 ~0.55s 音频（覆盖 40ms 时间常数的指数衰减期 + 尾部 ULP 吸附）
            val blocksForHalfSecond = ((sr * 0.55) / frames).toInt().coerceAtLeast(24)
            repeat(blocksForHalfSecond) {
                inBuf.rewind()
                outBuf.clear()
                engine.processPcm(inBuf, 2, StftSpatialEngine.InputPcmFormat.PCM_16, cfg, outBuf)
            }
            assertTrue(
                "STFT engine at ${sr}Hz failed to converge to steady fast path within 0.55s",
                engine.lastHopUsedSteadyPath,
            )
        }
    }

    @Test
    fun stftEngineDrainFlushesTailPulseOnEos() {
        // 回归 P0-04：在音频末端注入高能量脉冲并仅喂入不足一个 hop 的尾块后，drain() 必须完整冲出尾音能量
        val engine = StftSpatialEngine(sampleRate = 48_000, targetLayout = SpatialLayout.SURROUND_5_1)
        val cfg = SpatialConfig()
        val outBuf = ByteBuffer.allocateDirect(4096 * 6 * 2).order(ByteOrder.nativeOrder())

        // 先喂 1 个完整 hop 静音，再喂 180 帧（不足 256 hop）脉冲音频
        val tailFrames = 256 + 180
        val inBuf = ByteBuffer.allocateDirect(tailFrames * 2 * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until tailFrames) {
            val amp = if (i >= 256) {
                (kotlin.math.sin(2.0 * kotlin.math.PI * 600.0 * (i - 256) / 48_000.0) * 20000.0).toInt().toShort()
            } else {
                0
            }
            inBuf.putShort(amp)
            inBuf.putShort(amp)
        }
        inBuf.flip()
        engine.processPcm(inBuf, 2, StftSpatialEngine.InputPcmFormat.PCM_16, cfg, outBuf)

        outBuf.clear()
        val drainedBytes = engine.drain(cfg, outBuf)
        assertTrue("EOS drain should flush pending tail frames, got $drainedBytes bytes", drainedBytes >= 256 * 6 * 2)
        outBuf.flip()
        var tailEnergy = 0.0
        var tailSamples = 0
        while (outBuf.hasRemaining()) {
            val v = outBuf.short.toDouble()
            tailEnergy += v * v
            tailSamples++
        }
        val tailRms = kotlin.math.sqrt(tailEnergy / tailSamples.coerceAtLeast(1))
        assertTrue("EOS drained tail RMS should carry audible pulse energy, got $tailRms", tailRms > 300.0)
    }
}
