package com.qqmusic.car.spatial

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * 开源 SAF (Spatial Audio Framework, Aalto University, ISC License) 原生 NDK C11 引擎封装。
 *
 * 底层 libqqcar_saf.so 直接编译自官方未修改 SAF 模块：
 * - afSTFT（133 带混合无混叠滤波器组，hop=128）
 * - transientDucker（瞬态提取保护，保持鼓点与人声齿音利落不发糊）
 * - latticeDecorrelator（MPEG-Surround / DirAC 多通道格型全通退相关器）
 * - saf_vbap + convhull_3d + getPvalues（房间声学补偿 3D/2D VBAP/MDAP 矢量基声像）
 *
 * 线程安全保障：对同一引擎实例的全部可变操作（`processPcm`/`drain`/`reset`/`release`）均使用
 * 同一 `ReentrantLock` 严格互斥，彻底杜绝并发 `reset` 重建 `hTransient` 或 `nativeDestroy` 引发 UAF。
 */
class SafNativeEngine private constructor(
    @Volatile private var handle: Long,
    val sampleRate: Int,
    val targetLayout: SpatialLayout,
) {
    private val nativeLock = ReentrantLock()
    private var reusableInDirect: ByteBuffer? = null
    private var reusableOutDirect: ByteBuffer? = null
    private var silenceDrainBuf: ByteBuffer? = null

    /** C11 引擎单次处理的标准帧块大小（48/96kHz=512，192kHz=1024）。 */
    val blockFrameSize: Int = if (sampleRate >= 150_000) 1024 else 512

    /** afSTFT 滤波器组内部处理延时帧数（48kHz=1536，96kHz=3072，192kHz=4608）。 */
    val algorithmDelayFrames: Int = when {
        sampleRate >= 150_000 -> 4608
        sampleRate >= 75_000 -> 3072
        else -> 1536
    }

    val engineInfo: String = if (handle != 0L) nativeGetInfo(handle) else "SAF (unavailable)"

    fun reset() {
        nativeLock.withLock {
            val h = handle
            if (h != 0L) nativeReset(h)
        }
    }

    fun release() {
        nativeLock.withLock {
            val h = handle
            if (h != 0L) {
                handle = 0L
                nativeDestroy(h)
            }
            reusableInDirect = null
            reusableOutDirect = null
            silenceDrainBuf = null
        }
    }

    fun processPcm(
        input: ByteBuffer,
        inputChannels: Int,
        inputFormat: StftSpatialEngine.InputPcmFormat,
        config: SpatialConfig,
        output: ByteBuffer,
    ): Int = nativeLock.withLock {
        val h = handle
        if (h == 0L || !input.hasRemaining() || inputChannels <= 0) return@withLock 0

        val bytesPerInFrame = inputChannels * inputFormat.bytesPerSample
        val totalInFrames = input.remaining() / bytesPerInFrame
        if (totalInFrames <= 0) return@withLock 0

        val outCh = targetLayout.channelCount.coerceAtLeast(2)
        val maxOutFrames = output.remaining() / (outCh * 2)
        if (maxOutFrames <= 0) return@withLock 0

        // 防止输出容量偏小时 C 端提前 break 但 Kotlin 却消费全部输入：
        // 内部 accumFill 最多已有 blockFrameSize-1 帧，仅喂入确保输出绝对装得下的输入帧数。
        val maxBlocksFit = maxOutFrames / blockFrameSize
        val safeInFrames = if (maxBlocksFit <= 0) {
            return@withLock 0
        } else {
            val maxGuaranteedSafeIn = ((maxBlocksFit - 1) * blockFrameSize + 1).coerceAtLeast(1)
            if (totalInFrames <= maxGuaranteedSafeIn || maxOutFrames >= totalInFrames + blockFrameSize) {
                totalInFrames
            } else {
                maxGuaranteedSafeIn
            }
        }
        val inBytes = safeInFrames * bytesPerInFrame

        val formatCode = when (inputFormat) {
            StftSpatialEngine.InputPcmFormat.PCM_16 -> 0
            StftSpatialEngine.InputPcmFormat.PCM_24 -> 1
            StftSpatialEngine.InputPcmFormat.PCM_32 -> 2
            StftSpatialEngine.InputPcmFormat.PCM_FLOAT -> 3
        }
        val profileCode = when (config.profile) {
            SpatialProfile.CINEMA -> 0
            SpatialProfile.STUDIO -> 1
            SpatialProfile.DRIVER -> 2
        }

        val inDirect: ByteBuffer
        val inOffset: Int
        if (input.isDirect) {
            inDirect = input
            inOffset = input.position()
        } else {
            val scratch = reusableInDirect?.takeIf { it.capacity() >= inBytes }
                ?: ByteBuffer.allocateDirect(inBytes).order(ByteOrder.nativeOrder()).also { reusableInDirect = it }
            scratch.clear()
            val savedPos = input.position()
            val savedLimit = input.limit()
            input.limit(savedPos + inBytes)
            scratch.put(input)
            input.limit(savedLimit)
            input.position(savedPos)
            inDirect = scratch
            inOffset = 0
        }

        val outDirect: ByteBuffer
        val outOffset: Int
        val needCopyOut: Boolean
        if (output.isDirect) {
            outDirect = output
            outOffset = output.position()
            needCopyOut = false
        } else {
            val neededOut = maxOutFrames * outCh * 2
            val scratchOut = reusableOutDirect?.takeIf { it.capacity() >= neededOut }
                ?: ByteBuffer.allocateDirect(neededOut).order(ByteOrder.nativeOrder()).also { reusableOutDirect = it }
            scratchOut.clear()
            outDirect = scratchOut
            outOffset = 0
            needCopyOut = true
        }

        val framesWritten = nativeProcessDirect(
            handle = h,
            inputBuffer = inDirect,
            inputPos = inOffset,
            inputLen = inBytes,
            inputChannels = inputChannels,
            inputPcmFormat = formatCode,
            profile = profileCode,
            vocalGain = config.vocalPercent / 100f,
            surroundGain = config.surroundPercent / 100f,
            skyGain = config.skyPercent / 100f,
            lfeBoostDb = config.lfeBoostDb,
            outputGainDb = config.safOutputGainDb.coerceIn(
                SpatialConfig.MIN_OUTPUT_GAIN_DB,
                SpatialConfig.MAX_OUTPUT_GAIN_DB,
            ),
            outputBuffer = outDirect,
            outputPos = outOffset,
            maxOutputFrames = maxOutFrames,
        )

        input.position(input.position() + inBytes)

        val outBytes = framesWritten * outCh * 2
        if (outBytes > 0) {
            if (needCopyOut) {
                outDirect.limit(outBytes)
                outDirect.position(0)
                output.put(outDirect)
            } else {
                output.position(output.position() + outBytes)
            }
        }
        outBytes
    }

    /**
     * EOS 尾部排空：向引擎馈入覆盖「未满块余量 + afSTFT 内部算法延时」的静音帧，完整排出末尾 24~42ms 音频后复位状态。
     */
    fun drain(
        config: SpatialConfig,
        output: ByteBuffer,
    ): Int = nativeLock.withLock {
        val h = handle
        if (h == 0L) return@withLock 0
        val outCh = targetLayout.channelCount.coerceAtLeast(2)
        val maxOutFrames = output.remaining() / (outCh * 2)
        if (maxOutFrames < blockFrameSize) return@withLock 0

        // 补齐最多 1 个未满块 + 完整算法延时，并向上对齐到 blockFrameSize
        val targetDrainFrames = (((algorithmDelayFrames + blockFrameSize - 1) / blockFrameSize) + 1) * blockFrameSize
        val feedFrames = minOf(targetDrainFrames, (maxOutFrames / blockFrameSize) * blockFrameSize)
        if (feedFrames <= 0) return@withLock 0

        val silenceBytes = feedFrames * 2 * 2 // stereo PCM16 silence
        val silence = silenceDrainBuf?.takeIf { it.capacity() >= silenceBytes }
            ?: ByteBuffer.allocateDirect(silenceBytes).order(ByteOrder.nativeOrder()).also { silenceDrainBuf = it }
        silence.clear()
        silence.limit(silenceBytes)

        val profileCode = when (config.profile) {
            SpatialProfile.CINEMA -> 0
            SpatialProfile.STUDIO -> 1
            SpatialProfile.DRIVER -> 2
        }
        val outDirect: ByteBuffer
        val outOffset: Int
        val needCopyOut: Boolean
        if (output.isDirect) {
            outDirect = output
            outOffset = output.position()
            needCopyOut = false
        } else {
            val neededOut = maxOutFrames * outCh * 2
            val scratchOut = reusableOutDirect?.takeIf { it.capacity() >= neededOut }
                ?: ByteBuffer.allocateDirect(neededOut).order(ByteOrder.nativeOrder()).also { reusableOutDirect = it }
            scratchOut.clear()
            outDirect = scratchOut
            outOffset = 0
            needCopyOut = true
        }

        val framesWritten = nativeProcessDirect(
            handle = h,
            inputBuffer = silence,
            inputPos = 0,
            inputLen = silenceBytes,
            inputChannels = 2,
            inputPcmFormat = 0, // PCM_16
            profile = profileCode,
            vocalGain = config.vocalPercent / 100f,
            surroundGain = config.surroundPercent / 100f,
            skyGain = config.skyPercent / 100f,
            lfeBoostDb = config.lfeBoostDb,
            outputGainDb = config.safOutputGainDb.coerceIn(
                SpatialConfig.MIN_OUTPUT_GAIN_DB,
                SpatialConfig.MAX_OUTPUT_GAIN_DB,
            ),
            outputBuffer = outDirect,
            outputPos = outOffset,
            maxOutputFrames = maxOutFrames,
        )
        nativeReset(h)

        val outBytes = framesWritten * outCh * 2
        if (outBytes > 0) {
            if (needCopyOut) {
                outDirect.limit(outBytes)
                outDirect.position(0)
                output.put(outDirect)
            } else {
                output.position(output.position() + outBytes)
            }
        }
        outBytes
    }

    companion object {
        val isAvailable: Boolean
        val loadError: String

        init {
            var ok = false
            var err = ""
            try {
                System.loadLibrary("qqcar_saf")
                ok = true
            } catch (t: Throwable) {
                err = t.message ?: t.javaClass.simpleName
            }
            isAvailable = ok
            loadError = err
        }

        fun createOrNull(sampleRate: Int, targetLayout: SpatialLayout): SafNativeEngine? {
            if (!isAvailable || targetLayout.channelCount <= 0) return null
            val h = runCatching {
                nativeCreate(sampleRate, targetLayout.channelCount, targetLayout.layoutCode)
            }.getOrDefault(0L)
            return if (h != 0L) SafNativeEngine(h, sampleRate, targetLayout) else null
        }

        @JvmStatic
        private external fun nativeCreate(sampleRate: Int, targetChannels: Int, layoutCode: Int): Long

        @JvmStatic
        private external fun nativeReset(handle: Long)

        @JvmStatic
        private external fun nativeDestroy(handle: Long)

        @JvmStatic
        private external fun nativeGetInfo(handle: Long): String

        @JvmStatic
        private external fun nativeProcessDirect(
            handle: Long,
            inputBuffer: ByteBuffer,
            inputPos: Int,
            inputLen: Int,
            inputChannels: Int,
            inputPcmFormat: Int,
            profile: Int,
            vocalGain: Float,
            surroundGain: Float,
            skyGain: Float,
            lfeBoostDb: Float,
            outputGainDb: Float,
            outputBuffer: ByteBuffer,
            outputPos: Int,
            maxOutputFrames: Int,
        ): Int
    }
}
