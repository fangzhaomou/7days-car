package com.qqmusic.car.carplay

import android.media.AudioAttributes
import com.qqmusic.car.carplay.audio.AudioRoutingConfig
import com.qqmusic.car.carplay.audio.CarPlayAudioCodec
import com.qqmusic.car.carplay.audio.CarPlayAudioFormats
import com.qqmusic.car.carplay.audio.CarPlayAudioRouter
import com.qqmusic.car.carplay.audio.CarPlayAudioStreamManager
import com.qqmusic.car.carplay.audio.CarPlayNowPlayingDelta
import com.qqmusic.car.carplay.audio.CarPlayNowPlayingState
import com.qqmusic.car.carplay.audio.CarPlayPlaybackStatus
import com.qqmusic.car.carplay.audio.CarPlaySrtpCrypto
import com.qqmusic.car.carplay.audio.HeadrestTrackKey
import com.qqmusic.car.carplay.audio.MusicCoexistPolicy
import com.qqmusic.car.carplay.audio.NaviAudioRoute
import com.qqmusic.car.carplay.audio.StreamFocusCategory
import com.qqmusic.car.carplay.audio.pickCarPlayFallbackCoverUrl
import com.qqmusic.car.data.Song
import com.qqmusic.car.carplay.crypto.CarPlayCrypto
import com.qqmusic.car.carplay.hid.CarPlayHidTouch
import com.qqmusic.car.carplay.hid.CarPlayMediaKey
import com.qqmusic.car.carplay.iap2.CarPlayIap2OverWifiSession
import com.qqmusic.car.carplay.iap2.Iap2BluetoothEngine
import com.qqmusic.car.carplay.iap2.Iap2Codec
import com.qqmusic.car.carplay.iap2.Iap2MfiProvider
import com.qqmusic.car.carplay.iap2.Iap2Stage
import com.qqmusic.car.carplay.protocol.BinaryPlist
import com.qqmusic.car.carplay.rtsp.CarPlayEventChannel
import com.qqmusic.car.carplay.rtsp.CarPlayInfoBuilder
import com.qqmusic.car.carplay.rtsp.DisplayPreset
import com.qqmusic.car.carplay.rtsp.RtspSessionState
import com.qqmusic.car.carplay.video.CarPlayVideoDecoder
import com.qqmusic.car.carplay.video.VideoStats
import com.qqmusic.car.carplay.wifi.SoftApController
import com.qqmusic.car.carplay.wifi.SoftApInfo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

class EmbeddedCarPlayProtocolAndStateTest {

    @Test
    fun readinessRequiresMfiOemDisabledAndMasterSwitch() {
        val allMissing = evaluateEmbeddedCarPlayReadiness(
            masterEnabled = false,
            mfiReady = false,
            oemCarPlayInstalled = true,
            oemCarPlayEnabled = true,
        )
        assertFalse(allMissing.isReady)
        assertEquals(3, allMissing.missingReasons.size)

        val oemStillEnabled = evaluateEmbeddedCarPlayReadiness(
            masterEnabled = true,
            mfiReady = true,
            oemCarPlayInstalled = true,
            oemCarPlayEnabled = true,
        )
        assertFalse(oemStillEnabled.isReady)
        assertFalse(oemStillEnabled.oemConflictCleared)
        assertEquals(1, oemStillEnabled.missingReasons.size)

        val allReadyOnLynk = evaluateEmbeddedCarPlayReadiness(
            masterEnabled = true,
            mfiReady = true,
            oemCarPlayInstalled = true,
            oemCarPlayEnabled = false,
        )
        assertTrue(allReadyOnLynk.isReady)
        assertTrue(allReadyOnLynk.missingReasons.isEmpty())

        val noOemInstalled = evaluateEmbeddedCarPlayReadiness(
            masterEnabled = true,
            mfiReady = true,
            oemCarPlayInstalled = false,
            oemCarPlayEnabled = null,
        )
        assertTrue(noOemInstalled.isReady)
        assertTrue(noOemInstalled.oemConflictCleared)
    }

    @Test
    fun connectionIsOnlyConfirmedWhenControlAndVideoAreReady() {
        val baseConfigured = EmbeddedCarPlayUiState(
            config = EmbeddedCarPlayConfig(enabled = true),
            mfiReady = true,
            oemCarPlayInstalled = true,
            oemCarPlayEnabled = false,
            serviceRunning = true,
            softApInfo = SoftApInfo(
                iface = "wlan1",
                ssid = "LynkCarPlay_1234",
                passphrase = "test-passphrase-16",
                channel = 149,
                freqMhz = 5745,
                bssid = "02:00:00:00:00:01",
                ipv4 = "192.168.43.1",
                ipv6LinkLocal = "fe80::1",
            ),
        )

        // 仅拉起热点与蓝牙等待时，不应判定为已连接
        assertFalse(baseConfigured.isCarPlayConnected)
        assertEquals(EmbeddedCarPlayConnectionStage.WAITING_PHONE, baseConfigured.connectionStage)

        // 仅蓝牙认证/Wi-Fi 凭据下发完成时，仍处于握手态，不应提前提醒
        val handshaking = baseConfigured.copy(iap2Stage = Iap2Stage.WIFI_HANDOFF_SENT)
        assertFalse(handshaking.isCarPlayConnected)
        assertEquals(EmbeddedCarPlayConnectionStage.HANDSHAKING, handshaking.connectionStage)

        // 仅控制面 TCP 连入但视频流 110 未就绪时，仍处于握手态
        val ctrlOnly = handshaking.copy(
            rtspSession = RtspSessionState(controlConnected = true, encrypted = true, videoStreamReady = false),
        )
        assertFalse(ctrlOnly.isCarPlayConnected)
        assertEquals(EmbeddedCarPlayConnectionStage.HANDSHAKING, ctrlOnly.connectionStage)

        // 控制面在线且视频流 110 已建好 -> 正式确认 CarPlay 已连接！
        val connected = ctrlOnly.copy(
            rtspSession = RtspSessionState(controlConnected = true, encrypted = true, videoStreamReady = true),
            videoStats = VideoStats(active = true, width = 1632, height = 1440, fps = 60, totalFrames = 1L),
        )
        assertTrue(connected.isCarPlayConnected)
        assertEquals(EmbeddedCarPlayConnectionStage.CONNECTED, connected.connectionStage)
    }

