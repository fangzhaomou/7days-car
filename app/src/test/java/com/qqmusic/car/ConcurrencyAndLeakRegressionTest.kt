package com.qqmusic.car

import android.content.ComponentCallbacks2
import com.qqmusic.car.cache.AppMemoryCacheRegistry
import com.qqmusic.car.carplay.EmbeddedCarPlayUiState
import com.qqmusic.car.carplay.crypto.CarPlayCrypto
import com.qqmusic.car.carplay.crypto.HapEncryptedChannel
import com.qqmusic.car.carplay.video.CarPlayVideoDecoder
import com.qqmusic.car.data.FormatUtils
import com.qqmusic.car.data.LrcParser
import com.qqmusic.car.data.Mqtt5Codec
import com.qqmusic.car.data.QqSign
import com.qqmusic.car.data.SimpleCookieJar
import com.qqmusic.car.spatial.DynamicLruCacheEvictor
import com.qqmusic.car.spatial.SpatialConfig
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.SpatialProfile
import com.qqmusic.car.spatial.StftSpatialEngine
import java.nio.ByteBuffer
import java.nio.ByteOrder
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.lang.reflect.Proxy
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 极限压力测试、并发安全、数学精度与内存/死锁回归测试套件。
 */
class ConcurrencyAndLeakRegressionTest {

    // -------------------------------------------------------------------------
    // 1. STFT 混合基 Radix-2 + 4 级 Radix-4 FFT 数学精度（与标准 O(N^2) DFT 逐点对比）
    // -------------------------------------------------------------------------

    @Test
    fun stftMixedRadixFft_matchesReferenceDftAndInverseExactly() {
        val engine = StftSpatialEngine(sampleRate = 48_000, targetLayout = SpatialLayout.SURROUND_7_1_2)
        val nField = StftSpatialEngine::class.java.getDeclaredField("fftSize").apply { isAccessible = true }
        val bitRevField = StftSpatialEngine::class.java.getDeclaredField("bitRev").apply { isAccessible = true }
        val fftMethod = StftSpatialEngine::class.java.getDeclaredMethod(
            "fftBitReversed",
            FloatArray::class.java,
            FloatArray::class.java,
            Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }

        val n = nField.getInt(engine)
        val bitRev = bitRevField.get(engine) as IntArray
        assertEquals("STFT FFT size should remain 512", 512, n)

        val rng = Random(20260401L)
        val srcRe = FloatArray(n) { (rng.nextDouble() * 2.0 - 1.0).toFloat() }
        val srcIm = FloatArray(n) { (rng.nextDouble() * 2.0 - 1.0).toFloat() }

        // 计算双精度朴素 DFT 作为数学黄金基准
        val refRe = DoubleArray(n)
        val refIm = DoubleArray(n)
        for (k in 0 until n) {
            var sr = 0.0
            var si = 0.0
            val wBase = -2.0 * PI * k / n
            for (t in 0 until n) {
                val angle = wBase * t
                val c = cos(angle)
                val s = sin(angle)
                sr += srcRe[t] * c - srcIm[t] * s
                si += srcRe[t] * s + srcIm[t] * c
            }
            refRe[k] = sr
            refIm[k] = si
        }

        // 执行位逆序装填 + 混合基正变换
        val re = FloatArray(n)
        val im = FloatArray(n)
        for (t in 0 until n) {
            val idx = bitRev[t]
            re[idx] = srcRe[t]
            im[idx] = srcIm[t]
        }
        fftMethod.invoke(engine, re, im, false)

        var maxFwdErr = 0.0
        for (k in 0 until n) {
            val errRe = abs(re[k].toDouble() - refRe[k])
            val errIm = abs(im[k].toDouble() - refIm[k])
            if (errRe > maxFwdErr) maxFwdErr = errRe
            if (errIm > maxFwdErr) maxFwdErr = errIm
        }
        assertTrue("Forward mixed-radix FFT max error $maxFwdErr exceeded 1e-3", maxFwdErr < 1e-3)

        // 再执行位逆序装填 + 混合基逆变换，验证 /N 后与原始输入逐点一致
        val invRe = FloatArray(n)
        val invIm = FloatArray(n)
        for (k in 0 until n) {
            val idx = bitRev[k]
            invRe[idx] = re[k]
            invIm[idx] = im[k]
        }
        fftMethod.invoke(engine, invRe, invIm, true)

        var maxInvErr = 0.0
        val invScale = 1.0 / n
        for (t in 0 until n) {
            val errRe = abs(invRe[t] * invScale - srcRe[t])
            val errIm = abs(invIm[t] * invScale - srcIm[t])
            if (errRe > maxInvErr) maxInvErr = errRe
            if (errIm > maxInvErr) maxInvErr = errIm
        }
        assertTrue("Inverse mixed-radix FFT max error $maxInvErr exceeded 1e-4", maxInvErr < 1e-4)
    }

