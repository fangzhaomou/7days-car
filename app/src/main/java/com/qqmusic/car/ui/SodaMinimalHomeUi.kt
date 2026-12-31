package com.qqmusic.car.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.CompositionLocalProvider
import com.qqmusic.car.ui.components.LocalPlaybackVisualActive
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.data.AudioQuality
import com.qqmusic.car.data.LyricLine
import com.qqmusic.car.data.SessionState
import com.qqmusic.car.data.Song
import com.qqmusic.car.data.SongComment
import com.qqmusic.car.player.PlaybackProgressState
import com.qqmusic.car.player.PlaybackUiState
import com.qqmusic.car.player.RepeatMode
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.SpatialSchemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 汽水极简 · 沉浸听歌首页舞台（支持宽屏 16:9 / 2/3 屏 / 半屏 / 1/3 小窗与手机竖屏）：
 * - 进入即纯净暗色听歌页，无厚重黑盒底栏、无抖音右侧竖列、无顶部杂乱频道 Tab；
 * - 主舞台支持单指上下滑动 1:1 跟手切上一首 / 下一首（严禁点击封面误切歌词，统一由右上角「专辑 · 歌词」切换）；
 * - 左侧抽屉展开时采用纯悬浮叠加方式，底层主播放舞台位置与比例 100% 稳如泰山不被挤压；
 * - 点击热评 / 相似 / 队列 / 全景声 / 歌手 / 专辑统一呼出全站无边框 100% 实底压屏窗。
 */
