package com.qqmusic.car.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.abs

class EqEngineAndAutoEqTest {

    @Test
    fun `Vicanek matched peaking preserves 16kHz gain at 48kHz and boost-cut cancels exactly`() {
        val boost = EqResponseMath.designBiquad(EqFilterType.PEAK, 16_000.0, 6.0, 1.41, 48_000.0)
        val cut = EqResponseMath.designBiquad(EqFilterType.PEAK, 16_000.0, -6.0, 1.41, 48_000.0)

        val grid = doubleArrayOf(31.0, 250.0, 1000.0, 8000.0, 16_000.0, 20_000.0)
        val boostCurve = EqResponseMath.evaluateCurveDb(grid, listOf(boost), 48_000.0)
        assertEquals(6.0f, boostCurve[4], 0.02f)
        assertTrue("DC/低频应接近 0dB: ${boostCurve[0]}", abs(boostCurve[0]) < 0.05f)

        val cancelCurve = EqResponseMath.evaluateCurveDb(grid, listOf(boost, cut), 48_000.0)
        for (v in cancelCurve) {
            assertTrue("Boost+Cut 级联残差应 < 0.001dB，实际=$v", abs(v) < 0.001f)
        }
    }

    @Test
    fun `Vicanek high-shelf and low-shelf match corner half-gain and inverse cleanly`() {
        val hsPos = EqResponseMath.designBiquad(EqFilterType.HIGH_SHELF, 10_000.0, 6.0, 0.7071, 48_000.0)
        val hsNeg = EqResponseMath.designBiquad(EqFilterType.HIGH_SHELF, 10_000.0, -6.0, 0.7071, 48_000.0)
        val hsPoints = doubleArrayOf(100.0, 10_000.0, 18_000.0)
        val hsDb = EqResponseMath.evaluateCurveDb(hsPoints, listOf(hsPos), 48_000.0)
        assertEquals(0.0f, hsDb[0], 0.05f)
        assertEquals(3.0f, hsDb[1], 0.05f)
        assertTrue("18kHz 高架应接近 +6dB 无高频崩塌，实际=${hsDb[2]}", hsDb[2] > 5.2f)

        val hsCancel = EqResponseMath.evaluateCurveDb(hsPoints, listOf(hsPos, hsNeg), 48_000.0)
        for (v in hsCancel) {
            assertTrue("HighShelf Boost+Cut 应精确互逆，实际=$v", abs(v) < 0.001f)
        }

        val lsPos = EqResponseMath.designBiquad(EqFilterType.LOW_SHELF, 100.0, 6.0, 0.7071, 48_000.0)
        val lsNeg = EqResponseMath.designBiquad(EqFilterType.LOW_SHELF, 100.0, -6.0, 0.7071, 48_000.0)
        val lsPoints = doubleArrayOf(30.0, 100.0, 5000.0)
        val lsDb = EqResponseMath.evaluateCurveDb(lsPoints, listOf(lsPos), 48_000.0)
        assertTrue("30Hz 低架应 > +5.5dB，实际=${lsDb[0]}", lsDb[0] > 5.5f)
        assertEquals(3.0f, lsDb[1], 0.05f)
        assertEquals(0.0f, lsDb[2], 0.05f)
        val lsCancel = EqResponseMath.evaluateCurveDb(lsPoints, listOf(lsPos, lsNeg), 48_000.0)
        for (v in lsCancel) {
            assertTrue("LowShelf Boost+Cut 应精确互逆，实际=$v", abs(v) < 0.001f)
        }
    }

