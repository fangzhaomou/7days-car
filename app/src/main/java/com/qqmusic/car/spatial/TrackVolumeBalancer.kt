package com.qqmusic.car.spatial

import androidx.compose.runtime.Immutable
import com.qqmusic.car.data.Song
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10

/**
 * 曲目官方响度元数据（来源：QQ 音乐曲目接口 `volume: { gain, peak, lra }`，基准 `-18.0 LUFS`）。
 */
@Immutable
data class TrackVolumeMeta(
    val gainDb: Float,
    val peak: Float,
    val lra: Float = 0f,
) {
    val isValid: Boolean
        get() = gainDb.isFinite() &&
            peak.isFinite() &&
            peak > 0.001f &&
            gainDb in -30f..24f &&
            (abs(gainDb) > 0.001f || lra > 0.001f)

    /** 由 QQ 音乐 `-18.0 LUFS` 参考增益反推的原曲集成响度（LUFS）。 */
    val estimatedIntegratedLufs: Float
        get() = TrackVolumeBalancer.QQ_REFERENCE_LUFS - gainDb

    companion object {
        fun fromSong(song: Song?): TrackVolumeMeta? {
            if (song == null || !song.hasVolumeMeta) return null
            val meta = TrackVolumeMeta(
                gainDb = song.volumeGainDb,
                peak = song.volumePeak,
                lra = song.volumeLra,
            )
            return meta.takeIf { it.isValid }
        }
    }
}

/** 曲目级音量均衡目标响度档位（全曲统一乘以固定线性系数，绝不改变低高频比例或破坏歌曲前轻后高动态）。 */
enum class VolumeBalanceTarget(
    val targetLufs: Float,
    val label: String,
    val shortLabel: String,
    val hint: String,
) {
    SOFT(
        targetLufs = -16.0f,
        label = "柔和 (-16 LUFS)",
        shortLabel = "柔和 -16",
        hint = "更接近 Apple Music 音量平衡，给古典/老歌留最大动态余量",
    ),
    STANDARD(
        targetLufs = -14.0f,
        label = "标准 (-14 LUFS)",
        shortLabel = "标准 -14",
        hint = "国际流媒体标准（推荐），兼顾老歌抬升与热歌防吵",
    ),
    FULL(
        targetLufs = -12.0f,
        label = "饱满 (-12 LUFS)",
        shortLabel = "饱满 -12",
        hint = "车载高速路噪环境下整体响度更饱满，接近常规热歌基准",
    ),
    ;

    companion object {
        fun nearestTo(lufs: Float): VolumeBalanceTarget =
            entries.minByOrNull { abs(it.targetLufs - lufs) } ?: STANDARD
    }
}

enum class TrackVolumeBalanceReason {
    DISABLED,
    NO_TRACK,
    NO_METADATA,
    MULTICHANNEL_PRESERVED,
    APPLIED,
}

/** 当前播放曲目的音量均衡实时状态快照（供调音台 UI 展示与诊断）。 */
@Immutable
data class TrackVolumeBalanceState(
    val enabled: Boolean = false,
    val targetLufs: Float = EqConfig.DEFAULT_VOLUME_BALANCE_TARGET_LUFS,
    val appliedGainDb: Float = 0f,
    val rawDesiredGainDb: Float = 0f,
    val estimatedTrackLufs: Float? = null,
    val peakLimited: Boolean = false,
    val reason: TrackVolumeBalanceReason = TrackVolumeBalanceReason.DISABLED,
) {
    fun summaryText(): String = when (reason) {
        TrackVolumeBalanceReason.DISABLED ->
            "默认关闭 · 整曲固定增益拉平歌间音量差，不改变高低音与动态起伏"
        TrackVolumeBalanceReason.NO_TRACK ->
            String.format(Locale.ROOT, "已开启（目标 %.0f LUFS）· 等待播放曲目", targetLufs)
        TrackVolumeBalanceReason.NO_METADATA ->
            "已开启 · 当前曲目暂无官方响度标签（原样 0.0 dB 直出）"
        TrackVolumeBalanceReason.MULTICHANNEL_PRESERVED ->
            "已开启 · 原生多声道已保留原动态（0.0 dB 直出）"
        TrackVolumeBalanceReason.APPLIED -> {
            val lufsText = estimatedTrackLufs?.let { String.format(Locale.ROOT, "原曲 %.1f LUFS", it) }.orEmpty()
            val peakSuffix = if (peakLimited) " · 峰值防削顶" else ""
            if (lufsText.isNotEmpty()) {
                String.format(Locale.ROOT, "全曲固定 %+.1f dB（%s%s）", appliedGainDb, lufsText, peakSuffix)
            } else {
                String.format(Locale.ROOT, "全曲固定 %+.1f dB%s", appliedGainDb, peakSuffix)
            }
        }
    }
}

