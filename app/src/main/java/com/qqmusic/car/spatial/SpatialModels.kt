package com.qqmusic.car.spatial

import android.media.AudioFormat
import androidx.compose.runtime.Immutable

/** 物理扬声器位定义（按 Android AudioFormat 标准声道掩码与 ITU/Dolby 极坐标）。 */
enum class SpatialSpeaker(
    val code: String,
    val label: String,
    val mask: Int,
    val azimuthDeg: Float,
    val elevationDeg: Float,
    val isLfe: Boolean = false,
) {
    FL("FL", "左前", AudioFormat.CHANNEL_OUT_FRONT_LEFT, -30f, 0f),
    FR("FR", "右前", AudioFormat.CHANNEL_OUT_FRONT_RIGHT, 30f, 0f),
    FC("FC", "中置", AudioFormat.CHANNEL_OUT_FRONT_CENTER, 0f, 0f),
    LFE("LFE", "低音炮", AudioFormat.CHANNEL_OUT_LOW_FREQUENCY, 0f, -15f, isLfe = true),
    BL("BL", "左后", AudioFormat.CHANNEL_OUT_BACK_LEFT, -135f, 0f),
    BR("BR", "右后", AudioFormat.CHANNEL_OUT_BACK_RIGHT, 135f, 0f),
    SL("SL", "左侧环绕", AudioFormat.CHANNEL_OUT_SIDE_LEFT, -90f, 0f),
    SR("SR", "右侧环绕", AudioFormat.CHANNEL_OUT_SIDE_RIGHT, 90f, 0f),
    TFL("TFL", "左前天空", 0x4000, -45f, 45f),
    TFR("TFR", "右前天空", 0x10000, 45f, 45f),
    TBL("TBL", "左后天空", 0x20000, -135f, 45f),
    TBR("TBR", "右后天空", 0x80000, 135f, 45f),
    TSL("TSL", "左顶天空", 0x100000, -90f, 45f),
    TSR("TSR", "右顶天空", 0x200000, 90f, 45f),
}

/** 空间音频输出布局（含 Android 标准通道掩码与引擎唯一布局码）。 */
enum class SpatialLayout(
    val label: String,
    val shortLabel: String,
    val channelCount: Int,
    val channelMask: Int,
    val layoutCode: Int,
    val speakers: List<SpatialSpeaker>,
) {
    OFF(
        label = "关闭（原声直通）",
        shortLabel = "直通",
        channelCount = 0,
        channelMask = 0,
        layoutCode = 0,
        speakers = emptyList(),
    ),
    AUTO(
        label = "自动适配车机",
        shortLabel = "自动",
        channelCount = -1,
        channelMask = 0,
        layoutCode = 0,
        speakers = emptyList(),
    ),
    STEREO_SPATIAL(
        label = "2.0 空间增强",
        shortLabel = "2.0空间",
        channelCount = 2,
        channelMask = AudioFormat.CHANNEL_OUT_STEREO,
        layoutCode = 20,
        speakers = listOf(SpatialSpeaker.FL, SpatialSpeaker.FR),
    ),
    SURROUND_5_1(
        label = "5.1 环绕声",
        shortLabel = "5.1",
        channelCount = 6,
        channelMask = 0xFC,
        layoutCode = 51,
        speakers = listOf(
            SpatialSpeaker.FL, SpatialSpeaker.FR, SpatialSpeaker.FC,
            SpatialSpeaker.LFE, SpatialSpeaker.BL, SpatialSpeaker.BR,
        ),
    ),
    SURROUND_5_1_2(
        label = "5.1.2 全景声",
        shortLabel = "5.1.2",
        channelCount = 8,
        // Android 标准 CHANNEL_OUT_5POINT1POINT2 = 5.1 (0xFC) | TOP_SIDE_LEFT (0x100000) | TOP_SIDE_RIGHT (0x200000)
        channelMask = 0x3000FC,
        layoutCode = 512,
        speakers = listOf(
            SpatialSpeaker.FL, SpatialSpeaker.FR, SpatialSpeaker.FC, SpatialSpeaker.LFE,
            SpatialSpeaker.BL, SpatialSpeaker.BR,
            SpatialSpeaker.TSL, SpatialSpeaker.TSR,
        ),
    ),
    SURROUND_7_1(
        label = "7.1 环绕声",
        shortLabel = "7.1",
        channelCount = 8,
        channelMask = 0x18FC,
        layoutCode = 71,
        speakers = listOf(
            SpatialSpeaker.FL, SpatialSpeaker.FR, SpatialSpeaker.FC, SpatialSpeaker.LFE,
            SpatialSpeaker.BL, SpatialSpeaker.BR, SpatialSpeaker.SL, SpatialSpeaker.SR,
        ),
    ),
    SURROUND_5_1_4(
        label = "5.1.4 全景声",
        shortLabel = "5.1.4",
        channelCount = 10,
        channelMask = 0xB40FC,
        layoutCode = 514,
        speakers = listOf(
            SpatialSpeaker.FL, SpatialSpeaker.FR, SpatialSpeaker.FC, SpatialSpeaker.LFE,
            SpatialSpeaker.BL, SpatialSpeaker.BR,
            SpatialSpeaker.TFL, SpatialSpeaker.TFR, SpatialSpeaker.TBL, SpatialSpeaker.TBR,
        ),
    ),
    SURROUND_7_1_2(
        label = "7.1.2 全景声",
        shortLabel = "7.1.2",
        channelCount = 10,
        // Android 标准 CHANNEL_OUT_7POINT1POINT2 = 7.1 (0x18FC) | TOP_SIDE_LEFT (0x100000) | TOP_SIDE_RIGHT (0x200000)
        channelMask = 0x3018FC,
        layoutCode = 712,
        speakers = listOf(
            SpatialSpeaker.FL, SpatialSpeaker.FR, SpatialSpeaker.FC, SpatialSpeaker.LFE,
            SpatialSpeaker.BL, SpatialSpeaker.BR, SpatialSpeaker.SL, SpatialSpeaker.SR,
            SpatialSpeaker.TSL, SpatialSpeaker.TSR,
        ),
    ),
    SURROUND_7_1_4(
        label = "7.1.4 全景声",
        shortLabel = "7.1.4",
        channelCount = 12,
        channelMask = 0xB58FC,
        layoutCode = 714,
        speakers = listOf(
            SpatialSpeaker.FL, SpatialSpeaker.FR, SpatialSpeaker.FC, SpatialSpeaker.LFE,
            SpatialSpeaker.BL, SpatialSpeaker.BR, SpatialSpeaker.SL, SpatialSpeaker.SR,
            SpatialSpeaker.TFL, SpatialSpeaker.TFR, SpatialSpeaker.TBL, SpatialSpeaker.TBR,
        ),
    ),
    ;

    val isDiscreteMultichannel: Boolean
        get() = channelCount >= 6
}

