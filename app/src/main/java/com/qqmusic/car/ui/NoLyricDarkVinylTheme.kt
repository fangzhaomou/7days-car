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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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


// =================================================================================================
// 方案 B · 暗夜黑胶唱机（左主驾控台 + 右工业拟物黑胶与拉丝钛金属唱臂）
// =================================================================================================

@Composable
internal fun DarkVinylStageContent(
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
    val iconSoftInk = if (sp.isLight) sp.inkPrimary.copy(alpha = 0.86f) else Color.White.copy(alpha = 0.86f)
    val iconMutedInk = if (sp.isLight) sp.inkSecondary else Color.White.copy(alpha = 0.78f)

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
    ) {
        val vinylStyle = if (maxWidth >= maxHeight) {
            StageBackdropStyle.DARK_VINYL_WIDE
        } else {
            StageBackdropStyle.DARK_VINYL_PORTRAIT
        }
        CarStageBackdropLayer(
            darkStyle = vinylStyle,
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
                            // 横屏主驾左控台（48%）+ 右侧工业黑胶唱机（52%）
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (stageWidth >= 980.dp) 48.dp else 28.dp),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(0.47f)
                                        .fillMaxHeight(),
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = song.title,
                                        color = sp.inkPrimary,
                                        fontSize = if (stageWidth >= 980.dp) 34.sp else 28.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = (-0.6).sp,
                                        lineHeight = if (stageWidth >= 980.dp) 42.sp else 35.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    NoLyricArtistAlbumRow(
                                        song = song,
                                        onOpenArtist = { onOpenArtist(song.artists) },
                                        onOpenAlbum = onOpenAlbum,
                                        centered = false,
                                        fontSize = 15.sp,
                                    )

                                    Spacer(modifier = Modifier.height(26.dp))

                                    // 音质/声场微标 + 喜欢/加歌单同行左右呼应
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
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
                                        ) {
                                            NoLyricBareIconButton(
                                                icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                                contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                                                tint = if (isLiked) Color(0xFFFB4B6C) else iconSoftInk,
                                                iconSize = 23.dp,
                                                touchSize = 40.dp,
                                                onClick = onToggleFavorite,
                                            )
                                            NoLyricBareIconButton(
                                                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                                contentDescription = "加入歌单",
                                                tint = iconSoftInk,
                                                iconSize = 24.dp,
                                                touchSize = 40.dp,
                                                onClick = onAddToPlaylist,
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(14.dp))

                                    // 极简黑胶细轨进度条
                                    NoLyricLinearScrubber(
                                        progressFlow = progressFlow,
                                        fallbackDurationMs = playback.durationMs,
                                        onSeek = onSeek,
                                        inlineTimestamps = false,
                                        showRemainingTime = false,
                                        trackHeightDp = 2.5.dp,
                                        thumbRadiusDp = 5.dp,
                                        filledColor = if (sp.isLight) sp.trackFill else Color.White.copy(alpha = 0.90f),
                                        trackColor = if (sp.isLight) sp.trackBg else Color.White.copy(alpha = 0.18f),
                                    )

                                    Spacer(modifier = Modifier.height(22.dp))

                                    // 5 键主控黄金顺序
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        NoLyricBareIconButton(
                                            icon = repeatIcon,
                                            contentDescription = playback.repeatMode.label,
                                            tint = if (repeatActive) CarColors.AccentGreen else sp.inkSecondary,
                                            iconSize = 23.dp,
                                            touchSize = 44.dp,
                                            onClick = onCycleRepeat,
                                        )
                                        NoLyricBareIconButton(
                                            icon = Icons.Rounded.SkipPrevious,
                                            contentDescription = "上一首",
                                            tint = sp.inkPrimary,
                                            iconSize = 32.dp,
                                            touchSize = 48.dp,
                                            onClick = onPrev,
                                        )
                                        WhitePlayPauseCircleButton(
                                            isPlaying = playback.isPlaying,
                                            isLoading = playback.isLoading,
                                            size = 62.dp,
                                            iconSize = 32.dp,
                                            onClick = onTogglePlay,
                                        )
                                        NoLyricBareIconButton(
                                            icon = Icons.Rounded.SkipNext,
                                            contentDescription = "下一首",
                                            tint = sp.inkPrimary,
                                            iconSize = 32.dp,
                                            touchSize = 48.dp,
                                            onClick = onNext,
                                        )
                                        NoLyricBareIconButton(
                                            icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                            contentDescription = "播放列表",
                                            tint = iconSoftInk,
                                            iconSize = 24.dp,
                                            touchSize = 44.dp,
                                            onClick = onOpenQueue,
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(28.dp))

                                    // 底部 3 项图文轻入口：全景声 · 热评 · 相似歌曲
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        VinylBottomTextAction(
                                            icon = Icons.Rounded.SurroundSound,
                                            label = "全景声",
                                            statusDot = spatialDotColor,
                                            onClick = onOpenSpatial,
                                        )
                                        VinylBottomTextAction(
                                            icon = Icons.Rounded.ChatBubbleOutline,
                                            label = "热评",
                                            onClick = onOpenComments,
                                        )
                                        VinylBottomTextAction(
                                            icon = Icons.Rounded.AutoAwesome,
                                            label = "相似歌曲",
                                            onClick = onOpenSimilar,
                                        )
                                    }
                                }

                                // 右侧工业拟物黑胶转盘与拉丝金属唱臂
                                Box(
                                    modifier = Modifier
                                        .weight(0.53f)
                                        .fillMaxHeight(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    DarkVinylTurntable(
                                        coverUrl = song.coverUrl,
                                        title = song.title,
                                        isPlaying = playback.isPlaying,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        } else {
                            // 窄屏 / 手机竖屏：上黑胶转盘与唱臂 + 下紧凑主控
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    DarkVinylTurntable(
                                        coverUrl = song.coverUrl,
                                        title = song.title,
                                        isPlaying = playback.isPlaying,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }

                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = song.title,
                                                color = sp.inkPrimary,
                                                fontSize = 20.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            NoLyricArtistAlbumRow(
                                                song = song,
                                                onOpenArtist = { onOpenArtist(song.artists) },
                                                onOpenAlbum = onOpenAlbum,
                                                centered = false,
                                                fontSize = 12.5.sp,
                                            )
                                        }
                                        NoLyricBareIconButton(
                                            icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                                            tint = if (isLiked) Color(0xFFFB4B6C) else iconSoftInk,
                                            iconSize = 22.dp,
                                            touchSize = 38.dp,
                                            onClick = onToggleFavorite,
                                        )
                                        NoLyricBareIconButton(
                                            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                            contentDescription = "加入歌单",
                                            tint = iconSoftInk,
                                            iconSize = 22.dp,
                                            touchSize = 38.dp,
                                            onClick = onAddToPlaylist,
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        NowPlayingQualityRouteBadges(
                                            quality = shownQuality,
                                            decision = playback.spatialDecision,
                                            isBypassAudition = playback.isSpatialBypassAudition,
                                            onOpenQualityPicker = onOpenQualityPicker,
                                            onOpenSpatial = onOpenSpatial,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            NoLyricBareIconButton(
                                                icon = Icons.Rounded.ChatBubbleOutline,
                                                contentDescription = "热评",
                                                tint = iconMutedInk,
                                                iconSize = 20.dp,
                                                touchSize = 36.dp,
                                                onClick = onOpenComments,
                                            )
                                            NoLyricBareIconButton(
                                                icon = Icons.Rounded.AutoAwesome,
                                                contentDescription = "相似歌曲",
                                                tint = iconMutedInk,
                                                iconSize = 20.dp,
                                                touchSize = 36.dp,
                                                onClick = onOpenSimilar,
                                            )
                                        }
                                    }

                                    NoLyricLinearScrubber(
                                        progressFlow = progressFlow,
                                        fallbackDurationMs = playback.durationMs,
                                        onSeek = onSeek,
                                        inlineTimestamps = false,
                                        showRemainingTime = false,
                                        trackHeightDp = 2.5.dp,
                                        thumbRadiusDp = 4.5.dp,
                                        filledColor = if (sp.isLight) sp.trackFill else Color.White.copy(alpha = 0.90f),
                                        trackColor = if (sp.isLight) sp.trackBg else Color.White.copy(alpha = 0.18f),
                                    )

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
                                            size = 54.dp,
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
                                            tint = iconSoftInk,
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
    }
}