    @Test
    fun `P0-01 regression - high-shelf negative gain near Nyquist and full extreme matrix are strictly stable`() {
        val deadlyCases = listOf(
            Triple(44_100.0, 16_000.0, -12.0 to 0.71),
            Triple(44_100.0, 16_000.0, -15.0 to 0.71),
            Triple(48_000.0, 16_000.0, -15.0 to 0.71),
            Triple(48_000.0, 20_000.0, -12.0 to 1.50),
        )
        for ((sr, fc, gq) in deadlyCases) {
            val (gain, q) = gq
            val c = EqResponseMath.designBiquad(EqFilterType.HIGH_SHELF, fc, gain, q, sr)
            assertTrue(
                "高架负增益致命参数必须严格稳定 (sr=$sr, fc=$fc, gain=$gain, q=$q): $c",
                c.isStrictlyStable,
            )
            assertTrue("极点模平方 |a2| 必须 < 0.99999，实际=${abs(c.a2)}", abs(c.a2) < 0.99999)
        }

        // 全参数极限矩阵稳定性扫频
        val sampleRates = doubleArrayOf(44_100.0, 48_000.0, 96_000.0)
        val freqs = doubleArrayOf(20.0, 100.0, 1000.0, 12_000.0, 16_000.0, 20_000.0)
        val gains = doubleArrayOf(-15.0, -12.0, -6.0, 6.0, 12.0, 15.0)
        val qs = doubleArrayOf(0.20, 0.71, 2.0, 12.0)
        for (sr in sampleRates) {
            for (type in EqFilterType.entries) {
                for (f in freqs) {
                    for (g in gains) {
                        for (q in qs) {
                            val c = EqResponseMath.designBiquad(type, f, g, q, sr)
                            assertTrue(
                                "极限参数必须严格稳定: type=$type sr=$sr f=$f g=$g q=$q -> $c",
                                c.isStrictlyStable,
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `P2-04 regression - Vicanek stationary-point peak locks center frequency at 20kHz without leftward drift`() {
        val peak = EqResponseMath.designBiquad(EqFilterType.PEAK, 20_000.0, 15.0, 0.5, 48_000.0)
        assertTrue(peak.isStrictlyStable)
        val grid = doubleArrayOf(12_000.0, 15_800.0, 18_000.0, 20_000.0)
        val curve = EqResponseMath.evaluateCurveDb(grid, listOf(peak), 48_000.0)
        assertEquals("20kHz 中心点增益应精确命中 +15dB", 15.0f, curve[3], 0.05f)
        assertTrue(
            "15.8kHz 处不应超过 20kHz 峰值发生明显左偏: 15.8k=${curve[1]}, 20k=${curve[3]}",
            curve[1] <= curve[3] + 0.05f,
        )
    }

    @Test
    fun `P1-03 and P1-04 regression - auto preamp catches offset High-Q shelf resonance and unlocks beyond -24dB`() {
        // P1-03：高 Q LowShelf (250Hz / -15dB / Q=12) 在 ~386Hz 处产生约 +19.8dB 偏移共振峰
        val highQShelfCfg = EqConfig(
            enabled = true,
            mode = EqMode.PARAMETRIC,
            autoPreamp = true,
            peqBands = listOf(
                EqBand(1, true, EqFilterType.LOW_SHELF, 250f, -15f, 12.0f),
            ),
        )
        val shelfComp = EqResponseMath.computeAutoPreampCompensationDb(highQShelfCfg, 48_000.0)
        assertTrue(
            "应精准捕捉高 Q LowShelf 约 +19.8dB 偏移共振峰，实际补偿=$shelfComp",
            shelfComp in -20.5f..-19.3f,
        )

        // P1-04：双 +15dB Peak 叠加 (+30dB) + 手动前级 +3dB => 总峰值 +33dB，需补偿 -33dB 使有效总前级 = -30dB
        val stackedPeakCfg = EqConfig(
            enabled = true,
            mode = EqMode.PARAMETRIC,
            preampDb = 3.0f,
            autoPreamp = true,
            peqBands = listOf(
                EqBand(1, true, EqFilterType.PEAK, 1000f, 15f, 1.41f),
                EqBand(2, true, EqFilterType.PEAK, 1000f, 15f, 1.41f),
            ),
        )
        val snapshot = EqResponseMath.analyzeForUi(
            config = stackedPeakCfg,
            bands = stackedPeakCfg.activeBands(),
            selectedIndex = 0,
            sampleRateHz = 48_000,
        )
        assertEquals("有效总前级应精确压低至 -30.0 dB，不受旧 -24 dB 截断", -30.0f, snapshot.effectivePreampDb, 0.1f)
        assertEquals("自动补偿应覆盖手动 +3dB 前级，等于 -33.0 dB", -33.0f, snapshot.autoCompDb, 0.1f)
    }

    @Test
    fun `P1-05 and P1-06 regression - analyzeForUi adaptive grid hits exact Q12 narrow peak and tracks sampleRate`() {
        val narrowPeakCfg = EqConfig(
            enabled = true,
            mode = EqMode.PARAMETRIC,
            autoPreamp = true,
            peqBands = listOf(
                EqBand(1, true, EqFilterType.PEAK, 1052f, 15.0f, 12.0f),
            ),
        )
        val snap = EqResponseMath.analyzeForUi(
            config = narrowPeakCfg,
            bands = narrowPeakCfg.activeBands(),
            selectedIndex = 0,
            sampleRateHz = 48_000,
        )
        val maxMain = snap.mainCurveDb.maxOrNull() ?: 0f
        val maxSelected = snap.selectedBandCurveDb.maxOrNull() ?: 0f
        assertEquals("自适应加密网格主曲线峰值必须精准穿过 +15.0dB 节点圆心", 15.0f, maxMain, 0.05f)
        assertEquals("单带包络曲线峰值必须精准穿过 +15.0dB", 15.0f, maxSelected, 0.05f)

        // 44.1kHz vs 48kHz 真实采样率对高频低通滚降点响应不同
        val lpfCfg = EqConfig(
            enabled = true,
            mode = EqMode.PARAMETRIC,
            peqBands = listOf(EqBand(1, true, EqFilterType.LOW_PASS, 18_000f, 0f, 0.71f)),
        )
        val snap44 = EqResponseMath.analyzeForUi(lpfCfg, lpfCfg.activeBands(), 0, 44_100)
        val snap48 = EqResponseMath.analyzeForUi(lpfCfg, lpfCfg.activeBands(), 0, 48_000)
        assertEquals(44_100, snap44.sampleRateHz)
        assertEquals(48_000, snap48.sampleRateHz)
        assertTrue(
            "44.1kHz 与 48kHz 在 20kHz 处的 LPF 响应应随真实采样率变化",
            abs(snap44.mainCurveDb.last() - snap48.mainCurveDb.last()) > 1.0f,
        )
    }

    @Test
    fun `ISO 226 loudness defaults to off and works independently when main EQ is disabled`() {
        val defaultCfg = EqConfig()
        assertFalse("ISO 226 等响度默认必须关闭", defaultCfg.loudnessEnabled)
        assertFalse("主 EQ 默认关闭", defaultCfg.enabled)
        assertTrue("无线 CarPlay 联动默认开启", defaultCfg.applyToCarPlayMedia)
        assertFalse("两者均关闭时不应激活处理", defaultCfg.isAnyProcessingActive())

        val loudnessOnly = defaultCfg.copy(enabled = false, loudnessEnabled = true, loudnessStrengthPercent = 60)
        assertTrue("主 EQ 关闭但独立等响度开启时应激活", loudnessOnly.isAnyProcessingActive())

        val loudBiquads = EqResponseMath.buildLoudnessBiquads(true, 60, 48_000.0)
        val pts = doubleArrayOf(40.0, 1000.0, 16_000.0)
        val db = EqResponseMath.evaluateCurveDb(pts, loudBiquads, 48_000.0)
        assertTrue("40Hz 应有明显低频补偿: ${db[0]}", db[0] > 4.0f)
        assertTrue("1kHz 中频应基本平直: ${db[1]}", abs(db[1]) < 0.25f)
        assertTrue("16kHz 应有柔和极高频空气感补偿: ${db[2]}", db[2] > 1.0f)

        val autoComp = EqResponseMath.computeAutoPreampCompensationDb(loudnessOnly)
        assertTrue("开启等响度 + Auto Pre-Amp 应自动给出负防削顶补偿: $autoComp", autoComp < -4.0f)
    }

    @Test
    fun `AutoEqParser parses REW and Equalizer APO ParametricEQ txt and exports roundtrip`() {
        val sample = """
            # REW Car Cabin Calibration
            Preamp: -4.2 dB
            Filter 1: ON LS Fc 105 Hz Gain 3.4 dB Q 0.70
            Filter 2: ON PK Fc 240 Hz Gain -2.8 dB Q 1.80
            Filter 3: OFF PK Fc 500 Hz Gain 1.5 dB Q 2.00
            Filter 4: ON HSC Fc 10.5 kHz Gain 2.2 dB Q 0.71
            Filter 5: ON HPQ Fc 35 Hz Q 0.71
            Filter 6: ON LPQ Fc 18000 Hz Q 0.71
        """.trimIndent()

        val parsed = AutoEqParser.parse(sample)
        assertEquals(-4.2f, parsed.preampDb, 0.01f)
        assertTrue("应识别显式 Preamp 行，避免导入时双重衰减", parsed.hasExplicitPreamp)
        assertEquals(6, parsed.bands.size)
        assertFalse(parsed.truncatedToMax)
        assertTrue("标准样本不应有告警: ${parsed.warnings}", parsed.warnings.isEmpty())

        assertEquals(EqFilterType.LOW_SHELF, parsed.bands[0].filterType)
        assertEquals(105f, parsed.bands[0].freqHz, 0.1f)
        assertEquals(3.4f, parsed.bands[0].gainDb, 0.01f)
        assertTrue(parsed.bands[0].enabled)

        assertFalse("Filter 3 应识别为 OFF", parsed.bands[2].enabled)
        assertEquals(EqFilterType.HIGH_SHELF, parsed.bands[3].filterType)
        assertEquals(10_500f, parsed.bands[3].freqHz, 1f)
        assertEquals(EqFilterType.HIGH_PASS, parsed.bands[4].filterType)
        assertEquals(EqFilterType.LOW_PASS, parsed.bands[5].filterType)

        // 导出再解析往返验证
        val cfg = EqConfig(
            enabled = true,
            mode = EqMode.PARAMETRIC,
            preampDb = parsed.preampDb,
            autoPreamp = false,
            peqBands = parsed.bands,
        )
        val exported = AutoEqParser.export(cfg)
        val reparsed = AutoEqParser.parse(exported)
        assertEquals(parsed.bands.size, reparsed.bands.size)
        assertEquals(parsed.preampDb, reparsed.preampDb, 0.15f)
        for (i in parsed.bands.indices) {
            assertEquals(parsed.bands[i].filterType, reparsed.bands[i].filterType)
            assertEquals(parsed.bands[i].enabled, reparsed.bands[i].enabled)
            assertEquals(parsed.bands[i].freqHz, reparsed.bands[i].freqHz, 1.5f)
            assertEquals(parsed.bands[i].gainDb, reparsed.bands[i].gainDb, 0.15f)
            assertEquals(parsed.bands[i].q, reparsed.bands[i].q, 0.02f)
        }
    }

    @Test
    fun `P1-09 to P1-12 regression - AutoEqParser handles comma decimals, leading dots, REW slopes, warnings, and Locale_ROOT export`() {
        val mixedInput = """
            Preamp: 0,0 dB
            Filter 1: ON LSQ Fc 95 Hz Gain +3,5 dB Q .70
            Filter 2: ON HSQ Fc 1,25 kHz Gain -.5 dB Q 0,85
            Filter 3: ON LS 6dB Fc 80 Hz Gain 2.0 dB
            Filter 4: ON HS 12dB Fc 10000 Hz Gain 1.5 dB
            Filter 5: ON HP 24dB Fc 60 Hz
            Filter 6: ON PK Fc -100 Hz Gain 2 dB Q 1.0
            Filter 7: ON PK Fc 500 Hz Q 1.0
            Filter 8: ON NOCH Fc 1000 Hz Gain -3 dB Q 5.0
        """.trimIndent()

        val res = AutoEqParser.parse(mixedInput)
        assertTrue("显式 Preamp: 0,0 dB 必须置 hasExplicitPreamp=true", res.hasExplicitPreamp)
        assertEquals(0f, res.preampDb, 0.001f)
        assertEquals("应解析前 4 条有效滤波并跳过后 4 条非法/不支持语句", 4, res.bands.size)
        assertEquals(4, res.skippedLines)
        assertEquals(4, res.warnings.size)

        // 逐条验证前导小数点、逗号小数、LSQ/HSQ、6dB/12dB 斜率映射
        assertEquals(EqFilterType.LOW_SHELF, res.bands[0].filterType)
        assertEquals(3.5f, res.bands[0].gainDb, 0.01f)
        assertEquals(0.70f, res.bands[0].q, 0.01f)

        assertEquals(EqFilterType.HIGH_SHELF, res.bands[1].filterType)
        assertEquals(1250f, res.bands[1].freqHz, 0.5f)
        assertEquals(-0.5f, res.bands[1].gainDb, 0.01f)
        assertEquals(0.85f, res.bands[1].q, 0.01f)

        assertEquals("LS 6dB 应映射为 Q=0.50", 0.50f, res.bands[2].q, 0.01f)
        assertEquals("HS 12dB 应映射为 Q=0.71", 0.71f, res.bands[3].q, 0.01f)

        // P1-11 & P1-12：在德语 Locale（逗号小数环境）下导出必须仍输出标准点号，且不得混入未导出的等响度补偿
        val prevLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val cfgWithLoudness = EqConfig(
                enabled = true,
                mode = EqMode.PARAMETRIC,
                preampDb = 0f,
                autoPreamp = true,
                loudnessEnabled = true,
                loudnessStrengthPercent = 100,
                peqBands = listOf(
                    EqBand(1, true, EqFilterType.PEAK, 1000f, 3.0f, 1.41f),
                ),
            )
            val exported = AutoEqParser.export(cfgWithLoudness, 48_000)
            assertFalse("Locale.GERMANY 下导出绝不能包含逗号小数: $exported", exported.contains(','))
            val reparsed = AutoEqParser.parse(exported)
            assertEquals("导出前级应仅补偿 +3.0dB EQ 峰值（-3.0dB），不应混入 +8.5dB 等响度", -3.0f, reparsed.preampDb, 0.15f)
        } finally {
            Locale.setDefault(prevLocale)
        }
    }

    @Test
    fun `P1-13 to P1-15 and P2-11 regression - GEQ and PEQ presets, autoPreamp, reset and highlight stay independent`() {
        val userPeq = listOf(
            EqBand(1, true, EqFilterType.PEAK, 333f, -4.5f, 3.2f),
            EqBand(2, true, EqFilterType.HIGH_SHELF, 11_000f, 2.5f, 0.71f),
        )
        val userGeq = listOf(4f, 3f, 0f, -2f, 0f, 1f, 2f, 1f, 0f, 2f)
        val base = EqConfig(
            enabled = true,
            mode = EqMode.PARAMETRIC,
            activeGeqPresetId = "rock_live",
            activePeqPresetId = "user_peq_1",
            geqGainsDb = userGeq,
            peqBands = userPeq,
            loudnessEnabled = true,
        )

        // 应用自定义 GEQ 预设不得覆盖用户的 PEQ 频段，且保持 activePeqPresetId 不变
        val geqPreset = EqPreset(
            id = "user_geq_1",
            name = "我的图形预设",
            mode = EqMode.GRAPHIC_10,
            preampDb = -1.5f,
            autoPreamp = false,
            geqGainsDb = listOf(2f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 2f),
        )
        val afterGeq = base.applyPreset(geqPreset)
        assertEquals(EqMode.GRAPHIC_10, afterGeq.mode)
        assertEquals("user_geq_1", afterGeq.activeGeqPresetId)
        assertEquals("user_peq_1", afterGeq.activePeqPresetId)
        assertEquals("GEQ 预设绝不能覆盖用户 PEQ 频段", userPeq, afterGeq.peqBands)
        assertFalse("预设自身 autoPreamp=false 必须完整还原", afterGeq.autoPreamp)
        assertEquals(-1.5f, afterGeq.preampDb, 0.01f)
        assertTrue("独立等响度状态应保留", afterGeq.loudnessEnabled)

        // 重置当前模式（GEQ）不得清空 PEQ
        val afterResetGeq = afterGeq.resetCurrentMode()
        assertEquals(EqConfig.FLAT_GEQ_GAINS, afterResetGeq.geqGainsDb)
        assertEquals(EqConfig.PRESET_FLAT_ID, afterResetGeq.activeGeqPresetId)
        assertEquals("重置 GEQ 不得清空 PEQ", userPeq, afterResetGeq.peqBands)
        assertEquals("user_peq_1", afterResetGeq.activePeqPresetId)

        // 切回 PEQ 模式再应用自定义 PEQ 预设，不得覆盖 GEQ
        val peqPreset = EqPreset(
            id = "user_peq_2",
            name = "REW 实测",
            mode = EqMode.PARAMETRIC,
            preampDb = -4.2f,
            autoPreamp = false,
            peqBands = listOf(EqBand(1, true, EqFilterType.PEAK, 180f, -5.0f, 2.5f)),
        )
        val afterPeq = base.applyPreset(peqPreset)
        assertEquals(userGeq, afterPeq.geqGainsDb)
        assertEquals("rock_live", afterPeq.activeGeqPresetId)
        assertEquals("user_peq_2", afterPeq.activePeqPresetId)
        assertFalse(afterPeq.autoPreamp)
        assertEquals(-4.2f, afterPeq.preampDb, 0.01f)
    }

    @Test
    fun `EqConfigCodec preserves GEQ PEQ loudness CarPlay toggle and split storage roundtrip`() {
        val customPresets = listOf(
            EqPreset(
                id = "user_test1",
                name = "领克车舱精调",
                mode = EqMode.PARAMETRIC,
                preampDb = -2.5f,
                autoPreamp = false,
                peqBands = listOf(EqBand(1, true, EqFilterType.PEAK, 250f, -3f, 1.8f)),
            ),
        )
        val original = EqConfig(
            enabled = true,
            mode = EqMode.PARAMETRIC,
            preampDb = -2.5f,
            autoPreamp = true,
            loudnessEnabled = true,
            loudnessStrengthPercent = 75,
            applyToCarPlayMedia = false,
            activeGeqPresetId = "cabin_clean",
            activePeqPresetId = "user_test1",
            geqGainsDb = listOf(3f, 2f, -1f, -2f, 0f, 1f, 2f, 1.5f, 1f, 2.5f),
            peqBands = listOf(
                EqBand(1, true, EqFilterType.LOW_SHELF, 90f, 3.5f, 0.71f),
                EqBand(2, true, EqFilterType.PEAK, 180f, -4.0f, 2.4f),
                EqBand(3, false, EqFilterType.HIGH_PASS, 40f, 0f, 0.71f),
            ),
            customPresets = customPresets,
        )

        // 全量编解码
        val decoded = EqConfigCodec.decode(EqConfigCodec.encode(original))
        assertEquals(original.enabled, decoded.enabled)
        assertEquals(original.mode, decoded.mode)
        assertEquals(original.preampDb, decoded.preampDb, 0.01f)
        assertEquals(original.autoPreamp, decoded.autoPreamp)
        assertEquals(original.loudnessEnabled, decoded.loudnessEnabled)
        assertEquals(original.loudnessStrengthPercent, decoded.loudnessStrengthPercent)
        assertEquals(original.applyToCarPlayMedia, decoded.applyToCarPlayMedia)
        assertEquals("cabin_clean", decoded.activeGeqPresetId)
        assertEquals("user_test1", decoded.activePeqPresetId)
        assertEquals(original.geqGainsDb, decoded.geqGainsDb)
        assertEquals(original.peqBands, decoded.peqBands)
        assertEquals(1, decoded.customPresets.size)
        assertEquals("领克车舱精调", decoded.customPresets[0].name)
        assertFalse(decoded.customPresets[0].autoPreamp)

        // P2-17：轻重分离编码（bootMetaPrefs 仅含激活态 + 异步加载自定义预设库）
        val activeOnlyJson = EqConfigCodec.encodeActiveOnly(original)
        assertFalse("轻量编码不应夹带 customPresets", activeOnlyJson.contains("领克车舱精调"))
        val presetsJson = EqConfigCodec.encodeCustomPresets(customPresets)
        val decodedPresets = EqConfigCodec.decodeCustomPresets(presetsJson)
        val splitDecoded = EqConfigCodec.decode(activeOnlyJson, externalCustomPresets = decodedPresets)
        assertEquals(original, splitDecoded)

        // v1 旧数据格式向后兼容（仅带 presetId）
        val legacyJson = """{"v":1,"enabled":true,"mode":"GRAPHIC_10","presetId":"deep_bass"}"""
        val legacyDecoded = EqConfigCodec.decode(legacyJson)
        assertEquals("deep_bass", legacyDecoded.activeGeqPresetId)
        assertEquals(EqConfig.PRESET_CUSTOM_ID, legacyDecoded.activePeqPresetId)
        assertNotNull(legacyDecoded.peqBands)
    }

    @Test
    fun `Logarithmic frequency mapping for Pro-Q node drag is exact roundtrip`() {
        val testFreqs = floatArrayOf(20f, 31f, 125f, 1000f, 4000f, 12500f, 20000f)
        for (f in testFreqs) {
            val norm = EqResponseMath.freqToNormalizedX(f)
            val back = EqResponseMath.normalizedXToFreq(norm)
            assertEquals(f, back, f * 0.002f + 0.05f)
        }
    }

    @Test
    fun `Auto Pre-Amp accurately catches narrow high-Q peak between grid points`() {
        // 故意挑选落在对数网格缝隙中的极窄 Q=12 尖峰（1357 Hz, +11.5 dB）
        val narrowPeakCfg = EqConfig(
            enabled = true,
            mode = EqMode.PARAMETRIC,
            autoPreamp = true,
            peqBands = listOf(
                EqBand(1, true, EqFilterType.PEAK, 1357f, 11.5f, 12.0f),
            ),
        )
        val compDb = EqResponseMath.computeAutoPreampCompensationDb(narrowPeakCfg, 48_000.0)
        assertEquals(-11.5f, compDb, 0.05f)
    }

    @Test
    fun `Saved snapshot captures, persists, restores after reset-to-zero and tracks unsaved changes`() {
        val tuned = EqConfig(
            enabled = true,
            mode = EqMode.GRAPHIC_10,
            preampDb = -1.5f,
            autoPreamp = false,
            loudnessEnabled = true,
            geqGainsDb = listOf(3.5f, 2.0f, -1.5f, -2.0f, 0f, 1.0f, 2.5f, 1.5f, 1.0f, 2.0f),
        )
        assertTrue("从未保存过应判定为有未保存变更", tuned.hasUnsavedChanges())

        val saved = tuned.captureSavedSnapshot(nowMs = 1_767_000_000_000L)
        assertNotNull(saved.savedSnapshot)
        assertFalse("刚刚保存后应判定为已保存无变更", saved.hasUnsavedChanges())

        // 模拟用户误改或点击「重置归 0」
        val zeroed = saved.resetCurrentMode()
        assertEquals(EqConfig.FLAT_GEQ_GAINS, zeroed.geqGainsDb)
        assertNotNull("重置归 0 必须保留上次保存快照", zeroed.savedSnapshot)
        assertTrue("归 0 后应判定存在未保存变更", zeroed.hasUnsavedChanges())

        // 持久化轻重分离往返后仍能恢复上次保存快照
        val decodedZeroed = EqConfigCodec.decode(EqConfigCodec.encodeActiveOnly(zeroed))
        assertNotNull(decodedZeroed.savedSnapshot)
        assertEquals(1_767_000_000_000L, decodedZeroed.savedSnapshot?.savedAtMs)

        // 点击「重置为上次保存」精确还原，且保留独立等响度状态
        val restored = decodedZeroed.restoreSavedSnapshot()
        assertEquals(tuned.geqGainsDb, restored.geqGainsDb)
        assertEquals(-1.5f, restored.preampDb, 0.01f)
        assertFalse(restored.autoPreamp)
        assertTrue(restored.loudnessEnabled)
        assertFalse("恢复后应与上次保存完全一致", restored.hasUnsavedChanges())
    }

    @Test
    fun `Auto genre EQ maps every QQ Music genreCode independently without coarse grouping and validates all 30 built-in presets`() {
        // 1. 全部 30 套内置预设唯一且在 44.1k/48kHz 下全部严格稳定
        assertEquals(30, EqConfig.BUILT_IN_PRESETS.size)
        assertEquals(30, EqConfig.BUILT_IN_PRESETS.map { it.id }.toSet().size)
        assertEquals(8, EqConfig.QUICK_BUILT_IN_PRESETS.size)
        for (preset in EqConfig.BUILT_IN_PRESETS) {
            val applied = EqConfig().applyPreset(preset)
            for (b in applied.activeBands()) {
                val c44 = EqResponseMath.designBiquad(b.filterType, b.freqHz.toDouble(), b.gainDb.toDouble(), b.q.toDouble(), 44_100.0)
                val c48 = EqResponseMath.designBiquad(b.filterType, b.freqHz.toDouble(), b.gainDb.toDouble(), b.q.toDouble(), 48_000.0)
                assertTrue("内置预设 ${preset.id} 44.1k 必须严格稳定", c44.isStrictlyStable)
                assertTrue("内置预设 ${preset.id} 48k 必须严格稳定", c48.isStrictlyStable)
            }
        }

        // 2. 全部 29 个已知官方 genreCode 无重复，且每个默认预设均真实存在
        val specs = EqGenreResolver.KNOWN_GENRE_SPECS
        assertEquals(29, specs.size)
        assertEquals(29, specs.map { it.code }.toSet().size)
        val probeCfg = EqConfig()
        for (spec in specs) {
            if (spec.defaultPresetId != EqConfig.PRESET_KEEP_CURRENT_ID) {
                assertNotNull("编码 #${spec.code} 默认预设 ${spec.defaultPresetId} 必须存在", probeCfg.findPresetById(spec.defaultPresetId))
            }
        }

        // 3. 验证细分流派彻底独立（不归类）：Rock/Metal/Alternative、HipHop/Dance/Electronic、Jazz/R&B/Blues 各自独立
        val customPreset = EqPreset(
            id = "user_my_custom",
            name = "我的专属 PEQ",
            mode = EqMode.PARAMETRIC,
            preampDb = -2.0f,
            autoPreamp = false,
            peqBands = listOf(EqBand(1, true, EqFilterType.PEAK, 2400f, 3.5f, 1.5f)),
        )
        val userGeq = listOf(1f, 0f, -1f, 0f, 0f, 0f, 0f, 0f, 1f, 2f)
        val base = EqConfig(
            enabled = true,
            mode = EqMode.GRAPHIC_10,
            geqGainsDb = userGeq,
            customPresets = listOf(customPreset),
        )
        assertFalse("智能曲风 EQ 默认应关闭", base.autoGenreEnabled)

        val autoCfg = base.copy(autoGenreEnabled = true)
            .withGenreCodePreset(28, "user_my_custom") // 仅改 Metal (#28)，不影响 Rock (#36)
            .withGenreCodePreset(72, "genre_guofeng")  // 支持为表外新编码 #72 自由绑定预设

        assertEquals("rock_live", autoCfg.resolveForGenre(EqGenreResolver.fromGenreCode("s36", 36)).appliedPreset?.id)
        assertEquals("user_my_custom", autoCfg.resolveForGenre(EqGenreResolver.fromGenreCode("s28", 28)).appliedPreset?.id)
        assertEquals("genre_alternative", autoCfg.resolveForGenre(EqGenreResolver.fromGenreCode("s50", 50)).appliedPreset?.id)
        assertEquals("genre_hiphop", autoCfg.resolveForGenre(EqGenreResolver.fromGenreCode("s34", 34)).appliedPreset?.id)
        assertEquals("genre_dance", autoCfg.resolveForGenre(EqGenreResolver.fromGenreCode("s20", 20)).appliedPreset?.id)
        assertEquals("genre_electronic", autoCfg.resolveForGenre(EqGenreResolver.fromGenreCode("s22", 22)).appliedPreset?.id)
        assertEquals("genre_rnb", autoCfg.resolveForGenre(EqGenreResolver.fromGenreCode("s33", 33)).appliedPreset?.id)
        assertEquals("genre_blues", autoCfg.resolveForGenre(EqGenreResolver.fromGenreCode("s15", 15)).appliedPreset?.id)
        assertEquals("genre_guofeng", autoCfg.resolveForGenre(EqGenreResolver.fromGenreCode("s70", 70)).appliedPreset?.id)
        assertEquals("genre_guofeng", autoCfg.resolveForGenre(EqGenreResolver.fromGenreCode("s72", 72)).appliedPreset?.id)
        assertFalse("未标注 #0 默认保持用户手调曲线", autoCfg.resolveForGenre(EqGenreResolver.fromGenreCode("s0", 0)).isAutoOverridden)
        assertEquals("用户原始 GEQ 曲线绝不能被改写", userGeq, autoCfg.geqGainsDb)

        // 4. 轻重分离编解码完整保留任意数字键（含表外新码 #72）
        val activeOnly = EqConfigCodec.encodeActiveOnly(autoCfg)
        val decoded = EqConfigCodec.decode(activeOnly, externalCustomPresets = listOf(customPreset))
        assertTrue(decoded.autoGenreEnabled)
        assertEquals("user_my_custom", decoded.presetIdForGenreCode(28))
        assertEquals("rock_live", decoded.presetIdForGenreCode(36))
        assertEquals("genre_guofeng", decoded.presetIdForGenreCode(72))

        // 移除表外编码映射后恢复默认保持手调
        val afterRemove = decoded.resetGenreCodePreset(72)
        assertEquals(EqConfig.PRESET_KEEP_CURRENT_ID, afterRemove.presetIdForGenreCode(72))

        // 5. 播放页与顶栏「母带」旁徽标状态快照验证
        val rockInfo = EqGenreResolver.fromGenreCode("s36", 36)
        val liveAutoBadge = autoCfg.buildLiveBadge(rockInfo, isBypassAudition = false)
        assertEquals("摇滚", liveAutoBadge.genreShortLabel)
        assertEquals("智能·摇滚现场", liveAutoBadge.eqShortLabel)
        assertTrue(liveAutoBadge.isAutoGenreApplied)

        val bypassBadge = autoCfg.buildLiveBadge(rockInfo, isBypassAudition = true)
        assertEquals("EQ·原声对比", bypassBadge.eqShortLabel)

        val offBadge = EqConfig().buildLiveBadge(EqGenreResolver.fromGenreCode("s0", 0), isBypassAudition = false)
        assertEquals("", offBadge.genreShortLabel)
        assertEquals("EQ·原声", offBadge.eqShortLabel)
        assertFalse(offBadge.isEqActive)
    }
}
