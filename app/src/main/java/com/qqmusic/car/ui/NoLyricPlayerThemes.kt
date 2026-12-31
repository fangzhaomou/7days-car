package com.qqmusic.car.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import com.qqmusic.car.ui.components.LocalPlaybackVisualActive
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import com.qqmusic.car.cache.AppMemoryCacheRegistry
import com.qqmusic.car.data.AudioQuality
import com.qqmusic.car.data.Song
import com.qqmusic.car.player.PlaybackProgressState
import com.qqmusic.car.player.PlaybackUiState
import com.qqmusic.car.player.RepeatMode
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.SpatialSchemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin


/**
 * 四套横屏无歌词纯享暗夜播放器主题统一舞台入口（立体封面墙 / 暗夜黑胶 / 几何波浪 / 柔雾画框）：
 * - 经典主页与播放器主页通用，严格无歌词、纯享封面与操作控台；
 * - 全程采用纯 GPU 渐变、离屏缓存静盘与硬件矩阵变换，零动态重模糊与暂停空转，适配车机 Mali-G76 与平板/手机四档视口；
 * - 播放器主页按 `verticalSwipeTrackEnabled` 支持 1:1 上下滑换歌，经典主页禁换歌手势并保留顶部/舞台下拉收起。
 */
@Composable
internal fun NoLyricPlayerStage(
    theme: NowPlayingTheme,
    playback: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgressState>,
    ambientColorState: State<Color>,
    preferredQuality: AudioQuality,
    isLiked: Boolean,
    isWideHostScreen: Boolean,
    isEmbeddedHome: Boolean,
    verticalSwipeTrackEnabled: Boolean,
    leftRailClearance: Dp = 0.dp,
    pullDownDismissModifier: Modifier = Modifier,
    onCloseStage: (() -> Unit)? = null,
    onOpenDrawer: () -> Unit,
    onOpenThemePicker: () -> Unit,
    onOpenQualityPicker: () -> Unit,
    onOpenSpatial: () -> Unit,
    onOpenAlbum: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenComments: () -> Unit,
    onOpenSimilar: () -> Unit,
    onOpenQueue: () -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onQuickStartRadio: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleRepeat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (theme) {
        NowPlayingTheme.COVER_FLOW_3D -> CoverFlow3DStageContent(
            playback = playback,
            progressFlow = progressFlow,
            ambientColorState = ambientColorState,
            preferredQuality = preferredQuality,
            isLiked = isLiked,
            isWideHostScreen = isWideHostScreen,
            isEmbeddedHome = isEmbeddedHome,
            leftRailClearance = leftRailClearance,
            pullDownDismissModifier = pullDownDismissModifier,
            onCloseStage = onCloseStage,
            onOpenDrawer = onOpenDrawer,
            onOpenThemePicker = onOpenThemePicker,
            onOpenQualityPicker = onOpenQualityPicker,
            onOpenSpatial = onOpenSpatial,
            onOpenAlbum = onOpenAlbum,
            onOpenArtist = onOpenArtist,
            onToggleFavorite = onToggleFavorite,
            onAddToPlaylist = onAddToPlaylist,
            onOpenComments = onOpenComments,
            onOpenSimilar = onOpenSimilar,
            onOpenQueue = onOpenQueue,
            onSelectQueueIndex = onSelectQueueIndex,
            onQuickStartRadio = onQuickStartRadio,
            onTogglePlay = onTogglePlay,
            onPrev = onPrev,
            onNext = onNext,
            onSeek = onSeek,
            onCycleRepeat = onCycleRepeat,
            modifier = modifier,
        )

        NowPlayingTheme.DARK_VINYL -> DarkVinylStageContent(
            playback = playback,
            progressFlow = progressFlow,
            ambientColorState = ambientColorState,
            preferredQuality = preferredQuality,
            isLiked = isLiked,
            isWideHostScreen = isWideHostScreen,
            isEmbeddedHome = isEmbeddedHome,
            verticalSwipeTrackEnabled = verticalSwipeTrackEnabled,
            leftRailClearance = leftRailClearance,
            pullDownDismissModifier = pullDownDismissModifier,
            onCloseStage = onCloseStage,
            onOpenDrawer = onOpenDrawer,
            onOpenThemePicker = onOpenThemePicker,
            onOpenQualityPicker = onOpenQualityPicker,
            onOpenSpatial = onOpenSpatial,
            onOpenAlbum = onOpenAlbum,
            onOpenArtist = onOpenArtist,
            onToggleFavorite = onToggleFavorite,
            onAddToPlaylist = onAddToPlaylist,
            onOpenComments = onOpenComments,
            onOpenSimilar = onOpenSimilar,
            onOpenQueue = onOpenQueue,
            onQuickStartRadio = onQuickStartRadio,
            onTogglePlay = onTogglePlay,
            onPrev = onPrev,
            onNext = onNext,
            onSeek = onSeek,
            onCycleRepeat = onCycleRepeat,
            modifier = modifier,
        )

        NowPlayingTheme.EXPRESSIVE_WAVE -> ExpressiveWaveStageContent(
            playback = playback,
            progressFlow = progressFlow,
            ambientColorState = ambientColorState,
            preferredQuality = preferredQuality,
            isLiked = isLiked,
            isWideHostScreen = isWideHostScreen,
            isEmbeddedHome = isEmbeddedHome,
            verticalSwipeTrackEnabled = verticalSwipeTrackEnabled,
            leftRailClearance = leftRailClearance,
            pullDownDismissModifier = pullDownDismissModifier,
            onCloseStage = onCloseStage,
            onOpenDrawer = onOpenDrawer,
            onOpenThemePicker = onOpenThemePicker,
            onOpenQualityPicker = onOpenQualityPicker,
            onOpenSpatial = onOpenSpatial,
            onOpenAlbum = onOpenAlbum,
            onOpenArtist = onOpenArtist,
            onToggleFavorite = onToggleFavorite,
            onAddToPlaylist = onAddToPlaylist,
            onOpenComments = onOpenComments,
            onOpenSimilar = onOpenSimilar,
            onOpenQueue = onOpenQueue,
            onQuickStartRadio = onQuickStartRadio,
            onTogglePlay = onTogglePlay,
            onPrev = onPrev,
            onNext = onNext,
            onSeek = onSeek,
            onCycleRepeat = onCycleRepeat,
            modifier = modifier,
        )

        else -> AirGalleryStageContent(
            playback = playback,
            progressFlow = progressFlow,
            ambientColorState = ambientColorState,
            preferredQuality = preferredQuality,
            isLiked = isLiked,
            isWideHostScreen = isWideHostScreen,
            isEmbeddedHome = isEmbeddedHome,
            verticalSwipeTrackEnabled = verticalSwipeTrackEnabled,
            leftRailClearance = leftRailClearance,
            pullDownDismissModifier = pullDownDismissModifier,
            onCloseStage = onCloseStage,
            onOpenDrawer = onOpenDrawer,
            onOpenThemePicker = onOpenThemePicker,
            onOpenQualityPicker = onOpenQualityPicker,
            onOpenSpatial = onOpenSpatial,
            onOpenAlbum = onOpenAlbum,
            onOpenArtist = onOpenArtist,
            onToggleFavorite = onToggleFavorite,
            onAddToPlaylist = onAddToPlaylist,
            onOpenComments = onOpenComments,
            onOpenSimilar = onOpenSimilar,
            onOpenQueue = onOpenQueue,
            onQuickStartRadio = onQuickStartRadio,
            onTogglePlay = onTogglePlay,
            onPrev = onPrev,
            onNext = onNext,
            onSeek = onSeek,
            onCycleRepeat = onCycleRepeat,
            modifier = modifier,
        )
    }
}