    @Test
    fun stftSpatialEngine_allLayoutsAndDriverFocusSwitch_noNanNoClipping() {
        val layouts = listOf(
            SpatialLayout.STEREO_SPATIAL,
            SpatialLayout.SURROUND_5_1,
            SpatialLayout.SURROUND_7_1,
            SpatialLayout.SURROUND_7_1_2,
            SpatialLayout.SURROUND_7_1_4,
        )
        val frames = 1024
        val inBuf = ByteBuffer.allocateDirect(frames * 2 * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val t = i / 48000.0
            val l = (0.45 * sin(2.0 * PI * 440.0 * t) + 0.25 * sin(2.0 * PI * 90.0 * t)) * 32767.0
            val r = (0.45 * sin(2.0 * PI * 660.0 * t) + 0.25 * sin(2.0 * PI * 90.0 * t)) * 32767.0
            inBuf.putShort(l.toInt().coerceIn(-32767, 32767).toShort())
            inBuf.putShort(r.toInt().coerceIn(-32767, 32767).toShort())
        }

        val cfgAll = SpatialConfig(profile = SpatialProfile.CINEMA)
        val cfgDriver = SpatialConfig(profile = SpatialProfile.DRIVER)
        for (layout in layouts) {
            val outCh = layout.channelCount
            val engine = StftSpatialEngine(sampleRate = 48_000, targetLayout = layout)
            val outBuf = ByteBuffer.allocateDirect((frames + 512) * outCh * 2).order(ByteOrder.nativeOrder())
            var energy = 0.0
            var totalSamples = 0L
            var clippedSamples = 0L
            val channelEnergy = DoubleArray(outCh)
            // 先跑全车模式 24 块（~0.51s，覆盖 40ms 物理平滑收敛期），再切入主驾模式 8 块
            repeat(32) { step ->
                val cfg = if (step < 24) cfgAll else cfgDriver
                inBuf.rewind()
                outBuf.clear()
                val producedBytes = engine.processPcm(inBuf, 2, StftSpatialEngine.InputPcmFormat.PCM_16, cfg, outBuf)
                assertTrue("Produced bytes should be positive for $layout", producedBytes > 0)
                val samples = producedBytes / 2
                val outFrames = samples / outCh
                for (f in 0 until outFrames) {
                    val base = f * outCh
                    for (ch in 0 until outCh) {
                        val s = outBuf.getShort((base + ch) * 2).toInt()
                        if (abs(s) >= 32766) clippedSamples++
                        val d = s.toDouble()
                        channelEnergy[ch] += d * d
                        energy += d * d
                    }
                }
                totalSamples += samples
                // 稳态阶段（全车模式 0.5s 末端）应命中无平滑极速路径，验证 Float 平滑无停滞
                if (step == 23) {
                    assertTrue("Expected steady fast-path hit for $layout after warmup", engine.lastHopUsedSteadyPath)
                }
            }
            val rms = sqrt(energy / totalSamples.coerceAtLeast(1L))
            val clipRatio = clippedSamples.toDouble() / totalSamples.coerceAtLeast(1L)
            assertTrue("Output RMS $rms should be audible and bounded for $layout", rms in 50.0..28000.0)
            assertTrue("Clipped sample ratio $clipRatio exceeded 0.5% for $layout", clipRatio < 0.005)
            // 主前声道 FL/FR 必须均有可闻能量，多声道扩展声道同样有输出而非静默
            val framesTotal = (totalSamples / outCh).coerceAtLeast(1L)
            assertTrue("FL RMS too low for $layout", sqrt(channelEnergy[0] / framesTotal) > 50.0)
            assertTrue("FR RMS too low for $layout", sqrt(channelEnergy[1] / framesTotal) > 50.0)
            if (outCh >= 6) {
                var surroundSum = 0.0
                for (ch in 2 until outCh) surroundSum += channelEnergy[ch]
                assertTrue("Surround channels silent for $layout", sqrt(surroundSum / (framesTotal * (outCh - 2))) > 10.0)
            }
        }
    }

