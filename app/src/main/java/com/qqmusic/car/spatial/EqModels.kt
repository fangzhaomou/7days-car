package com.qqmusic.car.spatial

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** 调音台工作模式：图形 10 段（参考 Rhythm，车机盲操友好）↔ 专业参量 PEQ（参考 ZLEqualizer / Pro-Q）。 */
enum class EqMode(val label: String, val shortLabel: String) {
    GRAPHIC_10("图形 10 段", "图形 EQ"),
    PARAMETRIC("专业参量 PEQ", "参量 PEQ"),
}

/** 二阶 IIR 滤波器类型（code 与 qqcar_eq_engine.h 严格一一对应）。 */
enum class EqFilterType(
    val code: Int,
    val label: String,
    val shortLabel: String,
    val apoCode: String,
    val defaultQ: Float,
    val usesGain: Boolean = true,
    val plainHint: String = "",
) {
    PEAK(0, "峰值 Peak", "PK", "PK", defaultQ = 1.41f, usesGain = true, plainHint = "单点鼓起或凹陷：最常用，适合精准提亮人声或切掉某频点嗡嗡共振"),
    LOW_SHELF(1, "低架 LowShelf", "LS", "LSC", defaultQ = 0.71f, usesGain = true, plainHint = "低音整片抬起或压低：改变该频率以下的整体低音量感"),
    HIGH_SHELF(2, "高架 HighShelf", "HS", "HSC", defaultQ = 0.71f, usesGain = true, plainHint = "高音整片抬起或压低：改变该频率以上的整体明亮度和空气感"),
    HIGH_PASS(3, "高通 HPF", "HP", "HPQ", defaultQ = 0.71f, usesGain = false, plainHint = "一刀切掉超低频：如 40~60Hz，可滤除行驶路噪与门板共振轰鸣"),
    LOW_PASS(4, "低通 LPF", "LP", "LPQ", defaultQ = 0.71f, usesGain = false, plainHint = "一刀切掉极高频：可柔化尖锐刺耳的毛刺声"),
    ;

    companion object {
        fun fromCode(code: Int): EqFilterType = entries.firstOrNull { it.code == code } ?: PEAK
    }
}

/** 单个参量/图形均衡器频段。 */
@Immutable
data class EqBand(
    val id: Int,
    val enabled: Boolean = true,
    val filterType: EqFilterType = EqFilterType.PEAK,
    val freqHz: Float = 1000f,
    val gainDb: Float = 0f,
    val q: Float = 1.41f,
) {
    fun sanitized(): EqBand = copy(
        freqHz = freqHz.coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ),
        gainDb = if (filterType.usesGain) gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB) else 0f,
        q = q.coerceIn(MIN_Q, MAX_Q),
    )

    companion object {
        const val MIN_FREQ_HZ = 20f
        const val MAX_FREQ_HZ = 20_000f
        const val MIN_GAIN_DB = -15f
        const val MAX_GAIN_DB = 15f
        const val GEQ_MIN_GAIN_DB = -12f
        const val GEQ_MAX_GAIN_DB = 12f
        const val MIN_Q = 0.20f
        const val MAX_Q = 12.0f
    }
}

/** EQ 预设（支持 8 套内置车载声学预设 + 用户自定义存档 + REW/AutoEQ 导入存档）。 */
@Immutable
data class EqPreset(
    val id: String,
    val name: String,
    val description: String = "",
    val mode: EqMode = EqMode.GRAPHIC_10,
    val preampDb: Float = 0f,
    val autoPreamp: Boolean = true,
    val geqGainsDb: List<Float> = EqConfig.FLAT_GEQ_GAINS,
    val peqBands: List<EqBand> = emptyList(),
    val isBuiltIn: Boolean = false,
)

/**
 * 单个 QQ 音乐官方 `song.genre` 数字编码的独立定义（彻底去粗归类，每个编码独立拥有专属推荐预设与自定义映射权）。
 */
@Immutable
data class EqGenreSpec(
    val code: Int,
    val zhName: String,
    val enName: String,
    val defaultPresetId: String,
    val referenceNote: String = "",
) {
    val displayName: String
        get() = if (enName.isNotBlank() && !zhName.contains(enName, ignoreCase = true)) {
            "$zhName ($enName)"
        } else {
            zhName
        }

    val key: String
        get() = code.toString()
}

/** 单曲流派识别结果（0ms 本地直接由 QQ 音乐列表自带 `song.genre` 数字编码解析，零额外网络请求）。 */
@Immutable
data class SongGenreInfo(
    val songMid: String,
    val genreCode: Int = 0,
    val zhName: String = "未标注",
    val enName: String = "",
) {
    val displayTag: String
        get() = when {
            genreCode <= 0 -> "未标注 (#0)"
            enName.isNotBlank() && !zhName.contains(enName, ignoreCase = true) -> "#$genreCode $zhName ($enName)"
            else -> "#$genreCode $zhName"
        }
}

/**
 * QQ 音乐单曲 `song.genre` 官方数字编码全量字典（零归类、零网络请求）：
 * - 全部 29 项经实测 QQ 音乐全站榜单与全流派歌手库一一核验，每个编码独立绑定开源 ISO-10 / Apple CoreAudio / VLC 推荐预设；
 * - 遇到表外新编码（如未来新增 `#72`）仍保留原始编号，用户可在映射页直接为该编号绑定任意内置或自定义预设。
 */
object EqGenreResolver {
    val KNOWN_GENRE_SPECS: List<EqGenreSpec> = listOf(
        EqGenreSpec(1, "流行", "Pop", "pop_vocal", "标准流行人声（参考 ISO-10 Pop）"),
        EqGenreSpec(36, "摇滚", "Rock", "rock_live", "摇滚现场张力（参考 Apple/ISO Rock）"),
        EqGenreSpec(28, "重金属", "Metal", "genre_metal", "紧凑双踩与挖中频吉他锋芒（ISO Metal）"),
        EqGenreSpec(50, "另类独立", "Alternative", "genre_alternative", "独立乐队层次与空间感（ISO Alternative）"),
        EqGenreSpec(34, "说唱嘻哈", "Rap/Hip Hop", "genre_hiphop", "808 次低音与清晰吐字（Apple/ISO Hip-Hop）"),
        EqGenreSpec(22, "电子电音", "Electronica", "genre_electronic", "V 型深潜低频+合成器空气感（Apple Electronic）"),
        EqGenreSpec(20, "热力舞曲", "Dance", "genre_dance", "俱乐部底鼓律动（Apple/VLC Dance）"),
        EqGenreSpec(46, "放克", "Funk", "genre_funk", "Slap 贝斯弹跳与铜管切分（ISO Funk）"),
        EqGenreSpec(33, "节奏布鲁斯", "R&B", "genre_rnb", "丝滑低音线条+丝绒人声（Apple/ISO R&B）"),
        EqGenreSpec(3, "爵士", "Jazz", "jazz_warm", "醇厚贝斯与温润萨克斯（Apple/ISO Jazz）"),
        EqGenreSpec(15, "布鲁斯蓝调", "Blues", "genre_blues", "老管箱中低频质感与柔和齿音（ISO Blues）"),
        EqGenreSpec(23, "民谣", "Folk", "genre_folk", "清澈拨弦与叙事人声（ISO Folk）"),
        EqGenreSpec(19, "乡村", "Country", "genre_country", "明亮木吉他与靠前人声（ISO Country）"),
        EqGenreSpec(58, "唱作人不插电", "Singer Songwriter", "genre_acoustic", "原声箱体共鸣与呼吸感（Apple Acoustic）"),
        EqGenreSpec(2, "古典", "Classical", "classical_hall", "宽广厅堂弦乐与低音提琴（Apple Classical）"),
        EqGenreSpec(21, "轻音乐", "Easy Listening", "genre_easy_listening", "温润柔化耐听曲线（VLC Soft / Easy）"),
        EqGenreSpec(31, "新世纪", "New Age", "genre_new_age", "空灵氛围铺底与飘逸高频（ISO New Age）"),
        EqGenreSpec(65, "禅意轻音", "Zen", "genre_zen", "静谧中频与柔和余韵"),
        EqGenreSpec(66, "纯音乐器乐", "Instrumental", "genre_instrumental", "均衡还原各乐器泛音细节"),
        EqGenreSpec(37, "影视原声", "Soundtrack", "genre_soundtrack", "大动态影院气势与弦乐延展"),
        EqGenreSpec(51, "动漫 ACG", "Animation", "genre_animation", "清亮女声与疾走电吉他节奏"),
        EqGenreSpec(70, "国风 / 古风", "Guofeng", "genre_guofeng", "突显古筝琵琶笛箫清越线条"),
        EqGenreSpec(27, "拉丁", "Latin", "genre_latin", "康加打击乐与明亮铜管（Apple/ISO Latin）"),
        EqGenreSpec(39, "世界音乐", "World Music", "genre_world", "兼顾民族鼓点与特色弹拨乐"),
        EqGenreSpec(25, "节日欢庆", "Holiday", "genre_holiday", "明亮温暖合家欢声场"),
        EqGenreSpec(16, "儿歌", "Children", "genre_children", "护耳中频人声，收敛轰头低频与刺耳高频"),
        EqGenreSpec(12, "其他流派", "Other", EqConfig.PRESET_KEEP_CURRENT_ID, "默认保持手调曲线，可自由指定"),
        EqGenreSpec(29, "综合流派", "Miscellaneous", EqConfig.PRESET_KEEP_CURRENT_ID, "默认保持手调曲线，可自由指定"),
        EqGenreSpec(0, "未标注 / 无编码", "Unlabeled", EqConfig.PRESET_KEEP_CURRENT_ID, "曲目无编码时的默认兜底方案"),
    )

    private val SPEC_BY_CODE: Map<Int, EqGenreSpec> = KNOWN_GENRE_SPECS.associateBy { it.code }

    fun specForCode(code: Int): EqGenreSpec? = SPEC_BY_CODE[code]

    fun defaultPresetIdForCode(code: Int): String =
        SPEC_BY_CODE[code]?.defaultPresetId ?: EqConfig.PRESET_KEEP_CURRENT_ID

    /** 0ms 本地解析歌曲列表自带的 `genre` 整数编码（零网络请求、断网/离线缓存同样可用）。 */
    fun fromGenreCode(songMid: String, genreCode: Int): SongGenreInfo {
        val safeCode = genreCode.coerceAtLeast(0)
        val spec = SPEC_BY_CODE[safeCode]
        if (spec != null) {
            return SongGenreInfo(
                songMid = songMid,
                genreCode = safeCode,
                zhName = spec.zhName,
                enName = spec.enName,
            )
        }
        return SongGenreInfo(
            songMid = songMid,
            genreCode = safeCode,
            zhName = "自定义编码 #$safeCode",
            enName = "",
        )
    }
}

/** 运行时按曲风解析后的无损生效结果（绝不改写用户原始手调配置）。 */
@Immutable
data class EqGenreResolution(
    val effectiveConfig: EqConfig,
    val genre: SongGenreInfo?,
    val appliedPreset: EqPreset?,
    val isAutoOverridden: Boolean,
)

/** 播放页与声学状态条共用的轻量实时徽标快照（在「母带」旁展示当前音乐风格与实际生效均衡器）。 */
@Immutable
data class EqLiveBadgeState(
    val genreShortLabel: String = "",
    val eqShortLabel: String = "EQ·原声",
    val isAutoGenreApplied: Boolean = false,
    val isEqActive: Boolean = false,
    val isBypassAudition: Boolean = false,
)

