package com.qqmusic.car.carplay.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import com.qqmusic.car.spatial.EqConfig
import com.qqmusic.car.spatial.EqNativeEngine
import com.qqmusic.car.spatial.SpatialConfig
import com.qqmusic.car.spatial.StftSpatialEngine
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

data class AudioStreamClassification(
    val isNavOrAlert: Boolean,
    val isVoiceAudio: Boolean,
    val isVoiceBiDir: Boolean,
    val isCarPlayMedia: Boolean,
    val suppressPlayback: Boolean,
    val initialTrackSampleRate: Int,
)

data class AudioStreamSetupRequest(
    val streamType: Int, // 100 = MainAudio, 101 = AltAudio (Navigation), 102 = MainBuffered
    val audioType: String, // "default", "media", "alert", "telephony", "speechRecognition"
    val audioFormatMask: Long,
    val streamConnectionIdRaw: Long,
    val streamConnectionIdUnsigned: String,
    val peerAddress: InetAddress,
    val peerDataPort: Int,
    val samplesPerFrame: Int,
    val sessionSharedSecret32: ByteArray?,
    val explicitShk32: ByteArray?,
    val ownerSessionId: Long = 0L,
)

data class AudioStreamAllocation(
    val streamType: Int,
    val dataPort: Int,
    val controlPort: Int?,
    val streamConnectionIdRaw: Long,
)

data class AudioStats(
    val activeStreams: Int = 0,
    val activeLabel: String = "待命",
    val rxPackets: Long = 0L,
    val txMicPackets: Long = 0L,
    val cryptoMode: String = "-",
    val routedBus: String = "-",
    val spatialMediaActive: Boolean = false,
    val micStatus: String = "待命",
)

/**
 * 头枕导航/提示音直通轨道跨句复用键：
 * iPhone CarPlay 每句导航播报都会单独发起 `SETUP -> TEARDOWN`，
 * 复用同格式、同路由预设的 `AudioTrack` 可消除每句重复建轨与 AudioPolicy 路由重算抖动。
 */
data class HeadrestTrackKey(
    val sampleRate: Int,
    val channels: Int,
    val naviRoute: NaviAudioRoute,
    val targetBusAddress: String?,
)

/**
 * 无线 CarPlay 多路音频流管理器：
 * - `type=101` (AltAudio 导航播报)、`alert`、`telephony`、`speechRecognition`：
 *   始终走领克 08 实测低延迟主驾头枕通道（`bus1_system_sound_out`），零打断车机音乐；
 * - `type=100` (MainAudio 媒体音乐)：
 *   - 默认（车机音乐优先）：静默保活不打断 QQ 音乐；
 *   - 开启「允许 CarPlay 媒体音频」后：默认接入主工程开源 SAF 7.1.2 全景声（`bus3_system_sound_out`），
 *     无多声道总线时自动回落 `bus0_media_out` 立体声。
 */