    // -------------------------------------------------------------------------
    // 2. QqSign 并发确定性与算法一致性
    // -------------------------------------------------------------------------

    @Test
    fun qqSign_concurrentStressAndReferenceParity() {
        val samplePayload = """{"comm":{"ct":24,"cv":0},"req_0":{"module":"music.musichallSong.PlaySongInfo","method":"GetPlaySongInfo","param":{"songmid":["0039MnYb0qxYhV"]}}}"""
        val expected = QqSign.sign(samplePayload)
        assertTrue("Sign must start with zzc", expected.startsWith("zzc"))
        assertTrue("Sign must be lowercase alphanumeric", expected.all { it in 'a'..'z' || it in '0'..'9' })
        assertTrue("Sign length should be in valid range", expected.length in 35..46)

        val pool = Executors.newFixedThreadPool(8)
        val latch = CountDownLatch(8)
        val mismatch = AtomicInteger(0)
        try {
            repeat(8) {
                pool.submit {
                    try {
                        repeat(1250) {
                            if (QqSign.sign(samplePayload) != expected) {
                                mismatch.incrementAndGet()
                            }
                        }
                    } finally {
                        latch.countDown()
                    }
                }
            }
            assertTrue(latch.await(15, TimeUnit.SECONDS))
            assertEquals("Concurrent QqSign must have 0 mismatches", 0, mismatch.get())
        } finally {
            pool.shutdownNow()
        }
    }

    // -------------------------------------------------------------------------
    // 3. LrcParser 边界回归（同时间戳对唱双行保留、译文精准对齐、万行压力测试）
    // -------------------------------------------------------------------------

    @Test
    fun lrcParser_preservesDuplicateTimestampsSortsAndHandlesLargeStress() {
        val lrc = """
            [00:15.50]后一句先出现
            [00:12.34]男：同一秒对唱第一句
            [00:12.34]女：同一秒对唱第二句
            [00:05.10][00:25.20]副歌复用行
            [ti:测试标题]
        """.trimIndent()
        val trans = """
            [00:12.35]Duet translation
            [00:25.20]Chorus translation
        """.trimIndent()

        val lines = LrcParser.parse(lrc, trans)
        assertEquals(5, lines.size)
        assertEquals(5100L, lines[0].timeMs)
        assertEquals(12340L, lines[1].timeMs)
        assertEquals(12340L, lines[2].timeMs)
        assertEquals("男：同一秒对唱第一句", lines[1].text)
        assertEquals("女：同一秒对唱第二句", lines[2].text)
        assertEquals("Duet translation", lines[1].translation)
        assertEquals(15500L, lines[3].timeMs)
        assertEquals(25200L, lines[4].timeMs)
        assertEquals("Chorus translation", lines[4].translation)

        // 极限压力：10,000 行超大歌词解析与 50,000 次查找
        val sb = StringBuilder(400_000)
        for (i in 0 until 10_000) {
            val sec = i % 60
            val min = i / 60
            sb.append('[').append(min.toString().padStart(2, '0')).append(':')
                .append(sec.toString().padStart(2, '0')).append(".50]第").append(i).append("行压测歌词\n")
        }
        val huge = LrcParser.parse(sb.toString())
        assertEquals(10_000, huge.size)
        repeat(50_000) { k ->
            val pos = (k % 10_000) * 1000L + 500L
            val idx = LrcParser.findActiveLineIndex(huge, pos, leadMs = 0L)
            assertEquals(k % 10_000, idx)
        }
    }

