package com.qqmusic.car.spatial

import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 纯 Kotlin 零 .so 时频域座舱空间音频渲染引擎（极致降 CPU 版）：
 * 1. 双路实信号打包 FFT/IFFT：2 路输入打包为 1 次复数 FFT，6 条实信号输出总线两两打包为 3 次复数 IFFT；
 *    FFT 内核采用前两级无乘展开（len=2 & len=4）+ 后续 Radix-4 混合蝶形（512 = 2×4×4×4×4），
 *    并将 IFFT 1/N 归一化直接并入 OLA 阶段；
 * 2. 预计算逐频点声学权重查找表（人声带 / 环绕高通 / 天空带）+ 端点解耦主循环，零 `Math.pow` 与多余分支；
 * 3. 2 次幂掩码早期反射延迟线 + 稳态参数平滑旁路 + 按目标布局特化外提批处理写出，热路径 0 对象分配。
 */
class StftSpatialEngine(
    private val sampleRate: Int,
    val targetLayout: SpatialLayout,
) {
    private val outChannels = targetLayout.channelCount.coerceAtLeast(2)

    // ---- STFT 参数 (N=512, Hop=256, 50% Hann COLA) ----
    // 进程级共享只读查找表：任意实例复用静态 FFT/相位/声学权重表，消除切歌与切布局时的重复三角函数计算与内存拷贝
    private val fftSize = SHARED_FFT_SIZE
    private val hopSize = SHARED_HOP_SIZE
    private val halfBins = SHARED_HALF_BINS

    private val window: FloatArray = SHARED_WINDOW
    private val cosTable: FloatArray = SHARED_COS_TABLE
    private val sinTable: FloatArray = SHARED_SIN_TABLE
    private val negSinTable: FloatArray = SHARED_NEG_SIN_TABLE
    private val bitRev: IntArray = SHARED_BIT_REV

    private val surrCos: FloatArray = SHARED_SURR_COS
    private val surrSin: FloatArray = SHARED_SURR_SIN
    private val skyCos: FloatArray = SHARED_SKY_COS
    private val skySin: FloatArray = SHARED_SKY_SIN
    private val bandTables: BandWeightTables = obtainBandWeightTables(sampleRate)
    private val vocalBandTbl: FloatArray = bandTables.vocalBandTbl
    private val surrHpfTbl: FloatArray = bandTables.surrHpfTbl
    private val skyWeightTbl: FloatArray = bandTables.skyWeightTbl

    // 输入滑动缓冲（保存上一次 256 点 + 新来的 256 点）
    private val inRingL = FloatArray(fftSize)
    private val inRingR = FloatArray(fftSize)
    private var inFill = 0

    // 正向双路打包 FFT 复数缓冲（L 放实部、R 放虚部 -> 1 次 FFT 替代 2 次）
    private val packFwdR = FloatArray(fftSize)
    private val packFwdI = FloatArray(fftSize)

    // 6 条虚拟总线两两打包为 3 对复频谱（3 次 IFFT 替代 6 次）：
    // Pair 0: Bus0(C) + j*Bus1(FL)
    // Pair 1: Bus2(FR) + j*Bus3(SL)
    // Pair 2: Bus4(SR) + j*Bus5(SKY)
    private val pairR = Array(3) { FloatArray(fftSize) }
    private val pairI = Array(3) { FloatArray(fftSize) }

    // Overlap-Add 尾缓冲与当前 hop 输出（6 条总线 × 256 采样）
    private val olaTail = Array(6) { FloatArray(hopSize) }
    private val hopBus = Array(6) { FloatArray(hopSize) }

    // 逐频点时域平滑统计（防止“水声/音乐噪声”）
    private val smPL = FloatArray(halfBins)
    private val smPR = FloatArray(halfBins)
    private val smCr = FloatArray(halfBins)
    private val smCi = FloatArray(halfBins)

    // ---- 95 Hz 4 阶 Linkwitz-Riley LFE 低通 ----
    private val lfeFilter1 = BiquadLowPass(sampleRate, 95.0, 0.70710678)
    private val lfeFilter2 = BiquadLowPass(sampleRate, 95.0, 0.70710678)

    // ---- 早期反射延迟线（2 次幂掩码环形队列，热循环零条件分支）----
    private val erSL = EarlyReflectionLine(sampleRate, intArrayOf(12, 31, 53), floatArrayOf(0.46f, 0.32f, 0.20f), 5500f)
    private val erSR = EarlyReflectionLine(sampleRate, intArrayOf(15, 34, 59), floatArrayOf(0.46f, 0.32f, 0.20f), 5500f)
    private val erBL = EarlyReflectionLine(sampleRate, intArrayOf(21, 43, 68), floatArrayOf(0.42f, 0.34f, 0.22f), 4800f)
    private val erBR = EarlyReflectionLine(sampleRate, intArrayOf(24, 47, 73), floatArrayOf(0.42f, 0.34f, 0.22f), 4800f)
    private val erSkyL = EarlyReflectionLine(sampleRate, intArrayOf(19, 41, 67), floatArrayOf(0.44f, 0.34f, 0.22f), 6200f)
    private val erSkyR = EarlyReflectionLine(sampleRate, intArrayOf(23, 49, 79), floatArrayOf(0.44f, 0.34f, 0.22f), 6200f)

    // ---- 主驾时间对齐延迟线 ----
    private val drvDelayFL = FixedDelayLine(msToSamples(1.92f))
    private val drvDelaySL = FixedDelayLine(msToSamples(1.55f))
    private val drvDelayBL = FixedDelayLine(msToSamples(1.40f))
    private val drvDelayTFL = FixedDelayLine(msToSamples(1.70f))
    private val drvDelayTBL = FixedDelayLine(msToSamples(1.45f))
    private var driverDelayWasActive = false

    // ---- 40 ms 参数平滑器 + dB->Linear 缓存 ----
    private val smoothAlpha = (1.0 - exp(-1.0 / (0.040 * sampleRate.coerceAtLeast(8000)))).toFloat()
    private var curVocalGain = 1.00f
    private var curSurroundGain = 1.00f
    private var curSkyGain = 1.00f
    private var curLfeGain = 1.00f
    private var curCinemaWeight = 0.35f
    private var curDriverWeight = 0.0f
    private var curOutputGainLin = 1.0f
    private var outGainInitialized = false
    private var lastTargetOutGainDb = Float.NaN
    private var cachedTargetOutGainLin = 1.0f
    private var lastTargetLfeDb = Float.NaN
    private var cachedTargetLfeLin = 1.12f

    /** 最近一次 hop 是否命中稳态快速路径（用于回归验证 Float 平滑收敛不卡死）。 */
    @Volatile
    internal var lastHopUsedSteadyPath: Boolean = false
        private set

    // 预分配临时输出/输入批处理缓冲（一次 hop 写 256 × outChannels 采样，零逐采样虚调用）
    private val outShortBatch = ShortArray(hopSize * 12)
    private val inShortScratch = ShortArray(hopSize * 2)
    private val lfeHopBuf = FloatArray(hopSize)
    private val erOutSL = FloatArray(hopSize)
    private val erOutSR = FloatArray(hopSize)
    private val erOutBL = FloatArray(hopSize)
    private val erOutBR = FloatArray(hopSize)
    private val erOutSkyL = FloatArray(hopSize)
    private val erOutSkyR = FloatArray(hopSize)

    // 静态查找表已在 companion object 预烘焙完成，实例化 0 三角函数开销

    fun reset() {
        inRingL.fill(0f)
        inRingR.fill(0f)
        inFill = 0
        olaTail.forEach { it.fill(0f) }
        smPL.fill(0f)
        smPR.fill(0f)
        smCr.fill(0f)
        smCi.fill(0f)
        lfeFilter1.reset()
        lfeFilter2.reset()
        erSL.reset()
        erSR.reset()
        erBL.reset()
        erBR.reset()
        erSkyL.reset()
        erSkyR.reset()
        resetDriverDelays()
        driverDelayWasActive = false
        outGainInitialized = false
        lastHopUsedSteadyPath = false
    }

    /**
     * EOS 尾部排空：补零冲出当前未满 hop 以及 OLA 后半窗残留能量，避免歌曲结尾丢失 5.3~10.7ms 尾音。
     * @return 实际写入 output 的字节数
     */
    fun drain(
        config: SpatialConfig,
        output: ByteBuffer,
    ): Int {
        val startPos = output.position()
        val outShortView = output.asShortBuffer()
        var outShortsWritten = 0
        val hopsToDrain = if (inFill > 0) 2 else 1
        val maxHopsFit = output.remaining() / (hopSize * outChannels * 2)
        val actualHops = minOf(hopsToDrain, maxHopsFit)
        if (actualHops <= 0) {
            reset()
            return 0
        }

        if (inFill > 0) {
            val writeBase = hopSize + inFill
            val pad = hopSize - inFill
            for (i in 0 until pad) {
                inRingL[writeBase + i] = 0f
                inRingR[writeBase + i] = 0f
            }
            val written1 = processHop(config)
            outShortView.put(outShortBatch, 0, written1)
            outShortsWritten += written1
            System.arraycopy(inRingL, hopSize, inRingL, 0, hopSize)
            System.arraycopy(inRingR, hopSize, inRingR, 0, hopSize)
            inFill = 0
            if (actualHops >= 2) {
                for (i in 0 until hopSize) {
                    inRingL[hopSize + i] = 0f
                    inRingR[hopSize + i] = 0f
                }
                val written2 = processHop(config)
                outShortView.put(outShortBatch, 0, written2)
                outShortsWritten += written2
            }
        } else {
            for (i in 0 until hopSize) {
                inRingL[hopSize + i] = 0f
                inRingR[hopSize + i] = 0f
            }
            val written = processHop(config)
            outShortView.put(outShortBatch, 0, written)
            outShortsWritten += written
        }

        reset()
        val bytesWritten = outShortsWritten shl 1
        output.position(startPos + bytesWritten)
        return bytesWritten
    }

    private fun resetDriverDelays() {
        drvDelayFL.reset()
        drvDelaySL.reset()
        drvDelayBL.reset()
        drvDelayTFL.reset()
        drvDelayTBL.reset()
    }

    enum class InputPcmFormat(val bytesPerSample: Int) {
        PCM_16(2),
        PCM_24(3),
        PCM_32(4),
        PCM_FLOAT(4),
    }

    /**
     * 处理 PCM 输入（支持 16/24/32-bit 整型与 Float，1 或 2 声道），写出目标布局声道数的 PCM_16BIT 到 output。
     * @return 实际写入 output 的字节数
     */
    fun processPcm(
        input: ByteBuffer,
        inputChannels: Int,
        inputFormat: InputPcmFormat,
        config: SpatialConfig,
        output: ByteBuffer,
    ): Int {
        val bytesPerInFrame = inputChannels * inputFormat.bytesPerSample
        val totalFrames = input.remaining() / bytesPerInFrame
        if (totalFrames <= 0) return 0

        val startPos = output.position()
        // 整个 processPcm 周期仅创建一次 ShortBuffer 视图，消除每 hop 临时视图对象分配
        val inShortView = if (inputChannels == 2 && inputFormat == InputPcmFormat.PCM_16) {
            input.asShortBuffer()
        } else {
            null
        }
        val outShortView = output.asShortBuffer()
        var outShortsWritten = 0
        var consumed = 0

        while (consumed < totalFrames) {
            val need = hopSize - inFill
            val take = minOf(need, totalFrames - consumed)
            val writeBase = hopSize + inFill
            if (inShortView != null) {
                val count = take shl 1
                inShortView.get(inShortScratch, 0, count)
                val ringL = inRingL
                val ringR = inRingR
                val scratch = inShortScratch
                var sIdx = 0
                val scale = 1f / 32768f
                for (i in 0 until take) {
                    ringL[writeBase + i] = scratch[sIdx++].toFloat() * scale
                    ringR[writeBase + i] = scratch[sIdx++].toFloat() * scale
                }
            } else {
                readFramesIntoRing(input, inputChannels, inputFormat, writeBase, take)
            }
            inFill += take
            consumed += take

            if (inFill == hopSize) {
                val written = processHop(config)
                outShortView.put(outShortBatch, 0, written)
                outShortsWritten += written
                System.arraycopy(inRingL, hopSize, inRingL, 0, hopSize)
                System.arraycopy(inRingR, hopSize, inRingR, 0, hopSize)
                inFill = 0
            }
        }
        if (inShortView != null) {
            input.position(input.position() + consumed * bytesPerInFrame)
        }
        val bytesWritten = outShortsWritten shl 1
        output.position(startPos + bytesWritten)
        return bytesWritten
    }

    private fun readFramesIntoRing(
        input: ByteBuffer,
        inputChannels: Int,
        inputFormat: InputPcmFormat,
        writeBase: Int,
        take: Int,
    ) {
        val ringL = inRingL
        val ringR = inRingR
        if (inputChannels == 2) {
            when (inputFormat) {
                InputPcmFormat.PCM_16 -> {
                    val scale = 1f / 32768f
                    for (i in 0 until take) {
                        ringL[writeBase + i] = input.short.toFloat() * scale
                        ringR[writeBase + i] = input.short.toFloat() * scale
                    }
                    return
                }
                InputPcmFormat.PCM_FLOAT -> {
                    for (i in 0 until take) {
                        ringL[writeBase + i] = input.float.coerceIn(-1f, 1f)
                        ringR[writeBase + i] = input.float.coerceIn(-1f, 1f)
                    }
                    return
                }
                InputPcmFormat.PCM_24 -> {
                    val scale = 1f / 8388608f
                    for (i in 0 until take) {
                        val l0 = input.get().toInt() and 0xFF
                        val l1 = input.get().toInt() and 0xFF
                        val l2 = input.get().toInt()
                        val r0 = input.get().toInt() and 0xFF
                        val r1 = input.get().toInt() and 0xFF
                        val r2 = input.get().toInt()
                        ringL[writeBase + i] = ((l2 shl 16) or (l1 shl 8) or l0).toFloat() * scale
                        ringR[writeBase + i] = ((r2 shl 16) or (r1 shl 8) or r0).toFloat() * scale
                    }
                    return
                }
                InputPcmFormat.PCM_32 -> {
                    val scale = 1f / 2147483648f
                    for (i in 0 until take) {
                        ringL[writeBase + i] = input.int.toFloat() * scale
                        ringR[writeBase + i] = input.int.toFloat() * scale
                    }
                    return
                }
            }
        }
        if (inputChannels >= 2) {
            val extraSkip = (inputChannels - 2) * inputFormat.bytesPerSample
            for (i in 0 until take) {
                ringL[writeBase + i] = readSampleNormalized(input, inputFormat)
                ringR[writeBase + i] = readSampleNormalized(input, inputFormat)
                if (extraSkip > 0) input.position(input.position() + extraSkip)
            }
        } else {
            for (i in 0 until take) {
                val m = readSampleNormalized(input, inputFormat)
                ringL[writeBase + i] = m
                ringR[writeBase + i] = m
            }
        }
    }

    private fun readSampleNormalized(buf: ByteBuffer, format: InputPcmFormat): Float {
        return when (format) {
            InputPcmFormat.PCM_16 -> buf.short.toFloat() * (1f / 32768f)
            InputPcmFormat.PCM_24 -> {
                val b0 = buf.get().toInt() and 0xFF
                val b1 = buf.get().toInt() and 0xFF
                val b2 = buf.get().toInt()
                ((b2 shl 16) or (b1 shl 8) or b0).toFloat() * (1f / 8388608f)
            }
            InputPcmFormat.PCM_32 -> buf.int.toFloat() * (1f / 2147483648f)
            InputPcmFormat.PCM_FLOAT -> buf.float.coerceIn(-1f, 1f)
        }
    }

    private fun processHop(config: SpatialConfig): Int {
        // 1. 双路实信号打包加 Hann 窗 + 同步执行位逆序写入，省去 FFT 开头一趟 512 点交换遍历
        val wArr = window
        val ringL = inRingL
        val ringR = inRingR
        val pFwdR = packFwdR
        val pFwdI = packFwdI
        val rev = bitRev
        for (i in 0 until fftSize) {
            val w = wArr[i]
            val dst = rev[i]
            pFwdR[dst] = ringL[i] * w
            pFwdI[dst] = ringR[i] * w
        }

        // 2. 单次正向混合基 FFT（数据已位逆序，直接跳过位逆序交换）
        fftBitReversed(pFwdR, pFwdI, inverse = false)

        // 3. 逐频点解包 L/R + STFT 相干度/极坐标直达漫反射分解 + 3 对复频谱打包
        val tgtCinema = when (config.profile) {
            SpatialProfile.CINEMA -> 1.0f
            SpatialProfile.STUDIO -> 0.35f
            SpatialProfile.DRIVER -> 0.85f
        }
        val vocalScale = (config.vocalPercent / 100f).coerceIn(0.5f, 1.5f)
        val cScaleBase = 0.65f + 0.35f * vocalScale
        val frontRetainBase = 0.52f * tgtCinema
        val ambMixBase = 0.65f + 0.45f * tgtCinema
        val eps = 1e-10f
        val statAlpha = 0.35f
        val statKeep = 0.65f

        val p0R = pairR[0]; val p0I = pairI[0]
        val p1R = pairR[1]; val p1I = pairI[1]
        val p2R = pairR[2]; val p2I = pairI[2]
        val smPLArr = smPL; val smPRArr = smPR; val smCrArr = smCr; val smCiArr = smCi
        val vocTbl = vocalBandTbl; val hpfTbl = surrHpfTbl; val skyTbl = skyWeightTbl
        val sCos = surrCos; val sSin = surrSin; val hCos = skyCos; val hSin = skySin
        val halfN = fftSize ushr 1

        // 纯寄存器硬件 fsqrt + 代数恒等式主循环（无查表随机访存/越界检查，实测优于 LUT）
        var k = 0
        while (k <= halfN) {
            val zkR = pFwdR[k]
            val zkI = pFwdI[k]
            val mirror = if (k == 0) 0 else fftSize - k
            val zmR = pFwdR[mirror]
            val zmI = pFwdI[mirror]

            val lr = 0.5f * (zkR + zmR)
            val li = 0.5f * (zkI - zmI)
            val rr = 0.5f * (zkI + zmI)
            val ri = 0.5f * (zmR - zkR)

            val pL = lr * lr + li * li
            val pR = rr * rr + ri * ri
            val cr = lr * rr + li * ri
            val ci = li * rr - lr * ri

            val nPL = smPLArr[k] * statKeep + pL * statAlpha
            val nPR = smPRArr[k] * statKeep + pR * statAlpha
            val nCr = smCrArr[k] * statKeep + cr * statAlpha
            val nCi = smCiArr[k] * statKeep + ci * statAlpha
            smPLArr[k] = nPL
            smPRArr[k] = nPR
            smCrArr[k] = nCr
            smCiArr[k] = nCi

            val invDenom = 1f / sqrt(nPL * nPR + eps)
            var icc = sqrt(nCr * nCr + nCi * nCi) * invDenom
            if (icc > 1f) icc = 1f else if (icc < 0f) icc = 0f
            var inPhase = nCr * invDenom
            if (inPhase > 1f) inPhase = 1f else if (inPhase < 0f) inPhase = 0f

            // 代数精确恒等式：(sqrt(pL)-sqrt(pR))/(sqrt(pL)+sqrt(pR)) == (pL-pR)/(pL+pR+2*sqrt(pL*pR))，2 次 sqrt 降为 1 次
            val balance = (pL - pR) / (pL + pR + 2f * sqrt(pL * pR) + eps)
            var centered = 1f - abs(balance)
            if (centered < 0f) centered = 0f else if (centered > 1f) centered = 1f

            val wDir = icc * sqrt(sqrt(icc))
            val rem = 1f - wDir * wDir
            val wAmb = if (rem > 0f) sqrt(rem) else 0f

            var wCenter = wDir * centered * sqrt(centered) * inPhase * vocTbl[k]
            if (wCenter > 1f) wCenter = 1f else if (wCenter < 0f) wCenter = 0f

            val midR = 0.5f * (lr + rr)
            val midI = 0.5f * (li + ri)
            val diffLR = lr - 0.55f * rr
            val diffLI = li - 0.55f * ri
            val diffRR = rr - 0.55f * lr
            val diffRI = ri - 0.55f * li

            val cGain = wCenter * cScaleBase
            val b0R = midR * cGain
            val b0I = midI * cGain

            val frontRetain = 1f - frontRetainBase * wCenter
            val b1R = lr * frontRetain
            val b1I = li * frontRetain
            val b2R = rr * frontRetain
            val b2I = ri * frontRetain

            val surrHpf = hpfTbl[k]
            val leftPan = if (balance > 0f) balance * wDir * 0.38f else 0f
            val rightPan = if (balance < 0f) (-balance) * wDir * 0.38f else 0f
            val ambMix = wAmb * ambMixBase
            val rawSLR = (diffLR * ambMix + lr * leftPan) * surrHpf
            val rawSLI = (diffLI * ambMix + li * leftPan) * surrHpf
            val rawSRR = (diffRR * ambMix + rr * rightPan) * surrHpf
            val rawSRI = (diffRI * ambMix + ri * rightPan) * surrHpf

            val cs = sCos[k]
            val sn = sSin[k]
            val b3R = rawSLR * cs - rawSLI * sn
            val b3I = rawSLR * sn + rawSLI * cs
            val b4R = rawSRR * cs + rawSRI * sn
            val b4I = -rawSRR * sn + rawSRI * cs

            val skyWeight = skyTbl[k]
            val skyMix = (wAmb * 0.90f + (1f - centered) * wDir * 0.18f) * skyWeight * 0.65f
            val skyMid = 0.25f * wAmb * skyWeight
            val skyInR = (lr - rr) * skyMix + midR * skyMid
            val skyInI = (li - ri) * skyMix + midI * skyMid
            val ch = hCos[k]
            val sh = hSin[k]
            val b5R = skyInR * ch - skyInI * sh
            val b5I = skyInR * sh + skyInI * ch

            val rk = rev[k]
            p0R[rk] = b0R - b1I; p0I[rk] = b0I + b1R
            p1R[rk] = b2R - b3I; p1I[rk] = b2I + b3R
            p2R[rk] = b4R - b5I; p2I[rk] = b4I + b5R
            if (k > 0 && k < halfN) {
                val rm = rev[mirror]
                p0R[rm] = b0R + b1I; p0I[rm] = b1R - b0I
                p1R[rm] = b2R + b3I; p1I[rm] = b3R - b2I
                p2R[rm] = b4R + b5I; p2I[rm] = b5R - b4I
            }
            k++
        }

        // 4. 3 次无位逆序 IFFT，且将 1/N 缩放直接合并至 Overlap-Add 阶段（省去 3×512×2 次额外数组遍历）
        val invN = 1f / fftSize.toFloat()
        for (p in 0 until 3) {
            val rArr = pairR[p]
            val iArr = pairI[p]
            fftBitReversed(rArr, iArr, inverse = true)
            val busA = p shl 1
            val busB = busA + 1
            val tailA = olaTail[busA]; val outA = hopBus[busA]
            val tailB = olaTail[busB]; val outB = hopBus[busB]
            for (i in 0 until hopSize) {
                outA[i] = tailA[i] + rArr[i] * invN
                tailA[i] = rArr[hopSize + i] * invN
                outB[i] = tailB[i] + iArr[i] * invN
                tailB[i] = iArr[hopSize + i] * invN
            }
        }

        // 5. 时域多声道 VBAP 混合、95 Hz LFE、早期反射、主驾微延时与批量 PCM16 写出
        val targetVocal = vocalScale
        val targetSurround = (config.surroundPercent / 100f).coerceIn(0.5f, 1.5f)
        val targetSky = (config.skyPercent / 100f).coerceIn(0.5f, 1.5f)
        val clampedLfeDb = config.lfeBoostDb.coerceIn(-6f, 6f)
        if (lastTargetLfeDb.isNaN() || abs(clampedLfeDb - lastTargetLfeDb) > 1e-4f) {
            lastTargetLfeDb = clampedLfeDb
            cachedTargetLfeLin = 10.0.pow(clampedLfeDb / 20.0).toFloat() * 1.12f
        }
        val targetLfe = cachedTargetLfeLin

        val clampedOutGainDb = config.stftOutputGainDb.coerceIn(
            SpatialConfig.MIN_OUTPUT_GAIN_DB,
            SpatialConfig.MAX_OUTPUT_GAIN_DB,
        )
        if (!outGainInitialized || abs(clampedOutGainDb - lastTargetOutGainDb) > 1e-4f) {
            lastTargetOutGainDb = clampedOutGainDb
            cachedTargetOutGainLin = 10.0.pow(clampedOutGainDb / 20.0).toFloat()
        }
        val targetOutGain = cachedTargetOutGainLin
        if (!outGainInitialized) {
            curOutputGainLin = targetOutGain
            outGainInitialized = true
        }
        val targetCinema = tgtCinema
        val targetDriver = if (config.profile == SpatialProfile.DRIVER) 1.0f else 0.0f

        // 切入主驾模式瞬间先清空旧延迟线，防止历史曲目/状态残留爆音
        val driverWillBeActive = (targetDriver > 0.001f) || (curDriverWeight > 0.001f)
        if (driverWillBeActive && !driverDelayWasActive) {
            resetDriverDelays()
        }
        driverDelayWasActive = driverWillBeActive

        // 稳态快速路径判定：99.9% 的 hop 参数无变化，完全跳过 256×7 次逐样本平滑
        val maxDelta = maxOf(
            abs(targetVocal - curVocalGain),
            abs(targetSurround - curSurroundGain),
            abs(targetSky - curSkyGain),
            abs(targetLfe - curLfeGain),
            abs(targetCinema - curCinemaWeight),
            abs(targetDriver - curDriverWeight),
            abs(targetOutGain - curOutputGainLin),
        )
        val isSteady = maxDelta < 1e-5f
        if (isSteady) {
            curVocalGain = targetVocal
            curSurroundGain = targetSurround
            curSkyGain = targetSky
            curLfeGain = targetLfe
            curCinemaWeight = targetCinema
            curDriverWeight = targetDriver
            curOutputGainLin = targetOutGain
        }

        val hC = hopBus[0]; val hFL = hopBus[1]; val hFR = hopBus[2]
        val hSL = hopBus[3]; val hSR = hopBus[4]; val hSky = hopBus[5]

        // 批处理 95 Hz LR4 LFE + 6 条早期反射（消除逐采样虚方法调用与字段写回）
        processLfeBatch(ringL, ringR, lfeHopBuf)
        erSL.processBatch(hSL, erOutSL)
        erSR.processBatch(hSR, erOutSR)
        erBL.processBatchMix(hSL, 0.85f, hSR, 0.25f, erOutBL)
        erBR.processBatchMix(hSR, 0.85f, hSL, 0.25f, erOutBR)
        erSkyL.processBatchMix(hFL, 0.22f, hSL, 0.55f, erOutSkyL)
        erSkyR.processBatchMix(hFR, 0.22f, hSR, 0.55f, erOutSkyR)

        return when {
            isSteady && !driverWillBeActive -> {
                lastHopUsedSteadyPath = true
                mixSteadyNoDriver(hC, hFL, hFR, hSL, hSR, hSky)
            }
            isSteady && curDriverWeight >= 0.999f &&
                (targetLayout == SpatialLayout.SURROUND_7_1_2 || targetLayout == SpatialLayout.SURROUND_7_1_4) -> {
                lastHopUsedSteadyPath = true
                mixSteadyDriverAtmos(hC, hFL, hFR, hSL, hSR, hSky, is714 = targetLayout == SpatialLayout.SURROUND_7_1_4)
            }
            else -> {
                lastHopUsedSteadyPath = false
                mixGeneral(
                    hC, hFL, hFR, hSL, hSR, hSky,
                    targetVocal, targetSurround, targetSky, targetLfe,
                    targetCinema, targetDriver, targetOutGain, isSteady,
                )
            }
        }
    }

    private fun processLfeBatch(ringL: FloatArray, ringR: FloatArray, dst: FloatArray) {
        val f1 = lfeFilter1
        val f2 = lfeFilter2
        val b0_1 = f1.b0; val b1_1 = f1.b1; val b2_1 = f1.b2; val a1_1 = f1.a1; val a2_1 = f1.a2
        var z1_1 = f1.z1; var z2_1 = f1.z2
        val b0_2 = f2.b0; val b1_2 = f2.b1; val b2_2 = f2.b2; val a1_2 = f2.a1; val a2_2 = f2.a2
        var z1_2 = f2.z1; var z2_2 = f2.z2

        for (i in 0 until hopSize) {
            val x = 0.5f * (ringL[i] + ringR[i])
            val y1 = b0_1 * x + z1_1
            z1_1 = b1_1 * x - a1_1 * y1 + z2_1
            z2_1 = b2_1 * x - a2_1 * y1
            val y2 = b0_2 * y1 + z1_2
            z1_2 = b1_2 * y1 - a1_2 * y2 + z2_2
            z2_2 = b2_2 * y1 - a2_2 * y2
            dst[i] = y2
        }
        f1.z1 = z1_1; f1.z2 = z2_1
        f2.z1 = z1_2; f2.z2 = z2_2
    }

    /** 稳态非主驾极速路径：按布局外提 `when`，零平滑分支、零中间 `outSample` 数组、零内层通道循环。 */
    private fun mixSteadyNoDriver(
        hC: FloatArray,
        hFL: FloatArray,
        hFR: FloatArray,
        hSL: FloatArray,
        hSR: FloatArray,
        hSky: FloatArray,
    ): Int {
        val vGain = curVocalGain
        val sGain = curSurroundGain
        val lfeGain = curLfeGain
        val erScale = 0.22f + 0.34f * curCinemaWeight
        val blErScale = erScale + 0.14f
        val skyNorm = if (curSkyGain > 1.15f) 1.15f + (curSkyGain - 1.15f) * 0.55f else curSkyGain
        val skyErGain = 0.28f + 0.30f * curCinemaWeight
        val outGain = curOutputGainLin

        val lfeBuf = lfeHopBuf
        val eSL = erOutSL; val eSR = erOutSR
        val eBL = erOutBL; val eBR = erOutBR
        val eSkyL = erOutSkyL; val eSkyR = erOutSkyR
        val batch = outShortBatch
        var p = 0

        when (targetLayout) {
            SpatialLayout.SURROUND_7_1_2 -> {
                for (i in 0 until hopSize) {
                    val c = hC[i] * vGain
                    val fl = hFL[i]
                    val fr = hFR[i]
                    val slDry = hSL[i]
                    val srDry = hSR[i]
                    val skyDry = hSky[i]
                    val lfe = lfeBuf[i] * lfeGain
                    val sl = (slDry + eSL[i] * erScale) * sGain
                    val sr = (srDry + eSR[i] * erScale) * sGain
                    val bl = (slDry * 0.62f + eBL[i] * blErScale) * sGain
                    val br = (srDry * 0.62f + eBR[i] * blErScale) * sGain
                    val esL = eSkyL[i]; val esR = eSkyR[i]
                    val tfl = (skyDry * 0.72f + esL * skyErGain) * skyNorm
                    val tfr = (-skyDry * 0.72f + esR * skyErGain) * skyNorm
                    val tbl = (esL * 0.68f + bl * 0.30f) * skyNorm
                    val tbr = (esR * 0.68f + br * 0.30f) * skyNorm

                    batch[p++] = limitToPcm16(fl * outGain)
                    batch[p++] = limitToPcm16(fr * outGain)
                    batch[p++] = limitToPcm16(c * 0.92f * outGain)
                    batch[p++] = limitToPcm16(lfe * outGain)
                    batch[p++] = limitToPcm16(bl * outGain)
                    batch[p++] = limitToPcm16(br * outGain)
                    batch[p++] = limitToPcm16(sl * outGain)
                    batch[p++] = limitToPcm16(sr * outGain)
                    batch[p++] = limitToPcm16((tfl * 0.85f + tbl * 0.35f) * outGain)
                    batch[p++] = limitToPcm16((tfr * 0.85f + tbr * 0.35f) * outGain)
                }
            }
            SpatialLayout.SURROUND_7_1_4 -> {
                for (i in 0 until hopSize) {
                    val c = hC[i] * vGain
                    val fl = hFL[i]
                    val fr = hFR[i]
                    val slDry = hSL[i]
                    val srDry = hSR[i]
                    val skyDry = hSky[i]
                    val lfe = lfeBuf[i] * lfeGain
                    val sl = (slDry + eSL[i] * erScale) * sGain
                    val sr = (srDry + eSR[i] * erScale) * sGain
                    val bl = (slDry * 0.62f + eBL[i] * blErScale) * sGain
                    val br = (srDry * 0.62f + eBR[i] * blErScale) * sGain
                    val esL = eSkyL[i]; val esR = eSkyR[i]
                    val tfl = (skyDry * 0.72f + esL * skyErGain) * skyNorm
                    val tfr = (-skyDry * 0.72f + esR * skyErGain) * skyNorm
                    val tbl = (esL * 0.68f + bl * 0.30f) * skyNorm
                    val tbr = (esR * 0.68f + br * 0.30f) * skyNorm

                    batch[p++] = limitToPcm16(fl * outGain)
                    batch[p++] = limitToPcm16(fr * outGain)
                    batch[p++] = limitToPcm16(c * 0.92f * outGain)
                    batch[p++] = limitToPcm16(lfe * outGain)
                    batch[p++] = limitToPcm16(bl * outGain)
                    batch[p++] = limitToPcm16(br * outGain)
                    batch[p++] = limitToPcm16(sl * outGain)
                    batch[p++] = limitToPcm16(sr * outGain)
                    batch[p++] = limitToPcm16(tfl * outGain)
                    batch[p++] = limitToPcm16(tfr * outGain)
                    batch[p++] = limitToPcm16(tbl * outGain)
                    batch[p++] = limitToPcm16(tbr * outGain)
                }
            }
            SpatialLayout.STEREO_SPATIAL -> {
                val widen = 0.28f * sGain
                val air = 0.18f * skyNorm
                val bassScale = 0.22f * lfeGain
                for (i in 0 until hopSize) {
                    val c = hC[i] * vGain * 0.42f
                    val fl = hFL[i]
                    val fr = hFR[i]
                    val slDry = hSL[i]
                    val srDry = hSR[i]
                    val skyDry = hSky[i]
                    val bass = lfeBuf[i] * bassScale
                    val sl = (slDry + eSL[i] * erScale) * sGain
                    val sr = (srDry + eSR[i] * erScale) * sGain
                    val tfl = (skyDry * 0.72f + eSkyL[i] * skyErGain) * skyNorm
                    val tfr = (-skyDry * 0.72f + eSkyR[i] * skyErGain) * skyNorm
                    val outL = fl * 0.88f + c + (sl - sr * 0.35f) * widen + tfl * air + bass
                    val outR = fr * 0.88f + c + (sr - sl * 0.35f) * widen + tfr * air + bass
                    batch[p++] = limitToPcm16(outL * outGain)
                    batch[p++] = limitToPcm16(outR * outGain)
                }
            }
            SpatialLayout.SURROUND_5_1 -> {
                for (i in 0 until hopSize) {
                    val c = hC[i] * vGain
                    val fl = hFL[i]
                    val fr = hFR[i]
                    val slDry = hSL[i]
                    val srDry = hSR[i]
                    val skyDry = hSky[i]
                    val lfe = lfeBuf[i] * lfeGain
                    val sl = (slDry + eSL[i] * erScale) * sGain
                    val sr = (srDry + eSR[i] * erScale) * sGain
                    val bl = (slDry * 0.62f + eBL[i] * blErScale) * sGain
                    val br = (srDry * 0.62f + eBR[i] * blErScale) * sGain
                    val esL = eSkyL[i]; val esR = eSkyR[i]
                    val tfl = (skyDry * 0.72f + esL * skyErGain) * skyNorm
                    val tfr = (-skyDry * 0.72f + esR * skyErGain) * skyNorm
                    val tbl = (esL * 0.68f + bl * 0.30f) * skyNorm
                    val tbr = (esR * 0.68f + br * 0.30f) * skyNorm

                    batch[p++] = limitToPcm16((fl + tfl * 0.16f) * outGain)
                    batch[p++] = limitToPcm16((fr + tfr * 0.16f) * outGain)
                    batch[p++] = limitToPcm16(c * 0.92f * outGain)
                    batch[p++] = limitToPcm16(lfe * outGain)
                    batch[p++] = limitToPcm16((sl * 0.68f + bl * 0.55f + tbl * 0.20f) * outGain)
                    batch[p++] = limitToPcm16((sr * 0.68f + br * 0.55f + tbr * 0.20f) * outGain)
                }
            }
            SpatialLayout.SURROUND_5_1_2 -> {
                for (i in 0 until hopSize) {
                    val c = hC[i] * vGain
                    val fl = hFL[i]
                    val fr = hFR[i]
                    val slDry = hSL[i]
                    val srDry = hSR[i]
                    val skyDry = hSky[i]
                    val lfe = lfeBuf[i] * lfeGain
                    val sl = (slDry + eSL[i] * erScale) * sGain
                    val sr = (srDry + eSR[i] * erScale) * sGain
                    val bl = (slDry * 0.62f + eBL[i] * blErScale) * sGain
                    val br = (srDry * 0.62f + eBR[i] * blErScale) * sGain
                    val esL = eSkyL[i]; val esR = eSkyR[i]
                    val tfl = (skyDry * 0.72f + esL * skyErGain) * skyNorm
                    val tfr = (-skyDry * 0.72f + esR * skyErGain) * skyNorm
                    val tbl = (esL * 0.68f + bl * 0.30f) * skyNorm
                    val tbr = (esR * 0.68f + br * 0.30f) * skyNorm

                    batch[p++] = limitToPcm16(fl * outGain)
                    batch[p++] = limitToPcm16(fr * outGain)
                    batch[p++] = limitToPcm16(c * 0.92f * outGain)
                    batch[p++] = limitToPcm16(lfe * outGain)
                    batch[p++] = limitToPcm16((sl * 0.65f + bl * 0.60f) * outGain)
                    batch[p++] = limitToPcm16((sr * 0.65f + br * 0.60f) * outGain)
                    batch[p++] = limitToPcm16((tfl * 0.85f + tbl * 0.35f) * outGain)
                    batch[p++] = limitToPcm16((tfr * 0.85f + tbr * 0.35f) * outGain)
                }
            }
            SpatialLayout.SURROUND_7_1 -> {
                for (i in 0 until hopSize) {
                    val c = hC[i] * vGain
                    val fl = hFL[i]
                    val fr = hFR[i]
                    val slDry = hSL[i]
                    val srDry = hSR[i]
                    val skyDry = hSky[i]
                    val lfe = lfeBuf[i] * lfeGain
                    val sl = (slDry + eSL[i] * erScale) * sGain
                    val sr = (srDry + eSR[i] * erScale) * sGain
                    val bl = (slDry * 0.62f + eBL[i] * blErScale) * sGain
                    val br = (srDry * 0.62f + eBR[i] * blErScale) * sGain
                    val esL = eSkyL[i]; val esR = eSkyR[i]
                    val tfl = (skyDry * 0.72f + esL * skyErGain) * skyNorm
                    val tfr = (-skyDry * 0.72f + esR * skyErGain) * skyNorm
                    val tbl = (esL * 0.68f + bl * 0.30f) * skyNorm
                    val tbr = (esR * 0.68f + br * 0.30f) * skyNorm

                    batch[p++] = limitToPcm16((fl + tfl * 0.14f) * outGain)
                    batch[p++] = limitToPcm16((fr + tfr * 0.14f) * outGain)
                    batch[p++] = limitToPcm16(c * 0.92f * outGain)
                    batch[p++] = limitToPcm16(lfe * outGain)
                    batch[p++] = limitToPcm16((bl + tbl * 0.18f) * outGain)
                    batch[p++] = limitToPcm16((br + tbr * 0.18f) * outGain)
                    batch[p++] = limitToPcm16((sl + tfl * 0.16f) * outGain)
                    batch[p++] = limitToPcm16((sr + tfr * 0.16f) * outGain)
                }
            }
            SpatialLayout.SURROUND_5_1_4 -> {
                for (i in 0 until hopSize) {
                    val c = hC[i] * vGain
                    val fl = hFL[i]
                    val fr = hFR[i]
                    val slDry = hSL[i]
                    val srDry = hSR[i]
                    val skyDry = hSky[i]
                    val lfe = lfeBuf[i] * lfeGain
                    val sl = (slDry + eSL[i] * erScale) * sGain
                    val sr = (srDry + eSR[i] * erScale) * sGain
                    val bl = (slDry * 0.62f + eBL[i] * blErScale) * sGain
                    val br = (srDry * 0.62f + eBR[i] * blErScale) * sGain
                    val esL = eSkyL[i]; val esR = eSkyR[i]
                    val tfl = (skyDry * 0.72f + esL * skyErGain) * skyNorm
                    val tfr = (-skyDry * 0.72f + esR * skyErGain) * skyNorm
                    val tbl = (esL * 0.68f + bl * 0.30f) * skyNorm
                    val tbr = (esR * 0.68f + br * 0.30f) * skyNorm

                    batch[p++] = limitToPcm16(fl * outGain)
                    batch[p++] = limitToPcm16(fr * outGain)
                    batch[p++] = limitToPcm16(c * 0.92f * outGain)
                    batch[p++] = limitToPcm16(lfe * outGain)
                    batch[p++] = limitToPcm16((sl * 0.65f + bl * 0.60f) * outGain)
                    batch[p++] = limitToPcm16((sr * 0.65f + br * 0.60f) * outGain)
                    batch[p++] = limitToPcm16(tfl * outGain)
                    batch[p++] = limitToPcm16(tfr * outGain)
                    batch[p++] = limitToPcm16(tbl * outGain)
                    batch[p++] = limitToPcm16(tbr * outGain)
                }
            }
            else -> {
                val ringL = inRingL; val ringR = inRingR
                for (i in 0 until hopSize) {
                    batch[p++] = limitToPcm16(ringL[i] * outGain)
                    batch[p++] = limitToPcm16(ringR[i] * outGain)
                }
            }
        }
        return p
    }

    /** 稳态主驾（dW==1.0）7.1.2 / 7.1.4 特化快速路径：5 条 Haas 延迟线内联至寄存器 + 预乘 outGain + 零布局分支。 */
    private fun mixSteadyDriverAtmos(
        hC: FloatArray,
        hFL: FloatArray,
        hFR: FloatArray,
        hSL: FloatArray,
        hSR: FloatArray,
        hSky: FloatArray,
        is714: Boolean,
    ): Int {
        val outGain = curOutputGainLin
        val rightOutGain = outGain * 1.14f
        val vGain = curVocalGain * 0.92f * outGain
        val sGain = curSurroundGain
        val lfeGain = curLfeGain * outGain
        val erScale = 0.22f + 0.34f * curCinemaWeight
        val blErScale = erScale + 0.14f
        val skyNorm = if (curSkyGain > 1.15f) 1.15f + (curSkyGain - 1.15f) * 0.55f else curSkyGain
        val skyErGain = 0.28f + 0.30f * curCinemaWeight
        val lfeBuf = lfeHopBuf
        val eSL = erOutSL; val eSR = erOutSR
        val eBL = erOutBL; val eBR = erOutBR
        val eSkyL = erOutSkyL; val eSkyR = erOutSkyR
        val batch = outShortBatch

        val flBuf = drvDelayFL.buf; val flLen = flBuf.size; var flIdx = drvDelayFL.idx
        val slBuf = drvDelaySL.buf; val slLen = slBuf.size; var slIdx = drvDelaySL.idx
        val blBuf = drvDelayBL.buf; val blLen = blBuf.size; var blIdx = drvDelayBL.idx
        val tflBuf = drvDelayTFL.buf; val tflLen = tflBuf.size; var tflIdx = drvDelayTFL.idx
        val tblBuf = drvDelayTBL.buf; val tblLen = tblBuf.size; var tblIdx = drvDelayTBL.idx

        var p = 0
        if (!is714) {
            for (i in 0 until hopSize) {
                val flIn = hFL[i]
                val outFL = flBuf[flIdx]; flBuf[flIdx] = flIn; if (++flIdx >= flLen) flIdx = 0

                val slDry = hSL[i]
                val srDry = hSR[i]
                val slIn = (slDry + eSL[i] * erScale) * sGain
                val outSL = slBuf[slIdx]; slBuf[slIdx] = slIn; if (++slIdx >= slLen) slIdx = 0
                val sr = (srDry + eSR[i] * erScale) * sGain

                val blIn = (slDry * 0.62f + eBL[i] * blErScale) * sGain
                val outBL = blBuf[blIdx]; blBuf[blIdx] = blIn; if (++blIdx >= blLen) blIdx = 0
                val br = (srDry * 0.62f + eBR[i] * blErScale) * sGain

                val skyDry = hSky[i]
                val esL = eSkyL[i]; val esR = eSkyR[i]
                val tflIn = (skyDry * 0.72f + esL * skyErGain) * skyNorm
                val outTFL = tflBuf[tflIdx]; tflBuf[tflIdx] = tflIn; if (++tflIdx >= tflLen) tflIdx = 0
                val tfr = (-skyDry * 0.72f + esR * skyErGain) * skyNorm

                val tblIn = (esL * 0.68f + blIn * 0.30f) * skyNorm
                val outTBL = tblBuf[tblIdx]; tblBuf[tblIdx] = tblIn; if (++tblIdx >= tblLen) tblIdx = 0
                val tbr = (esR * 0.68f + br * 0.30f) * skyNorm

                batch[p++] = limitToPcm16(outFL * outGain)
                batch[p++] = limitToPcm16(hFR[i] * rightOutGain)
                batch[p++] = limitToPcm16(hC[i] * vGain)
                batch[p++] = limitToPcm16(lfeBuf[i] * lfeGain)
                batch[p++] = limitToPcm16(outBL * outGain)
                batch[p++] = limitToPcm16(br * rightOutGain)
                batch[p++] = limitToPcm16(outSL * outGain)
                batch[p++] = limitToPcm16(sr * rightOutGain)
                batch[p++] = limitToPcm16((outTFL * 0.85f + outTBL * 0.35f) * outGain)
                batch[p++] = limitToPcm16((tfr * 0.85f + tbr * 0.35f) * rightOutGain)
            }
        } else {
            for (i in 0 until hopSize) {
                val flIn = hFL[i]
                val outFL = flBuf[flIdx]; flBuf[flIdx] = flIn; if (++flIdx >= flLen) flIdx = 0

                val slDry = hSL[i]
                val srDry = hSR[i]
                val slIn = (slDry + eSL[i] * erScale) * sGain
                val outSL = slBuf[slIdx]; slBuf[slIdx] = slIn; if (++slIdx >= slLen) slIdx = 0
                val sr = (srDry + eSR[i] * erScale) * sGain

                val blIn = (slDry * 0.62f + eBL[i] * blErScale) * sGain
                val outBL = blBuf[blIdx]; blBuf[blIdx] = blIn; if (++blIdx >= blLen) blIdx = 0
                val br = (srDry * 0.62f + eBR[i] * blErScale) * sGain

                val skyDry = hSky[i]
                val esL = eSkyL[i]; val esR = eSkyR[i]
                val tflIn = (skyDry * 0.72f + esL * skyErGain) * skyNorm
                val outTFL = tflBuf[tflIdx]; tflBuf[tflIdx] = tflIn; if (++tflIdx >= tflLen) tflIdx = 0
                val tfr = (-skyDry * 0.72f + esR * skyErGain) * skyNorm

                val tblIn = (esL * 0.68f + blIn * 0.30f) * skyNorm
                val outTBL = tblBuf[tblIdx]; tblBuf[tblIdx] = tblIn; if (++tblIdx >= tblLen) tblIdx = 0
                val tbr = (esR * 0.68f + br * 0.30f) * skyNorm

                batch[p++] = limitToPcm16(outFL * outGain)
                batch[p++] = limitToPcm16(hFR[i] * rightOutGain)
                batch[p++] = limitToPcm16(hC[i] * vGain)
                batch[p++] = limitToPcm16(lfeBuf[i] * lfeGain)
                batch[p++] = limitToPcm16(outBL * outGain)
                batch[p++] = limitToPcm16(br * rightOutGain)
                batch[p++] = limitToPcm16(outSL * outGain)
                batch[p++] = limitToPcm16(sr * rightOutGain)
                batch[p++] = limitToPcm16(outTFL * outGain)
                batch[p++] = limitToPcm16(tfr * rightOutGain)
                batch[p++] = limitToPcm16(outTBL * outGain)
                batch[p++] = limitToPcm16(tbr * rightOutGain)
            }
        }
        drvDelayFL.idx = flIdx
        drvDelaySL.idx = slIdx
        drvDelayBL.idx = blIdx
        drvDelayTFL.idx = tflIdx
        drvDelayTBL.idx = tblIdx
        return p
    }

    /** 通用路径：参数过渡平滑或启用主驾 Haas 微延时。 */
    private fun mixGeneral(
        hC: FloatArray,
        hFL: FloatArray,
        hFR: FloatArray,
        hSL: FloatArray,
        hSR: FloatArray,
        hSky: FloatArray,
        targetVocal: Float,
        targetSurround: Float,
        targetSky: Float,
        targetLfe: Float,
        targetCinema: Float,
        targetDriver: Float,
        targetOutGain: Float,
        isSteady: Boolean,
    ): Int {
        val alpha = smoothAlpha
        val lfeBuf = lfeHopBuf
        val eSL = erOutSL; val eSR = erOutSR
        val eBL = erOutBL; val eBR = erOutBR
        val eSkyL = erOutSkyL; val eSkyR = erOutSkyR
        val batch = outShortBatch
        var p = 0
        val startVocal = curVocalGain
        val startSurround = curSurroundGain
        val startSky = curSkyGain
        val startLfe = curLfeGain
        val startCinema = curCinemaWeight
        val startDriver = curDriverWeight
        val startOutGain = curOutputGainLin

        for (i in 0 until hopSize) {
            if (!isSteady) {
                curVocalGain += (targetVocal - curVocalGain) * alpha
                curSurroundGain += (targetSurround - curSurroundGain) * alpha
                curSkyGain += (targetSky - curSkyGain) * alpha
                curLfeGain += (targetLfe - curLfeGain) * alpha
                curCinemaWeight += (targetCinema - curCinemaWeight) * alpha
                curDriverWeight += (targetDriver - curDriverWeight) * alpha
                curOutputGainLin += (targetOutGain - curOutputGainLin) * alpha
            }

            val lfe = lfeBuf[i] * curLfeGain
            val c = hC[i] * curVocalGain
            val fl = hFL[i]
            val fr = hFR[i]
            val slDry = hSL[i]
            val srDry = hSR[i]
            val skyDry = hSky[i]

            val erScale = 0.22f + 0.34f * curCinemaWeight
            val sl = (slDry + eSL[i] * erScale) * curSurroundGain
            val sr = (srDry + eSR[i] * erScale) * curSurroundGain
            val bl = (slDry * 0.62f + eBL[i] * (erScale + 0.14f)) * curSurroundGain
            val br = (srDry * 0.62f + eBR[i] * (erScale + 0.14f)) * curSurroundGain

            val skyNorm = if (curSkyGain > 1.15f) 1.15f + (curSkyGain - 1.15f) * 0.55f else curSkyGain
            val skyErGain = 0.28f + 0.30f * curCinemaWeight
            val tfl = (skyDry * 0.72f + eSkyL[i] * skyErGain) * skyNorm
            val tfr = (-skyDry * 0.72f + eSkyR[i] * skyErGain) * skyNorm
            val tbl = (eSkyL[i] * 0.68f + bl * 0.30f) * skyNorm
            val tbr = (eSkyR[i] * 0.68f + br * 0.30f) * skyNorm

            val dW = curDriverWeight
            val outFL: Float; val outFR: Float
            val outSL: Float; val outSR: Float
            val outBL: Float; val outBR: Float
            val outTFL: Float; val outTFR: Float
            val outTBL: Float; val outTBR: Float
            if (dW > 0.001f) {
                val rightBoost = 1f + 0.14f * dW
                outFL = fl + (drvDelayFL.process(fl) - fl) * dW
                outFR = fr * rightBoost
                outSL = sl + (drvDelaySL.process(sl) - sl) * dW
                outSR = sr * rightBoost
                outBL = bl + (drvDelayBL.process(bl) - bl) * dW
                outBR = br * rightBoost
                outTFL = tfl + (drvDelayTFL.process(tfl) - tfl) * dW
                outTFR = tfr * rightBoost
                outTBL = tbl + (drvDelayTBL.process(tbl) - tbl) * dW
                outTBR = tbr * rightBoost
            } else {
                outFL = fl; outFR = fr
                outSL = sl; outSR = sr
                outBL = bl; outBR = br
                outTFL = tfl; outTFR = tfr
                outTBL = tbl; outTBR = tbr
            }

            val outGain = curOutputGainLin
            when (targetLayout) {
                SpatialLayout.STEREO_SPATIAL -> {
                    val widen = 0.28f * curSurroundGain
                    val air = 0.18f * skyNorm
                    val bass = lfe * 0.22f
                    batch[p++] = limitToPcm16((outFL * 0.88f + c * 0.42f + (outSL - outSR * 0.35f) * widen + outTFL * air + bass) * outGain)
                    batch[p++] = limitToPcm16((outFR * 0.88f + c * 0.42f + (outSR - outSL * 0.35f) * widen + outTFR * air + bass) * outGain)
                }
                SpatialLayout.SURROUND_5_1 -> {
                    batch[p++] = limitToPcm16((outFL + outTFL * 0.16f) * outGain)
                    batch[p++] = limitToPcm16((outFR + outTFR * 0.16f) * outGain)
                    batch[p++] = limitToPcm16(c * 0.92f * outGain)
                    batch[p++] = limitToPcm16(lfe * outGain)
                    batch[p++] = limitToPcm16((outSL * 0.68f + outBL * 0.55f + outTBL * 0.20f) * outGain)
                    batch[p++] = limitToPcm16((outSR * 0.68f + outBR * 0.55f + outTBR * 0.20f) * outGain)
                }
                SpatialLayout.SURROUND_5_1_2 -> {
                    batch[p++] = limitToPcm16(outFL * outGain)
                    batch[p++] = limitToPcm16(outFR * outGain)
                    batch[p++] = limitToPcm16(c * 0.92f * outGain)
                    batch[p++] = limitToPcm16(lfe * outGain)
                    batch[p++] = limitToPcm16((outSL * 0.65f + outBL * 0.60f) * outGain)
                    batch[p++] = limitToPcm16((outSR * 0.65f + outBR * 0.60f) * outGain)
                    batch[p++] = limitToPcm16((outTFL * 0.85f + outTBL * 0.35f) * outGain)
                    batch[p++] = limitToPcm16((outTFR * 0.85f + outTBR * 0.35f) * outGain)
                }
                SpatialLayout.SURROUND_7_1 -> {
                    batch[p++] = limitToPcm16((outFL + outTFL * 0.14f) * outGain)
                    batch[p++] = limitToPcm16((outFR + outTFR * 0.14f) * outGain)
                    batch[p++] = limitToPcm16(c * 0.92f * outGain)
                    batch[p++] = limitToPcm16(lfe * outGain)
                    batch[p++] = limitToPcm16((outBL + outTBL * 0.18f) * outGain)
                    batch[p++] = limitToPcm16((outBR + outTBR * 0.18f) * outGain)
                    batch[p++] = limitToPcm16((outSL + outTFL * 0.16f) * outGain)
                    batch[p++] = limitToPcm16((outSR + outTFR * 0.16f) * outGain)
                }
                SpatialLayout.SURROUND_5_1_4 -> {
                    batch[p++] = limitToPcm16(outFL * outGain)
                    batch[p++] = limitToPcm16(outFR * outGain)
                    batch[p++] = limitToPcm16(c * 0.92f * outGain)
                    batch[p++] = limitToPcm16(lfe * outGain)
                    batch[p++] = limitToPcm16((outSL * 0.65f + outBL * 0.60f) * outGain)
                    batch[p++] = limitToPcm16((outSR * 0.65f + outBR * 0.60f) * outGain)
                    batch[p++] = limitToPcm16(outTFL * outGain)
                    batch[p++] = limitToPcm16(outTFR * outGain)
                    batch[p++] = limitToPcm16(outTBL * outGain)
                    batch[p++] = limitToPcm16(outTBR * outGain)
                }
                SpatialLayout.SURROUND_7_1_2 -> {
                    batch[p++] = limitToPcm16(outFL * outGain)
                    batch[p++] = limitToPcm16(outFR * outGain)
                    batch[p++] = limitToPcm16(c * 0.92f * outGain)
                    batch[p++] = limitToPcm16(lfe * outGain)
                    batch[p++] = limitToPcm16(outBL * outGain)
                    batch[p++] = limitToPcm16(outBR * outGain)
                    batch[p++] = limitToPcm16(outSL * outGain)
                    batch[p++] = limitToPcm16(outSR * outGain)
                    batch[p++] = limitToPcm16((outTFL * 0.85f + outTBL * 0.35f) * outGain)
                    batch[p++] = limitToPcm16((outTFR * 0.85f + outTBR * 0.35f) * outGain)
                }
                SpatialLayout.SURROUND_7_1_4 -> {
                    batch[p++] = limitToPcm16(outFL * outGain)
                    batch[p++] = limitToPcm16(outFR * outGain)
                    batch[p++] = limitToPcm16(c * 0.92f * outGain)
                    batch[p++] = limitToPcm16(lfe * outGain)
                    batch[p++] = limitToPcm16(outBL * outGain)
                    batch[p++] = limitToPcm16(outBR * outGain)
                    batch[p++] = limitToPcm16(outSL * outGain)
                    batch[p++] = limitToPcm16(outSR * outGain)
                    batch[p++] = limitToPcm16(outTFL * outGain)
                    batch[p++] = limitToPcm16(outTFR * outGain)
                    batch[p++] = limitToPcm16(outTBL * outGain)
                    batch[p++] = limitToPcm16(outTBR * outGain)
                }
                else -> {
                    batch[p++] = limitToPcm16(inRingL[i] * outGain)
                    batch[p++] = limitToPcm16(inRingR[i] * outGain)
                }
            }
        }
        // 消除 IEEE-754 32 位 Float 平滑尾部舍入停滞（例如 48/96/192kHz 下增量 < 0.5 ULP 永远无法小于 1e-5f），
        // 若一整个 hop 未推进或已落入吸附阈内则直接吸附到目标值，确保默认配置迅速切入稳态快速路径。
        if (!isSteady) {
            if (curVocalGain == startVocal || abs(targetVocal - curVocalGain) < 1e-4f) curVocalGain = targetVocal
            if (curSurroundGain == startSurround || abs(targetSurround - curSurroundGain) < 1e-4f) curSurroundGain = targetSurround
            if (curSkyGain == startSky || abs(targetSky - curSkyGain) < 1e-4f) curSkyGain = targetSky
            if (curLfeGain == startLfe || abs(targetLfe - curLfeGain) < 1e-4f) curLfeGain = targetLfe
            if (curCinemaWeight == startCinema || abs(targetCinema - curCinemaWeight) < 1e-4f) curCinemaWeight = targetCinema
            if (curDriverWeight == startDriver || abs(targetDriver - curDriverWeight) < 1e-4f) curDriverWeight = targetDriver
            if (curOutputGainLin == startOutGain || abs(targetOutGain - curOutputGainLin) < 1e-4f) curOutputGainLin = targetOutGain
        }
        return p
    }

    /**
     * 原地混合基 FFT（输入已按 bitRev 排好；不执行 1/N 缩放，由 OLA 合并完成）：
     * - Stage 1 (len=2)：纯加减，0 乘法、0 查表；
     * - Stage 2..5 (len=8, 32, 128, 512)：四级 Radix-4 蝶形（512 = 2 × 4⁴），
     *   相比纯 Radix-2 少 4 轮整数组读写、少 25% 浮点乘法，L1 缓存命中率显著提升。
     */
    private fun fftBitReversed(re: FloatArray, im: FloatArray, inverse: Boolean) {
        val n = fftSize
        // Stage 1: Radix-2 (len = 2)，无任何旋转因子乘法
        var i = 0
        while (i < n) {
            val r0 = re[i]; val i0 = im[i]
            val r1 = re[i + 1]; val i1 = im[i + 1]
            re[i] = r0 + r1; im[i] = i0 + i1
            re[i + 1] = r0 - r1; im[i + 1] = i0 - i1
            i += 2
        }

        val cTbl = cosTable
        val sTbl = if (inverse) negSinTable else sinTable
        // jSign = -1 for forward (W_4 = -j), +1 for inverse (W_4^{-1} = +j)
        val jSign = if (inverse) 1f else -1f

        // Stage 2..5: Radix-4 (size = 8, 32, 128, 512)
        var size = 8
        while (size <= n) {
            val quarter = size ushr 2
            val half = quarter shl 1
            val threeQuarter = half + quarter
            val step = n / size
            var base = 0
            while (base < n) {
                // j = 0: 旋转因子全为 1，直接展开省去 3 次复数乘法
                // 注意：Radix-2 位逆序使 (01)/(10) 互换，因此 i1 对应 E_2(m=2)、i2 对应 E_1(m=1)
                run {
                    val i0 = base
                    val i1 = base + quarter
                    val i2 = base + half
                    val i3 = base + threeQuarter
                    val a0r = re[i0]; val a0i = im[i0]
                    val a2r = re[i1]; val a2i = im[i1]
                    val a1r = re[i2]; val a1i = im[i2]
                    val a3r = re[i3]; val a3i = im[i3]

                    val t0r = a0r + a2r; val t0i = a0i + a2i
                    val t1r = a0r - a2r; val t1i = a0i - a2i
                    val t2r = a1r + a3r; val t2i = a1i + a3i
                    val t3r = a1r - a3r; val t3i = a1i - a3i
                    val u3r = -t3i * jSign
                    val u3i = t3r * jSign

                    re[i0] = t0r + t2r; im[i0] = t0i + t2i
                    re[i1] = t1r + u3r; im[i1] = t1i + u3i
                    re[i2] = t0r - t2r; im[i2] = t0i - t2i
                    re[i3] = t1r - u3r; im[i3] = t1i - u3i
                }

                var w1Idx = step
                var w2Idx = step shl 1
                var w3Idx = w1Idx + w2Idx
                for (j in 1 until quarter) {
                    val i0 = base + j
                    val i1 = i0 + quarter
                    val i2 = i0 + half
                    val i3 = i0 + threeQuarter

                    val a0r = re[i0]; val a0i = im[i0]

                    // i1 -> E_2 (乘 W^{2j}), i2 -> E_1 (乘 W^{1j})
                    val x2r = re[i1]; val x2i = im[i1]
                    val c2 = cTbl[w2Idx]; val s2 = sTbl[w2Idx]
                    val a2r = x2r * c2 - x2i * s2
                    val a2i = x2r * s2 + x2i * c2

                    val x1r = re[i2]; val x1i = im[i2]
                    val c1 = cTbl[w1Idx]; val s1 = sTbl[w1Idx]
                    val a1r = x1r * c1 - x1i * s1
                    val a1i = x1r * s1 + x1i * c1

                    val x3r = re[i3]; val x3i = im[i3]
                    val c3 = cTbl[w3Idx]; val s3 = sTbl[w3Idx]
                    val a3r = x3r * c3 - x3i * s3
                    val a3i = x3r * s3 + x3i * c3

                    val t0r = a0r + a2r; val t0i = a0i + a2i
                    val t1r = a0r - a2r; val t1i = a0i - a2i
                    val t2r = a1r + a3r; val t2i = a1i + a3i
                    val t3r = a1r - a3r; val t3i = a1i - a3i
                    val u3r = -t3i * jSign
                    val u3i = t3r * jSign

                    re[i0] = t0r + t2r; im[i0] = t0i + t2i
                    re[i1] = t1r + u3r; im[i1] = t1i + u3i
                    re[i2] = t0r - t2r; im[i2] = t0i - t2i
                    re[i3] = t1r - u3r; im[i3] = t1i - u3i

                    w1Idx += step
                    w2Idx += step shl 1
                    w3Idx += step * 3
                }
                base += size
            }
            size = size shl 2
        }
    }

    /** C1 连续快速 Padé 有理软限幅并直接量化至 PCM16。 */
    private fun limitToPcm16(x: Float): Short {
        val ax = abs(x)
        val limited = if (ax <= 0.8545f) {
            x
        } else {
            val u = (ax - 0.8545f) * (1f / 0.1455f)
            val th = if (u >= 3f) {
                1f
            } else {
                val u2 = u * u
                u * (27f + u2) / (27f + 9f * u2)
            }
            val c = 0.8545f + 0.1455f * th
            val clamped = if (c > 1f) 1f else c
            if (x >= 0f) clamped else -clamped
        }
        val iv = (limited * 32767f).toInt()
        return when {
            iv > 32767 -> 32767
            iv < -32768 -> -32768
            else -> iv
        }.toShort()
    }

    private fun msToSamples(ms: Float): Int = ((ms * sampleRate) / 1000f).toInt().coerceAtLeast(1)

    private class BiquadLowPass(sampleRate: Int, cutoffHz: Double, q: Double) {
        val b0: Float
        val b1: Float
        val b2: Float
        val a1: Float
        val a2: Float
        var z1 = 0f
        var z2 = 0f

        init {
            val sr = sampleRate.coerceAtLeast(8000).toDouble()
            val w0 = 2.0 * PI * cutoffHz / sr
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = (((1.0 - cosW0) * 0.5) / a0).toFloat()
            b1 = ((1.0 - cosW0) / a0).toFloat()
            b2 = (((1.0 - cosW0) * 0.5) / a0).toFloat()
            a1 = ((-2.0 * cosW0) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun reset() {
            z1 = 0f
            z2 = 0f
        }
    }

    /** 2 次幂长度掩码早期反射延迟线：批处理 256 点时零边界分支、零逐采样函数调用。 */
    private class EarlyReflectionLine(
        sampleRate: Int,
        tapMs: IntArray,
        tapGains: FloatArray,
        lpfCutoffHz: Float,
    ) {
        private val tap0 = ((tapMs[0] * sampleRate) / 1000).coerceAtLeast(1)
        private val tap1 = ((tapMs[1] * sampleRate) / 1000).coerceAtLeast(1)
        private val tap2 = ((tapMs[2] * sampleRate) / 1000).coerceAtLeast(1)
        private val g0 = tapGains[0]
        private val g1 = tapGains[1]
        private val g2 = tapGains[2]
        private val bufSize = nextPowerOfTwo(maxOf(tap0, tap1, tap2) + 8)
        private val mask = bufSize - 1
        private val ring = FloatArray(bufSize)
        private var writeIdx = 0
        private val lpAlpha = (1.0 - exp(-2.0 * PI * lpfCutoffHz / sampleRate.coerceAtLeast(8000))).toFloat()
        private var lpState = 0f

        fun processBatch(src: FloatArray, dst: FloatArray) {
            val r = ring
            val m = mask
            val t0 = tap0; val t1 = tap1; val t2 = tap2
            val k0 = g0; val k1 = g1; val k2 = g2
            val alpha = lpAlpha
            var w = writeIdx
            var lp = lpState
            for (i in 0 until dst.size) {
                r[w] = src[i]
                val sum = r[(w - t0) and m] * k0 + r[(w - t1) and m] * k1 + r[(w - t2) and m] * k2
                w = (w + 1) and m
                lp += (sum - lp) * alpha
                dst[i] = lp
            }
            writeIdx = w
            lpState = lp
        }

        fun processBatchMix(a: FloatArray, wa: Float, b: FloatArray, wb: Float, dst: FloatArray) {
            val r = ring
            val m = mask
            val t0 = tap0; val t1 = tap1; val t2 = tap2
            val k0 = g0; val k1 = g1; val k2 = g2
            val alpha = lpAlpha
            var w = writeIdx
            var lp = lpState
            for (i in 0 until dst.size) {
                r[w] = a[i] * wa + b[i] * wb
                val sum = r[(w - t0) and m] * k0 + r[(w - t1) and m] * k1 + r[(w - t2) and m] * k2
                w = (w + 1) and m
                lp += (sum - lp) * alpha
                dst[i] = lp
            }
            writeIdx = w
            lpState = lp
        }

        fun reset() {
            ring.fill(0f)
            writeIdx = 0
            lpState = 0f
        }

        private fun nextPowerOfTwo(v: Int): Int {
            var n = 1
            while (n < v) n = n shl 1
            return n
        }
    }

    private class FixedDelayLine(delaySamples: Int) {
        val buf = FloatArray(delaySamples.coerceAtLeast(1))
        var idx = 0

        fun process(x: Float): Float {
            val out = buf[idx]
            buf[idx] = x
            val n = idx + 1
            idx = if (n >= buf.size) 0 else n
            return out
        }

        fun reset() {
            buf.fill(0f)
            idx = 0
        }
    }

    private class BandWeightTables(
        val vocalBandTbl: FloatArray,
        val surrHpfTbl: FloatArray,
        val skyWeightTbl: FloatArray,
    )

    companion object {
        private const val SHARED_FFT_SIZE = 512
        private const val SHARED_HOP_SIZE = 256
        private const val SHARED_HALF_BINS = SHARED_FFT_SIZE / 2 + 1

        private val SHARED_WINDOW = FloatArray(SHARED_FFT_SIZE) { n ->
            (0.5 * (1.0 - cos(2.0 * PI * n / SHARED_FFT_SIZE))).toFloat()
        }
        private val SHARED_COS_TABLE = FloatArray(SHARED_FFT_SIZE) { k ->
            cos(-2.0 * PI * k / SHARED_FFT_SIZE).toFloat()
        }
        private val SHARED_SIN_TABLE = FloatArray(SHARED_FFT_SIZE) { k ->
            sin(-2.0 * PI * k / SHARED_FFT_SIZE).toFloat()
        }
        private val SHARED_NEG_SIN_TABLE = FloatArray(SHARED_FFT_SIZE) { k -> -SHARED_SIN_TABLE[k] }
        private val SHARED_BIT_REV = IntArray(SHARED_FFT_SIZE).also { arr ->
            val bits = Integer.numberOfTrailingZeros(SHARED_FFT_SIZE)
            for (i in 0 until SHARED_FFT_SIZE) {
                var x = i
                var rev = 0
                for (b in 0 until bits) {
                    rev = (rev shl 1) or (x and 1)
                    x = x ushr 1
                }
                arr[i] = rev
            }
        }
        private val SHARED_SURR_COS = FloatArray(SHARED_HALF_BINS) { k ->
            cos((PI * 0.5 * sin(k * 0.6180339887 * PI)).toFloat())
        }
        private val SHARED_SURR_SIN = FloatArray(SHARED_HALF_BINS) { k ->
            sin((PI * 0.5 * sin(k * 0.6180339887 * PI)).toFloat())
        }
        private val SHARED_SKY_COS = FloatArray(SHARED_HALF_BINS) { k ->
            cos((PI * 0.5 * cos(k * 0.7548776662 * PI)).toFloat())
        }
        private val SHARED_SKY_SIN = FloatArray(SHARED_HALF_BINS) { k ->
            sin((PI * 0.5 * cos(k * 0.7548776662 * PI)).toFloat())
        }

        private val bandTableCache = ConcurrentHashMap<Int, BandWeightTables>()

        private fun obtainBandWeightTables(sampleRate: Int): BandWeightTables {
            return bandTableCache.getOrPut(sampleRate) {
                val vocal = FloatArray(SHARED_HALF_BINS)
                val surrHpf = FloatArray(SHARED_HALF_BINS)
                val skyWeight = FloatArray(SHARED_HALF_BINS)
                val srF = sampleRate.toFloat()
                for (k in 0 until SHARED_HALF_BINS) {
                    val freq = k.toFloat() * srF / SHARED_FFT_SIZE.toFloat()
                    vocal[k] = when {
                        freq < 140f -> 0.25f
                        freq < 300f -> 0.25f + 0.75f * ((freq - 140f) / 160f)
                        freq <= 5500f -> 1.0f
                        freq <= 9000f -> 1.0f - 0.55f * ((freq - 5500f) / 3500f)
                        else -> 0.45f
                    }
                    surrHpf[k] = when {
                        freq < 130f -> 0f
                        freq < 220f -> (freq - 130f) / 90f
                        else -> 1f
                    }
                    skyWeight[k] = when {
                        freq < 400f -> 0f
                        freq < 1400f -> 0.45f * ((freq - 400f) / 1000f)
                        freq <= 12000f -> 0.45f + 0.55f * ((freq - 1400f) / 10600f).coerceAtMost(1f)
                        else -> 0.85f
                    }
                }
                BandWeightTables(vocal, surrHpf, skyWeight)
            }
        }
    }
}