@Composable
internal fun SodaMinimalHomeStage(
    playback: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgressState>,
    lyricIndexFlow: StateFlow<Int>,
    ambientColorState: State<Color>,
    preferredQuality: AudioQuality,
    displayMode: NowPlayingDisplayMode,
    lyricBlurEnabled: Boolean,
    isLiked: Boolean,
    isWideScreen: Boolean,
    isDrawerOpen: Boolean,
    isEmbeddedHome: Boolean = true,
    verticalSwipeTrackEnabled: Boolean = true,
    leftRailClearance: Dp = 0.dp,
    pullDownDismissModifier: Modifier = Modifier,
    onCloseStage: (() -> Unit)? = null,
    onOpenDrawer: () -> Unit,
    onOpenThemePicker: () -> Unit,
    onSelectDisplayMode: (NowPlayingDisplayMode) -> Unit,
    onOpenQualityPicker: () -> Unit,
    onOpenSpatial: () -> Unit,
    onOpenAlbum: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenComments: () -> Unit,
    onOpenSimilar: () -> Unit,
    onOpenQueue: () -> Unit,
    onQuickStartRadio: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleRepeat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val song = playback.currentSong
    val shownQuality = playback.activeQuality ?: preferredQuality
    val decision = playback.spatialDecision
    val isBypass = decision?.effectiveMode == SpatialSchemeMode.BYPASS
    val spatialOn = !playback.isSpatialBypassAudition && !isBypass &&
        (playback.activeSpatialLayout != SpatialLayout.OFF || playback.isNativeMultichannelSource)
    val spatialDotColor: Color? = when {
        playback.isSpatialBypassAudition -> CarColors.VipGold
        spatialOn -> CarColors.AccentGreen
        else -> null
    }
    val repeatIcon = when (playback.repeatMode) {
        RepeatMode.LIST -> Icons.Rounded.Repeat
        RepeatMode.SINGLE -> Icons.Rounded.RepeatOne
        RepeatMode.SHUFFLE -> Icons.Rounded.Shuffle
    }
    val repeatActive = playback.repeatMode != RepeatMode.LIST

    // 1:1 竖向滑动切歌物理状态机（仅作用于主舞台封面/空余区域，绝不抢占歌词列表内部滚动）
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val swipeDragY = remember { Animatable(0f) }
    val triggerPx = with(density) { 82.dp.toPx() }
    val maxDragPx = with(density) { 148.dp.toPx() }
    val latestOnPrev by rememberUpdatedState(onPrev)
    val latestOnNext by rememberUpdatedState(onNext)
    val latestHasQueue by rememberUpdatedState(playback.queue.isNotEmpty())
    val nextThresholdHit by remember(triggerPx) { derivedStateOf { -swipeDragY.value >= triggerPx * 0.96f } }
    val prevThresholdHit by remember(triggerPx) { derivedStateOf { swipeDragY.value >= triggerPx * 0.96f } }

    val allowVerticalSwipeTrack = isEmbeddedHome && verticalSwipeTrackEnabled
    val verticalSwipeModifier = Modifier.pointerInput(triggerPx, maxDragPx, isDrawerOpen, isWideScreen, displayMode, allowVerticalSwipeTrack) {
        if (!allowVerticalSwipeTrack || isDrawerOpen) return@pointerInput
        // 窄屏纯歌词模式留给歌词列表自由滚屏，专辑模式与宽屏双栏舞台均支持上滑下一首 / 下拉上一首
        if (!isWideScreen && displayMode == NowPlayingDisplayMode.LYRICS) return@pointerInput
        val velocityTracker = VelocityTracker()
        var crossed = false
        detectVerticalDragGestures(
            onDragStart = {
                crossed = false
                velocityTracker.resetTracking()
                scope.launch { swipeDragY.stop() }
            },
            onVerticalDrag = { change, dragAmount ->
                if (!latestHasQueue) return@detectVerticalDragGestures
                change.consume()
                velocityTracker.addPosition(change.uptimeMillis, change.position)
                val raw = swipeDragY.value + dragAmount
                val damped = if (abs(raw) <= triggerPx) {
                    raw
                } else {
                    val sign = if (raw >= 0f) 1f else -1f
                    val extra = (abs(raw) - triggerPx) * 0.34f
                    sign * (triggerPx + extra).coerceAtMost(maxDragPx)
                }
                if (!crossed && abs(damped) >= triggerPx) {
                    crossed = true
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                } else if (crossed && abs(damped) < triggerPx * 0.78f) {
                    crossed = false
                }
                scope.launch { swipeDragY.snapTo(damped) }
            },
            onDragEnd = {
                val vy = velocityTracker.calculateVelocity().y
                val offset = swipeDragY.value
                val shouldSwitch = latestHasQueue && (
                    abs(offset) >= triggerPx ||
                        (abs(vy) >= 780f && abs(offset) >= triggerPx * 0.28f)
                    )
                if (shouldSwitch) {
                    val isNext = if (abs(offset) > 8f) offset < 0f else vy < 0f
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (isNext) latestOnNext() else latestOnPrev()
                    scope.launch {
                        val exitTarget = if (isNext) -maxDragPx * 0.85f else maxDragPx * 0.85f
                        swipeDragY.animateTo(exitTarget, tween(95, easing = CarMotion.EaseOut))
                        swipeDragY.snapTo(if (isNext) maxDragPx * 0.42f else -maxDragPx * 0.42f)
                        swipeDragY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 420f))
                    }
                } else {
                    scope.launch {
                        swipeDragY.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 460f), initialVelocity = vy)
                    }
                }
            },
            onDragCancel = {
                scope.launch {
                    swipeDragY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 460f))
                }
            },
        )
    }

    val stageBgOverride = LocalStageBackgroundOverride.current
    val sp = currentStagePalette
    val appSpec = currentAppThemeSpec
    Box(
        modifier = modifier.fillMaxSize(),
    ) {
        CarStageBackdropLayer(
            darkStyle = StageBackdropStyle.SODA_MINIMAL_DARK,
            fallbackAmbientColor = ambientColorState.value,
            spec = appSpec,
            stageBgOverride = stageBgOverride,
            modifier = Modifier.fillMaxSize(),
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(LocalStageTopSafeInsets.current)
                .padding(start = leftRailClearance),
        ) {
            val stageWidth = maxWidth
            val isWideStage = isWideScreen && stageWidth >= 660.dp
            val isCompactStage = stageWidth < 520.dp
            val hPad = when {
                isWideStage -> if (stageWidth >= 980.dp) 48.dp else 30.dp
                isCompactStage -> 18.dp
                else -> 28.dp
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = hPad,
                        end = hPad,
                        top = if (isWideStage) 18.dp else 12.dp,
                        bottom = if (isWideStage) 20.dp else 14.dp,
                    ),
            ) {
                // 1. 极简透明顶栏：
                // - 经典全屏模式：左上圆形收起钮 + 右上(小屏专辑/歌词胶囊 +)调色盘切皮肤；
                // - 汽水首页模式：大小屏左上统一展示轻透「发现音乐」压屏窗入口（满屏无侧边栏遮挡），右上放调色盘切皮肤。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(pullDownDismissModifier),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!isEmbeddedHome && onCloseStage != null) {
                        Box(
                            modifier = Modifier
                                .size(PlayerChromeTokens.TopControlHeight)
                                .clip(CircleShape)
                                .background(if (sp.isLight) sp.pillBg else Color.Black.copy(alpha = 0.28f))
                                .border(0.75.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.16f), CircleShape)
                                .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onCloseStage),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "收起全屏",
                                tint = sp.inkPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else {
                        EmbeddedHomeExplorePill(
                            isRadioMode = playback.isRadioMode,
                            compact = !isWideStage,
                            onClick = onOpenDrawer,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // 仅窄屏 / 手机竖屏提供「专辑 · 歌词」切换胶囊；宽屏大屏已常驻「左大封面 + 右全歌词」双栏
                        if (!isWideStage) {
                            SodaDisplayModeToggle(
                                mode = displayMode,
                                onSelect = onSelectDisplayMode,
                            )
                        }
                        val topBtnSize = if (isEmbeddedHome && LocalEmbeddedHomeNavConfig.current.expandTopMenu) 42.dp else PlayerChromeTokens.TopControlHeight
                        Box(
                            modifier = Modifier
                                .size(topBtnSize)
                                .clip(CircleShape)
                                .background(if (sp.isLight) sp.pillBg else Color.Black.copy(alpha = 0.26f))
                                .border(0.75.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.16f), CircleShape)
                                .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onOpenThemePicker),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = "切换播放页皮肤",
                                tint = sp.inkPrimary,
                                modifier = Modifier.size(if (topBtnSize > 38.dp) 19.dp else 18.dp),
                            )
                        }
                    }
                }

                // 2. 中央主内容舞台（播放器主页开启时支持 1:1 上下滑切歌；经典主页下支持下拉收起全屏）
                val stageVerticalGesture = when {
                    allowVerticalSwipeTrack -> verticalSwipeModifier
                    isWideStage || displayMode == NowPlayingDisplayMode.ALBUM -> pullDownDismissModifier
                    else -> Modifier
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(stageVerticalGesture),
                ) {
                    if (song == null) {
                        // 无历史曲目且尚未起播时的优雅空态引导
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(sp.surfaceSubtle)
                                    .border(0.75.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.12f), RoundedCornerShape(24.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Album,
                                    contentDescription = null,
                                    tint = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.55f),
                                    modifier = Modifier.size(44.dp),
                                )
                            }
                            Text(
                                text = "轻触开启沉浸听歌",
                                color = sp.inkPrimary,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "或展开左侧抽屉浏览每日30首、歌单广场与搜索",
                                color = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.58f),
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = sp.playBtnBg,
                                    modifier = Modifier
                                        .height(40.dp)
                                        .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onQuickStartRadio),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 20.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = sp.playBtnFg, modifier = Modifier.size(20.dp))
                                        Text("开始私人漫游", color = sp.playBtnFg, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = sp.pillBg,
                                    border = BorderStroke(0.75.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.16f)),
                                    modifier = Modifier
                                        .height(40.dp)
                                        .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onOpenDrawer),
                                ) {
                                    Box(modifier = Modifier.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                                        Text("展开主页", color = sp.inkPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    } else {
                        // 上下滑切歌微提示（仅 GPU 绘制阶段读取位移，零重组）
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 8.dp)
                                .graphicsLayer {
                                    alpha = (swipeDragY.value / triggerPx).coerceIn(0f, 1f)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = if (prevThresholdHit) CarColors.AccentGreen else sp.inkSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (prevThresholdHit) "松手切上一首" else "下拉上一首",
                                color = if (prevThresholdHit) CarColors.AccentGreen else sp.inkSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 8.dp)
                                .graphicsLayer {
                                    alpha = (-swipeDragY.value / triggerPx).coerceIn(0f, 1f)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = null,
                                tint = if (nextThresholdHit) CarColors.AccentGreen else sp.inkSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (nextThresholdHit) "松手切下一首" else "上滑下一首",
                                color = if (nextThresholdHit) CarColors.AccentGreen else sp.inkSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        // 舞台主体（跟手垂直平移，切歌顺滑自然）
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationY = swipeDragY.value * 0.72f
                                    val frac = (abs(swipeDragY.value) / (maxDragPx * 1.4f)).coerceIn(0f, 0.45f)
                                    alpha = 1f - frac
                                },
                        ) {
                            if (isWideStage) {
                                // 宽屏汽水经典双栏：左舒展大圆角封面 + 右大字景深同步歌词（大屏取消纯歌词模式切换）
                                val colGap = if (stageWidth >= 960.dp) 52.dp else 32.dp
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(colGap),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(0.45f)
                                            .fillMaxHeight(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        BoxWithConstraints(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            val artSize = minOf(maxWidth * 0.94f, maxHeight * 0.90f)
                                                .coerceIn(210.dp, 384.dp)
                                            SodaAlbumArtwork(
                                                coverUrl = song.coverUrl,
                                                title = song.title,
                                                size = artSize,
                                                cornerRadius = 24.dp,
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(0.55f)
                                            .fillMaxHeight(),
                                    ) {
                                        ThemeLyricsViewport(
                                            lyrics = playback.lyrics,
                                            lyricIndexFlow = lyricIndexFlow,
                                            onSeekToLine = onSeek,
                                            activeColor = sp.inkPrimary,
                                            inactiveColor = sp.lyricInactive,
                                            activeFontSize = if (stageWidth >= 960.dp) 34.sp else 30.sp,
                                            inactiveFontSize = if (stageWidth >= 960.dp) 22.sp else 19.sp,
                                            activeLineHeight = if (stageWidth >= 960.dp) 45.sp else 39.sp,
                                            inactiveLineHeight = if (stageWidth >= 960.dp) 30.sp else 27.sp,
                                            itemSpacing = 22.dp,
                                            topPadding = 24.dp,
                                            bottomPadding = 64.dp,
                                            enableDepthBlur = lyricBlurEnabled,
                                            nearBlurRadius = 2.4.dp,
                                            farBlurRadius = 5.8.dp,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            } else {
                                // 窄屏 / 1/3 小窗 / 手机竖屏舞台
                                AnimatedContent(
                                    targetState = displayMode,
                                    transitionSpec = {
                                        fadeIn(CarMotion.enterTween(200)) togetherWith fadeOut(CarMotion.exitTween(140))
                                    },
                                    label = "sodaCompactDisplayMode",
                                    modifier = Modifier.fillMaxSize(),
                                ) { mode ->
                                    if (mode == NowPlayingDisplayMode.LYRICS) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(vertical = 8.dp),
                                        ) {
                                            ThemeLyricsViewport(
                                                lyrics = playback.lyrics,
                                                lyricIndexFlow = lyricIndexFlow,
                                                onSeekToLine = onSeek,
                                                activeColor = sp.inkPrimary,
                                                inactiveColor = sp.lyricInactive,
                                                activeFontSize = 24.sp,
                                                inactiveFontSize = 16.sp,
                                                activeLineHeight = 33.sp,
                                                inactiveLineHeight = 24.sp,
                                                itemSpacing = 16.dp,
                                                topPadding = 22.dp,
                                                bottomPadding = 56.dp,
                                                enableDepthBlur = lyricBlurEnabled,
                                                nearBlurRadius = 2.0.dp,
                                                farBlurRadius = 4.8.dp,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    } else {
                                        // 专辑模式：纯享居中大圆角专辑封面（无多余歌词预览，与其他 3 套皮肤小屏专辑模式 100% 统一）
                                        BoxWithConstraints(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(vertical = 12.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            val artSize = minOf(maxWidth * 0.84f, maxHeight * 0.90f, 320.dp)
                                                .coerceAtLeast(168.dp)
                                            SodaAlbumArtwork(
                                                coverUrl = song.coverUrl,
                                                title = song.title,
                                                size = artSize,
                                                cornerRadius = 22.dp,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. 汽水极简无框底部操控区（严格视觉居中对称，零死黑盒子、零灰圆圈）
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(if (isWideStage) 8.dp else 7.dp),
                ) {
                    if (isWideStage) {
                        // 宽屏同行：左（歌名 + 歌手›·专辑› + 成对音质路由微标） | 右（喜欢/加歌单紧邻 + 热评 + 相似 + 全景声）
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = song?.title ?: "七天",
                                    color = sp.inkPrimary,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.4).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 320.dp),
                                )
                                if (song != null) {
                                    SodaClickableArtistAlbumLine(
                                        song = song,
                                        onOpenArtist = { onOpenArtist(song.artists) },
                                        onOpenAlbum = onOpenAlbum,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    NowPlayingQualityRouteBadges(
                                        quality = shownQuality,
                                        decision = decision,
                                        isBypassAudition = playback.isSpatialBypassAudition,
                                        onOpenQualityPicker = onOpenQualityPicker,
                                        onOpenSpatial = onOpenSpatial,
                                    )
                                }
                            }

                            SodaFramelessActionRow(
                                isLiked = isLiked,
                                spatialDotColor = spatialDotColor,
                                compact = false,
                                enabled = song != null,
                                onToggleFavorite = onToggleFavorite,
                                onAddToPlaylist = onAddToPlaylist,
                                onOpenComments = onOpenComments,
                                onOpenSimilar = onOpenSimilar,
                                onOpenSpatial = onOpenSpatial,
                            )
                        }
                    } else {
                        // 窄屏/小窗：清爽 2 行信息 + 5 枚均匀无框互动图标（循环与播放列表移入底部主控左右对称）
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = song?.title ?: "七天",
                                    color = sp.inkPrimary,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.4).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (song != null) {
                                    NowPlayingQualityRouteBadges(
                                        quality = shownQuality,
                                        decision = decision,
                                        isBypassAudition = playback.isSpatialBypassAudition,
                                        onOpenQualityPicker = onOpenQualityPicker,
                                        onOpenSpatial = onOpenSpatial,
                                    )
                                }
                            }
                            if (song != null) {
                                SodaClickableArtistAlbumLine(
                                    song = song,
                                    onOpenArtist = { onOpenArtist(song.artists) },
                                    onOpenAlbum = onOpenAlbum,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            SodaFramelessActionRow(
                                isLiked = isLiked,
                                spatialDotColor = spatialDotColor,
                                compact = true,
                                enabled = song != null,
                                onToggleFavorite = onToggleFavorite,
                                onAddToPlaylist = onAddToPlaylist,
                                onOpenComments = onOpenComments,
                                onOpenSimilar = onOpenSimilar,
                                onOpenSpatial = onOpenSpatial,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    // 独立订阅高频进度流的轻盈交互进度线（0 外部重组）
                    SodaMinimalProgressScrubber(
                        progressFlow = progressFlow,
                        fallbackDurationMs = playback.durationMs,
                        onSeek = onSeek,
                    )

                    // 底部严格水平居中对称主控：左[循环模式] · 正中[上一首 / 暂停播放 / 下一首] · 右[播放列表]
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .size(44.dp)
                                .clip(CircleShape)
                                .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onCycleRepeat),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = repeatIcon,
                                contentDescription = playback.repeatMode.label,
                                tint = if (repeatActive) CarColors.AccentGreen else sp.inkSecondary,
                                modifier = Modifier.size(22.dp),
                            )
                        }

                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(if (isWideStage) 38.dp else 26.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onPrev),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = "上一首",
                                    tint = sp.inkPrimary,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onTogglePlay),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (playback.isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(26.dp),
                                        strokeWidth = 2.6.dp,
                                        color = sp.inkPrimary,
                                    )
                                } else {
                                    AnimatedContent(
                                        targetState = playback.isPlaying,
                                        transitionSpec = {
                                            (fadeIn(CarMotion.enterTween(120)) + scaleIn(initialScale = 0.86f)) togetherWith
                                                (fadeOut(CarMotion.exitTween(80)) + scaleOut(targetScale = 0.86f))
                                        },
                                        label = "sodaPlayPauseIcon",
                                    ) { playing ->
                                        Icon(
                                            imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (playing) "暂停" else "播放",
                                            tint = sp.inkPrimary,
                                            modifier = Modifier.size(40.dp),
                                        )
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onNext),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "下一首",
                                    tint = sp.inkPrimary,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .size(44.dp)
                                .clip(CircleShape)
                                .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onOpenQueue),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = "播放列表",
                                tint = if (sp.isLight) sp.inkPrimary.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.82f),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SodaAlbumArtwork(
    coverUrl: String,
    title: String,
    size: Dp,
    cornerRadius: Dp,
) {
    val sp = currentStagePalette
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(if (sp.isLight) Color(0xFFEDF1F7) else Color(0xFF1D202A))
            .border(1.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.14f), shape),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = coverUrl,
            transitionSpec = { fadeIn(CarMotion.enterTween(240)) togetherWith fadeOut(CarMotion.exitTween(150)) },
            label = "sodaCoverTransition",
        ) { url ->
            if (url.isNotBlank()) {
                CarCoverImage(
                    url = url,
                    decodeSizeDp = 360.dp,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Album,
                    contentDescription = null,
                    tint = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.36f),
                    modifier = Modifier.size(size * 0.34f),
                )
            }
        }
    }
}