    // -------------------------------------------------------------------------
    // 4. Mqtt5Codec 半包 / 粘包 / 非法剩余长度异常测试
    // -------------------------------------------------------------------------

    @Test
    fun mqtt5Codec_handlesFragmentedCoalescedAndMalformedFrames() {
        val conn = Mqtt5Codec.encodeConnect(
            clientId = "car_stress_client_001",
            keepAliveSeconds = 30,
            authenticationMethod = "pass",
            userProperties = mapOf("tmeAppID" to "qqmusic", "userID" to "qr_test"),
        )
        val sub = Mqtt5Codec.encodeSubscribe(packetId = 7, topic = "qqmusic/qr/123456")
        val puback = Mqtt5Codec.encodePuback(packetId = 9)
        assertTrue(conn.isNotEmpty() && sub.isNotEmpty() && puback.size == 4)

        // 粘包测试：两个合法包（PINGRESP + PUBACK）拼接 + 尾部半包（PUBLISH 仅发前 3 字节）
        val coalesced = byteArrayOf(
            0xD0.toByte(), 0x00,                   // PINGRESP
            0x40.toByte(), 0x02, 0x00, 0x09,       // PUBACK id=9
            0x30.toByte(), 0x10, 0x00,             // 半包 PUBLISH（声称剩余 16 字节但仅提供 1 字节）
        )
        val res = Mqtt5Codec.decodePackets(coalesced)
        assertEquals("Should decode 2 full packets", 2, res.packets.size)
        assertEquals("Should keep 3 trailing half-packet bytes", 3, res.rest.size)

        // 非法超过 4 字节 varint 剩余长度：必须快速拒绝（抛 IllegalArgumentException）而绝不死循环或 OOM
        val malformed = byteArrayOf(
            0x30.toByte(),
            0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x01,
        )
        var rejected = false
        try {
            Mqtt5Codec.decodePackets(malformed)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("Malformed varint must fail fast with IllegalArgumentException", rejected)
    }

    // -------------------------------------------------------------------------
    // 5. SimpleCookieJar 8 线程并发读写压力测试
    // -------------------------------------------------------------------------

    @Test
    fun simpleCookieJar_concurrentReadWriteStress_noCmeNoLoss() {
        val jar = SimpleCookieJar()
        val pool = Executors.newFixedThreadPool(8)
        val latch = CountDownLatch(8)
        val failed = AtomicBoolean(false)
        try {
            repeat(8) { worker ->
                pool.submit {
                    try {
                        for (i in 0 until 200) {
                            val url = "https://u${worker}.y.qq.com/cgi-bin/musics.fcg".toHttpUrl()
                            val cookie = Cookie.Builder()
                                .name("k_${worker}_${i % 20}")
                                .value("v_${worker}_$i")
                                .domain("y.qq.com")
                                .path("/")
                                .build()
                            jar.saveFromResponse(url, listOf(cookie))
                            val loaded = jar.loadForRequest(url)
                            assertTrue(loaded.isNotEmpty())
                            jar.snapshotFlatMap("qq.com")
                            jar.findCookie("k_${worker}_${i % 20}", "qq.com")
                        }
                    } catch (t: Throwable) {
                        failed.set(true)
                        t.printStackTrace()
                    } finally {
                        latch.countDown()
                    }
                }
            }
            assertTrue(latch.await(15, TimeUnit.SECONDS))
            assertFalse("Concurrent SimpleCookieJar operations threw an exception", failed.get())
            assertEquals("v_0_199", jar.findCookie("k_0_19", "qq.com"))
            jar.clear()
            assertTrue(jar.snapshotFlatMap().isEmpty())
        } finally {
            pool.shutdownNow()
        }
    }

    // -------------------------------------------------------------------------
    // 6. CarPlayCrypto 原生 JCA vs BouncyCastle 一致性 + HapEncryptedChannel 分片压测
    // -------------------------------------------------------------------------

    @Test
    fun carPlayCrypto_nativeMatchesBouncyCastleByteForByteAndStreamsCorrectly() {
        val rng = Random(99887766L)
        val key = ByteArray(32).also { rng.nextBytes(it) }
        val nonce = ByteArray(12).also { rng.nextBytes(it) }
        val aad = byteArrayOf(0x00, 0x04)

        for (size in listOf(0, 1, 15, 64, 1024, 4096)) {
            val plain = ByteArray(size).also { rng.nextBytes(it) }
            val actual = CarPlayCrypto.chacha20Poly1305Encrypt(key, nonce, plain, aad)

            // 独立 BouncyCastle 参考实现逐字节对比
            val bc = ChaCha20Poly1305()
            bc.init(true, AEADParameters(KeyParameter(key), 128, nonce, aad))
            val expected = ByteArray(bc.getOutputSize(plain.size))
            val len1 = bc.processBytes(plain, 0, plain.size, expected, 0)
            bc.doFinal(expected, len1)

            assertArrayEquals("Ciphertext+Tag mismatch for size=$size", expected, actual)

            val decrypted = CarPlayCrypto.chacha20Poly1305Decrypt(key, nonce, actual, aad)
            assertArrayEquals("Decrypted plaintext mismatch for size=$size", plain, decrypted)

            // 篡改 1 bit 必须认证失败
            val tampered = actual.copyOf()
            tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0x01).toByte()
            var authFailed = false
            try {
                CarPlayCrypto.chacha20Poly1305Decrypt(key, nonce, tampered, aad)
            } catch (_: Throwable) {
                authFailed = true
            }
            assertTrue("Tampered ciphertext must fail AEAD auth for size=$size", authFailed)
        }

        // HapEncryptedChannel 流式单字节 + 跨 1024B 大块往返测试
        val c2sKey = ByteArray(32).also { rng.nextBytes(it) }
        val s2cKey = ByteArray(32).also { rng.nextBytes(it) }
        val wireOut = ByteArrayOutputStream()
        val sender = HapEncryptedChannel(ByteArrayInputStream(ByteArray(0)), wireOut, s2cKey, c2sKey)
        val payload = ByteArray(8500).also { rng.nextBytes(it) }
        sender.outputStream.write(payload[0].toInt() and 0xFF) // 单字节写路径
        sender.outputStream.write(payload, 1, payload.size - 1) // 跨多 1024B 块写路径
        sender.outputStream.flush()

        val receiver = HapEncryptedChannel(ByteArrayInputStream(wireOut.toByteArray()), ByteArrayOutputStream(), c2sKey, s2cKey)
        val received = ByteArray(payload.size)
        received[0] = receiver.inputStream.read().toByte() // 单字节读路径
        var off = 1
        while (off < payload.size) {
            val n = receiver.inputStream.read(received, off, minOf(333, payload.size - off))
            assertTrue("Unexpected EOF at $off", n > 0)
            off += n
        }
        assertArrayEquals("HapEncryptedChannel roundtrip payload mismatch", payload, received)
    }

