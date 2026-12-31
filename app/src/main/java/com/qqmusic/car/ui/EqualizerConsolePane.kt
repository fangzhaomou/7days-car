package com.qqmusic.car.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.ImportExport
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.spatial.AutoEqParser
import com.qqmusic.car.spatial.EqBand
import com.qqmusic.car.spatial.EqConfig
import com.qqmusic.car.spatial.EqCurveSnapshot
import com.qqmusic.car.spatial.EqFilterType
import com.qqmusic.car.spatial.EqGenreResolution
import com.qqmusic.car.spatial.EqGenreResolver
import com.qqmusic.car.spatial.EqGenreSpec
import com.qqmusic.car.spatial.EqMode
import com.qqmusic.car.spatial.EqPreset
import com.qqmusic.car.spatial.EqResponseMath
import com.qqmusic.car.spatial.EqSavedSnapshot
import com.qqmusic.car.spatial.SongGenreInfo
import com.qqmusic.car.spatial.TrackVolumeBalanceReason
import com.qqmusic.car.spatial.TrackVolumeBalanceState
import com.qqmusic.car.spatial.VolumeBalanceTarget
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private const val CURVE_DB_LIMIT = 15f
private val CURVE_DB_MARKS = floatArrayOf(-12f, -6f, 0f, 6f, 12f)
private val CURVE_GRID_LABELS = listOf(
    31f to "31",
    62f to "62",
    125f to "125",
    250f to "250",
    500f to "500",
    1000f to "1k",
    2000f to "2k",
    4000f to "4k",
    8000f to "8k",
    16000f to "16k",
)
private val NEW_PEQ_CANDIDATE_FREQS = floatArrayOf(
    180f, 350f, 700f, 1500f, 3000f, 6000f, 12000f, 90f, 45f, 1000f, 2400f, 5000f, 10000f,
)

/** 深色高亮绿/蓝主按钮采用深墨高对比文字（>9:1 对比度，解决 P2-18）；浅色主题使用高对比纯白字。 */
@Composable
private fun highContrastOnAccent(isLight: Boolean): Color =
    if (isLight) Color.White else Color(0xFF06130D)

/**
 * 旗舰双模式专业均衡器调音台（融合 Rhythm 10 段图形推子 + ZLEqualizer / Pro-Q 参量交互频响画布）：
 * - 底层直驱 C11 Vicanek Matched Biquad + 双银行 LTI 交叉淡化引擎（0 瞬态爆音、0 高架振铃）；
 * - 同步作用于 QQ 音乐（含 24-bit/Float 高解析直通）与无线 CarPlay 媒体音频（导航/通话/Siri 隔离）；
 * - 自适应加密高 Q 频响图 + 相对偏移 Pro-Q 拖点 + GEQ 安全滚动/防误跳推子 + REW/AutoEQ 双向引擎。
 */