@Composable
private fun SodaDisplayModeToggle(
    mode: NowPlayingDisplayMode,
    onSelect: (NowPlayingDisplayMode) -> Unit,
) {
    val sp = currentStagePalette
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = sp.surfaceSubtle,
        border = BorderStroke(0.75.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.12f)),
        modifier = Modifier.height(34.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 3.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            listOf(
                NowPlayingDisplayMode.ALBUM to "专辑",
                NowPlayingDisplayMode.LYRICS to "歌词",
            ).forEach { (item, label) ->
                val sel = mode == item
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            when {
                                !sel -> Color.Transparent
                                sp.isLight -> sp.activeChipBg
                                else -> Color.White.copy(alpha = 0.18f)
                            }
                        )
                        .tactileClickable(pressedScale = 0.94f, haptic = true) { onSelect(item) }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = when {
                            sel && sp.isLight -> sp.activeChipFg
                            sel -> Color.White
                            sp.isLight -> sp.inkSecondary
                            else -> Color.White.copy(alpha = 0.56f)
                        },
                        fontSize = 12.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun SodaClickableArtistAlbumLine(
    song: Song,
    onOpenArtist: () -> Unit,
    onOpenAlbum: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sp = currentStagePalette
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "${song.artists.ifBlank { "未知歌手" }} ›",
            color = sp.inkSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onOpenArtist)
                .padding(horizontal = 2.dp, vertical = 2.dp),
        )
        if (song.albumName.isNotBlank()) {
            Text(
                text = "·",
                color = if (sp.isLight) sp.inkMuted.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.40f),
                fontSize = 13.sp,
            )
            Text(
                text = "${song.albumName} ›",
                color = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.62f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(6.dp))
                    .tactileClickable(
                        enabled = song.albumMid.isNotBlank(),
                        pressedScale = 0.96f,
                        haptic = true,
                        onClick = onOpenAlbum,
                    )
                    .padding(horizontal = 2.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun SodaFramelessActionRow(
    isLiked: Boolean,
    spatialDotColor: Color?,
    compact: Boolean,
    enabled: Boolean,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenComments: () -> Unit,
    onOpenSimilar: () -> Unit,
    onOpenSpatial: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sp = currentStagePalette
    val actionInk = if (sp.isLight) sp.inkPrimary.copy(alpha = 0.84f) else Color.White.copy(alpha = 0.84f)
    val actionSoftInk = if (sp.isLight) sp.inkPrimary.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.80f)
    Row(
        modifier = modifier,
        horizontalArrangement = if (compact) Arrangement.SpaceBetween else Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 严守红线：喜欢（红心）+ 加歌单 紧邻成组
        SodaFramelessIcon(
            icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = if (isLiked) "取消喜欢" else "喜欢",
            tint = if (isLiked) Color(0xFFFB4B6C) else actionInk,
            enabled = enabled,
            onClick = onToggleFavorite,
        )
        SodaFramelessIcon(
            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
            contentDescription = "加入歌单",
            tint = actionInk,
            enabled = enabled,
            onClick = onAddToPlaylist,
        )
        SodaFramelessIcon(
            icon = Icons.Rounded.ChatBubbleOutline,
            contentDescription = "热评",
            tint = actionSoftInk,
            enabled = enabled,
            onClick = onOpenComments,
        )
        SodaFramelessIcon(
            icon = Icons.Rounded.AutoAwesome,
            contentDescription = "相似歌曲",
            tint = actionSoftInk,
            enabled = enabled,
            onClick = onOpenSimilar,
        )
        SodaFramelessIcon(
            icon = Icons.Rounded.SurroundSound,
            contentDescription = "座舱全景声",
            tint = if (spatialDotColor != null) sp.inkPrimary else actionSoftInk,
            statusDot = spatialDotColor,
            enabled = true,
            onClick = onOpenSpatial,
        )
    }
}