    // -------------------------------------------------------------------------
    // 7. CarPlayVideoDecoder AVCC -> AnnexB 转换、IDR 与参数集识别测试
    // -------------------------------------------------------------------------

    @Test
    fun carPlayVideoDecoder_avccToAnnexBAndSyncDetection() {
        // 构造 H.264 AVCC 帧：[len=4][SPS 0x67...] + [len=3][PPS 0x68...] + [len=5][IDR 0x65...]
        val avcc = byteArrayOf(
            0x00, 0x00, 0x00, 0x04, 0x67, 0x42, 0x00, 0x1E,
            0x00, 0x00, 0x00, 0x03, 0x68, 0xCE.toByte(), 0x3C,
            0x00, 0x00, 0x00, 0x05, 0x65, 0x88.toByte(), 0x84.toByte(), 0x01, 0x02,
        )
        val annexB = CarPlayVideoDecoder.convertAvccToAnnexB(avcc, lengthSize = 4)
        assertTrue(CarPlayVideoDecoder.startsWithAnnexB(annexB))
        assertTrue(CarPlayVideoDecoder.hasParameterSetPrefix(annexB, isHevc = false))
        assertTrue(CarPlayVideoDecoder.isSyncFrame(annexB, isHevc = false))

        // 验证长度前缀被精确替换为 00 00 00 01 且载荷字节无损
        assertEquals(0x01.toByte(), annexB[3])
        assertEquals(0x67.toByte(), annexB[4])
        assertEquals(0x01.toByte(), annexB[11])
        assertEquals(0x68.toByte(), annexB[12])
        assertEquals(0x01.toByte(), annexB[18])
        assertEquals(0x65.toByte(), annexB[19])

        // 非 IDR P 帧（NALU type = 1）
        val pFrame = byteArrayOf(0x00, 0x00, 0x00, 0x04, 0x41, 0x9A.toByte(), 0x22, 0x11)
        val pAnnexB = CarPlayVideoDecoder.convertAvccToAnnexB(pFrame, lengthSize = 4)
        assertFalse(CarPlayVideoDecoder.isSyncFrame(pAnnexB, isHevc = false))
        assertFalse(CarPlayVideoDecoder.hasParameterSetPrefix(pAnnexB, isHevc = false))

        // 截断/长度越界的非法 AVCC 包应整帧拒收（返回空数组）
        val truncatedLegacy = byteArrayOf(
            0x00, 0x00, 0x00, 0x03, 0x67, 0x42, 0x00,
            0x00, 0x00, 0x00, 0x20, 0x65, 0x88.toByte(), // 声明 32B 实际仅剩 2B
        )
        assertEquals(0, CarPlayVideoDecoder.convertAvccToAnnexB(truncatedLegacy, lengthSize = 4).size)
    }

