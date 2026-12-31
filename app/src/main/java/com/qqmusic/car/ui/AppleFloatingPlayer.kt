package com.qqmusic.car.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.ThumbUp
import com.qqmusic.car.ui.components.LocalPlaybackVisualActive
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.qqmusic.car.data.AudioQuality
import com.qqmusic.car.data.LyricLine
import com.qqmusic.car.data.Song
import com.qqmusic.car.data.SongComment
import com.qqmusic.car.player.PlaybackProgressState
import com.qqmusic.car.player.PlaybackUiState
import com.qqmusic.car.player.RepeatMode
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.SpatialRoutingMode
import com.qqmusic.car.spatial.SpatialSchemeMode
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

// ---- 车机盲操级「实心块状填充进度滑块」（独立订阅高频进度流，零外部重组） ----

@Composable
private fun BlockProgressScrubber(
    progressFlow: StateFlow<PlaybackProgressState>,
    fallbackDurationMs: Long,
    onSeek: (Long) -> Unit,
    trackColor: Color,
    fillColor: Color,
    borderColor: Color,
    filledTextColor: Color,
    unfilledTextColor: Color,
    fillStartColor: Color = fillColor.copy(alpha = (fillColor.alpha * 0.42f).coerceIn(0.08f, 0.28f)),
    cursorColor: Color = Color.White,
    height: Dp = 50.dp,
    cornerRadius: Dp = 14.dp,
    active: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val visualActive = active && LocalPlaybackVisualActive.current
    val prog = if (visualActive) progressFlow.collectAsState().value else remember { progressFlow.value }
    val totalMs = (prog.durationMs.takeIf { it > 0L } ?: fallbackDurationMs).coerceAtLeast(1L)
    val liveFraction = (prog.positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val shownFraction = if (isDragging) dragFraction else liveFraction
    val shownPosMs = if (isDragging) (dragFraction * totalMs).toLong() else prog.positionMs
    val haptic = LocalHapticFeedback.current
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val opaqueTrackColor = remember(trackColor) {
        if (trackColor.alpha >= 0.99f) trackColor else trackColor.copy(alpha = 1f)
    }

    // 用普通 Box + 独立 graphicsLayer 硬件层替换 BoxWithConstraints（彻底消灭 1Hz Subcomposition + 不透明快速路径）
    Box(
        modifier = modifier
            .height(height)
            .graphicsLayer()
            .clip(shape)
            .background(opaqueTrackColor)
            .border(0.75.dp, borderColor, shape)
            .pointerInput(totalMs) {
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val frac = (offset.x / w).coerceIn(0f, 1f)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSeek((frac * totalMs).toLong())
                }
            }
            .pointerInput(totalMs) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        isDragging = true
                        dragFraction = (offset.x / w).coerceIn(0f, 1f)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        dragFraction = (change.position.x / w).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        val target = (dragFraction * totalMs).toLong()
                        isDragging = false
                        onSeek(target)
                    },
                    onDragCancel = {
                        isDragging = false
                    },
                )
            },
    ) {
        val posText = formatMs(shownPosMs)
        val durText = formatMs(totalMs)

        // 下层：通透暗底轨道上的未填充态时间戳
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = posText,
                style = CarType.TabularSmall.copy(
                    color = unfilledTextColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            Text(
                text = durText,
                style = CarType.TabularSmall.copy(
                    color = unfilledTextColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
            )
        }

        // 预计算渐变色停点，避免 1Hz 进度推进时重复分配 Color 对象
        val midFillColor = remember(fillColor) {
            fillColor.copy(alpha = (fillColor.alpha * 0.76f).coerceIn(0.10f, 0.28f))
        }
        val dragPeakColor = remember(cursorColor) { cursorColor.copy(alpha = 0.42f) }
        val idlePeakColor = remember(cursorColor) { cursorColor.copy(alpha = 0.24f) }
        val dragShoulderColor = remember(cursorColor) { cursorColor.copy(alpha = 0.18f) }
        val idleShoulderColor = remember(cursorColor) { cursorColor.copy(alpha = 0.10f) }
        val dragRightShoulderColor = remember(cursorColor) { cursorColor.copy(alpha = 0.18f * 0.72f) }
        val idleRightShoulderColor = remember(cursorColor) { cursorColor.copy(alpha = 0.10f * 0.72f) }

        // 上层：通透白雾玻璃渐进填充 + 前沿双侧羽化柔光模糊过渡（drawWithCache 预缓存着色器，1Hz 刷新零 Brush/Shader 分配）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val fullFillBrush = Brush.horizontalGradient(
                        0.00f to fillStartColor,
                        0.72f to midFillColor,
                        1.00f to fillColor,
                        startX = 0f,
                        endX = size.width.coerceAtLeast(1f),
                    )
                    val idleHalf = 14.dp.toPx()
                    val dragHalf = 18.dp.toPx()
                    val idleGlowBrush = Brush.horizontalGradient(
                        0.00f to Color.Transparent,
                        0.26f to idleShoulderColor,
                        0.50f to idlePeakColor,
                        0.74f to idleRightShoulderColor,
                        1.00f to Color.Transparent,
                        startX = 0f,
                        endX = (idleHalf * 2f).coerceAtLeast(1f),
                    )
                    val dragGlowBrush = Brush.horizontalGradient(
                        0.00f to Color.Transparent,
                        0.26f to dragShoulderColor,
                        0.50f to dragPeakColor,
                        0.74f to dragRightShoulderColor,
                        1.00f to Color.Transparent,
                        startX = 0f,
                        endX = (dragHalf * 2f).coerceAtLeast(1f),
                    )
                    onDrawWithContent {
                        val clipRight = size.width * shownFraction
                        if (clipRight > 0.5f) {
                            clipRect(left = 0f, top = 0f, right = clipRight, bottom = size.height) {
                                drawRect(brush = fullFillBrush)
                                this@onDrawWithContent.drawContent()
                            }
                            if (shownFraction in 0.008f..0.994f) {
                                val halfSpread = if (isDragging) dragHalf else idleHalf
                                val glowBrush = if (isDragging) dragGlowBrush else idleGlowBrush
                                translate(left = clipRight - halfSpread, top = 0f) {
                                    drawRect(
                                        brush = glowBrush,
                                        topLeft = Offset.Zero,
                                        size = Size(halfSpread * 2f, size.height),
                                    )
                                }
                            }
                        }
                    }
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = posText,
                    style = CarType.TabularSmall.copy(
                        color = filledTextColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
                Text(
                    text = durText,
                    style = CarType.TabularSmall.copy(
                        color = filledTextColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
        }
    }
}

// ---- 统一播控与舞台尺寸/圆角规范（严格 4pt 网格 + 同心圆角：外圆角 - 4dp = 内圆角） ----

internal object PlayerChromeTokens {
    val DockHeightWide = 56.dp
    val DockRadiusWide = 16.dp
    val DockInnerRadiusWide = 12.dp

    val DockHeightMedium = 52.dp
    val DockRadiusMedium = 14.dp
    val DockInnerRadiusMedium = 10.dp

    val DockHeightCompact = 48.dp
    val DockRadiusCompact = 14.dp
    val DockInnerRadiusCompact = 10.dp

    val StageDockHeightCompact = 50.dp
    val StageProgressHeightCompact = 40.dp

    val TopControlHeight = 36.dp
    val CardActionSize = 36.dp
    val MicroTagHeight = 22.dp
    val SideRailWidth = 44.dp
}

// ---- 车机加宽带文字高对比三连播控胶囊（上一首 | 暂停/播放 | 下一首） ----

@Composable
private fun LabeledTransportCapsule(
    isPlaying: Boolean,
    isLoading: Boolean,
    onPrev: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    containerColor: Color,
    contentColor: Color = Color(0xFF0E1016),
    borderColor: Color = Color.Transparent,
    frostedSheen: Boolean = false,
    height: Dp = PlayerChromeTokens.DockHeightWide,
    cornerRadius: Dp = PlayerChromeTokens.DockRadiusWide,
    sideButtonWidth: Dp = 98.dp,
    centerButtonWidth: Dp = 112.dp,
    adaptiveWidth: Boolean = false,
    showSideLabels: Boolean = true,
    compact: Boolean = false,
    shadowElevation: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val innerRadius = (cornerRadius - 4.dp).coerceAtLeast(8.dp)
    val dividerColor = contentColor.copy(alpha = if (frostedSheen) 0.14f else 0.10f)
    val labelSize = if (compact) 12.5.sp else 13.5.sp
    val centerLabelSize = if (compact) 13.sp else 14.sp
    val sideIconSize = if (compact) 20.dp else 22.dp
    val centerIconSize = if (compact) 22.dp else 25.dp
    // 高亮无框白块在暗底上会产生光学辐照膨胀且缺少外边框 0.75dp 收口，视觉上比旁边带框暗块偏高：
    // 外层保持严格等高对齐，内部亮白实体上下各做 0.75dp 光学内收 + 极细暗收边，使整排顶底基线肉眼严丝合缝齐平。
    val isUnframedBrightBlock = borderColor == Color.Transparent && !frostedSheen
    val visualHeight = if (isUnframedBrightBlock) (height - 1.5.dp).coerceAtLeast(40.dp) else height
    val visualRadius = if (isUnframedBrightBlock) (cornerRadius - 0.75.dp).coerceAtLeast(8.dp) else cornerRadius
    val effectiveBorder = when {
        borderColor != Color.Transparent -> BorderStroke(0.75.dp, borderColor)
        isUnframedBrightBlock -> BorderStroke(0.75.dp, Color.Black.copy(alpha = 0.22f))
        else -> null
    }

    Box(
        modifier = modifier.height(height),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(visualRadius),
            color = containerColor,
            border = effectiveBorder,
            shadowElevation = shadowElevation,
            modifier = Modifier
                .then(if (adaptiveWidth) Modifier.fillMaxWidth() else Modifier)
                .height(visualHeight),
        ) {
            Row(
                modifier = Modifier
                    .then(if (adaptiveWidth) Modifier.fillMaxSize() else Modifier.fillMaxHeight())
                    .then(
                        if (frostedSheen) {
                            Modifier.drawBehind {
                                drawRect(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = 0.065f),
                                            Color.White.copy(alpha = 0.015f),
                                            Color.Transparent,
                                        ),
                                        start = Offset.Zero,
                                        end = Offset(size.width * 0.7f, size.height),
                                    )
                                )
                            }
                        } else {
                            Modifier
                        }
                    )
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            // 上一首
            Row(
                modifier = Modifier
                    .then(if (adaptiveWidth) Modifier.weight(1f) else Modifier.width(sideButtonWidth))
                    .fillMaxHeight()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(innerRadius))
                    .tactileClickable(pressedScale = 0.91f, haptic = true, onClick = onPrev),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = "上一首",
                    tint = contentColor,
                    modifier = Modifier.size(if (showSideLabels) sideIconSize else 24.dp),
                )
                if (showSideLabels) {
                    Spacer(Modifier.width(if (compact) 3.dp else 4.dp))
                    Text(
                        text = "上一首",
                        color = contentColor,
                        fontSize = labelSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .width(0.75.dp)
                    .fillMaxHeight(0.46f)
                    .background(dividerColor),
            )

            // 暂停 / 播放（中心更大热区）
            Row(
                modifier = Modifier
                    .then(if (adaptiveWidth) Modifier.weight(1.16f) else Modifier.width(centerButtonWidth))
                    .fillMaxHeight()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(innerRadius))
                    .tactileClickable(pressedScale = 0.91f, haptic = true, onClick = onTogglePlay),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(17.dp),
                        strokeWidth = 2.2.dp,
                        color = contentColor,
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "加载中",
                        color = contentColor,
                        fontSize = labelSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                } else {
                    AnimatedContent(
                        targetState = isPlaying,
                        transitionSpec = {
                            (fadeIn(CarMotion.enterTween(130)) +
                                scaleIn(initialScale = 0.88f, animationSpec = CarMotion.enterTween(130))) togetherWith
                                (fadeOut(CarMotion.exitTween(90)) +
                                    scaleOut(targetScale = 0.88f, animationSpec = CarMotion.exitTween(90)))
                        },
                        label = "transportPlayContent",
                    ) { playing ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 4.dp),
                        ) {
                            Icon(
                                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playing) "暂停" else "播放",
                                tint = contentColor,
                                modifier = Modifier.size(centerIconSize),
                            )
                            Text(
                                text = if (playing) "暂停" else "播放",
                                color = contentColor,
                                fontSize = centerLabelSize,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .width(0.75.dp)
                    .fillMaxHeight(0.46f)
                    .background(dividerColor),
            )

            // 下一首（左文右图符合前进方向直觉）
            Row(
                modifier = Modifier
                    .then(if (adaptiveWidth) Modifier.weight(1f) else Modifier.width(sideButtonWidth))
                    .fillMaxHeight()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(innerRadius))
                    .tactileClickable(pressedScale = 0.91f, haptic = true, onClick = onNext),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showSideLabels) {
                    Text(
                        text = "下一首",
                        color = contentColor,
                        fontSize = labelSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(if (compact) 3.dp else 4.dp))
                }
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "下一首",
                    tint = contentColor,
                    modifier = Modifier.size(if (showSideLabels) sideIconSize else 24.dp),
                )
            }
        }
        }
    }
}

// ---- 一体化暗玻璃多键功能胶囊（供首页底栏与经典倾斜底栏共用，严格等高同圆角发丝分隔） ----