/** 进程级静谧黑胶预合成 HARDWARE 纹理缓存（最多 20 首近期曲目常驻 GPU 显存，接入统一内存缓存注册表）。 */
private val vinylCompositeLruCache: LruCache<String, ImageBitmap> = LruCache<String, ImageBitmap>(20).also { cache ->
    AppMemoryCacheRegistry.register(
        name = "vinyl_composite_hw_textures",
        isImageCache = true,
        trimToFraction = { frac -> cache.trimToSize((cache.size() * frac).toInt().coerceAtLeast(4)) },
        clearAll = { cache.evictAll() },
    )
}

private data class VinylHardwareAssets(
    val spindleCap: ImageBitmap,
    val tonearmBase: ImageBitmap,
    val tonearmRod: ImageBitmap,
)

private data class VinylBaseBundle(
    val softBaseDisc: Bitmap,
    val hwBaseDiscImage: ImageBitmap,
    val hardwareAssets: VinylHardwareAssets,
)

/** 进程级黑胶底盘与拉丝唱臂预渲染缓存（后台线程异步生成，接入 AppMemoryCacheRegistry 随内存压力清理）。 */
private val vinylBaseBundleLruCache: LruCache<Int, VinylBaseBundle> = LruCache<Int, VinylBaseBundle>(3).also { cache ->
    AppMemoryCacheRegistry.register(
        name = "vinyl_base_assets_cache",
        isImageCache = true,
        trimToFraction = { frac -> cache.trimToSize((cache.size() * frac).toInt().coerceAtLeast(1)) },
        clearAll = { cache.evictAll() },
    )
}