@Composable
private fun SodaFramelessIcon(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    statusDot: Color? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .tactileClickable(enabled = enabled, pressedScale = 0.88f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.35f),
            modifier = Modifier.size(22.dp),
        )
        if (statusDot != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 7.dp, end = 7.dp)
                    .size(5.5.dp)
                    .clip(CircleShape)
                    .background(statusDot),
            )
        }
    }
}

/** 独立订阅高频进度流的汽水轻盈细轨进度条（点击直跳 + 1:1 跟手拖拽，0 外部重组）。 */
@Composable
private fun SodaMinimalProgressScrubber(
    progressFlow: StateFlow<PlaybackProgressState>,
    fallbackDurationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visualActive = LocalPlaybackVisualActive.current
    val prog = if (visualActive) progressFlow.collectAsState().value else remember { progressFlow.value }
    val totalMs = (prog.durationMs.takeIf { it > 0L } ?: fallbackDurationMs).coerceAtLeast(1L)
    val liveFraction = (prog.positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val haptic = LocalHapticFeedback.current

    val shownFraction = if (isDragging) dragFraction else liveFraction
    val shownPosMs = if (isDragging) (dragFraction * totalMs).toLong() else prog.positionMs
    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 6.dp else 3.dp,
        animationSpec = CarMotion.snappySpring(),
        label = "sodaScrubberH",
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (isDragging) 6.5.dp else 4.dp,
        animationSpec = CarMotion.snappySpring(),
        label = "sodaScrubberThumb",
    )

    val sp = currentStagePalette
    val trackBgColor = if (sp.isLight) sp.trackBg else Color.White.copy(alpha = 0.16f)
    val trackFillColor = if (sp.isLight) sp.trackFill else Color.White.copy(alpha = 0.92f)
    val thumbColor = sp.trackFill

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(totalMs) {
                    detectTapGestures { offset ->
                        val f = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSeek((f * totalMs).toLong())
                    }
                }
                .pointerInput(totalMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            dragFraction = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val target = (dragFraction * totalMs).toLong()
                            isDragging = false
                            onSeek(target)
                        },
                        onDragCancel = { isDragging = false },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val hPx = trackHeight.toPx()
                val cy = size.height * 0.5f
                val cr = CornerRadius(hPx * 0.5f, hPx * 0.5f)
                val fillW = (size.width * shownFraction).coerceIn(0f, size.width)

                drawRoundRect(
                    color = trackBgColor,
                    topLeft = Offset(0f, cy - hPx * 0.5f),
                    size = Size(size.width, hPx),
                    cornerRadius = cr,
                )
                if (fillW > 0.5f) {
                    drawRoundRect(
                        color = trackFillColor,
                        topLeft = Offset(0f, cy - hPx * 0.5f),
                        size = Size(fillW, hPx),
                        cornerRadius = cr,
                    )
                }
                val rPx = thumbRadius.toPx()
                val cx = fillW.coerceIn(rPx, (size.width - rPx).coerceAtLeast(rPx))
                drawCircle(
                    color = thumbColor,
                    radius = rPx,
                    center = Offset(cx, cy),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatMs(shownPosMs),
                style = CarType.TabularSmall.copy(
                    color = if (isDragging) sp.inkPrimary else sp.inkMuted,
                    fontSize = 11.5.sp,
                ),
            )
            Text(
                text = formatMs(totalMs),
                style = CarType.TabularSmall.copy(
                    color = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.46f),
                    fontSize = 11.5.sp,
                ),
            )
        }
    }
}