/** 座舱声学调校预设。 */
enum class SpatialProfile(
    val label: String,
    val description: String,
) {
    CINEMA(
        label = "影院环绕",
        description = "STFT 频域直达/漫反射分离，人声锁中控，环绕与天空声道营造全车穹顶沉浸感",
    ),
    STUDIO(
        label = "原声还原",
        description = "克制的频域声场展开 + 自然 95 Hz 低频分频，最大程度保留母带平衡与定位",
    ),
    DRIVER(
        label = "主驾专享",
        description = "左侧扬声器微秒级时间对齐（1.92 / 1.55 / 1.70 ms）+ 右侧声压补偿，单人开车声像居中",
    ),
}

/** 可热切换的空间音频算法引擎（支持播放中零中断 A/B 盲听对比）。 */
enum class SpatialEngineType(
    val label: String,
    val shortLabel: String,
    val description: String,
) {
    STFT_KOTLIN(
        label = "纯 Kotlin STFT 引擎",
        shortLabel = "STFT",
        description = "零 .so · 512 点 Hann 窗极坐标/ICC 分离 + 早期反射 + 95 Hz LR4 LFE",
    ),
    SAF_NATIVE(
        label = "开源 SAF 原生引擎 (NDK)",
        shortLabel = "SAF",
        description = "Aalto SAF C11 · 133 带 afSTFT + 瞬态保护 + 格型全通退相关 + 3D VBAP",
    ),
}

/** 顶层空间音频路由策略：按音源智能分流 vs 全局强制锁定。 */
enum class SpatialRoutingMode(
    val label: String,
    val shortLabel: String,
    val description: String,
) {
    SMART_SPLIT(
        label = "智能分流模式",
        shortLabel = "分流",
        description = "按当前音源（原生多声道 / 高解析母带 / 常规立体声）自动匹配各自的引擎、声学风格与输出布局",
    ),
    FORCE_LOCK(
        label = "强制锁定模式",
        shortLabel = "强制",
        description = "全局无视音源类型强制执行同一方案；强制 SAF/STFT 遇原生 5.1/7.1 会先下混再重算，方便 A/B 对比",
    ),
}