/**
 * 工业拟物暗夜静谧黑胶转盘与拉丝钛金属唱臂（0 FPS 极低耗版）：
 * - 黑胶盘 + 圆形封面在后台一次性预合成为单张 `Bitmap.Config.HARDWARE` 纹理常驻 GPU 显存；
 * - 唱片不持续旋转，播放期间 0 帧动画、0 额外 CPU 占用；
 * - 保留拉丝钛金属唱臂的播放落针（0°）/ 暂停抬离（-22°）优雅过渡，420ms 落位后完全静止休眠。
 */
@Composable
internal fun DarkVinylTurntable(
    coverUrl: String,
    title: String,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val armAngleDeg by animateFloatAsState(
        targetValue = if (isPlaying) 0f else -22f,
        animationSpec = tween(durationMillis = 420, easing = CarMotion.EaseOut),
        label = "vinylTonearmAngle",
    )

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        // 以黑胶圆盘本身作为严格居中主角，左右对称留白确保右上拉丝唱臂底座自然悬浮不裁切
        val discSizeDp = minOf(maxWidth * 0.78f, maxHeight * 0.92f).coerceIn(172.dp, 404.dp)
        // 静态无动画，使用 448px 清晰度上限兼顾发烧级细腻沟槽与低内存占用
        val discPxQuantized = remember(discSizeDp, density.density) {
            val raw = (discSizeDp.value * density.density).toInt().coerceIn(224, 448)
            ((raw + 31) / 32) * 32
        }
        val baseBundle by produceState(
            initialValue = vinylBaseBundleLruCache.get(discPxQuantized),
            key1 = discPxQuantized,
        ) {
            if (value == null) {
                value = withContext(Dispatchers.Default) {
                    vinylBaseBundleLruCache.get(discPxQuantized) ?: run {
                        val soft = createVinylBaseBitmap(discPxQuantized)
                        val hwBase = soft.copyToHardwareOrSelf().asImageBitmap()
                        val assets = createVinylHardwareAssets(discPxQuantized)
                        VinylBaseBundle(soft, hwBase, assets).also {
                            vinylBaseBundleLruCache.put(discPxQuantized, it)
                        }
                    }
                }
            }
        }

        val normalizedCoverUrl = remember(coverUrl) {
            if (coverUrl.contains("/T002R500x500M000")) {
                coverUrl.replace("/T002R500x500M000", "/T002R300x300M000")
            } else {
                coverUrl
            }
        }
        val cacheKey = remember(normalizedCoverUrl, discPxQuantized) {
            "$discPxQuantized|$normalizedCoverUrl"
        }
        val hwBaseDiscImage = baseBundle?.hwBaseDiscImage
        val hardwareAssets = baseBundle?.hardwareAssets
        var compositeDiscImage by remember(cacheKey, hwBaseDiscImage) {
            mutableStateOf(
                if (normalizedCoverUrl.isBlank()) hwBaseDiscImage
                else vinylCompositeLruCache.get(cacheKey) ?: hwBaseDiscImage,
            )
        }

        // 后台一次性将专辑封面居中裁切合入黑胶底盘，转为 HARDWARE ImageBitmap 写入缓存
        LaunchedEffect(cacheKey, baseBundle) {
            val bundle = baseBundle ?: return@LaunchedEffect
            if (normalizedCoverUrl.isBlank()) {
                compositeDiscImage = bundle.hwBaseDiscImage
                return@LaunchedEffect
            }
            vinylCompositeLruCache.get(cacheKey)?.let { cached ->
                compositeDiscImage = cached
                return@LaunchedEffect
            }
            val mergedHw = withContext(Dispatchers.IO) {
                runCatching {
                    val labelPx = (discPxQuantized * 0.42f).toInt().coerceIn(128, 256)
                    val req = ImageRequest.Builder(context)
                        .data(normalizedCoverUrl)
                        .size(labelPx, labelPx)
                        .precision(Precision.INEXACT)
                        .allowHardware(false)
                        .build()
                    val res = context.imageLoader.execute(req)
                    val coverBmp = ((res as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                        ?: return@runCatching null
                    composeVinylWithCoverBitmap(bundle.softBaseDisc, coverBmp).toHardwareBitmapOrSelf().asImageBitmap()
                }.getOrNull()
            }
            if (mergedHw != null) {
                vinylCompositeLruCache.put(cacheKey, mergedHw)
                compositeDiscImage = mergedHw
            }
        }

        val armWDp = discSizeDp * 0.50f
        val armHDp = discSizeDp * 0.90f
        val armOffsetX = (discSizeDp * 0.40f).coerceAtMost((maxWidth - armWDp) * 0.5f)
        val armOffsetY = -(discSizeDp * 0.016f)

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            // 1. 严格居中的静谧黑胶唱片（单张 GPU 常驻 HARDWARE 纹理，0 持续动画、0 额外 CPU）
            if (compositeDiscImage != null) {
                Image(
                    bitmap = compositeDiscImage!!,
                    contentDescription = title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(discSizeDp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(discSizeDp)
                        .clip(CircleShape)
                        .background(Color(0xFF14161D)),
                )
            }

            // 2. 预渲染静态 HARDWARE 主轴帽（与居中黑胶同心）
            if (hardwareAssets != null) {
                Image(
                    bitmap = hardwareAssets.spindleCap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(16.dp),
                )

                // 3. 预渲染静态 HARDWARE 唱臂底座 + 播放落针 / 暂停抬离唱臂杆
                Image(
                    bitmap = hardwareAssets.tonearmBase,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .offset(x = armOffsetX, y = armOffsetY)
                        .size(width = armWDp, height = armHDp),
                )
                Image(
                    bitmap = hardwareAssets.tonearmRod,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .offset(x = armOffsetX, y = armOffsetY)
                        .size(width = armWDp, height = armHDp)
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0.72f, 0.14f)
                            rotationZ = armAngleDeg
                        },
                )
            }
        }
    }
}