    @Test
    fun carPlayVideoDecoder_inPlaceAvcc4FastPath_handles300ByteAmbiguityAndRejectsTruncated() {
        // 回归 P1-26：首 NALU 长度刚好 300 字节（0x00 0x00 0x01 0x2C），恰好撞上 3 字节 Annex-B 起始码 `00 00 01`
        val nalu1Len = 300 // 0x0000012C
        val nalu2Len = 12
        val h264Avcc = ByteArray(4 + nalu1Len + 4 + nalu2Len)
        // NALU 1: H.264 SPS (type=7 -> 0x67)
        h264Avcc[0] = 0x00
        h264Avcc[1] = 0x00
        h264Avcc[2] = 0x01
        h264Avcc[3] = 0x2C
        h264Avcc[4] = 0x67
        for (i in 1 until nalu1Len) h264Avcc[4 + i] = (i and 0x7F).toByte()
        // NALU 2: H.264 IDR (type=5 -> 0x65)
        val off2 = 4 + nalu1Len
        h264Avcc[off2 + 3] = nalu2Len.toByte()
        h264Avcc[off2 + 4] = 0x65
        for (i in 1 until nalu2Len) h264Avcc[off2 + 4 + i] = (0x50 + i).toByte()

        // 确认旧的 startsWithAnnexB 会对 300B 长度前缀误判，但生产快速路径 convertAvcc4InPlaceAndScan 能精确原地转换
        assertTrue(CarPlayVideoDecoder.startsWithAnnexB(h264Avcc))
        val flags = CarPlayVideoDecoder.convertAvcc4InPlaceAndScan(h264Avcc, isHevc = false, headerSmallFlags = 0)
        assertTrue("Expected non-negative flags, got $flags", flags >= 0)
        assertTrue("Expected SCAN_FLAG_PARAM_SET", (flags and CarPlayVideoDecoder.SCAN_FLAG_PARAM_SET) != 0)
        assertTrue("Expected SCAN_FLAG_SYNC", (flags and CarPlayVideoDecoder.SCAN_FLAG_SYNC) != 0)
        // 两段长度前缀都被精确替换为 00 00 00 01，载荷无损
        assertArrayEquals(byteArrayOf(0, 0, 0, 1), h264Avcc.copyOfRange(0, 4))
        assertEquals(0x67.toByte(), h264Avcc[4])
        assertArrayEquals(byteArrayOf(0, 0, 0, 1), h264Avcc.copyOfRange(off2, off2 + 4))
        assertEquals(0x65.toByte(), h264Avcc[off2 + 4])
        assertEquals((0x50 + nalu2Len - 1).toByte(), h264Avcc[off2 + 4 + nalu2Len - 1])

        // HEVC VPS (type=32 -> 0x40) + IDR_W_RADL (type=19 -> 0x26)
        val hevcAvcc = byteArrayOf(
            0x00, 0x00, 0x00, 0x04, 0x40, 0x01, 0x0C, 0x01,
            0x00, 0x00, 0x00, 0x05, 0x26, 0x01, 0xAF.toByte(), 0x11, 0x22,
        )
        val hevcFlags = CarPlayVideoDecoder.convertAvcc4InPlaceAndScan(hevcAvcc, isHevc = true, headerSmallFlags = 0)
        assertTrue(hevcFlags >= 0)
        assertTrue((hevcFlags and CarPlayVideoDecoder.SCAN_FLAG_PARAM_SET) != 0)
        assertTrue((hevcFlags and CarPlayVideoDecoder.SCAN_FLAG_SYNC) != 0)

        // 截断包：第 1 个 NALU 合法，第 2 个 NALU 越界；必须返回 -1 且不得篡改原数组任何字节
        val badAvcc = byteArrayOf(
            0x00, 0x00, 0x00, 0x04, 0x67, 0x42, 0x00, 0x1E,
            0x00, 0x00, 0x00, 0x40, 0x65, 0x88.toByte(),
        )
        val snapshotBefore = badAvcc.copyOf()
        assertEquals(-1, CarPlayVideoDecoder.convertAvcc4InPlaceAndScan(badAvcc, isHevc = false, headerSmallFlags = 0))
        assertArrayEquals("Rejected malformed AVCC4 packet must remain untouched", snapshotBefore, badAvcc)
    }

