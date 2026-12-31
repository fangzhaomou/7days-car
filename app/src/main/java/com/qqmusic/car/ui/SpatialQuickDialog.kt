package com.qqmusic.car.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.player.PlaybackUiState
import com.qqmusic.car.spatial.EqConfig
import com.qqmusic.car.spatial.SongGenreInfo
import com.qqmusic.car.spatial.SafNativeEngine
import com.qqmusic.car.spatial.SpatialCapabilityReport
import com.qqmusic.car.spatial.SpatialConfig
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.SpatialProfile
import com.qqmusic.car.spatial.SpatialRouteRule
import com.qqmusic.car.spatial.SpatialRoutingMode
import com.qqmusic.car.spatial.SpatialSchemeMode
import com.qqmusic.car.spatial.SpatialSourceCategory
import com.qqmusic.car.spatial.TrackVolumeBalanceState
import kotlin.math.roundToInt

/**
 * 播放器原地全景声快捷调校底部叠层弹窗内容（挂载于 CarStackedBottomSheetLayer）：
 * - 固定直抵屏幕最顶部安全线，承接当前播放主题液态磨砂氛围底纹，彻底消除硬黑方盒感；
 * - 宽屏车机/平板采用左右双栏：左栏快速切换「智能分流 / 强制锁定」、引擎、4×2 全量 8 声道与声学风格；
 *   右栏直接展示「输出音量对齐（含一键对比原声响度）」与四维声场精调防抖胶囊滑块；
 * - 1/3 小屏与手机竖屏自动切换单栏流畅滚动；右上角保留「完整控制台 ›」直达座舱点测页。
 */
private enum class QuickSheetSection {
    ROUTING,
    TUNING,
    EQUALIZER,
}

