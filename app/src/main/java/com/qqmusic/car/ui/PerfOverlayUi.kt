package com.qqmusic.car.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.perf.AppPerfSnapshot
import com.qqmusic.car.ui.components.CarSwitchRow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

private val perfGpuPurple: Color
    get() = if (CarColors.isLightPalette) Color(0xFF7C3AED) else Color(0xFFC084FC)

/**
 * 全局应用内可自由拖拽、可折叠迷你胶囊的实时性能监控悬浮窗：
 * - 独立订阅 perfFlow，每秒刷新严格隔离在悬浮窗内部，绝不触发主界面/首页/全屏舞台重组；
 * - 零系统悬浮窗权限要求，在领克 Flyme Auto 车机与 Android 平板上点开即现、跨全页常驻置顶；
 * - 展开形态采用 412dp 宽幅 2×2 独立大格（CPU / GPU 渲染与显存 / FPS 帧耗 / PSS 内存）+ 三轨实时走势图，
 *   彻底杜绝窄卡裁切 GPU 信息的问题。
 */
@Composable
internal fun CarPerfFloatingOverlay(
    perfFlow: StateFlow<AppPerfSnapshot>,
    isMini: Boolean,
    audioEngineSummary: String,
    resetPositionNonce: Int,
    onToggleMini: () -> Unit,
    onResetPeaks: () -> Unit,
    onClose: () -> Unit,
    defaultLeftAnchorPx: Float = -1f,
    defaultMaxWidthPx: Float = -1f,
) {
    // 绝不在全屏 BoxWithConstraints 顶层订阅 1Hz perfFlow！下沉至叶子胶囊，消除每秒全屏 Subcomposition
    val density = LocalDensity.current
    val applyEdgeInsets = LocalEdgeToEdgeSheetInsets.current
    val systemTopInsetPx = if (applyEdgeInsets) {
        WindowInsets.statusBars.union(WindowInsets.displayCutout).getTop(density).toFloat()
    } else {
        0f
    }
    val systemBottomInsetPx = if (applyEdgeInsets) {
        WindowInsets.navigationBars.getBottom(density).toFloat()
    } else {
        0f
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
    ) {
        val containerW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val marginPx = with(density) { 10.dp.toPx() }
        // 避让系统顶部状态栏/挖孔（若车机 ROM 未上报 statusBar inset，则按 48dp 保底留空），默认停靠在状态栏下方一点的位置
        val minTopPx = if (applyEdgeInsets) {
            if (systemTopInsetPx > 1f) {
                systemTopInsetPx + with(density) { 10.dp.toPx() }
            } else {
                with(density) { 48.dp.toPx() }
            }
        } else {
            marginPx
        }
        val defaultTopPx = if (applyEdgeInsets) {
            if (systemTopInsetPx > 1f) {
                systemTopInsetPx + with(density) { 22.dp.toPx() }
            } else {
                with(density) { 58.dp.toPx() }
            }
        } else {
            with(density) { 16.dp.toPx() }
        }
        val bottomGuardPx = systemBottomInsetPx + marginPx
        val maxAnchorWidthDp = if (defaultMaxWidthPx > 0f) {
            with(density) { defaultMaxWidthPx.toDp() }
        } else {
            maxWidth - 20.dp
        }
        val isCompactHost = maxWidth < 560.dp || maxAnchorWidthDp < 370.dp
        val expandedWidthDp = minOf(maxWidth - 20.dp, maxAnchorWidthDp)
            .coerceAtMost(420.dp)
            .coerceAtLeast(240.dp)
        val miniWidthDp = minOf(
            if (isCompactHost) 252.dp else 364.dp,
            maxAnchorWidthDp.coerceAtLeast(220.dp),
        )

        var cardSize by remember { mutableStateOf(IntSize.Zero) }
        var initialized by remember { mutableStateOf(false) }
        var hasUserDragged by remember { mutableStateOf(false) }
        var posX by remember { mutableFloatStateOf(0f) }
        var posY by remember { mutableFloatStateOf(defaultTopPx) }

        fun clampPosition(x: Float, y: Float, size: IntSize): Pair<Float, Float> {
            val w = size.width.toFloat().coerceAtLeast(1f)
            val h = size.height.toFloat().coerceAtLeast(1f)
            val maxX = (containerW - w - marginPx).coerceAtLeast(marginPx)
            val maxY = (containerH - h - bottomGuardPx).coerceAtLeast(minTopPx)
            return x.coerceIn(marginPx, maxX) to y.coerceIn(minTopPx, maxY)
        }

        // 首次拿到卡片尺寸或用户点击「重置位置」时默认停靠安全位；左右换位时若用户未手动拖离则自动跟随音乐区
        LaunchedEffect(resetPositionNonce) {
            if (resetPositionNonce > 0) {
                hasUserDragged = false
                initialized = false
            }
        }
        LaunchedEffect(cardSize, containerW, containerH, initialized, hasUserDragged, defaultTopPx, minTopPx, bottomGuardPx, defaultLeftAnchorPx) {
            if (cardSize.width > 0 && cardSize.height > 0) {
                if (!initialized || !hasUserDragged) {
                    val initX = if (defaultLeftAnchorPx > 0f) defaultLeftAnchorPx else marginPx
                    val (cx, cy) = clampPosition(initX, defaultTopPx, cardSize)
                    posX = cx
                    posY = cy
                    initialized = true
                } else {
                    val (cx, cy) = clampPosition(posX, posY, cardSize)
                    posX = cx
                    posY = cy
                }
            }
        }

        Box(
            modifier = Modifier
                // 纯 GPU translationX/Y 平移：彻底替换 .offset 避免任何位置调整触发布局重排与整屏脏区失效
                .graphicsLayer {
                    translationX = posX
                    translationY = posY
                }
                .onSizeChanged { newSize ->
                    if (newSize != cardSize) {
                        val prevRight = posX + cardSize.width
                        val anchorRight = initialized && cardSize.width > 0 && (containerW - prevRight) < marginPx * 3.5f
                        cardSize = newSize
                        if (anchorRight) {
                            // 靠右停靠时展开/折叠保持右缘贴齐，避免向右溢出跳动
                            val alignedX = containerW - newSize.width - marginPx
                            val (cx, cy) = clampPosition(alignedX, posY, newSize)
                            posX = cx
                            posY = cy
                        } else if (initialized) {
                            val (cx, cy) = clampPosition(posX, posY, newSize)
                            posX = cx
                            posY = cy
                        }
                    }
                }
                .pointerInput(containerW, containerH, minTopPx, bottomGuardPx) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        hasUserDragged = true
                        val (nx, ny) = clampPosition(posX + dragAmount.x, posY + dragAmount.y, cardSize)
                        posX = nx
                        posY = ny
                    }
                },
        ) {
            AnimatedContent(
                targetState = isMini,
                transitionSpec = {
                    (fadeIn(CarMotion.enterTween(160)) +
                        scaleIn(initialScale = 0.94f, animationSpec = CarMotion.enterTween(160))) togetherWith
                        fadeOut(CarMotion.exitTween(110))
                },
                label = "perfOverlayMode",
            ) { mini ->
                if (mini) {
                    PerfMiniPillHost(
                        perfFlow = perfFlow,
                        compact = isCompactHost,
                        pillWidth = miniWidthDp,
                        onExpand = onToggleMini,
                        onClose = onClose,
                    )
                } else {
                    PerfExpandedCardHost(
                        perfFlow = perfFlow,
                        cardWidth = expandedWidthDp,
                        audioEngineSummary = audioEngineSummary,
                        onCollapse = onToggleMini,
                        onResetPeaks = onResetPeaks,
                        onClose = onClose,
                    )
                }
            }
        }
    }
}

