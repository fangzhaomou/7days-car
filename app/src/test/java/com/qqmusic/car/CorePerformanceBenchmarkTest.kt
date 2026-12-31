package com.qqmusic.car

import com.qqmusic.car.data.LrcParser
import com.qqmusic.car.data.Mqtt5Codec
import com.qqmusic.car.data.QqSign
import com.qqmusic.car.data.SessionState
import com.qqmusic.car.spatial.PreSpatial48kResamplerProcessor
import com.qqmusic.car.spatial.SpatialConfig
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.SpatialProfile
import com.qqmusic.car.spatial.StftSpatialEngine
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/**
 * 确定性核心引擎微基准测试（同等输入与迭代次数，供基线与各重构轮次实测对比）。
 */
class CorePerformanceBenchmarkTest {

    @Test
    fun runCoreEngineMicroBenchmarks() {
        val results = LinkedHashMap<String, Double>()

        // 1. StftSpatialEngine 7.1.2 (10ch) 处理 10.67s @ 48kHz (2000 hops)
        run {
            val layout = SpatialLayout.SURROUND_7_1_2
            val engine = StftSpatialEngine(48_000, layout)
            val cfg = SpatialConfig(profile = SpatialProfile.DRIVER, stftOutputGainDb = -12f)
            val blockFrames = 1024
            val inBuf = ByteBuffer.allocateDirect(blockFrames * 2 * 2).order(ByteOrder.nativeOrder())
            for (i in 0 until blockFrames) {
                inBuf.putShort((sin(2.0 * PI * 320.0 * i / 48_000.0) * 18000.0).toInt().toShort())
                inBuf.putShort((sin(2.0 * PI * 520.0 * i / 48_000.0) * 18000.0).toInt().toShort())
            }
            val outBuf = ByteBuffer.allocateDirect((blockFrames + 512) * layout.channelCount * 2)
                .order(ByteOrder.nativeOrder())

            repeat(50) {
                inBuf.rewind(); outBuf.clear()
                engine.processPcm(inBuf, 2, StftSpatialEngine.InputPcmFormat.PCM_16, cfg, outBuf)
            }
            val t0 = System.nanoTime()
            var totalBytes = 0L
            repeat(500) { // 500 * 1024 = 512,000 frames = 10.667s audio
                inBuf.rewind(); outBuf.clear()
                totalBytes += engine.processPcm(inBuf, 2, StftSpatialEngine.InputPcmFormat.PCM_16, cfg, outBuf)
            }
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
            assertTrue(totalBytes > 0L)
            results["stft_712_10s_ms"] = elapsedMs
            results["stft_712_realtime_x"] = (10_666.67 / elapsedMs)
        }

        // 2. LrcParser.parse 2000行双语歌词 × 60次
        run {
            val sb = StringBuilder(128 * 1024)
            val transSb = StringBuilder(128 * 1024)
            for (i in 0 until 2_000) {
                val secTotal = i * 2
                val m = secTotal / 60
                val s = secTotal % 60
                sb.append("[%02d:%02d.00]Lyrics line number %d with content\n".format(m, s, i))
                transSb.append("[%02d:%02d.15]双语译文第 %d 行歌词内容\n".format(m, s, i))
            }
            val rawLrc = sb.toString()
            val rawTrans = transSb.toString()

            repeat(10) { LrcParser.parse(rawLrc, rawTrans) }
            val t0 = System.nanoTime()
            var sink = 0
            repeat(60) {
                sink += LrcParser.parse(rawLrc, rawTrans).size
            }
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
            assertTrue(sink == 120_000)
            results["lrc_parse_2000x60_ms"] = elapsedMs

            // 3. LrcParser.findActiveLineIndex 2000行 × 2,000,000 次二分查询
            val parsed = LrcParser.parse(rawLrc, rawTrans)
            repeat(50_000) { LrcParser.findActiveLineIndex(parsed, (it % 4000) * 1000L) }
            val t1 = System.nanoTime()
            var idxSink = 0L
            for (i in 0 until 2_000_000) {
                idxSink += LrcParser.findActiveLineIndex(parsed, (i % 4000) * 1000L)
            }
            val findMs = (System.nanoTime() - t1) / 1_000_000.0
            assertTrue(idxSink != 0L)
            results["lrc_find_2m_ms"] = findMs
        }

        // 4. QqSign.sign 20,000次
        run {
            val payload = """{"comm":{"ct":24,"cv":0,"uin":123456789},"req_0":{"module":"music.vkey.GetVkey","method":"CgiGetVkey","param":{"guid":"abcdef1234567890","songmid":["001abcDEF001"],"songtype":[0],"uin":"123456789"}}}"""
            repeat(1_000) { QqSign.sign(payload) }
            val t0 = System.nanoTime()
            var sink = 0
            repeat(20_000) {
                sink += QqSign.sign(payload).length
            }
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
            assertTrue(sink > 0)
            results["qqsign_20k_ms"] = elapsedMs
        }

        // 5. Mqtt5Codec 编解码 50,000次
        run {
            val props = linkedMapOf(
                "tmeAppID" to "qqmusic",
                "business" to "management",
                "hashTag" to "qr_abcdef1234567890",
                "clientTag" to "management.user",
                "userID" to "qr_abcdef1234567890",
            )
            val samplePublish = buildSamplePublishPacket("management.qrcode_login/qr_abcdef1234567890", """{"token":"abc1234567890","uin":"10001"}""")
            repeat(2_000) {
                Mqtt5Codec.encodeConnect("cid_123456789", 45, "pass", props)
                Mqtt5Codec.decodePackets(samplePublish)
            }
            val t0 = System.nanoTime()
            var sink = 0
            repeat(50_000) {
                sink += Mqtt5Codec.encodeConnect("cid_123456789", 45, "pass", props).size
                sink += Mqtt5Codec.decodePackets(samplePublish).packets.size
            }
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
            assertTrue(sink > 0)
            results["mqtt5_codec_50k_ms"] = elapsedMs
        }

        // 6. SessionState.cookieHeader 200,000次
        run {
            val session = SessionState(
                guid = "1234567890abcdef1234567890abcdef",
                uin = "1000000000",
                qmKeyst = "Q_H_L_63k3N8s9a0b1c2d3e4f5g6h7i8j9k0",
                cookies = mapOf(
                    "psrf_qqopenid" to "ABCDEF1234567890",
                    "psrf_qqaccess_token" to "TOKEN1234567890",
                    "tmeLoginType" to "6",
                    "euin" to "oK6kowS57i4q",
                ),
            )
            repeat(5_000) { session.cookieHeader() }
            val t0 = System.nanoTime()
            var sink = 0L
            repeat(200_000) {
                sink += session.cookieHeader().length
            }
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
            assertTrue(sink > 0L)
            results["session_cookie_200k_ms"] = elapsedMs
        }

        val json = buildString {
            appendLine("{")
            val entries = results.entries.toList()
            entries.forEachIndexed { idx, (k, v) ->
                val comma = if (idx < entries.lastIndex) "," else ""
                appendLine("  \"$k\": ${"%.3f".format(v)}$comma")
            }
            appendLine("}")
        }
        println("BENCHMARK_JSON_START\n$json\nBENCHMARK_JSON_END")
        val outPath = System.getProperty("bench.out")
        if (!outPath.isNullOrBlank()) {
            File(outPath).apply { parentFile?.mkdirs() }.writeText(json)
        }
    }