/**
 * 曲目级固定音量均衡计算器（ReplayGain 2.0 / EBU R128 原理）：
 * 1. 每首歌仅依据官方预计算的整曲响度（`volume.gain` / `volume.peak`）计算唯一固定增益；
 * 2. 整首歌从头到尾恒定乘以同一线性系数，绝不做实时动态压缩，完整保留歌曲“前轻后高”的起伏与高低音平衡；
 * 3. 结合 `volume.peak` 严格执行 `-0.5 dBFS` 峰值保护，杜绝低电平老歌抬升破音；
 * 4. 播放原生多声道全景声/杜比音质时跳过立体声负衰减，防止多声道母带被错压过小。
 */
object TrackVolumeBalancer {
    /** QQ 音乐官方 `volume.gain` 参考基准（ReplayGain 2.0 标准 -18.0 LUFS）。 */
    const val QQ_REFERENCE_LUFS: Float = -18.0f

    /** 严格零削顶峰值上限：-0.5 dBFS (10^(-0.5/20) ≈ 0.94406)，留足抗过载余量。 */
    const val PEAK_CEILING_LINEAR: Float = 0.94406086f

    /** 安全增益上下界（dB）：防异常脏标签引发失声或爆音。 */
    const val MIN_APPLIED_GAIN_DB: Float = -12.0f
    const val MAX_APPLIED_GAIN_DB: Float = 6.0f

    fun compute(
        enabled: Boolean,
        targetLufs: Float,
        meta: TrackVolumeMeta?,
        hasCurrentTrack: Boolean,
        isMultichannelSource: Boolean,
    ): TrackVolumeBalanceState {
        val safeTarget = targetLufs.coerceIn(
            EqConfig.MIN_VOLUME_BALANCE_TARGET_LUFS,
            EqConfig.MAX_VOLUME_BALANCE_TARGET_LUFS,
        )
        if (!enabled) {
            return TrackVolumeBalanceState(
                enabled = false,
                targetLufs = safeTarget,
                appliedGainDb = 0f,
                reason = TrackVolumeBalanceReason.DISABLED,
            )
        }
        if (!hasCurrentTrack) {
            return TrackVolumeBalanceState(
                enabled = true,
                targetLufs = safeTarget,
                appliedGainDb = 0f,
                reason = TrackVolumeBalanceReason.NO_TRACK,
            )
        }
        if (meta == null || !meta.isValid) {
            return TrackVolumeBalanceState(
                enabled = true,
                targetLufs = safeTarget,
                appliedGainDb = 0f,
                reason = TrackVolumeBalanceReason.NO_METADATA,
            )
        }

        val estimatedLufs = meta.estimatedIntegratedLufs
        val rawDesiredDb = meta.gainDb + (safeTarget - QQ_REFERENCE_LUFS)

        // 原生 5.1 / 7.1 / 杜比母带本身按影院 -18 LUFS 混音，避免把立体声版的大幅负衰减错套到多声道流上
        if (isMultichannelSource && rawDesiredDb < 0f) {
            return TrackVolumeBalanceState(
                enabled = true,
                targetLufs = safeTarget,
                appliedGainDb = 0f,
                rawDesiredGainDb = rawDesiredDb,
                estimatedTrackLufs = estimatedLufs,
                peakLimited = false,
                reason = TrackVolumeBalanceReason.MULTICHANNEL_PRESERVED,
            )
        }

        var boundedDb = rawDesiredDb.coerceIn(MIN_APPLIED_GAIN_DB, MAX_APPLIED_GAIN_DB)
        var peakLimited = false
        if (meta.peak > 0.001f) {
            val maxNoClipDb = (20.0 * log10(PEAK_CEILING_LINEAR.toDouble() / meta.peak.toDouble())).toFloat()
            if (maxNoClipDb.isFinite() && boundedDb > maxNoClipDb) {
                boundedDb = maxNoClipDb.coerceIn(MIN_APPLIED_GAIN_DB, MAX_APPLIED_GAIN_DB)
                peakLimited = true
            }
        }
        // 微小抖动 (<0.05 dB) 归零，避免无意义退出完全直通路径
        if (abs(boundedDb) < 0.05f) {
            boundedDb = 0f
        }
        return TrackVolumeBalanceState(
            enabled = true,
            targetLufs = safeTarget,
            appliedGainDb = boundedDb,
            rawDesiredGainDb = rawDesiredDb,
            estimatedTrackLufs = estimatedLufs,
            peakLimited = peakLimited,
            reason = TrackVolumeBalanceReason.APPLIED,
        )
    }
}