@Composable
private fun PerfMiniPillHost(
    perfFlow: StateFlow<AppPerfSnapshot>,
    compact: Boolean,
    pillWidth: Dp,
    onExpand: () -> Unit,
    onClose: () -> Unit,
) {
    val perf by perfFlow.collectAsState()
    PerfMiniPill(
        perf = perf,
        compact = compact,
        pillWidth = pillWidth,
        onExpand = onExpand,
        onClose = onClose,
    )
}

@Composable
private fun PerfExpandedCardHost(
    perfFlow: StateFlow<AppPerfSnapshot>,
    cardWidth: Dp,
    audioEngineSummary: String,
    onCollapse: () -> Unit,
    onResetPeaks: () -> Unit,
    onClose: () -> Unit,
) {
    val perf by perfFlow.collectAsState()
    PerfExpandedCard(
        perf = perf,
        cardWidth = cardWidth,
        audioEngineSummary = audioEngineSummary,
        onCollapse = onCollapse,
        onResetPeaks = onResetPeaks,
        onClose = onClose,
    )
}

@Composable
private fun PerfMiniPill(
    perf: AppPerfSnapshot,
    compact: Boolean = false,
    pillWidth: Dp = if (compact) 252.dp else 364.dp,
    onExpand: () -> Unit,
    onClose: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val cpuColor = perfCpuTone(perf.cpuTotalPct)
    val gpuColor = perfGpuTone(perf)
    val frameColor = perfFrameTone(perf)
    val shape = RoundedCornerShape(999.dp)
    val textSize = if (compact) 11.sp else 12.5.sp
    val pillBg = when {
        !spec.isLight -> Color(0xFF0E1118)
        spec.isFrosted -> Color(0xF5FFFFFF)
        else -> Color(0xFAFFFFFF)
    }
    val pillBorder = if (spec.isLight) Color(0x1C0F172A) else Color.White.copy(alpha = 0.22f)
    val btnBg = if (spec.isLight) Color(0x0E0F172A) else Color.White.copy(alpha = 0.10f)

    val gpuPrefix = if (perf.isTrueGpuDuration) "GPU" else "提交"
    val gpuBadge = when {
        !perf.isIdleFrame -> "$gpuPrefix ${"%.1f".format(perf.avgGpuMs)}ms"
        perf.graphicsMemMb >= 1f -> "显存 ${perf.graphicsMemMb.roundToInt()}M"
        perf.lastActiveGpuMs > 0f -> "$gpuPrefix ${"%.1f".format(perf.lastActiveGpuMs)}ms"
        else -> "$gpuPrefix 0ms"
    }

    Surface(
        // 固定胶囊宽度：数值每秒跳动绝不触发宽度抖动、onSizeChanged 或整屏重绘（消除稳态 26ms 慢帧）
        modifier = Modifier.width(pillWidth),
        shape = shape,
        color = pillBg,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, pillBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (compact) 9.dp else 12.dp,
                    end = if (compact) 5.dp else 7.dp,
                    top = if (compact) 5.dp else 7.dp,
                    bottom = if (compact) 5.dp else 7.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // 仅将左侧高频跳动的统计数值从无障碍语义树隔离，保留右侧「展开看板」「关闭看板」完整交互语义
            Row(
                modifier = Modifier
                    .weight(1f)
                    .tactileClickable(pressedScale = 0.97f, haptic = true, onClick = onExpand)
                    .clearAndSetSemantics {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(if (compact) 7.dp else 8.dp)
                        .clip(CircleShape)
                        .background(cpuColor),
                )
                Text(
                    text = "CPU ${"%.1f".format(perf.cpuTotalPct)}%",
                    style = CarType.TabularSmall.copy(
                        color = cpuColor,
                        fontSize = textSize,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Text("·", color = CarColors.TextMuted, fontSize = if (compact) 10.sp else 11.5.sp)
                Text(
                    text = gpuBadge,
                    style = CarType.TabularSmall.copy(
                        color = gpuColor,
                        fontSize = textSize,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    maxLines = 1,
                )
                if (!compact) {
                    Text("·", color = CarColors.TextMuted, fontSize = 11.5.sp)
                    Text(
                        text = if (perf.isIdleFrame) "静止" else "${perf.activeFps}fps",
                        style = CarType.TabularSmall.copy(
                            color = frameColor,
                            fontSize = textSize,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                    )
                }
                Text("·", color = CarColors.TextMuted, fontSize = if (compact) 10.sp else 11.5.sp)
                Text(
                    text = "${perf.totalPssMb.roundToInt()}M",
                    style = CarType.TabularSmall.copy(
                        color = CarColors.TextPrimary,
                        fontSize = textSize,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(btnBg)
                        .tactileClickable(pressedScale = 0.88f, onClick = onExpand),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.OpenInFull, contentDescription = "展开看板", tint = CarColors.TextPrimary, modifier = Modifier.size(13.dp))
                }
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(btnBg)
                        .tactileClickable(pressedScale = 0.88f, onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭看板", tint = CarColors.TextSecondary, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun PerfExpandedCard(
    perf: AppPerfSnapshot,
    cardWidth: Dp,
    audioEngineSummary: String,
    onCollapse: () -> Unit,
    onResetPeaks: () -> Unit,
    onClose: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val shape = RoundedCornerShape(20.dp)
    val cpuColor = perfCpuTone(perf.cpuTotalPct)
    val gpuColor = perfGpuTone(perf)
    val frameColor = perfFrameTone(perf)
    val memColor = perfMemTone(perf.totalPssMb)
    val cardBg = when {
        !spec.isLight -> Color(0xF20D1018)
        spec.isFrosted -> Color(0xF7FFFFFF)
        else -> Color(0xFCFFFFFF)
    }
    val cardBorder = if (spec.isLight) Color(0x1C0F172A) else Color.White.copy(alpha = 0.22f)
    val chipBg = if (spec.isLight) Color(0x0D0F172A) else Color.White.copy(alpha = 0.09f)

    Surface(
        shape = shape,
        color = cardBg,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, cardBorder),
        modifier = Modifier.width(cardWidth),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 顶栏（按住整张卡任意空白处即可拖拽）
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DragIndicator,
                        contentDescription = "拖拽移动",
                        tint = CarColors.TextMuted,
                        modifier = Modifier.size(16.dp),
                    )
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(cpuColor),
                    )
                    Text(
                        text = "实时性能看板",
                        color = CarColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(chipBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "${perf.cpuCores}核 · ${perf.targetRefreshHz}Hz",
                            style = CarType.TabularSmall.copy(color = CarColors.TextSecondary, fontSize = 10.5.sp),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PerfSmallIconBtn(
                        icon = Icons.Rounded.RestartAlt,
                        contentDescription = "清零峰值",
                        onClick = onResetPeaks,
                    )
                    PerfSmallIconBtn(
                        icon = Icons.Rounded.CloseFullscreen,
                        contentDescription = "折叠为胶囊",
                        onClick = onCollapse,
                    )
                    PerfSmallIconBtn(
                        icon = Icons.Rounded.Close,
                        contentDescription = "关闭悬浮窗",
                        onClick = onClose,
                    )
                }
            }

            // 2×2 舒展大格：仅对高频跳动的指标读数区做无障碍语义隔离，保留顶栏所有操作按钮无障碍访问
            Column(
                modifier = Modifier.clearAndSetSemantics {},
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PerfMetricBox(
                        label = "进程 CPU",
                        value = "${"%.1f".format(perf.cpuTotalPct)}%",
                        subLine1 = "单核等效 ${"%.0f".format(perf.cpuSingleCorePct)}% · 峰 ${"%.0f".format(perf.peakCpuSingleCorePct)}%",
                        subLine2 = "整机历史峰值 ${"%.1f".format(perf.peakCpuTotalPct)}%",
                        accent = cpuColor,
                        modifier = Modifier.weight(1f),
                    )
                    val gpuMemShort = if (perf.graphicsMemMb >= 0.5f) {
                        "显存 ${perf.graphicsMemMb.roundToInt()}M"
                    } else {
                        "显存 未上报"
                    }
                    val gpuMemLong = if (perf.graphicsMemMb >= 0.5f) {
                        "显存 ${perf.graphicsMemMb.roundToInt()} MB"
                    } else {
                        "显存 系统未上报"
                    }
                    val gpuTitle = if (perf.isTrueGpuDuration) "GPU 耗时与显存" else "渲染提交与显存"
                    val gpuShortLabel = if (perf.isTrueGpuDuration) "GPU" else "提交"
                    PerfMetricBox(
                        label = gpuTitle,
                        value = if (perf.isIdleFrame) {
                            if (perf.graphicsMemMb >= 1f) "${perf.graphicsMemMb.roundToInt()} MB" else "静止"
                        } else {
                            "${"%.1f".format(perf.avgGpuMs)} ms"
                        },
                        subLine1 = if (perf.isIdleFrame) {
                            "渲染静止 · 上次 ${"%.1f".format(perf.lastActiveGpuMs)}ms"
                        } else {
                            "$gpuShortLabel 峰 ${"%.1f".format(perf.maxGpuMs)}ms · $gpuMemShort"
                        },
                        subLine2 = "历史峰 ${"%.1f".format(perf.peakGpuMs)}ms · $gpuMemLong",
                        accent = gpuColor,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PerfMetricBox(
                        label = if (perf.isIdleFrame) "UI 刷新（静止）" else "UI 帧率 / 单帧",
                        value = if (perf.isIdleFrame) "0空转" else "${perf.activeFps} fps",
                        subLine1 = if (perf.isIdleFrame) {
                            "最近无 VSync 唤醒"
                        } else {
                            "均 ${"%.1f".format(perf.avgFrameMs)}ms · 最大 ${"%.1f".format(perf.maxFrameMs)}ms"
                        },
                        subLine2 = "历史峰 ${"%.1f".format(perf.peakFrameMs)}ms · 卡顿 ${perf.jankFrames}帧",
                        accent = frameColor,
                        modifier = Modifier.weight(1f),
                    )
                    PerfMetricBox(
                        label = "进程内存 PSS",
                        value = "${perf.totalPssMb.roundToInt()} MB",
                        subLine1 = "Java ${perf.javaHeapUsedMb.roundToInt()}M · Native ${perf.nativeHeapMb.roundToInt()}M",
                        subLine2 = "封面缓存 ${"%.1f".format(perf.imageCacheMb)}/${perf.imageCacheMaxMb.roundToInt()} MB",
                        accent = memColor,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 36 秒实时三轨走势图（翡翠绿=CPU %，亮紫=GPU 耗时 ms，天蓝=总帧耗 ms）
            PerfSparklineChart(
                cpuHistory = perf.cpuHistory,
                gpuMsHistory = perf.gpuMsHistory,
                frameMsHistory = perf.frameMsHistory,
                cpuPeak = perf.peakCpuTotalPct,
                targetBudgetMs = 1000f / perf.targetRefreshHz.coerceIn(30, 144),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clearAndSetSemantics {},
            )

            // 底部线程 / 音频管线详情条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clearAndSetSemantics {},
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (audioEngineSummary.isNotBlank()) "音频：$audioEngineSummary" else "音频管线待机",
                    color = CarColors.AccentSky.copy(alpha = 0.92f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "  ·  ${perf.threadCount} 线程",
                    style = CarType.TabularSmall.copy(color = CarColors.TextSecondary, fontSize = 11.sp),
                )
            }
        }
    }
}

@Composable
private fun PerfSmallIconBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val isLight = currentAppThemeSpec.isLight
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(if (isLight) Color(0x0E0F172A) else Color.White.copy(alpha = 0.09f))
            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = CarColors.TextSecondary, modifier = Modifier.size(15.dp))
    }
}

private val PerfMetricBoxShape = RoundedCornerShape(12.dp)

@Composable
private fun PerfMetricBox(
    label: String,
    value: String,
    subLine1: String,
    subLine2: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val isLight = currentAppThemeSpec.isLight
    Column(
        modifier = modifier
            .background(if (isLight) Color(0xFFF4F7FB) else Color.White.copy(alpha = 0.055f), PerfMetricBoxShape)
            .border(0.75.dp, if (isLight) Color(0x140F172A) else Color.White.copy(alpha = 0.09f), PerfMetricBoxShape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.5.dp),
    ) {
        Text(
            text = label,
            color = CarColors.TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = CarType.TabularSmall.copy(
                color = accent,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        Text(
            text = subLine1,
            style = CarType.TabularSmall.copy(
                color = CarColors.TextSecondary,
                fontSize = 10.5.sp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subLine2,
            style = CarType.TabularSmall.copy(
                color = CarColors.TextMuted,
                fontSize = 10.sp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PerfSparklineChart(
    cpuHistory: List<Float>,
    gpuMsHistory: List<Float>,
    frameMsHistory: List<Float>,
    cpuPeak: Float,
    targetBudgetMs: Float,
    modifier: Modifier = Modifier,
) {
    val cpuScaleMax = remember(cpuHistory, cpuPeak) {
        val peak = (cpuHistory.maxOrNull() ?: 0f).coerceAtLeast(cpuPeak * 0.8f)
        when {
            peak <= 20f -> 25f
            peak <= 45f -> 50f
            else -> 100f
        }
    }
    val frameScaleMax = remember(frameMsHistory, gpuMsHistory, targetBudgetMs) {
        val peak = maxOf(frameMsHistory.maxOrNull() ?: 0f, gpuMsHistory.maxOrNull() ?: 0f)
        maxOf(targetBudgetMs * 2f, peak * 1.15f).coerceIn(24f, 80f)
    }

    val isLight = currentAppThemeSpec.isLight
    val chartBg = if (isLight) Color(0xFFF4F7FB) else Color.White.copy(alpha = 0.045f)
    val chartBorder = if (isLight) Color(0x140F172A) else Color.White.copy(alpha = 0.08f)
    val refLineColor = if (isLight) Color(0x160F172A) else Color.White.copy(alpha = 0.08f)
    val gpuLineColor = perfGpuPurple
    val framePath = remember { Path() }
    val gpuPath = remember { Path() }
    val linePath = remember { Path() }
    val fillPath = remember { Path() }
    val frameStroke = remember { Stroke(width = 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val gpuStroke = remember { Stroke(width = 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val cpuStroke = remember { Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val cpuFillBrush = remember(CarColors.AccentGreen) {
        Brush.verticalGradient(
            colors = listOf(
                CarColors.AccentGreen.copy(alpha = 0.26f),
                CarColors.AccentGreen.copy(alpha = 0.02f),
            ),
        )
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(chartBg)
            .border(0.75.dp, chartBorder, RoundedCornerShape(12.dp)),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 8.dp, top = 18.dp, bottom = 6.dp),
        ) {
            val w = size.width
            val h = size.height
            if (w <= 2f || h <= 2f) return@Canvas

            // 中位参考线
            drawLine(
                color = refLineColor,
                start = Offset(0f, h * 0.5f),
                end = Offset(w, h * 0.5f),
                strokeWidth = 1f,
            )

            // 副线 1：总单帧耗时曲线（天蓝）
            if (frameMsHistory.size >= 2) {
                framePath.reset()
                val step = w / (frameMsHistory.size - 1).coerceAtLeast(1)
                frameMsHistory.forEachIndexed { i, ms ->
                    val x = i * step
                    val y = h - (ms / frameScaleMax).coerceIn(0f, 1f) * h
                    if (i == 0) framePath.moveTo(x, y) else framePath.lineTo(x, y)
                }
                drawPath(
                    path = framePath,
                    color = CarColors.AccentSky.copy(alpha = if (isLight) 0.78f else 0.60f),
                    style = frameStroke,
                )
            }

            // 副线 2：GPU 渲染提交耗时曲线（亮紫/深紫）
            if (gpuMsHistory.size >= 2) {
                gpuPath.reset()
                val step = w / (gpuMsHistory.size - 1).coerceAtLeast(1)
                gpuMsHistory.forEachIndexed { i, ms ->
                    val x = i * step
                    val y = h - (ms / frameScaleMax).coerceIn(0f, 1f) * h
                    if (i == 0) gpuPath.moveTo(x, y) else gpuPath.lineTo(x, y)
                }
                drawPath(
                    path = gpuPath,
                    color = gpuLineColor.copy(alpha = 0.90f),
                    style = gpuStroke,
                )
            }

            // 主线：整机 CPU % 折线与渐变面积填充（翡翠绿）
            if (cpuHistory.size >= 2) {
                linePath.reset()
                fillPath.reset()
                val step = w / (cpuHistory.size - 1).coerceAtLeast(1)
                cpuHistory.forEachIndexed { i, pct ->
                    val x = i * step
                    val y = h - (pct / cpuScaleMax).coerceIn(0f, 1f) * h
                    if (i == 0) {
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, h)
                        fillPath.lineTo(x, y)
                    } else {
                        linePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                }
                fillPath.lineTo(w, h)
                fillPath.close()

                drawPath(path = fillPath, brush = cpuFillBrush)
                drawPath(path = linePath, color = CarColors.AccentGreen, style = cpuStroke)
            }
        }

        // 左上角三轨图例 & 右上角双量程刻度
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("— CPU", color = CarColors.AccentGreen, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                Text("— GPU", color = gpuLineColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                Text("— 帧耗", color = CarColors.AccentSky.copy(alpha = 0.88f), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(
                text = "0–${cpuScaleMax.roundToInt()}% · 0–${frameScaleMax.roundToInt()}ms",
                style = CarType.TabularSmall.copy(color = CarColors.TextMuted, fontSize = 9.5.sp),
            )
        }
    }
}

/**
 * 设置页内嵌的「性能看板」分组卡片：
 * - 控制全局可拖拽性能悬浮窗开关、默认展开/胶囊形态、位置归位与峰值清零；
 * - 采用 2×2 舒展四格独立呈现 CPU / GPU 渲染与显存 / FPS 帧耗 / 内存与线程，杜绝文字截断。
 */
@Composable
internal fun SettingsPerfDashboardSection(
    perfFlow: StateFlow<AppPerfSnapshot>,
    overlayEnabled: Boolean,
    overlayMini: Boolean,
    audioEngineSummary: String,
    onToggleOverlay: (Boolean) -> Unit,
    onSetMini: (Boolean) -> Unit,
    onResetPosition: () -> Unit,
    onResetPeaks: () -> Unit,
) {
    val perf by perfFlow.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CarSwitchRow(
            title = "实时性能监控悬浮窗",
            subtitle = "应用内全局置顶且免系统权限，开启后可在主页滑动、切歌、全屏播放时实时观察 CPU / GPU 渲染与显存 / 内存",
            checked = overlayEnabled,
            onCheckedChange = onToggleOverlay,
            icon = Icons.Rounded.Speed,
            iconColor = CarColors.AccentGreen,
            horizontalPadding = 0.dp,
            verticalPadding = 2.dp,
            subtitleMaxLines = 3,
        )

        // 形态选择 & 快捷操作条
        val isLightSettings = currentAppThemeSpec.isLight
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isLightSettings) Color(0x0D0F172A) else Color.White.copy(alpha = 0.05f))
                    .border(0.75.dp, CarColors.BorderSubtle, RoundedCornerShape(10.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PerfModeChip(label = "完整看板", selected = !overlayMini, onClick = { onSetMini(false) })
                PerfModeChip(label = "迷你胶囊", selected = overlayMini, onClick = { onSetMini(true) })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (overlayEnabled) {
                    PerfActionBtn(label = "重置位置", onClick = onResetPosition)
                }
                PerfActionBtn(label = "清零峰值", onClick = onResetPeaks)
            }
        }

        HorizontalDivider(color = CarColors.DividerFaint, thickness = 0.75.dp)

        // 2×2 宽幅 4 格实时概览（打开设置页即自动采集展示，离开且关闭悬浮窗后自动停表零功耗）
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PerfSettingsStatCell(
                    title = "进程 CPU（${perf.cpuCores} 核）",
                    primary = "${"%.1f".format(perf.cpuTotalPct)}%",
                    secondary = "单核等效 ${"%.0f".format(perf.cpuSingleCorePct)}% · 历史峰值 ${"%.1f".format(perf.peakCpuTotalPct)}%",
                    accent = perfCpuTone(perf.cpuTotalPct),
                    modifier = Modifier.weight(1f),
                )
                val settingsGfxLabel = if (perf.graphicsMemMb >= 0.5f) {
                    "显存 ${perf.graphicsMemMb.roundToInt()} MB"
                } else {
                    "显存 系统未上报"
                }
                PerfSettingsStatCell(
                    title = if (perf.isTrueGpuDuration) "GPU 耗时与显存" else "渲染提交与显存",
                    primary = if (perf.isIdleFrame) {
                        "静止 · $settingsGfxLabel"
                    } else {
                        "${"%.1f".format(perf.avgGpuMs)} ms · $settingsGfxLabel"
                    },
                    secondary = "上次活跃 ${"%.1f".format(perf.lastActiveGpuMs)}ms · 历史峰值 ${"%.1f".format(perf.peakGpuMs)}ms",
                    accent = perfGpuTone(perf),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PerfSettingsStatCell(
                    title = "UI 帧率与单帧耗时（${perf.targetRefreshHz}Hz）",
                    primary = if (perf.isIdleFrame) "静止 (0空转)" else "${perf.activeFps} fps",
                    secondary = if (perf.isIdleFrame) {
                        "历史峰 ${"%.1f".format(perf.peakFrameMs)}ms · 累计卡顿 ${perf.jankFrames} 帧"
                    } else {
                        "均 ${"%.1f".format(perf.avgFrameMs)}ms · 最大 ${"%.1f".format(perf.maxFrameMs)}ms · 卡顿 ${perf.jankFrames}"
                    },
                    accent = perfFrameTone(perf),
                    modifier = Modifier.weight(1f),
                )
                PerfSettingsStatCell(
                    title = "内存、纹理与音频管线",
                    primary = "${perf.totalPssMb.roundToInt()} MB · ${perf.threadCount} 线程",
                    secondary = "Java ${perf.javaHeapUsedMb.roundToInt()}M · Native ${perf.nativeHeapMb.roundToInt()}M · 图 ${"%.1f".format(perf.imageCacheMb)}M" +
                        if (audioEngineSummary.isNotBlank()) " · $audioEngineSummary" else "",
                    accent = perfMemTone(perf.totalPssMb),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PerfModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val isLight = currentAppThemeSpec.isLight
    val bg by animateColorAsState(
        targetValue = if (selected) CarColors.AccentGreen else Color.Transparent,
        animationSpec = CarMotion.enterTween(160),
        label = "perfModeBg",
    )
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) (if (isLight) Color.White else Color(0xFF042211)) else CarColors.TextSecondary,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@Composable
private fun PerfActionBtn(
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = CarColors.GlassFill,
        border = BorderStroke(0.75.dp, CarColors.BorderSubtle),
        modifier = Modifier
            .height(30.dp)
            .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onClick),
    ) {
        Box(modifier = Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(label, color = CarColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun PerfSettingsStatCell(
    title: String,
    primary: String,
    secondary: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val isLight = currentAppThemeSpec.isLight
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (isLight) Color(0xFFF4F7FB) else Color.White.copy(alpha = 0.045f))
            .border(0.75.dp, if (isLight) Color(0x140F172A) else Color.White.copy(alpha = 0.09f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(title, color = CarColors.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            text = primary,
            style = CarType.TabularSmall.copy(color = accent, fontSize = 15.5.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = secondary,
            style = CarType.TabularSmall.copy(color = CarColors.TextSecondary, fontSize = 11.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun perfCpuTone(totalPct: Float): Color = when {
    totalPct >= 35f -> CarColors.StatusFail
    totalPct >= 16f -> CarColors.VipGold
    else -> CarColors.AccentGreen
}

private fun perfGpuTone(perf: AppPerfSnapshot): Color {
    if (perf.isIdleFrame) return perfGpuPurple
    val budget = 1000f / perf.targetRefreshHz.coerceIn(30, 144)
    return when {
        perf.maxGpuMs > budget * 1.1f -> CarColors.StatusFail
        perf.avgGpuMs > budget * 0.55f -> CarColors.VipGold
        else -> perfGpuPurple
    }
}

private fun perfFrameTone(perf: AppPerfSnapshot): Color {
    if (perf.isIdleFrame) return CarColors.AccentSky
    val budget = 1000f / perf.targetRefreshHz.coerceIn(30, 144)
    return when {
        perf.maxFrameMs > budget * 2.0f -> CarColors.StatusFail
        perf.maxFrameMs > budget * 1.4f -> CarColors.VipGold
        else -> CarColors.AccentGreen
    }
}

private fun perfMemTone(pssMb: Float): Color = when {
    pssMb >= 460f -> CarColors.StatusFail
    pssMb >= 300f -> CarColors.VipGold
    else -> CarColors.TextPrimary
}