    @Suppress("DEPRECATION")
    @Test
    fun appMemoryCacheRegistry_multiHostIndependentUnregister_doesNotOverwrite() {
        val hostATrims = AtomicInteger(0)
        val hostBTrims = AtomicInteger(0)
        val unregisterA = AppMemoryCacheRegistry.register(
            name = "test_multi_host_tabs",
            isImageCache = false,
            uniquePerRegistration = true,
            trimToFraction = { hostATrims.incrementAndGet() },
            clearAll = {},
        )
        val unregisterB = AppMemoryCacheRegistry.register(
            name = "test_multi_host_tabs",
            isImageCache = false,
            uniquePerRegistration = true,
            trimToFraction = { hostBTrims.incrementAndGet() },
            clearAll = {},
        )
        try {
            AppMemoryCacheRegistry.trimForLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
            assertEquals(1, hostATrims.get())
            assertEquals(1, hostBTrims.get())

            // 注销宿主 A 后，宿主 B 仍独立受管，宿主 A 不再收到回调
            unregisterA()
            AppMemoryCacheRegistry.trimForLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
            assertEquals(1, hostATrims.get())
            assertEquals(2, hostBTrims.get())
        } finally {
            unregisterA()
            unregisterB()
        }
    }

    @Test
    fun embeddedCarPlayUiState_isReadinessDetermined_threeStateGuard() {
        // 回归 P1-23：配置未加载完成前，isReadinessDetermined 必须为 false，避免把首选 CarPlay 误降级回原生地图
        val cold = EmbeddedCarPlayUiState(configLoaded = false, environmentProbed = false)
        assertFalse(cold.isReadinessDetermined)

        val configOnly = EmbeddedCarPlayUiState(configLoaded = true, environmentProbed = false)
        assertTrue(configOnly.isReadinessDetermined)

        val enabledButUnprobed = EmbeddedCarPlayUiState(
            config = com.qqmusic.car.carplay.EmbeddedCarPlayConfig(enabled = true),
            configLoaded = true,
            environmentProbed = false,
        )
        assertFalse(enabledButUnprobed.isReadinessDetermined)

        val enabledAndProbed = enabledButUnprobed.copy(environmentProbed = true)
        assertTrue(enabledAndProbed.isReadinessDetermined)
    }

    // -------------------------------------------------------------------------
    // 8. DynamicLruCacheEvictor AB-BA 死锁极限压测
    // -------------------------------------------------------------------------