@Composable
internal fun EqualizerConsoleView(
    config: EqConfig,
    isBypassAudition: Boolean,
    activeSampleRateHz: Int = 0,
    activeSongGenre: SongGenreInfo? = null,
    activeVolumeBalance: TrackVolumeBalanceState = TrackVolumeBalanceState(),
    currentSongTitle: String = "",
    compactMode: Boolean = false,
    inQuickSheet: Boolean = false,
    onUpdateConfig: ((EqConfig) -> EqConfig) -> Unit,
    onFlushConfig: () -> Unit = {},
    onResetConfig: () -> Unit,
    onSetBypassAudition: (Boolean) -> Unit,
    onNotifyToast: (String) -> Unit,
    statusHeader: (@Composable () -> Unit)? = null,
) {
    val genreResolution = remember(config, activeSongGenre) { config.resolveForGenre(activeSongGenre) }
    val displayConfig = genreResolution.effectiveConfig
    val activeBands = remember(displayConfig.mode, displayConfig.geqGainsDb, displayConfig.peqBands) {
        displayConfig.activeBands()
    }
    // 默认不选中任何频段节点，点击/拖动节点或下方胶囊后才进入选中态（防误触）
    var selectedBandIndex by remember(displayConfig.mode) { mutableIntStateOf(-1) }
    val safeSelectedIdx = if (selectedBandIndex in activeBands.indices) selectedBandIndex else -1

    val effectiveSr = if (activeSampleRateHz in 8000..384_000) activeSampleRateHz else EqResponseMath.DEFAULT_REF_SAMPLE_RATE
    val isLiveSr = activeSampleRateHz in 8000..384_000

    // 单次批量分析：同时产出自适应高 Q 频响曲线、单带阴影、等响度叠加曲线与真实生效总前级（零重复计算）
    val curveSnapshot = remember(displayConfig, activeBands, safeSelectedIdx, effectiveSr) {
        EqResponseMath.analyzeForUi(
            config = displayConfig,
            bands = activeBands,
            selectedIndex = safeSelectedIdx,
            sampleRateHz = effectiveSr,
        )
    }

    var showAutoEqDialog by remember { mutableStateOf(false) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var showAllPresetsDialog by remember { mutableStateOf(false) }
    var showResetChoiceDialog by remember { mutableStateOf(false) }
    var showGenreMappingDialog by remember { mutableStateOf(false) }
    var focusedSliderIdx by remember(displayConfig.mode) { mutableIntStateOf(-1) }

    val latestGenre by rememberUpdatedState(activeSongGenre)
    // 智能曲风开启期间若用户主动手调曲线/预设，自动无损承接当前正在听的曲线并转为手动模式
    val updateWithManualTakeover: (notifyIfTakeover: Boolean, transform: (EqConfig) -> EqConfig) -> Unit =
        { notifyIfTakeover, transform ->
            var tookOver = false
            onUpdateConfig { cur ->
                val base = if (cur.autoGenreEnabled) {
                    tookOver = true
                    cur.resolveForGenre(latestGenre).effectiveConfig.copy(autoGenreEnabled = false)
                } else {
                    cur
                }
                transform(base)
            }
            if (tookOver && notifyIfTakeover) {
                onNotifyToast("已转为手动调音（智能曲风已暂停）")
            }
        }

    val latestBypass by rememberUpdatedState(isBypassAudition)
    DisposableEffect(Unit) {
        onDispose {
            if (latestBypass) onSetBypassAudition(false)
        }
    }

    val activeAccent = when {
        isBypassAudition -> SpatialPalette.Amber
        displayConfig.enabled && genreResolution.isAutoOverridden -> SpatialPalette.Violet
        displayConfig.enabled -> SpatialPalette.Emerald
        displayConfig.loudnessEnabled || displayConfig.volumeBalanceEnabled -> SpatialPalette.Sky
        else -> SpatialPalette.BypassSlate
    }
    val hasUnsavedChanges = remember(displayConfig) { displayConfig.hasUnsavedChanges() }

    val scrollState = rememberScrollState()
    val inOverlayDrawer = LocalInOverlayDrawer.current

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = !compactMode && maxWidth >= 820.dp
        val isTight = compactMode || maxWidth < 540.dp
        // 完整控制台遵循底部悬浮播放条安全距离（宽屏 88dp / 紧凑 118dp），快捷压屏窗保持紧凑边距（解决 P1-19）
        val bottomPad = when {
            inQuickSheet -> 16.dp
            inOverlayDrawer -> 28.dp
            maxWidth >= 880.dp -> 88.dp
            else -> 118.dp
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(bottom = bottomPad),
            verticalArrangement = Arrangement.spacedBy(if (isTight) 10.dp else 14.dp),
        ) {
            statusHeader?.invoke()

            // 1. 顶层主控条（含开关、模式切换、A/B 对比、AutoEQ、保存快照、重置选择）
            EqTopControlBar(
                config = displayConfig,
                isBypassAudition = isBypassAudition,
                hasUnsavedChanges = hasUnsavedChanges,
                accent = activeAccent,
                compact = isTight,
                onToggleEnabled = { checked ->
                    onUpdateConfig { it.copy(enabled = checked) }
                    onFlushConfig()
                },
                onSelectMode = { mode ->
                    selectedBandIndex = -1
                    focusedSliderIdx = -1
                    updateWithManualTakeover(true) { it.copy(mode = mode) }
                    onFlushConfig()
                },
                onToggleBypassAudition = {
                    val next = !isBypassAudition
                    onSetBypassAudition(next)
                    onNotifyToast(if (next) "已切换原声直通对比（纯原音基准）" else "已恢复 EQ 调音效果")
                },
                onOpenAutoEq = { showAutoEqDialog = true },
                onSaveSnapshot = {
                    onUpdateConfig { cur ->
                        val effective = cur.resolveForGenre(latestGenre).effectiveConfig
                        cur.copy(
                            savedSnapshot = effective.captureSavedSnapshot().savedSnapshot,
                        )
                    }
                    onFlushConfig()
                    onNotifyToast("已保存当前调音，点击重置可随时恢复")
                },
                onReset = { showResetChoiceDialog = true },
            )

            // 2. 方案 A 统一互动频响曲线画布（图形 10 段融合竖轨+数值直显，PEQ 自由拖点+频段值标注）
            InteractiveEqCurveCard(
                config = displayConfig,
                bands = activeBands,
                selectedIndex = safeSelectedIdx,
                snapshot = curveSnapshot,
                genreResolution = genreResolution,
                currentSongTitle = currentSongTitle,
                isLiveSampleRate = isLiveSr,
                isBypassAudition = isBypassAudition,
                height = when {
                    displayConfig.mode == EqMode.GRAPHIC_10 -> if (isTight) 206.dp else 252.dp
                    else -> if (isTight) 176.dp else 222.dp
                },
                onSelectBand = { idx ->
                    selectedBandIndex = idx
                    focusedSliderIdx = -1
                },
                onDragBand = { idx, newFreqHz, newGainDb ->
                    selectedBandIndex = idx
                    updateWithManualTakeover(true) { cur ->
                        if (cur.mode == EqMode.GRAPHIC_10) {
                            val clampedGain = ((newGainDb * 2f).roundToInt() / 2f)
                                .coerceIn(EqBand.GEQ_MIN_GAIN_DB, EqBand.GEQ_MAX_GAIN_DB)
                            if (cur.geqGainsDb.getOrNull(idx) == clampedGain && cur.enabled) return@updateWithManualTakeover cur
                            val updatedGeq = cur.geqGainsDb.toMutableList().apply {
                                while (size < 10) add(0f)
                                if (idx in indices) this[idx] = clampedGain
                            }
                            cur.copy(
                                enabled = true,
                                activeGeqPresetId = EqConfig.PRESET_CUSTOM_ID,
                                geqGainsDb = updatedGeq,
                            )
                        } else {
                            val list = cur.peqBands.toMutableList()
                            if (idx in list.indices) {
                                val old = list[idx]
                                val nextFreq = newFreqHz.coerceIn(EqBand.MIN_FREQ_HZ, EqBand.MAX_FREQ_HZ)
                                val nextGain = if (old.filterType.usesGain) {
                                    ((newGainDb * 10f).roundToInt() / 10f)
                                        .coerceIn(EqBand.MIN_GAIN_DB, EqBand.MAX_GAIN_DB)
                                } else {
                                    0f
                                }
                                if (old.enabled && abs(old.freqHz - nextFreq) < 0.5f && abs(old.gainDb - nextGain) < 0.05f && cur.enabled) {
                                    return@updateWithManualTakeover cur
                                }
                                list[idx] = old.copy(enabled = true, freqHz = nextFreq, gainDb = nextGain)
                            }
                            cur.copy(
                                enabled = true,
                                activePeqPresetId = EqConfig.PRESET_CUSTOM_ID,
                                peqBands = list,
                            )
                        }
                    }
                },
                onDragFinished = onFlushConfig,
                onDoubleTapBandReset = { idx ->
                    selectedBandIndex = idx
                    updateWithManualTakeover(true) { cur ->
                        if (cur.mode == EqMode.GRAPHIC_10) {
                            val updatedGeq = cur.geqGainsDb.toMutableList().apply {
                                while (size < 10) add(0f)
                                if (idx in indices) this[idx] = 0f
                            }
                            cur.copy(activeGeqPresetId = EqConfig.PRESET_CUSTOM_ID, geqGainsDb = updatedGeq)
                        } else {
                            val list = cur.peqBands.toMutableList()
                            if (idx in list.indices) {
                                list[idx] = list[idx].copy(gainDb = 0f)
                            }
                            cur.copy(activePeqPresetId = EqConfig.PRESET_CUSTOM_ID, peqBands = list)
                        }
                    }
                    onFlushConfig()
                    onNotifyToast("频段 #${idx + 1} 增益已归零")
                },
                onConvertToPeq = if (displayConfig.mode == EqMode.GRAPHIC_10) {
                    {
                        selectedBandIndex = -1
                        focusedSliderIdx = -1
                        updateWithManualTakeover(false) { it.copyGeqIntoParametric() }
                        onFlushConfig()
                        onNotifyToast("已将当前 10 段曲线转入专业参量 PEQ 精调")
                    }
                } else {
                    null
                },
            )

            // 3. 常用预设 + 全部流派预设库入口 + 自定义存档胶囊栏
            EqPresetStrip(
                config = displayConfig,
                onApplyPreset = { preset ->
                    if (isBypassAudition) onSetBypassAudition(false)
                    selectedBandIndex = -1
                    focusedSliderIdx = -1
                    val wasAuto = config.autoGenreEnabled
                    onUpdateConfig { it.copy(autoGenreEnabled = false).applyPreset(preset) }
                    onFlushConfig()
                    onNotifyToast(
                        if (wasAuto) "已切换预设「${preset.name}」（智能曲风已暂停）"
                        else "已切换预设「${preset.name}」",
                    )
                },
                onDeleteCustomPreset = { preset ->
                    onUpdateConfig { cur ->
                        cur.copy(
                            customPresets = cur.customPresets.filterNot { it.id == preset.id },
                            activeGeqPresetId = if (cur.activeGeqPresetId == preset.id) EqConfig.PRESET_CUSTOM_ID else cur.activeGeqPresetId,
                            activePeqPresetId = if (cur.activePeqPresetId == preset.id) EqConfig.PRESET_CUSTOM_ID else cur.activePeqPresetId,
                            genrePresetMap = cur.genrePresetMap.filterValues { it != preset.id },
                        )
                    }
                    onFlushConfig()
                    onNotifyToast("已删除预设「${preset.name}」")
                },
                onClickAllPresets = { showAllPresetsDialog = true },
                onClickSaveCustom = {
                    // 满额显式提示，不再静默覆盖用户第 1 套方案（解决 P2-07）
                    if (config.customPresets.size >= EqConfig.MAX_CUSTOM_PRESETS) {
                        onNotifyToast("自定义预设已达 ${EqConfig.MAX_CUSTOM_PRESETS} 套上限，请先删除旧预设再保存")
                    } else {
                        showSavePresetDialog = true
                    }
                },
            )

            // 4. 下半区控制面：图形 10 段已合入上方单曲线不再重复堆叠；仅专业 PEQ 模式展示频段精调面板
            if (displayConfig.mode == EqMode.PARAMETRIC) {
                ParametricEqEditorCard(
                    bands = displayConfig.peqBands,
                    selectedIndex = safeSelectedIdx,
                    wide = isWide,
                    focusedSliderIdx = focusedSliderIdx,
                    onFocusSlider = { focusedSliderIdx = it },
                    onSelectBand = { nextIdx ->
                        selectedBandIndex = if (selectedBandIndex == nextIdx) -1 else nextIdx
                        focusedSliderIdx = -1
                    },
                    onAddBand = {
                        if (displayConfig.peqBands.size >= EqConfig.MAX_BANDS) {
                            onNotifyToast("最多支持 ${EqConfig.MAX_BANDS} 个独立参量频段")
                        } else {
                            val nextId = (displayConfig.peqBands.maxOfOrNull { it.id } ?: 0) + 1
                            val nextIdx = displayConfig.peqBands.size
                            val smartFreq = pickNonOverlappingFreq(displayConfig.peqBands)
                            updateWithManualTakeover(true) { cur ->
                                cur.copy(
                                    enabled = true,
                                    activePeqPresetId = EqConfig.PRESET_CUSTOM_ID,
                                    peqBands = cur.peqBands + EqBand(
                                        id = nextId,
                                        enabled = true,
                                        filterType = EqFilterType.PEAK,
                                        freqHz = smartFreq,
                                        gainDb = 0f,
                                        q = EqFilterType.PEAK.defaultQ,
                                    ),
                                )
                            }
                            onFlushConfig()
                            selectedBandIndex = nextIdx
                            focusedSliderIdx = -1
                        }
                    },
                    onDeleteBand = { idx ->
                        if (displayConfig.peqBands.size <= 1) {
                            onNotifyToast("至少保留 1 个参量频段")
                        } else {
                            updateWithManualTakeover(true) { cur ->
                                val nextList = cur.peqBands.toMutableList().apply {
                                    if (idx in indices) removeAt(idx)
                                }
                                cur.copy(activePeqPresetId = EqConfig.PRESET_CUSTOM_ID, peqBands = nextList)
                            }
                            onFlushConfig()
                            selectedBandIndex = -1
                            focusedSliderIdx = -1
                        }
                    },
                    onUpdateBand = { idx, transform ->
                        updateWithManualTakeover(true) { cur ->
                            val nextList = cur.peqBands.toMutableList()
                            if (idx in nextList.indices) {
                                val nextBand = transform(nextList[idx]).sanitized()
                                if (nextBand == nextList[idx] && cur.enabled) return@updateWithManualTakeover cur
                                nextList[idx] = nextBand
                            }
                            cur.copy(
                                enabled = true,
                                activePeqPresetId = EqConfig.PRESET_CUSTOM_ID,
                                peqBands = nextList,
                            )
                        }
                    },
                    onCommitBandChange = onFlushConfig,
                )
            }

            // 5. 独立专业扩展卡片（智能曲风 EQ、曲目音量均衡、ISO 226 等响度、自动防削顶、CarPlay 联动与手动前级）
            EqAcousticControlsSection(
                config = config,
                effectiveConfig = displayConfig,
                snapshot = curveSnapshot,
                genreResolution = genreResolution,
                activeVolumeBalance = activeVolumeBalance,
                currentSongTitle = currentSongTitle,
                wide = isWide,
                focusedSliderIdx = focusedSliderIdx,
                onFocusSlider = { focusedSliderIdx = it },
                onUpdateConfig = onUpdateConfig,
                onFlushConfig = onFlushConfig,
                onOpenGenreMapping = { showGenreMappingDialog = true },
                onNotifyToast = onNotifyToast,
            )
        }
    }

    if (showAllPresetsDialog) {
        AllEqPresetsDialog(
            config = displayConfig,
            onDismiss = { showAllPresetsDialog = false },
            onApplyPreset = { preset ->
                showAllPresetsDialog = false
                if (isBypassAudition) onSetBypassAudition(false)
                selectedBandIndex = -1
                focusedSliderIdx = -1
                val wasAuto = config.autoGenreEnabled
                onUpdateConfig { it.copy(autoGenreEnabled = false).applyPreset(preset) }
                onFlushConfig()
                onNotifyToast(
                    if (wasAuto) "已切换预设「${preset.name}」（智能曲风已暂停）"
                    else "已切换预设「${preset.name}」",
                )
            },
            onDeleteCustomPreset = { preset ->
                onUpdateConfig { cur ->
                    cur.copy(
                        customPresets = cur.customPresets.filterNot { it.id == preset.id },
                        activeGeqPresetId = if (cur.activeGeqPresetId == preset.id) EqConfig.PRESET_CUSTOM_ID else cur.activeGeqPresetId,
                        activePeqPresetId = if (cur.activePeqPresetId == preset.id) EqConfig.PRESET_CUSTOM_ID else cur.activePeqPresetId,
                        genrePresetMap = cur.genrePresetMap.filterValues { it != preset.id },
                    )
                }
                onFlushConfig()
                onNotifyToast("已删除预设「${preset.name}」")
            },
            onClickCreateCustom = {
                showAllPresetsDialog = false
                if (config.customPresets.size >= EqConfig.MAX_CUSTOM_PRESETS) {
                    onNotifyToast("自定义预设已达 ${EqConfig.MAX_CUSTOM_PRESETS} 套上限，请先删除旧预设再保存")
                } else {
                    showSavePresetDialog = true
                }
            },
        )
    }

    if (showGenreMappingDialog) {
        EqGenreMappingDialog(
            config = config,
            activeGenreCode = activeSongGenre?.genreCode,
            onDismiss = { showGenreMappingDialog = false },
            onSelectPresetForCode = { genreCode, presetId ->
                onUpdateConfig { it.withGenreCodePreset(genreCode, presetId) }
                onFlushConfig()
            },
            onRemoveCustomCode = { genreCode ->
                onUpdateConfig { it.resetGenreCodePreset(genreCode) }
                onFlushConfig()
            },
            onResetDefaultMapping = {
                onUpdateConfig { it.copy(genrePresetMap = emptyMap()) }
                onFlushConfig()
                onNotifyToast("已恢复全部曲风编码的默认推荐映射")
            },
            onClickCreateCustomPreset = {
                showGenreMappingDialog = false
                if (config.customPresets.size >= EqConfig.MAX_CUSTOM_PRESETS) {
                    onNotifyToast("自定义预设已达 ${EqConfig.MAX_CUSTOM_PRESETS} 套上限，请先删除旧预设再保存")
                } else {
                    showSavePresetDialog = true
                }
            },
        )
    }

    if (showResetChoiceDialog) {
        EqResetChoiceDialog(
            currentMode = displayConfig.mode,
            savedSnapshot = config.savedSnapshot,
            onDismiss = { showResetChoiceDialog = false },
            onRestoreSaved = {
                showResetChoiceDialog = false
                selectedBandIndex = -1
                focusedSliderIdx = -1
                if (isBypassAudition) onSetBypassAudition(false)
                onUpdateConfig { it.copy(autoGenreEnabled = false).restoreSavedSnapshot() }
                onFlushConfig()
                onNotifyToast("已恢复到上次保存的调音曲线")
            },
            onResetZero = {
                showResetChoiceDialog = false
                selectedBandIndex = -1
                focusedSliderIdx = -1
                onUpdateConfig { it.copy(autoGenreEnabled = false) }
                onResetConfig()
                val modeText = if (displayConfig.mode == EqMode.PARAMETRIC) "参量 PEQ" else "10 段图形 EQ"
                onNotifyToast("已将当前 $modeText 重置归 0（上次保存快照仍保留）")
            },
        )
    }

    if (showAutoEqDialog) {
        AutoEqImportExportDialog(
            config = displayConfig,
            sampleRateHz = effectiveSr,
            onDismiss = { showAutoEqDialog = false },
            onApplyImported = { preampDb, hasExplicitPreamp, bands ->
                showAutoEqDialog = false
                selectedBandIndex = -1
                focusedSliderIdx = -1
                if (isBypassAudition) onSetBypassAudition(false)
                // 文件显式声明 Preamp 时原样尊重（含 0.0 dB / 正负值），无 Preamp 行时开启自动防削顶（解决 P1-12）
                val nextAutoPreamp = !hasExplicitPreamp
                onUpdateConfig { cur ->
                    cur.copy(
                        enabled = true,
                        autoGenreEnabled = false,
                        mode = EqMode.PARAMETRIC,
                        preampDb = preampDb,
                        autoPreamp = nextAutoPreamp,
                        activePeqPresetId = EqConfig.PRESET_IMPORTED_ID,
                        peqBands = bands,
                    )
                }
                onFlushConfig()
                val preHint = if (hasExplicitPreamp) {
                    String.format(Locale.ROOT, "沿用文件 Preamp %+.1f dB", preampDb)
                } else {
                    "已自动开启防削顶"
                }
                onNotifyToast("已导入 ${bands.size} 个频段校准曲线 · $preHint")
            },
            onNotifyToast = onNotifyToast,
        )
    }

    if (showSavePresetDialog) {
        SaveCustomEqPresetDialog(
            defaultName = if (displayConfig.mode == EqMode.PARAMETRIC) "我的参量方案" else "我的车舱调音",
            onDismiss = { showSavePresetDialog = false },
            onConfirm = { name ->
                showSavePresetDialog = false
                val presetId = "user_${UUID.randomUUID().toString().take(8)}"
                // 严格按当前模式仅保存所属模式频段，并记录 autoPreamp（解决 P1-13 & P1-14）
                val newPreset = EqPreset(
                    id = presetId,
                    name = name,
                    description = if (displayConfig.mode == EqMode.PARAMETRIC) {
                        "${displayConfig.peqBands.size} 段 PEQ 方案"
                    } else {
                        "10 段图形 EQ 方案"
                    },
                    mode = displayConfig.mode,
                    preampDb = displayConfig.preampDb,
                    autoPreamp = displayConfig.autoPreamp,
                    geqGainsDb = if (displayConfig.mode == EqMode.GRAPHIC_10) displayConfig.geqGainsDb else EqConfig.FLAT_GEQ_GAINS,
                    peqBands = if (displayConfig.mode == EqMode.PARAMETRIC) displayConfig.peqBands else emptyList(),
                    isBuiltIn = false,
                )
                onUpdateConfig { cur ->
                    if (cur.customPresets.size >= EqConfig.MAX_CUSTOM_PRESETS) cur
                    else cur.withCurrentPresetId(presetId).copy(customPresets = cur.customPresets + newPreset)
                }
                onFlushConfig()
                onNotifyToast("已保存自定义预设「$name」")
            },
        )
    }
}

/** 新增 PEQ 频段时自动挑选距离现有节点最远的可用频点，防止与默认 1kHz 重合（解决 P2-08）。 */
private fun pickNonOverlappingFreq(existing: List<EqBand>): Float {
    if (existing.isEmpty()) return 1000f
    var bestFreq = 1000f
    var bestMinDist = -1f
    for (cand in NEW_PEQ_CANDIDATE_FREQS) {
        val candX = EqResponseMath.freqToNormalizedX(cand)
        var minDist = Float.MAX_VALUE
        for (b in existing) {
            val d = abs(EqResponseMath.freqToNormalizedX(b.freqHz) - candX)
            if (d < minDist) minDist = d
        }
        if (minDist > bestMinDist) {
            bestMinDist = minDist
            bestFreq = cand
        }
    }
    return bestFreq
}

/* ==================== 1. 顶层主控条 ==================== */