/** 7 大精准音源分流类型（完整覆盖 QQ 音乐全部 9 档明文音质，各自独立配引擎 / 声道 / 声学风格）。 */
enum class SpatialSourceCategory(
    val label: String,
    val shortLabel: String,
    val examples: String,
    val isNativeMultichannel: Boolean = false,
) {
    NATIVE_MULTICHANNEL(
        label = "臻品全景声",
        shortLabel = "全景声",
        examples = "全景声 5.1 · 7.1.4",
        isNativeMultichannel = true,
    ),
    DOLBY_ATMOS(
        label = "杜比全景声",
        shortLabel = "杜比",
        examples = "Dolby E-AC3-JOC",
        isNativeMultichannel = true,
    ),
    HIRES_MASTER(
        label = "臻品母带",
        shortLabel = "母带",
        examples = "192kHz / 96kHz 母带",
    ),
    HIRES_AUDIO(
        label = "Hi-Res 高解析",
        shortLabel = "Hi-Res",
        examples = "24bit / 96kHz+ 高解析",
    ),
    ATMOS_STEREO(
        label = "臻品音质 2.0",
        shortLabel = "臻品2.0",
        examples = "臻品 2.0 空间立体声",
    ),
    LOSSLESS_FLAC(
        label = "无损 FLAC",
        shortLabel = "无损",
        examples = "16bit / 44.1kHz 无损",
    ),
    STANDARD_STEREO(
        label = "高品质 / 标准",
        shortLabel = "320k/标准",
        examples = "HQ 320k · 标准 128k",
    ),
}

/** 单条路由规则的可选处理方案。 */
enum class SpatialSchemeMode(
    val label: String,
    val shortLabel: String,
    val description: String,
) {
    NATIVE_PASSTHROUGH(
        label = "原生多声道直通",
        shortLabel = "原生直通",
        description = "保留原始 5.1 / 7.1.4 多声道离散输出，不做二次上混；立体声片源原声直出",
    ),
    SAF_NATIVE(
        label = "开源 SAF 引擎",
        shortLabel = "SAF",
        description = "Aalto SAF C11 · 133 带 afSTFT + 瞬态保护 + 格型全通退相关 + 3D VBAP",
    ),
    STFT_KOTLIN(
        label = "纯 Kotlin STFT",
        shortLabel = "STFT",
        description = "零 .so · 512 点 Hann 窗极坐标/ICC 分离 + 早期反射 + 95 Hz LR4 LFE",
    ),
    BYPASS(
        label = "关闭（原声直通）",
        shortLabel = "原声直通",
        description = "彻底关闭空间 DSP 染色，按原样直出（发烧听纯原声首选）",
    ),
    ;

    val isSpatialEngine: Boolean
        get() = this == SAF_NATIVE || this == STFT_KOTLIN
}

/** 单条音源分流 / 全局强制规则（引擎 + 声学风格 + 输出声道布局全独立）。 */
@Immutable
data class SpatialRouteRule(
    val mode: SpatialSchemeMode,
    val layout: SpatialLayout = SpatialLayout.AUTO,
    val profile: SpatialProfile = SpatialProfile.CINEMA,
) {
    fun summaryText(): String = when (mode) {
        SpatialSchemeMode.BYPASS -> "原声直通"
        SpatialSchemeMode.NATIVE_PASSTHROUGH -> "原生直通 · ${layout.shortLabel}"
        SpatialSchemeMode.SAF_NATIVE, SpatialSchemeMode.STFT_KOTLIN ->
            "${mode.shortLabel} · ${profile.label} · ${layout.shortLabel}"
    }
}