    @Test
    fun dynamicLruCacheEvictor_concurrentEvictNowAndCallbacks_noDeadlock() {
        val evictor = DynamicLruCacheEvictor(initialMaxBytes = 16L * 1024L * 1024L)
        val fakeCacheLock = Any()
        val removedCount = AtomicInteger(0)

        // 用动态代理模拟 SimpleCache 内部锁（removeSpan 内反向同步回调 evictor.onSpanRemoved）
        val cacheInterface = androidx.media3.datasource.cache.Cache::class.java
        lateinit var proxyCache: androidx.media3.datasource.cache.Cache
        proxyCache = Proxy.newProxyInstance(
            cacheInterface.classLoader,
            arrayOf(cacheInterface),
        ) { _, method, args ->
            when (method.name) {
                "removeSpan" -> {
                    val span = args!![0] as androidx.media3.datasource.cache.CacheSpan
                    synchronized(fakeCacheLock) {
                        evictor.onSpanRemoved(proxyCache, span)
                        removedCount.incrementAndGet()
                    }
                    Unit
                }
                else -> null
            }
        } as androidx.media3.datasource.cache.Cache

        val pool = Executors.newFixedThreadPool(8)
        val latch = CountDownLatch(8)
        val error = AtomicBoolean(false)
        try {
            // 4 个线程模拟 SimpleCache 持 fakeCacheLock 后触发 onSpanAdded/onSpanTouched
            repeat(4) { worker ->
                pool.submit {
                    try {
                        for (i in 0 until 200) {
                            val span = androidx.media3.datasource.cache.CacheSpan(
                                "song_${worker}_$i",
                                0L,
                                2L * 1024L * 1024L,
                                System.nanoTime() + i,
                                null,
                            )
                            synchronized(fakeCacheLock) {
                                evictor.onSpanAdded(proxyCache, span)
                            }
                        }
                    } catch (t: Throwable) {
                        error.set(true)
                        t.printStackTrace()
                    } finally {
                        latch.countDown()
                    }
                }
            }
            // 4 个线程同时从外部频繁调用 evictNow(proxyCache)（旧实现必然在此发生 AB-BA 死锁！）
            repeat(4) {
                pool.submit {
                    try {
                        repeat(150) {
                            evictor.evictNow(proxyCache)
                        }
                    } catch (t: Throwable) {
                        error.set(true)
                        t.printStackTrace()
                    } finally {
                        latch.countDown()
                    }
                }
            }
            val finished = latch.await(8, TimeUnit.SECONDS)
            assertTrue("AB-BA deadlock detected in DynamicLruCacheEvictor!", finished)
            assertFalse("Unexpected exception during concurrent cache eviction", error.get())
            assertTrue("Should have evicted oversized spans", removedCount.get() > 0)
        } finally {
            pool.shutdownNow()
        }
    }

    // -------------------------------------------------------------------------
    // 9. FormatUtils 统一工具边界测试
    // -------------------------------------------------------------------------

    @Test
    fun formatUtils_hexDurationSizeAndArtistSplit() {
        assertEquals("000aff", FormatUtils.bytesToHex(byteArrayOf(0x00, 0x0A, 0xFF.toByte())))
        assertEquals("000AFF", FormatUtils.bytesToHex(byteArrayOf(0x00, 0x0A, 0xFF.toByte()), uppercase = true))
        assertEquals("00:00", FormatUtils.formatDurationMs(-500L))
        assertEquals("03:45", FormatUtils.formatDurationMs(225_000L))
        assertEquals("1:02:03", FormatUtils.formatDurationMs(3_723_000L))
        assertEquals("0 B", FormatUtils.formatByteSize(0L))
        assertEquals("2.0 MB", FormatUtils.formatByteSize(2L * 1024L * 1024L))
        assertEquals(
            listOf("周杰伦", "方文山", "温岚"),
            FormatUtils.splitArtistCandidates("周杰伦 / 方文山 feat. 温岚、周杰伦"),
        )
        assertNotEquals(emptyList<String>(), FormatUtils.splitArtistCandidates("陈奕迅"))
    }
}
