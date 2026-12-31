package com.qqmusic.car.carplay.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import kotlin.math.abs
import kotlin.math.roundToInt
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

data class VideoStats(
    val active: Boolean = false,
    val codec: String = "-",
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int = 0,
    val totalFrames: Long = 0L,
    val cryptoMode: String = "-",
)

/**
 * Hardware MediaCodec H.264 (AVC) / H.265 (HEVC) decoder rendering directly onto a Surface (zero-copy).
 * Handles avcC / hvcC -> Annex-B SPS/PPS/VPS extraction and AVCC 4-byte length-prefix -> Annex-B conversion.
 */
class CarPlayVideoDecoder(
    private val log: (String) -> Unit,
    private val onStats: (VideoStats) -> Unit,
    private val onRequestKeyFrame: () -> Unit = {},
    private val logPrefix: String = "[Video]",
    private val threadNamePrefix: String = "carplay-video",
    initialWidth: Int = 1632,
    initialHeight: Int = 1344,
) {
    private val lock = Any()
    private var codec: MediaCodec? = null
    private var surface: Surface? = null
    private var mimeType: String = MediaFormat.MIMETYPE_VIDEO_AVC
    @Volatile
    private var width: Int = initialWidth
    @Volatile
    private var height: Int = initialHeight
    private var lastConfigPacket: ByteArray? = null
    private var lastAnnexBCsd: ByteArray? = null
    private var lastIsHevc: Boolean = false
    private var naluLengthSize: Int = 4
    private var cryptoLabel: String = "-"

    // 每个 MediaCodec 实例持有独立停止令牌，避免重建解码器时新旧 drainThread 踩踏同一标志
    private var activeDrainToken: AtomicBoolean? = null
    private var drainThread: Thread? = null
    private var queuedInputFrames = 0L
    @Volatile
    private var totalFrames = 0L
    private var fpsWindowStart = 0L
    private var fpsWindowFrames = 0

    // 首帧 IDR 锁帧与画面停滞自动自愈状态
    @Volatile
    private var awaitingIdr: Boolean = true
    @Volatile
    private var firstIdrWaitStartMs: Long = 0L
    @Volatile
    private var lastKeyFrameReqAtMs: Long = 0L
    @Volatile
    private var lastOutputFrameAtMs: Long = 0L
    @Volatile
    private var codecStartedAtMs: Long = 0L
    @Volatile
    private var drainDead: Boolean = false
    @Volatile
    private var lastRecoveryAtMs: Long = 0L
    private var configuredAsAvcc: Boolean = true
    @Volatile
    private var inputFramesSinceLastOutput: Int = 0
    private var consecutiveInputTimeouts: Int = 0
    private var skippedNonIdrFrames: Int = 0

    fun setSurface(newSurface: Surface?) {
        var needKeyFrame = false
        synchronized(lock) {
            val surfaceChanged = surface !== newSurface
            surface = newSurface
            if (newSurface == null) {
                releaseCodecLocked()
                // 通知上层画布已解绑，切回 CarPlay 时可重新触发首帧护航；
                // isCarPlayConnected 仍由 rtspSession.videoStreamReady 保持在线，不会误回等待页。
                onStats(
                    VideoStats(
                        active = false,
                        codec = if (mimeType.contains("hevc")) "HEVC" else "H.264",
                        width = width,
                        height = height,
                        fps = 0,
                        totalFrames = 0L,
                        cryptoMode = cryptoLabel,
                    ),
                )
            } else {
                val cfg = lastConfigPacket
                if (cfg != null && (codec == null || surfaceChanged)) {
                    configureFromCodecDataLocked(cfg, lastIsHevc, width, height)
                    needKeyFrame = true
                }
            }
        }
        if (needKeyFrame) {
            requestKeyFrameThrottled(minIntervalMs = 200L, reason = "Surface 绑定重建")
        }
    }

    fun setCryptoLabel(label: String) {
        cryptoLabel = label
    }

    /**
     * Configures decoder from CarPlay opcode=1 payload (`avcC` or `hvcC` configuration box).
     */
    fun configureFromCodecData(configData: ByteArray, isHevc: Boolean, widthHint: Int, heightHint: Int) {
        var needKeyFrame = false
        synchronized(lock) {
            val normW = if (widthHint > 0) alignEvenDimension(widthHint) else 0
            val normH = if (heightHint > 0) alignEvenDimension(heightHint) else 0
            val prevCfg = lastConfigPacket
            val sameConfig = prevCfg != null && prevCfg.contentEquals(configData) &&
                lastIsHevc == isHevc &&
                (normW <= 0 || normW == width) &&
                (normH <= 0 || normH == height)
            if (sameConfig && codec != null && !drainDead) {
                return
            }
            lastConfigPacket = configData.copyOf()
            lastIsHevc = isHevc
            if (normW > 0) width = normW
            if (normH > 0) height = normH
            if (surface == null) {
                log("$logPrefix 已缓存解码配置 (${configData.size}B, hevc=$isHevc, ${width}×${height})，等待 Surface 就绪")
                return
            }
            configureFromCodecDataLocked(configData, isHevc, width, height)
            needKeyFrame = true
        }
        if (needKeyFrame) {
            requestKeyFrameThrottled(minIntervalMs = 250L, reason = "解码配置更新")
        }
    }

    /**
     * Submits a decrypted AVCC (length-prefixed NALU) or Annex-B frame to hardware MediaCodec.
     */
    fun submitFrame(frameBytes: ByteArray, ptsMicros: Long, headerSmallFlags: Int = 0) {
        var keyFrameReason: String? = null
        var keyFrameMinInterval = 550L

        synchronized(lock) {
            val now = System.currentTimeMillis()
            val cfg = lastConfigPacket
            if (drainDead && cfg != null && surface != null && (now - lastRecoveryAtMs) >= 1_200L) {
                log("$logPrefix 🔧 检测到输出线程异常退出，自动重建硬解并请求关键帧")
                recoverDecoderLocked("drainLoop 退出")
                keyFrameReason = "输出线程自愈"
                keyFrameMinInterval = 250L
                return@synchronized
            }

            val refTime = if (lastOutputFrameAtMs > 0L) lastOutputFrameAtMs else codecStartedAtMs
            val stallMs = if (refTime > 0L) now - refTime else 0L
            if (!awaitingIdr &&
                codec != null &&
                inputFramesSinceLastOutput >= STALL_INPUT_FRAMES_THRESHOLD &&
                stallMs >= STALL_TIMEOUT_MS &&
                (now - lastRecoveryAtMs) >= RECOVERY_COOLDOWN_MS &&
                cfg != null &&
                surface != null
            ) {
                log(
                    "$logPrefix 🔧 检测到画面停滞 (in=$inputFramesSinceLastOutput, stall=${stallMs}ms, out=$totalFrames)，" +
                        "自动重建硬解并请求关键帧",
                )
                recoverDecoderLocked("画面停滞 ${stallMs}ms")
                keyFrameReason = "画面停滞自愈"
                keyFrameMinInterval = 250L
                return@synchronized
            }

            val c = codec ?: return
            // 优先遵循已解析的 AVC/HVCC 配置模式，防止首 NALU 长度 256~511B（00 00 01 xx）被误判为 3 字节 Annex-B 起始码；
            // 仅当未配置为 AVCC 或帧不满足完整 AVCC 长度边界且具备 Annex-B 起始码时才按 Annex-B 处理。
            val converted: ByteArray
            val isSync: Boolean
            val hasParamPrefix: Boolean
            if (configuredAsAvcc && naluLengthSize == 4) {
                val scanResult = convertAvcc4InPlaceAndScan(frameBytes, lastIsHevc, headerSmallFlags)
                if (scanResult >= 0) {
                    converted = frameBytes
                    isSync = (scanResult and SCAN_FLAG_SYNC) != 0
                    hasParamPrefix = (scanResult and SCAN_FLAG_PARAM_SET) != 0
                } else if (startsWithAnnexB(frameBytes)) {
                    converted = frameBytes
                    isSync = isSyncFrame(converted, lastIsHevc, headerSmallFlags)
                    hasParamPrefix = hasParameterSetPrefix(converted, lastIsHevc)
                } else {
                    if (queuedInputFrames < 5L) {
                        log("[Video] ⚠️ 丢弃残缺/非法 AVCC4 视频帧 (raw=${frameBytes.size}B)")
                    }
                    keyFrameReason = "AVCC4 帧结构异常"
                    keyFrameMinInterval = 400L
                    return@synchronized
                }
            } else {
                val isAlreadyAnnexB = !configuredAsAvcc && startsWithAnnexB(frameBytes)
                converted = if (isAlreadyAnnexB) {
                    frameBytes
                } else {
                    val avccOut = convertAvccToAnnexB(frameBytes, naluLengthSize)
                    if (avccOut.isNotEmpty()) avccOut else if (startsWithAnnexB(frameBytes)) frameBytes else ByteArray(0)
                }
                if (converted.isEmpty()) {
                    if (queuedInputFrames < 5L) {
                        log("[Video] ⚠️ 视频帧 AVCC->AnnexB 转换结果为空 (raw=${frameBytes.size}B, naluLenSize=$naluLengthSize)")
                    }
                    keyFrameReason = "AVCC 帧结构异常"
                    keyFrameMinInterval = 400L
                    return@synchronized
                }
                isSync = isSyncFrame(converted, lastIsHevc, headerSmallFlags)
                hasParamPrefix = hasParameterSetPrefix(converted, lastIsHevc)
            }

            if (awaitingIdr) {
                if (isSync) {
                    awaitingIdr = false
                    if (skippedNonIdrFrames > 0) {
                        log("[Video] ✅ 已锁到 IDR 关键帧（跳过前置非关键帧=$skippedNonIdrFrames）")
                    }
                    skippedNonIdrFrames = 0
                } else {
                    val waitedMs = now - firstIdrWaitStartMs
                    if (waitedMs < MAX_IDR_WAIT_MS) {
                        skippedNonIdrFrames++
                        if (skippedNonIdrFrames == 1 || skippedNonIdrFrames % 30 == 0) {
                            log("[Video] 等待首个 IDR 关键帧，暂跳过非关键帧 #$skippedNonIdrFrames (${converted.size}B)")
                        }
                        keyFrameReason = "等待首个 IDR"
                        keyFrameMinInterval = 400L
                        return@synchronized
                    } else {
                        log("[Video] ⚠️ 等待显式 IDR 超时 (${waitedMs}ms)，放行当前帧尝试解锁")
                        awaitingIdr = false
                        skippedNonIdrFrames = 0
                    }
                }
            }

            // 前 3 帧或每次 IDR 关键帧前自动内联 SPS/PPS：分两次写入 InputBuffer，0 字节数组拼接分配
            val csd = lastAnnexBCsd
            val needInlineCsd = (queuedInputFrames < 3L || isSync) &&
                csd != null &&
                csd.isNotEmpty() &&
                !hasParamPrefix
            val totalSubmitBytes = if (needInlineCsd) csd!!.size + converted.size else converted.size

            try {
                val inIdx = c.dequeueInputBuffer(INPUT_DEQUEUE_TIMEOUT_US)
                if (inIdx >= 0) {
                    val buf: ByteBuffer = c.getInputBuffer(inIdx) ?: return
                    buf.clear()
                    if (totalSubmitBytes <= buf.capacity()) {
                        if (needInlineCsd) {
                            buf.put(csd!!)
                        }
                        buf.put(converted)
                        val flags = if (isSync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        c.queueInputBuffer(inIdx, 0, totalSubmitBytes, ptsMicros, flags)
                        queuedInputFrames++
                        inputFramesSinceLastOutput++
                        consecutiveInputTimeouts = 0
                        if (queuedInputFrames <= 5L) {
                            log("[Video] 已入队硬解帧 #$queuedInputFrames (${totalSubmitBytes}B, sync=$isSync, cap=${buf.capacity()}B)")
                        }
                    } else {
                        log("[Video] ⚠️ 帧过大超出 MediaCodec 缓冲 (${totalSubmitBytes}B > ${buf.capacity()}B)，重建解码器并请求关键帧")
                        c.queueInputBuffer(inIdx, 0, 0, ptsMicros, 0)
                        if (cfg != null && surface != null) {
                            recoverDecoderLocked("帧超缓冲")
                            keyFrameReason = "帧超缓冲自愈"
                            keyFrameMinInterval = 300L
                        }
                    }
                } else {
                    consecutiveInputTimeouts++
                    if (consecutiveInputTimeouts <= 4 || consecutiveInputTimeouts % 5 == 0) {
                        log(
                            "[Video] ⚠️ dequeueInputBuffer 超时 #$consecutiveInputTimeouts ($inIdx), " +
                                "queued=$queuedInputFrames, inSinceOut=$inputFramesSinceLastOutput, out=$totalFrames",
                        )
                    }
                    // H.264 丢任意一帧都可能导致参考链断裂，主动补发关键帧；连续超时直接重建 VPU 解码器
                    if (consecutiveInputTimeouts >= MAX_CONSECUTIVE_INPUT_TIMEOUTS &&
                        (now - lastRecoveryAtMs) >= RECOVERY_COOLDOWN_MS &&
                        cfg != null &&
                        surface != null
                    ) {
                        log("[Video] 🔧 连续输入超时 $consecutiveInputTimeouts 次，自动重建硬解并请求关键帧")
                        recoverDecoderLocked("连续输入超时")
                        keyFrameReason = "输入超时自愈"
                        keyFrameMinInterval = 250L
                    } else {
                        keyFrameReason = "输入丢帧补关键帧"
                        keyFrameMinInterval = 650L
                    }
                }
            } catch (t: Throwable) {
                log("[Video] 喂帧异常，自动重建解码器: ${t.javaClass.simpleName}: ${t.message}")
                if (cfg != null && surface != null) {
                    recoverDecoderLocked("喂帧异常")
                    keyFrameReason = "喂帧异常自愈"
                    keyFrameMinInterval = 250L
                }
            }
        }

        if (keyFrameReason != null) {
            requestKeyFrameThrottled(minIntervalMs = keyFrameMinInterval, reason = keyFrameReason!!)
        }
    }

    fun release() {
        synchronized(lock) {
            lastConfigPacket = null
            lastAnnexBCsd = null
            releaseCodecLocked()
            onStats(VideoStats())
        }
    }

    private fun requestKeyFrameThrottled(minIntervalMs: Long = 550L, reason: String = "") {
        val now = System.currentTimeMillis()
        if (now - lastKeyFrameReqAtMs < minIntervalMs) return
        lastKeyFrameReqAtMs = now
        if (reason.isNotBlank()) {
            log("$logPrefix 请求补发关键帧 ($reason)")
        }
        runCatching { onRequestKeyFrame() }
    }

    private fun recoverDecoderLocked(reason: String) {
        val cfg = lastConfigPacket ?: return
        if (surface == null) return
        lastRecoveryAtMs = System.currentTimeMillis()
        log("$logPrefix ♻️ 执行解码器热重建 ($reason)")
        configureFromCodecDataLocked(cfg, lastIsHevc, width, height)
    }

    private fun triggerAsyncRecoveryFromDrain(reason: String) {
        Thread({
            var recovered = false
            synchronized(lock) {
                val now = System.currentTimeMillis()
                if (drainDead &&
                    surface != null &&
                    lastConfigPacket != null &&
                    (now - lastRecoveryAtMs) >= 1_200L
                ) {
                    recoverDecoderLocked(reason)
                    recovered = true
                }
            }
            if (recovered) {
                requestKeyFrameThrottled(minIntervalMs = 200L, reason = "drain 异常自愈")
            }
        }, "$threadNamePrefix-recover").start()
    }

    private fun configureFromCodecDataLocked(
        configData: ByteArray,
        isHevc: Boolean,
        w: Int,
        h: Int,
    ) {
        releaseCodecLocked()
        val targetSurface = surface ?: return
        mimeType = if (isHevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
        configuredAsAvcc = !startsWithAnnexB(configData)
        val csd = if (isHevc) {
            naluLengthSize = if (configuredAsAvcc) ((configData.getOrNull(21)?.toInt() ?: 3) and 0x03) + 1 else 4
            extractHvccToAnnexB(configData)
        } else {
            naluLengthSize = if (configuredAsAvcc) ((configData.getOrNull(4)?.toInt() ?: 3) and 0x03) + 1 else 4
            extractAvccToAnnexB(configData)
        }
        lastAnnexBCsd = csd

        val targetW = alignEvenDimension(w)
        val targetH = alignEvenDimension(h)
        width = targetW
        height = targetH

        var createdCodec: MediaCodec? = null
        try {
            val (mc, lowLatencyUsed) = createAndStartCodec(
                mime = mimeType,
                w = targetW,
                h = targetH,
                configData = configData,
                isHevc = isHevc,
                csd = csd,
                targetSurface = targetSurface,
            )
            createdCodec = mc
            val now = System.currentTimeMillis()
            codec = mc
            queuedInputFrames = 0L
            totalFrames = 0L
            fpsWindowStart = now
            fpsWindowFrames = 0
            codecStartedAtMs = now
            lastOutputFrameAtMs = 0L
            inputFramesSinceLastOutput = 0
            consecutiveInputTimeouts = 0
            skippedNonIdrFrames = 0
            awaitingIdr = true
            firstIdrWaitStartMs = now
            drainDead = false

            val token = AtomicBoolean(true)
            activeDrainToken = token
            drainThread = Thread({ drainLoop(mc, token) }, "$threadNamePrefix-drain").apply { start() }
            log(
                "$logPrefix ✅ MediaCodec 硬解已启动 ($mimeType ${targetW}×${targetH}, " +
                    "lowLatency=$lowLatencyUsed, csd=${csd.size}B, naluLenSize=$naluLengthSize)",
            )
        } catch (t: Throwable) {
            if (createdCodec != null && createdCodec !== codec) {
                runCatching { createdCodec.stop() }
                runCatching { createdCodec.release() }
            }
            log("$logPrefix ❌ MediaCodec 初始化失败: ${t.javaClass.simpleName}: ${t.message ?: t.toString()}")
            releaseCodecLocked()
        }
    }

    private fun buildMediaFormat(
        mime: String,
        w: Int,
        h: Int,
        configData: ByteArray,
        isHevc: Boolean,
        csd: ByteArray,
        enableLowLatency: Boolean,
    ): MediaFormat {
        val format = MediaFormat.createVideoFormat(mime, w, h)
        // 显式给足输入缓冲（2MB），防止高分辨率 1632x1344 IDR 关键帧超过 Hantro 默认上限被静默丢弃
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 2 * 1024 * 1024)
        if (enableLowLatency && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1) }
        }
        if (!isHevc) {
            val (sps, pps) = extractAvccSpsPpsSeparate(configData)
            if (sps.isNotEmpty()) format.setByteBuffer("csd-0", ByteBuffer.wrap(sps))
            if (pps.isNotEmpty()) format.setByteBuffer("csd-1", ByteBuffer.wrap(pps))
            if (sps.isEmpty() && csd.isNotEmpty()) {
                format.setByteBuffer("csd-0", ByteBuffer.wrap(csd))
            }
        } else if (csd.isNotEmpty()) {
            format.setByteBuffer("csd-0", ByteBuffer.wrap(csd))
        }
        return format
    }

    /**
     * 安全创建并启动硬件 MediaCodec：
     * 领克 08 龙鹰一号 Hantro VC8000D (OMX.hantro.video.decoder.avc) 不支持 OMX_IndexConfigAndroidLowLatency，
     * 强设 KEY_LOW_LATENCY=1 会导致 ACodec 直接报错 -1010 (0xfffffc0e) 中止 configure()。
     * 因此仅当解码器明确声明支持 FEATURE_LowLatency 时才尝试开启，并在 configure 异常时自动去低延迟键回落。
     */
    private fun createAndStartCodec(
        mime: String,
        w: Int,
        h: Int,
        configData: ByteArray,
        isHevc: Boolean,
        csd: ByteArray,
        targetSurface: Surface,
    ): Pair<MediaCodec, Boolean> {
        val first = MediaCodec.createDecoderByType(mime)
        val supportsLowLatency = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && runCatching {
            first.codecInfo.getCapabilitiesForType(mime)
                .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)
        }.getOrDefault(false)

        try {
            val fmt = buildMediaFormat(mime, w, h, configData, isHevc, csd, enableLowLatency = supportsLowLatency)
            first.configure(fmt, targetSurface, null, 0)
            first.start()
            return first to supportsLowLatency
        } catch (t: Throwable) {
            runCatching { first.release() }
            if (!supportsLowLatency) throw t
            log("[Video] ⚠️ 开启 KEY_LOW_LATENCY 配置失败 (${t.message ?: t.javaClass.simpleName})，自动回落标准硬解模式")
            val fallback = MediaCodec.createDecoderByType(mime)
            try {
                val fmt = buildMediaFormat(mime, w, h, configData, isHevc, csd, enableLowLatency = false)
                fallback.configure(fmt, targetSurface, null, 0)
                fallback.start()
                return fallback to false
            } catch (fallbackErr: Throwable) {
                runCatching { fallback.release() }
                throw fallbackErr
            }
        }
    }

    private fun drainLoop(mc: MediaCodec, keepRunning: AtomicBoolean) {
        val info = MediaCodec.BufferInfo()
        var errCount = 0
        while (keepRunning.get()) {
            try {
                // 50ms 阻塞等待：有帧输出即时返回 0 延迟，空闲时唤醒频次砍半
                val outIdx = mc.dequeueOutputBuffer(info, 50_000L)
                when {
                    outIdx >= 0 -> {
                        mc.releaseOutputBuffer(outIdx, true)
                        totalFrames++
                        fpsWindowFrames++
                        inputFramesSinceLastOutput = 0
                        val now = System.currentTimeMillis()
                        lastOutputFrameAtMs = now
                        if (totalFrames == 1L) {
                            log("$logPrefix 🎉 首帧画面已硬解渲染上屏 (${width}×${height})！")
                        }
                        if (now - fpsWindowStart >= 1000L || totalFrames == 1L) {
                            val dt = (now - fpsWindowStart).coerceAtLeast(1L)
                            val fps = if (totalFrames == 1L) 1 else ((fpsWindowFrames * 1000L) / dt).toInt()
                            fpsWindowStart = now
                            fpsWindowFrames = 0
                            onStats(
                                VideoStats(
                                    active = true,
                                    codec = if (mimeType.contains("hevc")) "HEVC" else "H.264",
                                    width = width,
                                    height = height,
                                    fps = fps,
                                    totalFrames = totalFrames,
                                    cryptoMode = cryptoLabel,
                                ),
                            )
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val fmt = mc.outputFormat
                        val fw = runCatching { fmt.getInteger(MediaFormat.KEY_WIDTH) }.getOrDefault(width)
                        val fh = runCatching { fmt.getInteger(MediaFormat.KEY_HEIGHT) }.getOrDefault(height)
                        width = fw
                        height = fh
                        log("$logPrefix 输出格式确认: ${fw}×${fh}")
                    }
                }
            } catch (t: Throwable) {
                if (!keepRunning.get()) break
                errCount++
                if (errCount <= 3) {
                    log("$logPrefix ⚠️ drainLoop 异常 #$errCount: ${t.javaClass.simpleName}: ${t.message}")
                }
                if (t is IllegalStateException) {
                    drainDead = true
                    triggerAsyncRecoveryFromDrain("drainLoop ${t.javaClass.simpleName}")
                    break
                }
            }
        }
    }

    private fun releaseCodecLocked() {
        activeDrainToken?.set(false)
        activeDrainToken = null
        val oldThread = drainThread
        drainThread = null
        oldThread?.interrupt()
        // 先等待 drainLoop 退出再 stop/release MediaCodec，根治并发访问已释放原生句柄触发 SIGABRT
        if (oldThread != null && oldThread !== Thread.currentThread()) {
            runCatching { oldThread.join(250) }
        }
        codec?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        codec = null
        drainDead = false
        inputFramesSinceLastOutput = 0
        consecutiveInputTimeouts = 0
        skippedNonIdrFrames = 0
    }

    companion object {
        private val START_CODE = byteArrayOf(0x00, 0x00, 0x00, 0x01)
        internal const val SCAN_FLAG_SYNC = 1
        internal const val SCAN_FLAG_PARAM_SET = 2
        private const val INPUT_DEQUEUE_TIMEOUT_US = 80_000L
        private const val MAX_CONSECUTIVE_INPUT_TIMEOUTS = 4
        private const val STALL_INPUT_FRAMES_THRESHOLD = 15
        private const val STALL_TIMEOUT_MS = 1_800L
        private const val RECOVERY_COOLDOWN_MS = 3_000L
        private const val MAX_IDR_WAIT_MS = 2_500L

        /**
         * 将 AirPlay 帧头中的浮点分辨率四舍五入并对齐为 YUV420 硬件解码要求的偶数像素，
         * 避免 iPhone 下发 `1343.99f` 这类值被 `.toInt()` 截断为奇数 `1343` 引发硬件 VPU 对齐异常。
         */
        fun normalizeDimension(rawFloat: Float, fallback: Int, validRange: IntRange): Int {
            val safeFallback = alignEvenDimension(fallback.coerceIn(validRange.first, validRange.last))
            if (!rawFloat.isFinite()) return safeFallback
            val rounded = rawFloat.roundToInt()
            if (rounded !in validRange) return safeFallback
            if ((rounded and 1) == 0) return rounded
            if (abs(rounded - safeFallback) <= 1) return safeFallback
            return alignEvenDimension(rounded).coerceAtMost(validRange.last and 1.inv())
        }

        fun alignEvenDimension(value: Int): Int {
            if (value <= 0) return value
            return if ((value and 1) == 0) value else value + 1
        }

        fun startsWithAnnexB(data: ByteArray): Boolean {
            if (data.size >= 4 && data[0] == 0.toByte() && data[1] == 0.toByte() &&
                data[2] == 0.toByte() && data[3] == 1.toByte()
            ) return true
            if (data.size >= 3 && data[0] == 0.toByte() && data[1] == 0.toByte() &&
                data[2] == 1.toByte()
            ) return true
            return false
        }

        /**
         * 判断 Annex-B 帧是否包含 IDR / CRA 关键帧（或帧头明确标记 sync flag 0x10）。
         * 用于新解码器/自愈重建后严格等待首帧 IDR，避免把裸 P 帧喂给 Hantro VPU 导致卡死或花屏。
         */
        fun isSyncFrame(annexB: ByteArray, isHevc: Boolean, headerSmallFlags: Int = 0): Boolean {
            if ((headerSmallFlags and 0x10) != 0) return true
            var i = 0
            val len = annexB.size
            while (i + 3 < len) {
                val scLen = when {
                    i + 4 < len && annexB[i] == 0.toByte() && annexB[i + 1] == 0.toByte() &&
                        annexB[i + 2] == 0.toByte() && annexB[i + 3] == 1.toByte() -> 4
                    annexB[i] == 0.toByte() && annexB[i + 1] == 0.toByte() &&
                        annexB[i + 2] == 1.toByte() -> 3
                    else -> 0
                }
                if (scLen > 0) {
                    val hdrIdx = i + scLen
                    if (hdrIdx < len) {
                        val b = annexB[hdrIdx].toInt() and 0xFF
                        if (!isHevc) {
                            val nalType = b and 0x1F
                            if (nalType == 5) return true // H.264 IDR Slice
                        } else {
                            val nalType = (b ushr 1) and 0x3F
                            if (nalType in 19..21) return true // HEVC IDR_W_RADL / IDR_N_LP / CRA_NUT
                        }
                    }
                    i += scLen + 1
                } else {
                    i++
                }
            }
            return false
        }

        /**
         * 判断 Annex-B 帧头部是否已经自带 SPS/VPS 参数集，避免重复拼接双份 CSD。
         */
        fun hasParameterSetPrefix(annexB: ByteArray, isHevc: Boolean): Boolean {
            val scLen = when {
                annexB.size >= 5 && annexB[0] == 0.toByte() && annexB[1] == 0.toByte() &&
                    annexB[2] == 0.toByte() && annexB[3] == 1.toByte() -> 4
                annexB.size >= 4 && annexB[0] == 0.toByte() && annexB[1] == 0.toByte() &&
                    annexB[2] == 1.toByte() -> 3
                else -> return false
            }
            val b = annexB[scLen].toInt() and 0xFF
            return if (!isHevc) {
                (b and 0x1F) == 7 // H.264 SPS
            } else {
                val nalType = (b ushr 1) and 0x3F
                nalType == 32 || nalType == 33 // HEVC VPS / SPS
            }
        }

        /**
         * Splits ISO/IEC 14496-15 `avcC` into separate Annex-B SPS (`csd-0`) and PPS (`csd-1`) buffers
         * for strict hardware OMX decoders (e.g. Hantro VC8000D).
         */
        fun extractAvccSpsPpsSeparate(avcc: ByteArray): Pair<ByteArray, ByteArray> {
            if (startsWithAnnexB(avcc) || avcc.size < 7) return ByteArray(0) to ByteArray(0)
            val spsOut = ByteArrayOutputStream()
            val ppsOut = ByteArrayOutputStream()
            var off = 5
            val numSps = avcc[off++].toInt() and 0x1F
            for (i in 0 until numSps) {
                if (off + 2 > avcc.size) break
                val spsLen = ((avcc[off].toInt() and 0xFF) shl 8) or (avcc[off + 1].toInt() and 0xFF)
                off += 2
                if (off + spsLen > avcc.size) break
                spsOut.write(START_CODE)
                spsOut.write(avcc, off, spsLen)
                off += spsLen
            }
            if (off < avcc.size) {
                val numPps = avcc[off++].toInt() and 0xFF
                for (i in 0 until numPps) {
                    if (off + 2 > avcc.size) break
                    val ppsLen = ((avcc[off].toInt() and 0xFF) shl 8) or (avcc[off + 1].toInt() and 0xFF)
                    off += 2
                    if (off + ppsLen > avcc.size) break
                    ppsOut.write(START_CODE)
                    ppsOut.write(avcc, off, ppsLen)
                    off += ppsLen
                }
            }
            return spsOut.toByteArray() to ppsOut.toByteArray()
        }

        /**
         * Parses ISO/IEC 14496-15 `avcC` configuration record into Annex-B SPS + PPS bytes.
         */
        fun extractAvccToAnnexB(avcc: ByteArray): ByteArray {
            if (startsWithAnnexB(avcc)) return avcc
            if (avcc.size < 7) return ByteArray(0)
            val out = ByteArrayOutputStream()
            var off = 5
            val numSps = avcc[off++].toInt() and 0x1F
            for (i in 0 until numSps) {
                if (off + 2 > avcc.size) break
                val spsLen = ((avcc[off].toInt() and 0xFF) shl 8) or (avcc[off + 1].toInt() and 0xFF)
                off += 2
                if (off + spsLen > avcc.size) break
                out.write(START_CODE)
                out.write(avcc, off, spsLen)
                off += spsLen
            }
            if (off < avcc.size) {
                val numPps = avcc[off++].toInt() and 0xFF
                for (i in 0 until numPps) {
                    if (off + 2 > avcc.size) break
                    val ppsLen = ((avcc[off].toInt() and 0xFF) shl 8) or (avcc[off + 1].toInt() and 0xFF)
                    off += 2
                    if (off + ppsLen > avcc.size) break
                    out.write(START_CODE)
                    out.write(avcc, off, ppsLen)
                    off += ppsLen
                }
            }
            return out.toByteArray()
        }

        /**
         * 结构化识别 CarPlay opcode=1 解码配置记录属于 HEVC (`hvcC` / HEVC Annex-B) 还是 AVC (`avcC` / H.264 Annex-B)：
         * - 完整兼容 HEVC Main (`general_profile_idc = 1`)、Main10 (`2`) 等标准 ISO/IEC 14496-15 `hvcC` 记录；
         * - 校验全部固定保留位（byte 13/15/16/17/18）并结构化遍历 `numOfArrays` 验证包含合法 HEVC 参数集（VPS 32 / SPS 33 / PPS 34）。
         */
        fun detectIsHevcCodecConfig(cfg: ByteArray): Boolean {
            if (cfg.size < 5) return false
            if (startsWithAnnexB(cfg)) {
                val startLen = if (cfg[2] == 1.toByte()) 3 else 4
                if (cfg.size <= startLen) return false
                val hdr = cfg[startLen].toInt() and 0xFF
                val hevcType = (hdr ushr 1) and 0x3F
                val avcType = hdr and 0x1F
                if (hevcType in 32..34 && (hdr and 0x80) == 0 && avcType != 7 && avcType != 8) {
                    return true
                }
                return false
            }
            if (cfg.size < 23 || cfg[0] != 1.toByte()) return false
            // ISO/IEC 14496-15 HEVCDecoderConfigurationRecord 固定 1-bit 保留位校验
            val validReserved = ((cfg[13].toInt() and 0xF0) == 0xF0) &&
                ((cfg[15].toInt() and 0xFC) == 0xFC) &&
                ((cfg[16].toInt() and 0xFC) == 0xFC) &&
                ((cfg[17].toInt() and 0xF8) == 0xF8) &&
                ((cfg[18].toInt() and 0xF8) == 0xF8)
            if (!validReserved) return false

            val numArrays = cfg[22].toInt() and 0xFF
            if (numArrays == 0) return false
            var off = 23
            var sawHevcParamSet = false
            for (a in 0 until numArrays) {
                if (off + 3 > cfg.size) return false
                val nalType = cfg[off].toInt() and 0x3F
                val numNalus = ((cfg[off + 1].toInt() and 0xFF) shl 8) or (cfg[off + 2].toInt() and 0xFF)
                off += 3
                if (nalType in 32..34) sawHevcParamSet = true
                for (n in 0 until numNalus) {
                    if (off + 2 > cfg.size) return false
                    val nLen = ((cfg[off].toInt() and 0xFF) shl 8) or (cfg[off + 1].toInt() and 0xFF)
                    off += 2
                    if (nLen <= 0 || off + nLen > cfg.size) return false
                    off += nLen
                }
            }
            return sawHevcParamSet && off == cfg.size
        }

        /**
         * Parses ISO/IEC 14496-15 `hvcC` configuration record into Annex-B VPS + SPS + PPS bytes.
         */
        fun extractHvccToAnnexB(hvcc: ByteArray): ByteArray {
            if (startsWithAnnexB(hvcc)) return hvcc
            if (hvcc.size < 23) return ByteArray(0)
            val out = ByteArrayOutputStream()
            var off = 22
            val numArrays = hvcc[off++].toInt() and 0xFF
            for (a in 0 until numArrays) {
                if (off + 3 > hvcc.size) break
                off++ // array_completeness + nal_unit_type
                val numNalus = ((hvcc[off].toInt() and 0xFF) shl 8) or (hvcc[off + 1].toInt() and 0xFF)
                off += 2
                for (n in 0 until numNalus) {
                    if (off + 2 > hvcc.size) break
                    val nLen = ((hvcc[off].toInt() and 0xFF) shl 8) or (hvcc[off + 1].toInt() and 0xFF)
                    off += 2
                    if (off + nLen > hvcc.size) break
                    out.write(START_CODE)
                    out.write(hvcc, off, nLen)
                    off += nLen
                }
            }
            return out.toByteArray()
        }

        /**
         * 原地将 4 字节长度前缀 AVCC/HVCC 帧转换为 Annex-B (`00 00 00 01`)，
         * 两阶段严格校验：先只读检查长度前缀链能完整遍历整个帧（`off == len`）避免把半截残帧写坏并喂给硬解，
         * 通过后再原地覆写起始码并同步判定 IDR 关键帧与首 NALU 参数集（0 字节分配）。
         * @return 负值表示无效/残缺帧（输入数组保持原样未修改）；非负位掩码（[SCAN_FLAG_SYNC] | [SCAN_FLAG_PARAM_SET]）。
         */
        internal fun convertAvcc4InPlaceAndScan(
            frame: ByteArray,
            isHevc: Boolean,
            headerSmallFlags: Int,
        ): Int {
            val len = frame.size
            if (len < 5) return -1

            // 阶段 1：只读边界校验，必须完整走到数组末尾
            var checkOff = 0
            var naluCount = 0
            while (checkOff < len) {
                if (checkOff + 4 > len) return -1
                val naluLen = ((frame[checkOff].toInt() and 0xFF) shl 24) or
                    ((frame[checkOff + 1].toInt() and 0xFF) shl 16) or
                    ((frame[checkOff + 2].toInt() and 0xFF) shl 8) or
                    (frame[checkOff + 3].toInt() and 0xFF)
                val bodyStart = checkOff + 4
                if (naluLen <= 0 || naluLen > len - bodyStart) return -1
                naluCount++
                checkOff = bodyStart + naluLen
            }
            if (naluCount == 0 || checkOff != len) return -1

            // 阶段 2：已确认 100% 合法完整 AVCC4 包，安全原地覆写起始码并扫描关键帧/参数集标志
            var off = 0
            var idx = 0
            var flags = if ((headerSmallFlags and 0x10) != 0) SCAN_FLAG_SYNC else 0
            while (off < len) {
                val naluLen = ((frame[off].toInt() and 0xFF) shl 24) or
                    ((frame[off + 1].toInt() and 0xFF) shl 16) or
                    ((frame[off + 2].toInt() and 0xFF) shl 8) or
                    (frame[off + 3].toInt() and 0xFF)
                val bodyStart = off + 4
                frame[off] = 0
                frame[off + 1] = 0
                frame[off + 2] = 0
                frame[off + 3] = 1
                val hdr = frame[bodyStart].toInt() and 0xFF
                if (!isHevc) {
                    val nalType = hdr and 0x1F
                    if (idx == 0 && nalType == 7) flags = flags or SCAN_FLAG_PARAM_SET
                    if (nalType == 5) flags = flags or SCAN_FLAG_SYNC
                } else {
                    val nalType = (hdr ushr 1) and 0x3F
                    if (idx == 0 && (nalType == 32 || nalType == 33)) flags = flags or SCAN_FLAG_PARAM_SET
                    if (nalType in 19..21) flags = flags or SCAN_FLAG_SYNC
                }
                idx++
                off = bodyStart + naluLen
            }
            return flags
        }

        /**
         * Converts AVCC/HVCC length-prefixed NALU stream into Annex-B (`00 00 00 01`) stream.
         * Returns empty array if length prefixes fail to cover the entire packet cleanly.
         */
        fun convertAvccToAnnexB(avccFrame: ByteArray, lengthSize: Int = 4): ByteArray {
            val len = avccFrame.size
            if (lengthSize !in 1..4 || len <= lengthSize) return ByteArray(0)
            val out = ByteArrayOutputStream(len + 16)
            var off = 0
            var count = 0
            while (off < len) {
                if (off + lengthSize > len) return ByteArray(0)
                var naluLen = 0
                for (i in 0 until lengthSize) {
                    naluLen = (naluLen shl 8) or (avccFrame[off + i].toInt() and 0xFF)
                }
                off += lengthSize
                if (naluLen <= 0 || naluLen > len - off) return ByteArray(0)
                out.write(START_CODE)
                out.write(avccFrame, off, naluLen)
                off += naluLen
                count++
            }
            return if (count > 0 && off == len) out.toByteArray() else ByteArray(0)
        }

        /**
         * Heuristic check: returns true if decrypted frame looks like valid AVCC 4-byte NALU(s) or Annex-B.
         */
        fun looksLikeValidVideoFrame(data: ByteArray): Boolean {
            if (data.size < 5) return false
            if (startsWithAnnexB(data)) return true
            val naluLen = ((data[0].toInt() and 0xFF) shl 24) or
                ((data[1].toInt() and 0xFF) shl 16) or
                ((data[2].toInt() and 0xFF) shl 8) or
                (data[3].toInt() and 0xFF)
            if (naluLen <= 0 || 4 + naluLen > data.size) return false
            val h264Type = data[4].toInt() and 0x1F
            val forbiddenZero = (data[4].toInt() and 0x80) == 0
            return forbiddenZero && h264Type in 1..12
        }
    }
}