/** 用户点击「保存」时留存的调音基线快照（持久化保存，供「重置 → 恢复上次保存」一键回退）。 */
@Immutable
data class EqSavedSnapshot(
    val mode: EqMode = EqMode.GRAPHIC_10,
    val preampDb: Float = 0f,
    val autoPreamp: Boolean = true,
    val activeGeqPresetId: String = EqConfig.PRESET_FLAT_ID,
    val activePeqPresetId: String = EqConfig.PRESET_CUSTOM_ID,
    val geqGainsDb: List<Float> = EqConfig.FLAT_GEQ_GAINS,
    val peqBands: List<EqBand> = EqConfig.defaultPeqBands(),
    val savedAtMs: Long = 0L,
)

/** 全局可持久化 EQ 与独立 ISO 226 参考等响度补偿配置（QQ 音乐与无线 CarPlay 媒体音频共用）。 */
@Immutable
data class EqConfig(
    val enabled: Boolean = false,
    val mode: EqMode = EqMode.GRAPHIC_10,
    val preampDb: Float = 0f,
    val autoPreamp: Boolean = true,
    /** 独立开关的 ISO 226 参考等响度补偿（默认关闭，手动强度控制，不强依赖主 EQ 开关）。 */
    val loudnessEnabled: Boolean = false,
    /** 参考等响度补偿强度（10..100%，默认 50%：约 +4.2 dB @ 95Hz 低架 + 1.3 dB @ 9.5kHz 高架）。 */
    val loudnessStrengthPercent: Int = 50,
    /** 独立开关的曲目级固定音量均衡（ReplayGain / EBU R128，默认关闭，不改变高低音与曲内动态起伏）。 */
    val volumeBalanceEnabled: Boolean = false,
    /** 曲目级音量均衡目标响度（默认 -14.0 LUFS，支持 -16 / -14 / -12 LUFS）。 */
    val volumeBalanceTargetLufs: Float = DEFAULT_VOLUME_BALANCE_TARGET_LUFS,
    /** 无线 CarPlay 媒体音频同步联动本套 EQ 与等响度补偿（导航/通话/Siri 通道永不介入）。 */
    val applyToCarPlayMedia: Boolean = true,
    /** GEQ 模式独立记录的预设标识（解决 P2-11 切换模式预设高亮错乱）。 */
    val activeGeqPresetId: String = PRESET_FLAT_ID,
    /** PEQ 模式独立记录的预设标识。 */
    val activePeqPresetId: String = PRESET_CUSTOM_ID,
    /** 标准 ISO 10 段图形 EQ 增益（31, 62, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz）。 */
    val geqGainsDb: List<Float> = FLAT_GEQ_GAINS,
    /** 专业参量 PEQ 频段列表（默认 10 段，最多支持 16 段，独立保留不与 GEQ 互相覆盖）。 */
    val peqBands: List<EqBand> = defaultPeqBands(),
    /** 用户自定义保存的预设列表（最多 12 套，满额时由 UI 显式提示不静默覆盖）。 */
    val customPresets: List<EqPreset> = emptyList(),
    /** 用户主动保存的「上次保存」快照（用于重置时选择「恢复上次保存」或「重置归 0」）。 */
    val savedSnapshot: EqSavedSnapshot? = null,
    /** 智能曲风 EQ 独立开关（默认关闭；开启后自动按 QQ 音乐当前歌曲流派无损匹配对应预设，不覆盖手工曲线）。 */
    val autoGenreEnabled: Boolean = false,
    /** 用户自定义的「曲风分类 -> 预设 ID」映射覆盖（缺省使用各流派内置推荐预设；支持映射到自定义预设或保持手动曲线）。 */
    val genrePresetMap: Map<String, String> = emptyMap(),
) {
    /** 当前工作模式对应的活跃预设 ID。 */
    val activePresetId: String
        get() = if (mode == EqMode.GRAPHIC_10) activeGeqPresetId else activePeqPresetId

    /** 仅更新当前模式对应的预设 ID，保持另一模式预设高亮不受影响。 */
    fun withCurrentPresetId(presetId: String): EqConfig =
        if (mode == EqMode.GRAPHIC_10) copy(activeGeqPresetId = presetId) else copy(activePeqPresetId = presetId)

    /** 当前生效的滤波频段列表（供 UI 与解析导出展示；音频热路径直接零分配遍历底层数组）。 */
    fun activeBands(): List<EqBand> = when (mode) {
        EqMode.GRAPHIC_10 -> ISO_10_FREQS_HZ.mapIndexed { idx, freq ->
            EqBand(
                id = idx + 1,
                enabled = true,
                filterType = EqFilterType.PEAK,
                freqHz = freq,
                gainDb = geqGainsDb.getOrElse(idx) { 0f }.coerceIn(EqBand.GEQ_MIN_GAIN_DB, EqBand.GEQ_MAX_GAIN_DB),
                q = GEQ_STANDARD_Q,
            )
        }
        EqMode.PARAMETRIC -> peqBands.take(MAX_BANDS).map { it.sanitized() }
    }

    /** 是否有任意声学处理处于激活状态（主 EQ 开启、独立等响度开启或独立曲目音量均衡开启）。 */
    fun isAnyProcessingActive(): Boolean {
        if (volumeBalanceEnabled) return true
        if (loudnessEnabled && loudnessStrengthPercent > 0) return true
        if (!enabled) return false
        if (abs(preampDb) > 0.05f) return true
        return when (mode) {
            EqMode.GRAPHIC_10 -> geqGainsDb.any { abs(it) > 0.05f }
            EqMode.PARAMETRIC -> peqBands.any { b -> b.enabled && (!b.filterType.usesGain || abs(b.gainDb) > 0.05f) }
        }
    }

    /** 将当前 10 段图形 EQ 曲线复制到专业 PEQ 频段中并切换至 PEQ 精调。 */
    fun copyGeqIntoParametric(): EqConfig {
        val converted = ISO_10_FREQS_HZ.mapIndexed { idx, freq ->
            EqBand(
                id = idx + 1,
                enabled = true,
                filterType = EqFilterType.PEAK,
                freqHz = freq,
                gainDb = geqGainsDb.getOrElse(idx) { 0f }.coerceIn(EqBand.MIN_GAIN_DB, EqBand.MAX_GAIN_DB),
                q = GEQ_STANDARD_Q,
            )
        }
        return copy(
            mode = EqMode.PARAMETRIC,
            peqBands = converted,
            activePeqPresetId = PRESET_CUSTOM_ID,
        )
    }

    /**
     * 应用一套预设（严格遵循 GEQ / PEQ 独立保存与 autoPreamp 还原，解决 P1-13 & P1-14）：
     * - GEQ 预设仅更新 `geqGainsDb` 与 `activeGeqPresetId`，绝不覆盖用户的 `peqBands`；
     * - PEQ 预设仅更新 `peqBands` 与 `activePeqPresetId`，绝不覆盖用户的 `geqGainsDb`；
     * - 还原预设自身的 `preampDb` 与 `autoPreamp`，保留用户独立的等响度与 CarPlay 联动状态。
     */
    fun applyPreset(preset: EqPreset): EqConfig {
        val turnOn = preset.id != PRESET_FLAT_ID || enabled
        val safePreamp = preset.preampDb.coerceIn(MIN_PREAMP_DB, MAX_PREAMP_DB)
        return if (preset.mode == EqMode.GRAPHIC_10) {
            val normalizedGeq = List(10) { idx ->
                preset.geqGainsDb.getOrElse(idx) { 0f }.coerceIn(EqBand.GEQ_MIN_GAIN_DB, EqBand.GEQ_MAX_GAIN_DB)
            }
            copy(
                enabled = turnOn,
                mode = EqMode.GRAPHIC_10,
                preampDb = safePreamp,
                autoPreamp = preset.autoPreamp,
                activeGeqPresetId = preset.id,
                geqGainsDb = normalizedGeq,
            )
        } else {
            val nextPeq = if (preset.peqBands.isNotEmpty()) {
                preset.peqBands.take(MAX_BANDS).mapIndexed { i, b -> b.copy(id = i + 1).sanitized() }
            } else {
                defaultPeqBands()
            }
            copy(
                enabled = turnOn,
                mode = EqMode.PARAMETRIC,
                preampDb = safePreamp,
                autoPreamp = preset.autoPreamp,
                activePeqPresetId = preset.id,
                peqBands = nextPeq,
            )
        }
    }

    /** 仅重置当前工作模式（GEQ 或 PEQ）的曲线与前级，完整保留另一套模式曲线、独立等响度、自定义预设与上次保存快照（解决 P1-15）。 */
    fun resetCurrentMode(): EqConfig = when (mode) {
        EqMode.GRAPHIC_10 -> copy(
            preampDb = 0f,
            autoPreamp = true,
            activeGeqPresetId = PRESET_FLAT_ID,
            geqGainsDb = FLAT_GEQ_GAINS,
        )
        EqMode.PARAMETRIC -> copy(
            preampDb = 0f,
            autoPreamp = true,
            activePeqPresetId = PRESET_CUSTOM_ID,
            peqBands = defaultPeqBands(),
        )
    }

    /** 保存当前调音参数为「上次保存」快照，供后续重置时一键还原。 */
    fun captureSavedSnapshot(nowMs: Long = System.currentTimeMillis()): EqConfig = copy(
        savedSnapshot = EqSavedSnapshot(
            mode = mode,
            preampDb = preampDb.coerceIn(MIN_PREAMP_DB, MAX_PREAMP_DB),
            autoPreamp = autoPreamp,
            activeGeqPresetId = activeGeqPresetId,
            activePeqPresetId = activePeqPresetId,
            geqGainsDb = List(10) { idx ->
                geqGainsDb.getOrElse(idx) { 0f }.coerceIn(EqBand.GEQ_MIN_GAIN_DB, EqBand.GEQ_MAX_GAIN_DB)
            },
            peqBands = peqBands.take(MAX_BANDS).map { it.sanitized() },
            savedAtMs = nowMs,
        ),
    )

    /** 恢复至上次保存的调音快照（保留独立等响度、CarPlay 联动与自定义预设列表）。 */
    fun restoreSavedSnapshot(): EqConfig {
        val snap = savedSnapshot ?: return this
        val hasCurve = abs(snap.preampDb) > 0.05f ||
            when (snap.mode) {
                EqMode.GRAPHIC_10 -> snap.geqGainsDb.any { abs(it) > 0.05f }
                EqMode.PARAMETRIC -> snap.peqBands.any { b -> b.enabled && (!b.filterType.usesGain || abs(b.gainDb) > 0.05f) }
            }
        return copy(
            enabled = enabled || hasCurve,
            mode = snap.mode,
            preampDb = snap.preampDb.coerceIn(MIN_PREAMP_DB, MAX_PREAMP_DB),
            autoPreamp = snap.autoPreamp,
            activeGeqPresetId = snap.activeGeqPresetId,
            activePeqPresetId = snap.activePeqPresetId,
            geqGainsDb = List(10) { idx ->
                snap.geqGainsDb.getOrElse(idx) { 0f }.coerceIn(EqBand.GEQ_MIN_GAIN_DB, EqBand.GEQ_MAX_GAIN_DB)
            },
            peqBands = snap.peqBands.ifEmpty { defaultPeqBands() }.take(MAX_BANDS).map { it.sanitized() },
        )
    }

    /** 当前调音参数是否与「上次保存」快照不同（从未保存过时返回 true）。 */
    fun hasUnsavedChanges(): Boolean {
        val snap = savedSnapshot ?: return true
        if (mode != snap.mode || autoPreamp != snap.autoPreamp || abs(preampDb - snap.preampDb) > 0.05f) return true
        if (geqGainsDb.size != snap.geqGainsDb.size) return true
        for (i in geqGainsDb.indices) {
            if (abs(geqGainsDb[i] - snap.geqGainsDb[i]) > 0.05f) return true
        }
        if (peqBands.size != snap.peqBands.size) return true
        for (i in peqBands.indices) {
            val a = peqBands[i]
            val b = snap.peqBands[i]
            if (a.enabled != b.enabled || a.filterType != b.filterType ||
                abs(a.freqHz - b.freqHz) > 0.5f || abs(a.gainDb - b.gainDb) > 0.05f || abs(a.q - b.q) > 0.005f
            ) {
                return true
            }
        }
        return false
    }

    /** 查询某个 QQ 音乐独立 `genre` 编码的目标预设 ID（`PRESET_KEEP_CURRENT_ID` 表示保持用户手动曲线）。 */
    fun presetIdForGenreCode(genreCode: Int): String {
        val safeCode = genreCode.coerceAtLeast(0)
        val key = safeCode.toString()
        return genrePresetMap[key]?.takeIf { it.isNotBlank() }
            ?: EqGenreResolver.defaultPresetIdForCode(safeCode)
    }

    /** 独立更新任意一个 `genre` 数字编码的目标预设映射（支持已知 29 个编码及任意新增扩展编码）。 */
    fun withGenreCodePreset(genreCode: Int, presetId: String): EqConfig {
        val safeCode = genreCode.coerceAtLeast(0)
        val key = safeCode.toString()
        val nextMap = genrePresetMap.toMutableMap()
        if (presetId == EqGenreResolver.defaultPresetIdForCode(safeCode) && EqGenreResolver.specForCode(safeCode) != null) {
            nextMap.remove(key)
        } else {
            nextMap[key] = presetId
        }
        return copy(genrePresetMap = nextMap)
    }

    /** 移除某个自定义扩展编码映射（已知编码则恢复其默认推荐预设）。 */
    fun resetGenreCodePreset(genreCode: Int): EqConfig {
        val key = genreCode.coerceAtLeast(0).toString()
        if (!genrePresetMap.containsKey(key)) return this
        val nextMap = genrePresetMap.toMutableMap()
        nextMap.remove(key)
        return copy(genrePresetMap = nextMap)
    }

    /** 查找所有可用预设（全部 30 套内置流派/车舱预设 + 最多 32 套用户自定义预设）。 */
    fun findPresetById(presetId: String): EqPreset? =
        BUILT_IN_PRESETS.firstOrNull { it.id == presetId }
            ?: customPresets.firstOrNull { it.id == presetId }

    /**
     * 按当前播放歌曲的精确 `genreCode` 无损解析实际送入 DSP 引擎的配置：
     * - 仅在 `enabled && autoGenreEnabled && genre != null` 时生效；
     * - 彻底按独立编码匹配，不改写用户的原始 `geqGainsDb` / `peqBands` / `savedSnapshot`。
     */
    fun resolveForGenre(genre: SongGenreInfo?): EqGenreResolution {
        if (!enabled || !autoGenreEnabled || genre == null) {
            return EqGenreResolution(
                effectiveConfig = this,
                genre = genre,
                appliedPreset = null,
                isAutoOverridden = false,
            )
        }
        val targetId = presetIdForGenreCode(genre.genreCode)
        if (targetId == PRESET_KEEP_CURRENT_ID) {
            return EqGenreResolution(
                effectiveConfig = this,
                genre = genre,
                appliedPreset = null,
                isAutoOverridden = false,
            )
        }
        val preset = findPresetById(targetId)
            ?: return EqGenreResolution(
                effectiveConfig = this,
                genre = genre,
                appliedPreset = null,
                isAutoOverridden = false,
            )
        return EqGenreResolution(
            effectiveConfig = applyPreset(preset),
            genre = genre,
            appliedPreset = preset,
            isAutoOverridden = true,
        )
    }

    /** 生成播放页与全景声顶栏「母带」旁并排展示的轻量曲风与实际生效 EQ 状态快照。 */
    fun buildLiveBadge(genre: SongGenreInfo?, isBypassAudition: Boolean): EqLiveBadgeState {
        val genreLabel = when {
            genre == null || genre.genreCode <= 0 -> ""
            EqGenreResolver.specForCode(genre.genreCode) != null -> genre.zhName
            else -> "#${genre.genreCode}"
        }
        val resolved = resolveForGenre(genre)
        val loudSuffix = if (loudnessEnabled) "+等响" else ""
        val balSuffix = if (volumeBalanceEnabled) "+均衡" else ""
        val (eqLabel, active, autoApplied) = when {
            isBypassAudition -> Triple("EQ·原声对比", true, false)
            enabled && resolved.isAutoOverridden && resolved.appliedPreset != null ->
                Triple("智能·${resolved.appliedPreset.name}$loudSuffix$balSuffix", true, true)
            enabled ->
                Triple("EQ·${resolvePresetDisplayName()}$loudSuffix$balSuffix", true, false)
            loudnessEnabled && volumeBalanceEnabled ->
                Triple("等响+音量均衡", true, false)
            loudnessEnabled ->
                Triple("等响度 ${loudnessStrengthPercent}%", true, false)
            volumeBalanceEnabled ->
                Triple("音量均衡", true, false)
            else ->
                Triple("EQ·原声", false, false)
        }
        return EqLiveBadgeState(
            genreShortLabel = genreLabel,
            eqShortLabel = eqLabel,
            isAutoGenreApplied = autoApplied,
            isEqActive = active,
            isBypassAudition = isBypassAudition,
        )
    }

    /** 紧凑状态徽标（供顶栏/播放页胶囊展示）。 */
    fun compactBadgeText(isBypassAudition: Boolean = false, activeGenre: SongGenreInfo? = null): String {
        if (isBypassAudition) return "EQ·原声对比"
        val resolved = resolveForGenre(activeGenre)
        val eqName = if (resolved.isAutoOverridden && resolved.appliedPreset != null) {
            "智能·${resolved.appliedPreset.name}"
        } else if (enabled && autoGenreEnabled) {
            "智能·${resolvePresetDisplayName()}"
        } else {
            resolvePresetDisplayName()
        }
        val balSuffix = if (volumeBalanceEnabled) "+均衡" else ""
        return when {
            enabled && loudnessEnabled -> "EQ·$eqName+等响度$balSuffix"
            enabled -> "EQ·$eqName$balSuffix"
            loudnessEnabled -> "ISO 226 等响度$balSuffix"
            volumeBalanceEnabled -> "音量均衡"
            else -> "EQ 关闭"
        }
    }

    fun resolvePresetDisplayName(): String {
        val pid = activePresetId
        if (pid == PRESET_IMPORTED_ID) return "实车校准"
        if (pid == PRESET_CUSTOM_ID) return if (mode == EqMode.PARAMETRIC) "自定义PEQ" else "自定义"
        val found = BUILT_IN_PRESETS.firstOrNull { it.id == pid }
            ?: customPresets.firstOrNull { it.id == pid }
        return found?.name ?: if (mode == EqMode.PARAMETRIC) "参量" else "图形"
    }

    companion object {
        const val MAX_BANDS = 16
        const val MAX_CUSTOM_PRESETS = 32
        const val MIN_PREAMP_DB = -36f
        const val MAX_PREAMP_DB = 12f
        const val MIN_VOLUME_BALANCE_TARGET_LUFS = -18.0f
        const val MAX_VOLUME_BALANCE_TARGET_LUFS = -10.0f
        const val DEFAULT_VOLUME_BALANCE_TARGET_LUFS = -14.0f
        const val GEQ_STANDARD_Q = 1.41f
        const val PRESET_FLAT_ID = "flat"
        const val PRESET_CUSTOM_ID = "custom"
        const val PRESET_IMPORTED_ID = "imported"
        const val PRESET_KEEP_CURRENT_ID = "__keep__"

        val ISO_10_FREQS_HZ: List<Float> = listOf(
            31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f,
        )
        val ISO_10_LABELS: List<String> = listOf(
            "31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k",
        )
        val FLAT_GEQ_GAINS: List<Float> = List(10) { 0f }

        fun defaultPeqBands(): List<EqBand> = ISO_10_FREQS_HZ.mapIndexed { idx, freq ->
            val type = when (idx) {
                0 -> EqFilterType.LOW_SHELF
                9 -> EqFilterType.HIGH_SHELF
                else -> EqFilterType.PEAK
            }
            EqBand(
                id = idx + 1,
                enabled = true,
                filterType = type,
                freqHz = freq,
                gainDb = 0f,
                q = type.defaultQ,
            )
        }

        val BUILT_IN_PRESETS: List<EqPreset> = listOf(
            EqPreset(
                id = PRESET_FLAT_ID,
                name = "平直原声",
                description = "全频段 0 dB 基准参考",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = FLAT_GEQ_GAINS,
                isBuiltIn = true,
            ),
            EqPreset(
                id = "cabin_clean",
                name = "车舱防闷",
                description = "削减车门 125~250Hz 浑浊驻波，提升人声与高频通透",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(1.5f, 1.0f, -2.5f, -2.0f, 0.5f, 1.0f, 2.0f, 1.5f, 1.5f, 2.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "pop_vocal",
                name = "流行人声",
                description = "轻暖低频打底 + 2k~4kHz 人声结像突出",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(1.5f, 2.0f, 1.0f, -0.5f, 0.0f, 1.5f, 2.5f, 2.0f, 1.0f, 1.5f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "deep_bass",
                name = "澎湃低音",
                description = "强化 31~125Hz 下潜与鼓点弹性，兼顾高频明亮度",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(5.0f, 4.5f, 3.0f, 0.5f, -0.5f, 0.0f, 0.5f, 1.5f, 2.0f, 1.5f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "rock_live",
                name = "摇滚现场",
                description = "紧凑中低频冲击 + 吉他与镲片临场张力",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(3.5f, 3.0f, 1.0f, -1.5f, -1.0f, 1.0f, 2.5f, 3.5f, 3.0f, 2.5f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "jazz_warm",
                name = "爵士温暖",
                description = "醇厚贝斯与中频质感，柔和收束尖锐齿音",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(2.0f, 2.5f, 1.5f, 1.0f, -0.5f, -0.5f, 0.5f, 1.5f, 2.0f, 1.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "classical_hall",
                name = "古典厅堂",
                description = "自然两头延伸，呈现弦乐泛音与低音提琴厚度",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(2.5f, 2.0f, 1.0f, 0.0f, -0.5f, 0.0f, 0.5f, 1.5f, 2.5f, 3.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "podcast_clear",
                name = "清晰人声",
                description = "80Hz 高通滤除行驶路噪，人声对白清晰不累耳",
                mode = EqMode.PARAMETRIC,
                autoPreamp = true,
                peqBands = listOf(
                    EqBand(1, true, EqFilterType.HIGH_PASS, 80f, 0f, 0.71f),
                    EqBand(2, true, EqFilterType.PEAK, 220f, -2.5f, 1.2f),
                    EqBand(3, true, EqFilterType.PEAK, 1200f, 2.0f, 1.0f),
                    EqBand(4, true, EqFilterType.PEAK, 3200f, 3.0f, 1.4f),
                    EqBand(5, true, EqFilterType.HIGH_SHELF, 9000f, -1.5f, 0.71f),
                ),
                isBuiltIn = true,
            ),
            // 以下 22 套独立流派预设参考 Apple CoreAudio / VLC / EasyEffects ISO-10 标准曲线并经车载去刺耳收敛
            EqPreset(
                id = "genre_metal",
                name = "重金属 Metal",
                description = "紧凑双踩低频、挖除 500Hz 盒感浑浊，突出高增益吉他与镲片锋芒",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(2.0f, 3.0f, 1.0f, -1.5f, -3.0f, -2.0f, 1.0f, 3.0f, 4.0f, 2.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_alternative",
                name = "另类摇滚",
                description = "收敛低中频闷感，保留独立乐队空间层次与吉他失真质感",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(1.5f, 2.0f, 0.5f, -1.5f, -1.5f, 0.5f, 2.0f, 2.5f, 2.0f, 1.5f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_hiphop",
                name = "说唱嘻哈",
                description = "强力 808 次低音厚重弹性，兼顾说唱清晰吐字与踩镲利落感",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(4.5f, 5.5f, 2.0f, -1.0f, -2.0f, 0.0f, 1.5f, 1.5f, 3.0f, 2.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_electronic",
                name = "电子电音",
                description = "经典 V 型电子曲线：深潜次低频能量 + 合成器高频星光延展",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(4.0f, 4.5f, 1.5f, -1.5f, -2.5f, 0.0f, 2.0f, 3.5f, 4.5f, 4.5f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_dance",
                name = "热力舞曲",
                description = "强化 62~125Hz 俱乐部底鼓冲击与节拍律动，平滑中频防吵杂",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(3.0f, 5.0f, 4.5f, 1.5f, -0.5f, -1.5f, -1.5f, -0.5f, 1.5f, 2.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_funk",
                name = "放克贝斯",
                description = "突出 Slap 贝斯弹跳力、节奏吉他切分与铜管利落动态",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(1.0f, 3.0f, 2.0f, 0.0f, -2.0f, 1.0f, 3.0f, 3.0f, 2.0f, 1.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_rnb",
                name = "R&B 律动",
                description = "深沉丝滑低音线条配合丝绒质感中频，人声温柔贴耳",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(2.5f, 4.5f, 3.0f, 1.5f, -1.0f, 1.0f, 2.0f, 2.5f, 2.5f, 2.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_blues",
                name = "布鲁斯蓝调",
                description = "醇厚复古管箱中低频与人声沧桑颗粒感，柔和收敛极高频毛刺",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(0.0f, 1.0f, 2.0f, 1.0f, 0.0f, 1.0f, 2.0f, 1.0f, 0.0f, -1.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_folk",
                name = "民谣原声",
                description = "轻滤超低频轰鸣，清晰呈现木吉他指弹拨弦与叙事人声",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(-1.5f, -0.5f, 1.0f, 0.0f, -1.0f, 1.0f, 2.0f, 3.0f, 2.0f, 1.5f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_country",
                name = "乡村木吉他",
                description = "干净靠前的人声与清亮提琴、钢弦吉他泛音",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(-1.0f, 0.0f, 1.0f, 0.0f, -1.0f, 2.0f, 3.0f, 2.0f, 2.0f, 1.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_acoustic",
                name = "唱作不插电",
                description = "自然还原木质箱体温暖共鸣、品丝细节与贴近的人声呼吸",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(-1.0f, 0.0f, 1.5f, 1.0f, -0.5f, 1.0f, 2.0f, 3.0f, 2.5f, 2.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_easy_listening",
                name = "轻音乐舒缓",
                description = "温润柔和的耐听听感，淡化高频齿音，适合长途巡航放松",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(0.0f, 0.5f, 1.0f, 0.5f, 0.0f, 0.5f, 1.0f, 0.0f, -1.0f, -1.5f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_new_age",
                name = "新世纪空灵",
                description = "舒展氛围铺底与飘逸通透的高频空气感",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(1.0f, 1.0f, 0.0f, -0.5f, 0.0f, 0.5f, 1.5f, 2.0f, 3.0f, 3.5f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_zen",
                name = "禅意冥想",
                description = "平和清透的中频线条与轻盈高频余韵，久听宁静不累耳",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(-1.0f, 0.0f, 0.5f, 0.5f, 0.5f, 1.0f, 1.0f, 0.5f, 1.0f, 1.5f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_instrumental",
                name = "纯音乐器乐",
                description = "平衡还原钢琴、弦乐与管乐基音与自然泛音层次",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(1.5f, 1.5f, 0.5f, -0.5f, 0.0f, 0.5f, 1.5f, 2.0f, 2.5f, 2.5f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_soundtrack",
                name = "影视原声",
                description = "宽宏大动态影院气势，兼顾深沉低频铺垫与弦乐厅堂感",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(3.0f, 2.5f, 1.0f, -0.5f, -0.5f, 0.5f, 1.5f, 2.0f, 2.5f, 3.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_animation",
                name = "动漫 ACG",
                description = "强化二次元清亮女声、疾走电吉他线条与紧凑鼓点弹性",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(2.0f, 2.5f, 0.5f, -1.0f, -0.5f, 1.5f, 3.0f, 3.0f, 2.5f, 2.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_guofeng",
                name = "国风清韵",
                description = "收敛浑浊低中频，突出古筝、琵琶、笛箫与清丽人声韵味",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(1.0f, 1.0f, -1.0f, -1.0f, 0.5f, 1.5f, 2.5f, 2.5f, 2.5f, 2.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_latin",
                name = "拉丁律动",
                description = "饱满康加打击乐低频 + 明亮铜管乐队与沙锤高频张力",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(2.5f, 4.0f, 1.5f, 0.0f, -1.0f, 1.0f, 2.0f, 3.0f, 4.0f, 3.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_world",
                name = "世界音乐",
                description = "兼顾民族打击乐厚度与地域特色弹拨、吹管高频细节",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(1.5f, 1.5f, 0.5f, 0.0f, -0.5f, 1.0f, 2.0f, 2.0f, 2.5f, 2.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_holiday",
                name = "欢快节日",
                description = "温暖明亮的丰润声场，氛围欢快通透",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(1.5f, 2.0f, 1.0f, 0.5f, 0.0f, 1.0f, 2.0f, 2.0f, 2.5f, 2.0f),
                isBuiltIn = true,
            ),
            EqPreset(
                id = "genre_children",
                name = "轻柔儿歌",
                description = "护耳中频人声清晰自然，主动收敛轰头超低频与刺耳极高频",
                mode = EqMode.GRAPHIC_10,
                autoPreamp = true,
                geqGainsDb = listOf(-2.0f, -1.0f, 0.0f, 0.5f, 1.0f, 2.0f, 1.5f, 0.0f, -1.5f, -2.0f),
                isBuiltIn = true,
            ),
        )

        /** 置顶于调音台主界面胶囊条的 8 套高频常用核心预设（其余 22 套流派预设收于「全部预设」与曲风映射弹窗）。 */
        val QUICK_BUILT_IN_PRESETS: List<EqPreset> = BUILT_IN_PRESETS.take(8)
    }
}

/** 一次计算同时产出的完整频响图与自动防削顶分析快照（消除重复设计滤波器，解决 P1-05/06 与 P2-15）。 */
@Immutable
data class EqCurveSnapshot(
    val sampleRateHz: Int,
    val adaptiveFreqsHz: DoubleArray,
    val adaptiveNormX: FloatArray,
    val mainCurveDb: FloatArray,
    val selectedBandCurveDb: FloatArray,
    val totalWithLoudnessDb: FloatArray?,
    val peakBoostDb: Float,
    val autoCompDb: Float,
    val effectivePreampDb: Float,
)

/**
 * 与 C11 `qqcar_eq_engine.c` 100% 逐行同源的 64-bit Vicanek + 严格 Jury 稳定性 + RBJ 回退计算器：
 * - Peak 优先采用 Vicanek 中心点一阶导数驻值约束匹配（锁定 Fc 不左偏）；
 * - LowShelf / HighShelf 遇到不可实现判别式或极点越界自动回退稳定 RBJ（彻底根治 P0-01）；
 * - 黄金分割局部寻峰精准捕捉高 Q Shelf 偏移共振峰（解决 P1-03）；
 * - 自适应加密曲线网格保证高 Q=12 窄峰 100% 穿过控制节点圆心（解决 P1-06）。
 */
object EqResponseMath {
    const val DEFAULT_REF_SAMPLE_RATE = 48_000
    private val BASE_PLOT_FREQS: DoubleArray = buildLogFreqGrid(96, 20.0, 20_000.0)

    data class BiquadCoeffs(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double,
    ) {
        val isIdentity: Boolean
            get() = abs(b0 - 1.0) < 1e-7 && abs(b1) < 1e-7 && abs(b2) < 1e-7 && abs(a1) < 1e-7 && abs(a2) < 1e-7

        val isStrictlyStable: Boolean
            get() = b0.isFinite() && b1.isFinite() && b2.isFinite() && a1.isFinite() && a2.isFinite() &&
                abs(a2) < 0.99999 && (1.0 + a1 + a2) > 1e-7 && (1.0 - a1 + a2) > 1e-7

        fun magnitudeSquaredAt(phi0: Double, phi1: Double, phi2: Double): Double {
            val sB0 = b0 + b1 + b2
            val sB1 = b0 - b1 + b2
            val B0 = sB0 * sB0
            val B1 = sB1 * sB1
            val B2 = -4.0 * b0 * b2

            val sA0 = 1.0 + a1 + a2
            val sA1 = 1.0 - a1 + a2
            val A0 = sA0 * sA0
            val A1 = sA1 * sA1
            val A2 = -4.0 * a2

            val num = B0 * phi0 + B1 * phi1 + B2 * phi2
            val den = A0 * phi0 + A1 * phi1 + A2 * phi2
            if (den < 1e-24) return 1.0
            return if (num < 1e-24) 1e-24 else num / den
        }
    }

    private val IDENTITY = BiquadCoeffs(1.0, 0.0, 0.0, 0.0, 0.0)

    private fun solveVicanekZerosStrict(
        B0: Double,
        B1: Double,
        B2: Double,
        a1: Double,
        a2: Double,
    ): BiquadCoeffs? {
        if (B0 < 0.0 || B1 < 0.0) return null
        val s0 = sqrt(B0)
        val s1 = sqrt(B1)
        val w = 0.5 * (s0 + s1)
        val disc = w * w + B2
        if (!(disc > 1e-7)) return null
        val root = sqrt(disc)
        val b0 = 0.5 * (w + root)
        val b1 = 0.5 * (s0 - s1)
        val b2 = 0.5 * (w - root)
        if (abs(b0) < 1e-9) return null
        val invB0 = 1.0 / b0
        val zA1 = b1 * invB0
        val zA2 = b2 * invB0
        if (abs(zA2) >= 0.99999 || (1.0 + zA1 + zA2) <= 1e-7 || (1.0 - zA1 + zA2) <= 1e-7) return null
        val res = BiquadCoeffs(b0, b1, b2, a1, a2)
        return if (res.isStrictlyStable) res else null
    }

    private fun invertBiquadChecked(c: BiquadCoeffs): BiquadCoeffs? {
        if (abs(c.b0) < 1e-9) return null
        val inv = 1.0 / c.b0
        val res = BiquadCoeffs(
            b0 = inv,
            b1 = c.a1 * inv,
            b2 = c.a2 * inv,
            a1 = c.b1 * inv,
            a2 = c.b2 * inv,
        )
        return if (res.isStrictlyStable) res else null
    }

    private fun designPoles(wp: Double, zeta: Double): Pair<Double, Double> {
        val sigma = zeta * wp
        val r = exp(-sigma)
        val a1 = if (zeta <= 1.0) {
            -2.0 * r * cos(wp * sqrt(1.0 - zeta * zeta))
        } else {
            -2.0 * r * cosh(wp * sqrt(zeta * zeta - 1.0))
        }
        return a1 to (r * r)
    }

    fun designRbjBiquad(
        type: EqFilterType,
        freqHz: Double,
        gainDb: Double,
        q: Double,
        sampleRate: Double = DEFAULT_REF_SAMPLE_RATE.toDouble(),
    ): BiquadCoeffs {
        val sr = sampleRate.coerceIn(8000.0, 384_000.0)
        val f = freqHz.coerceIn(10.0, sr * 0.492)
        val qClamped = q.coerceIn(0.1, 18.0)
        val w0 = 2.0 * PI * f / sr
        val cosW = cos(w0)
        val sinW = sin(w0)
        val alpha = sinW / (2.0 * qClamped)

        when (type) {
            EqFilterType.PEAK -> {
                if (abs(gainDb) < 1e-4) return IDENTITY
                val A = 10.0.pow(gainDb * 0.025)
                val a0 = 1.0 + alpha / A
                if (abs(a0) < 1e-12) return IDENTITY
                val inv = 1.0 / a0
                val c = BiquadCoeffs(
                    b0 = (1.0 + alpha * A) * inv,
                    b1 = (-2.0 * cosW) * inv,
                    b2 = (1.0 - alpha * A) * inv,
                    a1 = (-2.0 * cosW) * inv,
                    a2 = (1.0 - alpha / A) * inv,
                )
                return if (c.isStrictlyStable) c else IDENTITY
            }
            EqFilterType.LOW_SHELF, EqFilterType.HIGH_SHELF -> {
                if (abs(gainDb) < 1e-4) return IDENTITY
                val A = 10.0.pow(gainDb * 0.025)
                val twoSqrtAAlpha = 2.0 * sqrt(A) * alpha
                val c = if (type == EqFilterType.LOW_SHELF) {
                    val a0 = (A + 1.0) + (A - 1.0) * cosW + twoSqrtAAlpha
                    if (abs(a0) < 1e-12) return IDENTITY
                    val inv = 1.0 / a0
                    BiquadCoeffs(
                        b0 = A * ((A + 1.0) - (A - 1.0) * cosW + twoSqrtAAlpha) * inv,
                        b1 = 2.0 * A * ((A - 1.0) - (A + 1.0) * cosW) * inv,
                        b2 = A * ((A + 1.0) - (A - 1.0) * cosW - twoSqrtAAlpha) * inv,
                        a1 = -2.0 * ((A - 1.0) + (A + 1.0) * cosW) * inv,
                        a2 = ((A + 1.0) + (A - 1.0) * cosW - twoSqrtAAlpha) * inv,
                    )
                } else {
                    val a0 = (A + 1.0) - (A - 1.0) * cosW + twoSqrtAAlpha
                    if (abs(a0) < 1e-12) return IDENTITY
                    val inv = 1.0 / a0
                    BiquadCoeffs(
                        b0 = A * ((A + 1.0) + (A - 1.0) * cosW + twoSqrtAAlpha) * inv,
                        b1 = -2.0 * A * ((A - 1.0) + (A + 1.0) * cosW) * inv,
                        b2 = A * ((A + 1.0) + (A - 1.0) * cosW - twoSqrtAAlpha) * inv,
                        a1 = 2.0 * ((A - 1.0) - (A + 1.0) * cosW) * inv,
                        a2 = ((A + 1.0) - (A - 1.0) * cosW - twoSqrtAAlpha) * inv,
                    )
                }
                return if (c.isStrictlyStable) c else IDENTITY
            }
            EqFilterType.HIGH_PASS -> {
                val a0 = 1.0 + alpha
                if (abs(a0) < 1e-12) return IDENTITY
                val invA0 = 1.0 / a0
                val k = 0.5 * (1.0 + cosW)
                val c = BiquadCoeffs(k * invA0, -(1.0 + cosW) * invA0, k * invA0, (-2.0 * cosW) * invA0, (1.0 - alpha) * invA0)
                return if (c.isStrictlyStable) c else IDENTITY
            }
            EqFilterType.LOW_PASS -> {
                val a0 = 1.0 + alpha
                if (abs(a0) < 1e-12) return IDENTITY
                val invA0 = 1.0 / a0
                val k = 0.5 * (1.0 - cosW)
                val c = BiquadCoeffs(k * invA0, (1.0 - cosW) * invA0, k * invA0, (-2.0 * cosW) * invA0, (1.0 - alpha) * invA0)
                return if (c.isStrictlyStable) c else IDENTITY
            }
        }
    }

    fun designBiquad(
        type: EqFilterType,
        freqHz: Double,
        gainDb: Double,
        q: Double,
        sampleRate: Double = DEFAULT_REF_SAMPLE_RATE.toDouble(),
    ): BiquadCoeffs {
        val sr = sampleRate.coerceIn(8000.0, 384_000.0)
        val f = freqHz.coerceIn(10.0, sr * 0.492)
        val qClamped = q.coerceIn(0.1, 18.0)
        val w0 = 2.0 * PI * f / sr

        if (type == EqFilterType.PEAK) {
            if (abs(gainDb) < 1e-4) return IDENTITY
            val isCut = gainDb < 0.0
            val G = 10.0.pow(abs(gainDb) * 0.05)
            val sqrtG = sqrt(G)
            val zeta = 1.0 / (2.0 * qClamped * sqrtG)
            val (a1, a2) = designPoles(w0, zeta)
            val A0 = (1.0 + a1 + a2).let { it * it }
            val A1 = (1.0 - a1 + a2).let { it * it }
            val A2 = -4.0 * a2

            val sHalf = sin(0.5 * w0)
            val phi1 = sHalf * sHalf
            val phi0 = 1.0 - phi1
            val phi2 = 4.0 * phi0 * phi1
            val G2 = G * G

            // 优先策略 A：Vicanek 中心驻值约束匹配（精准锁死 Fc 不左偏）
            if (phi1 > 1e-7) {
                val R1 = (A0 * phi0 + A1 * phi1 + A2 * phi2) * G2
                val R2 = (-A0 + A1 + 4.0 * (phi0 - phi1) * A2) * G2
                val B0 = A0
                val B2 = (R1 - R2 * phi1 - B0) / (4.0 * phi1 * phi1)
                val B1 = R2 + B0 - 4.0 * (phi0 - phi1) * B2
                solveVicanekZerosStrict(B0, B1, B2, a1, a2)?.let { c ->
                    if (!isCut) return c
                    invertBiquadChecked(c)?.let { return it }
                }
            }

            // 备选策略 B：Vicanek 三点匹配
            val r = PI / w0
            val omr2 = 1.0 - r * r
            val omr2Sq = omr2 * omr2
            val numNyq = omr2Sq + (sqrtG * r / qClamped).let { it * it }
            val denNyq = omr2Sq + (r / (qClamped * sqrtG)).let { it * it }
            val gNyqSq = if (denNyq > 1e-18) numNyq / denNyq else 1.0

            val B0 = A0
            val B1 = gNyqSq * A1
            val B2 = (G2 * (A0 * phi0 + A1 * phi1 + A2 * phi2) - B0 * phi0 - B1 * phi1) / phi2.coerceAtLeast(1e-12)
            solveVicanekZerosStrict(B0, B1, B2, a1, a2)?.let { c ->
                if (!isCut) return c
                invertBiquadChecked(c)?.let { return it }
            }

            return designRbjBiquad(type, f, gainDb, qClamped, sr)
        }

        if (type == EqFilterType.LOW_SHELF || type == EqFilterType.HIGH_SHELF) {
            if (abs(gainDb) < 1e-4) return IDENTITY
            val isCut = gainDb < 0.0
            val G = 10.0.pow(abs(gainDb) * 0.05)
            val A = sqrt(G)
            val sqrtA = sqrt(A)
            val zeta = 1.0 / (2.0 * qClamped)
            val wp = if (type == EqFilterType.HIGH_SHELF) w0 * sqrtA else w0 / sqrtA

            if (wp < 0.94 * PI) {
                val (a1, a2) = designPoles(wp, zeta)
                val A0 = (1.0 + a1 + a2).let { it * it }
                val A1 = (1.0 - a1 + a2).let { it * it }
                val A2 = -4.0 * a2

                val sHalf = sin(0.5 * w0)
                val phi1 = sHalf * sHalf
                val phi0 = 1.0 - phi1
                val phi2 = (4.0 * phi0 * phi1).coerceAtLeast(1e-12)

                val r = PI / w0
                val r2 = r * r
                val midSq = (sqrtA * r / qClamped).let { it * it }
                val B0: Double
                val gNyqSq: Double
                if (type == EqFilterType.HIGH_SHELF) {
                    val reNum = 1.0 - A * r2
                    val reDen = A - r2
                    val numNyq = A * A * (reNum * reNum + midSq)
                    val denNyq = reDen * reDen + midSq
                    gNyqSq = if (denNyq > 1e-18) numNyq / denNyq else G * G
                    B0 = A0
                } else {
                    val reNum = A - r2
                    val reDen = 1.0 - A * r2
                    val numNyq = A * A * (reNum * reNum + midSq)
                    val denNyq = reDen * reDen + midSq
                    gNyqSq = if (denNyq > 1e-18) numNyq / denNyq else 1.0
                    B0 = G * G * A0
                }
                val B1 = gNyqSq * A1
                val B2 = (G * (A0 * phi0 + A1 * phi1 + A2 * phi2) - B0 * phi0 - B1 * phi1) / phi2
                solveVicanekZerosStrict(B0, B1, B2, a1, a2)?.let { c ->
                    if (!isCut) return c
                    invertBiquadChecked(c)?.let { return it }
                }
            }
            return designRbjBiquad(type, f, gainDb, qClamped, sr)
        }

        return designRbjBiquad(type, f, gainDb, qClamped, sr)
    }

    /** 构造 ISO 226 参考等响度补偿双架式滤波器（与 qqcar_eq_engine.c 严格一致）。 */
    fun buildLoudnessBiquads(
        loudnessEnabled: Boolean,
        strengthPercent: Int,
        sampleRate: Double = DEFAULT_REF_SAMPLE_RATE.toDouble(),
    ): List<BiquadCoeffs> {
        if (!loudnessEnabled || strengthPercent <= 0) return emptyList()
        val s = (strengthPercent / 100.0).coerceIn(0.0, 1.0)
        return listOf(
            designBiquad(EqFilterType.LOW_SHELF, 95.0, 8.5 * s, 0.62, sampleRate),
            designBiquad(EqFilterType.HIGH_SHELF, 9500.0, 2.6 * s, 0.68, sampleRate),
        )
    }

    fun buildLogFreqGrid(points: Int = 96, minHz: Double = 20.0, maxHz: Double = 20_000.0): DoubleArray {
        val logMin = ln(minHz)
        val logSpan = ln(maxHz) - logMin
        return DoubleArray(points) { i ->
            exp(logMin + (i.toDouble() / (points - 1).coerceAtLeast(1)) * logSpan)
        }
    }

    private fun evalDbAt(freqHz: Double, active: List<BiquadCoeffs>, sampleRate: Double): Double {
        if (active.isEmpty()) return 0.0
        val w = 2.0 * PI * freqHz.coerceIn(5.0, sampleRate * 0.492) / sampleRate
        val sHalf = sin(0.5 * w)
        val phi1 = sHalf * sHalf
        val phi0 = 1.0 - phi1
        val phi2 = 4.0 * phi0 * phi1
        var magSq = 1.0
        for (k in active.indices) {
            magSq *= active[k].magnitudeSquaredAt(phi0, phi1, phi2)
        }
        return 10.0 * log10(magSq.coerceAtLeast(1e-24))
    }

    fun evaluateCurveDb(
        freqsHz: DoubleArray,
        biquads: List<BiquadCoeffs>,
        sampleRate: Double = DEFAULT_REF_SAMPLE_RATE.toDouble(),
    ): FloatArray {
        val active = biquads.filterNot { it.isIdentity }
        val out = FloatArray(freqsHz.size)
        if (active.isEmpty()) return out
        val twoPiOverSr = 2.0 * PI / sampleRate
        for (i in freqsHz.indices) {
            val w = freqsHz[i].coerceIn(5.0, sampleRate * 0.492) * twoPiOverSr
            val sHalf = sin(0.5 * w)
            val phi1 = sHalf * sHalf
            val phi0 = 1.0 - phi1
            val phi2 = 4.0 * phi0 * phi1
            var magSq = 1.0
            for (k in active.indices) {
                magSq *= active[k].magnitudeSquaredAt(phi0, phi1, phi2)
            }
            out[i] = (10.0 * log10(magSq.coerceAtLeast(1e-24))).toFloat()
        }
        return out
    }

    private fun refineLocalPeakDb(
        active: List<BiquadCoeffs>,
        sampleRate: Double,
        logLo: Double,
        logHi: Double,
    ): Double {
        val invPhi = 0.6180339887498949
        var a = logLo
        var b = logHi
        var c = b - invPhi * (b - a)
        var d = a + invPhi * (b - a)
        var fc = evalDbAt(exp(c), active, sampleRate)
        var fd = evalDbAt(exp(d), active, sampleRate)
        var best = if (fc > fd) fc else fd
        repeat(8) {
            if (fc < fd) {
                a = c; c = d; fc = fd
                d = a + invPhi * (b - a)
                fd = evalDbAt(exp(d), active, sampleRate)
                if (fd > best) best = fd
            } else {
                b = d; d = c; fd = fc
                c = b - invPhi * (b - a)
                fc = evalDbAt(exp(c), active, sampleRate)
                if (fc > best) best = fc
            }
        }
        return best
    }

    /** 与 C11 `compute_bank_peak_boost_db` 严格同源的级联真实峰值搜索（精准抓出高 Q Shelf 偏移共振峰）。 */
    fun computePeakBoostDb(
        bands: List<EqBand>,
        biquads: List<BiquadCoeffs>,
        sampleRate: Double = DEFAULT_REF_SAMPLE_RATE.toDouble(),
    ): Float {
        val active = biquads.filterNot { it.isIdentity }
        if (active.isEmpty()) return 0f
        val fMin = 16.0
        val fMax = (sampleRate * 0.49).coerceAtMost(22_000.0)
        if (fMax <= fMin) return 0f

        val freqs = ArrayList<Double>(192)
        val logMin = ln(fMin)
        val logSpan = ln(fMax) - logMin
        for (i in 0 until 128) {
            freqs += exp(logMin + (i / 127.0) * logSpan)
        }
        for (b in bands) {
            if (!b.enabled) continue
            val fc = b.freqHz.toDouble()
            if (fc in fMin..fMax) freqs += fc
            if ((b.filterType == EqFilterType.LOW_SHELF || b.filterType == EqFilterType.HIGH_SHELF) && b.q > 0.72f) {
                val A = 10.0.pow(abs(b.gainDb.toDouble()) * 0.025)
                val sqrtA = sqrt(A)
                for (cand in doubleArrayOf(fc * sqrtA, fc / sqrtA, fc * A, fc / A)) {
                    if (cand in fMin..fMax) freqs += cand
                }
            }
        }
        freqs.sort()

        val vals = DoubleArray(freqs.size)
        var maxDb = 0.0
        for (i in freqs.indices) {
            val v = evalDbAt(freqs[i], active, sampleRate)
            vals[i] = v
            if (v > maxDb) maxDb = v
        }
        for (i in 1 until freqs.lastIndex) {
            if (vals[i] >= vals[i - 1] && vals[i] >= vals[i + 1] && vals[i] > maxDb - 6.0) {
                val lo = ln(freqs[i - 1])
                val hi = ln(freqs[i + 1])
                if (hi - lo > 1e-4) {
                    val refined = refineLocalPeakDb(active, sampleRate, lo, hi)
                    if (refined > maxDb) maxDb = refined
                }
            }
        }
        return maxDb.toFloat()
    }

    /** 计算指定配置在启用 Auto Pre-Amp 时的自动防削顶补偿（与 C11 严格一致，含手动前级联动）。 */
    fun computeAutoPreampCompensationDb(
        config: EqConfig,
        sampleRate: Double = DEFAULT_REF_SAMPLE_RATE.toDouble(),
        includeLoudness: Boolean = true,
    ): Float {
        if (!config.autoPreamp) return 0f
        val bands = if (config.enabled) config.activeBands() else emptyList()
        val biquads = ArrayList<BiquadCoeffs>(bands.size + 2)
        for (b in bands) {
            if (b.enabled) {
                biquads += designBiquad(b.filterType, b.freqHz.toDouble(), b.gainDb.toDouble(), b.q.toDouble(), sampleRate)
            }
        }
        if (includeLoudness) {
            biquads += buildLoudnessBiquads(config.loudnessEnabled, config.loudnessStrengthPercent, sampleRate)
        }
        val manualPreamp = if (config.enabled) config.preampDb.coerceIn(EqConfig.MIN_PREAMP_DB, EqConfig.MAX_PREAMP_DB) else 0f
        if (biquads.all { it.isIdentity } && manualPreamp <= 0.05f) return 0f
        val peakBoost = computePeakBoostDb(bands, biquads, sampleRate)
        val combinedPeak = manualPreamp + peakBoost
        return if (combinedPeak > 0.05f) {
            (-combinedPeak).coerceAtLeast(-60f - manualPreamp)
        } else {
            0f
        }
    }

    /**
     * 一次设计全部 biquad 并同步产出自适应加密曲线网格、单带包络、等响度叠加曲线与真实生效总前级（零重复计算）。
     */
    fun analyzeForUi(
        config: EqConfig,
        bands: List<EqBand>,
        selectedIndex: Int,
        sampleRateHz: Int = DEFAULT_REF_SAMPLE_RATE,
    ): EqCurveSnapshot {
        val sr = sampleRateHz.coerceIn(8000, 384_000)
        val srD = sr.toDouble()
        val bandBiquads = ArrayList<BiquadCoeffs?>(bands.size)
        val activeMainBiquads = ArrayList<BiquadCoeffs>(bands.size)
        for (b in bands) {
            if (b.enabled) {
                val c = designBiquad(b.filterType, b.freqHz.toDouble(), b.gainDb.toDouble(), b.q.toDouble(), srD)
                bandBiquads += c
                if (!c.isIdentity) activeMainBiquads += c
            } else {
                bandBiquads += null
            }
        }

        // 构建自适应加密频率网格：在 96 基础点上插入各激活频段 Fc 及高 Q 邻域，确保 Q=12 窄峰精准穿过节点圆心（解决 P1-06）
        val freqSet = ArrayList<Double>(BASE_PLOT_FREQS.size + bands.size * 7)
        for (f in BASE_PLOT_FREQS) freqSet += f
        for (b in bands) {
            if (!b.enabled) continue
            val fc = b.freqHz.toDouble().coerceIn(20.0, 20_000.0)
            freqSet += fc
            if (b.q > 1.5f) {
                val halfBw = (fc / (2.0 * b.q.toDouble())).coerceAtLeast(1.0)
                for (mult in doubleArrayOf(-2.0, -1.0, -0.5, 0.5, 1.0, 2.0)) {
                    val p = fc + halfBw * mult
                    if (p in 20.0..20_000.0) freqSet += p
                }
            }
            if ((b.filterType == EqFilterType.LOW_SHELF || b.filterType == EqFilterType.HIGH_SHELF) && b.q > 0.72f) {
                val A = 10.0.pow(abs(b.gainDb.toDouble()) * 0.025)
                val sqrtA = sqrt(A)
                for (cand in doubleArrayOf(fc * sqrtA, fc / sqrtA)) {
                    if (cand in 20.0..20_000.0) freqSet += cand
                }
            }
        }
        freqSet.sort()
        val dedupFreqs = ArrayList<Double>(freqSet.size)
        var lastF = -1.0
        for (f in freqSet) {
            if (lastF < 0.0 || abs(f - lastF) / lastF > 1e-4) {
                dedupFreqs += f
                lastF = f
            }
        }
        val adaptiveFreqs = DoubleArray(dedupFreqs.size) { dedupFreqs[it] }
        val adaptiveNormX = FloatArray(adaptiveFreqs.size) { freqToNormalizedX(adaptiveFreqs[it].toFloat()) }

        val mainCurveDb = if (config.enabled && activeMainBiquads.isNotEmpty()) {
            evaluateCurveDb(adaptiveFreqs, activeMainBiquads, srD)
        } else {
            FloatArray(adaptiveFreqs.size)
        }
        val selectedSingle = bandBiquads.getOrNull(selectedIndex)
        val selectedBandCurveDb = if (config.enabled && selectedSingle != null && !selectedSingle.isIdentity) {
            evaluateCurveDb(adaptiveFreqs, listOf(selectedSingle), srD)
        } else {
            FloatArray(adaptiveFreqs.size)
        }

        val loudBiquads = buildLoudnessBiquads(config.loudnessEnabled, config.loudnessStrengthPercent, srD)
        val combinedBiquads = ArrayList<BiquadCoeffs>(activeMainBiquads.size + loudBiquads.size)
        if (config.enabled) combinedBiquads.addAll(activeMainBiquads)
        combinedBiquads.addAll(loudBiquads)

        val totalWithLoudnessDb = if (config.loudnessEnabled && loudBiquads.isNotEmpty()) {
            evaluateCurveDb(adaptiveFreqs, combinedBiquads, srD)
        } else {
            null
        }

        val manualPreamp = if (config.enabled) config.preampDb.coerceIn(EqConfig.MIN_PREAMP_DB, EqConfig.MAX_PREAMP_DB) else 0f
        val peakBoostDb = if (combinedBiquads.isNotEmpty()) {
            computePeakBoostDb(if (config.enabled) bands else emptyList(), combinedBiquads, srD)
        } else {
            0f
        }
        val autoCompDb = if (config.autoPreamp && (combinedBiquads.isNotEmpty() || manualPreamp > 0.05f)) {
            val combinedPeak = manualPreamp + peakBoostDb
            if (combinedPeak > 0.05f) -combinedPeak else 0f
        } else {
            0f
        }
        val effectivePreampDb = (manualPreamp + autoCompDb).coerceIn(-60f, EqConfig.MAX_PREAMP_DB)

        return EqCurveSnapshot(
            sampleRateHz = sr,
            adaptiveFreqsHz = adaptiveFreqs,
            adaptiveNormX = adaptiveNormX,
            mainCurveDb = mainCurveDb,
            selectedBandCurveDb = selectedBandCurveDb,
            totalWithLoudnessDb = totalWithLoudnessDb,
            peakBoostDb = peakBoostDb,
            autoCompDb = autoCompDb,
            effectivePreampDb = effectivePreampDb,
        )
    }

    fun freqToNormalizedX(freqHz: Float, minHz: Float = 20f, maxHz: Float = 20_000f): Float {
        val clamped = freqHz.coerceIn(minHz, maxHz)
        return (ln(clamped / minHz) / ln(maxHz / minHz)).coerceIn(0f, 1f)
    }

    fun normalizedXToFreq(x: Float, minHz: Float = 20f, maxHz: Float = 20_000f): Float {
        val t = x.coerceIn(0f, 1f)
        return (minHz * (maxHz / minHz).toDouble().pow(t.toDouble())).toFloat()
    }

    fun formatFreqLabel(freqHz: Float): String {
        val f = freqHz.coerceIn(20f, 20_000f)
        return when {
            f >= 10_000f -> String.format(Locale.ROOT, "%.1fk", f / 1000f).removeSuffix(".0k").let { if (it.endsWith("k")) it else "${it}k" }
            f >= 1000f -> String.format(Locale.ROOT, "%.2fk", f / 1000f).replace(Regex("0+k$"), "k").replace(".k", "k")
            else -> "${f.roundToInt()}"
        }
    }

    fun formatFreqWithUnit(freqHz: Float): String {
        val f = freqHz.coerceIn(20f, 20_000f)
        return if (f >= 1000f) {
            val s = String.format(Locale.ROOT, "%.2f", f / 1000f).trimEnd('0').trimEnd('.')
            "$s kHz"
        } else {
            "${f.roundToInt()} Hz"
        }
    }
}

/**
 * 工业级 REW / AutoEQ / Equalizer APO `ParametricEQ.txt` 双向解析与导出器（解决 P1-09 ~ P1-12）：
 * - 兼容前导小数点（`.70` / `-.5`）、逗号小数（`-2,8` / `0,71`）、kHz、`LSQ`/`HSQ`、REW `LS 6dB/12dB` 斜率；
 * - 对非法频率/Q、缺失 Gain、不支持类型、参数钳位全部返回明确 `warnings` 不静默篡改；
 * - 导出严格采用 `Locale.ROOT` 且前级仅统计导出的 EQ 频段（不混入未导出的等响度补偿）。
 */
object AutoEqParser {
    data class ParseResult(
        val preampDb: Float,
        val hasExplicitPreamp: Boolean,
        val bands: List<EqBand>,
        val skippedLines: Int,
        val truncatedToMax: Boolean,
        val warnings: List<String> = emptyList(),
    )

    private const val NUM_PAT = """[+-]?(?:\d+(?:[.,]\d+)?|[.,]\d+)"""
    private val preampRegex = Regex("""(?i)^\s*Preamp\s*:\s*($NUM_PAT)(?:\s*dB)?\s*$""")
    private val filterHeaderRegex = Regex("""(?i)^\s*Filter(?:\s+\d+)?\s*:\s*(ON|OFF)\s+([A-Z0-9]+)(?:\s+(6|12|24)\s*dB)?\b(.*)$""")
    private val fcRegex = Regex("""(?i)\bFc\s+($NUM_PAT)(?:\s*(kHz|Hz))?(?=\s|$)""")
    private val gainRegex = Regex("""(?i)\bGain\s+($NUM_PAT)(?:\s*dB)?(?=\s|$)""")
    private val qRegex = Regex("""(?i)\bQ\s+($NUM_PAT)(?=\s|$)""")

    private fun parseLocaleFloat(token: String?): Float? =
        token?.trim()?.replace(',', '.')?.toFloatOrNull()?.takeIf { it.isFinite() }

    fun parse(rawText: String): ParseResult {
        var preampDb = 0f
        var hasExplicitPreamp = false
        val parsed = ArrayList<EqBand>(EqConfig.MAX_BANDS)
        val warnings = ArrayList<String>()
        var skipped = 0
        var truncated = false

        rawText.lineSequence().forEachIndexed { lineIdx, rawLine ->
            val lineNo = lineIdx + 1
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachIndexed

            if (line.startsWith("Preamp", ignoreCase = true)) {
                val preMatch = preampRegex.find(line)
                val parsedPre = parseLocaleFloat(preMatch?.groupValues?.getOrNull(1))
                if (parsedPre != null) {
                    val clamped = parsedPre.coerceIn(EqConfig.MIN_PREAMP_DB, EqConfig.MAX_PREAMP_DB)
                    if (abs(clamped - parsedPre) > 0.01f) {
                        warnings += "第 ${lineNo} 行 Preamp %.1f dB 超出范围已限为 %.1f dB".format(Locale.ROOT, parsedPre, clamped)
                    }
                    preampDb = clamped
                    hasExplicitPreamp = true
                } else {
                    skipped++
                    warnings += "第 ${lineNo} 行 Preamp 数值格式无效，已跳过"
                }
                return@forEachIndexed
            }

            val fMatch = filterHeaderRegex.find(line)
            if (fMatch == null) {
                skipped++
                warnings += "第 ${lineNo} 行非标准 Filter 语句，已跳过"
                return@forEachIndexed
            }

            val enabled = fMatch.groupValues[1].equals("ON", ignoreCase = true)
            val typeToken = fMatch.groupValues[2].uppercase(Locale.ROOT)
            val slopeToken = fMatch.groupValues[3]
            val rest = fMatch.groupValues[4]

            if (slopeToken == "24") {
                skipped++
                warnings += "第 ${lineNo} 行 $typeToken 24dB 高阶斜率当前二阶引擎无法精确表达，已跳过"
                return@forEachIndexed
            }

            val filterType = when (typeToken) {
                "PK", "PEQ", "BELL" -> EqFilterType.PEAK
                "LS", "LSC", "LSQ", "LOWSHELF" -> EqFilterType.LOW_SHELF
                "HS", "HSC", "HSQ", "HIGHSHELF" -> EqFilterType.HIGH_SHELF
                "HP", "HPQ", "HIGHPASS" -> EqFilterType.HIGH_PASS
                "LP", "LPQ", "LOWPASS" -> EqFilterType.LOW_PASS
                else -> {
                    skipped++
                    warnings += "第 ${lineNo} 行滤波器类型 $typeToken 暂不支持，已跳过"
                    return@forEachIndexed
                }
            }

            val fcMatch = fcRegex.find(rest)
            val rawFreqNum = parseLocaleFloat(fcMatch?.groupValues?.getOrNull(1))
            if (rawFreqNum == null || rawFreqNum <= 0f) {
                skipped++
                warnings += "第 ${lineNo} 行中心频率 Fc 缺失或非正数，已跳过"
                return@forEachIndexed
            }
            val unit = fcMatch?.groupValues?.getOrNull(2).orEmpty()
            val rawFreqHz = if (unit.equals("kHz", ignoreCase = true)) rawFreqNum * 1000f else rawFreqNum
            val clampedFreq = rawFreqHz.coerceIn(EqBand.MIN_FREQ_HZ, EqBand.MAX_FREQ_HZ)
            if (abs(clampedFreq - rawFreqHz) > 0.5f) {
                warnings += "第 ${lineNo} 行 Fc %.1f Hz 超出 20~20000Hz 已钳位为 %.0f Hz".format(Locale.ROOT, rawFreqHz, clampedFreq)
            }

            val gainMatch = gainRegex.find(rest)
            val rawGain = parseLocaleFloat(gainMatch?.groupValues?.getOrNull(1))
            if (filterType.usesGain && rawGain == null) {
                skipped++
                warnings += "第 ${lineNo} 行 ${filterType.shortLabel} 缺少有效 Gain 参数，已跳过"
                return@forEachIndexed
            }
            val clampedGain = if (filterType.usesGain) {
                val g = rawGain!!
                val cg = g.coerceIn(EqBand.MIN_GAIN_DB, EqBand.MAX_GAIN_DB)
                if (abs(cg - g) > 0.01f) {
                    warnings += "第 ${lineNo} 行 Gain %.1f dB 已钳位为 %.1f dB".format(Locale.ROOT, g, cg)
                }
                cg
            } else {
                0f
            }

            val qMatch = qRegex.find(rest)
            val rawQ = if (qMatch != null) {
                val parsedQ = parseLocaleFloat(qMatch.groupValues[1])
                if (parsedQ == null || parsedQ <= 0f) {
                    skipped++
                    warnings += "第 ${lineNo} 行 Q 值非正数或格式无效，已跳过"
                    return@forEachIndexed
                }
                parsedQ
            } else {
                when (slopeToken) {
                    "6" -> 0.50f
                    "12" -> 0.71f
                    else -> filterType.defaultQ
                }
            }
            val clampedQ = rawQ.coerceIn(EqBand.MIN_Q, EqBand.MAX_Q)
            if (abs(clampedQ - rawQ) > 0.01f) {
                warnings += "第 ${lineNo} 行 Q %.2f 已钳位为 %.2f".format(Locale.ROOT, rawQ, clampedQ)
            }

            if (parsed.size >= EqConfig.MAX_BANDS) {
                truncated = true
                return@forEachIndexed
            }
            parsed += EqBand(
                id = parsed.size + 1,
                enabled = enabled,
                filterType = filterType,
                freqHz = clampedFreq,
                gainDb = clampedGain,
                q = clampedQ,
            )
        }

        return ParseResult(
            preampDb = preampDb,
            hasExplicitPreamp = hasExplicitPreamp,
            bands = parsed,
            skippedLines = skipped,
            truncatedToMax = truncated,
            warnings = warnings,
        )
    }

    /** 将当前 EQ 频段导出为标准 Equalizer APO / REW `ParametricEQ.txt`（Locale.ROOT，前级仅按导出的 EQ 频段计算）。 */
    fun export(config: EqConfig, sampleRateHz: Int = EqResponseMath.DEFAULT_REF_SAMPLE_RATE): String {
        val sb = StringBuilder(512)
        val bands = config.activeBands()
        val exportAutoComp = EqResponseMath.computeAutoPreampCompensationDb(
            config = config.copy(enabled = true, loudnessEnabled = false),
            sampleRate = sampleRateHz.toDouble(),
            includeLoudness = false,
        )
        val exportPreamp = (config.preampDb + exportAutoComp).coerceIn(EqConfig.MIN_PREAMP_DB, EqConfig.MAX_PREAMP_DB)
        sb.append(String.format(Locale.ROOT, "Preamp: %.1f dB\n", exportPreamp))
        bands.forEachIndexed { idx, band ->
            val state = if (band.enabled) "ON" else "OFF"
            val freqStr = if (band.freqHz >= 100f) {
                "${band.freqHz.roundToInt()}"
            } else {
                String.format(Locale.ROOT, "%.1f", band.freqHz)
            }
            if (band.filterType.usesGain) {
                sb.append(
                    String.format(
                        Locale.ROOT,
                        "Filter %d: %s %s Fc %s Hz Gain %.1f dB Q %.2f\n",
                        idx + 1,
                        state,
                        band.filterType.apoCode,
                        freqStr,
                        band.gainDb,
                        band.q,
                    ),
                )
            } else {
                sb.append(
                    String.format(
                        Locale.ROOT,
                        "Filter %d: %s %s Fc %s Hz Q %.2f\n",
                        idx + 1,
                        state,
                        band.filterType.apoCode,
                        freqStr,
                        band.q,
                    ),
                )
            }
        }
        return sb.toString().trimEnd()
    }
}

/** EqConfig JSON 持久化编解码器（支持冷启轻量激活态与自定义预设库分离存储，解决 P2-17）。 */
object EqConfigCodec {
    /** 仅编码当前实时播放所需的轻量配置（不含 customPresets，用于极轻冷启 bootMetaPrefs）。 */
    fun encodeActiveOnly(config: EqConfig): String = encodeInternal(config, includeCustomPresets = false)

    /** 编码完整配置（含 customPresets，用于全量持久化与单测）。 */
    fun encode(config: EqConfig): String = encodeInternal(config, includeCustomPresets = true)

    fun encodeCustomPresets(presets: List<EqPreset>): String = JSONArray().apply {
        presets.take(EqConfig.MAX_CUSTOM_PRESETS).forEach { put(encodePresetObj(it)) }
    }.toString()

    fun decodeCustomPresets(raw: String?): List<EqPreset> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { decodePresetArray(JSONArray(raw)) }.getOrElse { emptyList() }
    }

    private fun encodeInternal(config: EqConfig, includeCustomPresets: Boolean): String = JSONObject().apply {
        put("v", 2)
        put("enabled", config.enabled)
        put("mode", config.mode.name)
        put("preampDb", config.preampDb.toDouble())
        put("autoPreamp", config.autoPreamp)
        put("loudnessEnabled", config.loudnessEnabled)
        put("loudnessStrength", config.loudnessStrengthPercent.coerceIn(0, 100))
        put("volumeBalanceEnabled", config.volumeBalanceEnabled)
        put("volumeBalanceTargetLufs", config.volumeBalanceTargetLufs.coerceIn(
            EqConfig.MIN_VOLUME_BALANCE_TARGET_LUFS,
            EqConfig.MAX_VOLUME_BALANCE_TARGET_LUFS,
        ).toDouble())
        put("applyCarPlay", config.applyToCarPlayMedia)
        put("autoGenreEnabled", config.autoGenreEnabled)
        if (config.genrePresetMap.isNotEmpty()) {
            put("genreMap", JSONObject().apply {
                config.genrePresetMap.forEach { (k, v) -> put(k, v) }
            })
        }
        put("geqPresetId", config.activeGeqPresetId)
        put("peqPresetId", config.activePeqPresetId)
        put("geq", JSONArray().apply { config.geqGainsDb.forEach { put(it.toDouble()) } })
        put("peq", encodeBands(config.peqBands))
        config.savedSnapshot?.let { snap ->
            put("savedSnapshot", JSONObject().apply {
                put("mode", snap.mode.name)
                put("preampDb", snap.preampDb.toDouble())
                put("autoPreamp", snap.autoPreamp)
                put("geqPresetId", snap.activeGeqPresetId)
                put("peqPresetId", snap.activePeqPresetId)
                put("geq", JSONArray().apply { snap.geqGainsDb.forEach { put(it.toDouble()) } })
                put("peq", encodeBands(snap.peqBands))
                put("savedAtMs", snap.savedAtMs)
            })
        }
        if (includeCustomPresets) {
            put("customPresets", JSONArray().apply {
                config.customPresets.take(EqConfig.MAX_CUSTOM_PRESETS).forEach { put(encodePresetObj(it)) }
            })
        }
    }.toString()

    fun decode(raw: String?, externalCustomPresets: List<EqPreset>? = null): EqConfig {
        if (raw.isNullOrBlank()) {
            return if (externalCustomPresets != null) EqConfig(customPresets = externalCustomPresets) else EqConfig()
        }
        return runCatching {
            val obj = JSONObject(raw)
            val mode = EqMode.entries.firstOrNull { it.name == obj.optString("mode") } ?: EqMode.GRAPHIC_10
            val geqArr = obj.optJSONArray("geq")
            val geq = List(10) { idx ->
                if (geqArr != null && idx < geqArr.length()) {
                    geqArr.optDouble(idx, 0.0).toFloat().coerceIn(EqBand.GEQ_MIN_GAIN_DB, EqBand.GEQ_MAX_GAIN_DB)
                } else {
                    0f
                }
            }
            val peq = decodeBands(obj.optJSONArray("peq")).ifEmpty { EqConfig.defaultPeqBands() }
            val legacyPresetId = obj.optString("presetId", "")
            val geqPresetId = obj.optString("geqPresetId").ifBlank {
                if (mode == EqMode.GRAPHIC_10 && legacyPresetId.isNotBlank()) legacyPresetId else EqConfig.PRESET_FLAT_ID
            }
            val peqPresetId = obj.optString("peqPresetId").ifBlank {
                if (mode == EqMode.PARAMETRIC && legacyPresetId.isNotBlank()) legacyPresetId else EqConfig.PRESET_CUSTOM_ID
            }
            val customPresets = externalCustomPresets ?: decodePresetArray(obj.optJSONArray("customPresets"))
            val savedSnapshot = obj.optJSONObject("savedSnapshot")?.let { sObj ->
                val sMode = EqMode.entries.firstOrNull { it.name == sObj.optString("mode") } ?: EqMode.GRAPHIC_10
                val sGeqArr = sObj.optJSONArray("geq")
                val sGeq = List(10) { idx ->
                    if (sGeqArr != null && idx < sGeqArr.length()) {
                        sGeqArr.optDouble(idx, 0.0).toFloat().coerceIn(EqBand.GEQ_MIN_GAIN_DB, EqBand.GEQ_MAX_GAIN_DB)
                    } else {
                        0f
                    }
                }
                val sPeq = decodeBands(sObj.optJSONArray("peq")).ifEmpty { EqConfig.defaultPeqBands() }
                EqSavedSnapshot(
                    mode = sMode,
                    preampDb = sObj.optDouble("preampDb", 0.0).toFloat()
                        .coerceIn(EqConfig.MIN_PREAMP_DB, EqConfig.MAX_PREAMP_DB),
                    autoPreamp = sObj.optBoolean("autoPreamp", true),
                    activeGeqPresetId = sObj.optString("geqPresetId").ifBlank { EqConfig.PRESET_FLAT_ID },
                    activePeqPresetId = sObj.optString("peqPresetId").ifBlank { EqConfig.PRESET_CUSTOM_ID },
                    geqGainsDb = sGeq,
                    peqBands = sPeq,
                    savedAtMs = sObj.optLong("savedAtMs", 0L),
                )
            }
            val genreMapObj = obj.optJSONObject("genreMap")
            val genrePresetMap = if (genreMapObj != null) {
                buildMap {
                    val keys = genreMapObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = genreMapObj.optString(k)
                        // 仅接收合法非负整数 genreCode 字符串（如 "1" / "36" / "0" / 自定义扩展编码）
                        val parsedCode = k.toIntOrNull()
                        if (parsedCode != null && parsedCode >= 0 && v.isNotBlank()) {
                            put(parsedCode.toString(), v)
                        }
                    }
                }
            } else {
                emptyMap()
            }
            EqConfig(
                enabled = obj.optBoolean("enabled", false),
                mode = mode,
                preampDb = obj.optDouble("preampDb", 0.0).toFloat()
                    .coerceIn(EqConfig.MIN_PREAMP_DB, EqConfig.MAX_PREAMP_DB),
                autoPreamp = obj.optBoolean("autoPreamp", true),
                loudnessEnabled = obj.optBoolean("loudnessEnabled", false),
                loudnessStrengthPercent = obj.optInt("loudnessStrength", 50).coerceIn(0, 100),
                volumeBalanceEnabled = obj.optBoolean("volumeBalanceEnabled", false),
                volumeBalanceTargetLufs = obj.optDouble(
                    "volumeBalanceTargetLufs",
                    EqConfig.DEFAULT_VOLUME_BALANCE_TARGET_LUFS.toDouble(),
                ).toFloat().coerceIn(
                    EqConfig.MIN_VOLUME_BALANCE_TARGET_LUFS,
                    EqConfig.MAX_VOLUME_BALANCE_TARGET_LUFS,
                ),
                applyToCarPlayMedia = obj.optBoolean("applyCarPlay", true),
                activeGeqPresetId = geqPresetId,
                activePeqPresetId = peqPresetId,
                geqGainsDb = geq,
                peqBands = peq,
                customPresets = customPresets,
                savedSnapshot = savedSnapshot,
                autoGenreEnabled = obj.optBoolean("autoGenreEnabled", false),
                genrePresetMap = genrePresetMap,
            )
        }.getOrElse {
            if (externalCustomPresets != null) EqConfig(customPresets = externalCustomPresets) else EqConfig()
        }
    }

    private fun encodePresetObj(p: EqPreset): JSONObject = JSONObject().apply {
        put("id", p.id)
        put("name", p.name)
        put("desc", p.description)
        put("mode", p.mode.name)
        put("preampDb", p.preampDb.toDouble())
        put("autoPreamp", p.autoPreamp)
        if (p.mode == EqMode.GRAPHIC_10) {
            put("geq", JSONArray().apply { p.geqGainsDb.forEach { put(it.toDouble()) } })
        } else {
            put("peq", encodeBands(p.peqBands))
        }
    }

    private fun decodePresetArray(arr: JSONArray?): List<EqPreset> {
        if (arr == null || arr.length() == 0) return emptyList()
        val list = ArrayList<EqPreset>(arr.length().coerceAtMost(EqConfig.MAX_CUSTOM_PRESETS))
        for (i in 0 until arr.length()) {
            val pObj = arr.optJSONObject(i) ?: continue
            val pid = pObj.optString("id")
            if (pid.isBlank()) continue
            val pname = pObj.optString("name")
            if (pname.isBlank()) continue
            val pMode = EqMode.entries.firstOrNull { it.name == pObj.optString("mode") } ?: EqMode.GRAPHIC_10
            val pGeqArr = pObj.optJSONArray("geq")
            val pGeq = List(10) { idx ->
                if (pGeqArr != null && idx < pGeqArr.length()) {
                    pGeqArr.optDouble(idx, 0.0).toFloat().coerceIn(EqBand.GEQ_MIN_GAIN_DB, EqBand.GEQ_MAX_GAIN_DB)
                } else {
                    0f
                }
            }
            val pPeq = if (pMode == EqMode.PARAMETRIC) decodeBands(pObj.optJSONArray("peq")) else emptyList()
            val preamp = pObj.optDouble("preampDb", 0.0).toFloat().coerceIn(EqConfig.MIN_PREAMP_DB, EqConfig.MAX_PREAMP_DB)
            val defaultAuto = !(preamp < -0.1f)
            list += EqPreset(
                id = pid,
                name = pname,
                description = pObj.optString("desc", ""),
                mode = pMode,
                preampDb = preamp,
                autoPreamp = if (pObj.has("autoPreamp")) pObj.optBoolean("autoPreamp", true) else defaultAuto,
                geqGainsDb = if (pMode == EqMode.GRAPHIC_10) pGeq else EqConfig.FLAT_GEQ_GAINS,
                peqBands = pPeq,
                isBuiltIn = false,
            )
            if (list.size >= EqConfig.MAX_CUSTOM_PRESETS) break
        }
        return list
    }

    private fun encodeBands(bands: List<EqBand>): JSONArray = JSONArray().apply {
        bands.take(EqConfig.MAX_BANDS).forEach { b ->
            put(JSONObject().apply {
                put("id", b.id)
                put("en", b.enabled)
                put("t", b.filterType.code)
                put("f", b.freqHz.toDouble())
                put("g", b.gainDb.toDouble())
                put("q", b.q.toDouble())
            })
        }
    }

    private fun decodeBands(arr: JSONArray?): List<EqBand> {
        if (arr == null || arr.length() == 0) return emptyList()
        val list = ArrayList<EqBand>(arr.length().coerceAtMost(EqConfig.MAX_BANDS))
        val limit = arr.length().coerceAtMost(EqConfig.MAX_BANDS)
        for (i in 0 until limit) {
            val b = arr.optJSONObject(i) ?: continue
            val fType = EqFilterType.fromCode(b.optInt("t", 0))
            list += EqBand(
                id = b.optInt("id", i + 1),
                enabled = b.optBoolean("en", true),
                filterType = fType,
                freqHz = b.optDouble("f", 1000.0).toFloat(),
                gainDb = b.optDouble("g", 0.0).toFloat(),
                q = b.optDouble("q", fType.defaultQ.toDouble()).toFloat(),
            ).sanitized()
        }
        return list
    }
}