class CarPlayAudioStreamManager(
    private val context: Context,
    private val configProvider: () -> AudioRoutingConfig,
    private val spatialConfigProvider: () -> SpatialConfig = { SpatialConfig() },
    private val eqConfigProvider: () -> EqConfig = { EqConfig() },
    private val eqBypassProvider: () -> Boolean = { false },
    private val onActiveMediaSampleRateChanged: (Int) -> Unit = {},
    private val onCarPlayMediaTakeover: () -> Boolean = { false },
    private val onCarPlayMediaFocusLost: () -> Unit = {},
    private val onCarPlayMediaStreamActiveChanged: (Boolean) -> Unit = {},
    private val log: (String) -> Unit,
    private val onStats: (AudioStats) -> Unit,
) {
    val router = CarPlayAudioRouter(context, log)

    private val streams = ConcurrentHashMap<Int, ActiveAudioStream>()
    private val headrestTrackPool = ReusableHeadrestTrackPool()
    private val totalRxPackets = AtomicLong(0L)
    private val totalTxMicPackets = AtomicLong(0L)

    @Volatile
    private var lastActiveLabel: String = "待命"

    @Volatile
    private var lastCryptoMode: String = "-"

    @Volatile
    private var lastRoutedBus: String = "-"

    @Volatile
    private var spatialMediaActive: Boolean = false

    @Volatile
    private var lastMicStatus: String = "待命"

    /**
     * 运行时探测本机是否具备可用 `audio/opus` 编码器（不仅校验 MediaCodec 清单，还会实际编码静音帧自检）：
     * 若无可用编码器，`/info` 将双向流（通话/Siri/default）上行自动回落 PCM，同时保留下行及导航 `type=101` 的 OPUS 48k 能力。
     */
    val isOpusEncoderSupported: Boolean by lazy {
        probeOpusCodecSupport()
    }

    private fun probeOpusCodecSupport(): Boolean {
        return try {
            val infos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            val decoders = mutableListOf<String>()
            val encoders = mutableListOf<String>()
            for (info in infos) {
                if (info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_AUDIO_OPUS, ignoreCase = true) }) {
                    if (info.isEncoder) encoders.add(info.name) else decoders.add(info.name)
                }
            }
            val runtimeOk = if (encoders.isNotEmpty()) {
                verifyOpusEncoderRuntime(16_000) && verifyOpusEncoderRuntime(24_000)
            } else {
                false
            }
            log(
                "[Audio] OPUS 编解码探测: decoders=${decoders.ifEmpty { listOf("none") }.joinToString(",")}, " +
                    "encoders=${encoders.ifEmpty { listOf("none") }.joinToString(",")}, selfTest=$runtimeOk",
            )
            runtimeOk
        } catch (t: Throwable) {
            log("[Audio] OPUS 编解码探测异常，上行回落 PCM: ${t.message}")
            false
        }
    }

    private fun verifyOpusEncoderRuntime(sampleRate: Int): Boolean {
        val enc = OpusAudioEncoder(sampleRate, 1) {}
        if (!enc.isReady) {
            enc.release()
            return false
        }
        return try {
            val silenceFrame = ByteArray((sampleRate / 50) * 2)
            var produced = false
            for (attempt in 0 until 4) {
                val out = enc.encode(silenceFrame)
                if (out.isNotEmpty() && !isOpusHeadMagic(out)) {
                    produced = true
                    break
                }
            }
            produced
        } catch (_: Throwable) {
            false
        } finally {
            enc.release()
        }
    }

    fun probeOutputBuses(): List<OutputBusSummary> {
        val buses = router.listOutputBuses()
        if (buses.isNotEmpty()) {
            val summary = buses.joinToString(", ") { "${it.address}(id=${it.id})" }
            log("[Audio] 检测到车机硬件总线: $summary")
        }
        return buses
    }

    fun setupStream(req: AudioStreamSetupRequest): AudioStreamAllocation {
        teardownStream(req.streamType)

        val spec = CarPlayAudioFormats.parse(req.audioFormatMask)
        val cfg = configProvider()
        val dataSocket = DatagramSocket(0, InetAddress.getByName("::"))
        dataSocket.receiveBufferSize = 256 * 1024
        dataSocket.soTimeout = 400

        // 协议约定：100(MainAudio)/101(AltAudio) 为低延迟 UDP 流不带 controlPort；
        // 仅 102(MainHighAudio) 无线高延迟媒体流携带 controlPort。
        val controlSocket = if (req.streamType == 102) {
            DatagramSocket(0, InetAddress.getByName("::"))
        } else {
            null
        }

        val cls = classifyStream(
            streamType = req.streamType,
            audioType = req.audioType,
            spec = spec,
            cfg = cfg,
            peerDataPort = req.peerDataPort,
        )
        val isNavOrAlert = cls.isNavOrAlert
        val isVoiceAudio = cls.isVoiceAudio
        val isVoiceBiDir = cls.isVoiceBiDir
        val isCarPlayMedia = cls.isCarPlayMedia
        val suppressPlayback = cls.suppressPlayback

        val crypto = CarPlaySrtpCrypto(
            streamConnectionIdUnsigned = req.streamConnectionIdUnsigned,
            sessionSharedSecret32 = req.sessionSharedSecret32,
            explicitShk32 = req.explicitShk32,
        )

        val active = ActiveAudioStream(
            req = req,
            spec = spec,
            initialConfig = cfg,
            initialSuppressPlayback = suppressPlayback,
            initialIsCarPlayMedia = isCarPlayMedia,
            initialIsNavOrAlert = isNavOrAlert,
            initialIsVoiceAudio = isVoiceAudio,
            isVoiceBiDir = isVoiceBiDir,
            initialTrackSampleRate = cls.initialTrackSampleRate,
            dataSocket = dataSocket,
            controlSocket = controlSocket,
            crypto = crypto,
        )
        streams[req.streamType] = active
        active.start()

        val tag = when {
            req.audioType.equals("telephony", ignoreCase = true) -> "通话(Telephony)"
            req.audioType.equals("speechRecognition", ignoreCase = true) -> "Siri语音"
            isVoiceBiDir -> "双向语音通话(${req.audioType.ifBlank { "default" }})"
            req.streamType == 101 -> "导航播报(AltAudio头枕)"
            req.audioType.equals("alert", ignoreCase = true) -> "导航/提示音(Alert头枕)"
            isNavOrAlert -> "导航/系统语音(${req.audioType.ifBlank { "default" }}头枕)"
            else -> "媒体(${req.audioType})"
        }
        val modeHint = when {
            suppressPlayback -> "静默保活·不打断车机音乐"
            isVoiceBiDir -> "双向通话·开启车机麦克风上行(peerPort=${req.peerDataPort})"
            isCarPlayMedia && cfg.routeCarPlayMediaToSaf712 -> "待命·首帧自动接入 SAF 7.1.2 全景声"
            isCarPlayMedia -> "待命·首帧自动立体声播放"
            else -> "实时解码播放"
        }
        log("[Audio] ✅ 已建流 $tag: ${spec.label} dataPort=${dataSocket.localPort} ($modeHint)")

        lastActiveLabel = when {
            suppressPlayback -> "车机音乐优先"
            isCarPlayMedia -> "CarPlay 媒体待命"
            else -> "$tag · ${spec.sampleRate / 1000}kHz"
        }
        publishStats()

        return AudioStreamAllocation(
            streamType = req.streamType,
            dataPort = dataSocket.localPort,
            controlPort = controlSocket?.localPort,
            streamConnectionIdRaw = req.streamConnectionIdRaw,
        )
    }

    fun flushAll() {
        streams.values.forEach { it.flush() }
    }

    /**
     * 响应 iPhone `POST /command` 的 `unduckAudio`：
     * 同步复位所有活跃导航流的本地 `focusActive` 状态，并触发 600ms 延迟释放导航焦点，
     * 杜绝“路由层已释放焦点但流内 `focusActive` 仍为 true 导致下句导航漏申请焦点”的状态错位。
     */
    fun onPeerUnduckAudio() {
        streams.values.forEach { it.onPeerUnduckAudio() }
        router.onNaviStreamIdle(immediate = false)
    }

    /**
     * 免重连秒生效：当用户在 CarPlay 连接态切换「允许 CarPlay 播放媒体音乐」、「走开源 SAF 7.1.2 全景声」
     * 或「导航路由总线」开关时，立即同步清理不匹配的跨句复用轨，并通知所有活跃流在自身音频接收线程安全热切。
     */
    fun applyRoutingConfigLive(newConfig: AudioRoutingConfig) {
        headrestTrackPool.invalidateIfRouteMismatch(newConfig.naviRoute)
        if (streams.isEmpty()) return
        streams.values.forEach { it.requestConfigRefresh(newConfig) }
    }

    /**
     * 当用户主动切回播放车机本机音乐（如 QQ 音乐）时调用：
     * 立即释放活跃 CarPlay 媒体流占用的领克独占 `bus3_system_sound_out` 轨道并设置短时防回弹冷却，
     * 确保本机音乐 100% 拿回全景声总线且不被 iPhone 惯性尾包反抢。
     * @return `true` 表示当时确实存在正在发声/占轨的 CarPlay 媒体流。
     */
    fun releaseMediaOutputsForHeadUnitPlayback(cooldownMs: Long = 1_500L): Boolean {
        var releasedAny = false
        for (active in streams.values) {
            if (active.yieldMediaOutputForHeadUnitNow(cooldownMs)) {
                releasedAny = true
            }
        }
        if (releasedAny) {
            router.onMediaStreamIdle()
            spatialMediaActive = streams.values.any { it.isUsingSpatialSink }
            lastActiveLabel = "车机音乐优先"
            publishStats()
        }
        return releasedAny
    }

    fun teardownStream(
        streamType: Int,
        ownerSessionId: Long = 0L,
        streamConnectionIdRaw: Long? = null,
    ) {
        val current = streams[streamType] ?: return
        if (!shouldTeardownStream(
                activeSessionId = current.req.ownerSessionId,
                activeConnectionIdRaw = current.req.streamConnectionIdRaw,
                requestSessionId = ownerSessionId,
                requestConnectionIdRaw = streamConnectionIdRaw,
            )
        ) {
            log(
                "[Audio] 忽略不匹配的回收请求 type=$streamType " +
                    "(reqSession=#$ownerSessionId/active=#${current.req.ownerSessionId}, " +
                    "reqConn=${streamConnectionIdRaw ?: "-"}, activeConn=${current.req.streamConnectionIdRaw})",
            )
            return
        }
        if (!streams.remove(streamType, current)) return
        // 单句导航 TEARDOWN 保留已初始化的头枕直通轨供下一句 0ms 复用，彻底避免反复创建/销毁 AudioTrack
        current.stop(preserveReusableHeadrestTrack = true)
        log("[Audio] 已回收音频流 type=$streamType (${current.req.audioType})")
        spatialMediaActive = streams.values.any { it.isUsingSpatialSink }
        if (streams.isEmpty()) {
            // 单句导航刚结束时保留 600ms 导航延迟释放窗口（保证连续两句无缝衔接且不丢 CAN_DUCK 抑制），立即清理媒体与语音焦点
            router.onMediaStreamIdle()
            router.onVoiceStreamIdle()
            lastActiveLabel = "待命"
        }
        publishStats()
    }

    /** 仅回收指定 RTSP 会话所建立的音频流，严防旧连接迟到退出误杀新连接音频。 */
    fun stopBySession(ownerSessionId: Long) {
        if (ownerSessionId == 0L) {
            stopAll()
            return
        }
        var stoppedAny = false
        val snapshot = streams.entries.toList()
        for ((streamType, active) in snapshot) {
            if (active.req.ownerSessionId == ownerSessionId && streams.remove(streamType, active)) {
                active.stop(preserveReusableHeadrestTrack = false)
                stoppedAny = true
            }
        }
        // 会话断开时同步释放归属该会话（或所有活跃流已清空时）的跨句复用头枕轨，杜绝任何句柄泄漏
        headrestTrackPool.clearForSession(ownerSessionId, forceClearAll = streams.isEmpty())
        if (!stoppedAny) return
        spatialMediaActive = streams.values.any { it.isUsingSpatialSink }
        if (streams.isEmpty()) {
            // 单句导航刚结束时保留 600ms 导航延迟释放窗口（保证连续两句无缝衔接且不丢 CAN_DUCK 抑制），立即清理媒体与语音焦点
            router.onMediaStreamIdle()
            router.onVoiceStreamIdle()
            lastActiveLabel = "待命"
        }
        publishStats()
    }

    fun stopAll() {
        val keys = streams.keys.toList()
        for (k in keys) {
            streams.remove(k)?.stop(preserveReusableHeadrestTrack = false)
        }
        headrestTrackPool.clearAndRelease()
        spatialMediaActive = false
        lastMicStatus = "待命"
        router.releaseAllFocus()
        lastActiveLabel = "待命"
        publishStats()
    }

    /**
     * 一键实车验证主驾头枕导航提示音（不打断车机 QQ 音乐播放）。
     */
    fun playHeadrestNaviTestTone(onResult: ((String) -> Unit)? = null) {
        Thread({
            val cfg = configProvider()
            val sampleRate = 48_000
            val channels = 2
            var track: AudioTrack? = null
            try {
                log("[AudioTest] 启动头枕导航音自测: route=${cfg.naviRoute.shortLabel}, policy=${cfg.musicPolicy.shortLabel}")
                router.onStreamActive(101, "alert", cfg)
                val (created, desc) = router.createTrack(101, "alert", sampleRate, channels, cfg)
                track = created
                lastRoutedBus = desc
                lastActiveLabel = "自测 · ${cfg.naviRoute.shortLabel}"
                publishStats()

                val totalSamples = (sampleRate * 1.15).toInt()
                val pcm = ShortArray(totalSamples * channels)
                for (i in 0 until totalSamples) {
                    val t = i.toDouble() / sampleRate.toDouble()
                    val sample = when {
                        t < 0.28 -> {
                            val env = (t / 0.012).coerceAtMost(1.0) * exp(-t * 9.5)
                            (0.45 * env * sin(2.0 * PI * 784.0 * t))
                        }
                        t < 0.65 -> {
                            val dt = t - 0.28
                            val env = (dt / 0.012).coerceAtMost(1.0) * exp(-dt * 7.5)
                            (0.48 * env * sin(2.0 * PI * 1046.5 * dt))
                        }
                        t < 1.05 -> {
                            val dt = t - 0.65
                            val env = sin(PI * (dt / 0.40)).coerceAtLeast(0.0)
                            0.28 * env * (0.65 * sin(2.0 * PI * 350.0 * dt) + 0.35 * sin(2.0 * PI * 700.0 * dt))
                        }
                        else -> 0.0
                    }
                    val v = (sample * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                    pcm[i * 2] = v
                    pcm[i * 2 + 1] = v
                }

                created.play()
                val actualDev = router.ensurePreferredDeviceIfMisrouted(
                    track = created,
                    streamType = 101,
                    audioType = "alert",
                    config = cfg,
                    routeAsNaviHeadrest = true,
                ) ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    created.routedDevice?.let { d -> "${d.address.ifBlank { d.productName }}(id=${d.id})" } ?: "default"
                } else {
                    "default"
                }
                lastRoutedBus = actualDev
                created.write(pcm, 0, pcm.size)
                val okMsg = "已向 ${cfg.naviRoute.shortLabel} 发出提示音 · 实测路由 [$actualDev]"
                log("[AudioTest] ✅ $okMsg")
                onResult?.invoke(okMsg)
                Thread.sleep(1200)
            } catch (t: Throwable) {
                val errMsg = "头枕导航音自测失败: ${t.message}"
                log("[AudioTest] ❌ $errMsg")
                onResult?.invoke(errMsg)
            } finally {
                releaseTrackSafely(track, flushFirst = false)
                router.onNaviStreamIdle(immediate = true)
                if (streams.isEmpty()) lastActiveLabel = "待命"
                publishStats()
            }
        }, "carplay-headrest-test").start()
    }

    private fun publishStats() {
        onStats(
            AudioStats(
                activeStreams = streams.size,
                activeLabel = lastActiveLabel,
                rxPackets = totalRxPackets.get(),
                txMicPackets = totalTxMicPackets.get(),
                cryptoMode = lastCryptoMode,
                routedBus = lastRoutedBus,
                spatialMediaActive = spatialMediaActive,
                micStatus = lastMicStatus,
            ),
        )
    }

    private inner class ActiveAudioStream(
        val req: AudioStreamSetupRequest,
        val spec: CarPlayAudioStreamSpec,
        initialConfig: AudioRoutingConfig,
        initialSuppressPlayback: Boolean,
        initialIsCarPlayMedia: Boolean,
        initialIsNavOrAlert: Boolean,
        initialIsVoiceAudio: Boolean,
        val isVoiceBiDir: Boolean,
        val initialTrackSampleRate: Int,
        val dataSocket: DatagramSocket,
        val controlSocket: DatagramSocket?,
        val crypto: CarPlaySrtpCrypto,
    ) {
        private var config: AudioRoutingConfig = initialConfig
        private var suppressPlayback: Boolean = initialSuppressPlayback
        private var isCarPlayMedia: Boolean = initialIsCarPlayMedia
        private var isNavOrAlert: Boolean = initialIsNavOrAlert
        private var isVoiceAudio: Boolean = initialIsVoiceAudio
        private var safFallbackTriggered: Boolean = false

        private val routeAsVoiceCall: Boolean
            get() = isVoiceBiDir && !req.audioType.equals("speechRecognition", ignoreCase = true)

        @Volatile
        private var learnedPeerDataPort: Int = req.peerDataPort

        @Volatile
        private var pendingLiveConfig: AudioRoutingConfig? = null

        private val running = AtomicBoolean(false)
        @Volatile
        private var track: AudioTrack? = null
        private var trackReusedFromPool: Boolean = false
        private var streamRouteDesc: String = "-"
        private var decodedSampleRate: Int = initialTrackSampleRate
        private var decodedChannels: Int = spec.channels.coerceIn(1, 2)
        private var trackSampleRate: Int = initialTrackSampleRate
        private var trackChannels: Int = if (decodedChannels <= 1) 2 else decodedChannels.coerceAtMost(2)
        private var monoToStereoScratch: ByteArray = ByteArray(0)
        private var pcmEndianScratch: ByteArray = ByteArray(0)
        @Volatile
        private var spatialSink: CarPlaySpatialMediaSink? = null
        private var stereoMediaEqEngine: EqNativeEngine? = null
        private var stereoEqScratch: ByteArray = ByteArray(0)
        private var aacDecoder: AacAudioDecoder? = null
        private var opusDecoder: OpusAudioDecoder? = null
        private var rxThread: Thread? = null
        private var ctrlThread: Thread? = null
        private var micThread: Thread? = null
        @Volatile
        private var focusActive = false

        @Volatile
        private var resetRtpDedup = false

        @Volatile
        private var pendingFocusLossRelease = false

        @Volatile
        private var yieldCooldownUntilMs = 0L

        val isUsingSpatialSink: Boolean
            get() = spatialSink != null

        fun onPeerUnduckAudio() {
            if (isNavOrAlert) {
                focusActive = false
            }
        }

        fun requestConfigRefresh(newConfig: AudioRoutingConfig) {
            yieldCooldownUntilMs = 0L
            pendingLiveConfig = newConfig
        }

        /** 由外部（如车机 QQ 音乐点击播放）跨线程即时调用：2ms 内释放独占 bus3 轨并防尾包反抢。 */
        fun yieldMediaOutputForHeadUnitNow(cooldownMs: Long): Boolean {
            if (!isCarPlayMedia) return false
            val hadActiveOutput = spatialSink != null || track != null || focusActive
            yieldCooldownUntilMs = SystemClock.elapsedRealtime() + cooldownMs
            pendingFocusLossRelease = true
            val oldSink = spatialSink
            if (oldSink != null) {
                spatialSink = null
                runCatching { oldSink.release() }
            }
            if (hadActiveOutput) {
                onActiveMediaSampleRateChanged(0)
                onCarPlayMediaStreamActiveChanged(false)
            }
            return hadActiveOutput
        }

        fun start() {
            if (running.getAndSet(true)) return

            if (!suppressPlayback) {
                if (isCarPlayMedia) {
                    // CarPlay 媒体流采用首帧懒建轨：连上但不放歌时不提前建 bus3 10ch 轨，零干扰车机 QQ 音乐！
                    ensureDecoderInitialized()
                } else {
                    // 导航/提示音/通话/Siri 预先建好头枕轨，确保首字零延迟响起
                    initOutputAndDecoder(allowSaf = false)
                }
            }

            rxThread = Thread({ rxLoop() }, "carplay-audio-rx-${req.streamType}").apply {
                priority = Thread.MAX_PRIORITY - 1
                start()
            }

            controlSocket?.let { cs ->
                ctrlThread = Thread({ controlLoop(cs) }, "carplay-audio-ctrl-${req.streamType}").apply { start() }
            }

            if (isVoiceBiDir) {
                // 双向通话/微信语音/Siri 建立时立即申请语音焦点，保证系统提前释放音乐总线并接通车机麦克风硬件
                router.onStreamActive(
                    streamType = req.streamType,
                    audioType = req.audioType,
                    config = config,
                    routeAsNaviHeadrest = false,
                    routeAsVoiceCall = routeAsVoiceCall,
                )
                focusActive = true
                micThread = Thread({ micUplinkLoop() }, "carplay-audio-mic-${req.streamType}").apply { start() }
            }
        }

        private fun initOutputAndDecoder(allowSaf: Boolean) {
            try {
                // 仅对 CarPlay 媒体音频启用开源 SAF 7.1.2 全景声；导航/通话/Siri 永远直通头枕总线！
                if (allowSaf && isCarPlayMedia && config.routeCarPlayMediaToSaf712) {
                    spatialSink = CarPlaySpatialMediaSink.createOrNull(
                        context = context,
                        inputSampleRate = decodedSampleRate,
                        spatialConfigProvider = spatialConfigProvider,
                        eqConfigProvider = eqConfigProvider,
                        eqBypassProvider = eqBypassProvider,
                        log = log,
                    )
                }

                if (spatialSink != null) {
                    spatialMediaActive = true
                    lastRoutedBus = spatialSink!!.routeDescription
                    lastActiveLabel = "CP媒体 · SAF 7.1.2"
                    onActiveMediaSampleRateChanged(48_000)
                    publishStats()
                } else {
                    initDirectAudioTrack()
                }

                ensureDecoderInitialized()
            } catch (t: Throwable) {
                log("[Audio] ❌ 音频输出初始化失败: ${t.message}")
            }
        }

        /** 媒体流首帧或复播首帧到来时按正确顺序执行：停 QQ 音乐释放 bus3 -> 申请唯一媒体焦点 -> 建 SAF/bus0 输出轨。 */
        private fun openMediaOutputOnFirstAudioFrame() {
            val releasedQqPipeline = runCatching { onCarPlayMediaTakeover() }.getOrDefault(false)
            if (releasedQqPipeline && config.routeCarPlayMediaToSaf712 && !safFallbackTriggered) {
                // 给 Media3 内部播放线程与领克 AudioFlinger 回收旧 bus3 10ch 句柄留足缓冲窗口
                runCatching { Thread.sleep(80L) }
            }
            if (!focusActive) {
                router.acquireMediaFocus(req.streamType, req.audioType, config) {
                    handleExternalMediaFocusLost()
                }
                focusActive = true
            }
            initOutputAndDecoder(allowSaf = !safFallbackTriggered)
            if (spatialSink != null || track != null) {
                onCarPlayMediaStreamActiveChanged(true)
            }
        }

        private fun handleExternalMediaFocusLost() {
            if (!isCarPlayMedia) return
            focusActive = false
            yieldCooldownUntilMs = SystemClock.elapsedRealtime() + 1_200L
            pendingFocusLossRelease = true
            val oldSink = spatialSink
            if (oldSink != null) {
                spatialSink = null
                runCatching { oldSink.release() }
            }
            onActiveMediaSampleRateChanged(0)
            onCarPlayMediaStreamActiveChanged(false)
            runCatching { onCarPlayMediaFocusLost() }
        }

        private fun canPoolHeadrestTrack(): Boolean = shouldPoolHeadrestTrack(
            isNavOrAlert = isNavOrAlert,
            isCarPlayMedia = isCarPlayMedia,
            isVoiceBiDir = isVoiceBiDir,
        )

        private fun buildHeadrestTrackKey(sampleRate: Int, channels: Int): HeadrestTrackKey {
            val targetBus = router.resolvePreferredBusAddress(
                streamType = req.streamType,
                audioType = req.audioType,
                config = config,
                routeAsNaviHeadrest = isNavOrAlert,
                routeAsVoiceCall = routeAsVoiceCall,
            )
            return HeadrestTrackKey(
                sampleRate = sampleRate,
                channels = channels,
                naviRoute = config.naviRoute,
                targetBusAddress = targetBus,
            )
        }

        private fun initDirectAudioTrack(allowPool: Boolean = true) {
            decodedChannels = decodedChannels.coerceIn(1, 2)
            trackSampleRate = decodedSampleRate.coerceIn(8000, 192_000)
            // 领克 08 `mixport_bus1_system_sound_out` 硬件固定为 48000Hz STEREO，
            // 单声道流统一以 2ch 建轨并对称展开 L=R，避免单侧发声或 FastMixer 降级。
            trackChannels = if (decodedChannels <= 1) 2 else decodedChannels.coerceAtMost(2)

            if (allowPool && canPoolHeadrestTrack()) {
                val key = buildHeadrestTrackKey(trackSampleRate, trackChannels)
                val pooled = headrestTrackPool.borrow(key)
                if (pooled != null) {
                    track = pooled.track
                    trackReusedFromPool = true
                    streamRouteDesc = pooled.routeDesc
                    lastRoutedBus = pooled.routeDesc
                    log(
                        "[Audio] AudioTrack 跨句复用就绪 (type=${req.streamType}, " +
                            "in=${decodedChannels}ch -> out=${trackSampleRate}Hz ${trackChannels}ch -> ${pooled.routeDesc}, reused)",
                    )
                    return
                }
            }

            val (created, desc) = router.createTrack(
                streamType = req.streamType,
                audioType = req.audioType,
                sampleRate = trackSampleRate,
                channels = trackChannels,
                config = config,
                routeAsNaviHeadrest = isNavOrAlert,
                routeAsVoiceCall = routeAsVoiceCall,
            )
            track = created
            trackReusedFromPool = false
            streamRouteDesc = desc
            lastRoutedBus = desc
            if (isCarPlayMedia) {
                runCatching { stereoMediaEqEngine?.release() }
                stereoMediaEqEngine = EqNativeEngine.createOrNull(trackSampleRate, trackChannels)
                onActiveMediaSampleRateChanged(trackSampleRate)
            }
            log(
                "[Audio] AudioTrack 就绪 (type=${req.streamType}, " +
                    "in=${decodedChannels}ch -> out=${trackSampleRate}Hz ${trackChannels}ch -> $desc)",
            )
        }

        private fun recreateDirectTrackAfterFailure(): AudioTrack? {
            val bad = track
            track = null
            trackReusedFromPool = false
            releaseTrackSafely(bad, flushFirst = true)
            initDirectAudioTrack(allowPool = false)
            return track
        }

        private fun verifyAndReportRoutedDeviceAfterPlay(activeTrack: AudioTrack) {
            val actual = router.ensurePreferredDeviceIfMisrouted(
                track = activeTrack,
                streamType = req.streamType,
                audioType = req.audioType,
                config = config,
                routeAsNaviHeadrest = isNavOrAlert,
                routeAsVoiceCall = routeAsVoiceCall,
            )
            if (actual != null) {
                streamRouteDesc = actual
                lastRoutedBus = actual
                log(
                    "[Audio] 🔊 type=${req.streamType} 开播上轨 -> 实际输出设备=$actual" +
                        if (trackReusedFromPool) " (reused)" else "",
                )
                publishStats()
            }
        }

        private fun ensureDecoderInitialized() {
            when (spec.codec) {
                CarPlayAudioCodec.AAC_LC, CarPlayAudioCodec.AAC_ELD -> {
                    if (aacDecoder == null) {
                        aacDecoder = AacAudioDecoder(
                            sampleRate = spec.sampleRate,
                            channels = spec.channels,
                            isEld = spec.codec == CarPlayAudioCodec.AAC_ELD,
                            log = log,
                        )
                    }
                }
                CarPlayAudioCodec.OPUS -> {
                    if (opusDecoder == null) {
                        opusDecoder = OpusAudioDecoder(
                            inputSampleRate = spec.sampleRate,
                            channels = spec.channels,
                            log = log,
                        )
                    }
                }
                CarPlayAudioCodec.PCM_16_LE, CarPlayAudioCodec.PCM_24_LE -> Unit
            }
        }

        private fun releasePlaybackOutputsOnly(abandonRouterFocus: Boolean = true) {
            val wasMedia = isCarPlayMedia
            val oldSink = spatialSink
            spatialSink = null
            runCatching { oldSink?.release() }
            runCatching { stereoMediaEqEngine?.release() }
            stereoMediaEqEngine = null
            val oldTrack = track
            track = null
            trackReusedFromPool = false
            releaseTrackSafely(oldTrack, flushFirst = true)
            if (focusActive) {
                focusActive = false
                if (abandonRouterFocus) {
                    when {
                        wasMedia -> router.onMediaStreamIdle()
                        isVoiceAudio -> router.onVoiceStreamIdle()
                        else -> router.onNaviStreamIdle(immediate = true)
                    }
                }
            }
            if (wasMedia) {
                onActiveMediaSampleRateChanged(0)
                onCarPlayMediaStreamActiveChanged(false)
            }
            spatialMediaActive = streams.values.any { it.isUsingSpatialSink }
        }

        /** 在 rxLoop 单线程内原子热切换路由配置（开关 CarPlay 媒体播放 / 切换 SAF 7.1.2 ↔ 立体声 / 切换导航路由，0 竞态免重连）。 */
        private fun applyConfigOnRxThread(nextCfg: AudioRoutingConfig): Boolean {
            val prevSuppress = suppressPlayback
            val prevUseSaf = config.routeCarPlayMediaToSaf712
            val prevIsMedia = isCarPlayMedia
            val prevNaviRoute = config.naviRoute
            val nextCls = classifyStream(
                streamType = req.streamType,
                audioType = req.audioType,
                spec = spec,
                cfg = nextCfg,
                peerDataPort = req.peerDataPort,
            )

            config = nextCfg
            isCarPlayMedia = nextCls.isCarPlayMedia
            isNavOrAlert = nextCls.isNavOrAlert
            isVoiceAudio = nextCls.isVoiceAudio
            suppressPlayback = nextCls.suppressPlayback
            if (prevNaviRoute != nextCfg.naviRoute) {
                headrestTrackPool.invalidateIfRouteMismatch(nextCfg.naviRoute)
            }

            if (suppressPlayback) {
                if (!prevSuppress || spatialSink != null || track != null) {
                    releasePlaybackOutputsOnly()
                    log("[Audio] 🔇 已实时静默 CarPlay 媒体流 type=${req.streamType}（免重连生效，车机 QQ 音乐优先）")
                    lastActiveLabel = "车机音乐优先"
                    publishStats()
                }
                return true
            }

            val needReopenOutput = shouldReopenOutputOnConfigChange(
                prevSuppress = prevSuppress,
                prevUseSaf = prevUseSaf,
                nextUseSaf = nextCfg.routeCarPlayMediaToSaf712,
                prevIsMedia = prevIsMedia,
                nextIsMedia = isCarPlayMedia,
                nextIsNavOrAlert = isNavOrAlert,
                prevNaviRoute = prevNaviRoute,
                nextNaviRoute = nextCfg.naviRoute,
                hasActiveOutput = spatialSink != null || track != null,
            )
            if (needReopenOutput) {
                safFallbackTriggered = false
                resetRtpDedup = true
                runCatching { aacDecoder?.flush() }
                runCatching { opusDecoder?.flush() }
                val hadActiveMediaOutput = spatialSink != null || track != null
                releasePlaybackOutputsOnly()
                ensureDecoderInitialized()
                if (!isCarPlayMedia) {
                    initOutputAndDecoder(allowSaf = false)
                } else if (hadActiveMediaOutput) {
                    // 正在放歌时热切 SAF 7.1.2 <-> 立体声，立即按新路径无缝续播；若当前未放歌则保持首帧懒建轨
                    openMediaOutputOnFirstAudioFrame()
                }
                val hint = when {
                    isUsingSpatialSink -> "开源 SAF 7.1.2 全景声"
                    isCarPlayMedia && config.routeCarPlayMediaToSaf712 -> "已就绪（首帧切入 SAF 7.1.2）"
                    isCarPlayMedia -> "立体声直通 (bus0)"
                    else -> "头枕通道"
                }
                log("[Audio] 🔊 已实时切换 CarPlay 音频流 type=${req.streamType} -> $hint（免重连生效）")
                lastActiveLabel = when {
                    isUsingSpatialSink -> "CP媒体 · SAF 7.1.2"
                    isCarPlayMedia -> "CarPlay 媒体已开启"
                    else -> "导航/提示 · ${trackSampleRate / 1000}kHz"
                }
                publishStats()
                return true
            }
            return false
        }

        /** SAF 7.1.2 多声道总线未切上或写入异常时，在 rxLoop 同线程瞬间熔断回落 bus0_media_out 立体声（保持焦点不断链）。 */
        private fun fallbackFromSpatialToStereo() {
            safFallbackTriggered = true
            val oldSink = spatialSink
            spatialSink = null
            runCatching { oldSink?.release() }
            spatialMediaActive = streams.values.any { it.isUsingSpatialSink }
            initDirectAudioTrack()
            lastActiveLabel = "CP媒体 · 立体声兜底"
            publishStats()
        }

        private fun ensureTrackMatchesDecodedFormat(newDecodedSampleRate: Int, newDecodedChannels: Int) {
            if (newDecodedSampleRate <= 0 || newDecodedChannels <= 0) return
            decodedSampleRate = newDecodedSampleRate
            decodedChannels = newDecodedChannels.coerceIn(1, 2)
            val sp = spatialSink
            if (sp != null) {
                sp.updateInputSampleRate(newDecodedSampleRate)
                return
            }
            val desiredTrackChannels = if (decodedChannels <= 1) 2 else decodedChannels.coerceAtMost(2)
            if (newDecodedSampleRate == trackSampleRate && desiredTrackChannels == trackChannels) return
            val old = track
            track = null
            trackReusedFromPool = false
            releaseTrackSafely(old, flushFirst = true)
            if (canPoolHeadrestTrack()) {
                headrestTrackPool.clearAndRelease()
            }
            val (created, desc) = router.createTrack(
                streamType = req.streamType,
                audioType = req.audioType,
                sampleRate = newDecodedSampleRate,
                channels = desiredTrackChannels,
                config = config,
                routeAsNaviHeadrest = isNavOrAlert,
                routeAsVoiceCall = routeAsVoiceCall,
            )
            track = created
            trackSampleRate = newDecodedSampleRate
            trackChannels = desiredTrackChannels
            streamRouteDesc = desc
            lastRoutedBus = desc
            if (isCarPlayMedia) {
                runCatching { stereoMediaEqEngine?.release() }
                stereoMediaEqEngine = EqNativeEngine.createOrNull(newDecodedSampleRate, desiredTrackChannels)
                onActiveMediaSampleRateChanged(newDecodedSampleRate)
            }
            log(
                "[Audio] 按解码器真实输出格式重建 AudioTrack: " +
                    "in=${decodedChannels}ch -> out=${newDecodedSampleRate}Hz ${desiredTrackChannels}ch -> $desc",
            )
        }

        fun flush() {
            resetRtpDedup = true
            spatialSink?.flush()
            runCatching { stereoMediaEqEngine?.reset() }
            runCatching { opusDecoder?.flush() }
            runCatching { aacDecoder?.flush() }
            runCatching { track?.pause() }
            runCatching { track?.flush() }
            runCatching { track?.play() }
        }

        fun stop(preserveReusableHeadrestTrack: Boolean = false) {
            if (!running.getAndSet(false)) return
            runCatching { dataSocket.close() }
            runCatching { controlSocket?.close() }
            val rx = rxThread; rxThread = null
            val ctrl = ctrlThread; ctrlThread = null
            val mic = micThread; micThread = null
            rx?.interrupt()
            ctrl?.interrupt()
            mic?.interrupt()
            val curThread = Thread.currentThread()
            if (rx != null && rx !== curThread) runCatching { rx.join(500) }
            if (ctrl != null && ctrl !== curThread) runCatching { ctrl.join(200) }
            if (mic != null && mic !== curThread) runCatching { mic.join(300) }
            runCatching { aacDecoder?.release() }
            aacDecoder = null
            runCatching { opusDecoder?.release() }
            opusDecoder = null
            runCatching { spatialSink?.release() }
            spatialSink = null
            runCatching { stereoMediaEqEngine?.release() }
            stereoMediaEqEngine = null
            if (isCarPlayMedia) {
                onActiveMediaSampleRateChanged(0)
                onCarPlayMediaStreamActiveChanged(false)
            }
            val oldTrack = track
            track = null
            trackReusedFromPool = false
            if (oldTrack != null) {
                val pooled = preserveReusableHeadrestTrack &&
                    canPoolHeadrestTrack() &&
                    runCatching { oldTrack.state == AudioTrack.STATE_INITIALIZED }.getOrDefault(false) &&
                    run {
                        // 仅当轨道正在播放时调一次 stop() 让头枕尾音完整排空播完（不 flush、不 release），供下句 0ms 复用
                        if (runCatching { oldTrack.playState == AudioTrack.PLAYSTATE_PLAYING }.getOrDefault(false)) {
                            runCatching { oldTrack.stop() }
                        }
                        headrestTrackPool.offer(
                            ownerSessionId = req.ownerSessionId,
                            key = buildHeadrestTrackKey(trackSampleRate, trackChannels),
                            track = oldTrack,
                            routeDesc = streamRouteDesc,
                        )
                    }
                if (!pooled) {
                    releaseTrackSafely(oldTrack, flushFirst = false)
                }
            }
            if (focusActive) {
                focusActive = false
                when {
                    isCarPlayMedia -> router.onMediaStreamIdle()
                    isVoiceAudio -> router.onVoiceStreamIdle()
                    else -> router.onNaviStreamIdle(immediate = !preserveReusableHeadrestTrack)
                }
            }
        }

        private fun rxLoop() {
            val buf = ByteArray(4096)
            val pkt = DatagramPacket(buf, buf.size)
            var streamPackets = 0L
            var decodedFrames = 0L
            var decryptFailures = 0L
            var dupPackets = 0L
            var writeErrors = 0L
            var lastPacketAtMs = 0L
            var trackPlaying = false
            val dedupWindow = RtpSeqDedupWindow()

            while (running.get() && !dataSocket.isClosed) {
                try {
                    if (pendingFocusLossRelease) {
                        pendingFocusLossRelease = false
                        releasePlaybackOutputsOnly(abandonRouterFocus = false)
                        dedupWindow.reset()
                        runCatching { aacDecoder?.flush() }
                        runCatching { opusDecoder?.flush() }
                        trackPlaying = false
                        safFallbackTriggered = false
                    }

                    pendingLiveConfig?.let { nextCfg ->
                        pendingLiveConfig = null
                        if (applyConfigOnRxThread(nextCfg)) {
                            trackPlaying = false
                        }
                    }

                    pkt.length = buf.size
                    dataSocket.receive(pkt)
                    if (isVoiceBiDir && learnedPeerDataPort <= 0 && pkt.port > 0) {
                        learnedPeerDataPort = pkt.port
                        log("[AudioMic] 从下行首包动态学习对端 UDP 端口: ${pkt.port}")
                    }

                    if (pendingFocusLossRelease) {
                        pendingFocusLossRelease = false
                        releasePlaybackOutputsOnly(abandonRouterFocus = false)
                        dedupWindow.reset()
                        runCatching { aacDecoder?.flush() }
                        runCatching { opusDecoder?.flush() }
                        trackPlaying = false
                        safFallbackTriggered = false
                    }

                    // 收到数据瞬间再次检查是否有待生效的开关热切换
                    pendingLiveConfig?.let { nextCfg ->
                        pendingLiveConfig = null
                        if (applyConfigOnRxThread(nextCfg)) {
                            trackPlaying = false
                        }
                    }

                    val frames = crypto.decryptPackets(buf, pkt.length)
                    if (frames.isEmpty()) {
                        decryptFailures++
                        if (decryptFailures <= 5 || decryptFailures % 100 == 0L) {
                            val ptPreview = if (pkt.length >= 2) (buf[1].toInt() and 0x7F) else -1
                            log("[Audio] ⚠️ type=${req.streamType} SRTP 解包失败 #$decryptFailures (len=${pkt.length}, pt=$ptPreview)")
                        }
                        continue
                    }

                    if (resetRtpDedup) {
                        resetRtpDedup = false
                        dedupWindow.reset()
                    }

                    for (dec in frames) {
                        if (!dedupWindow.markIfNew(dec.sequenceNumber, dec.timestamp)) {
                            dupPackets++
                            if (dupPackets <= 3 || dupPackets % 200 == 0L) {
                                log(
                                    "[Audio] 跳过重复/冗余 RTP 帧 #$dupPackets " +
                                        "(type=${req.streamType}, pt=${dec.payloadType}, seq=${dec.sequenceNumber}, ts=${dec.timestamp})",
                                )
                            }
                            continue
                        }

                        streamPackets++
                        val globalRx = totalRxPackets.incrementAndGet()
                        lastPacketAtMs = System.currentTimeMillis()

                        if (streamPackets == 1L) {
                            lastCryptoMode = dec.cryptoMode
                            log(
                                "[Audio] ✅ type=${req.streamType} 首包解密成功: mode=${dec.cryptoMode}, " +
                                    "pt=${dec.payloadType}, bytes=${dec.payload.size}",
                            )
                            publishStats()
                        } else if (globalRx % 250 == 0L) {
                            publishStats()
                        }

                        if (suppressPlayback) continue
                        if (isCarPlayMedia && yieldCooldownUntilMs > 0L) {
                            if (SystemClock.elapsedRealtime() < yieldCooldownUntilMs) {
                                // 车机音乐刚夺回总线后的短暂尾包静默丢弃，避免 iPhone 惯性尾包反向打断 QQ 音乐
                                continue
                            }
                            yieldCooldownUntilMs = 0L
                        }

                        val pcm16 = when (spec.codec) {
                            CarPlayAudioCodec.PCM_16_LE -> {
                                if (CarPlayAudioFormats.shouldSwapWirePcm16Endian(spec.codec)) {
                                    val (swapped, swappedLen) = CarPlayAudioFormats.swapPcm16Endian(
                                        srcBytes = dec.payload,
                                        lengthBytes = dec.payload.size,
                                        scratch = pcmEndianScratch,
                                    )
                                    pcmEndianScratch = swapped
                                    if (swappedLen == swapped.size) swapped else swapped.copyOf(swappedLen)
                                } else {
                                    dec.payload
                                }
                            }
                            CarPlayAudioCodec.PCM_24_LE -> CarPlayAudioFormats.convertPcm24LeToPcm16Le(dec.payload)
                            CarPlayAudioCodec.AAC_LC, CarPlayAudioCodec.AAC_ELD -> {
                                val decOut = aacDecoder?.decode(dec.payload) ?: ByteArray(0)
                                aacDecoder?.let { d ->
                                    if (d.outputSampleRate > 0 && d.outputChannels > 0) {
                                        val prev = track
                                        ensureTrackMatchesDecodedFormat(d.outputSampleRate, d.outputChannels)
                                        if (track !== prev) trackPlaying = false
                                    }
                                }
                                decOut
                            }
                            CarPlayAudioCodec.OPUS -> {
                                val decOut = opusDecoder?.decode(dec.payload) ?: ByteArray(0)
                                opusDecoder?.let { d ->
                                    if (d.outputSampleRate > 0 && d.outputChannels > 0) {
                                        val prev = track
                                        ensureTrackMatchesDecodedFormat(d.outputSampleRate, d.outputChannels)
                                        if (track !== prev) trackPlaying = false
                                    }
                                }
                                decOut
                            }
                        }
                        if (pcm16.isEmpty()) continue
                        decodedFrames++

                        // 媒体流首帧或静默归还总线后的复播首帧：先停 QQ 音乐释放 bus3、申焦点，再建输出轨
                        if (isCarPlayMedia && spatialSink == null && track == null) {
                            openMediaOutputOnFirstAudioFrame()
                            trackPlaying = false
                        }

                        if (decodedFrames == 1L) {
                            log(
                                "[Audio] ✅ type=${req.streamType} 首帧解码产出 PCM: " +
                                    "bytes=${pcm16.size}, rate=${decodedSampleRate}Hz, ch=${decodedChannels}, saf=${spatialSink != null}",
                            )
                        }

                        val spSink = spatialSink
                        if (spSink != null) {
                            val safOk = if (decodedChannels <= 1) {
                                val (expanded, expandedLen) = CarPlayAudioFormats.expandMonoPcm16ToStereo(
                                    monoBytes = pcm16,
                                    lengthBytes = pcm16.size,
                                    scratch = monoToStereoScratch,
                                )
                                monoToStereoScratch = expanded
                                spSink.writeStereoPcm16(expanded, expandedLen)
                            } else {
                                spSink.writeStereoPcm16(pcm16, pcm16.size)
                            }
                            if (safOk) {
                                continue
                            }
                            // 多声道总线未切上或写入异常：立即无缝熔断回落立体声 bus0_media_out 播放当前帧（焦点不断链）！
                            fallbackFromSpatialToStereo()
                            trackPlaying = false
                        }

                        var t = track ?: continue
                        val holdingFocus = when {
                            isCarPlayMedia -> focusActive
                            isVoiceAudio -> focusActive && router.isVoiceFocusHeld()
                            else -> focusActive && router.isNaviFocusHeld()
                        }
                        if (!holdingFocus) {
                            if (isCarPlayMedia) {
                                runCatching { onCarPlayMediaTakeover() }
                            }
                            router.onStreamActive(
                                streamType = req.streamType,
                                audioType = req.audioType,
                                config = config,
                                routeAsNaviHeadrest = isNavOrAlert,
                                routeAsVoiceCall = routeAsVoiceCall,
                                onMediaFocusLost = { handleExternalMediaFocusLost() },
                            )
                            focusActive = true
                        }
                        if (!trackPlaying) {
                            val playOk = runCatching { t.play() }.isSuccess
                            if (!playOk) {
                                log("[Audio] ⚠️ type=${req.streamType} AudioTrack.play 异常 (reused=$trackReusedFromPool)，立即重建轨道")
                                val rebuilt = recreateDirectTrackAfterFailure() ?: continue
                                if (runCatching { rebuilt.play() }.isFailure) continue
                                t = rebuilt
                            }
                            trackPlaying = true
                            verifyAndReportRoutedDeviceAfterPlay(t)
                        }

                        // 单声道导航/语音统一对称展开为 L=R 双声道，匹配领克 bus1_system_sound_out (48kHz Stereo)
                        var pcmOut = pcm16
                        var pcmOutLen = pcm16.size
                        if (decodedChannels <= 1 && trackChannels == 2) {
                            val (expanded, expandedLen) = CarPlayAudioFormats.expandMonoPcm16ToStereo(
                                monoBytes = pcm16,
                                lengthBytes = pcm16.size,
                                scratch = monoToStereoScratch,
                            )
                            monoToStereoScratch = expanded
                            pcmOut = expanded
                            pcmOutLen = expandedLen
                        }
                        // 仅对无线 CarPlay 立体声媒体流同步应用全局专业 EQ / 等响度；导航/通话/Siri 永远直通零介入
                        if (isCarPlayMedia) {
                            stereoMediaEqEngine?.let { eq ->
                                val rawEqCfg = eqConfigProvider()
                                val effectiveBypass = eqBypassProvider() || !rawEqCfg.applyToCarPlayMedia
                                if (stereoEqScratch.size < pcmOutLen) {
                                    stereoEqScratch = ByteArray(pcmOutLen)
                                }
                                if (eq.syncAndProcessCopyIfActive(
                                        config = rawEqCfg,
                                        bypassAudition = effectiveBypass,
                                        srcBytes = pcmOut,
                                        dstScratch = stereoEqScratch,
                                        lengthBytes = pcmOutLen,
                                        format = StftSpatialEngine.InputPcmFormat.PCM_16,
                                    )
                                ) {
                                    pcmOut = stereoEqScratch
                                }
                            }
                        }
                        var written = runCatching {
                            t.write(pcmOut, 0, pcmOutLen, AudioTrack.WRITE_BLOCKING)
                        }.getOrElse {
                            if (pendingFocusLossRelease || !running.get()) 0 else -1
                        }
                        if (written < 0 &&
                            !pendingFocusLossRelease &&
                            running.get() &&
                            (written == AudioTrack.ERROR_DEAD_OBJECT || trackReusedFromPool)
                        ) {
                            log("[Audio] ⚠️ type=${req.streamType} AudioTrack.write 返回 err=$written (reused=$trackReusedFromPool)，自动重建并重播当前帧")
                            val rebuilt = recreateDirectTrackAfterFailure()
                            if (rebuilt != null && runCatching { rebuilt.play() }.isSuccess) {
                                trackPlaying = true
                                verifyAndReportRoutedDeviceAfterPlay(rebuilt)
                                written = runCatching {
                                    rebuilt.write(pcmOut, 0, pcmOutLen, AudioTrack.WRITE_BLOCKING)
                                }.getOrElse { -1 }
                            } else {
                                trackPlaying = false
                            }
                        }
                        if (written < 0 && !pendingFocusLossRelease) {
                            writeErrors++
                            if (writeErrors <= 5 || writeErrors % 50 == 0L) {
                                log("[Audio] ⚠️ type=${req.streamType} AudioTrack.write 失败 #$writeErrors (err=$written)")
                            }
                        }
                    }
                } catch (_: SocketTimeoutException) {
                    if (pendingFocusLossRelease) {
                        pendingFocusLossRelease = false
                        releasePlaybackOutputsOnly(abandonRouterFocus = false)
                        dedupWindow.reset()
                        runCatching { aacDecoder?.flush() }
                        runCatching { opusDecoder?.flush() }
                        trackPlaying = false
                        safFallbackTriggered = false
                    }
                    pendingLiveConfig?.let { nextCfg ->
                        pendingLiveConfig = null
                        if (applyConfigOnRxThread(nextCfg)) {
                            trackPlaying = false
                        }
                    }
                    if (lastPacketAtMs > 0L && (System.currentTimeMillis() - lastPacketAtMs) >= 900L) {
                        if (isCarPlayMedia) {
                            if (spatialSink != null || track != null || focusActive) {
                                // CarPlay 媒体暂停/静默 900ms：彻底释放 bus3/bus0 输出轨归还独占总线给车机音乐（保留解码器），复播首帧秒重建
                                releasePlaybackOutputsOnly()
                                dedupWindow.reset()
                                runCatching { aacDecoder?.flush() }
                                runCatching { opusDecoder?.flush() }
                                trackPlaying = false
                                safFallbackTriggered = false
                                lastActiveLabel = "CarPlay 媒体待命"
                                publishStats()
                            }
                        } else if (focusActive && !isVoiceBiDir) {
                            focusActive = false
                            dedupWindow.reset()
                            if (trackPlaying) {
                                runCatching { track?.pause() }
                                runCatching { track?.flush() }
                                trackPlaying = false
                            }
                            router.onNaviStreamIdle(immediate = true)
                        }
                    }
                } catch (t: Throwable) {
                    if (running.get()) {
                        log("[Audio] type=${req.streamType} 接收结束: ${t.message}")
                    }
                    break
                }
            }
        }

        private fun controlLoop(cs: DatagramSocket) {
            val buf = ByteArray(1024)
            val pkt = DatagramPacket(buf, buf.size)
            var ctrlCount = 0L
            while (running.get() && !cs.isClosed) {
                try {
                    pkt.length = buf.size
                    cs.receive(pkt)
                    ctrlCount++
                    if (ctrlCount == 1L) {
                        val b1 = if (pkt.length >= 2) (buf[1].toInt() and 0xFF) else -1
                        log("[Audio] type=${req.streamType} controlPort 收到首包 (${pkt.length}B, b1=0x${b1.toString(16)})")
                    }
                } catch (_: Throwable) {
                    break
                }
            }
        }

        @SuppressLint("MissingPermission")
        private fun openAudioRecorderWithFallback(
            targetSampleRate: Int,
            channelInMask: Int,
            bytesPerFrame: Int,
            targetSpf: Int,
        ): Triple<AudioRecord, Int, Int>? {
            val sources = intArrayOf(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.DEFAULT,
            )
            val candidateRates = if (targetSampleRate == 48_000) {
                intArrayOf(48_000)
            } else {
                intArrayOf(targetSampleRate, 48_000)
            }
            for (rate in candidateRates) {
                val captureSpf = if (rate == targetSampleRate) {
                    targetSpf
                } else {
                    ((targetSpf.toLong() * rate.toLong() + targetSampleRate / 2L) / targetSampleRate.toLong())
                        .toInt()
                        .coerceAtLeast(160)
                }
                val pktBytes = captureSpf * bytesPerFrame
                val minBuf = AudioRecord.getMinBufferSize(rate, channelInMask, AudioFormat.ENCODING_PCM_16BIT)
                if (minBuf <= 0) {
                    log("[AudioMic] 采样率 ${rate}Hz 不受硬件输入支持 (minBuf=$minBuf)，尝试回退")
                    continue
                }
                val bufSize = minBuf.coerceAtLeast(pktBytes * 4)
                for (src in sources) {
                    var candidate: AudioRecord? = null
                    try {
                        candidate = AudioRecord(
                            src,
                            rate,
                            channelInMask,
                            AudioFormat.ENCODING_PCM_16BIT,
                            bufSize,
                        )
                        if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                            return Triple(candidate, rate, src)
                        }
                        candidate.release()
                    } catch (t: Throwable) {
                        runCatching { candidate?.release() }
                        log("[AudioMic] AudioRecord 建轨异常 (src=$src, rate=${rate}Hz): ${t.message}")
                    }
                }
            }
            return null
        }

        @SuppressLint("MissingPermission")
        private fun micUplinkLoop() {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                lastMicStatus = "未授麦克风权限"
                publishStats()
                log("[AudioMic] ⚠️ 缺少 RECORD_AUDIO 权限，无法开启通话/微信语音/Siri 麦克风上行！请在「设置 -> 无线 CarPlay」授予麦克风权限")
                return
            }
            val sr = spec.sampleRate.coerceIn(8000, 48000)
            val chIn = spec.channelInMask
            // OPUS 无线语音上行必须严格按 20ms 整帧（sr / 50）采集与步进 RTP 时间戳
            val spf = if (spec.codec == CarPlayAudioCodec.OPUS) {
                sr / 50
            } else {
                req.samplesPerFrame.takeIf { it in 80..2048 } ?: (sr / 50)
            }
            val targetPktBytes = spf * spec.bytesPerFramePcm16

            var recorder: AudioRecord? = null
            var opusEncoder: OpusAudioEncoder? = null
            try {
                if (spec.codec == CarPlayAudioCodec.OPUS) {
                    val enc = OpusAudioEncoder(sr, spec.channels, log)
                    if (!enc.isReady) {
                        lastMicStatus = "OPUS编码不可用"
                        publishStats()
                        log("[AudioMic] ⚠️ 系统不支持 OPUS 上行编码，跳过麦克风上行 (${sr}Hz)")
                        enc.release()
                        return
                    }
                    opusEncoder = enc
                }

                val opened = openAudioRecorderWithFallback(
                    targetSampleRate = sr,
                    channelInMask = chIn,
                    bytesPerFrame = spec.bytesPerFramePcm16,
                    targetSpf = spf,
                )
                if (opened == null) {
                    lastMicStatus = "麦克风打开失败"
                    publishStats()
                    log("[AudioMic] ❌ 所有 AudioSource 与采样率回退均建轨失败 (target=${sr}Hz)，对方将无法听到声音")
                    return
                }
                val (rec, captureRate, audioSource) = opened
                recorder = rec
                val captureSpf = if (captureRate == sr) {
                    spf
                } else {
                    ((spf.toLong() * captureRate.toLong() + sr / 2L) / sr.toLong()).toInt().coerceAtLeast(160)
                }
                val captureBytes = captureSpf * spec.bytesPerFramePcm16

                rec.startRecording()
                val resampleHint = if (captureRate != sr) " (48k->${sr / 1000}k重采样)" else ""
                lastMicStatus = "通话上行中 (${sr / 1000}kHz ${spec.codec.name})"
                publishStats()
                log(
                    "[AudioMic] ✅ 麦克风上行已启动 (target=${sr}Hz, capture=${captureRate}Hz$resampleHint, " +
                        "src=$audioSource, spf=$spf, codec=${spec.codec.name}, peerPort=${learnedPeerDataPort})",
                )

                val captureBuf = ByteArray(captureBytes)
                var resampleScratch = ByteArray(targetPktBytes)
                var wireEndianScratch = ByteArray(targetPktBytes)
                val payloadType = req.streamType and 0x7F
                var seq = 1
                var ts = 0L
                var localTxCount = 0L
                var consecutiveSilentFrames = 0
                var silentWarned = false

                while (running.get() && !dataSocket.isClosed) {
                    var read = 0
                    while (read < captureBuf.size && running.get()) {
                        val n = rec.read(captureBuf, read, captureBuf.size - read)
                        if (n <= 0) break
                        read += n
                    }
                    if (read < captureBuf.size) continue

                    val framePcmLe: ByteArray = if (captureRate != sr && spec.channels <= 1) {
                        val (resampled, resampledLen) = CarPlayAudioFormats.resampleMonoPcm16(
                            srcBytes = captureBuf,
                            srcLengthBytes = captureBuf.size,
                            srcRate = captureRate,
                            dstRate = sr,
                            dstSampleCount = spf,
                            scratch = resampleScratch,
                        )
                        resampleScratch = resampled
                        if (resampledLen == resampled.size) resampled else resampled.copyOf(resampledLen)
                    } else {
                        captureBuf
                    }

                    val checkRms = localTxCount < 105L || localTxCount % 250L == 0L
                    val rmsDb = if (checkRms) CarPlayAudioFormats.computePcm16RmsDbfs(framePcmLe) else -50.0
                    if (checkRms && !silentWarned) {
                        if (rmsDb <= -90.0) {
                            consecutiveSilentFrames++
                            if (consecutiveSilentFrames >= 100) {
                                silentWarned = true
                                log("[AudioMic] ⚠️ 连续 100 帧麦克风采集为纯静音 (${"%.1f".format(rmsDb)}dBFS)，请检查车机麦克风权限/隐私静音或原车蓝牙 HFP 占用")
                            }
                        } else {
                            consecutiveSilentFrames = 0
                        }
                    }

                    val wirePayload = if (opusEncoder != null) {
                        val encoded = opusEncoder.encode(framePcmLe)
                        if (encoded.isEmpty() || isOpusHeadMagic(encoded)) {
                            ts += spf.toLong()
                            continue
                        }
                        encoded
                    } else if (CarPlayAudioFormats.shouldSwapWirePcm16Endian(spec.codec)) {
                        val (swapped, swappedLen) = CarPlayAudioFormats.swapPcm16Endian(
                            srcBytes = framePcmLe,
                            lengthBytes = framePcmLe.size,
                            scratch = wireEndianScratch,
                        )
                        wireEndianScratch = swapped
                        if (swappedLen == swapped.size) swapped else swapped.copyOf(swappedLen)
                    } else {
                        framePcmLe
                    }

                    val dstPort = learnedPeerDataPort
                    if (dstPort <= 0) {
                        ts += spf.toLong()
                        continue
                    }

                    val srtp = crypto.encryptUplinkPacket(
                        pcmPayload = wirePayload,
                        payloadType = payloadType,
                        sequenceNumber = seq++,
                        timestamp = ts,
                        ssrc = 0,
                    )
                    ts += spf.toLong()
                    dataSocket.send(DatagramPacket(srtp, srtp.size, req.peerAddress, dstPort))
                    localTxCount++
                    val txTotal = totalTxMicPackets.incrementAndGet()
                    if (localTxCount == 1L || localTxCount % 250L == 0L) {
                        log(
                            "[AudioMic] TX #$localTxCount (pt=$payloadType, payload=${wirePayload.size}B, " +
                                "rms=${"%.1f".format(rmsDb)}dBFS, dst=${req.peerAddress.hostAddress}:$dstPort)",
                        )
                        publishStats()
                    } else if (txTotal % 250L == 0L) {
                        publishStats()
                    }
                }
            } catch (t: Throwable) {
                if (running.get()) {
                    log("[AudioMic] 麦克风上行结束: ${t.message}")
                }
            } finally {
                runCatching { opusEncoder?.release() }
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
                if (lastMicStatus.startsWith("通话上行中")) {
                    lastMicStatus = "待命"
                    publishStats()
                }
            }
        }
    }

    private class OpusAudioDecoder(
        inputSampleRate: Int,
        channels: Int,
        private val log: (String) -> Unit,
    ) {
        private var codec: MediaCodec? = null
        private var ptsUs: Long = 0L
        private val frameDurationUs: Long = 20_000L

        @Volatile
        var outputSampleRate: Int = 48_000
            private set

        @Volatile
        var outputChannels: Int = channels.coerceIn(1, 2)
            private set

        init {
            val ch = channels.coerceIn(1, 2)
            val opusHead = CarPlayAudioFormats.buildOpusHead(sampleRate = inputSampleRate, channels = ch, preSkip = 0)
            val csd1 = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(0L).array()
            val csd2 = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(80_000_000L).array()

            // Android Codec2 Opus 解码器内部统一按 48kHz 运行且 OpusHead 已携带原采样率，优先以 48k 配置
            val ratesToTry = if (inputSampleRate == 48_000) intArrayOf(48_000) else intArrayOf(48_000, inputSampleRate)
            var started: MediaCodec? = null
            var lastErr: Throwable? = null
            for (cfgRate in ratesToTry) {
                var mc: MediaCodec? = null
                try {
                    mc = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
                    val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, cfgRate, ch)
                    fmt.setByteBuffer("csd-0", ByteBuffer.wrap(opusHead))
                    fmt.setByteBuffer("csd-1", ByteBuffer.wrap(csd1))
                    fmt.setByteBuffer("csd-2", ByteBuffer.wrap(csd2))
                    mc.configure(fmt, null, null, 0)
                    mc.start()
                    started = mc
                    log("[AudioOpus] ✅ OPUS 解码器就绪 (in=${inputSampleRate}Hz cfg=${cfgRate}Hz ${ch}ch)")
                    break
                } catch (t: Throwable) {
                    lastErr = t
                    runCatching { mc?.release() }
                }
            }
            codec = started
            if (started == null) {
                log("[AudioOpus] ❌ OPUS 解码器初始化失败: ${lastErr?.message}")
            }
        }

        private var errorCount: Int = 0

        fun decode(opusFrame: ByteArray): ByteArray {
            val mc = codec ?: return ByteArray(0)
            if (opusFrame.isEmpty()) return ByteArray(0)
            return try {
                decodeFrameWithBackpressureDrain(
                    mc = mc,
                    frame = opusFrame,
                    ptsUs = ptsUs,
                    onQueued = { ptsUs += frameDurationUs },
                ) { fmt ->
                    if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        outputSampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        outputChannels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    log("[AudioOpus] 输出格式确认: ${outputSampleRate}Hz ${outputChannels}ch")
                }
            } catch (t: Throwable) {
                errorCount++
                if (errorCount <= 5 || errorCount % 100 == 0) {
                    log("[AudioOpus] ⚠️ 解码异常 #$errorCount (in=${opusFrame.size}B): ${t.javaClass.simpleName}: ${t.message}")
                }
                ByteArray(0)
            }
        }

        fun flush() {
            runCatching { codec?.flush() }
        }

        fun release() {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            codec = null
        }
    }

    private class OpusAudioEncoder(
        sampleRate: Int,
        channels: Int,
        private val log: (String) -> Unit,
    ) {
        private var codec: MediaCodec? = null
        private var ptsUs: Long = 0L
        private val frameDurationUs: Long = 20_000L

        val isReady: Boolean get() = codec != null

        init {
            val ch = channels.coerceIn(1, 2)
            var mc: MediaCodec? = null
            try {
                mc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
                val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, sampleRate, ch)
                val bitRate = when {
                    sampleRate >= 48_000 -> 48_000
                    sampleRate >= 24_000 -> 32_000
                    else -> 24_000
                }
                fmt.setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, (sampleRate / 50) * ch * 4)
                mc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                mc.start()
                codec = mc
                log("[AudioOpusEnc] ✅ OPUS 上行编码器就绪 (${sampleRate}Hz ${ch}ch)")
            } catch (t: Throwable) {
                runCatching { mc?.release() }
                log("[AudioOpusEnc] ⚠️ OPUS 编码器初始化失败: ${t.message}")
            }
        }

        fun encode(pcmFrame: ByteArray): ByteArray {
            val mc = codec ?: return ByteArray(0)
            return try {
                var inIdx = mc.dequeueInputBuffer(10_000L)
                if (inIdx < 0) {
                    // 若编码输出队列积压，先丢弃/消费一轮过期输出槽再重试，避免死锁丢帧
                    val drainInfo = MediaCodec.BufferInfo()
                    val staleIdx = mc.dequeueOutputBuffer(drainInfo, 0L)
                    if (staleIdx >= 0) mc.releaseOutputBuffer(staleIdx, false)
                    inIdx = mc.dequeueInputBuffer(5_000L)
                }
                if (inIdx >= 0) {
                    val inBuf = mc.getInputBuffer(inIdx)
                    inBuf?.clear()
                    inBuf?.put(pcmFrame)
                    mc.queueInputBuffer(inIdx, 0, pcmFrame.size, ptsUs, 0)
                    ptsUs += frameDurationUs
                }
                val info = MediaCodec.BufferInfo()
                var tries = 0
                while (tries < 6) {
                    tries++
                    // 跳过 INFO_OUTPUT_FORMAT_CHANGED 或 CODEC_CONFIG 后给予 5ms 充裕等待首帧，避免滞后
                    val outIdx = mc.dequeueOutputBuffer(info, if (tries == 1) 10_000L else 5_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> continue
                        outIdx >= 0 -> {
                            val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            val out = if (!isConfig && info.size > 0) {
                                val outBuf = mc.getOutputBuffer(outIdx)
                                val bytes = ByteArray(info.size)
                                if (outBuf != null) {
                                    outBuf.position(info.offset)
                                    outBuf.get(bytes)
                                }
                                bytes
                            } else {
                                ByteArray(0)
                            }
                            mc.releaseOutputBuffer(outIdx, false)
                            if (isConfig) continue
                            return out
                        }
                        else -> break
                    }
                }
                ByteArray(0)
            } catch (_: Throwable) {
                ByteArray(0)
            }
        }

        fun release() {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            codec = null
        }
    }

    private class AacAudioDecoder(
        private val sampleRate: Int,
        private val channels: Int,
        private val isEld: Boolean,
        private val log: (String) -> Unit,
    ) {
        private var codec: MediaCodec? = null
        private var ptsUs: Long = 0L
        private var consecutiveErrors: Int = 0
        private var totalErrors: Int = 0
        private var recreatedCount: Int = 0
        private val frameDurationUs: Long = if (isEld) (480_000_000L / sampleRate.coerceAtLeast(8000)) else (1_024_000_000L / sampleRate.coerceAtLeast(8000))

        @Volatile
        var outputSampleRate: Int = sampleRate
            private set

        @Volatile
        var outputChannels: Int = channels.coerceIn(1, 2)
            private set

        init {
            openCodec()
        }

        private fun openCodec() {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            codec = null
            var mc: MediaCodec? = null
            try {
                mc = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels)
                val profile = if (isEld) MediaCodecInfo.CodecProfileLevel.AACObjectELD else MediaCodecInfo.CodecProfileLevel.AACObjectLC
                fmt.setInteger(MediaFormat.KEY_AAC_PROFILE, profile)
                fmt.setInteger(MediaFormat.KEY_IS_ADTS, 0)
                fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
                val csd0 = CarPlayAudioFormats.buildAacAudioSpecificConfig(isEld, sampleRate, channels)
                fmt.setByteBuffer("csd-0", ByteBuffer.wrap(csd0))
                mc.configure(fmt, null, null, 0)
                mc.start()
                codec = mc
                val csdHex = csd0.joinToString("") { "%02X".format(it) }
                log("[AudioAAC] ✅ AAC 解码器就绪 (${sampleRate}Hz ${channels}ch, eld=$isEld, csd0=$csdHex)")
            } catch (t: Throwable) {
                runCatching { mc?.release() }
                log("[AudioAAC] ❌ AAC 解码器初始化失败: ${t.javaClass.simpleName}: ${t.message}")
            }
        }

        fun decode(aacFrame: ByteArray): ByteArray {
            val mc = codec ?: return ByteArray(0)
            if (aacFrame.isEmpty()) return ByteArray(0)
            return try {
                val pcm = decodeFrameWithBackpressureDrain(
                    mc = mc,
                    frame = aacFrame,
                    ptsUs = ptsUs,
                    onQueued = { ptsUs += frameDurationUs },
                ) { fmt ->
                    if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        outputSampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        outputChannels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    log("[AudioAAC] 输出格式确认: ${outputSampleRate}Hz ${outputChannels}ch")
                }
                consecutiveErrors = 0
                pcm
            } catch (t: Throwable) {
                totalErrors++
                consecutiveErrors++
                if (totalErrors <= 5 || totalErrors % 100 == 0) {
                    log("[AudioAAC] ⚠️ 解码异常 #$totalErrors (in=${aacFrame.size}B): ${t.javaClass.simpleName}: ${t.message}")
                }
                if (consecutiveErrors >= 3 && recreatedCount < 3) {
                    recreatedCount++
                    consecutiveErrors = 0
                    log("[AudioAAC] 🔄 连续解码异常，热重建 AAC 解码器 (#$recreatedCount)")
                    openCodec()
                }
                ByteArray(0)
            }
        }

        fun flush() {
            runCatching { codec?.flush() }
        }

        fun release() {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            codec = null
        }
    }

    /**
     * 64 槽环形 `(seq, timestamp)` 已播帧去重窗口：
     * - 无线 RED 冗余包中包含历史冗余块 + 最新主块：已播过的历史块自动跳过，丢包缺失的历史块立刻补上无缝衔接；
     * - 同时过滤 Wi-Fi 层连续重复投递的同一 RTP 包。
     */
    class RtpSeqDedupWindow(private val capacity: Int = 64) {
        private val seqRing = IntArray(capacity) { -1 }
        private val tsRing = LongArray(capacity) { -1L }
        private var size = 0
        private var cursor = 0

        fun reset() {
            size = 0
            cursor = 0
            seqRing.fill(-1)
            tsRing.fill(-1L)
        }

        /** 返回 true 表示新帧（并记入窗口），false 表示已播过的重复/冗余帧。 */
        fun markIfNew(seq: Int, timestamp: Long): Boolean {
            val n = size
            for (i in 0 until n) {
                if (seqRing[i] == seq && tsRing[i] == timestamp) {
                    return false
                }
            }
            seqRing[cursor] = seq
            tsRing[cursor] = timestamp
            cursor = (cursor + 1) % capacity
            if (size < capacity) size++
            return true
        }
    }

    /**
     * 单槽线程安全头枕导航/提示音 `AudioTrack` 复用池：
     * - 仅缓存非媒体、非双向通话的导航直通轨；
     * - 同格式同路线下句 0ms 借出，格式或路由不匹配、会话断开或 `stopAll()` 时立即释放旧轨，确保零句柄泄漏。
     */
    private class ReusableHeadrestTrackPool {
        data class Entry(
            val ownerSessionId: Long,
            val key: HeadrestTrackKey,
            val track: AudioTrack,
            val routeDesc: String,
        )

        private val lock = Any()
        private var cached: Entry? = null

        fun borrow(key: HeadrestTrackKey): Entry? {
            var evicted: AudioTrack? = null
            val candidate: Entry? = synchronized(lock) {
                val cur = cached ?: return null
                cached = null
                if (cur.key == key) {
                    cur
                } else {
                    evicted = cur.track
                    null
                }
            }
            if (evicted != null) {
                releaseTrackSafely(evicted, flushFirst = false)
            }
            if (candidate != null) {
                val healthy = runCatching { candidate.track.state == AudioTrack.STATE_INITIALIZED }.getOrDefault(false)
                if (healthy) {
                    runCatching { candidate.track.setVolume(AudioTrack.getMaxVolume()) }
                    return candidate
                }
                releaseTrackSafely(candidate.track, flushFirst = false)
            }
            return null
        }

        fun offer(
            ownerSessionId: Long,
            key: HeadrestTrackKey,
            track: AudioTrack,
            routeDesc: String,
        ): Boolean {
            if (!runCatching { track.state == AudioTrack.STATE_INITIALIZED }.getOrDefault(false)) {
                return false
            }
            var evicted: AudioTrack? = null
            synchronized(lock) {
                val prev = cached
                if (prev != null && prev.track !== track) {
                    evicted = prev.track
                }
                cached = Entry(
                    ownerSessionId = ownerSessionId,
                    key = key,
                    track = track,
                    routeDesc = routeDesc,
                )
            }
            if (evicted != null) {
                releaseTrackSafely(evicted, flushFirst = false)
            }
            return true
        }

        fun invalidateIfRouteMismatch(naviRoute: NaviAudioRoute) {
            val evicted: AudioTrack? = synchronized(lock) {
                val cur = cached
                if (cur != null && cur.key.naviRoute != naviRoute) {
                    cached = null
                    cur.track
                } else {
                    null
                }
            }
            if (evicted != null) {
                releaseTrackSafely(evicted, flushFirst = false)
            }
        }

        fun clearForSession(ownerSessionId: Long, forceClearAll: Boolean) {
            val evicted: AudioTrack? = synchronized(lock) {
                val cur = cached
                if (cur != null && (forceClearAll || ownerSessionId == 0L || cur.ownerSessionId == ownerSessionId)) {
                    cached = null
                    cur.track
                } else {
                    null
                }
            }
            if (evicted != null) {
                releaseTrackSafely(evicted, flushFirst = false)
            }
        }

        fun clearAndRelease() {
            val evicted: AudioTrack? = synchronized(lock) {
                val cur = cached
                cached = null
                cur?.track
            }
            if (evicted != null) {
                releaseTrackSafely(evicted, flushFirst = false)
            }
        }
    }

    companion object {
        /**
         * 统一安全释放 `AudioTrack`：
         * Android `AudioTrack.release()` 内部会自动执行一次 `stop()`；
         * 因此 `flushFirst = true` 时只需 `pause() -> flush() -> release()`，
         * `flushFirst = false` 时直接 `release()`，避免日志中出现 3 次连续冗余 `AudioTrack: stop(...)`。
         */
        internal fun releaseTrackSafely(track: AudioTrack?, flushFirst: Boolean) {
            if (track == null) return
            if (flushFirst) {
                if (runCatching { track.playState == AudioTrack.PLAYSTATE_PLAYING }.getOrDefault(false)) {
                    runCatching { track.pause() }
                }
                runCatching { track.flush() }
            }
            runCatching { track.release() }
        }

        /** 仅对非媒体、非双向通话的纯导航/提示音头枕直通轨启用跨句复用池。 */
        fun shouldPoolHeadrestTrack(
            isNavOrAlert: Boolean,
            isCarPlayMedia: Boolean,
            isVoiceBiDir: Boolean,
        ): Boolean = isNavOrAlert && !isCarPlayMedia && !isVoiceBiDir

        /** 判断实时配置热切时当前活跃音频流是否需要重建输出轨。 */
        fun shouldReopenOutputOnConfigChange(
            prevSuppress: Boolean,
            prevUseSaf: Boolean,
            nextUseSaf: Boolean,
            prevIsMedia: Boolean,
            nextIsMedia: Boolean,
            nextIsNavOrAlert: Boolean,
            prevNaviRoute: NaviAudioRoute,
            nextNaviRoute: NaviAudioRoute,
            hasActiveOutput: Boolean,
        ): Boolean {
            return prevSuppress ||
                (nextIsMedia && prevUseSaf != nextUseSaf) ||
                (prevIsMedia != nextIsMedia) ||
                (nextIsNavOrAlert && prevNaviRoute != nextNaviRoute) ||
                (!nextIsMedia && !hasActiveOutput)
        }
        /**
         * 精确分类 CarPlay 音频流：
         * - `type=101` (AltAudio) 与 `audioType="alert"` 永远归类为头枕导航/提示通道；
         * - `type=100` 且 `audioType="telephony" / "speechRecognition"` 归类为双向语音流；
         * - `type=100` 且 `audioType="default"`（或空串）：
         *   - 若 `SETUP` 携带 `peerDataPort > 0`（典型如微信语音 / FaceTime / 第三方 VoIP 通话），
         *     协议表明该流为双向实时语音通话，必须归类为 `isVoiceBiDir = true` 开启车机麦克风上行并走通话总线；
         *   - 若为单向流（`peerDataPort == 0`），常承载 16k/24k 单声道系统语音或第三方导航 Borrow 播报，
         *     当关闭 CarPlay 媒体音乐或该流为单声道/低采样语音时直推头枕导航总线且绝不静音丢弃；
         * - 仅 `audioType="media"`（及 `type=102/103` 或允许媒体时的单向立体声 default）归类为媒体流，受 `allowCarPlayMediaPlayback` 控制。
         */
        fun classifyStream(
            streamType: Int,
            audioType: String,
            spec: CarPlayAudioStreamSpec,
            cfg: AudioRoutingConfig,
            peerDataPort: Int = 0,
        ): AudioStreamClassification {
            val isExplicitVoiceAudio = audioType.equals("telephony", ignoreCase = true) ||
                audioType.equals("speechRecognition", ignoreCase = true)
            val isExplicitMedia = audioType.equals("media", ignoreCase = true) ||
                streamType == 102 ||
                streamType == 103
            val isDefaultType = audioType.isBlank() || audioType.equals("default", ignoreCase = true)
            val isDefaultBiDirVoice = streamType == 100 && isDefaultType && peerDataPort > 0
            val isVoiceAudio = isExplicitVoiceAudio || isDefaultBiDirVoice
            val isDefaultHeadrestRoute = streamType == 100 &&
                isDefaultType &&
                !isDefaultBiDirVoice &&
                (!cfg.allowCarPlayMediaPlayback || spec.channels <= 1 || spec.sampleRate <= 24_000)
            val isNavOrAlert = streamType == 101 ||
                audioType.equals("alert", ignoreCase = true) ||
                isDefaultHeadrestRoute
            val isVoiceBiDir = streamType == 100 && isVoiceAudio
            val isCarPlayMedia = !isNavOrAlert && !isVoiceAudio && (isExplicitMedia || (streamType == 100 && isDefaultType))
            val suppressPlayback = isCarPlayMedia && !cfg.allowCarPlayMediaPlayback
            // Android Codec2 Opus 解码器恒定以 48kHz 输出 PCM，直接按 48kHz 建轨（且对齐领克 48k 硬件总线）
            val initialTrackSampleRate = if (spec.codec == CarPlayAudioCodec.OPUS) 48_000 else spec.sampleRate
            return AudioStreamClassification(
                isNavOrAlert = isNavOrAlert,
                isVoiceAudio = isVoiceAudio,
                isVoiceBiDir = isVoiceBiDir,
                isCarPlayMedia = isCarPlayMedia,
                suppressPlayback = suppressPlayback,
                initialTrackSampleRate = initialTrackSampleRate,
            )
        }

        private fun isOpusHeadMagic(bytes: ByteArray): Boolean {
            return bytes.size >= 8 &&
                bytes[0] == 'O'.code.toByte() &&
                bytes[1] == 'p'.code.toByte() &&
                bytes[2] == 'u'.code.toByte() &&
                bytes[3] == 's'.code.toByte() &&
                bytes[4] == 'H'.code.toByte() &&
                bytes[5] == 'e'.code.toByte() &&
                bytes[6] == 'a'.code.toByte() &&
                bytes[7] == 'd'.code.toByte()
        }

        /**
         * 校验 TEARDOWN 请求是否命中当前活跃流，严防旧 RTSP 会话或上一轮已替换流的迟到 TEARDOWN 误杀新流。
         */
        fun shouldTeardownStream(
            activeSessionId: Long,
            activeConnectionIdRaw: Long,
            requestSessionId: Long,
            requestConnectionIdRaw: Long?,
        ): Boolean {
            if (requestSessionId != 0L && activeSessionId != 0L && activeSessionId != requestSessionId) {
                return false
            }
            if (requestConnectionIdRaw != null &&
                requestConnectionIdRaw != 0L &&
                activeConnectionIdRaw != 0L &&
                activeConnectionIdRaw != requestConnectionIdRaw
            ) {
                return false
            }
            return true
        }

        /**
         * 无线 CarPlay 低延迟音频流（尤其是导航/提示音）在 Wi-Fi 重传或冗余发包时可能出现完全相同
         * `(seq, timestamp)` 的连续 RTP 包；丢弃重复帧避免爆音与重叠播报。
         */
        fun isDuplicateRtpPacket(
            hasPrevious: Boolean,
            previousSeq: Int,
            previousTimestamp: Long,
            seq: Int,
            timestamp: Long,
        ): Boolean {
            return hasPrevious && previousSeq == seq && previousTimestamp == timestamp
        }

        private fun decodeFrameWithBackpressureDrain(
            mc: MediaCodec,
            frame: ByteArray,
            ptsUs: Long,
            onQueued: () -> Unit,
            onFormatChanged: (MediaFormat) -> Unit,
        ): ByteArray {
            var preDrained = ByteArray(0)
            var inIdx = mc.dequeueInputBuffer(10_000L)
            if (inIdx < 0) {
                preDrained = drainDecodedPcm(mc, onFormatChanged)
                inIdx = mc.dequeueInputBuffer(5_000L)
            }
            if (inIdx >= 0) {
                val inBuf = mc.getInputBuffer(inIdx)
                inBuf?.clear()
                inBuf?.put(frame)
                mc.queueInputBuffer(inIdx, 0, frame.size, ptsUs, 0)
                onQueued()
            }
            val postDrained = drainDecodedPcm(mc, onFormatChanged)
            return when {
                preDrained.isEmpty() -> postDrained
                postDrained.isEmpty() -> preDrained
                else -> ByteArray(preDrained.size + postDrained.size).apply {
                    System.arraycopy(preDrained, 0, this, 0, preDrained.size)
                    System.arraycopy(postDrained, 0, this, preDrained.size, postDrained.size)
                }
            }
        }

        private fun drainDecodedPcm(
            mc: MediaCodec,
            onFormatChanged: (MediaFormat) -> Unit,
        ): ByteArray {
            val info = MediaCodec.BufferInfo()
            var firstChunk: ByteArray? = null
            var extra: ByteArrayOutputStream? = null
            var loops = 0
            while (loops < 8) {
                loops++
                // 首帧未产出前（含格式变更后的下一轮）等待 10ms；拿到首帧后改用 0us 非阻塞顺手排空，零额外空等
                val timeoutUs = if (firstChunk == null) 10_000L else 0L
                val outIdx = mc.dequeueOutputBuffer(info, timeoutUs)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        onFormatChanged(mc.outputFormat)
                    }
                    outIdx >= 0 -> {
                        val outBuf = mc.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            val chunk = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.get(chunk)
                            if (firstChunk == null) {
                                firstChunk = chunk
                            } else {
                                if (extra == null) {
                                    extra = ByteArrayOutputStream(firstChunk.size + chunk.size)
                                    extra.write(firstChunk)
                                }
                                extra.write(chunk)
                            }
                        }
                        mc.releaseOutputBuffer(outIdx, false)
                    }
                    else -> break
                }
            }
            return extra?.toByteArray() ?: firstChunk ?: ByteArray(0)
        }
    }
}