// 方案 C · 几何波浪画报（左主驾居中控台 + 右大圆角画报封面）
// =================================================================================================

/** Material Expressive 风格 12 瓣花瓣圆齿形按钮轮廓（用于上一首 / 下一首）。 */
internal val ScallopedBadgeShape: Shape = GenericShape { size, _ ->
    val cx = size.width * 0.5f
    val cy = size.height * 0.5f
    val maxR = minOf(cx, cy)
    val baseR = maxR * 0.915f
    val amp = maxR * 0.085f
    val lobes = 12
    val steps = 84
    for (i in 0..steps) {
        val theta = (2.0 * PI * i) / steps
        val r = baseR + amp * cos(lobes * theta).toFloat()
        val x = cx + r * cos(theta).toFloat()
        val y = cy + r * sin(theta).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

@Composable
private fun ExpressiveWaveStageContent(
    playback: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgressState>,
    ambientColorState: State<Color>,
    preferredQuality: AudioQuality,
    isLiked: Boolean,
    isWideHostScreen: Boolean,
    isEmbeddedHome: Boolean,
    verticalSwipeTrackEnabled: Boolean,
    leftRailClearance: Dp,
    pullDownDismissModifier: Modifier,
    onCloseStage: (() -> Unit)?,
    onOpenDrawer: () -> Unit,
    onOpenThemePicker: () -> Unit,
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
    val spatialDotColor = resolveSpatialStatusDot(playback)
    val repeatIcon = resolveRepeatIcon(playback.repeatMode)
    val repeatActive = playback.repeatMode != RepeatMode.LIST
    val allowVerticalSwipe = isEmbeddedHome && verticalSwipeTrackEnabled
    val stageBgOverride = LocalStageBackgroundOverride.current
    val sp = currentStagePalette
    val appSpec = currentAppThemeSpec

    Box(
        modifier = modifier.fillMaxSize(),
    ) {
        CarStageBackdropLayer(
            darkStyle = StageBackdropStyle.EXPRESSIVE_WAVE_DARK,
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
            val isWideStage = isWideHostScreen && stageWidth >= 680.dp && stageWidth >= maxHeight * 0.96f
            val isCompactStage = stageWidth < 520.dp
            val hPad = when {
                isWideStage -> if (stageWidth >= 980.dp) 48.dp else 30.dp
                isCompactStage -> 18.dp
                else -> 26.dp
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
                NoLyricTopBar(
                    isEmbeddedHome = isEmbeddedHome,
                    isRadioMode = playback.isRadioMode,
                    compact = !isWideStage,
                    pullDownDismissModifier = pullDownDismissModifier,
                    onCloseStage = onCloseStage,
                    onOpenDrawer = onOpenDrawer,
                    onOpenThemePicker = onOpenThemePicker,
                )

                if (song == null) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .then(pullDownDismissModifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        NoLyricEmptyStage(
                            onQuickStartRadio = onQuickStartRadio,
                            onOpenDrawer = onOpenDrawer,
                        )
                    }
                } else {
                    AlbumVerticalSwipeContainer(
                        hasQueue = playback.queue.isNotEmpty(),
                        onPrev = onPrev,
                        onNext = onNext,
                        enabled = allowVerticalSwipe,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .then(pullDownDismissModifier),
                    ) {
                        if (isWideStage) {
                            // 横屏：左 53% 居中大气控台 + 右 47% 大圆角方形画报封面
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (stageWidth >= 980.dp) 44.dp else 26.dp),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(0.53f)
                                        .fillMaxHeight(),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = song.title,
                                        color = sp.inkPrimary,
                                        fontSize = if (stageWidth >= 980.dp) 34.sp else 28.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = (-0.5).sp,
                                        lineHeight = if (stageWidth >= 980.dp) 42.sp else 35.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    NoLyricArtistAlbumRow(
                                        song = song,
                                        onOpenArtist = { onOpenArtist(song.artists) },
                                        onOpenAlbum = onOpenAlbum,
                                        centered = true,
                                        fontSize = 15.sp,
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    NowPlayingQualityRouteBadges(
                                        quality = shownQuality,
                                        decision = playback.spatialDecision,
                                        isBypassAudition = playback.isSpatialBypassAudition,
                                        onOpenQualityPicker = onOpenQualityPicker,
                                        onOpenSpatial = onOpenSpatial,
                                    )

                                    Spacer(modifier = Modifier.height(28.dp))

                                    // 标志性超宽纯白主控大胶囊 + 左右 12 瓣花瓣圆齿切歌钮
                                    ExpressiveHeroTransportRow(
                                        isPlaying = playback.isPlaying,
                                        isLoading = playback.isLoading,
                                        compact = stageWidth < 920.dp,
                                        onPrev = onPrev,
                                        onTogglePlay = onTogglePlay,
                                        onNext = onNext,
                                    )

                                    Spacer(modifier = Modifier.height(24.dp))

                                    // 标志性正弦波浪进度条（已播段柔美正弦波 + 滑块，未播段利落直线）
                                    ExpressiveWaveScrubber(
                                        progressFlow = progressFlow,
                                        fallbackDurationMs = playback.durationMs,
                                        onSeek = onSeek,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .widthIn(max = 460.dp),
                                    )

                                    Spacer(modifier = Modifier.height(24.dp))

                                    // 底部 7 枚均匀深炭灰圆角软方格工具键
                                    ExpressiveSoftGridToolRow(
                                        isLiked = isLiked,
                                        spatialDotColor = spatialDotColor,
                                        repeatIcon = repeatIcon,
                                        repeatActive = repeatActive,
                                        repeatLabel = playback.repeatMode.label,
                                        compact = stageWidth < 940.dp,
                                        onToggleFavorite = onToggleFavorite,
                                        onAddToPlaylist = onAddToPlaylist,
                                        onOpenSpatial = onOpenSpatial,
                                        onOpenComments = onOpenComments,
                                        onOpenSimilar = onOpenSimilar,
                                        onOpenQueue = onOpenQueue,
                                        onCycleRepeat = onCycleRepeat,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .widthIn(max = 460.dp),
                                    )
                                }

                                // 右侧大圆角方形画报封面
                                Box(
                                    modifier = Modifier
                                        .weight(0.47f)
                                        .fillMaxHeight(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ExpressiveRoundedArtwork(
                                        coverUrl = song.coverUrl,
                                        title = song.title,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        } else {
                            // 窄屏 / 手机竖屏：上大圆角封面 + 下居中控台
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ExpressiveRoundedArtwork(
                                        coverUrl = song.coverUrl,
                                        title = song.title,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }

                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = song.title,
                                            color = sp.inkPrimary,
                                            fontSize = 21.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                        )
                                        NoLyricArtistAlbumRow(
                                            song = song,
                                            onOpenArtist = { onOpenArtist(song.artists) },
                                            onOpenAlbum = onOpenAlbum,
                                            centered = true,
                                            fontSize = 12.5.sp,
                                        )
                                        NowPlayingQualityRouteBadges(
                                            quality = shownQuality,
                                            decision = playback.spatialDecision,
                                            isBypassAudition = playback.isSpatialBypassAudition,
                                            onOpenQualityPicker = onOpenQualityPicker,
                                            onOpenSpatial = onOpenSpatial,
                                        )
                                    }

                                    ExpressiveHeroTransportRow(
                                        isPlaying = playback.isPlaying,
                                        isLoading = playback.isLoading,
                                        compact = true,
                                        onPrev = onPrev,
                                        onTogglePlay = onTogglePlay,
                                        onNext = onNext,
                                    )

                                    ExpressiveWaveScrubber(
                                        progressFlow = progressFlow,
                                        fallbackDurationMs = playback.durationMs,
                                        onSeek = onSeek,
                                    )

                                    ExpressiveSoftGridToolRow(
                                        isLiked = isLiked,
                                        spatialDotColor = spatialDotColor,
                                        repeatIcon = repeatIcon,
                                        repeatActive = repeatActive,
                                        repeatLabel = playback.repeatMode.label,
                                        compact = true,
                                        onToggleFavorite = onToggleFavorite,
                                        onAddToPlaylist = onAddToPlaylist,
                                        onOpenSpatial = onOpenSpatial,
                                        onOpenComments = onOpenComments,
                                        onOpenSimilar = onOpenSimilar,
                                        onOpenQueue = onOpenQueue,
                                        onCycleRepeat = onCycleRepeat,
                                        modifier = Modifier.fillMaxWidth(),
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
private fun ExpressiveRoundedArtwork(
    coverUrl: String,
    title: String,
    modifier: Modifier = Modifier,
) {
    val sp = currentStagePalette
    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val artSize = minOf(maxHeight * 0.90f, maxWidth * 0.92f).coerceIn(176.dp, 404.dp)
        val cornerRadius = if (artSize >= 280.dp) 28.dp else 22.dp
        val shape = RoundedCornerShape(cornerRadius)
        Box(
            modifier = Modifier
                .size(artSize)
                .clip(shape)
                .background(if (sp.isLight) Color(0xFFEDF1F7) else Color(0xFF1D202A))
                .border(1.dp, if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.14f), shape),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = coverUrl,
                transitionSpec = { fadeIn(CarMotion.enterTween(240)) togetherWith fadeOut(CarMotion.exitTween(140)) },
                label = "expressiveCoverTransition",
            ) { url ->
                if (url.isNotBlank()) {
                    CarCoverImage(
                        url = url,
                        decodeSizeDp = 380.dp,
                        contentDescription = title,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Album,
                        contentDescription = null,
                        tint = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.34f),
                        modifier = Modifier.size(artSize * 0.30f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpressiveHeroTransportRow(
    isPlaying: Boolean,
    isLoading: Boolean,
    compact: Boolean,
    onPrev: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
) {
    val sp = currentStagePalette
    val badgeSize = if (compact) 48.dp else 56.dp
    val pillWidth = if (compact) 176.dp else 232.dp
    val pillHeight = if (compact) 52.dp else 62.dp
    val badgeBg = if (sp.isLight) Color(0xFFE8EEF6) else Color(0xFF232734)
    val badgeBorder = if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.10f)
    val heroPillBg = if (sp.isLight) sp.playBtnBg else Color(0xFFF6F7FA)
    val heroPillFg = if (sp.isLight) sp.playBtnFg else Color(0xFF111319)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 20.dp),
    ) {
        // 左侧 12 瓣花瓣圆齿「上一首」
        Box(
            modifier = Modifier
                .size(badgeSize)
                .clip(ScallopedBadgeShape)
                .background(badgeBg)
                .border(0.75.dp, badgeBorder, ScallopedBadgeShape)
                .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onPrev),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipPrevious,
                contentDescription = "上一首",
                tint = sp.inkPrimary,
                modifier = Modifier.size(if (compact) 22.dp else 26.dp),
            )
        }

        // 正中标志性高对比超宽大胶囊「暂停 / 播放」
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = heroPillBg,
            shadowElevation = 0.dp,
            modifier = Modifier
                .width(pillWidth)
                .height(pillHeight)
                .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onTogglePlay),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.4.dp,
                        color = heroPillFg,
                    )
                    Text(
                        text = "缓冲中",
                        color = heroPillFg,
                        fontSize = if (compact) 16.sp else 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    Text(
                        text = if (isPlaying) "暂停" else "播放",
                        color = heroPillFg,
                        fontSize = if (compact) 17.sp else 20.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                    )
                }
            }
        }

        // 右侧 12 瓣花瓣圆齿「下一首」
        Box(
            modifier = Modifier
                .size(badgeSize)
                .clip(ScallopedBadgeShape)
                .background(badgeBg)
                .border(0.75.dp, badgeBorder, ScallopedBadgeShape)
                .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onNext),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipNext,
                contentDescription = "下一首",
                tint = sp.inkPrimary,
                modifier = Modifier.size(if (compact) 22.dp else 26.dp),
            )
        }
    }
}

/**
 * 纯 GPU 正弦波浪进度条（已播段柔美正弦波浪 + 实心白球滑块，未播段利落深灰直线）：
 * - 独立订阅高频进度流，0 外部重组；
 * - 零 60fps 永动空转动画，仅随 1Hz 进度或跟手拖动按需重绘，低耗顺滑。
 */
@Composable
internal fun ExpressiveWaveScrubber(
    progressFlow: StateFlow<PlaybackProgressState>,
    fallbackDurationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = if (currentStagePalette.isLight) currentStagePalette.trackFill else Color.White.copy(alpha = 0.94f),
    inactiveColor: Color = if (currentStagePalette.isLight) currentStagePalette.trackBg else Color.White.copy(alpha = 0.22f),
    thumbColor: Color = currentStagePalette.trackFill,
    timeColor: Color = if (currentStagePalette.isLight) currentStagePalette.inkMuted else Color.White.copy(alpha = 0.54f),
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
    val thumbRadius by animateDpAsState(
        targetValue = if (isDragging) 9.dp else 7.dp,
        animationSpec = CarMotion.snappySpring(),
        label = "waveThumbRadius",
    )

    val density = LocalDensity.current
    val waveLenPx = with(density) { 68.dp.toPx() }
    val ampNormalPx = with(density) { 3.8.dp.toPx() }
    val ampDragPx = with(density) { 4.6.dp.toPx() }
    val stepPx = with(density) { 3.dp.toPx().coerceAtLeast(2f) }
    val heightPx = with(density) { 30.dp.toPx() }
    val cyPx = heightPx * 0.5f

    // 内存换 CPU：按控件宽度一次性预烘焙完整静态正弦波 Path，1Hz 进度推进时仅做 O(1) clipRect 裁切，
    // 彻底消灭每秒 300+ 次 sin() 计算与 Path 对象分配！
    val prebakedWavePath = remember(trackWidthPx, isDragging, waveLenPx, stepPx) {
        val amp = if (isDragging) ampDragPx else ampNormalPx
        val totalW = trackWidthPx.coerceAtLeast(4f)
        Path().apply {
            var x = 0f
            var first = true
            while (x <= totalW) {
                val startFade = (x / (waveLenPx * 0.22f)).coerceIn(0f, 1f)
                val phase = (x / waveLenPx) * (2.0 * PI)
                val y = cyPx + (sin(phase).toFloat() * amp * startFade)
                if (first) {
                    moveTo(x, y)
                    first = false
                } else {
                    lineTo(x, y)
                }
                if (x == totalW) break
                x = (x + stepPx).coerceAtMost(totalW)
            }
        }
    }
    val waveStroke = remember(density) {
        Stroke(
            width = with(density) { 3.dp.toPx() },
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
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
                val rPx = thumbRadius.toPx()
                val cy = size.height * 0.5f
                val startX = rPx
                val endX = (size.width - rPx).coerceAtLeast(startX + 1f)
                val usableW = (endX - startX).coerceAtLeast(1f)
                val splitX = startX + usableW * shownFraction

                // 1. 右侧未播段：干净利落圆端直线
                if (splitX < endX - 1f) {
                    drawLine(
                        color = inactiveColor,
                        start = Offset(splitX, cy),
                        end = Offset(endX, cy),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // 2. 左侧已播段：O(1) 裁切复用预烘焙波浪路径（零 sin()、零 Path 重建）
                if (splitX > startX + 2f) {
                    clipRect(left = startX, top = 0f, right = splitX, bottom = size.height) {
                        drawPath(
                            path = prebakedWavePath,
                            color = activeColor,
                            style = waveStroke,
                        )
                    }
                }

                // 3. 实心滑块
                drawCircle(
                    color = thumbColor,
                    radius = rPx,
                    center = Offset(splitX, cy),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatMs(shownPosMs),
                style = CarType.TabularSmall.copy(
                    color = timeColor,
                    fontSize = 12.sp,
                ),
            )
            Text(
                text = formatMs(totalMs),
                style = CarType.TabularSmall.copy(
                    color = timeColor,
                    fontSize = 12.sp,
                ),
            )
        }
    }
}

@Composable
private fun ExpressiveSoftGridToolRow(
    isLiked: Boolean,
    spatialDotColor: Color?,
    repeatIcon: ImageVector,
    repeatActive: Boolean,
    repeatLabel: String,
    compact: Boolean,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenSpatial: () -> Unit,
    onOpenComments: () -> Unit,
    onOpenSimilar: () -> Unit,
    onOpenQueue: () -> Unit,
    onCycleRepeat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sp = currentStagePalette
    val tileInk = if (sp.isLight) sp.inkPrimary.copy(alpha = 0.84f) else Color.White.copy(alpha = 0.84f)
    val tileSize = if (compact) 42.dp else 48.dp
    val iconSize = if (compact) 20.dp else 22.dp
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExpressiveSoftSquareButton(
            icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = if (isLiked) "取消喜欢" else "喜欢",
            tint = if (isLiked) Color(0xFFFB4B6C) else tileInk,
            size = tileSize,
            iconSize = iconSize,
            onClick = onToggleFavorite,
        )
        ExpressiveSoftSquareButton(
            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
            contentDescription = "加入歌单",
            tint = tileInk,
            size = tileSize,
            iconSize = iconSize,
            onClick = onAddToPlaylist,
        )
        ExpressiveSoftSquareButton(
            icon = Icons.Rounded.SurroundSound,
            contentDescription = "座舱全景声",
            tint = if (spatialDotColor != null) sp.inkPrimary else tileInk,
            statusDot = spatialDotColor,
            size = tileSize,
            iconSize = iconSize,
            onClick = onOpenSpatial,
        )
        ExpressiveSoftSquareButton(
            icon = Icons.Rounded.ChatBubbleOutline,
            contentDescription = "热评",
            tint = tileInk,
            size = tileSize,
            iconSize = iconSize,
            onClick = onOpenComments,
        )
        ExpressiveSoftSquareButton(
            icon = Icons.Rounded.AutoAwesome,
            contentDescription = "相似歌曲",
            tint = tileInk,
            size = tileSize,
            iconSize = iconSize,
            onClick = onOpenSimilar,
        )
        ExpressiveSoftSquareButton(
            icon = Icons.AutoMirrored.Rounded.QueueMusic,
            contentDescription = "播放列表",
            tint = tileInk,
            size = tileSize,
            iconSize = iconSize,
            onClick = onOpenQueue,
        )
        ExpressiveSoftSquareButton(
            icon = repeatIcon,
            contentDescription = repeatLabel,
            tint = if (repeatActive) CarColors.AccentGreen else tileInk,
            size = tileSize,
            iconSize = iconSize,
            onClick = onCycleRepeat,
        )
    }
}

@Composable
private fun ExpressiveSoftSquareButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    size: Dp,
    iconSize: Dp,
    statusDot: Color? = null,
    onClick: () -> Unit,
) {
    val sp = currentStagePalette
    val appSpec = currentAppThemeSpec
    val shape = RoundedCornerShape(13.dp)
    val tileBg = when {
        !sp.isLight -> Color(0xFF1F222C)
        appSpec.isFrosted -> Color(0xE8FFFFFF)
        else -> Color(0xFFF1F5F9)
    }
    val tileBorder = if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.11f)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(tileBg)
            .border(0.75.dp, tileBorder, shape)
            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
        if (statusDot != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 7.dp, end = 7.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(statusDot),
            )
        }
    }
}