/** 最终生效的空间路由决策（CarPlaybackEngine / NativeVorbisAudioRenderer / CarSpatialAudioProcessor 共享单一真相）。 */
@Immutable
data class ResolvedSpatialDecision(
    val routingMode: SpatialRoutingMode,
    val sourceCategory: SpatialSourceCategory,
    val selectedRule: SpatialRouteRule,
    val effectiveMode: SpatialSchemeMode,
    val resolvedLayout: SpatialLayout,
    val effectiveProfile: SpatialProfile,
    val isForcedDownmixReupmix: Boolean,
) {
    val activeEngineType: SpatialEngineType
        get() = if (effectiveMode == SpatialSchemeMode.SAF_NATIVE) {
            SpatialEngineType.SAF_NATIVE
        } else {
            SpatialEngineType.STFT_KOTLIN
        }

    /** 决定 NativeVorbisAudioRenderer 解码 12 声道 Q003 时应输出几声道。 */
    fun vorbisMaxOutputChannels(capability: SpatialCapabilityReport): Int {
        // 规则要求进入 SAF / STFT 时，先由 Vorbis 解码器高质量 ITU 7.1.4→2.0 下混再送引擎重算
        if (effectiveMode.isSpatialEngine) return 2
        // BYPASS 下彻底按硬件实际支持的最大声道直出，避免残留旧布局影响
        if (effectiveMode == SpatialSchemeMode.BYPASS) {
            return capability.maxDiscreteLayout.channelCount.coerceAtLeast(2)
        }
        return when {
            selectedRule.layout.isDiscreteMultichannel -> selectedRule.layout.channelCount
            selectedRule.layout == SpatialLayout.STEREO_SPATIAL -> 2
            else -> capability.maxDiscreteLayout.channelCount.coerceAtLeast(2)
        }
    }

    /** 右侧播放栏紧凑胶囊文案。 */
    fun compactBadgeText(): String {
        val prefix = routingMode.shortLabel
        return when {
            effectiveMode == SpatialSchemeMode.BYPASS -> "$prefix·原声直通"
            effectiveMode == SpatialSchemeMode.NATIVE_PASSTHROUGH -> {
                if (sourceCategory.isNativeMultichannel) {
                    if (resolvedLayout.isDiscreteMultichannel) {
                        "$prefix·原生${resolvedLayout.shortLabel}"
                    } else {
                        "$prefix·原生多声道"
                    }
                } else {
                    "$prefix·原声直通"
                }
            }
            isForcedDownmixReupmix -> "$prefix·${effectiveMode.shortLabel}重算·${resolvedLayout.shortLabel}"
            else -> "$prefix·${effectiveMode.shortLabel}·${resolvedLayout.shortLabel}"
        }
    }

    /** 播放器简洁路由标签（如 `SAF·7.1.2` / `STFT·7.1.2` / `原生 5.1` / `原声直通`，不重复前缀音质/来源）。 */
    fun playerRouteShortText(isBypassAudition: Boolean = false): String {
        if (isBypassAudition) return "对比原声"
        val layoutShort = if (resolvedLayout == SpatialLayout.STEREO_SPATIAL) "2.0" else resolvedLayout.shortLabel
        return when {
            effectiveMode == SpatialSchemeMode.BYPASS -> "原声直通"
            effectiveMode == SpatialSchemeMode.NATIVE_PASSTHROUGH -> {
                if (sourceCategory.isNativeMultichannel) {
                    if (resolvedLayout.isDiscreteMultichannel) "原生 $layoutShort" else "原生多声道"
                } else {
                    "原声直通"
                }
            }
            else -> "${effectiveMode.shortLabel}·$layoutShort"
        }
    }

    /** 兼容保留，统一返回简洁路由标签（去除冗余 `母带 →` 前缀）。 */
    fun playerRouteDetailedText(isBypassAudition: Boolean = false): String =
        playerRouteShortText(isBypassAudition)

    /** 完整路由命中说明（全景声页 & 播放提示）。 */
    fun routeSummaryText(): String {
        val modeTag = if (routingMode == SpatialRoutingMode.FORCE_LOCK) "强制锁定" else "智能分流"
        val actionText = when {
            effectiveMode == SpatialSchemeMode.BYPASS -> "关闭 DSP · 原声直通"
            effectiveMode == SpatialSchemeMode.NATIVE_PASSTHROUGH -> {
                if (sourceCategory.isNativeMultichannel) {
                    val chHint = if (resolvedLayout.isDiscreteMultichannel) resolvedLayout.label else "按本机硬件直出"
                    "原生多声道直通（$chHint）"
                } else {
                    "立体声原声直通（不二次上混）"
                }
            }
            isForcedDownmixReupmix ->
                "多声道下混重算 → ${effectiveMode.label} · ${effectiveProfile.label} · ${resolvedLayout.label}"
            else ->
                "${effectiveMode.label} · ${effectiveProfile.label} · ${resolvedLayout.label}"
        }
        return "[$modeTag] ${sourceCategory.label} → $actionText"
    }
}