@Composable
private fun DockUtilitySlot(
    width: Dp,
    innerRadius: Dp,
    active: Boolean = false,
    activeBg: Color = currentAppThemeSpec.glassFillStrong,
    statusDotColor: Color? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val slotBg by animateColorAsState(
        targetValue = if (active) activeBg else Color.Transparent,
        animationSpec = CarMotion.enterTween(150),
        label = "dockUtilSlotBg",
    )
    Box(
        modifier = Modifier
            .width(width)
            .fillMaxHeight()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(innerRadius))
            .background(slotBg)
            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (statusDotColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
                    .size(5.5.dp)
                    .clip(CircleShape)
                    .background(statusDotColor),
            )
        }
    }
}

@Composable
private fun DockUtilityHairline() {
    Box(
        modifier = Modifier
            .width(0.75.dp)
            .fillMaxHeight(0.42f)
            .background(currentAppThemeSpec.dividerFaint),
    )
}

// ---- 车机优先「积木胶囊拼接式」底部悬浮播控岛（最左加宽带字主控 + 居中可左右滑切歌音乐卡 + 右侧进度与辅助） ----

@Composable
internal fun AppleFloatingPlayerBar(
    playback: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgressState>,
    progressActive: Boolean = true,
    ambientColorState: State<Color>,
    preferredQuality: AudioQuality,
    isLiked: Boolean,
    isCompact: Boolean = false,
    onExpandNowPlaying: () -> Unit,
    onOpenQualityPicker: () -> Unit,
    onOpenSpatial: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spec = currentAppThemeSpec
    val song = playback.currentSong
    val blockBg = spec.dockBlockBg
    val blockBorder = spec.dockBlockBorder

    val decision = playback.spatialDecision
    val isBypass = decision?.effectiveMode == SpatialSchemeMode.BYPASS
    val spatialOn = !playback.isSpatialBypassAudition && !isBypass && (playback.activeSpatialLayout != SpatialLayout.OFF || playback.isNativeMultichannelSource)
    val spatialDotColor: Color? = when {
        playback.isSpatialBypassAudition -> CarColors.VipGold
        spatialOn -> CarColors.AccentGreen
        else -> null
    }
    val modeActive = playback.repeatMode != RepeatMode.LIST
    val modeIcon = when (playback.repeatMode) {
        RepeatMode.LIST -> Icons.Rounded.Repeat
        RepeatMode.SINGLE -> Icons.Rounded.RepeatOne
        RepeatMode.SHUFFLE -> Icons.Rounded.Shuffle
    }

    BoxWithConstraints(
        modifier = modifier
            .widthIn(max = if (isCompact) 660.dp else 1172.dp)
            .fillMaxWidth(),
    ) {
        val useDualLayerDock = isCompact && maxWidth < 600.dp
        val isTwoThirdsDock = !useDualLayerDock && maxWidth < 960.dp

        if (useDualLayerDock) {
            // 1/3 小窗 / 手机竖屏 / 半屏双层播控岛：上下严格统一 48dp 等高、14dp 同圆角
            val dockH = PlayerChromeTokens.DockHeightCompact
            val dockR = PlayerChromeTokens.DockRadiusCompact
            val dockInnerR = PlayerChromeTokens.DockInnerRadiusCompact
            val dockShape = RoundedCornerShape(dockR)
            val showDualUtility = maxWidth >= 440.dp

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SwipeableDockSongCard(
                        song = song,
                        errorMessage = playback.errorMessage,
                        hasQueue = playback.queue.isNotEmpty(),
                        ambientColorState = ambientColorState,
                        isLiked = isLiked,
                        isCompact = true,
                        blockBg = blockBg,
                        blockBorder = blockBorder,
                        blockShape = dockShape,
                        dockHeight = dockH,
                        onExpandNowPlaying = onExpandNowPlaying,
                        onToggleFavorite = onToggleFavorite,
                        onPrev = onPrev,
                        onNext = onNext,
                        modifier = Modifier.weight(1f),
                    )
                    if (showDualUtility) {
                        // 半屏档（440..599dp）：一体化 2 键胶囊（全景声 | 队列），严格 48dp 等高 14dp 同圆角
                        Surface(
                            shape = dockShape,
                            color = blockBg,
                            shadowElevation = 0.dp,
                            border = BorderStroke(0.75.dp, blockBorder),
                            modifier = Modifier.height(dockH),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .frostedSatinSheen(spec, topAlpha = 0.045f)
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                DockUtilitySlot(
                                    width = 42.dp,
                                    innerRadius = dockInnerR,
                                    statusDotColor = spatialDotColor,
                                    onClick = onOpenSpatial,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SurroundSound,
                                        contentDescription = "座舱全景声",
                                        tint = if (spatialDotColor != null) CarColors.TextPrimary else CarColors.TextSecondary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                DockUtilityHairline()
                                DockUtilitySlot(
                                    width = 42.dp,
                                    innerRadius = dockInnerR,
                                    onClick = onToggleQueue,
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                        contentDescription = "播放队列",
                                        tint = CarColors.TextPrimary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    } else {
                        // 1/3 小窗 / 手机竖屏（< 440dp）：严格 48×48dp 正方队列块 + 14dp 同圆角
                        DockIconBlock(
                            active = false,
                            activeBg = blockBg,
                            bg = blockBg,
                            border = blockBorder,
                            height = dockH,
                            width = dockH,
                            cornerRadius = dockR,
                            onClick = onToggleQueue,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = "播放队列",
                                tint = CarColors.TextPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                // 下行全宽三等分主控：与上行严格同高 48dp、同圆角 14dp、内同心圆角 10dp
                LabeledTransportCapsule(
                    isPlaying = playback.isPlaying,
                    isLoading = playback.isLoading,
                    onPrev = onPrev,
                    onTogglePlay = onTogglePlay,
                    onNext = onNext,
                    containerColor = spec.dockTransportBg,
                    contentColor = spec.dockTransportFg,
                    borderColor = spec.dockTransportBorder,
                    frostedSheen = spec.isFrosted,
                    height = dockH,
                    cornerRadius = dockR,
                    adaptiveWidth = true,
                    showSideLabels = true,
                    compact = true,
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else if (isTwoThirdsDock) {
            // 2/3 分屏 / 手机横屏（600..959dp）：3 块严格 52dp 等高 14dp 同圆角，自动隐藏低频进度条释放完整歌名宽度
            val dockH = PlayerChromeTokens.DockHeightMedium
            val dockR = PlayerChromeTokens.DockRadiusMedium
            val dockInnerR = PlayerChromeTokens.DockInnerRadiusMedium
            val dockShape = RoundedCornerShape(dockR)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LabeledTransportCapsule(
                    isPlaying = playback.isPlaying,
                    isLoading = playback.isLoading,
                    onPrev = onPrev,
                    onTogglePlay = onTogglePlay,
                    onNext = onNext,
                    containerColor = spec.dockTransportBg,
                    contentColor = spec.dockTransportFg,
                    borderColor = spec.dockTransportBorder,
                    frostedSheen = spec.isFrosted,
                    height = dockH,
                    cornerRadius = dockR,
                    sideButtonWidth = 80.dp,
                    centerButtonWidth = 92.dp,
                    compact = true,
                    shadowElevation = 0.dp,
                )

                SwipeableDockSongCard(
                    song = song,
                    errorMessage = playback.errorMessage,
                    hasQueue = playback.queue.isNotEmpty(),
                    ambientColorState = ambientColorState,
                    isLiked = isLiked,
                    isCompact = true,
                    blockBg = blockBg,
                    blockBorder = blockBorder,
                    blockShape = dockShape,
                    dockHeight = dockH,
                    onExpandNowPlaying = onExpandNowPlaying,
                    onToggleFavorite = onToggleFavorite,
                    onPrev = onPrev,
                    onNext = onNext,
                    modifier = Modifier.weight(1f),
                )

                // 右侧一体化暗玻璃 3 键工具胶囊（循环 | 全景声 | 队列）
                Surface(
                    shape = dockShape,
                    color = blockBg,
                    shadowElevation = 0.dp,
                    border = BorderStroke(0.75.dp, blockBorder),
                    modifier = Modifier.height(dockH),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .frostedSatinSheen(spec, topAlpha = 0.045f)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DockUtilitySlot(
                            width = 42.dp,
                            innerRadius = dockInnerR,
                            active = modeActive,
                            onClick = onCycleRepeat,
                        ) {
                            Icon(
                                imageVector = modeIcon,
                                contentDescription = playback.repeatMode.label,
                                tint = if (modeActive) CarColors.AccentGreen else CarColors.TextSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        DockUtilityHairline()
                        DockUtilitySlot(
                            width = 42.dp,
                            innerRadius = dockInnerR,
                            statusDotColor = spatialDotColor,
                            onClick = onOpenSpatial,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SurroundSound,
                                contentDescription = "座舱全景声",
                                tint = if (spatialDotColor != null) CarColors.TextPrimary else CarColors.TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        DockUtilityHairline()
                        DockUtilitySlot(
                            width = 42.dp,
                            innerRadius = dockInnerR,
                            onClick = onToggleQueue,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = "播放队列",
                                tint = CarColors.TextPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        } else {
            // 全屏宽屏（>= 960dp，领克 08 全屏 / 平板横屏）：4 块严格 56dp 等高、16dp 统一圆角
            val dockH = PlayerChromeTokens.DockHeightWide
            val dockR = PlayerChromeTokens.DockRadiusWide
            val dockInnerR = PlayerChromeTokens.DockInnerRadiusWide
            val dockShape = RoundedCornerShape(dockR)
            val shownQuality = playback.activeQuality ?: preferredQuality
            val qualityAccent = if (shownQuality.isSvip) CarColors.VipGold else CarColors.AccentGreen

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 模块 1（最左 · 高对比主控）：上一首 | 暂停/播放 | 下一首
                LabeledTransportCapsule(
                    isPlaying = playback.isPlaying,
                    isLoading = playback.isLoading,
                    onPrev = onPrev,
                    onTogglePlay = onTogglePlay,
                    onNext = onNext,
                    containerColor = spec.dockTransportBg,
                    contentColor = spec.dockTransportFg,
                    borderColor = spec.dockTransportBorder,
                    frostedSheen = spec.isFrosted,
                    height = dockH,
                    cornerRadius = dockR,
                    sideButtonWidth = 98.dp,
                    centerButtonWidth = 112.dp,
                    compact = false,
                    shadowElevation = 0.dp,
                )

                // 模块 2（正中超宽锚点）：可左右滑切歌音乐卡
                SwipeableDockSongCard(
                    song = song,
                    errorMessage = playback.errorMessage,
                    hasQueue = playback.queue.isNotEmpty(),
                    ambientColorState = ambientColorState,
                    isLiked = isLiked,
                    isCompact = false,
                    blockBg = blockBg,
                    blockBorder = blockBorder,
                    blockShape = dockShape,
                    dockHeight = dockH,
                    onExpandNowPlaying = onExpandNowPlaying,
                    onToggleFavorite = onToggleFavorite,
                    onPrev = onPrev,
                    onNext = onNext,
                    modifier = Modifier.weight(1f),
                )

                // 模块 3（中右）：原版整块实心左右填充进度条（去除每帧 12dp 动态阴影光栅化，RenderThread 耗时骤降）
                BlockProgressScrubber(
                    progressFlow = progressFlow,
                    fallbackDurationMs = playback.durationMs,
                    onSeek = onSeek,
                    trackColor = blockBg,
                    fillColor = spec.dockProgressFill,
                    borderColor = blockBorder,
                    filledTextColor = if (spec.isLight) CarColors.TextPrimary else Color.White,
                    unfilledTextColor = CarColors.TextSecondary,
                    cursorColor = if (spec.isLight) CarColors.AccentGreen else Color.White,
                    height = dockH,
                    cornerRadius = dockR,
                    active = progressActive,
                    modifier = Modifier.width(168.dp),
                )

                // 模块 4（最右）：一体化暗玻璃 4 键工具胶囊（循环 | 固定宽音质 | 全景声 | 队列），彻底消除零散块高宽不一
                Surface(
                    shape = dockShape,
                    color = blockBg,
                    shadowElevation = 0.dp,
                    border = BorderStroke(0.75.dp, blockBorder),
                    modifier = Modifier.height(dockH),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .frostedSatinSheen(spec, topAlpha = 0.045f)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DockUtilitySlot(
                            width = 44.dp,
                            innerRadius = dockInnerR,
                            active = modeActive,
                            onClick = onCycleRepeat,
                        ) {
                            Icon(
                                imageVector = modeIcon,
                                contentDescription = playback.repeatMode.label,
                                tint = if (modeActive) CarColors.AccentGreen else CarColors.TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        DockUtilityHairline()
                        val onSwitchBackToQq = LocalSwitchBackToQqMusic.current
                        DockUtilitySlot(
                            width = 58.dp,
                            innerRadius = dockInnerR,
                            onClick = {
                                if (playback.isCarPlaySource && onSwitchBackToQq != null) {
                                    onSwitchBackToQq()
                                } else {
                                    onOpenQualityPicker()
                                }
                            },
                        ) {
                            Text(
                                text = if (playback.isCarPlaySource) "CarPlay" else shownQuality.shortLabel,
                                color = if (playback.isCarPlaySource) {
                                    if (spec.isLight) Color(0xFF0284C7) else Color(0xFF38BDF8)
                                } else {
                                    qualityAccent
                                },
                                fontSize = if (playback.isCarPlaySource) 11.sp else 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        DockUtilityHairline()
                        DockUtilitySlot(
                            width = 44.dp,
                            innerRadius = dockInnerR,
                            statusDotColor = spatialDotColor,
                            onClick = onOpenSpatial,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SurroundSound,
                                contentDescription = "座舱全景声",
                                tint = if (spatialDotColor != null) CarColors.TextPrimary else CarColors.TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        DockUtilityHairline()
                        DockUtilitySlot(
                            width = 44.dp,
                            innerRadius = dockInnerR,
                            onClick = onToggleQueue,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = "播放队列",
                                tint = CarColors.TextPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwipeableDockSongCard(
    song: Song?,
    errorMessage: String,
    hasQueue: Boolean,
    ambientColorState: State<Color>,
    isLiked: Boolean,
    isCompact: Boolean,
    blockBg: Color,
    blockBorder: Color,
    blockShape: RoundedCornerShape,
    dockHeight: Dp,
    onExpandNowPlaying: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val swipeScope = rememberCoroutineScope()
    val cardDragX = remember { Animatable(0f) }
    val triggerDistPx = with(density) { (if (isCompact) 48.dp else 64.dp).toPx() }
    val maxDragPx = with(density) { (if (isCompact) 96.dp else 132.dp).toPx() }
    val latestOnPrev by rememberUpdatedState(onPrev)
    val latestOnNext by rememberUpdatedState(onNext)
    val latestOnExpand by rememberUpdatedState(onExpandNowPlaying)
    val latestHasQueue by rememberUpdatedState(hasQueue)
    var isCardPressed by remember { mutableStateOf(false) }
    val cardPressScale by animateFloatAsState(
        targetValue = if (isCardPressed) 0.982f else 1f,
        animationSpec = CarMotion.pressTween(),
        label = "dockSongCardPress",
    )

    val prevThresholdHit by remember(triggerDistPx) {
        derivedStateOf { cardDragX.value >= triggerDistPx * 0.98f }
    }
    val nextThresholdHit by remember(triggerDistPx) {
        derivedStateOf { -cardDragX.value >= triggerDistPx * 0.98f }
    }

    Surface(
        shape = blockShape,
        color = blockBg,
        shadowElevation = 0.dp,
        border = BorderStroke(0.75.dp, blockBorder),
        modifier = modifier
            .height(dockHeight)
            .graphicsLayer {
                scaleX = cardPressScale
                scaleY = cardPressScale
            }
            .pointerInput(triggerDistPx, maxDragPx) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val downPos = down.position
                    val velocityTracker = VelocityTracker()
                    velocityTracker.addPosition(down.uptimeMillis, down.position)
                    isCardPressed = true
                    var draggingHorizontal = false
                    var cancelledAsVertical = false
                    var crossedThreshold = false

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            // 抬手判定：若已进入水平滑切则绝不触发点击展开；若未拖动且仍在卡片内则轻点展开全屏
                            isCardPressed = false
                            if (draggingHorizontal) {
                                change.consume()
                                val vx = velocityTracker.calculateVelocity().x
                                val offset = cardDragX.value
                                val shouldSwitch = latestHasQueue && (
                                    abs(offset) >= triggerDistPx ||
                                        (abs(vx) >= 620f && abs(offset) >= triggerDistPx * 0.25f)
                                    )
                                if (shouldSwitch) {
                                    val isNext = if (abs(offset) > 8f) offset < 0f else vx < 0f
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (isNext) latestOnNext() else latestOnPrev()
                                    swipeScope.launch {
                                        val exitTarget = if (isNext) -maxDragPx * 0.85f else maxDragPx * 0.85f
                                        cardDragX.animateTo(exitTarget, tween(85))
                                        cardDragX.snapTo(if (isNext) maxDragPx * 0.45f else -maxDragPx * 0.45f)
                                        cardDragX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(dampingRatio = 0.82f, stiffness = 460f),
                                        )
                                    }
                                } else {
                                    swipeScope.launch {
                                        cardDragX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(dampingRatio = 0.78f, stiffness = 480f),
                                            initialVelocity = vx,
                                        )
                                    }
                                }
                            } else if (!cancelledAsVertical && !change.isConsumed) {
                                val pos = change.position
                                val inside = pos.x in 0f..size.width.toFloat() && pos.y in 0f..size.height.toFloat()
                                if (inside) {
                                    change.consume()
                                    latestOnExpand()
                                }
                            }
                            break
                        }

                        if (change.isConsumed) {
                            isCardPressed = false
                            if (draggingHorizontal) {
                                swipeScope.launch {
                                    cardDragX.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 480f))
                                }
                            }
                            break
                        }

                        val totalDx = change.position.x - downPos.x
                        val totalDy = change.position.y - downPos.y

                        if (!draggingHorizontal) {
                            if (abs(totalDx) > touchSlop && abs(totalDx) >= abs(totalDy)) {
                                draggingHorizontal = true
                                isCardPressed = false
                                swipeScope.launch { cardDragX.stop() }
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                val clamped = totalDx.coerceIn(-maxDragPx, maxDragPx)
                                swipeScope.launch { cardDragX.snapTo(clamped) }
                            } else if (abs(totalDy) > touchSlop * 1.4f && abs(totalDy) > abs(totalDx) * 1.4f) {
                                cancelledAsVertical = true
                                isCardPressed = false
                            }
                        } else {
                            val deltaX = change.positionChange().x
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val rawNext = cardDragX.value + deltaX
                            val damped = if (abs(rawNext) <= triggerDistPx) {
                                rawNext
                            } else {
                                val sign = if (rawNext >= 0f) 1f else -1f
                                val extra = (abs(rawNext) - triggerDistPx) * 0.35f
                                sign * (triggerDistPx + extra).coerceAtMost(maxDragPx)
                            }
                            if (!crossedThreshold && abs(damped) >= triggerDistPx) {
                                crossedThreshold = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            } else if (crossedThreshold && abs(damped) < triggerDistPx * 0.78f) {
                                crossedThreshold = false
                            }
                            swipeScope.launch { cardDragX.snapTo(damped) }
                        }
                    }
                }
            },
    ) {
        val spec = currentAppThemeSpec
        Box(
            modifier = Modifier
                .fillMaxSize()
                .frostedSatinSheen(spec, topAlpha = 0.045f)
                .drawBehind {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                ambientColorState.value.copy(alpha = if (spec.isFrosted) 0.16f else 0.24f),
                                Color.Transparent,
                            )
                        )
                    )
                },
        ) {
            // 右滑切上一首方向指示层（仅 GPU alpha 绘制阶段读值，零重组）
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 12.dp)
                    .graphicsLayer {
                        alpha = (cardDragX.value / triggerDistPx).coerceIn(0f, 1f)
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = null,
                    tint = if (prevThresholdHit) CarColors.AccentGreen else Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (prevThresholdHit) "松手上一首" else "上一首",
                    color = if (prevThresholdHit) CarColors.AccentGreen else Color.White.copy(alpha = 0.75f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            // 左滑切下一首方向指示层
            Row(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp)
                    .graphicsLayer {
                        alpha = (-cardDragX.value / triggerDistPx).coerceIn(0f, 1f)
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = if (nextThresholdHit) "松手下一首" else "下一首",
                    color = if (nextThresholdHit) CarColors.AccentGreen else Color.White.copy(alpha = 0.75f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                )
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = null,
                    tint = if (nextThresholdHit) CarColors.AccentGreen else Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.size(18.dp),
                )
            }

            // 前景歌曲内容行（1:1 跟手平移）
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = cardDragX.value
                        val progress = (abs(cardDragX.value) / (maxDragPx * 1.45f)).coerceIn(0f, 0.58f)
                        alpha = 1f - progress
                    }
                    .padding(start = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isCompact) 38.dp else 42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(spec.coverPlaceholderBg)
                        .border(0.5.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = song?.coverUrl.orEmpty(),
                        transitionSpec = {
                            fadeIn(CarMotion.enterTween(180)) togetherWith fadeOut(CarMotion.exitTween(110))
                        },
                        label = "dockCover",
                    ) { cover ->
                        if (cover.isNotBlank()) {
                            CarCoverImage(
                                url = cover,
                                decodeSizeDp = 42.dp,
                                contentDescription = song?.title,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(Icons.Rounded.Album, contentDescription = null, tint = CarColors.TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.5.dp),
                ) {
                    Text(
                        text = song?.title ?: "轻触挑选好歌",
                        color = CarColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.15).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when {
                            errorMessage.isNotBlank() -> errorMessage
                            song != null && song.isCarPlayVirtual -> {
                                if (song.albumName.isNotBlank() && song.albumName != song.artists) {
                                    "${song.artists} · ${song.albumName}"
                                } else {
                                    song.artists
                                }
                            }
                            song != null -> song.artists
                            else -> "点此展开 · 左右滑切歌"
                        },
                        color = if (errorMessage.isNotBlank()) CarColors.StatusFail else CarColors.TextSecondary,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (song != null) {
                    val onSwitchBackToQq = LocalSwitchBackToQqMusic.current
                    if (song.isCarPlayVirtual && onSwitchBackToQq != null) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .tactileClickable(pressedScale = 0.86f, haptic = true, onClick = onSwitchBackToQq),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = "切回 QQ 音乐",
                                tint = CarColors.AccentGreen,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .tactileClickable(pressedScale = 0.86f, haptic = true, onClick = onToggleFavorite),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                                tint = if (isLiked) Color(0xFFFB7185) else CarColors.TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockIconBlock(
    active: Boolean,
    activeBg: Color,
    bg: Color,
    border: Color,
    height: Dp,
    width: Dp = height,
    cornerRadius: Dp = PlayerChromeTokens.DockRadiusCompact,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val spec = currentAppThemeSpec
    val containerColor by animateColorAsState(
        targetValue = if (active) activeBg else bg,
        animationSpec = CarMotion.enterTween(150),
        label = "dockBlockBg",
    )
    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        shadowElevation = 0.dp,
        border = BorderStroke(0.75.dp, border),
        modifier = Modifier
            .size(width = width, height = height)
            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .frostedSatinSheen(spec, topAlpha = 0.045f),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

// ---- 首页全尺寸无边框 iOS 压屏窗播放队列（超宽屏左右双栏 / 中小屏紧凑单栏，支持 1:1 下拉关闭与首页缩小联动） ----

@Composable
internal fun AppleQueueDrawerOverlay(
    visible: Boolean,
    playback: PlaybackUiState,
    preferredQuality: AudioQuality,
    favoriteSongMids: Set<String>,
    ambientColorState: State<Color>,
    stackIndex: Int = 0,
    isTopLayer: Boolean = true,
    isSuspended: Boolean = false,
    aboveProgressProvider: () -> Float = { 0f },
    onTogglePlay: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onSelectIndex: (Int) -> Unit,
    onOpenQualityPicker: () -> Unit,
    onOpenSpatial: () -> Unit,
    onCompactSheetProgressChanged: (Float) -> Unit = {},
    onDismiss: () -> Unit,
) {
    LaunchedEffect(visible) {
        if (!visible) onCompactSheetProgressChanged(0f)
    }
    if (!visible) return

    val repeatIcon = when (playback.repeatMode) {
        RepeatMode.LIST -> Icons.Rounded.Repeat
        RepeatMode.SINGLE -> Icons.Rounded.RepeatOne
        RepeatMode.SHUFFLE -> Icons.Rounded.Shuffle
    }
    val repeatActive = playback.repeatMode != RepeatMode.LIST
    val curSong = playback.currentSong
    val shownQuality = playback.activeQuality ?: preferredQuality

    CarStackedBottomSheetLayer(
        stackIndex = stackIndex,
        isTopLayer = isTopLayer,
        isSuspended = isSuspended,
        ambientColorState = ambientColorState,
        nowPlayingTheme = NowPlayingTheme.CLASSIC_STAGE,
        isFromNowPlaying = false,
        aboveProgressProvider = aboveProgressProvider,
        onProgressChanged = onCompactSheetProgressChanged,
        onDismissRequest = onDismiss,
    ) { pullScope, isCompactSheet ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useSplitLayout = maxWidth >= 820.dp && curSong != null
            val hPad = when {
                isCompactSheet -> 16.dp
                useSplitLayout -> 26.dp
                else -> 22.dp
            }

            val qSpec = currentAppThemeSpec
            val qInkPrimary = if (qSpec.isLight) CarColors.TextPrimary else Color.White
            val qInkSecondary = if (qSpec.isLight) CarColors.TextSecondary else Color.White.copy(alpha = 0.68f)
            val qInkMuted = if (qSpec.isLight) CarColors.TextMuted else Color.White.copy(alpha = 0.56f)
            val qPillBg = if (qSpec.isLight) qSpec.glassFill else Color.White.copy(alpha = 0.10f)
            val qPillBgActive = if (qSpec.isLight) qSpec.glassFillStrong else Color.White.copy(alpha = 0.20f)
            val qPillBorder = if (qSpec.isLight) qSpec.borderSubtle else Color.White.copy(alpha = 0.16f)
            val qHeroBtnBg = if (qSpec.isLight) qSpec.heroActionBg else Color.White
            val qHeroBtnFg = if (qSpec.isLight) qSpec.heroActionFg else Color(0xFF0A0D12)
            val qAccentSkyText = CarColors.AccentSkyText

            Column(modifier = Modifier.fillMaxSize()) {
                PullDismissGrabber(scope = pullScope)

                // 1. 统一压屏窗顶栏：「待播清单」+ 曲目数 + 预加载微标 + 循环/关闭圆钮
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(pullScope.pullHandleModifier)
                        .padding(horizontal = hPad, vertical = if (isCompactSheet) 6.dp else 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "待播清单",
                            color = qInkPrimary,
                            fontSize = if (isCompactSheet) 19.sp else 21.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.4).sp,
                            maxLines = 1,
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(qPillBg)
                                .border(0.75.dp, qPillBorder, RoundedCornerShape(999.dp))
                                .padding(horizontal = 8.dp, vertical = 2.5.dp),
                        ) {
                            Text(
                                text = "${playback.queue.size} 首",
                                color = qInkSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                        if (playback.preloadedNextSongMid.isNotBlank() && !isCompactSheet) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(CarColors.AccentSky.copy(alpha = 0.16f))
                                    .border(0.75.dp, CarColors.AccentSky.copy(alpha = 0.34f), RoundedCornerShape(999.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.5.dp),
                            ) {
                                Text(
                                    text = "已预加载下首",
                                    color = qAccentSkyText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(PlayerChromeTokens.TopControlHeight)
                                .clip(CircleShape)
                                .background(if (repeatActive) qPillBgActive else qPillBg)
                                .border(0.75.dp, qPillBorder, CircleShape)
                                .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onCycleRepeat),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = repeatIcon,
                                contentDescription = playback.repeatMode.label,
                                tint = if (repeatActive) qInkPrimary else qInkSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(PlayerChromeTokens.TopControlHeight)
                                .clip(CircleShape)
                                .background(qPillBg)
                                .border(0.75.dp, qPillBorder, CircleShape)
                                .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = pullScope.dismissAnimated),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "关闭队列",
                                tint = qInkPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                if (useSplitLayout) {
                    val splitCurSong = curSong ?: return@BoxWithConstraints
                    // 超宽屏（车机 / 横屏平板）：左侧 296dp「正在播放」大封面展台 + 竖发丝线 + 右侧全高「接下来播放」列表
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = hPad, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .width(296.dp)
                                .fillMaxHeight()
                                .padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text(
                                text = "正在播放",
                                color = qInkMuted,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Box(
                                modifier = Modifier
                                    .size(220.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(qPillBg)
                                    .border(0.75.dp, qPillBorder, RoundedCornerShape(20.dp))
                                    .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onTogglePlay),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (splitCurSong.coverUrl.isNotBlank()) {
                                    CarCoverImage(
                                        url = splitCurSong.coverUrl,
                                        decodeSizeDp = 240.dp,
                                        contentDescription = splitCurSong.title,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(
                                        Icons.Rounded.Album,
                                        contentDescription = null,
                                        tint = qInkMuted,
                                        modifier = Modifier.size(52.dp),
                                    )
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = splitCurSong.title,
                                    color = qInkPrimary,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.4).sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = splitCurSong.artists.ifBlank { "未知歌手" },
                                    color = qInkSecondary,
                                    fontSize = 13.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            NowPlayingQualityRouteBadges(
                                quality = shownQuality,
                                decision = playback.spatialDecision,
                                isBypassAudition = playback.isSpatialBypassAudition,
                                onOpenQualityPicker = onOpenQualityPicker,
                                onOpenSpatial = onOpenSpatial,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = qHeroBtnBg,
                                    modifier = Modifier
                                        .height(40.dp)
                                        .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onTogglePlay),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 18.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (playback.isPlaying) "暂停" else "播放",
                                            tint = qHeroBtnFg,
                                            modifier = Modifier.size(19.dp),
                                        )
                                        Text(
                                            text = if (playback.isPlaying) "暂停播放" else "继续播放",
                                            color = qHeroBtnFg,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                                val isCurLiked = splitCurSong.mid in favoriteSongMids
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(qPillBg)
                                        .border(0.75.dp, qPillBorder, CircleShape)
                                        .tactileClickable(pressedScale = 0.90f, haptic = true) { onToggleFavorite(splitCurSong) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (isCurLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        contentDescription = if (isCurLiked) "取消喜欢" else "喜欢",
                                        tint = if (isCurLiked) Color(0xFFE11D48) else qInkPrimary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }

                        // 极细竖向发丝分隔线
                        Box(
                            modifier = Modifier
                                .width(0.75.dp)
                                .fillMaxHeight()
                                .padding(vertical = 8.dp)
                                .background(qSpec.dividerFaint),
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "接下来播放",
                                    color = qInkMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (playback.preloadedNextSongTitle.isNotBlank()) {
                                    Text(
                                        text = "下首：${playback.preloadedNextSongTitle}",
                                        color = qAccentSkyText,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .padding(start = 12.dp),
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) {
                                QueuePanel(
                                    playback = playback,
                                    favoriteSongMids = favoriteSongMids,
                                    onSelectIndex = onSelectIndex,
                                    onToggleFavorite = onToggleFavorite,
                                    onAddToPlaylist = onAddToPlaylist,
                                    onRemoveAt = onRemoveAt,
                                    onClose = pullScope.dismissAnimated,
                                    showHeader = false,
                                    contentPadding = 0.dp,
                                    bottomPadding = 20.dp,
                                )
                            }
                        }
                    }
                } else {
                    // 中小屏 / 1/3 小窗 / 手机竖屏：单栏紧凑「正在播放」锚点卡 + 通透「接下来播放」清单
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = hPad, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (curSong != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "正在播放",
                                    color = qInkMuted,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                val cardShape = RoundedCornerShape(16.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(cardShape)
                                        .background(
                                            if (qSpec.isLight) {
                                                Brush.linearGradient(listOf(Color(0xFFF6F8FC), Color(0xFFEEF2F8)))
                                            } else {
                                                Brush.linearGradient(
                                                    listOf(
                                                        Color.White.copy(alpha = 0.10f),
                                                        Color.White.copy(alpha = 0.045f),
                                                    )
                                                )
                                            }
                                        )
                                        .border(0.75.dp, qPillBorder, cardShape)
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(50.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(qPillBg)
                                            .border(0.75.dp, qPillBorder, RoundedCornerShape(12.dp))
                                            .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onTogglePlay),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (curSong.coverUrl.isNotBlank()) {
                                            CarCoverImage(
                                                url = curSong.coverUrl,
                                                decodeSizeDp = 100.dp,
                                                contentDescription = curSong.title,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            Icon(
                                                Icons.Rounded.Album,
                                                contentDescription = null,
                                                tint = qInkMuted,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.52f))
                                                .border(0.75.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                                contentDescription = if (playback.isPlaying) "暂停" else "播放",
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text(
                                            text = curSong.title,
                                            color = qInkPrimary,
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = curSong.artists.ifBlank { "未知歌手" },
                                            color = qInkSecondary,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        NowPlayingQualityRouteBadges(
                                            quality = shownQuality,
                                            decision = playback.spatialDecision,
                                            isBypassAudition = playback.isSpatialBypassAudition,
                                            onOpenQualityPicker = onOpenQualityPicker,
                                            onOpenSpatial = onOpenSpatial,
                                        )
                                    }

                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = null,
                                        tint = if (playback.isPlaying) Color(0xFFE11D48) else qInkMuted,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "接下来播放",
                                color = qInkMuted,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (playback.preloadedNextSongTitle.isNotBlank()) {
                                Text(
                                    text = "下首：${playback.preloadedNextSongTitle}",
                                    color = qAccentSkyText,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .padding(start = 12.dp),
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        ) {
                            QueuePanel(
                                playback = playback,
                                favoriteSongMids = favoriteSongMids,
                                onSelectIndex = onSelectIndex,
                                onToggleFavorite = onToggleFavorite,
                                onAddToPlaylist = onAddToPlaylist,
                                onRemoveAt = onRemoveAt,
                                onClose = pullScope.dismissAnimated,
                                showHeader = false,
                                contentPadding = 0.dp,
                                bottomPadding = 16.dp,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---- YesPlayMusic 图 2 整屏封面主色沉浸式「正在播放」舞台 --------------------

@Composable
internal fun AppleNowPlayingStage(
    ui: CarUiState,
    playback: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgressState>,
    lyricIndexFlow: StateFlow<Int>,
    ambientColorState: State<Color>,
    preferredQuality: AudioQuality,
    nowPlayingTheme: NowPlayingTheme,
    displayMode: NowPlayingDisplayMode,
    lyricBlurEnabled: Boolean,
    isLiked: Boolean,
    favoriteSongMids: Set<String>,
    sheetOffsetY: Animatable<Float, AnimationVector1D>,
    stageHeightPx: Float,
    onClose: () -> Unit,
    onDismissBySwipe: (Float) -> Unit,
    onSelectTheme: (NowPlayingTheme) -> Unit,
    onSelectDisplayMode: (NowPlayingDisplayMode) -> Unit,
    onToggleLyricBlur: (Boolean) -> Unit,
    onOpenQualityPicker: () -> Unit,
    onOpenSpatial: () -> Unit,
    onOpenAlbum: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleSongFavorite: (Song) -> Unit,
    onAddSongToPlaylist: (Song) -> Unit,
    onRemoveQueueAt: (Int) -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onLoadSimilarSongs: (Song, Boolean) -> Unit,
    onLoadComments: (Song, Boolean) -> Unit,
    onPlaySimilarSong: (Int) -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleRepeat: () -> Unit,
    isEmbeddedHome: Boolean = false,
    disableVerticalSwipeTrack: Boolean = false,
    externalPullDownDismissModifier: Modifier? = null,
    leftRailClearance: Dp = 0.dp,
    isWideHostScreen: Boolean = true,
    isDrawerOpen: Boolean = false,
    onOpenHomeDrawer: (() -> Unit)? = null,
    onOpenCommentsSheet: (() -> Unit)? = null,
    onOpenSimilarSheet: (() -> Unit)? = null,
    onOpenQueueSheet: (() -> Unit)? = null,
    onQuickStartRadio: (() -> Unit)? = null,
) {
    val song = playback.currentSong
    val stageBgOverride = LocalStageBackgroundOverride.current
    val appSpec = currentAppThemeSpec
    val sp = currentStagePalette
    val isLight = sp.isLight
    val stageBtnBg = if (isLight) sp.pillBg else Color.Black.copy(alpha = 0.28f)
    val stageBtnActiveBg = if (isLight) sp.pillBgStrong else Color.White.copy(alpha = 0.24f)
    val stageBtnBorder = if (isLight) sp.pillBorder else Color.White.copy(alpha = 0.16f)
    var showThemePicker by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(NowPlayingTab.PLAYING) }
    var isPullingDown by remember { mutableStateOf(false) }
    val dragScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val dismissThresholdPct = LocalSheetDismissThresholdPct.current
    val latestDismissPct by rememberUpdatedState(dismissThresholdPct)
    val dismissDistancePx = SheetPullDismissConfig.distanceThresholdPx(stageHeightPx, density, dismissThresholdPct)
    val latestOnDismissBySwipe by rememberUpdatedState(onDismissBySwipe)
    val allowVerticalSwipeTrack = isEmbeddedHome && !disableVerticalSwipeTrack && ui.verticalSwipeTrackEnabled

    // 可复用的 1:1 跟手下拉关闭修饰符：
    // - 只要由压屏窗托管（独立全屏播放舞台或桌面卡片压屏窗），均启用 1:1 跟手下拉关闭并禁用下拉上一首；
    // - 仅非压屏窗常驻首页时置为空 Modifier，把竖直滑动让给上下滑切歌。
    val pullDownDismissModifier = when {
        externalPullDownDismissModifier != null -> externalPullDownDismissModifier
        isEmbeddedHome -> Modifier
        else -> Modifier.pointerInput(stageHeightPx, dismissThresholdPct) {
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val startAbsX = down.position.x
            val startAbsY = down.position.y + sheetOffsetY.value
            var lastAbsY = startAbsY
            val velocityTracker = VelocityTracker()
            velocityTracker.addPosition(down.uptimeMillis, Offset(startAbsX, startAbsY))
            var draggingDown = false
            var crossedHint = false

            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val curAbsX = change.position.x
                val curAbsY = change.position.y + sheetOffsetY.value

                if (!change.pressed) {
                    if (draggingDown) {
                        change.consume()
                        isPullingDown = false
                        val vy = velocityTracker.calculateVelocity().y
                        val offset = sheetOffsetY.value
                        val shouldDismiss = SheetPullDismissConfig.shouldDismiss(
                            offsetPx = offset,
                            velocityYPxPerSec = vy,
                            viewportHeightPx = stageHeightPx,
                            density = density,
                            pct = latestDismissPct,
                        )
                        if (shouldDismiss) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            latestOnDismissBySwipe(vy)
                        } else {
                            dragScope.launch {
                                sheetOffsetY.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(dampingRatio = 0.84f, stiffness = 460f),
                                    initialVelocity = vy,
                                )
                            }
                        }
                    }
                    break
                }

                val totalDx = curAbsX - startAbsX
                val totalDy = curAbsY - startAbsY

                if (!draggingDown) {
                    // 仅当明确竖直下拉（超过 touchSlop 且以垂直方向为主）才抢断，轻点与水平操作完全放行给子按钮
                    if (totalDy > touchSlop && totalDy > abs(totalDx) * 1.15f) {
                        draggingDown = true
                        isPullingDown = true
                        crossedHint = false
                        dragScope.launch { sheetOffsetY.stop() }
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, Offset(curAbsX, curAbsY))
                        val deltaY = curAbsY - lastAbsY
                        lastAbsY = curAbsY
                        val next = (sheetOffsetY.value + deltaY).coerceIn(0f, stageHeightPx)
                        dragScope.launch { sheetOffsetY.snapTo(next) }
                    } else if (abs(totalDx) > touchSlop * 1.3f && abs(totalDx) > abs(totalDy)) {
                        // 明显是水平手势，放弃本次监听
                        break
                    }
                } else {
                    val deltaY = curAbsY - lastAbsY
                    lastAbsY = curAbsY
                    change.consume()
                    velocityTracker.addPosition(change.uptimeMillis, Offset(curAbsX, curAbsY))
                    val current = sheetOffsetY.value
                    val next = if (current + deltaY >= 0f) {
                        (current + deltaY).coerceAtMost(stageHeightPx)
                    } else {
                        (current + deltaY * 0.16f).coerceAtLeast(-28f)
                    }
                    if (!crossedHint && next >= dismissDistancePx) {
                        crossedHint = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } else if (crossedHint && next < dismissDistancePx * 0.8f) {
                        crossedHint = false
                    }
                    dragScope.launch { sheetOffsetY.snapTo(next) }
                }
            }
        }
    }
    }

    val grabberWidth by animateDpAsState(
        targetValue = if (isPullingDown) 66.dp else 46.dp,
        animationSpec = CarMotion.enterTween(160),
        label = "stageGrabberWidth",
    )
    val grabberColor by animateColorAsState(
        targetValue = if (isPullingDown) sp.grabberActive else sp.grabberIdle,
        animationSpec = CarMotion.enterTween(160),
        label = "stageGrabberColor",
    )

    // 切到「相似歌曲」或「评论」Tab 时自动按需懒加载当前曲目数据
    LaunchedEffect(activeTab, song?.mid) {
        if (song != null) {
            when (activeTab) {
                NowPlayingTab.SIMILAR -> onLoadSimilarSongs(song, false)
                NowPlayingTab.COMMENTS -> onLoadComments(song, false)
                else -> Unit
            }
        }
    }

    // 非经典主题下，无论处于歌词/评论/播放队列/相似歌曲，全程保持当前主题画布、底栏与工具胶囊一致
    val useCustomFullCanvas = nowPlayingTheme != NowPlayingTheme.CLASSIC_STAGE
    val coverScale by animateFloatAsState(
        targetValue = if (useCustomFullCanvas || playback.isPlaying) 1.0f else 0.92f,
        animationSpec = CarMotion.enterTween(360),
        label = "stageCoverScale",
    )
    val coverTilt by animateFloatAsState(
        targetValue = if (!useCustomFullCanvas && playback.isPlaying) 4.2f else 0f,
        animationSpec = CarMotion.enterTween(420),
        label = "stageCoverTilt",
    )
    val stagePullCornerDp = 28.dp
    // 四角对称圆角 + 底部延伸 28dp 藏于视口外：让 Skia 走原生 Analytic RRect 硬件裁剪，彻底消除大尺寸非对称圆角 StencilAttachment
    val stagePullClipShape = remember { RoundedCornerShape(stagePullCornerDp) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isEmbeddedHome) {
                    Modifier
                } else {
                    Modifier
                        .layout { measurable, constraints ->
                            val bleedPx = stagePullCornerDp.roundToPx()
                            val expandedH = constraints.maxHeight + bleedPx
                            val placeable = measurable.measure(
                                constraints.copy(minHeight = expandedH, maxHeight = expandedH),
                            )
                            layout(placeable.width, constraints.maxHeight) {
                                placeable.place(0, 0)
                            }
                        }
                        .graphicsLayer {
                            translationY = sheetOffsetY.value
                            if (sheetOffsetY.value > 2f) {
                                shape = stagePullClipShape
                                clip = true
                            }
                        }
                        .drawBehind {
                            // 向上轻微阻尼过拉（≤28px）时的底缘兜底色，确保无透底缝隙
                            val bleedFallback = when (stageBgOverride) {
                                StageBackgroundOverride.FIXED_DARK -> DesktopFixedDarkColor
                                StageBackgroundOverride.FIXED_LIGHT -> DesktopFixedLightColor
                                StageBackgroundOverride.NONE -> if (isLight) appSpec.backdropBase else Color(0xFF090A0F)
                            }
                            drawRect(bleedFallback)
                        }
                }
            ),
    ) {
        if (!useCustomFullCanvas) {
            // 异步后台烘焙 256×160 HARDWARE 双纹理交叉淡入：0 主线程光栅化阻塞，0 中间色 LRU 抖动
            CarStageBackdropLayer(
                darkStyle = StageBackdropStyle.CLASSIC_DARK,
                fallbackAmbientColor = ambientColorState.value,
                spec = appSpec,
                stageBgOverride = stageBgOverride,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (isEmbeddedHome) 0.dp else stagePullCornerDp),
        ) {
        if (useCustomFullCanvas) {
            AnimatedContent(
                targetState = nowPlayingTheme,
                transitionSpec = {
                    fadeIn(CarMotion.enterTween(220)) togetherWith fadeOut(CarMotion.exitTween(130))
                },
                label = "nowPlayingThemeCanvas",
                modifier = Modifier.fillMaxSize(),
            ) { theme ->
                when (theme) {
                    NowPlayingTheme.APPLE_FROSTED -> AppleFrostedStageContent(
                        ui = ui,
                        activeTab = activeTab,
                        onSelectTab = { activeTab = it },
                        displayMode = displayMode,
                        onSelectDisplayMode = onSelectDisplayMode,
                        playback = playback,
                        progressFlow = progressFlow,
                        lyricIndexFlow = lyricIndexFlow,
                        ambientColorState = ambientColorState,
                        preferredQuality = preferredQuality,
                        lyricBlurEnabled = lyricBlurEnabled,
                        isLiked = isLiked,
                        favoriteSongMids = favoriteSongMids,
                        pullDownDismissModifier = pullDownDismissModifier,
                        grabberWidth = grabberWidth,
                        grabberColor = grabberColor,
                        onClose = onClose,
                        onOpenThemePicker = { showThemePicker = true },
                        onOpenQualityPicker = onOpenQualityPicker,
                        onOpenSpatial = onOpenSpatial,
                        onOpenAlbum = onOpenAlbum,
                        onOpenArtist = onOpenArtist,
                        onAddToPlaylist = onAddToPlaylist,
                        onToggleFavorite = onToggleFavorite,
                        onToggleSongFavorite = onToggleSongFavorite,
                        onAddSongToPlaylist = onAddSongToPlaylist,
                        onRemoveQueueAt = onRemoveQueueAt,
                        onSelectQueueIndex = onSelectQueueIndex,
                        onRefreshComments = { song?.let { onLoadComments(it, true) } },
                        onPlaySimilarSong = onPlaySimilarSong,
                        onTogglePlay = onTogglePlay,
                        onPrev = onPrev,
                        onNext = onNext,
                        onSeek = onSeek,
                        onCycleRepeat = onCycleRepeat,
                        isEmbeddedHome = isEmbeddedHome,
                        disableVerticalSwipeTrack = disableVerticalSwipeTrack,
                        leftRailClearance = leftRailClearance,
                        onOpenHomeDrawer = onOpenHomeDrawer,
                    )

                    NowPlayingTheme.OCEAN_HORIZON -> OceanHorizonStageContent(
                        ui = ui,
                        activeTab = activeTab,
                        onSelectTab = { activeTab = it },
                        displayMode = displayMode,
                        onSelectDisplayMode = onSelectDisplayMode,
                        playback = playback,
                        progressFlow = progressFlow,
                        lyricIndexFlow = lyricIndexFlow,
                        ambientColorState = ambientColorState,
                        preferredQuality = preferredQuality,
                        lyricBlurEnabled = lyricBlurEnabled,
                        isLiked = isLiked,
                        favoriteSongMids = favoriteSongMids,
                        pullDownDismissModifier = pullDownDismissModifier,
                        grabberWidth = grabberWidth,
                        grabberColor = grabberColor,
                        onClose = onClose,
                        onOpenThemePicker = { showThemePicker = true },
                        onOpenQualityPicker = onOpenQualityPicker,
                        onOpenSpatial = onOpenSpatial,
                        onOpenAlbum = onOpenAlbum,
                        onOpenArtist = onOpenArtist,
                        onAddToPlaylist = onAddToPlaylist,
                        onToggleFavorite = onToggleFavorite,
                        onToggleSongFavorite = onToggleSongFavorite,
                        onAddSongToPlaylist = onAddSongToPlaylist,
                        onRemoveQueueAt = onRemoveQueueAt,
                        onSelectQueueIndex = onSelectQueueIndex,
                        onRefreshComments = { song?.let { onLoadComments(it, true) } },
                        onPlaySimilarSong = onPlaySimilarSong,
                        onTogglePlay = onTogglePlay,
                        onPrev = onPrev,
                        onNext = onNext,
                        onSeek = onSeek,
                        onCycleRepeat = onCycleRepeat,
                        isEmbeddedHome = isEmbeddedHome,
                        disableVerticalSwipeTrack = disableVerticalSwipeTrack,
                        leftRailClearance = leftRailClearance,
                        onOpenHomeDrawer = onOpenHomeDrawer,
                    )

                    NowPlayingTheme.SODA_CLEAN -> SodaMinimalHomeStage(
                        playback = playback,
                        progressFlow = progressFlow,
                        lyricIndexFlow = lyricIndexFlow,
                        ambientColorState = ambientColorState,
                        preferredQuality = preferredQuality,
                        displayMode = displayMode,
                        lyricBlurEnabled = lyricBlurEnabled,
                        isLiked = isLiked,
                        isWideScreen = isWideHostScreen,
                        isDrawerOpen = isDrawerOpen,
                        isEmbeddedHome = isEmbeddedHome,
                        verticalSwipeTrackEnabled = allowVerticalSwipeTrack,
                        leftRailClearance = leftRailClearance,
                        pullDownDismissModifier = pullDownDismissModifier,
                        onCloseStage = if (isEmbeddedHome) null else onClose,
                        onOpenDrawer = { onOpenHomeDrawer?.invoke() },
                        onOpenThemePicker = { showThemePicker = true },
                        onSelectDisplayMode = onSelectDisplayMode,
                        onOpenQualityPicker = onOpenQualityPicker,
                        onOpenSpatial = onOpenSpatial,
                        onOpenAlbum = onOpenAlbum,
                        onOpenArtist = onOpenArtist,
                        onToggleFavorite = onToggleFavorite,
                        onAddToPlaylist = onAddToPlaylist,
                        onOpenComments = { onOpenCommentsSheet?.invoke() },
                        onOpenSimilar = { onOpenSimilarSheet?.invoke() },
                        onOpenQueue = { onOpenQueueSheet?.invoke() },
                        onQuickStartRadio = { onQuickStartRadio?.invoke() },
                        onTogglePlay = onTogglePlay,
                        onPrev = onPrev,
                        onNext = onNext,
                        onSeek = onSeek,
                        onCycleRepeat = onCycleRepeat,
                        modifier = Modifier.fillMaxSize(),
                    )

                    NowPlayingTheme.COVER_FLOW_3D,
                    NowPlayingTheme.DARK_VINYL,
                    NowPlayingTheme.EXPRESSIVE_WAVE,
                    NowPlayingTheme.AIR_GALLERY -> NoLyricPlayerStage(
                        theme = theme,
                        playback = playback,
                        progressFlow = progressFlow,
                        ambientColorState = ambientColorState,
                        preferredQuality = preferredQuality,
                        isLiked = isLiked,
                        isWideHostScreen = isWideHostScreen,
                        isEmbeddedHome = isEmbeddedHome,
                        verticalSwipeTrackEnabled = allowVerticalSwipeTrack,
                        leftRailClearance = leftRailClearance,
                        pullDownDismissModifier = pullDownDismissModifier,
                        onCloseStage = if (isEmbeddedHome) null else onClose,
                        onOpenDrawer = { onOpenHomeDrawer?.invoke() },
                        onOpenThemePicker = { showThemePicker = true },
                        onOpenQualityPicker = onOpenQualityPicker,
                        onOpenSpatial = onOpenSpatial,
                        onOpenAlbum = onOpenAlbum,
                        onOpenArtist = onOpenArtist,
                        onToggleFavorite = onToggleFavorite,
                        onAddToPlaylist = onAddToPlaylist,
                        onOpenComments = { onOpenCommentsSheet?.invoke() },
                        onOpenSimilar = { onOpenSimilarSheet?.invoke() },
                        onOpenQueue = { onOpenQueueSheet?.invoke() },
                        onSelectQueueIndex = onSelectQueueIndex,
                        onQuickStartRadio = { onQuickStartRadio?.invoke() },
                        onTogglePlay = onTogglePlay,
                        onPrev = onPrev,
                        onNext = onNext,
                        onSeek = onSeek,
                        onCycleRepeat = onCycleRepeat,
                        modifier = Modifier.fillMaxSize(),
                    )

                    NowPlayingTheme.CLASSIC_STAGE -> Unit
                }
            }
        } else {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val stageMaxWidth = maxWidth
            val isVerticalStage = stageMaxWidth < 680.dp || stageMaxWidth < maxHeight * 0.98f
            val isMediumHorizontal = !isVerticalStage && stageMaxWidth < 1000.dp
            val stageDecision = playback.spatialDecision
            val stageSpatialOn = !playback.isSpatialBypassAudition &&
                stageDecision?.effectiveMode != SpatialSchemeMode.BYPASS &&
                (playback.activeSpatialLayout != SpatialLayout.OFF || playback.isNativeMultichannelSource)
            val stageSpatialDotColor: Color? = when {
                playback.isSpatialBypassAudition -> CarColors.VipGold
                stageSpatialOn -> CarColors.AccentGreen
                else -> null
            }
            val switchDisplayMode: (NowPlayingDisplayMode) -> Unit = { target ->
                onSelectDisplayMode(target)
                if (activeTab != NowPlayingTab.PLAYING) {
                    activeTab = NowPlayingTab.PLAYING
                }
            }
            if (isVerticalStage) {
                // 小窗口 / 手机竖屏专属「经典倾斜」双模式布局：支持「专辑模式（超大倾斜封面主角）」与「歌词模式（全屏大歌词）」一键切换
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(LocalStageTopSafeInsets.current)
                        .padding(start = 16.dp + leftRailClearance, end = 16.dp, top = 6.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 顶部下拉把手（嵌入汽水首页时隐藏） + 严格 36dp 左右对称顶栏
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(pullDownDismissModifier),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        if (!isEmbeddedHome) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(14.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = onClose,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(grabberWidth)
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .background(grabberColor),
                                )
                            }
                        } else {
                            Spacer(Modifier.height(4.dp))
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(PlayerChromeTokens.TopControlHeight),
                        ) {
                            if (isEmbeddedHome && onOpenHomeDrawer != null) {
                                EmbeddedHomeExplorePill(
                                    isRadioMode = playback.isRadioMode,
                                    compact = true,
                                    onClick = onOpenHomeDrawer,
                                    modifier = Modifier.align(Alignment.CenterStart),
                                )
                            } else if (!isEmbeddedHome) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .size(PlayerChromeTokens.TopControlHeight)
                                        .clip(CircleShape)
                                        .background(stageBtnBg)
                                        .border(0.75.dp, stageBtnBorder, CircleShape)
                                        .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onClose),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "收起全屏", tint = sp.inkPrimary, modifier = Modifier.size(20.dp))
                                }
                            }
                            NowPlayingDisplayModeSwitch(
                                mode = displayMode,
                                onSelect = switchDisplayMode,
                                compact = true,
                                modifier = Modifier.align(Alignment.Center),
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .size(PlayerChromeTokens.TopControlHeight)
                                    .clip(CircleShape)
                                    .background(stageBtnBg)
                                    .border(0.75.dp, stageBtnBorder, CircleShape)
                                    .tactileClickable(pressedScale = 0.90f, haptic = true) { showThemePicker = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Palette, contentDescription = "切换播放页主题", tint = sp.inkPrimary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    // 主舞台内容：4 段丝滑切换（专辑 ↔ 歌词平滑淡切，不干扰全屏下拉返回手势）
                    AnimatedContent(
                        targetState = activeTab to displayMode,
                        transitionSpec = {
                            fadeIn(CarMotion.enterTween(180)) togetherWith fadeOut(CarMotion.exitTween(110))
                        },
                        label = "classicCompactBody",
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) { (tab, mode) ->
                        when (tab) {
                            NowPlayingTab.PLAYING -> if (mode == NowPlayingDisplayMode.ALBUM) {
                                // 1/3 小屏 / 手机竖屏「经典倾斜 · 专辑页」：居中纯享超大微倾封面主角（支持上滑下一首 / 下拉上一首）
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AlbumVerticalSwipeContainer(
                                        enabled = allowVerticalSwipeTrack,
                                        hasQueue = playback.queue.isNotEmpty(),
                                        onPrev = onPrev,
                                        onNext = onNext,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .then(pullDownDismissModifier),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxHeight(0.90f)
                                                .widthIn(max = 296.dp)
                                                .aspectRatio(1f)
                                                .graphicsLayer {
                                                    scaleX = coverScale
                                                    scaleY = coverScale
                                                    rotationZ = coverTilt * 0.92f
                                                    shadowElevation = if (isLight) 16f else 30f
                                                    shape = RoundedCornerShape(22.dp)
                                                    clip = true
                                                }
                                                .background(if (isLight) appSpec.coverPlaceholderBg else Color.Black.copy(alpha = 0.35f))
                                                .border(1.dp, stageBtnBorder, RoundedCornerShape(22.dp)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            val cover = song?.coverUrl.orEmpty()
                                            if (cover.isNotBlank()) {
                                                CarCoverImage(
                                                    url = cover,
                                                    decodeSizeDp = 320.dp,
                                                    contentDescription = song?.title,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            } else {
                                                Icon(Icons.Rounded.Album, contentDescription = null, tint = sp.inkMuted, modifier = Modifier.size(74.dp))
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Text(
                                                text = song?.title ?: "未选择歌曲",
                                                color = sp.inkPrimary,
                                                fontSize = 19.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            NowPlayingArtistAlbumText(
                                                song = song,
                                                onOpenArtist = onOpenArtist,
                                                onOpenAlbum = onOpenAlbum,
                                                fontSize = 12.5.sp,
                                                emptyPlaceholder = "请先挑选歌曲播放",
                                            )
                                            NowPlayingQualityRouteBadges(
                                                quality = playback.activeQuality ?: preferredQuality,
                                                decision = playback.spatialDecision,
                                                isBypassAudition = playback.isSpatialBypassAudition,
                                                onOpenQualityPicker = onOpenQualityPicker,
                                                onOpenSpatial = onOpenSpatial,
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Box(
                                                modifier = Modifier
                                                    .size(PlayerChromeTokens.CardActionSize)
                                                    .clip(CircleShape)
                                                    .background(stageBtnBg)
                                                    .border(0.75.dp, stageBtnBorder, CircleShape)
                                                    .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onToggleFavorite),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                                    contentDescription = "喜欢",
                                                    tint = if (isLiked) Color(0xFFFB7185) else sp.inkPrimary,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                            if (song != null) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(PlayerChromeTokens.CardActionSize)
                                                        .clip(CircleShape)
                                                        .background(stageBtnBg)
                                                        .border(0.75.dp, stageBtnBorder, CircleShape)
                                                        .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onAddToPlaylist),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = "收藏到歌单", tint = sp.inkPrimary, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                // 1/3 小屏 / 手机竖屏「经典倾斜 · 歌词页」：极简紧凑曲目头卡（点封面回专辑）+ 满屏大歌词
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(pullDownDismissModifier),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(52.dp)
                                                .graphicsLayer {
                                                    scaleX = coverScale
                                                    scaleY = coverScale
                                                    rotationZ = coverTilt * 0.7f
                                                    shadowElevation = if (isLight) 10f else 18f
                                                    shape = RoundedCornerShape(11.dp)
                                                    clip = true
                                                }
                                                .background(if (isLight) appSpec.coverPlaceholderBg else Color.Black.copy(alpha = 0.35f))
                                                .border(0.75.dp, stageBtnBorder, RoundedCornerShape(11.dp))
                                                .tactileClickable(pressedScale = 0.94f, haptic = true) {
                                                    onSelectDisplayMode(NowPlayingDisplayMode.ALBUM)
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            val cover = song?.coverUrl.orEmpty()
                                            if (cover.isNotBlank()) {
                                                CarCoverImage(
                                                    url = cover,
                                                    decodeSizeDp = 96.dp,
                                                    contentDescription = song?.title,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            } else {
                                                Icon(Icons.Rounded.Album, contentDescription = null, tint = sp.inkMuted, modifier = Modifier.size(24.dp))
                                            }
                                        }

                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Text(
                                                text = song?.title ?: "未选择歌曲",
                                                color = sp.inkPrimary,
                                                fontSize = 17.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            NowPlayingArtistAlbumText(
                                                song = song,
                                                onOpenArtist = onOpenArtist,
                                                onOpenAlbum = onOpenAlbum,
                                                fontSize = 12.sp,
                                                emptyPlaceholder = "请先挑选歌曲播放",
                                            )
                                            NowPlayingQualityRouteBadges(
                                                quality = playback.activeQuality ?: preferredQuality,
                                                decision = playback.spatialDecision,
                                                isBypassAudition = playback.isSpatialBypassAudition,
                                                onOpenQualityPicker = onOpenQualityPicker,
                                                onOpenSpatial = onOpenSpatial,
                                            )
                                        }

                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Box(
                                                modifier = Modifier
                                                    .size(PlayerChromeTokens.CardActionSize)
                                                    .clip(CircleShape)
                                                    .background(stageBtnBg)
                                                    .border(0.75.dp, stageBtnBorder, CircleShape)
                                                    .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onToggleFavorite),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                                    contentDescription = "喜欢",
                                                    tint = if (isLiked) Color(0xFFFB7185) else sp.inkPrimary,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                            if (song != null) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(PlayerChromeTokens.CardActionSize)
                                                        .clip(CircleShape)
                                                        .background(stageBtnBg)
                                                        .border(0.75.dp, stageBtnBorder, CircleShape)
                                                        .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onAddToPlaylist),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = "收藏到歌单", tint = sp.inkPrimary, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }

                                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                        YesPlayBigLyricsView(
                                            lyrics = playback.lyrics,
                                            lyricIndexFlow = lyricIndexFlow,
                                            onSeekToLine = onSeek,
                                            compact = true,
                                            enableDepthBlur = lyricBlurEnabled,
                                        )
                                    }
                                }
                            }

                            NowPlayingTab.COMMENTS -> {
                                StageCommentsPane(
                                    comments = ui.songComments,
                                    isLoading = ui.isLoadingComments,
                                    error = ui.commentsError,
                                    onRefresh = { song?.let { onLoadComments(it, true) } },
                                    horizontalPadding = 0.dp,
                                )
                            }

                            NowPlayingTab.QUEUE -> {
                                QueuePanel(
                                    playback = playback,
                                    favoriteSongMids = favoriteSongMids,
                                    onSelectIndex = onSelectQueueIndex,
                                    onToggleFavorite = onToggleSongFavorite,
                                    onAddToPlaylist = onAddSongToPlaylist,
                                    onRemoveAt = onRemoveQueueAt,
                                    onClose = { activeTab = NowPlayingTab.PLAYING },
                                    showHeader = false,
                                    contentPadding = 0.dp,
                                    bottomPadding = 12.dp,
                                )
                            }

                            NowPlayingTab.SIMILAR -> {
                                StageSimilarSongsPane(
                                    songs = ui.similarSongs,
                                    isLoading = ui.isLoadingSimilarSongs,
                                    error = ui.similarSongsError,
                                    currentSongMid = song?.mid,
                                    isPlaying = playback.isPlaying,
                                    favoriteSongMids = favoriteSongMids,
                                    onPlaySong = onPlaySimilarSong,
                                    onToggleFavorite = onToggleSongFavorite,
                                    onAddToPlaylist = onAddSongToPlaylist,
                                    horizontalPadding = 0.dp,
                                    bottomPadding = 12.dp,
                                )
                            }
                        }
                    }

                    // 底部小窗双层盲操区：上全宽 40dp 通透白雾玻璃进度条（14dp 圆角），下严格 50dp 等高 14dp 同圆角三块
                    val vDockH = PlayerChromeTokens.StageDockHeightCompact
                    val vDockR = PlayerChromeTokens.DockRadiusCompact
                    BlockProgressScrubber(
                        progressFlow = progressFlow,
                        fallbackDurationMs = playback.durationMs,
                        onSeek = onSeek,
                        trackColor = if (isLight) Color(0x0D0F172A) else Color.Black.copy(alpha = 0.34f),
                        fillColor = if (isLight) Color(0x2810B981) else Color.White.copy(alpha = 0.34f),
                        fillStartColor = if (isLight) Color(0x1210B981) else Color.White.copy(alpha = 0.14f),
                        borderColor = stageBtnBorder,
                        filledTextColor = sp.inkPrimary,
                        unfilledTextColor = sp.inkMuted,
                        height = PlayerChromeTokens.StageProgressHeightCompact,
                        cornerRadius = vDockR,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val modeActive = playback.repeatMode != RepeatMode.LIST
                        val modeIcon = when (playback.repeatMode) {
                            RepeatMode.LIST -> Icons.Rounded.Repeat
                            RepeatMode.SINGLE -> Icons.Rounded.RepeatOne
                            RepeatMode.SHUFFLE -> Icons.Rounded.Shuffle
                        }
                        StageCircleButton(
                            bg = if (modeActive) stageBtnActiveBg else stageBtnBg,
                            size = vDockH,
                            cornerRadius = vDockR,
                            onClick = onCycleRepeat,
                        ) {
                            Icon(modeIcon, contentDescription = playback.repeatMode.label, tint = if (modeActive) sp.inkPrimary else sp.inkSecondary, modifier = Modifier.size(20.dp))
                        }

                        // 居中高对比三连主控（50dp 等高 14dp 同圆角，内按钮 10dp 同心圆角）
                        LabeledTransportCapsule(
                            isPlaying = playback.isPlaying,
                            isLoading = playback.isLoading,
                            onPrev = onPrev,
                            onTogglePlay = onTogglePlay,
                            onNext = onNext,
                            containerColor = sp.playBtnBg,
                            contentColor = sp.playBtnFg,
                            height = vDockH,
                            cornerRadius = vDockR,
                            adaptiveWidth = true,
                            showSideLabels = false,
                            compact = true,
                            shadowElevation = if (isLight) 0.dp else 10.dp,
                            modifier = Modifier.weight(1f),
                        )

                        // 播放主控右侧统一换为「播放列表」（与海平沉浸 / 首页统一心智；点击在播放页原地切换队列）
                        val queueActive = activeTab == NowPlayingTab.QUEUE
                        StageCircleButton(
                            bg = if (queueActive) stageBtnActiveBg else stageBtnBg,
                            size = vDockH,
                            cornerRadius = vDockR,
                            onClick = { activeTab = if (queueActive) NowPlayingTab.PLAYING else NowPlayingTab.QUEUE },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = "播放列表",
                                tint = sp.inkPrimary,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    }

                    // 最底部居中 44dp 悬浮玻璃胶囊：收纳「正在播放 / 全景声 / 评论 / 相似」（与苹果磨砂 / 海平沉浸竖屏统一）
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Row(
                            modifier = Modifier
                                .height(PlayerChromeTokens.SideRailWidth)
                                .clip(RoundedCornerShape(999.dp))
                                .background(stageBtnBg)
                                .border(0.75.dp, stageBtnBorder, RoundedCornerShape(999.dp))
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ThemeVerticalCapsuleIcon(
                                icon = Icons.Rounded.FormatQuote,
                                contentDescription = "正在播放",
                                selected = activeTab == NowPlayingTab.PLAYING,
                                onClick = { activeTab = NowPlayingTab.PLAYING },
                            )
                            ThemeVerticalCapsuleIcon(
                                icon = Icons.Rounded.SurroundSound,
                                contentDescription = "座舱全景声",
                                statusDotColor = stageSpatialDotColor,
                                onClick = onOpenSpatial,
                            )
                            ThemeVerticalCapsuleIcon(
                                icon = Icons.Rounded.ChatBubbleOutline,
                                contentDescription = "热评",
                                selected = activeTab == NowPlayingTab.COMMENTS,
                                onClick = { activeTab = if (activeTab == NowPlayingTab.COMMENTS) NowPlayingTab.PLAYING else NowPlayingTab.COMMENTS },
                            )
                            ThemeVerticalCapsuleIcon(
                                icon = Icons.Rounded.AutoAwesome,
                                contentDescription = "相似歌曲",
                                selected = activeTab == NowPlayingTab.SIMILAR,
                                onClick = { activeTab = if (activeTab == NowPlayingTab.SIMILAR) NowPlayingTab.PLAYING else NowPlayingTab.SIMILAR },
                            )
                        }
                    }
                }
            } else {
        val hStagePad = if (isMediumHorizontal) 22.dp else 32.dp
        val shownQuality = playback.activeQuality ?: preferredQuality
        val decision = playback.spatialDecision

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(LocalStageTopSafeInsets.current)
                .padding(
                    start = hStagePad + leftRailClearance,
                    end = hStagePad,
                    top = 8.dp,
                    bottom = if (isMediumHorizontal) 14.dp else 18.dp,
                ),
        ) {
            // 顶部整条下拉返回手势感应区（嵌入汽水首页时隐藏下拉把手与收起钮，仅保留右上切皮肤按钮）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(pullDownDismissModifier),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!isEmbeddedHome) {
                    // 顶部极简下拉把手（轻点亦可收起，向下拖拉 1:1 跟手关闭）
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(18.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onClose,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(grabberWidth)
                                .height(4.5.dp)
                                .clip(CircleShape)
                                .background(grabberColor),
                        )
                    }

                    Spacer(Modifier.height(4.dp))
                } else {
                    Spacer(Modifier.height(8.dp))
                }

                val topCollapseBtn: @Composable (Modifier) -> Unit = { colMod ->
                    if (!isEmbeddedHome) {
                        Box(
                            modifier = colMod
                                .size(PlayerChromeTokens.TopControlHeight)
                                .clip(CircleShape)
                                .background(stageBtnBg)
                                .border(0.75.dp, stageBtnBorder, CircleShape)
                                .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onClose),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "收起全屏",
                                tint = sp.inkPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else if (onOpenHomeDrawer != null) {
                        EmbeddedHomeExplorePill(
                            isRadioMode = playback.isRadioMode,
                            compact = false,
                            onClick = onOpenHomeDrawer,
                            modifier = colMod,
                        )
                    } else {
                        Spacer(colMod.width(1.dp))
                    }
                }

                val expandedEmbeddedTop = isEmbeddedHome && LocalEmbeddedHomeNavConfig.current.expandTopMenu
                val topRightBtnSize = if (expandedEmbeddedTop) 42.dp else PlayerChromeTokens.TopControlHeight
                val topRightActions: @Composable (Modifier) -> Unit = { actMod ->
                    Row(
                        modifier = actMod,
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // 横屏大屏已常驻「左超大同步歌词 + 右大封面」双栏，取消多余的纯歌词模式切换
                        Box(
                            modifier = Modifier
                                .size(topRightBtnSize)
                                .clip(CircleShape)
                                .background(stageBtnBg)
                                .border(0.75.dp, stageBtnBorder, CircleShape)
                                .tactileClickable(pressedScale = 0.90f, haptic = true) { showThemePicker = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Palette,
                                contentDescription = "切换播放页主题",
                                tint = sp.inkPrimary,
                                modifier = Modifier.size(if (expandedEmbeddedTop) 19.dp else 18.dp),
                            )
                        }
                    }
                }

                // 极简统一顶栏（播放器最大屏自动兼容 42dp 展开完整菜单，其余档位保持 36dp）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = topRightBtnSize),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    topCollapseBtn(Modifier)
                    topRightActions(Modifier)
                }
            }

            Spacer(Modifier.height(if (isMediumHorizontal) 10.dp else 16.dp))

            // 主舞台内容：横屏大屏固定「左超大歌词 + 右微倾斜封面」双栏并与队列/热评/相似丝滑淡切（取消大屏纯歌词模式）
            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    fadeIn(CarMotion.enterTween(200)) togetherWith fadeOut(CarMotion.exitTween(120))
                },
                label = "nowPlayingStageBody",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { tab ->
                when (tab) {
                    NowPlayingTab.PLAYING -> {
                        // 横屏「经典倾斜」：左超大加粗歌词 + 右超大微倾斜专辑封面
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isMediumHorizontal) 22.dp else 36.dp),
                        ) {
                            // 左侧：来源眉标 + 歌名/歌手 + 左对齐超大同步歌词
                            Column(
                                modifier = Modifier
                                    .weight(0.56f)
                                    .fillMaxHeight()
                                    .padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = song?.title ?: "未选择歌曲",
                                        color = sp.inkPrimary,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = (-0.3).sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    NowPlayingArtistAlbumText(
                                        song = song,
                                        onOpenArtist = onOpenArtist,
                                        onOpenAlbum = onOpenAlbum,
                                        fontSize = 13.sp,
                                        emptyPlaceholder = "请先挑选歌曲播放",
                                    )
                                    NowPlayingQualityRouteBadges(
                                        quality = shownQuality,
                                        decision = decision,
                                        isBypassAudition = playback.isSpatialBypassAudition,
                                        onOpenQualityPicker = onOpenQualityPicker,
                                        onOpenSpatial = onOpenSpatial,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Box(
                                        modifier = Modifier
                                            .width(26.dp)
                                            .height(1.5.dp)
                                            .background(sp.divider),
                                    )
                                }

                                Spacer(Modifier.height(12.dp))

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                ) {
                                    YesPlayBigLyricsView(
                                        lyrics = playback.lyrics,
                                        lyricIndexFlow = lyricIndexFlow,
                                        onSeekToLine = onSeek,
                                        compact = stageMaxWidth < 860.dp,
                                        enableDepthBlur = lyricBlurEnabled,
                                    )
                                }
                            }

                            // 右侧：超大微倾斜专辑封面（带深邃投影，支持上滑下一首 / 下拉上一首）
                            AlbumVerticalSwipeContainer(
                                enabled = allowVerticalSwipeTrack,
                                hasQueue = playback.queue.isNotEmpty(),
                                onPrev = onPrev,
                                onNext = onNext,
                                modifier = Modifier
                                    .weight(0.44f)
                                    .fillMaxHeight()
                                    .then(pullDownDismissModifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 410.dp)
                                        .fillMaxWidth(0.88f)
                                        .aspectRatio(1f)
                                        .graphicsLayer {
                                            scaleX = coverScale
                                            scaleY = coverScale
                                            rotationZ = coverTilt
                                            shadowElevation = if (isLight) 18f else 36f
                                            shape = RoundedCornerShape(24.dp)
                                            clip = true
                                        }
                                        .background(if (isLight) appSpec.coverPlaceholderBg else Color.Black.copy(alpha = 0.35f))
                                        .border(1.dp, stageBtnBorder, RoundedCornerShape(24.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AnimatedContent(
                                        targetState = song?.coverUrl.orEmpty(),
                                        transitionSpec = {
                                            fadeIn(CarMotion.enterTween(260)) togetherWith fadeOut(CarMotion.exitTween(140))
                                        },
                                        label = "stageTiltedCover",
                                    ) { cover ->
                                        if (cover.isNotBlank()) {
                                            CarCoverImage(
                                                url = cover,
                                                decodeSizeDp = 340.dp,
                                                contentDescription = song?.title,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            Icon(
                                                Icons.Rounded.Album,
                                                contentDescription = null,
                                                tint = sp.inkMuted,
                                                modifier = Modifier.size(96.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    NowPlayingTab.COMMENTS -> {
                        StageCommentsPane(
                            comments = ui.songComments,
                            isLoading = ui.isLoadingComments,
                            error = ui.commentsError,
                            onRefresh = { song?.let { onLoadComments(it, true) } },
                            horizontalPadding = if (isMediumHorizontal) 12.dp else 64.dp,
                        )
                    }

                    NowPlayingTab.QUEUE -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = if (isMediumHorizontal) 8.dp else 48.dp),
                        ) {
                            QueuePanel(
                                playback = playback,
                                favoriteSongMids = favoriteSongMids,
                                onSelectIndex = onSelectQueueIndex,
                                onToggleFavorite = onToggleSongFavorite,
                                onAddToPlaylist = onAddSongToPlaylist,
                                onRemoveAt = onRemoveQueueAt,
                                onClose = { activeTab = NowPlayingTab.PLAYING },
                            )
                        }
                    }

                    NowPlayingTab.SIMILAR -> {
                        StageSimilarSongsPane(
                            songs = ui.similarSongs,
                            isLoading = ui.isLoadingSimilarSongs,
                            error = ui.similarSongsError,
                            currentSongMid = song?.mid,
                            isPlaying = playback.isPlaying,
                            favoriteSongMids = favoriteSongMids,
                            onPlaySong = onPlaySimilarSong,
                            onToggleFavorite = onToggleSongFavorite,
                            onAddToPlaylist = onAddSongToPlaylist,
                            horizontalPadding = if (isMediumHorizontal) 12.dp else 64.dp,
                        )
                    }
                }
            }

            Spacer(Modifier.height(if (isMediumHorizontal) 10.dp else 14.dp))

            // 底部车机盲操播控岛：
            // [循环模式] + [上一首/播放/下一首] + [播放列表] + [实心进度条] + [喜欢 | 添加歌单] + [歌词 | 全景声 | 评论 | 相似]
            // 全面对齐苹果磨砂 / 海平沉浸三主题一致肌肉记忆
            val modeActive = playback.repeatMode != RepeatMode.LIST
            val modeIcon = when (playback.repeatMode) {
                RepeatMode.LIST -> Icons.Rounded.Repeat
                RepeatMode.SINGLE -> Icons.Rounded.RepeatOne
                RepeatMode.SHUFFLE -> Icons.Rounded.Shuffle
            }
            val queueActive = activeTab == NowPlayingTab.QUEUE
            val stageFavoriteCapsule: @Composable (Dp, Dp, Dp) -> Unit = { capH, capR, slotW ->
                val innerR = (capR - 4.dp).coerceAtLeast(8.dp)
                Surface(
                    shape = RoundedCornerShape(capR),
                    color = stageBtnBg,
                    border = BorderStroke(0.75.dp, stageBtnBorder),
                    modifier = Modifier.height(capH),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DockUtilitySlot(
                            width = slotW,
                            innerRadius = innerR,
                            onClick = onToggleFavorite,
                        ) {
                            Icon(
                                imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                                tint = if (isLiked) Color(0xFFFB7185) else sp.inkPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        if (song != null) {
                            DockUtilityHairline()
                            DockUtilitySlot(
                                width = slotW,
                                innerRadius = innerR,
                                onClick = onAddToPlaylist,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    contentDescription = "收藏到歌单",
                                    tint = sp.inkPrimary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
            val stageViewsCapsule: @Composable (Dp, Dp, Dp) -> Unit = { capH, capR, slotW ->
                val innerR = (capR - 4.dp).coerceAtLeast(8.dp)
                Surface(
                    shape = RoundedCornerShape(capR),
                    color = stageBtnBg,
                    border = BorderStroke(0.75.dp, stageBtnBorder),
                    modifier = Modifier.height(capH),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DockUtilitySlot(
                            width = slotW,
                            innerRadius = innerR,
                            active = activeTab == NowPlayingTab.PLAYING,
                            activeBg = stageBtnActiveBg,
                            onClick = { activeTab = NowPlayingTab.PLAYING },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FormatQuote,
                                contentDescription = "同步歌词",
                                tint = if (activeTab == NowPlayingTab.PLAYING) sp.inkPrimary else sp.inkSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        DockUtilityHairline()
                        DockUtilitySlot(
                            width = slotW,
                            innerRadius = innerR,
                            statusDotColor = stageSpatialDotColor,
                            onClick = onOpenSpatial,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SurroundSound,
                                contentDescription = "座舱全景声",
                                tint = sp.inkPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        DockUtilityHairline()
                        DockUtilitySlot(
                            width = slotW,
                            innerRadius = innerR,
                            active = activeTab == NowPlayingTab.COMMENTS,
                            activeBg = stageBtnActiveBg,
                            onClick = { activeTab = if (activeTab == NowPlayingTab.COMMENTS) NowPlayingTab.PLAYING else NowPlayingTab.COMMENTS },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChatBubbleOutline,
                                contentDescription = "热评",
                                tint = if (activeTab == NowPlayingTab.COMMENTS) sp.inkPrimary else sp.inkSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        DockUtilityHairline()
                        DockUtilitySlot(
                            width = slotW,
                            innerRadius = innerR,
                            active = activeTab == NowPlayingTab.SIMILAR,
                            activeBg = stageBtnActiveBg,
                            onClick = { activeTab = if (activeTab == NowPlayingTab.SIMILAR) NowPlayingTab.PLAYING else NowPlayingTab.SIMILAR },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = "相似歌曲",
                                tint = if (activeTab == NowPlayingTab.SIMILAR) sp.inkPrimary else sp.inkSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }

            if (isMediumHorizontal) {
                val mDockH = PlayerChromeTokens.DockHeightMedium
                val mDockR = PlayerChromeTokens.DockRadiusMedium
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BlockProgressScrubber(
                        progressFlow = progressFlow,
                        fallbackDurationMs = playback.durationMs,
                        onSeek = onSeek,
                        trackColor = if (isLight) Color(0x0D0F172A) else Color.Black.copy(alpha = 0.34f),
                        fillColor = if (isLight) Color(0x2810B981) else Color.White.copy(alpha = 0.34f),
                        fillStartColor = if (isLight) Color(0x1210B981) else Color.White.copy(alpha = 0.14f),
                        borderColor = stageBtnBorder,
                        filledTextColor = sp.inkPrimary,
                        unfilledTextColor = sp.inkMuted,
                        height = PlayerChromeTokens.StageProgressHeightCompact,
                        cornerRadius = mDockR,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StageCircleButton(
                            bg = if (modeActive) stageBtnActiveBg else stageBtnBg,
                            size = mDockH,
                            cornerRadius = mDockR,
                            onClick = onCycleRepeat,
                        ) {
                            Icon(
                                imageVector = modeIcon,
                                contentDescription = playback.repeatMode.label,
                                tint = if (modeActive) sp.inkPrimary else sp.inkSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }

                        LabeledTransportCapsule(
                            isPlaying = playback.isPlaying,
                            isLoading = playback.isLoading,
                            onPrev = onPrev,
                            onTogglePlay = onTogglePlay,
                            onNext = onNext,
                            containerColor = sp.playBtnBg,
                            contentColor = sp.playBtnFg,
                            height = mDockH,
                            cornerRadius = mDockR,
                            adaptiveWidth = true,
                            showSideLabels = false,
                            compact = true,
                            shadowElevation = if (isLight) 0.dp else 10.dp,
                            modifier = Modifier.weight(1f),
                        )

                        StageCircleButton(
                            bg = if (queueActive) stageBtnActiveBg else stageBtnBg,
                            size = mDockH,
                            cornerRadius = mDockR,
                            onClick = { activeTab = if (queueActive) NowPlayingTab.PLAYING else NowPlayingTab.QUEUE },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = "播放列表",
                                tint = sp.inkPrimary,
                                modifier = Modifier.size(21.dp),
                            )
                        }

                        stageFavoriteCapsule(mDockH, mDockR, 36.dp)
                        stageViewsCapsule(mDockH, mDockR, 36.dp)
                    }
                }
            } else {
                val stageDockH = PlayerChromeTokens.DockHeightWide
                val stageDockR = PlayerChromeTokens.DockRadiusWide
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 播放顺序置于上一首最左侧（对齐苹果磨砂 / 海平沉浸「顺序 → 上一首 → 播放 → 下一首 → 列表」标准 5 键）
                    StageCircleButton(
                        bg = if (modeActive) stageBtnActiveBg else stageBtnBg,
                        size = stageDockH,
                        cornerRadius = stageDockR,
                        onClick = onCycleRepeat,
                    ) {
                        Icon(
                            imageVector = modeIcon,
                            contentDescription = playback.repeatMode.label,
                            tint = if (modeActive) sp.inkPrimary else sp.inkSecondary,
                            modifier = Modifier.size(21.dp),
                        )
                    }

                    // 唯一高对比三连主控（56dp 等高 16dp 圆角）
                    LabeledTransportCapsule(
                        isPlaying = playback.isPlaying,
                        isLoading = playback.isLoading,
                        onPrev = onPrev,
                        onTogglePlay = onTogglePlay,
                        onNext = onNext,
                        containerColor = sp.playBtnBg,
                        contentColor = sp.playBtnFg,
                        height = stageDockH,
                        cornerRadius = stageDockR,
                        sideButtonWidth = 84.dp,
                        centerButtonWidth = 100.dp,
                        compact = false,
                        shadowElevation = if (isLight) 0.dp else 12.dp,
                    )

                    // 紧邻下一首右侧：56×56「播放列表」块（播放页原地切队列）
                    StageCircleButton(
                        bg = if (queueActive) stageBtnActiveBg else stageBtnBg,
                        size = stageDockH,
                        cornerRadius = stageDockR,
                        onClick = { activeTab = if (queueActive) NowPlayingTab.PLAYING else NowPlayingTab.QUEUE },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = "播放列表",
                            tint = sp.inkPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }

                    // 中：通透玻璃渐变进度条（与首页底栏同体系，56dp 等高 16dp 同圆角）
                    BlockProgressScrubber(
                        progressFlow = progressFlow,
                        fallbackDurationMs = playback.durationMs,
                        onSeek = onSeek,
                        trackColor = if (isLight) Color(0x0D0F172A) else Color.Black.copy(alpha = 0.34f),
                        fillColor = if (isLight) Color(0x2810B981) else Color.White.copy(alpha = 0.34f),
                        fillStartColor = if (isLight) Color(0x1210B981) else Color.White.copy(alpha = 0.14f),
                        borderColor = stageBtnBorder,
                        filledTextColor = sp.inkPrimary,
                        unfilledTextColor = sp.inkMuted,
                        height = stageDockH,
                        cornerRadius = stageDockR,
                        modifier = Modifier.weight(1f),
                    )

                    // 右 A：收藏操作双键胶囊（喜欢 | 添加歌单，置于歌词/全景声/评论/相似左侧）
                    stageFavoriteCapsule(stageDockH, stageDockR, 44.dp)

                    // 右 B：统一 4 键视图与声效胶囊（歌词 | 全景声 | 评论 | 相似，与另两套主题 100% 同步）
                    stageViewsCapsule(stageDockH, stageDockR, 44.dp)
                }
            }
        }
            }
        }
        }
        }
    }

    if (showThemePicker) {
        NowPlayingThemePickerDialog(
            currentTheme = nowPlayingTheme,
            lyricBlurEnabled = lyricBlurEnabled,
            onSelect = { chosen ->
                onSelectTheme(chosen)
            },
            onToggleLyricBlur = onToggleLyricBlur,
            onDismiss = { showThemePicker = false },
            useInWindowOverlay = false,
        )
    }
}

@Composable
private fun StageCircleButton(
    bg: Color,
    size: Dp = PlayerChromeTokens.StageDockHeightCompact,
    cornerRadius: Dp = PlayerChromeTokens.DockRadiusCompact,
    statusDotColor: Color? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val sp = currentStagePalette
    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = bg,
        border = BorderStroke(0.75.dp, sp.pillBorder),
        modifier = Modifier
            .size(size)
            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
            if (statusDotColor != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 7.dp, end = 7.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(statusDotColor),
                )
            }
        }
    }
}

/**
 * 经典倾斜「左对齐超大加粗同步歌词」组件：
 * 统一委托跨版本平滑光学景深内核 ThemeLyricsViewport，与苹果磨砂/海平沉浸共享零跳动拉焦体验
 * （兼容 Android 11 车机硬件模糊与 Android 12+ 连续 BlurEffect 过渡）。
 */
@Composable
private fun YesPlayBigLyricsView(
    lyrics: List<LyricLine>,
    lyricIndexFlow: StateFlow<Int>,
    onSeekToLine: (Long) -> Unit,
    compact: Boolean = false,
    immersiveFull: Boolean = false,
    enableDepthBlur: Boolean = false,
) {
    val sp = currentStagePalette
    ThemeLyricsViewport(
        lyrics = lyrics,
        lyricIndexFlow = lyricIndexFlow,
        onSeekToLine = onSeekToLine,
        activeColor = sp.inkPrimary,
        inactiveColor = if (sp.isLight) sp.lyricInactive else Color.White.copy(alpha = 0.42f),
        translationActiveColor = sp.lyricTransActive,
        translationInactiveColor = sp.lyricTransInactive,
        activeFontSize = when {
            immersiveFull -> 37.sp
            compact -> 24.sp
            else -> 31.sp
        },
        inactiveFontSize = when {
            immersiveFull -> 27.sp
            compact -> 18.sp
            else -> 23.sp
        },
        activeLineHeight = when {
            immersiveFull -> 48.sp
            compact -> 32.sp
            else -> 40.sp
        },
        inactiveLineHeight = when {
            immersiveFull -> 36.sp
            compact -> 24.sp
            else -> 30.sp
        },
        itemSpacing = if (compact) 16.dp else 22.dp,
        topPadding = if (compact) 14.dp else 32.dp,
        bottomPadding = if (compact) 52.dp else 112.dp,
        enableDepthBlur = enableDepthBlur,
        nearBlurRadius = if (compact) 2.0.dp else 2.5.dp,
        farBlurRadius = if (compact) 4.8.dp else 6.2.dp,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
internal fun StageCommentsPane(
    comments: List<SongComment>,
    isLoading: Boolean,
    error: String,
    onRefresh: () -> Unit,
    horizontalPadding: Dp = 64.dp,
    bottomPadding: Dp = 8.dp,
) {
    val cSpec = currentAppThemeSpec
    val cPrimary = if (cSpec.isLight) CarColors.TextPrimary else Color.White.copy(alpha = 0.94f)
    val cAuthor = if (cSpec.isLight) CarColors.TextPrimary else Color.White.copy(alpha = 0.88f)
    val cMuted = if (cSpec.isLight) CarColors.TextMuted else Color.White.copy(alpha = 0.55f)
    val cCardBg = if (cSpec.isLight) Color(0xFFF6F8FC) else Color.Black.copy(alpha = 0.24f)
    val cCardBorder = if (cSpec.isLight) cSpec.borderSubtle else Color.White.copy(alpha = 0.12f)
    val cAvatarBg = if (cSpec.isLight) cSpec.glassFill else Color.White.copy(alpha = 0.10f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = horizontalPadding),
    ) {
        when {
            isLoading -> CenteredLoading("正在加载歌曲热评…")
            error.isNotBlank() && comments.isEmpty() -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(error, color = cMuted, fontSize = 14.sp)
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (cSpec.isLight) cSpec.glassFillStrong else Color.White.copy(alpha = 0.16f),
                        modifier = Modifier
                            .height(34.dp)
                            .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onRefresh),
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                            Text("重试", color = cPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(comments, key = { it.id }) { c ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = cCardBg,
                            border = BorderStroke(0.75.dp, cCardBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(cAvatarBg),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (c.avatarUrl.isNotBlank()) {
                                        CarCoverImage(
                                            url = c.avatarUrl,
                                            decodeSizeDp = 36.dp,
                                            contentDescription = c.author,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Person, contentDescription = null, tint = cMuted, modifier = Modifier.size(18.dp))
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = c.author,
                                                color = cAuthor,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            if (c.isHot) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(CarColors.VipGold.copy(alpha = 0.22f))
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                ) {
                                                    Text("热评", color = CarColors.VipGold, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            if (c.timeText.isNotBlank()) {
                                                Text(c.timeText, color = cMuted, fontSize = 11.sp)
                                            }
                                        }
                                        if (c.praiseCount > 0) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Icon(Icons.Rounded.ThumbUp, contentDescription = null, tint = cMuted, modifier = Modifier.size(13.dp))
                                                Text(
                                                    text = "${c.praiseCount}",
                                                    style = CarType.TabularSmall.copy(color = cMuted, fontSize = 11.5.sp),
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = c.content,
                                        color = cPrimary,
                                        fontSize = 14.sp,
                                        lineHeight = 21.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StageSimilarSongsPane(
    songs: List<Song>,
    isLoading: Boolean,
    error: String,
    currentSongMid: String?,
    isPlaying: Boolean,
    favoriteSongMids: Set<String>,
    onPlaySong: (Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    horizontalPadding: Dp = 48.dp,
    bottomPadding: Dp = 24.dp,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = horizontalPadding),
    ) {
        when {
            isLoading -> CenteredLoading("正在发现风格相似的歌曲…")
            error.isNotBlank() && songs.isEmpty() -> CenteredMessage(error)
            else -> SongListView(
                songs = songs,
                currentSongMid = currentSongMid,
                isPlaying = isPlaying,
                favoriteSongMids = favoriteSongMids,
                showRank = false,
                onSongClick = onPlaySong,
                onToggleFavorite = onToggleFavorite,
                onPlayNext = null,
                onAddToPlaylist = onAddToPlaylist,
                bottomPadding = bottomPadding,
            )
        }
    }
}