// =================================================================================================
// 方案 D · 柔雾画框极简（Air Gallery）
// =================================================================================================

@Composable
private fun AirGalleryStageContent(
    playback: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgressState>,
    ambientColorState: State<Color>,
    preferredQuality: AudioQuality,
    isLiked: Boolean,
    isWideHostScreen: Boolean,
    isEmbeddedHome: Boolean,
    verticalSwipeTrackEnabled: Boolean,
    leftRailClearance: Dp,
    pullDownDismissModifier: Modifier,
    onCloseStage: (() -> Unit)?,
    onOpenDrawer: () -> Unit,
    onOpenThemePicker: () -> Unit,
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
    val spatialDotColor = resolveSpatialStatusDot(playback)
    val repeatIcon = resolveRepeatIcon(playback.repeatMode)
    val repeatActive = playback.repeatMode != RepeatMode.LIST
    val allowVerticalSwipe = isEmbeddedHome && verticalSwipeTrackEnabled
    val stageBgOverride = LocalStageBackgroundOverride.current
    val sp = currentStagePalette
    val appSpec = currentAppThemeSpec
    val actionInk = if (sp.isLight) sp.inkPrimary.copy(alpha = 0.84f) else Color.White.copy(alpha = 0.84f)
    val actionSoftInk = if (sp.isLight) sp.inkPrimary.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.82f)

    Box(
        modifier = modifier.fillMaxSize(),
    ) {
        CarStageBackdropLayer(
            darkStyle = StageBackdropStyle.AMBIENT_MIST_DARK,
            fallbackAmbientColor = ambientColorState.value,
            lightStyleOverride = if (appSpec.isFrosted) {
                StageBackdropStyle.AMBIENT_MIST_LIGHT_FROSTED
            } else {
                StageBackdropStyle.AMBIENT_MIST_LIGHT_SOLID
            },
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
            val isWideStage = isWideHostScreen && stageWidth >= 680.dp && stageWidth >= maxHeight * 0.96f
            val isCompactStage = stageWidth < 520.dp
            val hPad = when {
                isWideStage -> if (stageWidth >= 980.dp) 48.dp else 30.dp
                isCompactStage -> 18.dp
                else -> 26.dp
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
                NoLyricTopBar(
                    isEmbeddedHome = isEmbeddedHome,
                    isRadioMode = playback.isRadioMode,
                    compact = !isWideStage,
                    pullDownDismissModifier = pullDownDismissModifier,
                    onCloseStage = onCloseStage,
                    onOpenDrawer = onOpenDrawer,
                    onOpenThemePicker = onOpenThemePicker,
                )

                if (song == null) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .then(pullDownDismissModifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        NoLyricEmptyStage(
                            onQuickStartRadio = onQuickStartRadio,
                            onOpenDrawer = onOpenDrawer,
                        )
                    }
                } else {
                    // 中央大留白 + 柔雾磨砂画框封面 + 居中曲目信息
                    AlbumVerticalSwipeContainer(
                        hasQueue = playback.queue.isNotEmpty(),
                        onPrev = onPrev,
                        onNext = onNext,
                        enabled = allowVerticalSwipe,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .then(pullDownDismissModifier),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            BoxWithConstraints(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center,
                            ) {
                                val maxArt = if (isWideStage) 296.dp else 272.dp
                                val artOuterDp = minOf(maxHeight * 0.84f, maxWidth * 0.70f, maxArt)
                                    .coerceAtLeast(164.dp)
                                val outerShape = RoundedCornerShape(26.dp)
                                val innerShape = RoundedCornerShape(18.dp)

                                // 半透柔雾磨砂外画框 + 内嵌高清封面
                                Box(
                                    modifier = Modifier
                                        .size(artOuterDp)
                                        .shadow(
                                            elevation = if (sp.isLight) 18.dp else 30.dp,
                                            shape = outerShape,
                                            clip = false,
                                            ambientColor = if (sp.isLight) Color(0xFF0F172A).copy(alpha = 0.16f) else Color.Black,
                                            spotColor = if (sp.isLight) Color(0xFF0F172A).copy(alpha = 0.18f) else Color.Black,
                                        )
                                        .clip(outerShape)
                                        .background(if (sp.isLight) Color.White else Color.White.copy(alpha = 0.16f))
                                        .border(1.dp, if (sp.isLight) Color(0x1C0F172A) else Color.White.copy(alpha = 0.28f), outerShape)
                                        .padding(8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(innerShape)
                                            .background(if (sp.isLight) Color(0xFFEDF1F7) else Color(0xFF151A24)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        AnimatedContent(
                                            targetState = song.coverUrl,
                                            transitionSpec = {
                                                fadeIn(CarMotion.enterTween(240)) togetherWith fadeOut(CarMotion.exitTween(150))
                                            },
                                            label = "airGalleryCoverTransition",
                                        ) { url ->
                                            if (url.isNotBlank()) {
                                                CarCoverImage(
                                                    url = url,
                                                    decodeSizeDp = 340.dp,
                                                    contentDescription = song.title,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Rounded.Album,
                                                    contentDescription = null,
                                                    tint = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.34f),
                                                    modifier = Modifier.size(artOuterDp * 0.30f),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(if (isWideStage) 20.dp else 14.dp))

                            Text(
                                text = song.title,
                                color = sp.inkPrimary,
                                fontSize = if (isWideStage) 26.sp else 21.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.widthIn(max = stageWidth * 0.86f),
                            )

                            Spacer(modifier = Modifier.height(6.dp))

                            if (isWideStage) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.widthIn(max = stageWidth * 0.88f),
                                ) {
                                    NoLyricArtistAlbumRow(
                                        song = song,
                                        onOpenArtist = { onOpenArtist(song.artists) },
                                        onOpenAlbum = onOpenAlbum,
                                        centered = true,
                                        fontSize = 14.sp,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    NowPlayingQualityRouteBadges(
                                        quality = shownQuality,
                                        decision = playback.spatialDecision,
                                        isBypassAudition = playback.isSpatialBypassAudition,
                                        onOpenQualityPicker = onOpenQualityPicker,
                                        onOpenSpatial = onOpenSpatial,
                                    )
                                }
                            } else {
                                NoLyricArtistAlbumRow(
                                    song = song,
                                    onOpenArtist = { onOpenArtist(song.artists) },
                                    onOpenAlbum = onOpenAlbum,
                                    centered = true,
                                    fontSize = 12.5.sp,
                                )
                                Spacer(modifier = Modifier.height(5.dp))
                                NowPlayingQualityRouteBadges(
                                    quality = shownQuality,
                                    decision = playback.spatialDecision,
                                    isBypassAudition = playback.isSpatialBypassAudition,
                                    onOpenQualityPicker = onOpenQualityPicker,
                                    onOpenSpatial = onOpenSpatial,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // 贯穿全宽的超细通透进度条
                    NoLyricLinearScrubber(
                        progressFlow = progressFlow,
                        fallbackDurationMs = playback.durationMs,
                        onSeek = onSeek,
                        inlineTimestamps = false,
                        showRemainingTime = false,
                        trackHeightDp = 2.5.dp,
                        thumbRadiusDp = 4.5.dp,
                        filledColor = if (sp.isLight) sp.trackFill else Color(0xFFD8F0FF),
                        trackColor = if (sp.isLight) sp.trackBg else Color.White.copy(alpha = 0.20f),
                    )

                    Spacer(modifier = Modifier.height(if (isWideStage) 10.dp else 8.dp))

                    // 三段无框轻盈底栏
                    if (isWideStage) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp),
                        ) {
                            Row(
                                modifier = Modifier.align(Alignment.CenterStart),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NoLyricBareIconButton(
                                    icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                                    tint = if (isLiked) Color(0xFFFB4B6C) else actionInk,
                                    iconSize = 23.dp,
                                    touchSize = 42.dp,
                                    onClick = onToggleFavorite,
                                )
                                NoLyricBareIconButton(
                                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    contentDescription = "加入歌单",
                                    tint = actionInk,
                                    iconSize = 24.dp,
                                    touchSize = 42.dp,
                                    onClick = onAddToPlaylist,
                                )
                            }

                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalArrangement = Arrangement.spacedBy(26.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NoLyricBareIconButton(
                                    icon = repeatIcon,
                                    contentDescription = playback.repeatMode.label,
                                    tint = if (repeatActive) CarColors.AccentGreen else sp.inkSecondary,
                                    iconSize = 22.dp,
                                    touchSize = 42.dp,
                                    onClick = onCycleRepeat,
                                )
                                NoLyricBareIconButton(
                                    icon = Icons.Rounded.SkipPrevious,
                                    contentDescription = "上一首",
                                    tint = sp.inkPrimary,
                                    iconSize = 30.dp,
                                    touchSize = 46.dp,
                                    onClick = onPrev,
                                )
                                WhitePlayPauseCircleButton(
                                    isPlaying = playback.isPlaying,
                                    isLoading = playback.isLoading,
                                    size = 50.dp,
                                    iconSize = 28.dp,
                                    onClick = onTogglePlay,
                                )
                                NoLyricBareIconButton(
                                    icon = Icons.Rounded.SkipNext,
                                    contentDescription = "下一首",
                                    tint = sp.inkPrimary,
                                    iconSize = 30.dp,
                                    touchSize = 46.dp,
                                    onClick = onNext,
                                )
                                NoLyricBareIconButton(
                                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = "播放列表",
                                    tint = actionInk,
                                    iconSize = 23.dp,
                                    touchSize = 42.dp,
                                    onClick = onOpenQueue,
                                )
                            }

                            Row(
                                modifier = Modifier.align(Alignment.CenterEnd),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NoLyricBareIconButton(
                                    icon = Icons.Rounded.SurroundSound,
                                    contentDescription = "座舱全景声",
                                    tint = if (spatialDotColor != null) sp.inkPrimary else actionSoftInk,
                                    statusDot = spatialDotColor,
                                    iconSize = 23.dp,
                                    touchSize = 42.dp,
                                    onClick = onOpenSpatial,
                                )
                                NoLyricBareIconButton(
                                    icon = Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = "热评",
                                    tint = actionSoftInk,
                                    iconSize = 22.dp,
                                    touchSize = 42.dp,
                                    onClick = onOpenComments,
                                )
                                NoLyricBareIconButton(
                                    icon = Icons.Rounded.AutoAwesome,
                                    contentDescription = "相似歌曲",
                                    tint = actionSoftInk,
                                    iconSize = 22.dp,
                                    touchSize = 42.dp,
                                    onClick = onOpenSimilar,
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NoLyricBareIconButton(
                                    icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                                    tint = if (isLiked) Color(0xFFFB4B6C) else actionInk,
                                    iconSize = 22.dp,
                                    touchSize = 40.dp,
                                    onClick = onToggleFavorite,
                                )
                                NoLyricBareIconButton(
                                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    contentDescription = "加入歌单",
                                    tint = actionInk,
                                    iconSize = 22.dp,
                                    touchSize = 40.dp,
                                    onClick = onAddToPlaylist,
                                )
                                NoLyricBareIconButton(
                                    icon = Icons.Rounded.SurroundSound,
                                    contentDescription = "座舱全景声",
                                    tint = if (spatialDotColor != null) sp.inkPrimary else actionSoftInk,
                                    statusDot = spatialDotColor,
                                    iconSize = 22.dp,
                                    touchSize = 40.dp,
                                    onClick = onOpenSpatial,
                                )
                                NoLyricBareIconButton(
                                    icon = Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = "热评",
                                    tint = actionSoftInk,
                                    iconSize = 21.dp,
                                    touchSize = 40.dp,
                                    onClick = onOpenComments,
                                )
                                NoLyricBareIconButton(
                                    icon = Icons.Rounded.AutoAwesome,
                                    contentDescription = "相似歌曲",
                                    tint = actionSoftInk,
                                    iconSize = 21.dp,
                                    touchSize = 40.dp,
                                    onClick = onOpenSimilar,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NoLyricBareIconButton(
                                    icon = repeatIcon,
                                    contentDescription = playback.repeatMode.label,
                                    tint = if (repeatActive) CarColors.AccentGreen else sp.inkSecondary,
                                    iconSize = 21.dp,
                                    touchSize = 40.dp,
                                    onClick = onCycleRepeat,
                                )
                                NoLyricBareIconButton(
                                    icon = Icons.Rounded.SkipPrevious,
                                    contentDescription = "上一首",
                                    tint = sp.inkPrimary,
                                    iconSize = 28.dp,
                                    touchSize = 44.dp,
                                    onClick = onPrev,
                                )
                                WhitePlayPauseCircleButton(
                                    isPlaying = playback.isPlaying,
                                    isLoading = playback.isLoading,
                                    size = 50.dp,
                                    iconSize = 28.dp,
                                    onClick = onTogglePlay,
                                )
                                NoLyricBareIconButton(
                                    icon = Icons.Rounded.SkipNext,
                                    contentDescription = "下一首",
                                    tint = sp.inkPrimary,
                                    iconSize = 28.dp,
                                    touchSize = 44.dp,
                                    onClick = onNext,
                                )
                                NoLyricBareIconButton(
                                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = "播放列表",
                                    tint = actionInk,
                                    iconSize = 22.dp,
                                    touchSize = 40.dp,
                                    onClick = onOpenQueue,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// =================================================================================================
// 四套无歌词皮肤共享轻量子件（严格遵循 36dp 顶栏、零外部重组进度流、触感交互红线）
// =================================================================================================

@Composable
internal fun NoLyricTopBar(
    isEmbeddedHome: Boolean,
    isRadioMode: Boolean,
    compact: Boolean,
    pullDownDismissModifier: Modifier,
    onCloseStage: (() -> Unit)?,
    onOpenDrawer: () -> Unit,
    onOpenThemePicker: () -> Unit,
) {
    val sp = currentStagePalette
    val navConfig = LocalEmbeddedHomeNavConfig.current
    val expandedTopBar = isEmbeddedHome && !compact && navConfig.expandTopMenu && navConfig.onOpenTab != null
    val rightBtnSize = if (expandedTopBar) 42.dp else PlayerChromeTokens.TopControlHeight

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = rightBtnSize)
            .then(pullDownDismissModifier),
    ) {
        if (!isEmbeddedHome && onCloseStage != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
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
                isRadioMode = isRadioMode,
                compact = compact,
                onClick = onOpenDrawer,
                modifier = Modifier.align(Alignment.CenterStart),
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(rightBtnSize)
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
                modifier = Modifier.size(if (expandedTopBar) 19.dp else 18.dp),
            )
        }
    }
}

@Composable
internal fun NoLyricEmptyStage(
    onQuickStartRadio: () -> Unit,
    onOpenDrawer: () -> Unit,
) {
    val sp = currentStagePalette
    Column(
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
            text = "或展开左上菜单浏览每日30首、歌单与搜索",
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
                    Text("展开菜单", color = sp.inkPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun NoLyricArtistAlbumRow(
    song: Song,
    onOpenArtist: () -> Unit,
    onOpenAlbum: () -> Unit,
    centered: Boolean,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
) {
    val sp = currentStagePalette
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (centered) {
            Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
        } else {
            Arrangement.spacedBy(6.dp)
        },
    ) {
        Text(
            text = "${song.artists.ifBlank { "未知歌手" }} ›",
            color = if (sp.isLight) sp.inkSecondary else Color.White.copy(alpha = 0.74f),
            fontSize = fontSize,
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
                fontSize = fontSize,
            )
            Text(
                text = "${song.albumName} ›",
                color = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.62f),
                fontSize = fontSize,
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

/**
 * 独立订阅高频进度流的线性通透细轨进度条（0 外部重组）：
 * - 支持轨道两侧内联时间（Cover Flow 样式）或轨道下方左右时间（黑胶 / 柔雾画框样式）；
 * - 支持显示剩余时长（`-02:58`）或总时长（`03:52`）。
 */
@Composable
internal fun NoLyricLinearScrubber(
    progressFlow: StateFlow<PlaybackProgressState>,
    fallbackDurationMs: Long,
    onSeek: (Long) -> Unit,
    inlineTimestamps: Boolean,
    showRemainingTime: Boolean,
    trackHeightDp: Dp,
    thumbRadiusDp: Dp,
    filledColor: Color,
    trackColor: Color,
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
    val rightText = if (showRemainingTime) {
        "-${formatMs((totalMs - shownPosMs).coerceAtLeast(0L))}"
    } else {
        formatMs(totalMs)
    }

    val activeTrackH by animateDpAsState(
        targetValue = if (isDragging) (trackHeightDp + 2.dp) else trackHeightDp,
        animationSpec = CarMotion.snappySpring(),
        label = "noLyricTrackH",
    )
    val activeThumbR by animateDpAsState(
        targetValue = if (isDragging) (thumbRadiusDp + 2.dp) else thumbRadiusDp,
        animationSpec = CarMotion.snappySpring(),
        label = "noLyricThumbR",
    )

    val sp = currentStagePalette
    val thumbColor = if (sp.isLight) sp.trackFill else Color.White
    val inlineTimeColor = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.56f)
    val belowTimeColor = if (sp.isLight) sp.inkMuted else Color.White.copy(alpha = 0.54f)

    val trackCanvas: @Composable (Modifier) -> Unit = { trackMod ->
        Box(
            modifier = trackMod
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
                val hPx = activeTrackH.toPx()
                val cy = size.height * 0.5f
                val cr = CornerRadius(hPx * 0.5f, hPx * 0.5f)
                val fillW = (size.width * shownFraction).coerceIn(0f, size.width)

                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(0f, cy - hPx * 0.5f),
                    size = Size(size.width, hPx),
                    cornerRadius = cr,
                )
                if (fillW > 0.5f) {
                    drawRoundRect(
                        color = filledColor,
                        topLeft = Offset(0f, cy - hPx * 0.5f),
                        size = Size(fillW, hPx),
                        cornerRadius = cr,
                    )
                }
                val rPx = activeThumbR.toPx()
                val cx = fillW.coerceIn(rPx, (size.width - rPx).coerceAtLeast(rPx))
                drawCircle(
                    color = thumbColor,
                    radius = rPx,
                    center = Offset(cx, cy),
                )
            }
        }
    }

    if (inlineTimestamps) {
        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = formatMs(shownPosMs),
                style = CarType.TabularSmall.copy(
                    color = inlineTimeColor,
                    fontSize = 12.sp,
                ),
            )
            trackCanvas(Modifier.weight(1f))
            Text(
                text = rightText,
                style = CarType.TabularSmall.copy(
                    color = inlineTimeColor,
                    fontSize = 12.sp,
                ),
            )
        }
    } else {
        Column(modifier = modifier.fillMaxWidth()) {
            trackCanvas(Modifier.fillMaxWidth())
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatMs(shownPosMs),
                    style = CarType.TabularSmall.copy(
                        color = belowTimeColor,
                        fontSize = 11.5.sp,
                    ),
                )
                Text(
                    text = rightText,
                    style = CarType.TabularSmall.copy(
                        color = belowTimeColor,
                        fontSize = 11.5.sp,
                    ),
                )
            }
        }
    }
}

@Composable
internal fun WhitePlayPauseCircleButton(
    isPlaying: Boolean,
    isLoading: Boolean,
    size: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
) {
    val sp = currentStagePalette
    val btnBg = if (sp.isLight) sp.playBtnBg else Color.White
    val btnFg = if (sp.isLight) sp.playBtnFg else Color(0xFF0E1016)
    Surface(
        shape = CircleShape,
        color = btnBg,
        shadowElevation = if (sp.isLight) 6.dp else 10.dp,
        modifier = Modifier
            .size(size)
            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(iconSize * 0.76f),
                    strokeWidth = 2.4.dp,
                    color = btnFg,
                )
            } else {
                AnimatedContent(
                    targetState = isPlaying,
                    transitionSpec = {
                        (fadeIn(CarMotion.enterTween(120)) + scaleIn(initialScale = 0.86f)) togetherWith
                            (fadeOut(CarMotion.exitTween(80)) + scaleOut(targetScale = 0.86f))
                    },
                    label = "noLyricPlayPauseIcon",
                ) { playing ->
                    Icon(
                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playing) "暂停" else "播放",
                        tint = btnFg,
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
        }
    }
}

@Composable
internal fun DarkGlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    size: Dp = 44.dp,
    statusDot: Color? = null,
    onClick: () -> Unit,
) {
    val sp = currentStagePalette
    val appSpec = currentAppThemeSpec
    val btnBg = when {
        !sp.isLight -> Color(0xFF171E28).copy(alpha = 0.76f)
        appSpec.isFrosted -> Color(0xEBFFFFFF)
        else -> Color(0xFFF1F5F9)
    }
    val btnBorder = if (sp.isLight) sp.pillBorder else Color.White.copy(alpha = 0.14f)
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(btnBg)
            .border(0.75.dp, btnBorder, CircleShape)
            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(size * 0.48f),
        )
        if (statusDot != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
                    .size(5.5.dp)
                    .clip(CircleShape)
                    .background(statusDot),
            )
        }
    }
}

@Composable
internal fun NoLyricBareIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    iconSize: Dp,
    touchSize: Dp,
    statusDot: Color? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(touchSize)
            .clip(CircleShape)
            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize),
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

internal fun resolveSpatialStatusDot(playback: PlaybackUiState): Color? {
    val isBypass = playback.spatialDecision?.effectiveMode == SpatialSchemeMode.BYPASS
    val spatialOn = !playback.isSpatialBypassAudition && !isBypass &&
        (playback.activeSpatialLayout != SpatialLayout.OFF || playback.isNativeMultichannelSource)
    return when {
        playback.isSpatialBypassAudition -> CarColors.VipGold
        spatialOn -> CarColors.AccentGreen
        else -> null
    }
}

internal fun resolveRepeatIcon(mode: RepeatMode): ImageVector = when (mode) {
    RepeatMode.LIST -> Icons.Rounded.Repeat
    RepeatMode.SINGLE -> Icons.Rounded.RepeatOne
    RepeatMode.SHUFFLE -> Icons.Rounded.Shuffle
}

internal fun Bitmap.toHardwareBitmapOrSelf(): Bitmap {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || config == Bitmap.Config.HARDWARE) return this
    val hw = runCatching { copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
    return if (hw != null) {
        recycle()
        hw
    } else {
        this
    }
}

internal fun Bitmap.copyToHardwareOrSelf(): Bitmap {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || config == Bitmap.Config.HARDWARE) return this
    return runCatching { copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: this
}