/** 汽水极简主页呼出的无边框 100% 实底「歌曲热评」压屏窗内容。 */
@Composable
internal fun SodaCommentsSheetContent(
    songTitle: String,
    comments: List<SongComment>,
    isLoading: Boolean,
    error: String,
    pullScope: PullDismissScope,
    isCompact: Boolean,
    onRefresh: () -> Unit,
) {
    val hPad = if (isCompact) 16.dp else 26.dp
    val spec = currentAppThemeSpec
    val inkPrimary = if (spec.isLight) CarColors.TextPrimary else Color.White
    val inkMuted = if (spec.isLight) CarColors.TextMuted else Color.White.copy(alpha = 0.56f)
    val circleBg = if (spec.isLight) spec.glassFill else Color.White.copy(alpha = 0.09f)
    val circleBorder = if (spec.isLight) spec.borderSubtle else Color.White.copy(alpha = 0.14f)
    Column(modifier = Modifier.fillMaxSize()) {
        PullDismissGrabber(scope = pullScope)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(pullScope.pullHandleModifier)
                .padding(horizontal = hPad, vertical = if (isCompact) 6.dp else 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "歌曲热评",
                    color = inkPrimary,
                    fontSize = if (isCompact) 19.sp else 21.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                )
                if (songTitle.isNotBlank()) {
                    Text(
                        text = songTitle,
                        color = inkMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(PlayerChromeTokens.TopControlHeight)
                        .clip(CircleShape)
                        .background(circleBg)
                        .border(0.75.dp, circleBorder, CircleShape)
                        .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onRefresh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新热评", tint = inkPrimary, modifier = Modifier.size(18.dp))
                }
                Box(
                    modifier = Modifier
                        .size(PlayerChromeTokens.TopControlHeight)
                        .clip(CircleShape)
                        .background(circleBg)
                        .border(0.75.dp, circleBorder, CircleShape)
                        .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = pullScope.dismissAnimated),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = inkPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.75.dp)
                .background(spec.dividerFaint),
        )
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            StageCommentsPane(
                comments = comments,
                isLoading = isLoading,
                error = error,
                onRefresh = onRefresh,
                horizontalPadding = hPad,
                bottomPadding = 24.dp,
            )
        }
    }
}