    @Test
    fun infoPlistMatchesLynkOemInvariantsAndAudioCoexistConfig() {
        val pubKey = ByteArray(32) { it.toByte() }
        val encoded = CarPlayInfoBuilder.buildInfoPlist(
            preset = DisplayPreset.SPLIT_1632x1344,
            deviceMac = "02:00:00:00:00:01",
            bluetoothMac = "02:00:00:00:00:02",
            pairingUuid = "11111111-2222-3333-4444-555555555555",
            ed25519PubKey32 = pubKey,
            keepHeadUnitMainAudio = true,
        )
        val decoded = BinaryPlist.decodeDict(encoded)
        assertNotNull(decoded)
        assertEquals("1.0", decoded!!["protocolVersion"])
        assertEquals(CarPlayInfoBuilder.OEM_CARPLAY_FEATURES, (decoded["features"] as Number).toLong())

        @Suppress("UNCHECKED_CAST")
        val displays = decoded["displays"] as List<Map<String, Any?>>
        assertEquals(110, (displays[0]["type"] as Number).toInt())
        assertEquals(1632, (displays[0]["widthPixels"] as Number).toInt())
        assertEquals(1344, (displays[0]["heightPixels"] as Number).toInt())

        @Suppress("UNCHECKED_CAST")
        val modes = decoded["modes"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val initialOwners = modes["initialPermanentEntity"] as List<Map<String, Any?>>
        val mainScreenOwner = initialOwners.first { (it["resourceID"] as Number).toInt() == 1 }
        assertEquals(1, (mainScreenOwner["permanentEntity"] as Number).toInt())
        assertEquals(CarPlayInfoBuilder.CONSTRAINT_ANYTIME, (mainScreenOwner["takeConstraint"] as Number).toInt())
        assertEquals(CarPlayInfoBuilder.CONSTRAINT_ANYTIME, (mainScreenOwner["borrowConstraint"] as Number).toInt())

        val mainAudioOwner = initialOwners.first { (it["resourceID"] as Number).toInt() == 2 }
        assertEquals(2, (mainAudioOwner["permanentEntity"] as Number).toInt())
        // 关键回归防线：不得将 borrowConstraint 锁死为 1000(Never)，否则 iOS 导航播报会回落手机外放
        assertEquals(CarPlayInfoBuilder.CONSTRAINT_USER_INITIATED, (mainAudioOwner["takeConstraint"] as Number).toInt())
        assertEquals(CarPlayInfoBuilder.CONSTRAINT_ANYTIME, (mainAudioOwner["borrowConstraint"] as Number).toInt())

        // 校验无线 CarPlay 导航/提示/媒体音频格式已包含原厂 OPUS / AAC-LC 压缩编码与 type=101 compatibility
        @Suppress("UNCHECKED_CAST")
        val audioFormats = decoded["audioFormats"] as List<Map<String, Any?>>
        val altDefault = audioFormats.first { (it["type"] as Number).toInt() == 101 && it["audioType"] == "default" }
        val altCompat = audioFormats.first { (it["type"] as Number).toInt() == 101 && it["audioType"] == "compatibility" }
        val mainAlert = audioFormats.first { (it["type"] as Number).toInt() == 100 && it["audioType"] == "alert" }
        val mainMedia = audioFormats.first { (it["type"] as Number).toInt() == 100 && it["audioType"] == "media" }
        assertTrue(((altDefault["audioOutputFormats"] as Number).toLong() and CarPlayAudioFormats.OPUS_48K_MONO) != 0L)
        assertTrue(((altCompat["audioOutputFormats"] as Number).toLong() and CarPlayAudioFormats.OPUS_48K_MONO) != 0L)
        assertTrue(((mainAlert["audioOutputFormats"] as Number).toLong() and CarPlayAudioFormats.OPUS_48K_MONO) != 0L)
        assertTrue(((mainMedia["audioOutputFormats"] as Number).toLong() and CarPlayAudioFormats.AAC_LC_48K_STEREO) != 0L)

        // 校验 audioLatencies 每条均包含原厂必需的 sr / ss / ch 字段
        @Suppress("UNCHECKED_CAST")
        val latencies = decoded["audioLatencies"] as List<Map<String, Any?>>
        assertTrue(latencies.any {
            (it["type"] as Number).toInt() == 101 &&
                it["audioType"] == "default" &&
                (it["sr"] as Number).toInt() == 48_000 &&
                (it["ss"] as Number).toInt() == 16 &&
                (it["ch"] as Number).toInt() == 1
        })
        assertTrue(latencies.all { it.containsKey("sr") && it.containsKey("ss") && it.containsKey("ch") })
    }

    @Test
    fun infoPlistIncludesMedia102FullLatenciesConsistentModesAndOpusUplinkFallback() {
        val pubKey = ByteArray(32) { it.toByte() }
        // 1. keepHeadUnitMainAudio = false 且无 OPUS 编码器
        val encoded = CarPlayInfoBuilder.buildInfoPlist(
            preset = DisplayPreset.SPLIT_1632x1344,
            deviceMac = "02:00:00:00:00:01",
            bluetoothMac = "02:00:00:00:00:02",
            pairingUuid = "11111111-2222-3333-4444-555555555555",
            ed25519PubKey32 = pubKey,
            keepHeadUnitMainAudio = false,
            opusUplinkSupported = false,
        )
        val decoded = BinaryPlist.decodeDict(encoded)!!

        // 验证 modes.resources 不再包含自相矛盾的 resourceID=2，MainAudio 归属统一由 initialPermanentEntity 声明
        @Suppress("UNCHECKED_CAST")
        val modes = decoded["modes"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val resources = modes["resources"] as List<Map<String, Any?>>
        assertTrue(resources.any { (it["resourceID"] as Number).toInt() == 1 })
        assertFalse(resources.any { (it["resourceID"] as Number).toInt() == 2 })
        @Suppress("UNCHECKED_CAST")
        val initialOwners = modes["initialPermanentEntity"] as List<Map<String, Any?>>
        val mainAudioOwner = initialOwners.first { (it["resourceID"] as Number).toInt() == 2 }
        assertEquals(1, (mainAudioOwner["permanentEntity"] as Number).toInt())

        // 验证无线高延迟媒体通道 type=102 "media" 已宣告，且 44.1k/48k latencies 齐全
        @Suppress("UNCHECKED_CAST")
        val audioFormats = decoded["audioFormats"] as List<Map<String, Any?>>
        val media102 = audioFormats.first { (it["type"] as Number).toInt() == 102 && it["audioType"] == "media" }
        assertTrue(((media102["audioOutputFormats"] as Number).toLong() and CarPlayAudioFormats.AAC_LC_48K_STEREO) != 0L)

        // 验证无 OPUS 编码器时，双向流上行 audioInputFormats 自动回落 PCM，而导航/提示音下行仍保留 OPUS 48k
        val opusMask = CarPlayAudioFormats.OPUS_16K_MONO or
            CarPlayAudioFormats.OPUS_24K_MONO or
            CarPlayAudioFormats.OPUS_48K_MONO
        for (biDirType in listOf("default", "telephony", "speechRecognition")) {
            val entry = audioFormats.first { (it["type"] as Number).toInt() == 100 && it["audioType"] == biDirType }
            val inMask = (entry["audioInputFormats"] as Number).toLong()
            assertEquals("上行 $biDirType 在无 Opus 编码器时不应宣告 OPUS", 0L, inMask and opusMask)
            assertTrue("上行 $biDirType 必须保留 PCM 兜底", inMask != 0L)
        }
        val alt101 = audioFormats.first { (it["type"] as Number).toInt() == 101 && it["audioType"] == "default" }
        assertTrue(((alt101["audioOutputFormats"] as Number).toLong() and CarPlayAudioFormats.OPUS_48K_MONO) != 0L)

        @Suppress("UNCHECKED_CAST")
        val latencies = decoded["audioLatencies"] as List<Map<String, Any?>>
        assertTrue(latencies.any { (it["type"] as Number).toInt() == 101 && (it["sr"] as Number).toInt() == 44_100 })
        assertTrue(latencies.any { (it["type"] as Number).toInt() == 101 && (it["sr"] as Number).toInt() == 48_000 })
        assertTrue(latencies.any { (it["type"] as Number).toInt() == 102 && it["audioType"] == "media" && (it["sr"] as Number).toInt() == 44_100 })
        assertTrue(latencies.any { (it["type"] as Number).toInt() == 102 && it["audioType"] == "media" && (it["sr"] as Number).toInt() == 48_000 })
    }

    @Test
    fun ctFallbackMonoStereoExpansionTeardownValidationAndRtpDedup() {
        // 1. 旧版 iOS 缺省 audioFormat 仅传 ct/sr/ch 兜底推导
        assertEquals(
            CarPlayAudioFormats.OPUS_48K_MONO,
            CarPlayAudioFormats.resolveFormatMask(CarPlayAudioFormats.OPUS_48K_MONO, compressionType = 1, sampleRate = 16_000, channels = 1),
        )
        assertEquals(
            CarPlayAudioFormats.OPUS_48K_MONO,
            CarPlayAudioFormats.resolveFormatMask(null, compressionType = 32, sampleRate = 48_000, channels = 1),
        )
        assertEquals(
            CarPlayAudioFormats.OPUS_24K_MONO,
            CarPlayAudioFormats.resolveFormatMask(0L, compressionType = 32, sampleRate = 24_000, channels = 1),
        )
        assertEquals(
            CarPlayAudioFormats.AAC_ELD_24K_MONO,
            CarPlayAudioFormats.resolveFormatMask(null, compressionType = 8, sampleRate = 24_000, channels = 1),
        )
        assertEquals(
            CarPlayAudioFormats.AAC_LC_44K_STEREO,
            CarPlayAudioFormats.resolveFormatMask(null, compressionType = 4, sampleRate = 44_100, channels = 2),
        )
        assertEquals(
            CarPlayAudioFormats.PCM_48K_16B_MONO,
            CarPlayAudioFormats.resolveFormatMask(null, compressionType = 1, sampleRate = 48_000, channels = 1),
        )

        // 2. 单声道 PCM16 对称展开为 L=R 双声道（匹配领克 bus1_system_sound_out）+ scratch 零分配复用
        val mono = byteArrayOf(0x11, 0x22, 0x33, 0x44)
        val scratch = ByteArray(16)
        val (expanded, len) = CarPlayAudioFormats.expandMonoPcm16ToStereo(mono, mono.size, scratch)
        assertTrue(expanded === scratch)
        assertEquals(8, len)
        assertArrayEquals(
            byteArrayOf(0x11, 0x22, 0x11, 0x22, 0x33, 0x44, 0x33, 0x44),
            expanded.copyOf(len),
        )
        // 奇数残字节向下偶对齐
        val (_, oddLen) = CarPlayAudioFormats.expandMonoPcm16ToStereo(byteArrayOf(1, 2, 3), 3)
        assertEquals(4, oddLen)

        // 3. TEARDOWN streamConnectionID + 会话防误杀校验
        assertTrue(CarPlayAudioStreamManager.shouldTeardownStream(10L, 1001L, 10L, 1001L))
        assertTrue(CarPlayAudioStreamManager.shouldTeardownStream(10L, 1001L, 10L, null))
        assertFalse(CarPlayAudioStreamManager.shouldTeardownStream(10L, 1001L, 9L, 1001L))
        assertFalse(CarPlayAudioStreamManager.shouldTeardownStream(10L, 1002L, 10L, 1001L))

        // 4. RTP 重复包去重校验
        assertFalse(CarPlayAudioStreamManager.isDuplicateRtpPacket(false, 42, 9600L, 42, 9600L))
        assertTrue(CarPlayAudioStreamManager.isDuplicateRtpPacket(true, 42, 9600L, 42, 9600L))
        assertFalse(CarPlayAudioStreamManager.isDuplicateRtpPacket(true, 42, 9600L, 43, 9600L))
        assertFalse(CarPlayAudioStreamManager.isDuplicateRtpPacket(true, 42, 9600L, 42, 10560L))
    }

    @Test
    fun wirelessOpusHeadAacEldCsdAndStreamClassificationProtectHeadrestNavi() {
        // 1. 19 字节 RFC 7845 OpusHead 校验
        val head48 = CarPlayAudioFormats.buildOpusHead(sampleRate = 48_000, channels = 1, preSkip = 0)
        assertEquals(19, head48.size)
        assertEquals("OpusHead", String(head48, 0, 8, StandardCharsets.US_ASCII))
        assertEquals(1, head48[8].toInt())
        assertEquals(1, head48[9].toInt())
        assertEquals(0, head48[10].toInt())
        assertEquals(0, head48[11].toInt())
        // 48000 = 0x0000BB80 little-endian -> 80 BB 00 00
        assertEquals(0x80.toByte(), head48[12])
        assertEquals(0xBB.toByte(), head48[13])
        assertEquals(0x00.toByte(), head48[14])
        assertEquals(0x00.toByte(), head48[15])

        // 2. AAC-ELD 480-sample 4B csd-0 逐字节对齐领克原厂 CNativeCodec::openAacEldDecode
        assertArrayEquals(
            byteArrayOf(0xF8.toByte(), 0xE6.toByte(), 0x30, 0x00),
            CarPlayAudioFormats.buildAacAudioSpecificConfig(isEld = true, sampleRate = 48_000, channels = 1),
        )
        assertArrayEquals(
            byteArrayOf(0xF8.toByte(), 0xEC.toByte(), 0x30, 0x00),
            CarPlayAudioFormats.buildAacAudioSpecificConfig(isEld = true, sampleRate = 24_000, channels = 1),
        )
        assertArrayEquals(
            byteArrayOf(0xF8.toByte(), 0xF0.toByte(), 0x30, 0x00),
            CarPlayAudioFormats.buildAacAudioSpecificConfig(isEld = true, sampleRate = 16_000, channels = 1),
        )

        // 3. 流分类回归校验：导航 AltAudio(101)、alert(100)、default(100) 均直通头枕绝不被静音丢弃
        val headUnitPriorityCfg = AudioRoutingConfig(allowCarPlayMediaPlayback = false)
        val opus48 = CarPlayAudioFormats.parse(CarPlayAudioFormats.OPUS_48K_MONO)
        val opus24 = CarPlayAudioFormats.parse(CarPlayAudioFormats.OPUS_24K_MONO)
        val aac48 = CarPlayAudioFormats.parse(CarPlayAudioFormats.AAC_LC_48K_STEREO)

        val alt101 = CarPlayAudioStreamManager.classifyStream(101, "default", opus48, headUnitPriorityCfg)
        assertTrue(alt101.isNavOrAlert)
        assertFalse(alt101.suppressPlayback)
        assertEquals(48_000, alt101.initialTrackSampleRate)

        val alert100 = CarPlayAudioStreamManager.classifyStream(100, "alert", opus48, headUnitPriorityCfg)
        assertTrue(alert100.isNavOrAlert)
        assertFalse(alert100.suppressPlayback)

        // 第三方导航 Borrow MainAudio default 播报：绝不能在车机音乐优先模式下被静音丢弃
        val defaultBorrow100 = CarPlayAudioStreamManager.classifyStream(100, "default", opus24, headUnitPriorityCfg)
        assertTrue(defaultBorrow100.isNavOrAlert)
        assertFalse(defaultBorrow100.isCarPlayMedia)
        assertFalse(defaultBorrow100.suppressPlayback)
        // Android Codec2 Opus 解码输出固定 48kHz，建轨须以 48kHz 防止 24k Opus 慢放变调
        assertEquals(48_000, defaultBorrow100.initialTrackSampleRate)

        // 只有真正的 media 流才在关闭 CarPlay 媒体音乐时静默保活
        val media100 = CarPlayAudioStreamManager.classifyStream(100, "media", aac48, headUnitPriorityCfg)
        assertFalse(media100.isNavOrAlert)
        assertTrue(media100.isCarPlayMedia)
        assertTrue(media100.suppressPlayback)

        val allowMediaCfg = AudioRoutingConfig(allowCarPlayMediaPlayback = true)
        val mediaAllowed = CarPlayAudioStreamManager.classifyStream(100, "media", aac48, allowMediaCfg)
        assertTrue(mediaAllowed.isCarPlayMedia)
        assertFalse(mediaAllowed.suppressPlayback)
    }

    @Test
    fun audioConfigDefaultsPreserveHeadrestNaviAndSaf712Option() {
        val cfg = EmbeddedCarPlayConfig().toAudioRoutingConfig()
        assertEquals(NaviAudioRoute.HEADREST_NAVI_BUS1, cfg.naviRoute)
        assertEquals("bus1_system_sound_out", cfg.naviRoute.targetBusAddress)
        assertEquals(MusicCoexistPolicy.PURE_MIX_NO_DUCK, cfg.musicPolicy)
        // 默认开启 CarPlay 媒体音频（直通放歌 + 自动暂停 QQ 音乐），保留开关可随时切换回本机优先
        assertFalse(cfg.keepHeadUnitMainAudio)
        assertTrue(cfg.allowCarPlayMediaPlayback)
        assertTrue(cfg.routeCarPlayMediaToSaf712)

        val pcm48k = CarPlayAudioFormats.parse(CarPlayAudioFormats.PCM_48K_16B_STEREO)
        assertEquals(CarPlayAudioCodec.PCM_16_LE, pcm48k.codec)
        assertEquals(48_000, pcm48k.sampleRate)
        assertEquals(2, pcm48k.channels)
    }

    @Test
    fun srtpAndHidAndIap2RoundTrip() {
        val sharedSecret = ByteArray(32) { (0x21 + it).toByte() }
        val connId = "1234567890123456789"
        val txKey = CarPlayCrypto.hkdfSha512(sharedSecret, "DataStream-Salt$connId", "DataStream-Output-Encryption-Key", 32)
        val crypto = CarPlaySrtpCrypto(connId, sharedSecret, null)

        val rtpHdr = ByteArray(12).apply {
            this[0] = 0x80.toByte()
            this[1] = 0x60.toByte()
            this[2] = 0x00; this[3] = 0x07
            this[4] = 0x00; this[5] = 0x01; this[6] = 0x02; this[7] = 0x03
            this[8] = 0x11; this[9] = 0x22; this[10] = 0x33; this[11] = 0x44
        }
        val plainPcm = ByteArray(192) { (it * 5).toByte() }
        val nonce8 = byteArrayOf(1, 0, 0, 0, 0, 0, 0, 0)
        val aad8 = rtpHdr.copyOfRange(4, 12)
        val ctWithTag = CarPlayCrypto.chacha20Poly1305Encrypt(txKey, ByteArray(4) + nonce8, plainPcm, aad8)
        val packet = rtpHdr + ctWithTag + nonce8

        val dec = crypto.decryptPacket(packet, packet.size)
        assertNotNull(dec)
        assertArrayEquals(plainPcm, dec!!.payload)

        val hid = CarPlayHidTouch.buildReport(0.5f, 0.5f, pressed = true)
        assertEquals(5, hid.size)
        assertEquals(0x03, hid[0].toInt() and 0xFF)

        val syn = Iap2Codec.encodeSynPacket(0x8A)
        val decodedSyn = Iap2Codec.decodeLinkPacket(syn)
        assertNotNull(decodedSyn)
        assertTrue(decodedSyn!!.isSyn)
    }

    @Test
    fun audioConfigRoundTripPersistedValues() {
        val mediaAllowed = EmbeddedCarPlayConfig(
            enabled = true,
            allowCarPlayMediaPlayback = true,
            routeCarPlayMediaToSaf712 = true,
        ).toAudioRoutingConfig()
        assertFalse(mediaAllowed.keepHeadUnitMainAudio)
        assertTrue(mediaAllowed.allowCarPlayMediaPlayback)
        assertTrue(mediaAllowed.routeCarPlayMediaToSaf712)

        val headUnitOnly = EmbeddedCarPlayConfig(
            enabled = true,
            allowCarPlayMediaPlayback = false,
            routeCarPlayMediaToSaf712 = false,
        ).toAudioRoutingConfig()
        assertTrue(headUnitOnly.keepHeadUnitMainAudio)
        assertFalse(headUnitOnly.allowCarPlayMediaPlayback)
        assertFalse(headUnitOnly.routeCarPlayMediaToSaf712)
    }

    @Test
    fun srtpRedMultiBlockPacketDecryptsAndSplitsAllFrames() {
        // 1. RFC 2198 RED PayloadType 判定（PT ∈ {104, 105, 108, 109}）
        for (redPt in intArrayOf(104, 105, 108, 109)) {
            assertTrue("PT=$redPt 应判定为 RED", CarPlaySrtpCrypto.isRedPayloadType(redPt))
        }
        for (nonRedPt in intArrayOf(96, 100, 106, 107, 110)) {
            assertFalse("PT=$nonRedPt 不应判定为 RED", CarPlaySrtpCrypto.isRedPayloadType(nonRedPt))
        }

        val sharedSecret = ByteArray(32) { (0x31 + it).toByte() }
        val connId = "9876543210123456789"
        val txKey = CarPlayCrypto.hkdfSha512(sharedSecret, "DataStream-Salt$connId", "DataStream-Output-Encryption-Key", 32)
        val crypto = CarPlaySrtpCrypto(connId, sharedSecret, null)

        // 2. 构造 2 块 RFC 2198 RED 加密包（明文 5B RED 块头位于 12B RTP 头之后、ChaCha20 密文之前，AAD 固定为 RTP[4..12)）
        val primarySeq = 500
        val primaryTs = 96_000L
        val tsOffset = 1024
        val framePrev = ByteArray(40) { (0xA0 + it).toByte() }
        val frameCurr = ByteArray(64) { (0x10 + it).toByte() }

        val rtpHdr = ByteArray(12).apply {
            this[0] = 0x80.toByte()
            this[1] = 104.toByte() // RED PT=104
            this[2] = ((primarySeq ushr 8) and 0xFF).toByte()
            this[3] = (primarySeq and 0xFF).toByte()
            this[4] = ((primaryTs ushr 24) and 0xFF).toByte()
            this[5] = ((primaryTs ushr 16) and 0xFF).toByte()
            this[6] = ((primaryTs ushr 8) and 0xFF).toByte()
            this[7] = (primaryTs and 0xFF).toByte()
            this[8] = 0x55; this[9] = 0x66; this[10] = 0x77; this[11] = 0x88.toByte()
        }
        val redHdr = byteArrayOf(
            (0x80 or 96).toByte(),
            ((tsOffset ushr 6) and 0xFF).toByte(),
            (((tsOffset and 0x3F) shl 2) or ((framePrev.size ushr 8) and 0x03)).toByte(),
            (framePrev.size and 0xFF).toByte(),
            96.toByte(), // 主块（F=0, PT=96）
        )
        val combinedPlain = framePrev + frameCurr
        val nonce8 = byteArrayOf(7, 0, 0, 0, 0, 0, 0, 0)
        val aad8 = rtpHdr.copyOfRange(4, 12)
        val cipherWithTag = CarPlayCrypto.chacha20Poly1305Encrypt(txKey, ByteArray(4) + nonce8, combinedPlain, aad8)
        val redPacket = rtpHdr + redHdr + cipherWithTag + nonce8

        val frames = crypto.decryptPackets(redPacket, redPacket.size)
        assertEquals(2, frames.size)
        assertEquals(96, frames[0].payloadType)
        assertEquals(primarySeq - 1, frames[0].sequenceNumber)
        assertEquals(primaryTs - tsOffset, frames[0].timestamp)
        assertArrayEquals(framePrev, frames[0].payload)
        assertTrue(frames[0].cryptoMode.contains("RED(2)"))

        assertEquals(96, frames[1].payloadType)
        assertEquals(primarySeq, frames[1].sequenceNumber)
        assertEquals(primaryTs, frames[1].timestamp)
        assertArrayEquals(frameCurr, frames[1].payload)

        // 3. 若 PT=104 但包内并非 RED 封装（直接从 offset=12 加密的单帧），应自动回落普通单帧路径解出
        val singleNonce = byteArrayOf(8, 0, 0, 0, 0, 0, 0, 0)
        val singleCipher = CarPlayCrypto.chacha20Poly1305Encrypt(txKey, ByteArray(4) + singleNonce, frameCurr, aad8)
        val nonRedPacket = rtpHdr + singleCipher + singleNonce
        val fallbackFrames = crypto.decryptPackets(nonRedPacket, nonRedPacket.size)
        assertEquals(1, fallbackFrames.size)
        assertArrayEquals(frameCurr, fallbackFrames[0].payload)
    }

    @Test
    fun rtpSeqDedupWindowHandlesRedRecoveryAndDropsDuplicates() {
        val window = CarPlayAudioStreamManager.RtpSeqDedupWindow(capacity = 64)
        assertTrue(window.markIfNew(100, 1000L))
        assertTrue(window.markIfNew(101, 2024L))
        // RED 包重复携带已播出的 101，应跳过；新主帧 102 放行
        assertFalse(window.markIfNew(101, 2024L))
        assertTrue(window.markIfNew(102, 3048L))
        // 模拟丢包 103 后，下一 RED 包补带 103 + 主帧 104，两者均应放行，再重复 103 则跳过
        assertTrue(window.markIfNew(103, 4072L))
        assertTrue(window.markIfNew(104, 5096L))
        assertFalse(window.markIfNew(103, 4072L))

        window.reset()
        assertTrue(window.markIfNew(100, 1000L))
    }

    @Test
    fun changeMainAudioModeCommandMatchesOemModesDictionaryAndRoundTripsBplist() {
        // 1. 允许 CarPlay 媒体音乐：发送 Untake (transferType=2) 将 MainAudio(resourceID=2) 交还给 iPhone
        val untakeRaw = CarPlayEventChannel.buildChangeMainAudioModeMap(allowCarPlayMedia = true)
        val untakeDecoded = BinaryPlist.decodeDict(BinaryPlist.encode(untakeRaw))!!
        assertEquals("changeModes", untakeDecoded["type"])
        @Suppress("UNCHECKED_CAST")
        val untakeParams = untakeDecoded["params"] as Map<String, Any?>
        assertEquals("UserAction", untakeParams["reasonStr"])
        @Suppress("UNCHECKED_CAST")
        val untakeRes = (untakeParams["resources"] as List<Map<String, Any?>>).single()
        assertEquals(2, (untakeRes["resourceID"] as Number).toInt())
        assertEquals(2, (untakeRes["transferType"] as Number).toInt())

        // 2. 切回车机优先：发送 Take (transferType=1) 拿回 MainAudio，同时保留 borrowConstraint=100 保障头枕导航
        val takeRaw = CarPlayEventChannel.buildChangeMainAudioModeMap(allowCarPlayMedia = false, reason = "SwitchOff")
        val takeDecoded = BinaryPlist.decodeDict(BinaryPlist.encode(takeRaw))!!
        assertEquals("changeModes", takeDecoded["type"])
        @Suppress("UNCHECKED_CAST")
        val takeParams = takeDecoded["params"] as Map<String, Any?>
        assertEquals("SwitchOff", takeParams["reasonStr"])
        @Suppress("UNCHECKED_CAST")
        val takeRes = (takeParams["resources"] as List<Map<String, Any?>>).single()
        assertEquals(2, (takeRes["resourceID"] as Number).toInt())
        assertEquals(1, (takeRes["transferType"] as Number).toInt())
        assertEquals(100, (takeRes["transferPriority"] as Number).toInt())
        assertEquals(CarPlayInfoBuilder.CONSTRAINT_USER_INITIATED, (takeRes["takeConstraint"] as Number).toInt())
        assertEquals(CarPlayInfoBuilder.CONSTRAINT_ANYTIME, (takeRes["borrowConstraint"] as Number).toInt())

        // 3. 车机本机 QQ 音乐切回起播优雅让出：Take + takeConstraint=Anytime(100)，允许下次 CarPlay 点播放随时接管
        val yieldRaw = CarPlayEventChannel.buildChangeMainAudioModeMap(
            allowCarPlayMedia = false,
            reason = "HeadUnitMediaPlayback",
            takeConstraint = CarPlayInfoBuilder.CONSTRAINT_ANYTIME,
        )
        val yieldDecoded = BinaryPlist.decodeDict(BinaryPlist.encode(yieldRaw))!!
        @Suppress("UNCHECKED_CAST")
        val yieldParams = yieldDecoded["params"] as Map<String, Any?>
        assertEquals("HeadUnitMediaPlayback", yieldParams["reasonStr"])
        @Suppress("UNCHECKED_CAST")
        val yieldRes = (yieldParams["resources"] as List<Map<String, Any?>>).single()
        assertEquals(1, (yieldRes["transferType"] as Number).toInt())
        assertEquals(CarPlayInfoBuilder.CONSTRAINT_ANYTIME, (yieldRes["takeConstraint"] as Number).toInt())
        assertEquals(CarPlayInfoBuilder.CONSTRAINT_ANYTIME, (yieldRes["borrowConstraint"] as Number).toInt())
    }

    @Test
    fun pcm16EndianSwapAndSrtpExtensionHeaderAndTxKeyPriority() {
        // 1. type=102 PCM 16-bit 大端转小端 + scratch 复用
        val be = byteArrayOf(0x12, 0x34, 0xAB.toByte(), 0xCD.toByte())
        val scratch = ByteArray(8)
        val (le, len) = CarPlayAudioFormats.swapPcm16Endian(be, be.size, scratch)
        assertTrue(le === scratch)
        assertEquals(4, len)
        assertArrayEquals(byteArrayOf(0x34, 0x12, 0xCD.toByte(), 0xAB.toByte()), le.copyOf(len))
        val (_, oddLen) = CarPlayAudioFormats.swapPcm16Endian(byteArrayOf(1, 2, 3), 3)
        assertEquals(2, oddLen)

        // 2. SRTP 上行 txKey32 优先遵循原厂基于 sessionSharedSecret 派生，不因误传全局 shk 而漂移
        val secret = ByteArray(32) { (0x41 + it).toByte() }
        val dummyShk = ByteArray(32) { 0x7F.toByte() }
        val connId = "1122334455667788"
        val expectedInputKey = CarPlayCrypto.hkdfSha512(secret, "DataStream-Salt$connId", "DataStream-Input-Encryption-Key", 32)
        val cryptoBoth = CarPlaySrtpCrypto(connId, secret, dummyShk)
        assertArrayEquals(expectedInputKey, cryptoBoth.txKey32)
        val cryptoShkOnly = CarPlaySrtpCrypto(connId, null, dummyShk)
        assertArrayEquals(dummyShk, cryptoShkOnly.txKey32)

        // 3. 带 RTP 扩展头 (X=1, 4B 头 + 1 word = 8B) 的 SRTP 包正确跳过扩展头并解密
        val rxKey = CarPlayCrypto.hkdfSha512(secret, "DataStream-Salt$connId", "DataStream-Output-Encryption-Key", 32)
        val rtpWithExt = ByteArray(20).apply {
            this[0] = 0x90.toByte() // V=2, X=1
            this[1] = 0x60.toByte()
            this[2] = 0x00; this[3] = 0x2A
            this[4] = 0x00; this[5] = 0x01; this[6] = 0x02; this[7] = 0x03
            this[8] = 0x11; this[9] = 0x22; this[10] = 0x33; this[11] = 0x44
            // Extension header: profile=0xBEDE, length=1 (32-bit word)
            this[12] = 0xBE.toByte(); this[13] = 0xDE.toByte()
            this[14] = 0x00; this[15] = 0x01
            this[16] = 0x10; this[17] = 0x20; this[18] = 0x30; this[19] = 0x40
        }
        val plain = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08)
        val nonce8 = byteArrayOf(3, 0, 0, 0, 0, 0, 0, 0)
        val aad8 = rtpWithExt.copyOfRange(4, 12)
        val ct = CarPlayCrypto.chacha20Poly1305Encrypt(rxKey, ByteArray(4) + nonce8, plain, aad8)
        val packet = rtpWithExt + ct + nonce8
        val frames = cryptoBoth.decryptPackets(packet, packet.size)
        assertEquals(1, frames.size)
        assertArrayEquals(plain, frames[0].payload)
    }

    @Test
    fun disconnectAndSwitchDeviceStagesAreDistinct() {
        val baseConfigured = EmbeddedCarPlayUiState(
            config = EmbeddedCarPlayConfig(enabled = true),
            mfiReady = true,
            oemCarPlayInstalled = true,
            oemCarPlayEnabled = false,
            serviceRunning = false,
            userDisconnected = true,
        )
        assertFalse(baseConfigured.isCarPlayConnected)
        assertEquals(EmbeddedCarPlayConnectionStage.DISCONNECTED, baseConfigured.connectionStage)

        val switching = baseConfigured.copy(
            serviceRunning = true,
            userDisconnected = false,
            switchingToDeviceName = "iPhone 16 Pro",
            softApInfo = SoftApInfo(
                iface = "wlan1",
                ssid = "LynkCarPlay_1234",
                passphrase = "test-passphrase-16",
                channel = 149,
                freqMhz = 5745,
                bssid = "02:00:00:00:00:01",
                ipv4 = "192.168.43.1",
                ipv6LinkLocal = "fe80::1",
            ),
        )
        assertFalse(switching.isCarPlayConnected)
        assertEquals(EmbeddedCarPlayConnectionStage.SWITCHING, switching.connectionStage)
    }

    @Test
    fun videoDecoderSyncFrameAndParameterSetDetection() {
        val h264PFrame = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x41, 0x9A.toByte(), 0x22)
        val h264Idr = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte(), 0x84.toByte())
        val h264SpsThenIdr = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x67, 0x64, 0x00, 0x28,
            0x00, 0x00, 0x00, 0x01, 0x68, 0xEE.toByte(), 0x3C,
            0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte(),
        )
        assertFalse(CarPlayVideoDecoder.isSyncFrame(h264PFrame, isHevc = false, headerSmallFlags = 0))
        assertTrue(CarPlayVideoDecoder.isSyncFrame(h264PFrame, isHevc = false, headerSmallFlags = 0x10))
        assertTrue(CarPlayVideoDecoder.isSyncFrame(h264Idr, isHevc = false, headerSmallFlags = 0))
        assertTrue(CarPlayVideoDecoder.isSyncFrame(h264SpsThenIdr, isHevc = false, headerSmallFlags = 0))

        assertFalse(CarPlayVideoDecoder.hasParameterSetPrefix(h264Idr, isHevc = false))
        assertTrue(CarPlayVideoDecoder.hasParameterSetPrefix(h264SpsThenIdr, isHevc = false))

        // HEVC NAL header: (nalType << 1): 19 -> 0x26 (IDR_W_RADL), 1 -> 0x02 (TRAIL_R), 32 -> 0x40 (VPS)
        val hevcTrail = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x02, 0x01, 0xAA.toByte())
        val hevcIdr = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x26, 0x01, 0xAA.toByte())
        val hevcVpsIdr = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x40, 0x01, 0x0C,
            0x00, 0x00, 0x00, 0x01, 0x26, 0x01, 0xAA.toByte(),
        )
        assertFalse(CarPlayVideoDecoder.isSyncFrame(hevcTrail, isHevc = true, headerSmallFlags = 0))
        assertTrue(CarPlayVideoDecoder.isSyncFrame(hevcIdr, isHevc = true, headerSmallFlags = 0))
        assertTrue(CarPlayVideoDecoder.isSyncFrame(hevcVpsIdr, isHevc = true, headerSmallFlags = 0))
        assertFalse(CarPlayVideoDecoder.hasParameterSetPrefix(hevcIdr, isHevc = true))
        assertTrue(CarPlayVideoDecoder.hasParameterSetPrefix(hevcVpsIdr, isHevc = true))
    }

    @Test
    fun softApHelperOutputParsesReusedCredentialsAndRedactsSecrets() {
        val reusedSsid = "Lynk 08 WiFi"
        val reusedPass = "CarNet2026Pass!"
        val fallbackPass = "FallbackSecret99"
        val b64 = Base64.getEncoder().encodeToString("$reusedSsid\n$reusedPass".toByteArray(StandardCharsets.UTF_8))
        val stdout = """
            OK started mode=tethered_reused ssid=$reusedSsid ch=149 ipv4=192.168.43.1 shareNet=1
            CRED_B64=$b64
        """.trimIndent()

        val parsed = SoftApController.parseHelperOutput(
            stdout = stdout,
            stderr = "",
            fallbackSsid = "LynkCarPlay_1234",
            fallbackPassphrase = fallbackPass,
        )
        assertTrue(parsed.ok)
        assertEquals("tethered_reused", parsed.mode)
        assertEquals(reusedSsid, parsed.effectiveSsid)
        assertEquals(reusedPass, parsed.effectivePassphrase)
        assertFalse(parsed.safeSummary.contains(reusedPass))
        assertFalse(parsed.safeSummary.contains(fallbackPass))
        assertFalse(parsed.safeSummary.contains("CRED_B64"))

        val localParsed = SoftApController.parseHelperOutput(
            stdout = "OK started mode=local_ap ssid=LynkCarPlay_1234 ch=149 ipv4=none shareNet=0",
            stderr = "",
            fallbackSsid = "LynkCarPlay_1234",
            fallbackPassphrase = fallbackPass,
        )
        assertTrue(localParsed.ok)
        assertEquals("local_ap", localParsed.mode)
        assertEquals("LynkCarPlay_1234", localParsed.effectiveSsid)
        assertEquals(fallbackPass, localParsed.effectivePassphrase)
    }

    @Test
    fun shareHeadUnitInternetDefaultsToEnabled() {
        assertTrue(EmbeddedCarPlayConfig().shareHeadUnitInternet)
        assertFalse(EmbeddedCarPlayConfig(shareHeadUnitInternet = false).shareHeadUnitInternet)
    }

    @Test
    fun videoDimensionNormalizationFixesOddTruncatedHeights() {
        // 实车日志曾出现 iPhone 帧头 1343.99f 被 .toInt() 截断为奇数 1343
        assertEquals(1344, CarPlayVideoDecoder.normalizeDimension(1343.99f, fallback = 1344, validRange = 240..2160))
        assertEquals(1344, CarPlayVideoDecoder.normalizeDimension(1343.2f, fallback = 1344, validRange = 240..2160))
        assertEquals(1632, CarPlayVideoDecoder.normalizeDimension(1632.0f, fallback = 1632, validRange = 320..4096))
        assertEquals(1344, CarPlayVideoDecoder.normalizeDimension(Float.NaN, fallback = 1344, validRange = 240..2160))
        assertEquals(1344, CarPlayVideoDecoder.normalizeDimension(0f, fallback = 1344, validRange = 240..2160))
        assertEquals(1080, CarPlayVideoDecoder.normalizeDimension(1079.1f, fallback = 1344, validRange = 240..2160))
        assertEquals(1344, CarPlayVideoDecoder.alignEvenDimension(1343))
        assertEquals(1344, CarPlayVideoDecoder.alignEvenDimension(1344))
    }

    @Test
    fun audioRouterSkipsPreferredDeviceBindWhenPolicyMixCoversTargetBus() {
        // 1. 领克 08 原生 Audio Policy Mix 映射判定
        assertTrue(
            CarPlayAudioRouter.isSystemPolicyMixNativeBusRoute(
                AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                "bus1_system_sound_out",
            ),
        )
        assertTrue(
            CarPlayAudioRouter.isSystemPolicyMixNativeBusRoute(
                AudioAttributes.USAGE_ASSISTANT,
                "bus1_system_sound_out",
            ),
        )
        assertTrue(
            CarPlayAudioRouter.isSystemPolicyMixNativeBusRoute(
                AudioAttributes.USAGE_VOICE_COMMUNICATION,
                "bus1_system_sound_out",
            ),
        )
        assertTrue(
            CarPlayAudioRouter.isSystemPolicyMixNativeBusRoute(
                AudioAttributes.USAGE_NOTIFICATION,
                "bus2_system_sound_out",
            ),
        )
        assertTrue(
            CarPlayAudioRouter.isSystemPolicyMixNativeBusRoute(
                AudioAttributes.USAGE_MEDIA,
                "bus0_media_out",
            ),
        )
        assertFalse(
            CarPlayAudioRouter.isSystemPolicyMixNativeBusRoute(
                AudioAttributes.USAGE_MEDIA,
                "bus1_system_sound_out",
            ),
        )
        assertFalse(
            CarPlayAudioRouter.isSystemPolicyMixNativeBusRoute(
                AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                "bus2_system_sound_out",
            ),
        )
        assertFalse(
            CarPlayAudioRouter.isSystemPolicyMixNativeBusRoute(
                AudioAttributes.USAGE_MEDIA,
                "bus3_system_sound_out",
            ),
        )

        // 2. 建轨前（afterPlaybackStart=false）：原生 Mix 覆盖的导航/Siri 延后核验，不强绑 preferredDeviceId
        assertFalse(
            CarPlayAudioRouter.shouldBindPreferredDevice(
                routedBusAddress = null,
                targetBusAddress = "bus1_system_sound_out",
                usage = AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                afterPlaybackStart = false,
            ),
        )
        assertFalse(
            CarPlayAudioRouter.shouldBindPreferredDevice(
                routedBusAddress = null,
                targetBusAddress = "bus1_system_sound_out",
                usage = AudioAttributes.USAGE_ASSISTANT,
                afterPlaybackStart = false,
            ),
        )
        // 非原生 Mix 覆盖的目标总线，建轨瞬间立即绑定
        assertTrue(
            CarPlayAudioRouter.shouldBindPreferredDevice(
                routedBusAddress = null,
                targetBusAddress = "bus2_system_sound_out",
                usage = AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                afterPlaybackStart = false,
            ),
        )

        // 3. 开播后（afterPlaybackStart=true）：实测已命中目标总线绝不绑定，偏离目标才触发兜底纠偏
        assertFalse(
            CarPlayAudioRouter.shouldBindPreferredDevice(
                routedBusAddress = "bus1_system_sound_out",
                targetBusAddress = "BUS1_SYSTEM_SOUND_OUT",
                usage = AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                afterPlaybackStart = true,
            ),
        )
        assertTrue(
            CarPlayAudioRouter.shouldBindPreferredDevice(
                routedBusAddress = "bus0_media_out",
                targetBusAddress = "bus1_system_sound_out",
                usage = AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                afterPlaybackStart = true,
            ),
        )
        assertTrue(
            CarPlayAudioRouter.shouldBindPreferredDevice(
                routedBusAddress = "",
                targetBusAddress = "bus1_system_sound_out",
                usage = AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                afterPlaybackStart = true,
                routedDeviceKnown = true,
            ),
        )
        assertFalse(
            CarPlayAudioRouter.shouldBindPreferredDevice(
                routedBusAddress = null,
                targetBusAddress = "bus1_system_sound_out",
                usage = AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                afterPlaybackStart = true,
                routedDeviceKnown = false,
            ),
        )
        assertFalse(
            CarPlayAudioRouter.shouldBindPreferredDevice(
                routedBusAddress = "bus0_media_out",
                targetBusAddress = null,
                usage = AudioAttributes.USAGE_MEDIA,
                afterPlaybackStart = true,
            ),
        )
    }

    @Test
    fun headrestTrackPoolingKeyAndLiveRouteSwitchReopenRules() {
        // 1. 仅纯导航/提示音直通轨允许进入跨句复用池
        assertTrue(
            CarPlayAudioStreamManager.shouldPoolHeadrestTrack(
                isNavOrAlert = true,
                isCarPlayMedia = false,
                isVoiceBiDir = false,
            ),
        )
        assertFalse(
            CarPlayAudioStreamManager.shouldPoolHeadrestTrack(
                isNavOrAlert = false,
                isCarPlayMedia = true,
                isVoiceBiDir = false,
            ),
        )
        assertFalse(
            CarPlayAudioStreamManager.shouldPoolHeadrestTrack(
                isNavOrAlert = true,
                isCarPlayMedia = false,
                isVoiceBiDir = true,
            ),
        )

        // 2. 复用键按采样率、声道与导航路线精确匹配
        val baseKey = HeadrestTrackKey(
            sampleRate = 48_000,
            channels = 2,
            naviRoute = NaviAudioRoute.HEADREST_NAVI_BUS1,
            targetBusAddress = "bus1_system_sound_out",
        )
        assertEquals(
            baseKey,
            HeadrestTrackKey(48_000, 2, NaviAudioRoute.HEADREST_NAVI_BUS1, "bus1_system_sound_out"),
        )
        assertFalse(baseKey == baseKey.copy(sampleRate = 24_000))
        assertFalse(baseKey == baseKey.copy(channels = 1))
        assertFalse(baseKey == baseKey.copy(naviRoute = NaviAudioRoute.ALT_MIX_BUS2))

        // 3. 实时配置热切：切换导航路线时必须重建导航输出轨，配置不变不重开
        assertTrue(
            CarPlayAudioStreamManager.shouldReopenOutputOnConfigChange(
                prevSuppress = false,
                prevUseSaf = true,
                nextUseSaf = true,
                prevIsMedia = false,
                nextIsMedia = false,
                nextIsNavOrAlert = true,
                prevNaviRoute = NaviAudioRoute.HEADREST_NAVI_BUS1,
                nextNaviRoute = NaviAudioRoute.ALT_MIX_BUS2,
                hasActiveOutput = true,
            ),
        )
        assertFalse(
            CarPlayAudioStreamManager.shouldReopenOutputOnConfigChange(
                prevSuppress = false,
                prevUseSaf = true,
                nextUseSaf = true,
                prevIsMedia = false,
                nextIsMedia = false,
                nextIsNavOrAlert = true,
                prevNaviRoute = NaviAudioRoute.HEADREST_NAVI_BUS1,
                nextNaviRoute = NaviAudioRoute.HEADREST_NAVI_BUS1,
                hasActiveOutput = true,
            ),
        )
        assertTrue(
            CarPlayAudioStreamManager.shouldReopenOutputOnConfigChange(
                prevSuppress = false,
                prevUseSaf = true,
                nextUseSaf = false,
                prevIsMedia = true,
                nextIsMedia = true,
                nextIsNavOrAlert = false,
                prevNaviRoute = NaviAudioRoute.HEADREST_NAVI_BUS1,
                nextNaviRoute = NaviAudioRoute.HEADREST_NAVI_BUS1,
                hasActiveOutput = true,
            ),
        )
    }

    @Test
    fun infoAndEventChannelDayNightAppearanceMatchOemProtocol() {
        val dummyPub = ByteArray(32) { it.toByte() }
        val lightInfo = BinaryPlist.decodeDict(
            CarPlayInfoBuilder.buildInfoPlist(
                preset = DisplayPreset.SPLIT_1632x1344,
                deviceMac = "AA:BB:CC:DD:EE:FF",
                bluetoothMac = "11:22:33:44:55:66",
                pairingUuid = "12345678-1234-1234-1234-1234567890ab",
                ed25519PubKey32 = dummyPub,
                nightMode = false,
            ),
        )!!
        assertEquals(false, lightInfo["nightMode"])
        @Suppress("UNCHECKED_CAST")
        val lightDisplay = (lightInfo["displays"] as List<Map<String, Any?>>).single()
        assertEquals(CarPlayInfoBuilder.APPEARANCE_MODE_LIGHT, (lightDisplay["uiAppearanceMode"] as Number).toInt())
        assertEquals(CarPlayInfoBuilder.APPEARANCE_SETTING_AUTOMATIC, (lightDisplay["uiAppearanceSetting"] as Number).toInt())
        assertEquals(CarPlayInfoBuilder.APPEARANCE_MODE_LIGHT, (lightDisplay["mapAppearanceMode"] as Number).toInt())
        assertEquals(CarPlayInfoBuilder.APPEARANCE_SETTING_AUTOMATIC, (lightDisplay["mapAppearanceSetting"] as Number).toInt())

        val darkInfo = BinaryPlist.decodeDict(
            CarPlayInfoBuilder.buildInfoPlist(
                preset = DisplayPreset.SPLIT_1632x1344,
                deviceMac = "AA:BB:CC:DD:EE:FF",
                bluetoothMac = "11:22:33:44:55:66",
                pairingUuid = "12345678-1234-1234-1234-1234567890ab",
                ed25519PubKey32 = dummyPub,
                nightMode = true,
            ),
        )!!
        assertEquals(true, darkInfo["nightMode"])
        @Suppress("UNCHECKED_CAST")
        val darkDisplay = (darkInfo["displays"] as List<Map<String, Any?>>).single()
        assertEquals(CarPlayInfoBuilder.APPEARANCE_MODE_DARK, (darkDisplay["uiAppearanceMode"] as Number).toInt())
        assertEquals(CarPlayInfoBuilder.APPEARANCE_MODE_DARK, (darkDisplay["mapAppearanceMode"] as Number).toInt())

        // 日夜切换反向事件指令名为 setNightMode
        val setNightLight = BinaryPlist.decodeDict(BinaryPlist.encode(CarPlayEventChannel.buildSetNightModeMap(false)))!!
        assertEquals("setNightMode", setNightLight["type"])
        @Suppress("UNCHECKED_CAST")
        val setNightParams = setNightLight["params"] as Map<String, Any?>
        assertEquals(false, setNightParams["nightMode"])

        // 原厂 uiAppearanceUpdate / mapAppearanceUpdate 往返编解码校验
        val uiLight = BinaryPlist.decodeDict(
            BinaryPlist.encode(CarPlayEventChannel.buildAppearanceUpdateMap("uiAppearanceUpdate", nightMode = false)),
        )!!
        assertEquals("uiAppearanceUpdate", uiLight["type"])
        @Suppress("UNCHECKED_CAST")
        val uiLightParams = uiLight["params"] as Map<String, Any?>
        assertEquals(CarPlayInfoBuilder.MAIN_DISPLAY_UUID, uiLightParams["uuid"])
        assertEquals(CarPlayInfoBuilder.APPEARANCE_MODE_LIGHT, (uiLightParams["appearanceMode"] as Number).toInt())
        assertEquals(CarPlayInfoBuilder.APPEARANCE_SETTING_AUTOMATIC, (uiLightParams["appearanceSetting"] as Number).toInt())

        val mapDark = BinaryPlist.decodeDict(
            BinaryPlist.encode(CarPlayEventChannel.buildAppearanceUpdateMap("mapAppearanceUpdate", nightMode = true)),
        )!!
        assertEquals("mapAppearanceUpdate", mapDark["type"])
        @Suppress("UNCHECKED_CAST")
        val mapDarkParams = mapDark["params"] as Map<String, Any?>
        assertEquals(CarPlayInfoBuilder.MAIN_DISPLAY_UUID, mapDarkParams["uuid"])
        assertEquals(CarPlayInfoBuilder.APPEARANCE_MODE_DARK, (mapDarkParams["appearanceMode"] as Number).toInt())
        assertEquals(CarPlayInfoBuilder.APPEARANCE_SETTING_AUTOMATIC, (mapDarkParams["appearanceSetting"] as Number).toInt())
    }

    @Test
    fun infoIncludesConsumerControlHidAndEventChannelEncodesIapSendMessage() {
        val dummyPub = ByteArray(32) { it.toByte() }
        val decoded = BinaryPlist.decodeDict(
            CarPlayInfoBuilder.buildInfoPlist(
                preset = DisplayPreset.SPLIT_1632x1344,
                deviceMac = "AA:BB:CC:DD:EE:FF",
                bluetoothMac = "11:22:33:44:55:66",
                pairingUuid = "12345678-1234-1234-1234-555555555555",
                ed25519PubKey32 = dummyPub,
            ),
        )!!
        @Suppress("UNCHECKED_CAST")
        val hids = decoded["hidDevices"] as List<Map<String, Any?>>
        assertEquals(2, hids.size)
        assertEquals(CarPlayInfoBuilder.TOUCHSCREEN_HID_UUID, hids[0]["uuid"])
        assertEquals("TouchScreen", hids[0]["name"])
        assertEquals(CarPlayInfoBuilder.MEDIA_HID_UUID, hids[1]["uuid"])
        assertEquals("ConsumerControl", hids[1]["name"])
        assertArrayEquals(CarPlayHidTouch.CONSUMER_CONTROL_DESCRIPTOR, hids[1]["hidDescriptor"] as ByteArray)

        // 验证 5 个 Consumer Control 媒体按键位掩码与全键释放报告
        assertArrayEquals(byteArrayOf(0x01), CarPlayHidTouch.buildConsumerReport(CarPlayMediaKey.NEXT_TRACK, true))
        assertArrayEquals(byteArrayOf(0x02), CarPlayHidTouch.buildConsumerReport(CarPlayMediaKey.PREV_TRACK, true))
        assertArrayEquals(byteArrayOf(0x04), CarPlayHidTouch.buildConsumerReport(CarPlayMediaKey.PLAY_PAUSE, true))
        assertArrayEquals(byteArrayOf(0x08), CarPlayHidTouch.buildConsumerReport(CarPlayMediaKey.PLAY, true))
        assertArrayEquals(byteArrayOf(0x10), CarPlayHidTouch.buildConsumerReport(CarPlayMediaKey.PAUSE, true))
        assertArrayEquals(byteArrayOf(0x00), CarPlayHidTouch.buildConsumerReport(CarPlayMediaKey.PLAY_PAUSE, false))

        // 验证 iAPSendMessage bplist 往返保真
        val sampleIap = Iap2Codec.DETECT_MAGIC
        val iapDecoded = BinaryPlist.decodeDict(
            BinaryPlist.encode(CarPlayEventChannel.buildIapSendMessageMap(sampleIap)),
        )!!
        assertEquals("iAPSendMessage", iapDecoded["type"])
        @Suppress("UNCHECKED_CAST")
        val iapParams = iapDecoded["params"] as Map<String, Any?>
        assertArrayEquals(sampleIap, iapParams["data"] as ByteArray)
    }

    @Test
    fun iap2CodecNowPlayingEncodeDecodeAndBluetoothIsolation() {
        // 1. 双会话 SYN 帧包含 Session 1 (Control v2) + Session 2 (FileTransfer v2，对齐原厂 CiAP2StackCore::enableFileTransfer)
        val synWifi = Iap2Codec.decodeLinkPacket(Iap2Codec.encodeSynPacketWithFileTransfer(0x20))!!
        assertTrue(synWifi.isSyn)
        assertEquals(0x20, synWifi.seq)
        assertEquals(16, synWifi.payload.size)
        assertEquals(Iap2Codec.SESSION_ID_CONTROL, synWifi.payload[10].toInt() and 0xFF)
        assertEquals(Iap2Codec.SESSION_TYPE_CONTROL, synWifi.payload[11].toInt() and 0xFF)
        assertEquals(2, synWifi.payload[12].toInt() and 0xFF)
        assertEquals(Iap2Codec.SESSION_ID_FILE_TRANSFER, synWifi.payload[13].toInt() and 0xFF)
        assertEquals(Iap2Codec.SESSION_TYPE_FILE_TRANSFER, synWifi.payload[14].toInt() and 0xFF)
        assertEquals(2, synWifi.payload[15].toInt() and 0xFF)

        // 2. 原蓝牙 SYN 与 0x1D01 识别保持完全未改动（零影响原蓝牙移交）
        val synBt = Iap2Codec.decodeLinkPacket(Iap2Codec.encodeSynPacket(0x10))!!
        assertEquals(13, synBt.payload.size)
        val btIdent = Iap2Codec.decodeControlMessages(
            Iap2Codec.buildIdentificationInformation("领克 08", byteArrayOf(1, 2, 3, 4, 5, 6)),
        ).single()
        val btMsgSent = btIdent.params.first { it.id == 0x0006 }.value
        assertArrayEquals(byteArrayOf(0xAA.toByte(), 0x06, 0x43, 0x01), btMsgSent)

        // 3. Wi-Fi 隧道 0x1D01 默认包含 NowPlaying + RouteGuidance 收发集合，关闭 RouteGuidance 时仅含 NowPlaying
        val wifiIdent = Iap2Codec.decodeControlMessages(
            Iap2Codec.buildCarPlayNowPlayingIdentification("领克 08", byteArrayOf(1, 2, 3, 4, 5, 6)),
        ).single()
        assertEquals(Iap2Codec.MSG_IDENTIFICATION_INFORMATION, wifiIdent.messageId)
        assertArrayEquals(
            byteArrayOf(0xAA.toByte(), 0x06, 0x50, 0x00, 0x50, 0x02, 0x50, 0x03, 0x52, 0x00, 0x52, 0x03),
            wifiIdent.params.first { it.id == 0x0006 }.value,
        )
        assertArrayEquals(
            byteArrayOf(0x50, 0x01, 0x52, 0x01, 0x52, 0x02, 0x52, 0x04),
            wifiIdent.params.first { it.id == 0x0007 }.value,
        )
        val wifiIdentNpOnly = Iap2Codec.decodeControlMessages(
            Iap2Codec.buildCarPlayNowPlayingIdentification("领克 08", byteArrayOf(1, 2, 3, 4, 5, 6), enableRouteGuidance = false),
        ).single()
        assertArrayEquals(
            byteArrayOf(0xAA.toByte(), 0x06, 0x50, 0x00, 0x50, 0x02, 0x50, 0x03),
            wifiIdentNpOnly.params.first { it.id == 0x0006 }.value,
        )
        assertArrayEquals(byteArrayOf(0x50, 0x01), wifiIdentNpOnly.params.first { it.id == 0x0007 }.value)

        // 4. 0x5000 StartNowPlayingUpdates & 0x5003 SetNowPlayingInformation 编解码校验
        val startNp = Iap2Codec.decodeControlMessages(Iap2Codec.buildStartNowPlayingUpdates()).single()
        assertEquals(Iap2Codec.MSG_START_NOW_PLAYING_UPDATES, startNp.messageId)
        assertEquals(listOf(0x0000, 0x0001), startNp.params.map { it.id })

        val seekMsg = Iap2Codec.decodeControlMessages(Iap2Codec.buildSetNowPlayingElapsedTime(95_500L)).single()
        assertEquals(Iap2Codec.MSG_SET_NOW_PLAYING_INFO, seekMsg.messageId)
        assertEquals(95_500L, Iap2Codec.decodeU32(seekMsg.params.single().value))

        // 5. 0x5001 NowPlayingUpdate 完整解析（含原厂实锤的 AppName=0x07、AppBundleID=0x10 与 UTF-8 尾零剥离）
        val pidBytes = byteArrayOf(0x01, 0x23, 0x45, 0x67, 0x89.toByte(), 0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte())
        val rawUpdate = Iap2Codec.encodeControlMessage(
            Iap2Codec.MSG_NOW_PLAYING_UPDATE,
            Iap2Codec.encodeTlvGroup(
                0x0000,
                Iap2Codec.encodeTlv(0x0000, pidBytes),
                Iap2Codec.encodeTlvUtf8Z(0x0001, "晴天"),
                Iap2Codec.encodeTlvU32(0x0004, 269_000),
                Iap2Codec.encodeTlvUtf8Z(0x0006, "叶惠美"),
                Iap2Codec.encodeTlvUtf8Z(0x000C, "周杰伦"),
                Iap2Codec.encodeTlvU8(0x001A, 7),
            ),
            Iap2Codec.encodeTlvGroup(
                0x0001,
                Iap2Codec.encodeTlvU8(0x0000, 1), // Playing
                Iap2Codec.encodeTlvU32(0x0001, 42_000),
                Iap2Codec.encodeTlvUtf8Z(0x0007, "Apple Music"),
                Iap2Codec.encodeTlvU8(0x000E, 1),
                Iap2Codec.encodeTlvUtf8Z(0x0010, "com.apple.Music"),
            ),
        )
        val delta = Iap2Codec.parseNowPlayingUpdate(Iap2Codec.decodeControlMessages(rawUpdate).single())
        assertEquals(0x0123456789ABCDEFL, delta.persistentId)
        assertEquals("晴天", delta.title)
        assertEquals("周杰伦", delta.artist)
        assertEquals("叶惠美", delta.albumTitle)
        assertEquals(269_000L, delta.durationMs)
        assertEquals(7, delta.artworkTransferId)
        assertEquals(CarPlayPlaybackStatus.PLAYING, delta.playbackStatus)
        assertEquals(42_000L, delta.elapsedMs)
        assertEquals("Apple Music", delta.appName)
        assertEquals("com.apple.Music", delta.appBundleId)
        assertEquals(true, delta.setElapsedTimeAvailable)
    }

    @Test
    fun iap2OverWifiSessionHandshakeUpdatesAndFileTransferArtwork() {
        val sentFrames = mutableListOf<ByteArray>()
        val receivedDeltas = mutableListOf<CarPlayNowPlayingDelta>()
        val receivedArtworks = mutableListOf<Pair<Int, ByteArray>>()
        var readyFlag = false

        val stubMfi = object : Iap2MfiProvider {
            override fun readCertificate(): ByteArray = byteArrayOf(0x30, 0x82.toByte(), 0x01, 0x02)
            override fun readCertSerial(): ByteArray = "MFI-TEST-001".toByteArray(StandardCharsets.UTF_8)
            override fun signChallenge(challenge: ByteArray): ByteArray = ByteArray(64) { (it xor challenge.size).toByte() }
        }

        val session = CarPlayIap2OverWifiSession(
            accessoryNameProvider = { "领克 08" },
            btMacProvider = { "11:22:33:44:55:66" },
            sendRaw = { bytes, _, _ -> sentFrames.add(bytes) },
            onNowPlayingDelta = { receivedDeltas.add(it) },
            onArtworkReceived = { id, bytes -> receivedArtworks.add(id to bytes) },
            onSessionReadyChanged = { readyFlag = it },
            mfiProvider = stubMfi,
        )

        var peerSeq = 0x50
        fun peerLink(sessionId: Int, payload: ByteArray, seqOverride: Int? = null): ByteArray {
            val s = seqOverride ?: (++peerSeq and 0xFF)
            return Iap2Codec.encodeLinkPacket(
                control = Iap2Codec.CTRL_ACK,
                seq = s,
                ack = 0x20,
                sessionId = sessionId,
                payload = payload,
            )
        }

        // Step 1: start() -> TX Detect Magic；握手前支持 resendDetectMagicIfNeeded 重试
        session.start()
        assertEquals(1, sentFrames.size)
        assertArrayEquals(Iap2Codec.DETECT_MAGIC, sentFrames[0])
        assertFalse(session.isDetectDone)
        assertTrue(session.resendDetectMagicIfNeeded())
        assertEquals(2, sentFrames.size)
        assertArrayEquals(Iap2Codec.DETECT_MAGIC, sentFrames[1])

        // Step 2: 对端回复 Detect Magic -> 车机发双会话 SYN，且不再重发 Detect Magic
        session.onIncomingData(Iap2Codec.DETECT_MAGIC)
        assertTrue(session.isDetectDone)
        assertFalse(session.resendDetectMagicIfNeeded())
        val synPkt = Iap2Codec.decodeLinkPacket(sentFrames.last())!!
        assertTrue(synPkt.isSyn)
        assertEquals(16, synPkt.payload.size)

        // Step 3: 对端发 SYN+ACK -> 车机发 ACK
        val peerSynAck = Iap2Codec.encodeLinkPacket(
            control = Iap2Codec.CTRL_SYN or Iap2Codec.CTRL_ACK,
            seq = peerSeq,
            ack = synPkt.seq,
            sessionId = 0,
            payload = synPkt.payload,
        )
        session.onIncomingData(peerSynAck)
        val ackAfterSyn = Iap2Codec.decodeLinkPacket(sentFrames.last())!!
        assertTrue(ackAfterSyn.isAck)
        assertFalse(ackAfterSyn.isSyn)

        // Step 4: v1 顺序（先 MFi 认证 0xAA05，再 0x1D00/0x1D02 识别）-> 两者齐备后自动订阅 0x5000
        session.onIncomingData(peerLink(1, Iap2Codec.encodeControlMessage(Iap2Codec.MSG_REQ_AUTH_CERT)))
        val certResp = Iap2Codec.decodeControlMessages(Iap2Codec.decodeLinkPacket(sentFrames.last())!!.payload).single()
        assertEquals(Iap2Codec.MSG_AUTH_CERT, certResp.messageId)

        session.onIncomingData(
            peerLink(
                1,
                Iap2Codec.encodeControlMessage(
                    Iap2Codec.MSG_REQ_AUTH_CHALLENGE,
                    Iap2Codec.encodeTlv(0x0000, ByteArray(20) { 0x5A }),
                ),
            ),
        )
        val sigResp = Iap2Codec.decodeControlMessages(Iap2Codec.decodeLinkPacket(sentFrames.last())!!.payload).single()
        assertEquals(Iap2Codec.MSG_AUTH_CHALLENGE_RESPONSE, sigResp.messageId)

        session.onIncomingData(peerLink(1, Iap2Codec.encodeControlMessage(Iap2Codec.MSG_AUTH_SUCCEEDED)))
        // 认证通过但尚未识别：绝不提前发送 0x5000
        assertFalse(session.isReady)
        assertFalse(readyFlag)

        session.onIncomingData(peerLink(1, Iap2Codec.encodeControlMessage(Iap2Codec.MSG_START_IDENTIFICATION)))
        val identResp = Iap2Codec.decodeControlMessages(Iap2Codec.decodeLinkPacket(sentFrames.last())!!.payload).single()
        assertEquals(Iap2Codec.MSG_IDENTIFICATION_INFORMATION, identResp.messageId)

        session.onIncomingData(peerLink(1, Iap2Codec.encodeControlMessage(Iap2Codec.MSG_IDENTIFICATION_ACCEPTED)))
        val subscribedIds = sentFrames.takeLast(2)
            .mapNotNull { Iap2Codec.decodeLinkPacket(it)?.payload }
            .flatMap { Iap2Codec.decodeControlMessages(it) }
            .map { it.messageId }
        assertEquals(
            listOf(Iap2Codec.MSG_START_NOW_PLAYING_UPDATES, Iap2Codec.MSG_START_ROUTE_GUIDANCE_UPDATES),
            subscribedIds,
        )
        assertTrue(readyFlag)
        assertTrue(session.isReady)

        // Step 5: 模拟半包拆分推送 0x5001 + 重传去重验证
        val npPayload = Iap2Codec.encodeControlMessage(
            Iap2Codec.MSG_NOW_PLAYING_UPDATE,
            Iap2Codec.encodeTlvGroup(0x0000, Iap2Codec.encodeTlvUtf8Z(0x0001, "稻香")),
            Iap2Codec.encodeTlvGroup(0x0001, Iap2Codec.encodeTlvU8(0x0000, 1)),
        )
        val npLinkFrame = peerLink(1, npPayload)
        val half = npLinkFrame.size / 2
        session.onIncomingData(npLinkFrame.copyOfRange(0, half))
        assertEquals(0, receivedDeltas.size)
        session.onIncomingData(npLinkFrame.copyOfRange(half, npLinkFrame.size))
        assertEquals(1, receivedDeltas.size)
        assertEquals("稻香", receivedDeltas[0].title)
        // 相同 seq 重传帧必须被去重，不重复触发回调
        session.onIncomingData(npLinkFrame)
        assertEquals(1, receivedDeltas.size)

        // Step 6: Session 2 FileTransfer 多分片 JPEG 封面重组（Setup -> Start -> First -> Data -> Last -> Success）
        val jpegFake = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0xFF.toByte(), 0xD9.toByte(),
        )
        val setupPayload = ByteArray(10).apply {
            this[0] = 0x07 // transferId = 7
            this[1] = Iap2Codec.FT_FLAG_SETUP.toByte()
            this[9] = jpegFake.size.toByte()
        }
        session.onIncomingData(peerLink(2, setupPayload))
        val startFtPkt = Iap2Codec.decodeLinkPacket(sentFrames.last())!!
        assertEquals(Iap2Codec.SESSION_ID_FILE_TRANSFER, startFtPkt.sessionId)
        assertArrayEquals(byteArrayOf(0x07, Iap2Codec.FT_FLAG_START.toByte()), startFtPkt.payload)

        session.onIncomingData(peerLink(2, byteArrayOf(0x07, Iap2Codec.FT_FLAG_FIRST_DATA.toByte()) + jpegFake.copyOfRange(0, 4)))
        session.onIncomingData(peerLink(2, byteArrayOf(0x07, Iap2Codec.FT_FLAG_DATA.toByte()) + jpegFake.copyOfRange(4, 8)))
        session.onIncomingData(peerLink(2, byteArrayOf(0x07, Iap2Codec.FT_FLAG_LAST_DATA.toByte()) + jpegFake.copyOfRange(8, 12)))
        val successFtPkt = Iap2Codec.decodeLinkPacket(sentFrames.last())!!
        assertEquals(Iap2Codec.SESSION_ID_FILE_TRANSFER, successFtPkt.sessionId)
        assertArrayEquals(byteArrayOf(0x07, Iap2Codec.FT_FLAG_SUCCESS.toByte()), successFtPkt.payload)
        assertEquals(1, receivedArtworks.size)
        assertEquals(7, receivedArtworks[0].first)
        assertArrayEquals(jpegFake, receivedArtworks[0].second)

        // Step 7: 单包 FirstAndOnly PNG 封面 + 超 4MiB 大小拦截回 Cancel
        val pngFake = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        session.onIncomingData(peerLink(2, byteArrayOf(0x09, Iap2Codec.FT_FLAG_FIRST_AND_ONLY.toByte()) + pngFake))
        assertEquals(2, receivedArtworks.size)
        assertEquals(9, receivedArtworks[1].first)
        assertArrayEquals(pngFake, receivedArtworks[1].second)

        val oversizedSetup = ByteArray(10).apply {
            this[0] = 0x0A
            this[1] = Iap2Codec.FT_FLAG_SETUP.toByte()
            this[6] = 0x01 // 16 MiB > 4 MiB limit
        }
        session.onIncomingData(peerLink(2, oversizedSetup))
        val cancelFtPkt = Iap2Codec.decodeLinkPacket(sentFrames.last())!!
        assertEquals(Iap2Codec.SESSION_ID_FILE_TRANSFER, cancelFtPkt.sessionId)
        assertArrayEquals(byteArrayOf(0x0A, Iap2Codec.FT_FLAG_CANCEL.toByte()), cancelFtPkt.payload)

        // Step 8: sendSeekElapsedTime 下发合法 0x5003
        assertTrue(session.sendSeekElapsedTime(65_000L))
        val seekPkt = Iap2Codec.decodeLinkPacket(sentFrames.last())!!
        val seekCtrl = Iap2Codec.decodeControlMessages(seekPkt.payload).single()
        assertEquals(Iap2Codec.MSG_SET_NOW_PLAYING_INFO, seekCtrl.messageId)
        assertEquals(65_000L, Iap2Codec.decodeU32(seekCtrl.params.single().value))

        // Step 9: 模拟无缝重连新 RECORD 到达：forceRestart=true 必须强制重置旧状态机并重发 Detect Magic
        val countBeforeReconnect = sentFrames.size
        session.start(forceRestart = false)
        assertEquals(countBeforeReconnect, sentFrames.size) // 非强制不打断已有会话
        session.start(forceRestart = true)
        assertEquals(countBeforeReconnect + 1, sentFrames.size)
        assertArrayEquals(Iap2Codec.DETECT_MAGIC, sentFrames.last())
        assertFalse(session.isReady)
        assertFalse(session.isDetectDone)
    }

    @Test
    fun nowPlayingStateMachineEnforcesManualSwitchBackAndResumeSemantics() {
        // 1. 刚连上 CarPlay 时 iPhone 仅汇报 PAUSED 历史曲目：不得抢占 QQ 音乐
        val initialPaused = CarPlayNowPlayingState(connected = true).applyDelta(
            delta = CarPlayNowPlayingDelta(
                persistentId = 1001L,
                title = "夜曲",
                artist = "周杰伦",
                albumTitle = "十一月的萧邦",
                durationMs = 226_000L,
                artworkTransferId = 3,
                playbackStatus = CarPlayPlaybackStatus.PAUSED,
                elapsedMs = 30_000L,
                appName = "网易云音乐",
            ),
            nowRealtimeMs = 10_000L,
            allowAutoTakeover = true,
        )
        assertFalse(initialPaused.activeAsMusicSource)
        assertFalse(initialPaused.isPlaying)
        assertEquals(30_000L, initialPaused.currentPositionMs(15_000L))

        // 2. 用户在 CarPlay 开始播放：自动接管左侧音乐区与系统 MediaSession
        val playing = initialPaused.applyDelta(
            delta = CarPlayNowPlayingDelta(
                playbackStatus = CarPlayPlaybackStatus.PLAYING,
                elapsedMs = 30_000L,
            ),
            nowRealtimeMs = 20_000L,
            allowAutoTakeover = true,
        )
        assertTrue(playing.activeAsMusicSource)
        assertTrue(playing.isPlaying)
        // 增量更新未携带歌名/歌手/专辑/AppName 时必须完整保留原值
        assertEquals("夜曲", playing.title)
        assertEquals("周杰伦", playing.artist)
        assertEquals("网易云音乐", playing.appName)
        assertEquals("CarPlay · 网易云音乐", playing.sourceLabel)
        // 播放态进度按单调时钟平滑推进，并封顶至总时长
        assertEquals(35_500L, playing.currentPositionMs(25_500L))
        assertEquals(226_000L, playing.currentPositionMs(500_000L))

        // 3. 收到专辑封面并映射为虚拟 Song
        val withArt = playing.applyArtwork(transferId = 3, fileUri = "file:///cache/carplay_artwork/art_1.jpg", revision = 1L)
        val vSong = withArt.toVirtualSong()
        assertTrue(vSong.isCarPlayVirtual)
        assertEquals("夜曲", vSong.title)
        assertEquals("周杰伦", vSong.artists)
        assertEquals("file:///cache/carplay_artwork/art_1.jpg", vSong.coverUrl)

        // 4. 用户暂停 CarPlay + 音频流 900ms 静默停止：
        //    严格遵守规则 1 —— 保持 activeAsMusicSource = true（不自动跳回 QQ 音乐），进度锁定
        val pausedAfterPlay = withArt
            .applyDelta(
                delta = CarPlayNowPlayingDelta(playbackStatus = CarPlayPlaybackStatus.PAUSED),
                nowRealtimeMs = 30_000L,
                allowAutoTakeover = true,
            )
            .onAudioStreamActiveChanged(active = false, allowAutoTakeover = true, nowRealtimeMs = 31_000L)
        assertTrue(pausedAfterPlay.activeAsMusicSource)
        assertFalse(pausedAfterPlay.isPlaying)
        assertEquals(40_000L, pausedAfterPlay.elapsedMs)
        assertEquals(40_000L, pausedAfterPlay.currentPositionMs(99_000L))

        // 5. 换曲（新 persistentId + 新 artworkTransferId）：自动清空旧封面与旧进度，并拒绝迟到的旧封面串图
        val nextTrack = pausedAfterPlay.applyDelta(
            delta = CarPlayNowPlayingDelta(
                persistentId = 2002L,
                title = "七里香",
                artist = "周杰伦",
                durationMs = 299_000L,
                artworkTransferId = 8,
                playbackStatus = CarPlayPlaybackStatus.PLAYING,
            ),
            nowRealtimeMs = 100_000L,
            allowAutoTakeover = true,
        )
        assertTrue(nextTrack.activeAsMusicSource)
        assertEquals("七里香", nextTrack.title)
        assertEquals("", nextTrack.artworkFileUri)
        assertEquals(0L, nextTrack.elapsedMs)

        // 上一首迟到的 transferId=3 封面即使在新曲封面仍为空时也必须被拦截，防止错图
        val staleArtIgnored = nextTrack.applyArtwork(
            transferId = 3,
            fileUri = "file:///cache/carplay_artwork/art_stale.jpg",
            revision = 2L,
        )
        assertEquals("", staleArtIgnored.artworkFileUri)
        // 匹配的新封面 transferId=8 正常接纳
        val matchedArtApplied = staleArtIgnored.applyArtwork(
            transferId = 8,
            fileUri = "file:///cache/carplay_artwork/art_new.jpg",
            revision = 3L,
        )
        assertEquals("file:///cache/carplay_artwork/art_new.jpg", matchedArtApplied.artworkFileUri)

        // 6. 用户手动点击「切回 QQ 音乐」：正式解除 activeAsMusicSource
        val switchedBack = matchedArtApplied.deactivateMusicSource(nowRealtimeMs = 105_000L)
        assertFalse(switchedBack.activeAsMusicSource)
        assertFalse(switchedBack.isPlaying)
    }

    @Test
    fun iap2OverWifiSessionV2IdentBeforeAuthOrderAndDupSeqAndFtV2() {
        val sentFrames = mutableListOf<ByteArray>()
        val receivedArtworks = mutableListOf<Pair<Int, ByteArray>>()
        var readyFlag = false

        val stubMfi = object : Iap2MfiProvider {
            override fun readCertificate(): ByteArray = byteArrayOf(0x30, 0x82.toByte(), 0x01, 0x02)
            override fun readCertSerial(): ByteArray = "MFI-LYNK-008".toByteArray(StandardCharsets.UTF_8)
            override fun signChallenge(challenge: ByteArray): ByteArray = ByteArray(64) { 0x42 }
        }

        val session = CarPlayIap2OverWifiSession(
            accessoryNameProvider = { "领克 08" },
            btMacProvider = { "11:22:33:44:55:66" },
            sendRaw = { bytes, _, _ -> sentFrames.add(bytes) },
            onNowPlayingDelta = {},
            onArtworkReceived = { id, bytes -> receivedArtworks.add(id to bytes) },
            onSessionReadyChanged = { readyFlag = it },
            mfiProvider = stubMfi,
        )

        var peerSeq = 0x10
        fun peerLink(sessionId: Int, payload: ByteArray, seqOverride: Int? = null): ByteArray {
            val s = seqOverride ?: (++peerSeq and 0xFF)
            return Iap2Codec.encodeLinkPacket(
                control = Iap2Codec.CTRL_ACK,
                seq = s,
                ack = 0x20,
                sessionId = sessionId,
                payload = payload,
            )
        }

        // 建立 Link 层
        session.start(forceRestart = true)
        session.onIncomingData(Iap2Codec.DETECT_MAGIC)
        val synPkt = Iap2Codec.decodeLinkPacket(sentFrames.last())!!
        session.onIncomingData(
            Iap2Codec.encodeLinkPacket(
                control = Iap2Codec.CTRL_SYN or Iap2Codec.CTRL_ACK,
                seq = peerSeq,
                ack = synPkt.seq,
                sessionId = 0,
                payload = synPkt.payload,
            ),
        )

        // 1:1 复现现代 iPhone Control Session v2 真实顺序：先 0x1D00 -> 0x1D01 -> 0x1D02，再 0xAA00..0xAA05
        session.onIncomingData(peerLink(1, Iap2Codec.encodeControlMessage(Iap2Codec.MSG_START_IDENTIFICATION)))
        val identMsg = Iap2Codec.decodeControlMessages(Iap2Codec.decodeLinkPacket(sentFrames.last())!!.payload).single()
        assertEquals(Iap2Codec.MSG_IDENTIFICATION_INFORMATION, identMsg.messageId)

        val framesBeforeAccept = sentFrames.size
        session.onIncomingData(peerLink(1, Iap2Codec.encodeControlMessage(Iap2Codec.MSG_IDENTIFICATION_ACCEPTED)))
        // 关键回归防线：0x1D02 阶段尚未 MFi 认证，绝不能提前发 0x5000（否则被 iOS iap2d 丢弃且后续不再重发！）
        val sentAfterAccept = sentFrames.subList(framesBeforeAccept, sentFrames.size)
        val hasPrematureStartNp = sentAfterAccept.any { raw ->
            val lp = Iap2Codec.decodeLinkPacket(raw)
            lp != null && lp.sessionId == Iap2Codec.SESSION_ID_CONTROL &&
                Iap2Codec.decodeControlMessages(lp.payload).any { it.messageId == Iap2Codec.MSG_START_NOW_PLAYING_UPDATES }
        }
        assertFalse("尚未 MFi 认证前绝不能提前下发 0x5000", hasPrematureStartNp)
        assertFalse(session.isReady)
        assertFalse(readyFlag)
        assertFalse(session.sendSeekElapsedTime(12_000L))

        // 紧接着 iPhone 发起 MFi 证书序列号 -> 完整证书 -> Challenge -> 0xAA05 认证通过
        session.onIncomingData(
            peerLink(
                1,
                Iap2Codec.encodeControlMessage(Iap2Codec.MSG_REQ_AUTH_CERT, Iap2Codec.encodeTlvEmpty(0x0000)),
            ),
        )
        assertEquals(
            Iap2Codec.MSG_AUTH_CERT_SERIAL,
            Iap2Codec.decodeControlMessages(Iap2Codec.decodeLinkPacket(sentFrames.last())!!.payload).single().messageId,
        )
        session.onIncomingData(peerLink(1, Iap2Codec.encodeControlMessage(Iap2Codec.MSG_REQ_AUTH_CERT)))
        assertEquals(
            Iap2Codec.MSG_AUTH_CERT,
            Iap2Codec.decodeControlMessages(Iap2Codec.decodeLinkPacket(sentFrames.last())!!.payload).single().messageId,
        )
        session.onIncomingData(
            peerLink(
                1,
                Iap2Codec.encodeControlMessage(
                    Iap2Codec.MSG_REQ_AUTH_CHALLENGE,
                    Iap2Codec.encodeTlv(0x0000, ByteArray(20) { 0x33 }),
                ),
            ),
        )
        assertEquals(
            Iap2Codec.MSG_AUTH_CHALLENGE_RESPONSE,
            Iap2Codec.decodeControlMessages(Iap2Codec.decodeLinkPacket(sentFrames.last())!!.payload).single().messageId,
        )

        // 收到 0xAA05 AuthenticationSucceeded 后，识别与认证全部达成 -> 立即下发 0x5000 NowPlaying 与 0x5200 RouteGuidance！
        session.onIncomingData(peerLink(1, Iap2Codec.encodeControlMessage(Iap2Codec.MSG_AUTH_SUCCEEDED)))
        val postAuthIds = sentFrames.takeLast(2)
            .mapNotNull { Iap2Codec.decodeLinkPacket(it)?.payload }
            .flatMap { Iap2Codec.decodeControlMessages(it) }
            .map { it.messageId }
        assertEquals(
            listOf(Iap2Codec.MSG_START_NOW_PLAYING_UPDATES, Iap2Codec.MSG_START_ROUTE_GUIDANCE_UPDATES),
            postAuthIds,
        )
        assertTrue(session.isReady)
        assertTrue(readyFlag)
        assertTrue(session.sendSeekElapsedTime(12_000L))

        // 验证 FileTransfer v2 扩展 Setup 头（20B）+ 历史重传旧 seq 去重保护封面数据不损坏
        val jpegData = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0xFF.toByte(), 0xD9.toByte(),
        )
        val ftV2Setup = ByteArray(20).apply {
            this[0] = 0x12 // transferId = 18
            this[1] = Iap2Codec.FT_FLAG_SETUP.toByte()
            this[9] = jpegData.size.toByte() // u64 size = 12
            this[10] = 0x00; this[11] = 0x01 // v2 metadata type
        }
        session.onIncomingData(peerLink(2, ftV2Setup))
        val firstChunk = peerLink(2, byteArrayOf(0x12, Iap2Codec.FT_FLAG_FIRST_DATA.toByte()) + jpegData.copyOfRange(0, 6))
        val firstSeq = peerSeq
        val secondChunk = peerLink(2, byteArrayOf(0x12, Iap2Codec.FT_FLAG_DATA.toByte()) + jpegData.copyOfRange(6, 9))
        session.onIncomingData(firstChunk)
        session.onIncomingData(secondChunk)
        // 模拟网络抖动导致更早的历史帧 firstSeq 重传：模 256 窗口必须识别并丢弃，不得重复拼入 buffer！
        session.onIncomingData(peerLink(2, byteArrayOf(0x12, Iap2Codec.FT_FLAG_DATA.toByte()) + byteArrayOf(0x7F, 0x7F), seqOverride = firstSeq))
        session.onIncomingData(peerLink(2, byteArrayOf(0x12, Iap2Codec.FT_FLAG_LAST_DATA.toByte()) + jpegData.copyOfRange(9, 12)))

        assertEquals(1, receivedArtworks.size)
        assertEquals(0x12, receivedArtworks[0].first)
        assertArrayEquals(jpegData, receivedArtworks[0].second)

        // 空封面 Setup（size=0B）优雅返回 Cancel，不报错也不产生无效图片回调
        val emptySetup = ByteArray(10).apply {
            this[0] = 0x13
            this[1] = Iap2Codec.FT_FLAG_SETUP.toByte()
        }
        session.onIncomingData(peerLink(2, emptySetup))
        val emptyCancel = Iap2Codec.decodeLinkPacket(sentFrames.last())!!
        assertEquals(Iap2Codec.SESSION_ID_FILE_TRANSFER, emptyCancel.sessionId)
        assertArrayEquals(byteArrayOf(0x13, Iap2Codec.FT_FLAG_CANCEL.toByte()), emptyCancel.payload)
        assertEquals(1, receivedArtworks.size)
    }

    @Test
    fun nowPlayingFallbackArtworkAndNativeUpgrade() {
        val candidates = listOf(
            Song(mid = "1", title = "青花瓷 (Live)", artists = "某某翻唱", albumMid = "wrong_cover"),
            Song(mid = "2", title = "青花瓷", artists = "周杰伦", albumMid = "jay_qhc"),
            Song(mid = "3", title = "无关歌曲", artists = "林俊杰", albumMid = "jj_other"),
        )
        val matched = pickCarPlayFallbackCoverUrl("青花瓷", "周杰伦", candidates)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R500x500M000jay_qhc.jpg", matched)
        // 无匹配歌名时宁缺毋滥，返回空串避免错图
        assertEquals("", pickCarPlayFallbackCoverUrl("完全不存在的电台节目", "未知主播", candidates))

        val base = CarPlayNowPlayingState(connected = true).applyDelta(
            delta = CarPlayNowPlayingDelta(
                persistentId = 3001L,
                title = "青花瓷",
                artist = "周杰伦",
                artworkTransferId = 15,
                playbackStatus = CarPlayPlaybackStatus.PLAYING,
            ),
            nowRealtimeMs = 1_000L,
            allowAutoTakeover = true,
        )
        // 1. 原生封面尚未到达时，二级兜底封面生效且不篡改 artworkTransferId
        val withFallback = base.applyFallbackArtwork(url = matched, revision = 10L)
        assertEquals(matched, withFallback.artworkFileUri)
        assertTrue(withFallback.artworkIsFallback)
        assertEquals(15, withFallback.artworkTransferId)

        // 2. 随后 iAP2 Session 2 原生高清封面到达，无条件升级替换兜底封面
        val upgradedNative = withFallback.applyArtwork(
            transferId = 15,
            fileUri = "file:///data/cache/carplay_artwork/art_11.jpg",
            revision = 11L,
        )
        assertEquals("file:///data/cache/carplay_artwork/art_11.jpg", upgradedNative.artworkFileUri)
        assertFalse(upgradedNative.artworkIsFallback)
        // 已有原生封面时，迟到的兜底封面绝不倒灌覆写
        val ignoredFallback = upgradedNative.applyFallbackArtwork(url = matched, revision = 12L)
        assertEquals("file:///data/cache/carplay_artwork/art_11.jpg", ignoredFallback.artworkFileUri)
        assertFalse(ignoredFallback.artworkIsFallback)
    }

    @Test
    fun nowPlayingLyricTitleStreamKeepsTrackIdentityCoverAndFreezesFakeProgress() {
        // 场景 A：国内 iOS 音乐 App 开启「车载蓝牙歌词」，把每句歌词伪装成 4~8s 短曲目并重置 elapsedMs=0
        val line1 = CarPlayNowPlayingState(connected = true).applyDelta(
            delta = CarPlayNowPlayingDelta(
                title = "故事的小黄花",
                artist = "晴天 - 周杰伦",
                albumTitle = "叶惠美",
                durationMs = 5_000L,
                elapsedMs = 0L,
                playbackStatus = CarPlayPlaybackStatus.PLAYING,
                appName = "QQ音乐",
            ),
            nowRealtimeMs = 1_000L,
            allowAutoTakeover = true,
        ).applyFallbackArtwork(url = "https://y.gtimg.cn/music/photo_new/T002R500x500M000yhm.jpg", revision = 1L)

        assertTrue("首包超短时长应提前识别为歌词推流模式", line1.isLyricTitleStream)
        assertFalse("短歌词伪进度应判定为不可信并固定进度条", line1.hasReliableProgress)
        assertEquals(0L, line1.effectiveDurationMs)
        assertEquals(0L, line1.currentPositionMs(3_500L))
        assertEquals("晴天", line1.displayTitle)
        assertEquals("周杰伦", line1.displayArtist)
        assertEquals("故事的小黄花", line1.liveLyricLine)
        val seq1 = line1.trackSessionSeq
        val mid1 = line1.toVirtualSong().mid

        // 4 秒后第二句歌词到来（即使 App 随机改了 persistentId 且再次发 duration=6000/elapsed=0）
        val line2 = line1.applyDelta(
            delta = CarPlayNowPlayingDelta(
                persistentId = 9999L,
                title = "从出生那年就飘着",
                artist = "晴天 - 周杰伦",
                albumTitle = "叶惠美",
                durationMs = 6_000L,
                elapsedMs = 0L,
                playbackStatus = CarPlayPlaybackStatus.PLAYING,
            ),
            nowRealtimeMs = 5_000L,
            allowAutoTakeover = true,
        )
        assertEquals("同首歌歌词更新绝不能递增 trackSessionSeq", seq1, line2.trackSessionSeq)
        assertEquals("同首歌歌词更新绝不能改变虚拟 Song mid", mid1, line2.toVirtualSong().mid)
        assertEquals("同首歌歌词更新绝不能清空已有封面", "https://y.gtimg.cn/music/photo_new/T002R500x500M000yhm.jpg", line2.artworkFileUri)
        assertEquals("晴天", line2.displayTitle)
        assertEquals("从出生那年就飘着", line2.liveLyricLine)
        assertFalse(line2.hasReliableProgress)
        assertEquals(0L, line2.effectiveDurationMs)
        assertEquals(0L, line2.currentPositionMs(8_000L))

        // 真正切到下一首歌（歌手/专辑变化）：必须正确换曲并清空旧封面
        val realNext = line2.applyDelta(
            delta = CarPlayNowPlayingDelta(
                title = "江南",
                artist = "林俊杰",
                albumTitle = "第二天堂",
                durationMs = 267_000L,
                artworkTransferId = 2,
                elapsedMs = 0L,
                playbackStatus = CarPlayPlaybackStatus.PLAYING,
            ),
            nowRealtimeMs = 20_000L,
            allowAutoTakeover = true,
        )
        assertTrue(realNext.trackSessionSeq > seq1)
        assertEquals("", realNext.artworkFileUri)
        assertEquals("江南", realNext.displayTitle)
        assertEquals("林俊杰", realNext.displayArtist)
        assertTrue(realNext.hasReliableProgress)
        assertEquals(267_000L, realNext.effectiveDurationMs)
        assertEquals(5_000L, realNext.currentPositionMs(25_000L))

        // 场景 B：正常长曲目中途通过 title 推歌词（未破坏真实时长且进度正常递增）-> 保留锁定歌名、封面与真实进度
        val realWithCover = realNext.applyArtwork(
            transferId = 2,
            fileUri = "file:///cache/carplay_artwork/jj.jpg",
            revision = 2L,
        )
        val realWithLyric = realWithCover.applyDelta(
            delta = CarPlayNowPlayingDelta(
                title = "风到这里就是粘",
                artist = "林俊杰",
                albumTitle = "第二天堂",
                durationMs = 267_000L,
                elapsedMs = 15_000L,
            ),
            nowRealtimeMs = 35_000L,
            allowAutoTakeover = true,
        )
        assertEquals(realNext.trackSessionSeq, realWithLyric.trackSessionSeq)
        assertEquals("江南", realWithLyric.displayTitle)
        assertEquals("风到这里就是粘", realWithLyric.liveLyricLine)
        assertEquals("file:///cache/carplay_artwork/jj.jpg", realWithLyric.artworkFileUri)
        assertTrue(realWithLyric.hasReliableProgress)
        assertEquals(18_000L, realWithLyric.currentPositionMs(38_000L))
    }

    @Test
    fun nowPlayingSameAlbumNormalTrackSwitchIsNotMisclassifiedAsLyricStream() {
        // 场景 1：正常顺序听同一歌手同一张专辑，无蓝牙歌词模式；切歌首包省略 durationMs，但带新 persistentId + elapsedMs=0
        val track1 = CarPlayNowPlayingState(connected = true).applyDelta(
            delta = CarPlayNowPlayingDelta(
                persistentId = 1001L,
                title = "以父之名",
                artist = "周杰伦",
                albumTitle = "叶惠美",
                durationMs = 342_000L,
                artworkTransferId = 1,
                elapsedMs = 0L,
                playbackStatus = CarPlayPlaybackStatus.PLAYING,
            ),
            nowRealtimeMs = 1_000L,
            allowAutoTakeover = true,
        ).applyArtwork(transferId = 1, fileUri = "file:///cache/art1.jpg", revision = 1L)

        // 播了 120 秒后切到同专辑下一首（首包带新 persistentId 且未带 durationMs）
        val track2 = track1.applyDelta(
            delta = CarPlayNowPlayingDelta(
                persistentId = 1002L,
                title = "懦夫",
                artist = "周杰伦",
                albumTitle = "叶惠美",
                elapsedMs = 0L,
                playbackStatus = CarPlayPlaybackStatus.PLAYING,
            ),
            nowRealtimeMs = 121_000L,
            allowAutoTakeover = true,
        )
        assertTrue("同专辑正常切歌必须递增 trackSessionSeq", track2.trackSessionSeq > track1.trackSessionSeq)
        assertFalse("同专辑正常切歌绝不可误判为歌词推流模式", track2.isLyricTitleStream)
        assertEquals("懦夫", track2.displayTitle)
        assertEquals("", track2.liveLyricLine)
        assertTrue(track2.hasReliableProgress)

        // 场景 2：首包省略 persistentId 但进度从 60s 归零到 0s 切同专辑下一首，同样应判定为真切歌
        val track3 = track2.applyDelta(
            delta = CarPlayNowPlayingDelta(
                title = "晴天",
                elapsedMs = 0L,
                playbackStatus = CarPlayPlaybackStatus.PLAYING,
            ),
            nowRealtimeMs = 181_000L,
            allowAutoTakeover = true,
        )
        assertTrue(track3.trackSessionSeq > track2.trackSessionSeq)
        assertFalse(track3.isLyricTitleStream)
        assertEquals("晴天", track3.displayTitle)

        // 场景 3：无 albumTitle 但 artist="晴天 - 周杰伦" 的车载歌词流，首包 3 秒内翻句应释放首句歌词并解析真歌名
        val dashLyric1 = CarPlayNowPlayingState(connected = true).applyDelta(
            delta = CarPlayNowPlayingDelta(
                title = "故事的小黄花",
                artist = "晴天 - 周杰伦",
                durationMs = 0L,
                elapsedMs = 0L,
                playbackStatus = CarPlayPlaybackStatus.PLAYING,
            ),
            nowRealtimeMs = 1_000L,
            allowAutoTakeover = true,
        )
        val dashLyric2 = dashLyric1.applyDelta(
            delta = CarPlayNowPlayingDelta(
                title = "从出生那年就飘着",
                artist = "晴天 - 周杰伦",
                elapsedMs = 0L,
            ),
            nowRealtimeMs = 4_000L,
            allowAutoTakeover = true,
        )
        assertTrue(dashLyric2.isLyricTitleStream)
        assertEquals(dashLyric1.trackSessionSeq, dashLyric2.trackSessionSeq)
        assertEquals("晴天", dashLyric2.displayTitle)
        assertEquals("周杰伦", dashLyric2.displayArtist)
        assertEquals("晴天", dashLyric2.coverLookupTitle)
        assertEquals("从出生那年就飘着", dashLyric2.liveLyricLine)
    }

    @Test
    fun fallbackCoverLookupSupportsAlbumAndArtistInLyricMode() {
        val candidates = listOf(
            Song(mid = "1", title = "晴天", artists = "周杰伦", albumName = "叶惠美", albumMid = "jay_yhm"),
            Song(mid = "2", title = "其他歌", artists = "林俊杰", albumName = "江南", albumMid = "jj_jn"),
        )
        // 1. 歌词模式下歌名被歌词污染（传空 title），通过 albumTitle + artist 仍精准命中官方专辑封面
        val byAlbum = pickCarPlayFallbackCoverUrl(
            title = "",
            artist = "周杰伦",
            candidates = candidates,
            albumTitle = "叶惠美",
            allowArtistOnlyFallback = true,
        )
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R500x500M000jay_yhm.jpg", byAlbum)

        // 2. 连专辑名都缺失的歌词模式下，仅 allowArtistOnlyFallback=true 时精确匹配歌手封面；默认 false 宁缺毋滥
        val byArtistAllowed = pickCarPlayFallbackCoverUrl(
            title = "",
            artist = "周杰伦",
            candidates = candidates,
            albumTitle = "",
            allowArtistOnlyFallback = true,
        )
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R500x500M000jay_yhm.jpg", byArtistAllowed)
        assertEquals(
            "",
            pickCarPlayFallbackCoverUrl(
                title = "",
                artist = "周杰伦",
                candidates = candidates,
                albumTitle = "",
                allowArtistOnlyFallback = false,
            ),
        )
    }

    @Test
    fun nowPlayingHandlesPacketSplitStaleArtSwitchBackAudioTimerAndHevcConfig() {
        // 1. P1-09: 标准 HEVC Main (profile_idc=1) & Main10 (profile_idc=2) hvcC 配置必须识别为 HEVC，avcC 识别为 AVC
        fun buildStandardHvcc(profileIdc: Int): ByteArray = byteArrayOf(
            0x01, profileIdc.toByte(), 0x60, 0x00, 0x00, 0x00,
            0x90.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00,
            0x78, // general_level_idc
            0xF0.toByte(), 0x00, // min_spatial_segmentation_idc (高4位=1111)
            0xFC.toByte(),       // parallelismType (高6位=111111)
            0xFD.toByte(),       // chromaFormat=1 (高6位=111111)
            0xF8.toByte(),       // bitDepthLumaMinus8=0 (高5位=11111)
            0xF8.toByte(),       // bitDepthChromaMinus8=0 (高5位=11111)
            0x00, 0x00,          // avgFrameRate
            0x0F,                // lengthSizeMinusOne=3
            0x01,                // numOfArrays=1
            0xA0.toByte(),       // VPS (nalType=32)
            0x00, 0x01,          // numNalus=1
            0x00, 0x04,          // naluLen=4
            0x40, 0x01, 0x0C, 0x01,
        )
        val sampleAvcc = byteArrayOf(
            0x01, 0x64, 0x00, 0x28, 0xFF.toByte(), 0xE1.toByte(),
            0x00, 0x04, 0x67, 0x64, 0x00, 0x28,
            0x01, 0x00, 0x02, 0x68, 0xEE.toByte(),
        )
        assertTrue("HEVC Main hvcC 必须识别为 HEVC", CarPlayVideoDecoder.detectIsHevcCodecConfig(buildStandardHvcc(1)))
        assertTrue("HEVC Main10 hvcC 必须识别为 HEVC", CarPlayVideoDecoder.detectIsHevcCodecConfig(buildStandardHvcc(2)))
        assertFalse("H.264 avcC 必须识别为 AVC", CarPlayVideoDecoder.detectIsHevcCodecConfig(sampleAvcc))

        // 2. P1-15: 半路连接分包（首包仅 PLAYING/duration/elapsed，次包补齐 title/artist/album）不丢进度；同专辑增量切歌保留歌手专辑
        val half1 = CarPlayNowPlayingState(connected = true).applyDelta(
            delta = CarPlayNowPlayingDelta(
                playbackStatus = CarPlayPlaybackStatus.PLAYING,
                durationMs = 210_000L,
                elapsedMs = 90_000L,
            ),
            nowRealtimeMs = 1_000L,
            allowAutoTakeover = true,
        )
        val half2 = half1.applyDelta(
            delta = CarPlayNowPlayingDelta(
                persistentId = 5001L,
                title = "歌曲A",
                artist = "周杰伦",
                albumTitle = "叶惠美",
            ),
            nowRealtimeMs = 2_000L,
            allowAutoTakeover = true,
        )
        assertEquals(210_000L, half2.effectiveDurationMs)
        assertEquals(91_000L, half2.currentPositionMs(2_000L))
        assertEquals("歌曲A", half2.displayTitle)

        // 同专辑增量切歌省略 artist/albumTitle：保留共享歌手专辑，不退化成 "iPhone CarPlay"
        val incNext = half2.applyDelta(
            delta = CarPlayNowPlayingDelta(
                persistentId = 5002L,
                title = "歌曲B",
                durationMs = 230_000L,
                elapsedMs = 0L,
            ),
            nowRealtimeMs = 5_000L,
            allowAutoTakeover = true,
        )
        assertTrue(incNext.trackSessionSeq > half2.trackSessionSeq)
        assertEquals("歌曲B", incNext.displayTitle)
        assertEquals("周杰伦", incNext.displayArtist)
        assertEquals("叶惠美", incNext.albumTitle)

        // 3. P1-14 & P2-08: 正常 8 秒短 Intro 单曲首帧不误判为歌词；从短歌词切到 210 秒真歌曲恢复可信进度；
        //    普通歌曲播 4 秒切同专辑同长新歌（无 persistentId）正确切歌
        val shortIntro = CarPlayNowPlayingState(connected = true).applyDelta(
            delta = CarPlayNowPlayingDelta(
                title = "Intro",
                artist = "周杰伦",
                albumTitle = "叶惠美",
                durationMs = 8_000L,
                elapsedMs = 0L,
                playbackStatus = CarPlayPlaybackStatus.PLAYING,
            ),
            nowRealtimeMs = 1_000L,
            allowAutoTakeover = true,
        )
        assertFalse("普通 8 秒短单曲首帧不应直接误判为歌词", shortIntro.isLyricTitleStream)
        assertEquals("Intro", shortIntro.displayTitle)
        assertEquals(8_000L, shortIntro.effectiveDurationMs)

        // 短歌词模式切入 210 秒真长歌（即使同歌手同专辑）必须真切歌并恢复进度
        val shortLyricMode = shortIntro.applyDelta(
            delta = CarPlayNowPlayingDelta(title = "第二句短歌词", durationMs = 6_000L, elapsedMs = 0L),
            nowRealtimeMs = 5_000L,
            allowAutoTakeover = true,
        )
        assertTrue(shortLyricMode.isLyricTitleStream)
        val backToRealLong = shortLyricMode.applyDelta(
            delta = CarPlayNowPlayingDelta(
                title = "以父之名",
                artist = "周杰伦",
                albumTitle = "叶惠美",
                durationMs = 210_000L,
                elapsedMs = 0L,
            ),
            nowRealtimeMs = 9_000L,
            allowAutoTakeover = true,
        )
        assertTrue(backToRealLong.trackSessionSeq > shortLyricMode.trackSessionSeq)
        assertFalse(backToRealLong.isLyricTitleStream)
        assertTrue(backToRealLong.hasReliableProgress)
        assertEquals(210_000L, backToRealLong.effectiveDurationMs)

        // 播 4 秒后切同专辑同长歌曲（发 elapsedMs=0，无 persistentId）：正确切歌
        val quickNextSameAlbum = backToRealLong.applyDelta(
            delta = CarPlayNowPlayingDelta(
                title = "懦夫",
                artist = "周杰伦",
                albumTitle = "叶惠美",
                durationMs = 210_000L,
                elapsedMs = 0L,
            ),
            nowRealtimeMs = 13_000L,
            allowAutoTakeover = true,
        )
        assertTrue(quickNextSameAlbum.trackSessionSeq > backToRealLong.trackSessionSeq)
        assertFalse(quickNextSameAlbum.isLyricTitleStream)
        assertEquals("懦夫", quickNextSameAlbum.displayTitle)

        // 4. P1-16: 切歌新曲尚未声明 artworkTransferId 时，上一首迟到封面必须被拦截防止串图
        val staleAfterSwitch = quickNextSameAlbum.applyArtwork(
            transferId = 7,
            fileUri = "file:///cache/old_song_a.jpg",
            revision = 99L,
        )
        assertEquals("新曲未声明 artworkTransferId 时必须拒收迟到旧封面", "", staleAfterSwitch.artworkFileUri)

        // 5. P1-18: 切回 QQ 音乐后冷却期内收到迟到 PLAYING，冷却结束后普通进度增量绝不能重新抢回音源
        val yielded = quickNextSameAlbum.deactivateMusicSource(nowRealtimeMs = 20_000L)
        assertFalse(yielded.activeAsMusicSource)
        val latePlayingInCooldown = yielded.applyDelta(
            delta = CarPlayNowPlayingDelta(playbackStatus = CarPlayPlaybackStatus.PLAYING, elapsedMs = 8_000L),
            nowRealtimeMs = 20_500L,
            allowAutoTakeover = false,
        )
        assertFalse(latePlayingInCooldown.activeAsMusicSource)
        val plainProgressAfterCooldown = latePlayingInCooldown.applyDelta(
            delta = CarPlayNowPlayingDelta(elapsedMs = 12_000L),
            nowRealtimeMs = 24_000L,
            allowAutoTakeover = true,
        )
        assertFalse("普通进度增量绝不可在切回 QQ 音乐后重新抢占音源", plainProgressAfterCooldown.activeAsMusicSource)

        // 6. P1-19: 纯音频流（无元数据状态）暂停 10 秒再恢复，恢复瞬间进度保持 5 秒而不重复叠加 15 秒
        val audioOnlyStart = CarPlayNowPlayingState(connected = true)
            .onAudioStreamActiveChanged(active = true, allowAutoTakeover = true, nowRealtimeMs = 1_000L)
        val audioOnlyStop = audioOnlyStart
            .onAudioStreamActiveChanged(active = false, allowAutoTakeover = true, nowRealtimeMs = 6_000L)
        assertEquals(5_000L, audioOnlyStop.currentPositionMs(10_000L))
        val audioOnlyResume = audioOnlyStop
            .onAudioStreamActiveChanged(active = true, allowAutoTakeover = true, nowRealtimeMs = 16_000L)
        assertEquals(5_000L, audioOnlyResume.currentPositionMs(16_000L))
        assertEquals(7_000L, audioOnlyResume.currentPositionMs(18_000L))

        // 7. P1-20 & P2-07: SetElapsedTimeAvailable=false 时 canSeek=false；半路接入 10 秒后带 "歌名 - 歌手" 仍解锁真歌名
        val nonSeekable = quickNextSameAlbum.applyDelta(
            delta = CarPlayNowPlayingDelta(setElapsedTimeAvailable = false),
            nowRealtimeMs = 15_000L,
            allowAutoTakeover = true,
        )
        assertFalse(nonSeekable.canSeek)

        val midJoin1 = CarPlayNowPlayingState(connected = true).applyDelta(
            delta = CarPlayNowPlayingDelta(
                title = "第一句半路歌词",
                artist = "晴天 - 周杰伦",
                durationMs = 269_000L,
                elapsedMs = 45_000L,
                playbackStatus = CarPlayPlaybackStatus.PLAYING,
            ),
            nowRealtimeMs = 1_000L,
            allowAutoTakeover = true,
        )
        val midJoin2 = midJoin1.applyDelta(
            delta = CarPlayNowPlayingDelta(
                title = "十秒后第二句歌词",
                artist = "晴天 - 周杰伦",
                elapsedMs = 55_000L,
            ),
            nowRealtimeMs = 11_000L,
            allowAutoTakeover = true,
        )
        assertTrue(midJoin2.isLyricTitleStream)
        assertEquals("晴天", midJoin2.displayTitle)
        assertEquals("周杰伦", midJoin2.displayArtist)
        assertEquals("十秒后第二句歌词", midJoin2.liveLyricLine)

        // 8. P2-10: FileTransfer 声明长度与实际收包不一致时应拒绝并回传 FT_FLAG_FAILURE
        val sentFtFlags = ArrayList<Int>()
        var receivedArtCount = 0
        val ftSession = CarPlayIap2OverWifiSession(
            accessoryNameProvider = { "领克 08" },
            btMacProvider = { "AA:BB:CC:DD:EE:FF" },
            sendRaw = { bytes, _, _ ->
                val pkt = Iap2Codec.decodeLinkPacket(bytes)
                if (pkt != null && pkt.sessionId == Iap2Codec.SESSION_ID_FILE_TRANSFER && pkt.payload.size >= 2) {
                    sentFtFlags.add(pkt.payload[1].toInt() and 0xFF)
                }
            },
            onNowPlayingDelta = {},
            onArtworkReceived = { _, _ -> receivedArtCount++ },
        )
        ftSession.start(forceRestart = true)
        ftSession.onIncomingData(Iap2Codec.DETECT_MAGIC)
        ftSession.onIncomingData(
            Iap2Codec.encodeLinkPacket(control = Iap2Codec.CTRL_SYN or Iap2Codec.CTRL_ACK, seq = 0, ack = 0x20, sessionId = 0),
        )
        val setupPayload = ByteArray(10).apply {
            this[0] = 5 // transferId
            this[1] = Iap2Codec.FT_FLAG_SETUP.toByte()
            this[9] = 100 // expectedSize = 100B
        }
        ftSession.onIncomingData(
            Iap2Codec.encodeLinkPacket(
                control = Iap2Codec.CTRL_ACK,
                seq = 1,
                ack = 0x20,
                sessionId = Iap2Codec.SESSION_ID_FILE_TRANSFER,
                payload = setupPayload,
            ),
        )
        val truncatedLast = ByteArray(2 + 20).apply {
            this[0] = 5
            this[1] = Iap2Codec.FT_FLAG_LAST_DATA.toByte()
            this[2] = 0xFF.toByte()
            this[3] = 0xD8.toByte()
            this[4] = 0xFF.toByte()
            this[5] = 0xE0.toByte()
        }
        ftSession.onIncomingData(
            Iap2Codec.encodeLinkPacket(
                control = Iap2Codec.CTRL_ACK,
                seq = 2,
                ack = 0x20,
                sessionId = Iap2Codec.SESSION_ID_FILE_TRANSFER,
                payload = truncatedLast,
            ),
        )
        assertEquals(0, receivedArtCount)
        assertTrue("长度不匹配的残缺封面必须回复 FT_FLAG_FAILURE", sentFtFlags.contains(Iap2Codec.FT_FLAG_FAILURE))
    }

    @Test
    fun voiceUplinkClassificationRtpHeaderPcm16EndianResamplerAndBtNormalization() {
        val allowMediaCfg = AudioRoutingConfig(allowCarPlayMediaPlayback = true)
        val headUnitPriorityCfg = AudioRoutingConfig(allowCarPlayMediaPlayback = false)
        val opus16 = CarPlayAudioFormats.parse(CarPlayAudioFormats.OPUS_16K_MONO)
        val opus24 = CarPlayAudioFormats.parse(CarPlayAudioFormats.OPUS_24K_MONO)
        val pcm16k = CarPlayAudioFormats.parse(CarPlayAudioFormats.PCM_16K_16B_MONO)

        // 1. 微信语音 / FaceTime：type=100 + audioType="default" + peerDataPort > 0 必须识别为双向语音通话并开麦
        val wechatVoice = CarPlayAudioStreamManager.classifyStream(
            streamType = 100,
            audioType = "default",
            spec = opus16,
            cfg = allowMediaCfg,
            peerDataPort = 51234,
        )
        assertTrue("微信语音 default+peerDataPort>0 必须开启双向语音上行", wechatVoice.isVoiceBiDir)
        assertTrue(wechatVoice.isVoiceAudio)
        assertFalse(wechatVoice.isNavOrAlert)
        assertFalse(wechatVoice.isCarPlayMedia)
        assertFalse(wechatVoice.suppressPlayback)

        // 即使在「车机音乐优先」模式下，微信语音通话也不应被归类为导航或静默
        val wechatVoiceHeadUnitMode = CarPlayAudioStreamManager.classifyStream(
            streamType = 100,
            audioType = "default",
            spec = pcm16k,
            cfg = headUnitPriorityCfg,
            peerDataPort = 51234,
        )
        assertTrue(wechatVoiceHeadUnitMode.isVoiceBiDir)
        assertTrue(wechatVoiceHeadUnitMode.isVoiceAudio)
        assertFalse(wechatVoiceHeadUnitMode.isNavOrAlert)

        // 单向 default（peerDataPort == 0）仍归头枕导航，不误开麦
        val oneWayDefault = CarPlayAudioStreamManager.classifyStream(
            streamType = 100,
            audioType = "default",
            spec = opus24,
            cfg = headUnitPriorityCfg,
            peerDataPort = 0,
        )
        assertFalse(oneWayDefault.isVoiceBiDir)
        assertFalse(oneWayDefault.isVoiceAudio)
        assertTrue(oneWayDefault.isNavOrAlert)

        // 显式 telephony / speechRecognition 均识别为双向语音
        val telephony = CarPlayAudioStreamManager.classifyStream(100, "telephony", opus16, allowMediaCfg, peerDataPort = 50000)
        assertTrue(telephony.isVoiceBiDir && telephony.isVoiceAudio && !telephony.isNavOrAlert)
        val siri = CarPlayAudioStreamManager.classifyStream(100, "speechRecognition", opus24, allowMediaCfg, peerDataPort = 50001)
        assertTrue(siri.isVoiceBiDir && siri.isVoiceAudio && !siri.isNavOrAlert)

        // 2. 上行 SRTP 包格式：PT 必须等于 streamType & 0x7F (100)，SSRC=0，8B AAD = header[4..12)，DataStream-Input-Encryption-Key 可解
        val sharedSecret = ByteArray(32) { (0x51 + it).toByte() }
        val connId = "7788990011223344"
        val crypto = CarPlaySrtpCrypto(connId, sharedSecret, null)
        val uplinkPayload = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88.toByte())
        val srtpPacket = crypto.encryptUplinkPacket(
            pcmPayload = uplinkPayload,
            payloadType = 100,
            sequenceNumber = 42,
            timestamp = 3200L,
            ssrc = 0,
        )
        assertEquals(0x80, srtpPacket[0].toInt() and 0xFF)
        assertEquals(100, srtpPacket[1].toInt() and 0x7F)
        assertEquals(42, ((srtpPacket[2].toInt() and 0xFF) shl 8) or (srtpPacket[3].toInt() and 0xFF))
        // SSRC bytes [8..11] 必须全为 0
        assertEquals(0, srtpPacket[8].toInt())
        assertEquals(0, srtpPacket[9].toInt())
        assertEquals(0, srtpPacket[10].toInt())
        assertEquals(0, srtpPacket[11].toInt())
        val inputKey = CarPlayCrypto.hkdfSha512(sharedSecret, "DataStream-Salt$connId", "DataStream-Input-Encryption-Key", 32)
        val nonce12 = ByteArray(12).also { System.arraycopy(srtpPacket, srtpPacket.size - 8, it, 4, 8) }
        val aad8 = srtpPacket.copyOfRange(4, 12)
        val cipherWithTag = srtpPacket.copyOfRange(12, srtpPacket.size - 8)
        val decryptedUplink = CarPlayCrypto.chacha20Poly1305Decrypt(inputKey, nonce12, cipherWithTag, aad8)
        assertArrayEquals(uplinkPayload, decryptedUplink)

        // 3. 线上 PCM16 网络大端转换判定 + 48k -> 32k/16k 单声道重采样 + RMS 电平计算
        assertTrue(CarPlayAudioFormats.shouldSwapWirePcm16Endian(CarPlayAudioCodec.PCM_16_LE))
        assertFalse(CarPlayAudioFormats.shouldSwapWirePcm16Endian(CarPlayAudioCodec.OPUS))
        assertFalse(CarPlayAudioFormats.shouldSwapWirePcm16Endian(CarPlayAudioCodec.AAC_LC))

        val src48kSamples = 960 // 20ms @ 48kHz
        val sine48k = ByteArray(src48kSamples * 2)
        for (i in 0 until src48kSamples) {
            val s = (sin(2.0 * PI * 1000.0 * i / 48_000.0) * 32767.0).roundToInt().coerceIn(-32768, 32767)
            sine48k[i * 2] = (s and 0xFF).toByte()
            sine48k[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        val (resampled32k, len32k) = CarPlayAudioFormats.resampleMonoPcm16(
            srcBytes = sine48k,
            srcLengthBytes = sine48k.size,
            srcRate = 48_000,
            dstRate = 32_000,
            dstSampleCount = 640,
        )
        assertEquals(640 * 2, len32k)
        val rmsSine = CarPlayAudioFormats.computePcm16RmsDbfs(resampled32k, len32k)
        assertEquals(-3.01, rmsSine, 0.35)
        val rmsSilence = CarPlayAudioFormats.computePcm16RmsDbfs(ByteArray(640))
        assertEquals(-96.0, rmsSilence, 0.01)

        // 4. 焦点槽位隔离（导航 / 通话 / Siri / 媒体互不污染）与纯混音 Duck 抑制策略
        assertEquals(
            StreamFocusCategory.NAVIGATION,
            CarPlayAudioRouter.resolveStreamFocusCategory(101, "default", routeAsNaviHeadrest = true),
        )
        assertEquals(
            StreamFocusCategory.VOICE,
            CarPlayAudioRouter.resolveStreamFocusCategory(100, "default", routeAsNaviHeadrest = false, routeAsVoiceCall = true),
        )
        assertEquals(
            StreamFocusCategory.VOICE,
            CarPlayAudioRouter.resolveStreamFocusCategory(100, "speechRecognition"),
        )
        assertEquals(
            StreamFocusCategory.MEDIA,
            CarPlayAudioRouter.resolveStreamFocusCategory(100, "media"),
        )
        assertTrue(CarPlayAudioRouter.shouldSuppressOwnMusicDuck(MusicCoexistPolicy.PURE_MIX_NO_DUCK))
        assertFalse(CarPlayAudioRouter.shouldSuppressOwnMusicDuck(MusicCoexistPolicy.NAVI_TRANSIENT_DUCK))

        // 5. disableBluetooth MAC 规范化与无 OPUS 编码器时的对称回退
        assertEquals("AA:BB:CC:DD:EE:FF", Iap2BluetoothEngine.normalizeBluetoothMac("aa:bb:cc:dd:ee:ff"))
        assertEquals("AA:BB:CC:DD:EE:FF", Iap2BluetoothEngine.normalizeBluetoothMac("aabbccddeeff"))
        assertEquals("01:23:45:67:89:AB", Iap2BluetoothEngine.normalizeBluetoothMac("01-23-45-67-89-ab"))
        assertNull(Iap2BluetoothEngine.normalizeBluetoothMac("invalid-mac"))

        val pcmFallbackInfo = CarPlayInfoBuilder.buildInfoMap(
            preset = DisplayPreset.SPLIT_1632x1344,
            deviceMac = "02:00:00:00:00:01",
            bluetoothMac = "02:00:00:00:00:02",
            pairingUuid = "00000000-0000-0000-0000-000000000001",
            ed25519PubKey32 = ByteArray(32),
            opusUplinkSupported = false,
        )
        @Suppress("UNCHECKED_CAST")
        val fmts = pcmFallbackInfo["audioFormats"] as List<Map<String, Any>>
        val telFmt = fmts.first { it["type"] == 100 && it["audioType"] == "telephony" }
        assertEquals(telFmt["audioInputFormats"], telFmt["audioOutputFormats"])
        val telMask = (telFmt["audioInputFormats"] as Number).toLong()
        assertEquals(0L, telMask and (CarPlayAudioFormats.OPUS_16K_MONO or CarPlayAudioFormats.OPUS_24K_MONO or CarPlayAudioFormats.OPUS_48K_MONO))
    }
}