/** 可持久化的空间音频与 7 类音源分流配置（领克默认 SAF 7.1.2，普通手机/平板默认原声直通）。 */
@Immutable
data class SpatialConfig(
    val routingMode: SpatialRoutingMode = SpatialRoutingMode.SMART_SPLIT,
    val multichannelRule: SpatialRouteRule = SpatialRouteRule(
        mode = SpatialSchemeMode.NATIVE_PASSTHROUGH,
        layout = SpatialLayout.AUTO,
        profile = SpatialProfile.STUDIO,
    ),
    val dolbyRule: SpatialRouteRule = SpatialRouteRule(
        mode = SpatialSchemeMode.NATIVE_PASSTHROUGH,
        layout = SpatialLayout.AUTO,
        profile = SpatialProfile.STUDIO,
    ),
    val hiResMasterRule: SpatialRouteRule = SpatialRouteRule(
        mode = SpatialSchemeMode.BYPASS,
        layout = SpatialLayout.AUTO,
        profile = SpatialProfile.STUDIO,
    ),
    val hiResAudioRule: SpatialRouteRule = SpatialRouteRule(
        mode = SpatialSchemeMode.BYPASS,
        layout = SpatialLayout.AUTO,
        profile = SpatialProfile.STUDIO,
    ),
    val atmosStereoRule: SpatialRouteRule = SpatialRouteRule(
        mode = SpatialSchemeMode.BYPASS,
        layout = SpatialLayout.AUTO,
        profile = SpatialProfile.STUDIO,
    ),
    val losslessFlacRule: SpatialRouteRule = SpatialRouteRule(
        mode = SpatialSchemeMode.BYPASS,
        layout = SpatialLayout.AUTO,
        profile = SpatialProfile.STUDIO,
    ),
    val standardStereoRule: SpatialRouteRule = SpatialRouteRule(
        mode = SpatialSchemeMode.BYPASS,
        layout = SpatialLayout.AUTO,
        profile = SpatialProfile.STUDIO,
    ),
    val forceRule: SpatialRouteRule = SpatialRouteRule(
        mode = SpatialSchemeMode.SAF_NATIVE,
        layout = SpatialLayout.AUTO,
        profile = SpatialProfile.STUDIO,
    ),
    // 兼容底层引擎读取的当前声学风格（由 CarSpatialAudioProcessor 按决策覆盖）与全局 4 项声场微调滑块
    val engine: SpatialEngineType = SpatialEngineType.SAF_NATIVE,
    val layout: SpatialLayout = SpatialLayout.AUTO,
    val profile: SpatialProfile = SpatialProfile.STUDIO,
    val vocalPercent: Int = 100,
    val surroundPercent: Int = 100,
    val skyPercent: Int = 100,
    val lfeBoostDb: Float = 0.0f,
    /** 开源 SAF 引擎输出音量对齐补偿（dB，范围 -18.0 ~ +6.0，用于在限幅前拉齐与原声直通的响度差）。 */
    val safOutputGainDb: Float = DEFAULT_SAF_OUTPUT_GAIN_DB,
    /** 纯 Kotlin STFT 引擎输出音量对齐补偿（dB，范围 -18.0 ~ +6.0，用于在限幅前拉齐与原声直通的响度差）。 */
    val stftOutputGainDb: Float = DEFAULT_STFT_OUTPUT_GAIN_DB,
    /** 手动选择的车型 ID（空串 = 自动按硬件指纹识别）。 */
    val selectedVehicleId: String = "",
) {
    val isEnabled: Boolean
        get() = routingMode == SpatialRoutingMode.SMART_SPLIT || forceRule.mode != SpatialSchemeMode.BYPASS

    fun outputGainDbFor(mode: SpatialSchemeMode): Float = when (mode) {
        SpatialSchemeMode.SAF_NATIVE -> safOutputGainDb.coerceIn(MIN_OUTPUT_GAIN_DB, MAX_OUTPUT_GAIN_DB)
        SpatialSchemeMode.STFT_KOTLIN -> stftOutputGainDb.coerceIn(MIN_OUTPUT_GAIN_DB, MAX_OUTPUT_GAIN_DB)
        SpatialSchemeMode.NATIVE_PASSTHROUGH, SpatialSchemeMode.BYPASS -> 0.0f
    }

    fun outputGainDbFor(engineType: SpatialEngineType): Float = when (engineType) {
        SpatialEngineType.SAF_NATIVE -> safOutputGainDb.coerceIn(MIN_OUTPUT_GAIN_DB, MAX_OUTPUT_GAIN_DB)
        SpatialEngineType.STFT_KOTLIN -> stftOutputGainDb.coerceIn(MIN_OUTPUT_GAIN_DB, MAX_OUTPUT_GAIN_DB)
    }

    fun ruleFor(category: SpatialSourceCategory): SpatialRouteRule = when (category) {
        SpatialSourceCategory.NATIVE_MULTICHANNEL -> multichannelRule
        SpatialSourceCategory.DOLBY_ATMOS -> dolbyRule
        SpatialSourceCategory.HIRES_MASTER -> hiResMasterRule
        SpatialSourceCategory.HIRES_AUDIO -> hiResAudioRule
        SpatialSourceCategory.ATMOS_STEREO -> atmosStereoRule
        SpatialSourceCategory.LOSSLESS_FLAC -> losslessFlacRule
        SpatialSourceCategory.STANDARD_STEREO -> standardStereoRule
    }

    fun updateRuleFor(
        category: SpatialSourceCategory,
        transform: (SpatialRouteRule) -> SpatialRouteRule,
    ): SpatialConfig = when (category) {
        SpatialSourceCategory.NATIVE_MULTICHANNEL -> copy(multichannelRule = transform(multichannelRule))
        SpatialSourceCategory.DOLBY_ATMOS -> copy(dolbyRule = transform(dolbyRule))
        SpatialSourceCategory.HIRES_MASTER -> copy(hiResMasterRule = transform(hiResMasterRule))
        SpatialSourceCategory.HIRES_AUDIO -> copy(hiResAudioRule = transform(hiResAudioRule))
        SpatialSourceCategory.ATMOS_STEREO -> copy(atmosStereoRule = transform(atmosStereoRule))
        SpatialSourceCategory.LOSSLESS_FLAC -> copy(losslessFlacRule = transform(losslessFlacRule))
        SpatialSourceCategory.STANDARD_STEREO -> copy(standardStereoRule = transform(standardStereoRule))
    }

    /** 将指定规则一键同步应用到全部 7 类音源（非多声道音源遇到原生直通时优雅转为关闭直通）。 */
    fun applyRuleToAllCategories(rule: SpatialRouteRule): SpatialConfig {
        val stereoRule = if (rule.mode == SpatialSchemeMode.NATIVE_PASSTHROUGH) {
            rule.copy(mode = SpatialSchemeMode.BYPASS)
        } else {
            rule
        }
        return copy(
            multichannelRule = rule,
            dolbyRule = rule,
            hiResMasterRule = stereoRule,
            hiResAudioRule = stereoRule,
            atmosStereoRule = stereoRule,
            losslessFlacRule = stereoRule,
            standardStereoRule = stereoRule,
        )
    }

    /** 根据当前音源与本机硬件能力，计算出唯一确定的路由执行决策。 */
    fun resolve(
        source: SpatialSourceCategory,
        capability: SpatialCapabilityReport,
    ): ResolvedSpatialDecision {
        val rawRule = if (routingMode == SpatialRoutingMode.FORCE_LOCK) forceRule else ruleFor(source)

        // 若规则选了 SAF 但 .so 不可用，优雅降级为纯 Kotlin STFT
        val effectiveMode = when {
            rawRule.mode == SpatialSchemeMode.SAF_NATIVE && !SafNativeEngine.isAvailable ->
                SpatialSchemeMode.STFT_KOTLIN
            rawRule.mode.isSpatialEngine && rawRule.layout == SpatialLayout.OFF ->
                SpatialSchemeMode.BYPASS
            else -> rawRule.mode
        }

        val resolvedLayout = when (effectiveMode) {
            SpatialSchemeMode.BYPASS -> SpatialLayout.OFF
            SpatialSchemeMode.NATIVE_PASSTHROUGH -> {
                if (rawRule.layout == SpatialLayout.OFF) SpatialLayout.OFF
                else SpatialDeviceProbe.resolveTargetLayout(rawRule.layout, capability)
            }
            SpatialSchemeMode.SAF_NATIVE, SpatialSchemeMode.STFT_KOTLIN -> {
                val desired = if (rawRule.layout == SpatialLayout.OFF) SpatialLayout.AUTO else rawRule.layout
                SpatialDeviceProbe.resolveTargetLayout(desired, capability)
            }
        }

        val isForcedReupmix = source.isNativeMultichannel && effectiveMode.isSpatialEngine

        return ResolvedSpatialDecision(
            routingMode = routingMode,
            sourceCategory = source,
            selectedRule = rawRule,
            effectiveMode = effectiveMode,
            resolvedLayout = resolvedLayout,
            effectiveProfile = rawRule.profile,
            isForcedDownmixReupmix = isForcedReupmix,
        )
    }

    companion object {
        const val MIN_OUTPUT_GAIN_DB: Float = -18.0f
        const val MAX_OUTPUT_GAIN_DB: Float = 6.0f
        const val DEFAULT_SAF_OUTPUT_GAIN_DB: Float = -9.0f
        const val DEFAULT_STFT_OUTPUT_GAIN_DB: Float = -12.0f

        /** 领克车机出厂默认：全部 7 类音源统一使用 开源 SAF + 7.1.2 全景声 + 原声还原。 */
        fun defaultForLynk(selectedVehicleId: String = ""): SpatialConfig {
            val lynkRule = SpatialRouteRule(
                mode = SpatialSchemeMode.SAF_NATIVE,
                layout = SpatialLayout.SURROUND_7_1_2,
                profile = SpatialProfile.STUDIO,
            )
            return SpatialConfig(
                routingMode = SpatialRoutingMode.SMART_SPLIT,
                multichannelRule = lynkRule,
                dolbyRule = lynkRule,
                hiResMasterRule = lynkRule,
                hiResAudioRule = lynkRule,
                atmosStereoRule = lynkRule,
                losslessFlacRule = lynkRule,
                standardStereoRule = lynkRule,
                forceRule = lynkRule,
                engine = SpatialEngineType.SAF_NATIVE,
                layout = SpatialLayout.SURROUND_7_1_2,
                profile = SpatialProfile.STUDIO,
                vocalPercent = 100,
                surroundPercent = 100,
                skyPercent = 100,
                lfeBoostDb = 0.0f,
                safOutputGainDb = DEFAULT_SAF_OUTPUT_GAIN_DB,
                stftOutputGainDb = DEFAULT_STFT_OUTPUT_GAIN_DB,
                selectedVehicleId = selectedVehicleId,
            )
        }

        /** 判断当前运行设备（或手动选定车型）是否属于领克车机。 */
        fun isLynkDevice(
            detectedVehicleId: String = VehicleProfileRegistry.detectVehicleId(),
            selectedVehicleId: String = "",
        ): Boolean = if (selectedVehicleId.isNotBlank()) {
            selectedVehicleId.startsWith("lynk")
        } else {
            detectedVehicleId.startsWith("lynk") || VehicleProfileRegistry.isLynkDeviceFingerprint()
        }

        /** 按当前运行硬件返回出厂默认：领克默认 SAF + 7.1.2 + 原声还原，普通手机/平板保持原声直通安全默认。 */
        fun defaultForDevice(
            detectedVehicleId: String = VehicleProfileRegistry.detectVehicleId(),
            selectedVehicleId: String = "",
        ): SpatialConfig = if (isLynkDevice(detectedVehicleId, selectedVehicleId)) {
            defaultForLynk(selectedVehicleId = selectedVehicleId)
        } else {
            SpatialConfig(selectedVehicleId = selectedVehicleId)
        }

        /** 原声保真（默认）：多声道原生直通 · 母带与常规纯原声零染色直通。 */
        fun presetAudiophile(base: SpatialConfig = SpatialConfig()): SpatialConfig = base.copy(
            routingMode = SpatialRoutingMode.SMART_SPLIT,
            multichannelRule = SpatialRouteRule(SpatialSchemeMode.NATIVE_PASSTHROUGH, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            dolbyRule = SpatialRouteRule(SpatialSchemeMode.NATIVE_PASSTHROUGH, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            hiResMasterRule = SpatialRouteRule(SpatialSchemeMode.BYPASS, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            hiResAudioRule = SpatialRouteRule(SpatialSchemeMode.BYPASS, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            atmosStereoRule = SpatialRouteRule(SpatialSchemeMode.BYPASS, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            losslessFlacRule = SpatialRouteRule(SpatialSchemeMode.BYPASS, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            standardStereoRule = SpatialRouteRule(SpatialSchemeMode.BYPASS, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            vocalPercent = 100,
            surroundPercent = 100,
            skyPercent = 100,
            lfeBoostDb = 0.0f,
        )

        /** 影院环绕分流：多声道原生直通 · 母带/Hi-Res 保持原声直通 · 无损与常规立体声走 SAF 影院环绕。 */
        fun presetBalanced(base: SpatialConfig = SpatialConfig()): SpatialConfig = base.copy(
            routingMode = SpatialRoutingMode.SMART_SPLIT,
            multichannelRule = SpatialRouteRule(SpatialSchemeMode.NATIVE_PASSTHROUGH, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            dolbyRule = SpatialRouteRule(SpatialSchemeMode.NATIVE_PASSTHROUGH, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            hiResMasterRule = SpatialRouteRule(SpatialSchemeMode.BYPASS, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            hiResAudioRule = SpatialRouteRule(SpatialSchemeMode.BYPASS, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            atmosStereoRule = SpatialRouteRule(SpatialSchemeMode.BYPASS, SpatialLayout.AUTO, SpatialProfile.STUDIO),
            losslessFlacRule = SpatialRouteRule(SpatialSchemeMode.SAF_NATIVE, SpatialLayout.AUTO, SpatialProfile.CINEMA),
            standardStereoRule = SpatialRouteRule(SpatialSchemeMode.SAF_NATIVE, SpatialLayout.AUTO, SpatialProfile.CINEMA),
        )

        /** 主驾分流：多声道原生直通 · 其余全部走 SAF 主驾专享。 */
        fun presetDriverFocus(base: SpatialConfig = SpatialConfig()): SpatialConfig = base.copy(
            routingMode = SpatialRoutingMode.SMART_SPLIT,
            multichannelRule = SpatialRouteRule(SpatialSchemeMode.NATIVE_PASSTHROUGH, SpatialLayout.AUTO, SpatialProfile.DRIVER),
            dolbyRule = SpatialRouteRule(SpatialSchemeMode.NATIVE_PASSTHROUGH, SpatialLayout.AUTO, SpatialProfile.DRIVER),
            hiResMasterRule = SpatialRouteRule(SpatialSchemeMode.SAF_NATIVE, SpatialLayout.AUTO, SpatialProfile.DRIVER),
            hiResAudioRule = SpatialRouteRule(SpatialSchemeMode.SAF_NATIVE, SpatialLayout.AUTO, SpatialProfile.DRIVER),
            atmosStereoRule = SpatialRouteRule(SpatialSchemeMode.SAF_NATIVE, SpatialLayout.AUTO, SpatialProfile.DRIVER),
            losslessFlacRule = SpatialRouteRule(SpatialSchemeMode.SAF_NATIVE, SpatialLayout.AUTO, SpatialProfile.DRIVER),
            standardStereoRule = SpatialRouteRule(SpatialSchemeMode.SAF_NATIVE, SpatialLayout.AUTO, SpatialProfile.DRIVER),
        )
    }
}

/** 车机/设备多声道硬件能力探测报告（含精确车型识别、专属总线目标与 JSON 诊断报告）。 */
@Immutable
data class SpatialCapabilityReport(
    val deviceModel: String,
    val vehicleHint: String,
    val sdkInt: Int,
    val maxDiscreteLayout: SpatialLayout,
    val supportedLayouts: List<SpatialLayout>,
    val spatializerStatus: String,
    val outputDevices: List<String>,
    val detectedVehicleId: String = "",
    val effectiveVehicle: VehicleProfile = VehicleProfileRegistry.defaultOtherProfile(),
    val isManualVehicleOverride: Boolean = false,
    val vehicleMismatchWarning: String = "",
    val preferredSpatialBusId: Int? = null,
    val preferredSpatialBusAddress: String = "",
    val preferredSpatialBusReason: String = "default-media",
    val preferredBusEncoding: Int = AudioFormat.ENCODING_PCM_16BIT,
    val preferredBusReportedMasks: Set<Int> = emptySet(),
    val preferredBusProductName: String = "",
    val preferredBusSampleRates: List<Int> = emptyList(),
    val preferredBusMaxChannels: Int = 0,
    val hardwareFingerprintSummary: String = "",
    val nativeTransportLayouts: List<SpatialLayout> = emptyList(),
    val diagnosticReportJson: String = "",
    val isProbeCompleted: Boolean = true,
    val verifiedPcm16Multichannel: Boolean = false,
) {
    /**
     * 为请求的离散多声道布局挑选目标总线实际支持的「最小物理传输布局」（对标吉听 y1.c()）：
     * - 例如 26 款领克 `BUS21_DOLBY` 仅上报 `7.1.4 (0xB58FC)` 时，请求 `5.1` / `7.1` / `5.1.4` 将自动封装进 `7.1.4` 物理流；
     * - 若总线直接上报了该布局掩码（如 23/25 款 SE1000 `bus3_system_sound_out` 上报 `7.1.2 (0x3018FC)`），直接原样传输；
     * - 若总线未上报任何掩码集合（空集合），按请求布局原样传输。
     */
    fun resolveTransportLayout(requested: SpatialLayout): SpatialLayout {
        if (!requested.isDiscreteMultichannel || preferredBusReportedMasks.isEmpty()) {
            return requested
        }
        if (requested.channelMask in preferredBusReportedMasks) {
            return requested
        }
        val candidates = listOf(
            SpatialLayout.SURROUND_5_1,
            SpatialLayout.SURROUND_5_1_2,
            SpatialLayout.SURROUND_7_1,
            SpatialLayout.SURROUND_5_1_4,
            SpatialLayout.SURROUND_7_1_2,
            SpatialLayout.SURROUND_7_1_4,
        )
        return candidates
            .filter { cand ->
                cand.channelMask in preferredBusReportedMasks &&
                    cand.speakers.containsAll(requested.speakers)
            }
            .minByOrNull { it.channelCount }
            ?: requested
    }
}