@Composable
private fun EqTopControlBar(
    config: EqConfig,
    isBypassAudition: Boolean,
    hasUnsavedChanges: Boolean,
    accent: Color,
    compact: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectMode: (EqMode) -> Unit,
    onToggleBypassAudition: () -> Unit,
    onOpenAutoEq: () -> Unit,
    onSaveSnapshot: () -> Unit,
    onReset: () -> Unit,
) {
    // 处于原声对比态时始终允许切回，绝不锁死（解决 P1-18）
    val canAudition = config.enabled || config.loudnessEnabled || config.volumeBalanceEnabled || isBypassAudition

    val powerPill: @Composable () -> Unit = {
        val bg by animateColorAsState(
            targetValue = if (config.enabled) SpatialPalette.Emerald.copy(alpha = 0.18f) else SpatialPalette.SurfacePanel,
            animationSpec = CarMotion.enterTween(160),
            label = "eqPowerBg",
        )
        val borderColor = if (config.enabled) SpatialPalette.Emerald.copy(alpha = 0.55f) else SpatialPalette.Hairline
        Row(
            modifier = Modifier
                .height(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(bg)
                .border(0.9.dp, borderColor, RoundedCornerShape(11.dp))
                .toggleable(
                    value = config.enabled,
                    role = Role.Switch,
                    onValueChange = onToggleEnabled,
                )
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.PowerSettingsNew,
                contentDescription = null,
                tint = if (config.enabled) SpatialPalette.Emerald else CarColors.TextMuted,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = if (config.enabled) "均衡器已开启" else "均衡器已关闭",
                color = if (config.enabled) CarColors.TextPrimary else CarColors.TextSecondary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }

    val modeSegment: @Composable () -> Unit = {
        Surface(
            shape = RoundedCornerShape(11.dp),
            color = SpatialPalette.SurfaceSegmentBg,
            border = BorderStroke(0.75.dp, SpatialPalette.Hairline),
        ) {
            Row(
                modifier = Modifier.padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ModeSegmentButton(
                    label = "图形 10 段",
                    icon = Icons.Rounded.Equalizer,
                    selected = config.mode == EqMode.GRAPHIC_10,
                    accent = accent,
                    onClick = { onSelectMode(EqMode.GRAPHIC_10) },
                )
                ModeSegmentButton(
                    label = "专业 PEQ",
                    icon = Icons.Rounded.GraphicEq,
                    selected = config.mode == EqMode.PARAMETRIC,
                    accent = SpatialPalette.Sky,
                    onClick = { onSelectMode(EqMode.PARAMETRIC) },
                )
            }
        }
    }

    val actionsRow: @Composable () -> Unit = {
        Row(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val abBg = if (isBypassAudition) SpatialPalette.AmberSelectedBg else SpatialPalette.SurfacePanel
            val abBorder = if (isBypassAudition) SpatialPalette.Amber.copy(alpha = 0.65f) else SpatialPalette.Hairline
            val abFg = when {
                isBypassAudition -> SpatialPalette.AmberText
                canAudition -> CarColors.TextPrimary
                else -> CarColors.TextMuted.copy(alpha = 0.5f)
            }
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(abBg)
                    .border(0.8.dp, abBorder, RoundedCornerShape(10.dp))
                    .tactileClickable(enabled = canAudition, pressedScale = 0.95f, haptic = true, onClick = onToggleBypassAudition)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.CompareArrows,
                    contentDescription = null,
                    tint = abFg,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = if (isBypassAudition) "原声对比中" else "A/B 对比",
                    color = abFg,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }

            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SpatialPalette.SurfacePanel)
                    .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(10.dp))
                    .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onOpenAutoEq)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ImportExport,
                    contentDescription = "REW/AutoEQ 导入导出",
                    tint = CarColors.TextPrimary,
                    modifier = Modifier.size(15.dp),
                )
                if (!compact) {
                    Text(
                        text = "AutoEQ",
                        color = CarColors.TextPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }

            val isSavedUpToDate = config.savedSnapshot != null && !hasUnsavedChanges
            val saveBg = if (isSavedUpToDate) {
                SpatialPalette.Emerald.copy(alpha = 0.14f)
            } else {
                SpatialPalette.SurfacePanel
            }
            val saveBorder = if (isSavedUpToDate) {
                SpatialPalette.Emerald.copy(alpha = 0.50f)
            } else {
                SpatialPalette.Hairline
            }
            val saveFg = if (isSavedUpToDate) SpatialPalette.Emerald else CarColors.TextPrimary
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(saveBg)
                    .border(0.8.dp, saveBorder, RoundedCornerShape(10.dp))
                    .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onSaveSnapshot)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (isSavedUpToDate) Icons.Rounded.CheckCircle else Icons.Rounded.Save,
                    contentDescription = "保存当前调音",
                    tint = saveFg,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = if (isSavedUpToDate) "已保存" else "保存",
                    color = saveFg,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }

            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SpatialPalette.SurfacePanel)
                    .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(10.dp))
                    .tactileClickable(pressedScale = 0.93f, haptic = true, onClick = onReset)
                    .padding(horizontal = if (compact) 8.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = "重置调音",
                    tint = CarColors.TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
                if (!compact) {
                    Text(
                        text = "重置",
                        color = CarColors.TextSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }

    if (compact) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                powerPill()
                actionsRow()
            }
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                modeSegment()
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                powerPill()
                modeSegment()
            }
            actionsRow()
        }
    }
}

/* ==================== 2. Pro-Q 风格自适应高 Q 交互频响画布 ==================== */