@Composable
internal fun SpatialQuickSheetContent(
    config: SpatialConfig,
    eqConfig: EqConfig,
    isEqBypassAudition: Boolean,
    activeEqSampleRateHz: Int,
    activeSongGenre: SongGenreInfo?,
    activeVolumeBalance: TrackVolumeBalanceState = TrackVolumeBalanceState(),
    capability: SpatialCapabilityReport,
    playback: PlaybackUiState,
    pullScope: PullDismissScope,
    isCompact: Boolean,
    onUpdateConfig: ((SpatialConfig) -> SpatialConfig) -> Unit,
    onResetConfig: () -> Unit,
    onSetBypassAudition: (Boolean) -> Unit,
    onUpdateEqConfig: ((EqConfig) -> EqConfig) -> Unit,
    onFlushEqConfig: () -> Unit,
    onResetEqConfig: () -> Unit,
    onSetEqBypassAudition: (Boolean) -> Unit,
    onOpenFullConsole: () -> Unit,
    onNotifyToast: (String) -> Unit,
) {
    val latestBypassAudition by rememberUpdatedState(playback.isSpatialBypassAudition)
    val latestEqBypassAudition by rememberUpdatedState(isEqBypassAudition)
    DisposableEffect(Unit) {
        onDispose {
            if (latestBypassAudition) {
                onSetBypassAudition(false)
            }
            if (latestEqBypassAudition) {
                onSetEqBypassAudition(false)
            }
        }
    }

    val liveDecision = playback.spatialDecision ?: config.resolve(playback.activeSourceCategory, capability)
    val baseDecision = remember(config, playback.activeSourceCategory, capability) {
        config.resolve(playback.activeSourceCategory, capability)
    }
    val isForceMode = config.routingMode == SpatialRoutingMode.FORCE_LOCK
    var editingCategory by remember(playback.activeSourceCategory) {
        mutableStateOf(playback.activeSourceCategory)
    }
    var focusedQuickSlider by remember { mutableStateOf(-1) }
    // 统一单页签状态，宽窄屏切换绝不丢失当前 EQ 页签，并同步清理离开页签的原声对比态（解决 P2-12）
    var activeSection by remember { mutableStateOf(QuickSheetSection.ROUTING) }

    LaunchedEffect(activeSection) {
        if (activeSection != QuickSheetSection.EQUALIZER && isEqBypassAudition) {
            onSetEqBypassAudition(false)
        }
        if (activeSection == QuickSheetSection.EQUALIZER && playback.isSpatialBypassAudition) {
            onSetBypassAudition(false)
        }
    }

    // 进场 250ms 滑入期间先只展示轻盈顶栏与静态骨架（0 卡顿），滑入到位后再按帧错峰 3 批陆续挂载全部重型控件
    var mountStage by remember { mutableIntStateOf(if (pullScope.isEnterSettled) 1 else 0) }
    LaunchedEffect(pullScope.isEnterSettled) {
        if (!pullScope.isEnterSettled) return@LaunchedEffect
        if (mountStage < 1) mountStage = 1
        withFrameNanos { }
        withFrameNanos { }
        if (mountStage < 2) mountStage = 2
        withFrameNanos { }
        withFrameNanos { }
        if (mountStage < 3) mountStage = 3
    }

    val editingRule = if (isForceMode) config.forceRule else config.ruleFor(editingCategory)
    val showNativeOpt = isForceMode || editingCategory.isNativeMultichannel
    val activeAccent = audioRouteAccentColor(liveDecision, playback.isSpatialBypassAudition)

    val onRuleChange: ((SpatialRouteRule) -> SpatialRouteRule) -> Unit = { transform ->
        onUpdateConfig { cfg ->
            if (isForceMode) cfg.copy(forceRule = transform(cfg.forceRule))
            else cfg.updateRuleFor(editingCategory, transform)
        }
    }

    val modes = remember(showNativeOpt) {
        buildList {
            add(SpatialSchemeMode.SAF_NATIVE)
            add(SpatialSchemeMode.STFT_KOTLIN)
            if (showNativeOpt) add(SpatialSchemeMode.NATIVE_PASSTHROUGH)
            add(SpatialSchemeMode.BYPASS)
        }
    }
    val allLayouts = remember {
        listOf(
            SpatialLayout.AUTO,
            SpatialLayout.STEREO_SPATIAL,
            SpatialLayout.SURROUND_5_1,
            SpatialLayout.SURROUND_5_1_2,
            SpatialLayout.SURROUND_5_1_4,
            SpatialLayout.SURROUND_7_1,
            SpatialLayout.SURROUND_7_1_2,
            SpatialLayout.SURROUND_7_1_4,
        )
    }
    val orderedProfiles = remember {
        listOf(SpatialProfile.STUDIO, SpatialProfile.CINEMA, SpatialProfile.DRIVER)
    }
    val exceedsHardwareCap = editingRule.mode != SpatialSchemeMode.BYPASS &&
        editingRule.layout.isDiscreteMultichannel &&
        editingRule.layout !in capability.supportedLayouts

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wide = maxWidth >= 760.dp
        val isTight = isCompact || maxWidth < 480.dp
        val hPad = if (isTight) 18.dp else 36.dp

        Column(modifier = Modifier.fillMaxSize()) {
            PullDismissGrabber(scope = pullScope)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(
                        start = hPad,
                        end = hPad,
                        top = if (isTight) 6.dp else 10.dp,
                        bottom = if (isTight) 16.dp else 24.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(if (isTight) 12.dp else 16.dp),
            ) {
                // 顶栏（1:1 对齐 dialog_sheet_spatial_wide，挂 pullHandleModifier 支持下滑关闭）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(pullScope.pullHandleModifier),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isTight) 38.dp else 44.dp)
                            .clip(CircleShape)
                            .background(activeAccent.copy(alpha = 0.16f))
                            .border(1.dp, activeAccent.copy(alpha = 0.50f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SurroundSound,
                            contentDescription = null,
                            tint = activeAccent,
                            modifier = Modifier.size(if (isTight) 20.dp else 24.dp),
                        )
                    }

                    val spSpec = currentAppThemeSpec
                    val spInkPrimary = if (spSpec.isLight) CarColors.TextPrimary else Color.White
                    val spInkMuted = if (spSpec.isLight) CarColors.TextMuted else Color.White.copy(alpha = 0.58f)
                    val spBtnBg = if (spSpec.isLight) spSpec.glassFill else Color.White.copy(alpha = 0.10f)
                    val spBtnBorder = if (spSpec.isLight) spSpec.borderSubtle else Color.White.copy(alpha = 0.18f)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "全景声快捷调校",
                                color = spInkPrimary,
                                fontSize = if (isTight) 18.sp else 21.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.4).sp,
                                maxLines = 1,
                            )
                            if (!isTight) {
                                NowPlayingAudioRoutePill(
                                    decision = liveDecision,
                                    isBypassAudition = playback.isSpatialBypassAudition,
                                    style = RoutePillStyle.DIALOG_ACCENT,
                                    onClick = {},
                                )
                            }
                        }
                        Text(
                            text = buildString {
                                append(capability.effectiveVehicle.title)
                                append(" · 实测上限 ")
                                append(capability.maxDiscreteLayout.shortLabel)
                                if (playback.audioFormatSummary.isNotBlank()) {
                                    append(" · ")
                                    append(playback.audioFormatSummary)
                                }
                            },
                            color = spInkMuted,
                            fontSize = if (isTight) 11.5.sp else 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (wide) {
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
                                    label = "全景声",
                                    icon = Icons.Rounded.SurroundSound,
                                    selected = activeSection != QuickSheetSection.EQUALIZER,
                                    accent = activeAccent,
                                    onClick = {
                                        if (activeSection == QuickSheetSection.EQUALIZER) {
                                            activeSection = QuickSheetSection.ROUTING
                                        }
                                    },
                                )
                                ModeSegmentButton(
                                    label = if (eqConfig.enabled || eqConfig.loudnessEnabled || eqConfig.volumeBalanceEnabled) "均衡器 ●" else "均衡器",
                                    icon = Icons.Rounded.Equalizer,
                                    selected = activeSection == QuickSheetSection.EQUALIZER,
                                    accent = SpatialPalette.Emerald,
                                    onClick = { activeSection = QuickSheetSection.EQUALIZER },
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = spBtnBg,
                        border = BorderStroke(0.75.dp, spBtnBorder),
                        modifier = Modifier
                            .height(if (isTight) 36.dp else 40.dp)
                            .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onOpenFullConsole),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = if (isTight) 11.dp else 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = if (isTight) "控制台" else "完整控制台",
                                color = spInkPrimary,
                                fontSize = if (isTight) 11.5.sp else 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = spInkMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(if (isTight) 36.dp else 40.dp)
                            .clip(CircleShape)
                            .background(spBtnBg)
                            .border(0.75.dp, spBtnBorder, CircleShape)
                            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = pullScope.dismissAnimated),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = spInkPrimary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                // 顶栏下方极细发丝横线
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.75.dp)
                        .background(currentAppThemeSpec.dividerFaint),
                )

                // 路由速调区块（去除厚重盒中盒，直接通透铺在实底压屏窗上）
                val routingSection: @Composable (Modifier) -> Unit = { secMod ->
                    Column(
                        modifier = secMod,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                            // 模式切换（智能分流 / 强制锁定）
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isForceMode) "全局强制方案" else "调配「${editingCategory.label}」",
                                        color = CarColors.TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = if (isForceMode) "无视音源类型统一执行" else "默认选中当前曲目所属分流桶",
                                        color = CarColors.TextMuted,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = SpatialPalette.SurfaceSegmentBg,
                                    border = BorderStroke(0.75.dp, SpatialPalette.Hairline),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(2.5.dp),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        ModeSegmentButton(
                                            label = "分流",
                                            icon = Icons.AutoMirrored.Rounded.AltRoute,
                                            selected = !isForceMode,
                                            accent = SpatialPalette.Emerald,
                                            onClick = { onUpdateConfig { it.copy(routingMode = SpatialRoutingMode.SMART_SPLIT) } },
                                        )
                                        ModeSegmentButton(
                                            label = "强制",
                                            icon = Icons.Rounded.Lock,
                                            selected = isForceMode,
                                            accent = SpatialPalette.Amber,
                                            onClick = { onUpdateConfig { it.copy(routingMode = SpatialRoutingMode.FORCE_LOCK) } },
                                        )
                                    }
                                }
                            }

                            // 智能分流模式下，紧凑网格展示全部 7 大音源类型（当前播放命中带绿点，点击即刻切换调配 + 支持一键同步全部）
                            if (!isForceMode) {
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "音源类型（全部 7 类 · 绿点当前命中）",
                                            color = CarColors.TextMuted,
                                            fontSize = 10.5.sp,
                                        )
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(CarColors.GlassFill)
                                                .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(7.dp))
                                                .tactileClickable(pressedScale = 0.95f, haptic = true) {
                                                    onUpdateConfig { it.applyRuleToAllCategories(editingRule) }
                                                    onNotifyToast("已将当前方案同步至全部 7 类音源")
                                                }
                                                .padding(horizontal = 8.dp, vertical = 3.5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.5.dp),
                                        ) {
                                            Icon(Icons.Rounded.Sync, contentDescription = null, tint = CarColors.TextPrimary, modifier = Modifier.size(11.dp))
                                            Text("同步全部", color = CarColors.TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                    CompactSourceCategoryGrid(
                                        config = config,
                                        capability = capability,
                                        activeCategory = playback.activeSourceCategory,
                                        editingCategory = editingCategory,
                                        onSelect = { editingCategory = it },
                                        columns = 4,
                                    )
                                }
                            }

                            // 引擎选择
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                ConfiguratorGroupLabel(
                                    title = "处理引擎",
                                    trailing = if (SafNativeEngine.isAvailable) "SAF NDK 就绪" else "STFT 软算",
                                )
                                val engineRows = if (isTight && modes.size == 4) modes.chunked(2) else listOf(modes)
                                engineRows.forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        rowItems.forEach { mode ->
                                            val isSel = editingRule.mode == mode
                                            val enabled = mode != SpatialSchemeMode.SAF_NATIVE || SafNativeEngine.isAvailable
                                            val (title, sub) = when (mode) {
                                                SpatialSchemeMode.SAF_NATIVE -> "开源 SAF" to "Aalto C11"
                                                SpatialSchemeMode.STFT_KOTLIN -> "Kotlin STFT" to "512pt 软算"
                                                SpatialSchemeMode.NATIVE_PASSTHROUGH -> "原生直通" to "多声道透传"
                                                SpatialSchemeMode.BYPASS -> "关闭 DSP" to "原声直出"
                                            }
                                            SelectableOptionTile(
                                                title = title,
                                                subtitle = sub,
                                                selected = isSel,
                                                enabled = enabled,
                                                verifiedDot = false,
                                                accent = if (isForceMode) SpatialPalette.Amber else SpatialPalette.Emerald,
                                                modifier = Modifier.weight(1f),
                                                onClick = { onRuleChange { it.copy(mode = mode) } },
                                            )
                                        }
                                    }
                                }
                            }

                            // 声道布局（全量 4×2 网格含 5.1.2；Stage 2 错峰挂载，消除首帧测量拥堵）
                            if (mountStage >= 2 && editingRule.mode != SpatialSchemeMode.BYPASS) {
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    ConfiguratorGroupLabel(
                                        title = "输出声道布局",
                                        trailing = "绿点 = 本机总线已验证",
                                    )
                                    allLayouts.chunked(4).forEach { rowLayouts ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            rowLayouts.forEach { layout ->
                                                val isSel = editingRule.layout == layout
                                                val verified = layout != SpatialLayout.AUTO && layout in capability.supportedLayouts
                                                val (title, sub) = when (layout) {
                                                    SpatialLayout.AUTO -> "自动" to capability.maxDiscreteLayout.shortLabel
                                                    SpatialLayout.STEREO_SPATIAL -> "2.0" to "立体声"
                                                    SpatialLayout.SURROUND_5_1 -> "5.1" to "6ch 地面"
                                                    SpatialLayout.SURROUND_5_1_2 -> "5.1.2" to "8ch·2顶"
                                                    SpatialLayout.SURROUND_5_1_4 -> "5.1.4" to "10ch·4顶"
                                                    SpatialLayout.SURROUND_7_1 -> "7.1" to "8ch 环绕"
                                                    SpatialLayout.SURROUND_7_1_2 -> "7.1.2" to "10ch·2顶"
                                                    SpatialLayout.SURROUND_7_1_4 -> "7.1.4" to "12ch·4顶"
                                                    SpatialLayout.OFF -> "关闭" to "直通"
                                                }
                                                SelectableOptionTile(
                                                    title = title,
                                                    subtitle = sub,
                                                    selected = isSel,
                                                    enabled = true,
                                                    verifiedDot = verified,
                                                    accent = if (isForceMode) SpatialPalette.Amber else SpatialPalette.Emerald,
                                                    modifier = Modifier.weight(1f),
                                                    onClick = { onRuleChange { it.copy(layout = layout) } },
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 声学风格（随 Stage 2 挂载）
                            if (mountStage >= 2 && editingRule.mode.isSpatialEngine) {
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    ConfiguratorGroupLabel(
                                        title = "座舱声学风格",
                                        trailing = "实时热切换",
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        orderedProfiles.forEach { prof ->
                                            val isSel = editingRule.profile == prof
                                            val sub = when (prof) {
                                                SpatialProfile.STUDIO -> "忠实母带"
                                                SpatialProfile.CINEMA -> "穹顶环绕"
                                                SpatialProfile.DRIVER -> "主驾对齐"
                                            }
                                            SelectableOptionTile(
                                                title = prof.label,
                                                subtitle = sub,
                                                selected = isSel,
                                                enabled = true,
                                                verifiedDot = false,
                                                accent = if (prof == SpatialProfile.DRIVER) SpatialPalette.Amber else SpatialPalette.Emerald,
                                                modifier = Modifier.weight(1f),
                                                onClick = { onRuleChange { it.copy(profile = prof) } },
                                            )
                                        }
                                    }
                                }
                            }

                            if (exceedsHardwareCap) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(SpatialPalette.Amber.copy(alpha = 0.12f))
                                        .border(0.75.dp, SpatialPalette.Amber.copy(alpha = 0.34f), RoundedCornerShape(9.dp))
                                        .padding(horizontal = 9.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = SpatialPalette.Amber, modifier = Modifier.size(14.dp))
                                    Text(
                                        text = "本机总线最高 ${capability.maxDiscreteLayout.shortLabel}，建议优先选用带绿点布局",
                                        color = SpatialPalette.AmberSoftText,
                                        fontSize = 10.5.sp,
                                    )
                                }
                            }
                        }
                    }

                    // 音量对齐 + 四维声场精调区块（去除厚重盒中盒，宽屏直接展露四维滑块与设计图一致）
                    val tuningSection: @Composable (Modifier) -> Unit = { secMod ->
                        Column(
                            modifier = secMod,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            OutputGainAlignmentCard(
                                config = config,
                                baseDecision = baseDecision,
                                isBaseEngineActive = baseDecision.effectiveMode.isSpatialEngine,
                                isBypassAudition = playback.isSpatialBypassAudition,
                                onUpdateConfig = onUpdateConfig,
                                onSetBypassAudition = onSetBypassAudition,
                                onNotifyToast = onNotifyToast,
                            )

                            if (mountStage >= 3) {
                                // 四维声场精调标题 + 复位默认（Stage 3 错峰挂载 4 条高交互滑块，滑入零掉帧）
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = activeAccent, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = "四维声场精调",
                                            color = CarColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                        )
                                    }

                                    OutlinedButton(
                                        onClick = onResetConfig,
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(0.75.dp, currentAppThemeSpec.borderSubtle),
                                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 4.dp),
                                        modifier = Modifier.height(30.dp),
                                    ) {
                                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = CarColors.TextSecondary, modifier = Modifier.size(13.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("复位默认", color = CarColors.TextPrimary, fontSize = 11.sp)
                                    }
                                }

                                TuningSliderCard(
                                    title = "人声聚焦",
                                    subtitle = "中置 FC 与直达人声结像清晰度",
                                    icon = Icons.Rounded.RecordVoiceOver,
                                    accent = SpatialPalette.Emerald,
                                    valueText = "${config.vocalPercent}%",
                                    value = config.vocalPercent.toFloat(),
                                    defaultValue = 100f,
                                    range = 50f..150f,
                                    minLabel = "50%",
                                    midLabel = "100%",
                                    maxLabel = "150%",
                                    onChange = { v ->
                                        val stepped = ((v / 5f).roundToInt() * 5).coerceIn(50, 150)
                                        onUpdateConfig { it.copy(vocalPercent = stepped) }
                                    },
                                    onResetOne = { onUpdateConfig { it.copy(vocalPercent = 100) } },
                                    focused = focusedQuickSlider == 0,
                                    onFocus = { focusedQuickSlider = 0 },
                                )
                                TuningSliderCard(
                                    title = "声场宽度",
                                    subtitle = "侧/后环绕包裹感与立体声展宽",
                                    icon = Icons.Rounded.Hearing,
                                    accent = SpatialPalette.Violet,
                                    valueText = "${config.surroundPercent}%",
                                    value = config.surroundPercent.toFloat(),
                                    defaultValue = 100f,
                                    range = 50f..150f,
                                    minLabel = "50%",
                                    midLabel = "100%",
                                    maxLabel = "150%",
                                    onChange = { v ->
                                        val stepped = ((v / 5f).roundToInt() * 5).coerceIn(50, 150)
                                        onUpdateConfig { it.copy(surroundPercent = stepped) }
                                    },
                                    onResetOne = { onUpdateConfig { it.copy(surroundPercent = 100) } },
                                    focused = focusedQuickSlider == 1,
                                    onFocus = { focusedQuickSlider = 1 },
                                )
                                TuningSliderCard(
                                    title = "天空空气感",
                                    subtitle = "车顶天空声道与高频空间光晕",
                                    icon = Icons.Rounded.AutoAwesome,
                                    accent = SpatialPalette.Sky,
                                    valueText = "${config.skyPercent}%",
                                    value = config.skyPercent.toFloat(),
                                    defaultValue = 100f,
                                    range = 50f..150f,
                                    minLabel = "50%",
                                    midLabel = "100%",
                                    maxLabel = "150%",
                                    onChange = { v ->
                                        val stepped = ((v / 5f).roundToInt() * 5).coerceIn(50, 150)
                                        onUpdateConfig { it.copy(skyPercent = stepped) }
                                    },
                                    onResetOne = { onUpdateConfig { it.copy(skyPercent = 100) } },
                                    focused = focusedQuickSlider == 2,
                                    onFocus = { focusedQuickSlider = 2 },
                                )
                                TuningSliderCard(
                                    title = "低音下潜",
                                    subtitle = "95 Hz LR4 独立 LFE 低音炮增益",
                                    icon = Icons.Rounded.Equalizer,
                                    accent = SpatialPalette.Amber,
                                    valueText = "%+.1f dB".format(config.lfeBoostDb),
                                    value = config.lfeBoostDb,
                                    defaultValue = 0f,
                                    range = -6f..6f,
                                    minLabel = "-6 dB",
                                    midLabel = "0.0 dB",
                                    maxLabel = "+6 dB",
                                    onChange = { v ->
                                        val stepped = (v * 2f).roundToInt() / 2f
                                        onUpdateConfig { it.copy(lfeBoostDb = stepped.coerceIn(-6f, 6f)) }
                                    },
                                    onResetOne = { onUpdateConfig { it.copy(lfeBoostDb = 0f) } },
                                    focused = focusedQuickSlider == 3,
                                    onFocus = { focusedQuickSlider = 3 },
                                )
                            } else if (mountStage >= 2) {
                                SpatialQuickSliderSkeletonPlaceholder()
                            }
                        }
                    }

                    // 主内容区：进场滑入期间先展示极轻骨架（<0.5ms），到位后按帧错峰 3 批柔顺渐显挂载
                    if (mountStage == 0) {
                        SpatialQuickLoadingSkeleton(
                            wide = wide,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                    } else if (wide) {
                        if (activeSection == QuickSheetSection.EQUALIZER) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) {
                                EqualizerConsoleView(
                                    config = eqConfig,
                                    isBypassAudition = isEqBypassAudition,
                                    activeSampleRateHz = activeEqSampleRateHz,
                                    activeSongGenre = activeSongGenre,
                                    activeVolumeBalance = activeVolumeBalance,
                                    currentSongTitle = playback.currentSong?.title.orEmpty(),
                                    compactMode = false,
                                    inQuickSheet = true,
                                    onUpdateConfig = onUpdateEqConfig,
                                    onFlushConfig = onFlushEqConfig,
                                    onResetConfig = onResetEqConfig,
                                    onSetBypassAudition = onSetEqBypassAudition,
                                    onNotifyToast = onNotifyToast,
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(0.53f)
                                        .fillMaxHeight()
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    routingSection(Modifier.fillMaxWidth())
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(vertical = 4.dp)
                                        .width(0.75.dp)
                                        .background(SpatialPalette.Hairline),
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(0.47f)
                                        .fillMaxHeight()
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    AnimatedVisibility(
                                        visible = mountStage >= 2,
                                        enter = fadeIn(CarMotion.enterTween(160)),
                                        exit = fadeOut(CarMotion.exitTween(80)),
                                    ) {
                                        tuningSection(Modifier.fillMaxWidth())
                                    }
                                    if (mountStage < 2) {
                                        SpatialQuickSliderSkeletonPlaceholder()
                                    }
                                }
                            }
                        }
                    } else {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(11.dp),
                            color = SpatialPalette.SurfaceSegmentBg,
                            border = BorderStroke(0.75.dp, SpatialPalette.Hairline),
                        ) {
                            Row(
                                modifier = Modifier.padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                ModeSegmentButton(
                                    label = "路由与声道",
                                    icon = Icons.AutoMirrored.Rounded.AltRoute,
                                    selected = activeSection == QuickSheetSection.ROUTING,
                                    accent = activeAccent,
                                    modifier = Modifier.weight(1f),
                                    onClick = { activeSection = QuickSheetSection.ROUTING },
                                )
                                ModeSegmentButton(
                                    label = "音量与声场",
                                    icon = Icons.Rounded.Tune,
                                    selected = activeSection == QuickSheetSection.TUNING,
                                    accent = SpatialPalette.Sky,
                                    modifier = Modifier.weight(1f),
                                    onClick = { activeSection = QuickSheetSection.TUNING },
                                )
                                ModeSegmentButton(
                                    label = if (eqConfig.enabled || eqConfig.loudnessEnabled || eqConfig.volumeBalanceEnabled) "均衡器 ●" else "均衡器",
                                    icon = Icons.Rounded.Equalizer,
                                    selected = activeSection == QuickSheetSection.EQUALIZER,
                                    accent = SpatialPalette.Emerald,
                                    modifier = Modifier.weight(1f),
                                    onClick = { activeSection = QuickSheetSection.EQUALIZER },
                                )
                            }
                        }

                        if (activeSection == QuickSheetSection.EQUALIZER) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) {
                                EqualizerConsoleView(
                                    config = eqConfig,
                                    isBypassAudition = isEqBypassAudition,
                                    activeSampleRateHz = activeEqSampleRateHz,
                                    activeSongGenre = activeSongGenre,
                                    activeVolumeBalance = activeVolumeBalance,
                                    currentSongTitle = playback.currentSong?.title.orEmpty(),
                                    compactMode = true,
                                    inQuickSheet = true,
                                    onUpdateConfig = onUpdateEqConfig,
                                    onFlushConfig = onFlushEqConfig,
                                    onResetConfig = onResetEqConfig,
                                    onSetBypassAudition = onSetEqBypassAudition,
                                    onNotifyToast = onNotifyToast,
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (activeSection == QuickSheetSection.ROUTING) {
                                    routingSection(Modifier.fillMaxWidth())
                                } else {
                                    tuningSection(Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                }
            }
        }
    }

@Composable
private fun SpatialQuickLoadingSkeleton(
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    val blockColor = Color.White.copy(alpha = 0.055f)
    if (wide) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(
                modifier = Modifier.weight(0.53f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(modifier = Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(14.dp)).background(blockColor))
                Box(modifier = Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(14.dp)).background(blockColor))
                Box(modifier = Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(14.dp)).background(blockColor))
            }
            Box(modifier = Modifier.fillMaxHeight().width(0.75.dp).background(Color.White.copy(alpha = 0.08f)))
            Column(
                modifier = Modifier.weight(0.47f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(modifier = Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(14.dp)).background(blockColor))
                SpatialQuickSliderSkeletonPlaceholder()
            }
        }
    } else {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(11.dp)).background(blockColor))
            Box(modifier = Modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(14.dp)).background(blockColor))
            Box(modifier = Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(14.dp)).background(blockColor))
            Box(modifier = Modifier.fillMaxWidth().height(118.dp).clip(RoundedCornerShape(14.dp)).background(blockColor))
        }
    }
}

@Composable
private fun SpatialQuickSliderSkeletonPlaceholder() {
    val blockColor = Color.White.copy(alpha = 0.05f)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(4) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(blockColor),
            )
        }
    }
}