/** 汽水极简主页呼出的无边框 100% 实底「相似歌曲」压屏窗内容。 */
@Composable
internal fun SodaSimilarSheetContent(
    songTitle: String,
    songs: List<Song>,
    isLoading: Boolean,
    error: String,
    currentSongMid: String?,
    isPlaying: Boolean,
    favoriteSongMids: Set<String>,
    pullScope: PullDismissScope,
    isCompact: Boolean,
    onRefresh: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
) {
    val hPad = if (isCompact) 16.dp else 26.dp
    val spec = currentAppThemeSpec
    val inkPrimary = if (spec.isLight) CarColors.TextPrimary else Color.White
    val inkMuted = if (spec.isLight) CarColors.TextMuted else Color.White.copy(alpha = 0.56f)
    val circleBg = if (spec.isLight) spec.glassFill else Color.White.copy(alpha = 0.09f)
    val circleBorder = if (spec.isLight) spec.borderSubtle else Color.White.copy(alpha = 0.14f)
    Column(modifier = Modifier.fillMaxSize()) {
        PullDismissGrabber(scope = pullScope)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(pullScope.pullHandleModifier)
                .padding(horizontal = hPad, vertical = if (isCompact) 6.dp else 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "相似歌曲",
                    color = inkPrimary,
                    fontSize = if (isCompact) 19.sp else 21.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                )
                if (songTitle.isNotBlank()) {
                    Text(
                        text = "与「$songTitle」风格相近",
                        color = inkMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(PlayerChromeTokens.TopControlHeight)
                        .clip(CircleShape)
                        .background(circleBg)
                        .border(0.75.dp, circleBorder, CircleShape)
                        .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onRefresh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新相似", tint = inkPrimary, modifier = Modifier.size(18.dp))
                }
                Box(
                    modifier = Modifier
                        .size(PlayerChromeTokens.TopControlHeight)
                        .clip(CircleShape)
                        .background(circleBg)
                        .border(0.75.dp, circleBorder, CircleShape)
                        .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = pullScope.dismissAnimated),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = inkPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.75.dp)
                .background(spec.dividerFaint),
        )
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            StageSimilarSongsPane(
                songs = songs,
                isLoading = isLoading,
                error = error,
                currentSongMid = currentSongMid,
                isPlaying = isPlaying,
                favoriteSongMids = favoriteSongMids,
                onPlaySong = onPlaySong,
                onToggleFavorite = onToggleFavorite,
                onAddToPlaylist = onAddToPlaylist,
                horizontalPadding = hPad,
                bottomPadding = 24.dp,
            )
        }
    }
}

/**
 * 播放器主页顶栏菜单配置（由根画布根据视口尺寸统一提供，8 套播放页皮肤自动联动）：
 * - 最大屏横屏（车机全屏 / 平板全屏）：顶部直接展开全部 5 项一级导航大菜单，点哪项直达对应压屏窗频道；
 * - 半屏 / 1/3 小窗 / 手机竖屏：自动收拢为紧凑单胶囊「≡ 菜单」。
 */
@Immutable
internal data class EmbeddedHomeNavConfig(
    val expandTopMenu: Boolean = false,
    val hasUpdateBadge: Boolean = false,
    val hideExplorePill: Boolean = false,
    val onOpenTab: ((CarTab) -> Unit)? = null,
)

internal val LocalEmbeddedHomeNavConfig = compositionLocalOf { EmbeddedHomeNavConfig() }

/**
 * 播放器主页模式统一左上导航入口（8 套播放页皮肤大屏/小屏 100% 统一外观）：
 * - 最大屏横屏（`expandTopMenu = true` 且 `!compact`）：直接放大展开全部 5 个一级菜单（主页 / 歌单广场 / 全景声 / 搜索 / 设置）；
 * - 其余中小尺寸：自动收拢为 36dp「≡ 菜单」轻透胶囊。
 */