    private fun buildSamplePublishPacket(topic: String, payload: String): ByteArray {
        val topicBytes = topic.toByteArray(Charsets.UTF_8)
        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
        val propKey = "type".toByteArray(Charsets.UTF_8)
        val propVal = "cookies".toByteArray(Charsets.UTF_8)
        val propLen = 1 + 2 + propKey.size + 2 + propVal.size
        val remLen = 2 + topicBytes.size + 1 + propLen + payloadBytes.size
        val out = java.io.ByteArrayOutputStream(remLen + 4)
        out.write(0x30) // PUBLISH QoS 0
        var x = remLen
        do {
            var b = x and 0x7F
            x = x ushr 7
            if (x > 0) b = b or 0x80
            out.write(b)
        } while (x > 0)
        out.write((topicBytes.size ushr 8) and 0xFF)
        out.write(topicBytes.size and 0xFF)
        out.write(topicBytes)
        out.write(propLen)
        out.write(0x26)
        out.write((propKey.size ushr 8) and 0xFF)
        out.write(propKey.size and 0xFF)
        out.write(propKey)
        out.write((propVal.size ushr 8) and 0xFF)
        out.write(propVal.size and 0xFF)
        out.write(propVal)
        out.write(payloadBytes)
        return out.toByteArray()
    }
}