/**
 * 一次性离屏预渲染黑胶主轴帽、唱臂底座与唱臂杆为 GPU 常驻 HARDWARE ImageBitmap，
 * 避免旋转黑胶的脏区相交导致 Skia 每帧重复光栅化复杂渐变与矢量路径。
 */
private fun createVinylHardwareAssets(discPx: Int): VinylHardwareAssets {
    // 1. 中心金属主轴帽（40×40px）
    val capPx = 40
    val capBmp = Bitmap.createBitmap(capPx, capPx, Bitmap.Config.ARGB_8888)
    AndroidCanvas(capBmp).apply {
        val r = capPx * 0.5f
        val p = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)
        p.style = AndroidPaint.Style.FILL
        p.shader = RadialGradient(
            r * 0.72f,
            r * 0.72f,
            r * 1.15f,
            intArrayOf(0xFFF3F4F6.toInt(), 0xFF7D8492.toInt(), 0xFF282C34.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        drawCircle(r, r, r * 0.72f, p)
        p.shader = null
        p.style = AndroidPaint.Style.STROKE
        p.strokeWidth = 2f
        p.color = 0x85000000.toInt()
        drawCircle(r, r, r * 0.72f, p)
    }

    // 2. 唱臂底座与可动唱臂杆（与 discPx 等比缩放，pivot 固定在归一化 (0.72, 0.14)）
    val d = discPx.toFloat()
    val armW = (d * 0.50f).roundToInt().coerceAtLeast(112)
    val armH = (d * 0.90f).roundToInt().coerceAtLeast(200)
    val pivotX = armW * 0.72f
    val pivotY = armH * 0.14f
    val baseR = (d * 0.086f).coerceIn(14f, 34f)
    val scaleUnit = (d / 340f).coerceIn(0.65f, 1.35f)

    // 2a. 唱臂转轴底座（完全静态）
    val baseBmp = Bitmap.createBitmap(armW, armH, Bitmap.Config.ARGB_8888)
    AndroidCanvas(baseBmp).apply {
        val p = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)
        p.style = AndroidPaint.Style.FILL
        p.color = 0x94000000.toInt()
        drawCircle(pivotX + 2f * scaleUnit, pivotY + 5f * scaleUnit, baseR * 1.16f, p)

        p.shader = LinearGradient(
            pivotX - baseR,
            pivotY - baseR,
            pivotX + baseR,
            pivotY + baseR,
            intArrayOf(0xFF636975.toInt(), 0xFF20232B.toInt(), 0xFF4B515C.toInt()),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
        drawCircle(pivotX, pivotY, baseR, p)

        p.shader = SweepGradient(
            pivotX,
            pivotY,
            intArrayOf(
                0xFFD5DAE3.toInt(),
                0xFF6B7280.toInt(),
                0xFFF0F2F5.toInt(),
                0xFF565D6A.toInt(),
                0xFFD5DAE3.toInt(),
            ),
            null,
        )
        drawCircle(pivotX, pivotY, baseR * 0.78f, p)
        p.shader = null

        p.style = AndroidPaint.Style.STROKE
        p.strokeWidth = 1.4f * scaleUnit
        p.color = 0xFF1A1C22.toInt()
        drawCircle(pivotX, pivotY, baseR * 0.78f, p)
    }

    // 2b. 可动 S 形钛铝唱臂杆 + 黑色唱头盒 + 中心压盖圆点（仅绕 pivot 旋转）
    val rodBmp = Bitmap.createBitmap(armW, armH, Bitmap.Config.ARGB_8888)
    AndroidCanvas(rodBmp).apply {
        val p = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)
        val tubeW = (d * 0.022f).coerceIn(4f, 8.5f)
        val kneeX = pivotX
        val kneeY = pivotY + d * 0.30f
        val wristX = pivotX - d * 0.18f
        val wristY = pivotY + d * 0.53f
        val headTipX = pivotX - d * 0.27f
        val headTipY = pivotY + d * 0.62f

        val armPath = AndroidPath().apply {
            moveTo(pivotX, pivotY + baseR * 0.45f)
            lineTo(kneeX, kneeY - d * 0.04f)
            quadTo(kneeX, kneeY + d * 0.06f, kneeX - d * 0.06f, kneeY + d * 0.12f)
            lineTo(wristX, wristY)
        }

        p.style = AndroidPaint.Style.STROKE
        p.strokeCap = AndroidPaint.Cap.ROUND
        p.strokeJoin = AndroidPaint.Join.ROUND

        // 唱臂投射阴影
        p.strokeWidth = tubeW * 1.45f
        p.color = 0x80000000.toInt()
        drawPath(armPath, p)

        // 钛银铝管主体
        p.strokeWidth = tubeW
        p.shader = LinearGradient(
            pivotX,
            pivotY,
            wristX,
            wristY,
            intArrayOf(0xFFE6EAF0.toInt(), 0xFF8C94A3.toInt(), 0xFFD3D8E1.toInt()),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
        drawPath(armPath, p)
        p.shader = null

        // 铝管高光细线
        p.strokeWidth = tubeW * 0.28f
        p.color = 0x8CFFFFFF.toInt()
        drawPath(armPath, p)

        // 唱头连接银环
        p.strokeCap = AndroidPaint.Cap.BUTT
        p.strokeWidth = tubeW * 1.65f
        p.color = 0xFFD7DCE5.toInt()
        drawLine(
            wristX,
            wristY,
            wristX + (headTipX - wristX) * 0.24f,
            wristY + (headTipY - wristY) * 0.24f,
            p,
        )

        // 哑光黑色唱头盒
        val dx = headTipX - wristX
        val dy = headTipY - wristY
        val headAngleDeg = (kotlin.math.atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
        val headCx = (wristX + headTipX) * 0.55f
        val headCy = (wristY + headTipY) * 0.55f
        val headLen = d * 0.145f
        val headThick = d * 0.068f
        val headCorner = 4f * scaleUnit

        save()
        rotate(headAngleDeg, headCx, headCy)
        val shadowRect = RectF(
            headCx - headLen * 0.45f + 2f * scaleUnit,
            headCy - headThick * 0.5f + 4f * scaleUnit,
            headCx + headLen * 0.55f + 2f * scaleUnit,
            headCy + headThick * 0.5f + 4f * scaleUnit,
        )
        p.style = AndroidPaint.Style.FILL
        p.color = 0x8C000000.toInt()
        drawRoundRect(shadowRect, headCorner, headCorner, p)

        val headRect = RectF(
            headCx - headLen * 0.45f,
            headCy - headThick * 0.5f,
            headCx + headLen * 0.55f,
            headCy + headThick * 0.5f,
        )
        p.shader = LinearGradient(
            headCx,
            headRect.top,
            headCx,
            headRect.bottom,
            0xFF343842.toInt(),
            0xFF181A20.toInt(),
            Shader.TileMode.CLAMP,
        )
        drawRoundRect(headRect, headCorner, headCorner, p)
        p.shader = null

        p.style = AndroidPaint.Style.STROKE
        p.strokeWidth = 1f * scaleUnit
        p.color = 0x29FFFFFF
        drawRoundRect(headRect, headCorner, headCorner, p)

        p.strokeCap = AndroidPaint.Cap.ROUND
        p.strokeWidth = 2.2f * scaleUnit
        p.color = 0xFF6B7280.toInt()
        drawLine(
            headCx + headLen * 0.10f,
            headRect.top,
            headCx + headLen * 0.28f,
            headRect.top - headThick * 0.65f,
            p,
        )
        restore()

        // 转轴中心压盖圆点（叠在唱臂根部之上，随支点原地同心旋转视觉完全静止）
        p.style = AndroidPaint.Style.FILL
        p.color = 0xFFE5E8EE.toInt()
        drawCircle(pivotX, pivotY, baseR * 0.24f, p)
    }

    return VinylHardwareAssets(
        spindleCap = capBmp.toHardwareBitmapOrSelf().asImageBitmap(),
        tonearmBase = baseBmp.toHardwareBitmapOrSelf().asImageBitmap(),
        tonearmRod = rodBmp.toHardwareBitmapOrSelf().asImageBitmap(),
    )
}

/**
 * 离屏一次性绘制高精细工业黑胶纹理底盘（同心沟槽 + 曲目分隔暗环 + 双对角丝绸高光）：
 * 返回可复用底盘 Bitmap，切歌时仅在后台向中心区域贴入圆形专辑封面即可生成唯一单张纹理。
 */
private fun createVinylBaseBitmap(sizePx: Int): Bitmap {
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val cx = sizePx * 0.5f
    val cy = sizePx * 0.5f
    val outerR = sizePx * 0.485f
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)

    // 1. 盘座外缘微阴影与深邃金属底环
    paint.style = AndroidPaint.Style.FILL
    paint.shader = RadialGradient(
        cx,
        cy,
        outerR,
        intArrayOf(0xFF0A0B0E.toInt(), 0xFF0E1014.toInt(), 0xFF1C2029.toInt(), 0xFF07080B.toInt()),
        floatArrayOf(0f, 0.90f, 0.975f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawCircle(cx, cy, outerR, paint)
    paint.shader = null

    // 2. 46 道细腻同心微沟槽 + 经典曲目分隔暗环
    paint.style = AndroidPaint.Style.STROKE
    val innerGrooveR = outerR * 0.44f
    val outerGrooveR = outerR * 0.945f
    val grooveCount = 46
    for (i in 0 until grooveCount) {
        val t = i.toFloat() / grooveCount.toFloat()
        val r = innerGrooveR + (outerGrooveR - innerGrooveR) * t
        val isTrackDivider = i == 14 || i == 29
        if (isTrackDivider) {
            paint.strokeWidth = (sizePx * 0.0045f).coerceAtLeast(1.8f)
            paint.color = 0x55000000
        } else {
            paint.strokeWidth = (sizePx * 0.0018f).coerceAtLeast(0.8f)
            paint.color = if (i % 2 == 0) 0x1AFFFFFF else 0x10B8C2D4
        }
        canvas.drawCircle(cx, cy, r, paint)
    }

    // 3. 双对角丝绸扇形反光（10 点钟与 4 点钟方向自然高光，真实还原黑胶物理材质）
    paint.style = AndroidPaint.Style.FILL
    paint.shader = SweepGradient(
        cx,
        cy,
        intArrayOf(
            0x00FFFFFF,
            0x06FFFFFF,
            0x28E2E8F0,
            0x08FFFFFF,
            0x00FFFFFF,
            0x04FFFFFF,
            0x26E2E8F0,
            0x06FFFFFF,
            0x00FFFFFF,
        ),
        floatArrayOf(0f, 0.08f, 0.16f, 0.25f, 0.46f, 0.57f, 0.66f, 0.76f, 1f),
    )
    canvas.drawCircle(cx, cy, outerR * 0.955f, paint)
    paint.shader = null

    // 4. 外缘与内纸标边界微光泽描边
    paint.style = AndroidPaint.Style.STROKE
    paint.strokeWidth = (sizePx * 0.003f).coerceAtLeast(1.2f)
    paint.shader = LinearGradient(
        cx - outerR,
        cy - outerR,
        cx + outerR,
        cy + outerR,
        0x36FFFFFF,
        0x14FFFFFF,
        Shader.TileMode.CLAMP,
    )
    canvas.drawCircle(cx, cy, outerR * 0.98f, paint)
    paint.shader = null

    // 纸标内圈暗环（无封面或封面加载前占位）
    paint.style = AndroidPaint.Style.FILL
    paint.color = 0xFF1A1D24.toInt()
    canvas.drawCircle(cx, cy, outerR * 0.415f, paint)
    paint.style = AndroidPaint.Style.STROKE
    paint.strokeWidth = (sizePx * 0.003f).coerceAtLeast(1.2f)
    paint.color = 0x28FFFFFF
    canvas.drawCircle(cx, cy, outerR * 0.415f, paint)

    return bmp
}

/**
 * 在后台线程把专辑封面以等比居中裁切贴合进黑胶中心圆标，生成唯一静态纹理 Bitmap。
 */
private fun composeVinylWithCoverBitmap(baseDisc: Bitmap, coverBitmap: Bitmap): Bitmap {
    val sizePx = baseDisc.width
    val merged = baseDisc.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = AndroidCanvas(merged)
    val cx = sizePx * 0.5f
    val cy = sizePx * 0.5f
    val labelR = sizePx * 0.20f
    val labelDiameter = labelR * 2f

    val bw = coverBitmap.width.coerceAtLeast(1)
    val bh = coverBitmap.height.coerceAtLeast(1)
    val scale = labelDiameter / minOf(bw, bh).toFloat()
    val dx = cx - (bw * scale) * 0.5f
    val dy = cy - (bh * scale) * 0.5f

    val shader = BitmapShader(coverBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val matrix = Matrix().apply {
        setScale(scale, scale)
        postTranslate(dx, dy)
    }
    shader.setLocalMatrix(matrix)

    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG)
    paint.style = AndroidPaint.Style.FILL
    paint.shader = shader
    canvas.drawCircle(cx, cy, labelR, paint)
    paint.shader = null

    // 纸标内圈微压印暗环 + 外缘 1px 微光收口
    paint.style = AndroidPaint.Style.STROKE
    paint.strokeWidth = (sizePx * 0.007f).coerceAtLeast(2f)
    paint.color = 0x52000000
    canvas.drawCircle(cx, cy, labelR - paint.strokeWidth * 0.5f, paint)

    paint.strokeWidth = (sizePx * 0.003f).coerceAtLeast(1.2f)
    paint.color = 0x2BFFFFFF
    canvas.drawCircle(cx, cy, labelR, paint)

    return merged
}

@Composable
private fun VinylBottomTextAction(
    icon: ImageVector,
    label: String,
    statusDot: Color? = null,
    onClick: () -> Unit,
) {
    val sp = currentStagePalette
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = sp.inkSecondary,
                modifier = Modifier.size(19.dp),
            )
            if (statusDot != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(statusDot),
                )
            }
        }
        Text(
            text = label,
            color = if (sp.isLight) sp.inkSecondary else Color.White.copy(alpha = 0.74f),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

// =================================================================================================