@Composable
internal fun EmbeddedHomeExplorePill(
    isRadioMode: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navConfig = LocalEmbeddedHomeNavConfig.current
    if (navConfig.hideExplorePill) return
    val isLightPill = currentAppThemeSpec.isLight
    val pillBg = if (isLightPill) Color(0xECFFFFFF) else Color.Black.copy(alpha = 0.30f)
    val pillBorder = if (isLightPill) Color(0x1C0F172A) else Color.White.copy(alpha = 0.16f)
    val pillFg = if (isLightPill) Color(0xFF111827) else Color.White.copy(alpha = 0.92f)
    val showExpandedBar = !compact && navConfig.expandTopMenu && navConfig.onOpenTab != null

    if (showExpandedBar) {
        val openTab = navConfig.onOpenTab!!
        val menuItems = remember {
            listOf(
                Triple(CarTab.DISCOVER, Icons.Rounded.Home, "主页"),
                Triple(CarTab.SQUARE, Icons.Rounded.GridView, "歌单广场"),
                Triple(CarTab.SPATIAL, Icons.Rounded.SurroundSound, "全景声"),
                Triple(CarTab.SEARCH, Icons.Rounded.Search, "搜索"),
                Triple(CarTab.SETTINGS, Icons.Rounded.Settings, "设置"),
            )
        }
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = pillBg,
            border = BorderStroke(0.75.dp, pillBorder),
            modifier = modifier.height(42.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                menuItems.forEach { (tab, icon, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .tactileClickable(pressedScale = 0.94f, haptic = true) { openTab(tab) }
                            .padding(horizontal = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = label,
                                tint = pillFg,
                                modifier = Modifier.size(18.dp),
                            )
                            if (tab == CarTab.DISCOVER && isRadioMode) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(CarColors.AccentGreen),
                                )
                            } else if (tab == CarTab.SETTINGS && navConfig.hasUpdateBadge) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(CarColors.AccentRose),
                                )
                            }
                        }
                        Text(
                            text = label,
                            color = pillFg,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        return
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = pillBg,
        border = BorderStroke(0.75.dp, pillBorder),
        modifier = modifier
            .height(PlayerChromeTokens.TopControlHeight)
            .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (compact) 11.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Menu,
                contentDescription = "展开菜单",
                tint = pillFg,
                modifier = Modifier.size(17.dp),
            )
            if (isRadioMode) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(CarColors.AccentGreen),
                )
            } else if (navConfig.hasUpdateBadge) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(CarColors.AccentRose),
                )
            }
            Text(
                text = "菜单",
                color = pillFg,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/**
 * 4 套播放页皮肤通用「专辑模式 · 上滑下一首 / 下拉上一首」1:1 物理阻尼切歌容器：
 * - 上滑超过阈值或快速上甩切下一首，下拉超过阈值或快速下甩切上一首；
 * - 全程仅在 GPU graphicsLayer 阶段读取位移，零重组、低耗电，拖动时顶部/底部浮现轻盈切歌提示。
 */
@Composable
internal fun AlbumVerticalSwipeContainer(
    hasQueue: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentAlignment: Alignment = Alignment.Center,
    translateContent: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val swipeDragY = remember { Animatable(0f) }
    val triggerPx = with(density) { 74.dp.toPx() }
    val maxDragPx = with(density) { 136.dp.toPx() }
    val latestOnPrev by rememberUpdatedState(onPrev)
    val latestOnNext by rememberUpdatedState(onNext)
    val latestHasQueue by rememberUpdatedState(hasQueue)
    val nextThresholdHit by remember(triggerPx) { derivedStateOf { -swipeDragY.value >= triggerPx * 0.96f } }
    val prevThresholdHit by remember(triggerPx) { derivedStateOf { swipeDragY.value >= triggerPx * 0.96f } }

    Box(
        modifier = modifier.pointerInput(enabled, triggerPx, maxDragPx) {
            if (!enabled) return@pointerInput
            val velocityTracker = VelocityTracker()
            var crossed = false
            detectVerticalDragGestures(
                onDragStart = {
                    crossed = false
                    velocityTracker.resetTracking()
                    scope.launch { swipeDragY.stop() }
                },
                onVerticalDrag = { change, dragAmount ->
                    if (!latestHasQueue) return@detectVerticalDragGestures
                    change.consume()
                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                    val raw = swipeDragY.value + dragAmount
                    val damped = if (abs(raw) <= triggerPx) {
                        raw
                    } else {
                        val sign = if (raw >= 0f) 1f else -1f
                        val extra = (abs(raw) - triggerPx) * 0.34f
                        sign * (triggerPx + extra).coerceAtMost(maxDragPx)
                    }
                    if (!crossed && abs(damped) >= triggerPx) {
                        crossed = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } else if (crossed && abs(damped) < triggerPx * 0.78f) {
                        crossed = false
                    }
                    scope.launch { swipeDragY.snapTo(damped) }
                },
                onDragEnd = {
                    val vy = velocityTracker.calculateVelocity().y
                    val offset = swipeDragY.value
                    val shouldSwitch = latestHasQueue && (
                        abs(offset) >= triggerPx ||
                            (abs(vy) >= 720f && abs(offset) >= triggerPx * 0.25f)
                        )
                    if (shouldSwitch) {
                        val isNext = if (abs(offset) > 8f) offset < 0f else vy < 0f
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (isNext) latestOnNext() else latestOnPrev()
                        scope.launch {
                            val exitTarget = if (isNext) -maxDragPx * 0.80f else maxDragPx * 0.80f
                            swipeDragY.animateTo(exitTarget, tween(90, easing = CarMotion.EaseOut))
                            swipeDragY.snapTo(if (isNext) maxDragPx * 0.36f else -maxDragPx * 0.36f)
                            swipeDragY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 420f))
                        }
                    } else {
                        scope.launch {
                            swipeDragY.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 460f), initialVelocity = vy)
                        }
                    }
                },
                onDragCancel = {
                    scope.launch {
                        swipeDragY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 460f))
                    }
                },
            )
        },
        contentAlignment = contentAlignment,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (translateContent) {
                        Modifier.graphicsLayer {
                            val y = swipeDragY.value
                            if (abs(y) > 0.5f) {
                                translationY = y * 0.62f
                                val frac = (abs(y) / (maxDragPx * 1.45f)).coerceIn(0f, 0.42f)
                                alpha = 1f - frac
                            }
                        }
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = contentAlignment,
            content = content,
        )

        val swipeHintIdle = currentStagePalette.inkSecondary
        // 顶部下拉切上一首微提示（仅拖拽时 GPU 绘制淡显）
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 6.dp)
                .graphicsLayer {
                    alpha = (swipeDragY.value / triggerPx).coerceIn(0f, 1f)
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = if (prevThresholdHit) CarColors.AccentGreen else swipeHintIdle,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = if (prevThresholdHit) "松手切上一首" else "下拉上一首",
                color = if (prevThresholdHit) CarColors.AccentGreen else swipeHintIdle,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        // 底部上滑切下一首微提示（仅拖拽时 GPU 绘制淡显）
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 6.dp)
                .graphicsLayer {
                    alpha = (-swipeDragY.value / triggerPx).coerceIn(0f, 1f)
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowUp,
                contentDescription = null,
                tint = if (nextThresholdHit) CarColors.AccentGreen else swipeHintIdle,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = if (nextThresholdHit) "松手切下一首" else "上滑下一首",
                color = if (nextThresholdHit) CarColors.AccentGreen else swipeHintIdle,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/**
 * 汽水极简模式 · 全尺寸统一方案 B 无边框 100% 实底 iOS 压屏窗内容（大屏 + 小屏一致心智）：
 * - 顶部居中拉手条 + 醒目圆形「✕」关闭钮（支持下拉 / 点 ✕ / 点顶部露出底层 / 返回键 4 种直觉关闭）；
 * - 大屏横屏：顶栏左「头像 + 探索音乐」· 中「居中舒展图文导航胶囊」· 右「圆形 ✕」，一步直达、零浪费垂直空间；
 * - 小屏竖屏：上「头像 + 探索音乐 + ✕」，下 100% 全宽 CompactTopNavBar；
 * - 滑入 250ms 期间先呈现轻盈骨架，落位后平滑挂载完整全宽业务页（零卡顿）。
 */
@Composable
internal fun SodaHomeBottomSheetContent(
    session: SessionState,
    pullScope: PullDismissScope,
    isCompact: Boolean,
    onOpenLoginDialog: () -> Unit,
    navBar: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val spec = currentAppThemeSpec
    val avatarAndTitle: @Composable (Modifier) -> Unit = { titleMod ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = titleMod
                .clip(RoundedCornerShape(12.dp))
                .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onOpenLoginDialog)
                .padding(vertical = 2.dp, horizontal = 2.dp),
        ) {
            Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(if (session.isLoggedIn) CarColors.AccentGreenSoft else spec.glassFillStrong)
                        .border(0.75.dp, spec.borderSubtle, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (session.avatarUrl.isNotBlank()) {
                        CarCoverImage(
                            url = session.avatarUrl,
                            decodeSizeDp = 32.dp,
                            contentDescription = "账号管理",
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = "登录",
                            tint = if (session.isLoggedIn) CarColors.AccentGreen else CarColors.TextSecondary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(spec.sheetOpaqueTop)
                        .padding(1.6.dp)
                        .clip(CircleShape)
                        .background(if (session.isLoggedIn) CarColors.AccentGreen else CarColors.VipGold),
                )
            }
            Text(
                text = "探索音乐",
                color = CarColors.TextPrimary,
                fontSize = if (isCompact) 18.sp else 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.35).sp,
                maxLines = 1,
            )
        }
    }

    val closeBtn: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size(PlayerChromeTokens.TopControlHeight)
                .clip(CircleShape)
                .background(spec.glassFillStrong)
                .border(0.75.dp, spec.borderSubtle, CircleShape)
                .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = pullScope.dismissAnimated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "关闭返回播放",
                tint = CarColors.TextPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PullDismissGrabber(scope = pullScope)
        if (!isCompact) {
            // 宽屏大屏：单行高定仪表顶栏（左 头像+探索音乐 | 中 520dp 舒展图文胶囊导航 | 右 圆形 ✕）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(pullScope.pullHandleModifier)
                    .padding(horizontal = 24.dp, vertical = 6.dp),
            ) {
                avatarAndTitle(Modifier.align(Alignment.CenterStart))
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 560.dp)
                        .fillMaxWidth(0.56f),
                ) {
                    navBar()
                }
                Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                    closeBtn()
                }
            }
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.75.dp)
                    .background(spec.dividerFaint),
            )
        } else {
            // 手机 / 1/3 小屏：上行头像标题+✕，下行 100% 全宽 CompactTopNavBar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(pullScope.pullHandleModifier)
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                avatarAndTitle(Modifier.weight(1f))
                closeBtn()
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
            ) {
                navBar()
            }
            Spacer(Modifier.height(4.dp))
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            // 压屏窗 250ms 上滑与底层微缩动画完全落位后再挂载重内容，保证弹出瞬间 100% 满帧无顿挫
            if (pullScope.isEnterSettled) {
                CompositionLocalProvider(LocalInOverlayDrawer provides true) {
                    content()
                }
            } else {
                SodaHomeSheetLoadingSkeleton(compact = isCompact)
            }
        }
    }
}