@Composable
private fun InteractiveEqCurveCard(
    config: EqConfig,
    bands: List<EqBand>,
    selectedIndex: Int,
    snapshot: EqCurveSnapshot,
    genreResolution: EqGenreResolution,
    currentSongTitle: String,
    isLiveSampleRate: Boolean,
    isBypassAudition: Boolean,
    height: Dp,
    onSelectBand: (Int) -> Unit,
    onDragBand: (index: Int, freqHz: Float, gainDb: Float) -> Unit,
    onDragFinished: () -> Unit,
    onDoubleTapBandReset: (index: Int) -> Unit,
    onConvertToPeq: (() -> Unit)? = null,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val isLight = currentAppThemeSpec.isLight

    var draggingIndex by remember { mutableIntStateOf(-1) }
    val latestBands by rememberUpdatedState(bands)
    val latestSelectedIndex by rememberUpdatedState(selectedIndex)
    val latestMode by rememberUpdatedState(config.mode)
    val latestOnSelect by rememberUpdatedState(onSelectBand)
    val latestOnDrag by rememberUpdatedState(onDragBand)
    val latestOnDragFinished by rememberUpdatedState(onDragFinished)
    val latestOnDoubleTap by rememberUpdatedState(onDoubleTapBandReset)

    // 复用 Path 与 Paint/RectF 对象，120Hz 拖拽 0 逐帧对象分配
    val mainLinePath = remember { Path() }
    val mainFillPath = remember { Path() }
    val singleFillPath = remember { Path() }
    val loudnessLinePath = remember { Path() }
    val labelTextPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = with(density) { 10.sp.toPx() }
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
    val labelPillPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val labelRect = remember { RectF() }

    val lineAccent = when {
        isBypassAudition -> SpatialPalette.BypassSlate
        config.mode == EqMode.PARAMETRIC -> SpatialPalette.Sky
        else -> SpatialPalette.Emerald
    }
    val mainAlpha = if (isBypassAudition || !config.enabled) 0.35f else 1f
    val gridLineColor = if (isLight) Color(0x160F172A) else Color(0x16FFFFFF)
    val zeroLineColor = if (isLight) Color(0x380F172A) else Color(0x36FFFFFF)
    val railColor = if (isLight) Color(0x1A0F172A) else Color(0x1EFFFFFF)
    val canvasBg = if (isLight) Color(0x0A0F172A) else Color(0x2805070B)
    val labelNormalFgArgb = (if (isLight) Color(0xFF334155) else Color(0xFFCBD5E1)).toArgb()
    val labelMutedFgArgb = (if (isLight) Color(0xFF64748B) else Color(0xFF94A3B8)).toArgb()
    val labelBgNeutralArgb = (if (isLight) Color(0xDDFFFFFF) else Color(0xCC0F172A)).toArgb()
    val labelActiveBgArgb = lineAccent.toArgb()
    val labelActiveFgArgb = (if (isLight) Color.White else Color(0xFF06130D)).toArgb()
    val loudnessDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f) }

    val mainStroke = remember(density) {
        Stroke(width = with(density) { 2.4.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val loudnessStroke = remember(density) {
        Stroke(width = with(density) { 1.8.dp.toPx() }, cap = StrokeCap.Round, pathEffect = loudnessDashEffect)
    }
    val fillColors = remember(lineAccent, mainAlpha) {
        listOf(
            lineAccent.copy(alpha = 0.24f * mainAlpha),
            lineAccent.copy(alpha = 0.03f * mainAlpha),
            lineAccent.copy(alpha = 0.18f * mainAlpha),
        )
    }

    val srLabel = remember(snapshot.sampleRateHz, isLiveSampleRate) {
        val khz = if (snapshot.sampleRateHz % 1000 == 0) {
            "${snapshot.sampleRateHz / 1000}kHz"
        } else {
            String.format(Locale.ROOT, "%.1fkHz", snapshot.sampleRateHz / 1000f)
        }
        if (isLiveSampleRate) khz else "${khz}参考"
    }

    val highlightedIdx = if (draggingIndex in bands.indices) draggingIndex else selectedIndex
    val activeNode = bands.getOrNull(highlightedIdx)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SpatialPalette.SurfacePanel,
        border = BorderStroke(0.85.dp, SpatialPalette.Hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 顶栏信息条：采样率 + 拖拽/选中节点读数 + 有效前级 + （图形模式）转入 PEQ 精调
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                if (isBypassAudition) SpatialPalette.Amber
                                else if (config.isAnyProcessingActive()) lineAccent
                                else SpatialPalette.BypassSlate,
                            ),
                    )
                    Text(
                        text = if (activeNode != null && highlightedIdx >= 0) {
                            if (config.mode == EqMode.GRAPHIC_10) {
                                String.format(
                                    Locale.ROOT,
                                    "当前频段 %s · %+.1f dB（已选中：再点竖轨或拖动调值 · 双击归零）",
                                    EqResponseMath.formatFreqWithUnit(activeNode.freqHz),
                                    activeNode.gainDb,
                                )
                            } else {
                                String.format(
                                    Locale.ROOT,
                                    "#%d · %s · %s · %+.1f dB · Q %.2f",
                                    highlightedIdx + 1,
                                    activeNode.filterType.shortLabel,
                                    EqResponseMath.formatFreqWithUnit(activeNode.freqHz),
                                    activeNode.gainDb,
                                    activeNode.q,
                                )
                            }
                        } else if (isBypassAudition) {
                            "A/B 原声直通对比中 · 当前曲线暂不生效"
                        } else if (genreResolution.isAutoOverridden && genreResolution.appliedPreset != null) {
                            val titlePart = if (currentSongTitle.isNotBlank()) "《$currentSongTitle》" else "当前歌曲"
                            val tagPart = genreResolution.genre?.displayTag ?: "未知曲风"
                            "智能曲风 · $titlePart [$tagPart] → 已匹配「${genreResolution.appliedPreset.name}」"
                        } else {
                            "Vicanek 64-bit ($srLabel) · " + if (config.mode == EqMode.PARAMETRIC) {
                                "点中节点直接拖动或展开精调 · 双击节点归零"
                            } else {
                                "点中节点直接拖动，或先选中频段再点轨道调值"
                            }
                        },
                        color = when {
                            draggingIndex >= 0 -> lineAccent
                            genreResolution.isAutoOverridden -> SpatialPalette.Violet
                            else -> CarColors.TextSecondary
                        },
                        fontSize = 11.5.sp,
                        fontWeight = if (draggingIndex >= 0 || genreResolution.isAutoOverridden) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (config.loudnessEnabled) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(SpatialPalette.Amber.copy(alpha = 0.14f))
                                .padding(horizontal = 7.dp, vertical = 2.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(10.dp)
                                    .height(2.dp)
                                    .background(SpatialPalette.Amber),
                            )
                            Text(
                                text = "等响度 ${config.loudnessStrengthPercent}%",
                                color = SpatialPalette.AmberText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (abs(snapshot.effectivePreampDb) > 0.05f) {
                        Text(
                            text = String.format(Locale.ROOT, "有效前级 %+.1fdB", snapshot.effectivePreampDb),
                            color = CarColors.TextMuted,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (onConvertToPeq != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(SpatialPalette.Sky.copy(alpha = 0.12f))
                                .border(0.75.dp, SpatialPalette.Sky.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onConvertToPeq)
                                .padding(horizontal = 8.dp, vertical = 3.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, tint = SpatialPalette.Sky, modifier = Modifier.size(12.dp))
                            Text(
                                text = "转入 PEQ 精调",
                                color = SpatialPalette.Sky,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            // 核心交互频响图（防误触契约：默认不选中；点中节点直接滑动可调，或先选中某频段再点该频段竖轨可调；未点中节点滑动放行滚动）
            var lastTapTimeMs by remember { mutableLongStateOf(0L) }
            var lastTapBandIdx by remember { mutableIntStateOf(-1) }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height)
                    .padding(horizontal = 10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(canvasBg)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val list = latestBands
                            if (list.isEmpty() || size.width <= 0 || size.height <= 0) return@awaitEachGesture
                            val padX = 24.dp.toPx()
                            val padTop = 26.dp.toPx()
                            val padBottom = 18.dp.toPx()
                            val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                            val plotH = (size.height - padTop - padBottom).coerceAtLeast(1f)
                            val hitRadius = 28.dp.toPx()
                            val slop = viewConfiguration.touchSlop

                            val activeIdx = findNearestNodeIndex(
                                bands = list,
                                point = down.position,
                                padX = padX,
                                padTop = padTop,
                                plotW = plotW,
                                plotH = plotH,
                                maxDistPx = hitRadius,
                                preferredIndex = latestSelectedIndex,
                            )
                            val hitNodeDirectly = activeIdx >= 0

                            var grabOffsetX = 0f
                            var grabOffsetY = 0f
                            if (hitNodeDirectly) {
                                val node = list[activeIdx]
                                val nodeCx = padX + EqResponseMath.freqToNormalizedX(node.freqHz) * plotW
                                val nodeDb = if (node.filterType.usesGain) node.gainDb.coerceIn(-CURVE_DB_LIMIT, CURVE_DB_LIMIT) else 0f
                                val nodeCy = padTop + plotH * (0.5f - nodeDb / (2f * CURVE_DB_LIMIT))
                                grabOffsetX = nodeCx - down.position.x
                                grabOffsetY = nodeCy - down.position.y
                                down.consume()
                                latestOnSelect(activeIdx)
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }

                            var moved = false
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        if (hitNodeDirectly) change.consume()
                                        break
                                    }
                                    val dx = change.position.x - down.position.x
                                    val dy = change.position.y - down.position.y
                                    val dist = hypot(dx, dy)

                                    if (!hitNodeDirectly) {
                                        // 未点中节点时，一旦发生拖动立即放行给外层页面滚动，绝不误改任何频段
                                        if (dist >= slop) {
                                            moved = true
                                            return@awaitEachGesture
                                        }
                                        continue
                                    }

                                    if (!moved && dist >= slop) {
                                        moved = true
                                        draggingIndex = activeIdx
                                    }
                                    change.consume()
                                    if (moved && activeIdx >= 0) {
                                        if (latestMode == EqMode.GRAPHIC_10) {
                                            val py = change.position.y + grabOffsetY
                                            val normY = ((py - padTop) / plotH).coerceIn(0f, 1f)
                                            val targetGain = CURVE_DB_LIMIT * (1f - 2f * normY)
                                            latestOnDrag(activeIdx, latestBands[activeIdx].freqHz, targetGain)
                                        } else {
                                            val px = change.position.x + grabOffsetX
                                            val py = change.position.y + grabOffsetY
                                            val normX = ((px - padX) / plotW).coerceIn(0f, 1f)
                                            val normY = ((py - padTop) / plotH).coerceIn(0f, 1f)
                                            val targetFreq = EqResponseMath.normalizedXToFreq(normX)
                                            val targetGain = CURVE_DB_LIMIT * (1f - 2f * normY)
                                            latestOnDrag(activeIdx, targetFreq, targetGain)
                                        }
                                    }
                                }

                                if (hitNodeDirectly) {
                                    if (moved) {
                                        latestOnDragFinished()
                                    } else if (activeIdx >= 0) {
                                        val now = SystemClock.uptimeMillis()
                                        if (lastTapBandIdx == activeIdx && (now - lastTapTimeMs) <= 320L) {
                                            lastTapBandIdx = -1
                                            lastTapTimeMs = 0L
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            latestOnDoubleTap(activeIdx)
                                        } else {
                                            lastTapBandIdx = activeIdx
                                            lastTapTimeMs = now
                                        }
                                    }
                                } else if (!moved) {
                                    // 轻点未直接命中节点圆心
                                    if (latestMode == EqMode.GRAPHIC_10) {
                                        val normX = ((down.position.x - padX) / plotW).coerceIn(0f, 1f)
                                        val tappedFreq = EqResponseMath.normalizedXToFreq(normX)
                                        val colIdx = list.indices.minByOrNull {
                                            abs(ln(list[it].freqHz / tappedFreq))
                                        } ?: -1
                                        if (colIdx >= 0) {
                                            val colX = padX + EqResponseMath.freqToNormalizedX(list[colIdx].freqHz) * plotW
                                            if (abs(down.position.x - colX) <= (plotW / 18f).coerceAtLeast(24.dp.toPx())) {
                                                if (colIdx == latestSelectedIndex) {
                                                    // 已选中该频段后再次点击该列竖轨 → 直接调到点击处增益（选中再点击）
                                                    val normY = ((down.position.y - padTop) / plotH).coerceIn(0f, 1f)
                                                    val targetGain = CURVE_DB_LIMIT * (1f - 2f * normY)
                                                    latestOnDrag(colIdx, list[colIdx].freqHz, targetGain)
                                                    latestOnDragFinished()
                                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                } else {
                                                    // 尚未选中 → 仅选中该频段高亮其导轨，绝不跳改增益
                                                    latestOnSelect(colIdx)
                                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                }
                                            }
                                        }
                                    } else if (latestSelectedIndex >= 0) {
                                        // PEQ 模式下轻点空白区取消当前选中态
                                        latestOnSelect(-1)
                                    }
                                }
                            } finally {
                                draggingIndex = -1
                            }
                        }
                    },
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val padX = 24.dp.toPx()
                    val padTop = 26.dp.toPx()
                    val padBottom = 18.dp.toPx()
                    val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                    val plotH = (size.height - padTop - padBottom).coerceAtLeast(1f)
                    val zeroY = padTop + plotH * 0.5f

                    fun dbToY(db: Float): Float {
                        val clamped = db.coerceIn(-CURVE_DB_LIMIT, CURVE_DB_LIMIT)
                        return padTop + plotH * (0.5f - clamped / (2f * CURVE_DB_LIMIT))
                    }

                    // 1. 纵横网格与图形模式 10 段融合竖轨
                    for (db in CURVE_DB_MARKS) {
                        val y = dbToY(db)
                        drawLine(
                            color = if (db == 0f) zeroLineColor else gridLineColor,
                            start = Offset(padX, y),
                            end = Offset(padX + plotW, y),
                            strokeWidth = if (db == 0f) 1.3.dp.toPx() else 0.75.dp.toPx(),
                        )
                    }
                    for ((gridIdx, pair) in CURVE_GRID_LABELS.withIndex()) {
                        val hz = pair.first
                        val x = padX + EqResponseMath.freqToNormalizedX(hz) * plotW
                        if (config.mode == EqMode.GRAPHIC_10) {
                            val isSelCol = gridIdx == highlightedIdx
                            val railW = if (isSelCol) 4.dp.toPx() else 2.5.dp.toPx()
                            drawRoundRect(
                                color = if (isSelCol) lineAccent.copy(alpha = 0.22f) else railColor,
                                topLeft = Offset(x - railW * 0.5f, padTop),
                                size = Size(railW, plotH),
                                cornerRadius = CornerRadius(railW * 0.5f, railW * 0.5f),
                            )
                            val bandGain = bands.getOrNull(gridIdx)?.gainDb ?: 0f
                            if (abs(bandGain) > 0.05f) {
                                val cy = dbToY(bandGain)
                                val topY = minOf(zeroY, cy)
                                val barH = abs(cy - zeroY)
                                drawRoundRect(
                                    color = lineAccent.copy(alpha = if (isSelCol) 0.75f * mainAlpha else 0.36f * mainAlpha),
                                    topLeft = Offset(x - railW * 0.5f, topY),
                                    size = Size(railW, barH),
                                    cornerRadius = CornerRadius(railW * 0.5f, railW * 0.5f),
                                )
                            }
                        } else {
                            drawLine(
                                color = gridLineColor,
                                start = Offset(x, padTop),
                                end = Offset(x, padTop + plotH),
                                strokeWidth = 0.75.dp.toPx(),
                            )
                        }
                    }

                    val normXs = snapshot.adaptiveNormX
                    val ptCount = normXs.size

                    // 2. 仅当存在选中/拖拽节点时才绘制单带半透明填充包络
                    if (config.enabled && highlightedIdx in bands.indices && ptCount > 1) {
                        singleFillPath.reset()
                        for (i in 0 until ptCount) {
                            val x = padX + normXs[i] * plotW
                            val y = dbToY(snapshot.selectedBandCurveDb[i])
                            if (i == 0) {
                                singleFillPath.moveTo(x, zeroY)
                                singleFillPath.lineTo(x, y)
                            } else {
                                singleFillPath.lineTo(x, y)
                            }
                        }
                        singleFillPath.lineTo(padX + plotW, zeroY)
                        singleFillPath.close()
                        drawPath(
                            path = singleFillPath,
                            color = lineAccent.copy(alpha = if (isLight) 0.14f else 0.18f),
                        )
                    }

                    // 3. 主 EQ 自适应加密综合频响曲线
                    if (ptCount > 1) {
                        mainLinePath.reset()
                        mainFillPath.reset()
                        for (i in 0 until ptCount) {
                            val x = padX + normXs[i] * plotW
                            val y = dbToY(snapshot.mainCurveDb[i])
                            if (i == 0) {
                                mainLinePath.moveTo(x, y)
                                mainFillPath.moveTo(x, zeroY)
                                mainFillPath.lineTo(x, y)
                            } else {
                                mainLinePath.lineTo(x, y)
                                mainFillPath.lineTo(x, y)
                            }
                        }
                        mainFillPath.lineTo(padX + plotW, zeroY)
                        mainFillPath.close()

                        drawPath(
                            path = mainFillPath,
                            brush = Brush.verticalGradient(
                                colors = fillColors,
                                startY = padTop,
                                endY = padTop + plotH,
                            ),
                        )
                        drawPath(
                            path = mainLinePath,
                            color = lineAccent.copy(alpha = mainAlpha),
                            style = mainStroke,
                        )
                    }

                    // 4. ISO 226 参考等响度叠加虚线
                    val totalLoud = snapshot.totalWithLoudnessDb
                    if (totalLoud != null && ptCount > 1) {
                        loudnessLinePath.reset()
                        for (i in 0 until ptCount) {
                            val x = padX + normXs[i] * plotW
                            val y = dbToY(totalLoud[i])
                            if (i == 0) loudnessLinePath.moveTo(x, y) else loudnessLinePath.lineTo(x, y)
                        }
                        drawPath(
                            path = loudnessLinePath,
                            color = SpatialPalette.Amber.copy(alpha = if (isBypassAudition) 0.35f else 0.90f),
                            style = loudnessStroke,
                        )
                    }

                    // 5. 控制节点 + 曲线直显频段与当前设置值标签（选中/拖动节点置顶绘制）
                    val nativeCanvas = drawContext.canvas.nativeCanvas
                    val fm = labelTextPaint.fontMetrics
                    val textH = fm.descent - fm.ascent
                    val pillPadX = 4.5.dp.toPx()
                    val pillPadY = 2.dp.toPx()
                    val pillRadius = 5.dp.toPx()
                    val nodeGap = 11.dp.toPx()
                    var prevLabelRight = -1000f
                    var prevLabelY = -1000f

                    val drawOrder = bands.indices.sortedBy { bands[it].freqHz }
                    for (pass in 0..1) {
                        if (pass == 0) {
                            prevLabelRight = -1000f
                            prevLabelY = -1000f
                        }
                        for (idx in drawOrder) {
                            val isSel = idx == highlightedIdx
                            if ((pass == 0 && isSel) || (pass == 1 && !isSel)) continue
                            val b = bands[idx]
                            val cx = padX + EqResponseMath.freqToNormalizedX(b.freqHz) * plotW
                            val cy = dbToY(if (b.filterType.usesGain) b.gainDb else 0f)
                            val isNonZero = !b.filterType.usesGain || abs(b.gainDb) > 0.05f
                            val nodeColor = when {
                                !b.enabled -> SpatialPalette.BypassSlate.copy(alpha = 0.45f)
                                isSel -> lineAccent
                                isNonZero -> lineAccent.copy(alpha = 0.88f)
                                else -> if (isLight) Color(0xFF1E293B) else Color(0xFFE2E8F0)
                            }
                            if (isSel) {
                                drawCircle(
                                    color = lineAccent.copy(alpha = 0.26f),
                                    radius = if (idx == draggingIndex) 16.dp.toPx() else 12.dp.toPx(),
                                    center = Offset(cx, cy),
                                )
                            }
                            drawCircle(
                                color = nodeColor,
                                radius = if (isSel) 7.dp.toPx() else 5.2.dp.toPx(),
                                center = Offset(cx, cy),
                            )
                            drawCircle(
                                color = if (isLight) Color.White else Color(0xFF0A0D12),
                                radius = if (isSel) 2.8.dp.toPx() else 2.dp.toPx(),
                                center = Offset(cx, cy),
                            )

                            // 构造节点直显标签：图形模式直接显示当前 dB（选中/拖动带频段名），PEQ 显示频段 + 值
                            val gainShort = if (abs(b.gainDb) < 0.05f) {
                                "0"
                            } else {
                                String.format(Locale.ROOT, "%+.1f", b.gainDb).removeSuffix(".0")
                            }
                            val freqShort = EqResponseMath.formatFreqLabel(b.freqHz)
                            val tagText = when {
                                config.mode == EqMode.GRAPHIC_10 && isSel -> "${freqShort} ${gainShort}dB"
                                config.mode == EqMode.GRAPHIC_10 -> gainShort
                                !b.enabled -> "$freqShort OFF"
                                !b.filterType.usesGain -> "${b.filterType.shortLabel} $freqShort"
                                else -> "$freqShort $gainShort"
                            }
                            labelTextPaint.textSize = with(density) { (if (isSel) 10.5f else 9.5f).sp.toPx() }
                            val textW = labelTextPaint.measureText(tagText)
                            val pillW = textW + pillPadX * 2f
                            val pillH = textH + pillPadY * 2f

                            var placeBelow = cy - nodeGap - pillH < 3.dp.toPx()
                            var labelCenterY = if (placeBelow) cy + nodeGap + pillH * 0.5f else cy - nodeGap - pillH * 0.5f
                            val labelCenterX = cx.coerceIn(pillW * 0.5f + 4.dp.toPx(), size.width - pillW * 0.5f - 4.dp.toPx())

                            if (pass == 0 && labelCenterX - pillW * 0.5f < prevLabelRight + 2.dp.toPx() && abs(labelCenterY - prevLabelY) < pillH + 2.dp.toPx()) {
                                placeBelow = !placeBelow
                                labelCenterY = if (placeBelow) cy + nodeGap + pillH * 0.5f else cy - nodeGap - pillH * 0.5f
                            }
                            labelCenterY = labelCenterY.coerceIn(pillH * 0.5f + 2.dp.toPx(), size.height - pillH * 0.5f - 2.dp.toPx())

                            labelRect.set(
                                labelCenterX - pillW * 0.5f,
                                labelCenterY - pillH * 0.5f,
                                labelCenterX + pillW * 0.5f,
                                labelCenterY + pillH * 0.5f,
                            )
                            labelPillPaint.color = if (isSel) labelActiveBgArgb else labelBgNeutralArgb
                            nativeCanvas.drawRoundRect(labelRect, pillRadius, pillRadius, labelPillPaint)

                            labelTextPaint.color = when {
                                isSel -> labelActiveFgArgb
                                !b.enabled -> labelMutedFgArgb
                                isNonZero -> labelNormalFgArgb
                                else -> labelMutedFgArgb
                            }
                            val textBaseline = labelCenterY - (fm.ascent + fm.descent) * 0.5f
                            nativeCanvas.drawText(tagText, labelCenterX, textBaseline, labelTextPaint)

                            if (pass == 0) {
                                prevLabelRight = labelRect.right
                                prevLabelY = labelCenterY
                            }
                        }
                    }
                }

                // 纵轴刻度微标
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .padding(start = 4.dp, top = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("+12", color = CarColors.TextMuted.copy(alpha = 0.72f), fontSize = 9.sp)
                    Text("0dB", color = CarColors.TextMuted.copy(alpha = 0.85f), fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                    Text("-12", color = CarColors.TextMuted.copy(alpha = 0.72f), fontSize = 9.sp)
                }
            }

            // 底部频率轴标签：严格按对数坐标与画布竖网格/导轨 1:1 像素对齐（图形模式下支持点击频段名直接选中该段）
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .height(26.dp),
            ) {
                val totalPx = with(density) { maxWidth.toPx() }
                val padPx = with(density) { 24.dp.toPx() }
                val plotPx = (totalPx - padPx * 2f).coerceAtLeast(1f)
                val labelHalfW = with(density) { 16.dp.toPx() }
                CURVE_GRID_LABELS.forEachIndexed { idx, (hz, label) ->
                    val centerPx = padPx + EqResponseMath.freqToNormalizedX(hz) * plotPx
                    val offsetX = (centerPx - labelHalfW).coerceIn(0f, (totalPx - labelHalfW * 2f).coerceAtLeast(0f))
                    val isSelBand = config.mode == EqMode.GRAPHIC_10 && idx == highlightedIdx
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(offsetX.roundToInt(), 0) }
                            .width(32.dp)
                            .fillMaxHeight()
                            .let { m ->
                                if (config.mode == EqMode.GRAPHIC_10) {
                                    m.clip(RoundedCornerShape(6.dp))
                                        .tactileClickable(pressedScale = 0.94f, haptic = true) {
                                            onSelectBand(if (selectedIndex == idx) -1 else idx)
                                        }
                                } else {
                                    m
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (isSelBand) lineAccent else CarColors.TextMuted,
                            fontSize = if (isSelBand) 10.5.sp else 9.5.sp,
                            fontWeight = if (isSelBand) FontWeight.ExtraBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** 查找最近控制节点；多节点重合或距离几乎相等时优先命中当前选中节点（解决 P2-08）。 */
private fun findNearestNodeIndex(
    bands: List<EqBand>,
    point: Offset,
    padX: Float,
    padTop: Float,
    plotW: Float,
    plotH: Float,
    maxDistPx: Float,
    preferredIndex: Int = -1,
): Int {
    var bestIdx = -1
    var bestDist = maxDistPx
    val tieEps = 3f
    for (i in bands.indices) {
        val b = bands[i]
        val cx = padX + EqResponseMath.freqToNormalizedX(b.freqHz) * plotW
        val db = if (b.filterType.usesGain) b.gainDb.coerceIn(-CURVE_DB_LIMIT, CURVE_DB_LIMIT) else 0f
        val cy = padTop + plotH * (0.5f - db / (2f * CURVE_DB_LIMIT))
        val d = hypot(point.x - cx, point.y - cy)
        if (d <= maxDistPx) {
            val better = when {
                bestIdx < 0 -> true
                abs(d - bestDist) <= tieEps -> i == preferredIndex
                else -> d < bestDist
            }
            if (better) {
                bestDist = d
                bestIdx = i
            }
        }
    }
    return bestIdx
}

/* ==================== 3. 预设胶囊栏（8 套常用 + 动态当前流派 + 自定义 + 全部预设库入口） ==================== */

@Composable
private fun EqPresetStrip(
    config: EqConfig,
    onApplyPreset: (EqPreset) -> Unit,
    onDeleteCustomPreset: (EqPreset) -> Unit,
    onClickAllPresets: () -> Unit,
    onClickSaveCustom: () -> Unit,
) {
    val activeId = config.activePresetId
    val visiblePresets = remember(config.customPresets, activeId) {
        val quick = EqConfig.QUICK_BUILT_IN_PRESETS
        val activeExtra = EqConfig.BUILT_IN_PRESETS.firstOrNull { p ->
            p.id == activeId && quick.none { it.id == p.id }
        }
        buildList {
            if (activeExtra != null) add(activeExtra)
            addAll(quick)
            addAll(config.customPresets)
        }
    }
    val totalPresetCount = EqConfig.BUILT_IN_PRESETS.size + config.customPresets.size
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        visiblePresets.forEach { preset ->
            val selected = activeId == preset.id && config.mode == preset.mode
            val bg = if (selected) SpatialPalette.ActiveSolidBg else SpatialPalette.SurfacePanel
            val fg = if (selected) SpatialPalette.ActiveSolidFg else CarColors.TextPrimary
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(bg)
                    .border(
                        width = if (selected) 0.dp else 0.75.dp,
                        color = if (selected) Color.Transparent else SpatialPalette.Hairline,
                        shape = RoundedCornerShape(999.dp),
                    )
                    .tactileClickable(pressedScale = 0.95f, haptic = true) { onApplyPreset(preset) }
                    .padding(start = 13.dp, end = if (preset.isBuiltIn) 13.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = preset.name,
                    color = fg,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
                if (!preset.isBuiltIn) {
                    // 扩大至 26dp 独立触区，方便车机点按删除不误触（解决 P2-19）
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .tactileClickable(pressedScale = 0.88f, haptic = true) {
                                onDeleteCustomPreset(preset)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "删除预设 ${preset.name}",
                            tint = fg.copy(alpha = 0.72f),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }

        // 全部流派预设库入口（30 套内置流派预设 + 最多 32 套自定义预设）
        Row(
            modifier = Modifier
                .height(36.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(SpatialPalette.Sky.copy(alpha = 0.12f))
                .border(0.75.dp, SpatialPalette.Sky.copy(alpha = 0.40f), RoundedCornerShape(999.dp))
                .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onClickAllPresets)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Equalizer,
                contentDescription = null,
                tint = SpatialPalette.Sky,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = "全部预设 ($totalPresetCount)",
                color = SpatialPalette.Sky,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }

        Row(
            modifier = Modifier
                .height(36.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(SpatialPalette.Emerald.copy(alpha = 0.12f))
                .border(0.75.dp, SpatialPalette.Emerald.copy(alpha = 0.42f), RoundedCornerShape(999.dp))
                .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onClickSaveCustom)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.BookmarkAdd,
                contentDescription = null,
                tint = SpatialPalette.Emerald,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = "存为预设 (${config.customPresets.size}/${EqConfig.MAX_CUSTOM_PRESETS})",
                color = SpatialPalette.Emerald,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/* ==================== 4. 专业参量 PEQ 精调面板（默认不选中，选中才展开微调） ==================== */

@Composable
private fun ParametricEqEditorCard(
    bands: List<EqBand>,
    selectedIndex: Int,
    wide: Boolean,
    focusedSliderIdx: Int,
    onFocusSlider: (Int) -> Unit,
    onSelectBand: (Int) -> Unit,
    onAddBand: () -> Unit,
    onDeleteBand: (Int) -> Unit,
    onUpdateBand: (Int, (EqBand) -> EqBand) -> Unit,
    onCommitBandChange: () -> Unit,
) {
    val selectedBand = bands.getOrNull(selectedIndex)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SpatialPalette.SurfacePanel,
        border = BorderStroke(0.8.dp, SpatialPalette.Hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    bands.forEachIndexed { idx, b ->
                        val isSel = idx == selectedIndex
                        val bg = when {
                            isSel -> SpatialPalette.ActiveSolidBg
                            !b.enabled -> SpatialPalette.SurfaceSegmentBg.copy(alpha = 0.55f)
                            else -> SpatialPalette.SurfaceElevated
                        }
                        val fg = when {
                            isSel -> SpatialPalette.ActiveSolidFg
                            !b.enabled -> CarColors.TextMuted.copy(alpha = 0.55f)
                            else -> CarColors.TextPrimary
                        }
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(bg)
                                .border(
                                    0.75.dp,
                                    if (isSel) Color.Transparent else SpatialPalette.Hairline,
                                    RoundedCornerShape(10.dp),
                                )
                                .tactileClickable(pressedScale = 0.95f, haptic = true) { onSelectBand(idx) }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "#${idx + 1} ${b.filterType.shortLabel}",
                                color = fg,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                text = "${EqResponseMath.formatFreqLabel(b.freqHz)} " +
                                    if (b.filterType.usesGain) String.format(Locale.ROOT, "%+.1f", b.gainDb)
                                    else String.format(Locale.ROOT, "Q%.1f", b.q),
                                color = fg.copy(alpha = 0.72f),
                                fontSize = 9.5.sp,
                                maxLines = 1,
                            )
                        }
                    }

                    if (bands.size < EqConfig.MAX_BANDS) {
                        Box(
                            modifier = Modifier
                                .height(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SpatialPalette.Sky.copy(alpha = 0.14f))
                                .border(0.75.dp, SpatialPalette.Sky.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                                .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onAddBand)
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "新增频段", tint = SpatialPalette.Sky, modifier = Modifier.size(15.dp))
                                Text("加段", color = SpatialPalette.Sky, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                if (selectedBand != null) {
                    Spacer(Modifier.width(8.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selectedBand.enabled) SpatialPalette.Emerald.copy(alpha = 0.16f) else SpatialPalette.SurfaceSegmentBg)
                                .border(
                                    0.75.dp,
                                    if (selectedBand.enabled) SpatialPalette.Emerald.copy(alpha = 0.45f) else SpatialPalette.Hairline,
                                    RoundedCornerShape(9.dp),
                                )
                                .toggleable(
                                    value = selectedBand.enabled,
                                    role = Role.Switch,
                                    onValueChange = { next ->
                                        onUpdateBand(selectedIndex) { it.copy(enabled = next) }
                                        onCommitBandChange()
                                    },
                                )
                                .padding(horizontal = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (selectedBand.enabled) "ON" else "旁路",
                                color = if (selectedBand.enabled) SpatialPalette.Emerald else CarColors.TextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(SpatialPalette.SurfaceSegmentBg)
                                .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(9.dp))
                                .tactileClickable(
                                    enabled = bands.size > 1,
                                    pressedScale = 0.92f,
                                    haptic = true,
                                    onClick = { onDeleteBand(selectedIndex) },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "删除频段",
                                tint = if (bands.size > 1) CarColors.TextSecondary else CarColors.TextMuted.copy(alpha = 0.35f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            if (selectedBand == null) {
                Text(
                    text = "默认未选中频段：点上方曲线节点或上方频段标签展开精调（滑块支持先选中再点击，或直接按住拖动）",
                    color = CarColors.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 2,
                )
            } else {
                val band = selectedBand
                val safeIdx = selectedIndex

                // 5 类滤波器类型切换胶囊（点击已选中类型直接早退，不误改用户 Q 值）
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        EqFilterType.entries.forEach { fType ->
                            val isSel = band.filterType == fType
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (isSel) SpatialPalette.Sky.copy(alpha = 0.20f) else SpatialPalette.SurfaceElevated)
                                    .border(
                                        0.8.dp,
                                        if (isSel) SpatialPalette.Sky.copy(alpha = 0.60f) else SpatialPalette.Hairline,
                                        RoundedCornerShape(9.dp),
                                    )
                                    .tactileClickable(pressedScale = 0.96f, haptic = true) {
                                        if (isSel) return@tactileClickable
                                        onUpdateBand(safeIdx) {
                                            it.copy(
                                                filterType = fType,
                                                gainDb = if (fType.usesGain) it.gainDb else 0f,
                                                q = fType.defaultQ,
                                            )
                                        }
                                        onCommitBandChange()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = fType.label,
                                    color = if (isSel) SpatialPalette.Sky else CarColors.TextSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (band.filterType.plainHint.isNotBlank()) {
                        Text(
                            text = band.filterType.plainHint,
                            color = CarColors.TextMuted,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // 三维高精度参量滑块（默认均未选中；requireFocusToTap = true：需先选中再点击，或直接按住拖动才调整）
                val logFreqPos = EqResponseMath.freqToNormalizedX(band.freqHz)
                val logQPos = (ln(band.q / EqBand.MIN_Q) / ln(EqBand.MAX_Q / EqBand.MIN_Q)).coerceIn(0f, 1f)
                val defaultQPos = (ln(band.filterType.defaultQ / EqBand.MIN_Q) / ln(EqBand.MAX_Q / EqBand.MIN_Q)).coerceIn(0f, 1f)
                val qFeelTag = when {
                    band.q < 0.9f -> "宽广"
                    band.q <= 2.5f -> "适中"
                    else -> "精准"
                }

                val freqSlider: @Composable (Modifier) -> Unit = { mod ->
                    CarPropertySlider(
                        label = "中心频率 Freq",
                        valueText = EqResponseMath.formatFreqWithUnit(band.freqHz),
                        value = logFreqPos,
                        range = 0f..1f,
                        minDelta = 0.0005f,
                        defaultValue = EqResponseMath.freqToNormalizedX(
                            EqConfig.ISO_10_FREQS_HZ.getOrElse(safeIdx) { 1000f },
                        ),
                        accent = SpatialPalette.Sky,
                        height = 44.dp,
                        focused = focusedSliderIdx == 10,
                        requireFocusToTap = true,
                        onFocus = { onFocusSlider(10) },
                        onDragFinished = onCommitBandChange,
                        onChange = { norm ->
                            val hz = EqResponseMath.normalizedXToFreq(norm)
                            val rounded = if (hz >= 1000f) ((hz / 10f).roundToInt() * 10f) else hz.roundToInt().toFloat()
                            onUpdateBand(safeIdx) { it.copy(freqHz = rounded) }
                        },
                        onReset = {
                            val defHz = EqConfig.ISO_10_FREQS_HZ.getOrElse(safeIdx) { 1000f }
                            onUpdateBand(safeIdx) { it.copy(freqHz = defHz) }
                            onCommitBandChange()
                        },
                        modifier = mod,
                    )
                }

                val gainSlider: @Composable (Modifier) -> Unit = { mod ->
                    CarPropertySlider(
                        label = if (band.filterType.usesGain) "增益 Gain" else "增益（通带固定 0 dB）",
                        valueText = if (band.filterType.usesGain) String.format(Locale.ROOT, "%+.1f dB", band.gainDb) else "0.0 dB",
                        value = if (band.filterType.usesGain) band.gainDb else 0f,
                        range = EqBand.MIN_GAIN_DB..EqBand.MAX_GAIN_DB,
                        defaultValue = 0f,
                        step = 0.1f,
                        dotStep = 3f,
                        accent = SpatialPalette.Emerald,
                        height = 44.dp,
                        focused = focusedSliderIdx == 11,
                        requireFocusToTap = true,
                        onFocus = { onFocusSlider(11) },
                        onDragFinished = onCommitBandChange,
                        onChange = { v ->
                            if (band.filterType.usesGain) {
                                val stepped = (v * 10f).roundToInt() / 10f
                                onUpdateBand(safeIdx) { it.copy(gainDb = stepped) }
                            }
                        },
                        onReset = {
                            if (band.filterType.usesGain) {
                                onUpdateBand(safeIdx) { it.copy(gainDb = 0f) }
                                onCommitBandChange()
                            }
                        },
                        modifier = mod,
                    )
                }

                val qSlider: @Composable (Modifier) -> Unit = { mod ->
                    CarPropertySlider(
                        label = "影响宽窄 Q",
                        valueText = String.format(Locale.ROOT, "Q %.2f · %s", band.q, qFeelTag),
                        value = logQPos,
                        range = 0f..1f,
                        minDelta = 0.0005f,
                        defaultValue = defaultQPos,
                        accent = SpatialPalette.Violet,
                        height = 44.dp,
                        focused = focusedSliderIdx == 12,
                        requireFocusToTap = true,
                        onFocus = { onFocusSlider(12) },
                        onDragFinished = onCommitBandChange,
                        onChange = { norm ->
                            val qVal = (EqBand.MIN_Q * (EqBand.MAX_Q / EqBand.MIN_Q).toDouble().pow(norm.toDouble())).toFloat()
                            val stepped = (qVal * 100f).roundToInt() / 100f
                            onUpdateBand(safeIdx) { it.copy(q = stepped) }
                        },
                        onReset = {
                            onUpdateBand(safeIdx) { it.copy(q = it.filterType.defaultQ) }
                            onCommitBandChange()
                        },
                        modifier = mod,
                    )
                }

                if (wide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        freqSlider(Modifier.weight(1f))
                        gainSlider(Modifier.weight(1f))
                        qSlider(Modifier.weight(1f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        freqSlider(Modifier.fillMaxWidth())
                        gainSlider(Modifier.fillMaxWidth())
                        qSlider(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

/* ==================== 5. 智能曲风 EQ + ISO 226 参考等响度 + 防削顶 + CarPlay 联动 ==================== */

@Composable
private fun EqAcousticControlsSection(
    config: EqConfig,
    effectiveConfig: EqConfig,
    snapshot: EqCurveSnapshot,
    genreResolution: EqGenreResolution,
    activeVolumeBalance: TrackVolumeBalanceState,
    currentSongTitle: String,
    wide: Boolean,
    focusedSliderIdx: Int,
    onFocusSlider: (Int) -> Unit,
    onUpdateConfig: ((EqConfig) -> EqConfig) -> Unit,
    onFlushConfig: () -> Unit,
    onOpenGenreMapping: () -> Unit,
    onNotifyToast: (String) -> Unit,
) {
    val autoGenreCard: @Composable (Modifier) -> Unit = { mod ->
        val genreInfo = genreResolution.genre
        val appliedPreset = genreResolution.appliedPreset
        val customRuleCount = config.genrePresetMap.size
        val statusSubtitle = when {
            !config.autoGenreEnabled -> "直接读取歌曲列表自带流派码（0 额外请求），关闭立即恢复手调曲线"
            genreResolution.isAutoOverridden && appliedPreset != null && genreInfo != null -> {
                val songPrefix = if (currentSongTitle.isNotBlank()) "《$currentSongTitle》" else "当前歌曲"
                "$songPrefix · ${genreInfo.displayTag} → 已匹配「${appliedPreset.name}」"
            }
            genreInfo != null -> {
                val songPrefix = if (currentSongTitle.isNotBlank()) "《$currentSongTitle》" else "当前歌曲"
                "$songPrefix · ${genreInfo.displayTag} → 保持手调曲线"
            }
            currentSongTitle.isNotBlank() -> "《$currentSongTitle》暂无流派编码 → 保持手调曲线"
            else -> "已开启 · 零额外网络请求，切歌 0ms 本地识别并 20ms 无爆音切换"
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SpatialPalette.SurfacePanel,
            border = BorderStroke(
                0.85.dp,
                if (config.autoGenreEnabled) SpatialPalette.Violet.copy(alpha = 0.48f) else SpatialPalette.Hairline,
            ),
            modifier = mod,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(SpatialPalette.Violet.copy(alpha = if (config.autoGenreEnabled) 0.20f else 0.10f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = SpatialPalette.Violet,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "智能曲风 EQ",
                                color = CarColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                text = statusSubtitle,
                                color = if (config.autoGenreEnabled && genreResolution.isAutoOverridden) {
                                    SpatialPalette.Violet
                                } else {
                                    CarColors.TextMuted
                                },
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Switch(
                        checked = config.autoGenreEnabled,
                        onCheckedChange = { checked ->
                            onUpdateConfig { cur ->
                                cur.copy(
                                    enabled = if (checked) true else cur.enabled,
                                    autoGenreEnabled = checked,
                                )
                            }
                            onFlushConfig()
                            onNotifyToast(
                                if (checked) "已开启智能曲风 EQ（按 QQ 音乐官方流派自动匹配）"
                                else "已关闭智能曲风 EQ，恢复手调曲线",
                            )
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = SpatialPalette.Violet,
                        ),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (customRuleCount > 0) {
                            "0 额外请求 · 29 个编码独立映射（已自定义 $customRuleCount 项）"
                        } else {
                            "0 额外请求 · 29 个官方编码独立专属预设，不强制归类"
                        },
                        color = CarColors.TextMuted,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(SpatialPalette.Violet.copy(alpha = 0.12f))
                            .border(0.75.dp, SpatialPalette.Violet.copy(alpha = 0.36f), RoundedCornerShape(8.dp))
                            .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onOpenGenreMapping)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = SpatialPalette.Violet, modifier = Modifier.size(12.dp))
                        Text(
                            text = "配置映射",
                            color = SpatialPalette.Violet,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }

    val volumeBalanceCard: @Composable (Modifier) -> Unit = { mod ->
        val selectedTarget = remember(config.volumeBalanceTargetLufs) {
            VolumeBalanceTarget.nearestTo(config.volumeBalanceTargetLufs)
        }
        val statusText = remember(config.volumeBalanceEnabled, config.volumeBalanceTargetLufs, activeVolumeBalance) {
            if (!config.volumeBalanceEnabled) {
                "默认关闭 · 整曲固定增益拉平歌间音量差，不改变高低音与动态起伏"
            } else {
                activeVolumeBalance.summaryText()
            }
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SpatialPalette.SurfacePanel,
            border = BorderStroke(
                0.85.dp,
                if (config.volumeBalanceEnabled) SpatialPalette.Sky.copy(alpha = 0.48f) else SpatialPalette.Hairline,
            ),
            modifier = mod,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(SpatialPalette.Sky.copy(alpha = if (config.volumeBalanceEnabled) 0.20f else 0.10f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = SpatialPalette.Sky,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "曲目音量均衡（ReplayGain）",
                                color = CarColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                text = statusText,
                                color = if (config.volumeBalanceEnabled &&
                                    activeVolumeBalance.reason == TrackVolumeBalanceReason.APPLIED
                                ) {
                                    SpatialPalette.Sky
                                } else {
                                    CarColors.TextMuted
                                },
                                fontSize = 10.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Switch(
                        checked = config.volumeBalanceEnabled,
                        onCheckedChange = { checked ->
                            onUpdateConfig { it.copy(volumeBalanceEnabled = checked) }
                            onFlushConfig()
                            onNotifyToast(
                                if (checked) "已开启曲目音量均衡（整曲固定增益 · 保留原动态）"
                                else "已关闭曲目音量均衡，恢复原曲响度",
                            )
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = SpatialPalette.Sky,
                        ),
                    )
                }

                AnimatedVisibility(
                    visible = config.volumeBalanceEnabled,
                    enter = expandVertically(CarMotion.enterTween(160)) + fadeIn(CarMotion.enterTween(140)),
                    exit = shrinkVertically(CarMotion.exitTween(120)) + fadeOut(CarMotion.exitTween(100)),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            VolumeBalanceTarget.entries.forEach { preset ->
                                val active = selectedTarget == preset
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (active) SpatialPalette.Sky.copy(alpha = 0.20f)
                                            else SpatialPalette.SurfaceElevated,
                                        )
                                        .border(
                                            0.8.dp,
                                            if (active) SpatialPalette.Sky.copy(alpha = 0.55f) else SpatialPalette.Hairline,
                                            RoundedCornerShape(10.dp),
                                        )
                                        .tactileClickable(pressedScale = 0.96f, haptic = true) {
                                            onUpdateConfig { it.copy(volumeBalanceTargetLufs = preset.targetLufs) }
                                            onFlushConfig()
                                        }
                                        .padding(vertical = 7.dp, horizontal = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = preset.shortLabel,
                                        color = if (active) SpatialPalette.Sky else CarColors.TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        Text(
                            text = selectedTarget.hint,
                            color = CarColors.TextMuted,
                            fontSize = 10.sp,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }

    val loudnessCard: @Composable (Modifier) -> Unit = { mod ->
        val s = config.loudnessStrengthPercent / 100f
        val bassBoost = 8.5f * s
        val trebleBoost = 2.6f * s
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SpatialPalette.SurfacePanel,
            border = BorderStroke(
                0.85.dp,
                if (config.loudnessEnabled) SpatialPalette.Amber.copy(alpha = 0.45f) else SpatialPalette.Hairline,
            ),
            modifier = mod,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(SpatialPalette.Amber.copy(alpha = if (config.loudnessEnabled) 0.20f else 0.10f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Hearing,
                                contentDescription = null,
                                tint = SpatialPalette.Amber,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "ISO 226 参考等响度补偿",
                                color = CarColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                text = if (config.loudnessEnabled) {
                                    String.format(Locale.ROOT, "手动强度 · 低频 +%.1fdB / 极高频 +%.1fdB（独立生效）", bassBoost, trebleBoost)
                                } else {
                                    "独立开关（默认关闭）· 低音量手动补低频与空气感"
                                },
                                color = CarColors.TextMuted,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Switch(
                        checked = config.loudnessEnabled,
                        onCheckedChange = { checked ->
                            onUpdateConfig { it.copy(loudnessEnabled = checked) }
                            onFlushConfig()
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = SpatialPalette.Amber,
                        ),
                    )
                }

                AnimatedVisibility(
                    visible = config.loudnessEnabled,
                    enter = expandVertically(CarMotion.enterTween(160)) + fadeIn(CarMotion.enterTween(140)),
                    exit = shrinkVertically(CarMotion.exitTween(120)) + fadeOut(CarMotion.exitTween(100)),
                ) {
                    CarPropertySlider(
                        label = "参考等响度强度（手动）",
                        valueText = "${config.loudnessStrengthPercent}%",
                        value = config.loudnessStrengthPercent.toFloat(),
                        range = 10f..100f,
                        defaultValue = 50f,
                        step = 5f,
                        dotStep = 15f,
                        accent = SpatialPalette.Amber,
                        height = 40.dp,
                        focused = focusedSliderIdx == 20,
                        requireFocusToTap = true,
                        onFocus = { onFocusSlider(20) },
                        onDragFinished = onFlushConfig,
                        onChange = { v ->
                            val stepped = ((v / 5f).roundToInt() * 5).coerceIn(10, 100)
                            onUpdateConfig { it.copy(loudnessStrengthPercent = stepped) }
                        },
                        onReset = {
                            onUpdateConfig { it.copy(loudnessStrengthPercent = 50) }
                            onFlushConfig()
                        },
                    )
                }
            }
        }
    }

    val preampAndCarPlayCard: @Composable (Modifier) -> Unit = { mod ->
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SpatialPalette.SurfacePanel,
            border = BorderStroke(0.8.dp, SpatialPalette.Hairline),
            modifier = mod,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EqCompactToggleChip(
                        icon = Icons.Rounded.Shield,
                        title = "自动防削顶",
                        subtitle = if (config.autoPreamp && snapshot.autoCompDb < -0.05f) {
                            String.format(Locale.ROOT, "自动补 %.1f dB", snapshot.autoCompDb)
                        } else {
                            "联合手动前级防破音"
                        },
                        checked = config.autoPreamp,
                        accent = SpatialPalette.Emerald,
                        modifier = Modifier.weight(1f),
                        onToggle = { next ->
                            onUpdateConfig { cur -> cur.copy(autoPreamp = next) }
                            onFlushConfig()
                        },
                    )
                    EqCompactToggleChip(
                        icon = Icons.Rounded.DirectionsCar,
                        title = "CarPlay 联动",
                        subtitle = if (config.applyToCarPlayMedia) "媒体流同步 · 导航/通话隔离" else "仅作用于 QQ 音乐",
                        checked = config.applyToCarPlayMedia,
                        accent = SpatialPalette.Sky,
                        modifier = Modifier.weight(1f),
                        onToggle = { next ->
                            onUpdateConfig { cur -> cur.copy(applyToCarPlayMedia = next) }
                            onFlushConfig()
                        },
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CarPropertySlider(
                        label = if (effectiveConfig.autoPreamp && abs(snapshot.effectivePreampDb - effectiveConfig.preampDb) > 0.1f) {
                            String.format(Locale.ROOT, "手动前级（实际生效 %+.1f dB）", snapshot.effectivePreampDb)
                        } else {
                            "手动前级增益 Pre-Amp"
                        },
                        valueText = String.format(Locale.ROOT, "%+.1f dB", config.preampDb),
                        value = config.preampDb,
                        range = EqConfig.MIN_PREAMP_DB..EqConfig.MAX_PREAMP_DB,
                        defaultValue = 0f,
                        step = 0.5f,
                        dotStep = 6f,
                        accent = SpatialPalette.Emerald,
                        height = 40.dp,
                        focused = focusedSliderIdx == 21,
                        requireFocusToTap = true,
                        onFocus = { onFocusSlider(21) },
                        onDragFinished = onFlushConfig,
                        onChange = { v ->
                            val stepped = ((v * 2f).roundToInt() / 2f)
                                .coerceIn(EqConfig.MIN_PREAMP_DB, EqConfig.MAX_PREAMP_DB)
                            onUpdateConfig { it.copy(preampDb = stepped) }
                        },
                        onReset = {
                            onUpdateConfig { it.copy(preampDb = 0f) }
                            onFlushConfig()
                        },
                    )
                    Text(
                        text = "进入 EQ 前的整体音量预补偿（拉高 EQ 时预降音量防破音；已开「自动防削顶」时日常无需手动调）",
                        color = CarColors.TextMuted,
                        fontSize = 10.sp,
                        maxLines = 2,
                    )
                }
            }
        }
    }

    if (wide) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                autoGenreCard(Modifier.fillMaxWidth())
                volumeBalanceCard(Modifier.fillMaxWidth())
                loudnessCard(Modifier.fillMaxWidth())
            }
            preampAndCarPlayCard(Modifier.weight(1f))
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            autoGenreCard(Modifier.fillMaxWidth())
            volumeBalanceCard(Modifier.fillMaxWidth())
            loudnessCard(Modifier.fillMaxWidth())
            preampAndCarPlayCard(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun EqCompactToggleChip(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onToggle: (Boolean) -> Unit,
) {
    val view = LocalView.current
    val bg = if (checked) accent.copy(alpha = 0.13f) else SpatialPalette.SurfaceElevated
    val border = if (checked) accent.copy(alpha = 0.42f) else SpatialPalette.Hairline
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(bg)
            .border(0.8.dp, border, RoundedCornerShape(11.dp))
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = { next ->
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onToggle(next)
                },
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) accent else CarColors.TextMuted,
            modifier = Modifier.size(16.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = title,
                color = CarColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Text(
                text = subtitle,
                color = CarColors.TextMuted,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (checked) accent else SpatialPalette.BypassSlate.copy(alpha = 0.45f)),
        )
    }
}

/* ==================== 6. REW / AutoEQ ParametricEQ.txt 双向导入导出弹窗 ==================== */

@Composable
private fun AutoEqImportExportDialog(
    config: EqConfig,
    sampleRateHz: Int,
    onDismiss: () -> Unit,
    onApplyImported: (preampDb: Float, hasExplicitPreamp: Boolean, bands: List<EqBand>) -> Unit,
    onNotifyToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val isLight = currentAppThemeSpec.isLight
    val onAccentFg = highContrastOnAccent(isLight)
    var dialogTab by remember { mutableIntStateOf(0) }
    var importText by remember { mutableStateOf("") }
    val exportedText = remember(config, sampleRateHz) { AutoEqParser.export(config, sampleRateHz) }
    val parsePreview = remember(importText) {
        if (importText.isBlank()) null else AutoEqParser.parse(importText)
    }

    CarScaledAlertDialog(
        onDismissRequest = onDismiss,
        maxWidth = 600.dp,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "REW / AutoEQ 校准文件",
                        color = CarColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "兼容 Equalizer APO · AutoEq · REW 实车测音 ParametricEQ.txt",
                        color = CarColors.TextMuted,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SpatialPalette.SurfaceSegmentBg,
                    border = BorderStroke(0.75.dp, SpatialPalette.Hairline),
                ) {
                    Row(modifier = Modifier.padding(2.5.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        ModeSegmentButton(
                            label = "导入",
                            icon = Icons.Rounded.ContentPaste,
                            selected = dialogTab == 0,
                            accent = SpatialPalette.Emerald,
                            onClick = { dialogTab = 0 },
                        )
                        ModeSegmentButton(
                            label = "导出",
                            icon = Icons.Rounded.ContentCopy,
                            selected = dialogTab == 1,
                            accent = SpatialPalette.Sky,
                            onClick = { dialogTab = 1 },
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (dialogTab == 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                if (clip.isNotBlank()) {
                                    importText = clip
                                } else {
                                    onNotifyToast("剪贴板暂无文本内容")
                                }
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CarColors.TextPrimary),
                            border = BorderStroke(0.8.dp, SpatialPalette.Hairline),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("粘贴剪贴板", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                importText = """
                                    Preamp: -3.2 dB
                                    Filter 1: ON LS Fc 85 Hz Gain 2.8 dB Q 0.71
                                    Filter 2: ON PK Fc 165 Hz Gain -3.5 dB Q 2.10
                                    Filter 3: ON PK Fc 380 Hz Gain -1.6 dB Q 1.50
                                    Filter 4: ON PK Fc 2400 Hz Gain 2.2 dB Q 1.40
                                    Filter 5: ON HS Fc 10000 Hz Gain 2.5 dB Q 0.71
                                """.trimIndent()
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CarColors.TextPrimary),
                            border = BorderStroke(0.8.dp, SpatialPalette.Hairline),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("填入车舱示例", fontSize = 12.sp)
                        }
                    }

                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it },
                        placeholder = {
                            Text(
                                text = "粘贴 ParametricEQ.txt 内容，例如：\nPreamp: -4.2 dB\nFilter 1: ON PK Fc 105 Hz Gain 3.4 dB Q 0.70",
                                fontSize = 11.5.sp,
                                color = CarColors.TextMuted,
                            )
                        },
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = CarColors.TextPrimary,
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = CarColors.TextPrimary,
                            unfocusedTextColor = CarColors.TextPrimary,
                            cursorColor = SpatialPalette.Emerald,
                            focusedBorderColor = SpatialPalette.Emerald,
                            unfocusedBorderColor = SpatialPalette.Hairline,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 140.dp, max = 210.dp),
                    )

                    if (parsePreview != null) {
                        val validCount = parsePreview.bands.size
                        val statusColor = if (validCount > 0) SpatialPalette.Emerald else SpatialPalette.AmberText
                        Text(
                            text = if (validCount > 0) {
                                buildString {
                                    append("已解析 $validCount 个有效频段")
                                    if (parsePreview.hasExplicitPreamp) {
                                        append(String.format(Locale.ROOT, " · 显式 Preamp %+.1f dB", parsePreview.preampDb))
                                    } else {
                                        append(" · 无 Preamp（将启用自动防削顶）")
                                    }
                                    if (parsePreview.skippedLines > 0) append(" · 跳过 ${parsePreview.skippedLines} 行")
                                    if (parsePreview.truncatedToMax) append("（超出 ${EqConfig.MAX_BANDS} 段已截断）")
                                }
                            } else {
                                "未识别到标准 Filter 行，请检查是否包含 Filter 1: ON PK Fc ... Hz Gain ... dB Q ..."
                            },
                            color = statusColor,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (parsePreview.warnings.isNotEmpty()) {
                            val shown = parsePreview.warnings.take(3)
                            val more = parsePreview.warnings.size - shown.size
                            Text(
                                text = shown.joinToString("\n") + if (more > 0) "\n…另有 $more 条解析提示" else "",
                                color = SpatialPalette.AmberText,
                                fontSize = 10.5.sp,
                            )
                        }
                    }
                } else {
                    Text(
                        text = "说明：导出包含当前 EQ 频段与对应安全前级（不含独立等响度补偿），严格采用国际点号小数格式。",
                        color = CarColors.TextMuted,
                        fontSize = 11.sp,
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SpatialPalette.SurfaceElevated,
                        border = BorderStroke(0.75.dp, SpatialPalette.Hairline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 140.dp, max = 230.dp),
                    ) {
                        Text(
                            text = exportedText,
                            color = CarColors.TextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = CarColors.TextSecondary)
            }
        },
        confirmButton = {
            if (dialogTab == 0) {
                val canApply = parsePreview != null && parsePreview.bands.isNotEmpty()
                Button(
                    enabled = canApply,
                    onClick = {
                        val res = parsePreview ?: return@Button
                        onApplyImported(res.preampDb, res.hasExplicitPreamp, res.bands)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SpatialPalette.Emerald,
                        contentColor = onAccentFg,
                    ),
                    shape = RoundedCornerShape(11.dp),
                ) {
                    Text("应用到 PEQ", fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("ParametricEQ.txt", exportedText))
                        onNotifyToast("已复制 ParametricEQ.txt 到剪贴板")
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SpatialPalette.Sky,
                        contentColor = onAccentFg,
                    ),
                    shape = RoundedCornerShape(11.dp),
                ) {
                    Text("复制导出文本", fontWeight = FontWeight.Bold)
                }
            }
        },
    )
}

@Composable
private fun SaveCustomEqPresetDialog(
    defaultName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val isLight = currentAppThemeSpec.isLight
    val onAccentFg = highContrastOnAccent(isLight)
    var name by remember { mutableStateOf(defaultName) }
    CarScaledAlertDialog(
        onDismissRequest = onDismiss,
        maxWidth = 440.dp,
        title = {
            Text(
                text = "保存自定义 EQ 预设",
                color = CarColors.TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 16) name = it },
                singleLine = true,
                placeholder = { Text("输入预设名称（最多 16 字）", fontSize = 12.sp, color = CarColors.TextMuted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = CarColors.TextPrimary,
                    unfocusedTextColor = CarColors.TextPrimary,
                    cursorColor = SpatialPalette.Emerald,
                    focusedBorderColor = SpatialPalette.Emerald,
                    unfocusedBorderColor = SpatialPalette.Hairline,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = CarColors.TextSecondary)
            }
        },
        confirmButton = {
            Button(
                enabled = name.trim().isNotEmpty(),
                onClick = { onConfirm(name.trim()) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = SpatialPalette.Emerald,
                    contentColor = onAccentFg,
                ),
                shape = RoundedCornerShape(11.dp),
            ) {
                Text("保存预设", fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun EqResetChoiceDialog(
    currentMode: EqMode,
    savedSnapshot: EqSavedSnapshot?,
    onDismiss: () -> Unit,
    onRestoreSaved: () -> Unit,
    onResetZero: () -> Unit,
) {
    val hasSaved = savedSnapshot != null
    val savedSummary = remember(savedSnapshot) {
        if (savedSnapshot == null) {
            "尚未保存过调音快照（可先点顶部「保存」按钮）"
        } else {
            val timeStr = if (savedSnapshot.savedAtMs > 0L) {
                SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(savedSnapshot.savedAtMs))
            } else {
                "已存档"
            }
            "${savedSnapshot.mode.label} · $timeStr 保存"
        }
    }
    val curModeName = if (currentMode == EqMode.PARAMETRIC) "专业参量 PEQ" else "图形 10 段"

    CarScaledAlertDialog(
        onDismissRequest = onDismiss,
        maxWidth = 440.dp,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = SpatialPalette.Emerald, modifier = Modifier.size(20.dp))
                Text(
                    text = "选择重置方式",
                    color = CarColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // 选项 1：恢复上次保存
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (hasSaved) SpatialPalette.Emerald.copy(alpha = 0.12f)
                            else SpatialPalette.SurfaceSegmentBg.copy(alpha = 0.55f),
                        )
                        .border(
                            0.9.dp,
                            if (hasSaved) SpatialPalette.Emerald.copy(alpha = 0.48f) else SpatialPalette.Hairline,
                            RoundedCornerShape(12.dp),
                        )
                        .tactileClickable(enabled = hasSaved, pressedScale = 0.98f, haptic = true, onClick = onRestoreSaved)
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = if (hasSaved) SpatialPalette.Emerald else CarColors.TextMuted.copy(alpha = 0.45f),
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "重置为上次保存",
                            color = if (hasSaved) CarColors.TextPrimary else CarColors.TextMuted.copy(alpha = 0.55f),
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = savedSummary,
                            color = if (hasSaved) CarColors.TextSecondary else CarColors.TextMuted.copy(alpha = 0.50f),
                            fontSize = 11.sp,
                        )
                    }
                }

                // 选项 2：重置归 0
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SpatialPalette.SurfaceElevated)
                        .border(0.85.dp, SpatialPalette.Hairline, RoundedCornerShape(12.dp))
                        .tactileClickable(pressedScale = 0.98f, haptic = true, onClick = onResetZero)
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        tint = SpatialPalette.Amber,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "重置归 0（平直原声）",
                            color = CarColors.TextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "清空当前「$curModeName」全部增益与前级，保留已保存快照",
                            color = CarColors.TextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = CarColors.TextSecondary)
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun AllEqPresetsDialog(
    config: EqConfig,
    onDismiss: () -> Unit,
    onApplyPreset: (EqPreset) -> Unit,
    onDeleteCustomPreset: (EqPreset) -> Unit,
    onClickCreateCustom: () -> Unit,
) {
    val isLight = currentAppThemeSpec.isLight
    val onAccentFg = highContrastOnAccent(isLight)
    var tab by remember { mutableIntStateOf(0) } // 0=全部 1=常用 2=流派 3=自定义
    var query by remember { mutableStateOf("") }
    val activeId = config.activePresetId

    val quickIds = remember { EqConfig.QUICK_BUILT_IN_PRESETS.map { it.id }.toSet() }
    val filteredPresets = remember(tab, query, config.customPresets) {
        val base = when (tab) {
            1 -> EqConfig.QUICK_BUILT_IN_PRESETS
            2 -> EqConfig.BUILT_IN_PRESETS.filterNot { it.id in quickIds }
            3 -> config.customPresets
            else -> EqConfig.BUILT_IN_PRESETS + config.customPresets
        }
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) base else base.filter {
            it.name.lowercase(Locale.ROOT).contains(q) || it.description.lowercase(Locale.ROOT).contains(q)
        }
    }

    CarScaledAlertDialog(
        onDismissRequest = onDismiss,
        maxWidth = 580.dp,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "全部 EQ 预设库（${EqConfig.BUILT_IN_PRESETS.size} 内置 + ${config.customPresets.size} 自定义）",
                        color = CarColors.TextPrimary,
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = "流派预设参考 Apple CoreAudio / VLC / EasyEffects ISO-10 标准曲线",
                        color = CarColors.TextMuted,
                        fontSize = 10.5.sp,
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        0 to "全部",
                        1 to "常用 (${EqConfig.QUICK_BUILT_IN_PRESETS.size})",
                        2 to "开源流派 (${EqConfig.BUILT_IN_PRESETS.size - EqConfig.QUICK_BUILT_IN_PRESETS.size})",
                        3 to "自定义 (${config.customPresets.size})",
                    ).forEach { (idx, label) ->
                        val selected = tab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) SpatialPalette.ActiveSolidBg else SpatialPalette.SurfaceSegmentBg)
                                .border(0.75.dp, if (selected) Color.Transparent else SpatialPalette.Hairline, RoundedCornerShape(9.dp))
                                .tactileClickable(pressedScale = 0.96f, haptic = true) { tab = idx },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                color = if (selected) SpatialPalette.ActiveSolidFg else CarColors.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { if (it.length <= 24) query = it },
                    singleLine = true,
                    placeholder = { Text("搜索预设名称或特点（如 金属 / 电子 / 国风 / 蓝调）", fontSize = 11.5.sp, color = CarColors.TextMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = CarColors.TextPrimary,
                        unfocusedTextColor = CarColors.TextPrimary,
                        cursorColor = SpatialPalette.Sky,
                        focusedBorderColor = SpatialPalette.Sky,
                        unfocusedBorderColor = SpatialPalette.Hairline,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 310.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (filteredPresets.isEmpty()) {
                        Text(
                            text = if (tab == 3) "还没有自定义预设，点下方「新增自定义预设」即可将当前曲线存档" else "未找到匹配的预设",
                            color = CarColors.TextMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 18.dp),
                        )
                    } else {
                        filteredPresets.forEach { preset ->
                            val isActive = preset.id == activeId && config.mode == preset.mode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(
                                        if (isActive) SpatialPalette.Emerald.copy(alpha = 0.13f)
                                        else SpatialPalette.SurfacePanel,
                                    )
                                    .border(
                                        0.8.dp,
                                        if (isActive) SpatialPalette.Emerald.copy(alpha = 0.50f) else SpatialPalette.Hairline,
                                        RoundedCornerShape(11.dp),
                                    )
                                    .tactileClickable(pressedScale = 0.985f, haptic = true) { onApplyPreset(preset) }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = preset.name,
                                            color = if (isActive) SpatialPalette.Emerald else CarColors.TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = if (!preset.isBuiltIn) "自定义" else if (preset.mode == EqMode.PARAMETRIC) "PEQ" else "10段",
                                            color = if (!preset.isBuiltIn) SpatialPalette.Violet else CarColors.TextMuted,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(
                                                    if (!preset.isBuiltIn) SpatialPalette.Violet.copy(alpha = 0.14f)
                                                    else SpatialPalette.SurfaceSegmentBg,
                                                )
                                                .padding(horizontal = 6.dp, vertical = 1.dp),
                                        )
                                        if (isActive) {
                                            Text(
                                                text = "生效中",
                                                color = SpatialPalette.Emerald,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                    if (preset.description.isNotBlank()) {
                                        Text(
                                            text = preset.description,
                                            color = CarColors.TextMuted,
                                            fontSize = 10.5.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (!preset.isBuiltIn) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .tactileClickable(pressedScale = 0.9f, haptic = true) {
                                                onDeleteCustomPreset(preset)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "删除 ${preset.name}",
                                            tint = CarColors.TextMuted,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onClickCreateCustom) {
                Text("+ 新增自定义预设 (${config.customPresets.size}/${EqConfig.MAX_CUSTOM_PRESETS})", color = SpatialPalette.Emerald, fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = SpatialPalette.Sky,
                    contentColor = onAccentFg,
                ),
                shape = RoundedCornerShape(11.dp),
            ) {
                Text("关闭", fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun EqGenreMappingDialog(
    config: EqConfig,
    activeGenreCode: Int?,
    onDismiss: () -> Unit,
    onSelectPresetForCode: (Int, String) -> Unit,
    onRemoveCustomCode: (Int) -> Unit,
    onResetDefaultMapping: () -> Unit,
    onClickCreateCustomPreset: () -> Unit,
) {
    val isLight = currentAppThemeSpec.isLight
    val onAccentFg = highContrastOnAccent(isLight)
    var expandedCode by remember { mutableStateOf(activeGenreCode) }
    var searchQuery by remember { mutableStateOf("") }
    var showAddCodeRow by remember { mutableStateOf(false) }
    var newCodeInput by remember { mutableStateOf("") }

    // 合并全部 29 个已知官方编码 + 用户手动扩展的新编码 + 当前播放遇到的表外新编码（零归类，逐编码完全独立）
    val allGenreRows = remember(config.genrePresetMap, activeGenreCode) {
        val knownCodes = EqGenreResolver.KNOWN_GENRE_SPECS.map { it.code }.toSet()
        val extraCodes = buildSet {
            config.genrePresetMap.keys.mapNotNull { it.toIntOrNull() }.filter { it >= 0 && it !in knownCodes }.forEach { add(it) }
            if (activeGenreCode != null && activeGenreCode > 0 && activeGenreCode !in knownCodes) add(activeGenreCode)
        }.sorted()
        val extraSpecs = extraCodes.map { code ->
            EqGenreSpec(
                code = code,
                zhName = "自定义编码 #$code",
                enName = "",
                defaultPresetId = EqConfig.PRESET_KEEP_CURRENT_ID,
                referenceNote = "表外扩展 QQ 音乐流派编码，可自由绑定任意预设",
            )
        }
        val combined = extraSpecs + EqGenreResolver.KNOWN_GENRE_SPECS
        // 若当前有播放中曲目，将其对应编码置顶方便一眼调整
        if (activeGenreCode != null) {
            val activeSpec = combined.firstOrNull { it.code == activeGenreCode }
            if (activeSpec != null) listOf(activeSpec) + combined.filterNot { it.code == activeGenreCode } else combined
        } else {
            combined
        }
    }

    val filteredRows = remember(allGenreRows, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) allGenreRows else allGenreRows.filter { spec ->
            spec.code.toString().contains(q) ||
                spec.zhName.lowercase(Locale.ROOT).contains(q) ||
                spec.enName.lowercase(Locale.ROOT).contains(q) ||
                spec.referenceNote.lowercase(Locale.ROOT).contains(q)
        }
    }

    val allPresetLabels = remember(config.customPresets) {
        buildMap {
            put(EqConfig.PRESET_KEEP_CURRENT_ID, "保持手调曲线")
            EqConfig.BUILT_IN_PRESETS.forEach { put(it.id, it.name) }
            config.customPresets.forEach { put(it.id, "自定义·${it.name}") }
        }
    }

    CarScaledAlertDialog(
        onDismissRequest = onDismiss,
        maxWidth = 600.dp,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = SpatialPalette.Violet, modifier = Modifier.size(20.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "独立曲风编码映射（不归类）",
                            color = CarColors.TextPrimary,
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            text = "每个 QQ 音乐 genre 编码独立配置专属预设，支持新增任意数字编码与自定义预设",
                            color = CarColors.TextMuted,
                            fontSize = 10.5.sp,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(SpatialPalette.Violet.copy(alpha = 0.14f))
                        .border(0.75.dp, SpatialPalette.Violet.copy(alpha = 0.38f), RoundedCornerShape(8.dp))
                        .tactileClickable(pressedScale = 0.95f, haptic = true) { showAddCodeRow = !showAddCodeRow }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = SpatialPalette.Violet, modifier = Modifier.size(13.dp))
                    Text("绑定新码", color = SpatialPalette.Violet, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimatedVisibility(visible = showAddCodeRow) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = newCodeInput,
                            onValueChange = { txt -> newCodeInput = txt.filter { it.isDigit() }.take(4) },
                            singleLine = true,
                            placeholder = { Text("输入 QQ 音乐数字编码，如 72", fontSize = 11.5.sp, color = CarColors.TextMuted) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = CarColors.TextPrimary,
                                unfocusedTextColor = CarColors.TextPrimary,
                                cursorColor = SpatialPalette.Violet,
                                focusedBorderColor = SpatialPalette.Violet,
                                unfocusedBorderColor = SpatialPalette.Hairline,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = newCodeInput.toIntOrNull() != null,
                            onClick = {
                                val parsed = newCodeInput.toIntOrNull() ?: return@Button
                                onSelectPresetForCode(parsed, EqConfig.PRESET_KEEP_CURRENT_ID)
                                expandedCode = parsed
                                searchQuery = ""
                                newCodeInput = ""
                                showAddCodeRow = false
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SpatialPalette.Violet,
                                contentColor = onAccentFg,
                            ),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("添加", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { if (it.length <= 24) searchQuery = it },
                    singleLine = true,
                    placeholder = { Text("筛选编码或流派（如 36 / Rock / 重金属 / 国风 / 蓝调）", fontSize = 11.5.sp, color = CarColors.TextMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = CarColors.TextPrimary,
                        unfocusedTextColor = CarColors.TextPrimary,
                        cursorColor = SpatialPalette.Violet,
                        focusedBorderColor = SpatialPalette.Violet,
                        unfocusedBorderColor = SpatialPalette.Hairline,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 330.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    filteredRows.forEach { spec ->
                        val currentPresetId = config.presetIdForGenreCode(spec.code)
                        val currentLabel = allPresetLabels[currentPresetId] ?: "保持手调曲线"
                        val isLive = activeGenreCode == spec.code
                        val isExpanded = expandedCode == spec.code
                        val isCustomOverridden = config.genrePresetMap.containsKey(spec.key)
                        val isUnknownExtra = EqGenreResolver.specForCode(spec.code) == null

                        // 为该编码智能排布预设候选：默认推荐 → 保持手调 → 自定义预设 → 常用 8 套 → 其余流派预设
                        val orderedChoices = remember(spec.code, spec.defaultPresetId, config.customPresets) {
                            val seen = LinkedHashSet<String>()
                            val list = ArrayList<Pair<String, String>>(EqConfig.BUILT_IN_PRESETS.size + config.customPresets.size + 2)
                            fun push(pid: String, label: String) {
                                if (seen.add(pid)) list += pid to label
                            }
                            if (spec.defaultPresetId != EqConfig.PRESET_KEEP_CURRENT_ID) {
                                EqConfig.BUILT_IN_PRESETS.firstOrNull { it.id == spec.defaultPresetId }?.let {
                                    push(it.id, "推荐·${it.name}")
                                }
                            }
                            push(EqConfig.PRESET_KEEP_CURRENT_ID, "保持手调曲线")
                            config.customPresets.forEach { push(it.id, "自定义·${it.name}") }
                            EqConfig.BUILT_IN_PRESETS.forEach { push(it.id, it.name) }
                            list
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    when {
                                        isLive -> SpatialPalette.Violet.copy(alpha = 0.11f)
                                        isExpanded -> SpatialPalette.SurfaceElevated
                                        else -> SpatialPalette.SurfacePanel
                                    },
                                )
                                .border(
                                    0.85.dp,
                                    when {
                                        isLive -> SpatialPalette.Violet.copy(alpha = 0.50f)
                                        isExpanded -> SpatialPalette.Hairline
                                        else -> SpatialPalette.Hairline.copy(alpha = 0.7f)
                                    },
                                    RoundedCornerShape(12.dp),
                                )
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tactileClickable(pressedScale = 0.985f, haptic = true) {
                                        expandedCode = if (isExpanded) null else spec.code
                                    },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = "#${spec.code}",
                                            color = if (isLive) SpatialPalette.Violet else CarColors.TextSecondary,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(
                                                    if (isLive) SpatialPalette.Violet.copy(alpha = 0.16f)
                                                    else SpatialPalette.SurfaceSegmentBg,
                                                )
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                        Text(
                                            text = spec.displayName,
                                            color = CarColors.TextPrimary,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (isLive) {
                                            Text(
                                                text = "当前播放",
                                                color = SpatialPalette.Violet,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(SpatialPalette.Violet.copy(alpha = 0.16f))
                                                    .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = spec.referenceNote,
                                        color = CarColors.TextMuted,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(
                                                if (isCustomOverridden) SpatialPalette.Emerald.copy(alpha = 0.16f)
                                                else SpatialPalette.SurfaceSegmentBg,
                                            )
                                            .border(
                                                0.75.dp,
                                                if (isCustomOverridden) SpatialPalette.Emerald.copy(alpha = 0.45f)
                                                else SpatialPalette.Hairline,
                                                RoundedCornerShape(8.dp),
                                            )
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = currentLabel,
                                            color = if (isCustomOverridden) SpatialPalette.Emerald else CarColors.TextPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                        )
                                    }
                                    if (isUnknownExtra && isCustomOverridden) {
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .tactileClickable(pressedScale = 0.9f, haptic = true) {
                                                    onRemoveCustomCode(spec.code)
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = "移除编码", tint = CarColors.TextMuted, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = isExpanded,
                                enter = expandVertically(CarMotion.enterTween(150)) + fadeIn(CarMotion.enterTween(120)),
                                exit = shrinkVertically(CarMotion.exitTween(110)) + fadeOut(CarMotion.exitTween(90)),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    orderedChoices.forEach { (pid, label) ->
                                        val selected = pid == currentPresetId
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(if (selected) SpatialPalette.ActiveSolidBg else SpatialPalette.SurfaceSegmentBg)
                                                .border(
                                                    0.75.dp,
                                                    if (selected) Color.Transparent else SpatialPalette.Hairline,
                                                    RoundedCornerShape(999.dp),
                                                )
                                                .tactileClickable(pressedScale = 0.95f, haptic = true) {
                                                    onSelectPresetForCode(spec.code, pid)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 5.dp),
                                        ) {
                                            Text(
                                                text = label,
                                                color = if (selected) SpatialPalette.ActiveSolidFg else CarColors.TextSecondary,
                                                fontSize = 11.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onClickCreateCustomPreset) {
                    Text("+ 新建预设", color = SpatialPalette.Emerald, fontWeight = FontWeight.SemiBold)
                }
                TextButton(
                    enabled = config.genrePresetMap.isNotEmpty(),
                    onClick = onResetDefaultMapping,
                ) {
                    Text(
                        text = "恢复默认",
                        color = if (config.genrePresetMap.isNotEmpty()) SpatialPalette.AmberText else CarColors.TextMuted.copy(alpha = 0.45f),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = SpatialPalette.Violet,
                    contentColor = onAccentFg,
                ),
                shape = RoundedCornerShape(11.dp),
            ) {
                Text("完成", fontWeight = FontWeight.Bold)
            }
        },
    )
}