@Composable
private fun SodaHomeSheetLoadingSkeleton(compact: Boolean) {
    val spec = currentAppThemeSpec
    val blockColor = if (spec.isLight) Color(0x0F0F172A) else Color.White.copy(alpha = 0.055f)
    val hPad = if (compact) 16.dp else 26.dp
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = hPad, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(modifier = Modifier.width(120.dp).height(22.dp).clip(RoundedCornerShape(8.dp)).background(blockColor))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.weight(1f).height(if (compact) 96.dp else 112.dp).clip(RoundedCornerShape(16.dp)).background(blockColor))
            Box(modifier = Modifier.weight(1f).height(if (compact) 96.dp else 112.dp).clip(RoundedCornerShape(16.dp)).background(blockColor))
        }
        Box(modifier = Modifier.width(96.dp).height(18.dp).clip(RoundedCornerShape(6.dp)).background(blockColor))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            repeat(if (compact) 2 else 3) {
                Box(modifier = Modifier.weight(1f).height(82.dp).clip(RoundedCornerShape(14.dp)).background(blockColor))
            }
        }
        Box(modifier = Modifier.width(96.dp).height(18.dp).clip(RoundedCornerShape(6.dp)).background(blockColor))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            repeat(if (compact) 2 else 3) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(blockColor),
                )
            }
        }
    }
}

